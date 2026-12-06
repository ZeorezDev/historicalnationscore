package dev.zeorez.historicalnations.compat.create.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.zeorez.historicalnations.compat.create.CreateMachineOwnership;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.IndustryBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.UUID;

@Mixin(targets = "com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint", remap = false)
abstract class ArmPointGuard {
    @Shadow protected Level level;
    @Shadow protected BlockPos pos;

    @WrapMethod(method = "insert")
    private ItemStack hnc$guardInsert(ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        BlockEntity arm = CreateProtectionLogic.currentMechanicalArm();
        if (arm != null && level instanceof ServerLevel sl) {
            if (!CreateProtectionLogic.canTransferItems(sl, arm.getBlockPos(), arm, pos, false)) {
                return stack;
            }
            UUID actor = CreateMachineOwnership.resolveOwner(sl, arm.getBlockPos(), arm);
            return IndustryBridge.withAutomationActor(actor, () -> original.call(stack, simulate));
        }
        return original.call(stack, simulate);
    }

    @WrapMethod(method = "extract(IIZ)Lnet/minecraft/world/item/ItemStack;")
    private ItemStack hnc$guardExtract(int slot, int amount, boolean simulate, Operation<ItemStack> original) {
        BlockEntity arm = CreateProtectionLogic.currentMechanicalArm();
        if (arm != null && level instanceof ServerLevel sl) {
            if (!CreateProtectionLogic.canTransferItems(sl, arm.getBlockPos(), arm, pos, true)) {
                return ItemStack.EMPTY;
            }
            UUID actor = CreateMachineOwnership.resolveOwner(sl, arm.getBlockPos(), arm);
            return IndustryBridge.withAutomationActor(actor, () -> original.call(slot, amount, simulate));
        }
        return original.call(slot, amount, simulate);
    }
}
