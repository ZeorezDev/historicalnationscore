package dev.zeorez.historicalnations.population;

import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.tags.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.BedBlock;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.*;

import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;
import static dev.zeorez.historicalnations.population.PopulationData.*;

public final class PopulationService {
    static final TagKey<Item> FOOD=TagKey.create(Registries.ITEM,new ResourceLocation("historical_nations","municipal_food"));
    public static final TagKey<Item> FOOD_TAG = FOOD;

    public record FoodReserveSnapshot(long loadedFoodUnits, int loadedDepots, int totalDesignatedDepots, int maxAllowedDepots) {
        public boolean partialUnloaded() { return loadedDepots < totalDesignatedDepots; }
    }

    /** Base municipal food depot capacity per town, scaled +20% under Communist public agriculture. */
    public static int maxFoodDepotsForTown(WorldRegistry world, UUID townId) {
        int base = 10;
        double mult = dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine
                .municipalFoodStorageCapacityMultiplier(world, townId);
        return Math.max(base, (int) Math.round(base * mult));
    }

    /**
     * Strictly read-only inspection of municipal food depots inside ALREADY-LOADED chunks (never force-loads chunks!).
     * Reports both loaded depot count and total designated depot count so GUIs honestly indicate unloaded data.
     */
    public static FoodReserveSnapshot inspectTownFoodReserves(MinecraftServer server, UUID townId) {
        if (server == null || townId == null) return new FoodReserveSnapshot(0L, 0, 0, 10);
        WorldRegistry world = WorldRegistry.get(server);
        PopulationData data = PopulationData.get(server);
        int maxDepots = maxFoodDepotsForTown(world, townId);
        int totalDepots = 0;
        int loadedDepots = 0;
        long units = 0L;
        for (var e : data.sites.entrySet()) {
            Designation d = e.getValue();
            if (!townId.equals(d.town()) || d.use() != Use.FOOD) continue;
            totalDepots++;
            Site s = e.getKey();
            ServerLevel lvl = level(server, s);
            if (lvl == null || !lvl.hasChunkAt(s.pos()) || !PopulationSites.valid(lvl, s, d)) continue;
            loadedDepots++;
            if (lvl.getBlockEntity(s.pos()) instanceof Container inv) {
                for (int slot = 0; slot < inv.getContainerSize(); slot++) {
                    var stack = inv.getItem(slot);
                    if (!stack.is(FOOD)) continue;
                    int u = PopulationConfig.foodUnits(stack);
                    if (u > 0) units += (long) stack.getCount() * u;
                }
            }
        }
        return new FoodReserveSnapshot(units, loadedDepots, totalDepots, maxDepots);
    }
    static ServerLevel level(MinecraftServer server, Site site) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION,new ResourceLocation(site.dimension())));
    }
    static List<Site> available(MinecraftServer server,PopulationData data,UUID town,Use use) {
        var found=new ArrayList<Site>();
        data.sites.forEach((s,d)->{
            if(!town.equals(d.town()) || d.use()!=use) return;
            var level=level(server,s);
            if(level==null || !PopulationSites.valid(level,s,d)) return;
            if(use==Use.BED && (data.residents.containsKey(s) || level.getBlockState(s.pos()).getValue(BedBlock.OCCUPIED))) return;
            found.add(s);
        });
        return found;
    }
    /** Charges whole stacks only as needed. Negative debt carries prepaid nutrition forward. */
    static long food(MinecraftServer server,PopulationData data,UUID town,boolean charge) {
        long remaining=0;
        double debt=data.foodDebt.getOrDefault(town,0d);
        for(var site:available(server,data,town,Use.FOOD)) {
            var inventory=(Container)level(server,site).getBlockEntity(site.pos());
            for(int slot=0;slot<inventory.getContainerSize();slot++) {
                var stack=inventory.getItem(slot);
                if(!stack.is(FOOD)) continue;
                int units=PopulationConfig.foodUnits(stack);
                if(units<=0) continue;
                int count=stack.getCount();
                if(charge && debt>=1) {
                    int take=(int)Math.min(count,Math.ceil(debt/units));
                    int used=inventory.removeItem(slot,take).getCount();
                    debt-=used*units; count-=used;
                    inventory.setChanged();
                }
                remaining+=(long)count*units;
            }
        }
        if(charge) data.foodDebt.put(town,debt);
        return remaining;
    }
    static long living(PopulationData data,UUID town) {
        return town==null ? data.livingTotal : data.livingByTown.getOrDefault(town,0);
    }
    static boolean room(PopulationData data,UUID town) {
        return living(data,town)<PopulationConfig.TOWN_LIMIT.get() && living(data,null)<PopulationConfig.SERVER_LIMIT.get();
    }
    static Citizen register(ServerLevel level,Villager v,UUID town,Site bed,UUID id) {
        var data=PopulationData.get(level.getServer());
        Citizen c=new Citizen(id,town);
        c.entity=v.getUUID(); c.name=v.getName().getString(); c.role=v.isBaby()?Role.CHILD:Role.CIVILIAN;
        c.state=State.LOADED; c.last=PopulationSites.site(level,v.blockPosition()); c.home=bed;
        c.arrived=System.currentTimeMillis(); c.historicalDate=WorldRegistry.get(level.getServer()).chronicle.calendar().currentEpochSeconds();
        data.add(c); WorldRegistry.get(level.getServer()).demographicsChanged(); v.getPersistentData().putUUID("HncCitizen",id);
        v.setPersistenceRequired();
        v.getBrain().setMemory(MemoryModuleType.HOME,GlobalPos.of(level(level.getServer(),bed).dimension(),bed.pos()));
        var meetings=available(level.getServer(),data,town,Use.MEETING);
        if(!meetings.isEmpty()) {
            var m=meetings.get(0);
            v.getBrain().setMemory(MemoryModuleType.MEETING_POINT,GlobalPos.of(level(level.getServer(),m).dimension(),m.pos()));
        }
        return c;
    }
    private static void rehouse(MinecraftServer server, PopulationData data, UUID town) {
        List<Site> beds=null;
        for(var c:data.citizens.values()) {
            if(!c.town.equals(town) || c.state!=State.LOADED || c.home!=null) continue;
            var level=level(server,c.last);
            if(level==null || !(level.getEntity(c.entity) instanceof Villager v)) continue;
            if(beds==null) beds=available(server,data,town,Use.BED);
            if(beds.isEmpty()) return;
            for(var it=beds.iterator();it.hasNext();) {
                var bed=it.next();
                if(!bed.dimension().equals(c.last.dimension())) continue;
                c.home=bed; data.residents.put(bed,c.id); it.remove();
                v.getBrain().setMemory(MemoryModuleType.HOME,GlobalPos.of(level.dimension(),bed.pos()));
                data.setDirty(); break;
            }
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END) return;
        var server=event.getServer(); var data=PopulationData.get(server);
        long now=System.nanoTime();
        if(data.lastNanos==0) { data.lastNanos=now; return; }
        long ms=(now-data.lastNanos)/1000000;
        if(ms<30000) return;
        data.lastNanos=now; data.onlineMillis+=ms; data.setDirty();
        for(var entry:new ArrayList<>(data.sites.entrySet())) {
            var site=entry.getKey(); var place=level(server,site);
            if(place!=null && place.hasChunkAt(site.pos()) && entry.getValue().use()==Use.BED
                    && !PopulationSites.valid(place,site,entry.getValue())) {
                var citizen=data.citizens.get(data.residents.get(site));
                if(citizen!=null && place.getEntity(citizen.entity) instanceof Villager v)
                    v.getBrain().eraseMemory(MemoryModuleType.HOME);
                data.removeSite(site); WorldRegistry.get(server).demographicsChanged();
            }
        }
        var rates=new HashMap<UUID,Double>();
        // Soldiers are supplied by native Recruits upkeep, never by municipal stores as well.
        for(var c:data.citizens.values()) if(c.state!=State.DECEASED && c.role!=Role.RECRUIT)
            rates.merge(c.town,c.role==Role.CHILD?PopulationConfig.CHILD.get():PopulationConfig.ADULT.get(),Double::sum);
        var worldReg = WorldRegistry.get(server);
        for(var town:worldReg.towns()) {
            UUID id=town.id();
            UUID nationId = worldReg.getTownNation(id).map(n -> n.id()).orElse(null);
            var nationMods = nationId == null ? null : dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(worldReg, nationId);
            if(rates.containsKey(id)) {
                double agriMod = nationMods == null ? 0.0 : nationMods.value(dev.zeorez.historicalnations.ideology.ModifierType.AGRICULTURAL_PRODUCTIVITY);
                double foodScale = Math.abs(agriMod) < 1e-6 ? 1.0 : (1.0 / Math.max(0.75, Math.min(1.30, 1.0 + agriMod * 0.6)));
                data.foodDebt.merge(id,rates.get(id)*foodScale*ms/3600000,Double::sum);
                rehouse(server,data,id);
                long left=food(server,data,id,true);
                boolean shortage=left==0 && data.foodDebt.getOrDefault(id,0d)>=1;
                if(shortage && data.shortages.add(id)) {
                    for(var official:server.getPlayerList().getPlayers()) {
                        if(official.getUUID().equals(town.mayor()) || official.getUUID().equals(worldReg.deputy(id)))
                            official.sendSystemMessage(net.minecraft.network.chat.Component.translatable("hn.population.shortage",town.name()));
                    }
                } else if(!shortage) data.shortages.remove(id);
            }
            if (nationId != null) {
                var parl = worldReg.parliaments.getByNation(nationId);
                if (parl != null && parl.citizenshipPolicy == dev.zeorez.historicalnations.parliament.ParliamentModels.CitizenshipPolicy.CLOSED) {
                    continue;
                }
            }
            long baseDelay=PopulationConfig.INTERVAL.get()*60000L;
            double immMod = nationMods == null ? 0.0
                    : (nationMods.value(dev.zeorez.historicalnations.ideology.ModifierType.IMMIGRATION_ATTRACTIVENESS)
                    + nationMods.value(dev.zeorez.historicalnations.ideology.ModifierType.CITIZEN_SATISFACTION) * 0.5);
            long delay = Math.abs(immMod) < 1e-6 ? baseDelay
                    : Math.max(60_000L, Math.round(baseDelay / Math.max(0.65, Math.min(1.45, 1.0 + immMod))));
            long due=data.nextArrival.computeIfAbsent(id,k->data.onlineMillis-ms+delay);
            if(data.onlineMillis<due || !room(data,id)) continue;
            var points=available(server,data,id,Use.ARRIVAL);
            if(points.isEmpty()) continue;
            var point=points.get(0); var level=level(server,point);
            var beds=available(server,data,id,Use.BED);
            if(food(server,data,id,false)<=Math.max(0,data.foodDebt.getOrDefault(id,0d))) continue;
            int spawned=0;
            for(var bed:beds) {
                if(!bed.dimension().equals(point.dimension()) || !room(data,id)) continue;
                var batchKey=id.toString()+"/"+due+"/"+bed.dimension()+"/"+bed.position();
                var citizenId=UUID.nameUUIDFromBytes(batchKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var entityId=UUID.nameUUIDFromBytes(("entity/"+batchKey).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                if(data.citizens.containsKey(citizenId) || level.getEntity(entityId)!=null) continue;
                var v=EntityType.VILLAGER.create(level);
                if(v==null) break;
                v.setUUID(entityId);
                v.moveTo(point.pos().getX()+0.5,point.pos().getY(),point.pos().getZ()+0.5,0,0);
                v.finalizeSpawn(level,level.getCurrentDifficultyAt(point.pos()),MobSpawnType.EVENT,null,null);
                if(!level.addFreshEntity(v)) break;
                register(level,v,id,bed,citizenId);
                if(++spawned>=PopulationConfig.BATCH.get()) break;
            }
            if(spawned>0) data.nextArrival.put(id,data.onlineMillis+delay);
        }
    }
    /** Called from vanilla's birth attempt after both parents have spent their breeding food. */
    public static boolean managedBirth(ServerLevel level,Villager a,Villager b) {
        var data=PopulationData.get(level.getServer());
        var first=data.byEntity.get(a.getUUID()); var second=data.byEntity.get(b.getUUID());
        if(first==null && second==null) return false;
        if(first==null || second==null || first.role!=Role.CIVILIAN || second.role!=Role.CIVILIAN
                || first.state!=State.LOADED || second.state!=State.LOADED || !first.town.equals(second.town)
                || data.onlineMillis<Math.max(first.breedAfter,second.breedAfter) || !room(data,first.town)
                || food(level.getServer(),data,first.town,false)<=Math.max(0,data.foodDebt.getOrDefault(first.town,0d))) return true;
        for(var bed:available(level.getServer(),data,first.town,Use.BED)) {
            if(!bed.dimension().equals(level.dimension().location().toString()) || !a.blockPosition().closerThan(bed.pos(),48)) continue;
            var path=a.getNavigation().createPath(bed.pos(),1);
            if(path==null || !path.canReach()) continue;
            var child=a.getBreedOffspring(level,b);
            if(child==null) break;
            child.moveTo(a.getX(),a.getY(),a.getZ(),0,0);
            child.setAge(-PopulationConfig.MATURATION.get());
            if(!level.addFreshEntity(child)) break;
            register(level,child,first.town,bed,UUID.randomUUID());
            a.setAge(6000); b.setAge(6000);
            long baseBreed = 60000L * PopulationConfig.BREED.get();
            var wReg = WorldRegistry.get(level.getServer());
            UUID natId = wReg.getTownNation(first.town).map(n -> n.id()).orElse(null);
            double satMod = natId == null ? 0.0 : dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(wReg, natId)
                    .value(dev.zeorez.historicalnations.ideology.ModifierType.CITIZEN_SATISFACTION);
            long breedDelay = Math.abs(satMod) < 1e-6 ? baseBreed
                    : Math.max(60_000L, Math.round(baseBreed / Math.max(0.75, Math.min(1.30, 1.0 + satMod * 0.5))));
            first.breedAfter=second.breedAfter=data.onlineMillis+breedDelay;
            level.broadcastEntityEvent(child,(byte)12);
            break;
        }
        return true;
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent e) {
        if(!(e.getLevel() instanceof ServerLevel level) || !(e.getEntity() instanceof LivingEntity v)
                || !v.getPersistentData().hasUUID("HncCitizen")) return;
        var data=PopulationData.get(level.getServer());
        var tag=v.getPersistentData();
        var c=data.citizens.get(tag.getUUID("HncCitizen"));
        if(c==null || !c.entity.equals(v.getUUID()) || c.state==State.DECEASED) { e.setCanceled(true); return; }
        if(c.state==State.QUARANTINED || c.state==State.CONVERSION_PENDING) return;
        if(c.role==Role.WORKER) {
            var type=net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(v.getType());
            if(c.job==null || type==null || !c.job.profession().equals(type.toString())) {
                c.state=State.QUARANTINED;
                data.setDirty();
                return;
            }
        } else if(c.role==Role.RECRUIT) {
            var type=net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(v.getType());
            if(c.militaryClass==null || type==null || !c.militaryClass.equals(type.toString())) {
                c.state=State.QUARANTINED;
                data.setDirty();
                return;
            }
        } else if(!(v instanceof Villager)) return;
        c.state=State.LOADED; c.last=PopulationSites.site(level,v.blockPosition());
        if(v instanceof Villager && c.home==null) v.getBrain().eraseMemory(MemoryModuleType.HOME);
        data.setDirty();
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent e) {
        if(!(e.getLevel() instanceof ServerLevel level) || !e.getEntity().getPersistentData().hasUUID("HncCitizen")) return;
        var data=PopulationData.get(level.getServer()); var c=data.byEntity.get(e.getEntity().getUUID());
        if(c!=null && c.state==State.LOADED) {
            c.last=PopulationSites.site(level,e.getEntity().blockPosition());
            c.state=e.getEntity().getRemovalReason()==Entity.RemovalReason.DISCARDED?State.QUARANTINED:State.UNLOADED;
            data.setDirty();
        }
    }
    @SubscribeEvent public static void death(LivingDeathEvent e) {
        if(!(e.getEntity().level() instanceof ServerLevel level) || !e.getEntity().getPersistentData().hasUUID("HncCitizen")) return;
        var data=PopulationData.get(level.getServer()); var c=data.byEntity.get(e.getEntity().getUUID());
        if(c!=null && c.state!=State.DECEASED) { data.recordDeath(c); WorldRegistry.get(level.getServer()).demographicsChanged(); }
    }
    @SubscribeEvent public static void age(net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent e) {
        if(!(e.getEntity() instanceof Villager v) || v.tickCount%100!=0 || v.isBaby()
                || !v.getPersistentData().hasUUID("HncCitizen") || !(v.level() instanceof ServerLevel level)) return;
        var data=PopulationData.get(level.getServer()); var c=data.byEntity.get(v.getUUID());
        if(c!=null && c.role==Role.CHILD) { c.role=Role.CIVILIAN; data.setDirty(); }
    }
}
