package net.flectone.pulse.module.message.vanilla.listener;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.message.vanilla.HytaleVanillaModule;
import net.flectone.pulse.module.message.vanilla.extractor.HytaleComponentExtractor;
import net.flectone.pulse.module.message.vanilla.model.ParsedComponent;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.util.LazyInstance;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class HytaleDeathListener extends DeathSystems.OnDeathSystem {

    public static final String DEATH_TRANSLATION_KEY = "server.death.player";
    public static final String DEATH_KILLED_BY_TRANSLATION_KEY = "server.death.player.killedBy";

    private final LazyInstance<HytaleVanillaModule> hytaleVanillaModule;
    private final HytaleComponentExtractor hytaleComponentExtractor;
    private final FPlayerService fPlayerService;
    private final ModuleController moduleController;

    @Override
    public @Nullable Query<EntityStore> getQuery() {
        return Query.and(Player.getComponentType());
    }

    @Override
    public void onComponentAdded(@NonNull Ref<EntityStore> ref, @NonNull DeathComponent deathComponent, @NonNull Store<EntityStore> store, @NonNull CommandBuffer<EntityStore> commandBuffer) {
        HytaleVanillaModule hytaleVanillaModuleInstance = hytaleVanillaModule.get();
        if (!moduleController.isEnable(hytaleVanillaModuleInstance)) return;

        PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null) return;

        FPlayer fTarget = fPlayerService.getFPlayer(player.getUuid());

        Map<Integer, Object> arguments = HashMap.newHashMap(2);
        arguments.put(0, fTarget);

        com.hypixel.hytale.server.core.Message deathMessage = deathComponent.getDeathMessage();
        if (deathMessage == null) {
            Damage deathInfo = deathComponent.getDeathInfo();
            if (deathInfo != null) {
                deathMessage = deathInfo.getDeathMessage(ref, store);
            }
        }

        Object killer = deathMessage != null
                ? hytaleComponentExtractor.extractArguments(deathMessage.getFormattedMessage()).get(0)
                : null;

        String translationKey;
        if (killer != null) {
            arguments.put(1, killer);
            translationKey = DEATH_KILLED_BY_TRANSLATION_KEY;
        } else {
            translationKey = DEATH_TRANSLATION_KEY;
        }

        Message.Vanilla.VanillaMessage vanillaMessage = hytaleComponentExtractor.getVanillaMessage(translationKey);
        if (vanillaMessage == null) return;

        hytaleVanillaModuleInstance.send(fTarget, new ParsedComponent(translationKey, vanillaMessage, arguments));

    }

}