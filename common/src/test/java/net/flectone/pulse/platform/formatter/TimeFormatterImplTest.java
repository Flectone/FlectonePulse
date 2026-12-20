package net.flectone.pulse.platform.formatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.service.SocialService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("TimeFormatterImpl")
class TimeFormatterImplTest {

    @Test
    @DisplayName("should drop zero units, clamp negatives, trim fractional zeros, and tolerate empty format")
    void shouldFormatDurationsHandlingNegativesZerosAndDecimals() {
        // given
        FileFacade fileFacade = mock(FileFacade.class);
        SocialService socialService = mock(SocialService.class);
        Localization localization = mock(Localization.class);
        FPlayer player = mock(FPlayer.class);

        given(socialService.getSetting(player, SettingText.LOCALE)).willReturn("en_us");
        given(fileFacade.localization("en_us")).willReturn(localization);
        given(localization.time()).willReturn(new Localization.Time("yyyy-MM-dd HH:mm", "d'd' H'h' m'm' s's'", "permanent", "0s"));

        TimeFormatterImpl formatter = new TimeFormatterImpl(fileFacade, socialService);

        // when & then
        // standard duration formatting
        assertEquals("0s", formatter.format(player, -5_000L));
        assertEquals("0s", formatter.format(player, 0L));
        assertEquals("59s", formatter.format(player, 59_000L));
        assertEquals("1m", formatter.format(player, 60_000L));
        assertEquals("1h 1s", formatter.format(player, 3_601_000L));
        assertEquals("2d 3m", formatter.format(player, Duration.ofDays(2).plusMinutes(3).toMillis()));
        assertEquals("Muted for 1m 30s!", formatter.format(player, 90_000L, "Muted for <time>!"));

        // given
        // decimal seconds format
        given(localization.time()).willReturn(new Localization.Time("yyyy-MM-dd", "s.SSS's'", "permanent", "0s"));

        // when & then
        assertEquals("1.5s", formatter.format(player, 1_500L));
        assertEquals("2s", formatter.format(player, 2_000L));

        // given
        // empty format
        given(localization.time()).willReturn(new Localization.Time("yyyy-MM-dd", "", "permanent", "0s"));

        // when & then
        assertEquals("", formatter.format(player, 5_000L));
    }
}
