package net.flectone.pulse.platform.registry;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Predicate;

public final class FabricBrigadierNodeConverter {

    private FabricBrigadierNodeConverter() {
    }

    public static CommandNode<CommandSourceStack> convert(CommandNode<CommandSourceStack> node) {
        ArgumentBuilder<CommandSourceStack, ?> builder = switch (node) {
            case LiteralCommandNode<CommandSourceStack> literal -> LiteralArgumentBuilder.literal(literal.getLiteral());
            case ArgumentCommandNode<CommandSourceStack, ?> argument -> convertArgument(argument);
            default -> throw new IllegalArgumentException("Unsupported command node: " + node);
        };

        builder.requires(convertRequirement(node.getRequirement()));
        builder.executes(node.getCommand());

        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            builder.then(convert(child));
        }

        return builder.build();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RequiredArgumentBuilder<CommandSourceStack, ?> convertArgument(ArgumentCommandNode<CommandSourceStack, ?> node) {
        RequiredArgumentBuilder<CommandSourceStack, ?> builder = RequiredArgumentBuilder.argument(node.getName(), convertType(node.getType()));

        SuggestionProvider<CommandSourceStack> suggestions = node.getCustomSuggestions();
        if (suggestions != null) {
            ServerOnlyCustomSuggestion suggestion = (server, context, suggestionsBuilder) -> {
                CommandSourceStack source = context.getSource().entity() instanceof ServerPlayer player ? player.createCommandSourceStack() : server.createCommandSourceStack();
                CommandContext<CommandSourceStack> sourceContext = ((CommandContext) context).copyFor(source);
                return suggestions.getSuggestions(sourceContext, suggestionsBuilder);
            };
            builder.suggests(suggestion.toBrigadier());
        }

        return builder;
    }

    private static ArgumentType<?> convertType(ArgumentType<?> type) {
        return switch (type) {
            case SerializableArgument.BrigadierWrapper<?> wrapper -> wrapper;
            case StringArgumentType string -> switch (string.getType()) {
                case SINGLE_WORD -> StringArgument.word();
                case QUOTABLE_PHRASE -> StringArgument.string();
                case GREEDY_PHRASE -> StringArgument.greedyString();
            };
            case BoolArgumentType _ -> BooleanArgument.bool();
            case IntegerArgumentType integer -> IntegerArgument.integer(integer.getMinimum(), integer.getMaximum());
            case LongArgumentType longType -> LongArgument.longArg(longType.getMinimum(), longType.getMaximum());
            case FloatArgumentType floatType -> FloatArgument.floatArg(floatType.getMinimum(), floatType.getMaximum());
            case DoubleArgumentType doubleType -> DoubleArgument.doubleArg(doubleType.getMinimum(), doubleType.getMaximum());
            default -> throw new IllegalArgumentException("Unsupported argument type: " + type);
        };
    }

    @SuppressWarnings("unchecked")
    private static Predicate<CommandSourceStack> convertRequirement(Predicate<CommandSourceStack> requirement) {
        Predicate<PermissionContext> predicate = context -> {
            if (context.get(PermissionContext.ENTITY) instanceof ServerPlayer player) {
                return requirement.test(player.createCommandSourceStack());
            }

            Object source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
            return !(source instanceof CommandSourceStack stack) || requirement.test(stack);
        };

        return (Predicate<CommandSourceStack>) (Predicate<?>) PermissionPredicates.custom(predicate, true);
    }

}
