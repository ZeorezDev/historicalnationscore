package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.fan.IAirCurrentSource;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.simibubi.create.content.kinetics.fan.AirCurrent", remap = false)
abstract class FanAirCurrentGuard {
    @Shadow @Final public IAirCurrentSource source;

    @Inject(method = "tick", at = @At("HEAD"))
    private void hnc$pushFan(CallbackInfo ci) {
        CreateProtectionLogic.pushFanSource(source);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void hnc$popFan(CallbackInfo ci) {
        CreateProtectionLogic.popFanSource();
    }
}
