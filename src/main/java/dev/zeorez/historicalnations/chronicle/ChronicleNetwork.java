package dev.zeorez.historicalnations.chronicle;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dedicated Forge 1.20.1 network channel for Historical Calendar sync, World Chronicle queries,
 * HOI4 World News broadcasts, and Historical Political Map reconstruction.
 * Zero Dist.CLIENT imports.
 */
public final class ChronicleNetwork {
    public static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "calendar"),
            () -> PROTOCOL,
            NetworkRegistry.acceptMissingOr(PROTOCOL),
            NetworkRegistry.acceptMissingOr(PROTOCOL)
    );

    public interface ClientHandler {
        void onCalendarSync(CalendarSyncPacket pkt);
        void onOpenGui(OpenChronicleGuiPacket pkt);
        void onChroniclePage(ChroniclePagePacket pkt);
        void onMajorEvent(MajorEventPacket pkt);
        void onHistoricalMapResponse(HistoricalMapResponsePacket pkt);
    }

    private static volatile ClientHandler clientHandler;

    public static void setClientHandler(ClientHandler handler) {
        clientHandler = handler;
    }

    private static final Map<UUID, Long> LAST_PACKET_MS = new ConcurrentHashMap<>();

    private static boolean allowRate(ServerPlayer player) {
        long now = System.currentTimeMillis();
        Long prev = LAST_PACKET_MS.put(player.getUUID(), now);
        return prev == null || (now - prev) >= 100L;
    }

    public static boolean isCalendarAdmin(ServerPlayer player) {
        return player != null && player.hasPermissions(2);
    }

    // ==================== PACKETS ====================

    public record CalendarSyncPacket(
            long historicalEpochSeconds,
            int speed,
            boolean paused,
            int daysPerRealDay,
            double[] speedMultipliers,
            boolean hudEnabledServer,
            boolean hudHiddenPlayer,
            double hudScale,
            int hudOffsetX,
            int hudOffsetY,
            boolean isAdmin,
            long serverWallTimeMs,
            long baselineEpochSeconds
    ) {
        public void encode(FriendlyByteBuf b) {
            b.writeLong(historicalEpochSeconds);
            b.writeVarInt(speed);
            b.writeBoolean(paused);
            b.writeVarInt(daysPerRealDay);
            for (int i = 0; i < 5; i++) {
                b.writeDouble(speedMultipliers != null && i < speedMultipliers.length ? speedMultipliers[i] : 1.0D);
            }
            b.writeBoolean(hudEnabledServer);
            b.writeBoolean(hudHiddenPlayer);
            b.writeDouble(hudScale);
            b.writeVarInt(hudOffsetX);
            b.writeVarInt(hudOffsetY);
            b.writeBoolean(isAdmin);
            b.writeLong(serverWallTimeMs);
            b.writeLong(baselineEpochSeconds);
        }

        public static CalendarSyncPacket decode(FriendlyByteBuf b) {
            long hist = b.readLong();
            int spd = b.readVarInt();
            boolean paused = b.readBoolean();
            int dprd = b.readVarInt();
            double[] mults = new double[5];
            for (int i = 0; i < 5; i++) mults[i] = b.readDouble();
            boolean hudSrv = b.readBoolean();
            boolean hudHide = b.readBoolean();
            double scale = b.readDouble();
            int ox = b.readVarInt();
            int oy = b.readVarInt();
            boolean admin = b.readBoolean();
            long wall = b.readLong();
            long base = b.readLong();
            return new CalendarSyncPacket(hist, spd, paused, dprd, mults, hudSrv, hudHide, scale, ox, oy, admin, wall, base);
        }
    }

    public enum ControlAction {
        PAUSE,
        RESUME,
        TOGGLE_PAUSE,
        SPEED_UP,
        SPEED_DOWN,
        SET_SPEED,
        ADVANCE_DAYS,
        TOGGLE_HUD
    }

    public record CalendarControlPacket(ControlAction action, int intArg) {
        public void encode(FriendlyByteBuf b) {
            b.writeEnum(action);
            b.writeVarInt(intArg);
        }

        public static CalendarControlPacket decode(FriendlyByteBuf b) {
            return new CalendarControlPacket(b.readEnum(ControlAction.class), b.readVarInt());
        }
    }

    public enum ScreenKind {
        WORLD_CHRONICLE,
        CALENDAR_PANEL
    }

    public record OpenChronicleGuiPacket(ScreenKind kind, CompoundTag payload) {
        public void encode(FriendlyByteBuf b) {
            b.writeEnum(kind);
            b.writeNbt(payload == null ? new CompoundTag() : payload);
        }

        public static OpenChronicleGuiPacket decode(FriendlyByteBuf b) {
            return new OpenChronicleGuiPacket(b.readEnum(ScreenKind.class), b.readNbt());
        }
    }

    public record ChronicleQueryPacket(
            String category,
            String minImportance,
            int yearFilter,
            UUID nationFilter,
            UUID townFilter,
            String search,
            int page
    ) {
        public void encode(FriendlyByteBuf b) {
            b.writeUtf(category == null ? "" : category, 32);
            b.writeUtf(minImportance == null ? "" : minImportance, 16);
            b.writeVarInt(yearFilter);
            b.writeBoolean(nationFilter != null);
            if (nationFilter != null) b.writeUUID(nationFilter);
            b.writeBoolean(townFilter != null);
            if (townFilter != null) b.writeUUID(townFilter);
            b.writeUtf(search == null ? "" : search, 64);
            b.writeVarInt(Math.max(0, page));
        }

        public static ChronicleQueryPacket decode(FriendlyByteBuf b) {
            String cat = b.readUtf(32);
            String imp = b.readUtf(16);
            int yr = b.readVarInt();
            UUID nf = b.readBoolean() ? b.readUUID() : null;
            UUID tf = b.readBoolean() ? b.readUUID() : null;
            String q = b.readUtf(64);
            int pg = b.readVarInt();
            return new ChronicleQueryPacket(cat, imp, yr, nf, tf, q, pg);
        }
    }

    public record ChroniclePagePacket(CompoundTag payload) {
        public void encode(FriendlyByteBuf b) { b.writeNbt(payload); }
        public static ChroniclePagePacket decode(FriendlyByteBuf b) { return new ChroniclePagePacket(b.readNbt()); }
    }

    public record MajorEventPacket(CompoundTag payload) {
        public void encode(FriendlyByteBuf b) { b.writeNbt(payload); }
        public static MajorEventPacket decode(FriendlyByteBuf b) { return new MajorEventPacket(b.readNbt()); }
    }

    public record HistoricalMapQueryPacket(long requestedEpochSeconds) {
        public void encode(FriendlyByteBuf b) { b.writeLong(requestedEpochSeconds); }
        public static HistoricalMapQueryPacket decode(FriendlyByteBuf b) { return new HistoricalMapQueryPacket(b.readLong()); }
    }

    public record HistoricalMapResponsePacket(CompoundTag payload) {
        public void encode(FriendlyByteBuf b) { b.writeNbt(payload); }
        public static HistoricalMapResponsePacket decode(FriendlyByteBuf b) { return new HistoricalMapResponsePacket(b.readNbt()); }
    }

    // ==================== REGISTRATION ====================

    public static void register() {
        int id = 0;

        CHANNEL.messageBuilder(CalendarSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CalendarSyncPacket::encode)
                .decoder(CalendarSyncPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onCalendarSync(pkt);
                }).add();

        CHANNEL.messageBuilder(CalendarControlPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CalendarControlPacket::encode)
                .decoder(CalendarControlPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sp = ctx.get().getSender();
                    if (sp == null || !allowRate(sp)) return;
                    handleControl(sp, pkt);
                }).add();

        CHANNEL.messageBuilder(OpenChronicleGuiPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenChronicleGuiPacket::encode)
                .decoder(OpenChronicleGuiPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onOpenGui(pkt);
                }).add();

        CHANNEL.messageBuilder(ChronicleQueryPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ChronicleQueryPacket::encode)
                .decoder(ChronicleQueryPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sp = ctx.get().getSender();
                    if (sp == null || !allowRate(sp)) return;
                    sendChroniclePage(sp, pkt);
                }).add();

        CHANNEL.messageBuilder(ChroniclePagePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ChroniclePagePacket::encode)
                .decoder(ChroniclePagePacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onChroniclePage(pkt);
                }).add();

        CHANNEL.messageBuilder(MajorEventPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MajorEventPacket::encode)
                .decoder(MajorEventPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onMajorEvent(pkt);
                }).add();

        CHANNEL.messageBuilder(HistoricalMapQueryPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(HistoricalMapQueryPacket::encode)
                .decoder(HistoricalMapQueryPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sp = ctx.get().getSender();
                    if (sp == null || !allowRate(sp)) return;
                    sendHistoricalMapSlice(sp, pkt.requestedEpochSeconds());
                }).add();

        CHANNEL.messageBuilder(HistoricalMapResponsePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(HistoricalMapResponsePacket::encode)
                .decoder(HistoricalMapResponsePacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onHistoricalMapResponse(pkt);
                }).add();
    }

    public static void sendToServer(Object pkt) {
        CHANNEL.sendToServer(pkt);
    }

    public static boolean canSend(ServerPlayer player) {
        return player != null && !player.hasDisconnected()
                && player.connection != null && player.connection.connection != null
                && player.connection.connection.isConnected()
                && CHANNEL.isRemotePresent(player.connection.connection);
    }

    // ==================== SERVER SENDERS & HANDLERS ====================

    public static void sendCalendarSync(ServerPlayer player, WorldRegistry reg) {
        if (!canSend(player)) return;
        HistoricalCalendar cal = reg.chronicle.calendar();
        if (!cal.isInitialized()) {
            cal.onServerStarted();
            reg.chronicle.captureInitialBaselineIfNeeded();
        }
        boolean hudEnabled;
        double hudScale;
        int ox, oy;
        try {
            hudEnabled = TerritoryConfig.CAL_ENABLED.get() && TerritoryConfig.CAL_HUD_ENABLED.get();
            hudScale = TerritoryConfig.CAL_HUD_SCALE.get();
            ox = TerritoryConfig.CAL_HUD_OFFSET_X.get();
            oy = TerritoryConfig.CAL_HUD_OFFSET_Y.get();
        } catch (IllegalStateException ignored) {
            hudEnabled = true;
            hudScale = 1.0D;
            ox = 0;
            oy = 0;
        }
        CalendarSyncPacket pkt = new CalendarSyncPacket(
                cal.currentEpochSeconds(),
                cal.speed(),
                cal.isPaused(),
                HistoricalCalendar.daysPerRealDay(),
                HistoricalCalendar.allSpeedMultipliers(),
                hudEnabled,
                reg.chronicle.isHudHidden(player.getUUID()),
                hudScale,
                ox,
                oy,
                isCalendarAdmin(player),
                System.currentTimeMillis(),
                reg.chronicle.baselineEpochSeconds()
        );
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), pkt);
    }

    public static boolean openChronicleScreen(ServerPlayer player, String category, UUID nationFilter, UUID townFilter) {
        if (!canSend(player)) return false;
        CompoundTag page = buildChroniclePage(player, new ChronicleQueryPacket(
                category == null ? "" : category, "", 0, nationFilter, townFilter, "", 0));
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new OpenChronicleGuiPacket(ScreenKind.WORLD_CHRONICLE, page));
        return true;
    }

    public static boolean openCalendarScreen(ServerPlayer player) {
        if (!canSend(player)) return false;
        WorldRegistry reg = WorldRegistry.get(player.server);
        sendCalendarSync(player, reg);
        CompoundTag payload = new CompoundTag();
        payload.putInt("EventCount", reg.chronicle.events().size());
        payload.putInt("ChangeCount", reg.chronicle.territorialChanges().size());
        payload.putInt("CheckpointCount", reg.chronicle.checkpoints().size());
        payload.putLong("BaselineSec", reg.chronicle.baselineEpochSeconds());
        payload.putBoolean("OfflineAdvance", TerritoryConfig.CAL_ADVANCE_WHILE_OFFLINE.get());
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new OpenChronicleGuiPacket(ScreenKind.CALENDAR_PANEL, payload));
        return true;
    }

    public static void broadcastMajorEvent(MinecraftServer server, ChronicleModels.HistoricalEvent ev, boolean toastOnly) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", ev.id);
        tag.putString("Category", ev.category.name());
        tag.putLong("HistSec", ev.historicalEpochSeconds);
        tag.putString("Title", ev.title);
        tag.putString("Desc", ev.description);
        tag.putString("Nation", ev.primaryNationName);
        tag.putBoolean("ToastOnly", toastOnly);
        MajorEventPacket pkt = new MajorEventPacket(tag);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (canSend(sp)) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
            }
        }
    }

    private static void handleControl(ServerPlayer sp, CalendarControlPacket pkt) {
        WorldRegistry reg = WorldRegistry.get(sp.server);
        if (pkt.action() == ControlAction.TOGGLE_HUD) {
            if (!TerritoryConfig.CAL_HUD_ALLOW_PLAYER_TOGGLE.get()) {
                sp.sendSystemMessage(Component.translatable("hn.calendar.hud_toggle_disabled"));
                return;
            }
            boolean hidden = reg.chronicle.toggleHudHidden(sp.getUUID());
            sendCalendarSync(sp, reg);
            sp.sendSystemMessage(Component.translatable(hidden ? "hn.calendar.hud_hidden" : "hn.calendar.hud_shown"));
            return;
        }
        // All other controls require server admin permission
        if (TerritoryConfig.SEC_REQUIRE_ADMIN_TIME_CONTROLS.get() && !isCalendarAdmin(sp)) {
            sp.sendSystemMessage(Component.translatable("hn.calendar.admin_only"));
            return;
        }
        HistoricalCalendar cal = reg.chronicle.calendar();
        String actor = sp.getGameProfile().getName();
        switch (pkt.action()) {
            case PAUSE -> cal.setPaused(true, actor, sp.getUUID());
            case RESUME -> cal.setPaused(false, actor, sp.getUUID());
            case TOGGLE_PAUSE -> cal.setPaused(!cal.isPaused(), actor, sp.getUUID());
            case SPEED_UP -> cal.setSpeed(Math.min(5, cal.speed() + 1), actor, sp.getUUID());
            case SPEED_DOWN -> cal.setSpeed(Math.max(1, cal.speed() - 1), actor, sp.getUUID());
            case SET_SPEED -> cal.setSpeed(Math.max(1, Math.min(5, pkt.intArg())), actor, sp.getUUID());
            case ADVANCE_DAYS -> {
                int days = Math.max(1, Math.min(3650, pkt.intArg()));
                cal.advanceDays(days, actor, sp.getUUID());
                ChronicleService.recordAdminTimeEvent(reg, actor, sp.getUUID(),
                        "Calendar Advanced +" + days + " Days",
                        actor + " advanced the Historical Calendar by " + days + " days to "
                                + HistoricalCalendar.formatFullDate(cal.currentEpochSeconds()) + ".",
                        "adm_adv:" + System.currentTimeMillis());
            }
            default -> {}
        }
        reg.politicalDataChanged();
        ChronicleService.syncToAll(sp.server);
    }

    private static void sendChroniclePage(ServerPlayer sp, ChronicleQueryPacket q) {
        if (!canSend(sp)) return;
        CompoundTag payload = buildChroniclePage(sp, q);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), new ChroniclePagePacket(payload));
    }

    public static CompoundTag buildChroniclePage(ServerPlayer viewer, ChronicleQueryPacket q) {
        WorldRegistry reg = WorldRegistry.get(viewer.server);
        ChronicleModels.EventCategory cat = (q.category() == null || q.category().isBlank() || "ALL".equalsIgnoreCase(q.category()))
                ? null : ChronicleModels.EventCategory.parse(q.category());
        ChronicleModels.EventImportance minImp = (q.minImportance() == null || q.minImportance().isBlank() || "ALL".equalsIgnoreCase(q.minImportance()))
                ? null : ChronicleModels.EventImportance.parse(q.minImportance());
        Integer yr = q.yearFilter() > 0 ? q.yearFilter() : null;
        UUID viewerNation = reg.getPlayerNation(viewer.getUUID()).map(Nation::id).orElse(null);
        boolean admin = isCalendarAdmin(viewer);

        List<ChronicleModels.HistoricalEvent> all = reg.chronicle.queryEvents(
                cat, minImp, yr, q.nationFilter(), q.townFilter(), q.search(), admin, viewerNation);

        int pageSize;
        try {
            pageSize = Math.max(5, Math.min(50, TerritoryConfig.CHRONICLE_MAX_EVENTS_PER_PAGE.get()));
        } catch (IllegalStateException ignored) {
            pageSize = 25;
        }
        int totalCount = all.size();
        int totalPages = Math.max(1, (totalCount + pageSize - 1) / pageSize);
        int page = Math.max(0, Math.min(q.page(), totalPages - 1));
        int from = page * pageSize;
        int to = Math.min(totalCount, from + pageSize);

        CompoundTag out = new CompoundTag();
        out.putString("Category", cat == null ? "" : cat.name());
        out.putString("MinImp", minImp == null ? "" : minImp.name());
        out.putInt("YearFilter", yr == null ? 0 : yr);
        if (q.nationFilter() != null) out.putUUID("NationFilter", q.nationFilter());
        if (q.townFilter() != null) out.putUUID("TownFilter", q.townFilter());
        out.putString("Search", q.search() == null ? "" : q.search());
        out.putInt("Page", page);
        out.putInt("TotalPages", totalPages);
        out.putInt("TotalCount", totalCount);
        out.putLong("CurrentHistSec", reg.chronicle.calendar().currentEpochSeconds());

        ListTag rows = new ListTag();
        for (int i = from; i < to; i++) {
            rows.add(all.get(i).save());
        }
        out.put("Events", rows);

        // Include archived nation/town directory (both active and dissolved!) for archive tabs
        ListTag nationIndex = new ListTag();
        for (var m : reg.chronicle.allNationHistories()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Id", m.id);
            row.putString("Name", m.currentName);
            row.putLong("FoundedSec", m.foundedEpochSeconds);
            row.putBoolean("Legacy", m.preCalendarLegacy);
            row.putBoolean("Dissolved", m.dissolved);
            if (m.dissolved) row.putLong("DissolvedSec", m.dissolvedEpochSeconds);
            row.putInt("Color", m.lastColorRgb);
            nationIndex.add(row);
        }
        out.put("Nations", nationIndex);

        ListTag townIndex = new ListTag();
        for (var m : reg.chronicle.allTownHistories()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Id", m.id);
            row.putString("Name", m.currentName);
            row.putLong("FoundedSec", m.foundedEpochSeconds);
            row.putBoolean("Legacy", m.preCalendarLegacy);
            row.putBoolean("Dissolved", m.dissolved);
            if (m.dissolved) row.putLong("DissolvedSec", m.dissolvedEpochSeconds);
            townIndex.add(row);
        }
        out.put("Towns", townIndex);

        if (q.nationFilter() != null) {
            var meta = reg.chronicle.nationMeta(q.nationFilter());
            if (meta != null) out.put("SelectedMeta", meta.save());
        } else if (q.townFilter() != null) {
            var meta = reg.chronicle.townMeta(q.townFilter());
            if (meta != null) out.put("SelectedMeta", meta.save());
        }
        return out;
    }

    public static void sendHistoricalMapSlice(ServerPlayer sp, long requestedEpochSeconds) {
        if (!canSend(sp)) return;
        WorldRegistry reg = WorldRegistry.get(sp.server);
        if (!TerritoryConfig.HIST_MAP_ENABLED.get()
                || (!TerritoryConfig.HIST_MAP_ALLOW_ALL_PLAYERS.get() && !isCalendarAdmin(sp))) {
            CompoundTag denied = new CompoundTag();
            denied.putBoolean("HasData", false);
            denied.putString("Reason", "disabled");
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), new HistoricalMapResponsePacket(denied));
            return;
        }
        reg.chronicle.captureInitialBaselineIfNeeded();
        long currentSec = reg.chronicle.calendar().currentEpochSeconds();
        long targetSec = requestedEpochSeconds == Long.MIN_VALUE ? currentSec : Math.min(requestedEpochSeconds, currentSec);
        ChronicleModels.MapStateSnapshot snap = reg.chronicle.reconstructMapAt(targetSec);

        CompoundTag out = new CompoundTag();
        out.putLong("RequestedSec", targetSec);
        out.putLong("BaselineSec", reg.chronicle.baselineEpochSeconds());
        out.putLong("CurrentSec", currentSec);
        List<Long> milestones = reg.chronicle.recordedMapMilestones();
        long[] msArr = new long[milestones.size()];
        for (int i = 0; i < milestones.size(); i++) msArr[i] = milestones.get(i);
        out.putLongArray("Milestones", msArr);

        if (snap == null) {
            out.putBoolean("HasData", false);
            out.putString("Reason", "before_baseline");
        } else {
            out.putBoolean("HasData", true);
            out.put("Snapshot", snap.save());
        }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), new HistoricalMapResponsePacket(out));
    }
}
