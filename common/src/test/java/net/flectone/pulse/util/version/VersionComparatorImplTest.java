package net.flectone.pulse.util.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("VersionComparatorImpl")
class VersionComparatorImplTest {

    private final VersionComparatorImpl comparator = new VersionComparatorImpl();

    @Nested
    @DisplayName("Semantic version comparison")
    class SemanticComparisonSpec {

        @ParameterizedTest
        @CsvSource({
                "1.9.0, 1.10.0, true",
                "1.10.0, 1.9.0, false",
                "1.14.9, 1.15.0, true",
                "2.0.0, 1.99.99, false",
                "1.15.2, 1.15.2, false",
                "0.0.1, 0.0.2, true"
        })
        @DisplayName("should compare numeric version segments without lexicographical bugs")
        void shouldCompareNumericSegments(String first, String second, boolean expectedOlder) {
            // when
            boolean older = comparator.isOlderThan(first, second);

            // then
            assertEquals(expectedOlder, older);
        }

        @Test
        @DisplayName("should strip arbitrary pre-release suffixes before comparing numbers")
        void shouldStripPreReleaseSuffixesBeforeComparingNumbers() {
            // when & then
            assertTrue(comparator.isOlderThan("1.15.0-beta.1", "1.15.1-alpha"));
            assertFalse(comparator.isOlderThan("1.15.0-alpha", "1.15.0-beta"));
        }

        @Test
        @DisplayName("should handle mismatched segment counts and reject non-numeric segments")
        void shouldHandleMismatchedSegmentCountsAndRejectNonNumericSegments() {
            // when & then
            assertFalse(comparator.isOlderThan("1.15", "1.15.0"));
            assertFalse(comparator.isOlderThan("", "1.15.0"));
            assertTrue(comparator.isOlderThan("1.15.0", "1.15"));
            assertTrue(comparator.isOlderThan("1.15.0", "1.15.0.1"));
            assertThrows(NumberFormatException.class, () -> comparator.isOlderThan("v1.15.0", "1.15.1"));
        }
    }

    @Nested
    @DisplayName("SNAPSHOT precedence")
    class SnapshotSpec {

        @Test
        @DisplayName("should detect exact uppercase SNAPSHOT suffix and respect checkSnapshot flag")
        void shouldDetectSnapshotSuffixAndRespectCheckSnapshotFlag() {
            // when & then
            // snapshot detection
            assertTrue(comparator.isSnapshot("1.15.0-SNAPSHOT"));
            assertFalse(comparator.isSnapshot("1.15.0"));
            assertFalse(comparator.isSnapshot("1.15.0-snapshot"));
            assertFalse(comparator.isSnapshot("1.15.0-RC1"));

            // when & then
            // same base version
            assertTrue(comparator.isOlderThan("1.15.0-SNAPSHOT", "1.15.0", true));
            assertFalse(comparator.isOlderThan("1.15.0-SNAPSHOT", "1.15.0", false));
            assertFalse(comparator.isOlderThan("1.15.0", "1.15.0-SNAPSHOT", true));
            assertFalse(comparator.isOlderThan("1.15.0-SNAPSHOT", "1.15.0-SNAPSHOT", true));

            // when & then
            // higher base version snapshot stays newer than older release
            assertFalse(comparator.isOlderThan("1.16.0-SNAPSHOT", "1.15.9", true));
            assertTrue(comparator.isOlderThan("1.15.9", "1.16.0-SNAPSHOT", true));
        }
    }
}
