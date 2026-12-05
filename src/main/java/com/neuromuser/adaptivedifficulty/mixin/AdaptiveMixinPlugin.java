package com.neuromuser.adaptivedifficulty.mixin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Skips the TierZ mixins when TierZ is absent so the integration remains a true
 * soft dependency. The TierZ mixins live under the {@code mixin.tiered}
 * package and are the only classes in this mod that reference TierZ directly.
 */
public final class AdaptiveMixinPlugin implements IMixinConfigPlugin {

    private static final String TIERED_MIXIN_PREFIX =
            "com.neuromuser.adaptivedifficulty.mixin.tiered.";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith(TIERED_MIXIN_PREFIX)) {
            return FabricLoader.getInstance().isModLoaded("tiered");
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
    public void preApply(String targetClassName, ClassNode targetClass,
                         String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass,
                          String mixinClassName, IMixinInfo mixinInfo) {
    }
}
