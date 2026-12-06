package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity;
import com.simibubi.create.content.processing.recipe.ProcessingInventory;
import com.simibubi.create.content.processing.recipe.ProcessingRecipe;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.wrapper.RecipeWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Mixin(targets = "com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity", remap = false)
abstract class CrushingGuard {
    @Shadow public ProcessingInventory inventory;
    @Shadow public abstract Optional<ProcessingRecipe<RecipeWrapper>> findRecipe();

    @Unique private ItemStack hnc$crushingInput = ItemStack.EMPTY;
    @Unique private ResourceLocation hnc$crushingRecipeId;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$checkZone(CallbackInfo ci) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            ci.cancel();
        }
    }

    @Inject(method = "applyRecipe", at = @At("HEAD"))
    private void hnc$beforeCrush(CallbackInfo ci) {
        hnc$crushingInput = ItemStack.EMPTY;
        hnc$crushingRecipeId = null;
        if (inventory == null) return;
        ItemStack in = inventory.getStackInSlot(0);
        if (in.isEmpty()) return;
        findRecipe().ifPresent(r -> {
            hnc$crushingInput = in.copy();
            hnc$crushingRecipeId = r.getId();
        });
    }

    @Inject(method = "applyRecipe", at = @At("RETURN"))
    private void hnc$afterCrush(CallbackInfo ci) {
        ResourceLocation recipeId = hnc$crushingRecipeId;
        ItemStack input = hnc$crushingInput;
        hnc$crushingInput = ItemStack.EMPTY;
        hnc$crushingRecipeId = null;
        if (recipeId == null || inventory == null) return;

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
            FactoryProduction.record((CrushingWheelControllerBlockEntity) (Object) this,
                    recipeId, outputs, input, "create:crushing_wheel");
        }
    }
}
