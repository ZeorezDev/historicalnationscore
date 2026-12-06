package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateMachineOwnership;
import dev.zeorez.historicalnations.compat.create.CreateMachinePolicy;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity", remap = false)
abstract class SchematicGuard {
    @Inject(method = "shouldPlace", at = @At("HEAD"), cancellable = true)
    private void hnc$checkPrint(
            BlockPos pos,
            BlockState state,
            BlockEntity placed,
            BlockState replaced,
            BlockState other,
            boolean cube,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_SCHEMATICANNON.get()) {
            return;
        }
        BlockEntity cannon = (BlockEntity) (Object) this;
        if (!(cannon.getLevel() instanceof ServerLevel level)) return;

        // Enforce heavy industrial / agricultural zone policy for blocks launched by Schematicannon
        if (CreateMachinePolicy.checkZoneViolation(level, pos, state, false) != null) {
            cir.setReturnValue(false);
            return;
        }
        if (!CreateProtectionLogic.canStationaryMachineAct(level, cannon.getBlockPos(), cannon, pos,
                "BUILD", state, false)) {
            cir.setReturnValue(false);
            return;
        }
        if (!replaced.isAir() && !CreateProtectionLogic.canStationaryMachineAct(level, cannon.getBlockPos(), cannon, pos,
                "DESTROY", replaced, false)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "tickFlyingBlocks", at = @At("HEAD"))
    private void hnc$beforeFlyingBlocks(CallbackInfo ci) {
        BlockEntity cannon = (BlockEntity) (Object) this;
        if (cannon.getLevel() instanceof ServerLevel level) {
            CreateProtectionLogic.pushSchematicannonActor(
                    CreateMachineOwnership.resolveOwner(level, cannon.getBlockPos(), cannon));
        }
    }

    @Inject(method = "tickFlyingBlocks", at = @At("RETURN"))
    private void hnc$afterFlyingBlocks(CallbackInfo ci) {
        CreateProtectionLogic.popSchematicannonActor();
    }
}
