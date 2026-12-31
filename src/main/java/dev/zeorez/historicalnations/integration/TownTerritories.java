package dev.zeorez.historicalnations.integration;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.Travel;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.SpawnPoint;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI;
import xaero.pac.common.claims.result.api.ClaimResult;
import xaero.pac.common.server.ServerData;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.claims.api.IServerClaimsManagerAPI;
import xaero.pac.common.server.config.ServerConfig;
import xaero.pac.common.server.player.config.api.v2.PlayerConfigOptions;
import xaero.pac.common.server.player.config.util.ServerPlayerConfigUtils;

import java.util.UUID;

/** All writes run on the logical server thread with the mayor's own OPAC identity. */
public final class TownTerritories {
    private final MinecraftServer server;
    private final WorldRegistry data;
    private final IServerClaimsManagerAPI claims;

    public TownTerritories(MinecraftServer server) {
        this.server = server;
        data = WorldRegistry.get(server);
        claims = OpenPACServerAPI.get(server).getServerClaimsManager();
    }

    static String profileName(UUID town) {
        return "hn_" + town.toString().replace("-", "").substring(0, 13);
    }

    public static Location location(ServerPlayer player) {
        var pos = player.chunkPosition();
        return new Location(player.serverLevel().dimension().location(), pos.x, pos.z);
    }

    static boolean matches(Territory link, IPlayerChunkClaimAPI claim) {
        return claim != null && link.owner().equals(claim.getPlayerId()) && link.subIndex() == claim.getSubConfigIndex();
    }

    /** Reconciliation removes only the HNC link, never an OPAC claim. */
    public Territory verified(Location pos) {
        Territory link = data.territory(pos);
        if (link == null) return null;
        if (matches(link, claims.get(pos.dimension(), pos.x(), pos.z()))) {
            var owner = OpenPACServerAPI.get(server).getPlayerConfigManager().getLoadedConfig(link.owner());
            var profile = owner.getSubConfig(profileName(link.town()));
            if (profile != null && !profile.isBeingDeleted() && profile.getSubIndex() == link.subIndex()) return link;
        }
        data.unlink(pos);
        LogUtils.getLogger().warn("Detached stale town territory {} at {}", link.town(), pos);
        return null;
    }

    public void reconcile() {
        data.territoryLocations().forEach(this::verified);
    }

    public int count(UUID town) {
        return (int) data.territoryLocations(town).stream().filter(pos -> verified(pos) != null).count();
    }

    public int claimLimit(UUID town) {
        return data.townClaimLimit(town);
    }

    public void transferMayor(ServerPlayer player, UUID successor) throws CommandSyntaxException {
        Town town = mayor(player);
        data.territoryLocations(town.id()).forEach(this::verified);
        data.transferMayor(player.getUUID(), successor);
    }

    private Town mayor(ServerPlayer player) throws CommandSyntaxException {
        Town town = data.home(player.getUUID());
        if (!town.mayor().equals(player.getUUID())) throw error("mayor_only");
        return town;
    }

    public void checkFounding(ServerPlayer player, String name) throws CommandSyntaxException {
        data.checkCreateTown(player.getUUID(), name);
        Location pos = location(player);
        if (!dev.zeorez.historicalnations.map.WorldBoundsEnforcer.isChunkInsideBounds(server, pos.dimension(), pos.x(), pos.z())) {
            throw error("outside_world_bounds");
        }
        if (verified(pos) != null || claims.get(pos.dimension(), pos.x(), pos.z()) != null) throw error("land_occupied");
        if (TerritoryConfig.claimLimitForLevel(1) < 1) throw error("land_limit");
        TerritoryHooks.runInFoundingClaim(player.getUUID(), () -> {
            checkOpacClaimPermission(player, pos);
            return null;
        });

        int cost = GoldCosts.townCreationCost();
        if (cost > 0 && !GoldCosts.hasGold(player, cost)) {
            throw GoldCosts.insufficientGold(cost, GoldCosts.countGold(player));
        }

    }

    public Town createTown(ServerPlayer player) throws CommandSyntaxException {
        var founding = dev.zeorez.historicalnations.geography.Geography.confirm(player);
        checkFounding(player,founding.name());
        Location pos=location(player);
        int cost=GoldCosts.townCreationCost();
        UUID townId = UUID.randomUUID();
        int subIndex = TerritoryHooks.runInFoundingClaim(player.getUUID(), () -> claimInOpac(player, townId, pos));
        var link = new Territory(townId, player.getUUID(), subIndex, 0);
        if (!matches(link, claims.get(pos.dimension(), pos.x(), pos.z()))) {
            var actual=claims.get(pos.dimension(),pos.x(),pos.z());
            if(actual!=null && player.getUUID().equals(actual.getPlayerId())) rollbackOpacClaim(player,pos);
            throw error("land_changed");
        }

        if (cost > 0 && !GoldCosts.takeGold(player, cost)) {
            rollbackOpacClaim(player, pos);
            throw GoldCosts.insufficientGold(cost, GoldCosts.countGold(player));
        }
        try {
            Town created = data.createTownWithTerritory(townId, player.getUUID(), founding, pos, link);
            data.putTownSpawn(created.id(), SpawnPoint.fromPlayer(player));
            return created;
        } catch (RuntimeException ex) {
            if (cost > 0) GoldCosts.giveGold(player, cost);
            rollbackOpacClaim(player, pos);
            throw ex;
        }
    }

    public void claim(ServerPlayer player) throws CommandSyntaxException {
        Town town = mayor(player);
        Location pos = location(player);
        if (!dev.zeorez.historicalnations.map.WorldBoundsEnforcer.isChunkInsideBounds(server, pos.dimension(), pos.x(), pos.z())) {
            throw error("outside_world_bounds");
        }
        if (verified(pos) != null || claims.get(pos.dimension(), pos.x(), pos.z()) != null) throw error("land_occupied");
        int existing = count(town.id());
        int townLimit = claimLimit(town.id());
        if (existing >= townLimit) throw townLimitReached(existing, townLimit, data.townLevel(town.id()));
        if (existing == 0) {
            var city = dev.zeorez.historicalnations.geography.Geography.get(server).here(player);
            if (!town.id().equals(data.linkedTown(city.id()))) throw error("land_not_adjacent");
        } else {
            boolean adjacent = false;
            for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var neighbor = new Location(pos.dimension(), pos.x() + direction.getStepX(), pos.z() + direction.getStepZ());
                var territory = verified(neighbor);
                if (territory != null && town.id().equals(territory.town())) {
                    adjacent = true;
                    break;
                }
            }
            if (!adjacent) throw error("land_not_adjacent");
        }

        UUID claimNation = data.getTownNation(town.id()).map(Nation::id).orElse(null);
        int cost = GoldCosts.claimCostForNation(data, claimNation);
        if (cost > 0 && !GoldCosts.hasGold(player, cost)) {
            throw GoldCosts.insufficientGold(cost, GoldCosts.countGold(player));
        }

        int subIndex = claimInOpac(player, town.id(), pos);
        var link = new Territory(town.id(), player.getUUID(), subIndex, cost);
        if (!matches(link, claims.get(pos.dimension(), pos.x(), pos.z()))) {
            var actual=claims.get(pos.dimension(),pos.x(),pos.z());
            if(actual!=null && player.getUUID().equals(actual.getPlayerId())) rollbackOpacClaim(player,pos);
            throw error("land_changed");
        }

        if (cost > 0 && !GoldCosts.takeGold(player, cost)) {
            rollbackOpacClaim(player, pos);
            throw GoldCosts.insufficientGold(cost, GoldCosts.countGold(player));
        }
        try {
            data.link(pos, link);
        } catch (RuntimeException ex) {
            if (cost > 0) GoldCosts.giveGold(player, cost);
            rollbackOpacClaim(player, pos);
            throw ex;
        }
    }

    /** chunks: free land connected to the town, nearest first. skipped: requested chunks that are taken, out of bounds or not connected. */
    public record ClaimPlan(java.util.List<Location> chunks, int skipped, long price, int gold) {}

    /** Checks a multi-chunk purchase without changing anything. A lack of gold is reported in the plan, not refused. */
    public ClaimPlan planClaims(ServerPlayer player, java.util.Collection<Location> requested) throws CommandSyntaxException {
        Town town = mayor(player);
        var wanted = new java.util.LinkedHashSet<>(requested);
        if (wanted.isEmpty()) throw error("bulk_none");
        if (wanted.size() > dev.zeorez.historicalnations.map.BulkClaim.MAX_CHUNKS) throw error("land_limit");
        int existing = count(town.id());
        // The first chunk has to be claimed on the spot, inside the founding zone.
        if (existing == 0) throw error("bulk_first");

        var free = new java.util.LinkedHashSet<Location>();
        for (Location pos : wanted) {
            if (dev.zeorez.historicalnations.map.WorldBoundsEnforcer.isChunkInsideBounds(server, pos.dimension(), pos.x(), pos.z())
                    && verified(pos) == null && claims.get(pos.dimension(), pos.x(), pos.z()) == null) free.add(pos);
        }
        // Grow outwards from the town, as repeated single claims would.
        var ordered = new java.util.LinkedHashSet<Location>();
        var queue = new java.util.ArrayDeque<Location>();
        for (Location pos : free) {
            for (Location next : neighbours(pos)) {
                Territory link = verified(next);
                if (link != null && town.id().equals(link.town())) {
                    ordered.add(pos);
                    queue.add(pos);
                    break;
                }
            }
        }
        while (!queue.isEmpty()) {
            for (Location next : neighbours(queue.remove())) {
                if (free.contains(next) && ordered.add(next)) queue.add(next);
            }
        }
        if (ordered.isEmpty()) throw error("bulk_none");

        int townLimit = claimLimit(town.id());
        long room = Math.max(0L, (long) townLimit - existing);
        if (ordered.size() > room) {
            throw limit("bulk_town_limit", ordered.size(), room, townLimit,
                    Component.translatable("hn.panel.level_" + data.townLevel(town.id())));
        }
        checkOpacClaimPermission(player, ordered.iterator().next());
        long opacRoom = Math.max(0L, (long) claims.getPlayerFullClaimLimit(player) - claims.getPlayerInfo(player.getUUID()).getClaimCount());
        if (ordered.size() > opacRoom) throw limit("bulk_opac_limit", ordered.size(), opacRoom, claims.getPlayerFullClaimLimit(player));

        UUID claimNation = data.getTownNation(town.id()).map(Nation::id).orElse(null);
        int eachCost = GoldCosts.claimCostForNation(data, claimNation);
        return new ClaimPlan(java.util.List.copyOf(ordered), wanted.size() - ordered.size(),
                (long) eachCost * ordered.size(), GoldCosts.countGold(player));
    }

    /** Buys every requested chunk for exactly the price the player agreed to, or changes nothing. */
    public ClaimPlan claimMany(ServerPlayer player, java.util.Collection<Location> requested, long agreedPrice) throws CommandSyntaxException {
        ClaimPlan plan = planClaims(player, requested);
        if (plan.skipped() > 0 || plan.price() != agreedPrice) throw error("bulk_changed");
        if (plan.gold() < plan.price()) throw GoldCosts.insufficientGold((int) Math.min(Integer.MAX_VALUE, plan.price()), plan.gold());

        Town town = mayor(player);
        UUID claimNation = data.getTownNation(town.id()).map(Nation::id).orElse(null);
        int price = (int) plan.price(), each = GoldCosts.claimCostForNation(data, claimNation);
        var links = new java.util.LinkedHashMap<Location, Territory>();
        boolean paid = false, done = false;
        try {
            for (Location pos : plan.chunks()) {
                int subIndex = claimInOpac(player, town.id(), pos);
                var link = new Territory(town.id(), player.getUUID(), subIndex, each);
                links.put(pos, link);
                if (!matches(link, claims.get(pos.dimension(), pos.x(), pos.z()))) throw error("land_changed");
            }
            paid = GoldCosts.takeGold(player, price);
            if (!paid) throw GoldCosts.insufficientGold(price, GoldCosts.countGold(player));
            for (var e : links.entrySet()) data.link(e.getKey(), e.getValue());
            done = true;
        } finally {
            if (!done) {
                // Every planned chunk was free a moment ago, so whatever this player holds there now comes from this purchase.
                for (Location pos : plan.chunks()) {
                    if (links.containsKey(pos) && links.get(pos).equals(data.territory(pos))) data.unlink(pos);
                    var held = claims.get(pos.dimension(), pos.x(), pos.z());
                    if (held != null && player.getUUID().equals(held.getPlayerId())) rollbackOpacClaim(player, pos);
                }
                if (paid && price > 0) GoldCosts.giveGold(player, price);
            }
        }
        return new ClaimPlan(plan.chunks(), 0, plan.price(), GoldCosts.countGold(player));
    }

    private static java.util.List<Location> neighbours(Location pos) {
        return net.minecraft.core.Direction.Plane.HORIZONTAL.stream()
                .map(d -> new Location(pos.dimension(), pos.x() + d.getStepX(), pos.z() + d.getStepZ())).toList();
    }

    private static CommandSyntaxException limit(String key, Object... args) {
        return new SimpleCommandExceptionType(Component.translatable("historical_nations." + key, args)).create();
    }

    private static CommandSyntaxException townLimitReached(int existing, int max, int level) {
        return new SimpleCommandExceptionType(Component.translatable("historical_nations.land_limit")
                .append(" ")
                .append(Component.translatable("historical_nations.land_limit_detail",
                        existing, max, Component.translatable("hn.panel.level_" + level)))).create();
    }

    private void checkOpacClaimPermission(ServerPlayer player, Location pos) throws CommandSyntaxException {
        // The public tryToClaim overload does not run this online-player permission check.
        // Use exactly the same check as OPAC 0.33.0's regular player claim command.
        var opac = ServerData.from(server);
        var denial = opac.getServerClaimsManager().getPermissionHandler().checkClaimingPermission(player, opac);
        if (denial != null) throw new SimpleCommandExceptionType(denial.message).create();
        if (!ServerConfig.CONFIG.claimsEnabled.get())
            throw new SimpleCommandExceptionType(ClaimResult.Type.CLAIMS_ARE_DISABLED.message).create();
        if (!opac.getServerClaimsManager().isClaimable(pos.dimension()))
            throw new SimpleCommandExceptionType(ClaimResult.Type.UNCLAIMABLE_DIMENSION.message).create();
        if (claims.getPlayerInfo(player.getUUID()).getClaimCount() >= claims.getPlayerFullClaimLimit(player)) {
            throw new SimpleCommandExceptionType(ClaimResult.Type.CLAIM_LIMIT_REACHED.message).create();
        }
    }

    private int claimInOpac(ServerPlayer player, UUID townId, Location pos) throws CommandSyntaxException {
        checkOpacClaimPermission(player,pos);
        var owner=ServerData.from(server).getPlayerConfigManager().getLoadedConfig(player.getUUID());
        String name = profileName(townId);
        var profile = owner.getSubConfig(name);
        if (profile == null) {
            if (owner.getSubCount() >= owner.getSubConfigLimit()
                    || ServerPlayerConfigUtils.isOverEitherClaimingLimit(owner)) throw error("land_profile");
            profile = owner.createSubConfig(name);
        }
        if (profile == null || profile.isBeingDeleted() || !profile.getEffective(PlayerConfigOptions.PROTECT_CLAIMED_CHUNKS))
            throw error("land_profile");
        int subIndex = profile.getSubIndex();
        var result = TerritoryHooks.runInTownClaim(() ->
                claims.tryToClaim(pos.dimension(), player.getUUID(), subIndex,
                        pos.dimension(), pos.x(), pos.z(), pos.x(), pos.z(), false));
        if (result.getResultType() != ClaimResult.Type.SUCCESSFUL_CLAIM)
            throw new SimpleCommandExceptionType(result.getMessage()).create();
        return subIndex;
    }

    private void rollbackOpacClaim(ServerPlayer player, Location pos) {
        claims.tryToUnclaim(pos.dimension(), player.getUUID(), pos.dimension(),
                pos.x(), pos.z(), pos.x(), pos.z(), false);
    }

    /** Test-only hook to simulate an OPAC claim failure mid-annexation and prove atomic rollback. */
    private static volatile Location simulatedAnnexFailureChunk = null;

    public static void setSimulatedAnnexFailureChunk(Location loc) {
        simulatedAnnexFailureChunk = loc;
    }

    public void unclaim(ServerPlayer player) throws CommandSyntaxException {
        Town town = mayor(player);
        Location pos = location(player);
        if (data.wars.flagAtChunk(pos) != null || data.wars.occupationAt(pos) != null || data.wars.isTownInOngoingWar(town.id())) {
            throw error("war_chunk_locked");
        }
        Territory link = verified(pos);
        if (link == null || !town.id().equals(link.town()) || !player.getUUID().equals(link.owner()))
            throw error("land_not_yours");
        if (!release(player, town, pos)) throw error("land_not_yours");
        int refund = GoldCosts.unclaimRefund(link.paidGold());
        if (refund > 0) GoldCosts.giveGold(player, refund);
    }

    /**
     * Two-phase transactional wartime annexation across OPAC + WorldRegistry + PropertyBook (Phases 7 & 16).
     * - Charges ZERO Gold Ingots (war conquest transfer, not a vanilla claim purchase).
     * - Preserves all Plots, 3D Quarters, boxes, permissions, and CityEvaluation scores.
     * - Rolls back every modified chunk atomically if any OPAC or validation step fails.
     */
    public void annexChunksTransactionally(java.util.Map<Location, UUID> annexations) {
        if (annexations == null || annexations.isEmpty()) return;
        if (!server.isSameThread()) throw new IllegalStateException("Annexation must run on the server thread");
        if (!ServerConfig.CONFIG.claimsEnabled.get()) {
            throw new dev.zeorez.historicalnations.core.RuleViolation("annexation_failed");
        }

        var opac = ServerData.from(server);
        var configMgr = opac.getPlayerConfigManager();

        // Phase 1: Full pre-flight validation before any write
        java.util.Map<UUID, Integer> incomingPerTown = new java.util.HashMap<>();
        java.util.Map<UUID, Integer> incomingPerMayor = new java.util.HashMap<>();
        for (var entry : annexations.entrySet()) {
            Location loc = entry.getKey();
            UUID targetTownId = entry.getValue();
            Territory oldLink = verified(loc);
            if (oldLink == null) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("annexation_failed");
            }
            Town targetTown = data.getTownById(targetTownId)
                    .orElseThrow(() -> new dev.zeorez.historicalnations.core.RuleViolation("unknown_town"));
            if (oldLink.town().equals(targetTown.id())) continue;
            if (!data.properties.canTransferPlot(loc)) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("annexation_failed");
            }
            if (!opac.getServerClaimsManager().isClaimable(loc.dimension())) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("annexation_failed");
            }

            incomingPerTown.merge(targetTown.id(), 1, Integer::sum);
            incomingPerMayor.merge(targetTown.mayor(), 1, Integer::sum);
        }

        for (var e : incomingPerTown.entrySet()) {
            int maxTownChunks = claimLimit(e.getKey());
            if (count(e.getKey()) + e.getValue() > maxTownChunks) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("land_limit");
            }
        }

        java.util.Map<UUID, Integer> targetSubIndexByTown = new java.util.HashMap<>();
        for (UUID townId : incomingPerTown.keySet()) {
            Town targetTown = data.getTownById(townId).orElseThrow();
            var mayorCfg = configMgr.getLoadedConfig(targetTown.mayor());
            if (mayorCfg == null || ServerPlayerConfigUtils.isOverEitherClaimingLimit(mayorCfg)) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("annexation_failed");
            }
            int currentOpacClaims = claims.hasPlayerInfo(targetTown.mayor())
                    ? claims.getPlayerInfo(targetTown.mayor()).getClaimCount() : 0;
            int maxOpacClaims = claims.getPlayerFullClaimLimit(targetTown.mayor());
            if (currentOpacClaims + incomingPerMayor.getOrDefault(targetTown.mayor(), 0) > maxOpacClaims) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("land_limit");
            }
            String subName = profileName(townId);
            var sub = mayorCfg.getSubConfig(subName);
            if (sub == null) {
                if (mayorCfg.getSubCount() >= mayorCfg.getSubConfigLimit()) {
                    throw new dev.zeorez.historicalnations.core.RuleViolation("land_profile");
                }
                sub = mayorCfg.createSubConfig(subName);
            }
            if (sub == null || sub.isBeingDeleted() || !sub.getEffective(PlayerConfigOptions.PROTECT_CLAIMED_CHUNKS)) {
                throw new dev.zeorez.historicalnations.core.RuleViolation("land_profile");
            }
            targetSubIndexByTown.put(townId, sub.getSubIndex());
        }

        // Phase 2: Atomic staged execution with full rollback journal
        record JournalEntry(Location loc, Territory oldLink) {}
        java.util.List<JournalEntry> committed = new java.util.ArrayList<>();

        TerritoryHooks.runInAnnexationTransfer(() -> {
            try {
                for (var entry : annexations.entrySet()) {
                    Location loc = entry.getKey();
                    UUID targetTownId = entry.getValue();
                    Territory oldLink = data.territory(loc);
                    Town targetTown = data.getTownById(targetTownId).orElseThrow();
                    if (oldLink.town().equals(targetTown.id())) continue;

                    if (loc.equals(simulatedAnnexFailureChunk)) {
                        throw new IllegalStateException("Simulated OPAC annexation failure at " + loc);
                    }

                    int newSubIdx = targetSubIndexByTown.get(targetTown.id());
                    claims.unclaim(loc.dimension(), loc.x(), loc.z());
                    IPlayerChunkClaimAPI claimed = claims.claim(
                            loc.dimension(), targetTown.mayor(), newSubIdx, loc.x(), loc.z(), false);
                    Territory newLink = new Territory(targetTown.id(), targetTown.mayor(), newSubIdx, 0);
                    if (claimed == null || !matches(newLink, claims.get(loc.dimension(), loc.x(), loc.z()))) {
                        // Restore current chunk in OPAC before rolling back prior entries
                        claims.unclaim(loc.dimension(), loc.x(), loc.z());
                        claims.claim(loc.dimension(), oldLink.owner(), oldLink.subIndex(), loc.x(), loc.z(), false);
                        throw new IllegalStateException("OPAC claim transfer verification failed at " + loc);
                    }

                    data.properties.copyReferencedPlotGroups(loc, oldLink.town(), targetTown.id());
                    data.replaceTerritoryForAnnexation(loc, newLink);
                    committed.add(new JournalEntry(loc, oldLink));
                }
            } catch (RuntimeException ex) {
                LogUtils.getLogger().warn("Rolling back {} annexed chunk(s) due to error: {}", committed.size(), ex.getMessage());
                for (int i = committed.size() - 1; i >= 0; i--) {
                    JournalEntry je = committed.get(i);
                    claims.unclaim(je.loc().dimension(), je.loc().x(), je.loc().z());
                    claims.claim(je.loc().dimension(), je.oldLink().owner(), je.oldLink().subIndex(),
                            je.loc().x(), je.loc().z(), false);
                    data.replaceTerritoryForAnnexation(je.loc(), je.oldLink());
                }
                if (ex instanceof dev.zeorez.historicalnations.core.RuleViolation rv) throw rv;
                throw new dev.zeorez.historicalnations.core.RuleViolation("annexation_failed");
            }
        });
    }

    private boolean release(ServerPlayer player, Town town, Location pos) throws CommandSyntaxException {
        var link = verified(pos);
        if (link == null || !town.id().equals(link.town()) || !player.getUUID().equals(link.owner())) return false;
        var from = location(player);
        var result = claims.tryToUnclaim(pos.dimension(), player.getUUID(), from.dimension(),
                from.x(), from.z(), pos.x(), pos.z(), false);
        if (result.getResultType() != ClaimResult.Type.SUCCESSFUL_UNCLAIM)
            throw new SimpleCommandExceptionType(result.getMessage()).create();
        data.unlink(pos);
        return true;
    }

    public void disband(ServerPlayer player) throws CommandSyntaxException {
        // Capital and authority checks precede the first physical write.
        Town town = data.checkDisband(player.getUUID());
        for (var pos : data.territoryLocations(town.id())) release(player, town, pos);
        data.disbandTown(player.getUUID());
    }

    public SpawnPoint setTownSpawn(ServerPlayer player) throws CommandSyntaxException {
        Town town = mayor(player);
        validateStandingSpot(player);
        Location pos = location(player);
        Territory link = verified(pos);
        if (link == null || !link.town().equals(town.id())) throw error("spawn_outside_town");
        SpawnPoint sp = SpawnPoint.fromPlayer(player);
        data.putTownSpawn(town.id(), sp);
        return sp;
    }

    public SpawnPoint setNationSpawn(ServerPlayer player) throws CommandSyntaxException {
        Nation nation = data.country(player.getUUID());
        if (!data.isNationLeader(player.getUUID())) throw error("leader_only");
        validateStandingSpot(player);
        Location pos = location(player);
        Territory link = verified(pos);
        if (link == null || !data.getTownNation(link.town()).map(n -> n.id().equals(nation.id())).orElse(false)) {
            throw error("spawn_outside_nation");
        }
        SpawnPoint sp = SpawnPoint.fromPlayer(player);
        data.putNationSpawn(nation.id(), sp);
        return sp;
    }

    public void initDefaultNationSpawn(ServerPlayer founder, Nation nation) {
        Location pos = location(founder);
        Territory link = verified(pos);
        if (link != null && data.getTownNation(link.town()).map(n -> n.id().equals(nation.id())).orElse(false)) {
            data.putNationSpawn(nation.id(), SpawnPoint.fromPlayer(founder));
            return;
        }
        SpawnPoint capSpawn = data.townSpawn(nation.capitalTown());
        if (capSpawn != null) {
            Territory capLink = verified(capSpawn.chunkLocation());
            if (capLink != null && capLink.town().equals(nation.capitalTown())) {
                data.putNationSpawn(nation.id(), capSpawn);
            }
        }
    }

    public void teleportToTownSpawn(ServerPlayer player,Town town,boolean admin) throws CommandSyntaxException {
        Travel.request(player,new Travel.Target(false,town.id()));
    }
    public void teleportToNationSpawn(ServerPlayer player,Nation nation,boolean admin) throws CommandSyntaxException {
        Travel.request(player,new Travel.Target(true,nation.id()));
    }
    public void validateDestination(ServerPlayer p,Travel.Target target,SpawnPoint sp) throws CommandSyntaxException {
        var link=verified(sp.chunkLocation());
        if(link==null || !(target.national()?data.getTownNation(link.town()).map(n->n.id().equals(target.id())).orElse(false)
                : link.town().equals(target.id()))) throw error("spawn_invalid");
        safeLevel(p,sp);
    }

    private void validateStandingSpot(ServerPlayer player) throws CommandSyntaxException {
        if (!player.isAlive() || player.isSpectator()) throw error("invalid_actor");
        ServerLevel level = player.serverLevel();
        BlockPos feet = player.blockPosition();
        BlockPos head = feet.above();
        if (feet.getY() < level.getMinBuildHeight() || head.getY() >= level.getMaxBuildHeight()) {
            throw error("spawn_obstructed");
        }
        if (isHazardous(level, feet, head)) {
            throw error("spawn_obstructed");
        }
    }

    private ServerLevel safeLevel(ServerPlayer player, SpawnPoint sp) throws CommandSyntaxException {
        if (!player.isAlive() || player.isSpectator()) throw error("invalid_actor");
        ServerLevel targetLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, sp.dimension()));
        if (targetLevel == null) throw error("spawn_invalid");
        BlockPos feet = sp.blockPos();
        BlockPos head = feet.above();
        if (feet.getY() < targetLevel.getMinBuildHeight() || head.getY() >= targetLevel.getMaxBuildHeight()) {
            throw error("spawn_obstructed");
        }
        if (isHazardous(targetLevel, feet, head)) {
            throw error("spawn_obstructed");
        }
        var bounds=dev.zeorez.historicalnations.map.WorldBoundsEnforcer.bounds(server);
        var body=player.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(sp.x(),sp.y(),sp.z());
        if ((bounds.enforce() && bounds.dimension().equals(sp.dimension()) && bounds.isOutside(sp.x(),sp.z()))
                || !targetLevel.getWorldBorder().isWithinBounds(body) || !targetLevel.noCollision(player,body)
                || !targetLevel.getBlockCollisions(player,body.move(0,-0.06,0)).iterator().hasNext()
                || net.minecraft.core.BlockPos.betweenClosedStream(body.inflate(0,0.05,0)).anyMatch(pos -> {
                    var state=targetLevel.getBlockState(pos);
                    return state.is(net.minecraft.tags.BlockTags.FIRE) || state.is(net.minecraft.world.level.block.Blocks.CACTUS)
                        || state.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK) || state.is(net.minecraft.world.level.block.Blocks.CAMPFIRE)
                        || state.is(net.minecraft.world.level.block.Blocks.SOUL_CAMPFIRE) || state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                        || state.getFluidState().is(FluidTags.LAVA);
                })) throw error("spawn_obstructed");
        return targetLevel;
    }

    public void finishTravel(ServerPlayer player,SpawnPoint sp) throws CommandSyntaxException {
        ServerLevel targetLevel=safeLevel(player,sp);
        if (player.isPassenger()) {
            player.stopRiding();
        }
        player.fallDistance = 0.0F;
        if (player instanceof net.minecraftforge.common.util.FakePlayer || player.connection == null) {
            if (player.serverLevel() == targetLevel) {
                player.moveTo(sp.x(), sp.y(), sp.z(), sp.yaw(), sp.pitch());
            } else {
                throw error("spawn_invalid");
            }
        } else {
            player.teleportTo(targetLevel, sp.x(), sp.y(), sp.z(), sp.yaw(), sp.pitch());
            if(player.serverLevel()!=targetLevel || player.distanceToSqr(sp.x(),sp.y(),sp.z())>0.01) throw error("spawn_invalid");
        }
        dev.zeorez.historicalnations.property.TerritoryNotifier.checkTransition(player, false);
    }

    private static boolean isHazardous(ServerLevel level, BlockPos feet, BlockPos head) {
        return level.getFluidState(feet).is(FluidTags.LAVA)
                || level.getFluidState(head).is(FluidTags.LAVA)
                || level.getFluidState(feet.below()).is(FluidTags.LAVA)
                || level.getBlockState(feet).isSuffocating(level, feet)
                || level.getBlockState(head).isSuffocating(level, head);
    }

    private static CommandSyntaxException error(String key) {
        return new SimpleCommandExceptionType(Component.translatable("historical_nations." + key)).create();
    }
}
