package net.flectone.pulse.e2e.module.command.chatsetting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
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
@DisplayName("ChatsettingModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class ChatsettingModuleE2ETest {

    @Test
    @DisplayName("should toggle COMMAND_TELL and lock default global chat via packet-only /chatsetting GUI clicks")
    void shouldToggleCommandTellAndLockGlobalChatViaPacketGui(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("GuiAlice", o -> o.locale("en_us"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("GuiBob", o -> o.locale("en_us"));
        alice.expectChat().containsPlain("GuiAlice").within(Duration.ofSeconds(5));

        // when & then
        // 1. Open packet-only /chatsetting GUI and locate COMMAND_TELL by item name
        alice.sendCommand("/chatsetting");
        FlectonePulseTestSupport.LocatedSlot tellSlot = FlectonePulseTestSupport.awaitInventorySlotByName(
                alice, "Command /tell", Duration.ofSeconds(5)
        );
        assertEquals(ItemTypes.LIME_DYE, tellSlot.item().getType());

        // when & then
        // 2. Click COMMAND_TELL -> flips to RED_DYE and blocks Bob's /tell
        alice.clickWindowSlot(tellSlot.containerId(), tellSlot.slotIndex(), 0);
        alice.inventory().awaitSlot(tellSlot.slotIndex(), item -> item.getType().equals(ItemTypes.RED_DYE), Duration.ofSeconds(5));

        long aliceBlockedTellMark = alice.mark();
        long bobRejectedMark = bob.mark();
        bob.sendCommand("/tell GuiAlice CannotReachDisabledTell");
        bob.expectChat().since(bobRejectedMark).containsPlain("disabled this feature via /chatsetting").within(Duration.ofSeconds(5));
        alice.expectChat().since(aliceBlockedTellMark).containsPlain("CannotReachDisabledTell").assertAbsentFor(Duration.ofMillis(600));

        // when & then
        // 3. Click COMMAND_TELL again -> flips back to LIME_DYE and restores /tell
        alice.clickWindowSlot(tellSlot.containerId(), tellSlot.slotIndex(), 0);
        alice.inventory().awaitSlot(tellSlot.slotIndex(), item -> item.getType().equals(ItemTypes.LIME_DYE), Duration.ofSeconds(5));

        long restoredTellMark = alice.mark();
        bob.sendCommand("/tell GuiAlice TellRestoredNow");
        alice.expectChat().since(restoredTellMark).containsPlain("TellRestoredNow").within(Duration.ofSeconds(5));

        // when & then
        // 4. Lock Global chat in submenu -> plain chat without '!' reaches Bob at 250 blocks
        FlectonePulseTestSupport.LocatedSlot chatSubmenuSlot = FlectonePulseTestSupport.awaitInventorySlotByName(
                alice, "Chat type", Duration.ofSeconds(5)
        );
        alice.clickWindowSlot(chatSubmenuSlot.containerId(), chatSubmenuSlot.slotIndex(), 0);

        FlectonePulseTestSupport.LocatedSlot globalChatSlot = FlectonePulseTestSupport.awaitInventorySlotByName(
                alice,
                inv -> inv.titlePlain().contains("Chats"),
                "Global chat",
                Duration.ofSeconds(5)
        );
        assertEquals(ItemTypes.BLACK_DYE, globalChatSlot.item().getType());
        alice.clickWindowSlot(globalChatSlot.containerId(), globalChatSlot.slotIndex(), 0);
        FlectonePulseTestSupport.LocatedSlot updatedChatSlot = FlectonePulseTestSupport.awaitInventorySlotByName(
                alice,
                inv -> inv.titlePlain().contains("Chat Settings"),
                "Chat type",
                Duration.ofSeconds(5)
        );
        alice.closeWindow(updatedChatSlot.containerId());

        double y = alice.y();
        server.nativeBridge().teleportPlayer("GuiAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("GuiBob", null, 250, y, 0);

        long lockedGlobalMark = bob.mark();
        alice.sendChat("NoPrefixGlobalLocked");
        bob.expectChat().since(lockedGlobalMark).containsPlain("NoPrefixGlobalLocked").within(Duration.ofSeconds(5));
    }
}
