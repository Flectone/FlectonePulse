package net.flectone.pulse.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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

    private final Map<String, String> translations = new ConcurrentHashMap<>();
    private final @Named("defaultMapper") ObjectMapper objectMapper;
    private final @Named("minecraftPath") Path minecraftPath;
    private final MinecraftPacketProvider packetProvider;
    private final FileFacade fileFacade;
    private final MojangAssetService mojangAssetService;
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
        if (Files.exists(resolveLocalizationFile(true)) || Files.exists(resolveLocalizationFile(false))) {
            return true;
        }

        return mojangAssetService.downloadTranslation(getVersion(), language, resolveLangFolder()) != null;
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

    private Path resolveLangFolder() {
        return minecraftPath.resolve(getVersion()).resolve("lang");
    }

    private Path resolveLocalizationFile(boolean isModern) {
        String extension = isModern ? ".json" : ".lang";
        return resolveLangFolder().resolve(lastLanguage + extension);
    }

    private Map<String, String> loadJsonTranslations(Path file) {
        return objectMapper.readValue(file, new TypeReference<>() {});
    }

    private Map<String, String> loadLegacyTranslations(Path file) throws IOException {
        Map<String, String> result = new HashMap<>();
        Files.readAllLines(file, StandardCharsets.UTF_8).forEach(line -> {
            String[] parts = line.split("=", 2);
            if (parts.length == 2) {
                result.put(parts[0], parts[1]);
            }
        });

        return result;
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
