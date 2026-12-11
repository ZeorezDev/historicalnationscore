package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.MilitaryService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Backstops for native soldier creation that would not consume a registered citizen through HNC. */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.VillagerEvents", remap = false)
abstract class RecruitsConversion {
    /** Profession-block conversion: a registered citizen is never silently turned into an unowned recruit. */
    @Inject(method = "createRecruit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnProfession(Villager villager, EntityType<?> type, CallbackInfo ci) {
        if (MilitaryService.denyProfessionConversion(villager)) ci.cancel();
    }
    @Inject(method = "createHiredRecruitFromVillager", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnHiredFromVillager(ServerLevel level, Villager villager, EntityType<?> type, Player player, @Coerce Object group, CallbackInfo ci) {
        if (MilitaryService.denyNativeCreation(type, player)) ci.cancel();
    }
    @Inject(method = "spawnHiredRecruit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnSpawnHired(ServerLevel level, EntityType<?> type, Player player, @Coerce Object group, CallbackInfo ci) {
        if (MilitaryService.denyNativeCreation(type, player)) ci.cancel();
    }
}
