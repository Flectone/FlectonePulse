package net.flectone.pulse.e2e.module.command.mail;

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
@DisplayName("MailModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class MailModuleE2ETest {

    @Test
    @DisplayName("should deliver queued offline /mail automatically when recipient rejoins")
    void shouldDeliverOfflineMailOnJoin(TestServer server) {
        // given
        // register recipient in DB, then disconnect to go offline
        MinecraftClient receiver = (MinecraftClient) server.connectClient("MailRecip", o -> o.locale("en_us"));
        receiver.expectChat().containsPlain("MailRecip").within(Duration.ofSeconds(5));
        receiver.disconnect();
        FlectonePulseTestSupport.sleepQuietly(Duration.ofSeconds(1));

        MinecraftClient sender = (MinecraftClient) server.connectClient("MailSender", o -> o.locale("en_us"));
        sender.expectChat().containsPlain("MailSender").within(Duration.ofSeconds(5));

        // when
        long senderMailAck = sender.mark();
        sender.sendCommand("/mail MailRecip ImportantOfflineLetter");
        sender.expectChat().since(senderMailAck).containsPlain("ImportantOfflineLetter").within(Duration.ofSeconds(5));

        MinecraftClient reconnected = (MinecraftClient) server.connectClient("MailRecip", o -> o.locale("en_us"));

        // then
        reconnected.expectChat().containsPlain("ImportantOfflineLetter").within(Duration.ofSeconds(8));
    }
}
