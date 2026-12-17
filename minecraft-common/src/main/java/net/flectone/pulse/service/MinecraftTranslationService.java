package net.flectone.pulse.service;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.util.WebUtil;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftTranslationService implements TranslationService {

    private static final String GITHUB_TRANSLATION_API = "https://raw.githubusercontent.com/InventivetalentDev/minecraft-assets/<version>/assets/minecraft/lang/<language>";

    private final Map<String, String> translations = new ConcurrentHashMap<>();
    private final @Named("defaultMapper") ObjectMapper objectMapper;
    private final @Named("minecraftPath") Path minecraftPath;
    private final MinecraftPacketProvider packetProvider;
    private final FileFacade fileFacade;
    private final WebUtil webUtil;
    private final FLogger fLogger;
    private final TaskScheduler taskScheduler;

    private String lastLanguage;
    private Translator translator;

    @Override
    public void reload() {
        taskScheduler.runAsync(ModuleName.MODULE, () -> {
            String newLanguage = getLastLanguage();
            if (newLanguage.equals(lastLanguage) && !translations.isEmpty()) return;

            lastLanguage = newLanguage;
            translations.clear();

            if (downloadLocalizationFile(lastLanguage)) {
                loadTranslations();
                initGlobalTranslator();
            }

        });
    }

    @Override
    public void initGlobalTranslator() {
        if (translator != null) {
            GlobalTranslator.translator().removeSource(translator);
        }

        translator = new FlectoneTranslator(translations);

        GlobalTranslator.translator().addSource(translator);
    }

    @Override
    public void onDisable() {
        if (translator == null) return;

        GlobalTranslator.translator().removeSource(translator);
        translator = null;
    }

    public boolean downloadLocalizationFile(String language) {
        boolean isModern = detectModernVersion();
        Path outputPath = resolveLocalizationFile(isModern);
        if (Files.exists(outputPath)
                // check file without Internet connection
                || Files.exists(resolveLocalizationFile(true))) return true;

        String formattedLanguage = isModern ? language : formatLegacyLanguage(language);
        if (formattedLanguage == null) return false;

        String extension = isModern ? ".json" : ".lang";
        String version = getVersion();

        return webUtil.downloadFile(buildLocalizationUrl(version, formattedLanguage, extension), outputPath, true) == HttpURLConnection.HTTP_OK;
    }

    public void loadTranslations() {
        boolean isModern = false;

        Path localizationFile = resolveLocalizationFile(true);
        if (Files.exists(localizationFile)) {
            isModern = true;
        } else {
            localizationFile = resolveLocalizationFile(false);
            if (!Files.exists(localizationFile)) return;
        }

        try {
            Map<String, String> loadedTranslations = isModern
                    ? loadJsonTranslations(localizationFile)
                    : loadLegacyTranslations(localizationFile);

            translations.putAll(loadedTranslations);
            fLogger.info("[+] Loaded translation: %s", localizationFile.getFileName());
        } catch (Exception _) {
            fLogger.warning("Failed to load translations");
        }
    }

    private String getLastLanguage() {
        return fileFacade.config().language().type().toLowerCase(Locale.ROOT);
    }

    private String getVersion() {
        return packetProvider.getServerVersion().getReleaseName();
    }

    private Path resolveLocalizationFile(boolean isModern) {
        String extension = isModern ? ".json" : ".lang";
        return minecraftPath
                .resolve(getVersion())
                .resolve("lang")
                .resolve(lastLanguage + extension);
    }

    private Map<String, String> loadJsonTranslations(Path file) {
        return objectMapper.readValue(file, new TypeReference<>() {});
    }

    private Map<String, String> loadLegacyTranslations(Path file) throws IOException {
        Map<String, String> result = new HashMap<>();
        Files.readAllLines(file).forEach(line -> {
            String[] parts = line.split("=", 2);
            if (parts.length == 2) {
                result.put(parts[0], parts[1]);
            }
        });

        return result;
    }

    private String buildLocalizationUrl(String version, String language, String extension) {
        return StringUtils.replaceEach(
                GITHUB_TRANSLATION_API + extension,
                new String[]{"<version>", "<language>"},
                new String[]{version, language}
        );
    }

    private boolean detectModernVersion() {
        HttpURLConnection connection = null;
        try {
            String url = buildLocalizationUrl(getVersion(), "en_us", ".json");
            connection = webUtil.createConnection(url);
            return connection.getResponseCode() == HttpURLConnection.HTTP_OK;
        } catch (IOException _) {
            // legacy version
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private String formatLegacyLanguage(String language) {
        String[] parts = language.split("_");
        if (parts.length != 2) return null;
        return parts[0] + "_" + (packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_11) ? parts[1].toLowerCase(Locale.ROOT) : parts[1].toUpperCase(Locale.ROOT));
    }

    private record FlectoneTranslator(Map<String, String> translations) implements Translator {

        @Override
        public @NonNull Key name() {
            return Key.key("flectonepulse:translation");
        }

        @Override
        public @Nullable MessageFormat translate(final @NonNull String key, final @NonNull Locale locale) {
            String translated = translations.get(key);
            if (translated == null) return null;

            return new MessageFormat(translated, locale);
        }

        @Override
        public @Nullable Component translate(@NonNull TranslatableComponent component, @NonNull Locale locale) {
            String translated = translations.get(component.key());
            if (translated == null) return null;

            return Component.text(translated).mergeStyle(component);
        }

    }
}
