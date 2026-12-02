package dev.zeorez.historicalnations.core;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.List;
import java.util.UUID;

/** One bounded checkpoint per jurisdiction. The voter set and option totals are stored separately. */
final class BallotCheckpoint {
    private static Path file(MinecraftServer server, WorldRegistry w, UUID subject, boolean local) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("hnc-ballots")
                .resolve(w.mapId().toString()).resolve((local?"town-":"nation-")+subject+".dat");
    }
    static void record(MinecraftServer server,WorldRegistry w,UUID subject,boolean local,CompoundTag e,
                       UUID actor,String choice,CompoundTag pending,CompoundTag boxes) {
        var voters=e.getCompound("voters").copy();
        if(actor!=null) voters.putBoolean(actor.toString(),true);
        var totals=new CompoundTag();
        var options=e.getCompound("choices");
        for(String k:options.getAllKeys()) totals.putInt(k,options.getCompound(k).getInt("votes")+(k.equals(choice)?1:0));
        var checkpoint=new CompoundTag();
        checkpoint.putUUID("election",e.getUUID("id")); checkpoint.put("voters",voters); checkpoint.put("totals",totals);
        checkpoint.put("pending",pending); checkpoint.put("boxes",boxes);
        Path dest=file(server,w,subject,local);
        Path tmp=dest.resolveSibling(dest.getFileName()+".tmp");
        try {
            Files.createDirectories(dest.getParent());
            NbtIo.writeCompressed(checkpoint,tmp.toFile());
            try(FileChannel out=FileChannel.open(tmp,StandardOpenOption.WRITE)) { out.force(true); }
            Files.move(tmp,dest,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } catch(IOException ex) {
            com.mojang.logging.LogUtils.getLogger().error("Unable to checkpoint election {}",e.getUUID("id"),ex);
            throw new IllegalArgumentException("Ballot storage unavailable. Please retry.");
        }
    }
    static void recover(MinecraftServer server,WorldRegistry w) {
        for(String group:List.of("offices","municipal")) {
            var states=w.politics.root.getCompound(group);
            for(String key:states.getAllKeys()) {
                boolean local=group.equals("municipal"); UUID subject=UUID.fromString(key);
                var e=states.getCompound(key).getCompound("election");
                boolean voting="VOTING_OPEN".equals(e.getString("phase"))
                        || "PAUSED".equals(e.getString("phase")) && "VOTING_OPEN".equals(e.getString("warPhase"));
                if(!voting) continue;
                Path path=file(server,w,subject,local);
                if(!Files.exists(path)) continue;
                try {
                    var checkpoint=NbtIo.readCompressed(path.toFile());
                    if(!e.getUUID("id").equals(checkpoint.getUUID("election"))) continue;
                    var voters=checkpoint.getCompound("voters");
                    if(voters.size()<e.getCompound("voters").size()) continue;
                    var totals=checkpoint.getCompound("totals"); var choices=e.getCompound("choices");
                    if(!totals.getAllKeys().equals(choices.getAllKeys()) ||
                            totals.getAllKeys().stream().mapToLong(totals::getInt).sum()!=voters.size())
                        throw new IOException("Ballot total mismatch");
                    e.put("pending",checkpoint.getCompound("pending")); e.put("boxes",checkpoint.getCompound("boxes"));
                    e.put("voters",voters);
                    for(String id:totals.getAllKeys()) choices.getCompound(id).putInt("votes",totals.getInt(id));
                    if(!local) for(String voter:voters.getAllKeys()) {
                        var lock=Politics.child(Politics.child(w.politics.root,"lastBallot"),voter);
                        if(lock.getLong("until")<=e.getLong("end")) {
                            lock.putLong("until",e.getLong("end")); lock.putString("nation",key);
                        }
                    }
                    w.politicalDataChanged();
                } catch(IOException | RuntimeException ex) {
                    e.putString("phase","PAUSED");
                    e.remove("warPhase");
                    w.setDirty();
                    com.mojang.logging.LogUtils.getLogger().error("Election {} paused after recovery failure",key,ex);
                }
            }
        }
    }
}
