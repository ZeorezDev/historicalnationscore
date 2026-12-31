package dev.zeorez.historicalnations.api;

import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine;
import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.NationalFarmProfile;
import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.ResolvedAgriculture;
import dev.zeorez.historicalnations.agriculture.FarmModels.FarmEnterprise;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Public, read-only server-thread API exposing Historical Nations Core's Agricultural Parcel,
 * Enterprise, and Modifier systems to companion mods (Historical Nations Arsenal, Historical Nations Seasons,
 * Create bridges, etc.) with zero circular dependencies.
 */
public final class AgricultureApi {
    private AgricultureApi() {}

    /** Resolves complete farm + climate modifiers at an exact 3D position (quarter-first, plot-second). */
    public static ResolvedAgriculture resolveAt(ServerLevel level, BlockPos pos, @Nullable Block cropBlock) {
        return AgricultureModifierEngine.resolve(level, pos, cropBlock);
    }

    /** Returns true ONLY if {@code pos} lies inside an eligible registered FARM plot or 3D FARM quarter. */
    public static boolean isEligibleFarmPosition(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        return AgricultureModifierEngine.resolveParcelProfile(level.getServer(), level.dimension().location(), pos).eligible();
    }

    /** Returns the agricultural machinery fuel multiplier at {@code pos} (e.g. 0.85 for Agrarianism, 0.90 for Communist public farm, 1.0 otherwise). */
    public static double getAgriculturalFuelMultiplier(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return 1.0;
        NationalFarmProfile p = AgricultureModifierEngine.resolveParcelProfile(level.getServer(), level.dimension().location(), pos);
        return p.eligible() ? p.fuelMultiplier() : 1.0;
    }

    /** Returns the agricultural machinery efficiency multiplier at {@code pos} (e.g. 1.20+ for Communist public/collective farms, 1.0 outside FARM parcels). */
    public static double getAgriculturalMachineryEfficiency(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return 1.0;
        NationalFarmProfile p = AgricultureModifierEngine.resolveParcelProfile(level.getServer(), level.dimension().location(), pos);
        return p.eligible() ? p.machineryMultiplier() : 1.0;
    }

    /** Returns the harvest yield bonus decimal at {@code pos} (e.g. 0.35 for +35%, 0.0 outside eligible FARM parcels). */
    public static double getHarvestYieldBonus(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return 0.0;
        NationalFarmProfile p = AgricultureModifierEngine.resolveParcelProfile(level.getServer(), level.dimension().location(), pos);
        return p.eligible() ? p.finalHarvestYield() : 0.0;
    }

    /** Returns the enterprise UUID owning {@code pos}, if registered to a multi-plot agricultural enterprise. */
    public static Optional<UUID> getEnterpriseIdAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return Optional.empty();
        NationalFarmProfile p = AgricultureModifierEngine.resolveParcelProfile(level.getServer(), level.dimension().location(), pos);
        return Optional.ofNullable(p.enterpriseId());
    }

    /** Reports legitimate agricultural machinery activity (HNA tractor/harvester or Create machine) at exact work position. */
    public static void recordAgriculturalMachineActivity(
            ServerLevel level,
            BlockPos workPos,
            String vehicleId,
            String kind,
            String displayName
    ) {
        if (level == null || workPos == null || vehicleId == null || vehicleId.isBlank()) return;
        MinecraftServer server = level.getServer();
        NationalFarmProfile p = AgricultureModifierEngine.resolveParcelProfile(server, level.dimension().location(), workPos);
        if (!p.eligible() || p.enterpriseId() == null) return;
        WorldRegistry data = WorldRegistry.get(server);
        FarmEnterprise ent = data.agriculture.enterprise(p.enterpriseId());
        if (ent != null && ent.active) {
            ent.touchVehicle(vehicleId, kind, displayName, level.dimension().location(), workPos.immutable(), System.currentTimeMillis());
        }
    }
}
