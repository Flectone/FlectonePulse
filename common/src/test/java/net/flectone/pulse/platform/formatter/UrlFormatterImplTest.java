package net.flectone.pulse.platform.formatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("UrlFormatterImpl")
class UrlFormatterImplTest {

    private final UrlFormatterImpl urlFormatter = new UrlFormatterImpl();

    @Test
    @DisplayName("should escape and unescape ampersands while handling null and empty safely")
    void shouldEscapeAndUnescapeAmpersandsSafely() {
        // given
        String queryUrl = "https://example.com/search?a=1&b=2&c=3";

        // when
        String escaped = urlFormatter.escapeAmpersand(queryUrl);
        String restored = urlFormatter.unescapeAmpersand(escaped);

        // then
        assertEquals("", urlFormatter.escapeAmpersand(null));
        assertEquals("", urlFormatter.escapeAmpersand(""));
        assertEquals("", urlFormatter.unescapeAmpersand(null));
        assertEquals("", urlFormatter.unescapeAmpersand(""));
        assertFalse(escaped.contains("&"));
        assertEquals(queryUrl, restored);
    }

    @Test
    @DisplayName("should convert valid URLs to ASCII and reject malformed or relative URLs")
    void shouldConvertValidUrlsToAsciiAndRejectMalformedUrls() {
        // when & then
        assertEquals("", urlFormatter.toASCII(null));
        assertEquals("", urlFormatter.toASCII(""));
        assertEquals("", urlFormatter.toASCII("not a url"));
        assertEquals("", urlFormatter.toASCII("/relative/path"));
        assertEquals("", urlFormatter.toASCII("https://exam ple.com"));
        assertEquals("https://example.com:8443/path?q=1", urlFormatter.toASCII("https://example.com:8443/path?q=1"));
        assertEquals("https://example.com/%D0%BF%D1%80%D0%B8%D0%B2%D0%B5%D1%82", urlFormatter.toASCII("https://example.com/привет"));
    }

    @Test
    @DisplayName("should extract domain names from standard, credentialed, and fallback scheme-less URLs")
    void shouldExtractDomainNamesFromStandardAndFallbackUrls() {
        // when & then
        assertEquals("", urlFormatter.getDomainName(null));
        assertEquals("", urlFormatter.getDomainName(""));
        assertEquals("flectone.net", urlFormatter.getDomainName("https://flectone.net/docs/pulse?lang=ru#install"));
        assertEquals("sub.example.com", urlFormatter.getDomainName("http://user:pass@sub.example.com:8080/api"));
        assertEquals("play.myserver.gg", urlFormatter.getDomainName("play.myserver.gg:25565/join?ref=1#top"));
        assertEquals("myserver.net", urlFormatter.getDomainName("https://myserver.net/bad path with spaces"));
        assertEquals("example.com", urlFormatter.getDomainName("example.com/user@domain/profile"));
        assertEquals("example.com", urlFormatter.getDomainName("user:pass@example.com:8080/path@ignored"));
    }
}
