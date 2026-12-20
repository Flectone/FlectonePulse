package net.flectone.pulse.module.message.bubble.splitter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.KeybindComponent;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("BubbleMessageSplitter")
class BubbleMessageSplitterTest {

    private final BubbleMessageSplitter splitter = new BubbleMessageSplitter();
    private final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();

    @Nested
    @DisplayName("Limits and boundary conditions")
    class LimitsSpec {

        @Test
        @DisplayName("should return empty list for non-positive limits or empty input, and single chunk on exact fit")
        void shouldReturnEmptyForInvalidLimitsAndSingleChunkOnExactFit() {
            // given
            Component text = Component.text("hello");

            // when
            List<Component> zeroMaxLen = splitter.split(text, 0, 2, "-", 5);
            List<Component> negativeMaxLen = splitter.split(text, -3, 2, "-", 5);
            List<Component> zeroMaxCount = splitter.split(text, 10, 2, "-", 0);
            List<Component> emptyInput = splitter.split(Component.empty(), 10, 2, "-", 5);
            List<Component> exactFit = splitter.split(text, 5, 2, "-", 5);

            // then
            assertTrue(zeroMaxLen.isEmpty());
            assertTrue(negativeMaxLen.isEmpty());
            assertTrue(zeroMaxCount.isEmpty());
            assertTrue(emptyInput.isEmpty());
            assertEquals(1, exactFit.size());
            assertEquals("hello", plain.serialize(exactFit.getFirst()));
        }

        @Test
        @DisplayName("should enforce maxCount cap across styled child segments")
        void shouldEnforceMaxCountCapAcrossStyledChildSegments() {
            // given
            Component nested = Component.text("AAAA", NamedTextColor.RED)
                    .append(Component.text("BBBB", NamedTextColor.GREEN))
                    .append(Component.text("CCCC", NamedTextColor.BLUE));

            // when
            List<Component> capped = splitter.split(nested, 4, 0, "", 2);

            // then
            assertEquals(2, capped.size());
            assertEquals("AAAA", plain.serialize(capped.get(0)));
            assertEquals("BBBB", plain.serialize(capped.get(1)));
        }
    }

    @Nested
    @DisplayName("Word wrapping and Unicode safety")
    class WrappingSpec {

        @Test
        @DisplayName("should break cleanly on spaces within hint buffer and trim whitespace")
        void shouldBreakCleanlyOnSpacesAndTrimWhitespace() {
            // given
            Component message = Component.text("hello world again");

            // when
            List<Component> chunks = splitter.split(message, 8, 5, "-", 5);

            // then
            assertEquals(List.of("hello", "world", "again"), chunks.stream().map(plain::serialize).toList());
        }

        @Test
        @DisplayName("should split long styled word with word-break hint inheriting piece style")
        void shouldSplitLongWordWithHintInheritingStyle() {
            // given
            Component styledWord = Component.text("abcdefghij", NamedTextColor.GOLD, TextDecoration.BOLD);

            // when
            List<Component> chunks = splitter.split(styledWord, 4, 2, "-", 5);

            // then
            assertEquals(List.of("abcd-", "efgh-", "ij"), chunks.stream().map(plain::serialize).toList());
            List<Component> firstChildren = chunks.getFirst().children();
            TextComponent hintComponent = (TextComponent) firstChildren.getLast();
            assertEquals("-", hintComponent.content());
            assertEquals(NamedTextColor.GOLD, hintComponent.color());
            assertTrue(hintComponent.hasDecoration(TextDecoration.BOLD));
        }

        @Test
        @DisplayName("should never split surrogate pairs or emoji in half")
        void shouldNeverSplitSurrogatePairsOrEmojiInHalf() {
            // given
            String emoji = "\uD83D\uDE00";
            Component withEmoji = Component.text("abc" + emoji + "def");

            // when
            List<Component> chunks = splitter.split(withEmoji, 4, 0, "", 10);
            List<Component> singleEmojiChunks = splitter.split(Component.text(emoji + "a"), 1, 0, "", 5);

            // then
            assertFalse(chunks.isEmpty());
            for (Component chunk : chunks) {
                assertNoUnpairedSurrogates(plain.serialize(chunk));
            }

            String rejoined = String.join("", chunks.stream().map(plain::serialize).toList());
            assertEquals("abc" + emoji + "def", rejoined);

            for (Component chunk : singleEmojiChunks) {
                assertNoUnpairedSurrogates(plain.serialize(chunk));
            }

            assertEquals(emoji, plain.serialize(singleEmojiChunks.getFirst()));
        }

        @Test
        @DisplayName("should preserve non-text components as atomic unbreakable units")
        void shouldPreserveNonTextComponentsAsAtomicUnits() {
            // given
            Component message = Component.text("Hi ", NamedTextColor.AQUA)
                    .append(Component.keybind("key.jump"))
                    .append(Component.text(" world"));

            // when
            List<Component> chunks = splitter.split(message, 4, 2, "-", 5);

            // then
            assertTrue(chunks.size() >= 2);
            boolean foundKeybind = chunks.stream().anyMatch(chunk -> containsKeybind(chunk, "key.jump"));
            assertTrue(foundKeybind, "Non-text object component must be preserved intact across splits");
        }
    }

    private static void assertNoUnpairedSurrogates(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                assertTrue(
                        i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1)),
                        "Found unpaired high surrogate in: " + text
                );
                i++;
            } else {
                assertFalse(Character.isLowSurrogate(c), "Found unpaired low surrogate in: " + text);
            }
        }
    }

    private static boolean containsKeybind(Component component, String key) {
        if (component instanceof KeybindComponent keybind && key.equals(keybind.keybind())) {
            return true;
        }

        for (Component child : component.children()) {
            if (containsKeybind(child, key)) {
                return true;
            }
        }

        return false;
    }
}
