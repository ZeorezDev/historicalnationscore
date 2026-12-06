package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity;
import com.simibubi.create.content.kinetics.crafter.RecipeGridHandler;
import com.simibubi.create.content.kinetics.crafter.RecipeGridHandler.GroupedItems;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(targets = "com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity", remap = false)
abstract class CrafterGuard {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void hnc$checkZone(CallbackInfo ci) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            ci.cancel();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/kinetics/crafter/RecipeGridHandler;tryToApplyRecipe(Lnet/minecraft/world/level/Level;Lcom/simibubi/create/content/kinetics/crafter/RecipeGridHandler$GroupedItems;)Lnet/minecraft/world/item/ItemStack;")
    )
    private ItemStack hnc$recordCraft(Level level, GroupedItems items) {
        ItemStack result = RecipeGridHandler.tryToApplyRecipe(level, items);
        if (result != null && !result.isEmpty()) {
            MechanicalCrafterBlockEntity crafter = (MechanicalCrafterBlockEntity) (Object) this;
            if (!crafter.isVirtual()) {
                FactoryProduction.record(crafter, null, List.of(result.copy()), null, "create:mechanical_crafter");
            }
        }
        return result;
    }
}
