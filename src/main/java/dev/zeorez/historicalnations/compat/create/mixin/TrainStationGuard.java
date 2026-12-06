package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

@Mixin(targets = "com.simibubi.create.content.trains.station.StationBlockEntity", remap = false)
abstract class TrainStationGuard {
    @Inject(method = "assemble", at = @At("HEAD"), cancellable = true)
    private void hnc$beforeAssembleTrain(UUID playerUUID, CallbackInfo ci) {
        BlockEntity be = (BlockEntity) (Object) this;
        if (be.getLevel() instanceof ServerLevel level && TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            if (!CreateProtectionLogic.canActorPerformAt(level, be.getBlockPos(), playerUUID, "INTERACT", be.getBlockState())) {
                ci.cancel();
                return;
            }
            CreateProtectionLogic.pushContraptionAssembler(playerUUID);
        }
    }

    @Inject(method = "assemble", at = @At("RETURN"))
    private void hnc$afterAssembleTrain(UUID playerUUID, CallbackInfo ci) {
        CreateProtectionLogic.popContraptionAssembler();
    }

    @Inject(method = "tryDisassembleTrain", at = @At("HEAD"), cancellable = true)
    private void hnc$beforeDisassembleTrain(ServerPlayer sender, CallbackInfoReturnable<Boolean> cir) {
        BlockEntity be = (BlockEntity) (Object) this;
        if (be.getLevel() instanceof ServerLevel level && TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            UUID actor = sender != null ? sender.getUUID() : null;
            if (!CreateProtectionLogic.canActorPerformAt(level, be.getBlockPos(), actor, "BUILD", be.getBlockState())) {
                cir.setReturnValue(false);
                return;
            }
            CreateProtectionLogic.pushContraptionAssembler(actor);
        }
    }

    @Inject(method = "tryDisassembleTrain", at = @At("RETURN"))
    private void hnc$afterDisassembleTrain(ServerPlayer sender, CallbackInfoReturnable<Boolean> cir) {
        CreateProtectionLogic.popContraptionAssembler();
    }
}
