package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.api.AgricultureApi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Locale;

/**
 * Optional Historical Nations Arsenal / Immersive Vehicles (MTS) fuel-consumption integration.
 *
 * Zero compile-time dependency ({@code @Pseudo}, {@code require = 0}): 100% safe when MTS/HNA are absent.
 * Applies agricultural fuel consumption reductions (e.g. Agrarianism -15%, Communist public farms -10%)
 * strictly to agricultural tractors/harvesters while physically operating inside an eligible FARM parcel.
 */
@Pseudo
@Mixin(targets = "minecrafttransportsimulator.entities.instances.PartEngine", remap = false)
abstract class MtsAgriculturalEngineMixin {
    @Inject(method = "getTotalFuelConsumption", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void hnc$scaleAgriculturalFuel(CallbackInfoReturnable<Double> cir) {
        Double base = cir.getReturnValue();
        if (base == null || base <= 0.0) return;
        try {
            Object self = this;
            Object wrapperWorld = readField(self, "world");
            if (wrapperWorld == null) return;
            Object mcWorld = readField(wrapperWorld, "world");
            if (!(mcWorld instanceof ServerLevel level)) return;

            Object entityOn = readField(self, "entityOn");
            if (!isAgriculturalVehicle(entityOn)) return;

            BlockPos pos = extractBlockPos(self, entityOn);
            if (pos == null) return;

            double mult = AgricultureApi.getAgriculturalFuelMultiplier(level, pos);
            if (Math.abs(mult - 1.0) >= 1e-4) {
                cir.setReturnValue(Math.max(0.0, base * mult));
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isAgriculturalVehicle(Object entityOn) {
        if (entityOn == null) return false;
        try {
            // Check definition systemName / packID or attached PartEffector parts (planters, harvesters, ploughs)
            Object def = readField(entityOn, "definition");
            if (def != null) {
                String sysName = String.valueOf(readField(def, "systemName")).toLowerCase(Locale.ROOT);
                if (sysName.contains("tractor") || sysName.contains("harvester") || sysName.contains("combine")
                        || sysName.contains("plow") || sysName.contains("plough") || sysName.contains("planter")
                        || sysName.contains("farm") || sysName.contains("agri")) {
                    return true;
                }
            }
            Object parts = readField(entityOn, "allParts");
            if (parts == null) parts = readField(entityOn, "parts");
            if (parts instanceof Collection<?> col) {
                for (Object part : col) {
                    if (part != null && part.getClass().getName().endsWith("PartEffector")) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static BlockPos extractBlockPos(Object part, Object entityOn) {
        Object posObj = readField(part, "position");
        if (posObj == null && entityOn != null) posObj = readField(entityOn, "position");
        if (posObj == null) return null;
        Object x = readField(posObj, "x");
        Object y = readField(posObj, "y");
        Object z = readField(posObj, "z");
        if (x instanceof Number nx && y instanceof Number ny && z instanceof Number nz) {
            return BlockPos.containing(nx.doubleValue(), ny.doubleValue(), nz.doubleValue());
        }
        return null;
    }

    private static Object readField(Object target, String name) {
        if (target == null) return null;
        Class<?> cls = target.getClass();
        while (cls != null) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                cls = cls.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
