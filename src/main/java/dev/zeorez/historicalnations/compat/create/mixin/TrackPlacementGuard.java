package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.trains.track.TrackPlacement;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.simibubi.create.content.trains.track.TrackPlacement", remap = false)
abstract class TrackPlacementGuard {
    @Inject(method = "tryConnect", at = @At("HEAD"), cancellable = true)
    private static void hnc$guardTrackPlacement(
            Level level,
            Player player,
            BlockPos pos2,
            BlockState state2,
            ItemStack stack,
            boolean girder,
            boolean maximiseTurn,
            CallbackInfoReturnable<TrackPlacement.PlacementInfo> cir
    ) {
        if (!(level instanceof ServerLevel sl) || player == null || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return;
        }
        if (!CreateProtectionLogic.canActorPerformAt(sl, pos2, player.getUUID(), "BUILD", state2)) {
            cir.setReturnValue(new TrackPlacement.PlacementInfo(com.simibubi.create.content.trains.track.TrackMaterial.fromItem(stack.getItem())).withMessage("not_allowed"));
            return;
        }
        CompoundTag itemTag = stack.getTag();
        if (itemTag != null && itemTag.contains("ConnectingFrom")) {
            BlockPos pos1 = NbtUtils.readBlockPos(itemTag.getCompound("ConnectingFrom").getCompound("Pos"));
            int steps = Math.max(1, Math.min(64, (int) Math.ceil(Math.sqrt(pos1.distSqr(pos2)))));
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                int x = (int) Math.round(pos1.getX() + (pos2.getX() - pos1.getX()) * t);
                int y = (int) Math.round(pos1.getY() + (pos2.getY() - pos1.getY()) * t);
                int z = (int) Math.round(pos1.getZ() + (pos2.getZ() - pos1.getZ()) * t);
                BlockPos sample = new BlockPos(x, y, z);
                if (!CreateProtectionLogic.canActorPerformAt(sl, sample, player.getUUID(), "BUILD", Blocks.RAIL.defaultBlockState())) {
                    cir.setReturnValue(new TrackPlacement.PlacementInfo(com.simibubi.create.content.trains.track.TrackMaterial.fromItem(stack.getItem())).withMessage("not_allowed"));
                    return;
                }
            }
        }
    }
}
