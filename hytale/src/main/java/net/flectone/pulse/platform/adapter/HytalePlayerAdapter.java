package net.flectone.pulse.platform.adapter;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.io.ChannelConnection;
import com.hypixel.hytale.protocol.packets.connection.PongType;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import io.netty.handler.codec.quic.QuicStreamChannel;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.PlayTime;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.serializer.HytaleComponentSerializer;
import net.flectone.pulse.service.NearbyService;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.apache.commons.lang3.Strings;
import org.joml.Vector3d;
import org.joml.Vector3i;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.*;
import java.util.concurrent.CompletableFuture;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class HytalePlayerAdapter implements PlatformPlayerAdapter {

    private final FileFacade fileFacade;
    private final HytaleComponentSerializer componentSerializer;
    private final TaskScheduler taskScheduler;
    private final LazyInstance<NearbyService> nearbyService;

    @Override
    public int getEntityId(@NonNull UUID uuid) {
        return 0;
    }

    @Override
    public @Nullable UUID getPlayerByEntityId(int entityId) {
        return null;
    }

    @Override
    public @Nullable UUID getUUID(@NonNull Object platformPlayer) {
        if (platformPlayer instanceof ConsoleSender) return null;
        if (platformPlayer instanceof PlayerRef playerRef) {
            return playerRef.getUuid();
        }
        if (platformPlayer instanceof CommandSender commandSender) {
            return commandSender.getUuid();
        }

        return null;
    }

    @Override
    public @Nullable Class<?> getPlayerClass() {
        return PlayerRef.class;
    }

    @Override
    public @Nullable Object convertToPlatformPlayer(@NonNull UUID uuid) {
        return getPlayer(uuid);
    }

    @Override
    public @NonNull String getName(@NonNull UUID uuid) {
        PlayerRef player = getPlayer(uuid);
        return player == null ? "" : player.getUsername();
    }

    @Override
    public @NonNull String getName(@NonNull Object platformPlayer) {
        if (platformPlayer instanceof PlayerRef playerRef) {
            return playerRef.getUsername();
        }
        if (platformPlayer instanceof CommandSender commandSender) {
            return commandSender.getUsername();
        }

        return "";
    }

    @Override
    public int getPing(FPlayer fPlayer) {
        PlayerRef player = getPlayer(fPlayer.uuid());
        if (player == null) return 0;

        PacketHandler.PingInfo pingInfo = player.getPacketHandler().getPingInfo(PongType.Direct);
        HistoricMetric metric = pingInfo.getPingMetricSet();
        double avgValue = metric.getLastValue();
        return Math.toIntExact((long) (avgValue / 1000.0F));
    }

    @Override
    public @NonNull String getWorldName(@NonNull UUID uuid) {
        Universe universe = Universe.get();
        if (universe == null) return "";

        PlayerRef player = getPlayer(uuid);
        if (player == null) return "";

        UUID worldUUID = player.getWorldUuid();
        if (worldUUID == null) return "";

        World world = universe.getWorld(worldUUID);
        if (world == null) return "";

        String worldName = world.getName().toLowerCase();
        if (worldName.contains("forgotten_temple")) return "forgotten_temple";
        if (worldName.contains("portals")) return "portals";

        return worldName;
    }

    @Override
    public @NonNull String getWorldEnvironment(@NonNull UUID uuid) {
        return getWorldName(uuid);
    }

    @Override
    public @NonNull String getLocale(@NonNull UUID uuid) {
        PlayerRef player = getPlayer(uuid);
        if (player == null) return fileFacade.config().language().type().toLowerCase(Locale.ROOT);

        return Strings.CS.replace(player.getLanguage().toLowerCase(Locale.ROOT), "-", "_");
    }

    @Override
    public @Nullable String getIp(@NonNull UUID uuid) {
        PlayerRef player = getPlayer(uuid);
        if (player == null) return "";

        SocketAddress socketAddress;

        ChannelConnection channel = player.getPacketHandler().getChannel();
        if (channel instanceof QuicStreamChannel quicStreamChannel) {
            socketAddress = quicStreamChannel.parent().remoteSocketAddress();
        } else {
            socketAddress = channel.remoteAddress();
        }

        if (socketAddress instanceof InetSocketAddress inetSocketAddress) {
            return inetSocketAddress.getAddress().getHostAddress();
        }

        return "";
    }

    @Override
    public @NonNull String getEntityTranslationKey(@Nullable Object platformPlayer) {
        return "";
    }

    @Override
    public PlayerHeadObjectContents.@Nullable ProfileProperty getTexture(@NonNull UUID uuid) {
        return null;
    }

    @Override
    public @NonNull String getGamemode(@NonNull UUID uuid) {
        String defaultGamemode = GameMode.Adventure.name().toUpperCase();

        PlayerRef playerRef = getPlayer(uuid);
        if (playerRef == null) return defaultGamemode;

        Ref<EntityStore> entityStoreRef = playerRef.getReference();
        if (entityStoreRef == null) return defaultGamemode;

        Store<EntityStore> store = entityStoreRef.getStore();
        World world = store.getExternalData().getWorld();
        if (world == null) return defaultGamemode;

        if (world.isInThread()) {
            return readGamemode(store, entityStoreRef, defaultGamemode);
        }

        CompletableFuture<String> completableFuture = new CompletableFuture<>();
        world.execute(() -> {
            try {
                completableFuture.complete(readGamemode(store, entityStoreRef, defaultGamemode));
            } catch (Exception _) {
                completableFuture.complete(defaultGamemode);
            }
        });

        return taskScheduler.await(completableFuture, defaultGamemode, "Player gamemode " + playerRef.getUsername());
    }

    private @NonNull String readGamemode(Store<EntityStore> store, Ref<EntityStore> entityStoreRef, String defaultGamemode) {
        if (!entityStoreRef.isValid()) return defaultGamemode;

        Player player = store.getComponent(entityStoreRef, Player.getComponentType());
        if (player == null) return defaultGamemode;

        GameMode gameMode = player.getGameMode();
        if (gameMode == null) return defaultGamemode;

        return gameMode.name().toUpperCase();
    }

    @Override
    public @NonNull Component getPlayerListHeader(@NonNull FPlayer fPlayer) {
        return Component.empty();
    }

    @Override
    public @NonNull Component getPlayerListFooter(@NonNull FPlayer fPlayer) {
        return Component.empty();
    }

    @Override
    public @Nullable Statistics getStatistics(@NonNull UUID uuid) {
        PlayerRef playerRef = getPlayer(uuid);
        if (playerRef == null) return null;

        Ref<EntityStore> storeRef = playerRef.getReference();
        if (storeRef == null) return null;

        Store<EntityStore> store = storeRef.getStore();
        World world = store.getExternalData().getWorld();
        if (world == null) return null;

        if (world.isInThread()) {
            return readStatistics(store, storeRef);
        }

        CompletableFuture<Statistics> completableFuture = new CompletableFuture<>();

        world.execute(() -> {
            try {
                completableFuture.complete(readStatistics(store, storeRef));
            } catch (Exception _) {
                completableFuture.complete(null);
            }
        });

        return taskScheduler.await(completableFuture, null, "Player statistics " + playerRef.getUsername());
    }

    private @Nullable Statistics readStatistics(Store<EntityStore> store, Ref<EntityStore> storeRef) {
        if (!storeRef.isValid()) return null;

        double health = 0;
        double armor = 0;
        double mana = 0;
        double stamina = 0;
        double damage = 0;

        EntityStatMap statMap = store.getComponent(storeRef, EntityStatMap.getComponentType());
        if (statMap != null) {
            EntityStatValue healthValue = statMap.get(DefaultEntityStatTypes.getHealth());
            if (healthValue != null) {
                health = healthValue.get();
            }

            EntityStatValue manaValue = statMap.get(DefaultEntityStatTypes.getMana());
            if (manaValue != null) {
                mana = manaValue.get();
            }

            EntityStatValue staminaValue = statMap.get(DefaultEntityStatTypes.getStamina());
            if (staminaValue != null) {
                stamina = staminaValue.get();
            }
        }

        return new Statistics(
                health,
                armor,
                mana,
                stamina,
                damage
        );
    }

    @Override
    public @Nullable Coordinates getCoordinates(@NonNull UUID uuid) {
        PlayerRef playerRef = getPlayer(uuid);
        if (playerRef == null) return null;

        Vector3d position = playerRef.getTransform().getPosition();
        Rotation3f headRotation = playerRef.getHeadRotation();

        return new Coordinates(position.x(), position.y(), position.z(), headRotation.yaw(), headRotation.pitch());
    }

    @Override
    public double distance(@NonNull UUID first, @NonNull UUID second) {
        PlayerRef playerOne = getPlayer(first);
        if (playerOne == null) return -1;

        PlayerRef playerTwo = getPlayer(second);
        if (playerTwo == null) return -1;

        UUID worldOne = playerOne.getWorldUuid();
        UUID worldTwo = playerTwo.getWorldUuid();
        if (!Objects.equals(worldOne, worldTwo)) return -1;

        Vector3d positionOne = playerOne.getTransform().getPosition();
        Vector3d positionTwo = playerTwo.getTransform().getPosition();
        return Math.sqrt(square(positionOne.x - positionTwo.x) + square(positionOne.y - positionTwo.y) + square(positionOne.z - positionTwo.z));
    }

    private double square(double num) {
        return num * num;
    }

    @Override
    public boolean isConsole(@NonNull Object platformPlayer) {
        return platformPlayer instanceof ConsoleSender;
    }

    @Override
    public boolean isOperator(@NonNull UUID uuid) {
        PlayerRef player = getPlayer(uuid);
        if (player == null) return false;

        return PermissionsModule.get().getGroupsForUser(uuid).contains(HytalePermissionsProvider.GROUP_ADMIN);
    }

    @Override
    public boolean isSneaking(@NonNull UUID uuid) {
        return false;
    }

    @Override
    public boolean isDead(@NonNull UUID uuid) {
        PlayerRef playerRef = getPlayer(uuid);
        if (playerRef == null) return false;

        Ref<EntityStore> storeRef = playerRef.getReference();
        if (storeRef == null) return false;

        Store<EntityStore> store = storeRef.getStore();
        World world = store.getExternalData().getWorld();
        if (world == null) return false;

        if (world.isInThread()) {
            return readIsDead(store, storeRef);
        }

        CompletableFuture<Boolean> completableFuture = new CompletableFuture<>();

        world.execute(() -> {
            try {
                completableFuture.complete(readIsDead(store, storeRef));
            } catch (Exception _) {
                completableFuture.complete(false);
            }
        });

        return taskScheduler.await(completableFuture, false, "Dead status " + playerRef.getUsername());
    }

    private boolean readIsDead(Store<EntityStore> store, Ref<EntityStore> storeRef) {
        if (!storeRef.isValid()) return false;

        EntityStatMap statMap = store.getComponent(storeRef, EntityStatMap.getComponentType());
        if (statMap == null) return false;

        EntityStatValue healthValue = statMap.get(DefaultEntityStatTypes.getHealth());
        return healthValue != null && healthValue.get() <= 0;
    }

    @Override
    public boolean hasPlayedBefore(@NonNull UUID uuid) {
        return true;
    }

    @Override
    public boolean hasPotionEffect(@NonNull UUID uuid, @NonNull String potionType) {
        return false;
    }

    @Override
    public boolean isOnline(@NonNull UUID uuid) {
        PlayerRef player = getPlayer(uuid);
        return player != null;
    }

    @Override
    public void updateInventory(@NonNull UUID uuid) {
        // nothing
    }

    @Override
    public @Nullable Object getItem(@NonNull UUID uuid) {
        PlayerRef playerRef = getPlayer(uuid);
        if (playerRef == null) return null;

        Ref<EntityStore> storeRef = playerRef.getReference();
        if (storeRef == null) return null;

        Store<EntityStore> store = storeRef.getStore();
        World world = store.getExternalData().getWorld();
        if (world == null) return null;

        if (world.isInThread()) {
            return readItem(store, storeRef);
        }

        CompletableFuture<Object> completableFuture = new CompletableFuture<>();

        world.execute(() -> {
            try {
                completableFuture.complete(readItem(store, storeRef));
            } catch (Exception _) {
                completableFuture.complete(null);
            }
        });

        return taskScheduler.await(completableFuture, null, "Player item " + playerRef.getUsername());
    }

    private @Nullable Object readItem(Store<EntityStore> store, Ref<EntityStore> storeRef) {
        if (!storeRef.isValid()) return null;

        InventoryComponent.Hotbar hotbarComponent = store.getComponent(storeRef, InventoryComponent.Hotbar.getComponentType());
        return hotbarComponent == null ? null : hotbarComponent.getActiveItem();
    }

    @Override
    public @NonNull List<UUID> getOnlinePlayers() {
        Universe universe = Universe.get();
        if (universe == null) return List.of();

        return universe.getPlayers().stream()
                .map(PlayerRef::getUuid)
                .toList();
    }

    @Override
    public @NonNull Set<UUID> findPlayersWhoCanSee(@NonNull UUID uuid, double x, double y, double z) {
        return nearbyService.get().getNearbyPlayers(uuid, Math.max(x, z));
    }

    private boolean hasLineOfSight(PlayerRef from, PlayerRef to, World world) {
        Vector3d fromPos = from.getTransform().getPosition();
        Vector3d toPos = to.getTransform().getPosition();

        double dx = toPos.x() - fromPos.x();
        double dy = toPos.y() - fromPos.y();
        double dz = toPos.z() - fromPos.z();
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

        if (distance <= 0) return true;

        dx /= distance;
        dy /= distance;
        dz /= distance;

        Vector3i targetBlock = TargetUtil.getTargetBlock(
                world.getChunkStore(),
                (blockId, _) -> blockId != 0,
                fromPos.x(), fromPos.y(), fromPos.z(),
                dx, dy, dz,
                distance
        );

        return targetBlock == null;
    }

    @Override
    public @NonNull List<Integer> getPassengers(UUID uuid) {
        return List.of();
    }

    @Override
    public @Nullable PlayTime getPlayedTime(FPlayer fPlayer) {
        return null;
    }

    @Override
    public void kick(FPlayer fPlayer, Component reason) {
        PlayerRef playerRef = getPlayer(fPlayer.uuid());
        if (playerRef == null) return;

        playerRef.getPacketHandler().disconnect(componentSerializer.toHytale(reason));
    }

    @Nullable
    public PlayerRef getPlayer(UUID uuid) {
        Universe universe = Universe.get();
        if (universe == null) return null;

        return universe.getPlayer(uuid);
    }

}
