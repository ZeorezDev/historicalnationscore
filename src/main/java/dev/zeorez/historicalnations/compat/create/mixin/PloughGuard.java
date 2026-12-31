package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.simibubi.create.content.contraptions.actors.plough.PloughMovementBehaviour", remap = false)
abstract class PloughGuard {
    @Inject(method = "visitNewPosition", at = @At("HEAD"), cancellable = true)
    private void hnc$checkPlough(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_HARVESTERS.get()) {
            return;
        }
        if (!CreateProtectionLogic.canContraptionActorAct(context, pos, "DESTROY", context.world.getBlockState(pos))
                || !CreateProtectionLogic.canContraptionActorAct(context, pos.below(), "INTERACT", context.world.getBlockState(pos.below()))) {
            ci.cancel();
            return;
        }
        if (context.world instanceof net.minecraft.server.level.ServerLevel sl) {
            String cid = context.contraption != null && context.contraption.entity != null
                    ? "create:plough:" + context.contraption.entity.getUUID()
                    : "create:plough:" + pos.toShortString();
            dev.zeorez.historicalnations.api.AgricultureApi.recordAgriculturalMachineActivity(
                    sl, pos, cid, "CREATE", "Create Mechanical Plough");
        }
    }
}
