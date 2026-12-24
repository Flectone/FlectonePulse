package net.flectone.pulse.e2e.module.message.format.moderation;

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
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("ModerationModule chat filters")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class ChatModerationE2ETest {

    @Test
    @DisplayName("should enforce overlapping swear, caps, and flood filters with staff hover reveal and bypass after hot-reload")
    void shouldEnforceModerationFiltersWithHoverRevealAndBypassAfterReload(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.swear.enable", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.caps.enable", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.flood.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient alice = (MinecraftClient) server.connectClient("FltAlice", o -> o.locale("en_US"));
            MinecraftClient bob = (MinecraftClient) server.connectClient("FltBob", o -> o.locale("en_US"));
            MinecraftClient staff = (MinecraftClient) server.connectClient("FltStaff", o -> o.locale("en_US"));

            server.nativeBridge().setOperator("FltStaff", true);
            double y = alice.y();
            server.nativeBridge().teleportPlayer("FltAlice", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("FltBob", null, 8, y, 0);
            server.nativeBridge().teleportPlayer("FltStaff", null, 12, y, 0);

            // when
            // non-OP triggers overlapping caps, flood, swear, and swear.ignore ("тебе")
            long bobMark = bob.mark();
            long staffMark = staff.mark();
            alice.sendChat("SHOUTING AAAAAAAAAAAAAAA блять тебе");

            // then
            ChatMessage bobMsg = bob.expectChat().since(bobMark).containsPlain("FltAlice").within(Duration.ofSeconds(5));
            assertFalse(bobMsg.plainText().contains("блять"), "Regular player must see censored swear, got: " + bobMsg.plainText());
            assertTrue(bobMsg.plainText().contains("тебе"), "Word in swear.ignore list must NOT be censored, got: " + bobMsg.plainText());
            assertFalse(bobMsg.plainText().contains("SHOUTING"), "Caps filter should lowercase shouting, got: " + bobMsg.plainText());
            assertFalse(bobMsg.plainText().contains("AAAAAAAAAAAAAAA"), "Flood filter should trim repeated chars, got: " + bobMsg.plainText());

            staff.expectChat()
                    .since(staffMark)
                    .containsPlain("FltAlice")
                    .hasHoverText("блять")
                    .within(Duration.ofSeconds(5));

            // when & then
            // staff bypasses moderation filters
            long bypassMark = bob.mark();
            staff.sendChat("SHOUTING BYPASS ALLOWED");
            bob.expectChat().since(bypassMark).containsPlain("SHOUTING BYPASS ALLOWED").within(Duration.ofSeconds(5));
        }
    }

    @Test
    @DisplayName("should block repeated identical messages after reaching spam violation limit")
    void shouldBlockRepeatedMessagesWithSpamFilter(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.spam.enable", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.spam.violation_limit", "1");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient spammer = (MinecraftClient) server.connectClient("SpamSender");
            MinecraftClient observer = (MinecraftClient) server.connectClient("SpamObserver");

            spammer.expectChat().containsPlain("SpamSender").within(Duration.ofSeconds(5));
            observer.expectChat().containsPlain("SpamObserver").within(Duration.ofSeconds(5));

            // when & then
            // first two identical messages deliver and reach violation_limit=1
            long obs1 = observer.mark();
            long self1 = spammer.mark();
            spammer.sendChat("!DuplicateSpamLine");
            observer.expectChat().since(obs1).containsPlain("DuplicateSpamLine").within(Duration.ofSeconds(5));
            spammer.expectChat().since(self1).containsPlain("DuplicateSpamLine").within(Duration.ofSeconds(5));

            long obs2 = observer.mark();
            long self2 = spammer.mark();
            spammer.sendChat("!DuplicateSpamLine");
            observer.expectChat().since(obs2).containsPlain("DuplicateSpamLine").within(Duration.ofSeconds(5));
            spammer.expectChat().since(self2).containsPlain("DuplicateSpamLine").within(Duration.ofSeconds(5));

            // when & then
            // third identical message is blocked by SpamModule
            long obs3 = observer.mark();
            long spammerRejectMark = spammer.mark();
            spammer.sendChat("!DuplicateSpamLine");
            observer.expectChat().since(obs3).containsPlain("DuplicateSpamLine").assertAbsentFor(Duration.ofMillis(700));
            spammer.expectChat().since(spammerRejectMark).containsPlain("spammed").within(Duration.ofSeconds(5));
        }
    }

    @Test
    @DisplayName("should block chat for non-OP newbie and allow OP bypass when newbie guard is enabled")
    void shouldBlockNewbieChatAndAllowOpBypass(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.newbie.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient staff = (MinecraftClient) server.connectClient("NwbStaff");
            MinecraftClient newbie = (MinecraftClient) server.connectClient("NwbPlayer");
            server.nativeBridge().setOperator("NwbStaff", true);

            double y = staff.y();
            server.nativeBridge().teleportPlayer("NwbStaff", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("NwbPlayer", null, 6, y, 0);

            // when & then
            // non-OP newbie with 0 played time is blocked from chatting
            long staffBlockedMark = staff.mark();
            long newbieWarnMark = newbie.mark();
            newbie.sendChat("NewbieBlockedChatAttempt");
            staff.expectChat().since(staffBlockedMark).containsPlain("NewbieBlockedChatAttempt").assertAbsentFor(Duration.ofMillis(700));
            newbie.expectChat().since(newbieWarnMark).containsPlain("played little").within(Duration.ofSeconds(5));

            // when & then
            // OP bypasses newbie guard
            long newbieChatMark = newbie.mark();
            staff.sendChat("StaffBypassesNewbie");
            newbie.expectChat().since(newbieChatMark).containsPlain("StaffBypassesNewbie").within(Duration.ofSeconds(5));
        }
    }

    @Test
    @DisplayName("should replay chat history with deleted placeholder when staff clicks /deletemessage")
    void shouldReplayChatHistoryOnClickableDeleteMessage(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.moderation.delete.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient alice = (MinecraftClient) server.connectClient("DelAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("DelBob");
            MinecraftClient staff = (MinecraftClient) server.connectClient("DelStaff");
            server.nativeBridge().setOperator("DelStaff", true);

            double y = alice.y();
            server.nativeBridge().teleportPlayer("DelAlice", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("DelBob", null, 8, y, 0);
            server.nativeBridge().teleportPlayer("DelStaff", null, 12, y, 0);

            // when
            // Alice sends a message and staff extracts its /deletemessage command
            long staffMark = staff.mark();
            long bobMark = bob.mark();
            alice.sendChat("DeletableFirstMessage");

            bob.expectChat().since(bobMark).containsPlain("DeletableFirstMessage").within(Duration.ofSeconds(5));
            ChatMessage staffMsg = staff.expectChat()
                    .since(staffMark)
                    .containsPlain("DeletableFirstMessage")
                    .within(Duration.ofSeconds(5));

            List<String> deleteCommands = ComponentAssertions.findAllClickValues(staffMsg.component(), ClickEvent.Action.RUN_COMMAND).stream()
                    .filter(command -> command.toLowerCase().contains("deletemessage"))
                    .toList();
            assertFalse(
                    deleteCommands.isEmpty(),
                    "OP staff should receive a clickable /deletemessage <uuid> ClickEvent when format.moderation.delete is enabled"
            );

            // when & then
            // executing /deletemessage replays chat with "Message deleted" and omits original text
            long bobDeleteMark = bob.mark();
            staff.sendCommand(deleteCommands.get(0));
            bob.expectChat().since(bobDeleteMark).containsPlain("Message deleted").within(Duration.ofSeconds(5));
            bob.expectChat().since(bobDeleteMark).containsPlain("DeletableFirstMessage").assertAbsentFor(Duration.ofMillis(400));
        }
    }
}
