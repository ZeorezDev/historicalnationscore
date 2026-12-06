package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
@Mixin(targets = "com.simibubi.create.content.contraptions.actors.harvester.HarvesterMovementBehaviour", remap = false)
abstract class HarvesterGuard {
    @Inject(method = "visitNewPosition", at = @At("HEAD"), cancellable = true)
    private void hnc$checkTarget(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (!CreateProtectionLogic.canContraptionActorAct(context, pos, "DESTROY", context.world.getBlockState(pos))) ci.cancel();
    }
}
