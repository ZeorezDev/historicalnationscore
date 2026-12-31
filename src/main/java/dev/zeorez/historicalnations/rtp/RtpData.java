package dev.zeorez.historicalnations.rtp;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Completion belongs to the HNAUTH account, even after death or a profile rename. */
public final class RtpData extends SavedData {
    private final Map<UUID,Long> completed=new HashMap<>();
    private final Set<Long> built=new HashSet<>();

    public static RtpData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(RtpData::load,RtpData::new,"hnc_continental_rtp");
    }
    public boolean first(UUID account) { return !completed.containsKey(account); }
    public int remaining(UUID account,long now) {
        return (int)Math.min(Integer.MAX_VALUE,Math.max(0,completed.getOrDefault(account,0L)-now+999)/1000);
    }
    public void complete(UUID account,long until) {
        completed.put(account,until);
        setDirty();
    }
    boolean built(long pos) { return built.contains(pos); }
    void markBuilt(long pos) { if(built.add(pos)) setDirty(); }

    private static RtpData load(CompoundTag tag) {
        var data=new RtpData();
        for(Tag t:tag.getList("Accounts",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)t;
            data.completed.put(row.getUUID("Account"),row.getLong("Until"));
        }
        for(long key:tag.getLongArray("Built")) data.built.add(key);
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        var rows=new ListTag();
        completed.forEach((id,until)->{
            var row=new CompoundTag();
            row.putUUID("Account",id);
            row.putLong("Until",until);
            rows.add(row);
        });
        tag.put("Accounts",rows);
        tag.putLongArray("Built",built.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }
}
