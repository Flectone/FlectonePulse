package net.flectone.pulse.platform.registry;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.AddonInitializer;
import net.flectone.pulse.config.*;
import net.flectone.pulse.constant.AddonFileTarget;
import net.flectone.pulse.constant.DefaultLocalization;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.exception.FileLoadException;
import net.flectone.pulse.file.AddonFileProcessor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProvider;
import net.flectone.pulse.file.FileWriter;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.file.FilePack;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.node.ObjectNode;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLConnection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class AddonConfigRegistryImpl implements AddonConfigRegistry, AddonFileProcessor {

    private final ObjectMapper yamlMapper;
    private final FLogger fLogger;
    private final FilePathProvider filePathProvider;
    private final LazyInstance<FileFacade> fileFacade;
    private final LazyInstance<FileWriter> fileWriter;
    private final LazyInstance<SocialService> socialService;

    private final Map<AddonFileTarget, Map<String, ConfigEntry<?>>> configs = new ConcurrentHashMap<>();
    private final Map<String, LocalizationEntry<?>> localizations = new ConcurrentHashMap<>();
    private final AtomicBoolean ready = new AtomicBoolean(false);

    @Override
    public <T> @NonNull AddonConfig<T> register(@NonNull AddonFileTarget target,
                                                @NonNull String key,
                                                @NonNull Class<T> type,
                                                @NonNull T defaultValue,
                                                @Nullable String description) {
        validateKey(key);

        Map<String, ConfigEntry<?>> entries = configs.computeIfAbsent(target, _ -> new ConcurrentHashMap<>());
        ConfigEntry<?> existing = entries.get(key);
        if (existing != null && existing.type != type) {
            throw new IllegalArgumentException("Addon config key '" + key + "' is already registered for " + target.getPath() + " with type " + existing.type.getName());
        }

        ConfigEntry<T> entry = new ConfigEntry<>(this, target, key, type, defaultValue, description, new AtomicReference<>(defaultValue));
        entries.put(key, entry);

        if (ready.get()) {
            updateAndSaveConfig(target, entry);
        } else {
            loadFromCurrentFile(target, entry);
        }

        return entry;
    }

    @Override
    public <T> @NonNull AddonLocalization<T> registerLocalization(@NonNull String key,
                                                                  @NonNull Class<T> type,
                                                                  @NonNull Map<String, T> defaultsByLocale,
                                                                  @Nullable String description) {
        validateKey(key);
        if (defaultsByLocale.isEmpty()) {
            throw new IllegalArgumentException("Addon localization defaults must not be empty for key '" + key + "'");
        }

        LocalizationEntry<?> existing = localizations.get(key);
        if (existing != null && existing.type != type) {
            throw new IllegalArgumentException("Addon localization key '" + key + "' is already registered with type " + existing.type.getName());
        }

        Map<String, T> normalizedDefaults = new LinkedHashMap<>(defaultsByLocale.size());
        for (Map.Entry<String, T> localeEntry : defaultsByLocale.entrySet()) {
            normalizedDefaults.put(localeEntry.getKey().toLowerCase(Locale.ROOT), localeEntry.getValue());
        }

        Map<String, T> defaultsCopy = Map.copyOf(normalizedDefaults);
        LocalizationEntry<T> entry = new LocalizationEntry<>(this, key, type, defaultsCopy, description, new AtomicReference<>(defaultsCopy));
        localizations.put(key, entry);

        if (ready.get()) {
            updateAndSaveLocalization(entry);
        } else {
            loadFromCurrentLocalizations(entry);
        }

        return entry;
    }

    @Override
    public <T> @NonNull AddonConfig<T> registerResource(@NonNull AddonFileTarget target,
                                                        @NonNull String key,
                                                        @NonNull Class<T> type,
                                                        @NonNull String resourcePath,
                                                        @Nullable String description) {
        return register(target, key, type, loadResource(type, resourcePath), description);
    }

    @Override
    public <T> @NonNull AddonLocalization<T> registerLocalizationResources(@NonNull String key,
                                                                           @NonNull Class<T> type,
                                                                           @NonNull Map<String, String> resourcePathsByLocale,
                                                                           @Nullable String description) {
        if (resourcePathsByLocale.isEmpty()) {
            throw new IllegalArgumentException("Addon localization resources must not be empty for key '" + key + "'");
        }

        Map<String, T> defaultsByLocale = new LinkedHashMap<>(resourcePathsByLocale.size());
        for (Map.Entry<String, String> entry : resourcePathsByLocale.entrySet()) {
            defaultsByLocale.put(entry.getKey(), loadResource(type, entry.getValue()));
        }

        return registerLocalization(key, type, defaultsByLocale, description);
    }

    @Override
    public void unregister(@NonNull AddonFileTarget target, @NonNull String key) {
        Map<String, ConfigEntry<?>> entries = configs.get(target);
        if (entries != null) {
            entries.remove(key);
        }
    }

    @Override
    public void unregisterLocalization(@NonNull String key) {
        localizations.remove(key);
    }

    @Override
    public @NonNull FilePack mergeAddons(@NonNull FilePack files) {
        if (configs.isEmpty() && localizations.isEmpty()) return files;

        FilePack updated = files;
        for (Map.Entry<AddonFileTarget, Map<String, ConfigEntry<?>>> entry : configs.entrySet()) {
            updated = mergeConfigs(updated, entry.getKey(), entry.getValue());
        }

        if (!localizations.isEmpty()) {
            updated = mergeLocalizations(updated);
        }

        return updated;
    }

    @Override
    public void initialize() {
        ready.set(true);
        if (configs.isEmpty() && localizations.isEmpty()) return;

        FileFacade facade = fileFacade.get();
        Set<AddonFileTarget> changedTargets = new LinkedHashSet<>();
        Set<String> changedLocales = new LinkedHashSet<>();

        facade.updateFilePack(files -> {
            FilePack updated = files;
            for (Map.Entry<AddonFileTarget, Map<String, ConfigEntry<?>>> entry : configs.entrySet()) {
                AddonFileTarget target = entry.getKey();
                Map<String, Object> before = getAddons(updated, target);
                updated = mergeConfigs(updated, target, entry.getValue());
                if (!isSameYaml(before, getAddons(updated, target))) {
                    changedTargets.add(target);
                }
            }

            if (!localizations.isEmpty()) {
                Map<String, Localization> beforeLocales = updated.localizations();
                updated = mergeLocalizations(updated);
                for (Map.Entry<String, Localization> locEntry : updated.localizations().entrySet()) {
                    Localization before = beforeLocales.get(locEntry.getKey());
                    if (!isSameYaml(before == null ? null : before.addons(), locEntry.getValue().addons())) {
                        changedLocales.add(locEntry.getKey());
                    }
                }
            }

            return updated;
        });

        for (AddonFileTarget target : changedTargets) {
            saveTargetFile(target);
        }

        for (String locale : changedLocales) {
            saveLocalizationFile(locale);
        }
    }

    @Override
    public @NonNull List<AddonDescription> getDescriptions(@NonNull Object fileResource) {
        if (configs.isEmpty() && localizations.isEmpty()) return List.of();

        if (fileResource instanceof Localization) {
            List<AddonDescription> descriptions = new ArrayList<>(localizations.size());
            for (LocalizationEntry<?> entry : localizations.values()) {
                descriptions.add(new AddonDescription("addons." + entry.key, entry.type, entry.description));
            }

            return descriptions;
        }

        AddonFileTarget target = getTarget(fileResource);
        if (target == null) return List.of();

        Map<String, ConfigEntry<?>> entries = configs.get(target);
        if (entries == null || entries.isEmpty()) return List.of();

        List<AddonDescription> descriptions = new ArrayList<>(entries.size());
        for (ConfigEntry<?> entry : entries.values()) {
            descriptions.add(new AddonDescription("addons." + entry.key, entry.type, entry.description));
        }

        return descriptions;
    }

    private FilePack mergeConfigs(@NonNull FilePack files, @NonNull AddonFileTarget target, @NonNull Map<String, ConfigEntry<?>> entries) {
        if (entries.isEmpty()) return files;

        Map<String, Object> existing = getAddons(files, target);
        Map<String, Object> sorted = existing == null ? new TreeMap<>() : new TreeMap<>(existing);

        for (ConfigEntry<?> entry : entries.values()) {
            mergeConfig(entry, sorted, target.getPath());
        }

        return setAddons(files, target, sorted);
    }

    private FilePack mergeLocalizations(@NonNull FilePack files) {
        Map<String, Localization> updatedLocales = new LinkedHashMap<>(files.localizations().size());
        Map<LocalizationEntry<?>, Map<String, Object>> perEntry = new LinkedHashMap<>(localizations.size());

        for (LocalizationEntry<?> entry : localizations.values()) {
            perEntry.put(entry, new LinkedHashMap<>());
        }

        for (Map.Entry<String, Localization> locEntry : files.localizations().entrySet()) {
            String locale = locEntry.getKey();
            Localization localization = locEntry.getValue();
            Map<String, Object> existing = localization.addons();
            Map<String, Object> sorted = existing == null ? new TreeMap<>() : new TreeMap<>(existing);

            for (LocalizationEntry<?> entry : localizations.values()) {
                mergeLocalization(entry, locale, sorted, perEntry.get(entry));
            }

            updatedLocales.put(locale, localization.withAddons(sorted));
        }

        for (Map.Entry<LocalizationEntry<?>, Map<String, Object>> entry : perEntry.entrySet()) {
            entry.getKey().replaceAll(entry.getValue());
        }

        return files.withLocalizations(Map.copyOf(updatedLocales));
    }

    private <T> void mergeLocalization(@NonNull LocalizationEntry<T> entry,
                                       @NonNull String locale,
                                       @NonNull Map<String, Object> targetMap,
                                       @NonNull Map<String, Object> loadedLocales) {
        T parsed = merge(entry.defaultForLocale(locale), targetMap.get(entry.key), entry.type, "localizations/" + locale + ".yml", entry.key);
        targetMap.put(entry.key, parsed);
        loadedLocales.put(locale, parsed);
    }

    private <T> void mergeConfig(@NonNull ConfigEntry<T> entry, @NonNull Map<String, Object> targetMap, @NonNull String path) {
        T parsed = merge(entry.defaultValue, targetMap.get(entry.key), entry.type, path, entry.key);
        entry.value.set(parsed);
        targetMap.put(entry.key, parsed);
    }

    private <T> void loadFromCurrentFile(@NonNull AddonFileTarget target, @NonNull ConfigEntry<T> entry) {
        Map<String, Object> existing = getAddons(fileFacade.get(), target);
        if (existing == null || !existing.containsKey(entry.key)) return;

        T parsed = merge(entry.defaultValue, existing.get(entry.key), entry.type, target.getPath(), entry.key);
        entry.value.set(parsed);
    }

    private <T> void loadFromCurrentLocalizations(@NonNull LocalizationEntry<T> entry) {
        Map<String, Localization> currentLocales = fileFacade.get().localizations();
        if (currentLocales.isEmpty()) return;

        Map<String, T> loaded = new LinkedHashMap<>(currentLocales.size());
        for (Map.Entry<String, Localization> locEntry : currentLocales.entrySet()) {
            String locale = locEntry.getKey();
            Map<String, Object> existing = locEntry.getValue().addons();
            Object raw = existing == null ? null : existing.get(entry.key);
            loaded.put(locale, merge(entry.defaultForLocale(locale), raw, entry.type, "localizations/" + locale + ".yml", entry.key));
        }

        entry.values.set(Map.copyOf(loaded));
    }

    private <T> void updateAndSaveConfig(@NonNull AddonFileTarget target, @NonNull ConfigEntry<T> entry) {
        AtomicBoolean changed = new AtomicBoolean(false);

        fileFacade.get().updateFilePack(files -> {
            Map<String, Object> existing = getAddons(files, target);
            Object rawBefore = existing == null ? null : existing.get(entry.key);

            Map<String, Object> sorted = existing == null ? new TreeMap<>() : new TreeMap<>(existing);
            mergeConfig(entry, sorted, target.getPath());

            if (!isSameYaml(rawBefore, entry.value.get())) {
                changed.set(true);
            }

            return setAddons(files, target, sorted);
        });

        if (changed.get()) {
            saveTargetFile(target);
        }
    }

    private <T> void updateAndSaveLocalization(@NonNull LocalizationEntry<T> entry) {
        Set<String> changedLocales = new LinkedHashSet<>();

        fileFacade.get().updateFilePack(files -> {
            Map<String, Localization> updatedLocales = new LinkedHashMap<>(files.localizations().size());
            Map<String, T> loaded = new LinkedHashMap<>(files.localizations().size());

            for (Map.Entry<String, Localization> locEntry : files.localizations().entrySet()) {
                String locale = locEntry.getKey();
                Localization localization = locEntry.getValue();
                Map<String, Object> existing = localization.addons();
                Object rawBefore = existing == null ? null : existing.get(entry.key);

                Map<String, Object> sorted = existing == null ? new TreeMap<>() : new TreeMap<>(existing);
                T parsed = merge(entry.defaultForLocale(locale), rawBefore, entry.type, "localizations/" + locale + ".yml", entry.key);
                sorted.put(entry.key, parsed);
                loaded.put(locale, parsed);

                if (!isSameYaml(rawBefore, parsed)) {
                    changedLocales.add(locale);
                }

                updatedLocales.put(locale, localization.withAddons(sorted));
            }

            entry.values.set(Map.copyOf(loaded));
            return files.withLocalizations(Map.copyOf(updatedLocales));
        });

        for (String locale : changedLocales) {
            saveLocalizationFile(locale);
        }
    }

    private <T> void saveConfigValue(@NonNull ConfigEntry<T> entry, @NonNull T value) {
        entry.value.set(value);

        fileFacade.get().updateFilePack(files -> {
            Map<String, Object> existing = getAddons(files, entry.target);
            Map<String, Object> sorted = existing == null ? new TreeMap<>() : new TreeMap<>(existing);
            sorted.put(entry.key, value);
            return setAddons(files, entry.target, sorted);
        });

        if (ready.get()) {
            saveTargetFile(entry.target);
        }
    }

    private void saveTargetFile(@NonNull AddonFileTarget target) {
        FileFacade facade = fileFacade.get();
        Object coreFile = switch (target) {
            case COMMAND -> facade.command();
            case CONFIG -> facade.config();
            case INTEGRATION -> facade.integration();
            case MESSAGE -> facade.message();
            case PERMISSION -> facade.permission();
        };

        fileWriter.get().save(filePathProvider.get(coreFile), coreFile, false);
    }

    private void saveLocalizationFile(@NonNull String locale) {
        Localization localization = fileFacade.get().localizations().get(locale);
        if (localization != null) {
            fileWriter.get().save(filePathProvider.get(localization), localization, false);
        }
    }

    private <T> T merge(@NonNull T defaultValue, @Nullable Object userRaw, @NonNull Class<T> type, @NonNull String path, @NonNull String key) {
        ObjectNode defaultNode = toObjectNode(defaultValue);
        JsonNode userNode = userRaw == null ? null : yamlMapper.valueToTree(userRaw);
        ObjectNode merged = deepMerge(defaultNode, userNode, type);

        try {
            T value = yamlMapper.treeToValue(merged, type);
            if (value == null) return defaultValue;

            JsonNode parsedNode = yamlMapper.valueToTree(value);
            if (hasRestorableNulls(defaultNode, parsedNode, type)) {
                ObjectNode repaired = deepMerge(defaultNode, parsedNode, type);
                T repairedValue = yamlMapper.treeToValue(repaired, type);
                return repairedValue == null ? defaultValue : repairedValue;
            }

            return value;
        } catch (Exception e) {
            fLogger.warning("Failed to deserialize addon config 'addons.%s' in %s, using defaults: %s", key, path, e.getMessage());
            return defaultValue;
        }
    }

    private boolean hasRestorableNulls(@NonNull ObjectNode defaults, @Nullable JsonNode parsed, @Nullable Class<?> type) {
        if (!(parsed instanceof ObjectNode parsedObject)) return false;

        Map<String, Class<?>> fieldTypes = type == null ? Map.of() : getFieldTypes(type);

        for (Map.Entry<String, JsonNode> field : defaults.properties()) {
            JsonNode defaultValue = field.getValue();
            if (defaultValue == null || defaultValue.isNull()) continue;

            String name = field.getKey();
            JsonNode parsedValue = parsedObject.get(name);
            if (parsedValue == null || parsedValue.isNull()) return true;

            Class<?> fieldType = fieldTypes.get(name.toLowerCase(Locale.ROOT));
            if (fieldType != null && Map.class.isAssignableFrom(fieldType)) continue;

            if (defaultValue instanceof ObjectNode defaultChild && hasRestorableNulls(defaultChild, parsedValue, fieldType)) {
                return true;
            }
        }

        return false;
    }

    private ObjectNode toObjectNode(@NonNull Object value) {
        JsonNode node = yamlMapper.valueToTree(value);
        if (node instanceof ObjectNode objectNode) return objectNode;

        throw new IllegalArgumentException("Addon config must serialize as a YAML mapping (record or POJO), got: " + value.getClass().getName());
    }

    private ObjectNode deepMerge(@NonNull ObjectNode defaults, @Nullable JsonNode user, @Nullable Class<?> type) {
        ObjectNode merged = defaults.deepCopy();
        if (!(user instanceof ObjectNode userObject)) return merged;

        Map<String, Class<?>> fieldTypes = type == null ? Map.of() : getFieldTypes(type);

        for (Map.Entry<String, JsonNode> field : userObject.properties()) {
            String name = field.getKey();
            JsonNode userValue = field.getValue();
            if (userValue == null || userValue.isNull()) continue;

            Class<?> fieldType = fieldTypes.get(name.toLowerCase(Locale.ROOT));
            JsonNode defaultValue = merged.get(name);

            // Keep user-owned Map entries as-is so removed map keys are not resurrected on reload
            if (fieldType != null && Map.class.isAssignableFrom(fieldType)) {
                merged.set(name, userValue.deepCopy());
                continue;
            }

            if (userValue.isObject() && defaultValue instanceof ObjectNode defaultObject) {
                merged.set(name, deepMerge(defaultObject, userValue, fieldType));
            } else {
                merged.set(name, userValue.deepCopy());
            }
        }

        return merged;
    }

    private Map<String, Class<?>> getFieldTypes(@NonNull Class<?> type) {
        Map<String, Class<?>> result = new HashMap<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;

                String propName = PropertyNamingStrategies.SNAKE_CASE.nameForField(null, null, field.getName());
                JsonProperty jsonProperty = field.getAnnotation(JsonProperty.class);
                if (jsonProperty != null && jsonProperty.value() != null && !jsonProperty.value().isEmpty()) {
                    propName = jsonProperty.value();
                }

                result.putIfAbsent(propName.toLowerCase(Locale.ROOT), field.getType());
            }
        }

        return result;
    }

    private boolean isSameYaml(@Nullable Object a, @Nullable Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;

        return yamlMapper.valueToTree(a).equals(yamlMapper.valueToTree(b));
    }

    private @Nullable Map<String, Object> getAddons(@NonNull FileFacade facade, @NonNull AddonFileTarget target) {
        return switch (target) {
            case COMMAND -> facade.command().addons();
            case CONFIG -> facade.config().addons();
            case INTEGRATION -> facade.integration().addons();
            case MESSAGE -> facade.message().addons();
            case PERMISSION -> facade.permission().addons();
        };
    }

    private @Nullable Map<String, Object> getAddons(@NonNull FilePack files, @NonNull AddonFileTarget target) {
        return switch (target) {
            case COMMAND -> files.command().addons();
            case CONFIG -> files.config().addons();
            case INTEGRATION -> files.integration().addons();
            case MESSAGE -> files.message().addons();
            case PERMISSION -> files.permission().addons();
        };
    }

    private FilePack setAddons(@NonNull FilePack files, @NonNull AddonFileTarget target, @NonNull Map<String, Object> addons) {
        return switch (target) {
            case COMMAND -> files.withCommand(files.command().withAddons(addons));
            case CONFIG -> files.withConfig(files.config().withAddons(addons));
            case INTEGRATION -> files.withIntegration(files.integration().withAddons(addons));
            case MESSAGE -> files.withMessage(files.message().withAddons(addons));
            case PERMISSION -> files.withPermission(files.permission().withAddons(addons));
        };
    }

    private @Nullable AddonFileTarget getTarget(@NonNull Object fileResource) {
        return switch (fileResource) {
            case Command _ -> AddonFileTarget.COMMAND;
            case Config _ -> AddonFileTarget.CONFIG;
            case Integration _ -> AddonFileTarget.INTEGRATION;
            case Message _ -> AddonFileTarget.MESSAGE;
            case Permission _ -> AddonFileTarget.PERMISSION;
            default -> null;
        };
    }

    private @NonNull String getDefaultLocale() {
        return ready.get() ? fileFacade.get().config().language().type() : DefaultLocalization.ENGLISH.getName();
    }

    private @NonNull String getEffectiveLocale(@Nullable String locale) {
        String defaultLocale = getDefaultLocale();
        if (!ready.get()) return locale == null ? defaultLocale : locale;
        if (!fileFacade.get().config().language().byPlayer()) return defaultLocale;

        return locale == null ? defaultLocale : locale;
    }

    private @Nullable String getPlayerLocale(@NonNull FPlayer fPlayer) {
        return socialService.get().getSetting(fPlayer, SettingText.LOCALE);
    }

    private <T> T loadResource(@NonNull Class<T> type, @NonNull String resourcePath) {
        String normalizedPath = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        ClassLoader classLoader = type.getClassLoader();
        if (classLoader == null) {
            classLoader = getClass().getClassLoader();
        }

        URL resourceUrl = classLoader.getResource(normalizedPath);
        if (resourceUrl == null) {
            throw new FileLoadException(normalizedPath, new FileNotFoundException("Addon resource not found: " + normalizedPath));
        }

        try {
            URLConnection connection = resourceUrl.openConnection();
            connection.setUseCaches(false);
            try (InputStream stream = connection.getInputStream()) {
                T value = yamlMapper.readValue(stream, type);
                if (value == null) {
                    throw new IOException("Addon resource is empty: " + normalizedPath);
                }

                return value;
            }
        } catch (IOException e) {
            throw new FileLoadException(normalizedPath, e);
        }
    }

    private void validateKey(@NonNull String key) {
        if (!AddonInitializer.ID_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid addon config key '" + key + "': use lowercase letters, digits, '_' or '-'");
        }
    }

    private record ConfigEntry<T>(
            @NonNull AddonConfigRegistryImpl registry,
            @NonNull AddonFileTarget target,
            @NonNull String key,
            @NonNull Class<T> type,
            @NonNull T defaultValue,
            @Nullable String description,
            @NonNull AtomicReference<T> value
    ) implements AddonConfig<T> {

        @Override
        public @NonNull T get() {
            return value.get();
        }

        @Override
        public void save(@NonNull T newValue) {
            registry.saveConfigValue(this, newValue);
        }

        @Override
        public void unregister() {
            registry.unregister(target, key);
        }

    }

    private record LocalizationEntry<T>(
            @NonNull AddonConfigRegistryImpl registry,
            @NonNull String key,
            @NonNull Class<T> type,
            @NonNull Map<String, T> defaultsByLocale,
            @Nullable String description,
            @NonNull AtomicReference<Map<String, T>> values
    ) implements AddonLocalization<T> {

        @Override
        public @NonNull T get() {
            return get((String) null);
        }

        @Override
        public @NonNull T get(@Nullable String locale) {
            String effectiveLocale = registry.getEffectiveLocale(locale);
            Map<String, T> map = values.get();

            T value = map.get(effectiveLocale);
            if (value != null) return value;

            T defaultValue = map.get(registry.getDefaultLocale());
            if (defaultValue != null) return defaultValue;

            return defaultForLocale(effectiveLocale);
        }

        @Override
        public @NonNull T get(@NonNull FPlayer fPlayer) {
            return get(registry.getPlayerLocale(fPlayer));
        }

        @Override
        public @NonNull Map<String, T> all() {
            return values.get();
        }

        @Override
        public void unregister() {
            registry.unregisterLocalization(key);
        }

        T defaultForLocale(@NonNull String locale) {
            String normalized = locale.toLowerCase(Locale.ROOT);
            T exact = defaultsByLocale.get(normalized);
            if (exact != null) return exact;

            if (normalized.contains("ru")) {
                T russian = defaultsByLocale.get(DefaultLocalization.RUSSIAN.getName());
                if (russian != null) return russian;
            }

            T english = defaultsByLocale.get(DefaultLocalization.ENGLISH.getName());
            if (english != null) return english;

            return defaultsByLocale.values().iterator().next();
        }

        @SuppressWarnings("unchecked")
        void replaceAll(@NonNull Map<String, Object> loaded) {
            Map<String, T> typed = new LinkedHashMap<>(loaded.size());
            for (Map.Entry<String, Object> entry : loaded.entrySet()) {
                typed.put(entry.getKey(), (T) entry.getValue());
            }

            values.set(Map.copyOf(typed));
        }

    }

}
