package dev.zeorez.historicalnations.agriculture;

import dev.zeorez.historicalnations.agriculture.FarmModels.FarmEnterprise;
import dev.zeorez.historicalnations.agriculture.FarmModels.FarmPermission;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Decoupled lifecycle & access bridge connecting HNC Property, OPaC, Territory, War, and Ideology systems
 * to the Agricultural Enterprise & Modifier subsystem.
 *
 * Guarantees immediate bonus removal & enterprise membership updates whenever a parcel changes type,
 * owner, town, nation, or is unclaimed/annexed.
 */
public final class AgricultureBridge {
    private AgricultureBridge() {}

    /**
     * Evaluates whether an authorized {@link FarmEnterprise} member may perform a permitted agricultural action
     * on a registered {@code FARM} parcel without bypassing OPaC or exposing non-agricultural blocks.
     *
     * Returns {@code Boolean.TRUE} to allow, or {@code null} to defer to standard ParcelProtection rules.
     */
    @Nullable
    public static Boolean evaluateFarmParcelAccess(
            ServerLevel level,
            WorldRegistry data,
            UUID townId,
            UUID parcelId,
            BlockPos pos,
            UUID actorId,
            String actionName,
            BlockState state
    ) {
        if (data == null || parcelId == null || actorId == null) return null;
        FarmEnterprise ent = data.agriculture.enterpriseForParcel(parcelId);
        if (ent == null || !ent.active) return null;
        // Enterprise members must belong to the same town or nation (or be explicitly listed)
        boolean isMember = ent.memberRoles.containsKey(actorId)
                || ((ent.type == FarmEnterpriseType.PRIVATE_FARM || ent.type == FarmEnterpriseType.COLLECTIVE_FARM)
                && actorId.equals(ent.ownerId));
        if (!isMember) return null;

        boolean isAgriBlock = isAgriculturalBlock(state);
        boolean isStorage = isEnterpriseStorage(ent, level, pos);

        return switch (actionName) {
            case "DESTROY" -> {
                if (isAgriBlock && ent.hasPermission(actorId, FarmPermission.HARVEST_CROPS)) yield Boolean.TRUE;
                yield null;
            }
            case "BUILD" -> {
                if (isAgriBlock && ent.hasPermission(actorId, FarmPermission.PLANT_CROPS)) yield Boolean.TRUE;
                yield null;
            }
            case "INTERACT", "ITEM_USE" -> {
                if (isStorage && ent.hasPermission(actorId, FarmPermission.ACCESS_STORAGE)) yield Boolean.TRUE;
                if (isAgriBlock && (ent.hasPermission(actorId, FarmPermission.PLANT_CROPS)
                        || ent.hasPermission(actorId, FarmPermission.HARVEST_CROPS))) yield Boolean.TRUE;
                if (ent.hasPermission(actorId, FarmPermission.TEND_LIVESTOCK)
                        && (state.isAir() || state.getBlock() instanceof FenceGateBlock || state.getBlock() instanceof DoorBlock)) {
                    yield Boolean.TRUE;
                }
                yield null;
            }
            default -> null;
        };
    }

    /** True if the actor is an authorized member of any active FarmEnterprise in the given chunk (for OPaC chunk access). */
    public static boolean hasChunkFarmMembership(WorldRegistry data, Location loc, UUID actorId) {
        if (data == null || loc == null || actorId == null) return false;
        for (UUID eid : data.agriculture.enterprisesInChunk(loc)) {
            FarmEnterprise ent = data.agriculture.enterprise(eid);
            if (ent == null || !ent.active) continue;
            if (ent.memberRoles.containsKey(actorId) || actorId.equals(ent.ownerId)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAgriculturalBlock(BlockState state) {
        if (state == null) return false;
        Block b = state.getBlock();
        return b instanceof CropBlock
                || b instanceof StemBlock
                || b instanceof AttachedStemBlock
                || b instanceof SugarCaneBlock
                || b instanceof NetherWartBlock
                || b instanceof CocoaBlock
                || b instanceof SweetBerryBushBlock
                || b instanceof FarmBlock
                || state.is(Blocks.MELON)
                || state.is(Blocks.PUMPKIN)
                || state.is(Blocks.COMPOSTER)
                || dev.zeorez.historicalnations.compat.create.CreateCompat.isAllowedOnFarmParcel(state);
    }

    private static boolean isEnterpriseStorage(FarmEnterprise ent, ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        var dim = level.dimension().location();
        for (var link : ent.storages) {
            if (link.dimension().equals(dim) && link.pos().equals(pos)) {
                return true;
            }
        }
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof Container && ent.storages.isEmpty();
    }

    /** Called immediately whenever a plot/quarter changes type, owner, boundaries, or is deleted. */
    public static void onChunkPropertyChanged(@Nullable ServerLevel level, WorldRegistry data, Location loc) {
        if (data == null) return;
        revalidateAllAffected(level != null ? level.getServer() : null, data);
        AgricultureModifierEngine.invalidateAll();
    }

    /** Called immediately when a chunk is unclaimed or removed from a town. */
    public static void onChunkPropertyRemoved(WorldRegistry data, Location loc) {
        if (data == null) return;
        revalidateAllAffected(null, data);
        AgricultureModifierEngine.invalidateAll();
    }

    /** Called immediately when a player leaves/is kicked from a town and loses parcel ownership. */
    public static void onPlayerDepartedProperty(WorldRegistry data, UUID playerId) {
        if (data == null || playerId == null) return;
        for (FarmEnterprise ent : data.agriculture.allEnterprises()) {
            ent.pendingInvites.remove(playerId);
            if (ent.type == FarmEnterpriseType.PRIVATE_FARM && playerId.equals(ent.ownerId)) {
                // Player departed & PropertyBook revoked parcel ownership; revalidate will detach lost parcels safely
            }
        }
        revalidateAllAffected(null, data);
        AgricultureModifierEngine.invalidateAll();
    }

    /** Called immediately when a town joins, leaves, or changes nations (or nation is disbanded). */
    public static void onTownNationChanged(
            @Nullable MinecraftServer server,
            WorldRegistry data,
            UUID townId,
            @Nullable UUID oldNationId,
            @Nullable UUID newNationId
    ) {
        if (data == null || townId == null) return;
        for (FarmEnterprise ent : data.agriculture.enterprisesInTown(townId)) {
            ent.nationId = newNationId;
            if (ent.type == FarmEnterpriseType.STATE_FARM) {
                if (newNationId != null) {
                    ent.ownerId = newNationId;
                } else {
                    // Town became independent: preserve farm parcels under municipal administration
                    ent.type = FarmEnterpriseType.MUNICIPAL_FARM;
                    ent.ownerId = townId;
                }
            }
        }
        data.agriculture.rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
    }

    /**
     * Revalidates enterprise parcel membership & standalone ParcelFarmMeta after any property mutation:
     * - Removes any parcel that no longer exists, was converted away from FARM, or moved to a different town.
     * - Safely deactivates enterprises whose last FARM parcel was removed (never deleting history).
     * - Removes stale ParcelFarmMeta for parcels converted away from FARM.
     */
    public static void revalidateAllAffected(@Nullable MinecraftServer server, WorldRegistry data) {
        boolean changed = false;

        // 1. Prune stale standalone metadata on parcels that are no longer FARM or no longer exist
        List<UUID> staleMeta = new ArrayList<>();
        for (UUID pid : data.agriculture.parcelMeta.keySet()) {
            ParcelView pv = data.properties.parcelById(server, pid).orElse(null);
            if (pv == null || !"FARM".equals(pv.kind())) {
                staleMeta.add(pid);
            }
        }
        for (UUID pid : staleMeta) {
            data.agriculture.parcelMeta.remove(pid);
            changed = true;
        }

        // 2. Revalidate every enterprise's registered parcels & storages
        for (FarmEnterprise ent : data.agriculture.allEnterprises()) {
            UUID townNat = data.getTownNation(ent.townId).map(n -> n.id()).orElse(null);
            ent.nationId = townNat;

            List<UUID> removedParcels = new ArrayList<>();
            for (UUID pid : ent.parcelIds) {
                ParcelView pv = data.properties.parcelById(server, pid).orElse(null);
                if (pv == null || !"FARM".equals(pv.kind())) {
                    removedParcels.add(pid);
                    continue;
                }
                // If parcel was annexed to another town (and not a cross-town STATE_FARM in same nation), detach it!
                boolean sameTown = ent.townId.equals(pv.town());
                boolean sameNationStateFarm = ent.type == FarmEnterpriseType.STATE_FARM
                        && townNat != null
                        && townNat.equals(data.getTownNation(pv.town()).map(n -> n.id()).orElse(null));
                if (!sameTown && !sameNationStateFarm) {
                    removedParcels.add(pid);
                    continue;
                }
                // If a PRIVATE_FARM parcel was sold to another player who isn't the enterprise owner, detach it cleanly!
                if (ent.type == FarmEnterpriseType.PRIVATE_FARM && ent.ownerId != null
                        && pv.owner() != null && !ent.ownerId.equals(pv.owner())) {
                    removedParcels.add(pid);
                }
            }

            if (!removedParcels.isEmpty()) {
                removedParcels.forEach(ent.parcelIds::remove);
                ent.storages.removeIf(s -> s.parcelId() != null && removedParcels.contains(s.parcelId()));
                changed = true;
            }

            boolean shouldBeActive = !ent.parcelIds.isEmpty();
            if (ent.active != shouldBeActive) {
                ent.active = shouldBeActive;
                changed = true;
            }
        }

        if (changed) {
            data.agriculture.rebuildIndexes();
        }
    }
}
