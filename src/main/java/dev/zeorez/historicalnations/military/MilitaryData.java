package dev.zeorez.historicalnations.military;

import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/**
 * Persistent military registry (data/hn_military.dat). Indexed by citizen, entity and nation.
 * Holds no entity references and never loads chunks. Logical server thread only.
 */
public final class MilitaryData extends SavedData {
    public enum Status { CONVERTING, ACTIVE, KILLED, DISCHARGED }

    public static final class Soldier {
        public final UUID citizen;
        public UUID entity, homeTown, nation, commander, group;
        public String militaryClass, name;
        public long recruitedAt, recruitedHistorical, endedAt, endedHistorical;
        public boolean national = true;
        public Status status;
        Soldier(UUID citizen) { this.citizen = citizen; }
        CompoundTag save() {
            var t = new CompoundTag();
            t.putUUID("Citizen", citizen); t.putUUID("Entity", entity); t.putUUID("Town", homeTown); t.putUUID("Nation", nation);
            if (commander != null) t.putUUID("Commander", commander);
            if (group != null) t.putUUID("Group", group);
            t.putString("Class", militaryClass); t.putString("Name", name == null ? "" : name);
            t.putLong("Recruited", recruitedAt); t.putLong("RecruitedHistorical", recruitedHistorical);
            t.putLong("Ended", endedAt); t.putLong("EndedHistorical", endedHistorical);
            t.putBoolean("National", national); t.putString("Status", status.name());
            return t;
        }
        static Soldier read(CompoundTag t) {
            var s = new Soldier(t.getUUID("Citizen"));
            s.entity = t.getUUID("Entity"); s.homeTown = t.getUUID("Town"); s.nation = t.getUUID("Nation");
            if (t.hasUUID("Commander")) s.commander = t.getUUID("Commander");
            if (t.hasUUID("Group")) s.group = t.getUUID("Group");
            s.militaryClass = t.getString("Class"); s.name = t.getString("Name");
            s.recruitedAt = t.getLong("Recruited"); s.recruitedHistorical = t.getLong("RecruitedHistorical");
            s.endedAt = t.getLong("Ended"); s.endedHistorical = t.getLong("EndedHistorical");
            s.national = t.getBoolean("National");
            try { s.status = Status.valueOf(t.getString("Status")); } catch (IllegalArgumentException e) { s.status = Status.CONVERTING; }
            return s;
        }
    }

    public static final class NationMilitary {
        public ServiceLaw law;                 // null: configured default
        public long lawChangedAt;
        public int casualties, recruitedTotal, discharged;
        public int lastRecruitMilestone, lastCasualtyMilestone;
        public final Set<UUID> commanders = new LinkedHashSet<>();
        CompoundTag save() {
            var t = new CompoundTag();
            if (law != null) t.putString("Law", law.name());
            t.putLong("LawChanged", lawChangedAt); t.putInt("Casualties", casualties); t.putInt("Recruited", recruitedTotal);
            t.putInt("Discharged", discharged); t.putInt("RecruitMilestone", lastRecruitMilestone); t.putInt("CasualtyMilestone", lastCasualtyMilestone);
            var list = new ListTag(); commanders.forEach(id -> list.add(NbtUtils.createUUID(id))); t.put("Commanders", list);
            return t;
        }
        static NationMilitary read(CompoundTag t) {
            var n = new NationMilitary();
            n.law = t.contains("Law") ? ServiceLaw.parse(t.getString("Law")) : null;
            n.lawChangedAt = t.getLong("LawChanged"); n.casualties = t.getInt("Casualties"); n.recruitedTotal = t.getInt("Recruited");
            n.discharged = t.getInt("Discharged"); n.lastRecruitMilestone = t.getInt("RecruitMilestone"); n.lastCasualtyMilestone = t.getInt("CasualtyMilestone");
            for (Tag id : t.getList("Commanders", Tag.TAG_INT_ARRAY)) n.commanders.add(NbtUtils.loadUUID(id));
            return n;
        }
    }

    /** Bounded audit trail: administrative spawns, rejected bypasses, migrations, discharges. */
    public record Audit(long at, String kind, UUID actor, String detail) {}

    private final Map<UUID, Soldier> byCitizen = new LinkedHashMap<>();
    private final Map<UUID, Soldier> byEntity = new HashMap<>();
    private final Map<UUID, Set<UUID>> byNation = new HashMap<>();
    private final Map<UUID, NationMilitary> nations = new HashMap<>();
    private final Deque<Audit> audit = new ArrayDeque<>();
    /** Transient: manpower slots held by in-flight conversions, cleared on restart (conversions are single-tick). */
    private final Map<UUID, Integer> reserved = new HashMap<>();
    /** Persisted legacy Recruits faction migration report (team id -> mapped nation id or empty). */
    final Map<String, String> legacyMapping = new LinkedHashMap<>();
    boolean legacyBackedUp;

    public static MilitaryData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(MilitaryData::load, MilitaryData::new, "hn_military");
    }

    public NationMilitary nation(UUID nation) { return nations.computeIfAbsent(nation, k -> new NationMilitary()); }
    public Optional<NationMilitary> existing(UUID nation) { return Optional.ofNullable(nations.get(nation)); }
    public ServiceLaw law(UUID nation) {
        var n = nations.get(nation);
        return n == null || n.law == null ? MilitaryConfig.defaultLaw() : n.law;
    }
    public Soldier soldier(UUID citizen) { return byCitizen.get(citizen); }
    public Soldier soldierByEntity(UUID entity) { return byEntity.get(entity); }
    public Collection<Soldier> soldiersOf(UUID nation) {
        var ids = byNation.get(nation);
        if (ids == null) return List.of();
        var out = new ArrayList<Soldier>(ids.size());
        for (var id : ids) { var s = byCitizen.get(id); if (s != null) out.add(s); }
        return out;
    }
    public Collection<Soldier> all() { return Collections.unmodifiableCollection(byCitizen.values()); }
    public int activeSoldiers(UUID nation) {
        int n = 0;
        for (var s : soldiersOf(nation)) if (s.national && s.status == Status.ACTIVE) n++;   // in-flight conversions are counted as reservations
        return n;
    }

    public int reserved(UUID nation) { return reserved.getOrDefault(nation, 0); }
    boolean reserve(UUID nation, int remainingQuota) {
        if (remainingQuota <= 0) return false;
        reserved.merge(nation, 1, Integer::sum);
        return true;
    }
    void release(UUID nation) { reserved.computeIfPresent(nation, (k, v) -> v <= 1 ? null : v - 1); }

    Soldier begin(UUID citizen, UUID entity, UUID town, UUID nation, String type, String name) {
        if (byCitizen.containsKey(citizen) && byCitizen.get(citizen).status == Status.ACTIVE) throw new IllegalStateException("Citizen already serving");
        var old = byCitizen.remove(citizen);
        if (old != null) { byEntity.remove(old.entity); var set = byNation.get(old.nation); if (set != null) set.remove(citizen); }
        var s = new Soldier(citizen);
        s.entity = entity; s.homeTown = town; s.nation = nation; s.militaryClass = type; s.name = name; s.status = Status.CONVERTING;
        index(s);
        setDirty();
        return s;
    }
    void rebind(Soldier s, UUID entity) {
        byEntity.remove(s.entity);
        s.entity = entity;
        byEntity.put(entity, s);
        setDirty();
    }
    void forget(Soldier s) {
        byCitizen.remove(s.citizen); byEntity.remove(s.entity);
        var set = byNation.get(s.nation); if (set != null) set.remove(s.citizen);
        setDirty();
    }
    private void index(Soldier s) {
        byCitizen.put(s.citizen, s); byEntity.put(s.entity, s);
        byNation.computeIfAbsent(s.nation, k -> new LinkedHashSet<>()).add(s.citizen);
    }

    public List<Audit> audit() { return List.copyOf(audit); }
    void audit(String kind, UUID actor, String detail) {
        audit.addLast(new Audit(System.currentTimeMillis(), kind, actor, detail.length() > 200 ? detail.substring(0, 200) : detail));
        while (audit.size() > 500) audit.removeFirst();
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag root) {
        root.putInt("Schema", 1);
        var soldiers = new ListTag(); byCitizen.values().forEach(s -> soldiers.add(s.save())); root.put("Soldiers", soldiers);
        var states = new CompoundTag(); nations.forEach((id, n) -> states.put(id.toString(), n.save())); root.put("Nations", states);
        var log = new ListTag();
        for (var a : audit) {
            var t = new CompoundTag(); t.putLong("At", a.at()); t.putString("Kind", a.kind());
            if (a.actor() != null) t.putUUID("Actor", a.actor());
            t.putString("Detail", a.detail()); log.add(t);
        }
        root.put("Audit", log);
        var legacy = new CompoundTag(); legacyMapping.forEach(legacy::putString); root.put("LegacyFactions", legacy);
        root.putBoolean("LegacyBackedUp", legacyBackedUp);
        return root;
    }
    static MilitaryData load(CompoundTag root) {
        if (root.getInt("Schema") != 1) throw new IllegalArgumentException("Unsupported military schema");
        var d = new MilitaryData();
        for (Tag t : root.getList("Soldiers", Tag.TAG_COMPOUND)) d.index(Soldier.read((CompoundTag) t));
        var states = root.getCompound("Nations");
        for (var key : states.getAllKeys()) d.nations.put(UUID.fromString(key), NationMilitary.read(states.getCompound(key)));
        for (Tag raw : root.getList("Audit", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            d.audit.add(new Audit(t.getLong("At"), t.getString("Kind"), t.hasUUID("Actor") ? t.getUUID("Actor") : null, t.getString("Detail")));
        }
        var legacy = root.getCompound("LegacyFactions");
        for (var key : legacy.getAllKeys()) d.legacyMapping.put(key, legacy.getString(key));
        d.legacyBackedUp = root.getBoolean("LegacyBackedUp");
        return d;
    }
}
