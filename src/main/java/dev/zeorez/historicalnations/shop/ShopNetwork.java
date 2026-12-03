package dev.zeorez.historicalnations.shop;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.ChunkVisualEntry;
import dev.zeorez.historicalnations.shop.ShopModels.ManagementViewDto;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.TradeViewDto;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Dedicated Forge 1.20.1 network channel for Player Chest Shops (Stages 9, 10, 15, 23).
 *
 * - Strictly zero Dist.CLIENT imports on server.
 * - Per-player rate limiting and bounded payload decoding to block spoofed packet floods.
 */
public final class ShopNetwork {
    public static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "shops"),
            () -> PROTOCOL,
            NetworkRegistry.acceptMissingOr(PROTOCOL),
            NetworkRegistry.acceptMissingOr(PROTOCOL)
    );

    public enum ManageAction {
        SET_MODE,
        SET_PRICE,
        SET_BULK_SIZE,
        SET_CURRENCY,
        SET_ENABLED,
        DEPOSIT_GOLD,
        COLLECT_GOLD,
        ADD_STAFF,
        REMOVE_STAFF,
        CLEAR_STAFF,
        TOGGLE_STAFF_PERM,
        PAGE_HISTORY,
        REMOVE_SHOP,
        OPEN_STOCK_CHEST,
        REFRESH
    }

    public interface ClientHandler {
        void onOpenTrade(OpenTradePacket pkt);
        void onOpenManagement(OpenManagementPacket pkt);
        void onCloseShopScreen(CloseShopScreenPacket pkt);
        void onChunkVisuals(ChunkShopVisualsPacket pkt);
    }

    private static volatile ClientHandler clientHandler;
    private static final Map<ServerPlayer, RateWindow> LIMITS = new WeakHashMap<>();

    private static final class RateWindow {
        int startTick;
        int count;
    }

    private ShopNetwork() {}

    public static void setClientHandler(ClientHandler handler) {
        clientHandler = handler;
    }

    public static boolean permit(ServerPlayer player) {
        if (player == null || player.server == null) return false;
        RateWindow w = LIMITS.computeIfAbsent(player, k -> new RateWindow());
        int tick = player.server.getTickCount();
        if (tick - w.startTick >= 20) {
            w.startTick = tick;
            w.count = 0;
        }
        return ++w.count <= 16;
    }

    public static boolean canSend(ServerPlayer player) {
        return player != null
                && player.connection != null
                && player.connection.connection != null
                && player.connection.connection.isConnected()
                && player.server != null
                && player.server.getPlayerList().getPlayer(player.getUUID()) == player
                && CHANNEL.isRemotePresent(player.connection.connection);
    }

    public static void sendToPlayer(ServerPlayer player, Object packet) {
        if (canSend(player)) {
            CHANNEL.sendTo(packet, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        }
    }

    public static void syncChunkVisualsToPlayer(ServerPlayer player, ServerLevel level, int chunkX, int chunkZ) {
        if (!canSend(player) || level == null) return;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        Location loc = new Location(level.dimension().location(), chunkX, chunkZ);
        List<PlayerShop> shops = data.shops.inChunk(loc);
        if (shops.isEmpty()) return;
        sendToPlayer(player, buildChunkVisualPacket(data, loc, shops));
    }

    public static void broadcastChunkVisuals(ServerLevel level, Location loc) {
        if (level == null || !level.dimension().location().equals(loc.dimension())) return;
        if (!level.hasChunk(loc.x(), loc.z())) return;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        List<PlayerShop> shops = data.shops.inChunk(loc);
        ChunkShopVisualsPacket pkt = buildChunkVisualPacket(data, loc, shops);
        CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> level.getChunk(loc.x(), loc.z())), pkt);
    }

    private static ChunkShopVisualsPacket buildChunkVisualPacket(WorldRegistry data, Location loc, List<PlayerShop> shops) {
        List<ChunkVisualEntry> entries = new ArrayList<>(shops.size());
        for (PlayerShop s : shops) {
            if (!s.primaryChunk().equals(loc)) continue; // Avoid duplicate visual for cross-chunk edge if ever present
            boolean active = s.status == ShopStatus.ACTIVE
                    && TerritoryConfig.SHOPS_ENABLED.get()
                    && (!TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()
                    || data.wars.occupationAt(s.primaryChunk()) == null);
            entries.add(new ChunkVisualEntry(s.primaryPos, s.secondaryPos, s.product(), active));
        }
        return new ChunkShopVisualsPacket(
                loc.dimension(),
                loc.x(),
                loc.z(),
                TerritoryConfig.SHOPS_SHOW_FLOATING_ITEMS.get(),
                TerritoryConfig.SHOPS_FLOATING_ITEM_DISTANCE.get(),
                entries
        );
    }

    // --- Packet Records ---

    public record OpenTradePacket(TradeViewDto view, Component feedback, boolean success) {
        public void write(FriendlyByteBuf b) {
            view.write(b);
            b.writeComponent(feedback == null ? Component.empty() : feedback);
            b.writeBoolean(success);
        }

        public static OpenTradePacket read(FriendlyByteBuf b) {
            return new OpenTradePacket(TradeViewDto.read(b), b.readComponent(), b.readBoolean());
        }
    }

    public record OpenManagementPacket(ManagementViewDto view, Component feedback, boolean success) {
        public void write(FriendlyByteBuf b) {
            view.write(b);
            b.writeComponent(feedback == null ? Component.empty() : feedback);
            b.writeBoolean(success);
        }

        public static OpenManagementPacket read(FriendlyByteBuf b) {
            return new OpenManagementPacket(ManagementViewDto.read(b), b.readComponent(), b.readBoolean());
        }
    }

    public record CloseShopScreenPacket(UUID shopId, Component message) {
        public void write(FriendlyByteBuf b) {
            b.writeUUID(shopId);
            b.writeComponent(message == null ? Component.empty() : message);
        }

        public static CloseShopScreenPacket read(FriendlyByteBuf b) {
            return new CloseShopScreenPacket(b.readUUID(), b.readComponent());
        }
    }

    public record ShopTradeRequestPacket(
            UUID txRequestId,
            UUID shopId,
            long expectedRevision,
            ShopMode expectedMode,
            int packages,
            long expectedTotalOrNet
    ) {
        public void write(FriendlyByteBuf b) {
            b.writeUUID(txRequestId);
            b.writeUUID(shopId);
            b.writeLong(expectedRevision);
            b.writeEnum(expectedMode);
            b.writeVarInt(packages);
            b.writeLong(expectedTotalOrNet);
        }

        public static ShopTradeRequestPacket read(FriendlyByteBuf b) {
            UUID reqId = b.readUUID();
            UUID shopId = b.readUUID();
            long rev = b.readLong();
            ShopMode mode = b.readEnum(ShopMode.class);
            int pkgs = b.readVarInt();
            long expected = b.readLong();
            return new ShopTradeRequestPacket(reqId, shopId, rev, mode, pkgs, expected);
        }
    }

    public record ShopManageRequestPacket(
            UUID shopId,
            long expectedRevision,
            ManageAction action,
            long numericValue,
            String textValue,
            UUID targetPlayerId,
            int permOrdinal,
            int historyPage
    ) {
        public void write(FriendlyByteBuf b) {
            b.writeUUID(shopId);
            b.writeLong(expectedRevision);
            b.writeEnum(action);
            b.writeLong(numericValue);
            b.writeUtf(textValue == null ? "" : textValue, 64);
            b.writeNullable(targetPlayerId, FriendlyByteBuf::writeUUID);
            b.writeVarInt(permOrdinal);
            b.writeVarInt(historyPage);
        }

        public static ShopManageRequestPacket read(FriendlyByteBuf b) {
            return new ShopManageRequestPacket(
                    b.readUUID(),
                    b.readLong(),
                    b.readEnum(ManageAction.class),
                    b.readLong(),
                    b.readUtf(64),
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readVarInt(),
                    b.readVarInt()
            );
        }
    }

    public record ChunkShopVisualsPacket(
            ResourceLocation dimension,
            int chunkX,
            int chunkZ,
            boolean showFloatingItems,
            int renderDistance,
            List<ChunkVisualEntry> entries
    ) {
        public void write(FriendlyByteBuf b) {
            b.writeResourceLocation(dimension);
            b.writeInt(chunkX);
            b.writeInt(chunkZ);
            b.writeBoolean(showFloatingItems);
            b.writeVarInt(renderDistance);
            b.writeVarInt(entries.size());
            for (ChunkVisualEntry e : entries) e.write(b);
        }

        public static ChunkShopVisualsPacket read(FriendlyByteBuf b) {
            ResourceLocation dim = b.readResourceLocation();
            int cx = b.readInt();
            int cz = b.readInt();
            boolean show = b.readBoolean();
            int dist = b.readVarInt();
            int count = Math.min(256, Math.max(0, b.readVarInt()));
            List<ChunkVisualEntry> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) list.add(ChunkVisualEntry.read(b));
            return new ChunkShopVisualsPacket(dim, cx, cz, show, dist, list);
        }
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(OpenTradePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenTradePacket::write).decoder(OpenTradePacket::read)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onOpenTrade(pkt);
                }).add();

        CHANNEL.messageBuilder(OpenManagementPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenManagementPacket::write).decoder(OpenManagementPacket::read)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onOpenManagement(pkt);
                }).add();

        CHANNEL.messageBuilder(CloseShopScreenPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CloseShopScreenPacket::write).decoder(CloseShopScreenPacket::read)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onCloseShopScreen(pkt);
                }).add();

        CHANNEL.messageBuilder(ChunkShopVisualsPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ChunkShopVisualsPacket::write).decoder(ChunkShopVisualsPacket::read)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onChunkVisuals(pkt);
                }).add();

        CHANNEL.messageBuilder(ShopTradeRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ShopTradeRequestPacket::write).decoder(ShopTradeRequestPacket::read)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender == null || sender.hasDisconnected()) return;
                    if (!permit(sender)) {
                        sender.displayClientMessage(Component.translatable("historical_nations.shop_rate_limited"), true);
                        return;
                    }
                    ShopService.handleTradePacket(sender, pkt);
                }).add();

        CHANNEL.messageBuilder(ShopManageRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ShopManageRequestPacket::write).decoder(ShopManageRequestPacket::read)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender == null || sender.hasDisconnected()) return;
                    if (!permit(sender)) {
                        sender.displayClientMessage(Component.translatable("historical_nations.shop_rate_limited"), true);
                        return;
                    }
                    ShopService.handleManagePacket(sender, pkt);
                }).add();
    }
}
