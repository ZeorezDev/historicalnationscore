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
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import net.minecraft.world.item.ItemStack;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
@Mixin(targets = {"com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour"}, remap = false)
abstract class InventoryGuard {
    @WrapMethod(method="insert")
    private ItemStack hnc$insert(ItemStack stack,Operation<ItemStack> original) {
        var self=(InvManipulationBehaviour)(Object)this;
        var be=self.blockEntity;
        if(!(be.getLevel() instanceof ServerLevel level)) return original.call(stack);
        var target=self.getTarget().getOpposite().getPos();
        if(!CreateProtectionLogic.canTransferItems(level,be.getBlockPos(),be,target,false)) return stack;
        var actor=CreateMachineOwnership.resolveOwner(level,be.getBlockPos(),be);
        return IndustryBridge.withAutomationActor(actor,()->original.call(stack));
    }
    @Inject(method="extract(Lcom/simibubi/create/foundation/item/ItemHelper$ExtractionCountMode;ILjava/util/function/Predicate;)Lnet/minecraft/world/item/ItemStack;",at=@At("HEAD"),cancellable=true)
    private void hnc$extract(CallbackInfoReturnable<ItemStack> cir) {
        var self=(InvManipulationBehaviour)(Object)this;
        var be=self.blockEntity;
        if(be.getLevel() instanceof ServerLevel level && !CreateProtectionLogic.canTransferItems(level,be.getBlockPos(),be,self.getTarget().getOpposite().getPos(),true))
            cir.setReturnValue(ItemStack.EMPTY);
    }
}
