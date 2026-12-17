package net.flectone.pulse.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class NeoForgeMixinPlugin implements IMixinConfigPlugin {

    private static final String COMMAND_BOX_MIXIN = "net.flectone.pulse.mixin.CommandBoxMixin";
    private static final String COMMAND_BOX_RESOURCE = "net/minecraft/commands/CommandBox.class";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (COMMAND_BOX_MIXIN.equals(mixinClassName)) {
            try (InputStream stream = MixinService.getService().getResourceAsStream(COMMAND_BOX_RESOURCE)) {
                return stream != null;
            } catch (IOException ignored) {
                return false;
            }
        }

        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

}
