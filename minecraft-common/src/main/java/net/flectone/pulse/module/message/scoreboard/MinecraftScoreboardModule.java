package net.flectone.pulse.module.message.scoreboard;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.attribute.Attributes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateAttributes;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.FlectonePulseAPI;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.Ticker;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.module.message.scoreboard.listener.MinecraftPacketScoreboardListener;
import net.flectone.pulse.module.message.scoreboard.model.Team;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
public class MinecraftScoreboardModule extends ScoreboardModuleImpl {

    private static final int ATTRIBUTE_BASE_VALUE = 64;

    private final Map<UUID, Map<UUID, Team>> playerReceiverTeamMap = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastRefreshTicks = new ConcurrentHashMap<>();

    private final ListenerRegistry listenerRegistry;
    private final TaskScheduler taskScheduler;
    private final MessagePipeline messagePipeline;
    private final MinecraftPacketSender packetSender;
    private final MinecraftPacketProvider packetProvider;
    private final ModuleController moduleController;
    private final LazyInstance<IntegrationModule> integrationModule;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final FPlayerService fPlayerService;

    @Inject
    public MinecraftScoreboardModule(FileFacade fileFacade,
                                     TaskScheduler taskScheduler,
                                     MessagePipeline messagePipeline,
                                     MinecraftPacketSender packetSender,
                                     MinecraftPacketProvider packetProvider,
                                     ListenerRegistry listenerRegistry,
                                     PlatformPlayerAdapter platformPlayerAdapter,
                                     ModuleController moduleController,
                                     LazyInstance<IntegrationModule> integrationModule,
                                     SocialService socialService,
                                     FPlayerService fPlayerService) {
        super(fileFacade, listenerRegistry, platformPlayerAdapter, socialService);

        this.listenerRegistry = listenerRegistry;
        this.taskScheduler = taskScheduler;
        this.messagePipeline = messagePipeline;
        this.packetSender = packetSender;
        this.packetProvider = packetProvider;
        this.moduleController = moduleController;
        this.integrationModule = integrationModule;
        this.platformPlayerAdapter = platformPlayerAdapter;
        this.fPlayerService = fPlayerService;
    }

    @Override
    public void onEnable() {
        super.onEnable();

        listenerRegistry.register(MinecraftPacketScoreboardListener.class);

        if (packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_26_2) && !config().nameVisible()) {
            sendForAll(false);
        }

        Ticker ticker = config().ticker();
        if (ticker.enable()) {
            taskScheduler.runPlayerAsyncTimer(this::createOrUpdate, ticker.period());
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();

        playerReceiverTeamMap.values().forEach(teamMap ->
                teamMap.forEach((uuid, team) ->
                        send(uuid, team, WrapperPlayServerTeams.TeamMode.REMOVE)
                )
        );

        if (!FlectonePulseAPI.isDisabling() && packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_26_2)) {
            sendForAll(true);
        }

        playerReceiverTeamMap.clear();
        lastRefreshTicks.clear();
    }

    @Override
    public void createOrUpdate(@NonNull FPlayer fPlayer) {
        taskScheduler.runAsync(() -> {
            if (moduleController.isDisabledFor(this, fPlayer)) return;

            Map<Integer, Team> groupCache = isFullRefresh(fPlayer.uuid()) ? null : new HashMap<>();

            fPlayerService.getPlatformFPlayers().forEach(fReceiver -> {
                createOrUpdate(fPlayer, fReceiver, groupCache);

                if (!hasTeam(fReceiver, fPlayer)) {
                    createOrUpdate(fReceiver, fPlayer);
                }
            });
        });
    }

    @Override
    public void remove(@NonNull FPlayer fPlayer) {
        taskScheduler.runAsync(() -> {
            lastRefreshTicks.remove(fPlayer.uuid());

            Map<UUID, Team> receivers = playerReceiverTeamMap.remove(fPlayer.uuid());
            if (receivers != null && !receivers.isEmpty()) {
                receivers.forEach((receiver, team) ->
                        send(receiver, team, WrapperPlayServerTeams.TeamMode.REMOVE)
                );
            }

            playerReceiverTeamMap.values().forEach(teamMap -> teamMap.remove(fPlayer.uuid()));
        });
    }

    public boolean hasTeam(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver) {
        return getTeam(fPlayer, fReceiver).isPresent();
    }

    // in new versions 26.2+, name can be hidden using an attribute to avoid problems with displaying name for pets
    // check MinecraftPacketScoreboardListener.class
    public boolean isModernPlayer(UUID uuid) {
        if (config().nameDistance() == -1) return false;
        if (packetProvider.getServerVersion().isOlderThan(ServerVersion.V_26_2)) return false;

        User user = packetProvider.getUser(uuid);
        if (user == null) return false;

        return user.getClientVersion().isNewerThanOrEquals(ClientVersion.V_26_2);
    }

    public void send(@NonNull FPlayer fReceiver, @NonNull Team team, WrapperPlayServerTeams.@NonNull TeamMode teamMode) {
        send(fReceiver.uuid(), team, teamMode);
    }

    public void send(@NonNull UUID receiver, @NonNull Team team, WrapperPlayServerTeams.@NonNull TeamMode teamMode) {
        packetSender.send(receiver, new WrapperPlayServerTeams(team.name(), teamMode, team.info(), List.of(team.owner())), true);
    }

    public void forgetTeam(@NonNull UUID receiver, @NonNull String owner, @Nullable String incomingTeamName) {
        playerReceiverTeamMap.values().forEach(teamMap -> {
            Team team = teamMap.get(receiver);
            if (team != null && team.owner().equals(owner) && teamMap.remove(receiver, team)) {
                if (!team.name().equals(incomingTeamName)) {
                    send(receiver, team, WrapperPlayServerTeams.TeamMode.REMOVE);
                }
            }
        });
    }

    public void sendForAll(boolean visible) {
        List<UUID> onlinePlayers = platformPlayerAdapter.getOnlinePlayers();
        onlinePlayers.forEach(player -> {
            int entityId = platformPlayerAdapter.getEntityId(player);
            if (entityId == 0) return;

            onlinePlayers.stream()
                    .filter(this::isModernPlayer)
                    .forEach(receiver -> send(receiver, entityId, visible));
        });
    }

    public void send(@NonNull UUID receiver, int playerId, boolean visible) {
        packetSender.send(receiver, new WrapperPlayServerUpdateAttributes(
                playerId,
                List.of(new WrapperPlayServerUpdateAttributes.Property(Attributes.NAME_TAG_DISTANCE, visible ? ATTRIBUTE_BASE_VALUE : config().nameDistance(), List.of())))
        );
    }

    private Optional<Team> getTeam(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver) {
        Map<UUID, Team> teamMap = playerReceiverTeamMap.get(fPlayer.uuid());
        if (teamMap == null || teamMap.isEmpty()) return Optional.empty();

        return Optional.ofNullable(teamMap.get(fReceiver.uuid()));
    }

    private void createOrUpdate(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver) {
        createOrUpdate(fPlayer, fReceiver, null);
    }

    private void createOrUpdate(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver, @Nullable Map<Integer, Team> groupCache) {
        Optional<Team> optionalTeam = getTeam(fPlayer, fReceiver);
        Integer previousContents = optionalTeam.map(Team::contents).orElse(null);

        // new info
        Team newTeam = create(fPlayer, fReceiver, previousContents, groupCache);

        if (optionalTeam.isPresent()) {
            Team oldTeam = optionalTeam.get();
            if (newTeam.contents() == oldTeam.contents()) return;

            if (newTeam.name().equals(oldTeam.name())) {
                send(fReceiver, newTeam, WrapperPlayServerTeams.TeamMode.UPDATE);
            } else {
                send(fReceiver, oldTeam, WrapperPlayServerTeams.TeamMode.REMOVE);
                send(fReceiver, newTeam, WrapperPlayServerTeams.TeamMode.CREATE);
            }
        } else {
            send(fReceiver, newTeam, WrapperPlayServerTeams.TeamMode.CREATE);
        }

        // update info
        playerReceiverTeamMap.computeIfAbsent(fPlayer.uuid(), _ -> new ConcurrentHashMap<>()).put(fReceiver.uuid(), newTeam);
    }

    @NonNull
    private Team create(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver, @Nullable Integer previousContents, @Nullable Map<Integer, Team> groupCache) {
        if (groupCache != null && previousContents != null) {
            Team cached = groupCache.get(previousContents);
            if (cached != null) return cached;
        }

        Team team = create(fPlayer, fReceiver);

        if (groupCache != null && previousContents != null) {
            groupCache.put(previousContents, team);
        }

        return team;
    }

    private boolean isFullRefresh(@NonNull UUID uuid) {
        long refreshTicks = config().refresh();
        if (refreshTicks <= 0) return false;

        long currentTick = taskScheduler.getCurrentTick();
        long lastRefreshTick = lastRefreshTicks.getOrDefault(uuid, 0L);
        if (currentTick - lastRefreshTick < refreshTicks) return false;

        lastRefreshTicks.put(uuid, currentTick);

        return true;
    }

    @NonNull
    private Team create(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver) {
        Component prefix = Component.empty();
        if (StringUtils.isNotEmpty(localization(fReceiver).prefix())) {
            prefix = messagePipeline.build(MessageContext.builder()
                    .module(this.name())
                    .sender(fPlayer)
                    .receiver(fReceiver)
                    .message(localization(fReceiver).prefix())
                    .flag(MessageFlag.INVISIBLE_NAME_DETECTION, false)
                    .build()
            );
        }

        Component suffix = Component.empty();
        if (StringUtils.isNotEmpty(localization(fReceiver).suffix())) {
            suffix = messagePipeline.build(MessageContext.builder()
                    .module(this.name())
                    .sender(fPlayer)
                    .receiver(fReceiver)
                    .message(localization(fReceiver).suffix())
                    .flag(MessageFlag.INVISIBLE_NAME_DETECTION, false)
                    .build()
            );
        }

        String teamName = getSortedName(fPlayer);

        WrapperPlayServerTeams.NameTagVisibility tagVisibility = isInvisibleNameFor(fPlayer) && !isModernPlayer(fReceiver.uuid())
                ? WrapperPlayServerTeams.NameTagVisibility.HIDE_FOR_OTHER_TEAMS
                : WrapperPlayServerTeams.NameTagVisibility.ALWAYS;

        NamedTextColor color = getColor(fPlayer, fReceiver);

        WrapperPlayServerTeams.ScoreBoardTeamInfo info = new WrapperPlayServerTeams.ScoreBoardTeamInfo(
                Component.text(teamName),
                prefix,
                suffix,
                tagVisibility,
                config().playerCollisions() ? WrapperPlayServerTeams.CollisionRule.ALWAYS : WrapperPlayServerTeams.CollisionRule.NEVER,
                color,
                WrapperPlayServerTeams.OptionData.NONE
        );

        return new Team(teamName, fPlayer.name(), info, Objects.hash(teamName, fPlayer.name(), prefix, suffix, tagVisibility, color));
    }

    @NonNull
    private NamedTextColor getColor(@NonNull FPlayer fPlayer, @NonNull FPlayer fReceiver) {
        TextColor color = messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(fPlayer)
                .receiver(fReceiver)
                .message(config().color())
                .build()
        ).color();

        return color == null ? NamedTextColor.WHITE : NamedTextColor.nearestTo(color);
    }

    @NonNull
    private String getSortedName(@NonNull FPlayer fPlayer) {
        int weight = integrationModule.get().getSortWeight(fPlayer);

        // 32767 limit
        if (packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_18)) {
            String paddedRank = String.format("%010d", Integer.MAX_VALUE - weight);
            String paddedName = String.format("%-16s", fPlayer.name());
            return paddedRank + paddedName;
        }

        // 16 limit
        int rank = Math.clamp(999999L - weight, 0, 999999);
        String paddedRank = String.format("%06d", rank);
        String truncatedName = fPlayer.name().substring(0, Math.min(fPlayer.name().length(), 10));
        String paddedName = String.format("%-10s", truncatedName);
        return paddedRank + paddedName;
    }

}