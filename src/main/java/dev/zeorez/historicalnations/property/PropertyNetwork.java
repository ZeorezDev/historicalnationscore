package dev.zeorez.historicalnations.property;

import com.mojang.authlib.GameProfile;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.agriculture.AgricultureNetwork;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.core.WorldRegistry.AccountKind;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.property.PropertyModels.*;
import dev.zeorez.historicalnations.property.PropertyOwnership.CollectiveRole;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import dev.zeorez.historicalnations.property.PropertyService.ResolvedParcel;
import dev.zeorez.historicalnations.property.PropertyService.SalePreview;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import javax.annotation.Nullable;
import java.util.*;

import static net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT;
import static net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER;

/**
 * Authoritative server-client network protocol for the Universal Plot & Quarter Management GUI
 * and the Property Market Directory.
 *
 * Every mutation is validated strictly server-side through {@link PropertyService} & {@link PlotFunctionService}.
 */
public final class PropertyNetwork {
    private PropertyNetwork() {}

    public static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "property"),
            () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION)
    );

    public enum PlotOp {
        REFRESH,
        RENAME_PARCEL,
        CHANGE_OWNERSHIP,
        TRANSFER_OWNER,
        COLLECTIVE_ADD_MEMBER,
        COLLECTIVE_REMOVE_MEMBER,
        COLLECTIVE_WITHDRAW,
        LIST_FOR_SALE,
        CANCEL_SALE,
        APPROVE_SALE,
        BUY_PARCEL,
        CONFIGURE_RENTAL,
        ACCEPT_RENTAL,
        PAY_RENT,
        RENEW_RENT,
        TOGGLE_AUTO_RENEW,
        END_RENTAL,
        ALLOCATE_PROPERTY,
        REVOKE_ALLOCATION,
        TRUST_ADD,
        TRUST_REMOVE,
        SET_PARCEL_PERM,
        OPEN_FARM_GUI,
        FUNC_EMBASSY,
        FUNC_INN_CONFIG,
        FUNC_INN_CHECKIN,
        FUNC_PUBLIC_CONFIG,
        FUNC_ARENA_CONFIG,
        FUNC_ARENA_TOGGLE_PARTICIPANT,
        FUNC_WILDS_CONFIG,
        FUNC_WILDS_PERMIT,
        FUNC_BANK_CONFIG,
        FUNC_BANK_TREASURY,
        FUNC_STATION_CONFIG,
        FUNC_STATION_LINK_DEPOT,
        FUNC_STATION_TICKET
    }

    public enum MarketTab {
        FOR_SALE,
        FOR_RENT,
        PUBLIC_HOUSING,
        MY_PROPERTIES,
        MY_RENTALS
    }

    public record PlotRequest(
            PlotOp op,
            @Nullable UUID parcelId,
            boolean forceQuarter,
            String arg1,
            String arg2,
            String arg3,
            int serial
    ) {
        public PlotRequest {
            if (arg1 == null) arg1 = "";
            if (arg2 == null) arg2 = "";
            if (arg3 == null) arg3 = "";
            if (arg1.length() > 128 || arg2.length() > 128 || arg3.length() > 128 || serial < 0) {
                throw new IllegalArgumentException("Invalid property request payload");
            }
        }

        void write(FriendlyByteBuf b) {
            b.writeEnum(op);
            b.writeNullable(parcelId, FriendlyByteBuf::writeUUID);
            b.writeBoolean(forceQuarter);
            b.writeUtf(arg1, 128);
            b.writeUtf(arg2, 128);
            b.writeUtf(arg3, 128);
            b.writeVarInt(serial);
        }

        static PlotRequest read(FriendlyByteBuf b) {
            return new PlotRequest(
                    b.readEnum(PlotOp.class),
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readBoolean(),
                    b.readUtf(128),
                    b.readUtf(128),
                    b.readUtf(128),
                    b.readVarInt()
            );
        }
    }

    public record PlotSnapshot(CompoundTag data, Component feedback, boolean success, boolean open) {
        void write(FriendlyByteBuf b) {
            b.writeNbt(data);
            b.writeComponent(feedback);
            b.writeBoolean(success);
            b.writeBoolean(open);
        }

        static PlotSnapshot read(FriendlyByteBuf b) {
            CompoundTag nbt = b.readNbt();
            return new PlotSnapshot(nbt == null ? new CompoundTag() : nbt, b.readComponent(), b.readBoolean(), b.readBoolean());
        }
    }

    public record MarketRequest(
            MarketTab tab,
            String search,
            String kindFilter,
            String ownershipFilter,
            String currencyFilter,
            long maxPrice,
            boolean onlyAvailable,
            @Nullable UUID townScopeId,
            @Nullable UUID nationScopeId,
            int serial
    ) {
        public MarketRequest {
            if (tab == null) tab = MarketTab.FOR_SALE;
            if (search == null) search = "";
            if (kindFilter == null) kindFilter = "";
            if (ownershipFilter == null) ownershipFilter = "";
            if (currencyFilter == null) currencyFilter = "";
            if (search.length() > 48 || kindFilter.length() > 24 || ownershipFilter.length() > 24 || currencyFilter.length() > 12 || serial < 0) {
                throw new IllegalArgumentException("Invalid property market request");
            }
        }

        void write(FriendlyByteBuf b) {
            b.writeEnum(tab);
            b.writeUtf(search, 48);
            b.writeUtf(kindFilter, 24);
            b.writeUtf(ownershipFilter, 24);
            b.writeUtf(currencyFilter, 12);
            b.writeLong(maxPrice);
            b.writeBoolean(onlyAvailable);
            b.writeNullable(townScopeId, FriendlyByteBuf::writeUUID);
            b.writeNullable(nationScopeId, FriendlyByteBuf::writeUUID);
            b.writeVarInt(serial);
        }

        static MarketRequest read(FriendlyByteBuf b) {
            return new MarketRequest(
                    b.readEnum(MarketTab.class),
                    b.readUtf(48),
                    b.readUtf(24),
                    b.readUtf(24),
                    b.readUtf(12),
                    b.readLong(),
                    b.readBoolean(),
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readVarInt()
            );
        }
    }

    public record MarketSnapshot(CompoundTag data, boolean open) {
        void write(FriendlyByteBuf b) {
            b.writeNbt(data);
            b.writeBoolean(open);
        }

        static MarketSnapshot read(FriendlyByteBuf b) {
            CompoundTag nbt = b.readNbt();
            return new MarketSnapshot(nbt == null ? new CompoundTag() : nbt, b.readBoolean());
        }
    }

    private static boolean registered = false;

    public static void register() {
        if (registered) return;
        registered = true;
        int id = 0;
        CHANNEL.messageBuilder(PlotRequest.class, id++, PLAY_TO_SERVER)
                .encoder(PlotRequest::write).decoder(PlotRequest::read)
                .consumerMainThread((req, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender != null) handlePlotRequest(sender, req);
                }).add();
        CHANNEL.messageBuilder(PlotSnapshot.class, id++, PLAY_TO_CLIENT)
                .encoder(PlotSnapshot::write).decoder(PlotSnapshot::read)
                .consumerMainThread((snap, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.zeorez.historicalnations.client.PropertyClientBridge.handlePlotSnapshot(snap)))
                .add();
        CHANNEL.messageBuilder(MarketRequest.class, id++, PLAY_TO_SERVER)
                .encoder(MarketRequest::write).decoder(MarketRequest::read)
                .consumerMainThread((req, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender != null) handleMarketRequest(sender, req);
                }).add();
        CHANNEL.messageBuilder(MarketSnapshot.class, id++, PLAY_TO_CLIENT)
                .encoder(MarketSnapshot::write).decoder(MarketSnapshot::read)
                .consumerMainThread((snap, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.zeorez.historicalnations.client.PropertyClientBridge.handleMarketSnapshot(snap)))
                .add();
    }

    public static void sendPlotToServer(PlotRequest req) {
        CHANNEL.sendToServer(req);
    }

    public static void sendMarketToServer(MarketRequest req) {
        CHANNEL.sendToServer(req);
    }

    /** Server helper to open the Universal Plot Management GUI for the player's current plot or quarter. */
    public static void openPlotForPlayer(ServerPlayer player, boolean requireQuarter, @Nullable UUID explicitParcelId) {
        if (player == null || Justice.refuse(player)) return;
        WorldRegistry data = WorldRegistry.get(player.server);
        ResolvedParcel rp = explicitParcelId != null
                ? PropertyService.resolveById(player.server, data, explicitParcelId)
                : (requireQuarter
                ? PropertyService.resolveAt(player.server, player.serverLevel().dimension().location(), player.blockPosition(), true)
                : PropertyService.resolveEffective(player.server, player.serverLevel().dimension().location(), player.blockPosition()));
        if (rp == null) {
            player.sendSystemMessage(Component.translatable(requireQuarter
                    ? "historical_nations.quarter_missing" : "historical_nations.parcel_land"));
            return;
        }
        CompoundTag snap = buildPlotSnapshot(player.server, data, player, rp);
        CHANNEL.sendTo(new PlotSnapshot(snap, Component.empty(), true, true),
                player.connection.connection, PLAY_TO_CLIENT);
    }

    /** Server helper to open the Property Market Directory for a player. */
    public static void openMarketForPlayer(ServerPlayer player, MarketTab tab, @Nullable UUID townScope, @Nullable UUID nationScope) {
        if (player == null || Justice.refuse(player)) return;
        WorldRegistry data = WorldRegistry.get(player.server);
        MarketRequest req = new MarketRequest(tab, "", "", "", "", 0L, true, townScope, nationScope, 0);
        CompoundTag snap = buildMarketSnapshot(player.server, data, player, req);
        CHANNEL.sendTo(new MarketSnapshot(snap, true), player.connection.connection, PLAY_TO_CLIENT);
    }

    // =========================================================================
    // SERVER REQUEST HANDLERS
    // =========================================================================

    private static void handlePlotRequest(ServerPlayer player, PlotRequest req) {
        if (Justice.refuse(player)) return;
        MinecraftServer server = player.server;
        WorldRegistry data = WorldRegistry.get(server);
        boolean isAdmin = player.hasPermissions(2);
        UUID actor = player.getUUID();

        ResolvedParcel rp = req.parcelId != null
                ? PropertyService.resolveById(server, data, req.parcelId)
                : (req.forceQuarter
                ? PropertyService.resolveAt(server, player.serverLevel().dimension().location(), player.blockPosition(), true)
                : PropertyService.resolveEffective(server, player.serverLevel().dimension().location(), player.blockPosition()));

        if (rp == null) {
            CHANNEL.sendTo(new PlotSnapshot(new CompoundTag(), Component.translatable("historical_nations.parcel_land"), false, false),
                    player.connection.connection, PLAY_TO_CLIENT);
            return;
        }

        if (req.op == PlotOp.OPEN_FARM_GUI) {
            AgricultureNetwork.openFarmGui(player, null);
            return;
        }

        Component feedback = Component.empty();
        boolean ok = true;
        boolean shouldOpen = req.op == PlotOp.REFRESH && req.serial == 0;

        try {
            switch (req.op) {
                case REFRESH -> {}
                case RENAME_PARCEL -> {
                    PropertyService.check(PropertyService.canManageParcel(data, rp, actor, isAdmin), "Insufficient permissions.");
                    String name = PropertyService.cleanText(req.arg1, 48);
                    rp.parcel.name = name;
                    rp.gov.bumpRevision();
                    PropertyService.markParcelMutated(server, data, rp.location);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case CHANGE_OWNERSHIP -> {
                    OwnershipModel target = OwnershipModel.parse(req.arg1);
                    PropertyService.changeOwnershipModel(server, data, rp, actor, isAdmin, target, req.arg2);
                    feedback = Component.translatable("hn.property.fb.ownership_updated",
                            Component.translatable(target.titleKey));
                }
                case TRANSFER_OWNER -> {
                    UUID targetId = resolvePlayerUuid(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found: " + req.arg1);
                    PropertyService.transferDirectOwnership(server, data, rp, actor, isAdmin, targetId);
                    feedback = Component.translatable("hn.property.fb.transferred", req.arg1);
                }
                case COLLECTIVE_ADD_MEMBER -> {
                    UUID targetId = resolvePlayerUuid(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found: " + req.arg1);
                    CollectiveRole role = CollectiveRole.parse(req.arg2);
                    if (role == null) role = CollectiveRole.MEMBER;
                    PropertyService.addOrUpdateCollectiveMember(server, data, rp, actor, isAdmin, targetId, role);
                    feedback = Component.translatable("hn.property.fb.member_updated", req.arg1, role.name());
                }
                case COLLECTIVE_REMOVE_MEMBER -> {
                    UUID targetId = parseUuidOrName(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found.");
                    PropertyService.removeCollectiveMember(server, data, rp, actor, isAdmin, targetId);
                    feedback = Component.translatable("hn.property.fb.member_removed");
                }
                case COLLECTIVE_WITHDRAW -> {
                    long amt = parseLong(req.arg1, 0L);
                    PropertyService.withdrawCollectiveFunds(server, data, rp, actor, isAdmin, amt, req.arg2);
                    feedback = Component.translatable("hn.property.fb.collective_withdrawn", EconomyCommands.format(amt, req.arg2));
                }
                case LIST_FOR_SALE -> {
                    long price = parseLong(req.arg1, -1L);
                    PropertyService.listForSale(server, data, rp, actor, isAdmin, price, req.arg2);
                    feedback = Component.translatable("hn.property.fb.listed_sale", EconomyCommands.format(price, rp.parcel.currency));
                }
                case CANCEL_SALE -> {
                    PropertyService.cancelSaleListing(server, data, rp, actor, isAdmin);
                    feedback = Component.translatable("hn.property.fb.sale_cancelled");
                }
                case APPROVE_SALE -> {
                    UUID buyerId = req.arg1.isBlank() ? null : resolvePlayerUuid(server, req.arg1);
                    PropertyService.approveSaleByGovernment(server, data, rp, actor, isAdmin, buyerId);
                    feedback = Component.translatable("hn.property.fb.sale_approved");
                }
                case BUY_PARCEL -> {
                    long expRev = parseLong(req.arg1, 0L);
                    String txId = req.arg2.isBlank() ? (actor + ":" + rp.parcel.id + ":" + req.serial) : req.arg2;
                    SalePreview done = PropertyService.purchaseParcel(server, data, actor, rp, expRev, txId);
                    feedback = Component.translatable("hn.property.fb.purchased",
                            done.parcelName(), EconomyCommands.format(done.totalCost(), done.currency()));
                }
                case CONFIGURE_RENTAL -> {
                    String[] p = req.arg1.split("\\|", -1);
                    PropertyService.check(p.length >= 9, "Invalid rental offer parameters.");
                    boolean listed = Boolean.parseBoolean(p[0]);
                    long rent = parseLong(p[1], 0L);
                    String cur = p[2];
                    int interval = (int) parseLong(p[3], 7L);
                    int dur = (int) parseLong(p[4], 4L);
                    long dep = parseLong(p[5], 0L);
                    boolean autoRenew = Boolean.parseBoolean(p[6]);
                    boolean foreign = Boolean.parseBoolean(p[7]);
                    boolean histCal = Boolean.parseBoolean(p[8]);
                    EnumSet<PropertyPerm> perms = EnumSet.noneOf(PropertyPerm.class);
                    for (String s : req.arg2.split(",")) {
                        PropertyPerm pp = PropertyPerm.parse(s);
                        if (pp != null) perms.add(pp);
                    }
                    PropertyService.configureRentalOffer(server, data, rp, actor, isAdmin,
                            listed, rent, cur, interval, dur, dep, autoRenew, foreign, histCal, perms.isEmpty() ? null : perms);
                    feedback = Component.translatable(listed ? "hn.property.fb.rental_listed" : "hn.property.fb.rental_unlisted");
                }
                case ACCEPT_RENTAL -> {
                    boolean autoRenew = Boolean.parseBoolean(req.arg1);
                    long expRev = parseLong(req.arg2, 0L);
                    RentalContract c = PropertyService.acceptRentalOffer(server, data, actor, rp, autoRenew, expRev);
                    feedback = Component.translatable("hn.property.fb.lease_signed",
                            EconomyCommands.format(c.rentAmount, c.currency));
                }
                case PAY_RENT -> {
                    PropertyService.payRentPeriod(server, data, rp, actor, false);
                    feedback = Component.translatable("hn.property.fb.rent_paid");
                }
                case RENEW_RENT -> {
                    int extra = Math.max(1, (int) parseLong(req.arg1, 1L));
                    PropertyService.renewRentalLease(server, data, rp, actor, extra);
                    feedback = Component.translatable("hn.property.fb.lease_renewed", extra);
                }
                case TOGGLE_AUTO_RENEW -> {
                    boolean en = Boolean.parseBoolean(req.arg1);
                    PropertyService.setTenantAutoRenew(server, data, rp, actor, en);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case END_RENTAL -> {
                    PropertyService.endRentalContract(server, data, rp, actor, isAdmin, false, "ended via GUI");
                    feedback = Component.translatable("hn.property.fb.lease_terminated");
                }
                case ALLOCATE_PROPERTY -> {
                    UUID targetId = resolvePlayerUuid(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found: " + req.arg1);
                    AllocationMode mode = AllocationMode.parse(req.arg2);
                    PropertyService.check(mode != null, "Invalid allocation mode.");
                    String[] p = req.arg3.split("\\|", -1);
                    long sub = p.length > 0 ? parseLong(p[0], 0L) : 0L;
                    int days = p.length > 1 ? (int) parseLong(p[1], 0L) : 0;
                    String notes = p.length > 2 ? p[2] : "";
                    PropertyService.allocateProperty(server, data, rp, actor, isAdmin, targetId, mode, sub, days, notes);
                    feedback = Component.translatable("hn.property.fb.allocated", req.arg1);
                }
                case REVOKE_ALLOCATION -> {
                    PropertyService.revokeAllocation(server, data, rp, actor, isAdmin);
                    feedback = Component.translatable("hn.property.fb.allocation_revoked");
                }
                case TRUST_ADD -> {
                    PropertyService.check(PropertyService.canManageParcel(data, rp, actor, isAdmin), "Insufficient permissions.");
                    UUID targetId = resolvePlayerUuid(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found: " + req.arg1);
                    rp.parcel.trusted.add(targetId);
                    rp.gov.bumpRevision();
                    PropertyService.markParcelMutated(server, data, rp.location);
                    feedback = Component.translatable("hn.property.fb.trusted_added", req.arg1);
                }
                case TRUST_REMOVE -> {
                    PropertyService.check(PropertyService.canManageParcel(data, rp, actor, isAdmin), "Insufficient permissions.");
                    UUID targetId = parseUuidOrName(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found.");
                    rp.parcel.trusted.remove(targetId);
                    rp.gov.bumpRevision();
                    PropertyService.markParcelMutated(server, data, rp.location);
                    feedback = Component.translatable("hn.property.fb.trusted_removed");
                }
                case SET_PARCEL_PERM -> {
                    PropertyService.check(PropertyService.canManageParcel(data, rp, actor, isAdmin), "Insufficient permissions.");
                    String key = req.arg1.trim().toUpperCase(Locale.ROOT);
                    PropertyService.check(isValidParcelPermKey(key), "Invalid parcel permission key.");
                    if ("clear".equalsIgnoreCase(req.arg2)) rp.parcel.permissions.remove(key);
                    else rp.parcel.permissions.put(key, Boolean.parseBoolean(req.arg2));
                    rp.gov.bumpRevision();
                    PropertyService.markParcelMutated(server, data, rp.location);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_EMBASSY -> {
                    String qNat = req.arg1.strip();
                    UUID natId = qNat.isEmpty() ? null : data.nations().stream()
                            .filter(n -> n.name().equalsIgnoreCase(qNat)).map(Nation::id).findFirst().orElse(null);
                    UUID ambId = req.arg2.isBlank() ? null : resolvePlayerUuid(server, req.arg2);
                    String[] p = req.arg3.split("\\|", 2);
                    boolean open = p.length == 0 || Boolean.parseBoolean(p[0]);
                    String title = p.length > 1 ? p[1] : "";
                    PlotFunctionService.configureEmbassy(server, data, rp, actor, isAdmin, natId, ambId, title, open);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_INN_CONFIG -> {
                    long fee = parseLong(req.arg1, 0L);
                    int hrs = (int) parseLong(req.arg3, 24L);
                    PlotFunctionService.configureInn(server, data, rp, actor, isAdmin, fee, req.arg2, hrs);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_INN_CHECKIN -> {
                    PlotFunctionService.checkInInn(server, data, rp, actor);
                    feedback = Component.translatable("hn.property.msg.inn_checked_in",
                            rp.parcel.name, rp.gov.functionConfig.innStayHours);
                }
                case FUNC_PUBLIC_CONFIG -> {
                    PublicServiceType st = PublicServiceType.parse(req.arg1);
                    long upkeep = parseLong(req.arg2, PropertyConfig.publicServiceDailyUpkeep());
                    String[] p = req.arg3.split("\\|", 2);
                    String cur = p.length > 0 ? p[0] : "";
                    boolean open = p.length <= 1 || Boolean.parseBoolean(p[1]);
                    PlotFunctionService.configurePublicService(server, data, rp, actor, isAdmin, st, upkeep, cur, open);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_ARENA_CONFIG -> {
                    String[] p = req.arg1.split("\\|", -1);
                    PropertyService.check(p.length >= 4, "Invalid arena settings.");
                    PlotFunctionService.configureArena(server, data, rp, actor, isAdmin,
                            Boolean.parseBoolean(p[0]), Boolean.parseBoolean(p[1]),
                            Boolean.parseBoolean(p[2]), Boolean.parseBoolean(p[3]));
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_ARENA_TOGGLE_PARTICIPANT -> {
                    boolean join = !"leave".equalsIgnoreCase(req.arg1);
                    PlotFunctionService.toggleArenaParticipant(server, data, rp, actor, join);
                    feedback = Component.translatable(join ? "hn.property.fb.arena_joined" : "hn.property.fb.arena_left");
                }
                case FUNC_WILDS_CONFIG -> {
                    String[] p = req.arg1.split("\\|", -1);
                    PropertyService.check(p.length >= 4, "Invalid wilds settings.");
                    PlotFunctionService.configureWilds(server, data, rp, actor, isAdmin,
                            Boolean.parseBoolean(p[0]), Boolean.parseBoolean(p[1]),
                            Boolean.parseBoolean(p[2]), Boolean.parseBoolean(p[3]));
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_WILDS_PERMIT -> {
                    UUID targetId = parseUuidOrName(server, req.arg1);
                    PropertyService.check(targetId != null, "Player not found: " + req.arg1);
                    boolean grant = !"revoke".equalsIgnoreCase(req.arg2);
                    PlotFunctionService.toggleWildsPermit(server, data, rp, actor, isAdmin, targetId, grant);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_BANK_CONFIG -> {
                    String[] p = req.arg2.split("\\|", -1);
                    boolean dw = p.length == 0 || Boolean.parseBoolean(p[0]);
                    boolean ex = p.length <= 1 || Boolean.parseBoolean(p[1]);
                    int feeBps = p.length > 2 ? (int) parseLong(p[2], 0L) : 0;
                    PlotFunctionService.configureBank(server, data, rp, actor, isAdmin, req.arg1, dw, ex, feeBps);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_BANK_TREASURY -> {
                    boolean national = "nation".equalsIgnoreCase(req.arg1);
                    boolean deposit = !"withdraw".equalsIgnoreCase(req.arg2);
                    String[] p = req.arg3.split("\\|", 2);
                    long amt = parseLong(p[0], 0L);
                    String cur = p.length > 1 ? p[1] : "";
                    PlotFunctionService.executeBankBranchTreasuryOp(server, data, rp, player, national, deposit, amt, cur);
                    feedback = Component.translatable("historical_nations.payment_done", EconomyCommands.format(amt, cur.isBlank() ? data.officialTownCurrency(rp.townId) : cur));
                }
                case FUNC_STATION_CONFIG -> {
                    StationMode mode = StationMode.parse(req.arg1);
                    String[] p = req.arg3.split("\\|", -1);
                    long fee = p.length > 0 ? parseLong(p[0], 0L) : 0L;
                    String cur = p.length > 1 ? p[1] : "";
                    boolean cargo = p.length <= 2 || Boolean.parseBoolean(p[2]);
                    PlotFunctionService.configureStation(server, data, rp, actor, isAdmin, mode, req.arg2, fee, cur, cargo);
                    feedback = Component.translatable("historical_nations.updated");
                }
                case FUNC_STATION_LINK_DEPOT -> {
                    BlockPos target = findNearbyContainer(player);
                    PropertyService.check(target != null, "Stand next to or look at a chest/barrel inside this STATION parcel.");
                    PlotFunctionService.linkStationCargoDepot(server, data, rp, player.serverLevel(), target, actor, isAdmin);
                    feedback = Component.translatable("hn.property.fb.depot_linked", target.toShortString());
                }
                case FUNC_STATION_TICKET -> {
                    PlotFunctionService.purchaseStationTicket(server, data, rp, actor);
                    feedback = Component.translatable("hn.property.fb.ticket_issued", rp.parcel.name);
                }
                default -> {}
            }
        } catch (RuleViolation rv) {
            ok = false;
            feedback = Component.translatable("historical_nations." + rv.getMessage());
        } catch (IllegalArgumentException ex) {
            ok = false;
            feedback = Component.literal(ex.getMessage());
        }

        // Re-resolve in case ownership/state changed
        ResolvedParcel fresh = PropertyService.resolveById(server, data, rp.parcel.id);
        CompoundTag snap = fresh != null ? buildPlotSnapshot(server, data, player, fresh) : new CompoundTag();
        CHANNEL.sendTo(new PlotSnapshot(snap, feedback, ok, shouldOpen), player.connection.connection, PLAY_TO_CLIENT);
    }

    private static void handleMarketRequest(ServerPlayer player, MarketRequest req) {
        if (Justice.refuse(player)) return;
        WorldRegistry data = WorldRegistry.get(player.server);
        CompoundTag snap = buildMarketSnapshot(player.server, data, player, req);
        CHANNEL.sendTo(new MarketSnapshot(snap, req.serial == 0), player.connection.connection, PLAY_TO_CLIENT);
    }

    // =========================================================================
    // SNAPSHOT BUILDERS
    // =========================================================================

    public static CompoundTag buildPlotSnapshot(MinecraftServer server, WorldRegistry data, ServerPlayer viewer, ResolvedParcel rp) {
        CompoundTag root = new CompoundTag();
        UUID viewerId = viewer.getUUID();
        boolean isAdmin = viewer.hasPermissions(2);
        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        PlotFunctionService.OperationalStatus opStatus = PlotFunctionService.evaluateOperationalStatus(server, data, rp);
        SalePreview sale = PropertyService.previewSale(server, data, viewerId, rp);

        // Identity & Context
        root.putUUID("parcelId", rp.parcel.id);
        root.putString("name", rp.parcel.name);
        root.putString("kind", rp.parcel.kind.name());
        root.putBoolean("isQuarter", rp.isQuarter);
        root.putString("dim", rp.location.dimension().toString());
        root.putInt("chunkX", rp.location.x());
        root.putInt("chunkZ", rp.location.z());
        BlockPos center = parcelCenter(rp);
        root.putInt("blockX", center.getX());
        root.putInt("blockY", center.getY());
        root.putInt("blockZ", center.getZ());
        root.putInt("areaBlocks", PropertyBook.parcelAreaBlocks(rp.view));
        root.putLong("revision", rp.gov.revision);

        Town town = data.getTownById(rp.townId).orElse(null);
        Nation nation = rp.nationId == null ? null : data.getNationById(rp.nationId).orElse(null);
        root.putUUID("townId", rp.townId);
        root.putString("townName", town == null ? "-" : town.name());
        if (nation != null) {
            root.putUUID("nationId", nation.id());
            root.putString("nationName", nation.name());
        } else {
            root.putString("nationName", "");
        }
        root.putString("ideology", policy.ideologyId());
        root.putString("histDate", PropertyService.histDateStr(data));
        root.putBoolean("isAdmin", isAdmin);

        // Legal Ownership & Authority
        root.putString("ownershipModel", rp.gov.ownershipModel.name());
        root.putString("ownerLabel", PropertyService.ownerDisplayName(server, data, rp));
        if (rp.parcel.owner != null) root.putUUID("legalOwnerUuid", rp.parcel.owner);
        root.putBoolean("canManage", PropertyService.canManageParcel(data, rp, viewerId, isAdmin));
        root.putBoolean("canSellTransfer", PropertyService.canSellOrTransfer(data, rp, viewerId, isAdmin));
        root.putBoolean("canManageRentals", PropertyService.canManageRentals(data, rp, viewerId, isAdmin));
        root.putBoolean("canManageFunction", PropertyService.canManageFunction(data, rp, viewerId, isAdmin));
        root.putBoolean("isGovOfficial", isAdmin || PropertyService.isNationOfficial(data, rp.nationId, viewerId)
                || PropertyService.isTownOfficial(data, rp.townId, viewerId));

        // Permitted ownership models under active ideology policy
        CompoundTag permModels = new CompoundTag();
        for (OwnershipModel m : OwnershipModel.values()) {
            permModels.putBoolean(m.name(), policy.permitsOwnership(rp.parcel.kind.name(), m));
        }
        root.put("permittedModels", permModels);

        // Policy summary
        CompoundTag polTag = new CompoundTag();
        polTag.putBoolean("allowSales", policy.permitsSaleForKind(rp.parcel.kind.name()));
        polTag.putBoolean("allowRentals", policy.allowRentals());
        polTag.putBoolean("allowForeignBuy", policy.allowForeignPurchase());
        polTag.putBoolean("allowForeignRent", policy.allowForeignRental());
        polTag.putInt("saleTaxBps", policy.effectiveSaleTaxBps(rp.parcel.kind.name()));
        polTag.putInt("rentalTaxBps", policy.effectiveRentalTaxBps(rp.parcel.kind.name()));
        polTag.putLong("rentCap", policy.rentCap());
        polTag.putBoolean("allowPublicHousing", policy.allowPublicHousing());
        polTag.putBoolean("allowFreeHousing", policy.allowFreeHousing());
        polTag.putBoolean("reqGovApproval", policy.requireGovApprovalSales() && IdeologicalPropertyPolicy.isProductiveKind(rp.parcel.kind.name()));
        root.put("policy", polTag);

        // Operational Status, Active Bonuses & Missing Requirements
        root.putBoolean("operational", opStatus.operational());
        root.putString("statusKey", opStatus.statusKey());
        ListTag bonusList = new ListTag();
        for (String b : opStatus.activeBonuses()) bonusList.add(StringTag.valueOf(b));
        root.put("bonuses", bonusList);
        ListTag missList = new ListTag();
        for (String m : opStatus.missingRequirements()) missList.add(StringTag.valueOf(m));
        root.put("missing", missList);

        // Registered Currencies + Viewer Balances
        ListTag curList = new ListTag();
        CompoundTag balMap = new CompoundTag();
        for (String c : data.registeredCurrencies()) {
            curList.add(StringTag.valueOf(c));
            balMap.putLong(c, data.accountBalance(AccountKind.PLAYER, viewerId, c));
        }
        root.put("currencies", curList);
        root.put("viewerBalances", balMap);
        root.putString("defaultCurrency", data.officialTownCurrency(rp.townId));

        // Sale Section
        CompoundTag saleTag = new CompoundTag();
        saleTag.putBoolean("listed", sale.listed());
        saleTag.putLong("basePrice", sale.basePrice());
        saleTag.putString("currency", sale.currency());
        saleTag.putInt("taxBps", sale.saleTaxBps());
        saleTag.putLong("tax", sale.saleTax());
        saleTag.putLong("total", sale.totalCost());
        saleTag.putBoolean("hasActiveRental", sale.hasActiveRental());
        saleTag.putBoolean("reqGovApproval", sale.requiresGovApproval());
        saleTag.putBoolean("govApproved", sale.govApproved());
        saleTag.putBoolean("eligible", sale.eligible());
        saleTag.putString("denialKey", sale.denialKey());
        root.put("sale", saleTag);

        // Collective Section
        CompoundTag colTag = new CompoundTag();
        colTag.putString("name", rp.gov.collective.collectiveName);
        String colCur = data.officialTownCurrency(rp.townId);
        colTag.putLong("balance", data.accountBalance(AccountKind.COLLECTIVE, rp.parcel.id, colCur));
        colTag.putString("currency", colCur);
        ListTag colMembers = new ListTag();
        for (var e : rp.gov.collective.members.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("id", e.getKey());
            row.putString("name", PropertyService.playerName(server, e.getKey()));
            row.putString("role", e.getValue().name());
            colMembers.add(row);
        }
        colTag.put("members", colMembers);
        root.put("collective", colTag);

        // Rental Offer & Active/Retrieval Contract
        root.put("rentalOffer", rp.gov.rentalOffer.save());
        if (rp.gov.activeRental != null) {
            CompoundTag rc = rp.gov.activeRental.save();
            rc.putString("tenantName", PropertyService.playerName(server, rp.gov.activeRental.tenantId));
            rc.putBoolean("isViewerTenant", viewerId.equals(rp.gov.activeRental.tenantId));
            rc.putLong("escrowHeld", data.accountBalance(AccountKind.ESCROW, rp.gov.activeRental.contractId, rp.gov.activeRental.currency));
            rc.putLong("curHistDay", PropertyService.currentHistoricalDay(data));
            root.put("activeRental", rc);
        }
        if (rp.gov.retrievalRental != null && rp.gov.retrievalRental.inRetrievalWindow(System.currentTimeMillis())) {
            CompoundTag rr = new CompoundTag();
            rr.putUUID("tenantId", rp.gov.retrievalRental.tenantId);
            rr.putString("tenantName", PropertyService.playerName(server, rp.gov.retrievalRental.tenantId));
            rr.putLong("endsAtMs", rp.gov.retrievalRental.retrievalEndsAtMs);
            rr.putBoolean("isViewerTenant", viewerId.equals(rp.gov.retrievalRental.tenantId));
            root.put("retrievalRental", rr);
        }

        // Public Allocation
        if (rp.gov.allocation != null && rp.gov.allocation.isCurrentlyActive(System.currentTimeMillis())) {
            CompoundTag al = rp.gov.allocation.save();
            al.putString("recipientName", PropertyService.playerName(server, rp.gov.allocation.recipientId));
            al.putBoolean("isViewerRecipient", viewerId.equals(rp.gov.allocation.recipientId));
            root.put("allocation", al);
        }

        // Functionality Section (type-specific telemetry & config)
        CompoundTag fn = rp.gov.functionConfig.save();
        fn.putInt("beds", PlotFunctionService.countRegisteredBeds(server, rp.parcel.id));
        fn.putInt("npcResidents", PlotFunctionService.countRegisteredResidents(server, rp.parcel.id));
        if (rp.gov.functionConfig.embassyNationId != null) {
            fn.putString("embassyNationName", data.getNationById(rp.gov.functionConfig.embassyNationId).map(Nation::name).orElse(""));
        }
        if (rp.gov.functionConfig.ambassadorId != null) {
            fn.putString("ambassadorName", PropertyService.playerName(server, rp.gov.functionConfig.ambassadorId));
        }
        fn.putInt("innActiveGuests", PlotFunctionService.countActiveInnGuests(rp.gov.functionConfig, System.currentTimeMillis()));
        fn.putBoolean("innViewerCheckedIn", PlotFunctionService.isCheckedInInnGuest(rp.gov.functionConfig, viewerId, System.currentTimeMillis()));
        fn.putBoolean("arenaViewerJoined", rp.gov.functionConfig.arenaParticipants.contains(viewerId));
        fn.putInt("arenaParticipantCount", rp.gov.functionConfig.arenaParticipants.size());
        ListTag permits = new ListTag();
        for (UUID uid : rp.gov.functionConfig.wildsPermits) {
            CompoundTag r = new CompoundTag();
            r.putUUID("id", uid);
            r.putString("name", PropertyService.playerName(server, uid));
            permits.add(r);
        }
        fn.put("wildsPermitNames", permits);

        // Plot-kind specific cross-system summaries
        if (rp.parcel.kind == Parcel.Kind.APARTMENT || !rp.isQuarter) {
            ListTag qList = new ListTag();
            for (Parcel q : rp.plot.quarters) {
                CompoundTag qr = new CompoundTag();
                qr.putUUID("id", q.id);
                qr.putString("name", q.name);
                qr.putString("kind", q.kind.name());
                ParcelGovernance qg = data.propertyMarket.peek(q.id);
                qr.putString("model", qg == null ? (q.owner != null ? "PRIVATE" : "MUNICIPAL") : qg.ownershipModel.name());
                qr.putString("owner", q.owner == null ? "-" : PropertyService.playerName(server, q.owner));
                qr.putBoolean("forSale", q.price != null);
                if (q.price != null) qr.putString("priceStr", EconomyCommands.format(q.price, q.currency));
                qList.add(qr);
            }
            fn.put("quarters", qList);
        }
        if (rp.parcel.kind == Parcel.Kind.SHOP) {
            var shops = data.shops.inTown(rp.townId).stream()
                    .filter(s -> rp.parcel.id.equals(s.parcelId)).toList();
            fn.putInt("shopCount", shops.size());
            ListTag sl = new ListTag();
            for (var s : shops) {
                CompoundTag sr = new CompoundTag();
                sr.putString("item", s.productRef().getHoverName().getString());
                sr.putString("mode", s.mode.name());
                sr.putLong("price", s.price);
                sr.putString("currency", s.isGoldCurrency() ? "Gold" : s.currency);
                sr.putInt("stock", s.cachedStock);
                sr.putString("owner", PropertyService.playerName(server, s.ownerId));
                sl.add(sr);
            }
            fn.put("shopList", sl);
        }
        if (rp.parcel.kind == Parcel.Kind.INDUSTRIAL) {
            var fac = data.industry.atParcelId(rp.parcel.id);
            if (fac != null) {
                fn.putString("factoryName", fac.name);
                fn.putString("factorySector", fac.sector.name());
                fn.putString("factoryApproval", fac.approval.name());
                fn.putInt("factoryStaff", fac.staff.size());
                fn.putInt("factoryMachines", fac.machines.size());
            }
        }
        if (rp.parcel.kind == Parcel.Kind.BANK) {
            String tCur = data.officialTownCurrency(rp.townId);
            fn.putLong("townBankBal", data.accountBalance(AccountKind.TOWN, rp.townId, tCur));
            fn.putString("townBankCur", tCur);
            if (rp.nationId != null) {
                String nCur = data.officialNationCurrency(rp.nationId);
                fn.putLong("nationBankBal", data.accountBalance(AccountKind.NATION, rp.nationId, nCur));
                fn.putString("nationBankCur", nCur);
            }
        }
        if (rp.parcel.kind == Parcel.Kind.JAIL) {
            fn.putBoolean("jailHasCell", data.justice.cell(rp.townId, rp.location) != null);
            fn.putInt("jailInmates", (int) data.justice.prisoners.values().stream()
                    .filter(s -> rp.townId.equals(s.town) && rp.location.equals(s.cell)).count());
        }
        if (rp.parcel.kind == Parcel.Kind.FARM) {
            var ent = data.agriculture.enterpriseForParcel(rp.parcel.id);
            if (ent != null) {
                fn.putString("farmEnterpriseName", ent.name);
                fn.putString("farmEnterpriseType", ent.type.name());
                fn.putInt("farmEnterpriseParcels", ent.parcelIds.size());
                fn.putInt("farmEnterpriseWorkers", ent.assignedWorkers.size());
            }
        }
        root.put("function", fn);

        // Permissions Section
        ListTag trustedList = new ListTag();
        for (UUID uid : rp.parcel.trusted) {
            CompoundTag tr = new CompoundTag();
            tr.putUUID("id", uid);
            tr.putString("name", PropertyService.playerName(server, uid));
            trustedList.add(tr);
        }
        root.put("trusted", trustedList);
        CompoundTag rulesTag = new CompoundTag();
        rp.parcel.permissions.forEach(rulesTag::putBoolean);
        root.put("rules", rulesTag);
        root.putString("plotGroup", rp.parcel.group == null ? "" : rp.parcel.group);

        // History Section
        ListTag histList = new ListTag();
        for (PropertyHistoryEntry e : rp.gov.history) {
            CompoundTag hr = e.save();
            hr.putString("actorName", PropertyService.playerName(server, e.actorId()));
            histList.add(hr);
        }
        root.put("history", histList);

        return root;
    }

    public static CompoundTag buildMarketSnapshot(MinecraftServer server, WorldRegistry data, ServerPlayer viewer, MarketRequest req) {
        CompoundTag root = new CompoundTag();
        UUID viewerId = viewer.getUUID();
        boolean isAdmin = viewer.hasPermissions(2);
        String search = req.search.trim().toLowerCase(Locale.ROOT);
        long nowMs = System.currentTimeMillis();

        root.putString("tab", req.tab.name());
        root.putString("search", req.search);
        root.putString("kindFilter", req.kindFilter);
        root.putString("ownershipFilter", req.ownershipFilter);
        root.putString("currencyFilter", req.currencyFilter);
        root.putLong("maxPrice", req.maxPrice);
        root.putBoolean("onlyAvailable", req.onlyAvailable);
        if (req.townScopeId != null) {
            root.putUUID("townScopeId", req.townScopeId);
            root.putString("townScopeName", data.getTownById(req.townScopeId).map(Town::name).orElse(""));
        }
        if (req.nationScopeId != null) {
            root.putUUID("nationScopeId", req.nationScopeId);
            root.putString("nationScopeName", data.getNationById(req.nationScopeId).map(Nation::name).orElse(""));
        }

        ListTag curList = new ListTag();
        for (String c : data.registeredCurrencies()) curList.add(StringTag.valueOf(c));
        root.put("currencies", curList);

        ListTag entries = new ListTag();
        TownTerritories territories = new TownTerritories(server);

        for (var entry : data.properties.plots.entrySet()) {
            Location loc = entry.getKey();
            PropertyBook.Plot plot = entry.getValue();
            if (plot == null || plot.unreadable != null) continue;
            var link = territories.verified(loc);
            if (link == null) continue;
            UUID townId = link.town();
            if (req.townScopeId != null && !req.townScopeId.equals(townId)) continue;
            UUID nationId = data.getTownNation(townId).map(Nation::id).orElse(null);
            if (req.nationScopeId != null && !req.nationScopeId.equals(nationId)) continue;

            collectMarketEntry(server, data, viewerId, isAdmin, req, search, nowMs, loc, plot, plot.land, false, townId, nationId, entries);
            for (Parcel q : plot.quarters) {
                collectMarketEntry(server, data, viewerId, isAdmin, req, search, nowMs, loc, plot, q, true, townId, nationId, entries);
            }
            if (entries.size() >= 120) break;
        }

        root.put("entries", entries);
        root.putInt("total", entries.size());
        return root;
    }

    private static void collectMarketEntry(
            MinecraftServer server, WorldRegistry data, UUID viewerId, boolean isAdmin,
            MarketRequest req, String search, long nowMs,
            Location loc, PropertyBook.Plot plot, Parcel p, boolean isQuarter,
            UUID townId, @Nullable UUID nationId, ListTag out
    ) {
        if (out.size() >= 120) return;
        ParcelGovernance g = data.propertyMarket.getOrCreate(p.id, p.owner, townId, p.kind.name());
        PropertyService.syncOwnershipConsistency(data, p, townId, nationId, g);
        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, nationId);

        boolean matchesTab = switch (req.tab) {
            case FOR_SALE -> p.price != null && p.kind != Parcel.Kind.JAIL
                    && canDiscoverListing(data, viewerId, isAdmin, townId, nationId, p, policy, true);
            case FOR_RENT -> g.rentalOffer.listed && !g.hasLiveRental() && p.kind != Parcel.Kind.JAIL
                    && canDiscoverListing(data, viewerId, isAdmin, townId, nationId, p, policy, false);
            case PUBLIC_HOUSING -> g.ownershipModel.isPublicOrCollective()
                    && (p.kind == Parcel.Kind.RESIDENTIAL || p.kind == Parcel.Kind.APARTMENT)
                    && policy.allowPublicHousing()
                    && (!req.onlyAvailable || (!g.hasActiveAllocation(nowMs) && !g.hasLiveRental()))
                    && canDiscoverPublicHousing(data, viewerId, isAdmin, townId, nationId);
            case MY_PROPERTIES -> viewerId.equals(p.owner)
                    || (g.ownershipModel == OwnershipModel.COLLECTIVE && g.collective.isMember(viewerId))
                    || (g.hasActiveAllocation(nowMs) && g.allocation != null && viewerId.equals(g.allocation.recipientId));
            case MY_RENTALS -> (g.activeRental != null && g.activeRental.isLiveLease() && viewerId.equals(g.activeRental.tenantId))
                    || (g.retrievalRental != null && g.retrievalRental.inRetrievalWindow(nowMs) && viewerId.equals(g.retrievalRental.tenantId));
        };
        if (!matchesTab) return;

        if (!req.kindFilter.isBlank() && !p.kind.name().equalsIgnoreCase(req.kindFilter)) return;
        if (!req.ownershipFilter.isBlank() && !g.ownershipModel.name().equalsIgnoreCase(req.ownershipFilter)) return;

        long displayPrice = 0L;
        String displayCurrency = data.officialTownCurrency(townId);
        if (req.tab == MarketTab.FOR_SALE && p.price != null) {
            displayPrice = p.price;
            displayCurrency = p.currency;
        } else if (req.tab == MarketTab.FOR_RENT) {
            displayPrice = g.rentalOffer.rentAmount;
            displayCurrency = g.rentalOffer.currency;
        } else if (req.tab == MarketTab.MY_RENTALS && g.activeRental != null) {
            displayPrice = g.activeRental.rentAmount;
            displayCurrency = g.activeRental.currency;
        } else if (p.price != null) {
            displayPrice = p.price;
            displayCurrency = p.currency;
        }

        if (!req.currencyFilter.isBlank() && !req.currencyFilter.equalsIgnoreCase(displayCurrency)) return;
        if (req.maxPrice > 0L && displayPrice > req.maxPrice) return;

        String townName = data.getTownById(townId).map(Town::name).orElse("-");
        String nationName = nationId == null ? "" : data.getNationById(nationId).map(Nation::name).orElse("");
        if (!search.isEmpty()) {
            boolean hit = p.name.toLowerCase(Locale.ROOT).contains(search)
                    || townName.toLowerCase(Locale.ROOT).contains(search)
                    || nationName.toLowerCase(Locale.ROOT).contains(search)
                    || p.kind.name().toLowerCase(Locale.ROOT).contains(search);
            if (!hit) return;
        }

        BlockPos center = parcelCenterCoords(loc, p);
        CompoundTag row = new CompoundTag();
        row.putUUID("parcelId", p.id);
        row.putString("name", p.name);
        row.putString("kind", p.kind.name());
        row.putBoolean("isQuarter", isQuarter);
        row.putString("ownership", g.ownershipModel.name());
        row.putUUID("townId", townId);
        row.putString("townName", townName);
        row.putString("nationName", nationName);
        row.putLong("price", displayPrice);
        row.putString("currency", displayCurrency);
        row.putBoolean("forSale", p.price != null);
        row.putBoolean("forRent", g.rentalOffer.listed && !g.hasLiveRental());
        row.putBoolean("leased", g.hasLiveRental());
        row.putBoolean("allocated", g.hasActiveAllocation(nowMs));
        row.putInt("blockX", center.getX());
        row.putInt("blockY", center.getY());
        row.putInt("blockZ", center.getZ());
        row.putInt("intervalDays", g.rentalOffer.intervalDays);
        if (g.activeRental != null) {
            row.putString("rentalStatus", g.activeRental.status.name());
        } else if (g.retrievalRental != null && g.retrievalRental.inRetrievalWindow(nowMs)) {
            row.putString("rentalStatus", "RETRIEVAL");
        }
        out.add(row);
    }

    /** Only shows listings the viewer is authorized to discover under town/nation/foreign visibility rules. */
    private static boolean canDiscoverListing(
            WorldRegistry data, UUID viewerId, boolean isAdmin, UUID townId, @Nullable UUID nationId,
            Parcel p, IdeologicalPropertyPolicy policy, boolean isSale
    ) {
        if (isAdmin || viewerId.equals(p.owner)) return true;
        if (p.kind == Parcel.Kind.EMBASSY) return true;
        var vTown = data.getPlayerTown(viewerId).orElse(null);
        if (vTown != null && vTown.id().equals(townId)) return true;
        if (nationId != null && data.isPlayerCitizenOfNation(viewerId, nationId)) return true;
        return isSale ? policy.allowForeignPurchase() : policy.allowForeignRental();
    }

    private static boolean canDiscoverPublicHousing(
            WorldRegistry data, UUID viewerId, boolean isAdmin, UUID townId, @Nullable UUID nationId
    ) {
        if (isAdmin) return true;
        var vTown = data.getPlayerTown(viewerId).orElse(null);
        if (vTown != null && vTown.id().equals(townId)) return true;
        return nationId != null && data.isPlayerCitizenOfNation(viewerId, nationId);
    }

    private static BlockPos parcelCenter(ResolvedParcel rp) {
        return parcelCenterCoords(rp.location, rp.parcel);
    }

    private static BlockPos parcelCenterCoords(Location loc, Parcel p) {
        if (!p.boxes.isEmpty()) {
            var b = p.boxes.get(0);
            return new BlockPos((b.x1() + b.x2()) / 2, (b.y1() + b.y2()) / 2, (b.z1() + b.z2()) / 2);
        }
        return new BlockPos((loc.x() << 4) + 8, 64, (loc.z() << 4) + 8);
    }

    @Nullable
    private static BlockPos findNearbyContainer(ServerPlayer player) {
        var level = player.serverLevel();
        var hit = player.pick(5.0, 1.0F, false);
        if (hit instanceof net.minecraft.world.phys.BlockHitResult bhr
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            if (level.getBlockEntity(bhr.getBlockPos()) instanceof net.minecraft.world.Container) {
                return bhr.getBlockPos();
            }
        }
        BlockPos feet = player.blockPosition();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos p = feet.offset(dx, dy, dz);
                    if (level.getBlockEntity(p) instanceof net.minecraft.world.Container) return p;
                }
            }
        }
        return null;
    }

    @Nullable
    private static UUID resolvePlayerUuid(MinecraftServer server, String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.strip();
        ServerPlayer online = server.getPlayerList().getPlayerByName(clean);
        if (online != null) return online.getUUID();
        if (server.getProfileCache() != null) {
            var prof = server.getProfileCache().get(clean);
            if (prof.isPresent()) return prof.get().getId();
        }
        try { return UUID.fromString(clean); } catch (IllegalArgumentException ignored) { return null; }
    }

    @Nullable
    private static UUID parseUuidOrName(MinecraftServer server, String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return UUID.fromString(raw.strip()); } catch (IllegalArgumentException ignored) {}
        return resolvePlayerUuid(server, raw);
    }

    private static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.strip()); } catch (Exception ignored) { return fallback; }
    }

    private static boolean isValidParcelPermKey(String key) {
        int dot = key.indexOf('.');
        if (dot <= 0 || dot >= key.length() - 1) return false;
        try {
            Parcel.Action.valueOf(key.substring(0, dot));
            Parcel.Group.valueOf(key.substring(dot + 1));
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }
}
