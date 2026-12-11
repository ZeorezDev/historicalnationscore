package dev.zeorez.historicalnations.population;

import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;
import static dev.zeorez.historicalnations.population.PopulationData.*;

/** Optional Workers 2.1 / Recruits 1.15 bridge. No external types in class signatures. */
public final class NativeWorkers {
    private static Class<?> recruits(String name) throws ClassNotFoundException {
        return Class.forName("com.talhanation.recruits."+name);
    }
    static SimpleContainer inventory(Mob worker) throws ReflectiveOperationException {
        return (SimpleContainer)worker.getClass().getMethod("getInventory").invoke(worker);
    }
    static boolean working(Mob worker) {
        try { return (boolean)worker.getClass().getMethod("isWorking").invoke(worker); }
        catch(ReflectiveOperationException | LinkageError unavailable) { return false; }
    }
    static boolean owns(Mob worker,UUID actor) throws ReflectiveOperationException {
        return actor.equals(worker.getClass().getMethod("getOwnerUUID").invoke(worker));
    }
    public static boolean intercept(ServerLevel level,Villager source,Object trader,Player buyer,
                                    Object group,ResourceLocation key) {
        if(source==null || !source.getPersistentData().hasUUID("HncCitizen")
                || key==null || !"workers".equals(key.getNamespace())) return false;
        if(!(buyer instanceof ServerPlayer player)) return true;
        try {
            if(convert(level,source,trader,player,group,key)) return true;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Worker trade failed for {}",source.getUUID(),ex);
        }
        player.sendSystemMessage(Component.translatable("hn.workforce.rejected"));
        return true;
    }
    private static boolean convert(ServerLevel level,Villager source,Object trader,ServerPlayer player,
                                   Object group,ResourceLocation key) throws ReflectiveOperationException {
        if(!(trader instanceof Mob noble) || group==null || !player.isAlive() || player.isSpectator() || !noble.isAlive()
                || level.getEntity(noble.getUUID())!=noble
                || player.level()!=level || noble.level()!=level || source.level()!=level
                || !source.isAlive() || source.isBaby() || source.isPassenger() || source.isVehicle()
                || source.isSleeping() || source.isTrading() || source.isLeashed()
                || player.distanceToSqr(source)>64 || player.distanceToSqr(noble)>64
                || !Workforce.professions().contains(key.toString())) return false;
        var data=PopulationData.get(level.getServer());
        var c=data.byEntity.get(source.getUUID());
        if(level.getEntity(source.getUUID())!=source || c==null || !c.id.equals(source.getPersistentData().getUUID("HncCitizen")) || !Workforce.available(c)) return false;
        var site=Workforce.workplace(player,c.town);
        if(site==null || !Workforce.permitted(level,source.blockPosition(),c.town,site)) return false;
        var groupType=recruits("world.RecruitsGroup");
        if(!player.getUUID().equals(groupType.getMethod("getPlayerUUID").invoke(group))) return false;
        var groupId=(UUID)groupType.getMethod("getUUID").invoke(group);
        if(groupId==null) return false;
        var manager=recruits("RecruitEvents").getField("recruitsPlayerUnitManager").get(null);
        String team=player.getTeam()==null?"":player.getTeam().getName();
        if(!(boolean)manager.getClass().getMethod("canPlayerRecruit",String.class,UUID.class)
                .invoke(manager,team,player.getUUID())) return false;
        var trades=(List<?>)noble.getClass().getMethod("getTrades").invoke(noble);
        boolean offered=false;
        for(var trade:trades) {
            if(key.equals(trade.getClass().getField("resourceLocation").get(trade))
                    && trade.getClass().getField("uses").getInt(trade)>0) { offered=true; break; }
        }
        if(!offered) return false;
        var complete=noble.getClass().getMethod("doTrade",ResourceLocation.class);
        var recruit=recruits("entities.AbstractRecruitEntity");
        var hire=recruits("CommandEvents").getMethod("handleRecruiting",Player.class,groupType,recruit,boolean.class);
        var type=ForgeRegistries.ENTITY_TYPES.getValue(key);
        if(type==null || !(type.create(level) instanceof Mob worker)) return false;
        var job=new Workforce.Job(UUID.randomUUID(),site,key.toString(),System.currentTimeMillis());
        try(var tx=Workforce.Transfer.reserve(data,source.getUUID())) {
            recruit.getMethod("initSpawn").invoke(worker);
            recruit.getMethod("applyVariantFromVillager",recruit,Villager.class).invoke(null,worker,source);
            worker.moveTo(source.getX(),source.getY(),source.getZ(),source.getYRot(),source.getXRot());
            worker.setCustomName(source.hasCustomName()?source.getCustomName():Component.literal(c.name));
            worker.setPersistenceRequired();
            recruit.getMethod("setFollowState",int.class).invoke(worker,1);
            recruit.getMethod("setGroupUUID",UUID.class).invoke(worker,groupId);
            var carried=inventory(worker);
            for(int i=0;i<source.getInventory().getContainerSize();i++) {
                var stack=source.getInventory().getItem(i);
                if(!stack.isEmpty() && !carried.addItem(stack.copy()).isEmpty()) return false;
            }
            for(var slot:EquipmentSlot.values()) {
                var stack=source.getItemBySlot(slot);
                if(stack.isEmpty()) continue;
                if(!worker.getItemBySlot(slot).isEmpty()) return false;
                worker.setItemSlot(slot,stack.copy());
            }
            // Verify insertion before invoking the native payment and ownership operation.
            var payer=player.getInventory();
            var before=new ArrayList<ItemStack>();
            for(int i=0;i<payer.getContainerSize();i++) before.add(payer.getItem(i).copy());
            boolean committed=false;
            try {
                if(data.byEntity.containsKey(worker.getUUID()) || !level.addFreshEntity(worker)) return false;
                if(level.getEntity(worker.getUUID())!=worker) return false;
                if(!worker.isAlive()) return false;
                if(!(boolean)hire.invoke(null,player,group,worker,false) || !owns(worker,player.getUUID())
                        || !source.isAlive() || !worker.isAlive()) return false;
                tx.commit(worker.getUUID(),job);
                committed=true;
                worker.getPersistentData().putUUID("HncCitizen",c.id);
                source.getInventory().clearContent();
                source.discard();
                WorldRegistry.get(level.getServer()).demographicsChanged();
                try { complete.invoke(noble,key); }
                catch(ReflectiveOperationException ex) {
                    com.mojang.logging.LogUtils.getLogger().error("Worker hired but trade counter failed",ex);
                }
                return true;
            } finally {
                if(!committed) {
                    worker.discard();
                    for(int i=0;i<before.size();i++) payer.setItem(i,before.get(i));
                    payer.setChanged();
                }
            }
        }
    }
}
