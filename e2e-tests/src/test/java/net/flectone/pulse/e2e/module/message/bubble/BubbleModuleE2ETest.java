package net.flectone.pulse.e2e.module.message.bubble;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import java.time.Duration;
import java.util.List;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.EntityTracker;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("BubbleModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class BubbleModuleE2ETest {

    @Test
    @DisplayName("should manage TextDisplay bubble lifecycle, invisibility suppression, and distance cutoff")
    void shouldManageTextDisplayBubbleLifecycleInvisibilityAndDistanceCutoff(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("BubAlice", o -> o.locale("en_us"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("BubBob", o -> o.locale("en_us"));

        alice.expectChat().containsPlain("BubAlice").within(Duration.ofSeconds(5));
        bob.expectChat().containsPlain("BubBob").within(Duration.ofSeconds(5));

        double groundY = alice.y();
        server.nativeBridge().teleportPlayer("BubAlice", null, 0, groundY, 0);
        server.nativeBridge().teleportPlayer("BubBob", null, 8, groundY, 0);

        bob.entities().awaitPassengerOf(
                alice.entityId(),
                entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("BubAlice"),
                Duration.ofSeconds(8),
                "Initial Nameplate confirming NearbyService indexed BubAlice"
        );

        // when & then
        // 1. Alice speaks so Bob sees TextDisplay bubble while Alice does not (visible_to_self=false)
        alice.sendChat("BubblePopTest");

        EntityTracker.TrackedEntity bubble = bob.entities().awaitPassengerOf(
                alice.entityId(),
                entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("BubblePopTest"),
                Duration.ofSeconds(5),
                "TextDisplay chat bubble on BubAlice"
        );
        assertTrue(
                alice.entities().passengersOf(alice.entityId()).stream()
                        .noneMatch(e -> e.containsMetadataText("BubblePopTest")),
                "visible_to_self is false by default so Alice should not receive her own bubble"
        );

        // then
        // 2. Bubble expires and gets destroyed automatically
        bob.entities().awaitDestroyed(bubble.entityId(), Duration.ofSeconds(12));

        // when & then
        // 3. Invisible holder must NOT spawn a visible chat bubble
        server.nativeBridge().applyPotionEffect("BubAlice", "INVISIBILITY", 400, 0);
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(200));
        alice.sendChat("GhostBubbleInvisible");
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(800));
        assertTrue(
                bob.entities().all().stream().noneMatch(e -> e.containsMetadataText("GhostBubbleInvisible")),
                "Invisible holder must not spawn a visible chat bubble"
        );
        server.nativeBridge().clearPotionEffects("BubAlice");

        // when & then
        // 4. Receiver beyond 50-block distance receives no bubble
        server.nativeBridge().teleportPlayer("BubBob", null, 120, groundY, 0);
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(200));
        alice.sendChat("TooFarBubbleMessage");
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(800));
        assertTrue(
                bob.entities().all().stream().noneMatch(e -> e.containsMetadataText("TooFarBubbleMessage")),
                "Bubble must not spawn for receivers beyond 50 blocks"
        );
    }

    @Test
    @DisplayName("should split long Unicode and emoji chat messages into multiple TextDisplay bubbles")
    void shouldSplitLongUnicodeAndEmojiMessageIntoMultipleBubbles(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("UniBubAlice");
        MinecraftClient bob = (MinecraftClient) server.connectClient("UniBubBob");

        alice.expectChat().containsPlain("UniBubAlice").within(Duration.ofSeconds(5));
        bob.expectChat().containsPlain("UniBubBob").within(Duration.ofSeconds(5));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("UniBubAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("UniBubBob", null, 8, y, 0);

        bob.entities().awaitPassengerOf(
                alice.entityId(),
                entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("UniBubAlice"),
                Duration.ofSeconds(8),
                "Initial Nameplate confirming NearbyService indexed UniBubAlice"
        );

        // when
        alice.sendChat("Привет мир 🌍 это длинное тестовое сообщение для проверки переноса баблов 🚀✨");

        // then
        long deadline = System.nanoTime() + Duration.ofSeconds(6).toNanos();
        List<EntityTracker.TrackedEntity> bubbleDisplays = List.of();
        while (System.nanoTime() < deadline) {
            bubbleDisplays = bob.entities().passengersOf(alice.entityId()).stream()
                    .filter(entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY))
                    .filter(entity -> !entity.containsMetadataText("UniBubAlice"))
                    .filter(entity -> !entity.metadata().isEmpty())
                    .toList();
            if (bubbleDisplays.size() >= 2) {
                break;
            }

            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(100));
        }

        assertTrue(
                bubbleDisplays.size() >= 2,
                "Expected long Unicode+emoji chat to split into >= 2 TextDisplay bubble passengers, got " + bubbleDisplays.size()
        );
    }

    @Test
    @DisplayName("should support PACKET chat mode with self-visible and sneak-hidden TextDisplay bubbles after hot-reload")
    void shouldSupportPacketChatModeAndSelfVisibleSneakHiddenBubbles(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "bubble.destination.visible_to_self", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "bubble.destination.hide_when_sneaking", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "chat.mode", "\"PACKET\"");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient alice = (MinecraftClient) server.connectClient("MutBubAlice", o -> o.locale("en_US"));
            MinecraftClient bob = (MinecraftClient) server.connectClient("MutBubBob", o -> o.locale("en_US"));

            alice.expectChat().containsPlain("MutBubAlice").within(Duration.ofSeconds(5));
            bob.expectChat().containsPlain("MutBubBob").within(Duration.ofSeconds(5));

            double groundY = alice.y();
            server.nativeBridge().teleportPlayer("MutBubAlice", null, 0, groundY, 0);
            server.nativeBridge().teleportPlayer("MutBubBob", null, 8, groundY, 0);

            bob.entities().awaitPassengerOf(
                    alice.entityId(),
                    e -> e.type().equals(EntityTypes.TEXT_DISPLAY) && e.containsMetadataText("MutBubAlice"),
                    Duration.ofSeconds(8),
                    "Initial Nameplate confirming NearbyService indexed MutBubAlice"
            );

            // when & then
            // PACKET chat delivers message and visible_to_self renders bubble for both Alice and Bob
            long chatMark = bob.mark();
            alice.sendChat("PacketModeSelfBubble");
            bob.expectChat().since(chatMark).containsPlain("PacketModeSelfBubble").within(Duration.ofSeconds(5));

            alice.entities().awaitPassengerOf(
                    alice.entityId(),
                    e -> e.type().equals(EntityTypes.TEXT_DISPLAY) && e.containsMetadataText("PacketModeSelfBubble"),
                    Duration.ofSeconds(5),
                    "Self-visible TextDisplay bubble"
            );

            EntityTracker.TrackedEntity bobBubble = bob.entities().awaitPassengerOf(
                    alice.entityId(),
                    e -> e.type().equals(EntityTypes.TEXT_DISPLAY) && e.containsMetadataText("PacketModeSelfBubble"),
                    Duration.ofSeconds(5),
                    "Bob-visible TextDisplay bubble"
            );

            // when & then
            // hide_when_sneaking destroys the bubble on sneak
            alice.setSneaking(true);
            bob.entities().awaitDestroyed(bobBubble.entityId(), Duration.ofSeconds(5));
            alice.setSneaking(false);
        }
    }
}
