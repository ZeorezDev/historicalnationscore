package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.property.PropertyModels.ParcelGovernance;
import dev.zeorez.historicalnations.property.PropertyModels.PlotFunctionConfig;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Decoupled bridge connecting {@link ParcelProtection}, {@link PropertyBook}, {@link WorldRegistry},
 * and {@code PopulationSites} to the Ownership, Rental, Allocation, and 13-Plot-Type functional systems.
 */
public final class PropertyBridge {
    private PropertyBridge() {}

    /**
     * Evaluates additional authorized parcel access granted by:
     * - Collective membership roles/permissions
     * - Active rental lease tenant permissions
     * - Post-expiry safe belonging-retrieval window (Container INTERACT ONLY, zero block breaking!)
     * - Active public housing / usage allocation
     * - Foreign Embassy diplomatic mission members
     * - Checked-in Inn guests (beds/doors)
     * - Configurable Wilds harvesting rules & permits
     *
     * Returns {@code Boolean.TRUE} to allow, {@code Boolean.FALSE} to explicitly veto, or {@code null}
     * to defer to standard {@link ParcelProtection} defaults.
     */
    @Nullable
    public static Boolean evaluatePropertyAccess(
            ServerLevel level,
            WorldRegistry data,
            UUID townId,
            Parcel parcel,
            BlockPos pos,
            UUID actorId,
            Parcel.Action action,
            BlockState state
    ) {
        if (data == null || parcel == null || actorId == null) return null;
        ParcelGovernance g = data.propertyMarket.peek(parcel.id);
        if (g == null) return null;

        long nowMs = System.currentTimeMillis();
        boolean construction = action == Parcel.Action.BUILD || action == Parcel.Action.DESTROY;

        // 1. WILDS configurable conservation & permit rules (may allow stone/ore or enforce permit!)
        if (parcel.kind == Parcel.Kind.WILDS && construction) {
            PlotFunctionConfig wc = g.functionConfig;
            boolean timber = state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) || state.is(BlockTags.SAPLINGS);
            boolean flora = state.is(BlockTags.FLOWERS) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.GRASS) || state.is(Blocks.TALL_GRASS);
            boolean stoneOre = state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.COAL_ORES)
                    || state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COPPER_ORES);
            boolean allowedMaterial = (timber && wc.wildsHarvestTimber)
                    || (flora && wc.wildsHarvestFlora)
                    || (stoneOre && wc.wildsHarvestStoneOre);
            if (!allowedMaterial) {
                return null; // fall through so owners/mayors can still manage, outsiders denied
            }
            if (wc.wildsPermitRequired && !wc.wildsPermits.contains(actorId)
                    && !actorId.equals(parcel.owner)
                    && !PropertyService.isTownOfficial(data, townId, actorId)) {
                return Boolean.FALSE;
            }
            if (allowedMaterial && (!wc.wildsPermitRequired || wc.wildsPermits.contains(actorId))) {
                return Boolean.TRUE;
            }
        }

        // 2. Collective ownership member permissions
        if (g.ownershipModel == OwnershipModel.COLLECTIVE && g.collective.isMember(actorId)) {
            if (matchesPerm(level, pos, action, state, p -> g.collective.hasPerm(actorId, p))) {
                return Boolean.TRUE;
            }
        }

        // 3. State ownership executive authority
        if (g.ownershipModel == OwnershipModel.STATE) {
            UUID natId = data.getTownNation(townId).map(n -> n.id()).orElse(null);
            if (PropertyService.isNationOfficial(data, natId, actorId)) {
                return Boolean.TRUE;
            }
        }

        // 4. Active Rental Contract (tenant permissions strictly scoped to contract!)
        if (g.activeRental != null && g.activeRental.isLiveLease() && actorId.equals(g.activeRental.tenantId)) {
            var perms = g.activeRental.tenantPerms;
            if (matchesPerm(level, pos, action, state, perms::contains)) {
                return Boolean.TRUE;
            }
        }

        // 5. Post-Expiry Belongings Retrieval Window (container INTERACT & doors ONLY — never build/destroy!)
        if (g.retrievalRental != null && g.retrievalRental.inRetrievalWindow(nowMs)
                && actorId.equals(g.retrievalRental.tenantId)
                && action == Parcel.Action.INTERACT) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof Container || state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock) {
                return Boolean.TRUE;
            }
        }

        // 6. Active Public Housing / Usage Allocation
        if (g.hasActiveAllocation(nowMs) && g.allocation != null && actorId.equals(g.allocation.recipientId)) {
            var perms = g.allocation.perms;
            if (matchesPerm(level, pos, action, state, perms::contains)) {
                return Boolean.TRUE;
            }
        }

        // 7. EMBASSY foreign diplomatic access
        if (parcel.kind == Parcel.Kind.EMBASSY && g.functionConfig.embassyNationId != null) {
            if (actorId.equals(g.functionConfig.ambassadorId)) {
                return Boolean.TRUE;
            }
            if (g.functionConfig.diplomaticAccessOpen && !construction
                    && data.isPlayerCitizenOfNation(actorId, g.functionConfig.embassyNationId)) {
                return Boolean.TRUE;
            }
        }

        // 8. INN checked-in guest access (beds & doors)
        if (parcel.kind == Parcel.Kind.INN && action == Parcel.Action.INTERACT
                && PlotFunctionService.isCheckedInInnGuest(g.functionConfig, actorId, nowMs)
                && (state.is(BlockTags.BEDS) || state.getBlock() instanceof DoorBlock)) {
            return Boolean.TRUE;
        }

        // 9. PUBLIC open-access toggle
        if (parcel.kind == Parcel.Kind.PUBLIC && !g.functionConfig.publicOpenAccess
                && !PropertyService.isTownOfficial(data, townId, actorId)
                && !actorId.equals(parcel.owner)) {
            return Boolean.FALSE;
        }

        return null;
    }

    private static boolean matchesPerm(
            ServerLevel level, BlockPos pos, Parcel.Action action, BlockState state,
            java.util.function.Predicate<PropertyPerm> has
    ) {
        return switch (action) {
            case BUILD -> has.test(PropertyPerm.BUILD);
            case DESTROY -> has.test(PropertyPerm.DESTROY);
            case ITEM_USE -> has.test(PropertyPerm.ITEM_USE);
            case INTERACT -> {
                BlockEntity be = level.getBlockEntity(pos);
                if (be instanceof Container) yield has.test(PropertyPerm.STORAGE) || has.test(PropertyPerm.INTERACT);
                yield has.test(PropertyPerm.INTERACT);
            }
        };
    }

    /** True if {@code actor} is authorized to designate a registered housing/inn bed inside {@code parcelId}. */
    public static boolean canDesignateBed(WorldRegistry data, UUID townId, UUID parcelId, @Nullable UUID parcelOwner, String parcelKind, UUID actor) {
        if (data == null || townId == null || parcelId == null || actor == null) return false;
        var town = data.getTownById(townId).orElse(null);
        if (town == null) return false;
        // Preserve original rule: owner (or town mayor if unowned)
        if (actor.equals(parcelOwner == null ? town.mayor() : parcelOwner)) return true;
        if (actor.equals(data.deputy(townId)) && parcelOwner == null) return true;
        ParcelGovernance g = data.propertyMarket.peek(parcelId);
        if (g == null) return false;
        if (g.ownershipModel == OwnershipModel.STATE) {
            UUID natId = data.getTownNation(townId).map(n -> n.id()).orElse(null);
            if (PropertyService.isNationOfficial(data, natId, actor)) return true;
        }
        if (g.ownershipModel == OwnershipModel.COLLECTIVE && g.collective.isManagerOrDirector(actor)) {
            return true;
        }
        if (g.hasActiveAllocation(System.currentTimeMillis()) && g.allocation != null
                && actor.equals(g.allocation.recipientId) && g.allocation.mode.isHousing()) {
            return true;
        }
        return false;
    }

    /** Arena PvP gate called by {@link ParcelProtection#combat}. Returns false to cancel PvP attack. */
    public static boolean allowsArenaCombat(WorldRegistry data, Parcel arenaParcel, UUID attackerId, UUID targetId) {
        return allowsArenaCombat(data, arenaParcel.id, attackerId, targetId);
    }

    public static boolean allowsArenaCombat(WorldRegistry data, UUID arenaParcelId, UUID attackerId, UUID targetId) {
        ParcelGovernance g = data.propertyMarket.peek(arenaParcelId);
        if (g == null) return true; // default Arena permits PvP
        PlotFunctionConfig ac = g.functionConfig;
        if (!ac.arenaPvpEnabled) return false;
        if (ac.arenaRequireOptIn) {
            return ac.arenaParticipants.contains(attackerId) && ac.arenaParticipants.contains(targetId);
        }
        return true;
    }

    // =========================================================================
    // RUNTIME EVENT HOOKS (SCHEDULER, ARENA NON-LETHAL / KEEP-INV, INN CHECK-IN)
    // =========================================================================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (server.overworld() == null) return;
        if (server.getTickCount() % 100 == 0) {
            PropertyService.tickRentals(server);
        }
    }

    /** Enforces Arena non-lethal duel mode so lethal blows knock out the loser at 1 HP with zero item loss. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onArenaDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker)) return;
        if (victim.getHealth() - event.getAmount() > 0.0F) return;
        var rp = PropertyService.resolveEffective(victim.server, victim.serverLevel().dimension().location(), victim.blockPosition());
        if (rp == null || rp.parcel.kind != Parcel.Kind.ARENA) return;
        if (!rp.gov.functionConfig.arenaNonLethalDuel) return;
        event.setCanceled(true);
        victim.setHealth(Math.max(2.0F, victim.getMaxHealth() * 0.25F));
        victim.displayClientMessage(Component.translatable("hn.property.msg.arena_defeated", attacker.getGameProfile().getName()), false);
        attacker.displayClientMessage(Component.translatable("hn.property.msg.arena_victory", victim.getGameProfile().getName()), false);
    }

    /** Preserves player inventory drops if a death occurs inside an Arena configured with keepInventory. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onArenaDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        var rp = PropertyService.resolveEffective(victim.server, victim.serverLevel().dimension().location(), victim.blockPosition());
        if (rp != null && rp.parcel.kind == Parcel.Kind.ARENA && rp.gov.functionConfig.arenaKeepInventory) {
            event.setCanceled(true);
        }
    }

    /** Handles paid INN bed check-in when a non-resident traveler right-clicks a bed in a fee-charging INN. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInnBedInteract(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockState state = level.getBlockState(event.getPos());
        if (!(state.getBlock() instanceof BedBlock)) return;
        var rp = PropertyService.resolveEffective(player.server, level.dimension().location(), event.getPos());
        if (rp == null || rp.parcel.kind != Parcel.Kind.INN) return;
        UUID pid = player.getUUID();
        if (pid.equals(rp.parcel.owner) || PropertyService.isTownOfficial(WorldRegistry.get(player.server), rp.townId, pid)) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (PlotFunctionService.isCheckedInInnGuest(rp.gov.functionConfig, pid, nowMs)) {
            return;
        }
        if (rp.gov.functionConfig.innLodgingFee > 0L) {
            try {
                PlotFunctionService.checkInInn(player.server, WorldRegistry.get(player.server), rp, pid);
                player.displayClientMessage(Component.translatable("hn.property.msg.inn_checked_in",
                        rp.parcel.name, rp.gov.functionConfig.innStayHours), true);
            } catch (RuntimeException ex) {
                event.setCanceled(true);
                player.displayClientMessage(Component.translatable("hn.property.msg.inn_payment_failed",
                        rp.gov.functionConfig.innLodgingFee, rp.gov.functionConfig.innCurrency), true);
            }
        }
    }

    // =========================================================================
    // LIFECYCLE INVALIDATION HOOKS
    // =========================================================================

    public static void onChunkPropertyRemoved(WorldRegistry data, Location loc, @Nullable PropertyBook.Plot removedPlot) {
        if (data == null) return;
        if (removedPlot != null) {
            data.propertyMarket.removeParcel(removedPlot.land.id);
            for (Parcel q : removedPlot.quarters) {
                data.propertyMarket.removeParcel(q.id);
            }
        }
        data.propertyMarket.markIndexDirty();
    }

    public static void onPlayerDeparted(WorldRegistry data, UUID playerId) {
        if (data == null || playerId == null) return;
        for (ParcelGovernance g : data.propertyMarket.allRecords()) {
            if (g.ownershipModel == OwnershipModel.PRIVATE && playerId.equals(g.institutionId)) {
                g.ownershipModel = OwnershipModel.MUNICIPAL;
                g.institutionId = null;
            }
            g.collective.members.remove(playerId);
            g.collective.customPerms.remove(playerId);
            g.collective.pendingInvites.remove(playerId);
            if (g.allocation != null && playerId.equals(g.allocation.recipientId)) {
                g.allocation.active = false;
            }
        }
        data.propertyMarket.markIndexDirty();
    }

    public static void onTerritoryAnnexed(WorldRegistry data, Location loc, UUID oldTownId, UUID newTownId) {
        if (data == null || loc == null) return;
        PropertyBook.Plot plot = data.properties.plots.get(loc);
        if (plot == null || plot.unreadable != null) return;
        UUID newNationId = data.getTownNation(newTownId).map(n -> n.id()).orElse(null);
        rebindAnnexedParcel(data, plot.land, newTownId, newNationId);
        for (Parcel q : plot.quarters) {
            rebindAnnexedParcel(data, q, newTownId, newNationId);
        }
        data.propertyMarket.markIndexDirty();
        PropertyPolicyEngine.invalidateAll();
    }

    private static void rebindAnnexedParcel(WorldRegistry data, Parcel p, UUID newTownId, @Nullable UUID newNationId) {
        ParcelGovernance g = data.propertyMarket.peek(p.id);
        if (g == null) return;
        if (g.ownershipModel == OwnershipModel.MUNICIPAL) {
            g.institutionId = newTownId;
        } else if (g.ownershipModel == OwnershipModel.STATE) {
            g.institutionId = newNationId != null ? newNationId : newTownId;
        }
        g.saleApproval = null;
        g.bumpRevision();
    }

    public static void onParcelTypeChanged(WorldRegistry data, Parcel p, UUID townId, Parcel.Kind oldKind, Parcel.Kind newKind) {
        if (data == null || p == null || oldKind == newKind) return;
        ParcelGovernance g = data.propertyMarket.peek(p.id);
        if (g == null) return;
        if (newKind == Parcel.Kind.JAIL) {
            p.price = null;
            g.rentalOffer.listed = false;
            if (g.ownershipModel == OwnershipModel.PRIVATE || g.ownershipModel == OwnershipModel.COLLECTIVE) {
                g.ownershipModel = OwnershipModel.MUNICIPAL;
                g.institutionId = townId;
            }
        }
        g.saleApproval = null;
        g.bumpRevision();
        data.propertyMarket.markIndexDirty();
    }
}
