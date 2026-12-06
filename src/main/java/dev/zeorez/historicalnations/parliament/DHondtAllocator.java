package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.parliament.ParliamentModels.ElectionBreakdown;
import dev.zeorez.historicalnations.parliament.ParliamentModels.ElectionBreakdown.PartyAllocationRow;

import java.util.*;

/**
 * Pure, deterministic, server-side D'Hondt proportional seat allocator using exact integer
 * cross-multiplication (zero floating-point drift).
 *
 * Guarantees:
 * - Electoral threshold enforced via exact integer math: votes * 100 >= thresholdPercent * totalVotes
 * - Independent candidates capped at max 1 seat
 * - Deterministic tie-breaker:
 *   1) Higher total votes
 *   2) Earlier nomination timestamp
 *   3) Lexicographic entry ID
 * - Real-player-only seat filling: if a party wins more seats than eligible real candidates on its
 *   locked list, excess seats remain VACANT (never filled with NPCs or duplicate holders).
 * - Multi-seat prevention: a player UUID can never hold more than one seat.
 */
public final class DHondtAllocator {
    private DHondtAllocator() {}

    public record Entry(
            String entryId,
            String label,
            boolean independent,
            int votes,
            long nominatedAt,
            List<UUID> eligibleCandidates
    ) {}

    public record SeatAssignment(
            int seatIndex,
            UUID holderId,       // null if vacant
            String partyId,      // "" if independent or vacant
            String entryId
    ) {}

    public record Result(
            List<SeatAssignment> assignments,
            ElectionBreakdown breakdown
    ) {}

    public static Result allocate(UUID electionId, long dateMs, int totalSeats, int thresholdPercent, List<Entry> rawEntries) {
        int clampedSeats = Math.max(1, totalSeats);
        int clampedThreshold = Math.max(0, Math.min(25, thresholdPercent));

        List<Entry> entries = new ArrayList<>(rawEntries);
        entries.sort(Comparator.comparing(Entry::entryId));

        int totalVotes = 0;
        for (Entry e : entries) totalVotes += Math.max(0, e.votes());

        Map<String, Integer> wonByEntry = new LinkedHashMap<>();
        Map<String, Boolean> belowThreshold = new LinkedHashMap<>();
        List<Entry> qualifying = new ArrayList<>();

        for (Entry e : entries) {
            wonByEntry.put(e.entryId(), 0);
            boolean qualifies = totalVotes > 0 && e.votes() > 0 &&
                    ((long) e.votes() * 100L >= (long) clampedThreshold * (long) totalVotes);
            belowThreshold.put(e.entryId(), !qualifies && e.votes() > 0);
            if (qualifies) qualifying.add(e);
        }

        // Exact D'Hondt quotient rounds: compare v1 / (s1 + 1) vs v2 / (s2 + 1)
        // via exact long cross-multiplication: v1 * (s2 + 1) vs v2 * (s1 + 1).
        List<String> seatWinners = new ArrayList<>(clampedSeats);
        if (!qualifying.isEmpty()) {
            for (int round = 0; round < clampedSeats; round++) {
                Entry best = null;
                int bestDiv = 1;
                for (Entry cand : qualifying) {
                    int currentSeats = wonByEntry.get(cand.entryId());
                    if (cand.independent() && currentSeats >= 1) continue; // Independents capped at 1 seat
                    int div = currentSeats + 1;
                    if (best == null) {
                        best = cand;
                        bestDiv = div;
                    } else {
                        int cmp = compareQuotient(cand, div, best, bestDiv);
                        if (cmp > 0) {
                            best = cand;
                            bestDiv = div;
                        }
                    }
                }
                if (best == null) break;
                wonByEntry.put(best.entryId(), wonByEntry.get(best.entryId()) + 1);
                seatWinners.add(best.entryId());
            }
        }

        // Map winners to actual real-player seats in deterministic party order (largest party first, then ID)
        Map<String, Entry> entryById = new HashMap<>();
        for (Entry e : entries) entryById.put(e.entryId(), e);

        List<Entry> orderedForSeating = new ArrayList<>(entries);
        orderedForSeating.sort((a, b) -> {
            int seatCmp = Integer.compare(wonByEntry.getOrDefault(b.entryId(), 0), wonByEntry.getOrDefault(a.entryId(), 0));
            if (seatCmp != 0) return seatCmp;
            int voteCmp = Integer.compare(b.votes(), a.votes());
            if (voteCmp != 0) return voteCmp;
            return a.entryId().compareTo(b.entryId());
        });

        List<SeatAssignment> assignments = new ArrayList<>(clampedSeats);
        Set<UUID> seatedPlayers = new HashSet<>();
        Map<String, Integer> filledCount = new HashMap<>();

        int seatIdx = 0;
        for (Entry e : orderedForSeating) {
            int won = wonByEntry.getOrDefault(e.entryId(), 0);
            if (won <= 0) continue;
            int filled = 0;
            Queue<UUID> pool = new ArrayDeque<>();
            for (UUID candidate : e.eligibleCandidates()) {
                if (candidate != null && !seatedPlayers.contains(candidate) && !pool.contains(candidate)) {
                    pool.add(candidate);
                }
            }
            for (int i = 0; i < won && seatIdx < clampedSeats; i++) {
                UUID holder = pool.poll();
                if (holder != null) {
                    seatedPlayers.add(holder);
                    filled++;
                }
                assignments.add(new SeatAssignment(
                        seatIdx++,
                        holder,
                        holder == null ? "" : (e.independent() ? "" : e.entryId()),
                        e.entryId()
                ));
            }
            filledCount.put(e.entryId(), filled);
        }

        // Fill any remaining unallocated seats as VACANT
        while (seatIdx < clampedSeats) {
            assignments.add(new SeatAssignment(seatIdx++, null, "", ""));
        }

        ElectionBreakdown breakdown = new ElectionBreakdown();
        breakdown.electionId = electionId;
        breakdown.date = dateMs;
        breakdown.totalSeats = clampedSeats;
        breakdown.thresholdPercent = clampedThreshold;
        breakdown.totalVotes = totalVotes;
        for (Entry e : orderedForSeating) {
            int won = wonByEntry.getOrDefault(e.entryId(), 0);
            int filled = filledCount.getOrDefault(e.entryId(), 0);
            int vacant = Math.max(0, won - filled);
            breakdown.rows.add(new PartyAllocationRow(
                    e.entryId(), e.label(), e.independent(), e.votes(), won, filled, vacant,
                    Boolean.TRUE.equals(belowThreshold.get(e.entryId()))
            ));
        }
        return new Result(assignments, breakdown);
    }

    /** Returns > 0 if entry a beats entry b under D'Hondt + deterministic tie-break rules. */
    private static int compareQuotient(Entry a, int divA, Entry b, int divB) {
        long lhs = (long) a.votes() * (long) divB;
        long rhs = (long) b.votes() * (long) divA;
        if (lhs != rhs) return Long.compare(lhs, rhs);
        // Tie-breaker 1: higher total votes
        if (a.votes() != b.votes()) return Integer.compare(a.votes(), b.votes());
        // Tie-breaker 2: earlier nomination timestamp
        if (a.nominatedAt() != b.nominatedAt()) return Long.compare(b.nominatedAt(), a.nominatedAt());
        // Tie-breaker 3: lexicographic ID (earlier lexicographically wins)
        return b.entryId().compareTo(a.entryId());
    }
}
