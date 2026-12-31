package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks;
import dev.zeorez.historicalnations.agriculture.FarmModels.HarvestSource;
import dev.zeorez.historicalnations.api.AgricultureApi;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create Mechanical Harvester integration:
 * - Enforces HNC parcel permissions & OPaC protections per exact crop block position.
 * - Attributes legitimate harvests to {@link HarvestSource#CREATE} through HNC's single authoritative yield path
 *   (preventing duplicate bonuses across HNC and Create).
 * - Registers active harvester contraptions on the Farm Enterprise owning that exact parcel.
 */
@Mixin(targets = "com.simibubi.create.content.contraptions.actors.harvester.HarvesterMovementBehaviour", remap = false)
abstract class HarvesterGuard {
    @Unique
    private HarvestSource hnc$prevHarvestSource;
    @Unique
    private boolean hnc$pushedHarvestSource;

    @Inject(method = "visitNewPosition", at = @At("HEAD"), cancellable = true)
    private void hnc$checkTarget(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (!CreateProtectionLogic.canContraptionActorAct(context, pos, "DESTROY", context.world.getBlockState(pos))) {
            ci.cancel();
            return;
        }
        this.hnc$prevHarvestSource = AgricultureGameplayHooks.pushHarvestSource(HarvestSource.CREATE);
        this.hnc$pushedHarvestSource = true;
        if (context.world instanceof ServerLevel sl) {
            String cid = context.contraption != null && context.contraption.entity != null
                    ? "create:harvester:" + context.contraption.entity.getUUID()
                    : "create:harvester:" + pos.toShortString();
            AgricultureApi.recordAgriculturalMachineActivity(sl, pos, cid, "CREATE", "Create Mechanical Harvester");
        }
    }

    @Inject(method = "visitNewPosition", at = @At("RETURN"))
    private void hnc$restoreSource(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (this.hnc$pushedHarvestSource) {
            AgricultureGameplayHooks.popHarvestSource(this.hnc$prevHarvestSource);
            this.hnc$prevHarvestSource = null;
            this.hnc$pushedHarvestSource = false;
        }
    }
}
