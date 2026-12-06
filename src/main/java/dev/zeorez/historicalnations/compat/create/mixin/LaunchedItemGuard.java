package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.schematics.cannon.LaunchedItem;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateEventHooks;
import dev.zeorez.historicalnations.compat.create.CreateMachinePolicy;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.UUID;

@Mixin(targets = "com.simibubi.create.content.schematics.cannon.LaunchedItem", remap = false)
abstract class LaunchedItemGuard {
    @Shadow public BlockPos target;
    @Shadow abstract void place(Level world);

    @Redirect(
            method = "update",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/schematics/cannon/LaunchedItem;place(Lnet/minecraft/world/level/Level;)V")
    )
    private void hnc$guardLanding(LaunchedItem self, Level world) {
        if (world instanceof ServerLevel level && TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                && TerritoryConfig.CREATE_PROTECT_SCHEMATICANNON.get()) {
            UUID actor = CreateProtectionLogic.currentSchematicannonActor();
            BlockState toPlace = self instanceof LaunchedItem.ForBlockState fbs && fbs.state != null
                    ? fbs.state : Blocks.STONE.defaultBlockState();
            if (CreateMachinePolicy.checkZoneViolation(level, target, toPlace, false) != null) {
                return;
            }
            if (!CreateProtectionLogic.canActorPerformAt(level, target, actor, "BUILD", toPlace)) {
                return;
            }
            BlockState existing = level.getBlockState(target);
            if (!existing.isAir() && !CreateProtectionLogic.canActorPerformAt(level, target, actor, "DESTROY", existing)) {
                return;
            }
            place(world);
            CreateEventHooks.stampAndIndex(level, target, level.getBlockState(target), actor);
            return;
        }
        place(world);
    }
}
