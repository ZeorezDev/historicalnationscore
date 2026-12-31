package dev.zeorez.historicalnations.population;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;
import static dev.zeorez.historicalnations.population.PopulationData.*;

/** Server-side employment. Never infer a citizen transfer from a nearby entity spawn. */
final class Workforce {
    record Employer(UUID actor, UUID parcel, boolean municipal) {}
    record Job(UUID id, Employer employer, String profession, long started) {
        CompoundTag save() {
            var tag=new CompoundTag();
            tag.putUUID("Id",id);
            tag.putUUID("Employer",employer.actor());
            tag.putUUID("Parcel",employer.parcel());
            tag.putBoolean("Municipal",employer.municipal());
            tag.putString("Profession",profession);
            tag.putLong("Started",started);
            return tag;
        }
        static Job read(CompoundTag tag) {
            return new Job(tag.getUUID("Id"),new Employer(tag.getUUID("Employer"),
                    tag.getUUID("Parcel"),tag.getBoolean("Municipal")),
                    tag.getString("Profession"),tag.getLong("Started"));
        }
    }
    static boolean authorized(UUID actor,UUID owner,UUID mayor) {
        return actor!=null && actor.equals(owner==null?mayor:owner);
    }
    static boolean permitted(net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos pos,UUID town,Employer site) {
        return permitted(level, pos, town, site, null);
    }
    static boolean permitted(net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos pos,UUID town,Employer site,UUID citizenId) {
        if(!level.hasChunkAt(pos)) return false;
        var land=PropertyBook.effectiveParcel(level.getServer(),level.dimension().location(),pos).orElse(null);
        var world=WorldRegistry.get(level.getServer());
        var city=world.getTownById(town).orElse(null);
        if(land==null || city==null) return false;
        // Standard single-parcel authorization
        if(land.id().equals(site.parcel()) && town.equals(land.town())
                && site.municipal()==(land.owner()==null) && authorized(site.actor(),land.owner(),city.mayor())) {
            return true;
        }
        // Multi-plot Agricultural Enterprise authorization (strictly FARM parcels registered to the worker's enterprise!)
        if(citizenId!=null && "FARM".equals(land.kind())) {
            var ent=world.agriculture.enterpriseForWorker(citizenId);
            if(ent!=null && ent.active && ent.parcelIds.contains(land.id())) {
                boolean sameTown=town.equals(land.town());
                boolean sameNationState=ent.type==dev.zeorez.historicalnations.agriculture.FarmEnterpriseType.STATE_FARM
                        && ent.nationId!=null && ent.nationId.equals(world.getTownNation(land.town()).map(n -> n.id()).orElse(null));
                return sameTown || sameNationState;
            }
        }
        return false;
    }
    static Employer workplace(ServerPlayer player, UUID town) {
        var land=PropertyBook.effectiveParcel(player.server,player.level().dimension().location(),
                player.blockPosition()).orElse(null);
        var city=WorldRegistry.get(player.server).getTownById(town).orElse(null);
        if(city==null || land==null || !town.equals(land.town())
                || !authorized(player.getUUID(),land.owner(),city.mayor())) return null;
        return new Employer(player.getUUID(),land.id(),land.owner()==null);
    }
    // Resolve the optional mod only when requested, without loading any client classes.
    static Set<String> professions() {
        var result=new TreeSet<String>();
        if(!net.minecraftforge.fml.ModList.get().isLoaded("workers")) return result;
        try {
            var worker=Class.forName("com.talhanation.workers.entities.AbstractWorkerEntity");
            var types=Class.forName("com.talhanation.workers.init.ModEntityTypes");
            for(var field:types.getFields()) {
                if(!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        || !(field.getGenericType() instanceof java.lang.reflect.ParameterizedType ref)
                        || !(ref.getActualTypeArguments()[0] instanceof java.lang.reflect.ParameterizedType type)
                        || !(type.getActualTypeArguments()[0] instanceof Class<?> entity)
                        || !worker.isAssignableFrom(entity)
                        || !(field.get(null) instanceof net.minecraftforge.registries.RegistryObject<?> entry)
                        || !entry.isPresent() || !(entry.get() instanceof net.minecraft.world.entity.EntityType<?> value)) continue;
                var key=ForgeRegistries.ENTITY_TYPES.getKey(value);
                if(key!=null && key.getNamespace().equals("workers")) result.add(key.toString());
            }
        } catch(ReflectiveOperationException | LinkageError | TypeNotPresentException ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Cannot inspect Workers professions",ex);
            return Set.of();
        }
        return result;
    }
    static boolean available(Citizen c) {
        return c.role==Role.CIVILIAN && c.state==State.LOADED && c.job==null;
    }
    static final class Summary {
        int adult,available,unemployed,employed;
        final Map<String,Integer> professions=new TreeMap<>();
        void count(Citizen c) {
            if(c.state==State.DECEASED || c.role==Role.CHILD) return;
            adult++;
            if(c.role==Role.CIVILIAN || c.role==Role.WORKER && c.employmentEnded) unemployed++;
            if(available(c)) available++;
            if(c.role==Role.WORKER && c.job!=null && !c.employmentEnded) {
                employed++;
                professions.merge(c.job.profession(),1,Integer::sum);
            }
        }
    }
    // Only the verified native conversion adapter may commit a replacement.
    static final class Transfer implements AutoCloseable {
        private final PopulationData data;
        private final Citizen citizen;
        private final UUID original;
        private boolean closed;
        private Transfer(PopulationData data,Citizen citizen) {
            this.data=data;
            this.citizen=citizen;
            original=citizen.entity;
            citizen.state=State.CONVERSION_PENDING;
            data.setDirty();
        }
        static Transfer reserve(PopulationData data,UUID entity) {
            var c=data.byEntity.get(entity);
            if(c==null || !available(c)) throw new IllegalStateException("Unavailable citizen");
            return new Transfer(data,c);
        }
        void commit(UUID replacement,Job job) {
            if(closed || citizen.state!=State.CONVERSION_PENDING || data.byEntity.get(original)!=citizen
                    || replacement==null || data.byEntity.containsKey(replacement) || job==null)
                throw new IllegalStateException("Invalid worker replacement");
            data.byEntity.remove(original);
            citizen.entity=replacement;
            data.byEntity.put(replacement,citizen);
            citizen.job=job;
            citizen.role=Role.WORKER;
            citizen.state=State.LOADED;
            closed=true;
            data.setDirty();
        }
        public void close() {
            if(!closed && citizen.state==State.CONVERSION_PENDING) {
                citizen.state=State.LOADED;
                data.setDirty();
            }
            closed=true;
        }
    }
}
