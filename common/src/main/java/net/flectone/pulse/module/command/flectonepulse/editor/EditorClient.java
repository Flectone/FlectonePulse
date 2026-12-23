package net.flectone.pulse.module.command.flectonepulse.editor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.command.flectonepulse.editor.model.EditorPatchResult;
import net.flectone.pulse.module.command.flectonepulse.editor.model.EditorSessionResult;
import net.flectone.pulse.module.command.flectonepulse.editor.model.PatchOperation;
import net.flectone.pulse.util.WebUtil;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class EditorClient {

    public static final String DEFAULT_BASE_URL = "https://flectone.net";
    private static final String API_PATH_PREFIX = "/api/pulse/editor";

    private final FileFacade fileFacade;
    private final HttpClient httpClient;
    private final @Named("defaultMapper") ObjectMapper jsonMapper;
    private final FLogger fLogger;

    public EditorSessionResult createSession(ObjectNode payload) {
        try {
            byte[] compressed = gzip(jsonMapper.writeValueAsBytes(payload));
            HttpRequest request = newRequestBuilder(URI.create(resolveApiBaseUrl() + "/sessions"))
                    .header("Content-Encoding", "gzip")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(compressed))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode body = parseJsonSafe(response.body());

            if (response.statusCode() == 201 || response.statusCode() == 200) {
                String sessionId = body.path("sessionId").asString("");
                String url = body.path("url").asString("");
                if (url.isEmpty()) {
                    return EditorSessionResult.error("INVALID_RESPONSE", "Empty editor URL returned by server");
                }

                String authMode = body.path("authMode").asString("TRIAL");
                Integer trialRemaining = body.hasNonNull("trialRemaining") ? body.get("trialRemaining").asInt() : null;
                Integer trialLimit = body.hasNonNull("trialLimit") ? body.get("trialLimit").asInt() : null;

                return EditorSessionResult.ok(sessionId, url, authMode, trialRemaining, trialLimit);
            }

            return EditorSessionResult.error(extractErrorCode(body, response.statusCode()), extractErrorMessage(body, response.statusCode()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return EditorSessionResult.error("INTERRUPTED", "Request interrupted");
        } catch (Exception e) {
            fLogger.warning(e);
            return EditorSessionResult.error("NETWORK_ERROR", StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    public EditorPatchResult fetchPatch(String rawCode, String serverUuid) {
        if (StringUtils.isBlank(rawCode)) {
            return EditorPatchResult.error("EMPTY_CODE", "Apply code is required");
        }

        try {
            String encodedCode = URLEncoder.encode(rawCode.trim(), StandardCharsets.UTF_8);
            ObjectNode payload = jsonMapper.createObjectNode();
            payload.put("serverUuid", serverUuid);

            HttpRequest request = newRequestBuilder(URI.create(resolveApiBaseUrl() + "/apply/" + encodedCode))
                    .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode body = parseJsonSafe(response.body());

            if (response.statusCode() == 200) {
                JsonNode opsNode = body.path("operations");
                if (!opsNode.isArray()) {
                    return EditorPatchResult.error("INVALID_RESPONSE", "Malformed patch operations");
                }

                List<PatchOperation> operations = parseOperations(opsNode);
                Map<String, String> images = parseImages(body.path("images"));
                String authMode = body.path("authMode").asString("TRIAL");
                Integer trialRemaining = body.hasNonNull("trialRemaining") ? body.get("trialRemaining").asInt() : null;
                Integer trialLimit = body.hasNonNull("trialLimit") ? body.get("trialLimit").asInt() : null;

                return EditorPatchResult.ok(operations, images, authMode, trialRemaining, trialLimit);
            }

            return EditorPatchResult.error(extractErrorCode(body, response.statusCode()), extractErrorMessage(body, response.statusCode()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return EditorPatchResult.error("INTERRUPTED", "Request interrupted");
        } catch (Exception e) {
            fLogger.warning(e);
            return EditorPatchResult.error("NETWORK_ERROR", StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    private List<PatchOperation> parseOperations(JsonNode opsNode) {
        List<PatchOperation> operations = new ArrayList<>();
        for (JsonNode opNode : opsNode) {
            String file = opNode.path("file").asString("");
            String op = opNode.path("op").asString("");
            String path = opNode.path("path").asString("");
            JsonNode value = opNode.has("value") ? opNode.get("value") : null;

            if (!file.isEmpty() && !op.isEmpty() && !path.isEmpty()) {
                operations.add(new PatchOperation(file, op, path, value));
            }
        }

        return operations;
    }

    private Map<String, String> parseImages(JsonNode imagesNode) {
        Map<String, String> images = new LinkedHashMap<>();
        if (imagesNode instanceof ObjectNode imgObj) {
            for (Map.Entry<String, JsonNode> entry : imgObj.properties()) {
                if (entry.getValue().isString()) {
                    images.put(entry.getKey(), entry.getValue().asString(""));
                }
            }
        }

        return images;
    }

    private String resolveApiBaseUrl() {
        String configured = fileFacade.command().flectonepulse().editor().url();
        String base = StringUtils.isNotBlank(configured) ? configured.trim() : DEFAULT_BASE_URL;

        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }

        return base.endsWith(API_PATH_PREFIX) ? base : base + API_PATH_PREFIX;
    }

    private HttpRequest.Builder newRequestBuilder(URI uri) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(uri)
                .header("Content-Type", "application/json")
                .header("User-Agent", WebUtil.USER_AGENT)
                .timeout(WebUtil.REQUEST_TIMEOUT);

        if ("http".equalsIgnoreCase(uri.getScheme())) {
            builder.version(HttpClient.Version.HTTP_1_1);
        }

        String token = fileFacade.command().flectonepulse().editor().token();
        if (StringUtils.isNotBlank(token)) {
            builder.header("Authorization", "Bearer " + token.trim());
        }

        return builder;
    }

    private byte[] gzip(byte[] input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzipOut = new GZIPOutputStream(out)) {
            gzipOut.write(input);
        }

        return out.toByteArray();
    }

    private JsonNode parseJsonSafe(@Nullable String body) {
        if (StringUtils.isBlank(body)) return jsonMapper.createObjectNode();

        try {
            return jsonMapper.readTree(body);
        } catch (Exception _) {
            return jsonMapper.createObjectNode();
        }
    }

    private String extractErrorCode(JsonNode body, int statusCode) {
        String code = body.path("code").asString("");
        return !code.isEmpty() ? code : "HTTP_" + statusCode;
    }

    private String extractErrorMessage(JsonNode body, int statusCode) {
        String error = body.path("error").asString("");
        if (!error.isEmpty()) return error;

        String message = body.path("message").asString("");
        return !message.isEmpty() ? message : "HTTP " + statusCode;
    }

}
