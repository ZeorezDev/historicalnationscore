package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xaero.pac.common.server.claims.ServerClaimsManager;

import java.util.UUID;

/**
 * Expands a town mayor's OPAC claim capacity by their HNC town's level-based claim allowance
 * so City/Metropolis towns are not capped at OPAC's default 500-chunk personal limit.
 * Personal (non-town) OPAC claims remain bounded by OPAC's base limit in TerritoryHooks.
 */
@Mixin(value = ServerClaimsManager.class, remap = false)
public abstract class OpacClaimLimitMixin {
    @Shadow
    private MinecraftServer server;

    @Inject(method = "getPlayerFullClaimLimit(Ljava/util/UUID;)I", at = @At("RETURN"), cancellable = true, remap = false)
    private void hnc$addTownClaimCapacityByUuid(UUID playerId, CallbackInfoReturnable<Integer> cir) {
        hnc$applyTownCapacity(playerId, cir);
    }

    @Inject(method = "getPlayerFullClaimLimit(Lnet/minecraft/server/level/ServerPlayer;)I", at = @At("RETURN"), cancellable = true, remap = false)
    private void hnc$addTownClaimCapacityByPlayer(ServerPlayer player, CallbackInfoReturnable<Integer> cir) {
        if (player != null) {
            hnc$applyTownCapacity(player.getUUID(), cir);
        }
    }

    @Unique
    private void hnc$applyTownCapacity(UUID playerId, CallbackInfoReturnable<Integer> cir) {
        int original = cir.getReturnValue();
        if (playerId == null || original == Integer.MAX_VALUE) return;
        MinecraftServer s = this.server;
        if (s == null || !s.isSameThread() || s.overworld() == null || !TerritoryConfig.SPEC.isLoaded()) return;
        int bonus = WorldRegistry.get(s).opacTownClaimBonus(playerId);
        if (bonus <= 0) return;
        long total = (long) original + bonus;
        cir.setReturnValue((int) Math.min(Integer.MAX_VALUE, total));
    }
}
