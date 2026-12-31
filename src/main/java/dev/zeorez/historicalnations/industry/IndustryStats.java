package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Factory;
import dev.zeorez.historicalnations.industry.FactoryRegistry.FactoryStatus;
import dev.zeorez.historicalnations.industry.FactoryRegistry.MachineRecord;
import dev.zeorez.historicalnations.industry.FactoryRegistry.MachineState;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Sector;

import java.util.*;

/**
 * Authoritative Town & Nation industrial statistics aggregator and transparent
 * diminishing-returns Industrial Power calculator (v12.7.0).
 *
 * Industrial Power is strictly NOT raw machine spam and NOT real GDP:
 *   Power = (ActiveFactories * 25)
 *         + DiminishingVerifiedProduction7d
 *         + (ActiveDistinctSectors * 20)
 *         + (min(OperationalMachines, ActiveFactories * 16) * 1.5)
 *
 * Reversible compression/unpacking recipes (block <-> ingot <-> nugget) are weighted at 0.15x,
 * and every recipe ID enters logarithmic diminishing returns past the configured daily threshold.
 */
public final class IndustryStats {
    public record TownSummary(
            UUID townId,
            int registeredFactories,
            int activeFactories,
            int idleFactories,
            int inactiveFactories,
            int suspendedFactories,
            int industrialPlots,
            int industrialQuarters,
            int usedFactoryParcels,
            int registeredMachines,
            int operationalMachines,
            int uniqueWorkforce,
            long production24h,
            long production7d,
            long totalProduction,
            long industrialPower,
            long[] daily7d,
            Map<Sector, Integer> sectorCounts,
            Map<String, Integer> machineCategories
    ) {}

    public record NationSummary(
            UUID nationId,
            int registeredFactories,
            int activeFactories,
            int industrialTerritoryChunks,
            int industrialQuarters,
            int registeredMachines,
            int operationalMachines,
            int uniqueWorkforce,
            long production24h,
            long production7d,
            long totalProduction,
            long industrialPower,
            long[] daily7d,
            Map<Sector, Integer> sectorCounts,
            Map<String, Long> productionByTown7d,
            Map<String, Integer> machineCategories
    ) {}

    private IndustryStats() {}

    public static TownSummary town(WorldRegistry data, UUID townId) {
        List<Factory> list = data.industry.factories.values().stream()
                .filter(f -> f.town.equals(townId))
                .toList();
        int active = 0, idle = 0, inactive = 0, suspended = 0;
        int machines = 0, operational = 0;
        long prod24 = 0, prod7d = 0, prodTotal = 0;
        long[] daily7d = new long[7];
        Set<UUID> workers = new HashSet<>();
        Set<UUID> usedParcels = new HashSet<>();
        Map<Sector, Integer> sectors = new EnumMap<>(Sector.class);
        Map<String, Integer> machineCats = new LinkedHashMap<>();

        for (Factory f : list) {
            FactoryStatus st = f.computeStatus();
            switch (st) {
                case ACTIVE -> active++;
                case IDLE -> idle++;
                case SUSPENDED -> suspended++;
                default -> inactive++;
            }
            sectors.merge(f.sector, 1, Integer::sum);
            workers.addAll(f.staff.keySet());
            if (f.manager != null) workers.add(f.manager);
            usedParcels.addAll(f.land.keySet());

            for (MachineRecord m : f.machines.values()) {
                machines++;
                if (m.state == MachineState.OPERATIONAL) operational++;
                machineCats.merge(shortBlockName(m.blockId), 1, Integer::sum);
            }
            prod24 += f.recent(24);
            prod7d += f.recent(168);
            prodTotal += f.total();
            long[] d = f.dailyProductionLast7Days();
            for (int i = 0; i < 7; i++) daily7d[i] += d[i];
        }

        int indPlots = data.properties.countIndustrialPlots(townId);
        int indQuarters = data.properties.countIndustrialQuarters(townId);
        long power = computeIndustrialPower(data, list);

        return new TownSummary(
                townId, list.size(), active, idle, inactive, suspended,
                indPlots, indQuarters, usedParcels.size(),
                machines, operational, workers.size(),
                prod24, prod7d, prodTotal, power, daily7d, sectors, machineCats
        );
    }

    public static NationSummary nation(WorldRegistry data, UUID nationId) {
        List<Town> memberTowns = data.getNationTowns(nationId);
        Set<UUID> townIds = new HashSet<>();
        int indChunks = 0, indQuarters = 0;
        Map<String, Long> prodByTown = new LinkedHashMap<>();
        for (Town t : memberTowns) {
            townIds.add(t.id());
            indChunks += data.properties.countIndustrialPlots(t.id());
            indQuarters += data.properties.countIndustrialQuarters(t.id());
        }

        List<Factory> list = data.industry.factories.values().stream()
                .filter(f -> townIds.contains(f.town))
                .toList();

        int active = 0, machines = 0, operational = 0;
        long prod24 = 0, prod7d = 0, prodTotal = 0;
        long[] daily7d = new long[7];
        Set<UUID> workers = new HashSet<>();
        Map<Sector, Integer> sectors = new EnumMap<>(Sector.class);
        Map<String, Integer> machineCats = new LinkedHashMap<>();

        for (Factory f : list) {
            if (f.computeStatus() == FactoryStatus.ACTIVE) active++;
            sectors.merge(f.sector, 1, Integer::sum);
            workers.addAll(f.staff.keySet());
            if (f.manager != null) workers.add(f.manager);
            for (MachineRecord m : f.machines.values()) {
                machines++;
                if (m.state == MachineState.OPERATIONAL) operational++;
                machineCats.merge(shortBlockName(m.blockId), 1, Integer::sum);
            }
            long p24 = f.recent(24);
            long p7 = f.recent(168);
            prod24 += p24;
            prod7d += p7;
            prodTotal += f.total();
            if (p7 > 0) {
                String tName = data.getTownById(f.town).map(Town::name).orElse(f.town.toString());
                prodByTown.merge(tName, p7, Long::sum);
            }
            long[] d = f.dailyProductionLast7Days();
            for (int i = 0; i < 7; i++) daily7d[i] += d[i];
        }

        long power = computeIndustrialPower(data, list);
        return new NationSummary(
                nationId, list.size(), active, indChunks, indQuarters,
                machines, operational, workers.size(),
                prod24, prod7d, prodTotal, power, daily7d, sectors, prodByTown, machineCats
        );
    }

    public static long computeIndustrialPower(Collection<Factory> factories) {
        return computeIndustrialPower(null, factories);
    }

    public static long computeIndustrialPower(WorldRegistry data, Collection<Factory> factories) {
        if (factories == null || factories.isEmpty()) return 0L;
        int activeFactories = 0;
        int operationalMachines = 0;
        Set<Sector> activeSectors = EnumSet.noneOf(Sector.class);
        Map<String, Double> recipeTotals7d = new HashMap<>();
        double weightedActivePts = 0.0D;

        for (Factory f : factories) {
            if (f.suspended) continue;
            double effMult = data == null ? 1.0D : dev.zeorez.historicalnations.ideology.NationalGameplayHooks.factoryEfficiencyMultiplier(data, f);
            if (f.computeStatus() == FactoryStatus.ACTIVE) {
                activeFactories++;
                weightedActivePts += 25.0D * effMult;
                activeSectors.add(f.sector);
                for (MachineRecord m : f.machines.values()) {
                    if (m.state == MachineState.OPERATIONAL) operationalMachines++;
                }
            }
            for (var e : f.recentOutputsByRecipe(168).entrySet()) {
                recipeTotals7d.merge(e.getKey(), e.getValue() * effMult, Double::sum);
            }
        }

        if (activeFactories == 0 && recipeTotals7d.isEmpty()) {
            return 0L;
        }

        double activePts = weightedActivePts;
        double diversityPts = activeSectors.size() * 20.0D;
        double infraPts = Math.min(operationalMachines, activeFactories * 16) * 1.5D;

        double threshold7d = Math.max(16L, TerritoryConfig.INDUSTRY_DAILY_RECIPE_DIMINISHING_THRESHOLD.get()) * 7.0D;
        double prodPts = 0.0D;
        for (var e : recipeTotals7d.entrySet()) {
            double qty = e.getValue();
            if (qty <= 0.0D) continue;
            double weight = isReversibleCompressionRecipe(e.getKey()) ? 0.15D : 1.0D;
            double linear = Math.min(qty, threshold7d) * 0.05D;
            double tail = qty > threshold7d ? 25.0D * Math.log1p((qty - threshold7d) / threshold7d) : 0.0D;
            prodPts += (linear + tail) * weight;
        }

        return Math.round(activePts + diversityPts + infraPts + prodPts);
    }

    private static boolean isReversibleCompressionRecipe(String recipeId) {
        String r = recipeId.toLowerCase(Locale.ROOT);
        return r.contains("ingot_from_block") || r.contains("block_from_ingot")
                || r.contains("nugget_from_ingot") || r.contains("ingot_from_nugget")
                || r.contains("packing") || r.contains("unpacking");
    }

    public static String shortBlockName(String blockId) {
        int colon = blockId.indexOf(':');
        String path = colon >= 0 ? blockId.substring(colon + 1) : blockId;
        return path.replace('_', ' ');
    }
}
