package dev.zeorez.historicalnations.military;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.io.*;
import java.util.UUID;

/** Offline regression: manpower formula, service law parsing, military registry round trip and indexes. */
public final class MilitaryPersistenceTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] args) throws Exception {
        // Manpower: quota = floor(adults * pct / 100); remaining = max(0, quota - active - reserved); available = min(remaining, eligible)
        int[] r = Manpower.formula(100, 5, 0, 0, 40);
        check(r[0] == 5 && r[1] == 5 && r[2] == 5, "volunteer 100 adults");
        r = Manpower.formula(19, 5, 0, 0, 19);
        check(r[0] == 0 && r[2] == 0, "floor rounding");
        r = Manpower.formula(200, 25, 40, 5, 100);
        check(r[0] == 50 && r[1] == 5 && r[2] == 5, "active + reserved consume quota");
        r = Manpower.formula(200, 25, 60, 0, 100);
        check(r[1] == 0 && r[2] == 0, "never negative when over quota (law lowered)");
        r = Manpower.formula(200, 50, 0, 0, 7);
        check(r[0] == 100 && r[2] == 7, "limited by eligible civilians");
        r = Manpower.formula(10, 100, 0, 0, 10);
        check(r[0] == 10 && r[2] == 10, "scraping the barrel");
        r = Manpower.formula(1000, 0, 0, 0, 1000);
        check(r[0] == 0 && r[2] == 0, "disarmed");
        check(ServiceLaw.parse("limited_conscription") == ServiceLaw.LIMITED_CONSCRIPTION && ServiceLaw.parse("nonsense") == null, "law parse");
        check(ServiceLaw.ALL_ADULTS_SERVE.totalMobilization() && !ServiceLaw.EXTENSIVE_CONSCRIPTION.totalMobilization(), "total mobilization");

        var data = new MilitaryData();
        var nation = UUID.randomUUID(); var town = UUID.randomUUID();
        var citizen = UUID.randomUUID(); var entity = UUID.randomUUID();
        var s = data.begin(citizen, entity, town, nation, "recruits:bowman", "Ayşe");
        check(data.activeSoldiers(nation) == 0, "converting not counted as active");
        s.status = MilitaryData.Status.ACTIVE; s.commander = UUID.randomUUID();
        try { data.begin(citizen, UUID.randomUUID(), town, nation, "recruits:recruit", "dup"); throw new AssertionError("duplicate enlistment accepted"); }
        catch (IllegalStateException expected) {}
        check(data.reserve(nation, 1) && !data.reserve(nation, 0), "reservation bound");
        check(data.reserved(nation) == 1, "reserved count");
        data.release(nation);
        check(data.reserved(nation) == 0, "reservation released");
        var state = data.nation(nation);
        state.law = ServiceLaw.EXTENSIVE_CONSCRIPTION; state.casualties = 3; state.recruitedTotal = 12;
        state.commanders.add(UUID.randomUUID());
        data.audit("RECRUIT", s.commander, "test");
        data.legacyMapping.put("legacy_team", nation.toString());

        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(data.save(new CompoundTag()), bytes);
        var restored = MilitaryData.load(NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray())));
        var back = restored.soldier(citizen);
        check(back != null && back.status == MilitaryData.Status.ACTIVE && entity.equals(back.entity) && "recruits:bowman".equals(back.militaryClass)
                && "Ayşe".equals(back.name) && town.equals(back.homeTown), "soldier round trip");
        check(restored.soldierByEntity(entity) == back && restored.activeSoldiers(nation) == 1, "entity index + active count");
        check(restored.law(nation) == ServiceLaw.EXTENSIVE_CONSCRIPTION && restored.nation(nation).casualties == 3
                && restored.nation(nation).recruitedTotal == 12 && restored.nation(nation).commanders.size() == 1, "nation state");
        check(restored.audit().size() == 1 && restored.legacyMapping.containsKey("legacy_team"), "audit + legacy mapping");
        check(restored.reserved(nation) == 0, "reservations are transient");
        var newEntity = UUID.randomUUID();
        restored.rebind(back, newEntity);
        check(restored.soldierByEntity(entity) == null && restored.soldierByEntity(newEntity) == back, "rebind");
        back.status = MilitaryData.Status.KILLED;
        check(restored.activeSoldiers(nation) == 0, "killed not active");
        restored.forget(back);
        check(restored.soldier(citizen) == null && restored.soldiersOf(nation).isEmpty(), "forget");
        System.out.println("PASS military manpower formula, law parsing, registry round trip, indexes, reservations");
    }
}
