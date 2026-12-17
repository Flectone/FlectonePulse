package net.flectone.pulse.pipeline;

import net.flectone.minimessage.tag.LazyTagResolver;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Mutable base context swapped into the innermost {@link MessageContext#base()} during formatting,
 * keeping outer context subtypes (such as {@code StringMessageContext} or {@code VanishMessageContext})
 * intact while collecting tag resolvers without intermediate copies.
 */
final class FormattingContext implements MessageContext {

    private final List<TagResolver> resolvers = new ArrayList<>(24);

    private MessageContext base;
    private @Nullable TagResolver resolved;

    FormattingContext(@NonNull MessageContext base) {
        this.base = base;
    }

    static MessageContext wrap(@NonNull MessageContext context) {
        FormattingContext formattingBase = new FormattingContext(rootBase(context));
        return replaceBase(context, formattingBase);
    }

    static MessageContext unwrap(@NonNull MessageContext context) {
        if (rootBase(context) instanceof FormattingContext formattingBase) {
            return replaceBase(context, formattingBase.snapshot());
        }

        return context;
    }

    private static MessageContext rootBase(@NonNull MessageContext context) {
        MessageContext current = context;
        while (!(current instanceof FormattingContext) && current.base() != current) {
            current = current.base();
        }

        return current;
    }

    private static MessageContext replaceBase(@NonNull MessageContext context, @NonNull MessageContext newBase) {
        if (context instanceof FormattingContext || context.base() == context) return newBase;

        return context.withBase(replaceBase(context.base(), newBase));
    }

    MessageContext snapshot() {
        if (resolvers.isEmpty()) return base;

        return base.withTagResolver(tagResolver());
    }

    @Override
    public @NonNull MessageContext base() {
        return base;
    }

    @Override
    public MessageContext withBase(@NonNull MessageContext base) {
        this.base = base;
        this.resolved = null;
        return this;
    }

    @Override
    public MessageContext withTagResolver(@NonNull TagResolver tagResolver) {
        this.resolvers.clear();
        this.base = base.withTagResolver(tagResolver);
        this.resolved = null;
        return this;
    }

    @Override
    public MessageContext addTagResolver(@Nullable TagResolver tagResolver) {
        if (tagResolver == null || tagResolver == TagResolver.empty()) return this;

        this.resolvers.add(tagResolver);
        this.resolved = null;
        return this;
    }

    @Override
    public MessageContext addTagResolvers(TagResolver @NonNull ... tagResolvers) {
        if (tagResolvers == null || tagResolvers.length == 0) return this;

        boolean added = false;
        for (TagResolver tagResolver : tagResolvers) {
            if (tagResolver != null && tagResolver != TagResolver.empty()) {
                this.resolvers.add(tagResolver);
                added = true;
            }
        }

        if (added) {
            this.resolved = null;
        }

        return this;
    }

    @Override
    public @NonNull TagResolver tagResolver() {
        TagResolver tagResolver = this.resolved;
        if (tagResolver != null) return tagResolver;

        TagResolver baseResolver = base.tagResolver();
        if (resolvers.isEmpty()) {
            tagResolver = baseResolver;
        } else if (baseResolver == TagResolver.empty()) {
            tagResolver = resolvers.size() == 1
                    ? resolvers.getFirst()
                    : LazyTagResolver.of(resolvers.toArray(new TagResolver[0]));
        } else {
            TagResolver[] all = new TagResolver[resolvers.size() + 1];
            all[0] = baseResolver;
            for (int index = 0; index < resolvers.size(); index++) {
                all[index + 1] = resolvers.get(index);
            }

            tagResolver = LazyTagResolver.of(all);
        }

        this.resolved = tagResolver;
        return tagResolver;
    }

}
