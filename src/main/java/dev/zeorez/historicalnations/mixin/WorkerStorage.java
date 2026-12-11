package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.WorkerOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.talhanation.workers.entities.ai.AbstractChestGoal",remap=false)
abstract class WorkerStorage {
    @Inject(method="getContainer",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void hnCheckStorage(BlockPos pos,CallbackInfoReturnable<Container> ci) {
        try {
            var actor=getClass().getField("worker").get(this);
            if(actor instanceof Mob worker && !WorkerOrders.allowed(worker,pos,true)) ci.setReturnValue(null);
        } catch(ReflectiveOperationException ex) { ci.setReturnValue(null); }
    }
}
