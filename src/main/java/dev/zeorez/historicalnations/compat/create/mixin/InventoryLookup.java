package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.compat.create.*;
import dev.zeorez.historicalnations.TerritoryConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import dev.zeorez.historicalnations.industry.IndustryBridge;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
@Mixin(targets = {"com.simibubi.create.foundation.blockEntity.behaviour.inventory.CapManipulationBehaviourBase"}, remap = false)
abstract class InventoryLookup {
    @WrapMethod(method="findNewCapability")
    private void hnc$lookup(Operation<Void> original) {
        var be=((BlockEntityBehaviour)(Object)this).blockEntity;
        if(be.getLevel() instanceof ServerLevel level) IndustryBridge.runWithAutomationActor(
            CreateMachineOwnership.resolveOwner(level,be.getBlockPos(),be),()->original.call());
        else original.call();
    }
}
