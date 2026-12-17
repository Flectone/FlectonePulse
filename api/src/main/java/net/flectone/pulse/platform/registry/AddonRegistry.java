package net.flectone.pulse.platform.registry;

import net.flectone.pulse.AddonInitializer;
import net.flectone.pulse.annotation.Addon;
import org.jspecify.annotations.NonNull;

import java.util.Collection;
import java.util.Optional;

/**
 * Manages {@link AddonInitializer} addons loaded from {@code addons/} or registered externally.
 *
 * @author TheFaser
 * @since 1.16.0
 */
public interface AddonRegistry extends Registry {

    /**
     * Discovers addon jars in {@code addons/} and registers them, calling {@link AddonInitializer#onLoad}.
     */
    void registerAll();

    /**
     * Registers an addon instance from an external plugin or mod.
     * The class must be annotated with {@link Addon}.
     *
     * @param addon the addon instance
     */
    void register(@NonNull AddonInitializer addon);

    /**
     * Disables and unregisters all addons, closing their classloaders.
     */
    void unregisterAll();

    /**
     * Disables and unregisters a single addon instance.
     *
     * @param addon the addon instance
     */
    void unregister(@NonNull AddonInitializer addon);

    /**
     * All loaded addons in load order.
     *
     * @return the loaded addons
     */
    @NonNull Collection<AddonInitializer> getAddons();

    /**
     * Finds a loaded addon by id.
     *
     * @param id the addon id
     * @return the addon, or empty
     */
    @NonNull Optional<AddonInitializer> getAddon(@NonNull String id);

}
