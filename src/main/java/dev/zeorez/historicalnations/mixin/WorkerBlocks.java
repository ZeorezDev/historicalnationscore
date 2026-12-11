package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.WorkerOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.talhanation.workers.entities.AbstractWorkerEntity",remap=false)
abstract class WorkerBlocks {
    @Redirect(method="finalizeBlockBreak",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;m_46953_(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"),
            require=0,remap=false)
    private boolean hnBreak(net.minecraft.world.level.Level level,BlockPos pos,boolean drops,net.minecraft.world.entity.Entity actor) {
        return WorkerOrders.breakBlock(level,pos,drops,actor);
    }
    @Redirect(method="finalizeBlockBreak",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"),
            require=0,remap=false)
    private boolean hnBreakDevelopment(net.minecraft.world.level.Level level,BlockPos pos,boolean drops,net.minecraft.world.entity.Entity actor) {
        return WorkerOrders.breakBlock(level,pos,drops,actor);
    }
    @Inject(method={"mineBlock","finalizeBlockBreak"},at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void hnCheckBlock(BlockPos pos,CallbackInfo ci) {
        if(!WorkerOrders.allowed((Mob)(Object)this,pos,false)) ci.cancel();
    }
}
