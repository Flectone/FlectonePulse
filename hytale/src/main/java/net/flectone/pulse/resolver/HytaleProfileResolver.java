package net.flectone.pulse.resolver;

import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.util.WebUtil;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class HytaleProfileResolver extends ProfileResolverImpl {

    private static final String HYTALE_API = "https://playerdb.co/api/player/hytale/";

    private final HttpClient httpClient;
    private final FLogger fLogger;
    private final Gson gson;

    @NonNull
    @Override
    public String resolveOnlineName(@NonNull UUID uuid) {
        String url = HYTALE_API + uuid;
        return fetchProfile(url).map(PlayerData::username).orElse("");
    }

    @Nullable
    @Override
    public UUID resolveOnlineUUID(@NonNull String username) {
        String url = HYTALE_API + URLEncoder.encode(username, StandardCharsets.UTF_8);
        return fetchProfile(url).map(PlayerData::id).orElse(null);
    }

    @NonNull
    @Override
    public UUID resolveOfflineUUID(@NonNull String name) {
        // not correct for hytale
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private Optional<PlayerData> fetchProfile(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .header("User-Agent", WebUtil.USER_AGENT)
                    .uri(URI.create(url))
                    .timeout(WebUtil.REQUEST_TIMEOUT)
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                return Optional.of(gson.fromJson(response.body(), ApiResponse.class))
                        .filter(resp -> "player.found".equals(resp.code()))
                        .map(resp -> resp.data().player());
            }
        } catch (Exception e) {
            fLogger.warning(e);
        }

        return Optional.empty();
    }

    private record ApiResponse(
            String code,
            String message,
            ApiData data,
            boolean success
    ) {}

    private record ApiData(
            PlayerData player
    ) {}

    private record PlayerData(
            UUID id,
            String username
    ) {}
}