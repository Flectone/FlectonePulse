package net.flectone.pulse.module.integration.discord.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import discord4j.rest.util.AllowedMentions;
import java.util.List;
import java.util.Optional;
import net.flectone.pulse.config.Localization;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DiscordAllowedMentionsParser")
class DiscordAllowedMentionsParserTest {

    @Test
    @DisplayName("should parse mention types, suppress all mentions on null config, and filter invalid mixed entries")
    void shouldParseMentionTypesAndFilterInvalidMixedEntries() {
        // given
        DiscordAllowedMentionsParser parser = new DiscordAllowedMentionsParser(new DiscordSnowflakeParser());
        Localization.Integration.Discord.AllowedMentions mixedConfig = new Localization.Integration.Discord.AllowedMentions(
                List.of("users", "bogus"),
                List.of("111111111111111111", "bad_id"),
                null
        );

        // when
        AllowedMentions suppressed = parser.parse(null);
        AllowedMentions parsed = parser.parse(mixedConfig);

        // then
        assertEquals(Optional.of(AllowedMentions.Type.EVERYONE_AND_HERE), parser.parseType("everyone"));
        assertEquals(Optional.of(AllowedMentions.Type.USER), parser.parseType("USER"));
        assertEquals(Optional.of(AllowedMentions.Type.ROLE), parser.parseType("roles"));
        assertEquals(Optional.empty(), parser.parseType("unknown"));
        assertEquals(AllowedMentions.suppressAll().toData(), suppressed.toData());
        assertTrue(parsed.toData().parse().get().contains("users"));
        assertTrue(parsed.toData().users().get().contains("111111111111111111"));
    }
}
