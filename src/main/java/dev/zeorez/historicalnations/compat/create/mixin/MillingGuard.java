package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.millstone.MillingRecipe;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(targets = "com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity", remap = false)
abstract class MillingGuard {
    @Shadow public ItemStackHandler inputInv;
    @Shadow public ItemStackHandler outputInv;
    @Shadow private MillingRecipe lastRecipe;

    @Unique private ItemStack hnc$millInput = ItemStack.EMPTY;
    @Unique private int[] hnc$beforeCounts;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$checkZone(CallbackInfo ci) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            ci.cancel();
        }
    }

    @Inject(method = "process", at = @At("HEAD"))
    private void hnc$beforeMill(CallbackInfo ci) {
        hnc$millInput = inputInv != null ? inputInv.getStackInSlot(0).copy() : ItemStack.EMPTY;
        if (outputInv != null) {
            hnc$beforeCounts = new int[outputInv.getSlots()];
            for (int i = 0; i < outputInv.getSlots(); i++) {
                hnc$beforeCounts[i] = outputInv.getStackInSlot(i).getCount();
            }
        } else {
            hnc$beforeCounts = null;
        }
    }

    @Inject(method = "process", at = @At("RETURN"))
    private void hnc$afterMill(CallbackInfo ci) {
        ItemStack input = hnc$millInput;
        int[] before = hnc$beforeCounts;
        hnc$millInput = ItemStack.EMPTY;
        hnc$beforeCounts = null;
        if (before == null || outputInv == null || lastRecipe == null || input.isEmpty()) return;

        ItemStack remainder = input.getCraftingRemainingItem();
        boolean skippedRemainder = false;
        List<ItemStack> produced = new ArrayList<>();
        for (int i = 0; i < Math.min(before.length, outputInv.getSlots()); i++) {
            ItemStack st = outputInv.getStackInSlot(i);
            int delta = st.getCount() - before[i];
            if (delta <= 0 || st.isEmpty()) continue;
            if (!skippedRemainder && !remainder.isEmpty() && ItemStack.isSameItemSameTags(st, remainder)) {
                skippedRemainder = true;
                delta -= remainder.getCount();
                if (delta <= 0) continue;
            }
            produced.add(st.copyWithCount(delta));
        }
        if (!produced.isEmpty()) {
            FactoryProduction.record((MillstoneBlockEntity) (Object) this,
                    lastRecipe.getId(), produced, input, "create:millstone");
        }
    }
}
