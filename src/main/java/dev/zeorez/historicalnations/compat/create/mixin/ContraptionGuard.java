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
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import java.util.UUID;
@Mixin(targets = {"com.simibubi.create.content.contraptions.Contraption"}, remap = false)
abstract class ContraptionGuard implements ContraptionOwnerAccess {
    @Unique private UUID hnc$owner;
    public UUID hnc$getOwnerId() { return hnc$owner; }
    public void hnc$setOwnerId(UUID owner) { hnc$owner=owner; }

    @Inject(method="readNBT",at=@At("RETURN"))
    private void hnc$load(Level world,CompoundTag tag,boolean spawn,CallbackInfo ci) {
        hnc$owner=tag.hasUUID("HncAssemblyOwner")?tag.getUUID("HncAssemblyOwner"):null;
    }
    @Inject(method="writeNBT",at=@At("RETURN"))
    private void hnc$save(boolean spawn,CallbackInfoReturnable<CompoundTag> cir) {
        if(hnc$owner!=null) cir.getReturnValue().putUUID("HncAssemblyOwner",hnc$owner);
    }
    @Inject(method="searchMovedStructure",at=@At("RETURN"),cancellable=true)
    private void hnc$verify(Level world,BlockPos pos,Direction forced,CallbackInfoReturnable<Boolean> cir) {
        if(!(world instanceof ServerLevel level) || !cir.getReturnValueZ() || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                || !TerritoryConfig.CREATE_PROTECT_MOVING_CONTRAPTIONS.get()) return;
        Contraption c=(Contraption)(Object)this;
        UUID actor=CreateProtectionLogic.resolveContraptionOwner(level,c);
        if(!CreateProtectionLogic.checkContraptionLimit(level,pos,actor)) { cir.setReturnValue(false); return; }
        for(var local:c.getBlocks().keySet()) {
            BlockPos target=c.anchor.offset(local);
            if(!CreateProtectionLogic.canActorPerformAt(level,target,actor,"DESTROY",level.getBlockState(target))) {
                cir.setReturnValue(false); return;
            }
        }
    }
}
