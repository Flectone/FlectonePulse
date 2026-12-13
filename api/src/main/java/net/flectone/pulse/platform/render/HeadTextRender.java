package net.flectone.pulse.platform.render;

import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.HeadText;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Service for managing head text displays.
 *
 * @see HeadText
 *
 * @author TheFaser
 * @since 1.15.0
 */
public interface HeadTextRender {

    /**
     * Reloads the service and remove all head texts.
     */
    void reload();

    /**
     * Removes all head texts.
     */
    void removeAll();

    /**
     * Renders the head text for all viewers near the holder.
     *
     * @param moduleName the module that owns the head text
     * @param holder the player who holds the head text
     * @param viewers the players who may see the head text
     * @param component the component resolver for each viewer
     * @param headText the head text settings
     */
    void render(@NonNull ModuleName moduleName, @NonNull FPlayer holder, @NonNull Set<FPlayer> viewers, @NonNull Function<FPlayer, Component> component, @NonNull HeadText headText);

    /**
     * Renders the head text for a single viewer.
     *
     * @param moduleName the module that owns the head text
     * @param holder the player who holds the head text
     * @param viewer the player who may see the head text
     * @param component the component resolver for the viewer
     * @param headText the head text settings
     */
    void render(@NonNull ModuleName moduleName, @NonNull FPlayer holder, @NonNull FPlayer viewer, @NonNull Function<FPlayer, Component> component, @NonNull HeadText headText);

    /**
     * Renders the head text for a single viewer.
     *
     * @param moduleName the module that owns the head text
     * @param holder the player who holds the head text
     * @param viewer the player who may see the head text
     * @param component the component resolver for the viewer
     * @param headText the head text settings
     * @param holderCoordinates the holder's current coordinates
     * @param holderWorld the holder's current world name
     */
    void render(@NonNull ModuleName moduleName, @NonNull FPlayer holder, @NonNull FPlayer viewer, @NonNull Function<FPlayer, Component> component, @NonNull HeadText headText, PlatformPlayerAdapter.@NonNull Coordinates holderCoordinates, @NonNull String holderWorld);

    /**
     * Renders the head text for a single viewer, reusing components that were already built
     * for an identical previous component during this update.
     *
     * @param moduleName the module that owns the head text
     * @param holder the player who holds the head text
     * @param viewer the player who may see the head text
     * @param component the component resolver for the viewer
     * @param headText the head text settings
     * @param holderCoordinates the holder's current coordinates
     * @param holderWorld the holder's current world name
     * @param groupCache components already built during this update, or null to always resolve
     */
    default void render(@NonNull ModuleName moduleName, @NonNull FPlayer holder, @NonNull FPlayer viewer, @NonNull Function<FPlayer, Component> component, @NonNull HeadText headText, PlatformPlayerAdapter.@NonNull Coordinates holderCoordinates, @NonNull String holderWorld, @Nullable Map<Long, Component> groupCache) {
        render(moduleName, holder, viewer, component, headText, holderCoordinates, holderWorld);
    }

    /**
     * Removes the head text for the specified holder from all viewers.
     *
     * @param holder the UUID of the holder
     */
    void remove(@NonNull UUID holder);

    /**
     * Removes the head text entities for the specified holder and viewer that are no longer within range.
     *
     * @param holder the UUID of the holder
     * @param viewer the UUID of the viewer
     */
    void remove(@NonNull UUID holder, @NonNull UUID viewer);

    /**
     * Removes every head text visible to the specified viewer.
     *
     * @param viewer the UUID of the viewer
     */
    void removeViewer(@NonNull UUID viewer);

    /**
     * Removes the head text and all stored data for the specified holder.
     *
     * @param holder the UUID of the holder
     */
    void dispose(@NonNull UUID holder);

    /**
     * Sets platform-specific passenger entity IDs to ride the holder alongside head text displays.
     * Passing null or an empty array clears the stored passengers.
     *
     * @param holder the UUID of the holder
     * @param entities the passenger entity IDs, or null or an empty array to clear them
     */
    void setPassengers(@NonNull UUID holder, int[] entities);

    /**
     * Resends the passengers of the specified holder to all viewers.
     * The packet contains the stored platform passengers together with the head text displays.
     *
     * @param holder the UUID of the holder
     */
    void updatePassengers(@NonNull UUID holder);

    /**
     * Sets the holder's scale, which head texts with scale_with_player follow.
     *
     * @param holder the UUID of the holder
     * @param scale the holder's scale, 1.0 removes it
     */
    void setScale(@NonNull UUID holder, float scale);

    /**
     * Checks if the specified UUID is a valid holder.
     * A holder is valid when alive, not in spectator mode, and not invisible.
     *
     * @param holder the UUID to check
     * @return true if the holder is valid, false otherwise
     */
    boolean isCorrectHolder(@NonNull UUID holder);

    /**
     * Whether head text is rendered separately for every receiver.
     *
     * @return {@code true} if every receiver gets its own head text
     */
    default boolean isPerReceiver() {
        return true;
    }

}