package dev.zeorez.historicalnations.shop;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.TransactionRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Crash-safe durable Write-Ahead / Commit Journal for Player Chest Shop transactions (Stage 21).
 *
 * Because Minecraft flushes WorldRegistry (SavedData), Chunk BlockEntities (.mca), and PlayerData (.dat)
 * independently during autosave or an unexpected JVM crash, each committed transaction records a strictly
 * monotonic sequence number (txSeq) in:
 *   1. world/data/hnc-shops/<mapId>/wal.dat (forced to disk via FileChannel.force + atomic rename)
 *   2. WorldRegistry.shops.lastSavedTxSeq
 *   3. ChestBlockEntity.getPersistentData().getLong("hnc_shop_tx_seq")
 *   4. ServerPlayer.getPersistentData().getLong("hnc_shop_tx_seq")
 *
 * On server startup, chunk load, and player login, any subsystem whose persisted watermark lags behind
 * a committed WAL entry is deterministically reconciled without double-charging or duplicating items.
 */
public final class ShopRecoveryJournal {
    private static final Logger LOG = LogUtils.getLogger();
    public static final String NBT_SEQ_KEY = "hnc_shop_tx_seq";
    private static final int MAX_RETAINED_COMMITTED_ENTRIES = 512;

    private static final Map<MinecraftServer, ShopRecoveryJournal> INSTANCES = new WeakHashMap<>();

    public record JournalEntry(
            long txSeq,
            UUID txId,
            long timestampMs,
            UUID shopId,
            UUID ownerId,
            UUID customerId,
            String customerName,
            UUID townId,
            UUID sellerNationId,
            UUID buyerNationId,
            UUID importingNationId,
            ResourceLocation dimension,
            BlockPos primaryPos,
            BlockPos secondaryPos,
            ShopMode mode,
            net.minecraft.world.item.ItemStack productTemplate,
            int totalItems,
            String currency,
            long grossPrice,
            long townTax,
            long customsDuty,
            long netOwnerRevenue,
            long netCustomerPayout,
            boolean ownerWasOffline,
            boolean chestReconciled,
            boolean playerReconciled
    ) {
        public JournalEntry withChestReconciled(boolean v) {
            return new JournalEntry(txSeq, txId, timestampMs, shopId, ownerId, customerId, customerName,
                    townId, sellerNationId, buyerNationId, importingNationId, dimension, primaryPos, secondaryPos,
                    mode, productTemplate, totalItems, currency, grossPrice, townTax, customsDuty,
                    netOwnerRevenue, netCustomerPayout, ownerWasOffline, v, playerReconciled);
        }

        public JournalEntry withPlayerReconciled(boolean v) {
            return new JournalEntry(txSeq, txId, timestampMs, shopId, ownerId, customerId, customerName,
                    townId, sellerNationId, buyerNationId, importingNationId, dimension, primaryPos, secondaryPos,
                    mode, productTemplate, totalItems, currency, grossPrice, townTax, customsDuty,
                    netOwnerRevenue, netCustomerPayout, ownerWasOffline, chestReconciled, v);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Seq", txSeq);
            t.putUUID("TxId", txId);
            t.putLong("Time", timestampMs);
            t.putUUID("ShopId", shopId);
            t.putUUID("Owner", ownerId);
            t.putUUID("Customer", customerId);
            t.putString("CustomerName", customerName == null ? "" : customerName);
            t.putUUID("Town", townId);
            if (sellerNationId != null) t.putUUID("SellerNation", sellerNationId);
            if (buyerNationId != null) t.putUUID("BuyerNation", buyerNationId);
            if (importingNationId != null) t.putUUID("ImportingNation", importingNationId);
            t.putString("Dimension", dimension.toString());
            t.putInt("PX", primaryPos.getX());
            t.putInt("PY", primaryPos.getY());
            t.putInt("PZ", primaryPos.getZ());
            if (secondaryPos != null) {
                t.putInt("SX", secondaryPos.getX());
                t.putInt("SY", secondaryPos.getY());
                t.putInt("SZ", secondaryPos.getZ());
            }
            t.putString("Mode", mode.name());
            t.put("Product", productTemplate.copyWithCount(1).save(new CompoundTag()));
            t.putInt("Items", totalItems);
            t.putString("Currency", currency);
            t.putLong("Gross", grossPrice);
            t.putLong("TownTax", townTax);
            t.putLong("Duty", customsDuty);
            t.putLong("NetOwner", netOwnerRevenue);
            t.putLong("NetCustomer", netCustomerPayout);
            t.putBoolean("OwnerOffline", ownerWasOffline);
            t.putBoolean("ChestDone", chestReconciled);
            t.putBoolean("PlayerDone", playerReconciled);
            return t;
        }

        public static JournalEntry load(CompoundTag t) {
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("Dimension"));
            if (dim == null || !t.hasUUID("TxId") || !t.hasUUID("ShopId")) return null;
            BlockPos primary = new BlockPos(t.getInt("PX"), t.getInt("PY"), t.getInt("PZ"));
            BlockPos secondary = t.contains("SX", Tag.TAG_INT)
                    ? new BlockPos(t.getInt("SX"), t.getInt("SY"), t.getInt("SZ"))
                    : null;
            return new JournalEntry(
                    t.getLong("Seq"),
                    t.getUUID("TxId"),
                    t.getLong("Time"),
                    t.getUUID("ShopId"),
                    t.getUUID("Owner"),
                    t.getUUID("Customer"),
                    t.getString("CustomerName"),
                    t.getUUID("Town"),
                    t.hasUUID("SellerNation") ? t.getUUID("SellerNation") : null,
                    t.hasUUID("BuyerNation") ? t.getUUID("BuyerNation") : null,
                    t.hasUUID("ImportingNation") ? t.getUUID("ImportingNation") : null,
                    dim,
                    primary,
                    secondary,
                    ShopMode.valueOf(t.getString("Mode")),
                    net.minecraft.world.item.ItemStack.of(t.getCompound("Product")),
                    t.getInt("Items"),
                    t.getString("Currency"),
                    t.getLong("Gross"),
                    t.getLong("TownTax"),
                    t.getLong("Duty"),
                    t.getLong("NetOwner"),
                    t.getLong("NetCustomer"),
                    t.getBoolean("OwnerOffline"),
                    t.getBoolean("ChestDone"),
                    t.getBoolean("PlayerDone")
            );
        }
    }

    private final MinecraftServer server;
    private long nextSeq = 1L;
    private final List<JournalEntry> entries = new ArrayList<>();
    private boolean loaded = false;

    private ShopRecoveryJournal(MinecraftServer server) {
        this.server = server;
    }

    public static synchronized ShopRecoveryJournal get(MinecraftServer server) {
        return INSTANCES.computeIfAbsent(server, ShopRecoveryJournal::new);
    }

    public static synchronized void clearServer(MinecraftServer server) {
        INSTANCES.remove(server);
    }

    private Path walFile(WorldRegistry data) {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve("hnc-shops")
                .resolve(data.mapId().toString())
                .resolve("wal.dat");
    }

    public void ensureLoaded(WorldRegistry data) {
        if (loaded) return;
        loaded = true;
        nextSeq = Math.max(1L, data.shops.lastSavedTxSeq() + 1L);
        Path path = walFile(data);
        if (!Files.exists(path)) return;
        try {
            CompoundTag root = NbtIo.readCompressed(path.toFile());
            long diskNext = root.getLong("NextSeq");
            if (diskNext > nextSeq) nextSeq = diskNext;
            for (Tag raw : root.getList("Entries", Tag.TAG_COMPOUND)) {
                JournalEntry e = JournalEntry.load((CompoundTag) raw);
                if (e != null) {
                    entries.add(e);
                    if (e.txSeq() >= nextSeq) nextSeq = e.txSeq() + 1L;
                }
            }
        } catch (IOException | RuntimeException ex) {
            LOG.error("Failed to read shop WAL journal; continuing from SavedData watermark", ex);
        }
    }

    public long allocateNextSeq(WorldRegistry data) {
        ensureLoaded(data);
        return nextSeq++;
    }

    public void recordCommit(WorldRegistry data, JournalEntry entry) {
        ensureLoaded(data);
        entries.add(entry);
        while (entries.size() > MAX_RETAINED_COMMITTED_ENTRIES) {
            entries.remove(0);
        }
        flushToDisk(data);
    }

    private void flushToDisk(WorldRegistry data) {
        Path dest = walFile(data);
        Path tmp = dest.resolveSibling(dest.getFileName() + ".tmp");
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 1);
        root.putLong("NextSeq", nextSeq);
        ListTag list = new ListTag();
        for (JournalEntry e : entries) {
            list.add(e.save());
        }
        root.put("Entries", list);
        try {
            Files.createDirectories(dest.getParent());
            NbtIo.writeCompressed(root, tmp.toFile());
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                out.force(true);
            }
            try {
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            LOG.error("Unable to flush shop recovery journal {}", dest, ex);
            throw new IllegalStateException("Shop storage journal unavailable", ex);
        }
    }

    /**
     * Step 1 on ServerStarted: reconcile WorldRegistry (ledger balances, gold reserves, shop stats,
     * and offline sales reports) for any WAL entry whose txSeq > data.shops.lastSavedTxSeq().
     */
    public void recoverSavedDataOnStartup() {
        WorldRegistry data = WorldRegistry.get(server);
        ensureLoaded(data);
        if (entries.isEmpty()) return;

        long savedSeq = data.shops.lastSavedTxSeq();
        int replayed = 0;
        for (JournalEntry e : entries) {
            if (e.txSeq() <= savedSeq) continue;
            try {
                replayIntoSavedData(data, e);
                data.shops.advanceSavedTxSeq(e.txSeq());
                replayed++;
            } catch (RuntimeException ex) {
                LOG.error("Failed to replay shop WAL entry #{} ({}) into SavedData", e.txSeq(), e.txId(), ex);
            }
        }
        if (replayed > 0) {
            LOG.info("Reconciled {} committed shop transactions into WorldRegistry after restart", replayed);
        }
        // Also reconcile any already-loaded spawn chunks right away
        for (ServerLevel level : server.getAllLevels()) {
            for (JournalEntry e : new ArrayList<>(entries)) {
                if (!e.chestReconciled() && level.dimension().location().equals(e.dimension())
                        && level.hasChunk(e.primaryPos().getX() >> 4, e.primaryPos().getZ() >> 4)) {
                    reconcileChunk(level, new Location(e.dimension(), e.primaryPos().getX() >> 4, e.primaryPos().getZ() >> 4));
                }
            }
        }
    }

    private void replayIntoSavedData(WorldRegistry data, JournalEntry e) {
        PlayerShop shop = data.shops.byId(e.shopId()).orElse(null);
        if (ShopModels.CURRENCY_GOLD.equalsIgnoreCase(e.currency())) {
            if (shop != null) {
                if (e.mode() == ShopMode.SELL) {
                    shop.goldReserve = Math.min(ShopModels.MAX_GOLD_RESERVE, shop.goldReserve + e.grossPrice());
                } else {
                    shop.goldReserve = Math.max(0L, shop.goldReserve - e.grossPrice());
                }
            }
        } else {
            data.replayShopLedgerEntry(
                    e.shopId(),
                    e.mode() == ShopMode.SELL,
                    e.customerId(),
                    e.ownerId(),
                    e.townId(),
                    e.sellerNationId(),
                    e.buyerNationId(),
                    e.importingNationId(),
                    e.productTemplate(),
                    e.totalItems(),
                    e.currency(),
                    e.grossPrice(),
                    e.townTax(),
                    e.customsDuty(),
                    e.netOwnerRevenue(),
                    e.netCustomerPayout()
            );
        }

        if (shop != null) {
            shop.totalTransactions++;
            if (e.mode() == ShopMode.SELL) {
                shop.totalItemsSold += e.totalItems();
                shop.totalRevenueByCurrency.merge(e.currency(), e.netOwnerRevenue(), Long::sum);
            } else {
                shop.totalItemsBought += e.totalItems();
            }
            boolean alreadyRecorded = shop.history.stream().anyMatch(h -> h.txId().equals(e.txId()));
            if (!alreadyRecorded) {
                shop.appendHistory(new TransactionRecord(
                        e.txId(), e.timestampMs(), e.customerId(), e.customerName(),
                        e.mode(), e.totalItems(), e.grossPrice(), e.townTax(), e.customsDuty(), e.currency()
                ));
            }
        }

        if (e.ownerWasOffline()) {
            var rep = data.shops.getOrCreateOfflineReport(e.ownerId());
            if (e.mode() == ShopMode.SELL) {
                rep.recordSale(e.totalItems(), e.currency(), e.netOwnerRevenue());
            } else {
                rep.recordPurchase(e.totalItems(), e.currency(), e.grossPrice());
            }
        }
        data.setDirty();
    }

    /**
     * Step 2 on Chunk Load: reconcile physical ChestBlockEntity stock if chunk .mca lagged behind WAL.
     */
    public void reconcileChunk(ServerLevel level, Location chunkLoc) {
        if (!level.getServer().isSameThread() || level.getServer().overworld() == null) return;
        WorldRegistry data = WorldRegistry.get(server);
        ensureLoaded(data);
        if (entries.isEmpty()) return;

        boolean dirtyWal = false;
        for (int i = 0; i < entries.size(); i++) {
            JournalEntry e = entries.get(i);
            if (e.chestReconciled()) continue;
            if (!e.dimension().equals(chunkLoc.dimension())) continue;
            if ((e.primaryPos().getX() >> 4) != chunkLoc.x() || (e.primaryPos().getZ() >> 4) != chunkLoc.z()) continue;
            if (!level.hasChunk(chunkLoc.x(), chunkLoc.z())) continue;

            if (level.getBlockEntity(e.primaryPos()) instanceof ChestBlockEntity primaryBe) {
                long chestSeq = primaryBe.getPersistentData().getLong(NBT_SEQ_KEY);
                if (chestSeq < e.txSeq()) {
                    ChestBlockEntity secondaryBe = (e.secondaryPos() != null
                            && level.hasChunk(e.secondaryPos().getX() >> 4, e.secondaryPos().getZ() >> 4)
                            && level.getBlockEntity(e.secondaryPos()) instanceof ChestBlockEntity sbe) ? sbe : null;
                    if (e.mode() == ShopMode.SELL) {
                        ShopStockHelper.forceDrainFromChests(primaryBe, secondaryBe, e.productTemplate(), e.totalItems());
                    } else {
                        ShopStockHelper.forceInsertIntoChests(primaryBe, secondaryBe, e.productTemplate(), e.totalItems());
                    }
                    markChestSeq(primaryBe, secondaryBe, e.txSeq());
                    LOG.info("Reconciled chest inventory for shop {} at WAL seq #{}", e.shopId(), e.txSeq());
                }
                entries.set(i, e.withChestReconciled(true));
                dirtyWal = true;

                PlayerShop shop = data.shops.byId(e.shopId()).orElse(null);
                if (shop != null) {
                    ShopSignManager.refreshShop(level, data, shop);
                }
            }
        }
        if (dirtyWal) {
            pruneCompleted(data);
            flushToDisk(data);
        }
    }

    /**
     * Step 3 on Player Login: reconcile player inventory if playerdata/<uuid>.dat lagged behind WAL.
     */
    public void reconcilePlayer(ServerPlayer player) {
        if (player == null || !server.isSameThread()) return;
        WorldRegistry data = WorldRegistry.get(server);
        ensureLoaded(data);
        if (entries.isEmpty()) return;

        UUID pid = player.getUUID();
        long playerSeq = player.getPersistentData().getLong(NBT_SEQ_KEY);
        boolean dirtyWal = false;

        for (int i = 0; i < entries.size(); i++) {
            JournalEntry e = entries.get(i);
            if (!e.customerId().equals(pid)) continue;
            if (e.playerReconciled() || playerSeq >= e.txSeq()) {
                if (!e.playerReconciled()) {
                    entries.set(i, e.withPlayerReconciled(true));
                    dirtyWal = true;
                }
                continue;
            }

            // Player .dat is older than this committed WAL transaction -> bring player inventory forward!
            if (e.mode() == ShopMode.SELL) {
                if (ShopModels.CURRENCY_GOLD.equalsIgnoreCase(e.currency())) {
                    GoldCosts.takeGold(player, (int) Math.min(Integer.MAX_VALUE, e.grossPrice()));
                }
                ShopStockHelper.giveItemsToPlayer(player, e.productTemplate(), e.totalItems());
            } else {
                ShopStockHelper.drainItemsFromPlayer(player, e.productTemplate(), e.totalItems());
                if (ShopModels.CURRENCY_GOLD.equalsIgnoreCase(e.currency())) {
                    GoldCosts.giveGold(player, (int) Math.min(Integer.MAX_VALUE, e.netCustomerPayout()));
                }
            }
            player.getPersistentData().putLong(NBT_SEQ_KEY, e.txSeq());
            playerSeq = e.txSeq();
            entries.set(i, e.withPlayerReconciled(true));
            dirtyWal = true;
            LOG.info("Reconciled player {} inventory at shop WAL seq #{}", player.getGameProfile().getName(), e.txSeq());
        }

        if (dirtyWal) {
            pruneCompleted(data);
            flushToDisk(data);
        }
    }

    public static void markChestSeq(ChestBlockEntity primary, ChestBlockEntity secondary, long seq) {
        if (primary != null) {
            primary.getPersistentData().putLong(NBT_SEQ_KEY, seq);
            primary.setChanged();
        }
        if (secondary != null) {
            secondary.getPersistentData().putLong(NBT_SEQ_KEY, seq);
            secondary.setChanged();
        }
    }

    private void pruneCompleted(WorldRegistry data) {
        long savedSeq = data.shops.lastSavedTxSeq();
        Iterator<JournalEntry> it = entries.iterator();
        while (it.hasNext() && entries.size() > 32) {
            JournalEntry e = it.next();
            if (e.txSeq() <= savedSeq && e.chestReconciled() && e.playerReconciled()) {
                it.remove();
            }
        }
    }
}
