package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.belt.behaviour.BeltProcessingBehaviour.ProcessingResult;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.deployer.DeployerBlockEntity;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.simibubi.create.content.kinetics.deployer.BeltDeployerCallbacks", remap = false)
abstract class BeltDeployerGuard {
    @Inject(method = "whenItemHeld", at = @At("HEAD"), cancellable = true)
    private static void hnc$checkBeltDeployer(
            TransportedItemStack s,
            TransportedItemStackHandlerBehaviour i,
            DeployerBlockEntity blockEntity,
            CallbackInfoReturnable<ProcessingResult> cir
    ) {
        if (!CreateProtectionLogic.canStationaryMachineProcess(blockEntity.getLevel(), blockEntity.getBlockPos(), blockEntity, true)) {
            cir.setReturnValue(ProcessingResult.PASS);
        }
    }

    @Inject(method = "activate", at = @At("HEAD"), cancellable = true)
    private static void hnc$beforeActivate(
            TransportedItemStack transported,
            TransportedItemStackHandlerBehaviour handler,
            DeployerBlockEntity blockEntity,
            Recipe<?> recipe,
            CallbackInfo ci
    ) {
        if (!CreateProtectionLogic.canStationaryMachineProcess(blockEntity.getLevel(), blockEntity.getBlockPos(), blockEntity, true)) {
            ci.cancel();
        }
    }

    @Inject(method = "awardAdvancements", at = @At("HEAD"))
    private static void hnc$recordDeployerOutput(DeployerBlockEntity blockEntity, ItemStack created, CallbackInfo ci) {
        if (created == null || created.isEmpty() || blockEntity == null || blockEntity.getLevel() == null) return;
        ItemStack spawnedInput = blockEntity.getPlayer() != null ? blockEntity.getPlayer().getMainHandItem() : ItemStack.EMPTY;
        FactoryProduction.record(blockEntity, null, List.of(created.copy()), spawnedInput, "create:deployer");
    }
}
