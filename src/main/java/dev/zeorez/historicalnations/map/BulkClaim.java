package dev.zeorez.historicalnations.map;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.integration.TownTerritories;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Buys several town chunks picked on the world map. The client first asks for a QUOTE, shows the price, and only then sends
 * CONFIRM with the quoted chunks and price. The server plans again on CONFIRM and takes nothing if anything has changed.
 */
public final class BulkClaim {
    /** Largest number of chunks in one purchase. */
    public static final int MAX_CHUNKS = 256;

    public enum Stage { QUOTE, DONE, ERROR }

    /** price is ignored for a quote. */
    public record Request(int serial, boolean confirm, long price, long[] chunks) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(serial);
            b.writeBoolean(confirm);
            b.writeVarLong(price);
            writeChunks(b, chunks);
        }

        static Request read(FriendlyByteBuf b) {
            return new Request(b.readVarInt(), b.readBoolean(), b.readVarLong(), readChunks(b));
        }
    }

    /** chunks: what will be (QUOTE) or was (DONE) bought. skipped: requested chunks that cannot be bought. */
    public record Result(int serial, Stage stage, long[] chunks, int skipped, long price, int gold, Component message) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(serial);
            b.writeEnum(stage);
            writeChunks(b, chunks);
            b.writeVarInt(skipped);
            b.writeVarLong(price);
            b.writeVarInt(gold);
            b.writeComponent(message);
        }

        static Result read(FriendlyByteBuf b) {
            return new Result(b.readVarInt(), b.readEnum(Stage.class), readChunks(b), b.readVarInt(), b.readVarLong(),
                    b.readVarInt(), b.readComponent());
        }
    }

    private static final Map<ServerPlayer, Integer> LAST = new WeakHashMap<>();

    private BulkClaim() {}

    private static void writeChunks(FriendlyByteBuf b, long[] chunks) {
        b.writeVarInt(chunks.length);
        for (long c : chunks) b.writeLong(c);
    }

    private static long[] readChunks(FriendlyByteBuf b) {
        int n = b.readVarInt();
        if (n < 0 || n > MAX_CHUNKS) throw new IllegalArgumentException("Invalid chunk count");
        long[] out = new long[n];
        for (int i = 0; i < n; i++) out[i] = b.readLong();
        return out;
    }

    private static void receive(ServerPlayer p, Request r) {
        int tick = p.server.getTickCount();
        if (!TerritoryConfig.MAP_ENABLED.get()) return;
        if (tick - LAST.getOrDefault(p, -100) < 4) {
            MapNetwork.sendToPlayer(p, failure(r.serial, Component.translatable("historical_nations.bulk_busy")));
            return;
        }
        LAST.put(p, tick);
        var result = handle(p, r);
        // The map may have been closed in the meantime; the payment is always reported.
        if (result.stage == Stage.DONE) p.sendSystemMessage(result.message);
        MapNetwork.sendToPlayer(p, result);
    }

    private static Result failure(int serial, Component message) {
        return new Result(serial, Stage.ERROR, new long[0], 0, 0, 0, message);
    }

    /** Logical server thread only. */
    public static Result handle(ServerPlayer p, Request r) {
        if (dev.zeorez.historicalnations.property.Justice.isPrisoner(p))
            return failure(r.serial, Component.translatable("historical_nations.jail_denied"));
        var dimension = MapCalibration.fromServer(p.server).dimension();
        List<Location> wanted = new ArrayList<>(r.chunks.length);
        for (long c : r.chunks) wanted.add(new Location(dimension, MapModels.unpackChunkX(c), MapModels.unpackChunkZ(c)));
        try {
            var land = new TownTerritories(p.server);
            var plan = r.confirm ? land.claimMany(p, wanted, r.price) : land.planClaims(p, wanted);
            long[] chunks = plan.chunks().stream().mapToLong(l -> MapModels.packChunk(l.x(), l.z())).toArray();
            return new Result(r.serial, r.confirm ? Stage.DONE : Stage.QUOTE, chunks, plan.skipped(), plan.price(), plan.gold(),
                    r.confirm ? Component.translatable("historical_nations.bulk_done", chunks.length, plan.price()) : Component.empty());
        } catch (CommandSyntaxException e) {
            return failure(r.serial, ComponentUtils.fromMessage(e.getRawMessage()));
        } catch (RuleViolation e) {
            return failure(r.serial, Component.translatable("historical_nations." + e.getMessage()));
        } catch (RuntimeException e) {
            LogUtils.getLogger().error("Bulk claim by {} failed", p.getGameProfile().getName(), e);
            return failure(r.serial, Component.translatable("historical_nations.bulk_changed"));
        }
    }

    static void register(int id, Consumer<Result> client) {
        MapNetwork.CHANNEL.messageBuilder(Request.class, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Request::write).decoder(Request::read)
                .consumerMainThread((r, ctx) -> {
                    ServerPlayer p = ctx.get().getSender();
                    if (p != null && p.server != null) receive(p, r);
                }).add();
        MapNetwork.CHANNEL.messageBuilder(Result.class, id + 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Result::write).decoder(Result::read)
                .consumerMainThread((r, ctx) -> client.accept(r)).add();
    }
}
