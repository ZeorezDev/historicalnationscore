package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.createmod.catnip.data.Pair;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(targets = "com.simibubi.create.content.fluids.FluidNetwork", remap = false)
abstract class FluidNetworkGuard {
    @Shadow Level world;
    @Shadow BlockFace start;
    @Shadow List<Pair<BlockFace, LazyOptional<IFluidHandler>>> targets;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$guardFluidNetwork(CallbackInfo ci) {
        if (!(world instanceof ServerLevel level)
                || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                || !TerritoryConfig.CREATE_PROTECT_FLUID_TRANSFERS.get()) {
            return;
        }
        if (start == null) return;
        BlockPos pipePos = start.getPos();
        BlockPos sourceTankPos = start.getConnectedPos();
        if (!CreateProtectionLogic.canTransferFluids(level, pipePos, level.getBlockEntity(pipePos), sourceTankPos)) {
            ci.cancel();
            return;
        }
        if (targets != null && !targets.isEmpty()) {
            targets.removeIf(pair -> {
                BlockFace face = pair.getFirst();
                if (face == null) return false;
                BlockPos endPipe = face.getPos();
                BlockPos destTank = face.getConnectedPos();
                return !CreateProtectionLogic.canTransferFluids(level, endPipe, level.getBlockEntity(endPipe), destTank)
                        || !CreateProtectionLogic.canTransferFluids(level, pipePos, level.getBlockEntity(pipePos), destTank);
            });
        }
    }
}
