package net.flectone.pulse.platform.render;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.With;
import net.flectone.pulse.FlectonePulseAPI;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.entity.HytaleHeadText;
import net.flectone.pulse.model.value.HeadText;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.flectone.pulse.util.HytaleMessageUtil;
import net.kyori.adventure.text.Component;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class HytaleHeadTextRender implements HeadTextRender {

    private static final double SQUARED_UPDATE_RADIUS = 32 * 32;
    private static final double SQUARED_TELEPORT_DISTANCE = 128 * 128;

    private final Map<UUID, List<HolderEntity>> activeBubbles = new ConcurrentHashMap<>();

    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final ComponentSerializer componentSerializer;
    private final TaskScheduler taskScheduler;
    private final HytaleMessageUtil hytaleMessageUtil;

    @With
    @Builder(toBuilder = true)
    private record HolderEntity(
            @NonNull ModuleName moduleName,
            @NonNull Ref<EntityStore> entityRef,
            @NonNull World world,
            @NonNull HeadText headText,
            PlatformPlayerAdapter.@NonNull Coordinates coordinates,
            int componentHash,
            int row,
            long endTime
    ) {

        private boolean isEnd(long now) {
            return !headText.isPermanent() && now > endTime;
        }

    }

    @Override
    public void reload() {
        removeAll();
        cleanupOwnedBubbles();

        taskScheduler.runAsyncTimer(() -> {
            if (activeBubbles.isEmpty()) return;

            long now = System.currentTimeMillis();

            activeBubbles.forEach((holder, current) -> {
                PlatformPlayerAdapter.Coordinates coordinates = platformPlayerAdapter.getCoordinates(holder);

                if (coordinates == null
                        || !(platformPlayerAdapter.convertToPlatformPlayer(holder) instanceof PlayerRef playerRef)
                        || !isCorrectHolder(holder)) {
                    remove(holder);
                    return;
                }

                Ref<EntityStore> holderRef = playerRef.getReference();
                if (holderRef == null) {
                    remove(holder);
                    return;
                }

                World holderWorld = holderRef.getStore().getExternalData().getWorld();
                if (holderWorld == null || hasTeleported(current, coordinates, holderWorld)) {
                    remove(holder);
                    return;
                }

                boolean isSneaking = platformPlayerAdapter.isSneaking(holder);

                boolean needUpdate = current.stream()
                        .anyMatch(entity -> isExpired(entity, isSneaking, now) || needsPositionSync(entity, coordinates));
                if (!needUpdate) return;

                holderWorld.execute(() -> {
                    List<HolderEntity> expired = new ArrayList<>();

                    activeBubbles.computeIfPresent(holder, (uuid, existing) -> {
                        List<HolderEntity> surviving = new ArrayList<>(existing.size());
                        Set<Integer> fixedRows = new HashSet<>();

                        boolean synced = false;
                        for (HolderEntity entity : existing) {
                            if (isExpired(entity, isSneaking, now)) {
                                expired.add(entity);
                            } else {
                                if (needsPositionSync(entity, coordinates)) {
                                    entity = entity.withCoordinates(coordinates);
                                    syncPosition(entity, playerRef);
                                    synced = true;
                                }

                                surviving.add(entity);
                                if (!entity.headText().movable()) {
                                    fixedRows.add(entity.headText().row());
                                }
                            }
                        }

                        if (surviving.isEmpty()) return null;

                        if (expired.isEmpty()) {
                            if (synced) {
                                surviving.forEach(entity -> updateEntityPosition(entity, playerRef));
                                return List.copyOf(surviving);
                            }

                            return existing;
                        }

                        int nextMovableRow = 0;
                        List<HolderEntity> alive = new ArrayList<>(surviving.size());
                        for (HolderEntity entity : surviving) {
                            int row;
                            if (!entity.headText().movable()) {
                                row = entity.headText().row();
                            } else {
                                while (fixedRows.contains(nextMovableRow)) {
                                    nextMovableRow++;
                                }

                                row = nextMovableRow++;
                            }

                            alive.add(entity.withRow(row));
                        }

                        alive.sort(Comparator.comparingInt(HolderEntity::row));
                        alive.forEach(entity -> updateEntityPosition(entity, playerRef));

                        return List.copyOf(alive);
                    });

                    expired.forEach(entity -> removeEntityNow(entity.entityRef()));
                });
            });
        }, 1L, 1L);
    }

    @Override
    public void removeAll() {
        activeBubbles.keySet().forEach(this::remove);
    }

    private void cleanupOwnedBubbles() {
        Universe universe = Universe.get();
        if (universe == null) return;

        for (World world : List.copyOf(universe.getWorlds().values())) {
            try {
                world.execute(() -> cleanupOwnedBubbles(world));
            } catch (RuntimeException _) {
            }
        }
    }

    private void cleanupOwnedBubbles(@NonNull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Query<EntityStore> query = Query.and(HytaleHeadText.getComponentType());

        store.forEachChunk(query, (chunk, buffer) -> {
            for (int index = 0; index < chunk.size(); index++) {
                buffer.removeEntity(chunk.getReferenceTo(index), RemoveReason.REMOVE);
            }
        });
    }

    @Override
    public void render(@NonNull ModuleName moduleName,
                       @NonNull FPlayer holder,
                       @NonNull Set<FPlayer> receivers,
                       @NonNull Function<FPlayer, Component> component,
                       @NonNull HeadText headText) {
        PlatformPlayerAdapter.Coordinates coordinates = platformPlayerAdapter.getCoordinates(holder);
        if (coordinates == null) return;

        render(moduleName, holder, component, headText, coordinates);
    }

    @Override
    public void render(@NonNull ModuleName moduleName,
                       @NonNull FPlayer holder,
                       @NonNull FPlayer viewer,
                       @NonNull Function<FPlayer, Component> component,
                       @NonNull HeadText headText) {
        PlatformPlayerAdapter.Coordinates coordinates = platformPlayerAdapter.getCoordinates(holder);
        if (coordinates == null) return;

        render(moduleName, holder, component, headText, coordinates);
    }

    @Override
    public void render(@NonNull ModuleName moduleName,
                       @NonNull FPlayer holder,
                       @NonNull FPlayer viewer,
                       @NonNull Function<FPlayer, Component> component,
                       @NonNull HeadText headText,
                       PlatformPlayerAdapter.@NonNull Coordinates holderCoordinates,
                       @NonNull String holderWorld) {
        render(moduleName, holder, component, headText, holderCoordinates);
    }

    private void render(@NonNull ModuleName moduleName,
                        @NonNull FPlayer holder,
                        @NonNull Function<FPlayer, Component> component,
                        @NonNull HeadText headText,
                        PlatformPlayerAdapter.@NonNull Coordinates holderCoordinates) {
        if (FlectonePulseAPI.isDisabling()) return;
        if (!isCorrectHolder(holder.uuid())) return;
        if (headText.hideWhenSneaking() && platformPlayerAdapter.isSneaking(holder.uuid())) return;
        if (!(platformPlayerAdapter.convertToPlatformPlayer(holder) instanceof PlayerRef playerRef)) return;

        Ref<EntityStore> storeRef = playerRef.getReference();
        if (storeRef == null) return;

        World world = storeRef.getStore().getExternalData().getWorld();
        if (world == null) return;

        Component message = component.apply(holder);
        String bubbleText = componentSerializer.toPlain(message);
        Color bubbleColor = hytaleMessageUtil.toColor(message);
        int componentHash = message.hashCode();

        HeadText finalHeadText = headText;
        if (headText.isAuto()) {
            int countWords = bubbleText.split(" ").length;
            finalHeadText = headText.withLifeTime((long) (((countWords + 10.0) / 90) * 60) * 20);
        }

        HeadText text = finalHeadText;
        Transform playerTransform = playerRef.getTransform();
        world.execute(() -> {
            if (!storeRef.isValid()) return;

            activeBubbles.compute(holder.uuid(), (uuid, existing) -> {
                List<HolderEntity> holderEntities = existing == null
                        ? new ArrayList<>()
                        : new ArrayList<>(existing);
                holderEntities.removeIf(entity -> !entity.entityRef().isValid());

                int targetRow = text.row();
                if (!text.movable()) {
                    for (int i = 0; i < holderEntities.size(); i++) {
                        HolderEntity entity = holderEntities.get(i);
                        if (entity.moduleName() != moduleName || entity.row() != targetRow) continue;

                        if (entity.componentHash() == componentHash) {
                            return existing;
                        }

                        entity = entity.toBuilder()
                                .headText(text)
                                .endTime(text.calculateEndTime())
                                .componentHash(componentHash)
                                .build();

                        holderEntities.set(i, entity);
                        updateEntityComponent(entity, bubbleText, bubbleColor);
                        return List.copyOf(holderEntities);
                    }
                }

                long count = holderEntities.stream()
                        .filter(entity -> entity.moduleName() == moduleName)
                        .count();
                if (count >= text.maxCount()) return existing;

                targetRow = shiftEntitiesAndGetRow(targetRow, text.movable(), holderEntities);

                long endTime = text.calculateEndTime();
                Ref<EntityStore> entityStoreRef = spawn(world, storeRef, playerTransform, text, bubbleText, bubbleColor, endTime);
                if (entityStoreRef == null) return existing;

                holderEntities.add(HolderEntity.builder()
                        .moduleName(moduleName)
                        .entityRef(entityStoreRef)
                        .world(world)
                        .headText(text)
                        .coordinates(holderCoordinates)
                        .componentHash(componentHash)
                        .row(targetRow)
                        .endTime(endTime)
                        .build()
                );
                holderEntities.sort(Comparator.comparingInt(HolderEntity::row));

                holderEntities.forEach(entity -> updateEntityPosition(entity, playerRef));

                return List.copyOf(holderEntities);
            });
        });
    }

    @Override
    public void remove(@NonNull UUID holder) {
        List<HolderEntity> holderEntities = activeBubbles.remove(holder);
        if (holderEntities == null) return;

        removeEntities(holderEntities);
    }

    @Override
    public void remove(@NonNull UUID holder, @NonNull UUID viewer) {
        // entities are common for all viewers in Hytale
    }

    @Override
    public void removeViewer(@NonNull UUID viewer) {
        // entities are common for all viewers in Hytale
    }

    @Override
    public void dispose(@NonNull UUID holder) {
        remove(holder);
    }

    @Override
    public void setPassengers(@NonNull UUID holder, int[] entitiesIds) {
        // Hytale uses MountedComponent, passengers are not synchronized manually
    }

    @Override
    public void updatePassengers(@NonNull UUID holder) {
    }

    @Override
    public void setScale(@NonNull UUID holder, float scale) {
    }

    @Override
    public boolean isCorrectHolder(@NonNull UUID holder) {
        Object playerObj = platformPlayerAdapter.convertToPlatformPlayer(holder);
        if (!(playerObj instanceof PlayerRef)) return false;

        List<Integer> passengers = platformPlayerAdapter.getPassengers(holder);
        return passengers.isEmpty();
    }

    @Override
    public boolean isPerReceiver() {
        return false;
    }

    private boolean isExpired(@NonNull HolderEntity entity, boolean isSneaking, long now) {
        return !entity.entityRef().isValid()
                || entity.isEnd(now)
                || isSneaking && entity.headText().hideWhenSneaking();
    }

    private boolean needsPositionSync(@NonNull HolderEntity entity, PlatformPlayerAdapter.@NonNull Coordinates holderCoordinates) {
        return entity.coordinates().distanceSquared(holderCoordinates) > SQUARED_UPDATE_RADIUS;
    }

    private boolean hasTeleported(@NonNull List<HolderEntity> entities,
                                  PlatformPlayerAdapter.@NonNull Coordinates holderCoordinates,
                                  @NonNull World holderWorld) {
        return entities.stream().anyMatch(entity ->
                entity.world() != holderWorld || entity.coordinates().distanceSquared(holderCoordinates) > SQUARED_TELEPORT_DISTANCE
        );
    }

    private @Nullable Ref<EntityStore> spawn(@NonNull World world,
                                             @NonNull Ref<EntityStore> holderRef,
                                             @NonNull Transform playerTransform,
                                             @NonNull HeadText text,
                                             @NonNull String bubbleText,
                                             @NonNull Color bubbleColor,
                                             long endTime) {
        if (!holderRef.isValid()) return null;

        Holder<EntityStore> entityStoreHolder = EntityStore.REGISTRY.newHolder();

        ProjectileComponent projectileComponent = new ProjectileComponent("Projectile");
        entityStoreHolder.putComponent(ProjectileComponent.getComponentType(), projectileComponent);

        Vector3d playerPosition = playerTransform.getPosition();

        entityStoreHolder.putComponent(TransformComponent.getComponentType(),
                new TransformComponent(
                        new Vector3d(playerPosition.x(), playerPosition.y() + text.modern().offsetY(), playerPosition.z()),
                        playerTransform.getRotation().clone()
                )
        );

        entityStoreHolder.ensureComponent(UUIDComponent.getComponentType());
        entityStoreHolder.putComponent(HytaleHeadText.getComponentType(), HytaleHeadText.INSTANCE);
        entityStoreHolder.ensureComponent(Intangible.getComponentType());

        if (projectileComponent.getProjectile() == null) {
            projectileComponent.initialize();
            if (projectileComponent.getProjectile() == null) {
                return null;
            }
        }

        // we will add despawn component automatically if our removal does not work correctly
        if (!text.isPermanent()) {
            TimeResource timeResource = world.getEntityStore().getStore().getResource(TimeResource.getResourceType());
            if (timeResource != null) {
                long remaining = Math.max(0L, endTime - System.currentTimeMillis()) + 5000L;
                entityStoreHolder.putComponent(DespawnComponent.getComponentType(), DespawnComponent.despawnInMilliseconds(timeResource, remaining));
            }
        }

        entityStoreHolder.putComponent(NetworkId.getComponentType(), new NetworkId((world.getEntityStore().getStore().getExternalData()).takeNextNetworkId()));
        Nameplate nameplate = new Nameplate(bubbleText);
        nameplate.setColor(bubbleColor);
        entityStoreHolder.putComponent(Nameplate.getComponentType(), nameplate);
        entityStoreHolder.putComponent(MountedComponent.getComponentType(),
                MountedComponent.forEntity(
                        holderRef,
                        MountedComponent.DRIVER_SEAT_INDEX,
                        null,
                        new Vector3f(0.0F, 0.0F, 0.0F),
                        MovementControllerType.Minecart
                )
        );

        return world.getEntityStore().getStore().addEntity(entityStoreHolder, AddReason.SPAWN);
    }

    private int shiftEntitiesAndGetRow(int targetRow, boolean movable, @NonNull List<HolderEntity> entities) {
        if (entities.isEmpty()) return targetRow;

        Set<Integer> fixedRows = new HashSet<>();
        for (HolderEntity entity : entities) {
            if (!entity.headText().movable()) {
                fixedRows.add(entity.row());
            }
        }

        if (movable) {
            while (fixedRows.contains(targetRow)) {
                targetRow++;
            }
        } else {
            fixedRows.add(targetRow);
        }

        int nextRow = targetRow + 1;
        for (int i = 0; i < entities.size(); i++) {
            HolderEntity entity = entities.get(i);
            if (!entity.headText().movable() || entity.row() < targetRow) continue;

            while (fixedRows.contains(nextRow)) {
                nextRow++;
            }

            if (entity.row() >= nextRow) {
                nextRow = entity.row() + 1;
                continue;
            }

            entities.set(i, entity.withRow(nextRow++));
        }

        return targetRow;
    }

    private void updateEntityComponent(@NonNull HolderEntity holderEntity, @NonNull String bubbleText, @NonNull Color bubbleColor) {
        Ref<EntityStore> ref = holderEntity.entityRef();
        if (!ref.isValid()) return;

        Nameplate nameplate = new Nameplate(bubbleText);
        nameplate.setColor(bubbleColor);
        ref.getStore().putComponent(ref, Nameplate.getComponentType(), nameplate);
    }

    private void updateEntityPosition(@NonNull HolderEntity holderEntity, @NonNull PlayerRef playerRef) {
        Ref<EntityStore> ref = holderEntity.entityRef();
        if (!ref.isValid()) return;

        Ref<EntityStore> holderRef = playerRef.getReference();
        if (holderRef == null || !holderRef.isValid()) return;

        Store<EntityStore> store = ref.getStore();

        MountedComponent mounted = store.getComponent(ref, MountedComponent.getComponentType());
        if (mounted == null) return;

        HeadText.Modern modern = holderEntity.headText().modern();
        float offsetX = modern.offsetX();
        float offsetY = modern.offsetY() + modern.space() * holderEntity.row();
        float offsetZ = modern.offsetZ();

        store.putComponent(
                ref,
                MountedComponent.getComponentType(),
                MountedComponent.forEntity(
                        holderRef,
                        mounted.getSeatIndex(),
                        mounted.getAnchorNodeName(),
                        new Vector3f(offsetX, offsetY, offsetZ),
                        mounted.getMovementControllerType()
                )
        );
    }

    private void syncPosition(@NonNull HolderEntity holderEntity, @NonNull PlayerRef playerRef) {
        Ref<EntityStore> ref = holderEntity.entityRef();
        if (!ref.isValid()) return;

        TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;

        Vector3d position = playerRef.getTransform().getPosition();
        transform.setPosition(new Vector3d(position.x(), position.y() + holderEntity.headText().modern().offsetY(), position.z()));
    }

    private void removeEntities(@NonNull List<HolderEntity> holderEntities) {
        for (HolderEntity holderEntity : holderEntities) {
            Ref<EntityStore> ref = holderEntity.entityRef();
            try {
                holderEntity.world().execute(() -> removeEntityNow(ref));
            } catch (RuntimeException _) {
            }
        }
    }

    private void removeEntityNow(@NonNull Ref<EntityStore> ref) {
        if (!ref.isValid()) return;

        try {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        } catch (IllegalStateException _) {
        }
    }

}