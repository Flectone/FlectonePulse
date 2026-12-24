package net.flectone.pulse.e2e.module.message.chat;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("ChatModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class ChatModuleE2ETest {

    @Test
    @DisplayName("should enforce local range, null-receiver actionbar, global trigger, and standalone trigger edge case")
    void shouldEnforceLocalRangeNullReceiverActionBarAndGlobalTrigger(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("ChatAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("ChatBob", o -> o.locale("en_US"));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("ChatAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("ChatBob", null, 15, y, 0);

        // when & then
        // 1. Within 100-block local range, Bob receives local chat
        long nearMark = bob.mark();
        alice.sendChat("Local hello nearby");
        bob.expectChat().since(nearMark).containsPlain("Local hello nearby").within(Duration.ofSeconds(5));

        // when & then
        // 2. Standalone "!" must NOT vanish as an empty global message
        long bangMark = bob.mark();
        alice.sendChat("!");
        bob.expectChat().since(bangMark).containsPlain("!").within(Duration.ofSeconds(5));

        // when & then
        // 3. Move Bob 250 blocks away so Bob misses local chat and Alice gets null_receiver actionbar
        server.nativeBridge().teleportPlayer("ChatBob", null, 250, y, 0);
        long farBobMark = bob.mark();
        long farAliceMark = alice.mark();
        alice.sendChat("Whisper in the desert");

        bob.expectChat().since(farBobMark).containsPlain("Whisper in the desert").assertAbsentFor(Duration.ofMillis(600));
        alice.expectActionBar().since(farAliceMark).containsPlain("Nobody").within(Duration.ofSeconds(5));

        // when & then
        // 4. Global trigger "!" reaches Bob at 250 blocks
        long globalMark = bob.mark();
        alice.sendChat("!Global broadcast across map");
        bob.expectChat().since(globalMark).containsPlain("Global broadcast across map").within(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("should enforce local chat cooldown for non-OP players while allowing OP bypass")
    void shouldEnforceLocalChatCooldownWithOpBypass(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "chat.types.local.cooldown.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient alice = (MinecraftClient) server.connectClient("CoolAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("CoolBob");
            MinecraftClient staff = (MinecraftClient) server.connectClient("CoolStaff");
            server.nativeBridge().setOperator("CoolStaff", true);

            double y = alice.y();
            server.nativeBridge().teleportPlayer("CoolAlice", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("CoolBob", null, 8, y, 0);
            server.nativeBridge().teleportPlayer("CoolStaff", null, 12, y, 0);

            // when & then
            // first message succeeds and immediate second message by non-OP hits cooldown
            long bobFirstMark = bob.mark();
            alice.sendChat("FirstCooldownMessage");
            bob.expectChat().since(bobFirstMark).containsPlain("FirstCooldownMessage").within(Duration.ofSeconds(5));

            long bobCooldownMark = bob.mark();
            long aliceCooldownMark = alice.mark();
            alice.sendChat("BlockedByLocalCooldown");
            bob.expectChat().since(bobCooldownMark).containsPlain("BlockedByLocalCooldown").assertAbsentFor(Duration.ofMillis(700));
            alice.expectChat().since(aliceCooldownMark).containsPlain("Too fast").within(Duration.ofSeconds(5));

            // when & then
            // OP bypasses local cooldown
            long bobBypassMark = bob.mark();
            staff.sendChat("StaffRapidOne");
            staff.sendChat("StaffRapidTwo");
            bob.expectChat().since(bobBypassMark).containsPlain("StaffRapidOne").within(Duration.ofSeconds(5));
            bob.expectChat().since(bobBypassMark).containsPlain("StaffRapidTwo").within(Duration.ofSeconds(5));
        }
    }
}
