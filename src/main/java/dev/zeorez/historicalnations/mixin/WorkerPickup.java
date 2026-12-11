package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.WorkerOrders;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.talhanation.workers.entities.AbstractWorkerEntity",remap=false)
abstract class WorkerPickup {
    @Inject(method={"pickUpItem","m_7581_"},at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void hnPickup(ItemEntity item,CallbackInfo ci) {
        if(!WorkerOrders.allowed((Mob)(Object)this,item.blockPosition(),true)) ci.cancel();
    }
}
