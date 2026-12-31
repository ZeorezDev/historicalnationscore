package dev.zeorez.historicalnations.core;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.time.Instant;
import java.util.*;
import static dev.zeorez.historicalnations.core.WorldRegistry.require;

final class TradeBook {
    final WorldRegistry data;
    private final Map<UUID,TradeOffer> offers = new LinkedHashMap<>();
    private final Map<UUID,Integer> tariffs = new HashMap<>();
    private final Map<UUID,Set<UUID>> bans = new HashMap<>();
    final TradeStatistics stats = new TradeStatistics();
    private Tag unreadable;

    TradeBook(WorldRegistry data) { this.data = data; }
    void available() { require(unreadable == null, "trade_data"); }

    TradeOffer offer(ServerPlayer seller, ServerPlayer buyer, int amount, long price, String currency) {
        available();
        TradeOffer.nearby(seller,buyer);
        UUID origin = data.country(seller.getUUID()).id(), destination = data.country(buyer.getUUID()).id();
        checkBorders(origin,destination);
        var hand = seller.getMainHandItem();
        require(!hand.isEmpty() && amount > 0 && amount <= hand.getCount() && amount <= hand.getMaxStackSize()
                && amount <= 64, "trade_item");
        require(price > 0, "bad_amount");
        expire();
        var offer = new TradeOffer(UUID.randomUUID(), seller.getUUID(),buyer.getUUID(),origin,destination,
                hand.copyWithCount(amount),price,data.ledger.currency(currency),dutyRate(origin,destination,hand),now()+120);
        offer.total();
        require(offers.values().stream().filter(o -> o.seller().equals(offer.seller())).limit(32).count() < 32, "trade_limit");
        offers.put(offer.id(),offer);
        data.setDirty();
        return offer;
    }
    TradeOffer find(UUID id, UUID viewer) {
        available();
        TradeOffer o = offers.get(id);
        require(o != null && (o.buyer().equals(viewer) || o.seller().equals(viewer)), "trade_missing");
        if (o.expires() <= now()) {
            remove(id);
            throw new RuleViolation("trade_expired");
        }
        return o;
    }
    void dismiss(UUID id, UUID actor, boolean deny) {
        var o = find(id,actor);
        require((deny ? o.buyer() : o.seller()).equals(actor), "trade_role");
        remove(id);
    }
    void accept(ServerPlayer buyer, TradeOffer o) {
        require(find(o.id(),buyer.getUUID()) == o && o.buyer().equals(buyer.getUUID()), "trade_role");
        var seller = buyer.server.getPlayerList().getPlayer(o.seller());
        TradeOffer.nearby(seller,buyer);
        require(data.country(seller.getUUID()).id().equals(o.origin()) && data.country(buyer.getUUID()).id().equals(o.destination()),
                "trade_requote");
        checkBorders(o.origin(),o.destination());
        require(dutyRate(o.origin(),o.destination(),o.goods()) == o.tariffBps(), "trade_requote");
        var placement = o.placement(seller,buyer);
        var remainder = seller.getMainHandItem().copyWithCount(seller.getMainHandItem().getCount() - o.goods().getCount());
        data.ledger.settleGoods(o);
        seller.getInventory().items.set(seller.getInventory().selected,remainder.isEmpty() ? ItemStack.EMPTY : remainder);
        placement.forEach(buyer.getInventory().items::set);
        remove(o.id());
        if (!o.origin().equals(o.destination())) {
            stats.completed(o);
            if (isAgriculturalGood(o.goods())) {
                int count = o.goods().getCount();
                long value = o.price();
                var exp = data.agriculture.tradeStats(o.origin());
                exp.exportedItems += count;
                exp.exportValueMinor += value;
                int baseDuty = effectiveDutyRate(o.origin(), o.destination(), ItemStack.EMPTY);
                if (baseDuty > o.tariffBps()) {
                    long saved = Math.max(0L, (value * (baseDuty - o.tariffBps())) / 10_000L);
                    exp.exportAdminSavingsMinor += saved;
                }
                var imp = data.agriculture.tradeStats(o.destination());
                imp.importedItems += count;
                imp.importValueMinor += value;
                data.setDirty();
            }
        }
        seller.getInventory().setChanged();
        buyer.getInventory().setChanged();
    }
    private void remove(UUID id) { offers.remove(id); data.setDirty(); }
    private static long now() { return Instant.now().getEpochSecond(); }
    void expire() {
        long time = now();
        if (offers.values().removeIf(o -> o.expires() <= time)) data.setDirty();
    }
    int tariff(UUID nation) { available(); return tariffs.getOrDefault(nation,0); }
    int effectiveDutyRate(UUID origin, UUID destination) {
        return effectiveDutyRate(origin, destination, ItemStack.EMPTY);
    }
    int effectiveDutyRate(UUID origin, UUID destination, ItemStack goods) {
        if (origin == null || destination == null || origin.equals(destination)) return 0;
        int base = tariff(destination);
        double destEff = dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(data, destination)
                .value(dev.zeorez.historicalnations.ideology.ModifierType.TRADE_EFFICIENCY);
        double origEff = dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(data, origin)
                .value(dev.zeorez.historicalnations.ideology.ModifierType.TRADE_EFFICIENCY);
        double avgEff = (destEff + origEff) * 0.5;
        // Positive trade efficiency lowers cross-border tariff friction; negative (protectionism) adds friction.
        // Zero currency minting: duty is always transferred strictly from buyer to importing nation treasury.
        int adjusted;
        if (Math.abs(avgEff) < 1e-6) {
            adjusted = base;
        } else if (base > 0) {
            adjusted = (int) Math.round(base * Math.max(0.50, Math.min(1.50, 1.0 - avgEff)));
        } else if (avgEff < 0.0) {
            // Protectionist trade friction surcharge when statutory tariff is 0 (e.g., -10% trade efficiency -> +2.0% = 200 bps)
            adjusted = (int) Math.round(Math.abs(avgEff) * 2000.0);
        } else {
            adjusted = 0;
        }
        // Apply exporting nation's Agricultural Export Administration Cost modifier (e.g. Agrarianism -15%) on real agricultural exports!
        if (adjusted > 0 && isAgriculturalGood(goods)) {
            double exportAdmin = dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(data, origin)
                    .value(dev.zeorez.historicalnations.ideology.ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST);
            if (Math.abs(exportAdmin) >= 1e-6) {
                adjusted = (int) Math.round(adjusted * Math.max(0.60, Math.min(1.40, 1.0 + exportAdmin)));
            }
        }
        return Math.max(0, Math.min(5000, adjusted));
    }
    private int dutyRate(UUID origin, UUID destination, ItemStack goods) { return effectiveDutyRate(origin, destination, goods); }

    public static boolean isAgriculturalGood(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.is(dev.zeorez.historicalnations.population.PopulationService.FOOD_TAG)) return true;
        if (stack.is(net.minecraftforge.common.Tags.Items.CROPS) || stack.is(net.minecraftforge.common.Tags.Items.SEEDS)) return true;
        if (stack.is(net.minecraft.tags.ItemTags.WOOL)) return true;
        var item = stack.getItem();
        return item == net.minecraft.world.item.Items.WHEAT
                || item == net.minecraft.world.item.Items.HAY_BLOCK
                || item == net.minecraft.world.item.Items.BREAD
                || item == net.minecraft.world.item.Items.CARROT
                || item == net.minecraft.world.item.Items.POTATO
                || item == net.minecraft.world.item.Items.BAKED_POTATO
                || item == net.minecraft.world.item.Items.BEETROOT
                || item == net.minecraft.world.item.Items.MELON_SLICE
                || item == net.minecraft.world.item.Items.MELON
                || item == net.minecraft.world.item.Items.PUMPKIN
                || item == net.minecraft.world.item.Items.SUGAR_CANE
                || item == net.minecraft.world.item.Items.SUGAR
                || item == net.minecraft.world.item.Items.COCOA_BEANS
                || item == net.minecraft.world.item.Items.SWEET_BERRIES
                || item == net.minecraft.world.item.Items.EGG
                || item == net.minecraft.world.item.Items.MILK_BUCKET
                || item == net.minecraft.world.item.Items.LEATHER
                || item == net.minecraft.world.item.Items.BEEF
                || item == net.minecraft.world.item.Items.COOKED_BEEF
                || item == net.minecraft.world.item.Items.PORKCHOP
                || item == net.minecraft.world.item.Items.COOKED_PORKCHOP
                || item == net.minecraft.world.item.Items.MUTTON
                || item == net.minecraft.world.item.Items.COOKED_MUTTON
                || item == net.minecraft.world.item.Items.CHICKEN
                || item == net.minecraft.world.item.Items.COOKED_CHICKEN
                || item == net.minecraft.world.item.Items.APPLE;
    }
    void tariff(UUID actor,int bps) {
        available();
        var nation = data.country(actor);
        require(dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageTrade(data, nation, actor), "leader_only");
        setTariffByLaw(nation.id(), bps);
    }
    void setTariffByLaw(UUID nation, int bps) {
        available();
        require(bps >= 0 && bps <= 5000, "trade_rate");
        if (bps == 0) tariffs.remove(nation);
        else tariffs.put(nation, bps);
        data.setDirty();
    }
    Set<UUID> bans(UUID nation) { available(); return bans.getOrDefault(nation,Set.of()); }
    List<UUID> bannedBy(UUID nation) {
        available();
        return bans.entrySet().stream().filter(e -> e.getValue().contains(nation)).map(Map.Entry::getKey).sorted().toList();
    }
    void embargo(UUID actor, UUID target, boolean add) {
        available();
        var nation = data.country(actor);
        require(dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageTrade(data, nation, actor), "leader_only");
        setEmbargoByLaw(nation.id(), target, add);
    }
    void setEmbargoByLaw(UUID nation, UUID target, boolean add) {
        available();
        require(!nation.equals(target), "trade_self_ban");
        boolean changed;
        if (add) changed = bans.computeIfAbsent(nation, k -> new HashSet<>()).add(target);
        else changed = bans.containsKey(nation) && bans.get(nation).remove(target);
        if (changed) {
            var n1 = data.getNationById(nation).orElse(null);
            var n2 = data.getNationById(target).orElse(null);
            if (n1 != null && n2 != null) {
                dev.zeorez.historicalnations.chronicle.ChronicleService.onEmbargoChanged(data, n1, n2, add, null);
            }
        }
        data.setDirty();
    }
    private void checkBorders(UUID origin, UUID destination) {
        require(!bans(origin).contains(destination) && !bans(destination).contains(origin), "trade_embargo");
    }
    void disband(UUID nation) {
        available();
        tariffs.remove(nation);
        bans.remove(nation);
        bans.values().forEach(set -> set.remove(nation));
        offers.values().removeIf(o -> o.origin().equals(nation) || o.destination().equals(nation));
        data.setDirty();
    }

    void save(CompoundTag root) {
        if (unreadable != null) { root.put("Trade",unreadable.copy()); return; }
        var t = new CompoundTag();
        t.putInt("Version",1);
        var active = new ListTag();
        offers.values().forEach(o -> active.add(o.save()));
        t.put("Offers",active);
        var policies = new ListTag();
        for (var nation : data.nations()) {
            int rate = tariff(nation.id());
            var targets = bans(nation.id());
            if (rate == 0 && targets.isEmpty()) continue;
            var row = new CompoundTag();
            row.putUUID("Nation",nation.id());
            row.putInt("Tariff",rate);
            var list = new ListTag();
            targets.forEach(id -> list.add(NbtUtils.createUUID(id)));
            row.put("Targets",list);
            policies.add(row);
        }
        t.put("Policies",policies);
        t.put("Stats",stats.save());
        root.put("Trade",t);
    }
    void load(CompoundTag root) {
        var raw = root.get("Trade");
        if (raw == null) return;
        try {
            if (!(raw instanceof CompoundTag t) || t.getInt("Version") != 1) throw new IllegalArgumentException("version");
            for (Tag entry : list(t,"Offers",Tag.TAG_COMPOUND)) {
                var o = TradeOffer.read((CompoundTag)entry);
                if (o.expires() > now() && offers.putIfAbsent(o.id(),o) != null) throw new IllegalArgumentException("duplicate offer");
            }
            for (Tag entry : list(t,"Policies",Tag.TAG_COMPOUND)) {
                var row = (CompoundTag)entry;
                UUID nation = row.getUUID("Nation");
                int rate = row.getInt("Tariff");
                require(row.contains("Tariff",Tag.TAG_INT) && rate >= 0 && rate <= 5000 && !bans.containsKey(nation), "trade_data");
                var targets = new HashSet<UUID>();
                for (Tag target : list(row,"Targets",Tag.TAG_INT_ARRAY)) targets.add(NbtUtils.loadUUID(target));
                bans.put(nation,targets);
                tariffs.put(nation,rate);
            }
            stats.load(list(t,"Stats",Tag.TAG_COMPOUND));
        } catch (RuntimeException ex) {
            unreadable = raw.copy();
            offers.clear();
            LogUtils.getLogger().error("Trade records locked. Restore from a world backup.",ex);
        }
    }
    static ListTag list(CompoundTag t,String name,int type) {
        if (!(t.get(name) instanceof ListTag list) || !list.isEmpty() && list.getElementType() != type)
            throw new IllegalArgumentException(name);
        return list;
    }
}
