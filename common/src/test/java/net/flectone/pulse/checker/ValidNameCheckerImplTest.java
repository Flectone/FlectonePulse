package net.flectone.pulse.checker;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("ValidNameCheckerImpl")
class ValidNameCheckerImplTest {

    private final ValidNameCheckerImpl nameChecker = new ValidNameCheckerImpl();

    @ParameterizedTest
    @ValueSource(strings = {
            "Steve",
            "Player_123",
            ".BedrockPlayer",
            "1234567890123456",
            "a!@#.$%-+="
    })
    @DisplayName("should accept valid player names up to 16 safe ASCII characters")
    void shouldAcceptValidPlayerNames(String validName) {
        // when & then
        assertTrue(nameChecker.check(validName));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "12345678901234567",
            "Has Space",
            "Tab\tChar",
            "New\nLine",
            "Null\0Byte",
            "Tilde~Bad",
            "Игрок",
            "Player😀"
    })
    @DisplayName("should reject empty, overlong, control, non-ASCII, and boundary characters")
    void shouldRejectInvalidPlayerNames(String invalidName) {
        // when & then
        assertFalse(nameChecker.check(invalidName));
    }

    @Test
    @DisplayName("should reject null player name")
    void shouldRejectNullPlayerName() {
        // when & then
        assertFalse(nameChecker.check(null));
    }
}
