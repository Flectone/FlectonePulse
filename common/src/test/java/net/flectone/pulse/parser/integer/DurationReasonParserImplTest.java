package net.flectone.pulse.parser.integer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.List;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Pair;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.context.CommandInput;
import org.incendo.cloud.parser.ArgumentParseResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DurationReasonParserImpl")
class DurationReasonParserImplTest {

    private final DurationReasonParserImpl parser = new DurationReasonParserImpl();

    @Test
    @DisplayName("should parse compound case-insensitive durations and reject invalid or overflowing tokens")
    void shouldParseCompoundDurationsAndRejectInvalidOrOverflowingTokens() {
        // given
        long expectedCompound = Duration.ofDays(2).plusHours(3).plusMinutes(15).plusSeconds(45).toMillis();

        // when & then
        // valid compound and duplicate units
        assertEquals(expectedCompound, parser.parseTime("2d3h15m45s"));
        assertEquals(expectedCompound, parser.parseTime("2D3H15M45S"));
        assertEquals(Duration.ofMinutes(90).toMillis(), parser.parseTime("1h30m"));
        assertEquals(Duration.ofSeconds(120).toMillis(), parser.parseTime("60s60s"));

        // when & then
        // zero, empty, garbage, negative, and overflow return UNKNOWN_TIME
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime(null));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime(""));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("0s"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("0d0h0m0s"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("10mXYZ"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("abc10m"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("5w"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("-5m"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("99999999999s"));
        assertEquals(DurationReasonParser.UNKNOWN_TIME, parser.parseTime("2000000000d".repeat(60)));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("should parse command input for empty, duration-only, duration+reason, and reason-only")
    void shouldParseCommandInputCombinations() {
        // given
        CommandContext<FPlayer> context = mock(CommandContext.class);

        // when
        ArgumentParseResult<Pair<Long, String>> empty = parser.parse(context, CommandInput.of(""));
        ArgumentParseResult<Pair<Long, String>> durationOnly = parser.parse(context, CommandInput.of("15m"));
        ArgumentParseResult<Pair<Long, String>> durationAndReason = parser.parse(context, CommandInput.of("1h30m Спам в глобальный чат"));
        ArgumentParseResult<Pair<Long, String>> reasonSingle = parser.parse(context, CommandInput.of("Griefing"));
        ArgumentParseResult<Pair<Long, String>> reasonMulti = parser.parse(context, CommandInput.of("Нарушение правил сервера"));

        // then
        assertTrue(empty.parsedValue().isPresent());
        assertEquals(Pair.of(DurationReasonParser.UNKNOWN_TIME, null), empty.parsedValue().get());
        assertEquals(Pair.of(Duration.ofMinutes(15).toMillis(), ""), durationOnly.parsedValue().orElseThrow());
        assertEquals(Pair.of(Duration.ofMinutes(90).toMillis(), "Спам в глобальный чат"), durationAndReason.parsedValue().orElseThrow());
        assertEquals(Pair.of(DurationReasonParser.UNKNOWN_TIME, "Griefing"), reasonSingle.parsedValue().orElseThrow());
        assertEquals(Pair.of(DurationReasonParser.UNKNOWN_TIME, "Нарушение правил сервера"), reasonMulti.parsedValue().orElseThrow());
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("should suggest digits on empty input, remaining units after digits, and nothing after a unit letter")
    void shouldSuggestDigitsAndRemainingUnitsContextually() {
        // given
        CommandContext<FPlayer> context = mock(CommandContext.class);

        // when & then
        assertEquals(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9"), parser.stringSuggestions(context, CommandInput.of("")));
        assertEquals(List.of("5d", "5h", "5m", "5s"), parser.stringSuggestions(context, CommandInput.of("5")));
        assertEquals(List.of("1d2h", "1d2m", "1d2s"), parser.stringSuggestions(context, CommandInput.of("1d2")));
        assertEquals(List.of(), parser.stringSuggestions(context, CommandInput.of("5m")));
    }
}
