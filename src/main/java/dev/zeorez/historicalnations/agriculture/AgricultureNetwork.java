package dev.zeorez.historicalnations.agriculture;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.NationalFarmProfile;
import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.agriculture.HnsClimateBridge.ClimateSnapshot;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain;
import dev.zeorez.historicalnations.ideology.IdeologyRegistry;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.population.PopulationData;
import dev.zeorez.historicalnations.population.PopulationService;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import javax.annotation.Nullable;
import java.util.*;

import static net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT;
import static net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER;

/**
 * Authoritative server-client network protocol for the Farm Management GUI
 * and Agricultural Administration balancing controls.
 */
public final class AgricultureNetwork {
    private AgricultureNetwork() {}

    public static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "agriculture"),
            () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION)
    );

    public enum Op {
        REFRESH,
        CREATE_ENTERPRISE,
        CLASSIFY_PARCEL,
        RENAME_ENTERPRISE,
        CHANGE_TYPE,
        ADD_CURRENT_PARCEL,
        REMOVE_PARCEL,
        INVITE_MEMBER,
        ACCEPT_INVITE,
        REMOVE_MEMBER,
        SET_ROLE,
        TOGGLE_PERM,
        ASSIGN_WORKER,
        UNASSIGN_WORKER,
        REGISTER_STORAGE,
        REMOVE_STORAGE,
        UPGRADE_INFRA,
        UPGRADE_IRRIGATION,
        DELETE_ENTERPRISE
    }

    public record Request(
            Op op,
            @Nullable UUID enterpriseId,
            String arg1,
            String arg2,
            String arg3,
            int serial
    ) {
        public Request {
            if (arg1 == null) arg1 = "";
            if (arg2 == null) arg2 = "";
            if (arg3 == null) arg3 = "";
            if (arg1.length() > 64 || arg2.length() > 64 || arg3.length() > 64 || serial < 0) {
                throw new IllegalArgumentException("Invalid agriculture request payload");
            }
        }

        void write(FriendlyByteBuf b) {
            b.writeEnum(op);
            b.writeNullable(enterpriseId, FriendlyByteBuf::writeUUID);
            b.writeUtf(arg1, 64);
            b.writeUtf(arg2, 64);
            b.writeUtf(arg3, 64);
            b.writeVarInt(serial);
        }

        static Request read(FriendlyByteBuf b) {
            return new Request(
                    b.readEnum(Op.class),
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readVarInt()
            );
        }
    }

    public record Snapshot(CompoundTag data, Component feedback, boolean success, boolean open) {
        void write(FriendlyByteBuf b) {
            b.writeNbt(data);
            b.writeComponent(feedback);
            b.writeBoolean(success);
            b.writeBoolean(open);
        }

        static Snapshot read(FriendlyByteBuf b) {
            return new Snapshot(
                    Objects.requireNonNull(b.readNbt()),
                    b.readComponent(),
                    b.readBoolean(),
                    b.readBoolean()
            );
        }
    }

    private static final Map<ServerPlayer, int[]> BUDGET = new WeakHashMap<>();

    private static boolean permit(ServerPlayer p) {
        int[] b = BUDGET.computeIfAbsent(p, k -> new int[3]);
        int now = p.server.getTickCount();
        if (now - b[0] >= 20) {
            b[0] = now;
            b[1] = 0;
        }
        return ++b[1] <= 12;
    }

    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, PLAY_TO_SERVER)
                .encoder(Request::write)
                .decoder(Request::read)
                .consumerMainThread((req, ctx) -> handle(ctx.get().getSender(), req))
                .add();
        CHANNEL.messageBuilder(Snapshot.class, 1, PLAY_TO_CLIENT)
                .encoder(Snapshot::write)
                .decoder(Snapshot::read)
                .consumerMainThread((snap, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.zeorez.historicalnations.client.AgricultureClientBridge.receive(
                                snap.data(), snap.feedback(), snap.success(), snap.open())))
                .add();
    }

    public static void sendToServer(Request req) {
        CHANNEL.sendToServer(req);
    }

    public static boolean openFarmGui(ServerPlayer player, @Nullable UUID enterpriseId) {
        if (player == null || player.connection == null || !CHANNEL.isRemotePresent(player.connection.connection)) {
            return false;
        }
        WorldRegistry data = WorldRegistry.get(player.server);
        ParcelView here = PropertyBook.effectiveParcel(player.server, player.serverLevel().dimension().location(), player.blockPosition()).orElse(null);
        UUID resolvedEnt = enterpriseId;
        if (resolvedEnt == null && here != null) {
            FarmEnterprise ent = data.agriculture.enterpriseForParcel(here.id());
            if (ent != null) resolvedEnt = ent.id;
        }
        CompoundTag payload = buildFarmSnapshot(player.server, data, player, resolvedEnt, here);
        CHANNEL.sendTo(new Snapshot(payload, Component.empty(), true, true), player.connection.connection, PLAY_TO_CLIENT);
        return true;
    }

    private static void handle(ServerPlayer player, Request req) {
        if (player == null || player.hasDisconnected()) return;
        if (!permit(player)) {
            player.displayClientMessage(Component.translatable("hn.panel.slow"), true);
            return;
        }
        WorldRegistry data = WorldRegistry.get(player.server);
        ParcelView here = PropertyBook.effectiveParcel(player.server, player.serverLevel().dimension().location(), player.blockPosition()).orElse(null);
        UUID entId = req.enterpriseId();
        boolean isAdmin = player.hasPermissions(3);
        Component feedback = Component.empty();
        boolean success = true;

        if (req.op() != Op.REFRESH) {
            if (dev.zeorez.historicalnations.property.Justice.refuse(player)) return;
            int[] b = BUDGET.get(player);
            if (req.serial() > 0 && req.serial() <= b[2]) return;
            if (req.serial() > 0) b[2] = req.serial();

            try {
                switch (req.op()) {
                    case CREATE_ENTERPRISE -> {
                        FarmEnterpriseType type = FarmEnterpriseType.parse(req.arg1());
                        FarmEnterprise created = AgricultureService.createEnterprise(
                                player.server, data, player.getUUID(), isAdmin, req.arg2(), type, here);
                        entId = created.id;
                        feedback = Component.translatable("hn.agriculture.msg.created", created.name);
                    }
                    case CLASSIFY_PARCEL -> {
                        FarmEnterpriseType type = FarmEnterpriseType.parse(req.arg1());
                        AgricultureService.classifyStandaloneParcel(player.server, data, player.getUUID(), isAdmin, here, type);
                        feedback = Component.translatable("hn.agriculture.msg.classified", Component.translatable(type.titleKey()));
                    }
                    case RENAME_ENTERPRISE -> {
                        AgricultureService.renameEnterprise(data, player.getUUID(), isAdmin, entId, req.arg1());
                        feedback = Component.translatable("hn.agriculture.msg.renamed", req.arg1());
                    }
                    case CHANGE_TYPE -> {
                        FarmEnterpriseType type = FarmEnterpriseType.parse(req.arg1());
                        AgricultureService.changeEnterpriseType(player.server, data, player.getUUID(), isAdmin, entId, type);
                        feedback = Component.translatable("hn.agriculture.msg.type_changed", Component.translatable(type.titleKey()));
                    }
                    case ADD_CURRENT_PARCEL -> {
                        AgricultureService.addParcelToEnterprise(player.server, data, player.getUUID(), isAdmin, entId, here);
                        feedback = Component.translatable("hn.agriculture.msg.parcel_added");
                    }
                    case REMOVE_PARCEL -> {
                        UUID pid = UUID.fromString(req.arg1());
                        AgricultureService.removeParcelFromEnterprise(data, player.getUUID(), isAdmin, entId, pid);
                        feedback = Component.translatable("hn.agriculture.msg.parcel_removed");
                    }
                    case INVITE_MEMBER -> {
                        UUID target = resolvePlayerByNameOrUuid(player.server, req.arg1());
                        AgricultureService.check(target != null, "Player not found: " + req.arg1());
                        AgricultureService.inviteMember(data, player.getUUID(), isAdmin, entId, target);
                        feedback = Component.translatable("hn.agriculture.msg.member_invited", req.arg1());
                    }
                    case ACCEPT_INVITE -> {
                        AgricultureService.acceptInvite(data, player.getUUID(), entId);
                        feedback = Component.translatable("hn.agriculture.msg.invite_accepted");
                    }
                    case REMOVE_MEMBER -> {
                        UUID target = UUID.fromString(req.arg1());
                        AgricultureService.removeMember(data, player.getUUID(), isAdmin, entId, target);
                        feedback = Component.translatable("hn.agriculture.msg.member_removed");
                    }
                    case SET_ROLE -> {
                        UUID target = UUID.fromString(req.arg1());
                        FarmRole role = FarmRole.parse(req.arg2());
                        AgricultureService.setMemberRole(data, player.getUUID(), isAdmin, entId, target, role);
                        feedback = Component.translatable("hn.agriculture.msg.role_updated", role.name());
                    }
                    case TOGGLE_PERM -> {
                        UUID target = UUID.fromString(req.arg1());
                        FarmPermission perm = FarmPermission.parse(req.arg2());
                        AgricultureService.toggleMemberPermission(data, player.getUUID(), isAdmin, entId, target, perm);
                        feedback = Component.translatable("hn.agriculture.msg.perm_updated");
                    }
                    case ASSIGN_WORKER -> {
                        UUID cid = UUID.fromString(req.arg1());
                        AgricultureService.assignNpcWorker(player.server, data, player.getUUID(), isAdmin, entId, cid);
                        feedback = Component.translatable("hn.agriculture.msg.worker_assigned");
                    }
                    case UNASSIGN_WORKER -> {
                        UUID cid = UUID.fromString(req.arg1());
                        AgricultureService.unassignNpcWorker(data, player.getUUID(), isAdmin, entId, cid);
                        feedback = Component.translatable("hn.agriculture.msg.worker_unassigned");
                    }
                    case REGISTER_STORAGE -> {
                        BlockPos bp = BlockPos.of(Long.parseLong(req.arg1()));
                        boolean depot = Boolean.parseBoolean(req.arg3());
                        AgricultureService.registerStorage(player.serverLevel(), data, player.getUUID(), isAdmin, entId, bp, req.arg2(), depot);
                        feedback = Component.translatable("hn.agriculture.msg.storage_registered");
                    }
                    case REMOVE_STORAGE -> {
                        BlockPos bp = BlockPos.of(Long.parseLong(req.arg1()));
                        AgricultureService.removeStorage(data, player.getUUID(), isAdmin, entId, bp);
                        feedback = Component.translatable("hn.agriculture.msg.storage_removed");
                    }
                    case UPGRADE_INFRA -> {
                        long cost = AgricultureService.upgradeEnterprise(player.server, data, player.getUUID(), isAdmin, entId, false);
                        feedback = Component.translatable("hn.agriculture.msg.upgraded_infra", cost);
                    }
                    case UPGRADE_IRRIGATION -> {
                        long cost = AgricultureService.upgradeEnterprise(player.server, data, player.getUUID(), isAdmin, entId, true);
                        feedback = Component.translatable("hn.agriculture.msg.upgraded_irrigation", cost);
                    }
                    case DELETE_ENTERPRISE -> {
                        AgricultureService.deleteEnterprise(data, player.getUUID(), isAdmin, entId);
                        entId = null;
                        feedback = Component.translatable("hn.agriculture.msg.deleted");
                    }
                    case REFRESH -> {}
                }
            } catch (Exception ex) {
                success = false;
                feedback = Component.literal(ex.getMessage() == null ? "Operation rejected." : ex.getMessage());
            }
        }

        CompoundTag payload = buildFarmSnapshot(player.server, data, player, entId, here);
        CHANNEL.sendTo(new Snapshot(payload, feedback, success, req.op() == Op.REFRESH), player.connection.connection, PLAY_TO_CLIENT);
    }

    /** Builds the complete server-authoritative NBT snapshot for {@link dev.zeorez.historicalnations.client.FarmManagementScreen}. */
    public static CompoundTag buildFarmSnapshot(
            MinecraftServer server,
            WorldRegistry data,
            ServerPlayer viewer,
            @Nullable UUID enterpriseId,
            @Nullable ParcelView standingParcel
    ) {
        CompoundTag out = new CompoundTag();
        boolean isAdmin = viewer != null && viewer.hasPermissions(3);
        UUID viewerId = viewer != null ? viewer.getUUID() : null;
        out.putBoolean("isAdmin", isAdmin);
        out.putBoolean("useNeutralIcons", data.politics.effectiveUseNeutralIcons());
        out.putString("histDate", dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatIsoDate(
                data.chronicle.calendar().currentEpochSeconds()));

        FarmEnterprise ent = enterpriseId != null ? data.agriculture.enterprise(enterpriseId) : null;
        if (ent == null && standingParcel != null) {
            ent = data.agriculture.enterpriseForParcel(standingParcel.id());
        }

        ParcelView focusParcel = standingParcel;
        if (ent != null && !ent.parcelIds.isEmpty()) {
            if (focusParcel == null || !ent.parcelIds.contains(focusParcel.id())) {
                focusParcel = data.properties.parcelById(server, ent.parcelIds.iterator().next()).orElse(focusParcel);
            }
        }

        if (standingParcel != null) {
            out.putUUID("standingParcelId", standingParcel.id());
            out.putString("standingParcelKind", standingParcel.kind());
            out.putString("standingParcelName", standingParcel.name());
            out.putBoolean("standingParcelIsQuarter", standingParcel.isQuarter());
            out.putBoolean("standingInEnterprise", data.agriculture.enterpriseForParcel(standingParcel.id()) != null);
        }

        NationalFarmProfile profile = focusParcel != null && "FARM".equals(focusParcel.kind())
                ? AgricultureModifierEngine.resolveForVerifiedFarmParcel(data, focusParcel)
                : NationalFarmProfile.ineligible(focusParcel == null ? "wilderness" : "not_farm_parcel", focusParcel);

        // Live HNS climate at player's standing position or first parcel center (strictly loaded!)
        ServerLevel sampleLevel = viewer != null ? viewer.serverLevel() : server.overworld();
        BlockPos samplePos = viewer != null ? viewer.blockPosition() : BlockPos.ZERO;
        if (focusParcel != null) {
            ServerLevel parcelLvl = levelForDim(server, focusParcel.dimension());
            if (parcelLvl != null && parcelLvl.getChunkSource().hasChunk(focusParcel.chunkX(), focusParcel.chunkZ())) {
                sampleLevel = parcelLvl;
                samplePos = new BlockPos((focusParcel.chunkX() << 4) + 8, Math.max(64, samplePos.getY()), (focusParcel.chunkZ() << 4) + 8);
            }
        }
        ClimateSnapshot climate = HnsClimateBridge.evaluate(sampleLevel, samplePos, Blocks.WHEAT);
        double effGrowth = AgricultureModifierEngine.combineWithClimate(profile, climate);

        out.putBoolean("hasEnterprise", ent != null);
        out.putBoolean("eligible", profile.eligible());
        out.putString("ineligibleReason", profile.ineligibleReason());
        out.putString("ideologyId", profile.ideologyId());
        var ideoDef = IdeologyRegistry.get(profile.ideologyId());
        out.putString("ideologyIcon", ideoDef != null ? ideoDef.iconId() : "non_aligned");
        out.putString("ideologyNeutralIcon", ideoDef != null ? ideoDef.neutralIconId() : "non_aligned");
        out.putString("agriPolicyId", profile.agriculturalPolicyId());
        out.putString("townName", profile.townName() == null ? "—" : profile.townName());
        out.putString("nationName", profile.nationName() == null ? "—" : profile.nationName());
        if (profile.nationId() != null) out.putUUID("nationId", profile.nationId());
        out.putString("enterpriseType", profile.enterpriseType() != null ? profile.enterpriseType().name() : "PRIVATE_FARM");

        // Modifiers compound (separated breakdown!)
        CompoundTag mods = new CompoundTag();
        mods.putDouble("ideoCrop", profile.ideologyCropGrowth());
        mods.putDouble("entCropDelta", profile.enterpriseCropGrowthDelta());
        mods.putDouble("polCrop", profile.policyCropGrowth());
        mods.putDouble("finalCrop", profile.finalNationalCropGrowth());
        mods.putDouble("ideoYield", profile.ideologyHarvestYield());
        mods.putDouble("entYieldDelta", profile.enterpriseHarvestYieldDelta());
        mods.putDouble("finalYield", profile.finalHarvestYield());
        mods.putDouble("ideoLive", profile.ideologyLivestock());
        mods.putDouble("finalLive", profile.finalLivestock());
        mods.putDouble("ideoNpc", profile.ideologyNpcFarmer());
        mods.putDouble("finalNpc", profile.finalNpcFarmer());
        mods.putDouble("machinery", profile.machineryEfficiency());
        mods.putDouble("fuel", profile.fuelConsumptionDelta());
        mods.putDouble("breeding", profile.animalBreedingCooldownDelta());
        mods.putDouble("infraCost", profile.agriInfraCostDelta());
        mods.putDouble("irrigCost", profile.irrigationInfraCostDelta());
        mods.putDouble("exportAdmin", profile.exportAdminCostDelta());
        mods.putDouble("muniStorage", profile.municipalStorageCapacityBonus());
        mods.putDouble("infraGrowth", profile.infrastructureGrowthBonus());
        mods.putDouble("nonClimateMult", profile.nonClimateGrowthMultiplier());
        mods.putDouble("effectiveGrowthMult", effGrowth);
        out.put("modifiers", mods);

        // Climate compound
        CompoundTag ct = encodeClimate(climate);
        out.put("climate", ct);

        if (ent != null) {
            out.putUUID("enterpriseId", ent.id);
            out.putString("farmName", ent.name);
            out.putString("enterpriseType", ent.type.name());
            out.putString("ownerLabel", resolveOwnerLabel(server, data, ent));
            out.putInt("infraLevel", ent.infrastructureLevel);
            out.putInt("irrigLevel", ent.irrigationLevel);
            out.putInt("maxInfraLevel", AgricultureConfig.maxInfrastructureLevel());
            out.putInt("maxIrrigLevel", AgricultureConfig.maxIrrigationLevel());

            long nextInfraCost = Math.max(10L, Math.round(AgricultureConfig.infrastructureBaseCost() * (ent.infrastructureLevel + 1L) * profile.infraCostMultiplier()));
            long nextIrrigCost = Math.max(10L, Math.round(AgricultureConfig.irrigationBaseCost() * (ent.irrigationLevel + 1L) * profile.irrigationCostMultiplier()));
            out.putLong("nextInfraCost", nextInfraCost);
            out.putLong("nextIrrigCost", nextIrrigCost);
            out.putString("currency", data.officialTownCurrency(ent.townId));

            out.putBoolean("canManageSettings", AgricultureService.canManageEnterprise(data, ent, viewerId, isAdmin, FarmPermission.MANAGE_SETTINGS));
            out.putBoolean("canManageLand", AgricultureService.canManageEnterprise(data, ent, viewerId, isAdmin, FarmPermission.MANAGE_LAND));
            out.putBoolean("canManageMembers", AgricultureService.canManageEnterprise(data, ent, viewerId, isAdmin, FarmPermission.MANAGE_MEMBERS));
            out.putBoolean("canAssignWorkers", AgricultureService.canManageEnterprise(data, ent, viewerId, isAdmin, FarmPermission.ASSIGN_WORKERS));
            out.putBoolean("canAccessStorage", AgricultureService.canManageEnterprise(data, ent, viewerId, isAdmin, FarmPermission.ACCESS_STORAGE));
            out.putBoolean("hasPendingInvite", viewerId != null && ent.pendingInvites.contains(viewerId));

            // Registered parcels + total area + live livestock scan ONLY in loaded parcel chunks!
            ListTag parcelList = new ListTag();
            int totalArea = 0, plotCount = 0, quarterCount = 0;
            int cattle = 0, sheep = 0, chickens = 0, pigs = 0, otherAnimals = 0;
            int loadedParcels = 0;
            Set<UUID> seenAnimals = new HashSet<>();

            for (UUID pid : ent.parcelIds) {
                ParcelView pv = data.properties.parcelById(server, pid).orElse(null);
                if (pv == null) continue;
                int area = PropertyBook.parcelAreaBlocks(pv);
                totalArea += area;
                if (pv.isQuarter()) quarterCount++; else plotCount++;

                CompoundTag pt = new CompoundTag();
                pt.putUUID("id", pv.id());
                pt.putString("name", pv.name());
                pt.putString("kind", pv.kind());
                pt.putBoolean("quarter", pv.isQuarter());
                pt.putInt("cx", pv.chunkX());
                pt.putInt("cz", pv.chunkZ());
                pt.putInt("area", area);
                pt.putString("owner", pv.owner() == null ? "Municipal" : resolveName(server, pv.owner()));
                parcelList.add(pt);

                // Count live animals strictly in ALREADY-LOADED chunks (zero chunk loading!)
                ServerLevel pl = levelForDim(server, pv.dimension());
                if (pl != null && pl.getChunkSource().hasChunk(pv.chunkX(), pv.chunkZ())) {
                    loadedParcels++;
                    AABB box = pv.isQuarter() && !pv.boxes().isEmpty()
                            ? new AABB(pv.boxes().get(0).x1(), pv.boxes().get(0).y1(), pv.boxes().get(0).z1(),
                            pv.boxes().get(0).x2() + 1, pv.boxes().get(0).y2() + 1, pv.boxes().get(0).z2() + 1)
                            : new AABB(pv.chunkX() << 4, pl.getMinBuildHeight(), pv.chunkZ() << 4,
                            (pv.chunkX() << 4) + 16, pl.getMaxBuildHeight(), (pv.chunkZ() << 4) + 16);
                    for (Animal a : pl.getEntitiesOfClass(Animal.class, box)) {
                        if (!seenAnimals.add(a.getUUID())) continue;
                        if (a instanceof Cow) cattle++;
                        else if (a instanceof Sheep) sheep++;
                        else if (a instanceof Chicken) chickens++;
                        else if (a instanceof Pig) pigs++;
                        else otherAnimals++;
                    }
                }
            }
            out.put("parcels", parcelList);
            out.putInt("totalArea", totalArea);
            out.putInt("plotCount", plotCount);
            out.putInt("quarterCount", quarterCount);

            CompoundTag liveTag = new CompoundTag();
            liveTag.putBoolean("partialUnloaded", loadedParcels < ent.parcelIds.size());
            liveTag.putInt("loadedParcels", loadedParcels);
            liveTag.putInt("totalParcels", ent.parcelIds.size());
            liveTag.putInt("cattle", cattle);
            liveTag.putInt("sheep", sheep);
            liveTag.putInt("chickens", chickens);
            liveTag.putInt("pigs", pigs);
            liveTag.putInt("other", otherAnimals);
            CompoundTag lb = new CompoundTag();
            ent.livestockBreakdown.forEach(lb::putLong);
            liveTag.put("outputs", lb);
            out.put("livestock", liveTag);

            // Members & Permissions
            ListTag membersList = new ListTag();
            for (var me : ent.memberRoles.entrySet()) {
                CompoundTag mt = new CompoundTag();
                mt.putUUID("id", me.getKey());
                mt.putString("name", resolveName(server, me.getKey()));
                mt.putString("role", me.getValue().name());
                ListTag permNames = new ListTag();
                for (FarmPermission fp : FarmPermission.values()) {
                    if (ent.hasPermission(me.getKey(), fp)) permNames.add(StringTag.valueOf(fp.name()));
                }
                mt.put("perms", permNames);
                membersList.add(mt);
            }
            out.put("members", membersList);

            // Assigned NPC Workers & Available Town Workers
            PopulationData pop = PopulationData.get(server);
            ListTag assignedList = new ListTag();
            for (UUID cid : ent.assignedWorkers) {
                var c = pop.workerSnapshot(cid);
                CompoundTag wt = new CompoundTag();
                wt.putUUID("id", cid);
                wt.putString("name", c != null ? c.name() : cid.toString().substring(0, 8));
                wt.putString("profession", c != null ? c.profession() : "worker");
                wt.putString("state", c != null ? c.state() : "UNKNOWN");
                assignedList.add(wt);
            }
            out.put("assignedWorkers", assignedList);

            ListTag availWorkers = new ListTag();
            for (var c : pop.livingTownWorkers(ent.townId)) {
                if (ent.assignedWorkers.contains(c.id())) continue;
                if (data.agriculture.enterpriseForWorker(c.id()) != null) continue;
                CompoundTag wt = new CompoundTag();
                wt.putUUID("id", c.id());
                wt.putString("name", c.name());
                wt.putString("profession", c.profession());
                availWorkers.add(wt);
            }
            out.put("availableWorkers", availWorkers);

            // Physical Storages (inspect ONLY loaded chunks; honestly mark UNLOADED otherwise!)
            ListTag storList = new ListTag();
            for (StorageLink s : ent.storages) {
                CompoundTag st = new CompoundTag();
                st.putString("label", s.label());
                st.putLong("posLong", s.pos().asLong());
                st.putString("posStr", s.pos().getX() + ", " + s.pos().getY() + ", " + s.pos().getZ());
                st.putBoolean("depot", s.municipalDepotSupply());
                ServerLevel sl = levelForDim(server, s.dimension());
                if (sl != null && sl.hasChunkAt(s.pos()) && sl.getBlockEntity(s.pos()) instanceof Container inv) {
                    int usedSlots = 0, totalItems = 0;
                    for (int i = 0; i < inv.getContainerSize(); i++) {
                        var stack = inv.getItem(i);
                        if (!stack.isEmpty()) {
                            usedSlots++;
                            totalItems += stack.getCount();
                        }
                    }
                    st.putBoolean("loaded", true);
                    st.putInt("usedSlots", usedSlots);
                    st.putInt("totalSlots", inv.getContainerSize());
                    st.putInt("items", totalItems);
                } else {
                    st.putBoolean("loaded", false);
                }
                storList.add(st);
            }
            out.put("storages", storList);

            // Registered Create / HNA Machinery
            ListTag vehList = new ListTag();
            for (RegisteredVehicle v : ent.vehicles.values()) {
                CompoundTag vt = new CompoundTag();
                vt.putString("id", v.id);
                vt.putString("kind", v.kind);
                vt.putString("name", v.displayName);
                vt.putString("posStr", v.lastPos != null ? (v.lastPos.getX() + ", " + v.lastPos.getY() + ", " + v.lastPos.getZ()) : "—");
                vt.putLong("ops", v.operationsCount);
                vehList.add(vt);
            }
            out.put("vehicles", vehList);

            // Real Production Statistics & Financial Records
            CompoundTag stats = new CompoundTag();
            stats.putLong("totalCrops", ent.totalCropsHarvested);
            stats.putLong("bonusYield", ent.totalBonusYieldItems);
            stats.putLong("totalLivestock", ent.totalLivestockOutputs);
            stats.putLong("npcDeliveries", ent.totalNpcDeliveries);
            stats.putLong("machineryOps", ent.totalMachineryOps);
            stats.putLong("infraSpent", ent.totalInfrastructureSpent);
            stats.putLong("maintPaid", ent.totalMaintenancePaid);
            stats.putLong("subsidies", ent.totalSubsidiesReceived);
            CompoundTag cb = new CompoundTag();
            ent.cropBreakdown.forEach(cb::putLong);
            stats.put("cropBreakdown", cb);
            ListTag hist = new ListTag();
            for (ProductionBucket b : ent.dailyHistory) hist.add(b.save());
            stats.put("history", hist);
            out.put("stats", stats);
        } else if (focusParcel != null) {
            out.putString("farmName", focusParcel.name());
            out.putString("ownerLabel", focusParcel.owner() == null ? "Municipal" : resolveName(server, focusParcel.owner()));
            out.putInt("totalArea", PropertyBook.parcelAreaBlocks(focusParcel));
            out.putInt("plotCount", focusParcel.isQuarter() ? 0 : 1);
            out.putInt("quarterCount", focusParcel.isQuarter() ? 1 : 0);
        }

        // List of accessible enterprises in viewer's nation for quick switching
        ListTag entDirectory = new ListTag();
        Nation viewerNat = viewerId != null ? data.getPlayerNation(viewerId).orElse(null) : null;
        Collection<FarmEnterprise> dir = viewerNat != null
                ? data.agriculture.enterprisesInNation(viewerNat.id())
                : data.agriculture.allEnterprises();
        for (FarmEnterprise e : dir) {
            if (!e.active) continue;
            CompoundTag row = new CompoundTag();
            row.putUUID("id", e.id);
            row.putString("name", e.name);
            row.putString("type", e.type.name());
            row.putInt("parcels", e.parcelIds.size());
            entDirectory.add(row);
        }
        out.put("directory", entDirectory);

        return out;
    }

    /** Builds the National Agricultural Overview compound embedded inside {@link dev.zeorez.historicalnations.ideology.IdeologyNetwork}. */
    public static CompoundTag buildNationalAgricultureSnapshot(MinecraftServer server, WorldRegistry data, @Nullable Nation nation) {
        CompoundTag t = new CompoundTag();
        if (nation == null) return t;

        UUID nid = nation.id();
        String ideo = data.politics.stateIdeology(nid);
        if (ideo == null || ideo.isBlank()) ideo = "NON_ALIGNED";
        var pst = data.politics.politicalState(nid);
        String agriPolicy = pst.activePolicies.getOrDefault(PolicyDomain.AGRICULTURAL_POLICY, "FLEXIBLE_AGRICULTURAL_POLICIES");
        var natMods = NationalModifierEngine.get(data, nid);

        t.putString("ideologyId", ideo);
        t.putString("agriPolicyId", agriPolicy);
        t.putDouble("cropMod", natMods.value(ModifierType.AGRICULTURAL_CROP_GROWTH));
        t.putDouble("yieldMod", natMods.value(ModifierType.AGRICULTURAL_HARVEST_YIELD));
        t.putDouble("livestockMod", natMods.value(ModifierType.LIVESTOCK_PRODUCTIVITY));
        t.putDouble("npcMod", natMods.value(ModifierType.NPC_FARMER_EFFICIENCY));
        t.putDouble("fuelMod", natMods.value(ModifierType.AGRICULTURAL_FUEL_CONSUMPTION));
        t.putDouble("exportMod", natMods.value(ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST));

        int totalPlots = 0, totalQuarters = 0;
        int areaPrivate = 0, areaMunicipal = 0, areaState = 0, areaCollective = 0;
        long totalFoodUnits = 0L;
        int loadedDepots = 0, totalDepots = 0, maxDepots = 0;

        for (Town town : data.getNationTowns(nid)) {
            totalPlots += data.properties.countFarmPlots(town.id());
            totalQuarters += data.properties.countFarmQuarters(town.id());

            for (ParcelView pv : data.properties.farmParcelsInTown(server, town.id())) {
                int area = PropertyBook.parcelAreaBlocks(pv);
                FarmEnterprise ent = data.agriculture.enterpriseForParcel(pv.id());
                FarmEnterpriseType type;
                if (ent != null && ent.active) type = ent.type;
                else {
                    ParcelFarmMeta meta = data.agriculture.metaForParcel(pv.id());
                    type = meta != null ? meta.type : (pv.owner() != null ? FarmEnterpriseType.PRIVATE_FARM : FarmEnterpriseType.MUNICIPAL_FARM);
                }
                switch (type) {
                    case PRIVATE_FARM -> areaPrivate += area;
                    case MUNICIPAL_FARM -> areaMunicipal += area;
                    case STATE_FARM -> areaState += area;
                    case COLLECTIVE_FARM -> areaCollective += area;
                }
            }

            if (server != null) {
                var fr = PopulationService.inspectTownFoodReserves(server, town.id());
                totalFoodUnits += fr.loadedFoodUnits();
                loadedDepots += fr.loadedDepots();
                totalDepots += fr.totalDesignatedDepots();
                maxDepots += fr.maxAllowedDepots();
            }
        }

        List<FarmEnterprise> ents = data.agriculture.enterprisesInNation(nid).stream().filter(e -> e.active).toList();
        int totalWorkers = 0, totalMachines = 0;
        long totalCrops = 0L, totalBonus = 0L, totalLivestock = 0L;
        ListTag entList = new ListTag();

        for (FarmEnterprise e : ents) {
            totalWorkers += e.assignedWorkers.size();
            totalMachines += e.vehicles.size();
            totalCrops += e.totalCropsHarvested;
            totalBonus += e.totalBonusYieldItems;
            totalLivestock += e.totalLivestockOutputs;

            CompoundTag row = new CompoundTag();
            row.putUUID("id", e.id);
            row.putString("name", e.name);
            row.putString("type", e.type.name());
            row.putInt("parcels", e.parcelIds.size());
            row.putInt("workers", e.assignedWorkers.size());
            row.putInt("machines", e.vehicles.size());
            row.putLong("crops", e.totalCropsHarvested);
            row.putLong("livestock", e.totalLivestockOutputs);
            row.putInt("infraLv", e.infrastructureLevel);
            row.putInt("irrigLv", e.irrigationLevel);
            entList.add(row);
        }

        t.putInt("enterpriseCount", ents.size());
        t.putInt("farmPlots", totalPlots);
        t.putInt("farmQuarters", totalQuarters);
        t.putInt("areaPrivate", areaPrivate);
        t.putInt("areaMunicipal", areaMunicipal);
        t.putInt("areaState", areaState);
        t.putInt("areaCollective", areaCollective);
        t.putInt("workers", totalWorkers);
        t.putInt("machines", totalMachines);
        t.putLong("totalCrops", totalCrops);
        t.putLong("totalBonus", totalBonus);
        t.putLong("totalLivestock", totalLivestock);
        t.putLong("foodReserveUnits", totalFoodUnits);
        t.putInt("loadedDepots", loadedDepots);
        t.putInt("totalDepots", totalDepots);
        t.putInt("maxDepots", maxDepots);

        var tr = data.agriculture.tradeStats(nid);
        t.putLong("exportedItems", tr.exportedItems);
        t.putLong("importedItems", tr.importedItems);
        t.putLong("exportValue", tr.exportValueMinor);
        t.putLong("importValue", tr.importValueMinor);
        t.putLong("exportSavings", tr.exportAdminSavingsMinor);

        // Seasonal climate at capital spawn (honestly marked available=false if capital chunk is unloaded)
        boolean climateAvailable = false;
        if (server != null) {
            var sp = data.townSpawn(nation.capitalTown());
            if (sp != null) {
                ServerLevel sl = levelForDim(server, sp.dimension());
                BlockPos bp = BlockPos.containing(sp.x(), sp.y(), sp.z());
                if (sl != null && sl.hasChunkAt(bp)) {
                    t.put("climate", encodeClimate(HnsClimateBridge.evaluate(sl, bp, Blocks.WHEAT)));
                    climateAvailable = true;
                }
            }
        }
        t.putBoolean("climateAvailable", climateAvailable);
        t.put("enterprises", entList);

        // Admin balancing summary
        CompoundTag adminAgri = new CompoundTag();
        var ov = data.agriculture.adminOverrides;
        adminAgri.putDouble("capCrop", ov.maxCropGrowthCapOverride != null ? ov.maxCropGrowthCapOverride : AgricultureConfig.maxCropGrowthCap());
        adminAgri.putDouble("capYield", ov.maxHarvestYieldCapOverride != null ? ov.maxHarvestYieldCapOverride : AgricultureConfig.maxHarvestYieldCap());
        adminAgri.putDouble("capLivestock", ov.maxLivestockCapOverride != null ? ov.maxLivestockCapOverride : AgricultureConfig.maxLivestockCap());
        adminAgri.putDouble("capNpc", ov.maxNpcFarmerCapOverride != null ? ov.maxNpcFarmerCapOverride : AgricultureConfig.maxNpcFarmerCap());
        adminAgri.putDouble("capMachinery", ov.maxMachineryCapOverride != null ? ov.maxMachineryCapOverride : AgricultureConfig.maxMachineryEfficiencyCap());
        adminAgri.putDouble("capTotal", ov.maxTotalMultiplierOverride != null ? ov.maxTotalMultiplierOverride : AgricultureConfig.maxTotalEffectiveMultiplier());
        adminAgri.putBoolean("climateEnforced", ov.climateRestrictionsOverride != null ? ov.climateRestrictionsOverride : AgricultureConfig.respectHnsClimate());
        adminAgri.putInt("matrixOverrideCount", ov.cropMatrixOverrides.size());
        t.put("adminBalancing", adminAgri);

        return t;
    }

    private static CompoundTag encodeClimate(ClimateSnapshot c) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("hnsLoaded", c.hnsLoaded());
        t.putString("date", c.dateLabel());
        t.putDouble("lat", c.latitude());
        t.putDouble("lon", c.longitude());
        t.putString("region", c.regionName());
        t.putString("season", c.seasonName());
        t.putString("phase", c.phaseName());
        t.putString("weather", c.weatherName());
        t.putDouble("tempC", c.temperatureC());
        t.putDouble("moisture", c.soilMoisture());
        t.putBoolean("frost", c.frost());
        t.putBoolean("drought", c.drought());
        t.putBoolean("greenhouse", c.greenhouseProtected());
        t.putBoolean("heated", c.heatedGreenhouse());
        t.putBoolean("irrigated", c.irrigated());
        t.putDouble("suitability", c.cropSuitability());
        t.putBoolean("forbidsGrowth", c.forbidsOutdoorGrowth());
        t.putDouble("livestockStress", c.livestockStress());
        CompoundTag suits = new CompoundTag();
        c.cropSuitabilities().forEach(suits::putDouble);
        t.put("crops", suits);
        return t;
    }

    private static String resolveOwnerLabel(MinecraftServer server, WorldRegistry data, FarmEnterprise ent) {
        return switch (ent.type) {
            case MUNICIPAL_FARM -> data.getTownById(ent.townId).map(Town::name).orElse("Town");
            case STATE_FARM -> ent.nationId != null ? data.getNationById(ent.nationId).map(Nation::name).orElse("State") : "State";
            case PRIVATE_FARM, COLLECTIVE_FARM -> resolveName(server, ent.ownerId);
        };
    }

    @Nullable
    private static ServerLevel levelForDim(MinecraftServer server, ResourceLocation dim) {
        if (server == null || dim == null) return null;
        for (ServerLevel sl : server.getAllLevels()) {
            if (sl.dimension().location().equals(dim)) return sl;
        }
        return null;
    }

    @Nullable
    private static UUID resolvePlayerByNameOrUuid(MinecraftServer server, String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return UUID.fromString(raw.trim()); } catch (Exception ignored) {}
        ServerPlayer online = server.getPlayerList().getPlayerByName(raw.trim());
        if (online != null) return online.getUUID();
        if (server.getProfileCache() != null) {
            var opt = server.getProfileCache().get(raw.trim());
            if (opt.isPresent()) return opt.get().getId();
        }
        return null;
    }

    private static String resolveName(MinecraftServer server, @Nullable UUID id) {
        if (id == null) return "—";
        if (server != null) {
            ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null) return sp.getGameProfile().getName();
            if (server.getProfileCache() != null) {
                var opt = server.getProfileCache().get(id);
                if (opt.isPresent() && opt.get().getName() != null) return opt.get().getName();
            }
        }
        return id.toString().substring(0, 8);
    }
}
