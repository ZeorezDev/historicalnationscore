package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.parliament.ParliamentModels;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.List;
import java.util.UUID;

/** One bounded atomic checkpoint per jurisdiction/ballot stream. Voter set and option totals are stored separately. */
public final class BallotCheckpoint {
    private static Path file(MinecraftServer server, WorldRegistry w, String prefix, UUID subject) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("hnc-ballots")
                .resolve(w.mapId().toString()).resolve(prefix + "-" + subject + ".dat");
    }

    static void record(MinecraftServer server, WorldRegistry w, UUID subject, boolean local, CompoundTag e,
                       UUID actor, String choice, CompoundTag pending, CompoundTag boxes) {
        recordStream(server, w, local ? "town" : "nation", subject, e, actor, choice, pending, boxes);
    }

    public static void recordParliament(MinecraftServer server, WorldRegistry w, UUID nationId, CompoundTag e,
                                        UUID actor, String choice, CompoundTag pending, CompoundTag boxes) {
        recordStream(server, w, "parliament", nationId, e, actor, choice, pending, boxes);
    }

    public static void recordReferendum(MinecraftServer server, WorldRegistry w, UUID nationId, ParliamentModels.Referendum ref,
                                        UUID actor, UUID choice, UUID boxStation) {
        var voters = new CompoundTag();
        for (UUID v : ref.voters) voters.putBoolean(v.toString(), true);
        if (actor != null) voters.putBoolean(actor.toString(), true);
        int yes = ref.yesVotes + (ParliamentModels.Referendum.CHOICE_YES.equals(choice) ? 1 : 0);
        int no = ref.noVotes + (ParliamentModels.Referendum.CHOICE_NO.equals(choice) ? 1 : 0);

        var pending = new CompoundTag();
        ref.pending.forEach((k, pt) -> {
            if (actor != null && actor.equals(k)) return;
            CompoundTag row = new CompoundTag();
            row.putUUID("Token", pt.token());
            row.putUUID("Choice", pt.choice());
            row.putLong("Issued", pt.issuedAt());
            pending.put(k.toString(), row);
        });
        var boxes = new CompoundTag();
        ref.boxCounts.forEach(boxes::putInt);
        if (boxStation != null) {
            String key = boxStation.toString();
            boxes.putInt(key, boxes.getInt(key) + 1);
        }

        var checkpoint = new CompoundTag();
        checkpoint.putUUID("referendum", ref.id);
        checkpoint.put("voters", voters);
        checkpoint.putInt("yes", yes);
        checkpoint.putInt("no", no);
        checkpoint.put("pending", pending);
        checkpoint.put("boxes", boxes);
        writeAtomic(file(server, w, "referendum", nationId), checkpoint, ref.id);
    }

    private static void recordStream(MinecraftServer server, WorldRegistry w, String prefix, UUID subject, CompoundTag e,
                                     UUID actor, String choice, CompoundTag pending, CompoundTag boxes) {
        var voters = e.getCompound("voters").copy();
        if (actor != null) voters.putBoolean(actor.toString(), true);
        var totals = new CompoundTag();
        var options = e.getCompound("choices");
        for (String k : options.getAllKeys()) totals.putInt(k, options.getCompound(k).getInt("votes") + (k.equals(choice) ? 1 : 0));
        var checkpoint = new CompoundTag();
        checkpoint.putUUID("election", e.getUUID("id"));
        checkpoint.put("voters", voters);
        checkpoint.put("totals", totals);
        checkpoint.put("pending", pending);
        checkpoint.put("boxes", boxes);
        writeAtomic(file(server, w, prefix, subject), checkpoint, e.getUUID("id"));
    }

    private static void writeAtomic(Path dest, CompoundTag checkpoint, UUID id) {
        Path tmp = dest.resolveSibling(dest.getFileName() + ".tmp");
        try {
            Files.createDirectories(dest.getParent());
            NbtIo.writeCompressed(checkpoint, tmp.toFile());
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE)) { out.force(true); }
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            com.mojang.logging.LogUtils.getLogger().error("Unable to checkpoint ballot {}", id, ex);
            throw new IllegalArgumentException("Ballot storage unavailable. Please retry.");
        }
    }

    static void recover(MinecraftServer server, WorldRegistry w) {
        for (String group : List.of("offices", "municipal")) {
            var states = w.politics.root.getCompound(group);
            for (String key : states.getAllKeys()) {
                boolean local = group.equals("municipal");
                UUID subject = UUID.fromString(key);
                var state = states.getCompound(key);
                recoverElectionTag(server, w, local ? "town" : "nation", subject, local, state.getCompound("election"), key);
                if (!local && state.contains("parliamentElection")) {
                    recoverElectionTag(server, w, "parliament", subject, false, state.getCompound("parliamentElection"), key);
                }
            }
        }
        // Recover active physical referendums
        for (ParliamentModels.Parliament parl : w.parliaments.all()) {
            ParliamentModels.Referendum ref = parl.activeReferendum();
            if (ref == null || ref.closed) continue;
            Path path = file(server, w, "referendum", parl.nationId);
            if (!Files.exists(path)) continue;
            try {
                var checkpoint = NbtIo.readCompressed(path.toFile());
                if (!ref.id.equals(checkpoint.getUUID("referendum"))) continue;
                var voters = checkpoint.getCompound("voters");
                int yes = checkpoint.getInt("yes");
                int no = checkpoint.getInt("no");
                if (yes + no != voters.size()) throw new IOException("Referendum total mismatch");
                if (voters.size() >= ref.voters.size()) {
                    ref.voters.clear();
                    for (String k : voters.getAllKeys()) ref.voters.add(UUID.fromString(k));
                    ref.yesVotes = yes;
                    ref.noVotes = no;
                    ref.pending.clear();
                    var pend = checkpoint.getCompound("pending");
                    for (String k : pend.getAllKeys()) {
                        var row = pend.getCompound(k);
                        if (row.hasUUID("Token") && row.hasUUID("Choice")) {
                            ref.pending.put(UUID.fromString(k), new ParliamentModels.Referendum.PendingToken(
                                    row.getUUID("Token"), row.getUUID("Choice"), row.getLong("Issued")));
                        }
                    }
                    ref.boxCounts.clear();
                    var boxes = checkpoint.getCompound("boxes");
                    for (String k : boxes.getAllKeys()) ref.boxCounts.put(k, boxes.getInt(k));
                    w.politicalDataChanged();
                }
            } catch (IOException | RuntimeException ex) {
                ref.status = "PAUSED";
                w.setDirty();
                com.mojang.logging.LogUtils.getLogger().error("Referendum {} paused after recovery failure", ref.id, ex);
            }
        }
    }

    private static void recoverElectionTag(MinecraftServer server, WorldRegistry w, String prefix, UUID subject,
                                           boolean local, CompoundTag e, String key) {
        if (e.isEmpty()) return;
        boolean voting = "VOTING_OPEN".equals(e.getString("phase"))
                || "PAUSED".equals(e.getString("phase")) && "VOTING_OPEN".equals(e.getString("warPhase"));
        if (!voting) return;
        Path path = file(server, w, prefix, subject);
        if (!Files.exists(path)) return;
        try {
            var checkpoint = NbtIo.readCompressed(path.toFile());
            if (!e.getUUID("id").equals(checkpoint.getUUID("election"))) return;
            var voters = checkpoint.getCompound("voters");
            if (voters.size() < e.getCompound("voters").size()) return;
            var totals = checkpoint.getCompound("totals");
            var choices = e.getCompound("choices");
            if (!totals.getAllKeys().equals(choices.getAllKeys()) ||
                    totals.getAllKeys().stream().mapToLong(totals::getInt).sum() != voters.size())
                throw new IOException("Ballot total mismatch");
            e.put("pending", checkpoint.getCompound("pending"));
            e.put("boxes", checkpoint.getCompound("boxes"));
            e.put("voters", voters);
            for (String id : totals.getAllKeys()) choices.getCompound(id).putInt("votes", totals.getInt(id));
            if (!local && "nation".equals(prefix)) {
                for (String voter : voters.getAllKeys()) {
                    var lock = Politics.child(Politics.child(w.politics.root, "lastBallot"), voter);
                    if (lock.getLong("until") <= e.getLong("end")) {
                        lock.putLong("until", e.getLong("end"));
                        lock.putString("nation", key);
                    }
                }
            }
            w.politicalDataChanged();
        } catch (IOException | RuntimeException ex) {
            e.putString("phase", "PAUSED");
            e.remove("warPhase");
            w.setDirty();
            com.mojang.logging.LogUtils.getLogger().error("Election {} ({}) paused after recovery failure", key, prefix, ex);
        }
    }
}
