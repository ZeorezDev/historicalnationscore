package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Proactive engagement in neutral and aggressive stances follows HNC war status instead of Recruits teams. */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.entities.AbstractRecruitEntity", remap = false)
abstract class RecruitsTargeting {
    @Inject(method = {"shouldAttackOnNeutral", "shouldAttackOnAggressive"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnEngage(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        Boolean decision = HncRecruitsNationBridge.shouldEngage((LivingEntity) (Object) this, target);
        if (decision != null) cir.setReturnValue(decision);
    }
}
