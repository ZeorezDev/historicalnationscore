package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.NativeWorkers;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.talhanation.recruits.network.MessageHireFromNobleVillager",remap=false)
abstract class WorkerTrade {
    @Shadow private ResourceLocation resource;

    @Inject(method="createRecruit",at=@At("HEAD"),cancellable=true,remap=false,require=0)
    private void hnWorkerTrade(ServerLevel level,Villager source,@Coerce Object noble,Player player,
                               @Coerce Object group,CallbackInfo ci) {
        if(NativeWorkers.intercept(level,source,noble,player,group,resource)) ci.cancel();
        else if(dev.zeorez.historicalnations.military.MilitaryService.nobleHire(level,source,player,resource)) ci.cancel();
    }
}
