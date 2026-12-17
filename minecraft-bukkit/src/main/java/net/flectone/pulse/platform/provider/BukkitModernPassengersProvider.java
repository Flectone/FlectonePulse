package net.flectone.pulse.platform.provider;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.resolver.ReflectionResolver;
import net.flectone.pulse.scheduler.BukkitTaskScheduler;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class BukkitModernPassengersProvider implements BukkitPassengersProvider {

    private final ReflectionResolver reflectionResolver;
    private final BukkitTaskScheduler bukkitTaskScheduler;

    @Override
    public List<Integer> getPassengers(Player player) {
        if (reflectionResolver.isFolia()) {
            if (!player.isValid()) {
                return List.of();
            }

            if (bukkitTaskScheduler.isOwnedByCurrentRegion(player)) {
                return getEntityPassengers(player);
            }

            CompletableFuture<List<Integer>> completableFuture = new CompletableFuture<>();

            Runnable cancelHandle = bukkitTaskScheduler.scheduleEntityTask(
                    player,
                    () -> {
                        try {
                            completableFuture.complete(getEntityPassengers(player));
                        } catch (Throwable t) {
                            completableFuture.completeExceptionally(t);
                        }
                    },
                    () -> completableFuture.cancel(false)
            );
            if (cancelHandle == null) {
                return List.of();
            }

            return bukkitTaskScheduler.await(completableFuture, List.of(), "Passengers of " + player.getName());
        }

        return getEntityPassengers(player);
    }

    private List<Integer> getEntityPassengers(Player player) {
        return player.getPassengers().stream()
                .map(Entity::getEntityId)
                .toList();
    }

}
