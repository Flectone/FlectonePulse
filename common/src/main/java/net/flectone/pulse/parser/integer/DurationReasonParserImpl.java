package net.flectone.pulse.parser.integer;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Pair;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.context.CommandInput;
import org.incendo.cloud.parser.ArgumentParseResult;

import java.time.Duration;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class DurationReasonParserImpl implements DurationReasonParser {

    private static final Pattern DURATION_PATTERN = Pattern.compile("(\\d+[dhms])");
    private static final List<String> TIME_UNITS = List.of("d", "h", "m", "s");

    @Override
    public @NonNull ArgumentParseResult<Pair<Long, String>> parse(@NonNull CommandContext<FPlayer> commandContext, @NonNull CommandInput commandInput) {
        String rawDuration = "";

        int size = commandInput.remainingTokens();
        StringJoiner stringJoiner = new StringJoiner(" ");

        for (int i = 0; i < size; ++i) {
            String word = commandInput.readStringSkipWhitespace(false);

            if (i == 0) {
                rawDuration = word;
                continue;
            }

            stringJoiner.add(word);
        }

        if (rawDuration.isEmpty()) {
            return ArgumentParseResult.success(Pair.of(UNKNOWN_TIME, null));
        }

        String otherInput = stringJoiner.toString();

        long duration = parseTime(rawDuration);
        if (duration != UNKNOWN_TIME) {
            return ArgumentParseResult.success(Pair.of(duration, otherInput));
        }

        return ArgumentParseResult.success(Pair.of(UNKNOWN_TIME, otherInput.isEmpty() ? rawDuration : rawDuration + " " + otherInput));
    }

    @Override
    public long parseTime(String value) {
        if (value == null || value.isEmpty()) return UNKNOWN_TIME;

        Matcher matcher = DURATION_PATTERN.matcher(value.toLowerCase());
        Duration duration = Duration.ZERO;
        int length = 0;

        while (matcher.find()) {
            String group = matcher.group();
            String timeUnit = group.substring(group.length() - 1);
            int timeValue;

            try {
                timeValue = Integer.parseInt(group.substring(0, group.length() - 1));
                duration = switch (timeUnit) {
                    case "d" -> duration.plusDays(timeValue);
                    case "h" -> duration.plusHours(timeValue);
                    case "m" -> duration.plusMinutes(timeValue);
                    case "s" -> duration.plusSeconds(timeValue);
                    default -> Duration.ZERO;
                };
            } catch (NumberFormatException | ArithmeticException _) {
                return UNKNOWN_TIME;
            }

            length += group.length();
        }

        if (duration.isZero() || duration.isNegative() || length != value.length()) return UNKNOWN_TIME;

        try {
            return duration.toMillis();
        } catch (ArithmeticException _) {
            return UNKNOWN_TIME;
        }
    }

    @Override
    public @NonNull Iterable<@NonNull String> stringSuggestions(@NonNull CommandContext<FPlayer> commandContext, @NonNull CommandInput input) {
        if (input.isEmpty(true)) {
            return IntStream.range(1, 10)
                    .mapToObj(String::valueOf)
                    .toList();
        }

        if (Character.isLetter(input.lastRemainingCharacter())) {
            return List.of();
        }

        String string = input.readString();
        return TIME_UNITS.stream()
                .filter(unit -> !string.contains(unit))
                .map(unit -> string + unit)
                .toList();
    }
}
