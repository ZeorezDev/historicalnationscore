package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.simibubi.create.content.fluids.OpenEndedPipe", remap = false)
abstract class OpenEndedPipeGuard {
    @Shadow private Level world;
    @Shadow private BlockPos pos;
    @Shadow private BlockPos outputPos;

    @Inject(method = "removeFluidFromSpace", at = @At("HEAD"), cancellable = true)
    private void hnc$guardDrainWorld(boolean simulate, CallbackInfoReturnable<FluidStack> cir) {
        if (world instanceof ServerLevel level && TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                && TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            if (!CreateProtectionLogic.canStationaryMachineAct(level, pos, level.getBlockEntity(pos),
                    outputPos, "DESTROY", level.getBlockState(outputPos), false)) {
                cir.setReturnValue(FluidStack.EMPTY);
            }
        }
    }

    @Inject(method = "provideFluidToSpace", at = @At("HEAD"), cancellable = true)
    private void hnc$guardPlaceWorld(FluidStack fluid, boolean simulate, CallbackInfoReturnable<Boolean> cir) {
        if (world instanceof ServerLevel level && TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                && TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            if (!CreateProtectionLogic.canStationaryMachineAct(level, pos, level.getBlockEntity(pos),
                    outputPos, "BUILD", level.getBlockState(outputPos), false)) {
                cir.setReturnValue(false);
            }
        }
    }
}
