package net.flectone.pulse.e2e.module.message.tab;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.TabListState;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("TabModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class TabModuleE2ETest {

    @Test
    @DisplayName("should format TabList playerlistname entries and non-empty header/footer")
    void shouldFormatTabListPlayerNamesAndHeaderFooter(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("TabVisAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("TabVisBob", o -> o.locale("en_US"));

        // then
        TabListState.TabEntry aliceTab = bob.tabList().awaitEntry(
                "TabVisAlice",
                entry -> entry.displayNamePlain().contains("TabVisAlice") && entry.displayNamePlain().contains("▋"),
                Duration.ofSeconds(8)
        );
        assertEquals(alice.uniqueId(), aliceTab.uniqueId());
        bob.tabList().awaitHeaderFooter(h -> !h.isBlank(), f -> !f.isBlank(), Duration.ofSeconds(8));
    }

    @Test
    @DisplayName("should hide players with INVISIBILITY potion from TabList and restore them when cleared")
    void shouldHideInvisiblePlayersInTabList(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "tab.playerlistname.hide_invisible", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "tab.playerlistname.ticker.period", "20");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient alice = (MinecraftClient) server.connectClient("TabInvAlice");
            MinecraftClient bob = (MinecraftClient) server.connectClient("TabInvBob");

            alice.expectChat().containsPlain("TabInvAlice").within(Duration.ofSeconds(5));
            bob.expectChat().containsPlain("TabInvBob").within(Duration.ofSeconds(5));
            bob.tabList().awaitEntry("TabInvAlice", entry -> entry.listed(), Duration.ofSeconds(8));

            // when & then
            // applying INVISIBILITY potion hides TabInvAlice from TabList
            server.nativeBridge().applyPotionEffect("TabInvAlice", "INVISIBILITY", 600, 0);
            bob.tabList().awaitEntry("TabInvAlice", entry -> !entry.listed(), Duration.ofSeconds(8));

            // when & then
            // clearing potion effects restores listing
            server.nativeBridge().clearPotionEffects("TabInvAlice");
            bob.tabList().awaitEntry("TabInvAlice", entry -> entry.listed(), Duration.ofSeconds(8));
        }
    }
}
