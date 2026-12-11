package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.WorkerOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets={"com.talhanation.workers.entities.ai.DepositItemsToStorage",
        "com.talhanation.workers.entities.ai.GetNeededItemsFromStorage"},remap=false)
abstract class WorkerStorageTransfer {
    @Inject(method={"depositItems","takeNeededItems"},at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void hnTransfer(CallbackInfoReturnable<Boolean> ci) {
        try {
            var worker=(Mob)getClass().getField("worker").get(this);
            if(!worker.getPersistentData().hasUUID("HncCitizen")) return;
            var pos=(BlockPos)getClass().getField("chestPos").get(this);
            if(!WorkerOrders.allowed(worker,pos,true)) ci.setReturnValue(false);
        } catch(ReflectiveOperationException ex) { ci.setReturnValue(false); }
    }
}
