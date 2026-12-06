package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(targets = "com.simibubi.create.content.processing.basin.BasinOperatingBlockEntity", remap = false)
abstract class BasinOperatorGuard {
    @Inject(method = "applyBasinRecipe", at = @At("HEAD"), cancellable = true)
    private void hnc$checkZone(CallbackInfo ci) {
        BlockEntity machine = (BlockEntity)(Object)this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) ci.cancel();
    }
}
