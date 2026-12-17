package net.flectone.pulse.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileWriter;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.util.WebUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MojangAssetService {

    private static final String VERSION_MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String RESOURCES_URL = "https://resources.download.minecraft.net/";

    private static final String ATLAS_PREFIX = "assets/minecraft/atlases/";
    private static final String TEXTURE_PREFIX = "assets/minecraft/textures/";
    private static final String LANG_PREFIX = "assets/minecraft/lang/";

    private final Map<String, VersionInfo> versionInfoCache = new ConcurrentHashMap<>();

    private final @Named("defaultMapper") ObjectMapper objectMapper;
    private final WebUtil webUtil;
    private final FLogger fLogger;

    public @Nullable Path downloadTranslation(String version, String language, Path langFolder) {
        VersionInfo versionInfo = resolveVersionInfo(version);
        if (versionInfo == null) return null;

        List<String> candidates = buildLanguageCandidates(language);

        if (StringUtils.isNotEmpty(versionInfo.assetIndexUrl())) {
            Path downloaded = downloadTranslationFromAssetIndex(versionInfo.assetIndexUrl(), language, candidates, langFolder);
            if (downloaded != null) {
                return downloaded;
            }
        }

        return downloadTranslationFromClientJar(version, versionInfo.clientUrl(), language, candidates, langFolder);
    }

    public int downloadAtlases(String version, String requestedAtlas, Path atlasesFolder) {
        VersionInfo versionInfo = resolveVersionInfo(version);
        if (versionInfo == null) return HttpURLConnection.HTTP_NOT_FOUND;

        Map<String, byte[]> atlasDefinitions = new HashMap<>();
        Set<String> texturePaths = new HashSet<>();

        HttpURLConnection connection = null;
        try {
            fLogger.info("Downloading vanilla atlases for Minecraft %s from Mojang...", version);
            connection = webUtil.createConnection(versionInfo.clientUrl());
            connection.setReadTimeout((int) WebUtil.REQUEST_TIMEOUT.toMillis());
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return connection.getResponseCode();
            }

            try (ZipInputStream zipStream = new ZipInputStream(connection.getInputStream())) {
                ZipEntry entry;
                while ((entry = zipStream.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (name.startsWith(TEXTURE_PREFIX) && name.endsWith(".png")) {
                        texturePaths.add(name);
                    } else if (name.startsWith(ATLAS_PREFIX) && name.endsWith(".json")) {
                        String atlasName = name.substring(ATLAS_PREFIX.length(), name.length() - 5);
                        atlasDefinitions.put(atlasName, zipStream.readAllBytes());
                    }
                }
            }

            for (Map.Entry<String, byte[]> atlasEntry : atlasDefinitions.entrySet()) {
                JsonNode atlasRoot = objectMapper.readTree(atlasEntry.getValue());
                List<String> sprites = resolveAtlasSprites(atlasRoot, texturePaths);
                Path outputPath = atlasesFolder.resolve(atlasEntry.getKey() + ".txt");
                writeAtomically(outputPath, String.join("\n", sprites).getBytes(StandardCharsets.UTF_8));
            }

            return atlasDefinitions.containsKey(requestedAtlas)
                    ? HttpURLConnection.HTTP_OK
                    : HttpURLConnection.HTTP_NOT_FOUND;
        } catch (IOException e) {
            fLogger.warning("Failed to download vanilla atlases from Mojang (%s): %s", version, e.getMessage());
            return -1;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private @Nullable Path downloadTranslationFromAssetIndex(String assetIndexUrl,
                                                             String language,
                                                             List<String> candidates,
                                                             Path langFolder) {
        try {
            byte[] indexBytes = fetchBytes(assetIndexUrl);
            JsonNode objects = objectMapper.readTree(indexBytes).path("objects");

            for (String candidate : candidates) {
                JsonNode objectNode = objects.path("minecraft/lang/" + candidate);
                String hash = objectNode.path("hash").asString("");
                if (hash.length() < 2) continue;

                String extension = candidate.endsWith(".json") ? ".json" : ".lang";
                Path outputPath = langFolder.resolve(language + extension);
                String url = RESOURCES_URL + hash.substring(0, 2) + "/" + hash;

                if (webUtil.downloadFile(url, outputPath, true) == HttpURLConnection.HTTP_OK) {
                    return outputPath;
                }
                return null;
            }
        } catch (IOException e) {
            fLogger.warning("Failed to fetch Mojang asset index: %s", e.getMessage());
        }

        return null;
    }

    private @Nullable Path downloadTranslationFromClientJar(String version,
                                                            String clientUrl,
                                                            String language,
                                                            List<String> candidates,
                                                            Path langFolder) {
        Set<String> targetPaths = new HashSet<>();
        for (String candidate : candidates) {
            targetPaths.add(LANG_PREFIX + candidate);
        }

        HttpURLConnection connection = null;
        try {
            connection = webUtil.createConnection(clientUrl);
            connection.setReadTimeout((int) WebUtil.REQUEST_TIMEOUT.toMillis());
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;

            try (ZipInputStream zipStream = new ZipInputStream(connection.getInputStream())) {
                ZipEntry entry;
                while ((entry = zipStream.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (!targetPaths.contains(name)) continue;

                    String extension = name.endsWith(".json") ? ".json" : ".lang";
                    Path outputPath = langFolder.resolve(language + extension);
                    writeAtomically(outputPath, zipStream.readAllBytes());
                    fLogger.info("Downloaded %s from Mojang (%s)", outputPath.getFileName(), version);
                    return outputPath;
                }
            }
        } catch (IOException e) {
            fLogger.warning("Failed to extract %s from Mojang client.jar (%s): %s", language, version, e.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }

        return null;
    }

    private List<String> resolveAtlasSprites(JsonNode atlasRoot, Set<String> texturePaths) {
        JsonNode sources = atlasRoot.path("sources");
        if (!sources.isArray()) return List.of();

        Set<String> sprites = new LinkedHashSet<>();

        for (JsonNode source : sources) {
            String type = stripNamespace(source.path("type").asString(""));

            switch (type) {
                case "directory" -> {
                    String dir = source.path("source").asString("");
                    String prefix = source.path("prefix").asString("");
                    if (dir.isEmpty()) continue;

                    String dirPath = TEXTURE_PREFIX + (dir.endsWith("/") ? dir : dir + "/");
                    for (String entryName : texturePaths) {
                        if (entryName.startsWith(dirPath)) {
                            String relative = entryName.substring(dirPath.length(), entryName.length() - 4);
                            sprites.add(prefix + relative);
                        }
                    }
                }
                case "single" -> {
                    String sprite = source.path("sprite").asString("");
                    if (sprite.isEmpty()) {
                        sprite = source.path("resource").asString("");
                    }
                    if (!sprite.isEmpty()) {
                        sprites.add(stripNamespace(sprite));
                    }
                }
                case "paletted_permutations" -> {
                    String separator = source.path("separator").asString("_");
                    if (separator.isEmpty()) {
                        separator = "_";
                    }
                    JsonNode textures = source.path("textures");
                    JsonNode permutations = source.path("permutations");
                    if (!textures.isArray() || !permutations.isObject()) continue;

                    Collection<String> permNames = permutations.propertyNames();
                    for (JsonNode textureNode : textures) {
                        String texture = stripNamespace(textureNode.asString(""));
                        if (texture.isEmpty()) continue;

                        for (String permName : permNames) {
                            sprites.add(texture + separator + permName);
                        }
                    }
                }
                case "unstitch" -> {
                    JsonNode regions = source.path("regions");
                    if (!regions.isArray()) continue;

                    for (JsonNode region : regions) {
                        String sprite = region.path("sprite").asString("");
                        if (!sprite.isEmpty()) {
                            sprites.add(stripNamespace(sprite));
                        }
                    }
                }
                case "filter" -> {
                    JsonNode patternNode = source.path("pattern");
                    String namespaceRegex = patternNode.path("namespace").asString("");
                    String pathRegex = patternNode.path("path").asString("");

                    boolean namespaceMatches = namespaceRegex.isEmpty() || Pattern.matches(namespaceRegex, "minecraft");
                    if (!namespaceMatches) continue;

                    if (pathRegex.isEmpty()) {
                        sprites.clear();
                    } else {
                        Pattern pathPattern = Pattern.compile(pathRegex);
                        sprites.removeIf(sprite -> pathPattern.matcher(sprite).matches());
                    }
                }
                default -> {
                    // ignore unknown source types
                }
            }
        }

        return sprites.stream().sorted().toList();
    }

    private @Nullable VersionInfo resolveVersionInfo(String version) {
        VersionInfo cached = versionInfoCache.get(version);
        if (cached != null) return cached;

        try {
            byte[] manifestBytes = fetchBytes(VERSION_MANIFEST_URL);
            JsonNode versions = objectMapper.readTree(manifestBytes).path("versions");

            String versionUrl = null;
            for (JsonNode node : versions) {
                if (version.equals(node.path("id").asString(""))) {
                    versionUrl = node.path("url").asString("");
                    break;
                }
            }
            if (StringUtils.isEmpty(versionUrl)) return null;

            byte[] versionBytes = fetchBytes(versionUrl);
            JsonNode versionRoot = objectMapper.readTree(versionBytes);

            String clientUrl = versionRoot.path("downloads").path("client").path("url").asString("");
            String assetIndexUrl = versionRoot.path("assetIndex").path("url").asString("");
            if (StringUtils.isEmpty(clientUrl)) return null;

            VersionInfo info = new VersionInfo(clientUrl, assetIndexUrl);
            versionInfoCache.put(version, info);
            return info;
        } catch (IOException e) {
            fLogger.warning("Failed to resolve Mojang version metadata for %s: %s", version, e.getMessage());
            return null;
        }
    }

    private byte[] fetchBytes(String url) throws IOException {
        HttpURLConnection connection = webUtil.createConnection(url);
        try {
            connection.setReadTimeout((int) WebUtil.REQUEST_TIMEOUT.toMillis());
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + connection.getResponseCode() + " for " + url);
            }
            try (InputStream inputStream = connection.getInputStream()) {
                return inputStream.readAllBytes();
            }
        } finally {
            connection.disconnect();
        }
    }

    private void writeAtomically(Path outputPath, byte[] content) throws IOException {
        Path parent = outputPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Path tempPath = outputPath.resolveSibling(outputPath.getFileName() + ".tmp");
        try {
            Files.write(tempPath, content);
            Files.move(tempPath, outputPath, StandardCopyOption.REPLACE_EXISTING);
            outputPath.toFile().setLastModified(FileWriter.LAST_MODIFIED_TIME);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(tempPath);
            } catch (IOException _) {
                // ignore cleanup error
            }
            throw e;
        }
    }

    private List<String> buildLanguageCandidates(String language) {
        String normalized = language.toLowerCase(Locale.ROOT);
        List<String> candidates = new ArrayList<>(3);
        candidates.add(normalized + ".json");
        candidates.add(normalized + ".lang");

        String[] parts = normalized.split("_", 2);
        if (parts.length == 2) {
            candidates.add(parts[0] + "_" + parts[1].toUpperCase(Locale.ROOT) + ".lang");
        }

        return candidates;
    }

    private String stripNamespace(String value) {
        return Strings.CS.removeStart(value, "minecraft:");
    }

    private record VersionInfo(String clientUrl, String assetIndexUrl) {
    }

}
