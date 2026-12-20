package net.flectone.pulse.e2e.module.message.scoreboard;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import java.time.Duration;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.ScoreboardState;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("ScoreboardModule and SidebarModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class ScoreboardModuleE2ETest {

    @Test
    @DisplayName("should hide vanilla nametag via Scoreboard team and mount TextDisplay Nameplate")
    void shouldHideVanillaNametagWithTeamAndMountNameplate(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("NpAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("NpBob", o -> o.locale("en_US"));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("NpAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("NpBob", null, 4, y, 0);

        // then
        ScoreboardState.TeamState aliceTeam = bob.scoreboard().awaitTeamOf(
                "NpAlice",
                team -> team.tagVisibility() == WrapperPlayServerTeams.NameTagVisibility.HIDE_FOR_OTHER_TEAMS,
                Duration.ofSeconds(8)
        );
        assertEquals(WrapperPlayServerTeams.NameTagVisibility.HIDE_FOR_OTHER_TEAMS, aliceTeam.tagVisibility());

        bob.entities().awaitPassengerOf(
                alice.entityId(),
                entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText("NpAlice"),
                Duration.ofSeconds(8),
                "Nameplate TextDisplay for NpAlice"
        );
    }

    @Test
    @DisplayName("should push sidebar scoreboard automatically after hot-reload")
    void shouldPushSidebarScoreboardAfterReload(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "sidebar.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            // when
            MinecraftClient player = (MinecraftClient) server.connectClient("SidePlayer", o -> o.locale("en_US"));

            // then
            player.scoreboard().awaitSidebar(sidebar -> !sidebar.scores().isEmpty(), Duration.ofSeconds(10));
        }
    }
}
