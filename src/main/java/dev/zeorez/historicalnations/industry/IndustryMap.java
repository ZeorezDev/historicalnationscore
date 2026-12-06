package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.map.MapNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.Consumer;

/**
 * Viewport-bounded server -> client query channel for the Political World Map's
 * INDUSTRY & INFRASTRUCTURE mode (3-tier LOD clustering + Industrial Plot overlay + factory metadata).
 */
public final class IndustryMap {
    public record Query(int serial, int left, int top, int right, int bottom) {}

    public record Marker(
            @Nullable UUID id,
            String name,
            String townName,
            String nationName,
            String sector,
            String ownership,
            String ownerName,
            String status,
            int x,
            int z,
            int count,
            int employees,
            int machines
    ) {}

    public record Result(int serial, List<Marker> markers, List<Long> industrialChunks) {}

    private static final Map<ServerPlayer, Integer> last = new WeakHashMap<>();

    private IndustryMap() {}

    private static void query(ServerPlayer p, Query q) {
        if (p == null || !FactoryCommands.enabled() || !TerritoryConfig.MAP_ENABLED.get() || !TerritoryConfig.INDUSTRY_MAP_ENABLED.get()) {
            return;
        }
        int tick = p.server.getTickCount();
        if (tick - last.getOrDefault(p, -100) < 8) return;
        last.put(p, tick);

        long span = (long) q.right - q.left;
        if (span < 0 || q.bottom < q.top) return;

        var data = WorldRegistry.get(p.server);
        var book = FactoryRegistry.get(p.server);
        var viewerNation = data.getPlayerNation(p.getUUID()).orElse(null);
        boolean isAdmin = p.hasPermissions(3);
        String dimStr = p.level().dimension().location().toString();

        var groups = new LinkedHashMap<UUID, Marker>();
        if (TerritoryConfig.INDUSTRY_MAP_SHOW_FACTORIES.get()) {
            for (var f : book.factories.values()) {
                int x = f.anchorX * 16 + 8;
                int z = f.anchorZ * 16 + 8;
                if (!f.dimension.equals(dimStr) || x < q.left || x > q.right || z < q.top || z > q.bottom) {
                    continue;
                }
                var ownerNation = data.getTownNation(f.town).orElse(null);
                boolean enemy = !isAdmin && viewerNation != null && ownerNation != null
                        && TerritoryConfig.INDUSTRY_WAR_RESTRICT_ENEMY_INFO.get()
                        && data.wars.findOngoingWarBetween(viewerNation.id(), ownerNation.id(), false).isPresent();
                if (enemy) continue;

                boolean cluster = span > 2048;
                boolean nationCluster = span > 16384 && ownerNation != null;
                UUID key = cluster ? (nationCluster ? ownerNation.id() : f.town) : f.id;
                var prev = groups.get(key);
                if (prev != null) {
                    groups.put(key, new Marker(
                            null, prev.name, prev.townName, prev.nationName, "", "", "", "",
                            prev.x, prev.z, prev.count + 1,
                            prev.employees + f.staff.size(), prev.machines + f.machines.size()
                    ));
                } else if (groups.size() < 128) {
                    String townName = data.getTownById(f.town).map(Town::name).orElse("—");
                    String nationName = ownerNation != null ? ownerNation.name() : "Independent";
                    String title = cluster ? (nationCluster ? nationName : townName) : f.name;
                    String ownerName = switch (f.ownership) {
                        case PRIVATE -> resolveName(p.server, f.owner);
                        case MUNICIPAL -> townName;
                        case STATE -> nationName;
                    };
                    boolean showDetails = isAdmin || f.controls(data, p.getUUID()) || f.staff.containsKey(p.getUUID())
                            || TerritoryConfig.INDUSTRY_MAP_SHOW_PRIVATE_PRODUCTION_DETAILS.get();
                    String status = !cluster && TerritoryConfig.INDUSTRY_MAP_SHOW_STATUS.get()
                            ? f.computeStatus().name() : "";
                    groups.put(key, new Marker(
                            cluster ? null : f.id,
                            title,
                            townName,
                            nationName,
                            cluster ? "" : f.sector.name(),
                            cluster ? "" : f.ownership.name(),
                            cluster ? "" : ownerName,
                            status,
                            x,
                            z,
                            1,
                            showDetails ? f.staff.size() : -1,
                            showDetails ? f.machines.size() : -1
                    ));
                }
            }
        }

        List<Long> industrialChunks = List.of();
        if (TerritoryConfig.INDUSTRY_MAP_SHOW_PLOTS.get() && span <= 8192) {
            int minCx = Math.floorDiv(q.left, 16);
            int maxCx = Math.floorDiv(q.right, 16);
            int minCz = Math.floorDiv(q.top, 16);
            int maxCz = Math.floorDiv(q.bottom, 16);
            industrialChunks = data.properties.industrialChunksInBounds(
                    p.level().dimension().location(), minCx, minCz, maxCx, maxCz, 512
            );
        }

        MapNetwork.sendToPlayer(p, new Result(q.serial, List.copyOf(groups.values()), industrialChunks));
    }

    private static String resolveName(MinecraftServer server, @Nullable UUID id) {
        if (id == null) return "—";
        var online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        return server.getProfileCache().get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString().substring(0, 8));
    }

    private static void write(Result r, FriendlyByteBuf b) {
        b.writeInt(r.serial);
        b.writeVarInt(r.markers.size());
        for (var m : r.markers) {
            b.writeNullable(m.id, FriendlyByteBuf::writeUUID);
            b.writeUtf(m.name, 128);
            b.writeUtf(m.townName, 128);
            b.writeUtf(m.nationName, 128);
            b.writeUtf(m.sector, 32);
            b.writeUtf(m.ownership, 32);
            b.writeUtf(m.ownerName, 128);
            b.writeUtf(m.status, 32);
            b.writeInt(m.x);
            b.writeInt(m.z);
            b.writeVarInt(m.count);
            b.writeVarInt(m.employees);
            b.writeVarInt(m.machines);
        }
        b.writeVarInt(r.industrialChunks.size());
        for (long packed : r.industrialChunks) {
            b.writeLong(packed);
        }
    }

    private static Result read(FriendlyByteBuf b) {
        int serial = b.readInt();
        int count = b.readVarInt();
        if (count < 0 || count > 128) throw new IllegalArgumentException("Invalid marker count");
        var markers = new ArrayList<Marker>(count);
        for (int i = 0; i < count; i++) {
            markers.add(new Marker(
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readUtf(128),
                    b.readUtf(128),
                    b.readUtf(128),
                    b.readUtf(32),
                    b.readUtf(32),
                    b.readUtf(128),
                    b.readUtf(32),
                    b.readInt(),
                    b.readInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt()
            ));
        }
        int chunkCount = b.readVarInt();
        if (chunkCount < 0 || chunkCount > 512) throw new IllegalArgumentException("Invalid industrial chunk count");
        var chunks = new ArrayList<Long>(chunkCount);
        for (int i = 0; i < chunkCount; i++) {
            chunks.add(b.readLong());
        }
        return new Result(serial, markers, chunks);
    }

    public static void register(int id, Consumer<Result> client) {
        MapNetwork.CHANNEL.messageBuilder(Query.class, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder((q, b) -> {
                    b.writeInt(q.serial);
                    b.writeInt(q.left);
                    b.writeInt(q.top);
                    b.writeInt(q.right);
                    b.writeInt(q.bottom);
                })
                .decoder(b -> new Query(b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readInt()))
                .consumerMainThread((q, ctx) -> query(ctx.get().getSender(), q))
                .add();
        MapNetwork.CHANNEL.messageBuilder(Result.class, id + 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(IndustryMap::write)
                .decoder(IndustryMap::read)
                .consumerMainThread((r, ctx) -> client.accept(r))
                .add();
    }
}
