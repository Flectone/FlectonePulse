package net.flectone.pulse.config;

import net.flectone.pulse.model.entity.FPlayer;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Live handle to an addon localization section stored under {@code addons.<key>} in {@code localizations/*.yml}.
 *
 * @param <T> the localization type
 * @author TheFaser
 * @since 1.16.0
 */
public interface AddonLocalization<T> {

    /**
     * Section key under {@code addons:}.
     *
     * @return the key
     */
    @NonNull String key();

    /**
     * Localization class.
     *
     * @return the type
     */
    @NonNull Class<T> type();

    /**
     * Localization for the server default language.
     *
     * @return the default localization
     */
    @NonNull T get();

    /**
     * Localization for a locale, falling back to the server default.
     *
     * @param locale the locale name, may be null
     * @return the localization
     */
    @NonNull T get(@Nullable String locale);

    /**
     * Localization for a player's language setting.
     *
     * @param fPlayer the player
     * @return the localization
     */
    @NonNull T get(@NonNull FPlayer fPlayer);

    /**
     * All loaded localizations keyed by locale name.
     *
     * @return the loaded map
     */
    @NonNull Map<String, T> all();

    /**
     * Unregisters this handle without removing the sections from disk.
     */
    void unregister();

}
