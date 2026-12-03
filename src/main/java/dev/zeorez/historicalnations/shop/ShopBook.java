package dev.zeorez.historicalnations.shop;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.BlockKey;
import dev.zeorez.historicalnations.shop.ShopModels.EvacuatedAssets;
import dev.zeorez.historicalnations.shop.ShopModels.OfflineSalesReport;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Authoritative O(1) spatially indexed store of Player Chest Shops owned by WorldRegistry.
 *
 * Indexes shops by:
 * - Shop UUID
 * - Chest BlockKey (both primaryPos and secondaryPos for double chests)
 * - Sign BlockKey
 * - Chunk Location (both halves if spanning — though double chests are enforced inside a single parcel/chunk)
 * - Owner UUID
 * - Town UUID
 *
 * Never scans world chunks on server tick.
 */
public final class ShopBook {
    private static final Logger LOG = LogUtils.getLogger();

    private final WorldRegistry registry;

    private final Map<UUID, PlayerShop> shopsById = new LinkedHashMap<>();
    private final Map<BlockKey, PlayerShop> shopsByChest = new HashMap<>();
    private final Map<BlockKey, PlayerShop> shopsBySign = new HashMap<>();
    private final Map<Location, Set<UUID>> shopsByChunk = new HashMap<>();
    private final Map<UUID, Set<UUID>> shopsByOwner = new HashMap<>();
    private final Map<UUID, Set<UUID>> shopsByTown = new HashMap<>();

    private final Map<UUID, Integer> townSalesTaxes = new HashMap<>();
    private final Map<UUID, OfflineSalesReport> offlineReports = new HashMap<>();
    private final Map<UUID, EvacuatedAssets> evacuations = new HashMap<>();

    private long lastSavedTxSeq = 0L;
    private CompoundTag unreadable;

    public ShopBook(WorldRegistry registry) {
        this.registry = registry;
    }

    public boolean isLocked() {
        return unreadable != null;
    }

    public long lastSavedTxSeq() {
        return lastSavedTxSeq;
    }

    public void advanceSavedTxSeq(long seq) {
        if (seq > this.lastSavedTxSeq) {
            this.lastSavedTxSeq = seq;
            registry.setDirty();
        }
    }

    // --- Lookups (all O(1)) ---

    public Collection<PlayerShop> allShops() {
        return Collections.unmodifiableCollection(shopsById.values());
    }

    public Optional<PlayerShop> byId(UUID shopId) {
        return shopId == null ? Optional.empty() : Optional.ofNullable(shopsById.get(shopId));
    }

    public PlayerShop atChest(ResourceLocation dim, BlockPos pos) {
        if (dim == null || pos == null) return null;
        return shopsByChest.get(new BlockKey(dim, pos));
    }

    public PlayerShop atSign(ResourceLocation dim, BlockPos pos) {
        if (dim == null || pos == null) return null;
        return shopsBySign.get(new BlockKey(dim, pos));
    }

    public PlayerShop atChestOrSign(ResourceLocation dim, BlockPos pos) {
        PlayerShop s = atChest(dim, pos);
        return s != null ? s : atSign(dim, pos);
    }

    public List<PlayerShop> inChunk(Location chunk) {
        Set<UUID> ids = shopsByChunk.get(chunk);
        if (ids == null || ids.isEmpty()) return List.of();
        List<PlayerShop> out = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            PlayerShop s = shopsById.get(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    public List<PlayerShop> byOwner(UUID ownerId) {
        Set<UUID> ids = shopsByOwner.get(ownerId);
        if (ids == null || ids.isEmpty()) return List.of();
        List<PlayerShop> out = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            PlayerShop s = shopsById.get(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    public int countByOwner(UUID ownerId) {
        Set<UUID> ids = shopsByOwner.get(ownerId);
        return ids == null ? 0 : ids.size();
    }

    public List<PlayerShop> inTown(UUID townId) {
        Set<UUID> ids = shopsByTown.get(townId);
        if (ids == null || ids.isEmpty()) return List.of();
        List<PlayerShop> out = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            PlayerShop s = shopsById.get(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    public int countActiveInTown(UUID townId) {
        Set<UUID> ids = shopsByTown.get(townId);
        if (ids == null || ids.isEmpty()) return 0;
        int c = 0;
        for (UUID id : ids) {
            PlayerShop s = shopsById.get(id);
            if (s != null && s.status == ShopStatus.ACTIVE
                    && (!TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()
                    || registry.wars.occupationAt(s.primaryChunk()) == null)) {
                c++;
            }
        }
        return c;
    }

    public long totalTransactionsInTown(UUID townId) {
        Set<UUID> ids = shopsByTown.get(townId);
        if (ids == null || ids.isEmpty()) return 0L;
        long total = 0L;
        for (UUID id : ids) {
            PlayerShop s = shopsById.get(id);
            if (s != null) total += s.totalTransactions;
        }
        return total;
    }

    // --- Registration & Re-indexing ---

    public void register(PlayerShop shop) {
        if (unreadable != null) throw new IllegalStateException("ShopBook is locked");
        unindex(shopsById.get(shop.shopId));
        shopsById.put(shop.shopId, shop);
        index(shop);
        registry.setDirty();
    }

    public PlayerShop unregister(UUID shopId) {
        PlayerShop removed = shopsById.remove(shopId);
        if (removed != null) {
            unindex(removed);
            registry.setDirty();
        }
        return removed;
    }

    public void reindex(PlayerShop shop) {
        if (shop == null || !shopsById.containsKey(shop.shopId)) return;
        // Clean any stale keys pointing to this shop
        shopsByChest.entrySet().removeIf(e -> e.getValue().shopId.equals(shop.shopId));
        shopsBySign.entrySet().removeIf(e -> e.getValue().shopId.equals(shop.shopId));
        shopsByChunk.values().forEach(set -> set.remove(shop.shopId));
        shopsByTown.values().forEach(set -> set.remove(shop.shopId));
        index(shop);
        registry.setDirty();
    }

    private void index(PlayerShop shop) {
        shopsByChest.put(new BlockKey(shop.dimension, shop.primaryPos), shop);
        if (shop.secondaryPos != null) {
            shopsByChest.put(new BlockKey(shop.dimension, shop.secondaryPos), shop);
        }
        if (shop.signPos != null) {
            shopsBySign.put(new BlockKey(shop.dimension, shop.signPos), shop);
        }
        shopsByChunk.computeIfAbsent(shop.primaryChunk(), k -> new LinkedHashSet<>()).add(shop.shopId);
        Location secChunk = shop.secondaryChunk();
        if (secChunk != null) {
            shopsByChunk.computeIfAbsent(secChunk, k -> new LinkedHashSet<>()).add(shop.shopId);
        }
        shopsByOwner.computeIfAbsent(shop.ownerId, k -> new LinkedHashSet<>()).add(shop.shopId);
        shopsByTown.computeIfAbsent(shop.townId, k -> new LinkedHashSet<>()).add(shop.shopId);
    }

    private void unindex(PlayerShop shop) {
        if (shop == null) return;
        shopsByChest.remove(new BlockKey(shop.dimension, shop.primaryPos), shop);
        if (shop.secondaryPos != null) {
            shopsByChest.remove(new BlockKey(shop.dimension, shop.secondaryPos), shop);
        }
        if (shop.signPos != null) {
            shopsBySign.remove(new BlockKey(shop.dimension, shop.signPos), shop);
        }
        Set<UUID> c1 = shopsByChunk.get(shop.primaryChunk());
        if (c1 != null) {
            c1.remove(shop.shopId);
            if (c1.isEmpty()) shopsByChunk.remove(shop.primaryChunk());
        }
        Location sec = shop.secondaryChunk();
        if (sec != null) {
            Set<UUID> c2 = shopsByChunk.get(sec);
            if (c2 != null) {
                c2.remove(shop.shopId);
                if (c2.isEmpty()) shopsByChunk.remove(sec);
            }
        }
        Set<UUID> ow = shopsByOwner.get(shop.ownerId);
        if (ow != null) {
            ow.remove(shop.shopId);
            if (ow.isEmpty()) shopsByOwner.remove(shop.ownerId);
        }
        Set<UUID> tw = shopsByTown.get(shop.townId);
        if (tw != null) {
            tw.remove(shop.shopId);
            if (tw.isEmpty()) shopsByTown.remove(shop.townId);
        }
    }

    // --- Town Sales Tax ---

    public int townSalesTax(UUID townId) {
        if (!TerritoryConfig.SHOPS_ENABLE_TOWN_SALES_TAX.get() || townId == null) return 0;
        int raw = townSalesTaxes.getOrDefault(townId, TerritoryConfig.SHOPS_DEFAULT_TOWN_SALES_TAX.get());
        return Math.max(0, Math.min(TerritoryConfig.SHOPS_MAX_TOWN_SALES_TAX.get(), raw));
    }

    public void setTownSalesTax(UUID townId, int percent) {
        if (percent <= 0) {
            townSalesTaxes.remove(townId);
        } else {
            townSalesTaxes.put(townId, percent);
        }
        for (PlayerShop shop : inTown(townId)) {
            shop.bumpRevision();
        }
        registry.setDirty();
    }

    public void onTownDisbanded(UUID townId) {
        townSalesTaxes.remove(townId);
        for (PlayerShop shop : inTown(townId)) {
            if (shop.status == ShopStatus.ACTIVE) {
                shop.status = ShopStatus.EVACUATING;
                shop.bumpRevision();
            }
        }
        registry.setDirty();
    }

    // --- Offline Sales Reports & Evacuations ---

    public OfflineSalesReport getOrCreateOfflineReport(UUID ownerId) {
        return offlineReports.computeIfAbsent(ownerId, k -> new OfflineSalesReport());
    }

    public OfflineSalesReport consumeOfflineReport(UUID ownerId) {
        OfflineSalesReport r = offlineReports.remove(ownerId);
        if (r != null) registry.setDirty();
        return r;
    }

    public OfflineSalesReport peekOfflineReport(UUID ownerId) {
        return offlineReports.get(ownerId);
    }

    public EvacuatedAssets getOrCreateEvacuation(UUID ownerId) {
        return evacuations.computeIfAbsent(ownerId, k -> new EvacuatedAssets());
    }

    public EvacuatedAssets peekEvacuation(UUID ownerId) {
        EvacuatedAssets e = evacuations.get(ownerId);
        return (e == null || e.isEmpty()) ? null : e;
    }

    public void pruneEmptyEvacuation(UUID ownerId) {
        EvacuatedAssets e = evacuations.get(ownerId);
        if (e != null && e.isEmpty()) {
            evacuations.remove(ownerId);
            registry.setDirty();
        }
    }

    // --- SavedData Serialization ---

    public void save(CompoundTag root) {
        if (unreadable != null) {
            root.put("Shops", unreadable.copy());
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putLong("LastTxSeq", lastSavedTxSeq);

        ListTag shopList = new ListTag();
        for (PlayerShop shop : shopsById.values()) {
            shopList.add(shop.save());
        }
        tag.put("Entries", shopList);

        CompoundTag taxesTag = new CompoundTag();
        townSalesTaxes.forEach((tid, pct) -> {
            if (pct > 0 && registry.getTownById(tid).isPresent()) {
                taxesTag.putInt(tid.toString(), pct);
            }
        });
        tag.put("TownTaxes", taxesTag);

        ListTag reportsList = new ListTag();
        offlineReports.forEach((uid, rep) -> {
            if (!rep.isEmpty()) {
                CompoundTag rt = rep.save();
                rt.putUUID("Owner", uid);
                reportsList.add(rt);
            }
        });
        tag.put("OfflineReports", reportsList);

        ListTag evacList = new ListTag();
        evacuations.forEach((uid, ev) -> {
            if (!ev.isEmpty()) {
                CompoundTag et = ev.save();
                et.putUUID("Owner", uid);
                evacList.add(et);
            }
        });
        tag.put("Evacuations", evacList);

        root.put("Shops", tag);
    }

    public void load(CompoundTag root) {
        shopsById.clear();
        shopsByChest.clear();
        shopsBySign.clear();
        shopsByChunk.clear();
        shopsByOwner.clear();
        shopsByTown.clear();
        townSalesTaxes.clear();
        offlineReports.clear();
        evacuations.clear();
        unreadable = null;
        lastSavedTxSeq = 0L;

        if (!root.contains("Shops", Tag.TAG_COMPOUND)) {
            return; // Clean upgrade from v12.2.0 or earlier worlds
        }
        CompoundTag tag = root.getCompound("Shops");
        try {
            int version = tag.getInt("Version");
            if (version != 1) throw new IllegalArgumentException("Unsupported Shops version: " + version);
            lastSavedTxSeq = Math.max(0L, tag.getLong("LastTxSeq"));

            for (Tag raw : tag.getList("Entries", Tag.TAG_COMPOUND)) {
                PlayerShop shop = PlayerShop.load((CompoundTag) raw);
                if (shop == null) continue;
                if (shopsById.containsKey(shop.shopId)) continue;
                BlockKey pk = new BlockKey(shop.dimension, shop.primaryPos);
                if (shopsByChest.containsKey(pk)) {
                    LOG.warn("Skipping conflicting chest shop {} at {}", shop.shopId, pk);
                    continue;
                }
                if (shop.secondaryPos != null && shopsByChest.containsKey(new BlockKey(shop.dimension, shop.secondaryPos))) {
                    shop.secondaryPos = null;
                }
                shopsById.put(shop.shopId, shop);
                index(shop);
            }

            CompoundTag taxesTag = tag.getCompound("TownTaxes");
            for (String key : taxesTag.getAllKeys()) {
                try {
                    UUID tid = UUID.fromString(key);
                    int pct = taxesTag.getInt(key);
                    if (pct > 0) townSalesTaxes.put(tid, pct);
                } catch (IllegalArgumentException ignored) {}
            }

            for (Tag raw : tag.getList("OfflineReports", Tag.TAG_COMPOUND)) {
                CompoundTag rt = (CompoundTag) raw;
                if (!rt.hasUUID("Owner")) continue;
                OfflineSalesReport rep = OfflineSalesReport.load(rt);
                if (!rep.isEmpty()) offlineReports.put(rt.getUUID("Owner"), rep);
            }

            for (Tag raw : tag.getList("Evacuations", Tag.TAG_COMPOUND)) {
                CompoundTag et = (CompoundTag) raw;
                if (!et.hasUUID("Owner")) continue;
                EvacuatedAssets ev = EvacuatedAssets.load(et);
                if (!ev.isEmpty()) evacuations.put(et.getUUID("Owner"), ev);
            }
        } catch (RuntimeException ex) {
            shopsById.clear();
            shopsByChest.clear();
            shopsBySign.clear();
            shopsByChunk.clear();
            shopsByOwner.clear();
            shopsByTown.clear();
            unreadable = tag.copy();
            LOG.error("Historical Nations shop records locked due to corrupt data. Restore from backup.", ex);
        }
    }
}
