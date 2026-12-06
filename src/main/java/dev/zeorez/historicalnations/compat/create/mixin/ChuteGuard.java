package dev.zeorez.historicalnations.compat.create.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.zeorez.historicalnations.compat.create.CreateMachineOwnership;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.IndustryBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.simibubi.create.content.logistics.chute.ChuteBlockEntity", remap = false)
abstract class ChuteGuard {
    @WrapMethod(method = "grabCapability")
    private LazyOptional<IItemHandler> hnc$grabCap(Direction side, Operation<LazyOptional<IItemHandler>> original) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            return IndustryBridge.withAutomationActor(
                    CreateMachineOwnership.resolveOwner(level, self.getBlockPos(), self),
                    () -> original.call(side)
            );
        }
        return original.call(side);
    }

    @Inject(method = "handleInputFromAbove", at = @At("HEAD"), cancellable = true)
    private void hnc$pullAbove(CallbackInfo ci) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            BlockPos src = self.getBlockPos().above();
            if (!CreateProtectionLogic.canTransferItems(level, self.getBlockPos(), self, src, true)) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "handleInputFromBelow", at = @At("HEAD"), cancellable = true)
    private void hnc$pullBelow(CallbackInfo ci) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            BlockPos src = self.getBlockPos().below();
            if (!CreateProtectionLogic.canTransferItems(level, self.getBlockPos(), self, src, true)) {
                ci.cancel();
            }
        }
    }

    @WrapMethod(method = "handleDownwardOutput")
    private boolean hnc$pushBelow(boolean simulate, Operation<Boolean> original) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            BlockPos dst = self.getBlockPos().below();
            if (!CreateProtectionLogic.canTransferItems(level, self.getBlockPos(), self, dst, false)) {
                return false;
            }
            return IndustryBridge.withAutomationActor(
                    CreateMachineOwnership.resolveOwner(level, self.getBlockPos(), self),
                    () -> original.call(simulate)
            );
        }
        return original.call(simulate);
    }

    @WrapMethod(method = "handleUpwardOutput")
    private boolean hnc$pushAbove(boolean simulate, Operation<Boolean> original) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            BlockPos dst = self.getBlockPos().above();
            if (!CreateProtectionLogic.canTransferItems(level, self.getBlockPos(), self, dst, false)) {
                return false;
            }
            return IndustryBridge.withAutomationActor(
                    CreateMachineOwnership.resolveOwner(level, self.getBlockPos(), self),
                    () -> original.call(simulate)
            );
        }
        return original.call(simulate);
    }
}
