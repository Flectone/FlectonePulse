package net.flectone.pulse.e2e.platform;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.dialog.Dialog;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.ServerSpec;
import net.flectone.debugstick.common.ServerStatus;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStick;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.MinecraftVersion;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("e2e")
@DisplayName("Cross-platform and multi-version live servers")
class CrossPlatformE2ETest {

    @Test
    @DisplayName("should run cleanly on live Folia 1.21.4 with regionized chat, TextDisplay bubbles, and mute")
    void runsFlectonePulseCleanlyOnLiveFolia1214(@TempDir Path workDir) {
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.FOLIA)
                .version(MinecraftVersion.of(ServerVersion.V_1_21_4))
                .workingDirectory(workDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            MinecraftClient alice = (MinecraftClient) server.connectClient("FoliaAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("FoliaBob");

            alice.expectChat().containsPlain("FoliaAlice").within(Duration.ofSeconds(6));
            bob.expectChat().containsPlain("FoliaBob").within(Duration.ofSeconds(6));

            // TabList formatting via FlectonePulse on Folia
            bob.tabList().awaitEntry(
                    "FoliaAlice",
                    entry -> entry.displayNamePlain().contains("FoliaAlice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            // Local chat + TextDisplay bubble on Folia regionized scheduler
            bob.entities().awaitPassengerOf(
                    alice.entityId(),
                    entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("FoliaAlice"),
                    Duration.ofSeconds(8),
                    "Folia initial Nameplate"
            );

            long chatMark = bob.mark();
            alice.sendChat("HelloFromFoliaRegion");
            bob.expectChat().since(chatMark).containsPlain("HelloFromFoliaRegion").within(Duration.ofSeconds(6));
            bob.entities().awaitPassengerOf(
                    alice.entityId(),
                    entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("HelloFromFoliaRegion"),
                    Duration.ofSeconds(6),
                    "Folia TextDisplay bubble"
            );

            // Moderation /mute -> block -> /unmute on Folia via GlobalRegionScheduler bridge
            long muteMark = alice.mark();
            server.nativeBridge().executeConsoleCommand("mute FoliaAlice 5m FoliaMuteReason");
            alice.expectChat()
                    .since(muteMark)
                    .containsPlain("FoliaAlice")
                    .hasHoverText("FoliaMuteReason")
                    .within(Duration.ofSeconds(6));

            long blockedMark = bob.mark();
            alice.sendChat("ShouldNotPassFoliaMute");
            bob.expectChat().since(blockedMark).containsPlain("ShouldNotPassFoliaMute").assertAbsentFor(Duration.ofMillis(700));

            long unmuteMark = alice.mark();
            server.nativeBridge().executeConsoleCommand("unmute FoliaAlice");
            alice.expectChat()
                    .since(unmuteMark)
                    .containsPlain("unmuted")
                    .containsPlain("FoliaAlice")
                    .within(Duration.ofSeconds(6));

            long restoredMark = bob.mark();
            alice.sendChat("RestoredOnFolia");
            bob.expectChat().since(restoredMark).containsPlain("RestoredOnFolia").within(Duration.ofSeconds(6));

            server.logWatcher().assertNoErrors();
        }
    }

    @Test
    @DisplayName("should open native SHOW_DIALOG for /chatsetting on live Paper 1.21.11")
    void verifiesPaper12111NativeDialogApiForChatSetting(@TempDir Path workDir) {
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(MinecraftVersion.of(ServerVersion.V_1_21_11))
                .workingDirectory(workDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            MinecraftClient alice = (MinecraftClient) server.connectClient("DlgAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("DlgBob");

            alice.expectChat().containsPlain("DlgAlice").within(Duration.ofSeconds(6));
            bob.expectChat().containsPlain("DlgBob").within(Duration.ofSeconds(6));

            long chatMark = bob.mark();
            alice.sendChat("HelloPaper12111");
            bob.expectChat().since(chatMark).containsPlain("HelloPaper12111").within(Duration.ofSeconds(6));

            bob.tabList().awaitEntry(
                    "DlgAlice",
                    entry -> entry.displayNamePlain().contains("DlgAlice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            // On Paper >= 1.21.6, FlectonePulse's /chatsetting opens a native Minecraft SHOW_DIALOG instead of a chest GUI!
            alice.sendCommand("/chatsetting");
            Dialog dialog = alice.dialogs().awaitOpen(d -> true, Duration.ofSeconds(8));
            assertNotNull(dialog, "Expected /chatsetting on Paper 1.21.11 to open a native SHOW_DIALOG");

            server.logWatcher().assertNoErrors();
        }
    }

    @Test
    @DisplayName("should support modern 26.4.1 protocol and native Dialog API on live Paper 26.4.1")
    void verifiesModernPaper2641ProtocolAndDialogApi(@TempDir Path workDir) {
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(MinecraftVersion.of(ServerVersion.V_26_4_1))
                .workingDirectory(workDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            MinecraftClient alice = (MinecraftClient) server.connectClient("Mod264Alice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("Mod264Bob");

            alice.expectChat().containsPlain("Mod264Alice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("Mod264Bob").within(Duration.ofSeconds(8));

            long chatMark = bob.mark();
            alice.sendChat("HelloPaper2641");
            bob.expectChat().since(chatMark).containsPlain("HelloPaper2641").within(Duration.ofSeconds(6));

            bob.tabList().awaitEntry(
                    "Mod264Alice",
                    entry -> entry.displayNamePlain().contains("Mod264Alice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            alice.sendCommand("/chatsetting");
            Dialog dialog = alice.dialogs().awaitOpen(d -> true, Duration.ofSeconds(8));
            assertNotNull(dialog, "Expected /chatsetting on Paper 26.4.1 to open a native SHOW_DIALOG");

            server.logWatcher().assertNoErrors();
        }
    }

    @Test
    @DisplayName("should support pre-DataComponents protocol and chest GUI on live Paper 1.20.4")
    void verifiesPaper1204PreDataComponentsProtocol(@TempDir Path workDir) {
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(MinecraftVersion.of(ServerVersion.V_1_20_4))
                .workingDirectory(workDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            MinecraftClient alice = (MinecraftClient) server.connectClient("Legacy204Alice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("Legacy204Bob");

            alice.expectChat().containsPlain("Legacy204Alice").within(Duration.ofSeconds(6));
            bob.expectChat().containsPlain("Legacy204Bob").within(Duration.ofSeconds(6));

            long chatMark = bob.mark();
            alice.sendChat("HelloPaper1204");
            bob.expectChat().since(chatMark).containsPlain("HelloPaper1204").within(Duration.ofSeconds(6));

            long tellMark = bob.mark();
            alice.sendCommand("/tell Legacy204Bob Secret1204Whisper");
            bob.expectChat().since(tellMark).containsPlain("Secret1204Whisper").within(Duration.ofSeconds(6));

            bob.tabList().awaitEntry(
                    "Legacy204Alice",
                    entry -> entry.displayNamePlain().contains("Legacy204Alice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            alice.sendCommand("/chatsetting");
            alice.inventory().awaitOpen(inv -> !inv.titlePlain().isBlank(), Duration.ofSeconds(6));

            server.logWatcher().assertNoErrors();
        }
    }

    @Test
    @DisplayName("should support legacy PLAYER_INFO tab and non-TextDisplay bubbles on live Paper 1.19.2")
    void verifiesLegacyPaper1192ProtocolArmorStandBubblesAndLegacyTab(@TempDir Path workDir) {
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(MinecraftVersion.of(ServerVersion.V_1_19_2))
                .workingDirectory(workDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            // Paper 1.19.2's bundled ASM 9.2 logs startup scan notices on Java 21+ class files;
            // mark right after boot so we strictly assert ZERO runtime errors during gameplay.
            int runtimeErrorMark = server.logWatcher().markErrors();

            MinecraftClient alice = (MinecraftClient) server.connectClient("Leg192Alice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("Leg192Bob");

            alice.expectChat().containsPlain("Leg192Alice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("Leg192Bob").within(Duration.ofSeconds(8));

            double y = alice.y();
            server.nativeBridge().teleportPlayer("Leg192Alice", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("Leg192Bob", null, 6, y, 0);
            FlectonePulseTestSupport.sleepQuietly(Duration.ofSeconds(2));

            // 1. Pre-1.19.3 legacy PLAYER_INFO tab formatting
            bob.tabList().awaitEntry(
                    "Leg192Alice",
                    entry -> entry.displayNamePlain().contains("Leg192Alice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            // 2. Chat + pre-1.19.4 legacy chat bubble (AreaEffectCloud / ArmorStand instead of TextDisplay!)
            long chatMark = bob.mark();
            alice.sendChat("HelloLegacy1192Bubble");
            bob.expectChat().since(chatMark).containsPlain("HelloLegacy1192Bubble").within(Duration.ofSeconds(6));

            bob.entities().awaitEntity(
                    entity -> entity.containsMetadataText("HelloLegacy1192Bubble"),
                    Duration.ofSeconds(8),
                    "Legacy 1.19.2 non-TextDisplay chat bubble entity"
            );

            // 3. /tell and /chatsetting chest GUI on 1.19.2
            long tellMark = bob.mark();
            alice.sendCommand("/tell Leg192Bob Legacy1192Whisper");
            bob.expectChat().since(tellMark).containsPlain("Legacy1192Whisper").within(Duration.ofSeconds(6));

            alice.sendCommand("/chatsetting");
            alice.inventory().awaitOpen(inv -> !inv.titlePlain().isBlank(), Duration.ofSeconds(6));

            // Paper 1.19.2's bundled ASM 9.2 logs benign scan notices on Java 21+ class files;
            // assert ZERO actual runtime errors from FlectonePulse or Paper during gameplay.
            List<String> runtimeErrors = server.logWatcher().errorsSince(runtimeErrorMark).stream()
                    .filter(line -> !line.contains("Unsupported class file major version"))
                    .toList();
            assertTrue(runtimeErrors.isEmpty(), "Unexpected runtime errors on Paper 1.19.2: " + runtimeErrors);
        }
    }

    @Test
    @DisplayName("should support legacy 1.16.5 protocol with Paper.IgnoreJavaVersion on live Paper 1.16.5")
    void verifiesLegacyPaper1165ProtocolWithIgnoreJavaVersion(@TempDir Path workDir) {
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(MinecraftVersion.of(ServerVersion.V_1_16_5))
                .workingDirectory(workDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            int runtimeErrorMark = server.logWatcher().markErrors();

            MinecraftClient alice = (MinecraftClient) server.connectClient("Leg165Alice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("Leg165Bob");

            alice.expectChat().containsPlain("Leg165Alice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("Leg165Bob").within(Duration.ofSeconds(8));

            double y = alice.y();
            server.nativeBridge().teleportPlayer("Leg165Alice", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("Leg165Bob", null, 6, y, 0);
            FlectonePulseTestSupport.sleepQuietly(Duration.ofSeconds(2));

            // 1. Pre-1.19.3 legacy PLAYER_INFO tab formatting
            bob.tabList().awaitEntry(
                    "Leg165Alice",
                    entry -> entry.displayNamePlain().contains("Leg165Alice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            // 2. Pre-1.19 ChatMessage_v1_16 chat + legacy AreaEffectCloud/ArmorStand bubble
            long chatMark = bob.mark();
            alice.sendChat("HelloLegacy1165");
            bob.expectChat().since(chatMark).containsPlain("HelloLegacy1165").within(Duration.ofSeconds(6));

            bob.entities().awaitEntity(
                    entity -> entity.containsMetadataText("HelloLegacy1165"),
                    Duration.ofSeconds(8),
                    "Legacy 1.16.5 non-TextDisplay chat bubble entity"
            );

            // 3. /tell and NBT-based /chatsetting chest GUI on 1.16.5
            long tellMark = bob.mark();
            alice.sendCommand("/tell Leg165Bob Legacy1165Whisper");
            bob.expectChat().since(tellMark).containsPlain("Legacy1165Whisper").within(Duration.ofSeconds(6));

            alice.sendCommand("/chatsetting");
            alice.inventory().awaitOpen(inv -> !inv.titlePlain().isBlank(), Duration.ofSeconds(6));

            List<String> runtimeErrors = server.logWatcher().errorsSince(runtimeErrorMark).stream()
                    .filter(line -> !line.contains("Unsupported class file major version"))
                    .toList();
            assertTrue(runtimeErrors.isEmpty(), "Unexpected runtime errors on Paper 1.16.5: " + runtimeErrors);
        }
    }

    @Test
    @DisplayName("should run cleanly on live Fabric 1.21.4 with chat, /tell, TabList, and console broadcast")
    void runsFlectonePulseOnLiveFabric1214(@TempDir Path workDir) {
        Path fabricJar = FlectonePulseTestSupport.resolveJarProperty(FlectonePulseTestSupport.FABRIC_PLUGIN_PROPERTY);
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.FABRIC)
                .version(MinecraftVersion.of(ServerVersion.V_1_21_4))
                .workingDirectory(workDir)
                .plugin(fabricJar)
                .enableBridge(false)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            ServerStatus status = server.pingStatus();
            assertFalse(status.descriptionPlain().isBlank(), "Fabric server status ping should return MOTD");

            MinecraftClient alice = (MinecraftClient) server.connectClient("FabAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("FabBob");

            alice.expectChat().containsPlain("FabAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("FabBob").within(Duration.ofSeconds(8));

            long chatMark = bob.mark();
            alice.sendChat("HelloFromFabric1214");
            bob.expectChat().since(chatMark).containsPlain("HelloFromFabric1214").within(Duration.ofSeconds(6));

            long tellMark = bob.mark();
            alice.sendCommand("/tell FabBob FabricPrivateMessage");
            bob.expectChat().since(tellMark).containsPlain("FabricPrivateMessage").within(Duration.ofSeconds(6));

            bob.tabList().awaitEntry(
                    "FabAlice",
                    entry -> entry.displayNamePlain().contains("FabAlice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            // StdinProcessServerBridge fallback executes console commands without any mod agent
            long broadcastMark = alice.mark();
            server.nativeBridge().executeConsoleCommand("broadcast FabricStdinBroadcast");
            alice.expectChat().since(broadcastMark).containsPlain("FabricStdinBroadcast").within(Duration.ofSeconds(6));

            assertTrue(alice.isConnected() && bob.isConnected());
            server.logWatcher().assertNoErrors();
        }
    }

    @Test
    @DisplayName("should run cleanly on live NeoForge 1.21.4 with chat, /tell, TabList, and console broadcast")
    void runsFlectonePulseOnLiveNeoForge1214(@TempDir Path workDir) {
        Path neoforgeJar = FlectonePulseTestSupport.resolveJarProperty(FlectonePulseTestSupport.NEOFORGE_PLUGIN_PROPERTY);
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.NEOFORGE)
                .version(MinecraftVersion.of(ServerVersion.V_1_21_4))
                .workingDirectory(workDir)
                .plugin(neoforgeJar)
                .enableBridge(false)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            ServerStatus status = server.pingStatus();
            assertFalse(status.descriptionPlain().isBlank(), "NeoForge server status ping should return MOTD");

            MinecraftClient alice = (MinecraftClient) server.connectClient("NeoAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("NeoBob");

            alice.expectChat().containsPlain("NeoAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("NeoBob").within(Duration.ofSeconds(8));

            long chatMark = bob.mark();
            alice.sendChat("HelloFromNeoForge1214");
            bob.expectChat().since(chatMark).containsPlain("HelloFromNeoForge1214").within(Duration.ofSeconds(6));

            long tellMark = bob.mark();
            alice.sendCommand("/tell NeoBob NeoForgePrivateMessage");
            bob.expectChat().since(tellMark).containsPlain("NeoForgePrivateMessage").within(Duration.ofSeconds(6));

            bob.tabList().awaitEntry(
                    "NeoAlice",
                    entry -> entry.displayNamePlain().contains("NeoAlice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            long broadcastMark = alice.mark();
            server.nativeBridge().executeConsoleCommand("broadcast NeoForgeStdinBroadcast");
            alice.expectChat().since(broadcastMark).containsPlain("NeoForgeStdinBroadcast").within(Duration.ofSeconds(6));

            assertTrue(alice.isConnected() && bob.isConnected());
            server.logWatcher().assertNoErrors();
        }
    }

    @Test
    @DisplayName("should run cleanly on live Sponge 1.21.10 with chat, /tell, TabList, and console broadcast")
    void runsFlectonePulseOnLiveSponge12110(@TempDir Path workDir) {
        Path spongeJar = FlectonePulseTestSupport.resolveJarProperty(FlectonePulseTestSupport.SPONGE_PLUGIN_PROPERTY);
        ServerSpec spec = FlectonePulseTestSupport.withSeededLibraries(ServerSpec.builder()
                .platform(Platform.SPONGE)
                .version(MinecraftVersion.of(ServerVersion.V_1_21_10))
                .workingDirectory(workDir)
                .plugin(spongeJar)
                .enableBridge(false)
                .build());

        try (DebugStick debugStick = DebugStick.create();
             TestServer server = debugStick.startServer(spec)) {
            FlectonePulseTestSupport.cacheDownloadedLibraries(workDir, spec.platform());

            ServerStatus status = server.pingStatus();
            assertFalse(status.descriptionPlain().isBlank(), "SpongeVanilla server status ping should return MOTD");

            MinecraftClient alice = (MinecraftClient) server.connectClient("SpgAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("SpgBob");

            alice.expectChat().containsPlain("SpgAlice").within(Duration.ofSeconds(8));
            bob.expectChat().containsPlain("SpgBob").within(Duration.ofSeconds(8));

            long chatMark = bob.mark();
            alice.sendChat("HelloFromSponge12110");
            bob.expectChat().since(chatMark).containsPlain("HelloFromSponge12110").within(Duration.ofSeconds(6));

            long tellMark = bob.mark();
            alice.sendCommand("/tell SpgBob SpongePrivateMessage");
            bob.expectChat().since(tellMark).containsPlain("SpongePrivateMessage").within(Duration.ofSeconds(6));

            bob.tabList().awaitEntry(
                    "SpgAlice",
                    entry -> entry.displayNamePlain().contains("SpgAlice") && entry.displayNamePlain().contains("▋"),
                    Duration.ofSeconds(8)
            );

            long broadcastMark = alice.mark();
            server.nativeBridge().executeConsoleCommand("broadcast SpongeStdinBroadcast");
            alice.expectChat().since(broadcastMark).containsPlain("SpongeStdinBroadcast").within(Duration.ofSeconds(6));

            assertTrue(alice.isConnected() && bob.isConnected());
            server.logWatcher().assertNoErrors();
        }
    }
}
