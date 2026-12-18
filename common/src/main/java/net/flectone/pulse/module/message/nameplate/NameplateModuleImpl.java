package net.flectone.pulse.module.message.nameplate;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.Destination;
import net.flectone.pulse.model.value.HeadText;
import net.flectone.pulse.model.value.Ticker;
import net.flectone.pulse.module.message.nameplate.listener.NameplatePulseListener;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.render.HeadTextRender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.NearbyService;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class NameplateModuleImpl implements NameplateModule {

    private static final MessageFlag[] NAMEPLATE_FLAGS = {
            MessageFlag.MENTION_MODULE,
            MessageFlag.INTERACTIVE_CHAT_COMPAT,
            MessageFlag.QUESTIONANSWER_MODULE
    };
    private static final boolean[] NAMEPLATE_STATES = {false, false, false};

    private final Map<UUID, Long> lastRefreshTicks = new ConcurrentHashMap<>();

    private final FileFacade fileFacade;
    private final SocialService socialService;
    private final TaskScheduler taskScheduler;
    private final HeadTextRender headTextRender;
    private final MessagePipeline messagePipeline;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final NearbyService nearbyService;
    private final ModuleController moduleController;
    private final FPlayerService fPlayerService;
    private final ListenerRegistry listenerRegistry;

    @Override
    public void onEnable() {
        Ticker ticker = config().ticker();
        if (ticker.enable()) {
            taskScheduler.runPlayerAsyncTimer(this::show, ticker.period());
        }

        listenerRegistry.register(NameplatePulseListener.class);
    }

    @Override
    public void onDisable() {
        lastRefreshTicks.clear();
    }

    @Override
    public void remove(UUID uuid) {
        lastRefreshTicks.remove(uuid);
    }

    @Override
    public ModuleName name() {
        return ModuleName.MESSAGE_NAMEPLATE;
    }

    @Override
    public Message.Nameplate config() {
        return fileFacade.message().nameplate();
    }

    @Override
    public Permission.Message.Nameplate permission() {
        return fileFacade.permission().message().nameplate();
    }

    @Override
    public Localization.Message.Nameplate localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).message().nameplate();
    }

    @Override
    public void show(FPlayer fPlayer) {
        if (moduleController.isDisabledFor(this, fPlayer)) return;
        if (config().destination().type() != Destination.Type.HEAD_TEXT) return;
        if (!headTextRender.isCorrectHolder(fPlayer.uuid())) return;

        HeadText headText = config().destination().headText();
        HeadText.HeadTextBuilder headTextBuilder = headText.toBuilder();

        if (!headText.isPermanent()) {
            headTextBuilder = headTextBuilder.lifeTime(HeadText.PERMANENT);
        }

        PlatformPlayerAdapter.Coordinates holderCoordinates = platformPlayerAdapter.getCoordinates(fPlayer);
        if (holderCoordinates == null) return;

        String holderWorld = platformPlayerAdapter.getWorldName(fPlayer);

        Map<Long, Component> groupCache = isFullRefresh(fPlayer) ? null : new HashMap<>();

        if (!headTextRender.isPerReceiver()) {
            renderNameplate(fPlayer, fPlayer, headText, headTextBuilder, holderCoordinates, holderWorld, groupCache);
            return;
        }

        for (UUID player : nearbyService.getNearbyPlayers(fPlayer.uuid(), headText.distance())) {
            FPlayer viewer = fPlayerService.getFPlayer(player);
            if (viewer.isUnknown()) continue;

            renderNameplate(fPlayer, viewer, headText, headTextBuilder, holderCoordinates, holderWorld, groupCache);
        }
    }

    private void renderNameplate(FPlayer holder,
                                 FPlayer receiver,
                                 HeadText headText,
                                 HeadText.HeadTextBuilder headTextBuilder,
                                 PlatformPlayerAdapter.Coordinates holderCoordinates,
                                 String holderWorld,
                                 Map<Long, Component> groupCache) {
        List<String> lines = localization(receiver).values().lines();
        headTextBuilder.maxCount(lines.size());

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(lines.size() - i - 1);
            headTextRender.render(this.name(), holder, receiver, resolver -> messagePipeline.build(MessageContext.builder()
                    .module(this.name())
                    .sender(holder)
                    .receiver(resolver)
                    .message(line)
                    .flags(NAMEPLATE_FLAGS, NAMEPLATE_STATES)
                    .build()
            ), headTextBuilder.row(headText.row() + i).build(), holderCoordinates, holderWorld, groupCache);
        }
    }

    private boolean isFullRefresh(FPlayer fPlayer) {
        long refreshTicks = config().refresh();
        if (refreshTicks <= 0) return false;

        long currentTick = taskScheduler.getCurrentTick();
        Long lastRefreshTick = lastRefreshTicks.get(fPlayer.uuid());
        if (lastRefreshTick == null) {
            long offset = Math.floorMod(fPlayer.uuid().hashCode(), refreshTicks);
            lastRefreshTicks.put(fPlayer.uuid(), currentTick - offset);
            return true;
        }

        if (currentTick - lastRefreshTick < refreshTicks) return false;

        lastRefreshTicks.put(fPlayer.uuid(), currentTick);

        return true;
    }

}
