package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/**
 * Persistent server-side registry of national Parliaments & Constitutions stored inside WorldRegistry.
 * Maintains a nextDeadlineMs index so normal server ticks perform O(1) idle checks.
 */
public final class ParliamentBook {
    private final WorldRegistry world;
    private final Map<UUID, Parliament> byNation = new LinkedHashMap<>();
    private final Map<UUID, UUID> parliamentToNation = new HashMap<>();
    private long nextDeadlineMs = Long.MAX_VALUE;
    private boolean deadlineDirty = true;

    public ParliamentBook(WorldRegistry world) {
        this.world = world;
    }

    public Parliament getByNation(UUID nationId) {
        return nationId == null ? null : byNation.get(nationId);
    }

    public Parliament getById(UUID parliamentId) {
        UUID nationId = parliamentToNation.get(parliamentId);
        return nationId == null ? null : byNation.get(nationId);
    }

    public Collection<Parliament> all() {
        return Collections.unmodifiableCollection(byNation.values());
    }

    public void put(Parliament parliament) {
        byNation.put(parliament.nationId, parliament);
        parliamentToNation.put(parliament.parliamentId, parliament.nationId);
        markChanged();
    }

    public void removeNation(UUID nationId) {
        Parliament removed = byNation.remove(nationId);
        if (removed != null) {
            parliamentToNation.remove(removed.parliamentId);
            markChanged();
        }
    }

    /** Marks political/parliament data dirty WITHOUT forcing a full-world map resync. */
    public void markChanged() {
        deadlineDirty = true;
        world.politicalDataChanged();
    }

    /** Marks both political data AND triggers map summary refresh when leadership/government changes. */
    public void markLeadershipChanged() {
        deadlineDirty = true;
        world.setDirty();
    }

    public boolean hasDueDeadlines(long now) {
        if (deadlineDirty) recomputeNextDeadline();
        return now >= nextDeadlineMs;
    }

    public void recomputeNextDeadline() {
        long min = Long.MAX_VALUE;
        for (Parliament p : byNation.values()) {
            for (LegislativeBill b : p.bills) {
                if (b.status == BillStatus.VOTING && b.activeVote != null && !b.activeVote.closed) {
                    min = Math.min(min, b.activeVote.endsAt);
                }
                if (b.status == BillStatus.PASSED && b.vetoDeadline > 0L) {
                    min = Math.min(min, b.vetoDeadline);
                }
                if (b.status == BillStatus.VETOED && b.overrideVote != null && !b.overrideVote.closed) {
                    min = Math.min(min, b.overrideVote.endsAt);
                }
            }
            if (p.cabinet.confidenceVote != null && !p.cabinet.confidenceVote.closed) {
                min = Math.min(min, p.cabinet.confidenceVote.endsAt);
            }
            if (p.cabinet.noConfidenceVote != null && !p.cabinet.noConfidenceVote.closed) {
                min = Math.min(min, p.cabinet.noConfidenceVote.endsAt);
            }
            for (CoalitionProposal cp : p.coalitionProposals) {
                if (cp.active && cp.expiresAt > 0L) min = Math.min(min, cp.expiresAt);
            }
            for (Referendum r : p.referendums) {
                if (!r.closed && r.endsAt > 0L) min = Math.min(min, r.endsAt);
            }
        }
        nextDeadlineMs = min;
        deadlineDirty = false;
    }

    public CompoundTag save(CompoundTag root) {
        ListTag list = new ListTag();
        for (Parliament p : byNation.values()) {
            list.add(p.save());
        }
        root.put("Parliaments", list);
        return root;
    }

    public void load(CompoundTag root) {
        byNation.clear();
        parliamentToNation.clear();
        if (!root.contains("Parliaments", Tag.TAG_LIST)) {
            deadlineDirty = true;
            return;
        }
        for (Tag tag : root.getList("Parliaments", Tag.TAG_COMPOUND)) {
            Parliament p = Parliament.load((CompoundTag) tag);
            if (p.nationId != null && world.getNationById(p.nationId).isPresent()) {
                byNation.put(p.nationId, p);
                parliamentToNation.put(p.parliamentId, p.nationId);
            }
        }
        deadlineDirty = true;
    }
}
