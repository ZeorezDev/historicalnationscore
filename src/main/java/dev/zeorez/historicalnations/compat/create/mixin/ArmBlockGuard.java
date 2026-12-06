package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity", remap = false)
abstract class ArmBlockGuard {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$beforeArmTick(CallbackInfo ci) {
        BlockEntity arm = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(arm.getLevel(), arm.getBlockPos(), arm, false)) {
            ci.cancel();
            return;
        }
        CreateProtectionLogic.pushMechanicalArm(arm);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void hnc$afterArmTick(CallbackInfo ci) {
        CreateProtectionLogic.popMechanicalArm();
    }
}
