package net.flectone.pulse.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import net.flectone.pulse.logging.FLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("ColorConverterImpl")
class ColorConverterImplTest {

    private FLogger fLogger;
    private ColorConverterImpl converter;

    @BeforeEach
    void setUp() {
        this.fLogger = mock(FLogger.class);
        this.converter = new ColorConverterImpl(fLogger);
    }

    @Nested
    @DisplayName("Color token validation")
    class ValidationSpec {

        @ParameterizedTest
        @ValueSource(strings = {
                "#000000",
                "#ff55aa",
                "#AbCdEf",
                "<gradient:#000000:#ffffff>",
                "<gradient:#12ab34:#CD56ef>",
                "<red>",
                "<dark_aqua>",
                "&a",
                "&f"
        })
        @DisplayName("should accept valid hex, gradient, named, and legacy color tokens")
        void shouldAcceptValidColorTokens(String color) {
            // when
            String validated = converter.isCorrect(color);

            // then
            assertEquals(color, validated);
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "null",
                "",
                "#fff",
                "#12345",
                "#1234567",
                "#gggggg",
                "ff55aa",
                "<gradient:#000:#fff>",
                "<gradient:#000000:#ffffff:#111111>",
                "<gradient:#zzzzzz:#ffffff>",
                "<gradient:#000000:#ffffff",
                "red",
                "not_a_color",
                "&z"
        })
        @DisplayName("should reject malformed or unsupported color tokens")
        void shouldRejectMalformedOrUnsupportedColorTokens(String color) {
            // when
            String validated = converter.isCorrect(color);

            // then
            assertNull(validated);
        }

        @Test
        @DisplayName("should return null for null input")
        void shouldReturnNullForNullInput() {
            // when
            String validated = converter.isCorrect(null);

            // then
            assertNull(validated);
        }
    }

    @Nested
    @DisplayName("HEX to ARGB parsing")
    class HexParsingSpec {

        @Test
        @DisplayName("should parse short and full RGB/RGBA hex strings into ARGB without warnings")
        void shouldParseShortAndFullRgbAndRgbaHexStringsIntoArgb() {
            // when & then
            assertEquals(0xFFFF0088, converter.parseHexToArgb("#f08"));
            assertEquals(0xFF112233, converter.parseHexToArgb("  #123  "));
            assertEquals(0x44FF00AA, converter.parseHexToArgb("#f0a4"));
            assertEquals(0xFF1A2B3C, converter.parseHexToArgb("#1A2B3C"));
            assertEquals(0x40000000, converter.parseHexToArgb("#00000040"));
            assertEquals(0x80ABCDEF, converter.parseHexToArgb("ABCDEF80"));

            then(fLogger).should(never()).warning(anyString());
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "#", "#12", "#12345", "#1234567", "#123456789"})
        @DisplayName("should fall back to default background color and warn on invalid HEX length")
        void shouldFallBackToDefaultBackgroundOnInvalidHexLength(String invalidHex) {
            // when
            int argb = converter.parseHexToArgb(invalidHex);

            // then
            assertEquals(ColorConverter.DEFAULT_BACKGROUND_COLOR, argb);
            then(fLogger).should().warning("Incorrect HEX string length");
        }

        @Test
        @DisplayName("should fall back to default background color and warn on invalid RGB or alpha characters")
        void shouldFallBackToDefaultBackgroundOnInvalidRgbOrAlphaCharacters() {
            // when
            int badRgb = converter.parseHexToArgb("#ZZZZZZ");
            int badAlpha = converter.parseHexToArgb("#112233ZZ");

            // then
            assertEquals(ColorConverter.DEFAULT_BACKGROUND_COLOR, badRgb);
            assertEquals(ColorConverter.DEFAULT_BACKGROUND_COLOR, badAlpha);
            then(fLogger).should(times(2)).warning("Incorrect HEX characters");
        }
    }
}
