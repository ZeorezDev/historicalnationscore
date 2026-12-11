package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.scores.Team;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Friend-or-foe for every Recruits damage and targeting path (hurt, canAttack, isAlliedTo, DamageEvent)
 * is answered from HNC nations, alliances, wars and truces whenever both sides carry an HNC affiliation.
 */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.RecruitEvents", remap = false)
abstract class RecruitsRelations {
    @Inject(method = "canHarmTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnCanHarm(LivingEntity attacker, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        Boolean decision = HncRecruitsNationBridge.canHarm(attacker, target);
        if (decision != null) cir.setReturnValue(decision);
    }
    @Inject(method = "canHarmTeamNoFriendlyFire", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnCanHarmNoFriendlyFire(LivingEntity attacker, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        Boolean decision = HncRecruitsNationBridge.canHarm(attacker, target);
        if (decision != null) cir.setReturnValue(decision);
    }
    /** Recruits would otherwise declare two teams enemies after heavy damage: an independent war. */
    @Inject(method = "setTeamsAsEnemies", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnNoAutomaticWar(Team a, Team b, ServerLevel level, CallbackInfo ci) {
        if (HncRecruitsNationBridge.lockdown() || HncRecruitsNationBridge.diplomacy()) ci.cancel();
    }
}
