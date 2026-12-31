package dev.zeorez.historicalnations.property;

import com.mojang.authlib.GameProfile;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.WorldBoundsEnforcer;
import dev.zeorez.historicalnations.war.WarModels.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.*;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.*;
import java.util.*;
import java.util.function.Predicate;
import static dev.zeorez.historicalnations.core.WorldRegistry.require;
import static dev.zeorez.historicalnations.property.PropertyCommands.msg;

/** Town jails and outlaws. Prisoners can only look, walk inside their jail plot and chat. Outlaws cannot enter the town. */
public final class Justice {
    private Justice() {}

    private static final int SEARCH_RADIUS = 96, SEARCH_CHUNKS = 24;
    /** Last position of each outlawed player outside the towns that banned them. */
    private static final Map<UUID, SpawnPoint> LAST_ALLOWED = new HashMap<>();

    // ---- Town administration ----

    /** Citizens can be jailed anywhere, even offline. Anyone else has to be caught on the town's land. */
    public static JusticeBook.Sentence jail(MinecraftServer server, UUID actor, GameProfile target, ServerPlayer online, int minutes, String reason) {
        var data = WorldRegistry.get(server);
        var book = data.justice;
        UUID id = target.getId();
        Town town = data.administration(actor);
        require(!id.equals(actor) && !id.equals(town.mayor())
                && (!id.equals(data.deputy(town.id())) || actor.equals(town.mayor())), "jail_official");
        require(!server.getPlayerList().isOp(target), "justice_operator");
        require(book.sentence(id) == null, "already_jailed");
        require(minutes >= 1 && minutes <= TerritoryConfig.JUSTICE_MAX_MINUTES.get(), "jail_time");
        require(reason.length() <= 128 && reason.chars().noneMatch(Character::isISOControl), "invalid_text");
        if (!data.getPlayerTown(id).map(t -> t.id().equals(town.id())).orElse(false)) {
            require(online != null, "jail_absent");
            var link = new TownTerritories(server).verified(TownTerritories.location(online));
            require(link != null && link.town().equals(town.id()), "jail_absent");
            require(!hostile(data, id, town.id(), false), "in_active_war");
        }
        Location jail = book.pickJail(town.id());
        require(jail != null, "jail_missing");
        var sentence = new JusticeBook.Sentence(town.id(), actor, reason.strip(), jail, minutes * 60_000L, System.currentTimeMillis());
        book.prisoners.put(id, sentence);
        data.politicalDataChanged();
        if (online != null) {
            online.closeContainer();
            online.stopUsingItem();
            online.sendSystemMessage(sentenceMessage(data, sentence));
            enforce(online);
        }
        return sentence;
    }

    /** Ends a sentence. An offline prisoner leaves the jail at the next login. A null actor is a server administrator. */
    public static void pardon(MinecraftServer server, UUID actor, UUID target, ServerPlayer online) {
        var data = WorldRegistry.get(server);
        var sentence = data.justice.sentence(target);
        require(sentence != null && (actor == null || sentence.town.equals(data.administration(actor).id())), "not_jailed");
        sentence.remaining = 0;
        data.politicalDataChanged();
        if (online != null) enforce(online);
    }

    public static void setCell(ServerPlayer player) {
        var data = WorldRegistry.get(player.server);
        Town town = data.administration(player.getUUID());
        var loc = TownTerritories.location(player);
        var link = new TownTerritories(player.server).verified(loc);
        require(link != null && link.town().equals(town.id()) && data.justice.isJail(loc), "jail_plot");
        markCell(player, data);
    }
    static void markCell(ServerPlayer player, WorldRegistry data) {
        data.justice.putCell(SpawnPoint.fromPlayer(player));
        data.politicalDataChanged();
    }

    public static Town outlaw(MinecraftServer server, UUID actor, GameProfile target, ServerPlayer online, boolean add) {
        var data = WorldRegistry.get(server);
        Town town = data.administration(actor);
        UUID id = target.getId();
        if (add) {
            require(!data.getPlayerTown(id).map(t -> t.id().equals(town.id())).orElse(false), "outlaw_citizen");
            require(!server.getPlayerList().isOp(target), "justice_operator");
            require(data.justice.addOutlaw(town.id(), id), "already_outlaw");
            data.withdrawInvitation(town.id(), id);
        } else require(data.justice.removeOutlaw(town.id(), id), "not_outlaw");
        data.politicalDataChanged();
        if (online != null) {
            online.sendSystemMessage(msg(add ? "outlaw_declared" : "outlaw_pardoned", town.name()));
            enforce(online);
        }
        return town;
    }

    // ---- Queries ----

    public static boolean isPrisoner(Entity entity) {
        if (!(entity instanceof ServerPlayer player) || player.server.overworld() == null || !player.server.isSameThread()) return false;
        return WorldRegistry.get(player.server).justice.sentence(player.getUUID()) != null;
    }
    /** Panels send actions without a command. Their handlers ask here first. */
    public static boolean refuse(ServerPlayer player) {
        if (!isPrisoner(player)) return false;
        player.displayClientMessage(msg("jail_denied"), true);
        return true;
    }
    /** Whether the town at this chunk currently keeps the player out. */
    public static boolean barred(ServerPlayer player, WorldRegistry data, Location loc) {
        var towns = data.justice.outlaws.get(player.getUUID());
        if (towns == null) return false;
        var link = data.territory(loc);
        return link != null && towns.contains(link.town()) && !player.hasPermissions(2)
                && (TerritoryConfig.JUSTICE_OUTLAWS_IN_WAR.get() || !hostile(data, player.getUUID(), link.town(), true));
    }
    private static WarSide side(WorldRegistry data, WarRecord war, UUID town) {
        if (town == null) return null;
        return war.independentDefenderTown && war.primaryDefenderId.equals(town) ? WarSide.DEFENDER
                : war.sideOfNation(data.getTownNation(town).map(Nation::id).orElse(null));
    }
    private static boolean hostile(WorldRegistry data, UUID player, UUID town, boolean fighting) {
        UUID home = data.getPlayerTown(player).map(Town::id).orElse(null);
        for (var war : data.wars.ongoingWars()) {
            if (fighting && war.state != WarState.ACTIVE) continue;
            var own = side(data, war, home);
            if (own != null && own.opposite() == side(data, war, town)) return true;
        }
        return false;
    }
    public static String time(long millis) {
        long s = (Math.max(0, millis) + 999) / 1000;
        return s >= 3600 ? "%d:%02d:%02d".formatted(s / 3600, s / 60 % 60, s % 60) : "%02d:%02d".formatted(s / 60, s % 60);
    }
    private static Component sentenceMessage(WorldRegistry data, JusticeBook.Sentence s) {
        String town = data.getTownById(s.town).map(Town::name).orElse("?");
        return s.reason.isEmpty() ? msg("jail_sentence", town, time(s.remaining)) : msg("jail_sentence_reason", town, time(s.remaining), s.reason);
    }

    // ---- Enforcement ----

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().overworld() == null) return;
        var server = event.getServer();
        var data = WorldRegistry.get(server);
        var book = data.justice;
        if (book.prisoners.isEmpty() && book.outlaws.isEmpty()) return;
        if (server.getTickCount() % 20 == 0 && !book.prisoners.isEmpty()) {
            book.elapse(System.currentTimeMillis(), TerritoryConfig.JUSTICE_OFFLINE_TIME.get(), id -> server.getPlayerList().getPlayer(id) != null);
            data.politicalDataChanged();
        }
        for (var player : List.copyOf(server.getPlayerList().getPlayers())) enforce(player);
    }

    /** Applies the sentence or ban at the player's current position. */
    public static void enforce(ServerPlayer player) {
        if (!player.isAlive() || !(player instanceof FakePlayer) && player.hasDisconnected()) return;
        var data = WorldRegistry.get(player.server);
        var book = data.justice;
        var sentence = book.sentence(player.getUUID());
        if (sentence == null) {
            keepOut(player, data);
            return;
        }
        var cell = book.cell(sentence.town, sentence.cell);
        if (cell == null) {
            sentence.cell = book.pickJail(sentence.town);
            cell = book.cell(sentence.town, sentence.cell);
        }
        if (cell == null || level(player.server, cell) == null || sentence.remaining <= 0) {
            release(player, data, sentence, cell == null ? "jail_closed" : "jail_released");
            return;
        }
        if (player.isPassenger()) player.stopRiding();
        if (!TownTerritories.location(player).equals(sentence.cell)) move(player, cell);
        if (player.server.getTickCount() % 20 == 0) player.displayClientMessage(msg("jail_remaining", time(sentence.remaining)), true);
    }

    private static void release(ServerPlayer player, WorldRegistry data, JusticeBook.Sentence sentence, String message) {
        data.justice.prisoners.remove(player.getUUID());
        data.politicalDataChanged();
        player.sendSystemMessage(msg(message));
        Predicate<Location> closed = loc -> barred(player, data, loc) || data.justice.isJail(loc);
        var spawn = data.townSpawn(sentence.town);
        var link = spawn == null ? null : data.territory(spawn.chunkLocation());
        boolean usable = link != null && link.town().equals(sentence.town) && level(player.server, spawn) != null
                && !closed.test(spawn.chunkLocation());
        move(player, usable ? spawn : outside(player.serverLevel(), player.blockPosition(), closed));
    }

    private static void keepOut(ServerPlayer player, WorldRegistry data) {
        if (!data.justice.outlaws.containsKey(player.getUUID())) {
            LAST_ALLOWED.remove(player.getUUID());
            return;
        }
        var here = TownTerritories.location(player);
        if (!barred(player, data, here)) {
            LAST_ALLOWED.put(player.getUUID(), SpawnPoint.fromPlayer(player));
            return;
        }
        String town = data.getTownById(data.territory(here).town()).map(Town::name).orElse("?");
        if (player.isPassenger()) player.stopRiding();
        var back = LAST_ALLOWED.get(player.getUUID());
        if (back == null || level(player.server, back) == null || barred(player, data, back.chunkLocation()))
            back = outside(player.serverLevel(), player.blockPosition(), loc -> barred(player, data, loc));
        move(player, back);
        player.displayClientMessage(msg("outlaw_entry", town), true);
    }

    private static ServerLevel level(MinecraftServer server, SpawnPoint point) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, point.dimension()));
    }
    private static void move(ServerPlayer player, SpawnPoint to) {
        var target = level(player.server, to);
        if (player.isPassenger()) player.stopRiding();
        if (player.isSleeping()) player.stopSleepInBed(true, true);
        player.setDeltaMovement(Vec3.ZERO);
        if (player instanceof FakePlayer || player.connection == null) player.moveTo(to.x(), to.y(), to.z(), to.yaw(), to.pitch());
        else player.teleportTo(target, to.x(), to.y(), to.z(), to.yaw(), to.pitch());
        player.resetFallDistance();
    }

    /** Nearest open surface outside the closed chunks. Roofed dimensions use the overworld spawn area. */
    private static SpawnPoint outside(ServerLevel from, BlockPos near, Predicate<Location> closed) {
        var overworld = from.getServer().overworld();
        var found = from.dimensionType().hasCeiling() ? null : surface(from, near, closed);
        if (found == null) found = surface(overworld, overworld.getSharedSpawnPos(), closed);
        if (found != null) return found;
        var spawn = overworld.getSharedSpawnPos();
        return new SpawnPoint(overworld.dimension().location(), spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0, 0);
    }
    private static SpawnPoint surface(ServerLevel level, BlockPos near, Predicate<Location> closed) {
        var dim = level.dimension().location();
        int cx = near.getX() >> 4, cz = near.getZ() >> 4, loaded = 0;
        for (int r = 0; r <= SEARCH_RADIUS; r++) for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz += Math.abs(dx) == r ? 1 : 2 * r) {
                int x = cx + dx, z = cz + dz;
                var center = new BlockPos((x << 4) + 8, 0, (z << 4) + 8);
                if (closed.test(new Location(dim, x, z)) || !level.getWorldBorder().isWithinBounds(center)
                        || !WorldBoundsEnforcer.isChunkInsideBounds(level.getServer(), dim, x, z)) continue;
                if (++loaded > SEARCH_CHUNKS) return null;
                level.getChunk(x, z);
                var feet = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, center);
                var ground = level.getBlockState(feet.below());
                if (feet.getY() <= level.getMinBuildHeight() || ground.getFluidState().is(FluidTags.LAVA)
                        || ground.is(Blocks.MAGMA_BLOCK) || ground.is(Blocks.CACTUS) || ground.is(Blocks.CAMPFIRE)) continue;
                return new SpawnPoint(dim, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 0);
            }
        return null;
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var data = WorldRegistry.get(player.server);
        var sentence = data.justice.sentence(player.getUUID());
        if (sentence != null && sentence.remaining > 0) player.sendSystemMessage(sentenceMessage(data, sentence));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_ALLOWED.remove(event.getEntity().getUUID());
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { LAST_ALLOWED.clear(); }

    // ---- Prisoner restrictions ----

    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void command(CommandEvent event) {
        if (event.getParseResults().getContext().getSource().getEntity() instanceof ServerPlayer player && isPrisoner(player)) {
            event.setCanceled(true);
            player.sendSystemMessage(msg("jail_denied"));
        }
    }
    private static void deny(Event event, Entity actor) {
        if (actor instanceof ServerPlayer player && refuse(player)) event.setCanceled(true);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void destroy(BlockEvent.BreakEvent e) { deny(e, e.getPlayer()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void place(BlockEvent.EntityPlaceEvent e) { deny(e, e.getEntity()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void bucket(FillBucketEvent e) { deny(e, e.getEntity()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void strike(AttackEntityEvent e) { deny(e, e.getEntity()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void hit(PlayerInteractEvent.LeftClickBlock e) { deny(e, e.getEntity()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void use(PlayerInteractEvent.RightClickBlock e) {
        deny(e, e.getEntity());
        if (e.isCanceled()) e.setCancellationResult(InteractionResult.FAIL);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void item(PlayerInteractEvent.RightClickItem e) {
        deny(e, e.getEntity());
        if (e.isCanceled()) e.setCancellationResult(InteractionResult.FAIL);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void entity(PlayerInteractEvent.EntityInteract e) { deny(e, e.getEntity()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void entityPart(PlayerInteractEvent.EntityInteractSpecific e) { deny(e, e.getEntity()); }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void mount(EntityMountEvent e) {
        if (e.isMounting()) deny(e, e.getEntityMounting());
    }
    /** Prisoners cannot eat or defend themselves, so nothing short of the void or /kill hurts them. */
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void damage(LivingAttackEvent e) {
        if (isPrisoner(e.getSource().getEntity())
                || isPrisoner(e.getEntity()) && !e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) e.setCanceled(true);
    }
}
