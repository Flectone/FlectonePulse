package net.flectone.pulse.util;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileWriter;
import net.flectone.pulse.logging.FLogger;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class WebUtilImpl implements WebUtil {

    private final FLogger fLogger;

    @Override
    public int downloadFile(String fileUrl, Path outputPath, boolean warn404) {
        HttpURLConnection connection = null;
        Path tempPath = outputPath.resolveSibling(outputPath.getFileName() + ".tmp");
        try {
            connection = createConnection(fileUrl);
            int responseCode = connection.getResponseCode();

            if (responseCode == HttpURLConnection.HTTP_OK) {
                fLogger.info("Downloading %s", fileUrl);

                Path parent = outputPath.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }

                try (InputStream inputStream = connection.getInputStream()) {
                    Files.copy(inputStream, tempPath, StandardCopyOption.REPLACE_EXISTING);
                }

                Files.move(tempPath, outputPath, StandardCopyOption.REPLACE_EXISTING);
                outputPath.toFile().setLastModified(FileWriter.LAST_MODIFIED_TIME);

            } else {
                try (InputStream errorStream = connection.getErrorStream()) {
                    // close error stream to release resources
                }

                if (responseCode == HttpURLConnection.HTTP_NOT_FOUND && warn404 || responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
                    fLogger.warning("Failed to download %s. HTTP response: %s - %s", outputPath.getFileName(), responseCode, fileUrl);
                }
            }

            return responseCode;
        } catch (IOException _) {
            try {
                Files.deleteIfExists(tempPath);
            } catch (IOException _) {
                // ignore cleanup error
            }

            fLogger.warning("Failed to download %s file", outputPath.getFileName());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }

        return -1;
    }

    @Override
    public HttpURLConnection createConnection(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        return connection;
    }

}
