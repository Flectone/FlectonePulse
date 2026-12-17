package net.flectone.pulse.platform.sender;

import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.model.dto.MetricsDTO;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MetricsSenderImpl implements MetricsSender {

    private static final String FLECTONEPULSE_API_URL = "https://flectone.net/api/pulse/metrics";

    private final Gson gson;

    @Override
    public void sendMetrics(MetricsDTO metrics) {
        HttpURLConnection connection = null;
        try {
            String jsonData = gson.toJson(metrics);

            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            try (GZIPOutputStream gzipOS = new GZIPOutputStream(byteArrayOutputStream)) {
                gzipOS.write(jsonData.getBytes(StandardCharsets.UTF_8));
            }

            byte[] compressed = byteArrayOutputStream.toByteArray();

            URL url = new URI(FLECTONEPULSE_API_URL).toURL();
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("Content-Length", String.valueOf(compressed.length));
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Content-Encoding", "gzip");
            connection.setDoOutput(true);

            try (OutputStream os = connection.getOutputStream()) {
                os.write(compressed);
            }

            connection.getResponseCode();

        } catch (Exception _) {
            // ignore errors
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

}