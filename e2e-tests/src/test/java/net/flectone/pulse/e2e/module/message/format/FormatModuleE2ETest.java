package net.flectone.pulse.e2e.module.message.format;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import java.util.List;
import net.flectone.debugstick.common.ChatMessage;
import net.flectone.debugstick.common.ComponentAssertions;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.SoundState;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("FormatModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class FormatModuleE2ETest {

    @Test
    @DisplayName("should enforce formatting permissions, markdown/spoiler, and %item% replacement")
    void shouldEnforceFormattingPermissionsMarkdownSpoilerAndItemReplacement(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("FmtAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("FmtBob", o -> o.locale("en_US"));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("FmtAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("FmtBob", null, 10, y, 0);

        // when
        // 1. Non-OP sends markdown bold, spoiler hover, and permission-gated hex color
        long nonOpMark = bob.mark();
        alice.sendChat("**boldword** ||hidden_spoiler|| <color:#ff55aa>DeniedHex</color>");

        // then
        ChatMessage nonOpMsg = bob.expectChat()
                .since(nonOpMark)
                .containsPlain("boldword")
                .hasDecoration(TextDecoration.BOLD)
                .hasHoverText("hidden_spoiler")
                .within(Duration.ofSeconds(5));
        assertFalse(
                ComponentAssertions.hasHexColor(nonOpMsg.component(), "#ff55aa"),
                "Player without color permission must not render <color:#ff55aa>"
        );

        // given
        // 2. Grant color permission and equip named diamond sword
        server.nativeBridge().grantPermission("FmtAlice", "flectonepulse.module.message.format.color");
        server.nativeBridge().giveMainHandItem("FmtAlice", "DIAMOND_SWORD", 1, "PulseBlade");

        // when
        long richMark = bob.mark();
        alice.sendChat("<color:#ff55aa>FancyColor</color> look %item%");

        // then
        bob.expectChat()
                .since(richMark)
                .containsPlain("FancyColor")
                .containsPlain("PulseBlade")
                .hasHexColor("#ff55aa")
                .hasHoverItem("diamond_sword")
                .within(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("should block MiniMessage injection for non-OP players while converting safe URLs to OPEN_URL clicks")
    void shouldBlockMiniMessageInjectionForNonOpWhileConvertingSafeUrls(TestServer server) {
        // given
        MinecraftClient attacker = (MinecraftClient) server.connectClient("SecAttacker");
        MinecraftClient victim = (MinecraftClient) server.connectClient("SecVictim");

        double y = attacker.y();
        server.nativeBridge().teleportPlayer("SecAttacker", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("SecVictim", null, 10, y, 0);

        // when
        long victimMark = victim.mark();
        attacker.sendChat("<click:run_command:'/op SecAttacker'>HACK</click> <hover:show_text:'FAKE_HOVER'>HOV</hover> <gradient:red:blue>GRAD</gradient> https://flectone.net");

        // then
        ChatMessage received = victim.expectChat()
                .since(victimMark)
                .containsPlain("HACK")
                .containsPlain("flectone.net")
                .within(Duration.ofSeconds(5));

        List<String> runCommands = ComponentAssertions.findAllClickValues(received.component(), ClickEvent.Action.RUN_COMMAND);
        assertTrue(
                runCommands.stream().noneMatch(command -> command.toLowerCase().contains("/op")),
                "Non-OP player must never inject a RUN_COMMAND ClickEvent via chat, got: " + runCommands
        );
        assertFalse(
                ComponentAssertions.hasHoverText(received.component(), "FAKE_HOVER"),
                "Non-OP player must never inject a custom HoverEvent via chat"
        );
        assertFalse(
                ComponentAssertions.hasColor(received.component(), NamedTextColor.RED),
                "Non-OP player must never inject a <gradient:red:blue> color via chat"
        );

        String openUrl = ComponentAssertions.findClickValue(received.component(), ClickEvent.Action.OPEN_URL);
        assertTrue(
                openUrl != null && openUrl.contains("https://flectone.net"),
                "Expected safe URL to be converted to OPEN_URL ClickEvent, got: " + openUrl
        );
    }

    @Test
    @DisplayName("should deliver @mention chat, toast, and sound simultaneously")
    void shouldDeliverMentionChatToastAndSoundSimultaneously(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("MentAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("MentBob", o -> o.locale("en_US"));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("MentAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("MentBob", null, 12, y, 0);

        // when
        long chatMark = bob.mark();
        int soundMark = bob.sounds().mark();
        int toastMark = bob.toasts().mark();
        alice.sendChat("Hey @MentBob check this out");

        // then
        bob.expectChat().since(chatMark).containsPlain("MentBob").within(Duration.ofSeconds(5));

        SoundState.PlayedSound pingSound = bob.sounds().awaitSoundSince(
                soundMark,
                sound -> sound.soundName().contains("experience_orb.pickup"),
                Duration.ofSeconds(5),
                "mention sound effect"
        );
        assertTrue(pingSound.soundName().contains("experience_orb.pickup"));

        bob.toasts().awaitToastSince(
                toastMark,
                toast -> toast.showToast(),
                Duration.ofSeconds(5)
        );
    }
}
