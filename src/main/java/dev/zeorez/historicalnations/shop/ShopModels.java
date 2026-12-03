package dev.zeorez.historicalnations.shop;

import dev.zeorez.historicalnations.core.Territory.Location;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Persistent models, permission flags, transaction history records, and bounded network DTOs
 * for Historical Nations Core v12.3.0 Player Chest Shops & Market Economy.
 *
 * Strictly zero client-only imports so Dedicated Servers never load Dist.CLIENT classes.
 */
public final class ShopModels {
    public static final String CURRENCY_GOLD = "GOLD";
    public static final int MAX_HISTORY_PER_SHOP = 64;
    public static final int HISTORY_PAGE_SIZE = 8;
    public static final long MAX_GOLD_RESERVE = 640_000L;
    public static final long MAX_NATIONAL_PRICE = 1_000_000_000_000L;
    public static final long MAX_GOLD_PRICE = 64_000L;

    private ShopModels() {}

    public enum ShopMode {
        SELL,
        BUY
    }

    public enum ShopStatus {
        ACTIVE,
        DISABLED,
        EVACUATING
    }

    public enum SignVisualState {
        ACTIVE_OK,
        LOW_STOCK,
        OUT_OF_STOCK,
        CHEST_FULL,
        NO_FUNDS,
        OCCUPIED,
        DISABLED
    }

    public enum StaffPermission {
        DEPOSIT_STOCK,
        VIEW_STOCK,
        VIEW_MANAGEMENT,
        WITHDRAW_STOCK,
        CHANGE_PRICE,
        CHANGE_MODE;

        public static EnumSet<StaffPermission> defaultStaffSet() {
            return EnumSet.of(DEPOSIT_STOCK, VIEW_STOCK, VIEW_MANAGEMENT);
        }
    }

    public record BlockKey(ResourceLocation dimension, BlockPos pos) {
        public BlockKey(ResourceLocation dimension, BlockPos pos) {
            this.dimension = Objects.requireNonNull(dimension);
            this.pos = Objects.requireNonNull(pos).immutable();
        }
    }

    public record SignSnapshot(SignVisualState state, String line1, String line2, String line3, String line4) {}

    public record TransactionRecord(
            UUID txId,
            long timestampMs,
            UUID customerId,
            String customerName,
            ShopMode mode,
            int itemCount,
            long grossPrice,
            long townTax,
            long customsDuty,
            String currency
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("TxId", txId);
            t.putLong("Time", timestampMs);
            t.putUUID("Customer", customerId);
            t.putString("Name", customerName == null ? "" : customerName);
            t.putString("Mode", mode.name());
            t.putInt("Items", itemCount);
            t.putLong("Gross", grossPrice);
            t.putLong("TownTax", townTax);
            t.putLong("Duty", customsDuty);
            t.putString("Currency", currency);
            return t;
        }

        public static TransactionRecord load(CompoundTag t) {
            if (!t.hasUUID("TxId") || !t.hasUUID("Customer")) return null;
            ShopMode m;
            try {
                m = ShopMode.valueOf(t.getString("Mode"));
            } catch (Exception ex) {
                m = ShopMode.SELL;
            }
            String curr = t.getString("Currency");
            if (curr.isBlank()) curr = CURRENCY_GOLD;
            return new TransactionRecord(
                    t.getUUID("TxId"),
                    t.getLong("Time"),
                    t.getUUID("Customer"),
                    t.getString("Name"),
                    m,
                    Math.max(1, t.getInt("Items")),
                    Math.max(0L, t.getLong("Gross")),
                    Math.max(0L, t.getLong("TownTax")),
                    Math.max(0L, t.getLong("Duty")),
                    curr
            );
        }

        public void write(FriendlyByteBuf b) {
            b.writeUUID(txId);
            b.writeLong(timestampMs);
            b.writeUUID(customerId);
            b.writeUtf(customerName == null ? "" : customerName, 40);
            b.writeEnum(mode);
            b.writeVarInt(itemCount);
            b.writeLong(grossPrice);
            b.writeLong(townTax);
            b.writeLong(customsDuty);
            b.writeUtf(currency, 16);
        }

        public static TransactionRecord read(FriendlyByteBuf b) {
            return new TransactionRecord(
                    b.readUUID(),
                    b.readLong(),
                    b.readUUID(),
                    b.readUtf(40),
                    b.readEnum(ShopMode.class),
                    b.readVarInt(),
                    b.readLong(),
                    b.readLong(),
                    b.readLong(),
                    b.readUtf(16)
            );
        }
    }

    /** Accumulates offline activity for an owner while they are disconnected. */
    public static final class OfflineSalesReport {
        public long itemsSold;
        public long itemsBought;
        public int transactions;
        public final Map<String, Long> netRevenueByCurrency = new TreeMap<>();
        public final Map<String, Long> spentByCurrency = new TreeMap<>();

        public boolean isEmpty() {
            return transactions <= 0 && itemsSold <= 0 && itemsBought <= 0;
        }

        public void recordSale(int items, String currency, long netRevenue) {
            this.itemsSold += items;
            this.transactions++;
            if (netRevenue > 0) {
                this.netRevenueByCurrency.merge(currency, netRevenue, Long::sum);
            }
        }

        public void recordPurchase(int items, String currency, long grossSpent) {
            this.itemsBought += items;
            this.transactions++;
            if (grossSpent > 0) {
                this.spentByCurrency.merge(currency, grossSpent, Long::sum);
            }
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Sold", itemsSold);
            t.putLong("Bought", itemsBought);
            t.putInt("Tx", transactions);
            CompoundTag rev = new CompoundTag();
            netRevenueByCurrency.forEach(rev::putLong);
            t.put("Revenue", rev);
            CompoundTag sp = new CompoundTag();
            spentByCurrency.forEach(sp::putLong);
            t.put("Spent", sp);
            return t;
        }

        public static OfflineSalesReport load(CompoundTag t) {
            OfflineSalesReport r = new OfflineSalesReport();
            r.itemsSold = Math.max(0L, t.getLong("Sold"));
            r.itemsBought = Math.max(0L, t.getLong("Bought"));
            r.transactions = Math.max(0, t.getInt("Tx"));
            CompoundTag rev = t.getCompound("Revenue");
            for (String k : rev.getAllKeys()) {
                long v = rev.getLong(k);
                if (v > 0) r.netRevenueByCurrency.put(k, v);
            }
            CompoundTag sp = t.getCompound("Spent");
            for (String k : sp.getAllKeys()) {
                long v = sp.getLong(k);
                if (v > 0) r.spentByCurrency.put(k, v);
            }
            return r;
        }
    }

    /**
     * Safe evacuation return locker used ONLY when an already-disabled shop chest is physically
     * evicted/cleared after plot ownership transfer, unclaim, or town disbandment so the old owner's
     * stock and gold reserve are never handed to the new plot owner or lost.
     */
    public static final class EvacuatedAssets {
        public long goldIngots;
        public final List<ItemStack> items = new ArrayList<>();

        public boolean isEmpty() {
            return goldIngots <= 0 && items.isEmpty();
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Gold", goldIngots);
            ListTag list = new ListTag();
            for (ItemStack s : items) {
                if (!s.isEmpty()) list.add(s.save(new CompoundTag()));
            }
            t.put("Items", list);
            return t;
        }

        public static EvacuatedAssets load(CompoundTag t) {
            EvacuatedAssets e = new EvacuatedAssets();
            e.goldIngots = Math.max(0L, t.getLong("Gold"));
            for (Tag raw : t.getList("Items", Tag.TAG_COMPOUND)) {
                ItemStack s = ItemStack.of((CompoundTag) raw);
                if (!s.isEmpty()) e.items.add(s);
            }
            return e;
        }
    }

    /**
     * Authoritative persistent Player Chest Shop record.
     * Physical stock NEVER lives here; the Minecraft ChestBlockEntity is the single source of truth for stock.
     */
    public static final class PlayerShop {
        public final UUID shopId;
        public final UUID ownerId;
        public UUID townId;
        public UUID parcelId;
        public final ResourceLocation dimension;
        public final BlockPos primaryPos;
        public BlockPos secondaryPos;
        public BlockPos signPos;

        public ShopMode mode;
        private ItemStack productTemplate; // always count == 1 with exact NBT & ForgeCaps
        public int bulkSize;
        public long price;
        public String currency;
        public final Map<UUID, EnumSet<StaffPermission>> staff = new LinkedHashMap<>();
        public final long createdAtEpochMs;
        public ShopStatus status;
        public long configRevision;

        public long totalItemsSold;
        public long totalItemsBought;
        public long totalTransactions;
        public final Map<String, Long> totalRevenueByCurrency = new TreeMap<>();
        public long goldReserve;
        public final Deque<TransactionRecord> history = new ArrayDeque<>();

        // Transient runtime cache for directory display & deduplicated sign updates (never authoritative for trades!)
        public transient int cachedStock = 0;
        public transient int cachedSpace = 0;
        public transient boolean stockInitialized = false;
        public transient SignSnapshot lastSignSnapshot = null;

        public PlayerShop(
                UUID shopId,
                UUID ownerId,
                UUID townId,
                UUID parcelId,
                ResourceLocation dimension,
                BlockPos primaryPos,
                BlockPos secondaryPos,
                BlockPos signPos,
                ShopMode mode,
                ItemStack productTemplate,
                int bulkSize,
                long price,
                String currency,
                long createdAtEpochMs,
                ShopStatus status,
                long configRevision
        ) {
            this.shopId = Objects.requireNonNull(shopId);
            this.ownerId = Objects.requireNonNull(ownerId);
            this.townId = Objects.requireNonNull(townId);
            this.parcelId = parcelId;
            this.dimension = Objects.requireNonNull(dimension);
            this.primaryPos = Objects.requireNonNull(primaryPos).immutable();
            this.secondaryPos = secondaryPos == null ? null : secondaryPos.immutable();
            this.signPos = signPos == null ? null : signPos.immutable();
            this.mode = mode == null ? ShopMode.SELL : mode;
            this.productTemplate = Objects.requireNonNull(productTemplate).copyWithCount(1);
            this.bulkSize = Math.max(1, bulkSize);
            this.price = Math.max(1L, price);
            this.currency = (currency == null || currency.isBlank()) ? CURRENCY_GOLD : currency.toUpperCase(Locale.ROOT);
            this.createdAtEpochMs = createdAtEpochMs;
            this.status = status == null ? ShopStatus.ACTIVE : status;
            this.configRevision = Math.max(1L, configRevision);
        }

        public ItemStack product() {
            return productTemplate.copyWithCount(1);
        }

        public ItemStack productRef() {
            return productTemplate;
        }

        public boolean isGoldCurrency() {
            return CURRENCY_GOLD.equalsIgnoreCase(currency);
        }

        public Location primaryChunk() {
            return new Location(dimension, primaryPos.getX() >> 4, primaryPos.getZ() >> 4);
        }

        public Location secondaryChunk() {
            return secondaryPos == null
                    ? null
                    : new Location(dimension, secondaryPos.getX() >> 4, secondaryPos.getZ() >> 4);
        }

        public boolean ownsChestPos(ResourceLocation dim, BlockPos pos) {
            if (!dimension.equals(dim) || pos == null) return false;
            return primaryPos.equals(pos) || (secondaryPos != null && secondaryPos.equals(pos));
        }

        public boolean isStaff(UUID playerId) {
            return playerId != null && staff.containsKey(playerId);
        }

        public boolean hasStaffPermission(UUID playerId, StaffPermission perm) {
            if (ownerId.equals(playerId)) return true;
            EnumSet<StaffPermission> set = staff.get(playerId);
            return set != null && set.contains(perm);
        }

        public void bumpRevision() {
            this.configRevision++;
            this.lastSignSnapshot = null;
        }

        public void appendHistory(TransactionRecord record) {
            while (history.size() >= MAX_HISTORY_PER_SHOP) {
                history.removeFirst();
            }
            history.addLast(record);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("ShopId", shopId);
            t.putUUID("Owner", ownerId);
            t.putUUID("Town", townId);
            if (parcelId != null) t.putUUID("Parcel", parcelId);
            t.putString("Dimension", dimension.toString());
            t.putInt("PX", primaryPos.getX());
            t.putInt("PY", primaryPos.getY());
            t.putInt("PZ", primaryPos.getZ());
            if (secondaryPos != null) {
                t.putInt("SX", secondaryPos.getX());
                t.putInt("SY", secondaryPos.getY());
                t.putInt("SZ", secondaryPos.getZ());
            }
            if (signPos != null) {
                t.putInt("SignX", signPos.getX());
                t.putInt("SignY", signPos.getY());
                t.putInt("SignZ", signPos.getZ());
            }
            t.putString("Mode", mode.name());
            t.put("Product", productTemplate.copyWithCount(1).save(new CompoundTag()));
            t.putInt("BulkSize", bulkSize);
            t.putLong("Price", price);
            t.putString("Currency", currency);
            t.putLong("CreatedAt", createdAtEpochMs);
            t.putString("Status", status.name());
            t.putLong("Revision", configRevision);
            t.putLong("TotalSold", totalItemsSold);
            t.putLong("TotalBought", totalItemsBought);
            t.putLong("TotalTx", totalTransactions);
            t.putLong("GoldReserve", goldReserve);
            t.putInt("CachedStock", cachedStock);
            t.putInt("CachedSpace", cachedSpace);

            CompoundTag revTag = new CompoundTag();
            totalRevenueByCurrency.forEach(revTag::putLong);
            t.put("Revenue", revTag);

            ListTag staffList = new ListTag();
            staff.forEach((uid, perms) -> {
                CompoundTag st = new CompoundTag();
                st.putUUID("Player", uid);
                ListTag pList = new ListTag();
                for (StaffPermission p : perms) {
                    pList.add(StringTag.valueOf(p.name()));
                }
                st.put("Perms", pList);
                staffList.add(st);
            });
            t.put("Staff", staffList);

            ListTag histList = new ListTag();
            for (TransactionRecord rec : history) {
                histList.add(rec.save());
            }
            t.put("History", histList);
            return t;
        }

        public static PlayerShop load(CompoundTag t) {
            if (!t.hasUUID("ShopId") || !t.hasUUID("Owner") || !t.hasUUID("Town")) return null;
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("Dimension"));
            if (dim == null || !t.contains("PX", Tag.TAG_INT)) return null;
            ItemStack prod = ItemStack.of(t.getCompound("Product"));
            if (prod.isEmpty()) return null;

            BlockPos primary = new BlockPos(t.getInt("PX"), t.getInt("PY"), t.getInt("PZ"));
            BlockPos secondary = t.contains("SX", Tag.TAG_INT)
                    ? new BlockPos(t.getInt("SX"), t.getInt("SY"), t.getInt("SZ"))
                    : null;
            BlockPos sign = t.contains("SignX", Tag.TAG_INT)
                    ? new BlockPos(t.getInt("SignX"), t.getInt("SignY"), t.getInt("SignZ"))
                    : null;
            UUID parcelId = t.hasUUID("Parcel") ? t.getUUID("Parcel") : null;

            ShopMode mode;
            try {
                mode = ShopMode.valueOf(t.getString("Mode"));
            } catch (Exception ex) {
                mode = ShopMode.SELL;
            }
            ShopStatus status;
            try {
                status = ShopStatus.valueOf(t.getString("Status"));
            } catch (Exception ex) {
                status = ShopStatus.ACTIVE;
            }

            PlayerShop shop = new PlayerShop(
                    t.getUUID("ShopId"),
                    t.getUUID("Owner"),
                    t.getUUID("Town"),
                    parcelId,
                    dim,
                    primary,
                    secondary,
                    sign,
                    mode,
                    prod,
                    Math.max(1, t.getInt("BulkSize")),
                    Math.max(1L, t.getLong("Price")),
                    t.getString("Currency"),
                    t.getLong("CreatedAt"),
                    status,
                    Math.max(1L, t.getLong("Revision"))
            );
            shop.totalItemsSold = Math.max(0L, t.getLong("TotalSold"));
            shop.totalItemsBought = Math.max(0L, t.getLong("TotalBought"));
            shop.totalTransactions = Math.max(0L, t.getLong("TotalTx"));
            shop.goldReserve = Math.max(0L, t.getLong("GoldReserve"));
            shop.cachedStock = Math.max(0, t.getInt("CachedStock"));
            shop.cachedSpace = Math.max(0, t.getInt("CachedSpace"));
            shop.stockInitialized = t.contains("CachedStock", Tag.TAG_INT);

            CompoundTag revTag = t.getCompound("Revenue");
            for (String k : revTag.getAllKeys()) {
                long v = revTag.getLong(k);
                if (v > 0) shop.totalRevenueByCurrency.put(k, v);
            }

            for (Tag rawStaff : t.getList("Staff", Tag.TAG_COMPOUND)) {
                CompoundTag st = (CompoundTag) rawStaff;
                if (!st.hasUUID("Player")) continue;
                EnumSet<StaffPermission> set = EnumSet.noneOf(StaffPermission.class);
                for (Tag rawPerm : st.getList("Perms", Tag.TAG_STRING)) {
                    try {
                        set.add(StaffPermission.valueOf(rawPerm.getAsString()));
                    } catch (Exception ignored) {}
                }
                if (set.isEmpty()) set = StaffPermission.defaultStaffSet();
                shop.staff.put(st.getUUID("Player"), set);
            }

            for (Tag rawHist : t.getList("History", Tag.TAG_COMPOUND)) {
                TransactionRecord rec = TransactionRecord.load((CompoundTag) rawHist);
                if (rec != null) shop.appendHistory(rec);
            }
            return shop;
        }
    }

    // --- Network DTOs ---

    public record StaffViewDto(UUID playerId, String playerName, int permMask) {
        public static int toMask(EnumSet<StaffPermission> set) {
            int m = 0;
            if (set != null) {
                for (StaffPermission p : set) m |= (1 << p.ordinal());
            }
            return m;
        }

        public boolean has(StaffPermission p) {
            return (permMask & (1 << p.ordinal())) != 0;
        }

        public void write(FriendlyByteBuf b) {
            b.writeUUID(playerId);
            b.writeUtf(playerName, 40);
            b.writeVarInt(permMask);
        }

        public static StaffViewDto read(FriendlyByteBuf b) {
            return new StaffViewDto(b.readUUID(), b.readUtf(40), b.readVarInt());
        }
    }

    public record TradeViewDto(
            UUID shopId,
            long configRevision,
            String ownerName,
            String townName,
            String nationName,
            ShopMode mode,
            ItemStack product,
            int bulkSize,
            long packagePrice,
            String currency,
            int availableStock,
            int availableSpace,
            long customerBalance,
            long ownerAffordablePackages,
            int townTaxPct,
            int customsTariffBps,
            boolean tradeAllowed,
            String statusReason,
            boolean viewerCanManage
    ) {
        public void write(FriendlyByteBuf b) {
            b.writeUUID(shopId);
            b.writeLong(configRevision);
            b.writeUtf(ownerName, 40);
            b.writeUtf(townName, 40);
            b.writeUtf(nationName, 40);
            b.writeEnum(mode);
            b.writeItem(product);
            b.writeVarInt(bulkSize);
            b.writeLong(packagePrice);
            b.writeUtf(currency, 16);
            b.writeVarInt(availableStock);
            b.writeVarInt(availableSpace);
            b.writeLong(customerBalance);
            b.writeLong(ownerAffordablePackages);
            b.writeVarInt(townTaxPct);
            b.writeVarInt(customsTariffBps);
            b.writeBoolean(tradeAllowed);
            b.writeUtf(statusReason == null ? "" : statusReason, 128);
            b.writeBoolean(viewerCanManage);
        }

        public static TradeViewDto read(FriendlyByteBuf b) {
            return new TradeViewDto(
                    b.readUUID(),
                    b.readLong(),
                    b.readUtf(40),
                    b.readUtf(40),
                    b.readUtf(40),
                    b.readEnum(ShopMode.class),
                    b.readItem(),
                    b.readVarInt(),
                    b.readLong(),
                    b.readUtf(16),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readLong(),
                    b.readLong(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readUtf(128),
                    b.readBoolean()
            );
        }
    }

    public record ManagementViewDto(
            UUID shopId,
            long configRevision,
            boolean viewerIsOwner,
            int viewerPermMask,
            String ownerName,
            String townName,
            ShopMode mode,
            ShopStatus status,
            boolean occupied,
            ItemStack product,
            int bulkSize,
            long price,
            String currency,
            int currentStock,
            int availableSpace,
            long goldReserve,
            long ownerWalletBalance,
            int playerGoldInInventory,
            long totalItemsSold,
            long totalItemsBought,
            long totalTransactions,
            String revenueSummary,
            List<String> availableCurrencies,
            List<StaffViewDto> staff,
            int historyPage,
            int historyTotalPages,
            List<TransactionRecord> historyRows
    ) {
        public boolean canChangePrice() {
            return viewerIsOwner || (viewerPermMask & (1 << StaffPermission.CHANGE_PRICE.ordinal())) != 0;
        }

        public boolean canChangeMode() {
            return viewerIsOwner || (viewerPermMask & (1 << StaffPermission.CHANGE_MODE.ordinal())) != 0;
        }

        public void write(FriendlyByteBuf b) {
            b.writeUUID(shopId);
            b.writeLong(configRevision);
            b.writeBoolean(viewerIsOwner);
            b.writeVarInt(viewerPermMask);
            b.writeUtf(ownerName, 40);
            b.writeUtf(townName, 40);
            b.writeEnum(mode);
            b.writeEnum(status);
            b.writeBoolean(occupied);
            b.writeItem(product);
            b.writeVarInt(bulkSize);
            b.writeLong(price);
            b.writeUtf(currency, 16);
            b.writeVarInt(currentStock);
            b.writeVarInt(availableSpace);
            b.writeLong(goldReserve);
            b.writeLong(ownerWalletBalance);
            b.writeVarInt(playerGoldInInventory);
            b.writeLong(totalItemsSold);
            b.writeLong(totalItemsBought);
            b.writeLong(totalTransactions);
            b.writeUtf(revenueSummary, 160);

            b.writeVarInt(availableCurrencies.size());
            for (String c : availableCurrencies) b.writeUtf(c, 16);

            b.writeVarInt(staff.size());
            for (StaffViewDto s : staff) s.write(b);

            b.writeVarInt(historyPage);
            b.writeVarInt(historyTotalPages);
            b.writeVarInt(historyRows.size());
            for (TransactionRecord r : historyRows) r.write(b);
        }

        public static ManagementViewDto read(FriendlyByteBuf b) {
            UUID shopId = b.readUUID();
            long rev = b.readLong();
            boolean isOwner = b.readBoolean();
            int mask = b.readVarInt();
            String ownerName = b.readUtf(40);
            String townName = b.readUtf(40);
            ShopMode mode = b.readEnum(ShopMode.class);
            ShopStatus status = b.readEnum(ShopStatus.class);
            boolean occ = b.readBoolean();
            ItemStack prod = b.readItem();
            int bulk = b.readVarInt();
            long price = b.readLong();
            String curr = b.readUtf(16);
            int stock = b.readVarInt();
            int space = b.readVarInt();
            long goldRes = b.readLong();
            long wallet = b.readLong();
            int invGold = b.readVarInt();
            long sold = b.readLong();
            long bought = b.readLong();
            long txs = b.readLong();
            String revSum = b.readUtf(160);

            int cc = Math.min(256, b.readVarInt());
            List<String> currs = new ArrayList<>(cc);
            for (int i = 0; i < cc; i++) currs.add(b.readUtf(16));

            int sc = Math.min(100, b.readVarInt());
            List<StaffViewDto> staff = new ArrayList<>(sc);
            for (int i = 0; i < sc; i++) staff.add(StaffViewDto.read(b));

            int hPage = b.readVarInt();
            int hPages = b.readVarInt();
            int hc = Math.min(32, b.readVarInt());
            List<TransactionRecord> hist = new ArrayList<>(hc);
            for (int i = 0; i < hc; i++) hist.add(TransactionRecord.read(b));

            return new ManagementViewDto(
                    shopId, rev, isOwner, mask, ownerName, townName, mode, status, occ,
                    prod, bulk, price, curr, stock, space, goldRes, wallet, invGold,
                    sold, bought, txs, revSum, currs, staff, hPage, hPages, hist
            );
        }
    }

    /** Lightweight visual entry synced per watched chunk for 3D floating item rendering. */
    public record ChunkVisualEntry(BlockPos primaryPos, BlockPos secondaryPos, ItemStack displayItem, boolean enabled) {
        public void write(FriendlyByteBuf b) {
            b.writeBlockPos(primaryPos);
            b.writeNullable(secondaryPos, FriendlyByteBuf::writeBlockPos);
            b.writeItem(displayItem);
            b.writeBoolean(enabled);
        }

        public static ChunkVisualEntry read(FriendlyByteBuf b) {
            return new ChunkVisualEntry(
                    b.readBlockPos(),
                    b.readNullable(FriendlyByteBuf::readBlockPos),
                    b.readItem(),
                    b.readBoolean()
            );
        }
    }

    /** Public town-level market summary synced to the Political World Map TRADE & MARKETS layer. */
    public record TownMarketOverlay(UUID townId, int activeShops, long totalTransactions, int shoppingDistricts) {
        public void write(FriendlyByteBuf b) {
            b.writeUUID(townId);
            b.writeVarInt(activeShops);
            b.writeVarLong(totalTransactions);
            b.writeVarInt(shoppingDistricts);
        }

        public static TownMarketOverlay read(FriendlyByteBuf b) {
            return new TownMarketOverlay(b.readUUID(), b.readVarInt(), b.readVarLong(), b.readVarInt());
        }
    }
}
