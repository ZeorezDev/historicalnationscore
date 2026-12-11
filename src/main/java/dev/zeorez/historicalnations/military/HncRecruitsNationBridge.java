package dev.zeorez.historicalnations.military;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.population.PopulationMilitary;
import dev.zeorez.historicalnations.war.WarModels.WarState;
import dev.zeorez.historicalnations.war.WarSchedule;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import java.nio.file.*;
import java.util.*;

/**
 * Makes Historical Nations Core the only political authority for Villager Recruits.
 *
 * Recruits factions, diplomacy, treaties, embargoes and claims are rejected server-side. Soldier
 * friend/foe decisions are resolved directly from HNC nations, alliances, wars and truces, so no
 * scoreboard team is created, edited or required. Native groups, formations, ownership, upkeep,
 * payment utilities and tactical commands are untouched.
 */
public final class HncRecruitsNationBridge {
    private HncRecruitsNationBridge() {}

    /** Set while HNC itself performs a native operation that the lockdown would otherwise reject. */
    private static final ThreadLocal<Integer> INTERNAL = ThreadLocal.withInitial(() -> 0);
    public static void runInternal(Runnable r) {
        INTERNAL.set(INTERNAL.get() + 1);
        try { r.run(); } finally { INTERNAL.set(INTERNAL.get() - 1); }
    }
    public static boolean internal() { return INTERNAL.get() > 0; }

    public static boolean active() {
        return NativeRecruits.present() && MilitaryConfig.ENABLED.get();
    }
    public static boolean lockdown() {
        return active() && MilitaryConfig.DISABLE_FACTIONS.get() && !internal();
    }
    public static boolean diplomacy() {
        return active() && MilitaryConfig.HNC_DIPLOMACY.get() && MilitaryConfig.NATION_AUTHORITY.get();
    }

    /** Shared rejection for every disabled faction route. Returns true when the operation must be cancelled. */
    public static boolean rejectFaction(Player actor, String route) {
        if (!lockdown()) return false;
        if (actor instanceof ServerPlayer player) {
            player.sendSystemMessage(Component.translatable("hn.military.factions_disabled"));
            var server = player.server;
            MilitaryData.get(server).audit("FACTION_BLOCKED", player.getUUID(), route);
        }
        return true;
    }
    /** Packet variant: rejects forged or stale client requests regardless of which screen sent them. */
    public static boolean rejectPacket(ServerPlayer sender, Object message) {
        if (!lockdown()) return false;
        String route = message == null ? "packet" : message.getClass().getSimpleName();
        if (sender != null) {
            sender.sendSystemMessage(Component.translatable("hn.military.factions_disabled"));
            MilitaryData.get(sender.server).audit("PACKET_BLOCKED", sender.getUUID(), route);
        }
        return true;
    }
    /** Non-player paths (admin commands, automatic relation changes, claims): silent rejection with an audit entry. */
    public static boolean rejectSilently(String route) {
        if (!lockdown()) return false;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null) MilitaryData.get(server).audit("NATIVE_BLOCKED", null, route);
        return true;
    }
    public static boolean claimsSuspended() {
        return active() && MilitaryConfig.DISABLE_CLAIMS.get() && MilitaryConfig.DISABLE_FACTIONS.get();
    }

    // ---------------------------------------------------------------- relationships

    public enum Relation { SAME, ALLIED, NEUTRAL, HOSTILE }

    /**
     * HNC nation of a living entity: a player's citizenship, a registered soldier's service record,
     * a registered worker's home town, or the owning player of any other owned Recruits unit.
     * Returns null when the entity carries no HNC affiliation at all.
     */
    public static Affiliation affiliation(LivingEntity e) {
        if (!(e.level() instanceof ServerLevel level)) return null;
        var server = level.getServer();
        var world = WorldRegistry.get(server);
        if (e instanceof Player p) {
            return new Affiliation(world.getPlayerNation(p.getUUID()).map(n -> n.id()).orElse(null), true);
        }
        if (!NativeRecruits.isRecruit(e)) return null;
        if (e.getPersistentData().hasUUID("HncCitizen")) {
            var soldier = MilitaryData.get(server).soldierByEntity(e.getUUID());
            if (soldier != null && soldier.status == MilitaryData.Status.ACTIVE) return new Affiliation(soldier.nation, false);
            var citizen = PopulationMilitary.byEntity(server, e.getUUID()).orElse(null);
            if (citizen != null) return new Affiliation(world.getTownNation(citizen.town()).map(n -> n.id()).orElse(null), false);
        }
        UUID owner = NativeRecruits.ownerOf(e);
        if (owner == null) return null;
        return new Affiliation(world.getPlayerNation(owner).map(n -> n.id()).orElse(null), false);
    }
    public record Affiliation(UUID nation, boolean player) {}

    public static Relation relation(MinecraftServer server, UUID a, UUID b) {
        if (a == null || b == null) return Relation.NEUTRAL;
        if (a.equals(b)) return Relation.SAME;
        var world = WorldRegistry.get(server);
        if (world.wars.areAllied(a, b)) return Relation.ALLIED;
        var war = world.wars.findOngoingWarBetween(a, b, false).orElse(null);
        if (war == null) return Relation.NEUTRAL;
        long now = System.currentTimeMillis();
        if (world.wars.activeTruce(a, b, now).isPresent()) return Relation.NEUTRAL;
        if (MilitaryConfig.WAR_RULES.get()) {
            if (war.state != WarState.ACTIVE) return Relation.NEUTRAL;               // preparation, pause, conclusion
            if (TerritoryConfig.WAR_PAUSE_WHEN_WINDOW_CLOSED.get() && !WarSchedule.isWarWindowOpen()) return Relation.NEUTRAL;
        }
        return Relation.HOSTILE;
    }

    /**
     * HNC decision for "may attacker harm target", or null to keep the native decision (monsters,
     * pillagers, unowned guards and other entities without any HNC affiliation).
     */
    public static Boolean canHarm(LivingEntity attacker, LivingEntity target) {
        if (!diplomacy() || attacker == null || target == null || attacker == target) return null;
        var a = affiliation(attacker);
        var b = affiliation(target);
        if (a == null || b == null) return null;
        var server = ((ServerLevel) attacker.level()).getServer();
        if (a.nation() == null || b.nation() == null) {
            // A stateless player or unit: never an automatic enemy of any nation.
            return false;
        }
        var rel = relation(server, a.nation(), b.nation());
        if (rel != Relation.HOSTILE) return false;
        if ((a.player() || b.player()) && !server.isPvpAllowed()) return false;
        return true;
    }
    /** Proactive targeting (neutral/aggressive stances): only enemies in an active HNC war. Null keeps native. */
    public static Boolean shouldEngage(LivingEntity soldier, LivingEntity target) {
        Boolean harm = canHarm(soldier, target);
        return harm == null ? null : harm;
    }

    /** Nation membership check used by tooltips and the overview. */
    public static Component describe(MinecraftServer server, Entity e) {
        if (!(e instanceof LivingEntity living)) return Component.empty();
        var a = affiliation(living);
        if (a == null || a.nation() == null) return Component.translatable("hn.military.stateless");
        return Component.literal(WorldRegistry.get(server).getNationById(a.nation()).map(n -> n.name()).orElse("?"));
    }

    // ---------------------------------------------------------------- legacy faction migration

    public record LegacyRow(String faction, String display, int members, UUID nation, String nationName, String conflict) {}

    /** Preview: maps a faction only when its leader and every member are citizens of one HNC nation. Names are never used. */
    public static List<LegacyRow> migrationPreview(MinecraftServer server) {
        var world = WorldRegistry.get(server);
        var rows = new ArrayList<LegacyRow>();
        for (var faction : NativeRecruits.legacyFactions()) {
            try {
                var type = faction.getClass();
                String id = (String) type.getMethod("getStringID").invoke(faction);
                String display = (String) type.getMethod("getTeamDisplayName").invoke(faction);
                UUID leader = (UUID) type.getMethod("getTeamLeaderUUID").invoke(faction);
                var members = (List<?>) type.getMethod("getMembers").invoke(faction);
                var nations = new LinkedHashSet<UUID>();
                boolean stateless = false;
                var ids = new ArrayList<UUID>();
                if (leader != null) ids.add(leader);
                for (var m : members) {
                    var uuid = (UUID) m.getClass().getMethod("getUUID").invoke(m);
                    if (uuid != null && !ids.contains(uuid)) ids.add(uuid);
                }
                for (var uuid : ids) {
                    var n = world.getPlayerNation(uuid);
                    if (n.isEmpty()) stateless = true; else nations.add(n.get().id());
                }
                String conflict = ids.isEmpty() ? "no_members" : nations.size() > 1 ? "multiple_nations"
                        : stateless ? "stateless_members" : nations.isEmpty() ? "no_nation" : "";
                UUID nation = conflict.isEmpty() ? nations.iterator().next() : null;
                rows.add(new LegacyRow(id, display, ids.size(), nation,
                        nation == null ? "" : world.getNationById(nation).map(x -> x.name()).orElse(""), conflict));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                rows.add(new LegacyRow("?", "?", 0, null, "", "unreadable"));
            }
        }
        return rows;
    }

    /** Copies every Recruits data file to world/hnc-backups/recruits-legacy-&lt;time&gt; before any mapping is recorded. */
    public static Path backupLegacy(MinecraftServer server) throws java.io.IOException {
        Path data = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data");
        Path target = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("hnc-backups").resolve("recruits-legacy-" + System.currentTimeMillis());
        Files.createDirectories(target);
        if (Files.isDirectory(data)) {
            try (var files = Files.list(data)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.startsWith("recruits") || name.contains("recruits_")) Files.copy(file, target.resolve(file.getFileName()));
                }
            }
        }
        return target;
    }

    /** Records compatibility mappings for resolvable factions only; conflicts stay unresolved. Deletes nothing. */
    public static int applyMigration(MinecraftServer server, UUID admin) throws java.io.IOException {
        var data = MilitaryData.get(server);
        var backup = backupLegacy(server);
        data.legacyBackedUp = true;
        int mapped = 0;
        for (var row : migrationPreview(server)) {
            data.legacyMapping.put(row.faction(), row.nation() == null ? "" : row.nation().toString());
            if (row.nation() != null) mapped++;
        }
        data.audit("LEGACY_MIGRATION", admin, "mapped=" + mapped + " backup=" + backup.getFileName());
        data.setDirty();
        return mapped;
    }
}
