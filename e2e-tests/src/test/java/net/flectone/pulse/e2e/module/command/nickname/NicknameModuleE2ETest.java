package net.flectone.pulse.e2e.module.command.nickname;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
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
@DisplayName("NicknameModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class NicknameModuleE2ETest {

    @Test
    @DisplayName("should propagate /nickname across chat, TabList, Nameplate, /tell, and /whois, then revert cleanly")
    void shouldPropagateNicknameAcrossChatTabNameplateAndRevert(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("NickAlice");
        MinecraftClient bob = (MinecraftClient) server.connectClient("NickBob");

        alice.expectChat().containsPlain("NickAlice").within(Duration.ofSeconds(5));
        bob.expectChat().containsPlain("NickBob").within(Duration.ofSeconds(5));

        server.nativeBridge().grantPermission("NickAlice", "flectonepulse.module.command.nickname");
        server.nativeBridge().setOperator("NickBob", true);

        double y = alice.y();
        server.nativeBridge().teleportPlayer("NickAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("NickBob", null, 8, y, 0);

        bob.entities().awaitPassengerOf(
                alice.entityId(),
                entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("NickAlice"),
                Duration.ofSeconds(8),
                "Initial Nameplate for NickAlice"
        );

        // when & then
        // 1. Change nickname to ShadowFox and verify propagation
        long nickConfirmMark = alice.mark();
        alice.sendCommand("/nickname ShadowFox");
        alice.expectChat().since(nickConfirmMark).containsPlain("ShadowFox").within(Duration.ofSeconds(5));

        long chatMark = bob.mark();
        alice.sendChat("HelloUnderNewAlias");
        bob.expectChat().since(chatMark).containsPlain("ShadowFox").containsPlain("HelloUnderNewAlias").within(Duration.ofSeconds(5));

        bob.tabList().awaitEntry("NickAlice", entry -> entry.displayNamePlain().contains("ShadowFox"), Duration.ofSeconds(8));
        bob.entities().awaitPassengerOf(
                alice.entityId(),
                entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("ShadowFox"),
                Duration.ofSeconds(8),
                "Updated Nameplate displaying ShadowFox"
        );

        // when & then
        // 2. /tell routes by real name and /whois shows alias
        long tellMark = alice.mark();
        bob.sendCommand("/tell NickAlice DirectPingToNicknamed");
        alice.expectChat().since(tellMark).containsPlain("DirectPingToNicknamed").within(Duration.ofSeconds(5));

        long whoisMark = bob.mark();
        bob.sendCommand("/whois NickAlice");
        bob.expectChat()
                .since(whoisMark)
                .containsPlain("ShadowFox")
                .within(Duration.ofSeconds(5));

        // when & then
        // 3. /nickname clear reverts TabList back to NickAlice
        long clearMark = alice.mark();
        alice.sendCommand("/nickname clear");
        alice.expectChat().since(clearMark).within(Duration.ofSeconds(5));

        bob.tabList().awaitEntry(
                "NickAlice",
                entry -> entry.displayNamePlain().contains("NickAlice") && !entry.displayNamePlain().contains("ShadowFox"),
                Duration.ofSeconds(8)
        );
    }
}
