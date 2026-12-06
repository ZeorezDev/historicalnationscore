package dev.zeorez.historicalnations.compat.create;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Safe public bridge into the optional Create 6.0.8 compatibility subsystem.
 * Contains zero direct imports of com.simibubi.create.* so Historical Nations Core
 * boots and operates cleanly when Create is not installed.
 */
public final class CreateCompat {
    private static volatile Boolean cachedLoaded;

    private CreateCompat() {}

    public static boolean isCreateLoaded() {
        Boolean v = cachedLoaded;
        if (v == null) {
            ModList list = ModList.get();
            if (list == null) return false;
            v = list.isLoaded("create");
            cachedLoaded = v;
        }
        return v;
    }

    public static void init() {
        dev.zeorez.historicalnations.industry.FactoryAccessDelegate.install();
        if (isCreateLoaded()) {
            CreateEventHooks.register();
            CreateMachineTracker.install();
        }
    }

    public static void refreshFactoryMachines(net.minecraft.server.MinecraftServer server, dev.zeorez.historicalnations.industry.FactoryRegistry.Factory factory) {
        if (isCreateLoaded()) {
            CreateMachineTracker.refreshFactoryMachines(server, factory);
        }
    }

    public static int rescanLoadedFactoryChunks(net.minecraft.server.MinecraftServer server) {
        return isCreateLoaded() ? CreateMachineTracker.rescanLoadedFactoryChunks(server) : 0;
    }

    public static boolean isAllowedOnFarmParcel(BlockState state) {
        return CreateMachinePolicy.isAllowedOnFarmParcel(state);
    }

    public static CreateMachinePolicy.Category classifyBlock(BlockState state) {
        return CreateMachinePolicy.classify(state);
    }

    public static boolean isProductionMachine(BlockState state) {
        CreateMachinePolicy.Category cat = CreateMachinePolicy.classify(state);
        return cat == CreateMachinePolicy.Category.HEAVY_INDUSTRIAL
                || cat == CreateMachinePolicy.Category.AGRICULTURAL;
    }

    @Nullable
    public static UUID resolveBlockEntityOwner(ServerLevel level, BlockPos pos, @Nullable BlockEntity be) {
        return CreateMachineOwnership.resolveOwner(level, pos, be);
    }
}
