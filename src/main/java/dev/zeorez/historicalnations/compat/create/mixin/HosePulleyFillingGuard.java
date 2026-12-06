package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.simibubi.create.content.fluids.transfer.FluidFillingBehaviour", remap = false)
abstract class HosePulleyFillingGuard {
    @Inject(method = "tryDeposit", at = @At("HEAD"), cancellable = true)
    private void hnc$guardFillRoot(Fluid fluid, BlockPos root, boolean simulate, CallbackInfoReturnable<Boolean> cir) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            return;
        }
        BlockEntity be = ((BlockEntityBehaviour) (Object) this).blockEntity;
        if (be.getLevel() instanceof ServerLevel level) {
            if (!CreateProtectionLogic.canStationaryMachineAct(level, be.getBlockPos(), be,
                    root, "BUILD", level.getBlockState(root), true)) {
                cir.setReturnValue(false);
            }
        }
    }

    @Inject(method = "canBeReplacedByFluid", at = @At("HEAD"), cancellable = true)
    private void hnc$guardFloodFillCell(BlockGetter world, BlockPos pos, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            return;
        }
        BlockEntity be = ((BlockEntityBehaviour) (Object) this).blockEntity;
        if (be.getLevel() instanceof ServerLevel level) {
            if (!CreateProtectionLogic.canStationaryMachineAct(level, be.getBlockPos(), be,
                    pos, "BUILD", state, false)) {
                cir.setReturnValue(false);
            }
        }
    }
}
