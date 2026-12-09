package dev.zeorez.historicalnations.population;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.io.*;
import java.util.UUID;
import static dev.zeorez.historicalnations.population.PopulationData.*;

public final class PopulationPersistenceTest {
    public static void main(String[] args) throws Exception {
        var registry=new PopulationData();
        var town=UUID.randomUUID();
        var site=new Site("minecraft:overworld",23);
        registry.sites.put(site,new Designation(town,UUID.randomUUID(),UUID.randomUUID(),Use.BED));
        var c=new Citizen(UUID.randomUUID(),town);
        c.entity=UUID.randomUUID(); c.name="Milan"; c.last=site; c.home=site;
        c.role=Role.CIVILIAN; c.state=State.LOADED;
        registry.add(c); registry.onlineMillis=4500;
        registry.foodDebt.put(town,-1.75); registry.nextArrival.put(town,43200000L);
        try { registry.add(c); throw new AssertionError("duplicate accepted"); }
        catch(IllegalStateException expected) { }
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(registry.save(new CompoundTag()),bytes);
        var restored=PopulationData.load(NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray())));
        var loaded=restored.byEntity.get(c.entity);
        if(loaded==null || !loaded.id.equals(c.id) || loaded.state!=State.UNLOADED
                || !town.equals(loaded.town) || !c.id.equals(restored.residents.get(site))
                || restored.onlineMillis!=4500 || restored.foodDebt.get(town)!=-1.75
                || restored.nextArrival.get(town)!=43200000L) throw new AssertionError("round trip");
        restored.removeSite(site);
        if(loaded.home!=null || !restored.residents.isEmpty() || restored.citizens.size()!=1)
            throw new AssertionError("revocation");
        for(int i=0;i<10000;i++) {
            var person=new Citizen(UUID.randomUUID(),town);
            person.entity=UUID.randomUUID(); person.name="Benchmark "+i;
            person.last=site; person.state=State.UNLOADED; person.role=i%5==0?Role.CHILD:Role.CIVILIAN;
            registry.add(person);
        }
        long start=System.nanoTime();
        var large=new ByteArrayOutputStream();
        NbtIo.writeCompressed(registry.save(new CompoundTag()),large);
        long encoded=System.nanoTime();
        var copy=PopulationData.load(NbtIo.readCompressed(new ByteArrayInputStream(large.toByteArray())));
        long decoded=System.nanoTime();
        if(copy.byEntity.size()!=10001 || copy.livingTotal!=10001 || copy.mapCounts().get(town).citizens()!=10001)
            throw new AssertionError("10k population index");
        System.out.printf("Population registry records=10001 bytes=%d write_ms=%.2f read_ms=%.2f%n",
                large.size(),(encoded-start)/1e6,(decoded-encoded)/1e6);
        System.out.println("PASS population NBT round trip, identity uniqueness, housing revocation");
    }
}
