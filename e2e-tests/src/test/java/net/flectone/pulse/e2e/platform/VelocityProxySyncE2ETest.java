package net.flectone.pulse.e2e.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.ServerSpec;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStick;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.MinecraftVersion;
import net.flectone.debugstick.minecraft.velocity.VelocityServerCluster;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@Tag("e2e")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Velocity proxy cluster sync and TabList consistency")
class VelocityProxySyncE2ETest {

    private DebugStick debugStick;
    private VelocityServerCluster cluster;
    private Path lobbyDir;
    private Path survivalDir;
    private Path sharedDbBase;
    private int proxyErrorMark;
    private int lobbyErrorMark;
    private int survivalErrorMark;

    @BeforeAll
    void startCluster() throws IOException {
        Path flectonePulseJar = FlectonePulseTestSupport.resolvePluginJar();
        MinecraftVersion version = MinecraftVersion.of(ServerVersion.V_1_21_4);

        Path clusterRoot = Files.createTempDirectory("flectonepulse-velocity-e2e-");
        Path proxyDir = Files.createDirectories(clusterRoot.resolve("proxy"));
        this.lobbyDir = Files.createDirectories(clusterRoot.resolve("lobby"));
        this.survivalDir = Files.createDirectories(clusterRoot.resolve("survival"));
        this.sharedDbBase = clusterRoot.resolve("shared-flectonepulse");

        ServerSpec proxySpec = ServerSpec.builder()
                .platform(Platform.VELOCITY)
                .version(version)
                .workingDirectory(proxyDir)
                .plugin(flectonePulseJar)
                .enableBridge(true)
                .build();

        ServerSpec lobbySpec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(version)
                .workingDirectory(lobbyDir)
                .plugin(flectonePulseJar)
                .enableBridge(true)
                .build());

        ServerSpec survivalSpec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(version)
                .workingDirectory(survivalDir)
                .plugin(flectonePulseJar)
                .enableBridge(true)
                .build());

        Map<String, ServerSpec> backends = new LinkedHashMap<>();
        backends.put("lobby", lobbySpec);
        backends.put("survival", survivalSpec);

        this.debugStick = DebugStick.create();
        this.cluster = debugStick.startVelocityCluster(proxySpec, backends, VelocityServerCluster.ForwardingMode.MODERN);
        FlectonePulseTestSupport.cacheDownloadedLibraries(lobbyDir, Platform.PAPER);

        configureVelocityBackend(cluster.backend("lobby"), lobbyDir, "lobby", sharedDbBase);
        configureVelocityBackend(cluster.backend("survival"), survivalDir, "survival", sharedDbBase);
    }

    @BeforeEach
    void markClusterErrors() {
        this.proxyErrorMark = cluster.proxy().logWatcher().markErrors();
        this.lobbyErrorMark = cluster.backend("lobby").logWatcher().markErrors();
        this.survivalErrorMark = cluster.backend("survival").logWatcher().markErrors();
    }

    @AfterEach
    void assertClusterNoErrorsSinceStart() {
        cluster.proxy().logWatcher().assertNoErrorsSince(proxyErrorMark);
        cluster.backend("lobby").logWatcher().assertNoErrorsSince(lobbyErrorMark);
        cluster.backend("survival").logWatcher().assertNoErrorsSince(survivalErrorMark);
    }

    @AfterAll
    void stopCluster() {
        if (cluster != null) {
            cluster.close();
        }

        if (debugStick != null) {
            debugStick.close();
        }
    }

    @Test
    @DisplayName("should sync global chat and /broadcast across Velocity backends while isolating local chat")
    void shouldSyncGlobalChatAndBroadcastsWhileIsolatingLocalChat() {
        // given
        MinecraftClient alice = (MinecraftClient) cluster.proxy().connectClient("ChatPrxAlice");
        MinecraftClient bob = (MinecraftClient) cluster.proxy().connectClient("ChatPrxBob");

        try {
            assertEquals("lobby", cluster.currentServerOf("ChatPrxAlice"));
            assertEquals("lobby", cluster.currentServerOf("ChatPrxBob"));

            alice.expectChat().containsPlain("ChatPrxAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("ChatPrxBob").within(Duration.ofSeconds(8));

            long bobSwitchMark = bob.mark();
            switchServerAndAwait(bob, "survival");
            bob.tabList().awaitEntry("ChatPrxAlice", entry -> entry.listed(), Duration.ofSeconds(10));
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(500));

            // when & then
            // 1. Global chat ('!') syncs from lobby to survival via Velocity
            long bobGlobalMark = Math.max(bobSwitchMark, bob.mark());
            alice.sendChat("!CrossServerGlobalHello");
            bob.expectChat().since(bobGlobalMark).containsPlain("CrossServerGlobalHello").within(Duration.ofSeconds(8));

            // when & then
            // 2. Local chat stays isolated on lobby
            long bobLocalMark = bob.mark();
            alice.sendChat("LobbyOnlyLocalMessage");
            bob.expectChat().since(bobLocalMark).containsPlain("LobbyOnlyLocalMessage").assertAbsentFor(Duration.ofMillis(800));

            // when & then
            // 3. /broadcast reaches both backends
            long aliceBroadcastMark = alice.mark();
            long bobBroadcastMark = bob.mark();
            cluster.backend("lobby").nativeBridge().executeConsoleCommand("broadcast CrossServerBroadcastAnnouncement");
            alice.expectChat().since(aliceBroadcastMark).containsPlain("CrossServerBroadcastAnnouncement").within(Duration.ofSeconds(8));
            bob.expectChat().since(bobBroadcastMark).containsPlain("CrossServerBroadcastAnnouncement").within(Duration.ofSeconds(8));
            assertTrue(alice.isConnected() && bob.isConnected());
        } finally {
            alice.disconnect();
            bob.disconnect();
        }
    }

    @Test
    @DisplayName("should sync cross-server /mute and /unmute across Velocity backends")
    void shouldSyncCrossServerMuteAndUnmuteAcrossBackends() {
        // given
        MinecraftClient alice = (MinecraftClient) cluster.proxy().connectClient("MutePrxAlice");
        MinecraftClient bob = (MinecraftClient) cluster.proxy().connectClient("MutePrxBob");

        try {
            alice.expectChat().containsPlain("MutePrxAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("MutePrxBob").within(Duration.ofSeconds(8));

            switchServerAndAwait(bob, "survival");
            bob.tabList().awaitEntry("MutePrxAlice", entry -> entry.listed(), Duration.ofSeconds(10));
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(500));

            // when & then
            // mute issued on survival blocks Alice on lobby
            long aliceMuteMark = alice.mark();
            cluster.backend("survival").nativeBridge().executeConsoleCommand("mute MutePrxAlice 5m CrossServerMuteReason");
            alice.expectChat()
                    .since(aliceMuteMark)
                    .containsPlain("MutePrxAlice")
                    .hasHoverText("CrossServerMuteReason")
                    .within(Duration.ofSeconds(8));

            long aliceBlockedMark = alice.mark();
            long bobBlockedMark = bob.mark();
            alice.sendChat("!MutedAcrossProxy");
            alice.expectChat().since(aliceBlockedMark).containsPlain("You are muted").within(Duration.ofSeconds(8));
            bob.expectChat().since(bobBlockedMark).containsPlain("MutedAcrossProxy").assertAbsentFor(Duration.ofMillis(900));

            // when & then
            // unmute restores global chat across proxy
            long aliceUnmuteMark = alice.mark();
            cluster.backend("lobby").nativeBridge().executeConsoleCommand("unmute MutePrxAlice");
            alice.expectChat().since(aliceUnmuteMark).containsPlain("unmuted").containsPlain("MutePrxAlice").within(Duration.ofSeconds(8));

            long bobRestoredMark = bob.mark();
            alice.sendChat("!RestoredAfterProxyUnmute");
            bob.expectChat().since(bobRestoredMark).containsPlain("RestoredAfterProxyUnmute").within(Duration.ofSeconds(8));
        } finally {
            alice.disconnect();
            bob.disconnect();
        }
    }

    @Test
    @DisplayName("should preserve proxy TabList consistency during rapid server switches and remove disconnected players")
    void shouldPreserveProxyTabListConsistencyDuringRapidSwitches() {
        // given
        MinecraftClient alice = (MinecraftClient) cluster.proxy().connectClient("TabPrxAlice");
        MinecraftClient bob = (MinecraftClient) cluster.proxy().connectClient("TabPrxBob");

        try {
            bob.tabList().awaitEntry("TabPrxAlice", entry -> entry.listed(), Duration.ofSeconds(10));
            alice.tabList().awaitEntry("TabPrxBob", entry -> entry.listed(), Duration.ofSeconds(10));
            assertEquals(1, bob.tabList().entries("TabPrxAlice").size());

            // when & then
            // rapid hops across backends keep single TabList entry with no duplicates or drops
            String[] hops = {"survival", "lobby", "survival"};
            for (String targetServer : hops) {
                switchServerAndAwait(alice, targetServer);
                bob.tabList().awaitEntry("TabPrxAlice", entry -> entry.listed(), Duration.ofSeconds(10));
                assertEquals(
                        1,
                        bob.tabList().entries("TabPrxAlice").size(),
                        "TabPrxBob must see exactly one TabEntry for TabPrxAlice after switch to " + targetServer
                );

                alice.tabList().awaitEntry("TabPrxBob", entry -> entry.listed(), Duration.ofSeconds(10));
                assertEquals(
                        1,
                        alice.tabList().entries("TabPrxBob").size(),
                        "TabPrxAlice must see exactly one TabEntry for TabPrxBob after switch to " + targetServer
                );
            }

            // when & then
            // disconnecting on a remote backend cleanly removes TabList entry with no ghost
            assertEquals("survival", cluster.currentServerOf("TabPrxAlice"));
            assertEquals("lobby", cluster.currentServerOf("TabPrxBob"));
            alice.disconnect();
            bob.tabList().awaitRemoved("TabPrxAlice", Duration.ofSeconds(12));

            // when & then
            // reconnecting restores exactly one listed entry
            alice = (MinecraftClient) cluster.proxy().connectClient("TabPrxAlice");
            bob.tabList().awaitEntry("TabPrxAlice", entry -> entry.listed(), Duration.ofSeconds(10));
            assertEquals(1, bob.tabList().entries("TabPrxAlice").size());
        } finally {
            alice.disconnect();
            bob.disconnect();
        }
    }

    @Test
    @DisplayName("should sync cross-server /tell, /reply, and /ignore across Velocity backends")
    void shouldSyncCrossServerTellReplyAndIgnoreAcrossBackends() {
        // given
        MinecraftClient alice = (MinecraftClient) cluster.proxy().connectClient("SocPrxAlice");
        MinecraftClient bob = (MinecraftClient) cluster.proxy().connectClient("SocPrxBob");

        try {
            alice.expectChat().containsPlain("SocPrxAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("SocPrxBob").within(Duration.ofSeconds(8));

            switchServerAndAwait(bob, "survival");
            bob.tabList().awaitEntry("SocPrxAlice", entry -> entry.listed(), Duration.ofSeconds(10));
            alice.tabList().awaitEntry("SocPrxBob", entry -> entry.listed(), Duration.ofSeconds(10));
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(2500));

            // when & then
            // 1. Cross-server /tell and /reply
            long bobTellMark = bob.mark();
            alice.sendCommand("/tell SocPrxBob CrossServerSecretTell");
            bob.expectChat().since(bobTellMark).containsPlain("CrossServerSecretTell").within(Duration.ofSeconds(8));

            long aliceReplyMark = alice.mark();
            long bobReplyMark = bob.mark();
            bob.sendCommand("/reply CrossServerSecretReply");
            alice.expectChat().since(aliceReplyMark).containsPlain("CrossServerSecretReply").within(Duration.ofSeconds(8));
            bob.expectChat().since(bobReplyMark).containsPlain("CrossServerSecretReply").within(Duration.ofSeconds(8));

            // when & then
            // 2. Cross-server /ignore blocks global chat and /tell until unignored
            long ignoreConfirm = bob.mark();
            bob.sendCommand("/ignore SocPrxAlice");
            bob.expectChat().since(ignoreConfirm).containsPlain("You ignore SocPrxAlice").within(Duration.ofSeconds(8));
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(400));

            long bobBlockedGlobal = bob.mark();
            alice.sendChat("!IgnoredAcrossProxy");
            bob.expectChat().since(bobBlockedGlobal).containsPlain("IgnoredAcrossProxy").assertAbsentFor(Duration.ofMillis(900));

            long bobBlockedTell = bob.mark();
            alice.sendCommand("/tell SocPrxBob IgnoredTellAcrossProxy");
            bob.expectChat().since(bobBlockedTell).containsPlain("IgnoredTellAcrossProxy").assertAbsentFor(Duration.ofMillis(900));

            long unignoreConfirm = bob.mark();
            bob.sendCommand("/ignore SocPrxAlice");
            bob.expectChat().since(unignoreConfirm).containsPlain("You unignore SocPrxAlice").within(Duration.ofSeconds(8));
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(400));

            long bobRestoredTell = bob.mark();
            alice.sendCommand("/tell SocPrxBob RestoredTellAfterUnignore");
            bob.expectChat().since(bobRestoredTell).containsPlain("RestoredTellAfterUnignore").within(Duration.ofSeconds(8));
        } finally {
            alice.disconnect();
            bob.disconnect();
        }
    }

    @Test
    @DisplayName("should persist mute enforcement and TabList lock icon across server switches")
    void shouldPersistMuteAndTabIconAcrossServerSwitch() {
        // given
        MinecraftClient alice = (MinecraftClient) cluster.proxy().connectClient("SwMutAlice");
        MinecraftClient bob = (MinecraftClient) cluster.proxy().connectClient("SwMutBob");

        try {
            alice.expectChat().containsPlain("SwMutAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("SwMutBob").within(Duration.ofSeconds(8));
            switchServerAndAwait(bob, "survival");

            // when
            long muteMark = alice.mark();
            cluster.backend("lobby").nativeBridge().executeConsoleCommand("mute SwMutAlice 5m SwitchPersistentMute");
            alice.expectChat().since(muteMark).hasHoverText("SwitchPersistentMute").within(Duration.ofSeconds(8));
            switchServerAndAwait(alice, "survival");

            // then
            bob.tabList().awaitEntry("SwMutAlice", entry -> entry.displayNamePlain().contains("🔒"), Duration.ofSeconds(10));

            long bobMutedOnSurvival = bob.mark();
            alice.sendChat("!StillMutedAfterSwitch");
            bob.expectChat().since(bobMutedOnSurvival).containsPlain("StillMutedAfterSwitch").assertAbsentFor(Duration.ofMillis(800));

            cluster.backend("survival").nativeBridge().executeConsoleCommand("unmute SwMutAlice");
        } finally {
            alice.disconnect();
            bob.disconnect();
        }
    }

    @Test
    @DisplayName("should clear switching state on KickedFromServerEvent so later disconnect leaves no ghost TabList entry")
    void shouldClearSwitchingStateAfterRejectedSwitchIntoMaintenance() {
        // given
        MinecraftClient alice = (MinecraftClient) cluster.proxy().connectClient("GhostAlice");
        MinecraftClient bob = (MinecraftClient) cluster.proxy().connectClient("GhostBob");

        try {
            alice.expectChat().containsPlain("GhostAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("GhostBob").within(Duration.ofSeconds(8));

            switchServerAndAwait(bob, "survival");
            bob.tabList().awaitEntry("GhostAlice", entry -> entry.listed(), Duration.ofSeconds(10));

            // when
            // switch into maintenance-locked survival is rejected by KickedFromServerEvent
            long maintenanceOnMark = cluster.backend("survival").logWatcher().markLogs();
            cluster.backend("survival").nativeBridge().executeConsoleCommand("maintenance on");
            try {
                cluster.backend("survival").logWatcher().awaitLogSince(
                        maintenanceOnMark,
                        line -> FlectonePulseTestSupport.stripAnsi(line).contains("Enabled server maintenance"),
                        Duration.ofSeconds(8),
                        "maintenance on"
                );

                Map<String, Object> rejectedSwitch = cluster.switchPlayerServer("GhostAlice", "survival");
                assertFalse(
                        Boolean.TRUE.equals(rejectedSwitch.get("successful")),
                        "Switch into maintenance-locked survival should be rejected"
                );
                assertEquals("lobby", cluster.currentServerOf("GhostAlice"));
            } finally {
                long maintenanceOffMark = cluster.backend("survival").logWatcher().markLogs();
                cluster.backend("survival").nativeBridge().executeConsoleCommand("maintenance end");
                cluster.backend("survival").logWatcher().awaitLogSince(
                        maintenanceOffMark,
                        line -> FlectonePulseTestSupport.stripAnsi(line).contains("Disabled server maintenance"),
                        Duration.ofSeconds(8),
                        "maintenance end"
                );
            }

            // then
            // disconnecting Alice leaves no ghost entry on survival
            alice.disconnect();
            bob.tabList().awaitRemoved("GhostAlice", Duration.ofSeconds(12));
        } finally {
            alice.disconnect();
            bob.disconnect();
        }
    }

    private void switchServerAndAwait(MinecraftClient client, String targetServer) {
        int joinsBefore = client.joinCount();
        Map<String, Object> result = cluster.switchPlayerServer(client.username(), targetServer);
        assertEquals(Boolean.TRUE, result.get("successful"), "Expected Velocity switch of " + client.username() + " to " + targetServer + " to succeed");
        client.awaitNextJoin(joinsBefore, Duration.ofSeconds(12));
        assertEquals(targetServer, cluster.currentServerOf(client.username()));
    }

    private static void configureVelocityBackend(TestServer backend, Path backendDir, String serverName, Path sharedDbBase) {
        FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "proxy.velocity", "true");
        FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "server", "\"" + serverName + "\"");

        String externalDbType = System.getProperty("flectonepulse.e2e.db.type", "").trim();
        if (!externalDbType.isEmpty() && !externalDbType.equalsIgnoreCase("SQLITE")) {
            String host = System.getProperty("flectonepulse.e2e.db.host", "127.0.0.1");
            String port = System.getProperty("flectonepulse.e2e.db.port", "3306");
            String name = System.getProperty("flectonepulse.e2e.db.name", "flectonepulse");
            String user = System.getProperty("flectonepulse.e2e.db.user", "root");
            String password = System.getProperty("flectonepulse.e2e.db.password", "flectonepulse");

            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.type", externalDbType.toUpperCase());
            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.host", "\"" + host + "\"");
            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.port", "\"" + port + "\"");
            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.name", "\"" + name + "\"");
            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.user", "\"" + user + "\"");
            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.password", "\"" + password + "\"");
        } else {
            Path pluginDir = backendDir.resolve("plugins/FlectonePulse");
            String relativeDbName = pluginDir.relativize(sharedDbBase).toString().replace('\\', '/');

            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.type", "SQLITE");
            FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/config.yml", "database.name", "\"" + relativeDbName + "\"");
        }

        FlectonePulseTestSupport.updateYamlValue(backend, FlectonePulseTestSupport.MESSAGE_YML, "tab.playerlistname.range", "\"PROXY\"");
        FlectonePulseTestSupport.updateYamlValue(backend, FlectonePulseTestSupport.MESSAGE_YML, "tab.playerlistname.ticker.period", "20");
        FlectonePulseTestSupport.updateYamlValue(backend, "plugins/FlectonePulse/command.yml", "mute.filter_by_server", "false");
        FlectonePulseTestSupport.reloadFlectonePulse(backend);
    }
}
