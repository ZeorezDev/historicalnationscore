package dev.zeorez.historicalnations.military;

import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.population.PopulationMilitary;
import dev.zeorez.historicalnations.population.PopulationMilitary.Kind;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/**
 * Server-authoritative national manpower.
 *
 * militaryQuota   = floor(livingAdultNpcPopulation * mobilizationPercent / 100)
 * remainingQuota  = max(0, militaryQuota - activeMilitaryPersonnel - reservedRecruitmentSlots)
 * available       = min(remainingQuota, eligibleAvailableCivilians)
 *
 * Soldiers are part of the adult denominator. Every citizen is counted in exactly one role bucket.
 */
public final class Manpower {
    private Manpower() {}

    public record Snapshot(UUID nation, ServiceLaw law, int percent, int humans, int npcs, int adults, int children,
                           int civilians, int employed, int soldiers, int eligible, int quota, int reserved,
                           int remaining, int available, int casualties, long computedAt) {}

    private static final Map<UUID, Snapshot> CACHE = new HashMap<>();
    private static final long TTL_MS = 2_000L;

    public static void invalidate(UUID nation) { if (nation == null) CACHE.clear(); else CACHE.remove(nation); }

    public static Snapshot of(MinecraftServer server, UUID nation) {
        var cached = CACHE.get(nation);
        long now = System.currentTimeMillis();
        if (cached != null && now - cached.computedAt() < TTL_MS) return cached;
        var fresh = compute(server, nation, now);
        CACHE.put(nation, fresh);
        return fresh;
    }

    static Snapshot compute(MinecraftServer server, UUID nation, long now) {
        var world = WorldRegistry.get(server);
        var data = MilitaryData.get(server);
        var towns = world.getNationTowns(nation).stream().map(Town::id).toList();
        int humans = 0;
        for (var t : towns) humans += world.members(t).size();
        int npcs = 0, adults = 0, children = 0, civilians = 0, employed = 0, registryRecruits = 0, eligible = 0;
        for (var c : PopulationMilitary.citizensOf(server, towns)) {
            if (!c.alive()) continue;
            npcs++;
            if (c.kind() == Kind.CHILD) { children++; continue; }
            adults++;
            switch (c.kind()) {
                case CIVILIAN -> civilians++;
                case WORKER -> { if (c.employed()) employed++; else civilians++; }
                case SOLDIER -> registryRecruits++;
                default -> {}
            }
            if (PopulationMilitary.eligibleForService(c)) eligible++;
        }
        // Soldiers serving this nation are counted from the military registry (home-town based NPCs above).
        int soldiers = Math.max(data.activeSoldiers(nation), 0);
        var law = data.law(nation);
        int percent = MilitaryConfig.percent(law);
        double recruitCapMod = dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(world, nation)
                .value(dev.zeorez.historicalnations.ideology.ModifierType.MILITARY_RECRUITMENT_CAPACITY);
        double effMult = Math.abs(recruitCapMod) < 1e-6 ? 1.0 : Math.max(0.60, Math.min(1.50, 1.0 + recruitCapMod));
        int quota = (int) Math.floor(adults * ((double) percent / 100.0) * effMult);
        int reserved = data.reserved(nation);
        int remaining = Math.max(0, quota - soldiers - reserved);
        int available = Math.min(remaining, eligible);
        int casualties = data.existing(nation).map(n -> n.casualties).orElse(0);
        if (registryRecruits != soldiers) {
            com.mojang.logging.LogUtils.getLogger().debug("Nation {} has {} soldier citizens and {} active service records", nation, registryRecruits, soldiers);
        }
        return new Snapshot(nation, law, percent, humans, npcs, adults, children, civilians, employed, soldiers,
                eligible, quota, reserved, remaining, available, casualties, now);
    }

    /** Pure formula, exposed for the offline regression test. */
    public static int[] formula(int adults, int percent, int active, int reserved, int eligible) {
        int quota = (int) Math.floor(adults * (double) percent / 100.0);
        int remaining = Math.max(0, quota - active - reserved);
        return new int[]{quota, remaining, Math.min(remaining, eligible)};
    }
}
