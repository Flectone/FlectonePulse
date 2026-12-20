package net.flectone.pulse.module.integration.discord.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import discord4j.common.util.Snowflake;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DiscordSnowflakeParser")
class DiscordSnowflakeParserTest {

    @Test
    @DisplayName("should parse valid snowflakes and reject malformed or empty values")
    void shouldParseValidSnowflakesAndRejectMalformedValues() {
        // given
        DiscordSnowflakeParser parser = new DiscordSnowflakeParser();

        // when & then
        assertEquals(Optional.of(Snowflake.of("123456789012345678")), parser.parse("123456789012345678"));
        assertEquals(Optional.empty(), parser.parse("not-a-snowflake"));
        assertEquals(Optional.empty(), parser.parse(""));
    }
}
