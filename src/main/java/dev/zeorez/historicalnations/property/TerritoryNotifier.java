package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.TerritoryConfig.NotificationDisplayMode;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.core.WorldRegistry.NotificationPrefs;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Independent Forge 1.20.1 implementation of classic Towny territory, town border,
 * plot, wilderness, and 3D Quarter notifications using vanilla Minecraft packets.
 *
 * Guarantees:
 * - Zero chunk force-loading; O(1) indexed WorldRegistry/PropertyBook/OPaC lookups.
 * - Zero custom client HUD cards; authentic vanilla Title/Subtitle/ActionBar/BossBar output.
 * - Strictly sanitizes all player-controlled names/descriptions against formatting injection.
 * - Never interferes with Flag War ServerBossEvents or OPaC protection.
 */
public final class TerritoryNotifier {
    private TerritoryNotifier() {}

    private static final String DEFAULT_WRAPPER = "&6 ~ %s";
    private static final String DEFAULT_SPLITTER = "&7 - ";
    private static final String DEFAULT_AREA_WILD = "&2%s";
    private static final String DEFAULT_AREA_TOWN = "&6%s";
    private static final String DEFAULT_OWNER = "&a%s";
    private static final String DEFAULT_NO_OWNER = "&a%s";
    private static final String DEFAULT_HOMEBLOCK = "&b[Home]";
    private static final String DEFAULT_FOR_SALE_BY = "&e[For Sale by %s: %s]";
    private static final String DEFAULT_NOT_FOR_SALE = "&e[Not For Sale]";
    private static final String DEFAULT_PLOT_TYPE = "&6[%s]";
    private static final String DEFAULT_GROUP = "&f[%s]";
    private static final String DEFAULT_OCCUPIED = "&c[%s]";
    private static final String DEFAULT_NATION_FMT = "Nation of %s";
    private static final String DEFAULT_CAPITAL_FMT = "Capital City of %n";

    private static final AtomicLong STATE_VERSION = new AtomicLong(1L);

    public record TerritorySnapshot(
            ResourceLocation dimension,
            int chunkX,
            int chunkZ,
            int blockX,
            int blockY,
            int blockZ,
            boolean hasQuartersInChunk,
            UUID townId,
            String townName,
            UUID nationId,
            String nationName,
            boolean isCapital,
            UUID plotId,
            String plotCustomName,
            UUID plotOwnerId,
            Parcel.Kind plotKind,
            String plotGroup,
            Long plotPrice,
            String plotCurrency,
            UUID quarterId,
            String quarterName,
            UUID quarterOwnerId,
            Parcel.Kind quarterKind,
            String quarterGroup,
            Long quarterPrice,
            String quarterCurrency,
            boolean homeblock,
            boolean occupied,
            boolean pvpArena,
            long revision
    ) {
        public boolean isWilderness() { return townId == null; }
        public boolean sameChunk(ResourceLocation dim, int cx, int cz) {
            return chunkX == cx && chunkZ == cz && dimension.equals(dim);
        }
        public boolean sameBlock(ResourceLocation dim, BlockPos pos) {
            return blockX == pos.getX() && blockY == pos.getY() && blockZ == pos.getZ() && dimension.equals(dim);
        }
    }

    private static final class ActiveBar {
        final Component message;
        int remainingSeconds;
        int tickCounter;
        ServerBossEvent bossBar;

        ActiveBar(Component message, int durationSeconds, ServerBossEvent bossBar) {
            this.message = message;
            this.remainingSeconds = durationSeconds;
            this.tickCounter = 0;
            this.bossBar = bossBar;
        }
    }

    /** Lightweight record of last dispatched notifications per player for diagnostics & testing. */
    public static final class DispatchRecord {
        public Component lastTitle;
        public Component lastSubtitle;
        public Component lastBar;
        public int titleCount;
        public int barCount;
    }

    private static final Map<UUID, TerritorySnapshot> LAST_SNAPSHOT = new HashMap<>();
    private static final Map<UUID, ActiveBar> ACTIVE_BARS = new HashMap<>();
    private static final Map<UUID, DispatchRecord> DISPATCH_LOG = new HashMap<>();

    /** Called when claims, plots, quarters, towns, or nations change so cached snapshots revalidate. */
    public static void invalidateCache() {
        STATE_VERSION.incrementAndGet();
    }

    public static DispatchRecord diagnostics(UUID playerId) {
        return DISPATCH_LOG.computeIfAbsent(playerId, k -> new DispatchRecord());
    }

    public static void clearDiagnostics(UUID playerId) {
        DISPATCH_LOG.remove(playerId);
    }

    /** Strips any Minecraft § or & formatting codes and ISO control characters from player-controlled text. */
    public static String sanitize(String input) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if ((c == '§' || c == '&') && i + 1 < input.length()) {
                char next = Character.toLowerCase(input.charAt(i + 1));
                if ((next >= '0' && next <= '9') || (next >= 'a' && next <= 'f')
                        || (next >= 'k' && next <= 'o') || next == 'r') {
                    i++; // skip formatting code
                    continue;
                }
            }
            if (!Character.isISOControl(c)) sb.append(c);
        }
        return sb.toString().strip();
    }

    // =========================================================================
    // EVENT HOOKS (Movement, Teleport, Dimension, Respawn, Login/Logout)
    // =========================================================================

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        if (player.hasDisconnected()) return;

        // Tick active action bar / bossbar refresh schedules once per second (every 20 ticks), never every tick
        ActiveBar active = ACTIVE_BARS.get(player.getUUID());
        if (active != null) {
            active.tickCounter++;
            if (active.tickCounter >= 20) {
                active.tickCounter = 0;
                active.remainingSeconds--;
                if (active.remainingSeconds <= 0) {
                    clearActiveBar(player);
                } else if (active.bossBar == null) {
                    sendActionBarPacket(player, active.message);
                }
            }
        }

        if (!TerritoryConfig.NOTIFY_ENABLED.get()) return;
        // Poll movement every 4 ticks (0.2s) — responsive for walking, vehicles & Create trains, 5x lighter at scale
        if ((player.tickCount & 3) != 0) return;

        checkTransition(player, false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTeleport(EntityTeleportEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!TerritoryConfig.NOTIFY_ENABLED.get() || player.server == null) return;
        // Evaluate on next server tick after teleport coordinates commit cleanly
        player.server.execute(() -> {
            if (!player.hasDisconnected()) checkTransition(player, false);
        });
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        clearActiveBar(player);
        if (TerritoryConfig.NOTIFY_ENABLED.get()) {
            checkTransition(player, false);
        } else {
            LAST_SNAPSHOT.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        clearActiveBar(player);
        if (TerritoryConfig.NOTIFY_ENABLED.get()) {
            checkTransition(player, false);
        } else {
            LAST_SNAPSHOT.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Seed initial position silently so logging in does not fire a bogus border crossing
        LAST_SNAPSHOT.put(player.getUUID(), capture(player));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        clearActiveBar(player);
        LAST_SNAPSHOT.remove(player.getUUID());
        DISPATCH_LOG.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        for (ActiveBar bar : ACTIVE_BARS.values()) {
            if (bar.bossBar != null) bar.bossBar.removeAllPlayers();
        }
        ACTIVE_BARS.clear();
        LAST_SNAPSHOT.clear();
        DISPATCH_LOG.clear();
    }

    /** Seeds the player's current position without emitting a notification (useful on initial spawn or tests). */
    public static TerritorySnapshot seedPlayer(ServerPlayer player) {
        TerritorySnapshot snap = capture(player);
        LAST_SNAPSHOT.put(player.getUUID(), snap);
        return snap;
    }

    /** Forces an immediate server-authoritative transition check at the player's current position. */
    public static void checkTransition(ServerPlayer player, boolean forceEvenIfSamePos) {
        if (player == null || player.server == null || player.server.overworld() == null || !player.server.isSameThread()) return;
        if (!TerritoryConfig.NOTIFY_ENABLED.get()) return;

        ResourceLocation dim = player.serverLevel().dimension().location();
        BlockPos pos = player.blockPosition();
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        long rev = STATE_VERSION.get();

        TerritorySnapshot prev = LAST_SNAPSHOT.get(player.getUUID());
        if (!forceEvenIfSamePos && prev != null && prev.revision == rev) {
            if (prev.sameBlock(dim, pos)) return;
            // O(1) fast path: if still inside the same chunk and that chunk has NO 3D quarters, nothing changed!
            if (prev.sameChunk(dim, cx, cz) && !prev.hasQuartersInChunk) return;
        }

        TerritorySnapshot next = capture(player);
        LAST_SNAPSHOT.put(player.getUUID(), next);
        if (prev == null) return; // First observation seeds state cleanly

        processTransition(player, prev, next);
    }

    // =========================================================================
    // SNAPSHOT CAPTURE (O(1) INDEXED LOOKUPS — ZERO CHUNK FORCE-LOADING)
    // =========================================================================

    public static TerritorySnapshot capture(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        MinecraftServer server = player.server;
        ResourceLocation dim = level.dimension().location();
        BlockPos pos = player.blockPosition();
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        long rev = STATE_VERSION.get();

        WorldRegistry data = WorldRegistry.get(server);
        Territory.Location loc = new Territory.Location(dim, cx, cz);

        // Uses verified HNC + OPaC link ONLY; personal OPaC claims return null (classified as Wilderness)!
        Territory link = new TownTerritories(server).verified(loc);
        if (link == null) {
            return new TerritorySnapshot(dim, cx, cz, pos.getX(), pos.getY(), pos.getZ(), false,
                    null, "", null, "", false,
                    null, "", null, null, "", null, "",
                    null, "", null, null, "", null, "",
                    false, false, false, rev);
        }

        Town town = data.getTownById(link.town()).orElse(null);
        if (town == null) {
            return new TerritorySnapshot(dim, cx, cz, pos.getX(), pos.getY(), pos.getZ(), false,
                    null, "", null, "", false,
                    null, "", null, null, "", null, "",
                    null, "", null, null, "", null, "",
                    false, false, false, rev);
        }

        Nation nation = data.getTownNation(town.id()).orElse(null);
        boolean isCapital = nation != null && town.id().equals(nation.capitalTown());

        PropertyBook.Plot plot = data.properties.plots.get(loc);
        boolean hasQuarters = plot != null && plot.unreadable == null && !plot.quarters.isEmpty();

        UUID plotId = null;
        String plotCustomName = "";
        UUID plotOwnerId = null;
        Parcel.Kind plotKind = Parcel.Kind.RESIDENTIAL;
        String plotGroup = "";
        Long plotPrice = null;
        String plotCurrency = "";

        UUID quarterId = null;
        String quarterName = "";
        UUID quarterOwnerId = null;
        Parcel.Kind quarterKind = null;
        String quarterGroup = "";
        Long quarterPrice = null;
        String quarterCurrency = "";

        if (plot != null && plot.unreadable == null) {
            Parcel land = plot.land;
            plotId = land.id;
            plotCustomName = isCustomPlotName(land.name, loc) ? sanitize(land.name) : "";
            plotOwnerId = land.owner;
            plotKind = land.kind;
            plotGroup = sanitize(land.group);
            plotPrice = land.price;
            plotCurrency = land.currency == null ? "" : land.currency;

            if (hasQuarters) {
                Parcel q = plot.quarter(pos);
                if (q != null) {
                    quarterId = q.id;
                    quarterName = sanitize(q.name);
                    quarterOwnerId = q.owner;
                    quarterKind = q.kind;
                    quarterGroup = sanitize(q.group);
                    quarterPrice = q.price;
                    quarterCurrency = q.currency == null ? "" : q.currency;
                }
            }
        }

        Territory.Location homeblockLoc = data.townHomeblock(town.id());
        boolean isHomeblock = loc.equals(homeblockLoc);
        boolean isOccupied = data.wars.occupationAt(loc) != null;
        boolean pvpArena = (quarterKind != null ? quarterKind : plotKind) == Parcel.Kind.ARENA;

        return new TerritorySnapshot(
                dim, cx, cz, pos.getX(), pos.getY(), pos.getZ(), hasQuarters,
                town.id(), sanitize(town.name()),
                nation == null ? null : nation.id(),
                nation == null ? "" : sanitize(nation.name()),
                isCapital,
                plotId, plotCustomName, plotOwnerId, plotKind, plotGroup, plotPrice, plotCurrency,
                quarterId, quarterName, quarterOwnerId, quarterKind, quarterGroup, quarterPrice, quarterCurrency,
                isHomeblock, isOccupied, pvpArena, rev
        );
    }

    private static boolean isCustomPlotName(String name, Territory.Location loc) {
        if (name == null || name.isBlank()) return false;
        return !name.equals("Plot " + loc.x() + ", " + loc.z());
    }

    // =========================================================================
    // TRANSITION EVALUATION & DISPATCH
    // =========================================================================

    private static void processTransition(ServerPlayer player, TerritorySnapshot from, TerritorySnapshot to) {
        WorldRegistry data = WorldRegistry.get(player.server);
        NotificationPrefs prefs = data.notificationPrefs(player.getUUID());
        boolean strict = TerritoryConfig.NOTIFY_STRICT_TOWNY_MODE.get();

        // 1. Border Title & Subtitle (ONLY on Town UUID change!)
        boolean townChanged = !Objects.equals(from.townId, to.townId);
        if (townChanged && to.townId == null) {
            dev.zeorez.historicalnations.party.FlagPackets.send(player,
                    new dev.zeorez.historicalnations.party.FlagPackets.Entry(null,null,0,0,0));
        }
        if (townChanged && prefs.borderTitles()) {
            boolean titlesEnabled = !strict && TerritoryConfig.NOTIFY_SHOW_BORDER_TITLES.get();
            boolean wildTitlesEnabled = !strict && TerritoryConfig.NOTIFY_SHOW_WILDERNESS_TITLES.get();
            if (to.townId != null && titlesEnabled) {
                dispatchTownTitle(player, data, to, strict);
                dev.zeorez.historicalnations.party.FlagPackets.send(player,
                        new dev.zeorez.historicalnations.party.FlagPackets.Entry(to.townId, to.nationId,
                                TerritoryConfig.NOTIFY_TITLE_FADE_IN_TICKS.get(),
                                TerritoryConfig.NOTIFY_TITLE_DURATION_TICKS.get(),
                                TerritoryConfig.NOTIFY_TITLE_FADE_OUT_TICKS.get()));
            } else if (to.townId == null && from.townId != null && wildTitlesEnabled) {
                dispatchWildernessTitle(player, from, strict);
            }
        }

        // 2. Classic Towny Action Bar / Chat / BossBar notification
        NotificationDisplayMode mode = TerritoryConfig.NOTIFY_DISPLAY_MODE.get();
        if (mode == NotificationDisplayMode.NONE) return;

        Component barMessage = buildChunkNotification(player.server, data, prefs, strict, from, to);
        if (barMessage == null) return;

        dispatchBar(player, mode, barMessage);
    }

    private static void dispatchTownTitle(ServerPlayer player, WorldRegistry data, TerritorySnapshot to, boolean strict) {
        String titleTpl = strict ? "" : TerritoryConfig.NOTIFY_TITLE_TOWN.get();
        String subTpl = strict ? "&b{townname}" : TerritoryConfig.NOTIFY_SUBTITLE_TOWN.get();

        Map<String, Component> ph = buildTownTitlePlaceholders(player.server, data, to, strict);
        Component titleComp = renderTemplate(titleTpl, ph);
        Component subComp = renderTemplate(subTpl, ph);

        sendTitlePackets(player, titleComp, subComp);
    }

    private static void dispatchWildernessTitle(ServerPlayer player, TerritorySnapshot from, boolean strict) {
        String titleTpl = strict ? "" : TerritoryConfig.NOTIFY_TITLE_WILDERNESS.get();
        String subTpl = strict ? "&2{wilderness}" : TerritoryConfig.NOTIFY_SUBTITLE_WILDERNESS.get();

        Map<String, Component> ph = new LinkedHashMap<>();
        ph.put("{wilderness}", Component.translatable("hn.notify.wilderness"));
        ph.put("{townname}", Component.literal(from.townName));

        Component titleComp = renderTemplate(titleTpl, ph);
        Component subComp = renderTemplate(subTpl, ph);

        sendTitlePackets(player, titleComp, subComp);
    }

    private static Map<String, Component> buildTownTitlePlaceholders(MinecraftServer server, WorldRegistry data,
                                                                     TerritorySnapshot to, boolean strict) {
        Map<String, Component> ph = new LinkedHashMap<>();
        ph.put("{townname}", Component.literal(to.townName));
        ph.put("{town_motd}", Component.literal(sanitize(data.description(to.townId))));

        var townMembers = data.members(to.townId);
        int townOnline = 0;
        for (UUID m : townMembers) {
            if (server.getPlayerList().getPlayer(m) != null) townOnline++;
        }
        ph.put("{town_residents}", Component.literal(String.valueOf(townMembers.size())));
        ph.put("{town_residents_online}", Component.literal(String.valueOf(townOnline)));

        if (to.nationId == null) {
            String indep = TerritoryConfig.NOTIFY_INDEPENDENT_TOWN_FORMAT.get();
            ph.put("{nationname}", indep.isBlank() ? Component.empty() : parseColorCodes(indep));
            ph.put("{nationcapital}", Component.empty());
            ph.put("{nation_motd}", Component.empty());
            ph.put("{nation_residents}", Component.empty());
            ph.put("{nation_residents_online}", Component.empty());
        } else {
            Component capitalComp = formatCapitalSlug(to.townName, to.nationName);
            Component nationComp;
            if (to.isCapital && !strict && TerritoryConfig.NOTIFY_USE_CAPITAL_SUBTITLE_FOR_CAPITALS.get()) {
                nationComp = capitalComp;
            } else {
                nationComp = formatNationSlug(to.nationName);
            }
            ph.put("{nationname}", nationComp);
            ph.put("{nationcapital}", to.isCapital ? capitalComp : Component.empty());

            ParliamentModels.Parliament parl = data.parliaments.getByNation(to.nationId);
            String natMotd = (parl != null && parl.cabinet.program != null) ? sanitize(parl.cabinet.program) : "";
            ph.put("{nation_motd}", Component.literal(natMotd));

            int natTotal = 0;
            int natOnline = 0;
            for (Town mt : data.getNationTowns(to.nationId)) {
                var mem = data.members(mt.id());
                natTotal += mem.size();
                for (UUID m : mem) if (server.getPlayerList().getPlayer(m) != null) natOnline++;
            }
            ph.put("{nation_residents}", Component.literal(String.valueOf(natTotal)));
            ph.put("{nation_residents_online}", Component.literal(String.valueOf(natOnline)));
        }
        ph.put("{wilderness}", Component.translatable("hn.notify.wilderness"));
        return ph;
    }

    private static Component formatNationSlug(String nationName) {
        String fmt = TerritoryConfig.NOTIFY_NATION_NAME_FORMAT.get();
        if (DEFAULT_NATION_FMT.equals(fmt)) {
            return Component.translatable("hn.notify.nation_of", nationName);
        }
        return applySinglePlaceholder(fmt, Component.literal(nationName));
    }

    private static Component formatCapitalSlug(String townName, String nationName) {
        String fmt = TerritoryConfig.NOTIFY_NATION_CAPITAL_FORMAT.get();
        if (DEFAULT_CAPITAL_FMT.equals(fmt)) {
            return Component.translatable("hn.notify.capital_of", nationName);
        }
        if (fmt.contains("%t") || fmt.contains("%n")) {
            Map<String, Component> map = new LinkedHashMap<>();
            map.put("%t", Component.literal(townName));
            map.put("%n", Component.literal(nationName));
            return renderTemplate(fmt, map);
        }
        return applyTwoPlaceholders(fmt, Component.literal(nationName), Component.literal(townName));
    }

    // =========================================================================
    // CLASSIC TOWNY CHUNK / PLOT / QUARTER ACTION BAR BUILDER
    // =========================================================================

    static Component buildChunkNotification(MinecraftServer server, WorldRegistry data, NotificationPrefs prefs,
                                            boolean strict, TerritorySnapshot from, TerritorySnapshot to) {
        String wrapper = TerritoryConfig.NOTIFY_FMT_WRAPPER.get();
        if (wrapper.isEmpty()) return null;

        boolean townChanged = !Objects.equals(from.townId, to.townId);
        boolean quartersEnabled = TerritoryConfig.NOTIFY_SHOW_QUARTER_NOTIFICATIONS.get()
                && TerritoryConfig.ENTRY.get() && !prefs.ignoreQuarters();
        boolean plotsEnabled = TerritoryConfig.NOTIFY_SHOW_PLOT_NOTIFICATIONS.get() && !prefs.ignorePlots();

        // Determine effective parcel (3D Quarter takes priority over underlying Plot when enabled!)
        UUID fromQ = quartersEnabled ? from.quarterId : null;
        UUID toQ = quartersEnabled ? to.quarterId : null;
        boolean quarterChanged = !Objects.equals(fromQ, toQ);

        boolean fromInQ = fromQ != null;
        boolean toInQ = toQ != null;

        UUID fromOwner = fromInQ ? from.quarterOwnerId : from.plotOwnerId;
        UUID toOwner = toInQ ? to.quarterOwnerId : to.plotOwnerId;
        String fromName = fromInQ ? from.quarterName : from.plotCustomName;
        String toName = toInQ ? to.quarterName : to.plotCustomName;
        Parcel.Kind fromKind = fromInQ ? from.quarterKind : from.plotKind;
        Parcel.Kind toKind = toInQ ? to.quarterKind : to.plotKind;
        String fromGroup = fromInQ ? from.quarterGroup : from.plotGroup;
        String toGroup = toInQ ? to.quarterGroup : to.plotGroup;
        Long fromPrice = fromInQ ? from.quarterPrice : from.plotPrice;
        Long toPrice = toInQ ? to.quarterPrice : to.plotPrice;
        String toCurrency = toInQ ? to.quarterCurrency : to.plotCurrency;
        UUID fromParcelId = fromInQ ? fromQ : from.plotId;
        UUID toParcelId = toInQ ? toQ : to.plotId;

        boolean fromForSale = fromPrice != null;
        boolean toForSale = toPrice != null;

        List<Component> segments = new ArrayList<>(4);

        // 1. Area Segment (only on Town <-> Wilderness or Town A <-> Town B transitions!)
        if (townChanged) {
            if (to.isWilderness()) {
                segments.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_AREA_WILDERNESS.get(),
                        Component.translatable("hn.notify.wilderness")));
            } else {
                segments.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_AREA_TOWN.get(),
                        Component.literal(to.townName)));
            }
        }

        // 2. Owner / Plot Name / Quarter Name Segment
        if (!to.isWilderness() && (toInQ ? quartersEnabled : (plotsEnabled || quarterChanged))) {
            boolean ownerChanged = !Objects.equals(fromOwner, toOwner);
            boolean nameChanged = !fromName.equalsIgnoreCase(toName);
            boolean leftGroup = !fromGroup.isEmpty() && toGroup.isEmpty();
            boolean shouldShowNameOrOwner = quarterChanged || ownerChanged || nameChanged || leftGroup;

            // Towny parity: entering an unnamed unowned plot from wilderness shouldn't tack on "Unowned"
            if (from.isWilderness() && toName.isEmpty() && toOwner == null) {
                shouldShowNameOrOwner = false;
            }
            if (shouldShowNameOrOwner) {
                if (!toName.isEmpty()) {
                    // Custom plot/quarter name takes precedence over owner name (classic Towny rule!)
                    segments.add(applySinglePlaceholder(
                            toOwner != null ? TerritoryConfig.NOTIFY_FMT_OWNER.get() : TerritoryConfig.NOTIFY_FMT_NO_OWNER.get(),
                            Component.literal(toName)));
                } else if (toOwner != null) {
                    String ownerName = sanitize(resolvePlayerName(server, toOwner));
                    segments.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_OWNER.get(),
                            Component.literal(ownerName)));
                } else {
                    segments.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_NO_OWNER.get(),
                            Component.translatable("hn.notify.unowned")));
                }
            }
        }

        // 3. PvP Status Segment (Arena transition)
        if (!to.isWilderness() && TerritoryConfig.NOTIFY_SHOW_PVP_STATUS.get() && to.pvpArena != from.pvpArena) {
            Component pvpComp = to.pvpArena
                    ? Component.translatable("hn.notify.pvp").withStyle(ChatFormatting.RED)
                    : Component.translatable("hn.notify.no_pvp").withStyle(ChatFormatting.GREEN);
            segments.add(pvpComp);
        }

        // 4. Plot Tags Segment: [Home] [For Sale by X: Y] [Not For Sale] [Type] [Group] [Occupied]
        if (!to.isWilderness() && (toInQ ? quartersEnabled : (plotsEnabled || quarterChanged))) {
            List<Component> tags = new ArrayList<>(5);

            // [Home]
            if (to.homeblock && (!from.homeblock || townChanged) && !toInQ) {
                String hbFmt = TerritoryConfig.NOTIFY_FMT_HOMEBLOCK.get();
                if (DEFAULT_HOMEBLOCK.equals(hbFmt)) {
                    tags.add(Component.literal("[").append(Component.translatable("hn.notify.homeblock")).append("]")
                            .withStyle(ChatFormatting.AQUA));
                } else {
                    tags.add(parseColorCodes(hbFmt));
                }
            }

            // [For Sale by Seller: Price] / [Not For Sale]
            if (toForSale && (!fromForSale || !Objects.equals(fromParcelId, toParcelId))) {
                String seller = toOwner != null ? sanitize(resolvePlayerName(server, toOwner)) : to.townName;
                String formattedPrice = EconomyCommands.format(toPrice, toCurrency.isEmpty() ? data.officialTownCurrency(to.townId) : toCurrency);
                String saleFmt = TerritoryConfig.NOTIFY_FMT_FOR_SALE_BY.get();
                if (DEFAULT_FOR_SALE_BY.equals(saleFmt)) {
                    tags.add(Component.literal("[").append(Component.translatable("hn.notify.for_sale_by", seller, formattedPrice)).append("]")
                            .withStyle(ChatFormatting.YELLOW));
                } else {
                    tags.add(applyTwoPlaceholders(saleFmt, Component.literal(seller), Component.literal(formattedPrice)));
                }
            } else if (!toForSale && fromForSale) {
                String nfsFmt = TerritoryConfig.NOTIFY_FMT_NOT_FOR_SALE.get();
                if (DEFAULT_NOT_FOR_SALE.equals(nfsFmt)) {
                    tags.add(Component.literal("[").append(Component.translatable("hn.notify.not_for_sale")).append("]")
                            .withStyle(ChatFormatting.YELLOW));
                } else {
                    tags.add(parseColorCodes(nfsFmt));
                }
            }

            // [Plot Type]
            boolean showResidential = !strict && TerritoryConfig.NOTIFY_SHOW_RESIDENTIAL_TYPE.get();
            if (toKind != null && (toKind != Parcel.Kind.RESIDENTIAL || showResidential)) {
                boolean kindChanged = toKind != fromKind || townChanged || quarterChanged;
                if (kindChanged) {
                    Component typeLabel = Component.translatable("hn.notify.type." + toKind.name().toLowerCase(Locale.ROOT));
                    tags.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_PLOT_TYPE.get(), typeLabel));
                }
            }

            // [Plot Group]
            if (!toGroup.isEmpty() && (!toGroup.equals(fromGroup) || townChanged)) {
                tags.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_GROUP.get(), Component.literal(toGroup)));
            }

            // [Occupied] (optional HNC extension — suppressed in strictTownyMode)
            if (!strict && TerritoryConfig.NOTIFY_SHOW_OCCUPATION_STATUS.get()
                    && to.occupied && (!from.occupied || townChanged)) {
                tags.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_OCCUPIED.get(),
                        Component.translatable("hn.notify.occupied")));
            }

            if (!tags.isEmpty()) {
                Component plotSplitter = parseColorCodes(TerritoryConfig.NOTIFY_FMT_PLOT_SPLITTER.get());
                MutableComponent joinedTags = Component.empty();
                for (int i = 0; i < tags.size(); i++) {
                    if (i > 0) joinedTags.append(plotSplitter.copy());
                    joinedTags.append(tags.get(i));
                }
                segments.add(applySinglePlaceholder(TerritoryConfig.NOTIFY_FMT_PLOT_WRAPPER.get(), joinedTags));
            }
        }

        if (segments.isEmpty()) return null;

        Component splitter = parseColorCodes(TerritoryConfig.NOTIFY_FMT_SPLITTER.get());
        MutableComponent body = Component.empty();
        for (int i = 0; i < segments.size(); i++) {
            if (i > 0) body.append(splitter.copy());
            body.append(segments.get(i));
        }
        return applySinglePlaceholder(wrapper, body);
    }

    // =========================================================================
    // PACKET DISPATCH & DURATION SCHEDULER
    // =========================================================================

    private static void sendTitlePackets(ServerPlayer player, Component title, Component subtitle) {
        DispatchRecord rec = diagnostics(player.getUUID());
        rec.lastTitle = title;
        rec.lastSubtitle = subtitle;
        rec.titleCount++;

        if (player.connection == null) return;
        int fadeIn = TerritoryConfig.NOTIFY_TITLE_FADE_IN_TICKS.get();
        int stay = TerritoryConfig.NOTIFY_TITLE_DURATION_TICKS.get();
        int fadeOut = TerritoryConfig.NOTIFY_TITLE_FADE_OUT_TICKS.get();
        player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
        player.connection.send(new ClientboundSetTitleTextPacket(title));
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
    }

    private static void dispatchBar(ServerPlayer player, NotificationDisplayMode mode, Component message) {
        DispatchRecord rec = diagnostics(player.getUUID());
        rec.lastBar = message;
        rec.barCount++;

        clearActiveBar(player);

        int durationSec = TerritoryConfig.NOTIFY_ACTION_BAR_DURATION_SECONDS.get();
        switch (mode) {
            case ACTION_BAR -> {
                sendActionBarPacket(player, message);
                if (durationSec > 3) {
                    ACTIVE_BARS.put(player.getUUID(), new ActiveBar(message, durationSec, null));
                }
            }
            case CHAT -> player.sendSystemMessage(message);
            case BOSSBAR -> {
                ServerBossEvent bar = new ServerBossEvent(message, parseBossBarColor(), parseBossBarOverlay());
                bar.setProgress((float) Math.max(0.0D, Math.min(1.0D, TerritoryConfig.NOTIFY_BOSSBAR_PROGRESS.get())));
                bar.addPlayer(player);
                ACTIVE_BARS.put(player.getUUID(), new ActiveBar(message, durationSec, bar));
            }
            case NONE -> {}
        }
    }

    private static void sendActionBarPacket(ServerPlayer player, Component msg) {
        if (player.connection != null) {
            player.connection.send(new ClientboundSetActionBarTextPacket(msg));
        }
    }

    public static void clearActiveBar(ServerPlayer player) {
        ActiveBar old = ACTIVE_BARS.remove(player.getUUID());
        if (old != null && old.bossBar != null) {
            old.bossBar.removePlayer(player);
        }
    }

    private static BossEvent.BossBarColor parseBossBarColor() {
        String raw = TerritoryConfig.NOTIFY_BOSSBAR_COLOR.get().toLowerCase(Locale.ROOT).strip();
        return switch (raw) {
            case "blue" -> BossEvent.BossBarColor.BLUE;
            case "green" -> BossEvent.BossBarColor.GREEN;
            case "pink" -> BossEvent.BossBarColor.PINK;
            case "purple" -> BossEvent.BossBarColor.PURPLE;
            case "red" -> BossEvent.BossBarColor.RED;
            case "yellow" -> BossEvent.BossBarColor.YELLOW;
            default -> BossEvent.BossBarColor.WHITE;
        };
    }

    private static BossEvent.BossBarOverlay parseBossBarOverlay() {
        String raw = TerritoryConfig.NOTIFY_BOSSBAR_OVERLAY.get().toLowerCase(Locale.ROOT).strip();
        return switch (raw) {
            case "notched_6" -> BossEvent.BossBarOverlay.NOTCHED_6;
            case "notched_10" -> BossEvent.BossBarOverlay.NOTCHED_10;
            case "notched_12" -> BossEvent.BossBarOverlay.NOTCHED_12;
            case "notched_20" -> BossEvent.BossBarOverlay.NOTCHED_20;
            default -> BossEvent.BossBarOverlay.PROGRESS;
        };
    }

    // =========================================================================
    // CLASSIC '&' COLOR CODE PARSER & COMPONENT TEMPLATE RENDERER
    // =========================================================================

    static Component applySinglePlaceholder(String format, Component value) {
        if (format == null || format.isEmpty()) return value;
        int idx = format.indexOf("%s");
        if (idx < 0) return parseColorCodes(format);
        return renderTemplate(format, Map.of("%s", value));
    }

    static Component applyTwoPlaceholders(String format, Component first, Component second) {
        if (format == null || format.isEmpty()) return Component.empty();
        int idx1 = format.indexOf("%s");
        if (idx1 < 0) return parseColorCodes(format);
        int idx2 = format.indexOf("%s", idx1 + 2);
        if (idx2 < 0) return applySinglePlaceholder(format, first);
        String patched = format.substring(0, idx1) + "{_1}" + format.substring(idx1 + 2, idx2) + "{_2}" + format.substring(idx2 + 2);
        Map<String, Component> map = new LinkedHashMap<>();
        map.put("{_1}", first);
        map.put("{_2}", second);
        return renderTemplate(patched, map);
    }

    static MutableComponent renderTemplate(String template, Map<String, Component> placeholders) {
        if (template == null || template.isEmpty()) return Component.empty();
        MutableComponent root = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder literal = new StringBuilder();

        int i = 0;
        int len = template.length();
        while (i < len) {
            char c = template.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < len) {
                ChatFormatting fmt = ChatFormatting.getByCode(template.charAt(i + 1));
                if (fmt != null) {
                    if (literal.length() > 0) {
                        root.append(Component.literal(literal.toString()).withStyle(style));
                        literal.setLength(0);
                    }
                    style = fmt == ChatFormatting.RESET ? Style.EMPTY : style.applyLegacyFormat(fmt);
                    i += 2;
                    continue;
                }
            }
            // Match longest/first placeholder key at position i
            String matchedKey = null;
            for (String key : placeholders.keySet()) {
                if (template.startsWith(key, i)) {
                    matchedKey = key;
                    break;
                }
            }
            if (matchedKey != null) {
                if (literal.length() > 0) {
                    root.append(Component.literal(literal.toString()).withStyle(style));
                    literal.setLength(0);
                }
                Component val = placeholders.get(matchedKey);
                if (val != null && !val.getString().isEmpty()) {
                    root.append(Component.empty().withStyle(style).append(val.copy()));
                }
                i += matchedKey.length();
                continue;
            }
            literal.append(c);
            i++;
        }
        if (literal.length() > 0) {
            root.append(Component.literal(literal.toString()).withStyle(style));
        }
        return root;
    }

    public static MutableComponent parseColorCodes(String text) {
        return renderTemplate(text, Map.of());
    }

    private static String resolvePlayerName(MinecraftServer server, UUID uuid) {
        if (uuid == null) return "";
        ServerPlayer online = server.getPlayerList().getPlayer(uuid);
        if (online != null) return online.getGameProfile().getName();
        if (server.getProfileCache() != null) {
            var prof = server.getProfileCache().get(uuid);
            if (prof.isPresent() && prof.get().getName() != null) return prof.get().getName();
        }
        return uuid.toString().substring(0, 8);
    }
}
