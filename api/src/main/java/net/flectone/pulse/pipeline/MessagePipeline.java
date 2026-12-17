package net.flectone.pulse.pipeline;

import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.TagPattern;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.intellij.lang.annotations.Subst;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * Turns a raw message into what the client finally sees. It resolves the MiniMessage tags,
 * runs the formatting modules and serializes the result to whatever form the destination needs.
 * @author TheFaser
 */
public interface MessagePipeline {

    /**
     * Renders the message back to MiniMessage text.
     *
     * @param messageContext the message
     * @return the rendered text
     */
    @NonNull String buildStandard(MessageContext messageContext);

    /**
     * Renders the message with all formatting stripped.
     *
     * @param messageContext the message
     * @return the plain text
     */
    @NonNull String buildPlain(MessageContext messageContext);

    /**
     * Renders the message using legacy section-sign color codes.
     *
     * @param messageContext the message
     * @return the legacy text
     */
    @NonNull String buildLegacy(MessageContext messageContext);

    /**
     * Renders a loose string for one reader using legacy color codes.
     *
     * @param fPlayer the reader
     * @param message the raw text
     * @return the legacy text, or empty if it could not be rendered
     */
    Optional<String> buildLegacy(@NonNull FPlayer fPlayer, @NonNull String message);

    /**
     * Renders the message as the JSON form the protocol uses.
     *
     * @param messageContext the message
     * @return the JSON text
     */
    @NonNull String buildJson(MessageContext messageContext);

    /**
     * Renders the message as a component, which is what the other build methods serialize.
     *
     * @param messageContext the message
     * @return the rendered component
     */
    default @NonNull Component build(MessageContext messageContext) {
        return build(null, messageContext);
    }

    /**
     * Renders the message as a component, which is what the other build methods serialize.
     *
     * @param eventMetadata the metadata of the message, or null
     * @param messageContext the message
     * @return the rendered component
     */
    @NonNull Component build(@Nullable EventMetadata eventMetadata, @NonNull MessageContext messageContext);

    /**
     * Runs the formatting modules over a message and hands back the text they produced, stopping
     * before it is turned into a component.
     *
     * @param messageContext the message and its context
     * @return the message text after the modules have rewritten it
     */
    @NonNull String parse(MessageContext messageContext);

    /**
     * Converts legacy and hex color codes in the given text into MiniMessage markup.
     *
     * @param message the raw text
     * @return the converted text
     */
    @NonNull String convertLegacy(@Nullable String message);

    /**
     * A resolver inserting an already rendered component.
     *
     * @param message the component
     * @return the resolver
     */
    TagResolver messageTag(Component message);

    /**
     * A resolver rendering a nested message with its own sender and reader.
     *
     * @param sender who wrote it
     * @param receiver who reads it
     * @param message the raw text
     * @return the resolver
     */
    TagResolver messageTag(FEntity sender, FPlayer receiver, String message);

    /**
     * Renders a nested message with its own sender and reader.
     *
     * @param sender who wrote it
     * @param receiver who reads it
     * @param message the raw text
     * @return the rendered component
     */
    Component messageComponent(FEntity sender, FPlayer receiver, String message);

    /**
     * A resolver rendering another entity's name under a chosen tag and format.
     *
     * @param tag the tag name
     * @param formatTarget the format to render the name with
     * @param receiver who reads it
     * @param target the entity to name, may be null
     * @return the resolver
     */
    TagResolver targetTag(@TagPattern String tag, String formatTarget, FPlayer receiver, @Nullable FEntity target);

    /**
     * A resolver rendering another entity's name under a chosen tag.
     *
     * @param tag the tag name
     * @param receiver who reads it
     * @param target the entity to name, may be null
     * @return the resolver
     */
    TagResolver targetTag(@TagPattern String tag, FPlayer receiver, @Nullable FEntity target);

    /**
     * A resolver rendering another entity's name under the default target tag.
     *
     * @param receiver who reads it
     * @param target the entity to name, may be null
     * @return the resolver
     */
    TagResolver targetTag(FPlayer receiver, @Nullable FEntity target);

    /**
     * A resolver whose value is computed when the tag is met.
     *
     * @param name the tag name
     * @param handler produces the tag from its arguments
     * @return the resolver
     */
    @NonNull TagResolver resolver(@TagPattern @NonNull String name, @NonNull BiFunction<ArgumentQueue, Context, Tag> handler);

    /**
     * A resolver with a fixed tag.
     *
     * @param name the tag name
     * @param tag the tag
     * @return the resolver
     */
    @NonNull TagResolver resolver(@TagPattern @NonNull String name, @NonNull Tag tag);

    /**
     * A resolver that inserts a component.
     *
     * @param name the tag name
     * @param component the component to insert
     * @return the resolver
     */
    @NonNull TagResolver resolver(@TagPattern @NonNull String name, @NonNull Component component);

    /**
     * A resolver serving several tag names with one fixed tag.
     *
     * @param names the tag names
     * @param tag the tag
     * @return the resolver
     */
    @NonNull TagResolver resolver(@NonNull Set<String> names, @NonNull Tag tag);

    /**
     * A resolver serving several tag names with one component.
     *
     * @param names the tag names
     * @param component the component to insert
     * @return the resolver
     */
    @NonNull TagResolver resolver(@NonNull Set<String> names, @NonNull Component component);

    // wait for https://github.com/PaperMC/adventure/issues/1424
    /**
     * A resolver serving several tag names with a computed value.
     *
     * @param names the tag names
     * @param handler produces the tag from its arguments
     * @return the resolver
     */
    @NonNull TagResolver resolver(@NonNull Set<String> names, @NonNull BiFunction<ArgumentQueue, Context, Tag> handler);

    /**
     * Every tag the formatting modules can insert. The lowercase name is the tag written in a message.
     */
    enum ReplacementTag {
        AFK,
        ANIMATION,
        CONDITION,
        MUTE,
        STREAM,
        SERVER,
        SUFFIX,
        PREFIX,
        DELETE,
        DISPLAY_NAME,
        PLAYER,
        NICKNAME,
        CONSTANT,
        REPLACEMENT,
        MENTION,
        TOPONLINE,
        ONLINE,
        PADDING,
        SWEAR,
        QUESTION,
        TRANSLATION,
        WORLD,
        PLAYER_HEAD,
        PLAYER_HEAD_OR,
        SPRITE,
        SPRITE_OR,
        TEXTURE,
        TEXTURE_OR,
        FADING,
        FCOLOR;

        private static final Tag EMPTY_TAG = Tag.selfClosingInserting(Component.empty());

        private static final Set<String> TAG_NAMES = Arrays.stream(values())
                .map(ReplacementTag::getTagName)
                .collect(Collectors.toUnmodifiableSet());

        @Subst("")
        private final String tagName = name().toLowerCase(Locale.ROOT);

        /**
         * A resolver that erases a tag, used when the module behind it is switched off.
         *
         * @param tag the tag name
         * @return the resolver
         */
        public static TagResolver emptyResolver(@TagPattern String tag) {
            return TagResolver.resolver(tag, (_, _) -> EMPTY_TAG);
        }

        /**
         * A resolver that erases every replacement tag the given resolver does not serve itself
         *
         * @param tagResolver the resolvers already in scope
         * @return the resolver
         */
        public static @NonNull TagResolver emptyResolver(@NonNull TagResolver tagResolver) {
            return new TagResolver() {

                @Override
                public @Nullable Tag resolve(@NonNull String name, @NonNull ArgumentQueue arguments, @NonNull Context ctx) {
                    if (!TAG_NAMES.contains(name) || tagResolver.has(name)) return null;

                    return EMPTY_TAG;
                }

                @Override
                public boolean has(@NonNull String name) {
                    return TAG_NAMES.contains(name);
                }

            };
        }

        /**
         * A tag that renders to nothing.
         *
         * @return the empty tag
         */
        public static Tag emptyTag() {
            return EMPTY_TAG;
        }

        /**
         * Checks whether the given lowercase tag name belongs to a known replacement tag.
         *
         * @param name the lowercase tag name
         * @return {@code true} if the name matches one of the replacement tags
         */
        public static boolean contains(@NonNull String name) {
            return TAG_NAMES.contains(name);
        }

        /**
         * The tag as written in a message.
         *
         * @return the lowercase tag name
         */
        @Subst("")
        public String getTagName() {
            return tagName;
        }

    }
}