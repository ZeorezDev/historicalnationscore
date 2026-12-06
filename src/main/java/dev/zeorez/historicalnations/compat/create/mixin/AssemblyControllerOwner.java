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

@Mixin(targets = {"com.simibubi.create.content.contraptions.bearing.BearingContraption", "com.simibubi.create.content.contraptions.piston.PistonContraption", "com.simibubi.create.content.contraptions.mounted.MountedContraption"}, remap = false)
abstract class AssemblyControllerOwner {
    @Inject(method="assemble",at=@At("HEAD"))
    private void hnc$controller(Level world,BlockPos controller,CallbackInfoReturnable<Boolean> cir) {
        if(world instanceof ServerLevel level) ((ContraptionOwnerAccess)this).hnc$setOwnerId(CreateMachineOwnership.resolveOwner(level,controller,null));
    }
}
