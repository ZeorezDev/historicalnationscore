package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks;
import dev.zeorez.historicalnations.agriculture.FarmModels.HarvestSource;
import dev.zeorez.historicalnations.api.AgricultureApi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;

/**
 * Optional Historical Nations Arsenal / Immersive Vehicles (MTS) agricultural implement integration.
 *
 * Zero compile-time dependency ({@code @Pseudo}, {@code require = 0}): 100% safe when MTS/HNA are absent.
 * - Resolves parcel modifiers at the EXACT agricultural implement position (never merely the driver's position!).
 * - Tags harvest loot attribution as {@link HarvestSource#HNA} so single authoritative yield runs with zero double-stacking.
 * - Applies agricultural machinery work efficiency cleanly inside eligible FARM parcels.
 * - Tracks real active HNA agricultural vehicles on the registered Farm Enterprise.
 */
@Pseudo
@Mixin(targets = "minecrafttransportsimulator.entities.instances.PartEffector", remap = false)
abstract class MtsAgriculturalEffectorMixin {
    @Unique
    private HarvestSource hnc$prevSource;

    @Inject(method = "update", at = @At("HEAD"), require = 0, remap = false)
    private void hnc$beforeEffectorUpdate(CallbackInfo ci) {
        this.hnc$prevSource = AgricultureGameplayHooks.pushHarvestSource(HarvestSource.HNA);
        try {
            Object self = this;
            Object wrapperWorld = hnc$readField(self, "world");
            if (wrapperWorld == null) return;
            Object mcWorld = hnc$readField(wrapperWorld, "world");
            if (!(mcWorld instanceof ServerLevel level)) return;

            BlockPos workPos = hnc$extractBlockPos(self);
            if (workPos == null) return;

            double eff = AgricultureApi.getAgriculturalMachineryEfficiency(level, workPos);
            if (eff > 1.001) {
                // Modestly accelerate effector block-processing timers proportionally to machinery efficiency
                Field fTime = hnc$findField(self.getClass(), "boxTimeSpentAtPosition");
                if (fTime != null) {
                    Object mapObj = fTime.get(self);
                    if (mapObj instanceof java.util.Map<?, ?> rawMap && !rawMap.isEmpty()) {
                        @SuppressWarnings("unchecked")
                        java.util.Map<Object, Integer> map = (java.util.Map<Object, Integer>) rawMap;
                        double prob = Math.min(0.60, eff - 1.0);
                        for (java.util.Map.Entry<Object, Integer> entry : map.entrySet()) {
                            Integer cur = entry.getValue();
                            if (cur != null && cur > 0 && level.random.nextDouble() < prob) {
                                entry.setValue(cur + 1);
                            }
                        }
                    }
                }
            }

            // Periodically register active HNA agricultural implement on the enterprise (every ~40 ticks)
            if ((level.getGameTime() & 31L) == 0L && AgricultureApi.isEligibleFarmPosition(level, workPos)) {
                Object entityOn = hnc$readField(self, "entityOn");
                Object uid = entityOn != null ? hnc$readField(entityOn, "uniqueUUID") : hnc$readField(self, "uniqueUUID");
                Object def = entityOn != null ? hnc$readField(entityOn, "definition") : hnc$readField(self, "definition");
                String name = def != null ? String.valueOf(hnc$readField(def, "systemName")) : "HNA Agricultural Machine";
                String id = "hna:" + (uid != null ? uid.toString() : workPos.toShortString());
                AgricultureApi.recordAgriculturalMachineActivity(level, workPos, id, "HNA", name);
            }
        } catch (Throwable ignored) {}
    }

    @Inject(method = "update", at = @At("RETURN"), require = 0, remap = false)
    private void hnc$afterEffectorUpdate(CallbackInfo ci) {
        AgricultureGameplayHooks.popHarvestSource(this.hnc$prevSource);
        this.hnc$prevSource = null;
    }

    @Unique
    private static BlockPos hnc$extractBlockPos(Object part) {
        Object posObj = hnc$readField(part, "position");
        if (posObj == null) return null;
        Object x = hnc$readField(posObj, "x");
        Object y = hnc$readField(posObj, "y");
        Object z = hnc$readField(posObj, "z");
        if (x instanceof Number nx && y instanceof Number ny && z instanceof Number nz) {
            return BlockPos.containing(nx.doubleValue(), ny.doubleValue(), nz.doubleValue());
        }
        return null;
    }

    @Unique
    private static Object hnc$readField(Object target, String name) {
        if (target == null) return null;
        Field f = hnc$findField(target.getClass(), name);
        if (f == null) return null;
        try { return f.get(target); } catch (Throwable ignored) { return null; }
    }

    @Unique
    private static Field hnc$findField(Class<?> cls, String name) {
        while (cls != null) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException e) {
                cls = cls.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
