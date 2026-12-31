package dev.zeorez.historicalnations.core;

import com.electronwill.nightconfig.core.CommentedConfig;
import dev.zeorez.historicalnations.TerritoryConfig;

import java.util.ArrayList;
import java.util.UUID;

/** Offline regression: town development level claim limit defaults, scaling, clamping, config binding, and registry lookup. */
public final class TownClaimLimitTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // 1. Unloaded spec defaults and clamping
        check(!TerritoryConfig.SPEC.isLoaded(), "spec starts unloaded in offline test");
        int l1 = TerritoryConfig.claimLimitForLevel(1);
        int l2 = TerritoryConfig.claimLimitForLevel(2);
        int l3 = TerritoryConfig.claimLimitForLevel(3);
        int l4 = TerritoryConfig.claimLimitForLevel(4);
        int l5 = TerritoryConfig.claimLimitForLevel(5);
        check(l1 == 16 && l2 == 64 && l3 == 256 && l4 == 768 && l5 == 5000,
                "expected defaults 16/64/256/768/5000, got " + l1 + "/" + l2 + "/" + l3 + "/" + l4 + "/" + l5);
        check(l1 < l2 && l2 < l3 && l3 < l4 && l4 < l5, "strictly increasing claim limits across town levels");
        check(l5 >= l1 * 100 && l5 >= l4 * 5, "metropolis must dwarf starting level and city tier");
        check(TerritoryConfig.claimLimitForLevel(0) == l1 && TerritoryConfig.claimLimitForLevel(-3) == l1, "clamp low levels to 1");
        check(TerritoryConfig.claimLimitForLevel(6) == l5 && TerritoryConfig.claimLimitForLevel(99) == l5, "clamp high levels to 5");
        check(TerritoryConfig.maxTownClaimLimit() == l5, "maxTownClaimLimit returns metropolis default");

        // 2. Loaded ForgeConfigSpec responds to configured values and overrides
        CommentedConfig cfg = CommentedConfig.inMemory();
        TerritoryConfig.SPEC.correct(cfg);
        TerritoryConfig.SPEC.setConfig(cfg);
        check(TerritoryConfig.SPEC.isLoaded(), "spec loaded");
        check(TerritoryConfig.CLAIM_LIMIT_LEVEL_1.get() == 16, "config level 1 default");
        check(TerritoryConfig.CLAIM_LIMIT_LEVEL_2.get() == 64, "config level 2 default");
        check(TerritoryConfig.CLAIM_LIMIT_LEVEL_3.get() == 256, "config level 3 default");
        check(TerritoryConfig.CLAIM_LIMIT_LEVEL_4.get() == 768, "config level 4 default");
        check(TerritoryConfig.CLAIM_LIMIT_LEVEL_5.get() == 5000, "config level 5 default");
        check(TerritoryConfig.claimLimitOption(1) == TerritoryConfig.CLAIM_LIMIT_LEVEL_1, "option 1");
        check(TerritoryConfig.claimLimitOption(5) == TerritoryConfig.CLAIM_LIMIT_LEVEL_5, "option 5");

        // Legacy maxChunksPerTown does NOT cap higher levels
        TerritoryConfig.LIMIT.set(10);
        check(TerritoryConfig.claimLimitForLevel(5) == 5000, "legacy maxChunksPerTown must not cap metropolis");
        check(TerritoryConfig.claimLimitForLevel(1) == 16, "legacy maxChunksPerTown must not override level 1");

        // 3. WorldRegistry townLevel / townClaimLimit resolution across unevaluated, upgraded, and downgraded towns
        WorldRegistry registry = new WorldRegistry();
        UUID townId = UUID.randomUUID();
        UUID reviewer = UUID.randomUUID();
        check(registry.townLevel(townId) == 1, "unevaluated town defaults to level 1");
        check(registry.townClaimLimit(townId) == 16, "unevaluated town gets level 1 limit (16)");

        var history = registry.evaluations.computeIfAbsent(townId, k -> new ArrayList<>());
        int[] expected = {16, 64, 256, 768, 5000};
        for (int lvl = 1; lvl <= 5; lvl++) {
            history.add(new CityEvaluation(reviewer, System.currentTimeMillis(),
                    new CityEvaluation.Draft(20, 15, 15, 15, 8, lvl, 4, "", "", "Level " + lvl)));
            check(registry.townLevel(townId) == lvl, "registry level " + lvl);
            check(registry.townClaimLimit(townId) == expected[lvl - 1],
                    "registry claim limit for level " + lvl + " expected " + expected[lvl - 1] + " got " + registry.townClaimLimit(townId));
        }

        // Downgrading updates the effective limit immediately
        history.add(new CityEvaluation(reviewer, System.currentTimeMillis(),
                new CityEvaluation.Draft(10, 10, 10, 10, 5, 2, 3, "", "", "Downgraded to Village")));
        check(registry.townLevel(townId) == 2 && registry.townClaimLimit(townId) == 64, "downgrade updates limit to village (64)");

        // Custom config values take effect immediately
        TerritoryConfig.CLAIM_LIMIT_LEVEL_5.set(8000);
        history.add(new CityEvaluation(reviewer, System.currentTimeMillis(),
                new CityEvaluation.Draft(30, 20, 20, 20, 10, 5, 5, "", "", "Metropolis")));
        check(registry.townClaimLimit(townId) == 8000 && TerritoryConfig.maxTownClaimLimit() == 8000,
                "custom metropolis config override takes effect");

        // 4. OPAC town claim bonus calculation (mayor capacity, downgrade protection, non-mayor, toggle)
        UUID mayor = UUID.randomUUID();
        UUID citizen = UUID.randomUUID();
        UUID townId2 = UUID.randomUUID();
        var town = new dev.zeorez.historicalnations.api.Town(townId2, "Karabaglar", mayor);
        registry.towns.put(townId2, town);
        registry.playerTowns.put(mayor, townId2);
        check(TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.get(), "auto OPAC town capacity enabled by default");
        check(registry.opacTownClaimBonus(mayor) == 16, "level 1 mayor gets 16 OPAC town capacity");
        check(registry.opacTownClaimBonus(citizen) == 0, "non-mayor without town claims gets 0 bonus");

        var tHistory = registry.evaluations.computeIfAbsent(town.id(), k -> new ArrayList<>());
        tHistory.add(new CityEvaluation(reviewer, System.currentTimeMillis(),
                new CityEvaluation.Draft(30, 20, 20, 20, 10, 5, 5, "", "", "Metropolis")));
        check(registry.opacTownClaimBonus(mayor) == 8000, "metropolis mayor gets full metropolis OPAC capacity");

        var dim = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
        for (int i = 0; i < 600; i++) {
            registry.territories.put(new Territory.Location(dim, i, 0), new Territory(town.id(), mayor, 1, 1));
        }
        registry.ownedTerritoryCounts = null;
        check(registry.ownedTerritoryCount(mayor) == 600, "ownedTerritoryCount tracks 600 linked chunks");

        // Downgrading below owned chunks keeps OPAC bonus at owned count (600) so OPAC protection never disables
        tHistory.add(new CityEvaluation(reviewer, System.currentTimeMillis(),
                new CityEvaluation.Draft(10, 10, 10, 10, 5, 1, 2, "", "", "Downgraded")));
        check(registry.townClaimLimit(town.id()) == 16, "downgraded HNC limit is 16");
        check(registry.opacTownClaimBonus(mayor) == 600, "downgraded mayor keeps OPAC bonus >= existing 600 chunks");

        // Disabling config option returns 0 bonus
        TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.set(false);
        check(registry.opacTownClaimBonus(mayor) == 0, "disabled auto OPAC town capacity returns 0");

        System.out.println("PASS town level claim limits (16/64/256/768/5000), OPAC capacity expansion, clamping, config overrides, and registry resolution");
    }
}
