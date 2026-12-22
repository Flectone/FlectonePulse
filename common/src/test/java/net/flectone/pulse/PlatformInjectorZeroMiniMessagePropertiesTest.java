package net.flectone.pulse;

import net.flectone.minimessage.ZeroMiniMessageProperties;
import net.flectone.pulse.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PlatformInjector ZeroMiniMessage properties")
class PlatformInjectorZeroMiniMessagePropertiesTest {

    @Test
    @DisplayName("should let JVM system properties override config.yml ZeroMiniMessage settings")
    void shouldAllowSystemPropertyOverride() {
        String prev = System.getProperty(ZeroMiniMessageProperties.PROP_JIT_ENABLED);
        System.setProperty(ZeroMiniMessageProperties.PROP_JIT_ENABLED, "false");

        try {
            Config config = Config.builder()
                    .zerominimessage(Config.Zerominimessage.builder()
                            .enable(true)
                            .jit(true)
                            .build()
                    )
                    .metrics(Config.Metrics.builder().enable(true).build())
                    .build();

            ZeroMiniMessageProperties props = PlatformInjector.createZeroMiniMessageProperties(config);

            assertFalse(props.jitEnabled());
            assertTrue(props.metricsEnabled());
        } finally {
            if (prev == null) {
                System.clearProperty(ZeroMiniMessageProperties.PROP_JIT_ENABLED);
            } else {
                System.setProperty(ZeroMiniMessageProperties.PROP_JIT_ENABLED, prev);
            }
        }
    }

}
