package dev.zeorez.historicalnations.compat.create;

import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Conditional Mixin plugin for Historical Nations Core's optional Create 6.0.8 integration.
 * When Create is not present in the mod list, zero Create mixins are loaded and zero Create
 * classes are referenced during startup.
 */
public final class CreateMixinPlugin implements IMixinConfigPlugin {
    private boolean createPresent;

    @Override
    public void onLoad(String mixinPackage) {
        LoadingModList modList = FMLLoader.getLoadingModList();
        this.createPresent = modList != null && modList.getModFileById("create") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return createPresent;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
