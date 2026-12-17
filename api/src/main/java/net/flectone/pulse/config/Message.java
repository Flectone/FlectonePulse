package net.flectone.pulse.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Builder;
import lombok.With;
import net.flectone.pulse.config.setting.*;
import net.flectone.pulse.constant.AdventureTag;
import net.flectone.pulse.model.event.Event;
import net.flectone.pulse.model.value.*;
import net.flectone.pulse.module.message.format.world.WorldModule;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Configuration for message features in FlectonePulse.
 * Contains settings for chat, formatting, visual elements, and notifications.
 *
 * @author TheFaser
 * @since 1.7.1
 */
@With
@Builder(toBuilder = true)
public record Message(

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message")
        Boolean enable,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/api/addons")
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, Object> addons,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/afk")
        Afk afk,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/anvil")
        Anvil anvil,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/auto")
        Auto auto,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/book")
        Book book,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/bossbar")
        Bossbar bossbar,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/brand")
        Brand brand,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/bubble")
        Bubble bubble,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/chat")
        Chat chat,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/format")
        Format format,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/greeting")
        Greeting greeting,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/join")
        Join join,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/nameplate")
        Nameplate nameplate,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/quit")
        Quit quit,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/rightclick")
        Rightclick rightclick,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/scoreboard")
        Scoreboard scoreboard,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/serverlink")
        Serverlink serverlink,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/sidebar")
        Sidebar sidebar,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/sign")
        Sign sign,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/status")
        Status status,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/tab")
        Tab tab,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/update")
        Update update,

        @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/vanilla")
        Vanilla vanilla

) implements EnableSetting {

    @With
    @Builder(toBuilder = true)
    public record Afk(
            Boolean enable,
            Boolean trackPlaytime,
            Range range,
            Long delay,
            Double radius,
            List<String> ignore,
            Destination destination,
            Ticker ticker,
            Sound sound
    ) implements EnableSetting, SoundConfigSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Anvil(
            Boolean enable,
            Boolean allowObject
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Auto(
            Boolean enable,
            Map<String, Type> types
    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record Type(
                Boolean random,
                Destination destination,
                Ticker ticker,
                Sound sound
        ) implements SoundConfigSetting {
        }
    }

    @With
    @Builder(toBuilder = true)
    public record Book(
            Boolean enable,
            Boolean allowObject
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Bossbar(
            Boolean enable,
            Map<String, Announce> announce
    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record Announce(
                Destination destination,
                Sound sound
        ) implements SoundConfigSetting {
        }
    }

    @With
    @Builder(toBuilder = true)
    public record Brand(
            Boolean enable,
            Boolean random,
            Destination destination,
            Ticker ticker
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Bubble(
            Boolean enable,
            Destination destination,
            String disallowedInput,
            Integer maxLength,
            Double readSpeed,
            Double handicapChars,
            Integer hintBufferLength,
            String wordBreakHint
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Chat(
            Boolean enable,
            Mode mode,
            Event.Priority priority,
            Map<String, Type> types
    ) implements EnableSetting {

        public enum Mode {
            BUKKIT,
            PAPER,
            PACKET
        }

        @With
        @Builder(toBuilder = true)
        public record Type(
                Boolean enable,
                Boolean cancel,
                Range range,
                Integer priority,
                String trigger,
                NullReceiver nullReceiver,
                Destination destination,
                Cooldown cooldown,
                Sound sound
        ) implements CooldownConfigSetting, SoundConfigSetting {

            @With
            @Builder(toBuilder = true)
            public record NullReceiver(
                    Boolean enable,
                    Destination destination
            ) {
            }
        }
    }

    @With
    @Builder(toBuilder = true)
    public record Format(
            Boolean enable,
            Boolean convertLegacyColor,
            List<AdventureTag> adventureTags,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/animation")
            Animation animation,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/condition")
            Condition condition,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/fading")
            Fading fading,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/fcolor")
            FColor fcolor,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/fixation")
            Fixation fixation,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/mention")
            Mention mention,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation")
            Moderation moderation,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/names")
            Names names,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/object")
            Object object,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/padding")
            Padding padding,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/questionanswer")
            @JsonProperty("question_answer")
            QuestionAnswer questionAnswer,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/replacement")
            Replacement replacement,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/translate")
            Translate translate,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/uniform")
            Uniform uniform,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/world")
            World world

    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record Animation(
                Boolean enable,
                Map<String, AnimationConfig> values
        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record AnimationConfig(
                    Boolean raw,
                    Integer interval
            ) implements LocalizationSetting {
            }

        }

        @With
        @Builder(toBuilder = true)
        public record Condition(
                Boolean enable,
                Map<String, Criteria> values
        ) implements EnableSetting {

            @Builder(toBuilder = true)
            public record Criteria(
                    String value,
                    Type type
            ) {

                public enum Type {
                    NUMBER,
                    STRING,
                    PERMISSION
                }

            }

        }

        @With
        @Builder(toBuilder = true)
        public record Fading(
                Boolean enable,
                Boolean hideDifferentWorld,
                Double minDistance,
                Double maxDistance
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record FColor(
                Boolean enable,
                Map<Integer, String> defaultColors
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Fixation(
                Boolean enable,
                Boolean endDot,
                Boolean firstLetterUppercase,
                List<String> nonDotSymbols
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Mention(
                Boolean enable,
                String trigger,
                String namePattern,
                String everyoneTag,
                Destination destination,
                Sound sound
        ) implements EnableSetting, SoundConfigSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Moderation(
                Boolean enable,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation/caps")
                Caps caps,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation/delete")
                Delete delete,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation/newbie")
                Newbie newbie,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation/flood")
                Flood flood,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation/spam")
                Spam spam,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/format/moderation/swear")
                Swear swear

        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record Caps(
                    Boolean enable,
                    Integer violationLimit,
                    Long violationResetTime,
                    Double trigger
            ) implements EnableSetting, ViolationSetting {
            }

            @With
            @Builder(toBuilder = true)
            public record Delete(
                    Boolean enable,
                    Integer historyLength
            ) implements EnableSetting {
            }

            @With
            @Builder(toBuilder = true)
            public record Flood(
                    Boolean enable,
                    Boolean trimToSingle,
                    Integer violationLimit,
                    Long violationResetTime,
                    Integer maxRepeatedSymbols,
                    Integer maxRepeatedWords
            ) implements EnableSetting, ViolationSetting {
            }

            @With
            @Builder(toBuilder = true)
            public record Newbie(
                    Boolean enable,
                    Mode mode,
                    Long timeout
            ) implements EnableSetting {
                public enum Mode {
                    PLAYED_TIME,
                    SINCE_JOIN
                }
            }

            @With
            @Builder(toBuilder = true)
            public record Spam(
                    Boolean enable,
                    Boolean sameMessage,
                    Integer violationLimit,
                    Long violationResetTime,
                    Long interval
            ) implements EnableSetting, ViolationSetting {
            }

            @With
            @Builder(toBuilder = true)
            public record Swear(
                    Boolean enable,
                    Integer violationLimit,
                    Long violationResetTime,
                    List<String> ignore,
                    List<String> trigger
            ) implements EnableSetting, ViolationSetting {
            }
        }

        @With
        @Builder(toBuilder = true)
        public record Names(
                Boolean enable,
                Boolean shouldCheckInvisibility,
                Ticker ticker
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Object(
                Boolean enable,
                PlayerheadTag playerHeadTag,
                SpriteTag spriteTag,
                TextureTag textureTag
        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record PlayerheadTag(
                    Boolean enable,
                    Boolean needExtraSpace,
                    Boolean hideInvisiblePlayerHead
            ) implements EnableSetting {

            }

            @With
            @Builder(toBuilder = true)
            public record SpriteTag(
                    Boolean enable,
                    Boolean needExtraSpace
            ) implements EnableSetting {

            }

            @With
            @Builder(toBuilder = true)
            public record TextureTag(
                    Boolean enable,
                    Boolean needExtraSpace,
                    String mineskinApiKey,
                    Map<String, String> values
            ) implements EnableSetting {
            }

        }

        @With
        @Builder(toBuilder = true)
        public record Padding(
                Boolean enable,
                Integer maxLength,
                Map<String, Value> values
        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record Value(
                    Type type,
                    Integer length
            ){}

            public enum Type {
                LEFT,
                RIGHT,
                CENTER,
                CENTER_LEFT,
                CENTER_RIGHT
            }

        }

        @With
        @Builder(toBuilder = true)
        public record QuestionAnswer(
                Boolean enable,
                Map<String, Question> questions
        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record Question(
                    Range range,
                    Destination destination,
                    Cooldown cooldown,
                    Sound sound,
                    String target
            ) implements CooldownConfigSetting, SoundConfigSetting {
            }

        }

        @With
        @Builder(toBuilder = true)
        public record Replacement(
                Boolean enable,
                Map<String, String> triggers
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Translate(Boolean enable) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Uniform(
                Boolean enable,
                Types types
        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record Types(
                    Boolean actionBar,
                    Boolean advancement,
                    Boolean bossBar,
                    Boolean entityName,
                    Boolean inventoryTitle,
                    Boolean playerChat,
                    Boolean playerlistname,
                    Boolean scoreboard,
                    Boolean systemChat,
                    Boolean tabFooter,
                    Boolean tabHeader,
                    Boolean team,
                    Boolean title
            ) {
            }
        }

        @With
        @Builder(toBuilder = true)
        public record World(
                Boolean enable,
                WorldModule.Mode mode,
                Ticker ticker,
                Map<String, String> values
        ) implements EnableSetting {
        }
    }

    @With
    @Builder(toBuilder = true)
    public record Greeting(
            Boolean enable,
            Destination destination,
            Sound sound
    ) implements EnableSetting, SoundConfigSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Join(
            Boolean enable,
            Boolean first,
            Range range,
            Destination destination,
            Sound sound
    ) implements EnableSetting, SoundConfigSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Nameplate(
            Boolean enable,
            Long refresh,
            Destination destination,
            Ticker ticker
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Serverlink(
            Boolean enable,
            Long refresh,
            Map<String, String> values,
            Ticker ticker
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Quit(
            Boolean enable,
            Range range,
            Destination destination,
            Sound sound
    ) implements EnableSetting, SoundConfigSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Rightclick(
            Boolean enable,
            Boolean shouldCheckSneaking,
            Boolean hideNameWhenInvisible,
            Range range,
            Destination destination,
            Cooldown cooldown,
            Sound sound
    ) implements EnableSetting, CooldownConfigSetting, SoundConfigSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Scoreboard(
            Boolean enable,
            Long refresh,
            Boolean nameVisible,
            double nameDistance,
            Boolean playerCollisions,
            Boolean hideNameWhenSneaking,
            String color,
            Ticker ticker,

            @JsonPropertyDescription(" https://flectone.net/pulse/docs/message/scoreboard/objective")
            Objective objective

    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record Objective(
                Boolean enable,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/scoreboard/objective/belowname")
                Belowname belowname,

                @JsonPropertyDescription("https://flectone.net/pulse/docs/message/scoreboard/objective/tabname")
                Tabname tabname

        ) implements EnableSetting {

            @With
            @Builder(toBuilder = true)
            public record Belowname(
                    Boolean enable,
                    Double distance,
                    Ticker ticker
            ) implements EnableSetting {
            }

            @With
            @Builder(toBuilder = true)
            public record Tabname(
                    Boolean enable,
                    Ticker ticker
            ) implements EnableSetting {
            }
        }

    }

    @With
    @Builder(toBuilder = true)
    public record Sidebar(
            Boolean enable,
            Boolean random,
            Integer width,
            Integer height,
            Integer top,
            Integer right,
            Integer labelTop,
            Integer labelLeft,
            String background,
            Ticker ticker
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Sign(
            Boolean enable,
            Boolean allowObject
    ) implements EnableSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Status(
            Boolean enable,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/status/icon")
            Icon icon,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/status/motd")
            MOTD motd,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/status/players")
            Players players,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/status/version")
            Version version

    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record MOTD(
                Boolean enable,
                Boolean random
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Icon(
                Boolean enable,
                Boolean random,
                List<String> values
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Players(
                Boolean enable,
                Boolean control,
                Integer max,
                String online
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Version(
                Boolean enable,
                Integer protocol
        ) implements EnableSetting {
        }
    }

    @With
    @Builder(toBuilder = true)
    public record Tab(
            Boolean enable,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/tab/header")
            Header header,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/tab/footer")
            Footer footer,

            @JsonPropertyDescription("https://flectone.net/pulse/docs/message/tab/playerlistname")
            Playerlistname playerlistname

    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record Footer(
                Boolean enable,
                Boolean random,
                Destination destination,
                Ticker ticker
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Header(
                Boolean enable,
                Boolean random,
                Destination destination,
                Ticker ticker
        ) implements EnableSetting {
        }

        @With
        @Builder(toBuilder = true)
        public record Playerlistname(
                Boolean enable,
                Long refresh,
                Boolean hideInvisible,
                Boolean hideSpectator,
                Boolean spectatorListOrder,
                Range range,
                Ticker ticker
        ) implements EnableSetting {
        }
    }

    @With
    @Builder(toBuilder = true)
    public record Update(
            Boolean enable,
            Destination destination,
            Sound sound
    ) implements EnableSetting, SoundConfigSetting {
    }

    @With
    @Builder(toBuilder = true)
    public record Vanilla(
            Boolean enable,
            Boolean cancelDefaultDeathScreen,
            List<VanillaMessage> types
    ) implements EnableSetting {

        @With
        @Builder(toBuilder = true)
        public record VanillaMessage(
                String name,
                Boolean multiMessage,
                Range range,
                Destination destination,
                Sound sound,
                List<String> translationKeys
        ) implements SoundConfigSetting {

            @Override
            public String name() {
                return name != null ? name : "";
            }

            @Override
            public Boolean multiMessage() {
                return multiMessage != null;
            }

            @Override
            public Range range() {
                return range != null ? range : Range.get(Range.Type.PLAYER);
            }

            @Override
            public Destination destination() {
                return destination != null ? destination : Destination.EMPTY_CHAT;
            }

            @Override
            public Sound sound() {
                return sound != null ? sound : Sound.DEFAULT;
            }

            @Override
            public List<String> translationKeys() {
                return translationKeys != null ? List.copyOf(translationKeys) : List.of();
            }

            @JsonValue
            public Map<String, Object> toJson() {
                Map<String, Object> result = new LinkedHashMap<>();

                if (name != null && !name.isEmpty()) {
                    result.put("name", name.toUpperCase());
                }

                if (multiMessage != null && multiMessage) {
                    result.put("multi_message", true);
                }

                if (range != null && range.type() != Range.Type.PLAYER) {
                    result.put("range", range);
                }

                if (destination != null && destination.type() != Destination.Type.CHAT) {
                    result.put("destination", destination);
                }

                if (sound != null && sound.enable()) {
                    result.put("sound", sound);
                }

                if (translationKeys != null && !translationKeys.isEmpty()) {
                    result.put("translation_keys", translationKeys);
                }

                return result;
            }
        }
    }
}