package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.foundation.blockEntity.behaviour.inventory.TankManipulationBehaviour;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.TankManipulationBehaviour", remap = false)
abstract class TankManipulationGuard {
    @Inject(method = "extractAny", at = @At("HEAD"), cancellable = true)
    private void hnc$guardExtractFluid(CallbackInfoReturnable<FluidStack> cir) {
        TankManipulationBehaviour self = (TankManipulationBehaviour) (Object) this;
        BlockEntity be = self.blockEntity;
        if (be.getLevel() instanceof ServerLevel level) {
            BlockPos target = self.getTarget().getOpposite().getPos();
            if (!CreateProtectionLogic.canTransferFluids(level, be.getBlockPos(), be, target)) {
                cir.setReturnValue(FluidStack.EMPTY);
            }
        }
    }
}
