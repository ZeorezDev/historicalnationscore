package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Independent Recruits treaties are replaced by HNC truces and peace treaties. */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.world.RecruitsTreatyManager", remap = false)
abstract class RecruitsTreatyLock {
    @Inject(method = "addTreaty", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnTreaty(String a, String b, int hours, ServerLevel level, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectSilently("addTreaty")) ci.cancel();
    }
    @Inject(method = "addTreatyRaw", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnTreatyRaw(String a, String b, long until, ServerLevel level, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectSilently("addTreatyRaw")) ci.cancel();
    }
}
