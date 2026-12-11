package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;

/** Recruits may not change diplomatic state on its own; HNC diplomacy is authoritative. */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.world.RecruitsDiplomacyManager", remap = false)
abstract class RecruitsDiplomacyLock {
    @Inject(method = "setRelation(Ljava/lang/String;Ljava/lang/String;Lcom/talhanation/recruits/world/RecruitsDiplomacyManager$DiplomacyStatus;Lnet/minecraft/server/level/ServerLevel;Z)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnRelation(String a, String b, @Coerce Object status, ServerLevel level, boolean notify, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectSilently("setRelation")) ci.cancel();
    }
    @Inject(method = "setRelation(Ljava/lang/String;Ljava/lang/String;Lcom/talhanation/recruits/world/RecruitsDiplomacyManager$DiplomacyStatus;Lnet/minecraft/server/level/ServerLevel;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnRelation(String a, String b, @Coerce Object status, ServerLevel level, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectSilently("setRelation")) ci.cancel();
    }
    @Inject(method = "addEmbargo", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnEmbargo(UUID player, String team, ServerLevel level, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectSilently("addEmbargo")) ci.cancel();
    }
}
