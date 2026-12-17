package net.flectone.pulse.platform.registry;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSetSupplier;

import java.util.function.Predicate;

public record CommandRequirement<T extends PermissionSetSupplier>(
        Predicate<CommandSourceStack> predicate
) implements Predicate<T> {

    @Override
    public boolean test(T context) {
        return switch (context) {
            case CommandSourceStack source -> predicate.test(source);
            case SuggestionContext suggestionContext -> !(suggestionContext.entity() instanceof ServerPlayer player) || predicate.test(player.createCommandSourceStack());
            default -> true;
        };
    }

    @SuppressWarnings("unchecked")
    public <S extends PermissionSetSupplier> CommandRequirement<S> cast() {
        return (CommandRequirement<S>) this;
    }

}
