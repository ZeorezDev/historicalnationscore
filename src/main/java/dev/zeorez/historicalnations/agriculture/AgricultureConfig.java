package dev.zeorez.historicalnations.agriculture;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Server-authoritative balancing configuration for the Historical Nations Core Agricultural System
 * ({@code historical_nations-agriculture.toml}).
 *
 * Every getter safely returns deterministic default values even when accessed in offline unit tests
 * before Forge loads config files.
 */
public final class AgricultureConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENABLE_AGRICULTURE_SYSTEM;
    public static final ForgeConfigSpec.BooleanValue RESPECT_HNS_CLIMATE_RESTRICTIONS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_WILDERNESS_FARMING;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_ADJACENT_PARCELS;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_COLLECTIVE_CONSENT;
    public static final ForgeConfigSpec.BooleanValue ENABLE_PUBLIC_FARM_MAINTENANCE;
    public static final ForgeConfigSpec.BooleanValue ENABLE_AGRICULTURAL_SUBSIDIES;

    public static final ForgeConfigSpec.IntValue MAX_CROP_GROWTH_BONUS_PERCENT;
    public static final ForgeConfigSpec.IntValue MAX_HARVEST_YIELD_BONUS_PERCENT;
    public static final ForgeConfigSpec.IntValue MAX_LIVESTOCK_BONUS_PERCENT;
    public static final ForgeConfigSpec.IntValue MAX_NPC_FARMER_BONUS_PERCENT;
    public static final ForgeConfigSpec.IntValue MAX_MACHINERY_EFFICIENCY_PERCENT;
    public static final ForgeConfigSpec.IntValue MAX_FUEL_REDUCTION_PERCENT;
    public static final ForgeConfigSpec.DoubleValue MAX_TOTAL_EFFECTIVE_MULTIPLIER;

    public static final ForgeConfigSpec.IntValue MAX_PARCELS_PER_ENTERPRISE;
    public static final ForgeConfigSpec.IntValue MAX_ENTERPRISES_PER_PLAYER;
    public static final ForgeConfigSpec.IntValue MAX_INFRASTRUCTURE_LEVEL;
    public static final ForgeConfigSpec.IntValue MAX_IRRIGATION_LEVEL;
    public static final ForgeConfigSpec.IntValue INFRASTRUCTURE_GROWTH_PER_LEVEL_PERCENT;
    public static final ForgeConfigSpec.IntValue IRRIGATION_GROWTH_PER_LEVEL_PERCENT;
    public static final ForgeConfigSpec.IntValue INFRASTRUCTURE_BASE_COST;
    public static final ForgeConfigSpec.IntValue IRRIGATION_BASE_COST;
    public static final ForgeConfigSpec.IntValue DAILY_PUBLIC_MAINTENANCE_PER_LEVEL;
    public static final ForgeConfigSpec.IntValue DAILY_SUBSIDY_PER_ENTERPRISE;

    // Communist Public/Collective Farm Specialization (Section 6)
    public static final ForgeConfigSpec.IntValue COMMUNIST_PUBLIC_CROP_GROWTH_PERCENT;
    public static final ForgeConfigSpec.IntValue COMMUNIST_PUBLIC_HARVEST_YIELD_PERCENT;
    public static final ForgeConfigSpec.IntValue COMMUNIST_PUBLIC_NPC_EFFICIENCY_PERCENT;
    public static final ForgeConfigSpec.IntValue COMMUNIST_PUBLIC_MACHINERY_EFFICIENCY_PERCENT;
    public static final ForgeConfigSpec.IntValue COMMUNIST_PUBLIC_INFRA_COST_DELTA_PERCENT;
    public static final ForgeConfigSpec.IntValue COMMUNIST_PUBLIC_FUEL_DELTA_PERCENT;
    public static final ForgeConfigSpec.IntValue COMMUNIST_MUNICIPAL_STORAGE_BONUS_PERCENT;

    // Livestock anti-exploit & performance tuning
    public static final ForgeConfigSpec.IntValue MILK_BONUS_COOLDOWN_TICKS;
    public static final ForgeConfigSpec.IntValue SHEAR_BONUS_COOLDOWN_TICKS;
    public static final ForgeConfigSpec.IntValue LIVESTOCK_TICK_INTERVAL;

    /** Default final Ideology x Enterprise Crop Growth matrix (Section 5: final combined percentage, NOT stacked on base). */
    private static final Map<String, Map<FarmEnterpriseType, Double>> DEFAULT_CROP_MATRIX = buildDefaultCropMatrix();

    private static final Map<String, Map<FarmEnterpriseType, ForgeConfigSpec.IntValue>> CONFIG_CROP_MATRIX = new LinkedHashMap<>();

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("general");
        ENABLE_AGRICULTURE_SYSTEM = b.comment("Master toggle for ideological & enterprise agricultural modifiers inside registered FARM parcels.")
                .define("enableAgricultureSystem", true);
        RESPECT_HNS_CLIMATE_RESTRICTIONS = b.comment("Enforce Historical Nations Seasons climate & frost restrictions (ideology/infra never override zero outdoor growth).")
                .define("respectHnsClimateRestrictions", true);
        ALLOW_WILDERNESS_FARMING = b.comment("Allow vanilla/wilderness farming outside FARM plots without any ideological bonuses.")
                .define("allowWildernessFarmingWithoutBonuses", true);
        REQUIRE_ADJACENT_PARCELS = b.comment("Require parcels added to a multi-plot agricultural enterprise to be adjacent (cardinal/diagonal chunk or same chunk quarter).")
                .define("requireAdjacentEnterpriseParcels", true);
        REQUIRE_COLLECTIVE_CONSENT = b.comment("Require voluntary consent/invitation before adding members or private parcels to a collective farm.")
                .define("requireConsentForCollectiveFarms", true);
        ENABLE_PUBLIC_FARM_MAINTENANCE = b.comment("Charge real daily municipal/state maintenance for upgraded public/collective farm infrastructure.")
                .define("enablePublicFarmMaintenance", true);
        ENABLE_AGRICULTURAL_SUBSIDIES = b.comment("Transfer real daily treasury subsidies to active enterprises when Agricultural Subsidies policy is enacted.")
                .define("enableAgriculturalSubsidies", true);
        b.pop();

        b.push("caps");
        MAX_CROP_GROWTH_BONUS_PERCENT = b.defineInRange("maxCropGrowthBonusPercent", 65, 0, 150);
        MAX_HARVEST_YIELD_BONUS_PERCENT = b.defineInRange("maxHarvestYieldBonusPercent", 50, 0, 150);
        MAX_LIVESTOCK_BONUS_PERCENT = b.defineInRange("maxLivestockBonusPercent", 50, 0, 150);
        MAX_NPC_FARMER_BONUS_PERCENT = b.defineInRange("maxNpcFarmerBonusPercent", 50, 0, 150);
        MAX_MACHINERY_EFFICIENCY_PERCENT = b.defineInRange("maxMachineryEfficiencyBonusPercent", 40, 0, 100);
        MAX_FUEL_REDUCTION_PERCENT = b.defineInRange("maxFuelReductionPercent", 30, 0, 60);
        MAX_TOTAL_EFFECTIVE_MULTIPLIER = b.defineInRange("maxTotalEffectiveMultiplier", 2.25, 1.0, 4.0);
        b.pop();

        b.push("enterprises");
        MAX_PARCELS_PER_ENTERPRISE = b.defineInRange("maxParcelsPerEnterprise", 32, 1, 128);
        MAX_ENTERPRISES_PER_PLAYER = b.defineInRange("maxEnterprisesPerPlayer", 6, 1, 64);
        MAX_INFRASTRUCTURE_LEVEL = b.defineInRange("maxInfrastructureLevel", 3, 1, 5);
        MAX_IRRIGATION_LEVEL = b.defineInRange("maxIrrigationLevel", 3, 1, 5);
        INFRASTRUCTURE_GROWTH_PER_LEVEL_PERCENT = b.defineInRange("infrastructureGrowthBonusPerLevelPercent", 8, 0, 25);
        IRRIGATION_GROWTH_PER_LEVEL_PERCENT = b.defineInRange("irrigationGrowthBonusPerLevelPercent", 6, 0, 25);
        INFRASTRUCTURE_BASE_COST = b.defineInRange("infrastructureUpgradeBaseCost", 250, 10, 100000);
        IRRIGATION_BASE_COST = b.defineInRange("irrigationUpgradeBaseCost", 200, 10, 100000);
        DAILY_PUBLIC_MAINTENANCE_PER_LEVEL = b.defineInRange("dailyPublicFarmMaintenancePerLevel", 25, 0, 10000);
        DAILY_SUBSIDY_PER_ENTERPRISE = b.defineInRange("dailySubsidyPerEnterprise", 40, 0, 10000);
        b.pop();

        b.push("communist_public_agriculture");
        COMMUNIST_PUBLIC_CROP_GROWTH_PERCENT = b.defineInRange("finalCropGrowthBonusPercent", 35, 0, 100);
        COMMUNIST_PUBLIC_HARVEST_YIELD_PERCENT = b.defineInRange("finalHarvestYieldBonusPercent", 35, 0, 100);
        COMMUNIST_PUBLIC_NPC_EFFICIENCY_PERCENT = b.defineInRange("npcFarmerEfficiencyBonusPercent", 30, 0, 100);
        COMMUNIST_PUBLIC_MACHINERY_EFFICIENCY_PERCENT = b.defineInRange("machineryEfficiencyBonusPercent", 20, 0, 80);
        COMMUNIST_PUBLIC_INFRA_COST_DELTA_PERCENT = b.defineInRange("infrastructureCostDeltaPercent", -15, -50, 50);
        COMMUNIST_PUBLIC_FUEL_DELTA_PERCENT = b.defineInRange("fuelConsumptionDeltaPercent", -10, -40, 40);
        COMMUNIST_MUNICIPAL_STORAGE_BONUS_PERCENT = b.defineInRange("municipalFoodStorageCapacityBonusPercent", 20, 0, 100);
        b.pop();

        b.push("livestock");
        MILK_BONUS_COOLDOWN_TICKS = b.defineInRange("milkBonusCooldownTicks", 6000, 200, 72000);
        SHEAR_BONUS_COOLDOWN_TICKS = b.defineInRange("shearBonusCooldownTicks", 2400, 200, 72000);
        LIVESTOCK_TICK_INTERVAL = b.defineInRange("livestockTickSampleInterval", 40, 10, 200);
        b.pop();

        b.push("ideology_enterprise_crop_growth_percent");
        for (var entry : DEFAULT_CROP_MATRIX.entrySet()) {
            String ideo = entry.getKey();
            b.push(ideo.toLowerCase(Locale.ROOT));
            Map<FarmEnterpriseType, ForgeConfigSpec.IntValue> row = new EnumMap<>(FarmEnterpriseType.class);
            for (FarmEnterpriseType type : FarmEnterpriseType.values()) {
                int defPct = (int) Math.round(entry.getValue().getOrDefault(type, 0.0) * 100.0);
                row.put(type, b.defineInRange(type.id, defPct, -50, 100));
            }
            CONFIG_CROP_MATRIX.put(ideo, row);
            b.pop();
        }
        b.pop();

        SPEC = b.build();
    }

    private AgricultureConfig() {}

    private static Map<String, Map<FarmEnterpriseType, Double>> buildDefaultCropMatrix() {
        Map<String, Map<FarmEnterpriseType, Double>> m = new LinkedHashMap<>();
        putRow(m, "COMMUNISM",        0.25, 0.35, 0.35, 0.35);
        putRow(m, "AGRARIANISM",      0.30, 0.30, 0.30, 0.30);
        putRow(m, "SOCIALISM",        0.15, 0.20, 0.20, 0.25);
        putRow(m, "SOCIAL_DEMOCRACY", 0.10, 0.15, 0.15, 0.15);
        putRow(m, "CONSERVATISM",     0.15, 0.10, 0.10, 0.10);
        putRow(m, "LIBERALISM",       0.15, 0.05, 0.05, 0.05);
        putRow(m, "NATIONALISM",      0.10, 0.10, 0.10, 0.10);
        putRow(m, "MONARCHISM",       0.05, 0.05, 0.05, 0.05);
        putRow(m, "FASCISM",          0.05, 0.05, 0.05, 0.05);
        putRow(m, "NON_ALIGNED",      0.00, 0.00, 0.00, 0.00);
        return m;
    }

    private static void putRow(Map<String, Map<FarmEnterpriseType, Double>> m, String ideo,
                               double priv, double muni, double state, double coll) {
        Map<FarmEnterpriseType, Double> r = new EnumMap<>(FarmEnterpriseType.class);
        r.put(FarmEnterpriseType.PRIVATE_FARM, priv);
        r.put(FarmEnterpriseType.MUNICIPAL_FARM, muni);
        r.put(FarmEnterpriseType.STATE_FARM, state);
        r.put(FarmEnterpriseType.COLLECTIVE_FARM, coll);
        m.put(ideo, r);
    }

    public static boolean enabled() {
        return !SPEC.isLoaded() || ENABLE_AGRICULTURE_SYSTEM.get();
    }

    public static boolean respectHnsClimate() {
        return !SPEC.isLoaded() || RESPECT_HNS_CLIMATE_RESTRICTIONS.get();
    }

    public static boolean requireAdjacentParcels() {
        return !SPEC.isLoaded() || REQUIRE_ADJACENT_PARCELS.get();
    }

    public static boolean requireCollectiveConsent() {
        return !SPEC.isLoaded() || REQUIRE_COLLECTIVE_CONSENT.get();
    }

    public static boolean publicMaintenanceEnabled() {
        return !SPEC.isLoaded() || ENABLE_PUBLIC_FARM_MAINTENANCE.get();
    }

    public static boolean subsidiesEnabled() {
        return !SPEC.isLoaded() || ENABLE_AGRICULTURAL_SUBSIDIES.get();
    }

    public static double maxCropGrowthCap() {
        return (SPEC.isLoaded() ? MAX_CROP_GROWTH_BONUS_PERCENT.get() : 65) / 100.0;
    }

    public static double maxHarvestYieldCap() {
        return (SPEC.isLoaded() ? MAX_HARVEST_YIELD_BONUS_PERCENT.get() : 50) / 100.0;
    }

    public static double maxLivestockCap() {
        return (SPEC.isLoaded() ? MAX_LIVESTOCK_BONUS_PERCENT.get() : 50) / 100.0;
    }

    public static double maxNpcFarmerCap() {
        return (SPEC.isLoaded() ? MAX_NPC_FARMER_BONUS_PERCENT.get() : 50) / 100.0;
    }

    public static double maxMachineryEfficiencyCap() {
        return (SPEC.isLoaded() ? MAX_MACHINERY_EFFICIENCY_PERCENT.get() : 40) / 100.0;
    }

    public static double maxFuelReductionCap() {
        return (SPEC.isLoaded() ? MAX_FUEL_REDUCTION_PERCENT.get() : 30) / 100.0;
    }

    public static double maxTotalEffectiveMultiplier() {
        return SPEC.isLoaded() ? MAX_TOTAL_EFFECTIVE_MULTIPLIER.get() : 2.25;
    }

    /** Highest percentage cap applied to agricultural ModifierTypes inside NationalModifierEngine. */
    public static double maxNationalAgriculturalCap() {
        return Math.max(maxCropGrowthCap(), Math.max(maxHarvestYieldCap(), Math.max(maxLivestockCap(), maxNpcFarmerCap())));
    }

    public static int maxParcelsPerEnterprise() {
        return SPEC.isLoaded() ? MAX_PARCELS_PER_ENTERPRISE.get() : 32;
    }

    public static int maxEnterprisesPerPlayer() {
        return SPEC.isLoaded() ? MAX_ENTERPRISES_PER_PLAYER.get() : 6;
    }

    public static int maxInfrastructureLevel() {
        return SPEC.isLoaded() ? MAX_INFRASTRUCTURE_LEVEL.get() : 3;
    }

    public static int maxIrrigationLevel() {
        return SPEC.isLoaded() ? MAX_IRRIGATION_LEVEL.get() : 3;
    }

    public static double infraGrowthPerLevel() {
        return (SPEC.isLoaded() ? INFRASTRUCTURE_GROWTH_PER_LEVEL_PERCENT.get() : 8) / 100.0;
    }

    public static double irrigationGrowthPerLevel() {
        return (SPEC.isLoaded() ? IRRIGATION_GROWTH_PER_LEVEL_PERCENT.get() : 6) / 100.0;
    }

    public static long infrastructureBaseCost() {
        return SPEC.isLoaded() ? INFRASTRUCTURE_BASE_COST.get() : 250L;
    }

    public static long irrigationBaseCost() {
        return SPEC.isLoaded() ? IRRIGATION_BASE_COST.get() : 200L;
    }

    public static long dailyPublicMaintenancePerLevel() {
        return SPEC.isLoaded() ? DAILY_PUBLIC_MAINTENANCE_PER_LEVEL.get() : 25L;
    }

    public static long dailySubsidyPerEnterprise() {
        return SPEC.isLoaded() ? DAILY_SUBSIDY_PER_ENTERPRISE.get() : 40L;
    }

    public static double communistPublicCropGrowth() {
        return (SPEC.isLoaded() ? COMMUNIST_PUBLIC_CROP_GROWTH_PERCENT.get() : 35) / 100.0;
    }

    public static double communistPublicHarvestYield() {
        return (SPEC.isLoaded() ? COMMUNIST_PUBLIC_HARVEST_YIELD_PERCENT.get() : 35) / 100.0;
    }

    public static double communistPublicNpcEfficiency() {
        return (SPEC.isLoaded() ? COMMUNIST_PUBLIC_NPC_EFFICIENCY_PERCENT.get() : 30) / 100.0;
    }

    public static double communistPublicMachineryEfficiency() {
        return (SPEC.isLoaded() ? COMMUNIST_PUBLIC_MACHINERY_EFFICIENCY_PERCENT.get() : 20) / 100.0;
    }

    public static double communistPublicInfraCostDelta() {
        return (SPEC.isLoaded() ? COMMUNIST_PUBLIC_INFRA_COST_DELTA_PERCENT.get() : -15) / 100.0;
    }

    public static double communistPublicFuelDelta() {
        return (SPEC.isLoaded() ? COMMUNIST_PUBLIC_FUEL_DELTA_PERCENT.get() : -10) / 100.0;
    }

    public static double communistMunicipalStorageBonus() {
        return (SPEC.isLoaded() ? COMMUNIST_MUNICIPAL_STORAGE_BONUS_PERCENT.get() : 20) / 100.0;
    }

    public static int milkBonusCooldownTicks() {
        return SPEC.isLoaded() ? MILK_BONUS_COOLDOWN_TICKS.get() : 6000;
    }

    public static int shearBonusCooldownTicks() {
        return SPEC.isLoaded() ? SHEAR_BONUS_COOLDOWN_TICKS.get() : 2400;
    }

    public static int livestockTickInterval() {
        return SPEC.isLoaded() ? LIVESTOCK_TICK_INTERVAL.get() : 40;
    }

    /**
     * Returns the configured final ideology-plus-enterprise crop growth modifier (e.g., +0.35 for Communism Collective).
     * For custom ideologies not in the matrix, falls back cleanly to {@code baseIdeologyCropGrowth}.
     */
    public static double configuredFinalCropGrowth(String ideologyId, FarmEnterpriseType type, double baseIdeologyCropGrowth) {
        if (ideologyId == null || type == null) return baseIdeologyCropGrowth;
        String key = ideologyId.trim().toUpperCase(Locale.ROOT);
        if ("COMMUNISM".equals(key) && type.isPublicOrCollective()) {
            return communistPublicCropGrowth();
        }
        Map<FarmEnterpriseType, ForgeConfigSpec.IntValue> cfgRow = CONFIG_CROP_MATRIX.get(key);
        if (cfgRow != null && cfgRow.containsKey(type)) {
            if (SPEC.isLoaded()) {
                return cfgRow.get(type).get() / 100.0;
            }
            Map<FarmEnterpriseType, Double> defRow = DEFAULT_CROP_MATRIX.get(key);
            if (defRow != null && defRow.containsKey(type)) {
                return defRow.get(type);
            }
        }
        return baseIdeologyCropGrowth;
    }
}
