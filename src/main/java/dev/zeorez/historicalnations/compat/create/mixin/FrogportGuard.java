package dev.zeorez.historicalnations.compat.create.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.zeorez.historicalnations.compat.create.CreateMachineOwnership;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.industry.IndustryBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "com.simibubi.create.content.logistics.packagePort.frogport.FrogportBlockEntity", remap = false)
abstract class FrogportGuard {
    @WrapMethod(method = "getAdjacentInventory")
    private IItemHandler hnc$guardAdjacent(Direction side, Operation<IItemHandler> original) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            BlockPos target = self.getBlockPos().relative(side);
            if (!CreateProtectionLogic.canTransferItems(level, self.getBlockPos(), self, target, false)) {
                return null;
            }
            return IndustryBridge.withAutomationActor(
                    CreateMachineOwnership.resolveOwner(level, self.getBlockPos(), self),
                    () -> original.call(side)
            );
        }
        return original.call(side);
    }
}
