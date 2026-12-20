package net.flectone.pulse.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SystemVariableResolverImpl")
class SystemVariableResolverImplTest {

    private final SystemVariableResolverImpl envResolver = new SystemVariableResolverImpl();

    @Test
    @DisplayName("should substitute env vars with defaults and preserve unmatched syntax")
    void shouldSubstituteEnvVarsWithDefaultsAndPreserveUnmatchedSyntax() {
        // given
        Map.Entry<String, String> realEnv = System.getenv().entrySet().stream()
                .filter(entry -> entry.getKey().matches("[A-Za-z0-9_.-]+"))
                .filter(entry -> !entry.getValue().isEmpty() && !entry.getValue().contains("$") && !entry.getValue().contains("{"))
                .findFirst()
                .orElseThrow();

        // when
        String missingWithDefaults = envResolver.substituteEnvVars(
                "host=${FP_NONEXISTENT_HOST_XYZ:localhost}:${FP_NONEXISTENT_PORT_XYZ:3306} pass=${FP_NONEXISTENT_PASS_XYZ}"
        );
        String emptyDefault = envResolver.substituteEnvVars("val=[${FP_NONEXISTENT_EMPTY_XYZ:}]");
        String unclosed = envResolver.substituteEnvVars("${UNCLOSED");
        String resolvedRealEnv = envResolver.substituteEnvVars("prefix-${" + realEnv.getKey() + ":fallback}-suffix");

        // then
        assertNull(envResolver.substituteEnvVars(null));
        assertEquals("", envResolver.substituteEnvVars(""));
        assertEquals("plain text without vars", envResolver.substituteEnvVars("plain text without vars"));
        assertEquals("host=localhost:3306 pass=", missingWithDefaults);
        assertEquals("val=[]", emptyDefault);
        assertEquals("${UNCLOSED", unclosed);
        assertEquals("prefix-" + realEnv.getValue() + "-suffix", resolvedRealEnv);
    }
}
