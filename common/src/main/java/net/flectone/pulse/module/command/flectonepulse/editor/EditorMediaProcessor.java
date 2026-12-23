package net.flectone.pulse.module.command.flectonepulse.editor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.command.flectonepulse.editor.model.SessionMedia;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class EditorMediaProcessor {

    private static final int MAX_MEDIA_BYTES = 6 * 1024 * 1024;
    private static final String PNG_DATA_URI_PREFIX = "data:image/png;base64,";
    private static final Pattern SAFE_PNG_NAME = Pattern.compile("^[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,63}\\.[pP][nN][gG]$");
    private static final Pattern SAFE_JSON_NAME = Pattern.compile("^[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,63}\\.[jJ][sS][oO][nN]$");

    private final FileFacade fileFacade;
    private final @Named("defaultMapper") ObjectMapper jsonMapper;
    private final @Named("imagePath") Path imagePath;
    private final FLogger fLogger;

    public SessionMedia collect() {
        ObjectNode imagesNode = jsonMapper.createObjectNode();
        ObjectNode texturesNode = jsonMapper.createObjectNode();
        if (!Files.isDirectory(imagePath)) return new SessionMedia(imagesNode, texturesNode);

        List<Path> files = listRegularFiles();
        if (files.isEmpty()) return new SessionMedia(imagesNode, texturesNode);

        Set<String> jsonBaseNames = new HashSet<>();
        long totalTextureBytes = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (!isSafeFileName(name, SAFE_JSON_NAME)) continue;

            long size = fileSizeSafe(file);
            if (size <= 0 || totalTextureBytes + size > MAX_MEDIA_BYTES) continue;

            ObjectNode texture = readTextureJson(file);
            if (texture == null) continue;

            texturesNode.set(name, texture);
            jsonBaseNames.add(stripExtension(name).toLowerCase(Locale.ROOT));
            totalTextureBytes += size;
        }

        Set<String> requiredIcons = collectRequiredIconNames();
        long totalImageBytes = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (!isSafeFileName(name, SAFE_PNG_NAME)) continue;

            String baseLower = stripExtension(name).toLowerCase(Locale.ROOT);
            if (jsonBaseNames.contains(baseLower) && !requiredIcons.contains(name.toLowerCase(Locale.ROOT))) {
                continue;
            }

            long size = fileSizeSafe(file);
            if (size <= 0 || totalImageBytes + size > MAX_MEDIA_BYTES) continue;

            String dataUri = readPngAsDataUri(file);
            if (dataUri != null) {
                imagesNode.put(name, dataUri);
                totalImageBytes += size;
            }
        }

        return new SessionMedia(imagesNode, texturesNode);
    }

    public int saveImages(Map<String, String> images) throws IOException {
        if (images.isEmpty()) return 0;

        Files.createDirectories(imagePath);

        int saved = 0;
        for (Map.Entry<String, String> entry : images.entrySet()) {
            Path target = resolveSafePngPath(entry.getKey());
            if (target == null || StringUtils.isBlank(entry.getValue())) continue;

            String raw = entry.getValue().trim();
            String base64 = raw.startsWith(PNG_DATA_URI_PREFIX) ? raw.substring(PNG_DATA_URI_PREFIX.length()).trim() : raw;
            if (base64.isEmpty()) continue;

            try {
                byte[] bytes = Base64.getDecoder().decode(base64);
                if (bytes.length == 0) continue;

                Files.write(target, bytes);
                saved++;
            } catch (IllegalArgumentException e) {
                fLogger.warning(e);
            }
        }

        return saved;
    }

    public @Nullable Path resolveSafePngPath(@Nullable String fileName) {
        if (StringUtils.isBlank(fileName)) return null;

        String trimmed = fileName.trim();
        if (!isSafeFileName(trimmed, SAFE_PNG_NAME)) return null;

        Path root = imagePath.toAbsolutePath().normalize();
        Path resolved = root.resolve(trimmed).normalize();
        if (!resolved.startsWith(root) || !root.equals(resolved.getParent())) return null;

        return resolved;
    }

    private boolean isSafeFileName(String name, Pattern pattern) {
        return !name.contains("..") && pattern.matcher(name).matches();
    }

    private long fileSizeSafe(Path file) {
        try {
            return Files.size(file);
        } catch (IOException _) {
            return -1;
        }
    }

    private List<Path> listRegularFiles() {
        try (Stream<Path> stream = Files.list(imagePath)) {
            return stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            fLogger.warning(e);
            return List.of();
        }
    }

    private Set<String> collectRequiredIconNames() {
        Set<String> icons = new HashSet<>();
        icons.add("maintenance.png");

        for (String name : fileFacade.message().status().icon().values()) {
            if (StringUtils.isNotBlank(name)) {
                icons.add(name.trim().toLowerCase(Locale.ROOT));
            }
        }

        return icons;
    }

    private @Nullable ObjectNode readTextureJson(Path file) {
        try {
            JsonNode parsed = jsonMapper.readTree(Files.readString(file, StandardCharsets.UTF_8));
            if (!(parsed instanceof ObjectNode objectNode)) return null;

            JsonNode frames = objectNode.path("frames");
            if (!frames.isArray() || frames.isEmpty()) return null;

            for (JsonNode frame : frames) {
                if (!frame.isObject() || !frame.path("x").isNumber() || !frame.path("y").isNumber() || !frame.path("value").isString()) {
                    return null;
                }
            }

            return objectNode;
        } catch (Exception _) {
            return null;
        }
    }

    private @Nullable String readPngAsDataUri(Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length == 0) return null;

            return PNG_DATA_URI_PREFIX + Base64.getEncoder().encodeToString(bytes);
        } catch (IOException e) {
            fLogger.warning(e);
            return null;
        }
    }

    private String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot != -1 ? fileName.substring(0, dot) : fileName;
    }

}
