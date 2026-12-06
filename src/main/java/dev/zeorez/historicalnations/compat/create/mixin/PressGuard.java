package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity;
import com.simibubi.create.content.kinetics.press.PressingRecipe;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;

@Mixin(targets = "com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity", remap = false)
abstract class PressGuard {
    @Unique private ItemStack hnc$worldInput = ItemStack.EMPTY;
    @Unique private ResourceLocation hnc$worldRecipeId;
    @Unique private ItemStack hnc$beltInput = ItemStack.EMPTY;
    @Unique private ResourceLocation hnc$beltRecipeId;

    @Inject(method = "tryProcessInWorld", at = @At("HEAD"), cancellable = true)
    private void hnc$allowWorldPress(ItemEntity itemEntity, boolean simulate, CallbackInfoReturnable<Boolean> cir) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            cir.setReturnValue(false);
            return;
        }
        hnc$worldInput = ItemStack.EMPTY;
        hnc$worldRecipeId = null;
        if (!simulate && itemEntity != null && !itemEntity.getItem().isEmpty()) {
            MechanicalPressBlockEntity press = (MechanicalPressBlockEntity) (Object) this;
            Optional<PressingRecipe> recipe = press.getRecipe(itemEntity.getItem());
            if (recipe.isPresent()) {
                hnc$worldInput = itemEntity.getItem().copy();
                hnc$worldRecipeId = recipe.get().getId();
            }
        }
    }

    @Inject(method = "tryProcessInWorld", at = @At("RETURN"))
    private void hnc$recordWorldPress(ItemEntity itemEntity, boolean simulate, CallbackInfoReturnable<Boolean> cir) {
        if (simulate || !cir.getReturnValueZ() || hnc$worldRecipeId == null) {
            hnc$worldInput = ItemStack.EMPTY;
            hnc$worldRecipeId = null;
            return;
        }
        MechanicalPressBlockEntity press = (MechanicalPressBlockEntity) (Object) this;
        ItemStack input = hnc$worldInput;
        ResourceLocation recipeId = hnc$worldRecipeId;
        hnc$worldInput = ItemStack.EMPTY;
        hnc$worldRecipeId = null;

        if (press.canProcessInBulk() || input.getCount() == 1) {
            if (!itemEntity.getItem().isEmpty()) {
                FactoryProduction.record(press, recipeId, List.of(itemEntity.getItem().copy()), input, "create:mechanical_press");
            }
        } else {
            press.getRecipe(input).ifPresent(r -> {
                ItemStack res = r.getResultItem(press.getLevel().registryAccess()).copy();
                if (!res.isEmpty()) {
                    FactoryProduction.record(press, recipeId, List.of(res), input, "create:mechanical_press");
                }
            });
        }
    }

    @Inject(method = "tryProcessOnBelt", at = @At("HEAD"), cancellable = true)
    private void hnc$allowBeltPress(TransportedItemStack input, List<ItemStack> outputs, boolean simulate, CallbackInfoReturnable<Boolean> cir) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            cir.setReturnValue(false);
            return;
        }
        hnc$beltInput = ItemStack.EMPTY;
        hnc$beltRecipeId = null;
        if (!simulate && input != null && !input.stack.isEmpty()) {
            MechanicalPressBlockEntity press = (MechanicalPressBlockEntity) (Object) this;
            press.getRecipe(input.stack).ifPresent(r -> {
                hnc$beltInput = input.stack.copy();
                hnc$beltRecipeId = r.getId();
            });
        }
    }

    @Inject(method = "tryProcessOnBelt", at = @At("RETURN"))
    private void hnc$recordBeltPress(TransportedItemStack input, List<ItemStack> outputs, boolean simulate, CallbackInfoReturnable<Boolean> cir) {
        ItemStack capturedInput = hnc$beltInput;
        ResourceLocation recipeId = hnc$beltRecipeId;
        hnc$beltInput = ItemStack.EMPTY;
        hnc$beltRecipeId = null;
        if (simulate || !cir.getReturnValueZ() || outputs == null || outputs.isEmpty()) return;
        MechanicalPressBlockEntity press = (MechanicalPressBlockEntity) (Object) this;
        FactoryProduction.record(press, recipeId, outputs, capturedInput, "create:mechanical_press");
    }
}
