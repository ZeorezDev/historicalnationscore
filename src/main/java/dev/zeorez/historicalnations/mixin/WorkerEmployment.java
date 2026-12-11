package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.WorkerLifecycle;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.talhanation.recruits.entities.AbstractRecruitEntity",remap=false)
abstract class WorkerEmployment {
    @Inject(method="setOwnerUUID",at=@At("RETURN"),require=0,remap=false)
    private void hnOwnerChanged(java.util.Optional<java.util.UUID> owner,CallbackInfo ci) {
        WorkerLifecycle.dismissed((Mob)(Object)this);
    }
    @Inject(method="hire",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void hnHire(Player player,@Coerce Object group,boolean flag,CallbackInfoReturnable<Boolean> ci) {
        if(!WorkerLifecycle.canHire((Mob)(Object)this,player)) ci.setReturnValue(false);
    }
    @Inject(method="hire",at=@At("RETURN"),require=0,remap=false)
    private void hnHired(Player player,@Coerce Object group,boolean flag,CallbackInfoReturnable<Boolean> ci) {
        if(Boolean.TRUE.equals(ci.getReturnValue())) WorkerLifecycle.hired((Mob)(Object)this,player);
    }
    @Inject(method="disband",at=@At("RETURN"),require=0,remap=false)
    private void hnDismissed(Player player,boolean flag,boolean recalculate,CallbackInfo ci) {
        WorkerLifecycle.dismissed((Mob)(Object)this);
    }
}
