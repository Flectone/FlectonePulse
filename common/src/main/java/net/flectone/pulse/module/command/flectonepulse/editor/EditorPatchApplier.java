package net.flectone.pulse.module.command.flectonepulse.editor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.constant.FilePath;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProvider;
import net.flectone.pulse.module.command.flectonepulse.editor.model.PatchOperation;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class EditorPatchApplier {

    public static final String SECRET_SENTINEL = "__FP_SECRET_UNCHANGED__";

    private static final String LOCALIZATIONS_PREFIX = "localizations/";
    private static final Pattern SAFE_LOCALE_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{2,32}$");
    private static final Set<String> SECRET_KEYS = Set.of("password", "token", "auth_key", "client_secret", "webhook_secret", "mineskin_api_key");

    private final FileFacade fileFacade;
    private final FilePathProvider filePathProvider;
    private final ObjectMapper yamlMapper;
    private final @Named("defaultMapper") ObjectMapper jsonMapper;
    private final @Named("projectPath") Path projectPath;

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

    public int applyOperations(List<PatchOperation> operations) throws IOException {
        Map<String, List<PatchOperation>> byFile = new LinkedHashMap<>();
        for (PatchOperation op : operations) {
            byFile.computeIfAbsent(op.file(), _ -> new ArrayList<>()).add(op);
        }

        int appliedCount = 0;
        for (Map.Entry<String, List<PatchOperation>> entry : byFile.entrySet()) {
            String fileKey = entry.getKey();
            Path targetFile = resolveTargetFile(fileKey);
            ObjectNode root = readYamlObject(targetFile);

            boolean fileChanged = false;
            boolean deleteFile = false;

            for (PatchOperation op : entry.getValue()) {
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
                    fileChanged = true;
                    appliedCount++;
                }
            }

            if (deleteFile) {
                Files.deleteIfExists(targetFile);
            } else if (fileChanged) {
                if (targetFile.getParent() != null) {
                    Files.createDirectories(targetFile.getParent());
                }

                Files.writeString(targetFile, yamlMapper.writeValueAsString(root), StandardCharsets.UTF_8);
            }
        }

        return appliedCount;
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
            default -> resolveLocalizationFile(normalizedKey, fileKey);
        };
    }

    private Path resolveLocalizationFile(String normalizedKey, String originalKey) throws IOException {
        if (!normalizedKey.startsWith(LOCALIZATIONS_PREFIX)) {
            throw new IOException("Unsupported patch target file: " + originalKey);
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
            throw new IOException("Path traversal detected: " + originalKey);
        }

        return resolved;
    }

    private JsonNode redactSecrets(@Nullable JsonNode node) {
        if (node == null || node.isNull()) return NullNode.getInstance();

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

    private boolean applySingleOperation(ObjectNode root, PatchOperation patchOp) {
        List<String> segments = parsePointerSegments(patchOp.path());
        if (segments.isEmpty()) return false;

        String opType = patchOp.op().toLowerCase(Locale.ROOT);
        JsonNode current = root;

        for (int i = 0; i < segments.size() - 1; i++) {
            String segment = segments.get(i);
            if (current instanceof ObjectNode obj) {
                JsonNode next = obj.get(segment);
                if (next == null || next.isNull()) {
                    if ("remove".equals(opType)) return false;

                    ObjectNode created = yamlMapper.createObjectNode();
                    obj.set(segment, created);
                    current = created;
                } else {
                    current = next;
                }
            } else if (current instanceof ArrayNode arr) {
                int idx = parseArrayIndex(segment, arr.size(), false);
                if (idx < 0) return false;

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
                    if (idx < 0) yield false;

                    arr.insert(idx, valueNode);
                    yield true;
                }
                case "replace" -> {
                    int idx = parseArrayIndex(leaf, arr.size(), false);
                    if (idx < 0) yield false;

                    arr.set(idx, valueNode);
                    yield true;
                }
                case "remove" -> {
                    int idx = parseArrayIndex(leaf, arr.size(), false);
                    if (idx < 0) yield false;

                    arr.remove(idx);
                    yield true;
                }
                default -> false;
            };
        }

        return false;
    }

    private ObjectNode readYamlObject(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return yamlMapper.createObjectNode();

        String raw = Files.readString(path, StandardCharsets.UTF_8);
        if (raw.isBlank()) return yamlMapper.createObjectNode();

        JsonNode parsed = yamlMapper.readTree(raw);
        return parsed instanceof ObjectNode objectNode ? objectNode : yamlMapper.createObjectNode();
    }

    private boolean isSecretSentinel(@Nullable JsonNode value) {
        return value != null && value.isString() && SECRET_SENTINEL.equals(value.asString(""));
    }

    private List<String> parsePointerSegments(String pointer) {
        String trimmed = pointer.trim();
        if (trimmed.isEmpty() || "/".equals(trimmed)) return List.of();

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

}
