package dev.zeorez.historicalnations.agriculture;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import java.util.*;

/**
 * Persistent server-side agricultural registry stored inside {@link WorldRegistry} under {@code "Agriculture"}.
 *
 * Maintains:
 * - Multi-plot {@link FarmEnterprise} records (stable Enterprise UUIDs referencing existing {@code FARM} parcel UUIDs).
 * - Standalone {@link ParcelFarmMeta} classifications for unclassified/non-enterprise {@code FARM} parcels.
 * - O(1) lookup indexes: {@code parcelToEnterprise}, {@code workerToEnterprise}, {@code chunkToEnterprises}.
 * - Versioned non-destructive migration for existing legacy {@code FARM} parcels.
 * - Bounded in-memory deterministic fractional yield accumulators (zero memory leak).
 */
public final class AgricultureBook {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    private static final Logger LOG = LogUtils.getLogger();

    private final WorldRegistry world;
    public int schemaVersion = 0;

    public final Map<UUID, FarmEnterprise> enterprises = new LinkedHashMap<>();
    public final Map<UUID, ParcelFarmMeta> parcelMeta = new LinkedHashMap<>();
    public final Map<UUID, AgriculturalTradeStats> nationTradeStats = new LinkedHashMap<>();
    public AgricultureAdminOverrides adminOverrides = new AgricultureAdminOverrides();

    // Derived fast lookup indexes (rebuilt automatically on load & mutation)
    private final Map<UUID, UUID> parcelToEnterprise = new HashMap<>();
    private final Map<UUID, UUID> workerToEnterprise = new HashMap<>();
    private final Map<Location, Set<UUID>> chunkToEnterprises = new HashMap<>();

    // Bounded in-memory fractional yield accumulator keyed by "(parcelOrEnterpriseId|itemId)"
    private final Map<String, Double> fractionalYield = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Double> eldest) {
            return size() > 4096;
        }
    };

    public AgricultureBook(WorldRegistry world) {
        this.world = world;
    }

    public FarmEnterprise enterprise(UUID id) {
        return id == null ? null : enterprises.get(id);
    }

    public FarmEnterprise enterpriseForParcel(UUID parcelId) {
        if (parcelId == null) return null;
        UUID eid = parcelToEnterprise.get(parcelId);
        return eid == null ? null : enterprises.get(eid);
    }

    public FarmEnterprise enterpriseForWorker(UUID citizenId) {
        if (citizenId == null) return null;
        UUID eid = workerToEnterprise.get(citizenId);
        return eid == null ? null : enterprises.get(eid);
    }

    public ParcelFarmMeta metaForParcel(UUID parcelId) {
        return parcelId == null ? null : parcelMeta.get(parcelId);
    }

    public Collection<FarmEnterprise> allEnterprises() {
        return enterprises.values();
    }

    public List<FarmEnterprise> enterprisesInTown(UUID townId) {
        if (townId == null) return List.of();
        List<FarmEnterprise> out = new ArrayList<>();
        for (FarmEnterprise e : enterprises.values()) {
            if (townId.equals(e.townId)) out.add(e);
        }
        return out;
    }

    public List<FarmEnterprise> enterprisesInNation(UUID nationId) {
        if (nationId == null) return List.of();
        List<FarmEnterprise> out = new ArrayList<>();
        for (FarmEnterprise e : enterprises.values()) {
            UUID nat = world.getTownNation(e.townId).map(n -> n.id()).orElse(null);
            if (nationId.equals(nat)) out.add(e);
        }
        return out;
    }

    public Set<UUID> enterprisesInChunk(Location loc) {
        if (loc == null) return Set.of();
        Set<UUID> set = chunkToEnterprises.get(loc);
        return set == null ? Set.of() : Collections.unmodifiableSet(set);
    }

    public AgriculturalTradeStats tradeStats(UUID nationId) {
        if (nationId == null) return new AgriculturalTradeStats();
        return nationTradeStats.computeIfAbsent(nationId, k -> new AgriculturalTradeStats());
    }

    /**
     * Bounded deterministic fractional yield accumulator:
     * Adds {@code fractionalBonus} (e.g. 0.35 for +35% on 1-drop wheat), returns exact integer bonus drops to award now,
     * and carries the remainder {@code [0.0, 1.0)} cleanly to subsequent harvests on the same farm & crop.
     */
    public int accumulateBonusDrops(String scopeKey, double fractionalBonus) {
        if (!Double.isFinite(fractionalBonus) || fractionalBonus <= 0.0) return 0;
        double cappedAdd = Math.min(8.0, fractionalBonus);
        double total = fractionalYield.getOrDefault(scopeKey, 0.0) + cappedAdd;
        int whole = (int) Math.floor(total + 1e-9);
        double rem = Math.max(0.0, total - whole);
        if (rem < 1e-6) fractionalYield.remove(scopeKey);
        else fractionalYield.put(scopeKey, rem);
        return Math.max(0, Math.min(8, whole));
    }

    public void clearFractionalAccumulators() {
        fractionalYield.clear();
    }

    public void rebuildIndexes() {
        parcelToEnterprise.clear();
        workerToEnterprise.clear();
        chunkToEnterprises.clear();
        for (FarmEnterprise e : enterprises.values()) {
            if (e.townId != null) {
                e.nationId = world.getTownNation(e.townId).map(n -> n.id()).orElse(null);
            }
            for (UUID pid : e.parcelIds) {
                parcelToEnterprise.put(pid, e.id);
                ParcelView pv = world.properties.parcelById(null, pid).orElse(null);
                if (pv != null) {
                    Location loc = new Location(pv.dimension(), pv.chunkX(), pv.chunkZ());
                    chunkToEnterprises.computeIfAbsent(loc, k -> new LinkedHashSet<>()).add(e.id);
                }
            }
            for (UUID cid : e.assignedWorkers) {
                workerToEnterprise.put(cid, e.id);
            }
        }
    }

    /**
     * Versioned, non-destructive, idempotent migration for legacy saves containing existing FARM plots/quarters.
     *
     * Rules (Section 17):
     * - Privately owned FARM parcels default to PRIVATE_FARM.
     * - Ownerless municipal FARM parcels default to MUNICIPAL_FARM.
     * - NEVER auto-converts existing parcels into STATE_FARM or COLLECTIVE_FARM without authorization.
     * - NEVER modifies parcel UUIDs, owners, prices, currency, permissions, or boxes.
     */
    public boolean migrateExistingFarmParcelsIfNeeded() {
        if (schemaVersion >= CURRENT_SCHEMA_VERSION) {
            return false;
        }
        int migrated = 0;
        for (var town : world.towns()) {
            List<ParcelView> all = new ArrayList<>();
            all.addAll(world.properties.townPlots(null, town.id()));
            all.addAll(world.properties.townQuarters(null, town.id()));
            for (ParcelView pv : all) {
                if (!"FARM".equals(pv.kind())) continue;
                if (parcelToEnterprise.containsKey(pv.id()) || parcelMeta.containsKey(pv.id())) continue;
                FarmEnterpriseType defType = pv.owner() != null
                        ? FarmEnterpriseType.PRIVATE_FARM
                        : FarmEnterpriseType.MUNICIPAL_FARM;
                ParcelFarmMeta meta = new ParcelFarmMeta(pv.id(), defType);
                meta.migratedDefault = true;
                meta.classifiedAtMs = System.currentTimeMillis();
                parcelMeta.put(pv.id(), meta);
                migrated++;
            }
        }
        schemaVersion = CURRENT_SCHEMA_VERSION;
        if (migrated > 0) {
            LOG.info("[HNC-Agriculture] Migrated {} legacy FARM parcels to default classifications (Schema v{}).",
                    migrated, CURRENT_SCHEMA_VERSION);
        }
        return true;
    }

    public CompoundTag save(CompoundTag root) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Schema", Math.max(CURRENT_SCHEMA_VERSION, schemaVersion));

        ListTag eList = new ListTag();
        for (FarmEnterprise e : enterprises.values()) {
            eList.add(e.save());
        }
        tag.put("Enterprises", eList);

        ListTag mList = new ListTag();
        for (ParcelFarmMeta m : parcelMeta.values()) {
            mList.add(m.save());
        }
        tag.put("ParcelMeta", mList);

        CompoundTag tradeTag = new CompoundTag();
        nationTradeStats.forEach((nid, st) -> tradeTag.put(nid.toString(), st.save()));
        tag.put("TradeStats", tradeTag);

        tag.put("AdminOverrides", adminOverrides.save());

        root.put("Agriculture", tag);
        return root;
    }

    public boolean load(CompoundTag root) {
        enterprises.clear();
        parcelMeta.clear();
        nationTradeStats.clear();
        fractionalYield.clear();
        adminOverrides = new AgricultureAdminOverrides();
        schemaVersion = 0;

        if (root != null && root.contains("Agriculture", Tag.TAG_COMPOUND)) {
            CompoundTag tag = root.getCompound("Agriculture");
            schemaVersion = tag.getInt("Schema");

            for (Tag raw : tag.getList("Enterprises", Tag.TAG_COMPOUND)) {
                FarmEnterprise e = FarmEnterprise.load((CompoundTag) raw);
                if (e != null && world.getTownById(e.townId).isPresent()) {
                    // Deduplicate overlapping parcel claims defensively on load
                    e.parcelIds.removeIf(pid -> parcelToEnterprise.containsKey(pid));
                    enterprises.put(e.id, e);
                    for (UUID pid : e.parcelIds) parcelToEnterprise.put(pid, e.id);
                }
            }

            for (Tag raw : tag.getList("ParcelMeta", Tag.TAG_COMPOUND)) {
                ParcelFarmMeta m = ParcelFarmMeta.load((CompoundTag) raw);
                if (m != null) {
                    parcelMeta.put(m.parcelId, m);
                }
            }

            CompoundTag tradeTag = tag.getCompound("TradeStats");
            for (String key : tradeTag.getAllKeys()) {
                try {
                    UUID nid = UUID.fromString(key);
                    if (world.getNationById(nid).isPresent()) {
                        nationTradeStats.put(nid, AgriculturalTradeStats.load(tradeTag.getCompound(key)));
                    }
                } catch (Exception ignored) {}
            }

            if (tag.contains("AdminOverrides", Tag.TAG_COMPOUND)) {
                adminOverrides = AgricultureAdminOverrides.load(tag.getCompound("AdminOverrides"));
            }
        }

        rebuildIndexes();
        boolean migrated = migrateExistingFarmParcelsIfNeeded();
        AgricultureModifierEngine.invalidateAll();
        return migrated;
    }

    public void removeNationRecords(UUID nationId) {
        if (nationId == null) return;
        nationTradeStats.remove(nationId);
        for (FarmEnterprise e : enterprises.values()) {
            if (nationId.equals(e.nationId)) {
                e.nationId = null;
                if (e.type == FarmEnterpriseType.STATE_FARM) {
                    // Do not confiscate or delete parcels; downgrade orphaned state farm to municipal administration
                    e.type = FarmEnterpriseType.MUNICIPAL_FARM;
                    e.ownerId = e.townId;
                }
            }
        }
        rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
    }

    public void removeTownRecords(UUID townId) {
        if (townId == null) return;
        List<UUID> doomed = new ArrayList<>();
        for (FarmEnterprise e : enterprises.values()) {
            if (townId.equals(e.townId)) doomed.add(e.id);
        }
        for (UUID eid : doomed) {
            FarmEnterprise removed = enterprises.remove(eid);
            if (removed != null) {
                for (UUID pid : removed.parcelIds) parcelMeta.remove(pid);
            }
        }
        rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
    }
}
