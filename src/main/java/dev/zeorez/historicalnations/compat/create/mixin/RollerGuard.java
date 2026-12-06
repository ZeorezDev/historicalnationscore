package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.simibubi.create.content.contraptions.actors.roller.RollerMovementBehaviour", remap = false)
abstract class RollerGuard {
    @Inject(method = "visitNewPosition", at = @At("HEAD"), cancellable = true)
    private void hnc$checkRoller(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_MOVING_CONTRAPTIONS.get()) {
            return;
        }
        if (!CreateProtectionLogic.canContraptionActorAct(context, pos, "DESTROY", context.world.getBlockState(pos))
                || !CreateProtectionLogic.canContraptionActorAct(context, pos, "BUILD", context.world.getBlockState(pos))) {
            ci.cancel();
        }
    }

    @Inject(method = "triggerPaver", at = @At("HEAD"), cancellable = true)
    private void hnc$checkPaver(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_MOVING_CONTRAPTIONS.get()) {
            return;
        }
        if (!CreateProtectionLogic.canContraptionActorAct(context, pos, "BUILD", context.world.getBlockState(pos))) {
            ci.cancel();
        }
    }
}
