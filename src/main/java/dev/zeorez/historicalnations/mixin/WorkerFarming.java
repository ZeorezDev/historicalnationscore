package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks;
import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine;
import dev.zeorez.historicalnations.agriculture.FarmModels.HarvestSource;
import dev.zeorez.historicalnations.agriculture.HnsClimateBridge;
import dev.zeorez.historicalnations.population.WorkerOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.Stack;

/**
 * Optional Villager Workers FarmerWorkGoal integration ({@code @Pseudo}, {@code require = 0}).
 *
 * - Enforces parcel & multi-plot FarmEnterprise boundaries on all farmer tasks.
 * - Respects HNS seasonal planting restrictions before planting.
 * - Tags farmer crop harvests as {@link HarvestSource#NPC} for single-path authoritative yield attribution.
 * - Applies real NPC Farmer Efficiency bonuses strictly to work scheduling (cooldown & break timing)
 *   when operating inside eligible FARM plots/quarters — never generating invisible items.
 */
@Pseudo
@Mixin(targets = "com.talhanation.workers.entities.ai.FarmerWorkGoal", remap = false)
abstract class WorkerFarming {
    @Shadow public BlockPos blockPos;
    @Unique private HarvestSource hnc$prevHarvestSource;
    @Unique private boolean hnc$pushedHarvestSource;

    @Inject(method = {"plantSeeds", "useBoneMeal", "pickBushes", "plowBlocks", "breakBlocks"},
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void hnFarmTarget(Stack<BlockPos> targets, CallbackInfoReturnable<Boolean> ci) {
        try {
            if (!(getClass().getField("farmer").get(this) instanceof Mob farmer)
                    || !farmer.getPersistentData().hasUUID("HncCitizen")) return;
            if (blockPos != null && !WorkerOrders.allowed(farmer, blockPos, false)) {
                blockPos = null;
                ci.setReturnValue(false);
                return;
            }
            if (targets != null) {
                targets.removeIf(pos -> !WorkerOrders.allowed(farmer, pos, false));
            }
        } catch (ReflectiveOperationException ex) {
            ci.setReturnValue(false);
        }
    }

    @Inject(method = "breakBlocks", at = @At("HEAD"), require = 0, remap = false)
    private void hnPushFarmerHarvestSource(Stack<BlockPos> targets, CallbackInfoReturnable<Boolean> ci) {
        this.hnc$prevHarvestSource = AgricultureGameplayHooks.pushHarvestSource(HarvestSource.NPC);
        this.hnc$pushedHarvestSource = true;
    }

    @Inject(method = "breakBlocks", at = @At("RETURN"), require = 0, remap = false)
    private void hnPopFarmerHarvestSource(Stack<BlockPos> targets, CallbackInfoReturnable<Boolean> ci) {
        if (this.hnc$pushedHarvestSource) {
            AgricultureGameplayHooks.popHarvestSource(this.hnc$prevHarvestSource);
            this.hnc$prevHarvestSource = null;
            this.hnc$pushedHarvestSource = false;
        }
    }

    @Inject(method = "plantSeeds", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void hnRespectSeasonPlanting(Stack<BlockPos> targets, CallbackInfoReturnable<Boolean> ci) {
        try {
            if (!(getClass().getField("farmer").get(this) instanceof Mob farmer)
                    || !(farmer.level() instanceof ServerLevel level)) return;
            if (blockPos != null && !HnsClimateBridge.canPlantCrop(level, blockPos.above(), Blocks.WHEAT)) {
                blockPos = null;
                ci.setReturnValue(false);
            }
        } catch (Throwable ignored) {}
    }

    @Inject(method = {"tick", "m_8037_"}, at = @At("TAIL"), require = 0, remap = false)
    private void hnApplyNpcFarmerEfficiency(CallbackInfo ci) {
        try {
            if (!(getClass().getField("farmer").get(this) instanceof Mob farmer)
                    || !(farmer.level() instanceof ServerLevel level)
                    || !farmer.getPersistentData().hasUUID("HncCitizen")) return;
            // Resolve modifiers strictly at active work position (or farmer's standing position)
            BlockPos workPos = blockPos != null ? blockPos : farmer.blockPosition();
            var prof = AgricultureModifierEngine.resolveParcelProfile(
                    level.getServer(), level.dimension().location(), workPos);
            if (!prof.eligible()) return;
            double eff = prof.finalNpcFarmer();
            if (eff <= 1e-4) return;
            // Probabilistically tick down FarmerWorkGoal.cooldown / blockBreakTime faster proportionally to eff
            if (level.random.nextDouble() < Math.min(0.65, eff)) {
                hnc$decrementPositiveIntField("cooldown");
                hnc$decrementPositiveIntField("blockBreakTime");
            }
        } catch (Throwable ignored) {}
    }

    @Unique
    private void hnc$decrementPositiveIntField(String fieldName) {
        try {
            Field f = getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            int val = f.getInt(this);
            if (val > 1) {
                f.setInt(this, val - 1);
            }
        } catch (Throwable ignored) {}
    }
}
