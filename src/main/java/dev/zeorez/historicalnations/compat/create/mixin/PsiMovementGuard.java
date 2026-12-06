package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlockEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

@Mixin(targets = "com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceMovement", remap = false)
abstract class PsiMovementGuard {
    @Inject(method = "findInterface", at = @At("HEAD"), cancellable = true)
    private void hnc$guardPsiDock(MovementContext context, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!(context.world instanceof ServerLevel level) || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return;
        }
        if (!TerritoryConfig.CREATE_PROTECT_ITEM_TRANSFERS.get() && !TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            return;
        }
        UUID contraptionOwner = CreateProtectionLogic.resolveContraptionOwner(level, context.contraption);
        // Check the 2 blocks in front of the moving PSI where a stationary PSI can dock
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos check = pos.offset(dx, dy, dz);
                    if (!level.isLoaded(check)) continue;
                    if (level.getBlockEntity(check) instanceof PortableStorageInterfaceBlockEntity psi) {
                        if (!CreateProtectionLogic.canActorPerformAt(level, check, contraptionOwner, "INTERACT", psi.getBlockState())) {
                            cir.setReturnValue(false);
                            return;
                        }
                    }
                }
            }
        }
    }
}
