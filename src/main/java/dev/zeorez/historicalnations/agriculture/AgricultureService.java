package dev.zeorez.historicalnations.agriculture;

import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.api.EconomyApi;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.Banking;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.population.PopulationData;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Server-authoritative service managing Agricultural Enterprises, parcel classifications,
 * multi-plot registration, voluntary collective membership, NPC farmer assignment,
 * physical storage registration, and treasury-funded infrastructure/irrigation upgrades.
 *
 * Strictly enforces:
 * - No confiscation of private property (even upon ideology change!).
 * - No overlapping enterprise membership for the same FARM parcel.
 * - Underlying Parcel records are NEVER merged, deleted, or stripped of protections.
 * - Every upgrade consumes real currency (zero currency minting, zero free upgrades).
 */
public final class AgricultureService {
    private AgricultureService() {}

    public static void check(boolean condition, String msg) {
        if (!condition) throw new IllegalArgumentException(msg);
    }

    /** True if {@code actor} is an authorized town official (mayor or deputy). */
    public static boolean isTownOfficial(WorldRegistry data, UUID townId, UUID actor) {
        if (data == null || townId == null || actor == null) return false;
        Town town = data.getTownById(townId).orElse(null);
        if (town == null) return false;
        return actor.equals(town.mayor()) || actor.equals(data.deputy(townId));
    }

    /** True if {@code actor} is an authorized national executive/official of the town's nation. */
    public static boolean isNationalOfficial(WorldRegistry data, UUID townId, UUID actor) {
        if (data == null || townId == null || actor == null) return false;
        Nation nation = data.getTownNation(townId).orElse(null);
        if (nation == null) return false;
        return actor.equals(data.leader(nation));
    }

    /** True if {@code actor} has management authority over {@code ent} for a given permission. */
    public static boolean canManageEnterprise(WorldRegistry data, FarmEnterprise ent, UUID actor, boolean isAdmin, FarmPermission perm) {
        if (isAdmin) return true;
        if (data == null || ent == null || actor == null) return false;
        if (ent.type == FarmEnterpriseType.MUNICIPAL_FARM && isTownOfficial(data, ent.townId, actor)) return true;
        if (ent.type == FarmEnterpriseType.STATE_FARM && isNationalOfficial(data, ent.townId, actor)) return true;
        return ent.hasPermission(actor, perm);
    }

    /** Reclassifies a standalone FARM parcel (not inside a multi-plot enterprise) with strict ownership & consent checks. */
    public static ParcelFarmMeta classifyStandaloneParcel(
            MinecraftServer server,
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            ParcelView parcel,
            FarmEnterpriseType targetType
    ) {
        check(parcel != null && "FARM".equals(parcel.kind()), "Target parcel must be a registered FARM plot or FARM quarter.");
        check(targetType != null, "Invalid agricultural enterprise type.");
        check(data.agriculture.enterpriseForParcel(parcel.id()) == null,
                "This FARM parcel belongs to an enterprise. Change the enterprise type in Farm Management instead.");

        validateClassificationAuthority(data, actor, isAdmin, parcel, targetType);

        ParcelFarmMeta meta = new ParcelFarmMeta(parcel.id(), targetType);
        meta.classifiedAtMs = System.currentTimeMillis();
        meta.classifiedBy = actor;
        meta.migratedDefault = false;
        data.agriculture.parcelMeta.put(parcel.id(), meta);
        var pg = data.propertyMarket.getOrCreate(parcel.id(), parcel.owner(), parcel.town(), "FARM");
        pg.ownershipModel = dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel.fromFarmEnterpriseType(targetType);
        data.propertyMarket.markIndexDirty();
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
        return meta;
    }

    private static void validateClassificationAuthority(
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            ParcelView parcel,
            FarmEnterpriseType targetType
    ) {
        if (isAdmin) return;
        UUID owner = parcel.owner();
        boolean isOwner = owner != null && owner.equals(actor);
        boolean isTownOff = isTownOfficial(data, parcel.town(), actor);
        boolean isNatOff = isNationalOfficial(data, parcel.town(), actor);
        Nation nation = data.getTownNation(parcel.town()).orElse(null);

        switch (targetType) {
            case PRIVATE_FARM -> {
                if (owner != null) {
                    check(isOwner, "Only the legal property owner may manage this private farm.");
                } else {
                    check(isTownOff, "Only the town mayor/deputy or parcel owner may classify an unowned FARM parcel.");
                }
            }
            case MUNICIPAL_FARM -> {
                check(owner == null, "Cannot convert a privately owned FARM plot into a Municipal Farm without owner release.");
                check(isTownOff, "Only the town mayor or deputy may establish a Municipal Farm.");
            }
            case STATE_FARM -> {
                check(nation != null, "State Farms require the town to belong to a nation.");
                check(owner == null, "Cannot confiscate a privately owned FARM plot for a State Farm.");
                check(isNatOff || isTownOff, "Only national leadership or authorized town leadership may establish a State Farm.");
            }
            case COLLECTIVE_FARM -> {
                if (owner != null) {
                    check(isOwner, "Only the legal property owner may voluntarily dedicate their FARM plot to a Collective Farm.");
                } else {
                    check(isTownOff || isNatOff, "Only town or national officials may establish a public Collective Farm on municipal land.");
                }
            }
        }
    }

    /** Creates a new multi-plot Agricultural Enterprise anchored on an existing registered FARM plot or FARM quarter. */
    public static FarmEnterprise createEnterprise(
            MinecraftServer server,
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            String rawName,
            FarmEnterpriseType type,
            ParcelView initialParcel
    ) {
        check(initialParcel != null && "FARM".equals(initialParcel.kind()),
                "An agricultural enterprise must be created inside a registered FARM plot or FARM quarter.");
        check(type != null, "Invalid enterprise type.");
        String name = cleanName(rawName);
        check(data.agriculture.enterpriseForParcel(initialParcel.id()) == null,
                "This FARM parcel is already registered to an existing agricultural enterprise.");

        validateClassificationAuthority(data, actor, isAdmin, initialParcel, type);

        if (!isAdmin && (type == FarmEnterpriseType.PRIVATE_FARM || type == FarmEnterpriseType.COLLECTIVE_FARM)) {
            long ownedCount = data.agriculture.allEnterprises().stream()
                    .filter(e -> e.active && actor.equals(e.ownerId)).count();
            check(ownedCount < AgricultureConfig.maxEnterprisesPerPlayer(),
                    "You have reached the maximum number of agricultural enterprises (" + AgricultureConfig.maxEnterprisesPerPlayer() + ").");
        }

        Town town = data.getTownById(initialParcel.town()).orElse(null);
        check(town != null, "Parent town not found.");
        Nation nation = data.getTownNation(town.id()).orElse(null);

        FarmEnterprise ent = new FarmEnterprise();
        ent.id = UUID.randomUUID();
        ent.name = name;
        ent.type = type;
        ent.townId = town.id();
        ent.nationId = nation == null ? null : nation.id();
        ent.ownerId = switch (type) {
            case PRIVATE_FARM -> initialParcel.owner() != null ? initialParcel.owner() : actor;
            case MUNICIPAL_FARM -> town.id();
            case STATE_FARM -> nation != null ? nation.id() : town.id();
            case COLLECTIVE_FARM -> actor;
        };
        ent.createdAtMs = System.currentTimeMillis();
        ent.createdHistSec = data.chronicle.calendar().currentEpochSeconds();
        ent.parcelIds.add(initialParcel.id());
        ent.memberRoles.put(actor, type == FarmEnterpriseType.PRIVATE_FARM ? FarmRole.OWNER : FarmRole.DIRECTOR);
        if (initialParcel.owner() != null && !initialParcel.owner().equals(actor)) {
            ent.memberRoles.put(initialParcel.owner(), FarmRole.OWNER);
        }

        data.agriculture.enterprises.put(ent.id, ent);
        data.agriculture.parcelMeta.remove(initialParcel.id());
        var pg = data.propertyMarket.getOrCreate(initialParcel.id(), initialParcel.owner(), initialParcel.town(), "FARM");
        pg.ownershipModel = dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel.fromFarmEnterpriseType(type);
        pg.institutionId = ent.ownerId;
        data.propertyMarket.markIndexDirty();
        data.agriculture.rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
        return ent;
    }

    /** Registers an additional adjacent FARM plot/quarter into an existing multi-plot enterprise without merging parcels. */
    public static void addParcelToEnterprise(
            MinecraftServer server,
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            UUID enterpriseId,
            ParcelView parcel
    ) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_LAND),
                "You do not have Land Management permission for this agricultural enterprise.");
        check(parcel != null && "FARM".equals(parcel.kind()),
                "Only registered FARM plots and FARM quarters may be added to an agricultural enterprise.");
        check(!ent.parcelIds.contains(parcel.id()), "This FARM parcel is already registered to this enterprise.");
        check(data.agriculture.enterpriseForParcel(parcel.id()) == null,
                "This FARM parcel already belongs to another agricultural enterprise.");
        check(ent.parcelIds.size() < AgricultureConfig.maxParcelsPerEnterprise(),
                "Enterprise parcel limit reached (" + AgricultureConfig.maxParcelsPerEnterprise() + ").");

        // Same-town (or same-nation for STATE_FARM) check
        UUID parcelNation = data.getTownNation(parcel.town()).map(Nation::id).orElse(null);
        boolean sameTown = ent.townId.equals(parcel.town());
        boolean sameNationState = ent.type == FarmEnterpriseType.STATE_FARM && ent.nationId != null && ent.nationId.equals(parcelNation);
        check(sameTown || sameNationState, "Parcels must belong to the same town (or same nation for State Farms).");

        // Validate ownership & consent so no player's private land can be annexed into someone else's farm!
        if (!isAdmin) {
            if (parcel.owner() != null) {
                if (ent.type == FarmEnterpriseType.MUNICIPAL_FARM || ent.type == FarmEnterpriseType.STATE_FARM) {
                    throw new IllegalArgumentException("Cannot add a privately owned FARM parcel to a public Municipal/State Farm.");
                }
                if (ent.type == FarmEnterpriseType.PRIVATE_FARM) {
                    check(parcel.owner().equals(ent.ownerId) || parcel.owner().equals(actor),
                            "Only the legal owner of that FARM parcel may register it to a Private Farm.");
                }
                if (ent.type == FarmEnterpriseType.COLLECTIVE_FARM) {
                    check(parcel.owner().equals(actor) || ent.memberRoles.containsKey(parcel.owner()),
                            "Private FARM parcels may only join a Collective Farm with their legal owner's voluntary membership.");
                }
            } else {
                if (ent.type == FarmEnterpriseType.PRIVATE_FARM) {
                    check(isTownOfficial(data, parcel.town(), actor),
                            "Unowned municipal FARM plots require mayor authorization or plot purchase before private registration.");
                }
            }
        }

        // Adjacency check against existing enterprise parcels (when configured)
        if (AgricultureConfig.requireAdjacentParcels() && !ent.parcelIds.isEmpty()) {
            boolean adjacent = false;
            for (UUID existingId : ent.parcelIds) {
                ParcelView ex = data.properties.parcelById(server, existingId).orElse(null);
                if (ex == null) continue;
                if (!ex.dimension().equals(parcel.dimension())) continue;
                int dx = Math.abs(ex.chunkX() - parcel.chunkX());
                int dz = Math.abs(ex.chunkZ() - parcel.chunkZ());
                if (dx <= 1 && dz <= 1) {
                    adjacent = true;
                    break;
                }
            }
            check(adjacent, "New FARM parcel must be adjacent to an existing parcel of this enterprise.");
        }

        ent.parcelIds.add(parcel.id());
        data.agriculture.parcelMeta.remove(parcel.id());
        data.agriculture.rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
    }

    public static void removeParcelFromEnterprise(
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            UUID enterpriseId,
            UUID parcelId
    ) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_LAND),
                "You do not have Land Management permission for this enterprise.");
        check(ent.parcelIds.contains(parcelId), "Parcel is not registered to this enterprise.");
        check(ent.parcelIds.size() > 1, "An enterprise must keep at least one FARM parcel (use Delete Enterprise instead).");

        ent.parcelIds.remove(parcelId);
        ent.storages.removeIf(s -> parcelId.equals(s.parcelId()));
        data.agriculture.rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
    }

    public static void renameEnterprise(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, String newName) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_SETTINGS),
                "You do not have Settings permission for this enterprise.");
        ent.name = cleanName(newName);
        data.setDirty();
    }

    public static void changeEnterpriseType(
            MinecraftServer server,
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            UUID enterpriseId,
            FarmEnterpriseType nextType
    ) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(nextType != null, "Invalid enterprise type.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_SETTINGS),
                "You do not have Settings permission for this enterprise.");

        // Validate every parcel in enterprise against the target type (prevent private confiscation!)
        for (UUID pid : ent.parcelIds) {
            ParcelView pv = data.properties.parcelById(server, pid).orElse(null);
            if (pv != null) {
                validateClassificationAuthority(data, actor, isAdmin, pv, nextType);
            }
        }
        ent.type = nextType;
        Nation nation = data.getTownNation(ent.townId).orElse(null);
        ent.nationId = nation == null ? null : nation.id();
        ent.ownerId = switch (nextType) {
            case MUNICIPAL_FARM -> ent.townId;
            case STATE_FARM -> nation != null ? nation.id() : ent.townId;
            case PRIVATE_FARM, COLLECTIVE_FARM -> actor;
        };
        data.agriculture.rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
    }

    public static void inviteMember(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, UUID targetPlayer) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_MEMBERS),
                "You do not have Member Management permission.");
        check(targetPlayer != null, "Invalid target player.");
        check(!ent.memberRoles.containsKey(targetPlayer), "Player is already a member of this enterprise.");

        if (ent.type == FarmEnterpriseType.COLLECTIVE_FARM && AgricultureConfig.requireCollectiveConsent() && !isAdmin) {
            ent.pendingInvites.add(targetPlayer);
        } else {
            ent.memberRoles.put(targetPlayer, FarmRole.WORKER);
        }
        data.setDirty();
    }

    public static void acceptInvite(WorldRegistry data, UUID actor, UUID enterpriseId) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(ent.pendingInvites.remove(actor), "You do not have a pending invitation to this agricultural enterprise.");
        ent.memberRoles.put(actor, FarmRole.MEMBER);
        data.setDirty();
    }

    public static void removeMember(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, UUID targetPlayer) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        boolean selfLeave = actor.equals(targetPlayer);
        check(selfLeave || canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_MEMBERS),
                "You do not have Member Management permission.");
        check(!targetPlayer.equals(ent.ownerId) || ent.type == FarmEnterpriseType.MUNICIPAL_FARM || ent.type == FarmEnterpriseType.STATE_FARM,
                "Cannot remove the legal owner of this enterprise.");
        ent.memberRoles.remove(targetPlayer);
        ent.customPermissions.remove(targetPlayer);
        ent.pendingInvites.remove(targetPlayer);
        data.setDirty();
    }

    public static void setMemberRole(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, UUID targetPlayer, FarmRole role) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(role != null, "Invalid role.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_MEMBERS),
                "You do not have Member Management permission.");
        check(ent.memberRoles.containsKey(targetPlayer), "Player is not a member of this enterprise.");
        ent.memberRoles.put(targetPlayer, role);
        ent.customPermissions.remove(targetPlayer);
        data.setDirty();
    }

    public static void toggleMemberPermission(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, UUID targetPlayer, FarmPermission perm) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(perm != null, "Invalid permission.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_MEMBERS),
                "You do not have Member Management permission.");
        check(ent.memberRoles.containsKey(targetPlayer), "Player is not a member of this enterprise.");
        Set<FarmPermission> set = ent.customPermissions.computeIfAbsent(targetPlayer, k -> {
            FarmRole r = ent.memberRoles.getOrDefault(k, FarmRole.WORKER);
            return EnumSet.copyOf(r.defaults);
        });
        if (!set.remove(perm)) set.add(perm);
        data.setDirty();
    }

    /** Assigns an existing town NPC worker (reusing PopulationData.Citizen UUID — zero duplicate citizens!). */
    public static void assignNpcWorker(MinecraftServer server, WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, UUID citizenId) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.ASSIGN_WORKERS),
                "You do not have Workforce Management permission.");
        PopulationData pop = PopulationData.get(server);
        var citizen = pop.workerSnapshot(citizenId);
        check(citizen != null && citizen.livingWorker(), "Only living employed NPC workers may be assigned to a farm enterprise.");
        check(ent.townId.equals(citizen.town()), "NPC worker must be a citizen of the enterprise's parent town.");
        FarmEnterprise other = data.agriculture.enterpriseForWorker(citizenId);
        check(other == null || other.id.equals(ent.id), "This NPC worker is already assigned to another farm enterprise.");

        ent.assignedWorkers.add(citizenId);
        data.agriculture.rebuildIndexes();
        data.setDirty();
    }

    public static void unassignNpcWorker(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, UUID citizenId) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.ASSIGN_WORKERS),
                "You do not have Workforce Management permission.");
        check(ent.assignedWorkers.remove(citizenId), "Worker is not assigned to this enterprise.");
        data.agriculture.rebuildIndexes();
        data.setDirty();
    }

    /** Registers a physical container block inside one of the enterprise's FARM parcels as agricultural storage. */
    public static void registerStorage(
            ServerLevel level,
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            UUID enterpriseId,
            BlockPos pos,
            String label,
            boolean municipalDepotSupply
    ) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.ACCESS_STORAGE),
                "You do not have Storage Management permission.");
        BlockEntity be = level.getBlockEntity(pos);
        check(be instanceof Container, "Target block must be a physical container (chest, barrel, etc.).");
        ParcelView pv = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos).orElse(null);
        check(pv != null && ent.parcelIds.contains(pv.id()),
                "Storage container must be placed inside one of this enterprise's registered FARM parcels.");
        var dim = level.dimension().location();
        for (StorageLink s : ent.storages) {
            check(!(s.dimension().equals(dim) && s.pos().equals(pos)), "This storage container is already registered.");
        }
        int baseCap = 12;
        double capMult = ent.type.isPublicOrCollective()
                ? AgricultureModifierEngine.municipalFoodStorageCapacityMultiplier(data, ent.townId)
                : 1.0;
        int maxStorages = Math.max(baseCap, (int) Math.round(baseCap * capMult));
        check(ent.storages.size() < maxStorages, "Enterprise storage registration limit reached (" + maxStorages + ").");

        String cleanLabel = (label == null || label.isBlank()) ? ("Storage " + (ent.storages.size() + 1)) : cleanName(label);
        ent.storages.add(new StorageLink(dim, pos.immutable(), pv.id(), cleanLabel,
                municipalDepotSupply && ent.type.isPublicOrCollective(), System.currentTimeMillis()));
        data.setDirty();
    }

    public static void removeStorage(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId, BlockPos pos) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.ACCESS_STORAGE),
                "You do not have Storage Management permission.");
        boolean removed = ent.storages.removeIf(s -> s.pos().equals(pos));
        check(removed, "Registered storage not found at that position.");
        data.setDirty();
    }

    /**
     * Purchases an enterprise Infrastructure or Irrigation upgrade by deducting REAL funds from the owner/town/nation treasury
     * (scaled by agriculturalInfrastructureCost / irrigationInfrastructureCost modifiers — zero minting!).
     */
    public static long upgradeEnterprise(
            MinecraftServer server,
            WorldRegistry data,
            UUID actor,
            boolean isAdmin,
            UUID enterpriseId,
            boolean irrigation
    ) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null && ent.active, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_SETTINGS),
                "You do not have Settings permission to fund upgrades.");

        int currentLv = irrigation ? ent.irrigationLevel : ent.infrastructureLevel;
        int maxLv = irrigation ? AgricultureConfig.maxIrrigationLevel() : AgricultureConfig.maxInfrastructureLevel();
        check(currentLv < maxLv, (irrigation ? "Irrigation" : "Infrastructure") + " is already at maximum level (" + maxLv + ").");

        // Resolve modifiers from first registered parcel
        UUID firstParcel = ent.parcelIds.iterator().next();
        ParcelView pv = data.properties.parcelById(server, firstParcel).orElse(null);
        var profile = pv != null
                ? AgricultureModifierEngine.resolveForVerifiedFarmParcel(data, pv)
                : AgricultureModifierEngine.NationalFarmProfile.ineligible("missing", null);

        long baseCost = (irrigation ? AgricultureConfig.irrigationBaseCost() : AgricultureConfig.infrastructureBaseCost())
                * (currentLv + 1L);
        double costMult = irrigation ? profile.irrigationCostMultiplier() : profile.infraCostMultiplier();
        long finalCost = Math.max(10L, Math.round(baseCost * costMult));

        // Deduct real currency via Banking/WorldRegistry without minting!
        Banking banking = Banking.get(server);
        if (ent.type == FarmEnterpriseType.STATE_FARM && ent.nationId != null) {
            String natCur = data.officialNationCurrency(ent.nationId);
            long bal = data.nationTreasuryBalance(ent.nationId, natCur);
            check(bal >= finalCost, "Insufficient Nation Treasury funds (" + bal + " / " + finalCost + " " + natCur + ").");
            data.transferFunds(WorldRegistry.AccountKind.NATION, ent.nationId,
                    WorldRegistry.AccountKind.TOWN, ent.townId, finalCost, natCur,
                    actor.toString(), irrigation ? "state_farm_irrigation_upgrade" : "state_farm_infra_upgrade");
        } else if (ent.type == FarmEnterpriseType.MUNICIPAL_FARM) {
            String townCur = data.officialTownCurrency(ent.townId);
            long bal = banking.getTownBalance(ent.townId, townCur);
            check(bal >= finalCost, "Insufficient Town Treasury funds (" + bal + " / " + finalCost + " " + townCur + ").");
            UUID sinkNation = ent.nationId;
            if (sinkNation != null) {
                data.transferFunds(WorldRegistry.AccountKind.TOWN, ent.townId,
                        WorldRegistry.AccountKind.NATION, sinkNation, finalCost, townCur,
                        actor.toString(), irrigation ? "municipal_farm_irrigation_upgrade" : "municipal_farm_infra_upgrade");
            } else {
                data.chargeTreasurySink(WorldRegistry.AccountKind.TOWN, ent.townId, finalCost, townCur, actor.toString(),
                        irrigation ? "municipal_farm_irrigation_upgrade" : "municipal_farm_infra_upgrade");
            }
        } else {
            // PRIVATE_FARM or COLLECTIVE_FARM: paid from actor's account into parent town treasury (real circulation!)
            String payCur = data.officialTownCurrency(ent.townId);
            long bal = banking.getBalance(actor, payCur);
            check(bal >= finalCost, "Insufficient personal funds (" + bal + " / " + finalCost + " " + payCur + ").");
            data.transferFunds(WorldRegistry.AccountKind.PLAYER, actor,
                    WorldRegistry.AccountKind.TOWN, ent.townId, finalCost, payCur,
                    actor.toString(), irrigation ? "farm_irrigation_upgrade" : "farm_infra_upgrade");
        }

        if (irrigation) ent.irrigationLevel = currentLv + 1;
        else ent.infrastructureLevel = currentLv + 1;
        ent.totalInfrastructureSpent += finalCost;

        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
        return finalCost;
    }

    public static void deleteEnterprise(WorldRegistry data, UUID actor, boolean isAdmin, UUID enterpriseId) {
        FarmEnterprise ent = data.agriculture.enterprise(enterpriseId);
        check(ent != null, "Agricultural enterprise not found.");
        check(canManageEnterprise(data, ent, actor, isAdmin, FarmPermission.MANAGE_SETTINGS),
                "You do not have permission to dissolve this agricultural enterprise.");
        // Underlying FARM parcels are NEVER deleted or modified!
        data.agriculture.enterprises.remove(enterpriseId);
        data.agriculture.rebuildIndexes();
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
    }

    public static String cleanName(String raw) {
        check(raw != null, "Name cannot be empty.");
        String s = raw.strip();
        check(!s.isEmpty() && s.length() <= 48 && s.chars().noneMatch(Character::isISOControl),
                "Name must be 1–48 valid characters.");
        return s;
    }
}
