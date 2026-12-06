package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.api.registry.CreateBuiltInRegistries;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.fan.IAirCurrentSource;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessingType;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.simibubi.create.content.kinetics.fan.processing.FanProcessing", remap = false)
abstract class FanProcessingGuard {
    @Inject(
            method = "applyProcessing(Lnet/minecraft/world/entity/item/ItemEntity;Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void hnc$checkEntityFanZone(ItemEntity entity, FanProcessingType type, CallbackInfoReturnable<Boolean> cir) {
        if (!isFanZoneAllowed(entity.level(), entity.blockPosition())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "applyProcessing(Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;Lnet/minecraft/world/level/Level;Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;)Lcom/simibubi/create/content/kinetics/belt/behaviour/TransportedItemStackHandlerBehaviour$TransportedResult;",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void hnc$checkBeltFanZone(TransportedItemStack transported, Level world, FanProcessingType type, CallbackInfoReturnable<TransportedResult> cir) {
        IAirCurrentSource src = CreateProtectionLogic.currentFanSource();
        BlockPos pos = src != null ? src.getAirCurrentPos() : null;
        if (pos != null && !isFanZoneAllowed(world, pos)) {
            cir.setReturnValue(TransportedResult.doNothing());
        }
    }

    @Redirect(
            method = "applyProcessing(Lnet/minecraft/world/entity/item/ItemEntity;Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;)Z",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;process(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;)Ljava/util/List;")
    )
    private static List<ItemStack> hnc$recordEntityFan(FanProcessingType type, ItemStack stack, Level level, ItemEntity entity, FanProcessingType ignored) {
        ItemStack inputCopy = stack.copy();
        List<ItemStack> result = type.process(stack, level);
        recordFanOutput(level, entity.blockPosition(), type, inputCopy, result);
        return result;
    }

    @Redirect(
            method = "applyProcessing(Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;Lnet/minecraft/world/level/Level;Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;)Lcom/simibubi/create/content/kinetics/belt/behaviour/TransportedItemStackHandlerBehaviour$TransportedResult;",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;process(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;)Ljava/util/List;")
    )
    private static List<ItemStack> hnc$recordBeltFan(FanProcessingType type, ItemStack stack, Level level, TransportedItemStack transported, Level ignoredWorld, FanProcessingType ignoredType) {
        ItemStack inputCopy = stack.copy();
        List<ItemStack> result = type.process(stack, level);
        IAirCurrentSource src = CreateProtectionLogic.currentFanSource();
        BlockPos pos = src != null ? src.getAirCurrentPos() : null;
        if (pos != null) {
            recordFanOutput(level, pos, type, inputCopy, result);
        }
        return result;
    }

    private static boolean isFanZoneAllowed(Level world, BlockPos fallbackPos) {
        if (!(world instanceof ServerLevel sl)) return true;
        IAirCurrentSource src = CreateProtectionLogic.currentFanSource();
        BlockPos fanPos = src != null && src.getAirCurrentPos() != null ? src.getAirCurrentPos() : fallbackPos;
        BlockEntity be = sl.isLoaded(fanPos) ? sl.getBlockEntity(fanPos) : null;
        return CreateProtectionLogic.canStationaryMachineProcess(sl, fanPos, be, false);
    }

    private static void recordFanOutput(Level world, BlockPos fallbackPos, FanProcessingType type, ItemStack input, List<ItemStack> outputs) {
        if (!(world instanceof ServerLevel sl) || outputs == null || outputs.isEmpty()) return;
        IAirCurrentSource src = CreateProtectionLogic.currentFanSource();
        BlockPos fanPos = src != null && src.getAirCurrentPos() != null ? src.getAirCurrentPos() : fallbackPos;
        ResourceLocation typeId = CreateBuiltInRegistries.FAN_PROCESSING_TYPE.getKey(type);
        ResourceLocation recipeId = ResourceLocation.fromNamespaceAndPath("create",
                "fan_" + (typeId != null ? typeId.getPath() : "bulk"));
        FactoryProduction.recordAt(sl, fanPos, ResourceLocation.fromNamespaceAndPath("create", "encased_fan"),
                recipeId, outputs, input, "create:encased_fan");
    }
}
