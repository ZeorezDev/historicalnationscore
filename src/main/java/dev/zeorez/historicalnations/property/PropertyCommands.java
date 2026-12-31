package dev.zeorez.historicalnations.property;

import com.mojang.brigadier.*;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.*;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.integration.TownTerritories;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import static net.minecraft.commands.Commands.*;

public final class PropertyCommands {
    private PropertyCommands() {}
    static Component msg(String key, Object... args) { return Component.translatable("historical_nations." + key, args); }
    static void require(boolean condition, String key) { if (!condition) throw new RuleViolation(key); }
    interface Operation { Component apply(Cursor c) throws CommandSyntaxException; }

    static final class Cursor {
        final CommandContext<CommandSourceStack> cmd;
        final ServerPlayer player;
        final WorldRegistry data;
        final PropertyBook book;
        final Territory.Location loc;
        final Territory link;
        final PropertyBook.Plot plot;
        final boolean quarter;
        Cursor(CommandContext<CommandSourceStack> cmd, boolean quarter) throws CommandSyntaxException {
            this.cmd = cmd;
            player = cmd.getSource().getPlayerOrException();
            data = WorldRegistry.get(player.server);
            book = data.properties;
            loc = TownTerritories.location(player);
            link = new TownTerritories(player.server).verified(loc);
            require(link != null, "parcel_land");
            plot = book.plots.get(loc);
            require(plot != null && plot.unreadable == null, "parcel_locked");
            this.quarter = quarter;
        }
        boolean manager() { return link.owner().equals(player.getUUID()) || cmd.getSource().hasPermission(2); }
        void manage() { require(manager(), "parcel_manage"); }
        Parcel parcel() {
            if (!quarter) return plot.land;
            var p = plot.quarter(player.blockPosition());
            require(p != null, "quarter_missing");
            return p;
        }
        Parcel edit() {
            var p = parcel();
            require(manager() || player.getUUID().equals(p.owner), "parcel_manage");
            return p;
        }
        UUID target() throws CommandSyntaxException {
            var profiles = GameProfileArgument.getGameProfiles(cmd, "player");
            require(profiles.size() == 1, "single_player");
            return profiles.iterator().next().getId();
        }
        boolean eligible(UUID playerId, Parcel.Kind kind) {
            return data.getPlayerTown(playerId).map(t -> t.id().equals(link.town()) || kind == Parcel.Kind.EMBASSY).orElse(false);
        }
        String word(String key) { return StringArgumentType.getString(cmd, key); }
        Cursor resolvedCursor;
        PropertyService.ResolvedParcel resolved() {
            var p = parcel();
            UUID nationId = data.getTownNation(link.town()).map(dev.zeorez.historicalnations.api.Nation::id).orElse(null);
            var view = p.view(link.town(), loc, book.shared(link.town(), p));
            var gov = data.propertyMarket.getOrCreate(p.id, p.owner, link.town(), p.kind.name());
            PropertyService.syncOwnershipConsistency(data, p, link.town(), nationId, gov);
            return new PropertyService.ResolvedParcel(loc, plot, p, quarter, link.town(), nationId, view, gov);
        }
        boolean isAdmin() { return cmd.getSource().hasPermission(2); }
        Component changed() {
            data.propertyMarket.markIndexDirty();
            dev.zeorez.historicalnations.industry.IndustryBridge.onChunkPropertyChanged(player.serverLevel(), data, loc);
            dev.zeorez.historicalnations.agriculture.AgricultureBridge.onChunkPropertyChanged(player.serverLevel(), data, loc);
            data.setDirty();
            return msg("updated");
        }
    }
    static Command<CommandSourceStack> run(boolean quarter, Operation operation) {
        return cmd -> {
            try {
                Component result = operation.apply(new Cursor(cmd, quarter));
                cmd.getSource().sendSuccess(() -> result, false);
                return 1;
            } catch (RuleViolation error) {
                throw new SimpleCommandExceptionType(msg(error.getMessage())).create();
            } catch (IllegalArgumentException error) {
                throw new SimpleCommandExceptionType(Component.literal(error.getMessage())).create();
            }
        };
    }
    static String text(String input, int limit) {
        String value = input.strip();
        require(!value.isEmpty() && value.length() <= limit && value.chars().noneMatch(Character::isISOControl), "invalid_text");
        return value;
    }
    static LiteralArgumentBuilder<CommandSourceStack> named(boolean quarter, String verb, Operation action) {
        return literal(verb).then(argument("value", StringArgumentType.greedyString()).executes(run(quarter, action)));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> player(boolean quarter, String verb, Operation action) {
        return literal(verb).then(argument("player", GameProfileArgument.gameProfile()).executes(run(quarter, action)));
    }

    public static void register(CommandDispatcher<CommandSourceStack> commands) {
        var plot = common(false);
        var groups = literal("group");
        for (String verb : List.of("create","join","delete")) groups.then(named(false, verb, c -> {
            c.manage();
            var name = text(c.word("value"), 32);
            var key = new PropertyBook.GroupKey(c.link.town(), name);
            if (verb.equals("create")) require(c.book.groups.putIfAbsent(key, new HashMap<>()) == null, "name_taken");
            else if (verb.equals("delete")) {
                require(c.book.groups.remove(key) != null, "group_missing");
                for (var location : c.data.territoryLocations(c.link.town())) {
                    var p = c.book.plots.get(location).land;
                    if (p.group.equals(name)) p.group = "";
                }
            } else {
                require(c.book.groups.containsKey(key), "group_missing");
                c.plot.land.group = name;
            }
            return c.changed();
        }));
        groups.then(literal("leave").executes(run(false, c -> { c.manage(); c.plot.land.group = ""; return c.changed(); })));
        plot.then(groups);
        plot.then(literal("market").executes(cmd -> {
            ServerPlayer sp = cmd.getSource().getPlayerOrException();
            PropertyNetwork.openMarketForPlayer(sp, PropertyNetwork.MarketTab.FOR_SALE, null, null);
            return 1;
        }));
        var admin = literal("admin").requires(src -> src.hasPermission(2));
        admin.then(literal("policy")
                .then(argument("ideology", StringArgumentType.word())
                        .then(argument("key", StringArgumentType.word())
                                .then(argument("value", StringArgumentType.word())
                                        .executes(cmd -> applyAdminPolicy(cmd))))));
        plot.then(admin);
        commands.register(plot);
        var quarter = common(true);
        QuarterCommands.register(quarter);
        commands.register(quarter);
    }

    private static int applyAdminPolicy(CommandContext<CommandSourceStack> cmd) throws CommandSyntaxException {
        WorldRegistry data = WorldRegistry.get(cmd.getSource().getServer());
        String ideo = StringArgumentType.getString(cmd, "ideology").trim().toUpperCase(Locale.ROOT);
        String key = StringArgumentType.getString(cmd, "key").trim().toLowerCase(Locale.ROOT);
        String val = StringArgumentType.getString(cmd, "value").trim();
        if ("reset".equals(key)) {
            data.propertyMarket.clearAdminOverride(ideo);
            data.setDirty();
            cmd.getSource().sendSuccess(() -> Component.literal("Reset property policy overrides for " + ideo), true);
            return 1;
        }
        var ov = data.propertyMarket.getOrCreateAdminOverride(ideo);
        try {
            switch (key) {
                case "saletaxbps" -> ov.saleTaxBps = Integer.parseInt(val);
                case "rentaltaxbps" -> ov.rentalTaxBps = Integer.parseInt(val);
                case "rentcap" -> ov.rentCap = Long.parseLong(val);
                case "allowsales" -> ov.allowSales = Boolean.parseBoolean(val);
                case "allowproductivesales" -> ov.allowProductiveSales = Boolean.parseBoolean(val);
                case "allowrentals" -> ov.allowRentals = Boolean.parseBoolean(val);
                case "allowforeignbuy" -> ov.allowForeignPurchase = Boolean.parseBoolean(val);
                case "allowforeignrent" -> ov.allowForeignRental = Boolean.parseBoolean(val);
                case "allowpublichousing" -> ov.allowPublicHousing = Boolean.parseBoolean(val);
                case "allowfreehousing" -> ov.allowFreeHousing = Boolean.parseBoolean(val);
                case "requiregovapproval" -> ov.requireGovApprovalSales = Boolean.parseBoolean(val);
                case "allowprivateproductive" -> ov.allowPrivateProductive = Boolean.parseBoolean(val);
                default -> throw new IllegalArgumentException("Unknown policy key: " + key);
            }
        } catch (RuntimeException ex) {
            throw new SimpleCommandExceptionType(Component.literal("Invalid admin property policy setting: " + ex.getMessage())).create();
        }
        PropertyPolicyEngine.invalidateAll();
        data.setDirty();
        cmd.getSource().sendSuccess(() -> Component.literal("Updated property policy [" + ideo + "] " + key + " = " + val), true);
        return 1;
    }

    private static Component offer(Cursor c, String code) {
        PropertyService.listForSale(c.player.server, c.data, c.resolved(), c.player.getUUID(), c.isAdmin(),
                LongArgumentType.getLong(c.cmd, "price"), code);
        return msg("updated");
    }
    private static LiteralArgumentBuilder<CommandSourceStack> common(boolean q) {
        var root = literal(q ? "quarter" : "plot");
        root.then(literal("gui").executes(cmd -> {
            ServerPlayer sp = cmd.getSource().getPlayerOrException();
            PropertyNetwork.openPlotForPlayer(sp, q, null);
            return 1;
        }));
        root.then(literal("info").executes(run(q,c -> {
            var p = c.parcel();
            var view = p.view(c.link.town(), c.loc, c.book.shared(c.link.town(), p));
            return msg("parcel_info", p.name, p.kind.name(), p.owner == null ? msg("none") :
                    c.player.server.getProfileCache().get(p.owner).map(com.mojang.authlib.GameProfile::getName).orElse(p.owner.toString()),
                    p.price == null ? msg("none") : dev.zeorez.historicalnations.core.EconomyCommands.format(p.price, p.currency), p.group, p.description, p.id.toString(),
                    p.trusted.size(), view.permissions().toString(), p.boxes.size());
        })));
        var set = literal("set");
        set.then(named(q, "name", c -> {
            var p = c.edit();
            var name = text(c.word("value"), 48);
            require(!q || c.plot.quarters.stream().noneMatch(x -> x != p && x.name.equalsIgnoreCase(name)), "name_taken");
            p.name = name;
            return c.changed();
        }));
        var types = literal("type");
        for (var kind : Parcel.Kind.values()) {
            if (q && !Parcel.QUARTER_TYPES.contains(kind) || !q && (kind == Parcel.Kind.APARTMENT || kind == Parcel.Kind.STATION)) continue;
            Operation change = c -> {
                c.manage();
                var p = c.parcel();
                require(p.owner == null || c.eligible(p.owner, kind), "parcel_membership");
                if (kind == Parcel.Kind.JAIL) {
                    require(p.owner == null, "municipal_facility");
                    p.price = null;
                }
                Parcel.Kind oldKind = p.kind;
                p.kind = kind;
                PropertyBridge.onParcelTypeChanged(c.data, p, c.link.town(), oldKind, kind);
                if (kind == Parcel.Kind.JAIL) Justice.markCell(c.player, c.data);
                dev.zeorez.historicalnations.shop.ShopService.revalidateChunkShops(c.player.serverLevel(), c.data, c.loc);
                return c.changed();
            };
            types.then(literal(kind.name().toLowerCase(Locale.ROOT)).executes(run(q, change)));
            if (kind == Parcel.Kind.SHOP) types.then(literal("commercial").executes(run(q, change)));
            if (kind == Parcel.Kind.WILDS) types.then(literal("wilderness").executes(run(q, change)));
        }
        set.then(types);
        Operation setShopShortcut = c -> {
            var p = c.edit();
            require(p.owner == null || c.eligible(p.owner, Parcel.Kind.SHOP), "parcel_membership");
            p.kind = Parcel.Kind.SHOP;
            dev.zeorez.historicalnations.shop.ShopService.revalidateChunkShops(c.player.serverLevel(), c.data, c.loc);
            return c.changed();
        };
        set.then(literal("shop").executes(run(q, setShopShortcut)));
        set.then(literal("commercial").executes(run(q, setShopShortcut)));
        Operation setIndustrialShortcut = c -> {
            c.manage();
            var p = c.parcel();
            require(p.owner == null || c.eligible(p.owner, Parcel.Kind.INDUSTRIAL), "parcel_membership");
            p.kind = Parcel.Kind.INDUSTRIAL;
            dev.zeorez.historicalnations.shop.ShopService.revalidateChunkShops(c.player.serverLevel(), c.data, c.loc);
            return c.changed();
        };
        set.then(literal("industrial").executes(run(q, setIndustrialShortcut)));
        set.then(player(q, "owner", c -> {
            c.manage();
            var rp = c.resolved();
            PropertyService.transferDirectOwnership(c.player.server, c.data, rp, c.player.getUUID(), c.isAdmin(), c.target());
            return msg("updated");
        }));

        if (q) QuarterCommands.settings(set);
        root.then(set);
        var ownership = literal("ownership");
        for (var model : PropertyOwnership.OwnershipModel.values()) {
            ownership.then(literal(model.name().toLowerCase(Locale.ROOT)).executes(run(q, c -> {
                PropertyService.changeOwnershipModel(c.player.server, c.data, c.resolved(),
                        c.player.getUUID(), c.isAdmin(), model, null);
                return Component.translatable("hn.property.fb.ownership_updated", Component.translatable(model.titleKey));
            })));
        }
        root.then(ownership);
        var rent = literal("rent");
        rent.then(literal("offer")
                .then(argument("price", LongArgumentType.longArg(0))
                        .then(argument("currency", StringArgumentType.word())
                                .then(argument("intervalDays", IntegerArgumentType.integer(1, 90))
                                        .then(argument("duration", IntegerArgumentType.integer(1, 36))
                                                .executes(run(q, c -> {
                                                    PropertyService.configureRentalOffer(c.player.server, c.data, c.resolved(),
                                                            c.player.getUUID(), c.isAdmin(), true,
                                                            LongArgumentType.getLong(c.cmd, "price"),
                                                            c.word("currency"),
                                                            IntegerArgumentType.getInteger(c.cmd, "intervalDays"),
                                                            IntegerArgumentType.getInteger(c.cmd, "duration"),
                                                            0L, true, false, PropertyConfig.useHistoricalCalendarRentals(), null);
                                                    return Component.translatable("hn.property.fb.rental_listed");
                                                }))
                                                .then(argument("deposit", LongArgumentType.longArg(0))
                                                        .executes(run(q, c -> {
                                                            PropertyService.configureRentalOffer(c.player.server, c.data, c.resolved(),
                                                                    c.player.getUUID(), c.isAdmin(), true,
                                                                    LongArgumentType.getLong(c.cmd, "price"),
                                                                    c.word("currency"),
                                                                    IntegerArgumentType.getInteger(c.cmd, "intervalDays"),
                                                                    IntegerArgumentType.getInteger(c.cmd, "duration"),
                                                                    LongArgumentType.getLong(c.cmd, "deposit"),
                                                                    true, false, PropertyConfig.useHistoricalCalendarRentals(), null);
                                                            return Component.translatable("hn.property.fb.rental_listed");
                                                        }))))))));
        rent.then(literal("cancel").executes(run(q, c -> {
            var rp = c.resolved();
            PropertyService.configureRentalOffer(c.player.server, c.data, rp, c.player.getUUID(), c.isAdmin(), false,
                    rp.gov().rentalOffer.rentAmount, rp.gov().rentalOffer.currency, rp.gov().rentalOffer.intervalDays,
                    rp.gov().rentalOffer.durationIntervals, rp.gov().rentalOffer.securityDeposit,
                    rp.gov().rentalOffer.autoRenewAllowed, rp.gov().rentalOffer.allowForeignTenant,
                    rp.gov().rentalOffer.useHistoricalCalendar, null);
            return Component.translatable("hn.property.fb.rental_unlisted");
        })));
        rent.then(literal("accept")
                .executes(run(q, c -> {
                    var contract = PropertyService.acceptRentalOffer(c.player.server, c.data, c.player.getUUID(), c.resolved(), true, 0L);
                    return Component.translatable("hn.property.fb.lease_signed",
                            dev.zeorez.historicalnations.core.EconomyCommands.format(contract.rentAmount, contract.currency));
                }))
                .then(argument("autorenew", BoolArgumentType.bool()).executes(run(q, c -> {
                    var contract = PropertyService.acceptRentalOffer(c.player.server, c.data, c.player.getUUID(), c.resolved(),
                            BoolArgumentType.getBool(c.cmd, "autorenew"), 0L);
                    return Component.translatable("hn.property.fb.lease_signed",
                            dev.zeorez.historicalnations.core.EconomyCommands.format(contract.rentAmount, contract.currency));
                }))));
        rent.then(literal("pay").executes(run(q, c -> {
            PropertyService.payRentPeriod(c.player.server, c.data, c.resolved(), c.player.getUUID(), false);
            return Component.translatable("hn.property.fb.rent_paid");
        })));
        rent.then(literal("end").executes(run(q, c -> {
            PropertyService.endRentalContract(c.player.server, c.data, c.resolved(), c.player.getUUID(), c.isAdmin(), false, "ended by command");
            return Component.translatable("hn.property.fb.lease_terminated");
        })));
        root.then(rent);

        var alloc = literal("allocate");
        alloc.then(literal("revoke").executes(run(q, c -> {
            PropertyService.revokeAllocation(c.player.server, c.data, c.resolved(), c.player.getUUID(), c.isAdmin());
            return Component.translatable("hn.property.fb.allocation_revoked");
        })));
        var allocPlayer = argument("player", GameProfileArgument.gameProfile());
        for (var mode : PropertyModels.AllocationMode.values()) {
            allocPlayer.then(literal(mode.name().toLowerCase(Locale.ROOT)).executes(run(q, c -> {
                PropertyService.allocateProperty(c.player.server, c.data, c.resolved(),
                        c.player.getUUID(), c.isAdmin(), c.target(), mode, 0L, 0, "");
                return Component.translatable("hn.property.fb.allocated",
                        PropertyService.playerName(c.player.server, c.target()));
            })));
        }
        alloc.then(allocPlayer);
        root.then(alloc);

        var arenaCmd = literal("arena");
        arenaCmd.then(literal("join").executes(run(q, c -> {
            PlotFunctionService.toggleArenaParticipant(c.player.server, c.data, c.resolved(), c.player.getUUID(), true);
            return Component.translatable("hn.property.fb.arena_joined");
        })));
        arenaCmd.then(literal("leave").executes(run(q, c -> {
            PlotFunctionService.toggleArenaParticipant(c.player.server, c.data, c.resolved(), c.player.getUUID(), false);
            return Component.translatable("hn.property.fb.arena_left");
        })));
        root.then(arenaCmd);

        root.then(literal("inn").then(literal("checkin").executes(run(q, c -> {
            var rp = c.resolved();
            PlotFunctionService.checkInInn(c.player.server, c.data, rp, c.player.getUUID());
            return Component.translatable("hn.property.msg.inn_checked_in", rp.parcel().name, rp.gov().functionConfig.innStayHours);
        }))));

        root.then(literal("evict").executes(run(q,c -> {
            c.manage();
            var p = c.parcel();
            p.assign(null);
            var g = c.data.propertyMarket.peek(p.id);
            if (g != null) {
                g.ownershipModel = PropertyOwnership.OwnershipModel.MUNICIPAL;
                g.institutionId = c.link.town();
                g.bumpRevision();
            }
            dev.zeorez.historicalnations.shop.ShopService.revalidateChunkShops(c.player.serverLevel(), c.data, c.loc);
            return c.changed();
        })));
        root.then(literal("unclaim").executes(run(q,c -> {
            var p = c.edit();
            p.assign(null);
            var g = c.data.propertyMarket.peek(p.id);
            if (g != null) {
                g.ownershipModel = PropertyOwnership.OwnershipModel.MUNICIPAL;
                g.institutionId = c.link.town();
                g.bumpRevision();
            }
            dev.zeorez.historicalnations.shop.ShopService.revalidateChunkShops(c.player.serverLevel(), c.data, c.loc);
            return c.changed();
        })));
        var price = argument("price", LongArgumentType.longArg(0));
        price.executes(run(q,c -> offer(c, c.data.officialTownCurrency(c.link.town()))));
        price.then(argument("currency", StringArgumentType.word()).executes(run(q,c -> offer(c,c.word("currency")))));
        root.then(literal("forsale").then(price));
        root.then(literal("notforsale").executes(run(q,c -> {
            PropertyService.cancelSaleListing(c.player.server, c.data, c.resolved(), c.player.getUUID(), c.isAdmin());
            return msg("updated");
        })));
        root.then(literal("claim").executes(run(q,c -> {
            var done = PropertyService.purchaseParcel(c.player.server, c.data, c.player.getUUID(), c.resolved(), 0L, null);
            return Component.translatable("hn.property.fb.purchased",
                    done.parcelName(), dev.zeorez.historicalnations.core.EconomyCommands.format(done.totalCost(), done.currency()));
        })));
        var trust = literal("trust");
        for (String verb : List.of("add", "remove")) trust.then(player(q, verb, c -> {
            var p = c.edit();
            var target = c.target();
            if (verb.equals("add")) {
                require(c.eligible(target, p.kind), "parcel_membership");
                p.trusted.add(target);
            } else {
                p.trusted.remove(target);
                dev.zeorez.historicalnations.shop.ShopService.revalidateChunkShops(c.player.serverLevel(), c.data, c.loc);
            }
            return c.changed();
        }));
        root.then(trust);
        var perm = literal("perm");
        for (var action : Parcel.Action.values()) {
            var verb = literal(action.name().toLowerCase(Locale.ROOT).replace('_','-'));
            for (var group : Parcel.Group.values()) verb.then(literal(group.name().toLowerCase(Locale.ROOT))
                    .then(argument("allowed", BoolArgumentType.bool()).executes(run(q,c -> {
                        var p = c.edit();
                        Map<String,Boolean> rules = p.permissions;
                        if (!p.group.isEmpty()) {
                            c.manage();
                            rules = c.book.groups.get(new PropertyBook.GroupKey(c.link.town(), p.group));
                            require(rules != null, "group_missing");
                        }
                        rules.put(action + "." + group, BoolArgumentType.getBool(c.cmd,"allowed"));
                        return c.changed();
                    }))));
            perm.then(verb);
        }
        root.then(perm);
        return root;
    }
}
