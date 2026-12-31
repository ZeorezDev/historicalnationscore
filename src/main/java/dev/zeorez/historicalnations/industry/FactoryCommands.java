package dev.zeorez.historicalnations.industry;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.compat.create.CreateCompat;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.gui.PanelNetwork;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import dev.zeorez.historicalnations.property.PropertyBook;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.*;

import static dev.zeorez.historicalnations.TerritoryConfig.*;
import static dev.zeorez.historicalnations.industry.FactoryRegistry.*;
import static net.minecraft.commands.Commands.*;

public final class FactoryCommands {
    private FactoryCommands() {}

    public static boolean enabled() {
        return CreateCompat.isCreateLoaded() && CREATE_INTEGRATION_ENABLED.get() && INDUSTRY_FACTORIES_ENABLED.get();
    }

    static CommandSyntaxException error(String key) {
        return new SimpleCommandExceptionType(Component.translatable("hn.industry." + key)).create();
    }

    private static ParcelView parcel(ServerPlayer p) throws CommandSyntaxException {
        return PropertyBook.effectiveParcel(p.server, p.level().dimension().location(), p.blockPosition())
                .orElseThrow(() -> error("land"));
    }

    private static boolean holdsTitle(ServerPlayer p, ParcelView land) {
        var town = WorldRegistry.get(p.server).getPlayerTown(p.getUUID()).orElse(null);
        return town != null && town.id().equals(land.town())
                && p.getUUID().equals(land.owner() == null ? town.mayor() : land.owner());
    }

    private static String cleanText(String raw, int maxLen) throws CommandSyntaxException {
        String clean = raw == null ? "" : raw.strip();
        if (clean.isEmpty() || clean.length() > maxLen || clean.chars().anyMatch(Character::isISOControl)) {
            throw error("name");
        }
        return clean;
    }

    private static int create(CommandContext<CommandSourceStack> c, Ownership kind) throws CommandSyntaxException {
        var p = c.getSource().getPlayerOrException();
        var land = parcel(p);
        var data = WorldRegistry.get(p.server);
        var book = FactoryRegistry.get(p.server);
        boolean requireInd = INDUSTRY_REQUIRE_INDUSTRIAL_PLOT.get();
        if ((requireInd && !"INDUSTRIAL".equals(land.type())) || !holdsTitle(p, land)) {
            throw error("land");
        }
        Factory previous = book.at(land);
        if (previous != null && !landPassedOn(previous, land)) throw error("land");
        UUID owner;
        switch (kind) {
            case PRIVATE -> {
                if (!INDUSTRY_ALLOW_PRIVATE_FACTORIES.get() || land.owner() == null) throw error("land");
                owner = p.getUUID();
            }
            case MUNICIPAL -> {
                if (!INDUSTRY_ALLOW_MUNICIPAL_FACTORIES.get() || land.owner() != null) throw error("land");
                owner = land.town();
            }
            case STATE -> {
                var nation = data.getTownNation(land.town()).orElseThrow(() -> error("land"));
                if (!INDUSTRY_ALLOW_STATE_FACTORIES.get() || land.owner() != null || !p.getUUID().equals(data.leader(nation))) {
                    throw error("land");
                }
                owner = nation.id();
            }
            default -> throw error("land");
        }
        int global = INDUSTRY_MAX_FACTORIES_SERVER.get(), local = INDUSTRY_MAX_FACTORIES_PER_TOWN.get();
        if (global > 0 && book.factories.size() >= global
                || local > 0 && book.factories.values().stream().filter(f -> f.town.equals(land.town())).count() >= local) {
            throw error("limit");
        }
        String factoryName = cleanText(StringArgumentType.getString(c, "name"), 64);
        if (previous != null) {
            // The plot was sold or annexed: its old registration would otherwise lock out the new owner.
            if (!book.unlink(previous, land.id())) book.remove(previous);
            book.logAdminAction(p.getGameProfile().getName(), "REPLACE", previous.name + " (" + previous.id + ")");
        }
        Factory f = new Factory(UUID.randomUUID(), land.town(), owner, kind, factoryName, System.currentTimeMillis(), new CompoundTag());
        book.link(f, land);
        CreateCompat.refreshFactoryMachines(p.server, f);
        p.sendSystemMessage(Component.literal(f.name + " • " + f.id));
        if (FactoryApproval.required()) p.sendSystemMessage(Component.translatable("hn.industry.approval.needed"));
        return 1;
    }

    private static boolean landPassedOn(Factory f, ParcelView land) {
        String title = land.owner() == null ? "municipal" : land.owner().toString();
        return !f.town.equals(land.town()) || !title.equals(f.land.get(land.id()));
    }

    private static int requestApproval(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var p = c.getSource().getPlayerOrException();
        Factory f = here(p);
        if (!FactoryApproval.required()) throw error("approval.disabled");
        if (!f.hasPermission(WorldRegistry.get(p.server), p.getUUID(), Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
        if (f.suspended) throw error("approval.suspended");
        if (f.approval == Approval.PENDING) throw error("approval.already_pending");
        if (f.approvedLand.containsAll(f.land.keySet())) throw error("approval.already_approved");
        CreateCompat.refreshFactoryMachines(p.server, f);
        if (INDUSTRY_ENABLE_MACHINE_TRACKING.get() && f.machines.isEmpty()) throw error("approval.no_machines");
        FactoryApproval.request(p, f);
        p.sendSystemMessage(Component.translatable("hn.industry.approval.requested", f.name));
        return 1;
    }

    /** Factory named in the command, or the one the admin is standing in. */
    private static Factory reviewTarget(CommandContext<CommandSourceStack> c, boolean named) throws CommandSyntaxException {
        return named ? resolveFactoryArg(c) : here(c.getSource().getPlayerOrException());
    }

    private static int review(CommandContext<CommandSourceStack> c, boolean named, boolean approve, String reason) throws CommandSyntaxException {
        Factory f = reviewTarget(c, named);
        var server = c.getSource().getServer();
        String admin = c.getSource().getTextName();
        if (approve) FactoryApproval.approve(server, f, admin);
        else FactoryApproval.reject(server, f, admin, reason.isEmpty() ? "" : cleanText(reason, 256));
        CreateCompat.refreshFactoryMachines(server, f);
        c.getSource().sendSuccess(() -> Component.translatable("hn.industry.approval." + (approve ? "admin_approved" : "admin_rejected"), f.name), false);
        return 1;
    }

    private static int listRequests(CommandContext<CommandSourceStack> c) {
        var server = c.getSource().getServer();
        var pending = FactoryApproval.pending(server);
        if (pending.isEmpty()) c.getSource().sendSuccess(() -> Component.translatable("hn.industry.approval.none"), false);
        for (Factory f : pending) c.getSource().sendSuccess(() -> FactoryApproval.adminLine(server, f), false);
        return pending.size();
    }

    private static int visit(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Factory f = resolveFactoryArg(c);
        var properties = WorldRegistry.get(p.server).properties;
        // Prefer land that still needs a review, e.g. a new extension of a running factory.
        ParcelView land = f.land.keySet().stream()
                .sorted(Comparator.comparing(f.approvedLand::contains))
                .flatMap(id -> properties.parcelById(p.server, id).stream())
                .findFirst().orElseThrow(() -> error("land"));
        var level = p.server.getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, land.dimension()));
        if (level == null) throw error("land");
        int x = (land.chunkX() << 4) + 8, z = (land.chunkZ() << 4) + 8;
        level.getChunk(land.chunkX(), land.chunkZ());
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
        p.teleportTo(level, x + 0.5, y, z + 0.5, p.getYRot(), p.getXRot());
        return 1;
    }

    private static final com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> PENDING_IDS = (c, b) ->
            net.minecraft.commands.SharedSuggestionProvider.suggest(
                    FactoryApproval.pending(c.getSource().getServer()).stream().map(f -> f.id.toString()), b);

    public static Factory here(ServerPlayer p) throws CommandSyntaxException {
        Factory f = FactoryRegistry.get(p.server).at(parcel(p));
        if (f == null) throw error("land");
        return f;
    }

    private static Factory resolveFactoryArg(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(c, "factory");
        Factory f = FactoryRegistry.get(c.getSource().getServer()).findByNameOrId(raw);
        if (f == null) throw error("land");
        return f;
    }

    /** Shared server-side authority dispatcher used by BOTH chat commands and FactoryManagementScreen GUI! */
    public static boolean executeGuiAction(
            ServerPlayer p,
            Factory f,
            FactoryNetwork.Action action,
            String arg1,
            String arg2
    ) throws CommandSyntaxException {
        WorldRegistry data = WorldRegistry.get(p.server);
        FactoryRegistry book = FactoryRegistry.get(p.server);
        UUID actor = p.getUUID();

        switch (action) {
            case REFRESH -> {
                CreateCompat.refreshFactoryMachines(p.server, f);
                return false;
            }
            case RENAME -> {
                if (!f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
                f.name = cleanText(arg1, 64);
                book.changed();
                return false;
            }
            case SET_DESCRIPTION -> {
                if (!f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
                f.description = arg1 == null ? "" : arg1.strip().substring(0, Math.min(256, arg1.strip().length()));
                book.changed();
                return false;
            }
            case SET_SECTOR -> {
                if (!f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
                try {
                    f.sector = Sector.valueOf(arg1.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    throw error("choice");
                }
                book.changed();
                return false;
            }
            case INVITE_STAFF -> {
                if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                    throw error("permission");
                }
                ServerPlayer target = p.server.getPlayerList().getPlayerByName(arg1.trim());
                if (target == null) throw error("invitation");
                inviteEmployee(p.server, data, f, actor, target.getUUID());
                book.changed();
                return false;
            }
            case REMOVE_STAFF -> {
                if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                    throw error("permission");
                }
                UUID targetId = UUID.fromString(arg1);
                removeEmployee(data, f, actor, targetId);
                book.changed();
                return false;
            }
            case SET_ROLE -> {
                if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                    throw error("permission");
                }
                UUID targetId = UUID.fromString(arg1);
                Role role;
                try {
                    role = Role.valueOf(arg2.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    throw error("choice");
                }
                setEmployeeRole(data, f, actor, targetId, role);
                book.changed();
                return false;
            }
            case TOGGLE_PERM -> {
                if (!f.controls(data, actor) && !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                    throw error("permission");
                }
                UUID targetId = UUID.fromString(arg1);
                if (!f.staff.containsKey(targetId)) throw error("invitation");
                Permission perm;
                try {
                    perm = Permission.valueOf(arg2.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    throw error("choice");
                }
                boolean current = f.hasPermission(data, targetId, perm);
                f.permissionOverrides.computeIfAbsent(targetId, k -> new EnumMap<>(Permission.class)).put(perm, !current);
                book.changed();
                return false;
            }
            case CANCEL_SALARY -> {
                if (!f.controls(data, actor)) throw error("permission");
                f.contracts.remove(arg1);
                book.changed();
                return false;
            }
            case UNLINK_SHOP -> {
                if (!f.controls(data, actor)) throw error("permission");
                f.linkedShops.remove(UUID.fromString(arg1));
                book.changed();
                return false;
            }
            case DELETE_FACTORY -> {
                if (!f.controls(data, actor) && !p.hasPermissions(3)) throw error("permission");
                book.remove(f);
                return true;
            }
            case ADMIN_TOGGLE_SUSPEND -> {
                if (!p.hasPermissions(3)) throw error("permission");
                f.suspended = !f.suspended;
                f.suspendedReason = f.suspended ? "admin" : "";
                book.logAdminAction(p.getGameProfile().getName(), f.suspended ? "SUSPEND" : "RESUME", f.name + " (" + f.id + ")");
                book.changed();
                return false;
            }
            case ADMIN_REPAIR -> {
                if (!p.hasPermissions(3)) throw error("permission");
                repairFactoryLinks(p, f);
                return false;
            }
            default -> throw error("permission");
        }
    }

    public static UUID resolvePlayerUuid(net.minecraft.server.MinecraftServer server, String input) throws CommandSyntaxException {
        if (input == null || input.isBlank()) throw error("invitation");
        ServerPlayer online = server.getPlayerList().getPlayerByName(input.trim());
        if (online != null) return online.getUUID();
        try {
            return UUID.fromString(input.trim());
        } catch (IllegalArgumentException ignored) {}
        return server.getProfileCache().get(input.trim())
                .map(com.mojang.authlib.GameProfile::getId)
                .orElseThrow(() -> error("invitation"));
    }

    private static void inviteEmployee(net.minecraft.server.MinecraftServer server, WorldRegistry data, Factory f, UUID actor, UUID targetId) throws CommandSyntaxException {
        if (f.controls(data, targetId) || f.staff.containsKey(targetId)) throw error("invitation");
        if (!f.controls(data, actor) && f.staff.get(targetId) == Role.MANAGER) throw error("permission");
        f.invitations.put(targetId, System.currentTimeMillis() + 1000L * INDUSTRY_INVITE_TIMEOUT_SECONDS.get());
        ServerPlayer online = server.getPlayerList().getPlayer(targetId);
        if (online != null) {
            online.sendSystemMessage(Component.translatable("hn.industry.invited", f.name, "/factory accept " + f.id, "/factory decline " + f.id));
        }
    }

    private static void removeEmployee(WorldRegistry data, Factory f, UUID actor, UUID targetId) throws CommandSyntaxException {
        if (f.controls(data, targetId)) throw error("permission");
        if (!f.controls(data, actor) && f.staff.get(targetId) == Role.MANAGER) throw error("permission");
        f.staff.remove(targetId);
        f.permissionOverrides.remove(targetId);
        f.contracts.remove(targetId.toString());
        f.invitations.remove(targetId);
        if (targetId.equals(f.manager)) f.manager = null;
    }

    private static void setEmployeeRole(WorldRegistry data, Factory f, UUID actor, UUID targetId, Role role) throws CommandSyntaxException {
        if (!f.staff.containsKey(targetId)) throw error("invitation");
        if (!f.controls(data, actor) && (f.staff.get(targetId) == Role.MANAGER || role == Role.MANAGER)) {
            throw error("permission");
        }
        f.staff.put(targetId, role);
    }

    private static void repairFactoryLinks(ServerPlayer admin, Factory f) {
        WorldRegistry data = WorldRegistry.get(admin.server);
        FactoryRegistry book = FactoryRegistry.get(admin.server);
        int repaired = 0;
        for (UUID parcelId : List.copyOf(f.land.keySet())) {
            Optional<ParcelView> pv = data.properties.parcelById(admin.server, parcelId);
            if (pv.isEmpty() || !pv.get().town().equals(f.town)) {
                if (f.land.size() > 1) {
                    book.unlink(f, parcelId);
                    repaired++;
                }
            } else {
                String currentTitle = pv.get().owner() == null ? "municipal" : pv.get().owner().toString();
                if (!currentTitle.equals(f.land.get(parcelId))) {
                    f.land.put(parcelId, currentTitle);
                    repaired++;
                }
            }
        }
        if (f.suspended && !"admin".equals(f.suspendedReason)) {
            f.suspended = false;
            f.suspendedReason = "";
        }
        book.logAdminAction(admin.getGameProfile().getName(), "REPAIR", f.name + " (" + f.id + "), fixed=" + repaired);
        book.changed();
    }

    private static int edit(CommandContext<CommandSourceStack> c, String op) throws CommandSyntaxException {
        var p = c.getSource().getPlayerOrException();
        var data = WorldRegistry.get(p.server);
        var book = FactoryRegistry.get(p.server);
        UUID actor = p.getUUID();
        Factory f;
        if (Set.of("accept", "decline", "link", "suspend", "resume", "repair").contains(op)) {
            f = resolveFactoryArg(c);
        } else {
            f = here(p);
        }

        if (op.equals("suspend") || op.equals("resume")) {
            if (!p.hasPermissions(3)) throw error("permission");
            f.suspended = op.equals("suspend");
            f.suspendedReason = f.suspended ? "admin" : "";
            book.logAdminAction(p.getGameProfile().getName(), op.toUpperCase(Locale.ROOT), f.name + " (" + f.id + ")");
        } else if (op.equals("repair")) {
            if (!p.hasPermissions(3)) throw error("permission");
            repairFactoryLinks(p, f);
            p.sendSystemMessage(Component.translatable("hn.industry.updated", f.name));
            return 1;
        } else if (op.equals("accept") || op.equals("decline")) {
            Long expiry = f.invitations.get(actor);
            if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || expiry == null || expiry < System.currentTimeMillis()) {
                throw error("invitation");
            }
            if (op.equals("accept")) {
                int cap = INDUSTRY_MAX_EMPLOYEES_PER_FACTORY.get();
                if (cap > 0 && f.staff.size() >= cap) throw error("limit");
                f.staff.putIfAbsent(actor, Role.WORKER);
            }
            f.invitations.remove(actor);
        } else if (op.equals("leave")) {
            f.staff.remove(actor);
            f.permissionOverrides.remove(actor);
            f.contracts.remove(actor.toString());
            if (actor.equals(f.manager)) f.manager = null;
        } else if (op.equals("unlink")) {
            if (!f.controls(data, actor)) throw error("permission");
            ParcelView land = parcel(p);
            if (!book.unlink(f, land.id())) throw error("land");
        } else {
            boolean owner = f.controls(data, actor);
            switch (op) {
                case "link" -> {
                    if (!owner) throw error("permission");
                    ParcelView land = parcel(p);
                    if (!holdsTitle(p, land) || !land.town().equals(f.town)
                            || (INDUSTRY_REQUIRE_INDUSTRIAL_PLOT.get() && !"INDUSTRIAL".equals(land.type()))
                            || book.at(land) != null
                            || (f.ownership == Ownership.PRIVATE ? !f.owner.equals(land.owner()) : land.owner() != null)) {
                        throw error("land");
                    }
                    book.link(f, land);
                    CreateCompat.refreshFactoryMachines(p.server, f);
                }
                case "delete" -> {
                    if (!owner && !p.hasPermissions(3)) throw error("permission");
                    book.remove(f);
                }
                case "rename" -> {
                    if (!f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
                    f.name = cleanText(StringArgumentType.getString(c, "name"), 64);
                }
                case "description" -> {
                    if (!f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
                    f.description = cleanText(StringArgumentType.getString(c, "text"), 256);
                }
                case "sector" -> {
                    if (!f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS)) throw error("permission");
                    f.sector = enumValue(Sector.class, c, "sector");
                }
                case "manager" -> {
                    if (!owner) throw error("permission");
                    UUID target = resolvePlayerUuid(p.server, StringArgumentType.getString(c, "player"));
                    f.manager = target;
                    f.staff.putIfAbsent(target, Role.MANAGER);
                }
                case "manager_clear" -> {
                    if (!owner) throw error("permission");
                    f.manager = null;
                }
                case "ownership" -> {
                    if (!owner) throw error("permission");
                    Ownership next = enumValue(Ownership.class, c, "ownership");
                    ParcelView land = parcel(p);
                    if (!holdsTitle(p, land)) throw error("land");
                    switch (next) {
                        case PRIVATE -> {
                            if (!INDUSTRY_ALLOW_PRIVATE_FACTORIES.get() || land.owner() == null) throw error("land");
                            f.ownership = Ownership.PRIVATE;
                            f.owner = land.owner();
                        }
                        case MUNICIPAL -> {
                            if (!INDUSTRY_ALLOW_MUNICIPAL_FACTORIES.get() || land.owner() != null) throw error("land");
                            f.ownership = Ownership.MUNICIPAL;
                            f.owner = f.town;
                        }
                        case STATE -> {
                            var nat = data.getTownNation(f.town).orElseThrow(() -> error("land"));
                            if (!INDUSTRY_ALLOW_STATE_FACTORIES.get() || land.owner() != null || !actor.equals(data.leader(nat))) {
                                throw error("land");
                            }
                            f.ownership = Ownership.STATE;
                            f.owner = nat.id();
                        }
                    }
                }
                case "invite" -> {
                    if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                        throw error("permission");
                    }
                    UUID target = resolvePlayerUuid(p.server, StringArgumentType.getString(c, "player"));
                    inviteEmployee(p.server, data, f, actor, target);
                }
                case "remove" -> {
                    if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                        throw error("permission");
                    }
                    removeEmployee(data, f, actor, resolvePlayerUuid(p.server, StringArgumentType.getString(c, "player")));
                }
                case "role" -> {
                    if (!INDUSTRY_EMPLOYMENT_ENABLED.get() || !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                        throw error("permission");
                    }
                    setEmployeeRole(data, f, actor, resolvePlayerUuid(p.server, StringArgumentType.getString(c, "player")),
                            enumValue(Role.class, c, "role"));
                }
                case "perm" -> {
                    if (!f.controls(data, actor) && !f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES)) {
                        throw error("permission");
                    }
                    UUID target = resolvePlayerUuid(p.server, StringArgumentType.getString(c, "player"));
                    if (!f.staff.containsKey(target)) throw error("invitation");
                    Permission perm = enumValue(Permission.class, c, "perm");
                    boolean allowed = BoolArgumentType.getBool(c, "allowed");
                    f.permissionOverrides.computeIfAbsent(target, k -> new EnumMap<>(Permission.class)).put(perm, allowed);
                }
                case "shop_link", "shop_unlink" -> {
                    if (!owner) throw error("permission");
                    PlayerShop shop = findLookedAtShop(p, data);
                    if (shop == null) throw error("land");
                    if (!shop.ownerId.equals(actor) && !p.hasPermissions(3)) throw error("permission");
                    if (op.equals("shop_link")) f.linkedShops.add(shop.shopId);
                    else f.linkedShops.remove(shop.shopId);
                }
                default -> throw error("permission");
            }
        }
        book.changed();
        p.sendSystemMessage(Component.translatable("hn.industry.updated", f.name));
        return 1;
    }

    private static PlayerShop findLookedAtShop(ServerPlayer p, WorldRegistry data) {
        HitResult hit = p.pick(6.0D, 0.0F, false);
        var dim = p.level().dimension().location();
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = bhr.getBlockPos();
            PlayerShop s = data.shops.atChest(dim, pos);
            if (s != null) return s;
            s = data.shops.atSign(dim, pos);
            if (s != null) return s;
        }
        // Fallback: check immediate 3x3 neighborhood
        BlockPos base = p.blockPosition();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    PlayerShop s = data.shops.atChest(dim, base.offset(dx, dy, dz));
                    if (s != null && s.ownerId.equals(p.getUUID())) return s;
                }
            }
        }
        return null;
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, CommandContext<CommandSourceStack> c, String key) throws CommandSyntaxException {
        try {
            return Enum.valueOf(type, StringArgumentType.getString(c, key).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            throw error("choice");
        }
    }

    private static int openPanel(CommandContext<CommandSourceStack> c, View view, UUID id) throws CommandSyntaxException {
        return PanelNetwork.open(c.getSource().getPlayerOrException(), view, id) ? 1 : 0;
    }

    private static int openFactoryGui(ServerPlayer player, Factory f, int tab) {
        return FactoryNetwork.openFactoryScreen(player, f.id, tab) ? 1 : 0;
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        var root = literal("factory").requires(s -> enabled()).executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            var parcelOpt = PropertyBook.effectiveParcel(p.server, p.level().dimension().location(), p.blockPosition());
            Factory f = parcelOpt.map(pv -> FactoryRegistry.get(p.server).at(pv)).orElse(null);
            if (f != null) return openFactoryGui(p, f, 0);
            return openPanel(c, View.FACTORIES, null);
        });

        var create = literal("create")
                .then(argument("name", StringArgumentType.greedyString()).executes(c -> create(c, Ownership.PRIVATE)));
        for (Ownership kind : Ownership.values()) {
            create.then(literal(kind.name().toLowerCase(Locale.ROOT))
                    .then(argument("name", StringArgumentType.greedyString()).executes(c -> create(c, kind))));
        }
        root.then(create);
        root.then(literal("request").executes(FactoryCommands::requestApproval));
        root.then(literal("list").executes(c -> openPanel(c, View.FACTORIES, null)));
        root.then(literal("info").then(argument("factory", StringArgumentType.greedyString()).executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            Factory f = resolveFactoryArg(c);
            return openFactoryGui(p, f, 0);
        })));
        root.then(literal("manage").executes(c -> openFactoryGui(c.getSource().getPlayerOrException(), here(c.getSource().getPlayerOrException()), 0)));
        root.then(literal("machines").executes(c -> openFactoryGui(c.getSource().getPlayerOrException(), here(c.getSource().getPlayerOrException()), 2)));
        root.then(literal("production").executes(c -> openFactoryGui(c.getSource().getPlayerOrException(), here(c.getSource().getPlayerOrException()), 3)));

        for (String op : List.of("accept", "decline", "link")) {
            root.then(literal(op).then(argument("factory", StringArgumentType.greedyString()).executes(c -> edit(c, op))));
        }
        for (String landCmd : List.of("plot", "quarter")) {
            root.then(literal(landCmd)
                    .then(literal("add").then(argument("factory", StringArgumentType.greedyString()).executes(c -> edit(c, "link"))))
                    .then(literal("remove").executes(c -> edit(c, "unlink"))));
        }

        root.then(literal("delete")
                .executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Factory f = here(p);
                    p.sendSystemMessage(Component.translatable("hn.industry.delete_confirm", f.name));
                    return 1;
                })
                .then(literal("confirm").executes(c -> edit(c, "delete"))));
        root.then(literal("rename").then(argument("name", StringArgumentType.greedyString()).executes(c -> edit(c, "rename"))));
        root.then(literal("description").then(argument("text", StringArgumentType.greedyString()).executes(c -> edit(c, "description"))));
        root.then(literal("sector").then(argument("sector", StringArgumentType.word()).executes(c -> edit(c, "sector"))));
        root.then(literal("ownership").then(argument("ownership", StringArgumentType.word()).executes(c -> edit(c, "ownership"))));
        root.then(literal("manager")
                .then(literal("clear").executes(c -> edit(c, "manager_clear")))
                .then(argument("player", StringArgumentType.word()).executes(c -> edit(c, "manager"))));

        var shop = literal("shop")
                .then(literal("link").executes(c -> edit(c, "shop_link")))
                .then(literal("unlink").executes(c -> edit(c, "shop_unlink")));
        root.then(shop);

        var staff = literal("staff")
                .then(literal("leave").executes(c -> edit(c, "leave")))
                .then(literal("list").executes(c -> openFactoryGui(c.getSource().getPlayerOrException(), here(c.getSource().getPlayerOrException()), 1)))
                .then(literal("accept").then(argument("factory", StringArgumentType.greedyString()).executes(c -> edit(c, "accept"))))
                .then(literal("decline").then(argument("factory", StringArgumentType.greedyString()).executes(c -> edit(c, "decline"))));
        for (String op : List.of("invite", "remove")) {
            staff.then(literal(op).then(argument("player", StringArgumentType.word()).executes(c -> edit(c, op))));
        }
        staff.then(literal("role").then(argument("player", StringArgumentType.word())
                .then(argument("role", StringArgumentType.word()).executes(c -> edit(c, "role")))));
        staff.then(literal("perm").then(argument("player", StringArgumentType.word())
                .then(argument("perm", StringArgumentType.word())
                        .then(argument("allowed", BoolArgumentType.bool()).executes(c -> edit(c, "perm"))))));
        root.then(staff);

        dev.zeorez.historicalnations.core.FactoryPayroll.commands(root);
        d.register(root);

        var admin = literal("industry").executes(c -> openPanel(c, View.INDUSTRY_ADMIN, null));
        for (String op : List.of("suspend", "resume", "repair")) {
            admin.then(literal(op).then(argument("factory", StringArgumentType.greedyString()).executes(c -> edit(c, op))));
        }
        admin.then(literal("requests").executes(FactoryCommands::listRequests));
        admin.then(literal("visit").then(argument("factory", StringArgumentType.greedyString())
                .suggests(PENDING_IDS).executes(FactoryCommands::visit)));
        admin.then(literal("approve").executes(c -> review(c, false, true, ""))
                .then(argument("factory", StringArgumentType.greedyString())
                        .suggests(PENDING_IDS).executes(c -> review(c, true, true, ""))));
        // Not greedy, because a reason may follow: names with spaces need quotes here.
        admin.then(literal("reject").executes(c -> review(c, false, false, ""))
                .then(argument("factory", StringArgumentType.string())
                        .suggests(PENDING_IDS).executes(c -> review(c, true, false, ""))
                        .then(argument("reason", StringArgumentType.greedyString())
                                .executes(c -> review(c, true, false, StringArgumentType.getString(c, "reason"))))));
        admin.then(literal("rescan").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            int chunks = CreateCompat.rescanLoadedFactoryChunks(p.server);
            FactoryRegistry.get(p.server).logAdminAction(p.getGameProfile().getName(), "RESCAN", "loadedChunks=" + chunks);
            p.sendSystemMessage(Component.translatable("hn.industry.admin_rescanned", chunks));
            return 1;
        }));
        admin.then(literal("audit").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            var log = FactoryRegistry.get(p.server).adminAuditLog;
            if (log.isEmpty()) {
                p.sendSystemMessage(Component.translatable("hn.industry.no_data"));
            } else {
                int start = Math.max(0, log.size() - 10);
                for (int i = start; i < log.size(); i++) {
                    p.sendSystemMessage(Component.literal(log.get(i)));
                }
            }
            return 1;
        }));
        d.register(literal("hnc").then(literal("admin").then(admin.requires(s -> s.hasPermission(3) && enabled()))));
    }
}
