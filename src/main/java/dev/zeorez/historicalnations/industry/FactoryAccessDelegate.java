package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Factory;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Ownership;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Permission;
import dev.zeorez.historicalnations.property.PropertyBook;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Connects FactoryRegistry to IndustryBridge so Factory employment permissions,
 * occupation/suspension enforcement, linked Player Chest Shop restocking, and
 * property/sovereignty lifecycle revalidation operate dynamically in real time.
 */
public final class FactoryAccessDelegate implements IndustryBridge.Delegate {
    private static final FactoryAccessDelegate INSTANCE = new FactoryAccessDelegate();

    private FactoryAccessDelegate() {}

    public static void install() {
        IndustryBridge.setDelegate(INSTANCE);
    }

    @Override
    @Nullable
    public Boolean evaluateFactoryParcelAccess(
            ServerLevel level,
            WorldRegistry data,
            UUID townId,
            UUID parcelId,
            BlockPos pos,
            UUID actorId,
            String action,
            BlockState state
    ) {
        if (!TerritoryConfig.INDUSTRY_FACTORIES_ENABLED.get()) return null;
        Factory f = data.industry.atParcelId(parcelId);
        if (f == null) return null;

        Optional<ParcelView> parcelOpt = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos);
        if (parcelOpt.isEmpty() || !parcelOpt.get().id().equals(parcelId)) {
            return null;
        }
        ParcelView parcel = parcelOpt.get();

        // Check if plot ownership/title changed since factory registration:
        // Do NOT block the new plot owner from their own plot, and do NOT grant old factory employees access!
        String currentTitle = parcel.owner() == null ? "municipal" : parcel.owner().toString();
        if (!currentTitle.equals(f.land.get(parcelId))) {
            return null;
        }

        // Check war occupation suspension setting
        if (TerritoryConfig.INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES.get()) {
            Location loc = new Location(level.dimension().location(), pos.getX() >> 4, pos.getZ() >> 4);
            if (data.wars.occupationAt(loc) != null) {
                return Boolean.FALSE;
            }
        }

        if (f.suspended || !f.valid(data, parcel)) {
            // Suspended factory halts employee operations; land owner may still break/remove blocks
            if (f.controls(data, actorId) && ("DESTROY".equals(action) || "BUILD".equals(action))) {
                return null;
            }
            return Boolean.FALSE;
        }

        // Check if actor is enemy belligerent
        if (isActorEnemyOfTown(data, actorId, townId)) {
            return Boolean.FALSE;
        }

        // Factory controller (Private Owner / Municipal Mayor / State Leader)
        if (f.controls(data, actorId)) {
            return Boolean.TRUE;
        }

        // Check Factory staff role & granular permissions
        if (f.staff.containsKey(actorId) || (f.manager != null && f.manager.equals(actorId))) {
            if ("BUILD".equals(action) || "DESTROY".equals(action)) {
                return f.hasPermission(data, actorId, Permission.MODIFY_PRODUCTION_LINES) ? Boolean.TRUE : null;
            }
            if ("INTERACT".equals(action) || "ITEM_USE".equals(action)) {
                BlockEntity be = level.isLoaded(pos) ? level.getBlockEntity(pos) : null;
                boolean isStorage = be instanceof Container;
                if (isStorage) {
                    boolean canStock = f.hasPermission(data, actorId, Permission.ADD_STOCK)
                            || f.hasPermission(data, actorId, Permission.REMOVE_STOCK);
                    return canStock ? Boolean.TRUE : null;
                }
                boolean canOperate = f.hasPermission(data, actorId, Permission.OPERATE_MACHINES)
                        || f.hasPermission(data, actorId, Permission.CONFIGURE_MACHINES);
                return canOperate ? Boolean.TRUE : null;
            }
        }

        // Non-employees fall through to normal ParcelProtection (so independent /plot trust is preserved!)
        return null;
    }

    @Override
    public boolean hasAnyChunkFactoryEmployment(
            MinecraftServer server,
            WorldRegistry data,
            Location loc,
            UUID actorId
    ) {
        if (!TerritoryConfig.INDUSTRY_FACTORIES_ENABLED.get() || !TerritoryConfig.INDUSTRY_EMPLOYMENT_ENABLED.get()) {
            return false;
        }
        var link = data.territory(loc);
        if (link == null) return false;
        if (isActorEnemyOfTown(data, actorId, link.town())) return false;

        for (Factory f : data.industry.factories.values()) {
            if (f.suspended || !f.town.equals(link.town())) continue;
            if (!f.controls(data, actorId) && !f.staff.containsKey(actorId) && !actorId.equals(f.manager)) {
                continue;
            }
            for (UUID parcelId : f.land.keySet()) {
                Optional<ParcelView> pv = data.properties.parcelById(server, parcelId);
                if (pv.isPresent() && pv.get().dimension().equals(loc.dimension())
                        && pv.get().chunkX() == loc.x() && pv.get().chunkZ() == loc.z()
                        && f.valid(data, pv.get())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean isParcelRegisteredToFactory(WorldRegistry data, UUID parcelId) {
        return data.industry.atParcelId(parcelId) != null;
    }

    @Override
    public boolean hasLinkedFactoryShopRestock(WorldRegistry data, PlayerShop shop, UUID actorId) {
        if (shop == null || actorId == null) return false;
        for (Factory f : data.industry.factories.values()) {
            if (f.suspended || !f.linkedShops.contains(shop.shopId)) continue;
            if (f.controls(data, actorId) || f.hasPermission(data, actorId, Permission.ADD_STOCK)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onChunkPropertyChanged(@Nullable ServerLevel level, WorldRegistry data, Location loc) {
        if (level == null) return;
        MinecraftServer server = level.getServer();
        for (Factory f : data.industry.factories.values()) {
            boolean touchesChunk = false;
            boolean anyValid = false;
            for (UUID parcelId : f.land.keySet()) {
                Optional<ParcelView> pv = data.properties.parcelById(server, parcelId);
                if (pv.isPresent() && pv.get().dimension().equals(loc.dimension())
                        && pv.get().chunkX() == loc.x() && pv.get().chunkZ() == loc.z()) {
                    touchesChunk = true;
                }
                if (pv.isPresent() && f.landValid(data, pv.get())) {
                    anyValid = true;
                }
            }
            if (touchesChunk && !anyValid && !f.suspended) {
                f.suspended = true;
                f.suspendedReason = "land_changed";
                data.industry.setDirty();
            } else if (touchesChunk && anyValid && f.suspended && "land_changed".equals(f.suspendedReason)) {
                f.suspended = false;
                f.suspendedReason = "";
                data.industry.setDirty();
            }
        }
    }

    @Override
    public void onChunkPropertyRemoved(WorldRegistry data, Location loc) {
        for (Factory f : data.industry.factories.values()) {
            if (f.dimension.equals(loc.dimension().toString())
                    && f.anchorX == loc.x() && f.anchorZ == loc.z() && !f.suspended) {
                f.suspended = true;
                f.suspendedReason = "land_unclaimed";
                data.industry.setDirty();
            }
        }
    }

    @Override
    public void onPlayerDepartedProperty(WorldRegistry data, UUID playerId) {
        for (Factory f : data.industry.factories.values()) {
            if (f.ownership == Ownership.PRIVATE && f.owner.equals(playerId) && !f.suspended) {
                f.suspended = true;
                f.suspendedReason = "owner_departed";
                data.industry.setDirty();
            }
        }
    }

    @Override
    public void onTownNationChanged(
            @Nullable MinecraftServer server,
            WorldRegistry data,
            UUID townId,
            @Nullable UUID oldNationId,
            @Nullable UUID newNationId
    ) {
        // Stage 17: State factories must NOT silently transfer to a different nation;
        // Private & Municipal factories preserve ownership and update nation stats dynamically!
        for (Factory f : data.industry.factories.values()) {
            if (!f.town.equals(townId)) continue;
            if (f.ownership == Ownership.STATE && !f.owner.equals(newNationId)) {
                f.suspended = true;
                f.suspendedReason = "nation_changed";
                data.industry.setDirty();
            }
        }
    }

    private static boolean isActorEnemyOfTown(WorldRegistry data, UUID actorId, UUID targetTownId) {
        var actorTown = data.getPlayerTown(actorId).orElse(null);
        if (actorTown == null || actorTown.id().equals(targetTownId)) return false;
        UUID actorEntity = data.getTownNation(actorTown.id()).map(Nation::id).orElse(actorTown.id());
        UUID targetEntity = data.getTownNation(targetTownId).map(Nation::id).orElse(targetTownId);
        if (actorEntity.equals(targetEntity)) return false;
        return data.wars.findOngoingWarBetween(actorEntity, targetEntity, false).isPresent();
    }
}
