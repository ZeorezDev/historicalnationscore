package dev.zeorez.historicalnations.property;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.agriculture.FarmModels;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.property.PropertyModels.AdminPolicyOverride;
import dev.zeorez.historicalnations.property.PropertyModels.ParcelGovernance;
import dev.zeorez.historicalnations.property.PropertyModels.RentalContract;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import net.minecraft.nbt.*;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Persistent governance, market listing, rental contract, allocation, and admin policy registry
 * embedded in {@link WorldRegistry} (sharing the exact same SavedData boundary as {@link PropertyBook}
 * and {@code Ledger} for atomic sale/rental/escrow persistence).
 *
 * Features:
 * - Explicit versioned migration ({@link #SCHEMA_VERSION}) from legacy HNC saves without touching
 *   existing parcel UUIDs, owners, prices, currencies, permissions, farms, or factories.
 * - Bounded idempotent transaction journal blocking duplicate/simultaneous sale execution.
 * - Lightweight O(1) indexes for active rentals, market listings, and public housing (zero per-tick plot scans!).
 */
public final class PropertyMarketBook {
    public static final int SCHEMA_VERSION = 1;
    private static final int MAX_TX_JOURNAL = 2048;
    private static final Logger LOG = LogUtils.getLogger();

    private final WorldRegistry registry;
    final Map<UUID, ParcelGovernance> governance = new LinkedHashMap<>();
    final Map<String, AdminPolicyOverride> adminOverrides = new LinkedHashMap<>();
    final LinkedHashSet<String> processedTxIds = new LinkedHashSet<>();

    // Lightweight runtime indexes (rebuilt lazily only when mutated)
    private boolean indexDirty = true;
    private final Set<UUID> activeRentalParcels = new LinkedHashSet<>();
    private final Set<UUID> retrievalRentalParcels = new LinkedHashSet<>();
    private final Set<UUID> listedRentalParcels = new LinkedHashSet<>();
    private final Set<UUID> activeAllocationParcels = new LinkedHashSet<>();
    private final Set<UUID> fundedPublicParcels = new LinkedHashSet<>();
    private final Map<UUID, Set<UUID>> tenantToParcels = new HashMap<>();
    private final Map<UUID, Set<UUID>> occupantToParcels = new HashMap<>();

    private int loadedSchemaVersion = 0;

    public PropertyMarketBook(WorldRegistry registry) {
        this.registry = registry;
    }

    public int schemaVersion() {
        return SCHEMA_VERSION;
    }

    public void markIndexDirty() {
        indexDirty = true;
    }

    private void ensureIndex() {
        if (!indexDirty) return;
        activeRentalParcels.clear();
        retrievalRentalParcels.clear();
        listedRentalParcels.clear();
        activeAllocationParcels.clear();
        fundedPublicParcels.clear();
        tenantToParcels.clear();
        occupantToParcels.clear();

        long now = System.currentTimeMillis();
        for (ParcelGovernance g : governance.values()) {
            if (g.rentalOffer.listed && !g.hasLiveRental()) {
                listedRentalParcels.add(g.parcelId);
            }
            if (g.activeRental != null && g.activeRental.isLiveLease()) {
                activeRentalParcels.add(g.parcelId);
                if (g.activeRental.tenantId != null) {
                    tenantToParcels.computeIfAbsent(g.activeRental.tenantId, k -> new LinkedHashSet<>()).add(g.parcelId);
                }
            }
            if (g.retrievalRental != null && g.retrievalRental.inRetrievalWindow(now)) {
                retrievalRentalParcels.add(g.parcelId);
            }
            if (g.hasActiveAllocation(now)) {
                activeAllocationParcels.add(g.parcelId);
                if (g.allocation != null && g.allocation.recipientId != null) {
                    occupantToParcels.computeIfAbsent(g.allocation.recipientId, k -> new LinkedHashSet<>()).add(g.parcelId);
                }
            }
            if (g.functionConfig.publicServiceFunded) {
                fundedPublicParcels.add(g.parcelId);
            }
        }
        indexDirty = false;
    }

    @Nullable
    public ParcelGovernance peek(UUID parcelId) {
        return parcelId == null ? null : governance.get(parcelId);
    }

    /** Returns or initializes governance metadata matching the parcel's actual legal owner & town semantics. */
    public ParcelGovernance getOrCreate(UUID parcelId, @Nullable UUID parcelOwner, @Nullable UUID townId, @Nullable String kindName) {
        ParcelGovernance existing = governance.get(parcelId);
        if (existing != null) {
            return existing;
        }
        ParcelGovernance created = createDefaultGovernance(parcelId, parcelOwner, townId, kindName, false);
        governance.put(parcelId, created);
        markIndexDirty();
        return created;
    }

    private ParcelGovernance createDefaultGovernance(
            UUID parcelId,
            @Nullable UUID parcelOwner,
            @Nullable UUID townId,
            @Nullable String kindName,
            boolean migrated
    ) {
        ParcelGovernance g = new ParcelGovernance(parcelId);
        g.migratedFromLegacy = migrated;
        g.functionConfig.arenaKeepInventory = PropertyConfig.defaultArenaKeepInventory();
        g.functionConfig.publicDailyUpkeep = PropertyConfig.publicServiceDailyUpkeep();
        if (townId != null) {
            String cur = registry.officialTownCurrency(townId);
            g.rentalOffer.currency = cur;
            g.functionConfig.innCurrency = cur;
            g.functionConfig.publicUpkeepCurrency = cur;
            g.functionConfig.stationCurrency = cur;
        }

        // Sync seamlessly with existing FARM enterprise metadata if present
        if ("FARM".equalsIgnoreCase(kindName)) {
            FarmModels.FarmEnterprise ent = registry.agriculture.enterpriseForParcel(parcelId);
            if (ent != null && ent.active) {
                g.ownershipModel = OwnershipModel.fromFarmEnterpriseType(ent.type);
                g.institutionId = ent.ownerId != null ? ent.ownerId : townId;
                return g;
            }
            FarmModels.ParcelFarmMeta fm = registry.agriculture.metaForParcel(parcelId);
            if (fm != null && fm.type != null) {
                g.ownershipModel = OwnershipModel.fromFarmEnterpriseType(fm.type);
                g.institutionId = switch (g.ownershipModel) {
                    case PRIVATE -> parcelOwner;
                    case MUNICIPAL -> townId;
                    case STATE -> townId == null ? null : registry.getTownNation(townId).map(n -> n.id()).orElse(townId);
                    case COLLECTIVE -> parcelOwner != null ? parcelOwner : townId;
                };
                return g;
            }
        }

        // Sync seamlessly with existing INDUSTRIAL factory ownership if present
        if ("INDUSTRIAL".equalsIgnoreCase(kindName)) {
            var fac = registry.industry.atParcelId(parcelId);
            if (fac != null) {
                g.ownershipModel = OwnershipModel.fromFactoryOwnership(fac.ownership);
                g.institutionId = fac.owner;
                return g;
            }
        }

        // Default ownership semantics: player-owned -> PRIVATE, unowned municipal -> MUNICIPAL
        if (parcelOwner != null) {
            g.ownershipModel = OwnershipModel.PRIVATE;
            g.institutionId = parcelOwner;
        } else {
            g.ownershipModel = OwnershipModel.MUNICIPAL;
            g.institutionId = townId;
        }
        return g;
    }

    public void removeParcel(UUID parcelId) {
        if (parcelId == null) return;
        if (governance.remove(parcelId) != null) {
            markIndexDirty();
        }
    }

    public Collection<ParcelGovernance> allRecords() {
        return Collections.unmodifiableCollection(governance.values());
    }

    public Set<UUID> activeRentalParcelIds() {
        ensureIndex();
        return Collections.unmodifiableSet(activeRentalParcels);
    }

    public Set<UUID> retrievalRentalParcelIds() {
        ensureIndex();
        return Collections.unmodifiableSet(retrievalRentalParcels);
    }

    public Set<UUID> listedRentalParcelIds() {
        ensureIndex();
        return Collections.unmodifiableSet(listedRentalParcels);
    }

    public Set<UUID> activeAllocationParcelIds() {
        ensureIndex();
        return Collections.unmodifiableSet(activeAllocationParcels);
    }

    public Set<UUID> rentedParcelsOf(UUID tenantId) {
        if (tenantId == null) return Set.of();
        ensureIndex();
        return tenantToParcels.getOrDefault(tenantId, Set.of());
    }

    public Set<UUID> allocatedParcelsOf(UUID occupantId) {
        if (occupantId == null) return Set.of();
        ensureIndex();
        return occupantToParcels.getOrDefault(occupantId, Set.of());
    }

    public boolean isTransactionProcessed(@Nullable String txId) {
        return txId != null && !txId.isBlank() && processedTxIds.contains(txId);
    }

    public void recordTransactionProcessed(@Nullable String txId) {
        if (txId == null || txId.isBlank()) return;
        processedTxIds.add(txId);
        while (processedTxIds.size() > MAX_TX_JOURNAL) {
            Iterator<String> it = processedTxIds.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            } else {
                break;
            }
        }
    }

    @Nullable
    public AdminPolicyOverride adminOverride(String ideologyId) {
        if (ideologyId == null || ideologyId.isBlank()) return null;
        return adminOverrides.get(ideologyId.trim().toUpperCase(Locale.ROOT));
    }

    public AdminPolicyOverride getOrCreateAdminOverride(String ideologyId) {
        String key = ideologyId.trim().toUpperCase(Locale.ROOT);
        return adminOverrides.computeIfAbsent(key, k -> new AdminPolicyOverride());
    }

    public void clearAdminOverride(String ideologyId) {
        if (ideologyId == null) return;
        adminOverrides.remove(ideologyId.trim().toUpperCase(Locale.ROOT));
        PropertyPolicyEngine.invalidateAll();
    }

    /** Counts operational funded PUBLIC plots/quarters & funded public housing allocations in a nation's towns. */
    public int countOperationalPublicFacilities(UUID nationId) {
        if (nationId == null) return 0;
        ensureIndex();
        int count = 0;
        for (var town : registry.getNationTowns(nationId)) {
            for (Location loc : registry.territoryLocations(town.id())) {
                PropertyBook.Plot plot = registry.properties.plots.get(loc);
                if (plot == null || plot.unreadable != null) continue;
                if (isOperationalPublicFacility(plot.land)) count++;
                for (Parcel q : plot.quarters) {
                    if (isOperationalPublicFacility(q)) count++;
                }
            }
        }
        return count;
    }

    private boolean isOperationalPublicFacility(Parcel p) {
        ParcelGovernance g = governance.get(p.id);
        if (p.kind == Parcel.Kind.PUBLIC) {
            return g != null && g.functionConfig.publicServiceFunded;
        }
        if ((p.kind == Parcel.Kind.RESIDENTIAL || p.kind == Parcel.Kind.APARTMENT)
                && g != null && g.ownershipModel.isPublicOrCollective()
                && g.hasActiveAllocation(System.currentTimeMillis())
                && g.allocation != null && g.allocation.mode.isHousing()
                && g.allocation.subsidyFunded) {
            return true;
        }
        return false;
    }

    public void save(CompoundTag root) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("SchemaVersion", SCHEMA_VERSION);

        ListTag rows = new ListTag();
        for (ParcelGovernance g : governance.values()) {
            rows.add(g.save());
        }
        tag.put("Parcels", rows);

        CompoundTag ov = new CompoundTag();
        for (var e : adminOverrides.entrySet()) {
            if (!e.getValue().isEmpty()) {
                ov.put(e.getKey(), e.getValue().save());
            }
        }
        tag.put("AdminOverrides", ov);

        ListTag txs = new ListTag();
        for (String tx : processedTxIds) {
            txs.add(StringTag.valueOf(tx));
        }
        tag.put("TxJournal", txs);

        root.put("PropertyMarket", tag);
    }

    /**
     * Loads persistent PropertyMarket state and executes explicit versioned migration from legacy saves.
     * Returns {@code true} if migration modified data and the registry should be marked dirty.
     */
    public boolean load(CompoundTag root) {
        governance.clear();
        adminOverrides.clear();
        processedTxIds.clear();
        boolean migrated = false;

        if (root.contains("PropertyMarket", Tag.TAG_COMPOUND)) {
            CompoundTag tag = root.getCompound("PropertyMarket");
            loadedSchemaVersion = tag.getInt("SchemaVersion");
            for (Tag raw : tag.getList("Parcels", Tag.TAG_COMPOUND)) {
                try {
                    ParcelGovernance g = ParcelGovernance.load((CompoundTag) raw);
                    governance.put(g.parcelId, g);
                } catch (RuntimeException ex) {
                    LOG.warn("Skipping damaged PropertyMarket parcel record", ex);
                }
            }
            CompoundTag ov = tag.getCompound("AdminOverrides");
            for (String key : ov.getAllKeys()) {
                AdminPolicyOverride o = AdminPolicyOverride.load(ov.getCompound(key));
                if (!o.isEmpty()) adminOverrides.put(key.toUpperCase(Locale.ROOT), o);
            }
            for (Tag raw : tag.getList("TxJournal", Tag.TAG_STRING)) {
                recordTransactionProcessed(raw.getAsString());
            }
        } else {
            loadedSchemaVersion = 0;
        }

        // Explicit versioned migration: ensure every existing plot & quarter has non-destructive default governance
        if (loadedSchemaVersion < SCHEMA_VERSION) {
            int migratedCount = migrateLegacyParcels();
            if (migratedCount > 0) {
                LOG.info("Migrated {} legacy HNC parcels to PropertyMarket schema v{} (preserved all owners, UUIDs, prices & farms).",
                        migratedCount, SCHEMA_VERSION);
                migrated = true;
            }
        } else {
            // Reconcile any newly-created plots missing governance metadata without touching existing records
            if (migrateLegacyParcels() > 0) {
                migrated = true;
            }
        }

        // Prune orphaned records whose underlying parcel no longer exists
        Set<UUID> validIds = collectAllLiveParcelIds();
        if (governance.keySet().removeIf(id -> !validIds.contains(id))) {
            migrated = true;
        }

        markIndexDirty();
        PropertyPolicyEngine.invalidateAll();
        return migrated;
    }

    private int migrateLegacyParcels() {
        int count = 0;
        for (var entry : registry.properties.plots.entrySet()) {
            Location loc = entry.getKey();
            PropertyBook.Plot plot = entry.getValue();
            if (plot == null || plot.unreadable != null) continue;
            var terr = registry.territory(loc);
            UUID townId = terr == null ? null : terr.town();
            if (!governance.containsKey(plot.land.id)) {
                governance.put(plot.land.id, createDefaultGovernance(plot.land.id, plot.land.owner, townId, plot.land.kind.name(), true));
                count++;
            }
            for (Parcel q : plot.quarters) {
                if (!governance.containsKey(q.id)) {
                    governance.put(q.id, createDefaultGovernance(q.id, q.owner, townId, q.kind.name(), true));
                    count++;
                }
            }
        }
        return count;
    }

    private Set<UUID> collectAllLiveParcelIds() {
        Set<UUID> ids = new HashSet<>();
        for (PropertyBook.Plot plot : registry.properties.plots.values()) {
            if (plot == null || plot.unreadable != null) continue;
            ids.add(plot.land.id);
            for (Parcel q : plot.quarters) ids.add(q.id);
        }
        return ids;
    }
}
