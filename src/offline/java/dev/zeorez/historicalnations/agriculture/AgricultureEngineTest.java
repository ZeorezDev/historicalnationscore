package dev.zeorez.historicalnations.agriculture;

import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.NationalFarmProfile;
import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.ideology.IdeologyRegistry;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalPolicyCatalog;

import java.util.*;

/**
 * Offline deterministic unit & balancing verification suite for Agrarianism,
 * Agricultural Ideology Modifiers, Enterprise Matrix, Communist Public/Collective Specialization,
 * Agrarianism Specialization & Industrial Trade-offs, HNS Climate Formula, and Fractional Yield Accumulator.
 *
 * Runs inside Gradle {@code check} without needing a live Minecraft world.
 */
public final class AgricultureEngineTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("AgricultureEngineTest failed: " + msg);
    }

    private static void approx(double actual, double expected, String label) {
        if (Math.abs(actual - expected) > 1e-4) {
            throw new AssertionError("AgricultureEngineTest mismatch [" + label + "]: expected " + expected + ", got " + actual);
        }
    }

    public static void main(String[] args) {
        IdeologyRegistry.ReloadReport rep = IdeologyRegistry.reload(null);
        check(rep.ok(), "IdeologyRegistry reload failed: " + rep.errors());

        // 1. Verify Agrarianism definition & balancing trade-offs (Sections 1, 2, 7)
        IdeologyDefinition agr = IdeologyRegistry.getExact("AGRARIANISM");
        check(agr != null, "AGRARIANISM ideology missing");
        approx(agr.modifier(ModifierType.AGRICULTURAL_CROP_GROWTH), 0.30, "Agrarianism crop growth");
        approx(agr.modifier(ModifierType.AGRICULTURAL_HARVEST_YIELD), 0.25, "Agrarianism harvest yield");
        approx(agr.modifier(ModifierType.LIVESTOCK_PRODUCTIVITY), 0.30, "Agrarianism livestock");
        approx(agr.modifier(ModifierType.NPC_FARMER_EFFICIENCY), 0.25, "Agrarianism NPC farmer");
        approx(agr.modifier(ModifierType.ANIMAL_BREEDING_COOLDOWN), -0.20, "Agrarianism breeding cooldown");
        approx(agr.modifier(ModifierType.AGRICULTURAL_FUEL_CONSUMPTION), -0.15, "Agrarianism fuel");
        approx(agr.modifier(ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST), -0.20, "Agrarianism infra cost");
        approx(agr.modifier(ModifierType.IRRIGATION_INFRASTRUCTURE_COST), -0.15, "Agrarianism irrigation cost");
        approx(agr.modifier(ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST), -0.15, "Agrarianism export admin cost");
        approx(agr.modifier(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY), -0.10, "Agrarianism heavy industry trade-off");
        approx(agr.modifier(ModifierType.MILITARY_INDUSTRIAL_EFFICIENCY), -0.10, "Agrarianism military industry trade-off");
        approx(agr.modifier(ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST), 0.10, "Agrarianism heavy industry cost trade-off");

        // 2. Verify ALL 10 Ideologies base agricultural modifiers (Section 2 exact table)
        Object[][] baseTable = {
                {"AGRARIANISM",      0.30, 0.25, 0.30, 0.25},
                {"COMMUNISM",        0.25, 0.25, 0.20, 0.30},
                {"SOCIALISM",        0.15, 0.15, 0.15, 0.15},
                {"SOCIAL_DEMOCRACY", 0.10, 0.10, 0.10, 0.10},
                {"CONSERVATISM",     0.10, 0.10, 0.15, 0.05},
                {"LIBERALISM",       0.05, 0.10, 0.05, 0.05},
                {"NATIONALISM",      0.10, 0.10, 0.05, 0.05},
                {"MONARCHISM",       0.05, 0.10, 0.10, 0.05},
                {"FASCISM",          0.05, 0.05, 0.05, 0.10},
                {"NON_ALIGNED",      0.00, 0.00, 0.00, 0.00}
        };
        for (Object[] row : baseTable) {
            String id = (String) row[0];
            IdeologyDefinition d = IdeologyRegistry.getExact(id);
            check(d != null, "Missing ideology: " + id);
            approx(d.modifier(ModifierType.AGRICULTURAL_CROP_GROWTH), (Double) row[1], id + " crop");
            approx(d.modifier(ModifierType.AGRICULTURAL_HARVEST_YIELD), (Double) row[2], id + " yield");
            approx(d.modifier(ModifierType.LIVESTOCK_PRODUCTIVITY), (Double) row[3], id + " livestock");
            approx(d.modifier(ModifierType.NPC_FARMER_EFFICIENCY), (Double) row[4], id + " npc");
        }

        // 3. Verify ALL 10 x 4 Ideology x Enterprise FINAL Crop Growth Matrix (Section 5 — NOT double-stacked!)
        Object[][] matrix = {
                {"COMMUNISM",        0.25, 0.35, 0.35, 0.35},
                {"AGRARIANISM",      0.30, 0.30, 0.30, 0.30},
                {"SOCIALISM",        0.15, 0.20, 0.20, 0.25},
                {"SOCIAL_DEMOCRACY", 0.10, 0.15, 0.15, 0.15},
                {"CONSERVATISM",     0.15, 0.10, 0.10, 0.10},
                {"LIBERALISM",       0.15, 0.05, 0.05, 0.05},
                {"NATIONALISM",      0.10, 0.10, 0.10, 0.10},
                {"MONARCHISM",       0.05, 0.05, 0.05, 0.05},
                {"FASCISM",          0.05, 0.05, 0.05, 0.05},
                {"NON_ALIGNED",      0.00, 0.00, 0.00, 0.00}
        };
        UUID fakeNation = UUID.randomUUID();
        UUID fakeTown = UUID.randomUUID();
        UUID fakeParcel = UUID.randomUUID();
        FarmEnterpriseType[] types = {
                FarmEnterpriseType.PRIVATE_FARM, FarmEnterpriseType.MUNICIPAL_FARM,
                FarmEnterpriseType.STATE_FARM, FarmEnterpriseType.COLLECTIVE_FARM
        };
        for (Object[] row : matrix) {
            String ideo = (String) row[0];
            for (int i = 0; i < types.length; i++) {
                double expected = (Double) row[i + 1];
                NationalFarmProfile prof = AgricultureModifierEngine.computePureProfile(
                        fakeParcel, "FARM", false, fakeTown, "T", fakeNation, "N",
                        null, null, null, types[i], ideo, "FLEXIBLE_AGRICULTURAL_POLICIES",
                        null, null, 0, 0
                );
                approx(prof.finalNationalCropGrowth(), expected, ideo + " x " + types[i] + " finalCrop");
                approx(prof.ideologyCropGrowth() + prof.enterpriseCropGrowthDelta(), expected,
                        ideo + " x " + types[i] + " breakdown sum");
            }
        }

        // 4. Verify Communist Public/Collective vs Private Farm Specialization (Section 6)
        for (FarmEnterpriseType pubType : List.of(FarmEnterpriseType.MUNICIPAL_FARM, FarmEnterpriseType.STATE_FARM, FarmEnterpriseType.COLLECTIVE_FARM)) {
            NationalFarmProfile cp = AgricultureModifierEngine.computePureProfile(
                    fakeParcel, "FARM", false, fakeTown, "T", fakeNation, "N",
                    null, null, null, pubType, "COMMUNISM", "FLEXIBLE_AGRICULTURAL_POLICIES", null, null, 0, 0);
            approx(cp.finalNationalCropGrowth(), 0.35, "Communism " + pubType + " crop");
            approx(cp.finalHarvestYield(), 0.35, "Communism " + pubType + " yield");
            approx(cp.finalNpcFarmer(), 0.30, "Communism " + pubType + " npc");
            approx(cp.machineryEfficiency(), 0.20, "Communism " + pubType + " machinery");
            approx(cp.agriInfraCostDelta(), -0.15, "Communism " + pubType + " infra cost");
            approx(cp.fuelConsumptionDelta(), -0.10, "Communism " + pubType + " fuel");
            approx(cp.municipalStorageCapacityBonus(), 0.20, "Communism " + pubType + " storage cap");
        }
        // Private farm in Communist nation MUST NOT receive public/collective bonuses!
        NationalFarmProfile commPriv = AgricultureModifierEngine.computePureProfile(
                fakeParcel, "FARM", false, fakeTown, "T", fakeNation, "N",
                UUID.randomUUID(), null, null, FarmEnterpriseType.PRIVATE_FARM, "COMMUNISM",
                "FLEXIBLE_AGRICULTURAL_POLICIES", null, null, 0, 0);
        approx(commPriv.finalNationalCropGrowth(), 0.25, "Communism PRIVATE crop");
        approx(commPriv.finalHarvestYield(), 0.25, "Communism PRIVATE yield");
        approx(commPriv.machineryEfficiency(), 0.00, "Communism PRIVATE machinery must be 0");
        approx(commPriv.fuelConsumptionDelta(), 0.00, "Communism PRIVATE fuel must be 0");
        approx(commPriv.municipalStorageCapacityBonus(), 0.00, "Communism PRIVATE storage must be 0");

        // 5. Verify HNS Climate Formula & Section 10 Worked Example (1.35 * 1.00 * 1.20 = 1.62) + Absolute Zero Climate Restriction!
        double worked = AgricultureModifierEngine.computeEffectiveGrowthFormula(1.0, 1.0, false, 0.35, 0.20, 2.25);
        approx(worked, 1.62, "Section 10 worked example (Communist collective +35% * 1.0 climate * +20% infra = 1.62)");
        double frostBlocked = AgricultureModifierEngine.computeEffectiveGrowthFormula(1.0, 0.0, true, 0.35, 0.20, 2.25);
        approx(frostBlocked, 0.0, "Absolute climate restriction MUST remain strictly 0.0 regardless of bonuses");
        double capped = AgricultureModifierEngine.computeEffectiveGrowthFormula(1.0, 1.5, false, 0.65, 0.50, 2.25);
        approx(capped, 2.25, "Total effective multiplier MUST respect configured max cap");

        // 6. Verify 10 Ideology-Specific Agricultural Policy Presets (Section 15)
        List<PolicyOption> agriPols = NationalPolicyCatalog.optionsFor(PolicyDomain.AGRICULTURAL_POLICY);
        check(agriPols.size() == 10, "Expected 10 Agricultural Policy presets, got " + agriPols.size());

        // 7. Verify Deterministic Fractional Yield Accumulator (+35% over 100 harvests == exactly 35 bonus items!)
        AgricultureBook book = new AgricultureBook(null);
        int bonusSum = 0;
        for (int i = 0; i < 100; i++) {
            bonusSum += book.accumulateBonusDrops("ent1|minecraft:wheat", 0.35);
        }
        check(bonusSum == 35, "Expected exactly 35 bonus wheat over 100 harvests at +35%, got " + bonusSum);

        // 8. Verify Admin Matrix & Cap Overrides
        AgricultureAdminOverrides ov = new AgricultureAdminOverrides();
        ov.cropMatrixOverrides.put(AgricultureAdminOverrides.matrixKey("LIBERALISM", FarmEnterpriseType.PRIVATE_FARM), 0.22);
        ov.maxCropGrowthCapOverride = 0.20;
        NationalFarmProfile cappedOv = AgricultureModifierEngine.computePureProfile(
                fakeParcel, "FARM", false, fakeTown, "T", fakeNation, "N",
                null, null, null, FarmEnterpriseType.PRIVATE_FARM, "LIBERALISM",
                "FLEXIBLE_AGRICULTURAL_POLICIES", null, ov, 0, 0);
        approx(cappedOv.finalNationalCropGrowth(), 0.20, "Admin cap override clamps matrix override cleanly");

        // 9. Verify FarmEnterprise NBT Save/Load Roundtrip
        FarmEnterprise ent = new FarmEnterprise();
        ent.name = "Volga Collective #1";
        ent.type = FarmEnterpriseType.COLLECTIVE_FARM;
        ent.townId = fakeTown;
        ent.nationId = fakeNation;
        ent.ownerId = UUID.randomUUID();
        ent.parcelIds.add(fakeParcel);
        ent.infrastructureLevel = 2;
        ent.irrigationLevel = 1;
        ent.recordCropHarvest(10L, "minecraft:wheat", 15, 4, HarvestSource.CREATE);
        ent.recordLivestockOutput(10L, "milk", 2);
        FarmEnterprise loaded = FarmEnterprise.load(ent.save());
        check(loaded != null && loaded.name.equals(ent.name) && loaded.type == FarmEnterpriseType.COLLECTIVE_FARM
                && loaded.totalCropsHarvested == 15 && loaded.totalBonusYieldItems == 4
                && loaded.totalLivestockOutputs == 2 && loaded.infrastructureLevel == 2 && loaded.irrigationLevel == 1,
                "FarmEnterprise NBT roundtrip integrity");

        System.out.println("AgricultureEngineTest PASS (Agrarianism, all 10x4 matrices, Communist specialization, HNS 1.62x & frost=0, 10 policies, fractional yield & NBT verified)");
    }
}
