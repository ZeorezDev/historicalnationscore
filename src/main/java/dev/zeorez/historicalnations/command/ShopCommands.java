package dev.zeorez.historicalnations.command;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.StaffPermission;
import dev.zeorez.historicalnations.shop.ShopModels.TransactionRecord;
import dev.zeorez.historicalnations.shop.ShopService;
import dev.zeorez.historicalnations.shop.ShopSignManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * EarthMC / QuickShop-compatible command tree (/qs, /shop, /cshop) for Historical Nations Core v12.3.0.
 * All shop-modifying commands verify that the player is physically looking at the target shop within reach.
 */
public final class ShopCommands {
    private ShopCommands() {}

    @FunctionalInterface
    private interface Action {
        Component run(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException;
    }

    private static Component msg(String key, Object... args) {
        return Component.translatable("historical_nations." + key, args);
    }

    private static Command<CommandSourceStack> exec(Action action) {
        return ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            try {
                Component out = action.run(ctx, player);
                if (out != null) {
                    ctx.getSource().sendSuccess(() -> out, false);
                }
                return Command.SINGLE_SUCCESS;
            } catch (RuleViolation rv) {
                throw new SimpleCommandExceptionType(msg(rv.getMessage())).create();
            }
        };
    }

    private static PlayerShop requireLookedAtShop(ServerPlayer player) {
        PlayerShop shop = ShopService.raycastLookedAtShop(player);
        if (shop == null) {
            throw new RuleViolation("shop_look_at_target");
        }
        return shop;
    }

    private static GameProfile singleProfile(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Collection<GameProfile> profiles = GameProfileArgument.getGameProfiles(ctx, "player");
        if (profiles.size() != 1) {
            throw new SimpleCommandExceptionType(msg("single_player")).create();
        }
        return profiles.iterator().next();
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var qsNode = dispatcher.register(buildRoot("qs"));
        dispatcher.register(literal("shop").redirect(qsNode).executes(exec((c, p) -> buildHelp())));
        dispatcher.register(literal("cshop").redirect(qsNode).executes(exec((c, p) -> buildHelp())));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildRoot(String rootName) {
        var root = literal(rootName).executes(exec((c, p) -> buildHelp()));

        root.then(literal("help").executes(exec((c, p) -> buildHelp())));

        root.then(literal("buy").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            ShopService.setShopMode(p, p.serverLevel(), shop, ShopMode.BUY);
            return msg("shop_mode_changed", "BUY SHOP");
        })));

        root.then(literal("sell").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            ShopService.setShopMode(p, p.serverLevel(), shop, ShopMode.SELL);
            return msg("shop_mode_changed", "SELL SHOP");
        })));

        root.then(literal("price").then(argument("price", LongArgumentType.longArg(1)).executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            long price = LongArgumentType.getLong(c, "price");
            ShopService.setShopPrice(p, p.serverLevel(), shop, price);
            String curr = shop.isGoldCurrency() ? "Gold" : shop.currency;
            return msg("shop_price_changed", price, curr);
        }))));

        root.then(literal("size").then(argument("amount", IntegerArgumentType.integer(1, 576)).executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            int size = IntegerArgumentType.getInteger(c, "amount");
            ShopService.setShopBulkSize(p, p.serverLevel(), shop, size);
            return msg("shop_size_changed", size);
        }))));

        root.then(literal("currency").then(argument("currency", StringArgumentType.word()).executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            String raw = StringArgumentType.getString(c, "currency");
            ShopService.setShopCurrency(p, p.serverLevel(), shop, raw);
            String curr = shop.isGoldCurrency() ? "Gold Ingot (GOLD)" : shop.currency;
            return msg("shop_currency_changed", curr);
        }))));

        root.then(literal("create").then(argument("price", LongArgumentType.longArg(1)).executes(exec((c, p) -> {
            BlockPos chestPos = ShopService.raycastLookedAtChestPos(p);
            if (chestPos == null) throw new RuleViolation("shop_chest_missing");
            var held = p.getMainHandItem();
            if (held.isEmpty()) throw new RuleViolation("shop_invalid_item");
            WorldRegistry data = WorldRegistry.get(p.server);
            var ctxParcel = ShopService.resolveParcelAt(p.server, p.serverLevel().dimension().location(), chestPos);
            if (ctxParcel == null) throw new RuleViolation("shop_plot_required");
            String defCurr = ShopService.resolveDefaultShopCurrency(data, ctxParcel.townId());
            long price = LongArgumentType.getLong(c, "price");
            PlayerShop created = ShopService.createShopCommit(p, p.serverLevel(), chestPos, held.copyWithCount(1), price, defCurr);
            String currLabel = created.isGoldCurrency() ? "Gold" : created.currency;
            return msg("shop_created_success", created.productRef().getHoverName().getString(),
                    created.bulkSize, created.price, currLabel);
        }))));

        // Staff subcommands
        var staff = literal("staff");
        staff.then(literal("add").then(argument("player", GameProfileArgument.gameProfile()).executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            GameProfile target = singleProfile(c);
            ShopService.addStaff(p, shop, target.getId());
            return msg("shop_staff_added", target.getName());
        }))));
        staff.then(literal("remove").then(argument("player", GameProfileArgument.gameProfile()).executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            GameProfile target = singleProfile(c);
            ShopService.removeStaff(p, shop, target.getId());
            return msg("shop_staff_removed", target.getName());
        }))));
        staff.then(literal("clear").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            ShopService.clearStaff(p, shop);
            return msg("shop_staff_cleared");
        })));
        staff.then(literal("list").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            if (!shop.ownerId.equals(p.getUUID()) && !shop.isStaff(p.getUUID()) && !p.hasPermissions(2)) {
                throw new RuleViolation("shop_no_permission");
            }
            if (shop.staff.isEmpty()) {
                return msg("shop_staff_empty");
            }
            List<String> entries = new ArrayList<>();
            shop.staff.forEach((uid, perms) -> {
                String name = ShopService.resolvePlayerName(p.server, uid);
                List<String> flags = new ArrayList<>();
                if (perms.contains(StaffPermission.DEPOSIT_STOCK)) flags.add("stock+");
                if (perms.contains(StaffPermission.WITHDRAW_STOCK)) flags.add("withdraw");
                if (perms.contains(StaffPermission.CHANGE_PRICE)) flags.add("price");
                if (perms.contains(StaffPermission.CHANGE_MODE)) flags.add("mode");
                entries.add(name + " [" + String.join(",", flags) + "]");
            });
            return msg("shop_staff_list", String.join("; ", entries));
        })));
        var staffPerm = literal("perm").then(argument("player", GameProfileArgument.gameProfile())
                .then(argument("permission", StringArgumentType.word())
                        .then(argument("allowed", BoolArgumentType.bool()).executes(exec((c, p) -> {
                            PlayerShop shop = requireLookedAtShop(p);
                            GameProfile target = singleProfile(c);
                            String permRaw = StringArgumentType.getString(c, "permission").toLowerCase(Locale.ROOT);
                            StaffPermission perm = switch (permRaw) {
                                case "withdraw", "withdraw_stock" -> StaffPermission.WITHDRAW_STOCK;
                                case "price", "change_price" -> StaffPermission.CHANGE_PRICE;
                                case "mode", "change_mode" -> StaffPermission.CHANGE_MODE;
                                case "deposit", "deposit_stock" -> StaffPermission.DEPOSIT_STOCK;
                                default -> throw new RuleViolation("invalid_text");
                            };
                            boolean allowed = BoolArgumentType.getBool(c, "allowed");
                            ShopService.setStaffPermission(p, shop, target.getId(), perm, allowed);
                            return msg("updated");
                        })))));
        staff.then(staffPerm);
        root.then(staff);

        // Info, Gold Reserve, Lifecycle & History
        root.then(literal("info").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            WorldRegistry data = WorldRegistry.get(p.server);
            ShopSignManager.refreshShop(p.serverLevel(), data, shop);
            String owner = ShopService.resolvePlayerName(p.server, shop.ownerId);
            String town = data.getTownById(shop.townId).map(Town::name).orElse("Unknown");
            String nation = data.getTownNation(shop.townId).map(Nation::name).orElse("Independent");
            String curr = shop.isGoldCurrency() ? "Gold" : shop.currency;
            MutableComponent info = Component.literal("━━━ PLAYER SHOP INFO ━━━\n").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("Owner: " + owner + " | Town: " + town + " (" + nation + ")\n").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("Mode: " + shop.mode.name() + " | Status: " + shop.status.name() + "\n").withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal("Product: " + shop.productRef().getHoverName().getString() + " x" + shop.bulkSize
                            + " | Price: " + shop.price + " " + curr + "\n").withStyle(ChatFormatting.GREEN))
                    .append(Component.literal("Stock: " + shop.cachedStock + " | Space: " + shop.cachedSpace
                            + " | Staff: " + shop.staff.size()).withStyle(ChatFormatting.GRAY));
            if (shop.ownerId.equals(p.getUUID()) || shop.isStaff(p.getUUID()) || p.hasPermissions(2)) {
                info.append(Component.literal("\nGold Reserve: " + shop.goldReserve
                        + " | Sold: " + shop.totalItemsSold
                        + " | Revenue: " + ShopService.formatRevenueMap(shop.totalRevenueByCurrency)).withStyle(ChatFormatting.GOLD));
            }
            return info;
        })));

        root.then(literal("collect")
                .executes(exec((c, p) -> {
                    PlayerShop shop = ShopService.raycastLookedAtShop(p);
                    if (shop != null) {
                        int col = ShopService.collectGoldReserve(p, p.serverLevel(), shop, 0);
                        return msg("shop_collected_gold", col, shop.goldReserve);
                    }
                    String summary = ShopService.collectEvacuatedAssets(p);
                    return msg("shop_collected_evacuated", summary);
                }))
                .then(literal("evacuated").executes(exec((c, p) -> {
                    String summary = ShopService.collectEvacuatedAssets(p);
                    return msg("shop_collected_evacuated", summary);
                })))
                .then(argument("amount", IntegerArgumentType.integer(1)).executes(exec((c, p) -> {
                    PlayerShop shop = requireLookedAtShop(p);
                    int amt = IntegerArgumentType.getInteger(c, "amount");
                    int col = ShopService.collectGoldReserve(p, p.serverLevel(), shop, amt);
                    return msg("shop_collected_gold", col, shop.goldReserve);
                }))));

        root.then(literal("fund").then(argument("amount", IntegerArgumentType.integer(1, 64000)).executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            int amt = IntegerArgumentType.getInteger(c, "amount");
            int dep = ShopService.fundGoldReserve(p, p.serverLevel(), shop, amt);
            return msg("shop_funded_gold", dep, shop.goldReserve);
        }))));

        root.then(literal("enable").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            ShopService.setShopEnabled(p, p.serverLevel(), shop, true);
            return msg("shop_enabled_msg");
        })));

        root.then(literal("disable").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            ShopService.setShopEnabled(p, p.serverLevel(), shop, false);
            return msg("shop_disabled_msg");
        })));

        root.then(literal("remove").executes(exec((c, p) -> {
            PlayerShop shop = requireLookedAtShop(p);
            ShopService.removeShop(p, p.serverLevel(), shop);
            return msg("shop_removed_success");
        })));

        root.then(literal("history")
                .executes(exec((c, p) -> buildHistoryComponent(p, requireLookedAtShop(p), 1)))
                .then(argument("page", IntegerArgumentType.integer(1, 100)).executes(exec((c, p) ->
                        buildHistoryComponent(p, requireLookedAtShop(p), IntegerArgumentType.getInteger(c, "page"))))));

        return root;
    }

    private static Component buildHistoryComponent(ServerPlayer viewer, PlayerShop shop, int oneBasedPage) {
        if (!shop.ownerId.equals(viewer.getUUID()) && !shop.isStaff(viewer.getUUID()) && !viewer.hasPermissions(2)) {
            throw new RuleViolation("shop_no_permission");
        }
        List<TransactionRecord> list = new ArrayList<>(shop.history);
        Collections.reverse(list);
        if (list.isEmpty()) {
            return msg("shop_history_empty");
        }
        int perPage = ShopModels.HISTORY_PAGE_SIZE;
        int totalPages = Math.max(1, (list.size() + perPage - 1) / perPage);
        int pageIdx = Math.max(0, Math.min(totalPages - 1, oneBasedPage - 1));
        int from = pageIdx * perPage;
        int to = Math.min(list.size(), from + perPage);

        MutableComponent out = Component.literal("━━━ SHOP HISTORY (" + (pageIdx + 1) + "/" + totalPages + ") ━━━")
                .withStyle(ChatFormatting.GOLD);
        for (int i = from; i < to; i++) {
            TransactionRecord r = list.get(i);
            String ts = Instant.ofEpochMilli(r.timestampMs()).toString().substring(0, 19).replace('T', ' ');
            String curr = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(r.currency()) ? "Gold" : r.currency();
            String extra = (r.townTax() > 0 || r.customsDuty() > 0)
                    ? (" (tax:" + r.townTax() + ", duty:" + r.customsDuty() + ")")
                    : "";
            out.append(Component.literal("\n[" + ts + "] " + r.mode().name() + " · " + r.customerName()
                    + " · x" + r.itemCount() + " · " + r.grossPrice() + " " + curr + extra).withStyle(ChatFormatting.GRAY));
        }
        return out;
    }

    private static Component buildHelp() {
        return Component.literal("━━━ CHEST SHOP COMMANDS (/qs, /shop) ━━━\n").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("Create: Place chest on SHOP plot (/plot set shop), hold item & Left-Click chest.\n").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("/qs sell | /qs buy — Set shop mode\n").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("/qs price <price> | /qs size <amount> — Set package price & bulk amount\n").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("/qs currency <gold|CODE> — Set payment currency\n").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("/qs fund <gold> | /qs collect [gold] — Manage physical Gold reserve\n").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("/qs staff add|remove|clear|list|perm — Manage shop staff\n").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("/qs info | /qs history | /qs enable | /qs disable | /qs remove\n").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("Tip: Shift + Right-Click your shop chest to open the Shop Management GUI!").withStyle(ChatFormatting.GREEN));
    }
}
