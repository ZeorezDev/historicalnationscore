package dev.zeorez.historicalnations.agriculture;

import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.agriculture.HnsClimateBridge.ClimateSnapshot;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.ComputedNationalModifiers;
import dev.zeorez.historicalnations.ideology.IdeologyModels.IdeologyDefinition;
import dev.zeorez.historicalnations.ideology.IdeologyRegistry;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Authoritative, deterministic, coordinate-scoped Agricultural Modifier Engine.
 *
 * Strictly enforces every architectural invariant:
 * 1. Resolves {@code PropertyBook.effectiveParcel(server, dim, pos)} (3D quarter-first, chunk plot-second).
 * 2. Ideological & enterprise agricultural bonuses apply ONLY inside eligible {@code FARM} plots and {@code FARM} quarters.
 * 3. Wilderness, residential, industrial, shop, and non-FARM quarters inside FARM plots ALWAYS receive 0% national bonuses.
 * 4. Always uses the controlling NATION of the effective parcel — NEVER the harvester player's nationality or ideology.
 * 5. Enterprise crop growth table values (Section 5) are FINAL ideology-plus-enterprise values (never double-stacked on base!).
 * 6. Never overrides absolute climate restrictions ({@code climateForbidsGrowth -> 0.0}).
 * 7. Never double-applies HNS climate multipliers.
 * 8. Bounded parcel cache invalidated immediately on any ownership, parcel type, enterprise, town, nation, ideology, policy, or admin change.
 */
public final class AgricultureModifierEngine {
    private static final AtomicLong CACHE_GENERATION = new AtomicLong(1L);
    private static final int MAX_CACHE_SIZE = 4096;

    private record ParcelCacheKey(UUID parcelId, long gen) {}

    private static final Map<ParcelCacheKey, NationalFarmProfile> PARCEL_PROFILE_CACHE = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<ParcelCacheKey, NationalFarmProfile> eldest) {
            return size() > MAX_CACHE_SIZE;
        }
    };

    private AgricultureModifierEngine() {}

    public static void invalidateAll() {
        CACHE_GENERATION.incrementAndGet();
        synchronized (PARCEL_PROFILE_CACHE) {
            PARCEL_PROFILE_CACHE.clear();
        }
    }

    public static void invalidateNation(UUID nationId) {
        // Lightweight generation bump ensures immediate consistency across all parcels in that nation
        invalidateAll();
    }

    public static long generation() {
        return CACHE_GENERATION.get();
    }

    /** Non-climate national + enterprise + policy + infrastructure profile for a specific FARM parcel (cacheable!). */
    public record NationalFarmProfile(
            boolean eligible,
            String ineligibleReason,
            @Nullable UUID parcelId,
            String parcelKind,
            boolean isQuarter,
            @Nullable UUID townId,
            @Nullable String townName,
            @Nullable UUID nationId,
            @Nullable String nationName,
            @Nullable UUID legalOwnerId,
            @Nullable UUID enterpriseId,
            @Nullable String enterpriseName,
            @Nullable FarmEnterpriseType enterpriseType,
            String ideologyId,
            String agriculturalPolicyId,
            int infrastructureLevel,
            int irrigationLevel,

            // Transparent separated breakdown (all decimals, e.g. 0.35 = +35%)
            double ideologyCropGrowth,
            double enterpriseCropGrowthDelta,
            double policyCropGrowth,
            double finalNationalCropGrowth,

            double ideologyHarvestYield,
            double enterpriseHarvestYieldDelta,
            double policyHarvestYield,
            double finalHarvestYield,

            double ideologyLivestock,
            double enterpriseLivestockDelta,
            double policyLivestock,
            double finalLivestock,

            double ideologyNpcFarmer,
            double enterpriseNpcFarmerDelta,
            double policyNpcFarmer,
            double finalNpcFarmer,

            double machineryEfficiency,
            double fuelConsumptionDelta,       // negative = fuel saved (e.g. -0.15)
            double animalBreedingCooldownDelta,// negative = shorter cooldown (e.g. -0.20)
            double agriInfraCostDelta,         // negative = cheaper (e.g. -0.20)
            double irrigationInfraCostDelta,   // negative = cheaper (e.g. -0.15)
            double exportAdminCostDelta,       // negative = cheaper (e.g. -0.15)
            double municipalStorageCapacityBonus, // e.g. +0.20 for Communism public farms

            double infrastructureGrowthBonus,  // infraLevel * 0.08 + irrigationLevel * 0.06
            double nonClimateGrowthMultiplier  // (1 + finalNationalCropGrowth) * (1 + infrastructureGrowthBonus), capped
    ) {
        public static NationalFarmProfile ineligible(String reason, @Nullable ParcelView pv) {
            return new NationalFarmProfile(
                    false, reason,
                    pv == null ? null : pv.id(),
                    pv == null ? "WILDERNESS" : pv.kind(),
                    pv != null && pv.isQuarter(),
                    pv == null ? null : pv.town(),
                    null, null, null,
                    pv == null ? null : pv.owner(),
                    null, null, null,
                    "NON_ALIGNED", "", 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, 0,
                    0, 1.0
            );
        }

        public double fuelMultiplier() {
            return Math.max(0.40, Math.min(1.50, 1.0 + fuelConsumptionDelta));
        }

        public double breedingCooldownMultiplier() {
            return Math.max(0.50, Math.min(1.50, 1.0 + animalBreedingCooldownDelta));
        }

        public double infraCostMultiplier() {
            return Math.max(0.40, Math.min(1.60, 1.0 + agriInfraCostDelta));
        }

        public double irrigationCostMultiplier() {
            return Math.max(0.40, Math.min(1.60, 1.0 + irrigationInfraCostDelta));
        }

        public double machineryMultiplier() {
            return Math.max(0.50, Math.min(1.60, 1.0 + machineryEfficiency));
        }

        public double npcEfficiencyMultiplier() {
            return Math.max(0.50, Math.min(1.75, 1.0 + finalNpcFarmer));
        }
    }

    /** Full resolved position context combining NationalFarmProfile + live HNS ClimateSnapshot. */
    public record ResolvedAgriculture(
            NationalFarmProfile profile,
            ClimateSnapshot climate,
            double effectiveCropGrowthMultiplier
    ) {
        public boolean isEligibleFarm() {
            return profile.eligible();
        }
    }

    /** Resolves complete farm + climate modifiers at an exact 3D position in a ServerLevel. */
    public static ResolvedAgriculture resolve(ServerLevel level, BlockPos pos, @Nullable Block focusCrop) {
        if (level == null || pos == null) {
            ClimateSnapshot cs = ClimateSnapshot.fallback("", new HnsClimateBridge.ShelterStatus(false, false), false);
            return new ResolvedAgriculture(NationalFarmProfile.ineligible("no_level", null), cs, 1.0);
        }
        NationalFarmProfile profile = resolveParcelProfile(level.getServer(), level.dimension().location(), pos);
        ClimateSnapshot climate = HnsClimateBridge.evaluate(level, pos, focusCrop != null ? focusCrop : Blocks.WHEAT);
        double effective = combineWithClimate(profile, climate);
        return new ResolvedAgriculture(profile, climate, effective);
    }

    /** Resolves only the non-climate NationalFarmProfile at exact 3D coordinates using PropertyBook.effectiveParcel. */
    public static NationalFarmProfile resolveParcelProfile(MinecraftServer server, ResourceLocation dim, BlockPos pos) {
        if (server == null || dim == null || pos == null) {
            return NationalFarmProfile.ineligible("no_server", null);
        }
        if (!AgricultureConfig.enabled() || !PoliticsConfig.ideologyModifiersEnabled()) {
            return NationalFarmProfile.ineligible("disabled", null);
        }
        ParcelView parcel = PropertyBook.effectiveParcel(server, dim, pos).orElse(null);
        if (parcel == null) {
            return NationalFarmProfile.ineligible("wilderness", null);
        }
        if (!"FARM".equals(parcel.kind())) {
            return NationalFarmProfile.ineligible("not_farm_parcel", parcel);
        }
        WorldRegistry data = WorldRegistry.get(server);
        // Check war occupation suspension at exact chunk
        Location loc = new Location(parcel.dimension(), parcel.chunkX(), parcel.chunkZ());
        if (data.wars.occupationAt(loc) != null) {
            return NationalFarmProfile.ineligible("occupied", parcel);
        }
        return resolveForVerifiedFarmParcel(data, parcel);
    }

    /** Resolves profile for an already-verified FARM {@link ParcelView} (cached per parcelId & generation). */
    public static NationalFarmProfile resolveForVerifiedFarmParcel(WorldRegistry data, ParcelView parcel) {
        if (data == null || parcel == null || !"FARM".equals(parcel.kind())) {
            return NationalFarmProfile.ineligible("not_farm_parcel", parcel);
        }
        long gen = CACHE_GENERATION.get();
        ParcelCacheKey key = new ParcelCacheKey(parcel.id(), gen);
        synchronized (PARCEL_PROFILE_CACHE) {
            NationalFarmProfile cached = PARCEL_PROFILE_CACHE.get(key);
            if (cached != null) return cached;
        }
        NationalFarmProfile computed = computeForParcel(data, parcel);
        synchronized (PARCEL_PROFILE_CACHE) {
            PARCEL_PROFILE_CACHE.put(key, computed);
        }
        return computed;
    }

    /** Computes deterministic effective crop growth combining climate, national, and infrastructure multipliers. */
    public static double combineWithClimate(NationalFarmProfile profile, ClimateSnapshot climate) {
        double maxTotal = AgricultureConfig.maxTotalEffectiveMultiplier();
        if (climate != null && climate.forbidsOutdoorGrowth() && AgricultureConfig.respectHnsClimate()) {
            // Absolute climate restriction: ideology and infrastructure NEVER override zero outdoor growth!
            return 0.0;
        }
        double climateMult = climate == null ? 1.0 : Math.max(0.0, climate.cropSuitability());
        if (!profile.eligible()) {
            return round4(climateMult);
        }
        double combined = climateMult * profile.nonClimateGrowthMultiplier();
        return round4(Math.max(0.0, Math.min(maxTotal, combined)));
    }

    /** Pure deterministic math helper (used both live and in offline unit tests). */
    public static double computeEffectiveGrowthFormula(
            double baseGrowth,
            double climateMultiplier,
            boolean climateForbidsGrowth,
            double nationalCropGrowthBonus,
            double infrastructureBonus,
            double maxTotalMultiplier
    ) {
        if (climateForbidsGrowth || climateMultiplier <= 0.0) {
            return 0.0;
        }
        double raw = baseGrowth * climateMultiplier * (1.0 + nationalCropGrowthBonus) * (1.0 + infrastructureBonus);
        return round4(Math.max(0.0, Math.min(maxTotalMultiplier, raw)));
    }

    private static NationalFarmProfile computeForParcel(WorldRegistry data, ParcelView parcel) {
        Town town = data.getTownById(parcel.town()).orElse(null);
        Nation nation = town == null ? null : data.getTownNation(town.id()).orElse(null);

        FarmEnterprise enterprise = data.agriculture.enterpriseForParcel(parcel.id());
        if (enterprise != null && !enterprise.active) {
            enterprise = null;
        }

        // Resolve valid enterprise classification without falsely treating every ownerless parcel as state/collective
        FarmEnterpriseType type;
        if (enterprise != null) {
            type = enterprise.type;
        } else {
            ParcelFarmMeta meta = data.agriculture.metaForParcel(parcel.id());
            if (meta != null) {
                // Validate consistency against actual ownership:
                // A player-owned standalone parcel cannot pretend to be STATE/MUNICIPAL without an enterprise or ownership release.
                if (parcel.owner() != null && (meta.type == FarmEnterpriseType.MUNICIPAL_FARM || meta.type == FarmEnterpriseType.STATE_FARM)) {
                    type = FarmEnterpriseType.PRIVATE_FARM;
                } else {
                    type = meta.type;
                }
            } else {
                type = parcel.owner() != null ? FarmEnterpriseType.PRIVATE_FARM : FarmEnterpriseType.MUNICIPAL_FARM;
            }
        }

        String ideologyId = "NON_ALIGNED";
        String agriPolicyId = "FLEXIBLE_AGRICULTURAL_POLICIES";
        ComputedNationalModifiers natMods = null;
        if (nation != null) {
            natMods = NationalModifierEngine.get(data, nation.id());
            ideologyId = natMods.ideologyId();
            var pst = data.politics.politicalState(nation.id());
            agriPolicyId = pst.activePolicies.getOrDefault(
                    dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.AGRICULTURAL_POLICY,
                    "FLEXIBLE_AGRICULTURAL_POLICIES");
        }

        int infraLv = enterprise != null ? enterprise.infrastructureLevel : 0;
        int irrigLv = enterprise != null ? enterprise.irrigationLevel : 0;

        NationalFarmProfile core = computePureProfile(
                parcel.id(), parcel.kind(), parcel.isQuarter(),
                town == null ? null : town.id(), town == null ? null : town.name(),
                nation == null ? null : nation.id(), nation == null ? null : nation.name(),
                parcel.owner(),
                enterprise == null ? null : enterprise.id,
                enterprise == null ? null : enterprise.name,
                type,
                ideologyId,
                agriPolicyId,
                natMods,
                data.agriculture.adminOverrides,
                infraLv,
                irrigLv
        );
        return core;
    }

    /**
     * Pure deterministic profile calculation — directly callable by offline unit tests without a live MinecraftServer!
     */
    public static NationalFarmProfile computePureProfile(
            @Nullable UUID parcelId,
            String parcelKind,
            boolean isQuarter,
            @Nullable UUID townId,
            @Nullable String townName,
            @Nullable UUID nationId,
            @Nullable String nationName,
            @Nullable UUID legalOwnerId,
            @Nullable UUID enterpriseId,
            @Nullable String enterpriseName,
            FarmEnterpriseType type,
            String ideologyId,
            String agriPolicyId,
            @Nullable ComputedNationalModifiers natMods,
            @Nullable AgricultureAdminOverrides overrides,
            int infraLv,
            int irrigLv
    ) {
        String normIdeo = (ideologyId == null || ideologyId.isBlank()) ? "NON_ALIGNED" : ideologyId.trim().toUpperCase(Locale.ROOT);
        IdeologyDefinition def = IdeologyRegistry.get(normIdeo);

        // 1. Base Ideology values (separated from policies so we can show exact breakdown and avoid double-stacking!)
        double baseIdeoCrop = readIdeologyContribution(natMods, def, ModifierType.AGRICULTURAL_CROP_GROWTH);
        double baseIdeoYield = readIdeologyContribution(natMods, def, ModifierType.AGRICULTURAL_HARVEST_YIELD);
        double baseIdeoLivestock = readIdeologyContribution(natMods, def, ModifierType.LIVESTOCK_PRODUCTIVITY);
        double baseIdeoNpc = readIdeologyContribution(natMods, def, ModifierType.NPC_FARMER_EFFICIENCY);

        // Policy-only contributions (zero if policy doesn't touch that stat)
        double polCrop = readNonIdeologyContribution(natMods, ModifierType.AGRICULTURAL_CROP_GROWTH);
        double polYield = readNonIdeologyContribution(natMods, ModifierType.AGRICULTURAL_HARVEST_YIELD);
        double polLivestock = readNonIdeologyContribution(natMods, ModifierType.LIVESTOCK_PRODUCTIVITY);
        double polNpc = readNonIdeologyContribution(natMods, ModifierType.NPC_FARMER_EFFICIENCY);

        // 2. Enterprise-specific FINAL Crop Growth (Section 5: final value, NOT stacked on base!)
        double targetFinalCrop = AgricultureConfig.configuredFinalCropGrowth(normIdeo, type, baseIdeoCrop);
        if (overrides != null) {
            String mk = AgricultureAdminOverrides.matrixKey(normIdeo, type);
            if (overrides.cropMatrixOverrides.containsKey(mk)) {
                targetFinalCrop = overrides.cropMatrixOverrides.get(mk);
            }
        }
        // If nation has no nation affiliation at all (independent town), ideology bonus is 0.
        if (nationId == null) {
            baseIdeoCrop = 0; baseIdeoYield = 0; baseIdeoLivestock = 0; baseIdeoNpc = 0;
            polCrop = 0; polYield = 0; polLivestock = 0; polNpc = 0;
            targetFinalCrop = 0;
        }
        double enterpriseCropDelta = round4(targetFinalCrop - baseIdeoCrop);

        // 3. Communist Public/Collective Farm Specialization (Section 6) — strictly ONLY for MUNICIPAL/STATE/COLLECTIVE!
        boolean commPublic = nationId != null && "COMMUNISM".equals(normIdeo) && type.isPublicOrCollective();

        double enterpriseYieldDelta = 0.0;
        if (commPublic) {
            double targetFinalYield = AgricultureConfig.communistPublicHarvestYield(); // +0.35
            enterpriseYieldDelta = round4(targetFinalYield - baseIdeoYield);
        }

        double enterpriseNpcDelta = 0.0;
        if (commPublic) {
            double targetNpc = AgricultureConfig.communistPublicNpcEfficiency(); // +0.30
            enterpriseNpcDelta = round4(targetNpc - baseIdeoNpc);
        }

        double enterpriseLivestockDelta = 0.0;

        // 4. Caps (with admin overrides)
        double capCrop = overrides != null && overrides.maxCropGrowthCapOverride != null
                ? overrides.maxCropGrowthCapOverride : AgricultureConfig.maxCropGrowthCap();
        double capYield = overrides != null && overrides.maxHarvestYieldCapOverride != null
                ? overrides.maxHarvestYieldCapOverride : AgricultureConfig.maxHarvestYieldCap();
        double capLive = overrides != null && overrides.maxLivestockCapOverride != null
                ? overrides.maxLivestockCapOverride : AgricultureConfig.maxLivestockCap();
        double capNpc = overrides != null && overrides.maxNpcFarmerCapOverride != null
                ? overrides.maxNpcFarmerCapOverride : AgricultureConfig.maxNpcFarmerCap();
        double capMach = overrides != null && overrides.maxMachineryCapOverride != null
                ? overrides.maxMachineryCapOverride : AgricultureConfig.maxMachineryEfficiencyCap();
        double capFuel = overrides != null && overrides.maxFuelReductionCapOverride != null
                ? overrides.maxFuelReductionCapOverride : AgricultureConfig.maxFuelReductionCap();
        double capTotal = overrides != null && overrides.maxTotalMultiplierOverride != null
                ? overrides.maxTotalMultiplierOverride : AgricultureConfig.maxTotalEffectiveMultiplier();

        double finalCrop = clamp(baseIdeoCrop + enterpriseCropDelta + polCrop, -0.50, capCrop);
        double finalYield = clamp(baseIdeoYield + enterpriseYieldDelta + polYield, -0.40, capYield);
        double finalLivestock = clamp(baseIdeoLivestock + enterpriseLivestockDelta + polLivestock, -0.40, capLive);
        double finalNpc = clamp(baseIdeoNpc + enterpriseNpcDelta + polNpc, -0.40, capNpc);

        // 5. Machinery, Fuel, Breeding Cooldown, Construction/Irrigation/Export Costs, Municipal Storage Capacity
        double machBase = nationId == null ? 0.0 : readTotal(natMods, def, ModifierType.AGRICULTURAL_MACHINERY_EFFICIENCY);
        double machEnterprise = commPublic ? AgricultureConfig.communistPublicMachineryEfficiency() : 0.0; // +20%
        double machInfra = infraLv * 0.04; // Upgraded enterprise infrastructure improves machine throughput modestly
        double machineryEff = clamp(machBase + machEnterprise + machInfra, -0.35, capMach);

        double fuelBase = nationId == null ? 0.0 : readTotal(natMods, def, ModifierType.AGRICULTURAL_FUEL_CONSUMPTION);
        double fuelEnterprise = commPublic ? AgricultureConfig.communistPublicFuelDelta() : 0.0; // -10%
        double fuelDelta = clamp(fuelBase + fuelEnterprise, -capFuel, 0.40);

        double breedingDelta = nationId == null ? 0.0 : clamp(readTotal(natMods, def, ModifierType.ANIMAL_BREEDING_COOLDOWN), -0.40, 0.40);

        double infraCostBase = nationId == null ? 0.0 : readTotal(natMods, def, ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST);
        double infraCostEnterprise = commPublic ? AgricultureConfig.communistPublicInfraCostDelta() : 0.0; // -15%
        double infraCostDelta = clamp(infraCostBase + infraCostEnterprise, -0.45, 0.50);

        double irrigCostDelta = nationId == null ? 0.0 : clamp(readTotal(natMods, def, ModifierType.IRRIGATION_INFRASTRUCTURE_COST), -0.45, 0.50);
        double exportAdminDelta = nationId == null ? 0.0 : clamp(readTotal(natMods, def, ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST), -0.35, 0.40);
        double muniStorageBonus = commPublic ? AgricultureConfig.communistMunicipalStorageBonus() : 0.0; // +20%

        // 6. Enterprise Infrastructure & Irrigation Growth Bonus (distinct from national modifier!)
        double infraGrowth = round4(
                Math.max(0, infraLv) * AgricultureConfig.infraGrowthPerLevel()
                        + Math.max(0, irrigLv) * AgricultureConfig.irrigationGrowthPerLevel()
        );
        double nonClimateMult = round4(Math.max(0.10, Math.min(capTotal, (1.0 + finalCrop) * (1.0 + infraGrowth))));

        return new NationalFarmProfile(
                true, "",
                parcelId, parcelKind, isQuarter,
                townId, townName, nationId, nationName, legalOwnerId,
                enterpriseId, enterpriseName, type,
                normIdeo, agriPolicyId,
                infraLv, irrigLv,
                round4(baseIdeoCrop), round4(enterpriseCropDelta), round4(polCrop), round4(finalCrop),
                round4(baseIdeoYield), round4(enterpriseYieldDelta), round4(polYield), round4(finalYield),
                round4(baseIdeoLivestock), round4(enterpriseLivestockDelta), round4(polLivestock), round4(finalLivestock),
                round4(baseIdeoNpc), round4(enterpriseNpcDelta), round4(polNpc), round4(finalNpc),
                round4(machineryEff), round4(fuelDelta), round4(breedingDelta),
                round4(infraCostDelta), round4(irrigCostDelta), round4(exportAdminDelta), round4(muniStorageBonus),
                infraGrowth, nonClimateMult
        );
    }

    /** Returns the town's municipal food storage capacity multiplier (+20% for Communism public/collective nations). */
    public static double municipalFoodStorageCapacityMultiplier(WorldRegistry data, UUID townId) {
        if (data == null || townId == null || !AgricultureConfig.enabled()) return 1.0;
        Nation nat = data.getTownNation(townId).orElse(null);
        if (nat == null) return 1.0;
        String ideo = data.politics.stateIdeology(nat.id());
        if ("COMMUNISM".equalsIgnoreCase(ideo)) {
            return 1.0 + AgricultureConfig.communistMunicipalStorageBonus();
        }
        return 1.0;
    }

    private static double readIdeologyContribution(@Nullable ComputedNationalModifiers natMods, @Nullable IdeologyDefinition def, ModifierType mt) {
        if (natMods != null) {
            double sum = 0.0;
            for (var c : natMods.contributions()) {
                if (c.type() == mt && "IDEOLOGY".equals(c.category())) {
                    sum += c.value();
                }
            }
            return sum;
        }
        return def == null ? 0.0 : def.modifier(mt);
    }

    private static double readNonIdeologyContribution(@Nullable ComputedNationalModifiers natMods, ModifierType mt) {
        if (natMods == null) return 0.0;
        double sum = 0.0;
        for (var c : natMods.contributions()) {
            if (c.type() == mt && !"IDEOLOGY".equals(c.category())) {
                sum += c.value();
            }
        }
        return sum;
    }

    private static double readTotal(@Nullable ComputedNationalModifiers natMods, @Nullable IdeologyDefinition def, ModifierType mt) {
        if (natMods != null) return natMods.value(mt);
        return def == null ? 0.0 : def.modifier(mt);
    }

    private static double clamp(double v, double lo, double hi) {
        if (!Double.isFinite(v)) return 0.0;
        return Math.max(lo, Math.min(hi, v));
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
