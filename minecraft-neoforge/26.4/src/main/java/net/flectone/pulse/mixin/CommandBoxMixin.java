package net.flectone.pulse.mixin;

import com.mojang.brigadier.tree.CommandNode;
import net.flectone.pulse.platform.registry.CommandRequirement;
import net.minecraft.commands.CommandBox;
import net.minecraft.server.permissions.PermissionSetSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(CommandBox.class)
public class CommandBoxMixin {

    @Inject(method = "convertNodePermissionCheck", at = @At("HEAD"), cancellable = true)
    private static <T extends PermissionSetSupplier> void flectonepulse$convertCommandRequirement(Predicate<? extends PermissionSetSupplier> predicate, CallbackInfoReturnable<Predicate<T>> cir) {
        if (predicate instanceof CommandRequirement<?> requirement) {
            cir.setReturnValue(requirement.cast());
        }
    }

    @Inject(method = "canNodeRun", at = @At("HEAD"), cancellable = true)
    private static void flectonepulse$checkCommandRequirement(CommandNode<? extends PermissionSetSupplier> node, PermissionSetSupplier context, CallbackInfoReturnable<Boolean> cir) {
        if (node.getRequirement() instanceof CommandRequirement<?> requirement) {
            cir.setReturnValue(requirement.cast().test(context));
        }
    }

}
