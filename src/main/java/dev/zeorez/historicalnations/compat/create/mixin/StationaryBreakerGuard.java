package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import org.spongepowered.asm.mixin.Shadow;
@Mixin(targets = "com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity", remap = false)
abstract class StationaryBreakerGuard {
    @Shadow protected abstract BlockPos getBreakingPos();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$checkBreak(CallbackInfo ci) {
        BlockEntity machine = (BlockEntity)(Object)this;
        if (!(machine.getLevel() instanceof ServerLevel level)) return;
        BlockPos target = getBreakingPos();
        if (!CreateProtectionLogic.canStationaryMachineAct(level, machine.getBlockPos(), machine, target,
                "DESTROY", level.getBlockState(target), true)) ci.cancel();
    }
}
