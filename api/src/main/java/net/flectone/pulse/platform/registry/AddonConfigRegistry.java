package net.flectone.pulse.platform.registry;

import net.flectone.pulse.config.AddonConfig;
import net.flectone.pulse.config.AddonLocalization;
import net.flectone.pulse.constant.AddonFileTarget;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Registers addon config and localization sections under {@code addons.<key>} in FlectonePulse's YAML files.
 *
 * @author TheFaser
 * @since 1.16.0
 */
public interface AddonConfigRegistry {

    /**
     * Registers a config section with a Java default object.
     *
     * @param target the target file
     * @param key the section key
     * @param type the config class
     * @param defaultValue the default value
     * @param <T> the config type
     * @return the config handle
     */
    default <T> @NonNull AddonConfig<T> register(@NonNull AddonFileTarget target,
                                                 @NonNull String key,
                                                 @NonNull Class<T> type,
                                                 @NonNull T defaultValue) {
        return register(target, key, type, defaultValue, null);
    }

    /**
     * Registers a config section with a Java default object and optional YAML comment.
     *
     * @param target the target file
     * @param key the section key
     * @param type the config class
     * @param defaultValue the default value
     * @param description optional comment above the section, may be null
     * @param <T> the config type
     * @return the config handle
     */
    <T> @NonNull AddonConfig<T> register(@NonNull AddonFileTarget target,
                                         @NonNull String key,
                                         @NonNull Class<T> type,
                                         @NonNull T defaultValue,
                                         @Nullable String description);

    /**
     * Registers a localization section with one default for all locales.
     *
     * @param key the section key
     * @param type the localization class
     * @param defaultLocalization the default value
     * @param <T> the localization type
     * @return the localization handle
     */
    default <T> @NonNull AddonLocalization<T> registerLocalization(@NonNull String key,
                                                                   @NonNull Class<T> type,
                                                                   @NonNull T defaultLocalization) {
        return registerLocalization(key, type, Map.of("en_us", defaultLocalization), null);
    }

    /**
     * Registers a localization section with per-locale default objects.
     *
     * @param key the section key
     * @param type the localization class
     * @param defaultsByLocale defaults keyed by locale name
     * @param <T> the localization type
     * @return the localization handle
     */
    default <T> @NonNull AddonLocalization<T> registerLocalization(@NonNull String key,
                                                                   @NonNull Class<T> type,
                                                                   @NonNull Map<String, T> defaultsByLocale) {
        return registerLocalization(key, type, defaultsByLocale, null);
    }

    /**
     * Registers a localization section with per-locale default objects and optional YAML comment.
     *
     * @param key the section key
     * @param type the localization class
     * @param defaultsByLocale defaults keyed by locale name
     * @param description optional comment above the section, may be null
     * @param <T> the localization type
     * @return the localization handle
     */
    <T> @NonNull AddonLocalization<T> registerLocalization(@NonNull String key,
                                                           @NonNull Class<T> type,
                                                           @NonNull Map<String, T> defaultsByLocale,
                                                           @Nullable String description);

    /**
     * Registers a config section with defaults loaded from a YAML resource in the addon jar.
     *
     * @param target the target file
     * @param key the section key
     * @param type the config class
     * @param resourcePath classpath path to the default YAML resource
     * @param <T> the config type
     * @return the config handle
     */
    default <T> @NonNull AddonConfig<T> registerResource(@NonNull AddonFileTarget target,
                                                         @NonNull String key,
                                                         @NonNull Class<T> type,
                                                         @NonNull String resourcePath) {
        return registerResource(target, key, type, resourcePath, null);
    }

    /**
     * Registers a config section with defaults loaded from a YAML resource and optional YAML comment.
     *
     * @param target the target file
     * @param key the section key
     * @param type the config class
     * @param resourcePath classpath path to the default YAML resource
     * @param description optional comment above the section, may be null
     * @param <T> the config type
     * @return the config handle
     */
    <T> @NonNull AddonConfig<T> registerResource(@NonNull AddonFileTarget target,
                                                 @NonNull String key,
                                                 @NonNull Class<T> type,
                                                 @NonNull String resourcePath,
                                                 @Nullable String description);

    /**
     * Registers a localization section with per-locale defaults loaded from YAML resources.
     *
     * @param key the section key
     * @param type the localization class
     * @param resourcePathsByLocale YAML resource paths keyed by locale name
     * @param <T> the localization type
     * @return the localization handle
     */
    default <T> @NonNull AddonLocalization<T> registerLocalizationResources(@NonNull String key,
                                                                            @NonNull Class<T> type,
                                                                            @NonNull Map<String, String> resourcePathsByLocale) {
        return registerLocalizationResources(key, type, resourcePathsByLocale, null);
    }

    /**
     * Registers a localization section with per-locale YAML resources and optional YAML comment.
     *
     * @param key the section key
     * @param type the localization class
     * @param resourcePathsByLocale YAML resource paths keyed by locale name
     * @param description optional comment above the section, may be null
     * @param <T> the localization type
     * @return the localization handle
     */
    <T> @NonNull AddonLocalization<T> registerLocalizationResources(@NonNull String key,
                                                                    @NonNull Class<T> type,
                                                                    @NonNull Map<String, String> resourcePathsByLocale,
                                                                    @Nullable String description);

    /**
     * Unregisters a config section without deleting user values on disk.
     *
     * @param target the target file
     * @param key the section key
     */
    void unregister(@NonNull AddonFileTarget target, @NonNull String key);

    /**
     * Unregisters a localization section without deleting user values on disk.
     *
     * @param key the section key
     */
    void unregisterLocalization(@NonNull String key);

}
