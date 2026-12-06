package dev.zeorez.historicalnations.compat.create;

import dev.zeorez.historicalnations.TerritoryConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Forge event listeners registered exclusively when Create 6.0.8 is installed.
 * Enforces machine zone placement policies, configurable machine limits, ownership metadata stamping,
 * and forwards block/chunk lifecycle events to the event-driven Create machine index.
 */
public final class CreateEventHooks {
    public interface LifecycleHook {
        @Nullable
        String checkPlacementLimits(ServerLevel level, BlockPos pos, BlockState placedState, @Nullable UUID actorId);

        void onMachinePlaced(ServerLevel level, BlockPos pos, BlockState state, @Nullable BlockEntity be, @Nullable UUID actorId);

        void onMachineRemoved(ServerLevel level, BlockPos pos, BlockState oldState);

        void onChunkLoaded(ServerLevel level, int chunkX, int chunkZ);

        void onChunkUnloaded(ServerLevel level, int chunkX, int chunkZ);
    }

    private static volatile LifecycleHook lifecycleHook = new LifecycleHook() {
        @Override
        public @Nullable String checkPlacementLimits(ServerLevel level, BlockPos pos, BlockState placedState, @Nullable UUID actorId) {
            return null;
        }

        @Override
        public void onMachinePlaced(ServerLevel level, BlockPos pos, BlockState state, @Nullable BlockEntity be, @Nullable UUID actorId) {}

        @Override
        public void onMachineRemoved(ServerLevel level, BlockPos pos, BlockState oldState) {}

        @Override
        public void onChunkLoaded(ServerLevel level, int chunkX, int chunkZ) {}

        @Override
        public void onChunkUnloaded(ServerLevel level, int chunkX, int chunkZ) {}
    };

    private static boolean registered = false;

    private CreateEventHooks() {}

    public static void setLifecycleHook(LifecycleHook hook) {
        lifecycleHook = hook;
    }

    public static LifecycleHook lifecycle() {
        return lifecycleHook;
    }

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, CreateEventHooks::onBlockPlace);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, CreateEventHooks::afterBlockPlace);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.MONITOR, CreateEventHooks::onBlockBreak);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, CreateEventHooks::onRightClickBlock);
        MinecraftForge.EVENT_BUS.addListener(CreateEventHooks::onChunkLoad);
        MinecraftForge.EVENT_BUS.addListener(CreateEventHooks::onChunkUnload);
    }

    private static boolean isCreateBlock(BlockState state) {
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return key != null && "create".equals(key.getNamespace());
    }

    private static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return;
        }
        ServerPlayer sp = event.getEntity() instanceof ServerPlayer player ? player : null;
        UUID actorId = sp != null ? sp.getUUID() : null;
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (BlockSnapshot snap : multi.getReplacedBlockSnapshots()) {
                BlockState placed = level.getBlockState(snap.getPos());
                if (!validateSinglePlacement(level, snap.getPos(), placed, actorId)) {
                    event.setCanceled(true);
                    syncPlayerInventory(sp);
                    return;
                }
            }
        } else {
            if (!validateSinglePlacement(level, event.getPos(), event.getPlacedBlock(), actorId)) {
                event.setCanceled(true);
                syncPlayerInventory(sp);
            }
        }
    }

    private static void syncPlayerInventory(@Nullable ServerPlayer player) {
        if (player == null || player.server == null) return;
        // Re-sync on the same tick and next tick so survival clients never show a ghost-consumed machine stack.
        player.inventoryMenu.sendAllDataToRemote();
        player.server.execute(() -> {
            if (!player.isRemoved()) {
                player.inventoryMenu.sendAllDataToRemote();
            }
        });
    }

    private static boolean validateSinglePlacement(
            ServerLevel level,
            BlockPos pos,
            BlockState placedState,
            @Nullable UUID actorId
    ) {
        String zoneError = CreateMachinePolicy.checkZoneViolation(level, pos, placedState, false);
        if (zoneError != null) {
            if (actorId != null) {
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(actorId);
                if (player != null) {
                    player.displayClientMessage(Component.translatable(zoneError), true);
                }
            }
            return false;
        }

        if (CreateCompat.isProductionMachine(placedState)) {
            String limitError = lifecycleHook.checkPlacementLimits(level, pos, placedState, actorId);
            if (limitError != null) {
                if (actorId != null) {
                    ServerPlayer player = level.getServer().getPlayerList().getPlayer(actorId);
                    if (player != null) {
                        player.displayClientMessage(Component.translatable(limitError), true);
                    }
                }
                return false;
            }
        }
        return true;
    }

    private static void afterBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        UUID actorId = event.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (BlockSnapshot snap : multi.getReplacedBlockSnapshots()) {
                stampAndIndex(level, snap.getPos(), level.getBlockState(snap.getPos()), actorId);
            }
        } else {
            stampAndIndex(level, event.getPos(), event.getPlacedBlock(), actorId);
        }
    }

    public static void stampAndIndex(ServerLevel level, BlockPos pos, BlockState state, @Nullable UUID actorId) {
        if (!isCreateBlock(state)) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null && CreateMachineOwnership.isRealActor(actorId)) {
            CreateMachineOwnership.stampPlacement(level, pos, be, actorId, null);
        }
        lifecycleHook.onMachinePlaced(level, pos, state, be, actorId);
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        if (isCreateBlock(event.getState())) {
            lifecycleHook.onMachineRemoved(level, event.getPos(), event.getState());
        }
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);

        // 1. Pre-check Create BlockItem placement BEFORE BlockItem.place() / shrink(1) runs,
        //    so survival players NEVER lose their machine item when placement is denied.
        ItemStack held = event.getItemStack();
        if (!held.isEmpty() && held.getItem() instanceof BlockItem blockItem) {
            BlockState toPlace = blockItem.getBlock().defaultBlockState();
            if (isCreateBlock(toPlace)) {
                BlockPos placePos = (state.canBeReplaced() || event.getFace() == null)
                        ? pos
                        : pos.relative(event.getFace());
                if (!validateSinglePlacement(level, placePos, toPlace, player.getUUID())) {
                    event.setUseItem(Event.Result.DENY);
                    if (player.isSecondaryUseActive() || !isCreateBlock(state)) {
                        event.setUseBlock(Event.Result.DENY);
                    }
                    event.setCanceled(true);
                    syncPlayerInventory(player);
                    return;
                }
            }
        }

        if (!isCreateBlock(state)) return;

        // 2. Allow riding seats / opening sliding doors where ParcelProtection permits INTERACT,
        //    otherwise block unauthorized wrenching/extracting/operating on protected Create machines.
        if (!CreateProtectionLogic.canActorPerformAt(level, pos, player.getUUID(), "INTERACT", state)) {
            event.setUseBlock(Event.Result.DENY);
            event.setUseItem(Event.Result.DENY);
            event.setCanceled(true);
            syncPlayerInventory(player);
            CreateMachinePolicy.notifyRestricted(level, player.getUUID(), "hn.industry.err.machine_permission_denied");
        }
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            lifecycleHook.onChunkLoaded(level, event.getChunk().getPos().x, event.getChunk().getPos().z);
        }
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            lifecycleHook.onChunkUnloaded(level, event.getChunk().getPos().x, event.getChunk().getPos().z);
        }
    }
}
