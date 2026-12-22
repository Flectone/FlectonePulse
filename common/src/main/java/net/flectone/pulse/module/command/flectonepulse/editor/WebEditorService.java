package net.flectone.pulse.module.command.flectonepulse.editor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Command;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.constant.FilePath;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProvider;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.util.WebUtil;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class WebEditorService {

    public static final String SECRET_SENTINEL = "__FP_SECRET_UNCHANGED__";
    public static final String DEFAULT_BASE_URL = "https://flectone.net";

    private static final String API_PATH_PREFIX = "/api/pulse/editor";
    private static final String LOCALIZATIONS_PREFIX = "localizations/";
    private static final Pattern SAFE_LOCALE_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{2,32}$");
    private static final Set<String> SECRET_KEYS = Set.of("password", "token", "auth_key", "client_secret", "webhook_secret", "mineskin_api_key");
    private static final List<String> KNOWN_INSPECTOR_PLUGINS = List.of(
            "TAB", "LiteBans", "Essentials", "CMI", "SuperVanish", "PremiumVanish",
            "LuckPerms", "PlaceholderAPI", "SkinsRestorer", "InteractiveChat", "DiscordSRV", "MiniMOTD"
    );

    private final FileFacade fileFacade;
    private final FilePathProvider filePathProvider;
    private final PlatformServerAdapter platformServerAdapter;
    private final HttpClient httpClient;
    private final ObjectMapper yamlMapper;
    private final @Named("defaultMapper") ObjectMapper jsonMapper;
    private final @Named("projectPath") Path projectPath;
    private final @Named("backupPath") Path backupPath;
    private final DateTimeFormatter dateTimeFormatter;
    private final FLogger fLogger;

    public SessionResult createSession(@Nullable String playerLocale) {
        try {
            ObjectNode payload = jsonMapper.createObjectNode();
            payload.put("serverUuid", platformServerAdapter.getServerUUID());
            payload.put("projectVersion", StringUtils.defaultString(fileFacade.config().version()));
            payload.put("serverCore", platformServerAdapter.getServerCore());
            payload.put("serverVersion", StringUtils.defaultString(platformServerAdapter.getServerVersionName()));
            payload.put("platform", platformServerAdapter.getPlatformType().name().toLowerCase(Locale.ROOT));
            payload.put("locale", resolveLocale(playerLocale));

            ArrayNode pluginsNode = payload.putArray("plugins");
            for (String plugin : detectInstalledPlugins()) {
                pluginsNode.add(plugin);
            }

            payload.set("bundle", buildRedactedBundle());

            byte[] compressed = gzip(jsonMapper.writeValueAsBytes(payload));
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(resolveApiBaseUrl() + "/sessions"))
                    .header("Content-Type", "application/json")
                    .header("Content-Encoding", "gzip")
                    .header("User-Agent", WebUtil.USER_AGENT)
                    .timeout(WebUtil.REQUEST_TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(compressed));

            attachAuthHeader(requestBuilder);

            HttpResponse<String> response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = parseJsonSafe(response.body());

            if (response.statusCode() == 201 || response.statusCode() == 200) {
                String sessionId = body.path("sessionId").asString("");
                String url = body.path("url").asString("");
                String authMode = body.path("authMode").asString("TRIAL");
                Integer trialRemaining = body.hasNonNull("trialRemaining") ? body.get("trialRemaining").asInt() : null;
                Integer trialLimit = body.hasNonNull("trialLimit") ? body.get("trialLimit").asInt() : null;

                if (url.isEmpty()) {
                    return SessionResult.error("INVALID_RESPONSE", "Empty editor URL returned by server");
                }

                return SessionResult.ok(sessionId, url, authMode, trialRemaining, trialLimit);
            }

            return SessionResult.error(extractErrorCode(body, response.statusCode()), extractErrorMessage(body, response.statusCode()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SessionResult.error("INTERRUPTED", "Request interrupted");
        } catch (Exception e) {
            fLogger.warning(e);
            return SessionResult.error("NETWORK_ERROR", StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    public FetchPatchResult fetchPatch(String rawCode) {
        if (StringUtils.isBlank(rawCode)) {
            return FetchPatchResult.error("EMPTY_CODE", "Apply code is required");
        }

        try {
            String encodedCode = URLEncoder.encode(rawCode.trim(), StandardCharsets.UTF_8);
            ObjectNode payload = jsonMapper.createObjectNode();
            payload.put("serverUuid", platformServerAdapter.getServerUUID());

            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(resolveApiBaseUrl() + "/apply/" + encodedCode))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", WebUtil.USER_AGENT)
                    .timeout(WebUtil.REQUEST_TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(payload)));

            attachAuthHeader(requestBuilder);

            HttpResponse<String> response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = parseJsonSafe(response.body());

            if (response.statusCode() == 200) {
                JsonNode opsNode = body.path("operations");
                if (!opsNode.isArray()) {
                    return FetchPatchResult.error("INVALID_RESPONSE", "Malformed patch operations");
                }

                List<PatchOp> operations = new ArrayList<>();
                for (JsonNode opNode : opsNode) {
                    String file = opNode.path("file").asString("");
                    String op = opNode.path("op").asString("");
                    String path = opNode.path("path").asString("");
                    JsonNode value = opNode.has("value") ? opNode.get("value") : null;

                    if (!file.isEmpty() && !op.isEmpty() && !path.isEmpty()) {
                        operations.add(new PatchOp(file, op, path, value));
                    }
                }

                String authMode = body.path("authMode").asString("TRIAL");
                Integer trialRemaining = body.hasNonNull("trialRemaining") ? body.get("trialRemaining").asInt() : null;
                Integer trialLimit = body.hasNonNull("trialLimit") ? body.get("trialLimit").asInt() : null;

                return FetchPatchResult.ok(operations, authMode, trialRemaining, trialLimit);
            }

            return FetchPatchResult.error(extractErrorCode(body, response.statusCode()), extractErrorMessage(body, response.statusCode()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return FetchPatchResult.error("INTERRUPTED", "Request interrupted");
        } catch (Exception e) {
            fLogger.warning(e);
            return FetchPatchResult.error("NETWORK_ERROR", StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    public Path createEditorBackup() throws IOException {
        Path editorBackupsRoot = backupPath.resolve("editor");
        String stamp = LocalDateTime.now().format(dateTimeFormatter) + "_" + System.currentTimeMillis();
        Path snapshotDir = editorBackupsRoot.resolve(stamp);
        Files.createDirectories(snapshotDir);

        List<Path> filesToBackup = new ArrayList<>();
        filesToBackup.add(filePathProvider.get(fileFacade.config()));
        filesToBackup.add(filePathProvider.get(fileFacade.command()));
        filesToBackup.add(filePathProvider.get(fileFacade.integration()));
        filesToBackup.add(filePathProvider.get(fileFacade.message()));
        filesToBackup.add(filePathProvider.get(fileFacade.permission()));

        for (Localization localization : fileFacade.localizations().values()) {
            filesToBackup.add(filePathProvider.get(localization));
        }

        Path normalizedProject = projectPath.toAbsolutePath().normalize();
        for (Path source : filesToBackup) {
            if (!Files.isRegularFile(source)) continue;

            Path normalizedSource = source.toAbsolutePath().normalize();
            if (!normalizedSource.startsWith(normalizedProject)) continue;

            Path relative = normalizedProject.relativize(normalizedSource);
            Path target = snapshotDir.resolve(relative);

            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }

            Files.copy(normalizedSource, target, StandardCopyOption.REPLACE_EXISTING);
        }

        return snapshotDir;
    }

    public int applyOperations(List<PatchOp> operations) throws IOException {
        Map<String, List<PatchOp>> byFile = new LinkedHashMap<>();
        for (PatchOp op : operations) {
            byFile.computeIfAbsent(op.file(), _ -> new ArrayList<>()).add(op);
        }

        int appliedCount = 0;
        for (Map.Entry<String, List<PatchOp>> entry : byFile.entrySet()) {
            String fileKey = entry.getKey();
            Path targetFile = resolveTargetFile(fileKey);
            ObjectNode root = readYamlObject(targetFile);

            boolean fileChanged = false;
            boolean deleteFile = false;

            for (PatchOp op : entry.getValue()) {
                if (isSecretSentinel(op.value())) continue;

                String opType = op.op().toLowerCase(Locale.ROOT);
                String pointer = op.path().trim();

                if (pointer.isEmpty() || "/".equals(pointer)) {
                    if ("remove".equals(opType) && fileKey.startsWith(LOCALIZATIONS_PREFIX)) {
                        deleteFile = true;
                        fileChanged = false;
                        appliedCount++;
                        continue;
                    }

                    if (("add".equals(opType) || "replace".equals(opType)) && op.value() instanceof ObjectNode objVal) {
                        ObjectNode existing = root.deepCopy();
                        root.removeAll();
                        root.setAll(preserveNestedSecrets(existing, objVal));
                        deleteFile = false;
                        fileChanged = true;
                        appliedCount++;
                        continue;
                    }
                }

                if (applySingleOperation(root, op)) {
                    deleteFile = false;
                    appliedCount++;
                    fileChanged = true;
                }
            }

            if (deleteFile) {
                Files.deleteIfExists(targetFile);
            } else if (fileChanged) {
                if (targetFile.getParent() != null) {
                    Files.createDirectories(targetFile.getParent());
                }

                String serialized = yamlMapper.writeValueAsString(root);
                Files.writeString(targetFile, serialized, StandardCharsets.UTF_8);
            }
        }

        return appliedCount;
    }

    public void restoreBackup(Path snapshotDir) throws IOException {
        if (snapshotDir == null || !Files.isDirectory(snapshotDir)) {
            throw new IOException("Backup directory does not exist");
        }

        Path normalizedSnapshot = snapshotDir.toAbsolutePath().normalize();
        Path normalizedProject = projectPath.toAbsolutePath().normalize();

        try (Stream<Path> walk = Files.walk(normalizedSnapshot)) {
            List<Path> backedUpFiles = walk.filter(Files::isRegularFile).toList();
            for (Path backupFile : backedUpFiles) {
                Path relative = normalizedSnapshot.relativize(backupFile);
                Path target = normalizedProject.resolve(relative).normalize();

                if (!target.startsWith(normalizedProject)) {
                    throw new IOException("Unsafe backup path: " + relative);
                }

                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }

                Files.copy(backupFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    public @Nullable Path findLatestEditorBackup() {
        Path editorBackupsRoot = backupPath.resolve("editor");
        if (!Files.isDirectory(editorBackupsRoot)) {
            return null;
        }

        try (Stream<Path> dirs = Files.list(editorBackupsRoot)) {
            return dirs.filter(Files::isDirectory)
                    .max(Comparator.comparing(path -> path.getFileName().toString()))
                    .orElse(null);
        } catch (IOException e) {
            fLogger.warning(e);
            return null;
        }
    }

    public ObjectNode buildRedactedBundle() throws IOException {
        ObjectNode bundle = jsonMapper.createObjectNode();
        bundle.set("config", redactSecrets(readYamlObject(filePathProvider.get(fileFacade.config()))));
        bundle.set("message", redactSecrets(readYamlObject(filePathProvider.get(fileFacade.message()))));
        bundle.set("command", redactSecrets(readYamlObject(filePathProvider.get(fileFacade.command()))));
        bundle.set("integration", redactSecrets(readYamlObject(filePathProvider.get(fileFacade.integration()))));
        bundle.set("permission", redactSecrets(readYamlObject(filePathProvider.get(fileFacade.permission()))));

        ObjectNode localizationsNode = bundle.putObject("localizations");
        for (Map.Entry<String, Localization> entry : fileFacade.localizations().entrySet()) {
            Path locPath = filePathProvider.get(entry.getValue());
            localizationsNode.set(entry.getKey(), redactSecrets(readYamlObject(locPath)));
        }

        return bundle;
    }

    public JsonNode redactSecrets(JsonNode node) {
        if (node == null || node.isNull()) {
            return NullNode.getInstance();
        }

        if (node instanceof ObjectNode objectNode) {
            ObjectNode copy = jsonMapper.createObjectNode();
            for (Map.Entry<String, JsonNode> entry : objectNode.properties()) {
                String key = entry.getKey();
                JsonNode value = entry.getValue();

                if (SECRET_KEYS.contains(key.toLowerCase(Locale.ROOT)) && value != null && value.isString()) {
                    String text = value.asString("");
                    copy.set(key, StringNode.valueOf(text.isEmpty() ? "" : SECRET_SENTINEL));
                } else {
                    copy.set(key, redactSecrets(value));
                }
            }

            return copy;
        }

        if (node instanceof ArrayNode arrayNode) {
            ArrayNode copy = jsonMapper.createArrayNode();
            for (JsonNode item : arrayNode) {
                copy.add(redactSecrets(item));
            }

            return copy;
        }

        return node.deepCopy();
    }

    public boolean applySingleOperation(ObjectNode root, PatchOp patchOp) {
        List<String> segments = parsePointerSegments(patchOp.path());
        if (segments.isEmpty()) {
            return false;
        }

        String opType = patchOp.op().toLowerCase(Locale.ROOT);
        JsonNode current = root;

        for (int i = 0; i < segments.size() - 1; i++) {
            String segment = segments.get(i);
            if (current instanceof ObjectNode obj) {
                JsonNode next = obj.get(segment);
                if (next == null || next.isNull()) {
                    if ("remove".equals(opType)) {
                        return false;
                    }

                    ObjectNode created = yamlMapper.createObjectNode();
                    obj.set(segment, created);
                    current = created;
                } else {
                    current = next;
                }
            } else if (current instanceof ArrayNode arr) {
                int idx = parseArrayIndex(segment, arr.size(), false);
                if (idx < 0 || idx >= arr.size()) {
                    return false;
                }

                current = arr.get(idx);
            } else {
                return false;
            }
        }

        String leaf = segments.getLast();
        JsonNode valueNode = patchOp.value() != null ? patchOp.value().deepCopy() : NullNode.getInstance();

        if (current instanceof ObjectNode obj) {
            return switch (opType) {
                case "add", "replace" -> {
                    JsonNode existingChild = obj.get(leaf);
                    if (existingChild instanceof ObjectNode existingObj && valueNode instanceof ObjectNode incomingObj) {
                        obj.set(leaf, preserveNestedSecrets(existingObj, incomingObj));
                    } else {
                        obj.set(leaf, valueNode);
                    }
                    yield true;
                }
                case "remove" -> obj.remove(leaf) != null;
                default -> false;
            };
        }

        if (current instanceof ArrayNode arr) {
            return switch (opType) {
                case "add" -> {
                    if ("-".equals(leaf)) {
                        arr.add(valueNode);
                        yield true;
                    }

                    int idx = parseArrayIndex(leaf, arr.size(), true);
                    if (idx < 0 || idx > arr.size()) yield false;

                    arr.insert(idx, valueNode);
                    yield true;
                }
                case "replace" -> {
                    int idx = parseArrayIndex(leaf, arr.size(), false);
                    if (idx < 0 || idx >= arr.size()) yield false;

                    arr.set(idx, valueNode);
                    yield true;
                }
                case "remove" -> {
                    int idx = parseArrayIndex(leaf, arr.size(), false);
                    if (idx < 0 || idx >= arr.size()) yield false;

                    arr.remove(idx);
                    yield true;
                }
                default -> false;
            };
        }

        return false;
    }

    public Path resolveTargetFile(String fileKey) throws IOException {
        if (fileKey == null || fileKey.isBlank()) {
            throw new IOException("Empty file key in patch");
        }

        String normalizedKey = fileKey.trim();
        return switch (normalizedKey) {
            case "config", "config.yml" -> filePathProvider.get(fileFacade.config());
            case "message", "message.yml" -> filePathProvider.get(fileFacade.message());
            case "command", "command.yml" -> filePathProvider.get(fileFacade.command());
            case "integration", "integration.yml" -> filePathProvider.get(fileFacade.integration());
            case "permission", "permission.yml" -> filePathProvider.get(fileFacade.permission());
            default -> {
                if (!normalizedKey.startsWith(LOCALIZATIONS_PREFIX)) {
                    throw new IOException("Unsupported patch target file: " + fileKey);
                }

                String localeName = normalizedKey.substring(LOCALIZATIONS_PREFIX.length());
                if (localeName.endsWith(".yml")) {
                    localeName = localeName.substring(0, localeName.length() - 4);
                }

                if (!SAFE_LOCALE_PATTERN.matcher(localeName).matches()) {
                    throw new IOException("Unsafe localization name: " + localeName);
                }

                Path normalizedRoot = projectPath.toAbsolutePath().normalize();
                Path resolved = normalizedRoot.resolve(FilePath.LOCALIZATION_FOLDER.getPath() + localeName + ".yml").normalize();

                if (!resolved.startsWith(normalizedRoot)) {
                    throw new IOException("Path traversal detected: " + fileKey);
                }

                yield resolved;
            }
        };
    }

    private ObjectNode preserveNestedSecrets(ObjectNode existing, ObjectNode incoming) {
        ObjectNode result = yamlMapper.createObjectNode();
        for (Map.Entry<String, JsonNode> entry : incoming.properties()) {
            String key = entry.getKey();
            JsonNode val = entry.getValue();
            JsonNode oldVal = existing.get(key);

            if (isSecretSentinel(val) && oldVal != null) {
                result.set(key, oldVal.deepCopy());
            } else if (val instanceof ObjectNode incomingObj && oldVal instanceof ObjectNode existingObj) {
                result.set(key, preserveNestedSecrets(existingObj, incomingObj));
            } else {
                result.set(key, val != null ? val.deepCopy() : NullNode.getInstance());
            }
        }

        return result;
    }

    private ObjectNode readYamlObject(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return yamlMapper.createObjectNode();
        }

        String raw = Files.readString(path, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return yamlMapper.createObjectNode();
        }

        JsonNode parsed = yamlMapper.readTree(raw);
        if (parsed instanceof ObjectNode objectNode) {
            return objectNode;
        }

        return yamlMapper.createObjectNode();
    }

    private List<String> detectInstalledPlugins() {
        List<String> detected = new ArrayList<>();
        for (String plugin : KNOWN_INSPECTOR_PLUGINS) {
            try {
                if (platformServerAdapter.hasProject(plugin)) {
                    detected.add(plugin);
                }
            } catch (Exception _) {
            }
        }

        return detected;
    }

    private String resolveLocale(@Nullable String playerLocale) {
        if (StringUtils.isNotBlank(playerLocale)) {
            return playerLocale.trim().toLowerCase(Locale.ROOT);
        }

        String configLang = fileFacade.config().language().type();
        return StringUtils.isNotBlank(configLang) ? configLang.trim().toLowerCase(Locale.ROOT) : "en_us";
    }

    private String resolveApiBaseUrl() {
        Command.Flectonepulse.Editor editor = fileFacade.command().flectonepulse().editor();
        String configured = editor != null ? editor.url() : null;
        String base = StringUtils.isNotBlank(configured) ? configured.trim() : DEFAULT_BASE_URL;

        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }

        if (base.endsWith(API_PATH_PREFIX)) {
            return base;
        }

        return base + API_PATH_PREFIX;
    }

    private void attachAuthHeader(HttpRequest.Builder builder) {
        Command.Flectonepulse.Editor editor = fileFacade.command().flectonepulse().editor();
        if (editor != null && StringUtils.isNotBlank(editor.token())) {
            builder.header("Authorization", "Bearer " + editor.token().trim());
        }
    }

    private byte[] gzip(byte[] input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzipOut = new GZIPOutputStream(out)) {
            gzipOut.write(input);
        }

        return out.toByteArray();
    }

    private JsonNode parseJsonSafe(@Nullable String body) {
        if (StringUtils.isBlank(body)) {
            return jsonMapper.createObjectNode();
        }

        try {
            return jsonMapper.readTree(body);
        } catch (Exception _) {
            return jsonMapper.createObjectNode();
        }
    }

    private String extractErrorCode(JsonNode body, int statusCode) {
        String code = body.path("code").asString("");
        if (!code.isEmpty()) {
            return code;
        }

        return "HTTP_" + statusCode;
    }

    private String extractErrorMessage(JsonNode body, int statusCode) {
        String error = body.path("error").asString("");
        if (!error.isEmpty()) {
            return error;
        }

        String message = body.path("message").asString("");
        if (!message.isEmpty()) {
            return message;
        }

        return "HTTP " + statusCode;
    }

    private boolean isSecretSentinel(@Nullable JsonNode value) {
        return value != null && value.isString() && SECRET_SENTINEL.equals(value.asString(""));
    }

    private List<String> parsePointerSegments(String pointer) {
        String trimmed = pointer.trim();
        if (trimmed.isEmpty() || "/".equals(trimmed)) {
            return List.of();
        }

        if (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }

        String[] parts = trimmed.split("/", -1);
        List<String> segments = new ArrayList<>(parts.length);
        for (String part : parts) {
            segments.add(part.replace("~1", "/").replace("~0", "~"));
        }

        return segments;
    }

    private int parseArrayIndex(String token, int size, boolean allowEnd) {
        try {
            int idx = Integer.parseInt(token);
            if (idx < 0) return -1;
            if (allowEnd ? idx > size : idx >= size) return -1;

            return idx;
        } catch (NumberFormatException _) {
            return -1;
        }
    }

    public record PatchOp(String file, String op, String path, @Nullable JsonNode value) {
    }

    public record SessionResult(
            boolean success,
            @Nullable String sessionId,
            @Nullable String url,
            @Nullable String authMode,
            @Nullable Integer trialRemaining,
            @Nullable Integer trialLimit,
            @Nullable String errorCode,
            @Nullable String errorMessage
    ) {
        public static SessionResult ok(String sessionId, String url, String authMode, @Nullable Integer trialRemaining, @Nullable Integer trialLimit) {
            return new SessionResult(true, sessionId, url, authMode, trialRemaining, trialLimit, null, null);
        }

        public static SessionResult error(String errorCode, String errorMessage) {
            return new SessionResult(false, null, null, null, null, null, errorCode, errorMessage);
        }
    }

    public record FetchPatchResult(
            boolean success,
            List<PatchOp> operations,
            @Nullable String authMode,
            @Nullable Integer trialRemaining,
            @Nullable Integer trialLimit,
            @Nullable String errorCode,
            @Nullable String errorMessage
    ) {
        public static FetchPatchResult ok(List<PatchOp> operations, String authMode, @Nullable Integer trialRemaining, @Nullable Integer trialLimit) {
            return new FetchPatchResult(true, operations, authMode, trialRemaining, trialLimit, null, null);
        }

        public static FetchPatchResult error(String errorCode, String errorMessage) {
            return new FetchPatchResult(false, List.of(), null, null, null, errorCode, errorMessage);
        }
    }

}
