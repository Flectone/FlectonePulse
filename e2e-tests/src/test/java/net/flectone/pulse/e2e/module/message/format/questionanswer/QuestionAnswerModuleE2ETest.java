package net.flectone.pulse.e2e.module.message.format.questionanswer;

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
@DisplayName("QuestionAnswerModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class QuestionAnswerModuleE2ETest {

    @Test
    @DisplayName("should reply automatically with question_answer when trigger question is asked")
    void shouldRespondWithQuestionAnswer(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.question_answer.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient player = (MinecraftClient) server.connectClient("QaPlayer");
            MinecraftClient listener = (MinecraftClient) server.connectClient("QaListener");

            player.expectChat().containsPlain("QaPlayer").within(Duration.ofSeconds(5));
            listener.expectChat().containsPlain("QaListener").within(Duration.ofSeconds(5));

            double y = player.y();
            server.nativeBridge().teleportPlayer("QaPlayer", null, 0, y, 0);
            server.nativeBridge().teleportPlayer("QaListener", null, 6, y, 0);

            // when
            long qaMark = player.mark();
            player.sendChat("what is this server");

            // then
            player.expectChat().since(qaMark).containsPlain("[Answer]").within(Duration.ofSeconds(6));
        }
    }
}
