package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.compat.create.CreateCompat;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryRegistry.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Dedicated Forge 1.20.1 network channel for the 5-tab INDUSTRIAL MANAGEMENT GUI
 * (Overview, Employees, Machinery, Production, Settings).
 *
 * Strictly zero Dist.CLIENT imports on server; all actions validate authority server-side.
 */
public final class FactoryNetwork {
    public static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "industry"),
            () -> PROTOCOL,
            NetworkRegistry.acceptMissingOr(PROTOCOL),
            NetworkRegistry.acceptMissingOr(PROTOCOL)
    );

    public enum Action {
        RENAME,
        SET_DESCRIPTION,
        SET_SECTOR,
        INVITE_STAFF,
        REMOVE_STAFF,
        SET_ROLE,
        TOGGLE_PERM,
        CANCEL_SALARY,
        UNLINK_SHOP,
        DELETE_FACTORY,
        ADMIN_TOGGLE_SUSPEND,
        ADMIN_REPAIR,
        REFRESH
    }

    public record EmployeeDto(
            UUID id,
            String name,
            String role,
            List<String> permissions,
            String salarySummary
    ) {}

    public record MachineDto(
            String blockId,
            String category,
            int x,
            int y,
            int z,
            String state,
            float rpm,
            float stressUsage,
            float stressCapacity,
            boolean overstressed
    ) {}

    public record OutputDto(String itemId, long count24h, long count7d) {}

    public record LandDto(UUID parcelId, String name, String kind, boolean valid) {}

    public record FactorySnapshotPacket(
            UUID factoryId,
            int initialTab,
            String name,
            String description,
            String townName,
            String nationName,
            String ownership,
            String ownerName,
            String managerName,
            String sector,
            String status,
            boolean suspended,
            String suspendedReason,
            long foundedMs,
            long lastProductionMs,
            long prod24h,
            long prod7d,
            long prodTotal,
            long[] daily7d,
            double stressCapacity,
            double stressUsage,
            double maxRpm,
            int overstressedCount,
            boolean canManage,
            boolean canManageStaff,
            boolean canViewPrivate,
            boolean isAdmin,
            List<EmployeeDto> employees,
            List<MachineDto> machines,
            List<OutputDto> outputs,
            List<LandDto> lands,
            List<String> linkedShops
    ) {}

    public record ActionPacket(UUID factoryId, Action action, String arg1, String arg2, int tab) {}

    public record ClosePacket(String reason) {}

    public interface ClientHandler {
        void onFactorySnapshot(FactorySnapshotPacket pkt);
        void onFactoryClose(ClosePacket pkt);
    }

    private static volatile ClientHandler clientHandler;
    private static final Map<ServerPlayer, int[]> RATE = new WeakHashMap<>();

    private FactoryNetwork() {}

    public static void setClientHandler(ClientHandler handler) {
        clientHandler = handler;
    }

    private static boolean permit(ServerPlayer player) {
        if (player == null || player.server == null) return false;
        int[] w = RATE.computeIfAbsent(player, k -> new int[]{0, 0});
        int tick = player.server.getTickCount();
        if (tick - w[0] >= 20) {
            w[0] = tick;
            w[1] = 0;
        }
        return ++w[1] <= 12;
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(FactorySnapshotPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FactoryNetwork::encodeSnapshot)
                .decoder(FactoryNetwork::decodeSnapshot)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onFactorySnapshot(pkt);
                })
                .add();

        CHANNEL.messageBuilder(ActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder((pkt, b) -> {
                    b.writeUUID(pkt.factoryId);
                    b.writeEnum(pkt.action);
                    b.writeUtf(pkt.arg1 == null ? "" : pkt.arg1, 128);
                    b.writeUtf(pkt.arg2 == null ? "" : pkt.arg2, 64);
                    b.writeVarInt(pkt.tab);
                })
                .decoder(b -> new ActionPacket(
                        b.readUUID(),
                        b.readEnum(Action.class),
                        b.readUtf(128),
                        b.readUtf(64),
                        b.readVarInt()
                ))
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender != null && permit(sender) && !dev.zeorez.historicalnations.property.Justice.refuse(sender)) {
                        handleAction(sender, pkt);
                    }
                })
                .add();

        CHANNEL.messageBuilder(ClosePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((pkt, b) -> b.writeUtf(pkt.reason == null ? "" : pkt.reason, 128))
                .decoder(b -> new ClosePacket(b.readUtf(128)))
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onFactoryClose(pkt);
                })
                .add();
    }

    public static boolean openFactoryScreen(ServerPlayer viewer, UUID factoryId, int initialTab) {
        if (viewer == null || !FactoryCommands.enabled()) return false;
        FactoryRegistry reg = FactoryRegistry.get(viewer.server);
        Factory f = reg.factories.get(factoryId);
        if (f == null) return false;
        CreateCompat.refreshFactoryMachines(viewer.server, f);
        FactorySnapshotPacket pkt = buildSnapshot(viewer, f, initialTab);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), pkt);
        return true;
    }

    public static FactorySnapshotPacket buildSnapshot(ServerPlayer viewer, Factory f, int tab) {
        MinecraftServer server = viewer.server;
        WorldRegistry data = WorldRegistry.get(server);
        UUID actor = viewer.getUUID();

        boolean isAdmin = viewer.hasPermissions(3);
        boolean isController = f.controls(data, actor);
        boolean isStaff = f.staff.containsKey(actor) || actor.equals(f.manager);
        boolean canManage = isController || f.hasPermission(data, actor, Permission.MANAGE_FACTORY_SETTINGS);
        boolean canManageStaff = isController || f.hasPermission(data, actor, Permission.MANAGE_EMPLOYEES);
        boolean canViewPrivate = isAdmin || isController || isStaff
                || f.hasPermission(data, actor, Permission.VIEW_PRODUCTION_REPORTS)
                || TerritoryConfig.INDUSTRY_MAP_SHOW_PRIVATE_PRODUCTION_DETAILS.get();

        // Restrict enemy industrial intelligence if configured
        var viewerNation = data.getPlayerNation(actor).orElse(null);
        var ownerNation = data.getTownNation(f.town).orElse(null);
        if (!isAdmin && viewerNation != null && ownerNation != null
                && TerritoryConfig.INDUSTRY_WAR_RESTRICT_ENEMY_INFO.get()
                && data.wars.findOngoingWarBetween(viewerNation.id(), ownerNation.id(), false).isPresent()) {
            canViewPrivate = false;
        }

        String townName = data.getTownById(f.town).map(Town::name).orElse("—");
        String nationName = ownerNation != null ? ownerNation.name() : "—";
        String ownerName = switch (f.ownership) {
            case PRIVATE -> resolveName(server, f.owner);
            case MUNICIPAL -> townName;
            case STATE -> nationName;
        };
        String managerName = f.manager != null ? resolveName(server, f.manager) : "—";

        List<EmployeeDto> employees = new ArrayList<>();
        if (canViewPrivate) {
            for (var e : f.staff.entrySet()) {
                UUID uid = e.getKey();
                List<String> perms = f.effectivePermissions(data, uid).stream().map(Enum::name).toList();
                String salaryStr = "—";
                CompoundTag term = f.contracts.getCompound(uid.toString());
                if (!term.isEmpty()) {
                    salaryStr = term.getLong("amount") + " " + term.getString("currency") + "/" + term.getInt("hours") + "h"
                            + (term.getBoolean("accepted") ? "" : " (pending)");
                }
                employees.add(new EmployeeDto(uid, resolveName(server, uid), e.getValue().name(), perms, salaryStr));
            }
        }

        List<MachineDto> machines = new ArrayList<>();
        double[] stress = f.computeStressSummary();
        if (canViewPrivate) {
            int limit = 128;
            for (MachineRecord m : f.machines.values()) {
                if (machines.size() >= limit) break;
                machines.add(new MachineDto(
                        m.blockId, m.category, m.x, m.y, m.z,
                        m.state.name(), m.rpm, m.stressUsage, m.stressCapacity, m.overstressed
                ));
            }
        }

        List<OutputDto> outputs = new ArrayList<>();
        long[] daily7d = new long[7];
        if (canViewPrivate) {
            daily7d = f.dailyProductionLast7Days();
            Map<String, Long> out24 = f.recentOutputsByItem(24);
            Map<String, Long> out7d = f.recentOutputsByItem(168);
            Set<String> allItems = new LinkedHashSet<>();
            allItems.addAll(out24.keySet());
            allItems.addAll(out7d.keySet());
            allItems.stream()
                    .sorted((a, b) -> Long.compare(out7d.getOrDefault(b, 0L), out7d.getOrDefault(a, 0L)))
                    .limit(40)
                    .forEach(item -> outputs.add(new OutputDto(item, out24.getOrDefault(item, 0L), out7d.getOrDefault(item, 0L))));
        }

        List<LandDto> lands = new ArrayList<>();
        for (UUID parcelId : f.land.keySet()) {
            Optional<ParcelView> pv = data.properties.parcelById(server, parcelId);
            if (pv.isPresent()) {
                lands.add(new LandDto(parcelId, pv.get().name(), pv.get().type(), f.valid(data, pv.get())));
            } else {
                lands.add(new LandDto(parcelId, parcelId.toString().substring(0, 8), "MISSING", false));
            }
        }

        List<String> linkedShops = new ArrayList<>();
        if (canViewPrivate) {
            for (UUID sid : f.linkedShops) {
                var shopOpt = data.shops.byId(sid);
                if (shopOpt.isPresent()) {
                    var s = shopOpt.get();
                    linkedShops.add(s.shopId.toString().substring(0, 8) + " (" + s.mode.name() + " " + s.price + " " + (s.isGoldCurrency() ? "Gold" : s.currency) + ")");
                }
            }
        }

        return new FactorySnapshotPacket(
                f.id, Math.max(0, Math.min(4, tab)),
                f.name, f.description, townName, nationName,
                f.ownership.name(), ownerName, managerName,
                f.sector.name(), f.computeStatus().name(), f.suspended, f.suspendedReason,
                f.founded, canViewPrivate ? f.lastProduction() : 0L,
                canViewPrivate ? f.recent(24) : 0L,
                canViewPrivate ? f.recent(168) : 0L,
                canViewPrivate ? f.total() : 0L,
                daily7d,
                canViewPrivate ? stress[0] : 0D,
                canViewPrivate ? stress[1] : 0D,
                canViewPrivate ? stress[2] : 0D,
                canViewPrivate ? (int) stress[3] : 0,
                canManage, canManageStaff, canViewPrivate, isAdmin,
                employees, machines, outputs, lands, linkedShops
        );
    }

    private static void handleAction(ServerPlayer player, ActionPacket pkt) {
        if (!FactoryCommands.enabled()) return;
        FactoryRegistry reg = FactoryRegistry.get(player.server);
        Factory f = reg.factories.get(pkt.factoryId);
        if (f == null) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ClosePacket("deleted"));
            return;
        }
        try {
            boolean deleted = FactoryCommands.executeGuiAction(player, f, pkt.action, pkt.arg1, pkt.arg2);
            if (deleted) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ClosePacket("deleted"));
            } else {
                openFactoryScreen(player, f.id, pkt.tab);
            }
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            player.sendSystemMessage(Component.literal(ex.getMessage()));
            openFactoryScreen(player, f.id, pkt.tab);
        }
    }

    private static String resolveName(MinecraftServer server, @Nullable UUID id) {
        if (id == null) return "—";
        var online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        return server.getProfileCache().get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString().substring(0, 8));
    }

    private static void encodeSnapshot(FactorySnapshotPacket p, FriendlyByteBuf b) {
        b.writeUUID(p.factoryId);
        b.writeVarInt(p.initialTab);
        b.writeUtf(p.name, 64);
        b.writeUtf(p.description, 256);
        b.writeUtf(p.townName, 128);
        b.writeUtf(p.nationName, 128);
        b.writeUtf(p.ownership, 32);
        b.writeUtf(p.ownerName, 128);
        b.writeUtf(p.managerName, 128);
        b.writeUtf(p.sector, 32);
        b.writeUtf(p.status, 32);
        b.writeBoolean(p.suspended);
        b.writeUtf(p.suspendedReason, 64);
        b.writeLong(p.foundedMs);
        b.writeLong(p.lastProductionMs);
        b.writeLong(p.prod24h);
        b.writeLong(p.prod7d);
        b.writeLong(p.prodTotal);
        for (int i = 0; i < 7; i++) b.writeLong(p.daily7d != null && i < p.daily7d.length ? p.daily7d[i] : 0L);
        b.writeDouble(p.stressCapacity);
        b.writeDouble(p.stressUsage);
        b.writeDouble(p.maxRpm);
        b.writeVarInt(p.overstressedCount);
        b.writeBoolean(p.canManage);
        b.writeBoolean(p.canManageStaff);
        b.writeBoolean(p.canViewPrivate);
        b.writeBoolean(p.isAdmin);

        b.writeVarInt(p.employees.size());
        for (EmployeeDto e : p.employees) {
            b.writeUUID(e.id);
            b.writeUtf(e.name, 64);
            b.writeUtf(e.role, 32);
            b.writeVarInt(e.permissions.size());
            for (String perm : e.permissions) b.writeUtf(perm, 48);
            b.writeUtf(e.salarySummary, 64);
        }
        b.writeVarInt(p.machines.size());
        for (MachineDto m : p.machines) {
            b.writeUtf(m.blockId, 128);
            b.writeUtf(m.category, 32);
            b.writeInt(m.x);
            b.writeInt(m.y);
            b.writeInt(m.z);
            b.writeUtf(m.state, 32);
            b.writeFloat(m.rpm);
            b.writeFloat(m.stressUsage);
            b.writeFloat(m.stressCapacity);
            b.writeBoolean(m.overstressed);
        }
        b.writeVarInt(p.outputs.size());
        for (OutputDto o : p.outputs) {
            b.writeUtf(o.itemId, 128);
            b.writeLong(o.count24h);
            b.writeLong(o.count7d);
        }
        b.writeVarInt(p.lands.size());
        for (LandDto l : p.lands) {
            b.writeUUID(l.parcelId);
            b.writeUtf(l.name, 64);
            b.writeUtf(l.kind, 32);
            b.writeBoolean(l.valid);
        }
        b.writeVarInt(p.linkedShops.size());
        for (String s : p.linkedShops) b.writeUtf(s, 96);
    }

    private static FactorySnapshotPacket decodeSnapshot(FriendlyByteBuf b) {
        UUID fid = b.readUUID();
        int tab = b.readVarInt();
        String name = b.readUtf(64);
        String desc = b.readUtf(256);
        String town = b.readUtf(128);
        String nation = b.readUtf(128);
        String own = b.readUtf(32);
        String ownerName = b.readUtf(128);
        String manager = b.readUtf(128);
        String sector = b.readUtf(32);
        String status = b.readUtf(32);
        boolean susp = b.readBoolean();
        String suspReason = b.readUtf(64);
        long founded = b.readLong();
        long lastProd = b.readLong();
        long p24 = b.readLong();
        long p7 = b.readLong();
        long pTot = b.readLong();
        long[] daily = new long[7];
        for (int i = 0; i < 7; i++) daily[i] = b.readLong();
        double sCap = b.readDouble();
        double sUse = b.readDouble();
        double maxRpm = b.readDouble();
        int over = b.readVarInt();
        boolean canM = b.readBoolean();
        boolean canS = b.readBoolean();
        boolean canV = b.readBoolean();
        boolean isAdmin = b.readBoolean();

        int ec = Math.min(256, b.readVarInt());
        List<EmployeeDto> employees = new ArrayList<>(ec);
        for (int i = 0; i < ec; i++) {
            UUID uid = b.readUUID();
            String en = b.readUtf(64);
            String er = b.readUtf(32);
            int pc = Math.min(32, b.readVarInt());
            List<String> perms = new ArrayList<>(pc);
            for (int j = 0; j < pc; j++) perms.add(b.readUtf(48));
            String sal = b.readUtf(64);
            employees.add(new EmployeeDto(uid, en, er, perms, sal));
        }

        int mc = Math.min(256, b.readVarInt());
        List<MachineDto> machines = new ArrayList<>(mc);
        for (int i = 0; i < mc; i++) {
            machines.add(new MachineDto(b.readUtf(128), b.readUtf(32), b.readInt(), b.readInt(), b.readInt(),
                    b.readUtf(32), b.readFloat(), b.readFloat(), b.readFloat(), b.readBoolean()));
        }

        int oc = Math.min(128, b.readVarInt());
        List<OutputDto> outputs = new ArrayList<>(oc);
        for (int i = 0; i < oc; i++) {
            outputs.add(new OutputDto(b.readUtf(128), b.readLong(), b.readLong()));
        }

        int lc = Math.min(128, b.readVarInt());
        List<LandDto> lands = new ArrayList<>(lc);
        for (int i = 0; i < lc; i++) {
            lands.add(new LandDto(b.readUUID(), b.readUtf(64), b.readUtf(32), b.readBoolean()));
        }

        int sc = Math.min(64, b.readVarInt());
        List<String> shops = new ArrayList<>(sc);
        for (int i = 0; i < sc; i++) shops.add(b.readUtf(96));

        return new FactorySnapshotPacket(fid, tab, name, desc, town, nation, own, ownerName, manager, sector, status,
                susp, suspReason, founded, lastProd, p24, p7, pTot, daily, sCap, sUse, maxRpm, over,
                canM, canS, canV, isAdmin, employees, machines, outputs, lands, shops);
    }
}
