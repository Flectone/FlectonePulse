package net.flectone.pulse.platform.render;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.kyori.adventure.text.Component;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class HytalyActionBarRender implements ActionBarRender {

    private final HytaleHudService hudService;
    private final TaskScheduler taskScheduler;

    @Override
    public void render(FPlayer fPlayer, Component component, int stayTicks) {
        long actionBarId = hudService.showActionBar(fPlayer, component);

        taskScheduler.runAsyncLater(() -> hudService.hideActionBar(fPlayer, actionBarId), stayTicks + 20L);
    }

}

