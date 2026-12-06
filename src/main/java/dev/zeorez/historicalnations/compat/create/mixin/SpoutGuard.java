package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.fluids.spout.FillingBySpout;
import com.simibubi.create.content.fluids.spout.SpoutBlockEntity;
import com.simibubi.create.content.kinetics.belt.behaviour.BeltProcessingBehaviour.ProcessingResult;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.simibubi.create.content.fluids.spout.SpoutBlockEntity", remap = false)
abstract class SpoutGuard {
    @Inject(method = "whenItemHeld", at = @At("HEAD"), cancellable = true)
    private void hnc$checkSpoutZone(
            TransportedItemStack transported,
            TransportedItemStackHandlerBehaviour handler,
            CallbackInfoReturnable<ProcessingResult> cir
    ) {
        BlockEntity machine = (BlockEntity) (Object) this;
        if (!CreateProtectionLogic.canStationaryMachineProcess(machine.getLevel(), machine.getBlockPos(), machine, false)) {
            cir.setReturnValue(ProcessingResult.PASS);
        }
    }

    @Redirect(
            method = "whenItemHeld",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/fluids/spout/FillingBySpout;fillItem(Lnet/minecraft/world/level/Level;ILnet/minecraft/world/item/ItemStack;Lnet/minecraftforge/fluids/FluidStack;)Lnet/minecraft/world/item/ItemStack;")
    )
    private ItemStack hnc$recordSpoutFill(Level level, int requiredAmount, ItemStack stack, FluidStack availableFluid) {
        ItemStack inputCopy = stack.copy();
        ItemStack out = FillingBySpout.fillItem(level, requiredAmount, stack, availableFluid);
        if (out != null && !out.isEmpty()) {
            SpoutBlockEntity spout = (SpoutBlockEntity) (Object) this;
            FactoryProduction.record(spout, null, List.of(out.copy()), inputCopy, "create:spout");
        }
        return out;
    }
}
