package dev.zeorez.historicalnations.population;

import net.minecraft.server.level.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import java.util.UUID;
import static dev.zeorez.historicalnations.population.PopulationData.*;

public final class WorkerLifecycle {
    private static Citizen citizen(Mob worker) {
        if(!(worker.level() instanceof ServerLevel level) || !worker.getPersistentData().hasUUID("HncCitizen")) return null;
        return PopulationData.get(level.getServer()).byEntity.get(worker.getUUID());
    }
    public static boolean canHire(Mob worker,Player buyer) {
        if(!worker.getPersistentData().hasUUID("HncCitizen")) return true;
        var c=citizen(worker);
        if(c==null || c.role!=Role.WORKER || !c.employmentEnded || c.state!=State.LOADED
                || !(buyer instanceof ServerPlayer player) || player.isSpectator()
                || worker.level()!=player.level() || player.distanceToSqr(worker)>64) return false;
        var site=Workforce.workplace(player,c.town);
        return site!=null && Workforce.permitted(player.serverLevel(),worker.blockPosition(),c.town,site);
    }
    public static void hired(Mob worker,Player buyer) {
        var c=citizen(worker);
        if(c==null || c.role!=Role.WORKER || !(buyer instanceof ServerPlayer player)) return;
        var site=Workforce.workplace(player,c.town);
        if(site==null) return;
        var key=net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(worker.getType());
        c.job=new Workforce.Job(UUID.randomUUID(),site,key.toString(),System.currentTimeMillis());
        c.employmentEnded=false;
        PopulationData.get(player.server).setDirty();
    }
    public static void dismissed(Mob worker) {
        var c=citizen(worker);
        if(c==null || c.role!=Role.WORKER || c.job==null) return;
        try {
            if(NativeWorkers.owns(worker,c.job.employer().actor())) return;
            c.employmentEnded=true;
            if(worker.getPersistentData().getBoolean("HncWorkPause")) {
                worker.getPersistentData().remove("HncWorkPause");
                worker.setNoAi(false);
            }
            PopulationData.get(((ServerLevel)worker.level()).getServer()).setDirty();
        } catch(ReflectiveOperationException ex) {
            c.state=State.QUARANTINED;
            PopulationData.get(((ServerLevel)worker.level()).getServer()).setDirty();
        }
    }
}
