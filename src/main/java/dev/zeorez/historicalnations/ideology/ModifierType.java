package dev.zeorez.historicalnations.ideology;

import java.util.Locale;

/**
 * Strongly-typed, bounded national gameplay modifier categories for Historical Nations Core.
 *
 * Every modifier explicitly declares its safety bounds, sign semantics ({@code lowerIsBetter}),
 * and whether its gameplay integration exists directly inside HNC core ({@code coreIntegrated})
 * versus requiring a companion mod consumer via {@link dev.zeorez.historicalnations.api.NationalModifierApi}.
 */
public enum ModifierType {
    INDUSTRIAL_PRODUCTION_EFFICIENCY(
            "industrialProductionEfficiency", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.industrial_production_efficiency",
            "hn.ideology.mod.hook.industrial_production"
    ),
    PUBLIC_FACTORY_EFFICIENCY(
            "publicFactoryEfficiency", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.public_factory_efficiency",
            "hn.ideology.mod.hook.public_factory"
    ),
    PRIVATE_FACTORY_EFFICIENCY(
            "privateFactoryEfficiency", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.private_factory_efficiency",
            "hn.ideology.mod.hook.private_factory"
    ),
    CONSTRUCTION_EFFICIENCY(
            "constructionEfficiency", -0.35, 0.35, true, false, true,
            "hn.ideology.mod.construction_efficiency",
            "hn.ideology.mod.hook.construction"
    ),
    AGRICULTURAL_PRODUCTIVITY(
            "agriculturalProductivity", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.agricultural_productivity",
            "hn.ideology.mod.hook.agriculture"
    ),
    TAX_COLLECTION_EFFICIENCY(
            "taxCollectionEfficiency", -0.35, 0.35, true, false, true,
            "hn.ideology.mod.tax_collection_efficiency",
            "hn.ideology.mod.hook.tax_collection"
    ),
    GOVERNMENT_EXPENDITURE(
            "governmentExpenditure", -0.35, 0.50, true, true, true,
            "hn.ideology.mod.government_expenditure",
            "hn.ideology.mod.hook.government_expenditure"
    ),
    ADMINISTRATIVE_COSTS(
            "administrativeCosts", -0.35, 0.50, true, true, true,
            "hn.ideology.mod.administrative_costs",
            "hn.ideology.mod.hook.administrative_costs"
    ),
    CITIZEN_SATISFACTION(
            "citizenSatisfaction", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.citizen_satisfaction",
            "hn.ideology.mod.hook.citizen_satisfaction"
    ),
    IMMIGRATION_ATTRACTIVENESS(
            "immigrationAttractiveness", -0.40, 0.45, true, false, true,
            "hn.ideology.mod.immigration_attractiveness",
            "hn.ideology.mod.hook.immigration"
    ),
    NATIONAL_STABILITY(
            "nationalStability", -30.0, 30.0, false, false, true,
            "hn.ideology.mod.national_stability",
            "hn.ideology.mod.hook.stability"
    ),
    POLITICAL_LEGITIMACY(
            "politicalLegitimacy", -30.0, 30.0, false, false, true,
            "hn.ideology.mod.political_legitimacy",
            "hn.ideology.mod.hook.legitimacy"
    ),
    TRADE_EFFICIENCY(
            "tradeEfficiency", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.trade_efficiency",
            "hn.ideology.mod.hook.trade"
    ),
    INFRASTRUCTURE_MAINTENANCE(
            "infrastructureMaintenance", -0.35, 0.50, true, true, true,
            "hn.ideology.mod.infrastructure_maintenance",
            "hn.ideology.mod.hook.infrastructure"
    ),
    MILITARY_RECRUITMENT_CAPACITY(
            "militaryRecruitmentCapacity", -0.35, 0.40, true, false, true,
            "hn.ideology.mod.military_recruitment_capacity",
            "hn.ideology.mod.hook.military_recruitment"
    ),
    MILITARY_MAINTENANCE_EXPENDITURE(
            "militaryMaintenanceExpenditure", -0.35, 0.50, true, true, true,
            "hn.ideology.mod.military_maintenance_expenditure",
            "hn.ideology.mod.hook.military_maintenance"
    ),
    DIPLOMATIC_FLEXIBILITY(
            "diplomaticFlexibility", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.diplomatic_flexibility",
            "hn.ideology.mod.hook.diplomacy"
    ),
    RESEARCH_TECHNOLOGY_DEVELOPMENT(
            "researchTechnologyDevelopment", -0.35, 0.35, true, false, false,
            "hn.ideology.mod.research_technology_development",
            "hn.ideology.mod.hook.research_api"
    ),
    POLITICAL_REFORM_DURATION(
            "politicalReformDuration", -0.40, 0.60, true, true, true,
            "hn.ideology.mod.political_reform_duration",
            "hn.ideology.mod.hook.reform_duration"
    ),
    AGRICULTURAL_CROP_GROWTH(
            "agriculturalCropGrowth", -0.50, 0.65, true, false, true,
            "hn.ideology.mod.agricultural_crop_growth",
            "hn.ideology.mod.hook.agricultural_crop_growth"
    ),
    AGRICULTURAL_HARVEST_YIELD(
            "agriculturalHarvestYield", -0.40, 0.50, true, false, true,
            "hn.ideology.mod.agricultural_harvest_yield",
            "hn.ideology.mod.hook.agricultural_harvest_yield"
    ),
    LIVESTOCK_PRODUCTIVITY(
            "livestockProductivity", -0.40, 0.50, true, false, true,
            "hn.ideology.mod.livestock_productivity",
            "hn.ideology.mod.hook.livestock_productivity"
    ),
    NPC_FARMER_EFFICIENCY(
            "npcFarmerEfficiency", -0.40, 0.50, true, false, true,
            "hn.ideology.mod.npc_farmer_efficiency",
            "hn.ideology.mod.hook.npc_farmer_efficiency"
    ),
    AGRICULTURAL_MACHINERY_EFFICIENCY(
            "agriculturalMachineryEfficiency", -0.35, 0.45, true, false, true,
            "hn.ideology.mod.agricultural_machinery_efficiency",
            "hn.ideology.mod.hook.agricultural_machinery_efficiency"
    ),
    AGRICULTURAL_FUEL_CONSUMPTION(
            "agriculturalFuelConsumption", -0.35, 0.40, true, true, true,
            "hn.ideology.mod.agricultural_fuel_consumption",
            "hn.ideology.mod.hook.agricultural_fuel_consumption"
    ),
    AGRICULTURAL_INFRASTRUCTURE_COST(
            "agriculturalInfrastructureCost", -0.40, 0.50, true, true, true,
            "hn.ideology.mod.agricultural_infrastructure_cost",
            "hn.ideology.mod.hook.agricultural_infrastructure_cost"
    ),
    IRRIGATION_INFRASTRUCTURE_COST(
            "irrigationInfrastructureCost", -0.40, 0.50, true, true, true,
            "hn.ideology.mod.irrigation_infrastructure_cost",
            "hn.ideology.mod.hook.irrigation_infrastructure_cost"
    ),
    ANIMAL_BREEDING_COOLDOWN(
            "animalBreedingCooldown", -0.40, 0.40, true, true, true,
            "hn.ideology.mod.animal_breeding_cooldown",
            "hn.ideology.mod.hook.animal_breeding_cooldown"
    ),
    AGRICULTURAL_EXPORT_ADMIN_COST(
            "agriculturalExportAdminCost", -0.35, 0.40, true, true, true,
            "hn.ideology.mod.agricultural_export_admin_cost",
            "hn.ideology.mod.hook.agricultural_export_admin_cost"
    ),
    MILITARY_INDUSTRIAL_EFFICIENCY(
            "militaryIndustrialEfficiency", -0.40, 0.40, true, false, true,
            "hn.ideology.mod.military_industrial_efficiency",
            "hn.ideology.mod.hook.military_industrial_efficiency"
    ),
    HEAVY_INDUSTRIAL_CONSTRUCTION_COST(
            "heavyIndustrialConstructionCost", -0.35, 0.45, true, true, true,
            "hn.ideology.mod.heavy_industrial_construction_cost",
            "hn.ideology.mod.hook.heavy_industrial_construction_cost"
    );

    public boolean isAgriculturalModifier() {
        return switch (this) {
            case AGRICULTURAL_PRODUCTIVITY,
                 AGRICULTURAL_CROP_GROWTH,
                 AGRICULTURAL_HARVEST_YIELD,
                 LIVESTOCK_PRODUCTIVITY,
                 NPC_FARMER_EFFICIENCY,
                 AGRICULTURAL_MACHINERY_EFFICIENCY,
                 AGRICULTURAL_FUEL_CONSUMPTION,
                 AGRICULTURAL_INFRASTRUCTURE_COST,
                 IRRIGATION_INFRASTRUCTURE_COST,
                 ANIMAL_BREEDING_COOLDOWN,
                 AGRICULTURAL_EXPORT_ADMIN_COST -> true;
            default -> false;
        };
    }

    public final String jsonKey;
    public final double minBound;
    public final double maxBound;
    public final boolean percentage;
    public final boolean lowerIsBetter;
    public final boolean coreIntegrated;
    public final String titleKey;
    public final String hookKey;

    ModifierType(
            String jsonKey,
            double minBound,
            double maxBound,
            boolean percentage,
            boolean lowerIsBetter,
            boolean coreIntegrated,
            String titleKey,
            String hookKey
    ) {
        this.jsonKey = jsonKey;
        this.minBound = minBound;
        this.maxBound = maxBound;
        this.percentage = percentage;
        this.lowerIsBetter = lowerIsBetter;
        this.coreIntegrated = coreIntegrated;
        this.titleKey = titleKey;
        this.hookKey = hookKey;
    }

    public double clamp(double value) {
        if (!Double.isFinite(value)) return 0.0;
        return Math.max(minBound, Math.min(maxBound, value));
    }

    public boolean isBeneficial(double value) {
        if (Math.abs(value) < 1e-6) return true;
        return lowerIsBetter ? value < 0.0 : value > 0.0;
    }

    public String formatSigned(double value) {
        if (Math.abs(value) < 1e-6) return percentage ? "0%" : "0";
        if (percentage) {
            double pct = value * 100.0;
            if (Math.abs(pct - Math.rint(pct)) < 0.05) {
                return String.format(Locale.ROOT, "%+.0f%%", pct);
            }
            return String.format(Locale.ROOT, "%+.1f%%", pct);
        }
        if (Math.abs(value - Math.rint(value)) < 0.05) {
            return String.format(Locale.ROOT, "%+.0f", value);
        }
        return String.format(Locale.ROOT, "%+.1f", value);
    }

    public static ModifierType parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim();
        for (ModifierType t : values()) {
            if (t.name().equalsIgnoreCase(clean) || t.jsonKey.equalsIgnoreCase(clean)) {
                return t;
            }
        }
        return null;
    }
}
