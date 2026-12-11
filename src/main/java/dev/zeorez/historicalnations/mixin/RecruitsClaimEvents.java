package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suspends native sieges, villager take-overs and claim protection. HNC territory, OPaC protection
 * and Flag War remain the only territorial authority; no chunk changes owner through NPC combat.
 */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.ClaimEvents", remap = false)
abstract class RecruitsClaimEvents {
    @Inject(method = "onServerTick", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnSieges(net.minecraftforge.event.TickEvent.ServerTickEvent event, CallbackInfo ci) {
        if (HncRecruitsNationBridge.claimsSuspended()) ci.cancel();
    }
    @Inject(method = {"onBlockBreakEvent", "onBlockPlaceEvent", "onExplosion", "onBucketInteract", "onBlockInteract"},
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnProtection(@Coerce Object event, CallbackInfo ci) {
        if (HncRecruitsNationBridge.claimsSuspended()) ci.cancel();
    }
}
