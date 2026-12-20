package net.flectone.pulse.e2e.platform;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("Concurrency and mid-traffic hot-reload stress")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = false
)
class ConcurrencyAndHotReloadStressE2ETest {

    private static final int BOT_COUNT = 10;

    @Test
    @DisplayName("should survive 10 concurrent clients chatting during a live hot-reload with zero server errors")
    void shouldSurviveTenConcurrentClientsChattingDuringLiveHotReload(TestServer server) throws Exception {
        // given
        List<MinecraftClient> bots = new ArrayList<>(BOT_COUNT);
        ExecutorService pool = Executors.newFixedThreadPool(BOT_COUNT);

        try {
            List<Future<MinecraftClient>> connectFutures = new ArrayList<>(BOT_COUNT);
            for (int i = 0; i < BOT_COUNT; i++) {
                String name = "LoadBot" + i;
                connectFutures.add(pool.submit(() -> (MinecraftClient) server.connectClient(name)));
            }

            for (Future<MinecraftClient> future : connectFutures) {
                bots.add(future.get(20, TimeUnit.SECONDS));
            }

            bots.get(0).expectChat().containsPlain("LoadBot0").within(Duration.ofSeconds(8));
            double y = bots.get(0).y();
            for (int i = 0; i < bots.size(); i++) {
                server.nativeBridge().teleportPlayer("LoadBot" + i, null, i * 2.0, y, 0);
            }

            // when
            // blast concurrent chat, /tell, and @mentions while firing /flectonepulse reload mid-flight
            CountDownLatch startGate = new CountDownLatch(1);
            List<Future<?>> workerFutures = new ArrayList<>(BOT_COUNT);
            for (int i = 0; i < BOT_COUNT; i++) {
                int index = i;
                MinecraftClient bot = bots.get(i);
                String targetName = "LoadBot" + ((i + 1) % BOT_COUNT);
                workerFutures.add(pool.submit(() -> {
                    try {
                        startGate.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        return;
                    }

                    for (int round = 0; round < 3; round++) {
                        bot.sendChat("BurstLocal_" + index + "_" + round);
                        bot.sendChat("!BurstGlobal_" + index + "_" + round + " @" + targetName);
                        bot.sendCommand("/tell " + targetName + " BurstTell_" + index + "_" + round);
                        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(120));
                    }
                }));
            }

            startGate.countDown();
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(150));
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            for (Future<?> future : workerFutures) {
                future.get(30, TimeUnit.SECONDS);
            }

            // then
            // all 10 clients stay connected and chat + TabList remain healthy
            for (MinecraftClient bot : bots) {
                assertTrue(bot.isConnected(), "Expected " + bot.username() + " to stay connected after concurrent reload");
            }

            MinecraftClient sender = bots.get(0);
            MinecraftClient receiver = bots.get(1);
            long postReloadMark = receiver.mark();
            sender.sendChat("PostStressReloadHealthy");
            receiver.expectChat().since(postReloadMark).containsPlain("PostStressReloadHealthy").within(Duration.ofSeconds(6));

            receiver.tabList().awaitEntry(
                    sender.username(),
                    entry -> entry.displayNamePlain().contains(sender.username()) && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );
        } finally {
            pool.shutdownNow();
            for (MinecraftClient bot : bots) {
                bot.disconnect();
            }
        }
    }
}
