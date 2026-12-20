package net.flectone.pulse.model.value;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.bossbar.BossBar.Color;
import net.kyori.adventure.bossbar.BossBar.Flag;
import net.kyori.adventure.bossbar.BossBar.Overlay;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Config value models")
class ConfigValueTest {

    @Nested
    @DisplayName("Range")
    class RangeSpec {

        @Test
        @DisplayName("should share singleton instances for all named scopes")
        void shouldShareSingletonInstancesForAllNamedScopes() {
            // when & then
            for (Range.Type type : Range.Type.values()) {
                if (type == Range.Type.BLOCKS) {
                    continue;
                }

                Range first = Range.get(type);
                Range second = Range.get(type);
                assertSame(first, second);
                assertTrue(first.is(type));
                assertFalse(first.isCustomPermission());
            }
        }

        @ParameterizedTest
        @CsvSource({
                "-5, PERMISSION",
                "-4, WORLD_TYPE",
                "-3, WORLD_NAME",
                "-2, PROXY",
                "-1, SERVER",
                "0, PLAYER"
        })
        @DisplayName("should map legacy numeric marker to named scope")
        void shouldMapLegacyNumericMarkerToNamedScope(int marker, Range.Type expectedType) {
            // when
            Range fromInt = Range.fromJson(marker);
            Range fromString = Range.fromJson(String.valueOf(marker));

            // then
            assertTrue(fromInt.is(expectedType));
            assertEquals(fromInt, fromString);
            assertFalse(fromInt.isCustomPermission());
            assertEquals(expectedType.name(), fromInt.toJson());
        }

        @ParameterizedTest
        @ValueSource(strings = {"server", "SERVER", "Proxy", "world_name", "WORLD_TYPE", "player", "permission"})
        @DisplayName("should parse named scopes case-insensitively and round-trip")
        void shouldParseNamedScopesCaseInsensitively(String raw) {
            // when
            Range parsed = Range.fromJson(raw);

            // then
            assertEquals(raw.toUpperCase(), parsed.type().name());
            assertFalse(parsed.isCustomPermission());
            assertEquals(parsed, Range.fromJson(parsed.toJson()));
        }

        @Test
        @DisplayName("should parse positive block radius and round-trip as integer")
        void shouldParsePositiveBlockRadiusAndRoundTripAsInteger() {
            // when
            Range range = Range.fromJson("100");

            // then
            assertTrue(range.is(Range.Type.BLOCKS));
            assertEquals(100, range.value());
            assertEquals(100, range.toJson());
            assertEquals(range, Range.fromJson(range.toJson()));
        }

        @Test
        @DisplayName("should treat dotted string as custom permission node and round-trip raw value")
        void shouldTreatDottedStringAsCustomPermissionNode() {
            // given
            String node = "flectonepulse.chat.vip";

            // when
            Range custom = Range.fromJson(node);

            // then
            assertTrue(custom.is(Range.Type.PERMISSION));
            assertTrue(custom.isCustomPermission());
            assertEquals(node, custom.value());
            assertEquals(node, custom.toJson());
            assertEquals(custom, Range.fromJson(custom.toJson()));
        }

        @Test
        @DisplayName("should reject negative block radii and direct BLOCKS singleton lookup")
        void shouldRejectNegativeBlockRadiiAndBlocksLookup() {
            // when & then
            assertThrows(IllegalArgumentException.class, () -> new Range(-1));
            assertThrows(IllegalArgumentException.class, () -> new Range(-100));
            assertThrows(IllegalArgumentException.class, () -> Range.get(Range.Type.BLOCKS));
        }

        @Test
        @DisplayName("should reject negative markers below lowest known scope")
        void shouldRejectNegativeMarkersBelowLowestKnownScope() {
            // when & then
            assertThrows(IllegalArgumentException.class, () -> Range.fromJson(-6));
            assertThrows(IllegalArgumentException.class, () -> Range.fromJson(Integer.MIN_VALUE));
            assertEquals(Optional.empty(), Range.fromString("-6"));
            assertEquals(Optional.empty(), Range.fromString("-999"));
        }

        @Test
        @DisplayName("should reject BLOCKS keyword, unknown scope names, empty strings, and integer overflow")
        void shouldRejectBlocksKeywordUnknownScopesAndOverflow() {
            // when & then
            assertThrows(IllegalArgumentException.class, () -> Range.fromJson("BLOCKS"));
            assertThrows(IllegalArgumentException.class, () -> Range.fromJson("UNKNOWN_SCOPE"));
            assertThrows(IllegalArgumentException.class, () -> Range.fromJson(""));
            assertEquals(Optional.empty(), Range.fromString("BLOCKS"));
            assertEquals(Optional.empty(), Range.fromString("invalid_scope"));
            assertEquals(Optional.empty(), Range.fromString("99999999999999999999"));
        }
    }

    @Nested
    @DisplayName("Destination")
    class DestinationSpec {

        @Test
        @DisplayName("should fall back null type to CHAT and populate defaults only for chosen type")
        void shouldFallBackNullTypeToChatAndPopulateTypeSpecificDefaults() {
            // when
            Destination nullType = new Destination(null);
            Destination title = new Destination(Destination.Type.TITLE);

            // then
            assertEquals(Destination.Type.CHAT, nullType.type());
            assertNull(nullType.subtext());
            assertNull(nullType.bossBar());
            assertNull(nullType.times());
            assertNull(nullType.toast());
            assertNull(nullType.headText());

            assertEquals(Destination.DEFAULT_SUBTEXT, title.subtext());
            assertEquals(Destination.DEFAULT_TIMES, title.times());
            assertNull(title.bossBar());
            assertNull(title.toast());
            assertNull(title.headText());
        }

        @Test
        @DisplayName("should collapse simple destination types to shared empty singletons")
        void shouldCollapseSimpleTypesToSharedEmptySingletons() {
            // when & then
            assertSame(Destination.EMPTY_CHAT, Destination.fromJson(Map.of("type", "CHAT")));
            assertSame(Destination.EMPTY_BRAND, Destination.fromJson(Map.of("type", "BRAND")));
            assertSame(Destination.EMPTY_TAB_HEADER, Destination.fromJson(Map.of("type", "TAB_HEADER")));
            assertSame(Destination.EMPTY_TAB_FOOTER, Destination.fromJson(Map.of("type", "TAB_FOOTER")));
        }

        @Test
        @DisplayName("should reject unknown or missing destination type")
        void shouldRejectUnknownOrMissingDestinationType() {
            // when & then
            assertThrows(IllegalArgumentException.class, () -> Destination.fromJson(Map.of("type", "HOLOGRAM")));
            assertThrows(IllegalArgumentException.class, () -> Destination.fromJson(Map.of()));
        }

        @Test
        @DisplayName("should collapse default BOSS_BAR and round-trip custom flags and styling")
        void shouldCollapseDefaultBossBarAndRoundTripCustomFlags() {
            // given
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("type", "BOSS_BAR");
            raw.put("duration", "240");
            raw.put("health", "0.75");
            raw.put("overlay", "NOTCHED_10");
            raw.put("color", "PURPLE");
            raw.put("play_boss_music", "true");
            raw.put("create_world_fog", "true");
            raw.put("darken_screen", "true");

            // when
            Destination defaultBar = Destination.fromJson(Map.of("type", "BOSS_BAR"));
            Destination parsed = Destination.fromJson(raw);
            Destination roundTripped = Destination.fromJson(parsed.toJson());

            // then
            assertSame(Destination.EMPTY_BOSS_BAR, defaultBar);
            assertNotSame(Destination.EMPTY_BOSS_BAR, parsed);
            assertEquals(240L, parsed.bossBar().duration());
            assertEquals(0.75f, parsed.bossBar().health());
            assertEquals(Overlay.NOTCHED_10, parsed.bossBar().overlay());
            assertEquals(Color.PURPLE, parsed.bossBar().color());
            assertTrue(parsed.bossBar().flags().contains(Flag.PLAY_BOSS_MUSIC));
            assertTrue(parsed.bossBar().flags().contains(Flag.CREATE_WORLD_FOG));
            assertTrue(parsed.bossBar().flags().contains(Flag.DARKEN_SCREEN));
            assertEquals(parsed, roundTripped);
        }

        @Test
        @DisplayName("should not mutate original BossBar when adding a flag")
        void shouldNotMutateOriginalBossBarWhenAddingFlag() {
            // given
            BossBar original = Destination.DEFAULT_BOSS_BAR;

            // when
            BossBar modified = original.withFlag(Flag.DARKEN_SCREEN);

            // then
            assertTrue(original.flags().isEmpty());
            assertEquals(1, modified.flags().size());
            assertTrue(modified.flags().contains(Flag.DARKEN_SCREEN));
        }

        @Test
        @DisplayName("should parse missing, default, and custom times for Title, Subtitle, and ActionBar")
        void shouldParseMissingDefaultAndCustomTimes() {
            // given
            Map<String, Object> defaultTimes = Map.of("fade_in", 20, "stay", 60, "fade_out", 20);
            Map<String, Object> customTitleMap = Map.of(
                    "type", "TITLE",
                    "subtext", "<gray>Subtitle line",
                    "times", Map.of("fade_in", 5, "stay", 40, "fade_out", 15)
            );

            // when
            Destination titleWithoutTimes = Destination.fromJson(Map.of("type", "TITLE"));
            Destination customActionBar = Destination.fromJson(Map.of("type", "ACTION_BAR", "times", Map.of("stay", 120)));
            Map<String, Object> actionBarJson = customActionBar.toJson();
            @SuppressWarnings("unchecked")
            Map<String, Object> serializedTimes = (Map<String, Object>) actionBarJson.get("times");
            Destination customTitle = Destination.fromJson(customTitleMap);

            // then
            assertEquals(Destination.DEFAULT_TIMES, titleWithoutTimes.times());
            assertSame(Destination.EMPTY_ACTION_BAR, Destination.fromJson(Map.of("type", "ACTION_BAR", "times", defaultTimes)));
            assertSame(Destination.EMPTY_TITLE, Destination.fromJson(Map.of("type", "TITLE", "times", defaultTimes)));
            assertSame(Destination.EMPTY_SUBTITLE, Destination.fromJson(Map.of("type", "SUBTITLE", "times", defaultTimes)));
            assertFalse(actionBarJson.containsKey("subtext"));
            assertEquals(120, serializedTimes.get("stay"));
            assertFalse(serializedTimes.containsKey("fade_in"));
            assertFalse(serializedTimes.containsKey("fade_out"));
            assertEquals(customTitle, Destination.fromJson(customTitle.toJson()));
        }

        @Test
        @DisplayName("should preserve custom subtext on default Toast and round-trip custom icon and style")
        void shouldPreserveCustomSubtextAndRoundTripCustomToast() {
            // given
            Map<String, Object> customToastMap = Map.of(
                    "type", "TOAST",
                    "icon", "minecraft:nether_star",
                    "style", "CHALLENGE",
                    "subtext", "Unlocked!"
            );

            // when
            Destination emptyToast = Destination.fromJson(Map.of("type", "TOAST"));
            Destination defaultIconCustomSubtext = Destination.fromJson(Map.of("type", "TOAST", "subtext", "Custom line"));
            Destination customToast = Destination.fromJson(customToastMap);

            // then
            assertSame(Destination.EMPTY_TOAST, emptyToast);
            assertNotSame(Destination.EMPTY_TOAST, defaultIconCustomSubtext);
            assertEquals("Custom line", defaultIconCustomSubtext.subtext());
            assertEquals("minecraft:nether_star", customToast.toast().icon());
            assertEquals(Toast.Type.CHALLENGE, customToast.toast().style());
            assertEquals("Unlocked!", customToast.subtext());
            assertEquals(customToast, Destination.fromJson(customToast.toJson()));
        }

        @Test
        @DisplayName("should fall back invalid billboard to CENTER and handle missing modern block in HeadText")
        void shouldFallBackInvalidBillboardAndHandleMissingModernBlock() {
            // given
            Map<String, Object> withoutModernMap = Map.of(
                    "type", "HEAD_TEXT",
                    "visible_to_self", "true",
                    "distance", "12.5",
                    "life_time", "-1"
            );
            Map<String, Object> modernMap = new LinkedHashMap<>();
            modernMap.put("enable", "true");
            modernMap.put("has_shadow", "false");
            modernMap.put("see_through", "true");
            modernMap.put("disable_see_through_when_sneaking", "false");
            modernMap.put("background", "#11223344");
            modernMap.put("animation_time", "10");
            modernMap.put("offset_x", "0.5");
            modernMap.put("offset_y", "1.25");
            modernMap.put("offset_z", "-0.5");
            modernMap.put("scale", "1.5");
            modernMap.put("scale_with_player", "true");
            modernMap.put("space", "0.4");
            modernMap.put("billboard", "NOT_A_REAL_BILLBOARD");

            // when
            Destination withoutModern = Destination.fromJson(withoutModernMap);
            Destination parsed = Destination.fromJson(Map.of("type", "HEAD_TEXT", "modern", modernMap));

            // then
            assertTrue(withoutModern.headText().visibleToSelf());
            assertEquals(12.5, withoutModern.headText().distance());
            assertTrue(withoutModern.headText().isPermanent());
            assertEquals(Destination.DEFAULT_HEAD_TEXT.modern(), withoutModern.headText().modern());
            assertEquals(HeadText.Modern.Billboard.CENTER, parsed.headText().modern().billboard());
            assertEquals("#11223344", parsed.headText().modern().background());
            assertFalse(parsed.headText().modern().disableSeeThroughWhenSneaking());
            assertEquals(parsed, Destination.fromJson(parsed.toJson()));
        }
    }

    @Nested
    @DisplayName("Cooldown")
    class CooldownSpec {

        @Test
        @DisplayName("should collapse disabled configs to DEFAULT and omit duration in JSON")
        void shouldCollapseDisabledConfigsToDefaultAndOmitDurationInJson() {
            // given
            Map<String, Object> disabledMap = Map.of("enable", false, "duration", 999);
            Map<String, Object> emptyMap = Map.of();

            // when
            Cooldown fromDisabled = Cooldown.fromJson(disabledMap);
            Cooldown fromEmpty = Cooldown.fromJson(emptyMap);
            Map<String, Object> defaultJson = Cooldown.DEFAULT.toJson();

            // then
            assertSame(Cooldown.DEFAULT, fromDisabled);
            assertSame(Cooldown.DEFAULT, fromEmpty);
            assertEquals(Map.of("enable", false), defaultJson);
        }

        @Test
        @DisplayName("should apply default 60s duration and round-trip custom enabled cooldown")
        void shouldApplyDefaultDurationAndRoundTripCustomEnabledCooldown() {
            // given
            Map<String, Object> minimalEnabled = Map.of("enable", true);
            Map<String, Object> customEnabled = Map.of("enable", "true", "duration", "15");

            // when
            Cooldown defaultDuration = Cooldown.fromJson(minimalEnabled);
            Cooldown custom = Cooldown.fromJson(customEnabled);

            // then
            assertEquals(60L, defaultDuration.duration());
            assertEquals(new Cooldown(true, 15L), custom);
            assertEquals(custom, Cooldown.fromJson(custom.toJson()));
        }
    }

    @Nested
    @DisplayName("Ticker")
    class TickerSpec {

        @Test
        @DisplayName("should collapse disabled ticker to DEFAULT and round-trip custom enabled ticker")
        void shouldCollapseDisabledTickerToDefaultAndRoundTripCustomEnabledTicker() {
            // given
            Map<String, Object> disabled = Map.of("enable", "false", "period", 5);
            Map<String, Object> minimalEnabled = Map.of("enable", true);
            Map<String, Object> customEnabled = Map.of("enable", true, "period", 20);

            // when
            Ticker fromDisabled = Ticker.fromJson(disabled);
            Ticker defaultPeriod = Ticker.fromJson(minimalEnabled);
            Ticker custom = Ticker.fromJson(customEnabled);

            // then
            assertSame(Ticker.DEFAULT, fromDisabled);
            assertEquals(Map.of("enable", false), Ticker.DEFAULT.toJson());
            assertEquals(100L, defaultPeriod.period());
            assertEquals(custom, Ticker.fromJson(custom.toJson()));
        }
    }

    @Nested
    @DisplayName("Sound")
    class SoundSpec {

        @Test
        @DisplayName("should collapse disabled sound to DEFAULT and fill missing fields when enabled")
        void shouldCollapseDisabledSoundAndFillMissingFieldsWhenEnabled() {
            // given
            Map<String, Object> disabled = Map.of("enable", false, "volume", 5f);
            Map<String, Object> minimalEnabled = Map.of("enable", true);
            Map<String, Object> customEnabled = Map.of(
                    "enable", true,
                    "volume", "0.5",
                    "pitch", "1.8",
                    "category", "MASTER",
                    "name", "minecraft:entity.experience_orb.pickup"
            );

            // when
            Sound fromDisabled = Sound.fromJson(disabled);
            Sound minimal = Sound.fromJson(minimalEnabled);
            Sound custom = Sound.fromJson(customEnabled);

            // then
            assertSame(Sound.DEFAULT, fromDisabled);
            assertEquals(Map.of("enable", false), Sound.DEFAULT.toJson());
            assertEquals(1f, minimal.volume());
            assertEquals(1f, minimal.pitch());
            assertEquals(Sound.DEFAULT.category(), minimal.category());
            assertEquals(Sound.DEFAULT.name(), minimal.name());
            assertEquals(custom, Sound.fromJson(custom.toJson()));
        }
    }

    @Nested
    @DisplayName("MultilineString")
    class MultilineStringSpec {

        @Test
        @DisplayName("should collapse null and empty inputs to EMPTY")
        void shouldCollapseNullAndEmptyInputsToEmpty() {
            // when & then
            assertSame(MultilineString.EMPTY, MultilineString.of(null));
            assertSame(MultilineString.EMPTY, MultilineString.of(""));
            assertSame(MultilineString.EMPTY, MultilineString.fromJson(null));
            assertSame(MultilineString.EMPTY, MultilineString.fromJson(List.of()));
            assertEquals("", MultilineString.EMPTY.value());
            assertEquals("", MultilineString.EMPTY.toJson());
        }

        @Test
        @DisplayName("should preserve single line, normalize null list elements, and return immutable lines")
        void shouldNormalizeNullListElementsAndReturnImmutableLines() {
            // given
            List<Object> rawList = Arrays.asList("line1", null, 42);

            // when
            MultilineString single = MultilineString.fromJson("single line");
            MultilineString withNullElement = MultilineString.fromJson(rawList);

            // then
            assertEquals("single line", single.value());
            assertEquals("single line", single.toJson());
            assertEquals(List.of("line1", "", "42"), withNullElement.lines());
            assertEquals("line1<reset><br><reset><br>42", withNullElement.value());
            assertEquals("line1\n\n42", withNullElement.join("\n"));
            assertEquals(List.of("line1", "", "42"), withNullElement.toJson());
            assertThrows(UnsupportedOperationException.class, () -> withNullElement.lines().add("mutated"));
        }
    }

    @Nested
    @DisplayName("HeadText")
    class HeadTextSpec {

        @Test
        @DisplayName("should encode shadow and see-through bits in modern flags")
        void shouldEncodeShadowAndSeeThroughBitsInModernFlags() {
            // given
            HeadText.Modern base = Destination.DEFAULT_HEAD_TEXT.modern();
            HeadText.Modern neither = base.withHasShadow(false).withSeeThrough(false);
            HeadText.Modern shadowOnly = base.withHasShadow(true).withSeeThrough(false);
            HeadText.Modern seeThroughOnly = base.withHasShadow(false).withSeeThrough(true);
            HeadText.Modern both = base.withHasShadow(true).withSeeThrough(true);

            // when & then
            assertEquals((byte) 0x00, neither.flags());
            assertEquals((byte) 0x01, shadowOnly.flags());
            assertEquals((byte) 0x02, seeThroughOnly.flags());
            assertEquals((byte) 0x03, both.flags());
            assertEquals((byte) 0x01, both.flags(false));
        }

        @Test
        @DisplayName("should distinguish permanent, auto, and timed lifetimes")
        void shouldDistinguishPermanentAutoAndTimedLifetimes() {
            // given
            HeadText permanent = Destination.DEFAULT_HEAD_TEXT.withLifeTime(HeadText.PERMANENT);
            HeadText auto = Destination.DEFAULT_HEAD_TEXT.withLifeTime(HeadText.AUTO);
            HeadText timed = Destination.DEFAULT_HEAD_TEXT.withLifeTime(100L);

            // when
            long before = System.currentTimeMillis();
            long endTime = timed.calculateEndTime();
            long after = System.currentTimeMillis();

            // then
            assertTrue(permanent.isPermanent());
            assertFalse(permanent.isAuto());
            assertEquals(-1L, permanent.calculateEndTime());
            assertTrue(auto.isAuto());
            assertFalse(auto.isPermanent());
            assertTrue(endTime >= before + 5000L && endTime <= after + 5000L);
        }
    }

    @Nested
    @DisplayName("Moderation")
    class ModerationSpec {

        @Test
        @DisplayName("should evaluate permanent, revoked, expired, original duration, and id equality")
        void shouldEvaluatePermanentRevokedExpiredOriginalDurationAndIdEquality() {
            // given
            long now = System.currentTimeMillis();
            Moderation permanentActive = new Moderation(1, 10, now, Moderation.PERMANENT_TIME, "perm", 2, Moderation.Type.BAN, true, "lobby");
            Moderation permanentRevoked = permanentActive.withValid(false);
            Moderation expired = new Moderation(2, 10, now - 10_000, now - 1_000, "old", 2, Moderation.Type.MUTE, true, "lobby");
            Moderation activeTimed = new Moderation(3, 10, 1_000L, 61_499L, "1m", 2, Moderation.Type.MUTE, true, "lobby");
            Moderation roundsUp = new Moderation(4, 10, 1_000L, 61_500L, "1m1s", 2, Moderation.Type.MUTE, true, "lobby");
            Moderation sameIdDifferentFields = new Moderation(1, 99, 0L, 0L, "other", 5, Moderation.Type.WARN, false, "survival");

            // when & then
            assertTrue(permanentActive.isPermanent());
            assertFalse(permanentActive.isExpired());
            assertTrue(permanentActive.isActive());
            assertEquals(Moderation.PERMANENT_TIME, permanentActive.getRemainingTime());

            assertTrue(permanentRevoked.isPermanent());
            assertFalse(permanentRevoked.isExpired());
            assertFalse(permanentRevoked.isActive());

            assertFalse(expired.isPermanent());
            assertTrue(expired.isExpired());
            assertFalse(expired.isActive());
            assertTrue(expired.getRemainingTime() < 0);

            assertEquals(60_000L, activeTimed.getOriginalTime());
            assertEquals(61_000L, roundsUp.getOriginalTime());
            assertTrue(permanentActive.equals(sameIdDifferentFields));
            assertFalse(permanentActive.equals(expired));
        }
    }
}
