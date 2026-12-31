package dev.zeorez.historicalnations.population;

import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import static dev.zeorez.historicalnations.population.PopulationData.*;

public final class WorkerOrders {
    public enum Order { DELIVER, REASSIGN, PAUSE, RESUME, DISMISS }

    public static boolean allowed(Mob worker,net.minecraft.core.BlockPos pos,boolean storage) {
        if(!(worker.level() instanceof net.minecraft.server.level.ServerLevel level)
                || !worker.getPersistentData().hasUUID("HncCitizen")) return true;
        if(pos==null || !level.hasChunkAt(pos)) return false;
        var data=PopulationData.get(level.getServer());
        var c=data.byEntity.get(worker.getUUID());
        if(c==null || c.state!=State.LOADED || c.job==null || c.employmentEnded || !c.id.equals(worker.getPersistentData().getUUID("HncCitizen"))
                || !Workforce.permitted(level,pos,c.town,c.job.employer(),c.id)
                || !dev.zeorez.historicalnations.property.ParcelProtection.permitsActor(level,pos,c.job.employer().actor(),
                        storage?"INTERACT":"DESTROY",level.getBlockState(pos))
                || WorldRegistry.get(level.getServer()).shops.atChest(level.dimension().location(),pos)!=null) return false;
        var designation=data.sites.get(PopulationSites.site(level,pos));
        if(designation!=null) {
            boolean entPublicDepot = storage && designation.use()==Use.FOOD && isEnterprisePublicWorker(level, c.id);
            if(!storage || designation.use()!=Use.FOOD || (!c.job.employer().municipal() && !entPublicDepot)) return false;
        }
        if(storage && !singleStorage(level,pos)) return false;
        try { return NativeWorkers.owns(worker,c.job.employer().actor()); }
        catch(ReflectiveOperationException | LinkageError ex) { return false; }
    }
    public static boolean breakBlock(net.minecraft.world.level.Level world,net.minecraft.core.BlockPos pos,
                                     boolean drops,net.minecraft.world.entity.Entity actor) {
        if(!(actor instanceof Mob worker) || !worker.getPersistentData().hasUUID("HncCitizen"))
            return world.destroyBlock(pos,drops,actor);
        if(!(world instanceof net.minecraft.server.level.ServerLevel level) || !allowed(worker,pos,false)) return false;
        var c=PopulationData.get(level.getServer()).byEntity.get(worker.getUUID());
        var employer=net.minecraftforge.common.util.FakePlayerFactory.get(level,
                new com.mojang.authlib.GameProfile(c.job.employer().actor(),"HNC Worker"));
        var event=new net.minecraftforge.event.level.BlockEvent.BreakEvent(level,pos,level.getBlockState(pos),employer);
        if(net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(event)) return false;
        var prevSrc = dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks.pushHarvestSource(
                dev.zeorez.historicalnations.agriculture.FarmModels.HarvestSource.NPC);
        try {
            return level.destroyBlock(pos,drops,employer);
        } finally {
            dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks.popHarvestSource(prevSrc);
        }
    }
    private static boolean isEnterprisePublicWorker(net.minecraft.server.level.ServerLevel level, UUID citizenId) {
        var ent = WorldRegistry.get(level.getServer()).agriculture.enterpriseForWorker(citizenId);
        return ent != null && ent.active && ent.type.isPublicOrCollective();
    }
    private static boolean singleStorage(net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos pos) {
        var state=level.getBlockState(pos);
        return !state.hasProperty(net.minecraft.world.level.block.ChestBlock.TYPE)
                || state.getValue(net.minecraft.world.level.block.ChestBlock.TYPE)==net.minecraft.world.level.block.state.properties.ChestType.SINGLE;
    }
    static Mob loaded(ServerPlayer player,Citizen c) {
        if(c.state!=State.LOADED || c.job==null || c.role!=Role.WORKER) return null;
        var entity=player.serverLevel().getEntity(c.entity);
        if(!(entity instanceof Mob mob) || !mob.isAlive() || !mob.getPersistentData().hasUUID("HncCitizen")
                || !c.id.equals(mob.getPersistentData().getUUID("HncCitizen"))) return null;
        return mob;
    }
    public static int execute(ServerPlayer player,UUID citizen,Order order) {
        var level=player.serverLevel();
        var data=PopulationData.get(player.server);
        var c=data.citizens.get(citizen);
        if(c==null || c.job==null || c.employmentEnded || !player.isAlive() || player.isSpectator()
                || !c.job.employer().actor().equals(player.getUUID())) return 0;
        var worker=loaded(player,c);
        if(worker==null || player.distanceToSqr(worker)>36 || !player.hasLineOfSight(worker)) return 0;
        try {
            if(!NativeWorkers.owns(worker,player.getUUID())) return 0;
            if(order==Order.DISMISS) {
                worker.getClass().getMethod("disband",net.minecraft.world.entity.player.Player.class,boolean.class,boolean.class)
                        .invoke(worker,player,false,false);
                return c.employmentEnded?1:0;
            }
            var site=Workforce.workplace(player,c.town);
            if(site==null || !Workforce.permitted(level,worker.blockPosition(),c.town,site)) return 0;
            if(order==Order.REASSIGN) {
                c.job=new Workforce.Job(c.job.id(),site,c.job.profession(),c.job.started());
                data.setDirty();
                return 1;
            }
            if(!site.equals(c.job.employer())) return 0;
            if(order==Order.PAUSE || order==Order.RESUME) {
                if(order==Order.RESUME && !worker.getPersistentData().getBoolean("HncWorkPause")) return 0;
                if(order==Order.PAUSE && worker.isNoAi()) return 0;
                worker.getPersistentData().putBoolean("HncWorkPause",order==Order.PAUSE);
                worker.setNoAi(order==Order.PAUSE);
                if(worker.isNoAi()) worker.getNavigation().stop();
                return 1;
            }
            var town=WorldRegistry.get(player.server).getTownById(c.town).orElse(null);
            if(town==null) return 0;
            var from=NativeWorkers.inventory(worker);
            for(var store:PopulationService.available(player.server,data,c.town,Use.FOOD)) {
                if(!store.dimension().equals(level.dimension().location().toString())
                        || !store.pos().closerToCenterThan(worker.position(),4)
                        || !store.pos().closerToCenterThan(player.position(),5)
                        || !town.mayor().equals(data.sites.get(store).author())) continue;
                if(!singleStorage(level,store.pos()) || WorldRegistry.get(player.server).shops
                        .atChest(level.dimension().location(),store.pos())!=null) continue;
                var target=level.getBlockEntity(store.pos());
                if(!(target instanceof Container to) || !to.stillValid(player)) continue;
                int moved=deposit(from,to);
                if(moved>0) {
                    level.updateNeighbourForOutputSignal(store.pos(),target.getBlockState().getBlock());
                    recordEnterpriseDelivery(player.server, c.id, moved);
                    return moved;
                }
            }
            // Also allow delivering physical harvests to registered FarmEnterprise storage containers
            var worldReg = WorldRegistry.get(player.server);
            var ent = worldReg.agriculture.enterpriseForWorker(c.id);
            if(ent != null && ent.active) {
                var dim = level.dimension().location();
                for(var link : ent.storages) {
                    if(!link.dimension().equals(dim)
                            || !link.pos().closerToCenterThan(worker.position(), 4)
                            || !link.pos().closerToCenterThan(player.position(), 5)) continue;
                    if(!singleStorage(level, link.pos()) || worldReg.shops.atChest(dim, link.pos()) != null) continue;
                    var target = level.getBlockEntity(link.pos());
                    if(!(target instanceof Container to) || !to.stillValid(player)) continue;
                    int moved = deposit(from, to);
                    if(moved > 0) {
                        level.updateNeighbourForOutputSignal(link.pos(), target.getBlockState().getBlock());
                        recordEnterpriseDelivery(player.server, c.id, moved);
                        return moved;
                    }
                }
            }
        } catch(ReflectiveOperationException | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Worker inventory unavailable",ex);
        }
        return 0;
    }
    private static void recordEnterpriseDelivery(net.minecraft.server.MinecraftServer server, UUID citizenId, int moved) {
        if (moved <= 0) return;
        var world = WorldRegistry.get(server);
        var ent = world.agriculture.enterpriseForWorker(citizenId);
        if (ent != null && ent.active) {
            long histDay = world.chronicle.calendar().currentEpochSeconds() / 86_400L;
            ent.recordNpcDelivery(histDay, moved);
            world.setDirty();
        }
    }
    /** One matching stack per explicit donation. Never create reserve credit or drop overflow. */
    static int deposit(Container from,Container to) {
        if(from==to) return 0;
        for(int i=0;i<from.getContainerSize();i++) {
            var food=from.getItem(i);
            if(food.isEmpty() || !food.is(PopulationService.FOOD) || PopulationConfig.foodUnits(food)<=0) continue;
            for(int j=0;j<to.getContainerSize();j++) {
                var existing=to.getItem(j);
                if(!to.canPlaceItem(j,food) || !existing.isEmpty() && !ItemStack.isSameItemSameTags(existing,food)) continue;
                int space=Math.min(food.getMaxStackSize(),to.getMaxStackSize())-existing.getCount();
                if(space<=0) continue;
                var removed=from.removeItem(i,Math.min(space,food.getCount()));
                if(removed.isEmpty()) continue;
                int count=removed.getCount();
                to.setItem(j,removed.copyWithCount(existing.getCount()+count));
                from.setChanged();
                to.setChanged();
                return count;
            }
        }
        return 0;
    }
}
