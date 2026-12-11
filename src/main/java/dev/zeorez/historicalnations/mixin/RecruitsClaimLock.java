package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No new Recruits territorial claims; existing claim data is kept untouched for migration. */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.world.RecruitsClaimManager", remap = false)
abstract class RecruitsClaimLock {
    @Inject(method = "addOrUpdateClaim", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnClaim(ServerLevel level, @Coerce Object claim, CallbackInfo ci) {
        if (HncRecruitsNationBridge.claimsSuspended() && HncRecruitsNationBridge.rejectSilently("addOrUpdateClaim")) ci.cancel();
    }
}
