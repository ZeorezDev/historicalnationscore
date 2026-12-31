package dev.zeorez.historicalnations.population;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Logical server thread only. No entity references or chunk tickets are retained. */
public final class PopulationData extends SavedData {
    public record Site(String dimension, long position) {
        public BlockPos pos() { return BlockPos.of(position); }
        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putString("Dimension", dimension);
            tag.putLong("Position", position);
            return tag;
        }
        static Site read(CompoundTag tag) { return new Site(tag.getString("Dimension"), tag.getLong("Position")); }
    }
    enum Use { BED, FOOD, ARRIVAL, MEETING }
    record Designation(UUID town, UUID parcel, UUID author, Use use) {}
    enum Role { CHILD, CIVILIAN, WORKER, RECRUIT }
    enum State { LOADED, UNLOADED, CONVERSION_PENDING, QUARANTINED, DECEASED }
    static final class Citizen {
        final UUID id, town;
        UUID entity;
        String name;
        long arrived, historicalDate, died, breedAfter;
        Site last, home;
        Workforce.Job job;
        boolean employmentEnded;
        /** Registry id of the native military entity type while role is RECRUIT. */
        String militaryClass;
        Role role;
        State state;
        Citizen(UUID id, UUID town) { this.id = id; this.town = town; }
        CompoundTag save() {
            var t = new CompoundTag();
            t.putUUID("Id",id); t.putUUID("Town",town); t.putUUID("Entity",entity);
            t.putString("Name",name); t.putLong("Arrival",arrived); t.putLong("HistoricalDate",historicalDate);
            t.putLong("BreedAfter",breedAfter); t.putLong("Death",died); t.put("Last",last.save());
            if(job!=null) t.put("Employment",job.save());
            t.putBoolean("EmploymentEnded",employmentEnded);
            if(militaryClass!=null) t.putString("MilitaryClass",militaryClass);
            if (home != null) t.put("Home",home.save());
            t.putString("Role",role.name()); t.putString("State",state.name());
            return t;
        }
        static Citizen read(CompoundTag t) {
            var c = new Citizen(t.getUUID("Id"),t.getUUID("Town"));
            c.entity=t.getUUID("Entity"); c.name=t.getString("Name");
            c.arrived=t.getLong("Arrival"); c.historicalDate=t.getLong("HistoricalDate"); c.died=t.getLong("Death"); c.breedAfter=t.getLong("BreedAfter");
            c.last=Site.read(t.getCompound("Last"));
            if(t.contains("Home")) c.home=Site.read(t.getCompound("Home"));
            c.role=Role.valueOf(t.getString("Role")); c.state=State.valueOf(t.getString("State"));
            if(t.contains("Employment",Tag.TAG_COMPOUND)) c.job=Workforce.Job.read(t.getCompound("Employment"));
            c.employmentEnded=t.getBoolean("EmploymentEnded");
            if(t.contains("MilitaryClass",Tag.TAG_STRING)) c.militaryClass=t.getString("MilitaryClass");
            if(c.state==State.CONVERSION_PENDING) c.state=State.QUARANTINED;
            if(c.state==State.LOADED) c.state=State.UNLOADED;
            return c;
        }
    }
    final Map<UUID,Citizen> citizens = new LinkedHashMap<>();

    public record WorkerSnapshot(UUID id, UUID town, String name, String profession, String state, boolean livingWorker) {}

    public WorkerSnapshot workerSnapshot(UUID citizenId) {
        if (citizenId == null) return null;
        Citizen c = citizens.get(citizenId);
        if (c == null) return null;
        String prof = c.job != null ? c.job.profession() : "worker";
        boolean livingWorker = c.role == Role.WORKER && c.state != State.DECEASED;
        return new WorkerSnapshot(c.id, c.town, c.name == null ? "" : c.name, prof, c.state.name(), livingWorker);
    }

    public List<WorkerSnapshot> livingTownWorkers(UUID townId) {
        if (townId == null) return List.of();
        List<WorkerSnapshot> out = new ArrayList<>();
        for (Citizen c : citizens.values()) {
            if (!townId.equals(c.town) || c.role != Role.WORKER || c.state == State.DECEASED) continue;
            String prof = c.job != null ? c.job.profession() : "worker";
            out.add(new WorkerSnapshot(c.id, c.town, c.name == null ? "" : c.name, prof, c.state.name(), true));
        }
        return out;
    }

    /** Test-only helper for creating a citizen worker record cleanly inside disposable integration fixtures. */
    public UUID registerSyntheticWorkerForTest(UUID townId, String name, Site site) {
        UUID cid = UUID.randomUUID();
        Citizen c = new Citizen(cid, townId);
        c.entity = UUID.randomUUID();
        c.name = name;
        c.role = Role.WORKER;
        c.state = State.LOADED;
        c.last = site;
        c.arrived = System.currentTimeMillis();
        add(c);
        return cid;
    }
    final Map<UUID,List<Citizen>> byTown = new HashMap<>();
    final Map<UUID,Integer> livingByTown = new HashMap<>();
    int livingTotal;
    void recordDeath(Citizen c) {
        if(c.state==State.DECEASED) return;
        c.state=State.DECEASED;
        c.died=System.currentTimeMillis();
        livingTotal--;
        livingByTown.merge(c.town,-1,Integer::sum);
        release(c);
    }
    final Map<UUID,Citizen> byEntity = new HashMap<>();
    final Map<Site,Designation> sites = new LinkedHashMap<>();
    final Map<Site,UUID> residents = new HashMap<>();
    final Map<UUID,Long> nextArrival = new HashMap<>();
    final Map<UUID,Double> foodDebt = new HashMap<>();
    final Set<UUID> shortages = new HashSet<>();
    public boolean hasShortage(UUID town) { return town != null && shortages.contains(town); }
    long onlineMillis;
    transient long lastNanos;
    public static PopulationData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(PopulationData::load, PopulationData::new, "hn_population");
    }
    void release(Citizen citizen) {
        if(citizen.home!=null) residents.remove(citizen.home,citizen.id);
        citizen.home=null;
        setDirty();
    }
    void removeSite(Site site) {
        sites.remove(site);
        var id=residents.get(site);
        if(id!=null) release(citizens.get(id));
        setDirty();
    }
    void add(Citizen citizen) {
        if(citizens.containsKey(citizen.id) || byEntity.containsKey(citizen.entity)
                || citizen.home!=null && residents.containsKey(citizen.home)) throw new IllegalStateException("Duplicate NPC identity or bed");
        byTown.computeIfAbsent(citizen.town,k->new ArrayList<>()).add(citizen);
        if(citizen.state!=State.DECEASED) { livingTotal++; livingByTown.merge(citizen.town,1,Integer::sum); }
        citizens.put(citizen.id,citizen); byEntity.put(citizen.entity,citizen);
        if(citizen.home!=null) residents.put(citizen.home,citizen.id);
        setDirty();
    }
    public int countParcelBeds(UUID parcelId) {
        if (parcelId == null) return 0;
        int count = 0;
        for (Designation d : sites.values()) {
            if (d.use() == Use.BED && parcelId.equals(d.parcel())) count++;
        }
        return count;
    }

    public int countParcelResidents(UUID parcelId) {
        if (parcelId == null) return 0;
        int count = 0;
        for (var e : residents.entrySet()) {
            Designation d = sites.get(e.getKey());
            if (d != null && d.use() == Use.BED && parcelId.equals(d.parcel())) {
                Citizen c = citizens.get(e.getValue());
                if (c != null && c.state != State.DECEASED) count++;
            }
        }
        return count;
    }

    public record Counts(int citizens,int beds) {}
    public Map<UUID,Counts> mapCounts() {
        var totals=new HashMap<UUID,Counts>();
        for(var c:citizens.values()) if(c.state!=State.DECEASED)
            totals.compute(c.town,(id,old)->new Counts(old==null?1:old.citizens+1,0));
        for(var d:sites.values()) if(d.use()==Use.BED)
            totals.compute(d.town(),(id,old)->new Counts(old==null?0:old.citizens,old==null?1:old.beds+1));
        return totals;
    }
    public CompoundTag save(CompoundTag root) {
        root.putInt("Schema",1); root.putLong("OnlineMillis",onlineMillis);
        var people=new ListTag(); citizens.values().forEach(c->people.add(c.save())); root.put("Citizens",people);
        var places=new ListTag();
        sites.forEach((site,d)->{
            var t=site.save();
            t.putUUID("Town",d.town); t.putUUID("Parcel",d.parcel); t.putUUID("Author",d.author);
            t.putString("Use",d.use.name()); places.add(t);
        });
        root.put("Sites",places);
        var times=new CompoundTag(); nextArrival.forEach((id,time)->times.putLong(id.toString(),time));
        root.put("NextArrival",times); var debt=new CompoundTag(); foodDebt.forEach((id,value)->debt.putDouble(id.toString(),value)); root.put("FoodDebt",debt);
        return root;
    }
    static PopulationData load(CompoundTag root) {
        if(root.getInt("Schema")!=1) throw new IllegalArgumentException("Unsupported population schema");
        var data=new PopulationData(); data.onlineMillis=root.getLong("OnlineMillis");
        for(Tag row:root.getList("Sites",Tag.TAG_COMPOUND)) {
            var t=(CompoundTag)row;
            data.sites.put(Site.read(t),new Designation(t.getUUID("Town"),t.getUUID("Parcel"),t.getUUID("Author"),Use.valueOf(t.getString("Use"))));
        }
        for(Tag row:root.getList("Citizens",Tag.TAG_COMPOUND)) data.add(Citizen.read((CompoundTag)row));
        var times=root.getCompound("NextArrival");
        times.getAllKeys().forEach(id->data.nextArrival.put(UUID.fromString(id),times.getLong(id)));
        var debt=root.getCompound("FoodDebt"); debt.getAllKeys().forEach(id->data.foodDebt.put(UUID.fromString(id),debt.getDouble(id))); return data;
    }
}
