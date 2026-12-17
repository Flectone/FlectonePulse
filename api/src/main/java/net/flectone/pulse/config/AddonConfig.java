package net.flectone.pulse.config;

import net.flectone.pulse.constant.AddonFileTarget;
import org.jspecify.annotations.NonNull;

/**
 * Live handle to an addon config section stored under {@code addons.<key>}.
 *
 * @param <T> the config type
 * @author TheFaser
 * @since 1.16.0
 */
public interface AddonConfig<T> {

    /**
     * Target YAML file.
     *
     * @return the target file
     */
    @NonNull AddonFileTarget target();

    /**
     * Section key under {@code addons:}.
     *
     * @return the key
     */
    @NonNull String key();

    /**
     * Config class.
     *
     * @return the type
     */
    @NonNull Class<T> type();

    /**
     * Current loaded config value.
     *
     * @return the value
     */
    @NonNull T get();

    /**
     * Replaces the current value and writes the target file to disk.
     *
     * @param value the new value
     */
    void save(@NonNull T value);

    /**
     * Unregisters this handle without removing the section from disk.
     */
    void unregister();

}
