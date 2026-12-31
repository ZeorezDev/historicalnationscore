package dev.zeorez.historicalnations.integration;

import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import xaero.pac.common.claims.action.api.ClaimingAction;
import xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI;
import xaero.pac.common.claims.result.api.ClaimResult;
import xaero.pac.common.claims.tracker.api.IClaimsManagerListenerAPI;
import xaero.pac.common.event.api.v2.OPACServerAddonRegisterEvent;
import xaero.pac.common.server.ServerData;
import xaero.pac.common.server.claims.action.listener.api.IClaimActionListenerAPI;
import xaero.pac.common.server.claims.action.listener.override.api.ClaimActionPermissionOverride;
import xaero.pac.common.server.claims.action.listener.override.api.ClaimActionPermissionOverrideType;
import xaero.pac.common.server.claims.api.IServerClaimsManagerAPI;
import xaero.pac.common.server.claims.protection.override.api.*;
import xaero.pac.common.server.player.config.api.v2.IPlayerConfigAPI;
import xaero.pac.common.server.player.config.util.ServerPlayerConfigUtils;
import xaero.pac.common.server.player.data.api.ServerPlayerDataAPI;

import java.util.UUID;

/** OPAC calls these hooks from its existing protection and claim pipelines. */
public final class TerritoryHooks implements IClaimsManagerListenerAPI, IChunkAccessOverriderAPI, IClaimActionListenerAPI {
    private static final ChunkAccessOverride CITIZEN = new ChunkAccessOverride(ChunkAccessOverrideType.ALLOW);
    private static final ClaimActionPermissionOverride OCCUPIED = new ClaimActionPermissionOverride(
            ClaimActionPermissionOverrideType.FORBID, Component.translatable("historical_nations.land_occupied"));
    private static final ClaimActionPermissionOverride OUTSIDE_WORLD = new ClaimActionPermissionOverride(
            ClaimActionPermissionOverrideType.FORBID, Component.translatable("historical_nations.outside_world_bounds"));
    private static final ClaimActionPermissionOverride PERSONAL_CLAIM_LIMIT = new ClaimActionPermissionOverride(
            ClaimActionPermissionOverrideType.FORBID, ClaimResult.Type.CLAIM_LIMIT_REACHED.message);
    private static final ThreadLocal<Boolean> IN_ANNEXATION_TRANSFER = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> SCOPED_WAR_FLAG_ACCESS = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> IN_TOWN_CLAIM = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<UUID> FOUNDING_ACTOR = new ThreadLocal<>();
    private final MinecraftServer server;

    @FunctionalInterface
    public interface ThrowingAction<T, E extends Throwable> {
        T run() throws E;
    }

    public static <T, E extends Throwable> T runInTownClaim(ThrowingAction<T, E> task) throws E {
        boolean prev = Boolean.TRUE.equals(IN_TOWN_CLAIM.get());
        IN_TOWN_CLAIM.set(true);
        try {
            return task.run();
        } finally {
            IN_TOWN_CLAIM.set(prev);
        }
    }

    public static <T, E extends Throwable> T runInFoundingClaim(UUID actor, ThrowingAction<T, E> task) throws E {
        UUID prev = FOUNDING_ACTOR.get();
        FOUNDING_ACTOR.set(actor);
        try {
            return task.run();
        } finally {
            if (prev == null) FOUNDING_ACTOR.remove();
            else FOUNDING_ACTOR.set(prev);
        }
    }

    public static boolean isInFoundingClaim(UUID actor) {
        return actor != null && actor.equals(FOUNDING_ACTOR.get());
    }

    public static void runInAnnexationTransfer(Runnable task) {
        IN_ANNEXATION_TRANSFER.set(true);
        try {
            task.run();
        } finally {
            IN_ANNEXATION_TRANSFER.set(false);
        }
    }

    public static void setScopedWarFlagAccess(boolean allowed) {
        SCOPED_WAR_FLAG_ACCESS.set(allowed);
    }

    private TerritoryHooks(MinecraftServer server) { this.server = server; }

    public static void register(OPACServerAddonRegisterEvent event) {
        var context = event.getContext();
        var hooks = new TerritoryHooks(context.getServer());
        context.getClaimsManagerTrackerAPI().register(hooks);
        context.getChunkAccessOverriderManagerAPI().register(hooks);
        context.getClaimActionListenerManagerAPI().register(hooks);
    }

    @Override public String getName() { return "Historical Nations town territories"; }

    private static final UUID CREATE_FALLBACK_FAKE_PLAYER = UUID.fromString("9e2faded-cafe-4ec2-c314-dad129ae971d");

    @Override
    public ChunkAccessOverride overrideChunkAccess(ResourceLocation dim, int x, int z, IPlayerConfigAPI config,
            Entity entity, UUID accessor, MinecraftServer server, ChunkAccessOverride current) {
        if (dim == null || accessor == null || CREATE_FALLBACK_FAKE_PLAYER.equals(accessor)
                || config.getSubId() == null || !config.getSubId().startsWith("hn_")
                || !server.isSameThread() || current.getType() != ChunkAccessOverrideType.PASS) return current;
        if (entity instanceof ServerPlayer ep && !accessor.equals(ep.getUUID())) return current;
        var data = WorldRegistry.get(server);
        var loc = new Location(dim, x, z);
        var link = data.territory(loc);
        if (link == null || !link.owner().equals(config.getPlayerId()) || link.subIndex() != config.getSubIndex()
                || !TownTerritories.profileName(link.town()).equals(config.getSubId())
                || config.isBeingDeleted()) return current;

        if (Boolean.TRUE.equals(SCOPED_WAR_FLAG_ACCESS.get())) {
            var opac = ServerData.from(server);
            if (TownTerritories.matches(link, opac.getServerClaimsManager().get(dim, x, z))) {
                return CITIZEN;
            }
        }

        if (link.owner().equals(accessor)) return current;
        boolean citizen = data.getPlayerTown(accessor).map(t -> t.id().equals(link.town())).orElse(false);
        boolean factoryEmployee = !citizen && dev.zeorez.historicalnations.industry.IndustryBridge.delegate()
                .hasAnyChunkFactoryEmployment(server, data, loc, accessor);
        boolean farmMember = !citizen && !factoryEmployee
                && dev.zeorez.historicalnations.agriculture.AgricultureBridge.hasChunkFarmMembership(data, loc, accessor);
        if (!citizen && !factoryEmployee && !farmMember) return current;

        var opac = ServerData.from(server);
        if (!TownTerritories.matches(link, opac.getServerClaimsManager().get(dim, x, z))) return current;
        if (entity instanceof ServerPlayer player && !(player instanceof net.minecraftforge.common.util.FakePlayer)
                && ServerPlayerDataAPI.from(player).isClaimsNonallyMode()) return current;
        // ALLOW skips OPAC's usual full-access checks. Under quota pressure leave the
        // decision (including admin exceptions and cooldowns) entirely to OPAC.
        var configs = opac.getPlayerConfigManager();
        if (ServerPlayerConfigUtils.isOverEitherClaimingLimit(configs.getLoadedConfig(accessor), dim)
                || ServerPlayerConfigUtils.isOverEitherClaimingLimit(configs.getLoadedConfig(link.owner()), dim)) return current;
        return CITIZEN;
    }

    @Override
    public ClaimActionPermissionOverride overrideClaimingActionPermission(UUID actor, ResourceLocation dim,
            int x, int z, ClaimingAction action, IServerClaimsManagerAPI claims,
            ClaimActionPermissionOverride current, MinecraftServer server) {
        if (action == ClaimingAction.CLAIM
                && !dev.zeorez.historicalnations.map.WorldBoundsEnforcer.isChunkInsideBounds(server, dim, x, z)) {
            return OUTSIDE_WORLD;
        }
        var data = WorldRegistry.get(server);
        var link = data.territory(new Location(dim, x, z));
        if (link != null && !link.owner().equals(actor) && TownTerritories.matches(link, claims.get(dim, x, z)))
            return OCCUPIED;
        if (action == ClaimingAction.CLAIM && !Boolean.TRUE.equals(IN_TOWN_CLAIM.get())) {
            var existingClaim = claims.get(dim, x, z);
            boolean netNewClaim = existingClaim == null || !actor.equals(existingClaim.getPlayerId());
            int bonus = netNewClaim ? data.opacTownClaimBonus(actor) : 0;
            if (bonus > 0) {
                int fullLimit = claims.getPlayerFullClaimLimit(actor);
                if (fullLimit != Integer.MAX_VALUE) {
                    int personalLimit = Math.max(0, fullLimit - bonus);
                    int totalOpac = claims.hasPlayerInfo(actor) ? claims.getPlayerInfo(actor).getClaimCount() : 0;
                    int personalClaims = Math.max(0, totalOpac - data.ownedTerritoryCount(actor));
                    if (personalClaims >= personalLimit) {
                        return PERSONAL_CLAIM_LIMIT;
                    }
                }
            }
        }
        return current;
    }

    @Override
    public void onChunkChange(ResourceLocation dim, int x, int z, IPlayerChunkClaimAPI claim) {
        if (Boolean.TRUE.equals(IN_ANNEXATION_TRANSFER.get())) return;
        var pos = new Location(dim, x, z);
        var data = WorldRegistry.get(server);
        var link = data.territory(pos);
        if (link != null && !TownTerritories.matches(link, claim)) data.unlink(pos);
    }

    @Override public void onWholeRegionChange(ResourceLocation dim, int x, int z) {}
    @Override public void onDimensionChange(ResourceLocation dim) { new TownTerritories(server).reconcile(); }
    @Override public void handleSuccessfulClaimingAction(UUID actor, ResourceLocation dim, int x, int z,
            ClaimingAction action, IServerClaimsManagerAPI claims, MinecraftServer server) {}
}
