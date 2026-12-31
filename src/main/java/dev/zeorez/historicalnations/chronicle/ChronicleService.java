package dev.zeorez.historicalnations.chronicle;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

/**
 * Server lifecycle, event recording, territorial history tracking, export, and sync service
 * for the v13.1.0 Historical Calendar & World Chronicle system.
 */
public final class ChronicleService {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int HEARTBEAT_SYNC_TICKS = 1200; // 60 seconds
    private static final int CHECKPOINT_CHECK_TICKS = 600; // 30 seconds
    private static int tickCounter = 0;
    private static long lastSavedMinute = Long.MIN_VALUE;

    private ChronicleService() {}

    public static void onServerStarted(MinecraftServer server) {
        if (server == null) return;
        WorldRegistry reg = WorldRegistry.get(server);
        boolean firstInit = reg.chronicle.calendar().onServerStarted();
        reg.chronicle.captureInitialBaselineIfNeeded();
        if (firstInit) {
            reg.politicalDataChanged();
        }
        tickCounter = 0;
        lastSavedMinute = reg.chronicle.calendar().currentEpochSeconds() / 60L;
        LOG.info("Historical Calendar active: {} (speed={}, paused={})",
                HistoricalCalendar.formatHoi4Date(reg.chronicle.calendar().currentDateTime()),
                reg.chronicle.calendar().speed(),
                reg.chronicle.calendar().isPaused());
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        MinecraftServer server = event.getServer();
        if (server == null) return;
        try {
            WorldRegistry reg = WorldRegistry.get(server);
            reg.chronicle.calendar().prepareForSave();
            reg.politicalDataChanged();
        } catch (Exception ignored) {}
        tickCounter = 0;
        lastSavedMinute = Long.MIN_VALUE;
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncToPlayer(player);
        }
    }

    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (server == null) return;
        WorldRegistry reg = WorldRegistry.get(server);
        HistoricalCalendar cal = reg.chronicle.calendar();
        if (!cal.isInitialized()) {
            cal.onServerStarted();
            reg.chronicle.captureInitialBaselineIfNeeded();
        }
        boolean minuteChanged = cal.tick();
        if (minuteChanged) {
            long curMin = cal.currentEpochSeconds() / 60L;
            if (curMin != lastSavedMinute) {
                lastSavedMinute = curMin;
                reg.politicalDataChanged();
            }
        }
        tickCounter++;
        if (tickCounter % CHECKPOINT_CHECK_TICKS == 0) {
            reg.chronicle.maybeCreateCheckpoint(cal.currentEpochSeconds());
        }
        if (tickCounter % HEARTBEAT_SYNC_TICKS == 0) {
            syncToAll(server);
        }
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null || player.server == null) return;
        WorldRegistry reg = WorldRegistry.get(player.server);
        ChronicleNetwork.sendCalendarSync(player, reg);
    }

    public static void syncToAll(MinecraftServer server) {
        if (server == null) return;
        WorldRegistry reg = WorldRegistry.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ChronicleNetwork.sendCalendarSync(player, reg);
        }
    }

    private static boolean categoryEnabled(ChronicleModels.EventCategory cat) {
        try {
            if (!TerritoryConfig.CHRONICLE_ENABLED.get()) return false;
            return switch (cat) {
                case POLITICAL -> TerritoryConfig.CHRONICLE_RECORD_POLITICAL.get();
                case WAR -> TerritoryConfig.CHRONICLE_RECORD_WAR.get();
                case DIPLOMACY -> TerritoryConfig.CHRONICLE_RECORD_DIPLOMACY.get();
                case ELECTION -> TerritoryConfig.CHRONICLE_RECORD_ELECTION.get();
                case LEGISLATION -> TerritoryConfig.CHRONICLE_RECORD_LEGISLATION.get();
                case INDUSTRY -> TerritoryConfig.CHRONICLE_RECORD_INDUSTRY.get();
                case ADMIN -> true;
            };
        } catch (IllegalStateException ignored) {
            return true;
        }
    }

    public static String resolvePlayerName(MinecraftServer server, UUID playerId) {
        if (playerId == null) return "";
        if (server != null) {
            ServerPlayer online = server.getPlayerList().getPlayer(playerId);
            if (online != null) return online.getGameProfile().getName();
            var cache = server.getProfileCache();
            if (cache != null) {
                var opt = cache.get(playerId);
                if (opt.isPresent()) return opt.get().getName();
            }
        }
        return playerId.toString().substring(0, 8);
    }

    private static MinecraftServer currentServer() {
        return ServerLifecycleHooks.getCurrentServer();
    }

    public static boolean recordEvent(
            WorldRegistry reg,
            ChronicleModels.EventCategory category,
            ChronicleModels.EventImportance importance,
            ChronicleModels.EventVisibility visibility,
            String title,
            String description,
            UUID primaryNationId,
            String primaryNationName,
            List<UUID> secondaryNationIds,
            List<String> secondaryNationNames,
            List<UUID> townIds,
            List<String> townNames,
            List<UUID> actorIds,
            String actorNames,
            String locationLabel,
            String sourceSystem,
            String sourceOperationId,
            Map<String, String> metadata,
            boolean broadcastMajorNews
    ) {
        if (reg == null || !categoryEnabled(category)) return false;
        HistoricalCalendar cal = reg.chronicle.calendar();
        if (!cal.isInitialized()) {
            cal.onServerStarted();
            reg.chronicle.captureInitialBaselineIfNeeded();
        }
        long histSec = cal.currentEpochSeconds();
        ChronicleModels.HistoricalEvent ev = new ChronicleModels.HistoricalEvent(
                UUID.randomUUID(),
                category,
                importance,
                visibility,
                histSec,
                System.currentTimeMillis(),
                title,
                description,
                primaryNationId,
                primaryNationName,
                secondaryNationIds,
                secondaryNationNames,
                townIds,
                townNames,
                actorIds,
                actorNames,
                locationLabel,
                sourceSystem,
                sourceOperationId,
                metadata
        );
        boolean added = reg.chronicle.appendEvent(ev);
        if (added && broadcastMajorNews && importance == ChronicleModels.EventImportance.MAJOR
                && visibility == ChronicleModels.EventVisibility.PUBLIC) {
            MinecraftServer server = currentServer();
            if (server != null) {
                boolean popupEnabled;
                boolean toastOnly;
                try {
                    popupEnabled = TerritoryConfig.CHRONICLE_ENABLE_MAJOR_EVENT_POPUP.get();
                    toastOnly = TerritoryConfig.CHRONICLE_DEFAULT_TOAST_ONLY.get();
                } catch (IllegalStateException ignored) {
                    popupEnabled = true;
                    toastOnly = true;
                }
                if (popupEnabled) {
                    ChronicleNetwork.broadcastMajorEvent(server, ev, toastOnly);
                }
            }
        }
        return added;
    }

    // ==================== AUTOMATIC SYSTEM HOOKS ====================

    public static void onTownFounded(WorldRegistry reg, Town town, UUID founderId, Territory.Location homeChunk) {
        if (reg == null || town == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String founderName = resolvePlayerName(currentServer(), founderId);
        var meta = reg.chronicle.ensureTownMeta(town, false);
        meta.currentName = town.name();
        meta.foundedEpochSeconds = nowSec;
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Founded by Mayor " + founderName));

        String dim = homeChunk != null ? homeChunk.dimension().toString() : "minecraft:overworld";
        int cx = homeChunk != null ? homeChunk.x() : 0;
        int cz = homeChunk != null ? homeChunk.z() : 0;
        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.TOWN_FOUND, dim, cx, cz,
                town.id(), town.name(), null, "", 0, null);
        if (homeChunk != null) {
            reg.chronicle.recordTerritorialChange(
                    ChronicleModels.ChangeKind.CLAIM_ADD, dim, cx, cz,
                    town.id(), town.name(), null, "", 0, null);
        }

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Town Founded: " + town.name(),
                founderName + " founded the town of " + town.name() + ".",
                null, "",
                List.of(), List.of(),
                List.of(town.id()), List.of(town.name()),
                founderId == null ? List.of() : List.of(founderId), founderName,
                homeChunk != null ? ("Chunk " + cx + ", " + cz) : "",
                "towns",
                "town_found:" + town.id(),
                Map.of("action", "town_found"),
                false);
    }

    public static void onTownDisbanded(WorldRegistry reg, Town town, UUID actorId, UUID formerNationId, String formerNationName) {
        if (reg == null || town == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureTownMeta(town, false);
        meta.dissolved = true;
        meta.dissolvedEpochSeconds = nowSec;

        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.TOWN_DISBAND, "minecraft:overworld", 0, 0,
                town.id(), town.name(), formerNationId, formerNationName == null ? "" : formerNationName, 0, null);

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Town Dissolved: " + town.name(),
                "The town of " + town.name() + " was dissolved by " + actorName + ".",
                formerNationId, formerNationName == null ? "" : formerNationName,
                List.of(), List.of(),
                List.of(town.id()), List.of(town.name()),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "towns",
                "town_disband:" + town.id() + ":" + nowSec,
                Map.of("action", "town_disband"),
                false);
    }

    public static void onMayorChanged(WorldRegistry reg, Town town, UUID oldMayor, UUID newMayor) {
        if (reg == null || town == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String oldName = resolvePlayerName(currentServer(), oldMayor);
        String newName = resolvePlayerName(currentServer(), newMayor);
        var meta = reg.chronicle.ensureTownMeta(town, false);
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Mayor transferred: " + oldName + " -> " + newName));
        UUID nid = reg.getTownNation(town.id()).map(Nation::id).orElse(null);
        String nName = reg.getTownNation(town.id()).map(Nation::name).orElse("");

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MINOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "New Mayor of " + town.name(),
                newName + " succeeded " + oldName + " as Mayor of " + town.name() + ".",
                nid, nName,
                List.of(), List.of(),
                List.of(town.id()), List.of(town.name()),
                List.of(newMayor), newName,
                "", "towns",
                "mayor:" + town.id() + ":" + newMayor + ":" + nowSec,
                Map.of("action", "mayor_transfer"),
                false);
    }

    public static void onNationFounded(WorldRegistry reg, Nation nation, Town capital, UUID founderId) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String founderName = resolvePlayerName(currentServer(), founderId);
        int color = reg.nationColor(nation.id());
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.currentName = nation.name();
        meta.foundedEpochSeconds = nowSec;
        meta.lastColorRgb = color;
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(
                nowSec, "Founded by " + founderName + " (Capital: " + (capital != null ? capital.name() : "Unknown") + ")"));

        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.NATION_FOUND, "minecraft:overworld", 0, 0,
                capital != null ? capital.id() : null, capital != null ? capital.name() : "",
                nation.id(), nation.name(), color, null);

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "Nation Founded: " + nation.name(),
                founderName + " proclaimed the nation of " + nation.name()
                        + (capital != null ? " with its capital at " + capital.name() : "") + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                capital != null ? List.of(capital.id()) : List.of(),
                capital != null ? List.of(capital.name()) : List.of(),
                founderId == null ? List.of() : List.of(founderId), founderName,
                capital != null ? capital.name() : "",
                "nations",
                "nation_found:" + nation.id(),
                Map.of("action", "nation_found"),
                true);
    }

    public static void onNationDisbanded(WorldRegistry reg, Nation nation, UUID actorId) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.dissolved = true;
        meta.dissolvedEpochSeconds = nowSec;

        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.NATION_DISBAND, "minecraft:overworld", 0, 0,
                null, "", nation.id(), nation.name(), meta.lastColorRgb, null);

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "Nation Dissolved: " + nation.name(),
                "The nation of " + nation.name() + " was dissolved by " + actorName + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "nations",
                "nation_disband:" + nation.id() + ":" + nowSec,
                Map.of("action", "nation_disband"),
                true);
    }

    public static void onNationRenamed(WorldRegistry reg, Nation nation, String oldName, String newName, UUID actorId) {
        if (reg == null || nation == null || Objects.equals(oldName, newName)) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.currentName = newName;
        meta.nameHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, oldName + " -> " + newName));

        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.NATION_RENAME, "minecraft:overworld", 0, 0,
                null, "", nation.id(), newName, reg.nationColor(nation.id()), null);

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                oldName + " Renamed to " + newName,
                actorName + " officially renamed " + oldName + " to " + newName + ".",
                nation.id(), newName,
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "nations",
                "nation_rename:" + nation.id() + ":" + nowSec + ":" + newName,
                Map.of("oldName", oldName, "newName", newName),
                false);
    }

    public static void onNationColorChanged(WorldRegistry reg, Nation nation, int rgb) {
        if (reg == null || nation == null) return;
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.lastColorRgb = rgb & 0xFFFFFF;
        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.NATION_COLOR, "minecraft:overworld", 0, 0,
                null, "", nation.id(), nation.name(), rgb & 0xFFFFFF, null);
    }

    public static void onCapitalChanged(WorldRegistry reg, Nation nation, Town oldCap, Town newCap, UUID actorId) {
        if (reg == null || nation == null || newCap == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(
                nowSec, "Capital relocated: " + (oldCap != null ? oldCap.name() : "?") + " -> " + newCap.name()));

        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.NATION_CAPITAL, "minecraft:overworld", 0, 0,
                newCap.id(), newCap.name(), nation.id(), nation.name(), reg.nationColor(nation.id()), null);

        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Capital Relocated: " + nation.name(),
                nation.name() + " moved its capital to " + newCap.name() + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(newCap.id()), List.of(newCap.name()),
                actorId == null ? List.of() : List.of(actorId), actorName,
                newCap.name(), "nations",
                "nation_cap:" + nation.id() + ":" + newCap.id() + ":" + nowSec,
                Map.of("action", "capital_change"),
                false);
    }

    public static void onTownJoinedNation(WorldRegistry reg, Town town, Nation nation) {
        if (reg == null || town == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.TOWN_JOIN_NATION, "minecraft:overworld", 0, 0,
                town.id(), town.name(), nation.id(), nation.name(), reg.nationColor(nation.id()), null);

        recordEvent(reg,
                ChronicleModels.EventCategory.DIPLOMACY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                town.name() + " Joined " + nation.name(),
                "The town of " + town.name() + " formally joined " + nation.name() + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(town.id()), List.of(town.name()),
                List.of(), "",
                town.name(), "nations",
                "town_join:" + town.id() + ":" + nation.id() + ":" + nowSec,
                Map.of("action", "town_join_nation"),
                false);
    }

    public static void onTownLeftNation(WorldRegistry reg, Town town, Nation nation) {
        if (reg == null || town == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.TOWN_LEAVE_NATION, "minecraft:overworld", 0, 0,
                town.id(), town.name(), nation.id(), nation.name(), 0, null);

        recordEvent(reg,
                ChronicleModels.EventCategory.DIPLOMACY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                town.name() + " Departed " + nation.name(),
                "The town of " + town.name() + " left " + nation.name() + " and became independent.",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(town.id()), List.of(town.name()),
                List.of(), "",
                town.name(), "nations",
                "town_leave:" + town.id() + ":" + nation.id() + ":" + nowSec,
                Map.of("action", "town_leave_nation"),
                false);
    }

    public static void onTerritoryLinked(WorldRegistry reg, Territory.Location loc, Territory terr, boolean annexation) {
        if (reg == null || loc == null || terr == null) return;
        Town town = reg.getTownById(terr.town()).orElse(null);
        Nation nation = reg.getTownNation(terr.town()).orElse(null);
        reg.chronicle.recordTerritorialChange(
                annexation ? ChronicleModels.ChangeKind.CLAIM_ANNEX : ChronicleModels.ChangeKind.CLAIM_ADD,
                loc.dimension().toString(), loc.x(), loc.z(),
                terr.town(), town != null ? town.name() : "",
                nation != null ? nation.id() : null, nation != null ? nation.name() : "",
                nation != null ? reg.nationColor(nation.id()) : 0,
                null);
    }

    public static void onTerritoryUnlinked(WorldRegistry reg, Territory.Location loc, Territory oldTerr) {
        if (reg == null || loc == null || oldTerr == null) return;
        reg.chronicle.recordTerritorialChange(
                ChronicleModels.ChangeKind.CLAIM_REMOVE,
                loc.dimension().toString(), loc.x(), loc.z(),
                oldTerr.town(), "", null, "", 0, null);
    }

    public static void onOccupationChanged(WorldRegistry reg, Territory.Location loc, UUID occupierNationId, boolean started) {
        if (reg == null || loc == null) return;
        reg.chronicle.recordTerritorialChange(
                started ? ChronicleModels.ChangeKind.OCCUPATION_START : ChronicleModels.ChangeKind.OCCUPATION_END,
                loc.dimension().toString(), loc.x(), loc.z(),
                null, "", null, "", 0, started ? occupierNationId : null);
    }

    public static void onAllianceChanged(WorldRegistry reg, Nation a, Nation b, boolean formed, UUID actorId) {
        if (reg == null || a == null || b == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        recordEvent(reg,
                ChronicleModels.EventCategory.DIPLOMACY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                formed ? ("Alliance Formed: " + a.name() + " & " + b.name()) : ("Alliance Dissolved: " + a.name() + " & " + b.name()),
                formed
                        ? (a.name() + " and " + b.name() + " signed a formal diplomatic alliance.")
                        : (a.name() + " dissolved its diplomatic alliance with " + b.name() + "."),
                a.id(), a.name(),
                List.of(b.id()), List.of(b.name()),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "diplomacy",
                (formed ? "ally:" : "unally:") + a.id() + ":" + b.id() + ":" + nowSec,
                Map.of("action", formed ? "alliance_formed" : "alliance_dissolved"),
                false);
    }

    public static void onWarDeclared(WorldRegistry reg, UUID warId, Nation attacker, UUID defenderId, String defenderName, String reason, UUID actorId) {
        if (reg == null || attacker == null) return;
        String actorName = resolvePlayerName(currentServer(), actorId);
        String desc = attacker.name() + " declared war on " + defenderName
                + (reason != null && !reason.isBlank() ? (" (" + reason + ")") : "") + ".";
        recordEvent(reg,
                ChronicleModels.EventCategory.WAR,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "War Declared: " + attacker.name() + " vs. " + defenderName,
                desc,
                attacker.id(), attacker.name(),
                defenderId != null ? List.of(defenderId) : List.of(),
                defenderName != null ? List.of(defenderName) : List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "war",
                "war_declare:" + warId,
                Map.of("warId", String.valueOf(warId)),
                true);
    }

    public static void onPeaceTreatySigned(WorldRegistry reg, UUID warId, String sideAName, UUID sideAId, String sideBName, UUID sideBId, int annexedChunks, String summary) {
        if (reg == null) return;
        recordEvent(reg,
                ChronicleModels.EventCategory.WAR,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "Peace Treaty Signed: " + sideAName + " & " + sideBName,
                summary != null && !summary.isBlank()
                        ? summary
                        : (sideAName + " and " + sideBName + " signed a peace treaty (" + annexedChunks + " chunks transferred)."),
                sideAId, sideAName == null ? "" : sideAName,
                sideBId != null ? List.of(sideBId) : List.of(),
                sideBName != null ? List.of(sideBName) : List.of(),
                List.of(), List.of(),
                List.of(), "",
                "", "war",
                "peace_treaty:" + warId,
                Map.of("annexedChunks", String.valueOf(annexedChunks)),
                true);
    }

    public static void onEmbargoChanged(WorldRegistry reg, Nation issuer, Nation target, boolean imposed, UUID actorId) {
        if (reg == null || issuer == null || target == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        recordEvent(reg,
                ChronicleModels.EventCategory.DIPLOMACY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                imposed ? ("Trade Embargo: " + issuer.name() + " on " + target.name()) : ("Embargo Lifted: " + issuer.name() + " & " + target.name()),
                imposed
                        ? (issuer.name() + " imposed a national trade embargo against " + target.name() + ".")
                        : (issuer.name() + " lifted its trade embargo against " + target.name() + "."),
                issuer.id(), issuer.name(),
                List.of(target.id()), List.of(target.name()),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "trade",
                (imposed ? "embargo:" : "unembargo:") + issuer.id() + ":" + target.id() + ":" + nowSec,
                Map.of("action", imposed ? "embargo" : "unembargo"),
                false);
    }

    public static void onCurrencyCreated(WorldRegistry reg, Nation nation, String code, String name, UUID actorId) {
        if (reg == null || nation == null) return;
        String actorName = resolvePlayerName(currentServer(), actorId);
        recordEvent(reg,
                ChronicleModels.EventCategory.INDUSTRY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "National Currency Issued: " + code,
                nation.name() + " established its national currency " + name + " (" + code + ").",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "economy",
                "currency:" + nation.id() + ":" + code,
                Map.of("currency", code),
                false);
    }

    public static void onPartyFounded(WorldRegistry reg, Nation nation, String partyName, String ideology, UUID founderId) {
        onPartyFounded(reg, nation, "", partyName, "", ideology, "#D6B870", "", founderId);
    }

    public static void onPartyFounded(
            WorldRegistry reg,
            Nation nation,
            String partyId,
            String partyName,
            String partyAbbr,
            String ideology,
            String partyColor,
            String partyLogoHash,
            UUID founderId
    ) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String founderName = resolvePlayerName(currentServer(), founderId);
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("ideology", ideology == null ? "" : ideology);
        if (partyId != null && !partyId.isEmpty()) meta.put("partyId", partyId);
        if (partyName != null && !partyName.isEmpty()) meta.put("partyName", partyName);
        if (partyAbbr != null && !partyAbbr.isEmpty()) meta.put("partyAbbr", partyAbbr);
        if (partyColor != null && !partyColor.isEmpty()) meta.put("partyColor", partyColor);
        if (partyLogoHash != null && !partyLogoHash.isEmpty()) meta.put("partyLogoHash", partyLogoHash);
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Political Party Founded: " + partyName,
                founderName + " founded " + partyName + " (" + ideology + ") in " + nation.name() + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                founderId == null ? List.of() : List.of(founderId), founderName,
                "", "politics",
                "party:" + nation.id() + ":" + partyName + ":" + nowSec,
                meta,
                false);
    }

    public static void onElectionConcluded(WorldRegistry reg, Nation nation, Town town, String officeLabel, String winnerSummary, String opId) {
        onElectionConcluded(reg, nation, town, officeLabel, winnerSummary, opId, Map.of());
    }

    public static void onElectionConcluded(
            WorldRegistry reg,
            Nation nation,
            Town town,
            String officeLabel,
            String winnerSummary,
            String opId,
            Map<String, String> partySnapshotMeta
    ) {
        if (reg == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        if (nation != null) {
            var meta = reg.chronicle.ensureNationMeta(nation, false);
            meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, officeLabel + ": " + winnerSummary));
        }
        if (town != null) {
            var meta = reg.chronicle.ensureTownMeta(town, false);
            meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, officeLabel + ": " + winnerSummary));
        }
        String scope = nation != null ? nation.name() : (town != null ? town.name() : "Unknown");
        Map<String, String> metaMap = new LinkedHashMap<>();
        metaMap.put("office", officeLabel);
        if (partySnapshotMeta != null) {
            for (var e : partySnapshotMeta.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    metaMap.put(e.getKey(), e.getValue());
                }
            }
        }
        recordEvent(reg,
                ChronicleModels.EventCategory.ELECTION,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Election Results: " + scope + " (" + officeLabel + ")",
                winnerSummary,
                nation != null ? nation.id() : null, nation != null ? nation.name() : "",
                List.of(), List.of(),
                town != null ? List.of(town.id()) : List.of(),
                town != null ? List.of(town.name()) : List.of(),
                List.of(), "",
                scope, "elections",
                opId,
                metaMap,
                false);
    }

    public static void onParliamentaryMilestone(
            WorldRegistry reg,
            Nation nation,
            ChronicleModels.EventCategory category,
            ChronicleModels.EventImportance importance,
            String title,
            String description,
            UUID actorId,
            String opId,
            boolean broadcastMajor
    ) {
        onParliamentaryMilestone(reg, nation, category, importance, title, description, actorId, opId, broadcastMajor, Map.of());
    }

    public static void onParliamentaryMilestone(
            WorldRegistry reg,
            Nation nation,
            ChronicleModels.EventCategory category,
            ChronicleModels.EventImportance importance,
            String title,
            String description,
            UUID actorId,
            String opId,
            boolean broadcastMajor,
            Map<String, String> extraMeta
    ) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        if (broadcastMajor) {
            var meta = reg.chronicle.ensureNationMeta(nation, false);
            meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, title));
        }
        String actorName = resolvePlayerName(currentServer(), actorId);
        Map<String, String> cleanMeta = new LinkedHashMap<>();
        if (extraMeta != null) {
            for (var e : extraMeta.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    cleanMeta.put(e.getKey(), e.getValue());
                }
            }
        }
        recordEvent(reg,
                category,
                importance,
                ChronicleModels.EventVisibility.PUBLIC,
                title,
                description,
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                nation.name(), "parliament",
                opId,
                cleanMeta,
                broadcastMajor);
    }

    public static void onFactoryMilestone(WorldRegistry reg, UUID factoryId, String factoryName, String ownershipLabel, Town town, Nation nation, UUID ownerId) {
        if (reg == null) return;
        String ownerName = resolvePlayerName(currentServer(), ownerId);
        recordEvent(reg,
                ChronicleModels.EventCategory.INDUSTRY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Factory Registered: " + factoryName,
                ownershipLabel + " factory '" + factoryName + "' was registered in "
                        + (town != null ? town.name() : "Unknown")
                        + (nation != null ? " (" + nation.name() + ")" : "") + ".",
                nation != null ? nation.id() : null, nation != null ? nation.name() : "",
                List.of(), List.of(),
                town != null ? List.of(town.id()) : List.of(),
                town != null ? List.of(town.name()) : List.of(),
                ownerId == null ? List.of() : List.of(ownerId), ownerName,
                town != null ? town.name() : "",
                "industry",
                "factory_reg:" + factoryId,
                Map.of("ownership", ownershipLabel),
                false);
    }

    public static void onCityEvaluated(WorldRegistry reg, Town town, String rankName, int score, UUID adminId) {
        if (reg == null || town == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        Nation nation = reg.getTownNation(town.id()).orElse(null);
        String adminName = resolvePlayerName(currentServer(), adminId);
        recordEvent(reg,
                ChronicleModels.EventCategory.INDUSTRY,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "City Development Review: " + town.name() + " (" + rankName + ")",
                town.name() + " achieved city evaluation rank " + rankName + " (score " + score + ").",
                nation != null ? nation.id() : null, nation != null ? nation.name() : "",
                List.of(), List.of(),
                List.of(town.id()), List.of(town.name()),
                adminId == null ? List.of() : List.of(adminId), adminName,
                town.name(), "city_eval",
                "city_eval:" + town.id() + ":" + nowSec + ":" + rankName,
                Map.of("rank", rankName, "score", String.valueOf(score)),
                false);
    }

    public static void recordAdminTimeEvent(WorldRegistry reg, String actorName, UUID actorId, String title, String desc, String opKey) {
        recordEvent(reg,
                ChronicleModels.EventCategory.ADMIN,
                ChronicleModels.EventImportance.MINOR,
                ChronicleModels.EventVisibility.ADMIN_ONLY,
                title,
                desc,
                null, "",
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                "", "calendar_admin",
                opKey,
                Map.of(),
                false);
    }

    // ==================== IDEOLOGY & POLITICAL TRANSITION HOOKS (v14.4.0) ====================

    public static void onIdeologyConfigured(WorldRegistry reg, Nation nation, String ideologyId, String govName, UUID actorId) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Government formed: " + govName + " (" + ideologyId + ")"));
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Government Formed: " + nation.name(),
                nation.name() + " established a " + govName.replace('_', ' ') + " under " + ideologyId.replace('_', ' ') + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                nation.name(), "ideology",
                "ideo_init:" + nation.id() + ":" + ideologyId + ":" + nowSec,
                Map.of("ideology", ideologyId, "government", govName),
                false);
    }

    public static void onPoliticalReformStarted(WorldRegistry reg, Nation nation, String fromIdeo, String toIdeo, String toGov, String status, UUID actorId) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Political Reform Initiated: " + nation.name(),
                nation.name() + " initiated a political reform from " + fromIdeo.replace('_', ' ')
                        + " toward " + toIdeo.replace('_', ' ') + " (" + toGov.replace('_', ' ') + ") [" + status + "].",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                nation.name(), "ideology",
                "ideo_reform_start:" + nation.id() + ":" + toIdeo + ":" + nowSec,
                Map.of("fromIdeology", fromIdeo, "toIdeology", toIdeo, "toGovernment", toGov, "status", status),
                false);
    }

    public static void onIdeologyChanged(WorldRegistry reg, Nation nation, String fromIdeo, String toIdeo, String fromGov, String toGov, UUID actorId) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec,
                "Ideology transition: " + fromIdeo + " -> " + toIdeo + " (" + toGov + ")"));
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "Ideology Transition: " + nation.name() + " (" + toIdeo.replace('_', ' ') + ")",
                nation.name() + " transitioned from " + fromIdeo.replace('_', ' ') + " to " + toIdeo.replace('_', ' ')
                        + " under a " + toGov.replace('_', ' ') + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                nation.name(), "ideology",
                "ideo_change:" + nation.id() + ":" + toIdeo + ":" + nowSec,
                Map.of("fromIdeology", fromIdeo == null ? "" : fromIdeo, "ideology", toIdeo, "government", toGov),
                false); // Kept non-spammy by default (recorded in chronicle without global popup spam)
    }

    public static void onRulingPartyChanged(WorldRegistry reg, Nation nation, String oldPartyName, String newPartyName, String partyId, UUID actorId) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Ruling party changed: " + newPartyName));
        Map<String, String> metaMap = new LinkedHashMap<>(reg.politics.partyIdentitySnapshotMap(nation.id(), partyId));
        metaMap.put("previousParty", oldPartyName == null ? "" : oldPartyName);
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "New Ruling Party: " + nation.name() + " (" + newPartyName + ")",
                newPartyName + " assumed leadership as the ruling party of " + nation.name() + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                nation.name(), "politics",
                "ruling_party:" + nation.id() + ":" + partyId + ":" + nowSec,
                metaMap,
                false);
    }

    public static void onRoyalSuccession(WorldRegistry reg, Nation nation, UUID formerMonarch, UUID newMonarch, String reason) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String oldName = resolvePlayerName(currentServer(), formerMonarch);
        String newName = resolvePlayerName(currentServer(), newMonarch);
        var meta = reg.chronicle.ensureNationMeta(nation, false);
        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Royal succession: " + oldName + " -> " + newName));
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "Royal Succession in " + nation.name(),
                newName + " ascended the throne of " + nation.name() + " succeeding " + oldName
                        + (reason != null && !reason.isBlank() ? " (" + reason + ")" : "") + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                newMonarch == null ? List.of() : List.of(newMonarch), newName,
                nation.name(), "monarchy",
                "succession:" + nation.id() + ":" + newMonarch + ":" + nowSec,
                Map.of("formerMonarch", oldName, "newMonarch", newName),
                false);
    }

    public static void onGovernmentResigned(WorldRegistry reg, Nation nation, UUID formerLeader, UUID interimLeader) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String oldName = resolvePlayerName(currentServer(), formerLeader);
        String newName = resolvePlayerName(currentServer(), interimLeader);
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                "Government Resignation: " + nation.name(),
                oldName + " resigned from leadership of " + nation.name() + "; " + newName + " assumed interim office.",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                formerLeader == null ? List.of() : List.of(formerLeader), oldName,
                nation.name(), "politics",
                "resign:" + nation.id() + ":" + formerLeader + ":" + nowSec,
                Map.of("interimLeader", newName),
                false);
    }

    public static void onParliamentDissolved(WorldRegistry reg, Nation nation, UUID actorId, String reason) {
        if (reg == null || nation == null) return;
        long nowSec = reg.chronicle.calendar().currentEpochSeconds();
        String actorName = resolvePlayerName(currentServer(), actorId);
        recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                "Parliament Dissolved: " + nation.name(),
                "The National Parliament of " + nation.name() + " was dissolved"
                        + (reason != null && !reason.isBlank() ? " (" + reason + ")" : "") + ".",
                nation.id(), nation.name(),
                List.of(), List.of(),
                List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), actorName,
                nation.name(), "parliament",
                "parl_dissolve:" + nation.id() + ":" + nowSec,
                Map.of("reason", reason == null ? "" : reason),
                false);
    }

    /** Exports the World Chronicle as both JSON and CSV into the world's hnc-chronicle-exports folder. */
    public static Path exportChronicle(MinecraftServer server) throws IOException {
        WorldRegistry reg = WorldRegistry.get(server);
        Path exportDir = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("hnc-chronicle-exports");
        Files.createDirectories(exportDir);
        String stamp = HistoricalCalendar.formatIsoDate(reg.chronicle.calendar().currentEpochSeconds())
                + "_" + System.currentTimeMillis();
        Path jsonPath = exportDir.resolve("world-chronicle-" + stamp + ".json");
        Path csvPath = exportDir.resolve("world-chronicle-" + stamp + ".csv");

        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"calendarDate\": \"").append(escapeJson(HistoricalCalendar.formatHoi4Date(reg.chronicle.calendar().currentDateTime()))).append("\",\n");
        json.append("  \"speed\": ").append(reg.chronicle.calendar().speed()).append(",\n");
        json.append("  \"paused\": ").append(reg.chronicle.calendar().isPaused()).append(",\n");
        json.append("  \"eventCount\": ").append(reg.chronicle.events().size()).append(",\n");
        json.append("  \"events\": [\n");
        List<ChronicleModels.HistoricalEvent> list = reg.chronicle.events();
        for (int i = 0; i < list.size(); i++) {
            var ev = list.get(i);
            json.append("    {");
            json.append("\"id\":\"").append(ev.id).append("\",");
            json.append("\"date\":\"").append(escapeJson(HistoricalCalendar.formatIsoDate(ev.historicalEpochSeconds))).append("\",");
            json.append("\"category\":\"").append(ev.category.name()).append("\",");
            json.append("\"importance\":\"").append(ev.importance.name()).append("\",");
            json.append("\"visibility\":\"").append(ev.visibility.name()).append("\",");
            json.append("\"title\":\"").append(escapeJson(ev.title)).append("\",");
            json.append("\"description\":\"").append(escapeJson(ev.description)).append("\",");
            json.append("\"nation\":\"").append(escapeJson(ev.primaryNationName)).append("\",");
            json.append("\"source\":\"").append(escapeJson(ev.sourceSystem)).append("\"");
            json.append("}").append(i + 1 < list.size() ? ",\n" : "\n");
        }
        json.append("  ]\n}\n");
        Files.writeString(jsonPath, json.toString(), StandardCharsets.UTF_8);

        StringBuilder csv = new StringBuilder();
        csv.append("id,historical_date,category,importance,visibility,nation,title,description,source\n");
        for (var ev : list) {
            csv.append(ev.id).append(',')
                    .append(HistoricalCalendar.formatIsoDate(ev.historicalEpochSeconds)).append(',')
                    .append(ev.category.name()).append(',')
                    .append(ev.importance.name()).append(',')
                    .append(ev.visibility.name()).append(',')
                    .append(escapeCsv(ev.primaryNationName)).append(',')
                    .append(escapeCsv(ev.title)).append(',')
                    .append(escapeCsv(ev.description)).append(',')
                    .append(escapeCsv(ev.sourceSystem)).append('\n');
        }
        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        return jsonPath;
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private static String escapeCsv(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"").replace("\n", " ").replace("\r", "") + "\"";
    }
}
