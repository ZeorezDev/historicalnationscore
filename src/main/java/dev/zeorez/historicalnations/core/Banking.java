package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.api.EconomyApi;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import static dev.zeorez.historicalnations.core.Ledger.Account;
import static dev.zeorez.historicalnations.core.WorldRegistry.require;

/** Checks the server thread on every call, including calls through a retained API handle. */
public final class Banking implements EconomyApi {
    private final MinecraftServer server;
    private Banking(MinecraftServer server) { this.server = server; }
    public static Banking get(MinecraftServer server) { return new Banking(server); }
    private WorldRegistry data() { return WorldRegistry.get(server); }
    public String currency(String code) { return data().ledger.currency(code); }
    private UUID actor(ServerPlayer player) {
        require(player.server == server, "invalid_actor");
        return player.getUUID();
    }
    public long getBalance(UUID player) { return getBalance(player, REFERENCE); }
    public long getBalance(UUID player, String currency) { return data().ledger.balance(Account.player(player).in(currency(currency))); }
    public long getTownBalance(UUID town) { return getTownBalance(town, REFERENCE); }
    public long getTownBalance(UUID town, String currency) {
        var registry = data();
        require(registry.getTownById(town).isPresent(), "unknown_town");
        return registry.ledger.balance(Account.town(town).in(currency(currency)));
    }
    public long getNationBalance(UUID nation) { return getNationBalance(nation, REFERENCE); }
    public long getNationBalance(UUID nation, String currency) {
        var registry = data();
        require(registry.getNationById(nation).isPresent(), "unknown_nation");
        return registry.ledger.balance(Account.nation(nation).in(currency(currency)));
    }
    public void transfer(ServerPlayer payer, UUID recipient, long amount) { transfer(payer, recipient, amount, REFERENCE); }
    public void transfer(ServerPlayer payer, UUID recipient, long amount, String currency) {
        var id = actor(payer);
        String code = currency(currency);
        data().ledger.post(Account.player(id).in(code), Account.player(Objects.requireNonNull(recipient)).in(code), amount, id.toString(), "payment");
    }
    Ledger.Account bank(ServerPlayer member, Bank kind, boolean leadership) {
        var id = actor(member);
        var registry = data();
        if (kind == Bank.TOWN) {
            var town = registry.home(id);
            require(!leadership || town.mayor().equals(id), "mayor_only");
            return Account.town(town.id());
        }
        var nation = registry.country(id);
        require(!leadership || registry.isNationLeader(id), "leader_only");
        return Account.nation(nation.id());
    }
    public void deposit(ServerPlayer member, Bank kind, long amount) { deposit(member, kind, amount, REFERENCE); }
    public void deposit(ServerPlayer member, Bank kind, long amount, String currency) {
        var target = bank(member, kind, false);
        var id = member.getUUID();
        String code = currency(currency);
        data().ledger.post(Account.player(id).in(code), target.in(code), amount, id.toString(), "deposit");
    }
    public void withdraw(ServerPlayer leader, Bank kind, long amount) { withdraw(leader, kind, amount, REFERENCE); }
    public void withdraw(ServerPlayer leader, Bank kind, long amount, String currency) {
        var source = bank(leader, kind, true);
        var id = leader.getUUID();
        String code = currency(currency);
        data().ledger.post(source.in(code), Account.player(id).in(code), amount, id.toString(), "withdrawal");
    }
    @FunctionalInterface interface Arrival { void run() throws com.mojang.brigadier.exceptions.CommandSyntaxException; }
    void travelPayment(ServerPlayer p, Travel.Target target,long fee,String code,Arrival arrive)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var wallet=Account.player(actor(p)).in(currency(code));
        var treasury=(target.national()?Account.nation(target.id()):Account.town(target.id())).in(wallet.currency());
        var ledger=data().ledger;
        ledger.post(wallet,treasury,fee,p.getUUID().toString(),"visitor travel");
        try { arrive.run(); }
        catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException failure) {
            ledger.post(treasury,wallet,fee,p.getUUID().toString(),"travel refund"); throw failure;
        }
    }
    public void paySale(ServerPlayer buyer, UUID town, UUID seller, long price, UUID property) { paySale(buyer, town, seller, price, property, REFERENCE); }
    public void paySale(ServerPlayer buyer, UUID town, UUID seller, long price, UUID property, String currency) {
        var id = actor(buyer);
        var from = Account.player(id).in(currency(currency));
        var to = (seller == null ? Account.town(town) : Account.player(seller)).in(from.currency());
        require(!id.equals(seller), "bad_amount");
        var ledger = data().ledger;
        if (price == 0) ledger.record(from, to, 0, id.toString(), "free allocation " + property);
        else ledger.post(from, to, price, id.toString(), "property sale " + property);
    }

    /**
     * Atomically settles a property sale with optional municipal/national sale tax split.
     * Pre-validates buyer total balance (price + tax) before debiting anything so partial transfers never occur.
     */
    public void settlePropertySale(
            UUID buyerId,
            WorldRegistry.AccountKind sellerKind,
            UUID sellerAccountId,
            long basePrice,
            long saleTax,
            @javax.annotation.Nullable WorldRegistry.AccountKind taxRecipientKind,
            @javax.annotation.Nullable UUID taxRecipientId,
            UUID parcelId,
            String currency
    ) {
        var registry = data();
        var ledger = registry.ledger;
        String code = currency(currency);
        require(basePrice >= 0 && saleTax >= 0, "bad_amount");
        long total = Math.addExact(basePrice, saleTax);
        var from = Account.player(buyerId).in(code);
        var sellerAcc = mapAccount(sellerKind, sellerAccountId, code);
        require(!from.equals(sellerAcc), "bad_amount");
        if (total == 0L) {
            ledger.record(from, sellerAcc, 0L, buyerId.toString(), "free allocation " + parcelId);
            return;
        }
        require(ledger.balance(from) >= total, "insufficient_funds");
        if (basePrice > 0L) {
            ledger.checkTransfer(from, sellerAcc, basePrice);
        }
        Account taxAcc = (saleTax > 0L && taxRecipientKind != null && taxRecipientId != null)
                ? mapAccount(taxRecipientKind, taxRecipientId, code) : null;
        if (saleTax > 0L && taxAcc != null && !from.equals(taxAcc)) {
            ledger.checkTransfer(from, taxAcc, saleTax);
        }
        if (basePrice > 0L) {
            ledger.post(from, sellerAcc, basePrice, buyerId.toString(), "property sale " + parcelId);
        }
        if (saleTax > 0L && taxAcc != null && !from.equals(taxAcc)) {
            ledger.post(from, taxAcc, saleTax, buyerId.toString(), "property sale tax " + parcelId);
        }
    }

    /**
     * Atomically collects a rental period payment (rent + optional tax) and optional initial escrow security deposit.
     * Pre-validates total upfront so a tenant is NEVER left with negative balances or partially charged.
     */
    public void settleRentalPayment(
            UUID tenantId,
            WorldRegistry.AccountKind landlordKind,
            UUID landlordAccountId,
            long rentAmount,
            long rentTax,
            @javax.annotation.Nullable WorldRegistry.AccountKind taxRecipientKind,
            @javax.annotation.Nullable UUID taxRecipientId,
            long depositToEscrow,
            UUID contractId,
            UUID parcelId,
            String currency,
            String actorLabel
    ) {
        var registry = data();
        var ledger = registry.ledger;
        String code = currency(currency);
        require(rentAmount >= 0L && rentTax >= 0L && depositToEscrow >= 0L, "bad_amount");
        long total = Math.addExact(Math.addExact(rentAmount, rentTax), depositToEscrow);
        var from = Account.player(tenantId).in(code);
        var landlordAcc = mapAccount(landlordKind, landlordAccountId, code);
        var escrowAcc = Account.escrow(contractId).in(code);
        Account taxAcc = (rentTax > 0L && taxRecipientKind != null && taxRecipientId != null)
                ? mapAccount(taxRecipientKind, taxRecipientId, code) : null;
        require(ledger.balance(from) >= total, "insufficient_funds");
        if (rentAmount > 0L && !from.equals(landlordAcc)) ledger.checkTransfer(from, landlordAcc, rentAmount);
        if (rentTax > 0L && taxAcc != null && !from.equals(taxAcc)) ledger.checkTransfer(from, taxAcc, rentTax);
        if (depositToEscrow > 0L) ledger.checkTransfer(from, escrowAcc, depositToEscrow);

        String actor = actorLabel == null ? tenantId.toString() : actorLabel;
        if (rentAmount > 0L && !from.equals(landlordAcc)) {
            ledger.post(from, landlordAcc, rentAmount, actor, "property rent " + parcelId);
        } else if (rentAmount == 0L) {
            ledger.record(from, landlordAcc, 0L, actor, "property rent 0 " + parcelId);
        }
        if (rentTax > 0L && taxAcc != null && !from.equals(taxAcc)) {
            ledger.post(from, taxAcc, rentTax, actor, "property rental tax " + parcelId);
        }
        if (depositToEscrow > 0L) {
            ledger.post(from, escrowAcc, depositToEscrow, actor, "rental deposit escrow " + contractId);
        }
    }

    /** Settles held rental escrow deposit on lease end: pays verified arrears to landlord and refunds remainder to tenant. */
    public void releaseRentalEscrow(
            UUID contractId,
            UUID tenantId,
            WorldRegistry.AccountKind landlordKind,
            UUID landlordAccountId,
            long forfeitForArrears,
            String currency,
            String actorLabel
    ) {
        var ledger = data().ledger;
        String code = currency(currency);
        var escrowAcc = Account.escrow(contractId).in(code);
        long held = ledger.balance(escrowAcc);
        if (held <= 0L) return;
        long toLandlord = Math.max(0L, Math.min(held, forfeitForArrears));
        long refund = held - toLandlord;
        String actor = actorLabel == null ? "server" : actorLabel;
        if (toLandlord > 0L) {
            var landlordAcc = mapAccount(landlordKind, landlordAccountId, code);
            ledger.post(escrowAcc, landlordAcc, toLandlord, actor, "rental arrears settlement " + contractId);
        }
        if (refund > 0L) {
            var tenantAcc = Account.player(tenantId).in(code);
            ledger.post(escrowAcc, tenantAcc, refund, actor, "rental deposit refund " + contractId);
        }
    }

    private static Account mapAccount(WorldRegistry.AccountKind kind, UUID id, String code) {
        return switch (kind) {
            case PLAYER -> Account.player(id).in(code);
            case TOWN -> Account.town(id).in(code);
            case NATION -> Account.nation(id).in(code);
            case ESCROW -> Account.escrow(id).in(code);
            case COLLECTIVE -> Account.collective(id).in(code);
        };
    }
}
