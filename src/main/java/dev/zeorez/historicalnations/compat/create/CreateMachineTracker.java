package dev.zeorez.historicalnations.compat.create;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlockEntity;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryApproval;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Factory;
import dev.zeorez.historicalnations.industry.FactoryRegistry.MachineRecord;
import dev.zeorez.historicalnations.industry.FactoryRegistry.MachineState;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Event-driven Create 6.0.8 machine index & live telemetry sampler.
 * Never scans the entire world per tick and never force-loads unloaded chunks.
 */
public final class CreateMachineTracker implements CreateEventHooks.LifecycleHook, CreateProtectionLogic.MachineTelemetryHook {
    private static final CreateMachineTracker INSTANCE = new CreateMachineTracker();

    private record ChunkKey(ResourceLocation dim, int x, int z) {}
    private static final ArrayDeque<ChunkKey> PENDING_CHUNK_SCANS = new ArrayDeque<>();
    private static final Set<ChunkKey> QUEUED_SET = new HashSet<>();
    private static boolean installed = false;

    private CreateMachineTracker() {}

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        CreateEventHooks.setLifecycleHook(INSTANCE);
        CreateProtectionLogic.setTelemetryHook(INSTANCE);
        MinecraftForge.EVENT_BUS.addListener(CreateMachineTracker::onServerTick);
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) {
            return;
        }
        MinecraftServer server = event.getServer();
        int batch = Math.max(1, TerritoryConfig.INDUSTRY_PERF_CHUNK_SCAN_BATCH_PER_TICK.get());
        for (int i = 0; i < batch && !PENDING_CHUNK_SCANS.isEmpty(); i++) {
            ChunkKey ck = PENDING_CHUNK_SCANS.poll();
            if (ck == null) break;
            QUEUED_SET.remove(ck);
            scanLoadedChunk(server, ck);
        }
    }

    private static void scanLoadedChunk(MinecraftServer server, ChunkKey ck) {
        ServerLevel level = null;
        for (ServerLevel sl : server.getAllLevels()) {
            if (sl.dimension().location().equals(ck.dim)) {
                level = sl;
                break;
            }
        }
        if (level == null || !level.getChunkSource().hasChunk(ck.x, ck.z)) return;
        LevelChunk chunk = level.getChunkSource().getChunkNow(ck.x, ck.z);
        if (chunk == null) return;

        FactoryRegistry reg = FactoryRegistry.get(server);
        String dimStr = ck.dim.toString();

        // Remove stale records in this chunk whose block is no longer a production machine
        List<String> stale = new ArrayList<>();
        for (Factory f : reg.factories.values()) {
            for (MachineRecord m : f.machines.values()) {
                if (m.dimension.equals(dimStr) && (m.x >> 4) == ck.x && (m.z >> 4) == ck.z) {
                    BlockState st = chunk.getBlockState(m.pos());
                    if (!CreateCompat.isProductionMachine(st)) {
                        stale.add(m.key());
                    }
                }
            }
        }
        for (String key : stale) {
            reg.unregisterMachine(key);
        }

        // Index all loaded Create production BlockEntities in this chunk (O(blockEntities), zero full-chunk block scan)
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            BlockState st = be.getBlockState();
            if (!CreateCompat.isProductionMachine(st)) continue;
            indexMachineAt(level, be.getBlockPos(), st, be, CreateMachineOwnership.resolveOwner(level, be.getBlockPos(), be));
        }
    }

    public static void indexMachineAt(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            @Nullable BlockEntity be,
            @Nullable UUID actorId
    ) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) return;
        if (!CreateCompat.isProductionMachine(state)) return;
        Optional<ParcelView> parcelOpt = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos);
        if (parcelOpt.isEmpty()) return;

        FactoryRegistry reg = FactoryRegistry.get(level.getServer());
        Factory factory = reg.at(parcelOpt.get());
        if (factory == null) return;

        ResourceLocation blockKey = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        String blockId = blockKey != null ? blockKey.toString() : "create:machine";
        String cat = CreateMachinePolicy.classify(state).name();
        String key = FactoryRegistry.machineKey(level.dimension().location(), pos);

        MachineRecord rec = factory.machines.get(key);
        if (rec == null) {
            rec = new MachineRecord(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ(), blockId, cat);
        } else {
            rec.blockId = blockId;
            rec.category = cat;
        }
        if (actorId != null) rec.ownerId = actorId;
        rec.lastSeenMs = System.currentTimeMillis();
        sampleLiveMachineState(level, pos, state, be != null ? be : level.getBlockEntity(pos), rec);
        reg.registerMachine(factory, rec);
    }

    public static void sampleLiveMachineState(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            @Nullable BlockEntity be,
            MachineRecord rec
    ) {
        if (!level.isLoaded(pos)) {
            rec.state = MachineState.UNLOADED;
            rec.rpm = 0;
            rec.overstressed = false;
            return;
        }

        // Check zone violation first
        String violation = CreateMachinePolicy.checkZoneViolation(level, pos, state, false);
        if (violation != null) {
            rec.state = MachineState.BLOCKED;
            rec.statusReason = violation;
            return;
        }

        if (FactoryApproval.holdsPower(level, pos)) {
            rec.state = MachineState.BLOCKED;
            rec.statusReason = FactoryApproval.HELD_KEY;
            rec.rpm = 0;
            return;
        }

        // Check owner permission if known
        UUID owner = rec.ownerId != null ? rec.ownerId : CreateMachineOwnership.resolveOwner(level, pos, be);
        if (owner != null && !CreateProtectionLogic.canActorPerformAt(level, pos, owner, "INTERACT", state)) {
            rec.state = MachineState.PERMISSION_DENIED;
            rec.statusReason = "hn.industry.err.machine_permission_denied";
            return;
        }

        if (be instanceof KineticBlockEntity kbe) {
            rec.rpm = kbe.getSpeed();
            rec.networkId = kbe.network != null ? kbe.network : 0L;
            rec.overstressed = kbe.isOverStressed();
            try {
                var net = kbe.getOrCreateNetwork();
                if (net != null) {
                    rec.stressCapacity = net.calculateCapacity();
                    rec.stressUsage = net.calculateStress();
                }
            } catch (Throwable ignored) {
                rec.stressCapacity = kbe.calculateAddedStressCapacity();
                rec.stressUsage = kbe.calculateStressApplied();
            }

            if (rec.overstressed) {
                rec.state = MachineState.OVERSTRESSED;
                rec.statusReason = "";
            } else if (Math.abs(rec.rpm) < 0.01f) {
                rec.state = MachineState.NO_POWER;
                rec.statusReason = "";
            } else {
                long sinceOp = System.currentTimeMillis() - rec.lastOperatedMs;
                rec.state = (rec.lastOperatedMs > 0 && sinceOp < 300_000L) ? MachineState.OPERATIONAL : MachineState.IDLE;
                rec.statusReason = "";
            }
            return;
        }

        if (be instanceof SteamEngineBlockEntity steam) {
            var shaft = steam.getShaft();
            if (steam.isValid() && shaft != null) {
                rec.networkId = shaft.network != null ? shaft.network : 0L;
                rec.rpm = Math.abs(shaft.getSpeed());
                rec.overstressed = shaft.isOverStressed();
                try {
                    var net = shaft.getOrCreateNetwork();
                    if (net != null) {
                        rec.stressCapacity = net.calculateCapacity();
                        rec.stressUsage = net.calculateStress();
                    }
                } catch (Throwable ignored) {
                    rec.stressCapacity = shaft.calculateAddedStressCapacity() * rec.rpm;
                    rec.stressUsage = 0f;
                }
                rec.state = rec.overstressed ? MachineState.OVERSTRESSED
                        : (rec.rpm >= 0.01f ? MachineState.OPERATIONAL : MachineState.IDLE);
            } else {
                rec.rpm = 0f;
                rec.stressCapacity = 0f;
                rec.stressUsage = 0f;
                rec.overstressed = false;
                rec.state = MachineState.IDLE;
            }
            return;
        }

        // Non-kinetic production blocks (e.g. Basin, Blaze Burner, Spout, Item Drain)
        long sinceOp = System.currentTimeMillis() - rec.lastOperatedMs;
        rec.state = (rec.lastOperatedMs > 0 && sinceOp < 300_000L) ? MachineState.OPERATIONAL : MachineState.IDLE;
    }

    /** Refreshes telemetry for a single factory strictly for already-loaded chunks (zero forced chunk loading). */
    public static void refreshFactoryMachines(MinecraftServer server, Factory factory) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get() || factory == null) return;
        Map<String, ServerLevel> levels = new HashMap<>();
        for (ServerLevel sl : server.getAllLevels()) {
            levels.put(sl.dimension().location().toString(), sl);
        }

        // First scan any currently loaded chunks belonging to this factory's parcels that aren't indexed yet
        Set<ChunkKey> loadedFactoryChunks = new HashSet<>();
        WorldRegistry data = WorldRegistry.get(server);
        for (UUID parcelId : factory.land.keySet()) {
            data.properties.parcelById(server, parcelId).ifPresent(pv -> {
                ServerLevel sl = levels.get(pv.dimension().toString());
                if (sl != null && sl.getChunkSource().hasChunk(pv.chunkX(), pv.chunkZ())) {
                    loadedFactoryChunks.add(new ChunkKey(pv.dimension(), pv.chunkX(), pv.chunkZ()));
                }
            });
        }
        for (ChunkKey ck : loadedFactoryChunks) {
            scanLoadedChunk(server, ck);
        }

        // Refresh live state of all tracked machines of this factory
        List<String> toRemove = new ArrayList<>();
        for (MachineRecord m : factory.machines.values()) {
            ServerLevel sl = levels.get(m.dimension);
            if (sl == null || !sl.getChunkSource().hasChunk(m.x >> 4, m.z >> 4)) {
                m.state = MachineState.UNLOADED;
                m.rpm = 0;
                continue;
            }
            BlockPos pos = m.pos();
            BlockState state = sl.getBlockState(pos);
            if (!CreateCompat.isProductionMachine(state)) {
                toRemove.add(m.key());
                continue;
            }
            sampleLiveMachineState(sl, pos, state, sl.getBlockEntity(pos), m);
        }
        FactoryRegistry reg = FactoryRegistry.get(server);
        for (String key : toRemove) {
            reg.unregisterMachine(key);
        }
    }

    /** Bounded admin rescan: strictly inspects ALREADY-LOADED chunks containing registered factories. */
    public static int rescanLoadedFactoryChunks(MinecraftServer server) {
        FactoryRegistry reg = FactoryRegistry.get(server);
        WorldRegistry data = WorldRegistry.get(server);
        Map<String, ServerLevel> levels = new HashMap<>();
        for (ServerLevel sl : server.getAllLevels()) {
            levels.put(sl.dimension().location().toString(), sl);
        }
        Set<ChunkKey> uniqueChunks = new HashSet<>();
        for (Factory f : reg.factories.values()) {
            for (UUID parcelId : f.land.keySet()) {
                data.properties.parcelById(server, parcelId).ifPresent(pv -> {
                    ServerLevel sl = levels.get(pv.dimension().toString());
                    if (sl != null && sl.getChunkSource().hasChunk(pv.chunkX(), pv.chunkZ())) {
                        uniqueChunks.add(new ChunkKey(pv.dimension(), pv.chunkX(), pv.chunkZ()));
                    }
                });
            }
        }
        for (ChunkKey ck : uniqueChunks) {
            scanLoadedChunk(server, ck);
        }
        return uniqueChunks.size();
    }

    @Override
    @Nullable
    public String checkPlacementLimits(ServerLevel level, BlockPos pos, BlockState placedState, @Nullable UUID actorId) {
        if (!TerritoryConfig.INDUSTRY_PERF_ENABLE_MACHINE_LIMITS.get()) return null;
        FactoryRegistry reg = FactoryRegistry.get(level.getServer());
        Optional<ParcelView> pv = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos);
        if (pv.isEmpty()) return null;
        Factory f = reg.at(pv.get());
        if (f != null && f.machines.size() >= TerritoryConfig.INDUSTRY_PERF_MAX_MACHINES_PER_FACTORY.get()) {
            return "hn.industry.err.machine_limit_factory";
        }
        int inPlot = 0;
        int byPlayer = 0;
        String dimStr = level.dimension().location().toString();
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        for (Factory any : reg.factories.values()) {
            for (MachineRecord m : any.machines.values()) {
                if (m.dimension.equals(dimStr) && (m.x >> 4) == cx && (m.z >> 4) == cz) inPlot++;
                if (actorId != null && actorId.equals(m.ownerId)) byPlayer++;
            }
        }
        if (inPlot >= TerritoryConfig.INDUSTRY_PERF_MAX_MACHINES_PER_PLOT.get()) {
            return "hn.industry.err.machine_limit_plot";
        }
        if (actorId != null && byPlayer >= TerritoryConfig.INDUSTRY_PERF_MAX_MACHINES_PER_PLAYER.get()) {
            return "hn.industry.err.machine_limit_player";
        }
        return null;
    }

    @Override
    public void onMachinePlaced(ServerLevel level, BlockPos pos, BlockState state, @Nullable BlockEntity be, @Nullable UUID actorId) {
        indexMachineAt(level, pos, state, be, actorId);
    }

    @Override
    public void onMachineRemoved(ServerLevel level, BlockPos pos, BlockState oldState) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) return;
        FactoryRegistry.get(level.getServer()).unregisterMachine(
                FactoryRegistry.machineKey(level.dimension().location(), pos));
    }

    @Override
    public void onChunkLoaded(ServerLevel level, int chunkX, int chunkZ) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) return;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        var link = data.territory(new dev.zeorez.historicalnations.core.Territory.Location(level.dimension().location(), chunkX, chunkZ));
        if (link == null) return;
        // Only queue chunks in towns that have at least one factory
        boolean townHasFactory = false;
        for (Factory f : data.industry.factories.values()) {
            if (f.town.equals(link.town())) {
                townHasFactory = true;
                break;
            }
        }
        if (!townHasFactory) return;
        ChunkKey ck = new ChunkKey(level.dimension().location(), chunkX, chunkZ);
        if (QUEUED_SET.add(ck)) {
            PENDING_CHUNK_SCANS.add(ck);
        }
    }

    @Override
    public void onChunkUnloaded(ServerLevel level, int chunkX, int chunkZ) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) return;
        String dimStr = level.dimension().location().toString();
        FactoryRegistry reg = FactoryRegistry.get(level.getServer());
        for (Factory f : reg.factories.values()) {
            for (MachineRecord m : f.machines.values()) {
                if (m.dimension.equals(dimStr) && (m.x >> 4) == chunkX && (m.z >> 4) == chunkZ) {
                    m.state = MachineState.UNLOADED;
                    m.rpm = 0;
                    m.overstressed = false;
                }
            }
        }
    }

    @Override
    public void onMachineBlocked(ServerLevel level, BlockPos pos, String stateCode, @Nullable String reasonKey) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) return;
        FactoryRegistry reg = FactoryRegistry.get(level.getServer());
        String key = FactoryRegistry.machineKey(level.dimension().location(), pos);
        Factory f = reg.factoryOwningMachine(key);
        if (f == null) return;
        MachineRecord m = f.machines.get(key);
        if (m == null) return;
        try {
            m.state = MachineState.valueOf(stateCode);
        } catch (IllegalArgumentException ignored) {
            m.state = MachineState.BLOCKED;
        }
        m.statusReason = reasonKey == null ? "" : reasonKey;
    }

    @Override
    public void onMachineOperated(ServerLevel level, BlockPos pos) {
        if (!TerritoryConfig.INDUSTRY_ENABLE_MACHINE_TRACKING.get()) return;
        FactoryRegistry reg = FactoryRegistry.get(level.getServer());
        String key = FactoryRegistry.machineKey(level.dimension().location(), pos);
        Factory f = reg.factoryOwningMachine(key);
        if (f == null) {
            // Machine might have been placed before factory was created — auto-index on operation!
            if (level.isLoaded(pos)) {
                BlockState st = level.getBlockState(pos);
                if (CreateCompat.isProductionMachine(st)) {
                    indexMachineAt(level, pos, st, level.getBlockEntity(pos), null);
                    f = reg.factoryOwningMachine(key);
                }
            }
        }
        if (f == null) return;
        MachineRecord m = f.machines.get(key);
        if (m != null) {
            m.lastOperatedMs = System.currentTimeMillis();
            m.state = MachineState.OPERATIONAL;
            m.statusReason = "";
        }
    }
}
