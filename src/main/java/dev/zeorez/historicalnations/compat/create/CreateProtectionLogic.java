package dev.zeorez.historicalnations.compat.create;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryApproval;
import dev.zeorez.historicalnations.industry.IndustryBridge;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.WorldBoundsEnforcer;
import dev.zeorez.historicalnations.property.ParcelProtection;
import dev.zeorez.historicalnations.property.PropertyBook;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.war.WarProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.registries.ForgeRegistries;
import xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI;
import xaero.pac.common.server.ServerData;
import xaero.pac.common.server.IServerData;
import xaero.pac.common.server.player.config.IPlayerConfig;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Authoritative server-side security and boundary engine for Create 6.0.8 automation,
 * moving contraptions, logistics, fluid networks, trains, and Player Chest Shops.
 */
public final class CreateProtectionLogic {
    public record TreeCutContext(ServerLevel level, BlockPos sourcePos, @Nullable UUID actorId) {}

    private static final ThreadLocal<UUID> CONTRAPTION_ASSEMBLING_ACTOR = new ThreadLocal<>();
    private static final ThreadLocal<TreeCutContext> ACTIVE_TREE_CUT = new ThreadLocal<>();
    private static final ThreadLocal<UUID> ACTIVE_SCHEMATICANNON_ACTOR = new ThreadLocal<>();
    private static final ThreadLocal<BlockEntity> ACTIVE_MECHANICAL_ARM = new ThreadLocal<>();
    private static final ThreadLocal<com.simibubi.create.content.kinetics.fan.IAirCurrentSource> ACTIVE_FAN_SOURCE = new ThreadLocal<>();

    /** Callback hook for v12.7.0 machine state telemetry (e.g. PERMISSION_DENIED / BLOCKED). */
    public interface MachineTelemetryHook {
        void onMachineBlocked(ServerLevel level, BlockPos pos, String stateCode, @Nullable String reasonKey);
        void onMachineOperated(ServerLevel level, BlockPos pos);
    }

    private static volatile MachineTelemetryHook telemetryHook = new MachineTelemetryHook() {
        @Override
        public void onMachineBlocked(ServerLevel level, BlockPos pos, String stateCode, @Nullable String reasonKey) {}

        @Override
        public void onMachineOperated(ServerLevel level, BlockPos pos) {}
    };

    private CreateProtectionLogic() {}

    public static void setTelemetryHook(MachineTelemetryHook hook) {
        telemetryHook = Objects.requireNonNull(hook);
    }

    public static MachineTelemetryHook telemetry() {
        return telemetryHook;
    }

    public static void pushContraptionAssembler(@Nullable UUID actorId) {
        CONTRAPTION_ASSEMBLING_ACTOR.set(actorId);
    }

    public static void popContraptionAssembler() {
        CONTRAPTION_ASSEMBLING_ACTOR.remove();
    }

    @Nullable
    public static UUID currentContraptionAssembler() {
        return CONTRAPTION_ASSEMBLING_ACTOR.get();
    }

    public static void pushTreeCutContext(ServerLevel level, BlockPos sourcePos, @Nullable UUID actorId) {
        ACTIVE_TREE_CUT.set(new TreeCutContext(level, sourcePos, actorId));
    }

    public static void popTreeCutContext() {
        ACTIVE_TREE_CUT.remove();
    }

    @Nullable
    public static TreeCutContext currentTreeCutContext() {
        return ACTIVE_TREE_CUT.get();
    }

    public static void pushSchematicannonActor(@Nullable UUID actorId) {
        ACTIVE_SCHEMATICANNON_ACTOR.set(actorId);
    }

    public static void popSchematicannonActor() {
        ACTIVE_SCHEMATICANNON_ACTOR.remove();
    }

    @Nullable
    public static UUID currentSchematicannonActor() {
        return ACTIVE_SCHEMATICANNON_ACTOR.get();
    }

    public static void pushMechanicalArm(@Nullable BlockEntity armBe) {
        ACTIVE_MECHANICAL_ARM.set(armBe);
    }

    public static void popMechanicalArm() {
        ACTIVE_MECHANICAL_ARM.remove();
    }

    @Nullable
    public static BlockEntity currentMechanicalArm() {
        return ACTIVE_MECHANICAL_ARM.get();
    }

    public static void pushFanSource(@Nullable com.simibubi.create.content.kinetics.fan.IAirCurrentSource source) {
        ACTIVE_FAN_SOURCE.set(source);
    }

    public static void popFanSource() {
        ACTIVE_FAN_SOURCE.remove();
    }

    @Nullable
    public static com.simibubi.create.content.kinetics.fan.IAirCurrentSource currentFanSource() {
        return ACTIVE_FAN_SOURCE.get();
    }

    @Nullable
    public static UUID resolveContraptionOwner(Level world, Contraption contraption) {
        if (contraption instanceof ContraptionOwnerAccess access) {
            UUID existing = access.hnc$getOwnerId();
            if (CreateMachineOwnership.isRealActor(existing)) {
                return existing;
            }
        }
        if (contraption instanceof CarriageContraption cc && cc.entity instanceof CarriageContraptionEntity cce) {
            var carriage = cce.getCarriage();
            if (carriage != null && carriage.train != null && CreateMachineOwnership.isRealActor(carriage.train.owner)) {
                if (contraption instanceof ContraptionOwnerAccess access) {
                    access.hnc$setOwnerId(carriage.train.owner);
                }
                return carriage.train.owner;
            }
        }
        UUID assembler = CONTRAPTION_ASSEMBLING_ACTOR.get();
        if (CreateMachineOwnership.isRealActor(assembler)) {
            if (contraption instanceof ContraptionOwnerAccess access) {
                access.hnc$setOwnerId(assembler);
            }
            return assembler;
        }
        return null;
    }

    public static boolean isProtectedSpecialBlock(ServerLevel level, WorldRegistry data, BlockPos pos, BlockState state) {
        ResourceLocation dim = level.dimension().location();
        if (data.shops.atChest(dim, pos) != null || data.shops.atSign(dim, pos) != null) {
            return true;
        }
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
            if (data.shops.atChest(dim, other) != null) {
                return true;
            }
        }
        if (data.wars.flagAtBlock(dim, pos) != null) {
            return true;
        }
        ResourceLocation blockKey = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return blockKey != null && HistoricalNations.ID.equals(blockKey.getNamespace());
    }

    /**
     * Evaluates whether actorId has permission for `action` ("BUILD", "DESTROY", "INTERACT", "ITEM_USE")
     * at the exact 3D coordinate `pos` across OPaC claims, HNC Towns, Plots, 3D Quarters, War Zones, and Shops.
     */
    public static boolean canActorPerformAt(
            ServerLevel level,
            BlockPos pos,
            @Nullable UUID actorId,
            String action,
            BlockState state
    ) {
        if (!level.getServer().isSameThread() || level.getServer().overworld() == null) {
            return false;
        }
        WorldRegistry data = WorldRegistry.get(level.getServer());

        if (("BUILD".equals(action) || "DESTROY".equals(action))) {
            if (isProtectedSpecialBlock(level, data, pos, state)) {
                return false;
            }
            if (WarProtection.isInsideAnyFlagNoBuildZone(data, level.dimension().location(), pos)) {
                return false;
            }
        } else if ("INTERACT".equals(action)) {
            ResourceLocation dim = level.dimension().location();
            if (data.shops.atChest(dim, pos) != null || data.shops.atSign(dim, pos) != null) {
                return false;
            }
        }

        boolean cacheableState = state == Blocks.STONE.defaultBlockState() || state.isAir();
        if (cacheableState) {
            Boolean cached = IndustryBridge.getCachedPermission(level, pos, actorId, action);
            if (cached != null) {
                return cached;
            }
        }

        boolean allowed = evaluateCorePermission(level, data, pos, actorId, action, state);
        if (cacheableState) {
            IndustryBridge.putCachedPermission(level, pos, actorId, action, allowed);
        }
        return allowed;
    }

    private static boolean evaluateCorePermission(
            ServerLevel level,
            WorldRegistry data,
            BlockPos pos,
            @Nullable UUID actorId,
            String action,
            BlockState state
    ) {
        ResourceLocation dim = level.dimension().location();
        if ("BUILD".equals(action) && !WorldBoundsEnforcer.isChunkInsideBounds(level.getServer(), dim, pos.getX() >> 4, pos.getZ() >> 4)) {
            return false;
        }

        Territory.Location loc = new Territory.Location(dim, pos.getX() >> 4, pos.getZ() >> 4);
        Territory verifiedTownLink = new TownTerritories(level.getServer()).verified(loc);

        if (verifiedTownLink != null) {
            if (!CreateMachineOwnership.isRealActor(actorId)) {
                return false;
            }
            UUID targetTownId = verifiedTownLink.town();

            // Enemy belligerent nations/towns can NEVER use Create automation to bypass town protections
            if (areActorAndTownAtWar(data, actorId, targetTownId)) {
                return false;
            }

            // Optional occupation suspension rule
            if (data.wars.occupationAt(loc) != null && TerritoryConfig.INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES.get()) {
                Optional<ParcelView> pv = PropertyBook.effectiveParcel(level.getServer(), dim, pos);
                if (pv.isPresent() && "INDUSTRIAL".equals(pv.get().type())) {
                    return false;
                }
            }

            return ParcelProtection.permitsActor(level, pos, actorId, action, state);
        }

        // Not an HNC town chunk: check OPaC personal/server claims
        var opac = ServerData.from(level.getServer());
        if (opac != null) {
            IPlayerChunkClaimAPI claim = opac.getServerClaimsManager().get(dim, loc.x(), loc.z());
            if (claim != null) {
                if (!CreateMachineOwnership.isRealActor(actorId)) {
                    return false;
                }
                if (actorId.equals(claim.getPlayerId())) {
                    return true;
                }
                return opac.getChunkProtection().hasChunkAccess(actorId, dim, loc.x(), loc.z());
            }
        }

        return true;
    }

    public static boolean areActorAndTownAtWar(WorldRegistry data, UUID actorId, UUID targetTownId) {
        Optional<dev.zeorez.historicalnations.api.Town> actorTown = data.getPlayerTown(actorId);
        if (actorTown.isEmpty()) return false;
        if (actorTown.get().id().equals(targetTownId)) return false;
        UUID actorEntity = data.getTownNation(actorTown.get().id()).map(Nation::id).orElse(actorTown.get().id());
        UUID targetEntity = data.getTownNation(targetTownId).map(Nation::id).orElse(targetTownId);
        if (actorEntity.equals(targetEntity)) return false;
        return data.wars.findOngoingWarBetween(actorEntity, targetEntity, false).isPresent();
    }

    private static boolean blockedByApproval(ServerLevel level, BlockPos pos, @Nullable BlockEntity machineBe) {
        if (!FactoryApproval.holdsPower(level, pos)) return false;
        // Callers such as the millstone guard cancel the tick that would normally stop the machine.
        if (machineBe instanceof PowerHoldAccess power) power.hnc$recheckPower();
        telemetryHook.onMachineBlocked(level, pos, "BLOCKED", FactoryApproval.HELD_KEY);
        return true;
    }

    /**
     * Validates stationary machine zone policy + source authority + target authority.
     */
    public static boolean canStationaryMachineAct(
            ServerLevel level,
            BlockPos machinePos,
            @Nullable BlockEntity machineBe,
            BlockPos targetPos,
            String targetAction,
            BlockState targetState,
            boolean checkIndustrialZone
    ) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return true;
        }
        BlockState machineState = machineBe != null ? machineBe.getBlockState() : level.getBlockState(machinePos);
        UUID ownerId = CreateMachineOwnership.resolveOwner(level, machinePos, machineBe);

        if (checkIndustrialZone) {
            String violation = CreateMachinePolicy.checkZoneViolation(level, machinePos, machineState, false);
            if (violation != null) {
                CreateMachinePolicy.notifyRestricted(level, ownerId, violation);
                telemetryHook.onMachineBlocked(level, machinePos, "BLOCKED", violation);
                return false;
            }
        }

        if (blockedByApproval(level, machinePos, machineBe)) return false;
        if (!canActorPerformAt(level, machinePos, ownerId, "INTERACT", Blocks.STONE.defaultBlockState())) {
            telemetryHook.onMachineBlocked(level, machinePos, "PERMISSION_DENIED", "hn.industry.err.machine_permission_denied");
            return false;
        }
        if (!canActorPerformAt(level, targetPos, ownerId, targetAction, targetState)) {
            telemetryHook.onMachineBlocked(level, machinePos, "PERMISSION_DENIED", "hn.industry.err.target_permission_denied");
            return false;
        }
        telemetryHook.onMachineOperated(level, machinePos);
        return true;
    }

    /**
     * Validates runtime zone legality for stationary in-place processing machines
     * (Press, Mixer, Basin, Crushing Wheels, Millstone, Crafter, Saw, Encased Fan, Spout).
     */
    public static boolean canStationaryMachineProcess(
            Level world,
            BlockPos machinePos,
            @Nullable BlockEntity machineBe,
            boolean beltDeployerRecipe
    ) {
        if (!(world instanceof ServerLevel level) || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return true;
        }
        BlockState machineState = machineBe != null ? machineBe.getBlockState() : level.getBlockState(machinePos);
        UUID ownerId = CreateMachineOwnership.resolveOwner(level, machinePos, machineBe);

        String violation = CreateMachinePolicy.checkZoneViolation(level, machinePos, machineState, beltDeployerRecipe);
        if (violation != null) {
            CreateMachinePolicy.notifyRestricted(level, ownerId, violation);
            telemetryHook.onMachineBlocked(level, machinePos, "BLOCKED", violation);
            return false;
        }

        if (blockedByApproval(level, machinePos, machineBe)) return false;

        // If inside a town parcel where an owner is recorded, verify the machine owner has not been evicted/suspended
        Optional<ParcelView> pv = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), machinePos);
        if (pv.isPresent()) {
            Territory.Location loc = new Territory.Location(level.dimension().location(), machinePos.getX() >> 4, machinePos.getZ() >> 4);
            WorldRegistry data = WorldRegistry.get(level.getServer());
            if (data.wars.occupationAt(loc) != null && TerritoryConfig.INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES.get()) {
                telemetryHook.onMachineBlocked(level, machinePos, "BLOCKED", "hn.industry.err.occupied_suspended");
                return false;
            }
            if (!canActorPerformAt(level, machinePos, ownerId, "INTERACT", machineState)) return false;
        }
        return true;
    }

    /**
     * Validates moving contraption actor actions (Moving Drill, Saw, Harvester, Plough, Roller, Moving Deployer).
     */
    public static boolean canContraptionActorAct(
            MovementContext context,
            BlockPos targetPos,
            String targetAction,
            BlockState targetState
    ) {
        if (!(context.world instanceof ServerLevel level) || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return true;
        }
        UUID ownerId = resolveContraptionOwner(level, context.contraption);
        if (ownerId == null && context.blockEntityData != null && context.blockEntityData.hasUUID("Owner")) {
            UUID beOwner = context.blockEntityData.getUUID("Owner");
            if (CreateMachineOwnership.isRealActor(beOwner)) {
                ownerId = beOwner;
            }
        }

        // Enforce zone policy at targetPos for heavy/agricultural contraption actors
        String violation = CreateMachinePolicy.checkZoneViolation(level, targetPos, context.state, false);
        if (violation != null) {
            CreateMachinePolicy.notifyRestricted(level, ownerId, violation);
            return false;
        }

        return canActorPerformAt(level, targetPos, ownerId, targetAction, targetState);
    }

    /**
     * Validates item transfers (Funnel, Chute, Mechanical Arm, Packager, Frogport).
     * Handles both parcel/quarter boundaries AND Player Chest Shop security.
     */
    public static boolean canTransferItems(
            Level world,
            BlockPos automationPos,
            @Nullable BlockEntity automationBe,
            BlockPos targetInventoryPos,
            boolean extractingFromTarget
    ) {
        if (!(world instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return false;
        }
        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();

        // Check target inventory (including double chest partner) for Player Chest Shop
        PlayerShop shop = resolveShopAtOrPartner(level, data, targetInventoryPos);
        UUID ownerId = CreateMachineOwnership.resolveOwner(level, automationPos, automationBe);

        if (shop != null) {
            if (extractingFromTarget) {
                // NEVER allow any Create automation to extract items from a Player Chest Shop!
                return false;
            }
            if (!IndustryBridge.canAutomationRestockShop(level, data, shop, ownerId)) {
                return false;
            }
            // Also verify automation block itself is operated by an authorized actor on its own parcel
            return ownerId == null && TerritoryConfig.SHOPS_ALLOW_UNVERIFIED_AUTOMATION.get()
                    || canActorPerformAt(level, automationPos, ownerId, "INTERACT", Blocks.STONE.defaultBlockState());
        }

        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_ITEM_TRANSFERS.get()) {
            return true;
        }


        return canActorPerformAt(level, automationPos, ownerId, "INTERACT", Blocks.STONE.defaultBlockState())
                && canActorPerformAt(level, targetInventoryPos, ownerId, "INTERACT", Blocks.STONE.defaultBlockState());
    }

    /**
     * Validates fluid capability/pipe transfers between two positions.
     */
    public static boolean canTransferFluids(
            Level world,
            BlockPos sourcePipePos,
            @Nullable BlockEntity sourceBe,
            BlockPos targetPos
    ) {
        if (!(world instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return false;
        }
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            return true;
        }
        UUID ownerId = CreateMachineOwnership.resolveOwner(level, sourcePipePos, sourceBe);
        return canActorPerformAt(level, sourcePipePos, ownerId, "INTERACT", Blocks.STONE.defaultBlockState())
                && canActorPerformAt(level, targetPos, ownerId, "INTERACT", Blocks.STONE.defaultBlockState());
    }

    public static boolean crossesAnyClaimOrParcel(ServerLevel level, BlockPos a, BlockPos b) {
        if (ParcelProtection.crosses(level, a, b)) {
            return true;
        }
        BlockState stateB = level.isLoaded(b) ? level.getBlockState(b) : Blocks.AIR.defaultBlockState();
        if (stateB.getBlock() instanceof ChestBlock && stateB.hasProperty(ChestBlock.TYPE)
                && stateB.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos partner = b.relative(ChestBlock.getConnectedDirection(stateB));
            if (ParcelProtection.crosses(level, b, partner)) {
                return true;
            }
        }
        int cx1 = a.getX() >> 4, cz1 = a.getZ() >> 4;
        int cx2 = b.getX() >> 4, cz2 = b.getZ() >> 4;
        if (cx1 == cx2 && cz1 == cz2) {
            return false;
        }
        ResourceLocation dim = level.dimension().location();
        WorldRegistry data = WorldRegistry.get(level.getServer());
        Territory t1 = data.territory(new Territory.Location(dim, cx1, cz1));
        Territory t2 = data.territory(new Territory.Location(dim, cx2, cz2));
        UUID town1 = t1 == null ? null : t1.town();
        UUID town2 = t2 == null ? null : t2.town();
        if (!Objects.equals(town1, town2)) {
            return true;
        }
        var opac = ServerData.from(level.getServer());
        if (opac != null) {
            IPlayerChunkClaimAPI c1 = opac.getServerClaimsManager().get(dim, cx1, cz1);
            IPlayerChunkClaimAPI c2 = opac.getServerClaimsManager().get(dim, cx2, cz2);
            return !Objects.equals(c1, c2);
        }
        return false;
    }

    @Nullable
    private static PlayerShop resolveShopAtOrPartner(ServerLevel level, WorldRegistry data, BlockPos pos) {
        ResourceLocation dim = level.dimension().location();
        PlayerShop direct = data.shops.atChest(dim, pos);
        if (direct != null) return direct;
        if (!level.isLoaded(pos)) return null;
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            return data.shops.atChest(dim, pos.relative(ChestBlock.getConnectedDirection(state)));
        }
        return null;
    }

    public static boolean canPlayerConfigureMachine(ServerPlayer player, BlockPos pos, BlockEntity be) {
        if (!(player.level() instanceof ServerLevel level)) return false;
        if (player.hasPermissions(2)) return true;
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) return true;
        return canActorPerformAt(level, pos, player.getUUID(), "INTERACT", be.getBlockState());
    }

    public static int countActiveTownContraptions(ServerLevel level, UUID townId) {
        int count = 0;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof AbstractContraptionEntity ace) || !ace.isAlive()) continue;
            if (ace instanceof CarriageContraptionEntity) continue; // Trains are not town-stationary contraptions
            Territory link = data.territory(new Territory.Location(dim, ace.blockPosition().getX() >> 4, ace.blockPosition().getZ() >> 4));
            if (link != null && townId.equals(link.town())) {
                count++;
            }
        }
        return count;
    }

    public static boolean checkContraptionLimit(ServerLevel level, BlockPos anchorPos, @Nullable UUID actorId) {
        if (!TerritoryConfig.INDUSTRY_PERF_ENABLE_CONTRAPTION_LIMITS.get()) {
            return true;
        }
        WorldRegistry data = WorldRegistry.get(level.getServer());
        Territory link = data.territory(new Territory.Location(level.dimension().location(), anchorPos.getX() >> 4, anchorPos.getZ() >> 4));
        if (link == null) return true;
        int max = TerritoryConfig.INDUSTRY_PERF_MAX_CONTRAPTIONS_PER_TOWN.get();
        if (countActiveTownContraptions(level, link.town()) >= max) {
            CreateMachinePolicy.notifyRestricted(level, actorId, "hn.industry.err.contraption_limit");
            return false;
        }
        return true;
    }
}
