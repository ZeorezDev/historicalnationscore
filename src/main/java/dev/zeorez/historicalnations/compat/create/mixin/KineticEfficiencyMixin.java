package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.ideology.NationalGameplayHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Optional Create integration (skipped automatically by CreateMixinPlugin when Create is absent).
 *
 * Applies ownership-isolated National Industrial / Public / Private Factory Efficiency modifiers
 * to kinetic stress capacity (SU) generated inside verified, approved HNC factories.
 * Preserves 100% of physical item recipe consumption (never duplicates items or resources).
 */
@Mixin(targets = "com.simibubi.create.content.kinetics.base.KineticBlockEntity", remap = false)
abstract class KineticEfficiencyMixin {
    @Inject(method = "calculateAddedStressCapacity", at = @At("RETURN"), cancellable = true)
    private void hnc$applyFactoryEfficiencyCapacity(CallbackInfoReturnable<Float> cir) {
        float base = cir.getReturnValue();
        if (base <= 0.0f) return;
        BlockEntity self = (BlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel level)) return;
        double mult = NationalGameplayHooks.approvedFactoryEfficiencyAt(level, self.getBlockPos());
        if (Math.abs(mult - 1.0) < 1e-4) {
            // If not an industrial factory, apply agricultural machinery efficiency strictly inside eligible FARM parcels
            double farmMach = dev.zeorez.historicalnations.api.AgricultureApi
                    .getAgriculturalMachineryEfficiency(level, self.getBlockPos());
            if (Math.abs(farmMach - 1.0) >= 1e-4) {
                mult = farmMach;
            }
        }
        if (Math.abs(mult - 1.0) >= 1e-4) {
            cir.setReturnValue((float) Math.max(1.0, Math.round(base * mult)));
        }
    }
}
