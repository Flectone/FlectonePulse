package net.flectone.pulse.checker;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.platform.adapter.SpongePlayerAdapter;
import net.flectone.pulse.platform.registry.SpongePermissionRegistry;
import net.flectone.pulse.util.LazyInstance;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.api.util.Tristate;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Singleton
public class SpongePermissionChecker extends PermissionCheckerImpl {

    private final Cache<UUID, Map<String, Tristate>> permissionCache = Caffeine.newBuilder()
            .expireAfterWrite(1, TimeUnit.SECONDS)
            .maximumSize(1000)
            .build();

    private final SpongePlayerAdapter spongePlayerAdapter;

    @Inject
    public SpongePermissionChecker(SpongePlayerAdapter spongePlayerAdapter,
                                   SpongePermissionRegistry permissionRegistry,
                                   LazyInstance<IntegrationModule> integrationModule) {
        super(spongePlayerAdapter, integrationModule, permissionRegistry);

        this.spongePlayerAdapter = spongePlayerAdapter;
    }

    @Override
    public boolean checkPlatform(FPlayer fPlayer, String permission, boolean defaultValue) {
        ServerPlayer player = spongePlayerAdapter.getPlayer(fPlayer.uuid());
        if (player == null) return defaultValue;

        Map<String, Tristate> playerCache = permissionCache.getIfPresent(fPlayer.uuid());
        if (playerCache == null) {
            playerCache = new ConcurrentHashMap<>();
            permissionCache.put(fPlayer.uuid(), playerCache);
        }

        Tristate value = playerCache.get(permission);
        if (value == null) {
            value = spongePlayerAdapter.getSpongePlayer(player).permissionValue(permission);
            playerCache.put(permission, value);
        }

        return value == Tristate.UNDEFINED ? defaultValue : value.asBoolean();
    }

}
