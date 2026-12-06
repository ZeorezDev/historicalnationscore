package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.simibubi.create.content.kinetics.deployer.DeployerMovementBehaviour", remap = false)
abstract class DeployerMovementGuard {
    @Inject(method = "activateAsSchematicPrinter", at = @At("HEAD"), cancellable = true)
    private void hnc$checkSchematicPrinter(
            MovementContext context,
            BlockPos pos,
            DeployerFakePlayer player,
            Level world,
            ItemStack filter,
            CallbackInfo ci
    ) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_DEPLOYERS.get()) {
            return;
        }
        if (!CreateProtectionLogic.canContraptionActorAct(context, pos, "BUILD", world.getBlockState(pos))) {
            ci.cancel();
        }
    }
}
