package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.population.PopulationService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.VillagerMakeLove;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VillagerMakeLove.class)
abstract class VillagerBirth {
    @Inject(method={"tryToGiveBirth","m_24629_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void historicalNationsBirth(ServerLevel level,Villager first,Villager second,CallbackInfo ci) {
        if(PopulationService.managedBirth(level,first,second)) ci.cancel();
    }
}
