package net.flectone.pulse.platform.adapter;

import com.google.inject.Singleton;
import com.mojang.brigadier.tree.CommandNode;
import net.flectone.pulse.platform.registry.NeoForgeBrigadierNodeConverter;
import net.minecraft.commands.CommandSourceStack;

@Singleton
public class NeoForgeVersionAdapterV_26_4 extends NeoForgeVersionAdapterV_1_21_11 {

    @Override
    public CommandNode<CommandSourceStack> convertCommandNode(CommandNode<CommandSourceStack> node) {
        return NeoForgeBrigadierNodeConverter.convert(node);
    }

}
