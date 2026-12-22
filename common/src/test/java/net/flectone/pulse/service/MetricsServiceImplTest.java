package net.flectone.pulse.service;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.flectone.minimessage.ZeroMiniMessageProperties;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.constant.DatabaseType;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.dto.MetricsDTO;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.pipeline.MessagePipelineImpl;
import net.flectone.pulse.pipeline.MessagePipelineTestFixture;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.sender.MetricsSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.serializer.ComponentSerializerImpl;
import net.flectone.pulse.util.LazyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@DisplayName("MetricsServiceImpl")
class MetricsServiceImplTest {

    @Test
    @DisplayName("should include non-destructive jitMetrics on createMetrics and drain on send")
    @SuppressWarnings("unchecked")
    void shouldCollectAndDrainJitMetrics() {
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(
                new ComponentSerializerImpl(new Gson()),
                mock(PlatformPlayerAdapter.class),
                event -> event
        );

        try {
            FPlayer player = MessagePipelineTestFixture.mockPlayer("Steve", false, true);
            pipeline.build(MessageContext.builder()
                    .module(ModuleName.MESSAGE_CHAT)
                    .sender(player)
                    .receiver(player)
                    .message("<green>Hello world")
                    .flag(MessageFlag.USE_CACHE, false)
                    .build());

            MetricsSender sender = mock(MetricsSender.class);
            MetricsServiceImpl service = createService(sender, pipeline);

            MetricsDTO preview = service.createMetrics();
            assertNotNull(preview.jitMetrics());
            assertTrue(preview.jitMetrics().renders().total() >= 1);

            // Second createMetrics must still see the same render (non-destructive)
            MetricsDTO secondPreview = service.createMetrics();
            assertNotNull(secondPreview.jitMetrics());
            assertEquals(preview.jitMetrics().renders().total(), secondPreview.jitMetrics().renders().total());

            // send() drains the interval counters
            service.send();
            ArgumentCaptor<MetricsDTO> captor = ArgumentCaptor.forClass(MetricsDTO.class);
            verify(sender).sendMetrics(captor.capture());

            MetricsDTO sent = captor.getValue();
            assertNotNull(sent.jitMetrics());
            assertTrue(sent.jitMetrics().renders().total() >= 1);

            // Gson serialization matches backend JSON contract
            JsonObject json = new Gson().toJsonTree(sent).getAsJsonObject();
            assertTrue(json.has("jitMetrics"));
            assertEquals(1, json.getAsJsonObject("jitMetrics").get("schemaVersion").getAsInt());

            // After drain, counters reset to 0
            MetricsDTO afterDrain = service.createMetrics();
            assertNotNull(afterDrain.jitMetrics());
            assertEquals(0L, afterDrain.jitMetrics().renders().total());
        } finally {
            pipeline.close();
        }
    }

    @Test
    @DisplayName("should omit jitMetrics when ZeroMiniMessage metrics are disabled")
    void shouldOmitJitMetricsWhenDisabled() {
        String prev = System.getProperty(ZeroMiniMessageProperties.PROP_METRICS_ENABLED);
        System.setProperty(ZeroMiniMessageProperties.PROP_METRICS_ENABLED, "false");
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(
                new ComponentSerializerImpl(new Gson()),
                mock(PlatformPlayerAdapter.class),
                event -> event
        );

        try {
            MetricsServiceImpl service = createService(mock(MetricsSender.class), pipeline);
            MetricsDTO dto = service.createMetrics();

            assertNull(dto.jitMetrics());
            JsonObject json = new Gson().toJsonTree(dto).getAsJsonObject();
            assertFalse(json.has("jitMetrics"));
        } finally {
            pipeline.close();
            if (prev == null) {
                System.clearProperty(ZeroMiniMessageProperties.PROP_METRICS_ENABLED);
            } else {
                System.setProperty(ZeroMiniMessageProperties.PROP_METRICS_ENABLED, prev);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static MetricsServiceImpl createService(MetricsSender sender, MessagePipeline pipeline) {
        PlatformServerAdapter serverAdapter = mock(PlatformServerAdapter.class);
        given(serverAdapter.getServerUUID()).willReturn("srv-test");
        given(serverAdapter.getServerCore()).willReturn("Paper");
        given(serverAdapter.getServerVersionName()).willReturn("26.4.1");
        given(serverAdapter.isOnlineMode()).willReturn(true);
        given(serverAdapter.getOnlinePlayerCount()).willReturn(5);

        Config config = Config.builder()
                .version("1.15.3-SNAPSHOT")
                .language(Config.Language.builder().type("en_us").byPlayer(true).build())
                .database(Config.Database.builder().type(DatabaseType.H2).build())
                .proxy(Config.Proxy.builder()
                        .bungeecord(false)
                        .velocity(false)
                        .redis(Config.Proxy.Redis.builder().enable(false).build())
                        .build()
                )
                .metrics(Config.Metrics.builder().enable(true).build())
                .build();

        FileFacade fileFacade = mock(FileFacade.class);
        given(fileFacade.config()).willReturn(config);

        ModuleController moduleController = mock(ModuleController.class);
        given(moduleController.collectModuleStatuses()).willReturn(Map.of("chat", "true"));

        LazyInstance<MessagePipeline> lazyPipeline = mock(LazyInstance.class);
        given(lazyPipeline.get()).willReturn(pipeline);

        return new MetricsServiceImpl(
                mock(TaskScheduler.class),
                sender,
                serverAdapter,
                fileFacade,
                moduleController,
                lazyPipeline
        );
    }

}
