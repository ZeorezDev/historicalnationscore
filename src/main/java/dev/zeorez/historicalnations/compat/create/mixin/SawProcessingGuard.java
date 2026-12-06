package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.processing.recipe.ProcessingInventory;
import dev.zeorez.historicalnations.compat.create.CreateMachineOwnership;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(targets = "com.simibubi.create.content.kinetics.saw.SawBlockEntity", remap = false)
abstract class SawProcessingGuard {
    @Shadow public ProcessingInventory inventory;
    @Shadow private int recipeIndex;
    @Shadow protected abstract List<? extends Recipe<?>> getRecipes();

    @Unique private ItemStack hnc$sawInput = ItemStack.EMPTY;
    @Unique private ResourceLocation hnc$sawRecipeId;
    @Unique private boolean hnc$skipSawPackage;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$checkZone(CallbackInfo ci) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            ci.cancel();
        }
    }

    @Inject(method = "applyRecipe", at = @At("HEAD"))
    private void hnc$beforeSaw(CallbackInfo ci) {
        hnc$sawInput = ItemStack.EMPTY;
        hnc$sawRecipeId = null;
        hnc$skipSawPackage = false;
        if (inventory == null) return;
        ItemStack in = inventory.getStackInSlot(0);
        if (in.isEmpty()) return;
        if (PackageItem.isPackage(in)) {
            // Unwrapping cardboard packages is NEVER counted as industrial production
            hnc$skipSawPackage = true;
            return;
        }
        List<? extends Recipe<?>> recipes = getRecipes();
        if (recipes != null && !recipes.isEmpty()) {
            int idx = recipeIndex >= 0 && recipeIndex < recipes.size() ? recipeIndex : 0;
            hnc$sawInput = in.copy();
            hnc$sawRecipeId = recipes.get(idx).getId();
        }
    }

    @Inject(method = "applyRecipe", at = @At("RETURN"))
    private void hnc$afterSaw(CallbackInfo ci) {
        boolean skip = hnc$skipSawPackage;
        ResourceLocation recipeId = hnc$sawRecipeId;
        ItemStack input = hnc$sawInput;
        hnc$skipSawPackage = false;
        hnc$sawRecipeId = null;
        hnc$sawInput = ItemStack.EMPTY;
        if (skip || recipeId == null || inventory == null) return;

        ItemStack remainder = input.hasCraftingRemainingItem() ? input.getCraftingRemainingItem() : ItemStack.EMPTY;
        List<ItemStack> outputs = new ArrayList<>();
        boolean skippedRemainder = false;
        for (int slot = 1; slot < inventory.getSlots(); slot++) {
            ItemStack st = inventory.getStackInSlot(slot);
            if (st.isEmpty()) continue;
            if (!skippedRemainder && !remainder.isEmpty() && ItemStack.isSameItemSameTags(st, remainder)) {
                skippedRemainder = true;
                int net = st.getCount() - remainder.getCount();
                if (net > 0) outputs.add(st.copyWithCount(net));
                continue;
            }
            outputs.add(st.copy());
        }
        if (!outputs.isEmpty()) {
            FactoryProduction.record((SawBlockEntity) (Object) this,
                    recipeId, outputs, input, "create:mechanical_saw");
        }
    }

    @Inject(method = "onBlockBroken", at = @At("HEAD"))
    private void hnc$beforeTreeCut(BlockState stateToBreak, CallbackInfo ci) {
        BlockEntity be = (BlockEntity) (Object) this;
        if (be.getLevel() instanceof ServerLevel level) {
            CreateProtectionLogic.pushTreeCutContext(level, be.getBlockPos(),
                    CreateMachineOwnership.resolveOwner(level, be.getBlockPos(), be));
        }
    }

    @Inject(method = "onBlockBroken", at = @At("RETURN"))
    private void hnc$afterTreeCut(BlockState stateToBreak, CallbackInfo ci) {
        CreateProtectionLogic.popTreeCutContext();
    }
}
