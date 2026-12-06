package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = {"com.simibubi.create.content.kinetics.deployer.DeployerHandler"}, remap = false)
abstract class DeployerGuard {
    @Inject(method = "activate", at = @At("HEAD"), cancellable = true)
    private static void hnc$check(
            DeployerFakePlayer player,
            Vec3 center,
            BlockPos target,
            Vec3 extension,
            @org.spongepowered.asm.mixin.injection.Coerce Object mode,
            CallbackInfo ci
    ) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get() || !TerritoryConfig.CREATE_PROTECT_DEPLOYERS.get()) {
            return;
        }
        var level = player.serverLevel();
        var actor = player.getUUID();
        BlockPos originPos = BlockPos.containing(center);
        BlockState targetState = level.getBlockState(target);
        boolean isPunch = ((Enum<?>) mode).name().equals("PUNCH");
        String action = isPunch ? "DESTROY"
                : (player.getMainHandItem().getItem() instanceof BlockItem ? "BUILD" : "INTERACT");
        BlockState checkState = action.equals("BUILD") && player.getMainHandItem().getItem() instanceof BlockItem bi
                ? bi.getBlock().defaultBlockState()
                : targetState;

        if (!CreateProtectionLogic.canActorPerformAt(level, originPos, actor, "INTERACT", level.getBlockState(originPos))
                || !CreateProtectionLogic.canActorPerformAt(level, target, actor, action, checkState)) {
            ci.cancel();
            return;
        }
        if ("BUILD".equals(action)) {
            if (dev.zeorez.historicalnations.compat.create.CreateMachinePolicy.checkZoneViolation(level, target, checkState, false) != null) {
                ci.cancel();
            }
        }
    }
}
