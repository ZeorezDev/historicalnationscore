package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.WorkerOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Stack;

@Pseudo
@Mixin(targets="com.talhanation.workers.entities.ai.FarmerWorkGoal",remap=false)
abstract class WorkerFarming {
    @Shadow public BlockPos blockPos;
    @Inject(method={"plantSeeds","useBoneMeal","pickBushes","plowBlocks","breakBlocks"},
            at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void hnFarmTarget(Stack<BlockPos> targets,CallbackInfoReturnable<Boolean> ci) {
        try {
            if(!(getClass().getField("farmer").get(this) instanceof Mob farmer)
                    || !farmer.getPersistentData().hasUUID("HncCitizen")) return;
            if(blockPos!=null && !WorkerOrders.allowed(farmer,blockPos,false)) {
                blockPos=null;
                ci.setReturnValue(false);
                return;
            }
            if(targets!=null) {
                targets.removeIf(pos -> !WorkerOrders.allowed(farmer,pos,false));
            }
        } catch(ReflectiveOperationException ex) { ci.setReturnValue(false); }
    }
}
