package net.flectone.pulse.platform.adapter;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.potion.PotionType;
import com.github.retrooper.packetevents.protocol.potion.PotionTypes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDisconnect;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.PlayTime;
import net.flectone.pulse.module.message.tab.footer.MinecraftFooterModule;
import net.flectone.pulse.module.message.tab.header.MinecraftHeaderModule;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.BukkitAttributesProvider;
import net.flectone.pulse.platform.provider.BukkitPassengersProvider;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.resolver.ReflectionResolver;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.NearbyService;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffectType;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.util.*;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class BukkitPlayerAdapter implements PlatformPlayerAdapter {

    private final FileFacade fileFacade;
    private final MinecraftPacketProvider packetProvider;
    private final MinecraftPacketSender packetSender;
    private final BukkitAttributesProvider attributesProvider;
    private final BukkitPassengersProvider passengersProvider;
    private final ReflectionResolver reflectionResolver;
    private final MessagePipeline messagePipeline;
    private final ComponentSerializer componentSerializer;
    private final FLogger fLogger;
    private final LazyInstance<MinecraftHeaderModule> headerModule;
    private final LazyInstance<MinecraftFooterModule> footerModule;
    private final LazyInstance<ModuleController> moduleController;
    private final LazyInstance<NearbyService> nearbyService;
    private final LazyInstance<TaskScheduler> taskScheduler;
    private final LazyInstance<FPlayerService> fPlayerService;

    private MethodHandle profileMethod;
    private MethodHandle handleMethod;
    private MethodHandle gameProfileMethod;
    private MethodHandle propertiesMethod;
    private MethodHandle propertyValueMethod;
    private MethodHandle propertySignatureMethod;
    private boolean gameProfileMethodsInitialized;

    private void initGameProfileMethods(Player player) {
        if (gameProfileMethodsInitialized) return;

        try {
            Object gameProfile = null;

            profileMethod = reflectionResolver.unreflectMethod(player.getClass(), "getProfile");
            if (profileMethod != null) {
                gameProfile = profileMethod.invoke(player);
            }

            if (gameProfile == null) {
                profileMethod = null;
                handleMethod = reflectionResolver.unreflectMethod(player.getClass(), "getHandle");
                if (handleMethod == null) return;

                Object entityPlayer = handleMethod.invoke(player);
                gameProfileMethod = reflectionResolver.unreflectMethod(entityPlayer.getClass(), "getGameProfile");
                if (gameProfileMethod == null) return;

                gameProfile = gameProfileMethod.invoke(entityPlayer);
            }

            if (gameProfile == null) return;

            propertiesMethod = reflectionResolver.unreflectMethod(gameProfile.getClass(), "properties");
            if (propertiesMethod == null) {
                propertiesMethod = reflectionResolver.unreflectMethod(gameProfile.getClass(), "getProperties");
            }

            propertyValueMethod = reflectionResolver.unreflectMethod(Property.class, "value");
            if (propertyValueMethod == null) {
                propertyValueMethod = reflectionResolver.unreflectMethod(Property.class, "getValue");
            }

            propertySignatureMethod = reflectionResolver.unreflectMethod(Property.class, "signature");
            if (propertySignatureMethod == null) {
                propertySignatureMethod = reflectionResolver.unreflectMethod(Property.class, "getSignature");
            }
        } catch (Throwable _) {
            // nothing
        } finally {
            gameProfileMethodsInitialized = true;
        }
    }

    @Override
    public @Nullable Object convertToPlatformPlayer(@NonNull UUID uuid) {
        return Bukkit.getPlayer(uuid);
    }

    @Override
    public int getEntityId(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player != null ? player.getEntityId() : 0;
    }

    @Override
    public @Nullable UUID getPlayerByEntityId(int entityId) {
        return Bukkit.getOnlinePlayers().stream()
                .filter(player -> player.getEntityId() == entityId)
                .findAny()
                .map(Entity::getUniqueId)
                .orElse(null);
    }

    @Override
    public @NonNull Class<?> getPlayerClass() {
        return Player.class;
    }

    @Override
    public @Nullable UUID getUUID(@NonNull Object player) {
        return player instanceof Entity entity ? entity.getUniqueId() : null;
    }

    @Override
    public @NonNull String getName(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player != null ? player.getName() : "";
    }

    @Override
    public @NonNull String getName(@NonNull Object player) {
        return player instanceof CommandSender commandSender ? commandSender.getName() : "";
    }

    @Override
    public int getPing(FPlayer fPlayer) {
        Object platformPlayer = convertToPlatformPlayer(fPlayer);
        if (platformPlayer == null) return 0;

        try {
            return packetProvider.getPing(platformPlayer);
        } catch (Exception e) {
            fLogger.warning(e);
            return 0;
        }
    }

    @Override
    public @NonNull String getWorldName(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player != null ? player.getWorld().getName() : "";
    }

    @Override
    public @NonNull String getWorldEnvironment(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player != null ? player.getWorld().getEnvironment().toString().toLowerCase(Locale.ROOT) : "";
    }

    @Override
    public @NonNull String getLocale(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return fileFacade.config().language().type().toLowerCase(Locale.ROOT);

        try {
            return player.getLocale();
        } catch (NoSuchMethodError _) {
            return fileFacade.config().language().type().toLowerCase(Locale.ROOT);
        }
    }

    @Override
    public @Nullable String getIp(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            return packetProvider.getHostAddress(player.getAddress());
        }

        return packetProvider.getHostAddress(uuid);
    }

    @Override
    public @NonNull String getEntityTranslationKey(@Nullable Object platformPlayer) {
        if (platformPlayer instanceof Entity entity) {
            if (packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_19_3)) {
                try {
                    return entity.getType().getTranslationKey();
                } catch (NoSuchMethodError _) {
                    // fallback to entity name
                }
            }

            return "entity.minecraft." + entity.getType().name().toLowerCase(Locale.ROOT);
        }

        return "";
    }

    @Override
    public @NonNull String getGamemode(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player != null
                ? SpigotConversionUtil.fromBukkitGameMode(player.getGameMode()).name()
                : GameMode.SURVIVAL.name();
    }

    @Override
    public boolean supportsCustomClick(@NonNull UUID uuid) {
        if (packetProvider.getServerVersion().isOlderThanOrEquals(ServerVersion.V_1_21_5)) return false;

        User user = packetProvider.getUser(uuid);
        return user != null && user.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_21_6);
    }

    @Override
    public PlayerHeadObjectContents.ProfileProperty getTexture(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return null;

        if (!gameProfileMethodsInitialized) {
            initGameProfileMethods(player);
        }

        try {
            GameProfile profile;
            if (profileMethod != null) {
                profile = (GameProfile) profileMethod.invoke(player);
            } else if (handleMethod != null && gameProfileMethod != null) {
                Object entityPlayer = handleMethod.invoke(player);
                profile = (GameProfile) gameProfileMethod.invoke(entityPlayer);
            } else {
                return null;
            }

            if (profile == null || propertiesMethod == null) return null;

            PropertyMap properties = (PropertyMap) propertiesMethod.invoke(profile);

            Collection<Property> textures = properties.get("textures");
            if (textures == null || textures.isEmpty()) return null;
            if (propertyValueMethod == null) return null;

            Property textureProperty = textures.iterator().next();
            String value = (String) propertyValueMethod.invoke(textureProperty);
            String signature = propertySignatureMethod == null ? null : (String) propertySignatureMethod.invoke(textureProperty);

            return PlayerHeadObjectContents.property("textures", value, signature);
        } catch (Throwable _) {
            return null;
        }
    }

    @Override
    public boolean hasPlayedBefore(@NonNull UUID uuid) {
        OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(uuid);
        return offlinePlayer.hasPlayedBefore();
    }

    @Override
    public boolean hasPotionEffect(@NonNull UUID uuid, @NonNull String potionType) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return false;

        PotionType potion = PotionTypes.getByName(potionType.toLowerCase(Locale.ROOT));
        if (potion == null) return false;

        PotionEffectType effectType = SpigotConversionUtil.toBukkitPotionEffectType(potion);
        if (effectType == null) return false;

        return player.hasPotionEffect(effectType);
    }

    @Override
    public boolean isOnline(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return false;

        return player.isOnline();
    }

    @Override
    public boolean isConsole(@NonNull Object player) {
        return switch (player) {
            case ProxiedCommandSender proxiedCommandSender -> isConsoleSender(proxiedCommandSender.getCallee());
            case CommandSender commandSender -> isConsoleSender(commandSender);
            default -> false;
        };
    }

    private boolean isConsoleSender(CommandSender commandSender) {
        return commandSender instanceof ConsoleCommandSender
                || commandSender instanceof RemoteConsoleCommandSender
                || commandSender instanceof BlockCommandSender; // we cannot check whether block is a console or not, but its execution must mean a console
    }

    @Override
    public boolean isOperator(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) return player.isOp();

        return Bukkit.getOfflinePlayer(uuid).isOp();
    }

    @Override
    public boolean isSneaking(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return false;

        return player.isSneaking();
    }

    @Override
    public boolean isDead(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return false;

        return player.isDead();
    }

    @Override
    public @NonNull Component getPlayerListHeader(@NonNull FPlayer fPlayer) {
        MinecraftHeaderModule headerModuleInstance = headerModule.get();

        String header;
        if (!moduleController.get().isDisabledFor(headerModuleInstance, fPlayer)) {
            header = headerModuleInstance.getCurrentMessage(fPlayer);
            if (header != null) {
                return messagePipeline.build(MessageContext.builder()
                        .module(ModuleName.MESSAGE_TAB_HEADER)
                        .sender(fPlayer)
                        .message(header)
                        .build()
                );
            }
        }

        Player player = Bukkit.getPlayer(fPlayer.uuid());
        if (player == null) return Component.empty();

        if (packetProvider.getServerVersion().isOlderThan(ServerVersion.V_1_13_1)) return Component.empty();

        try {
            header = player.getPlayerListHeader();
        } catch (NoSuchMethodError _) {
            return Component.empty();
        }
        if (header == null) return Component.empty();

        return componentSerializer.fromLegacy(header);
    }

    @Override
    public @NonNull Component getPlayerListFooter(@NonNull FPlayer fPlayer) {
        MinecraftFooterModule footerModuleInstance = footerModule.get();

        String footer;
        if (!moduleController.get().isDisabledFor(footerModuleInstance, fPlayer)) {
            footer = footerModuleInstance.getCurrentMessage(fPlayer);
            if (footer != null) {
                return messagePipeline.build(MessageContext.builder()
                        .module(ModuleName.MESSAGE_TAB_FOOTER)
                        .sender(fPlayer)
                        .message(footer)
                        .build()
                );
            }
        }

        Player player = Bukkit.getPlayer(fPlayer.uuid());
        if (player == null) return Component.empty();

        if (packetProvider.getServerVersion().isOlderThan(ServerVersion.V_1_13_1)) return Component.empty();

        try {
            footer = player.getPlayerListFooter();
        } catch (NoSuchMethodError _) {
            return Component.empty();
        }
        if (footer == null) return Component.empty();

        return componentSerializer.fromLegacy(footer);
    }

    @Override
    public Statistics getStatistics(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return null;

        return new Statistics(
                Math.round(player.getHealth() * 10.0) / 10.0,
                attributesProvider.getArmorValue(player),
                player.getLevel(),
                player.getFoodLevel(),
                attributesProvider.getAttackDamage(player)
        );
    }

    @Override
    public double distance(@NonNull UUID first, @NonNull UUID second) {
        if (first.equals(second)) return 0.0;

        Player firstPlayer = Bukkit.getPlayer(first);
        if (firstPlayer == null) return -1.0;

        Player secondPlayer = Bukkit.getPlayer(second);
        if (secondPlayer == null) return -1.0;

        Location firstLocation = firstPlayer.getLocation();
        World world = firstLocation.getWorld();
        if (world == null) return -1.0;

        Location secondLocation = secondPlayer.getLocation();
        if (!world.equals(secondLocation.getWorld())) return -1.0;

        return firstLocation.distance(secondLocation);
    }

    @Override
    public Coordinates getCoordinates(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return null;

        Location location = player.getLocation();

        return new Coordinates(location.getBlockX(), location.getBlockY(), location.getBlockZ(), location.getYaw(), location.getPitch());
    }

    @Override
    public Object getItem(@NonNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return null;

        PlayerInventory playerInventory = player.getInventory();
        try {
            PlayerInventory.class.getMethod("getItemInMainHand");
            return playerInventory.getItemInMainHand().getType() == Material.AIR
                    ? playerInventory.getItemInOffHand()
                    : playerInventory.getItemInMainHand();

        } catch (NoSuchMethodException _) {
            return playerInventory.getItemInHand();
        }
    }

    @Override
    public void updateInventory(@NonNull UUID uuid) {
        if (Bukkit.isPrimaryThread() && !reflectionResolver.isFolia()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) return;

            player.updateInventory();
            return;
        }

        Runnable action = () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) return;

            player.updateInventory();
        };

        if (reflectionResolver.isFolia()) {
            taskScheduler.get().runRegion(fPlayerService.get().getFPlayer(uuid), action::run);
        } else {
            taskScheduler.get().runSync(action::run);
        }
    }

    @Override
    public @NonNull List<UUID> getOnlinePlayers() {
        return Bukkit.getOnlinePlayers().stream()
                .map(Entity::getUniqueId)
                .toList();
    }

    @Override
    public @NonNull Set<UUID> findPlayersWhoCanSee(@NonNull UUID uuid, double x, double y, double z) {
        return nearbyService.get().getNearbyPlayers(uuid, Math.max(x, z));
    }

    @Override
    public @NonNull List<Integer> getPassengers(UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return List.of();

        return passengersProvider.getPassengers(player);
    }

    @Override
    public @Nullable PlayTime getPlayedTime(FPlayer fPlayer) {
        Player onlinePlayer = Bukkit.getPlayer(fPlayer.uuid());
        OfflinePlayer offlinePlayer = onlinePlayer != null ? onlinePlayer : Bukkit.getOfflinePlayer(fPlayer.uuid());

        long playedMillis = 0L;
        try {
            Statistic playStatistic = getPlayTimeStatistic();
            if (playStatistic != null) {
                playedMillis = (onlinePlayer != null
                        ? onlinePlayer.getStatistic(playStatistic)
                        : offlinePlayer.getStatistic(playStatistic)) * 50L;
            }
        } catch (NoSuchMethodError | NoSuchFieldError | IllegalArgumentException _) {
        }

        return new PlayTime(-1, fPlayer.id(), offlinePlayer.getFirstPlayed(), offlinePlayer.getLastPlayed(), playedMillis, 1);
    }

    private @Nullable Statistic getPlayTimeStatistic() {
        try {
            return Statistic.PLAY_ONE_MINUTE;
        } catch (NoSuchFieldError _) {
            try {
                return Statistic.valueOf("PLAY_ONE_TICK");
            } catch (IllegalArgumentException _) {
                return null;
            }
        }
    }

    @Override
    public void kick(FPlayer fPlayer, Component reason) {
        packetSender.send(fPlayer, new WrapperPlayServerDisconnect(reason));
    }
}