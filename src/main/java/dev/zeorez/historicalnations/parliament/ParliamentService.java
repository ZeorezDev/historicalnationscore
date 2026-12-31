package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;

import java.util.*;

/**
 * Authoritative server-thread orchestrator for Parliament, Constitution, Coalitions, Ministries,
 * Legislative Bills, Parliamentary Voting, Presidential Veto, Referendums, Budgets, and Admin Overrides.
 */
public final class ParliamentService {
    private static final long HOUR = 3600_000L;
    private static final long DAY = 24L * HOUR;

    private ParliamentService() {}

    private static void check(boolean cond, String msg) {
        if (!cond) throw new IllegalArgumentException(msg);
    }

    // =========================================================================
    // 1. PARLIAMENT & CONSTITUTION ESTABLISHMENT, LOCATION & SESSIONS
    // =========================================================================

    public static Parliament establishParliament(WorldRegistry w, Nation nation, UUID actor, String parliamentName,
                                                 Politics.Government govOverride, Integer seatCountOverride) {
        check(PoliticsConfig.PARLIAMENT_ENABLED.get(), "Parliament system is disabled on this server.");
        check(GovernmentAuthority.isExecutiveLeader(w, nation, actor), "Only the nation leader can establish the National Parliament.");
        check(w.parliaments.getByNation(nation.id()) == null, "This nation already has a National Parliament.");

        Politics.Government gov = govOverride != null ? govOverride
                : Optional.ofNullable(w.politics.government(nation.id())).orElse(Politics.Government.PARLIAMENTARY_REPUBLIC);
        if (w.politics.government(nation.id()) == null) {
            w.politics.setGovernmentByAmendment(nation, gov);
        }

        int seats = seatCountOverride != null ? seatCountOverride : PoliticsConfig.DEFAULT_SEAT_COUNT.get();
        check(seats >= PoliticsConfig.MIN_SEAT_COUNT.get() && seats <= PoliticsConfig.MAX_SEAT_COUNT.get(),
                "Seat count must be between " + PoliticsConfig.MIN_SEAT_COUNT.get() + " and " + PoliticsConfig.MAX_SEAT_COUNT.get() + ".");

        Parliament parl = new Parliament();
        parl.nationId = nation.id();
        parl.name = (parliamentName == null || parliamentName.isBlank()) ? ("Parliament of " + nation.name()) : parliamentName.strip();
        check(parl.name.length() <= 64, "Parliament name exceeds 64 characters.");
        parl.constitution = NationConstitution.createDefault(nation.id(), nation.name(), gov, actor);
        parl.constitution.rules.parliamentSeats = seats;
        parl.termId = 1;
        parl.termStart = System.currentTimeMillis();
        parl.termEnd = parl.termStart + parl.constitution.rules.termDays * DAY;
        parl.resizeSeats(seats);
        parl.recordHistory("PARLIAMENT", "Established " + parl.name + " (" + gov.name() + ", " + seats + " seats)", actor);
        w.parliaments.put(parl);
        w.parliaments.markLeadershipChanged();
        dev.zeorez.historicalnations.chronicle.ChronicleService.onParliamentaryMilestone(
                w, nation,
                dev.zeorez.historicalnations.chronicle.ChronicleModels.EventCategory.POLITICAL,
                dev.zeorez.historicalnations.chronicle.ChronicleModels.EventImportance.NORMAL,
                "Parliament Established: " + parl.name,
                nation.name() + " established " + parl.name + " (" + gov.name() + ", " + seats + " seats) and ratified its Constitution.",
                actor, "parl_est:" + nation.id(), false);
        return parl;
    }

    public static void renameParliament(WorldRegistry w, Nation nation, UUID actor, String newName) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.isExecutiveLeader(w, nation, actor) || GovernmentAuthority.isSpeaker(w, nation.id(), actor),
                "Only the nation leader or Speaker may rename the Parliament.");
        check(newName != null && !newName.isBlank() && newName.strip().length() <= 64, "Parliament name must be 1–64 characters.");
        parl.name = newName.strip();
        parl.recordHistory("PARLIAMENT", "Parliament renamed to " + parl.name, actor);
        w.parliaments.markChanged();
    }

    public static void setParliamentLocation(ServerPlayer actor, String label) {
        WorldRegistry w = WorldRegistry.get(actor.server);
        Nation nation = w.country(actor.getUUID());
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.isExecutiveLeader(w, nation, actor.getUUID())
                || GovernmentAuthority.isSpeaker(w, nation.id(), actor.getUUID())
                || GovernmentAuthority.isPrimeMinister(w, nation.id(), actor.getUUID()),
                "Only the nation leader, Prime Minister, or Speaker may set the parliament location.");

        var pos = actor.blockPosition();
        Territory.Location loc = new Territory.Location(actor.serverLevel().dimension().location(), pos.getX() >> 4, pos.getZ() >> 4);
        Territory claim = w.territory(loc);
        check(claim != null, "Parliament location must be inside claimed national territory.");
        Nation claimNation = w.getTownNation(claim.town()).orElse(null);
        check(claimNation != null && claimNation.id().equals(nation.id()), "Parliament location must belong to your own nation.");

        parl.location = new ParliamentLocation(loc.dimension(), pos.getX(), pos.getY(), pos.getZ(),
                (label == null || label.isBlank()) ? parl.name : label.strip());
        parl.recordHistory("PARLIAMENT", "Parliament chamber set at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ(), actor.getUUID());
        w.parliaments.markChanged();
    }

    public static SessionRecord openSession(WorldRegistry w, Nation nation, UUID actor, String agenda) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.canPresideParliament(w, nation, actor), "Only the Speaker, Prime Minister, or Leader may open a session.");
        check(parl.activeSession() == null, "A parliamentary session is already open.");
        SessionRecord rec = new SessionRecord();
        rec.startedAt = System.currentTimeMillis();
        rec.openedBy = actor;
        rec.agenda = agenda == null ? "" : agenda.strip();
        rec.active = true;
        parl.sessions.add(rec);
        parl.recordHistory("SESSION", "Parliamentary session opened" + (rec.agenda.isBlank() ? "" : ": " + rec.agenda), actor);
        w.parliaments.markChanged();
        return rec;
    }

    public static void closeSession(WorldRegistry w, Nation nation, UUID actor) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.canPresideParliament(w, nation, actor), "Only the Speaker, Prime Minister, or Leader may close a session.");
        SessionRecord active = parl.activeSession();
        check(active != null, "No active parliamentary session.");
        active.active = false;
        active.endedAt = System.currentTimeMillis();
        parl.recordHistory("SESSION", "Parliamentary session adjourned", actor);
        w.parliaments.markChanged();
    }

    public static void setSpeaker(WorldRegistry w, Nation nation, UUID actor, UUID candidateId) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.isExecutiveLeader(w, nation, actor)
                || GovernmentAuthority.isPrimeMinister(w, nation.id(), actor)
                || GovernmentAuthority.isParliamentMember(w, nation.id(), actor),
                "Only parliamentary leadership or members may designate the Speaker.");
        Seat seat = parl.seatOf(candidateId);
        check(seat != null, "The Speaker must be a seated Member of Parliament.");
        if (parl.speakerId != null) {
            Seat old = parl.seatOf(parl.speakerId);
            if (old != null && old.role == ParliamentRole.SPEAKER) old.role = ParliamentRole.MEMBER;
        }
        parl.speakerId = candidateId;
        seat.role = ParliamentRole.SPEAKER;
        parl.recordHistory("SPEAKER", "Speaker of Parliament designated", candidateId);
        w.parliaments.markChanged();
    }

    /** Appointed council seating for Absolute Monarchy / Military Government (advisory or council). */
    public static void appointCouncilSeat(WorldRegistry w, Nation nation, UUID actor, UUID memberId, String memberName) {
        Parliament parl = requireParliament(w, nation.id());
        check(parl.constitution != null && parl.constitution.rules.electoralSystem == ElectoralSystem.APPOINTED_COUNCIL,
                "Direct seat appointments are only allowed for appointed councils.");
        check(GovernmentAuthority.isExecutiveLeader(w, nation, actor), "Only the Head of State may appoint council members.");
        check(w.isPlayerCitizenOfNation(memberId, nation.id()), "Council member must be a citizen of this nation.");
        check(!parl.isMember(memberId), "This player already holds a seat.");
        Seat vacant = parl.seats.stream().filter(Seat::isVacant).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No vacant seats available."));
        vacant.holderId = memberId;
        vacant.holderNameSnapshot = memberName == null ? memberId.toString() : memberName;
        vacant.partyId = "";
        vacant.seatedAt = System.currentTimeMillis();
        vacant.termId = parl.termId;
        vacant.role = ParliamentRole.MEMBER;
        parl.recordHistory("SEAT", "Appointed " + vacant.holderNameSnapshot + " to Seat #" + (vacant.seatIndex + 1), actor);
        w.parliaments.markChanged();
    }

    // =========================================================================
    // 2. PARLIAMENTARY ELECTION COMPLETION & SEAT VACANCY HANDLING
    // =========================================================================

    public static void applyParliamentElectionResult(MinecraftServer server, WorldRegistry w, UUID nationId,
                                                     UUID electionId, long now, DHondtAllocator.Result result,
                                                     Map<String, List<UUID>> lockedLists) {
        Parliament parl = w.parliaments.getByNation(nationId);
        if (parl == null) return;
        parl.termId++;
        parl.termStart = now;
        parl.termEnd = now + (parl.constitution != null ? parl.constitution.rules.termDays : PoliticsConfig.PARLIAMENT_TERM_DAYS.get()) * DAY;
        parl.speakerId = null;
        parl.lockedPartyLists.clear();
        parl.lockedPartyLists.putAll(lockedLists);
        parl.seats.clear();
        parl.totalSeats = result.assignments().size();

        for (DHondtAllocator.SeatAssignment sa : result.assignments()) {
            Seat seat = new Seat();
            seat.seatIndex = sa.seatIndex();
            seat.seatId = UUID.randomUUID();
            seat.holderId = sa.holderId();
            seat.holderNameSnapshot = sa.holderId() == null ? "" : resolvePlayerName(server, sa.holderId());
            seat.partyId = sa.partyId();
            seat.electionId = electionId;
            seat.seatedAt = sa.holderId() == null ? 0L : now;
            seat.termId = parl.termId;
            seat.role = ParliamentRole.MEMBER;
            parl.seats.add(seat);
        }

        parl.electionBreakdowns.add(result.breakdown());
        if (parl.electionBreakdowns.size() > 25) parl.electionBreakdowns.remove(0);

        // In parliamentary systems / constitutional monarchies, cabinet transitions to caretaker until new government forms!
        Politics.Government gov = parl.constitution != null ? parl.constitution.rules.governmentType : w.politics.government(nationId);
        if (gov == Politics.Government.PARLIAMENTARY_REPUBLIC || gov == Politics.Government.CONSTITUTIONAL_MONARCHY) {
            if (parl.cabinet.status == CabinetStatus.ACTIVE) {
                parl.cabinet.status = CabinetStatus.CARETAKER;
                parl.cabinet.confidenceGranted = false;
            }
        }
        // IMPORTANT: In Constitutional Monarchy, Monarch is NEVER replaced by parliamentary elections.
        // IMPORTANT: In Presidential Republic, directly elected President is NEVER replaced by parliamentary elections.

        parl.recordHistory("ELECTION", "Parliamentary Term #" + parl.termId + " seated ("
                + parl.filledSeatCount() + "/" + parl.totalSeats + " filled seats)", null);
        w.parliaments.markLeadershipChanged();
    }

    /** Called automatically when a citizen leaves the nation — vacates seat, attempts locked-list replacement, revokes ministries. */
    public static void onCitizenDeparted(WorldRegistry w, UUID nationId, UUID playerId) {
        Parliament parl = w.parliaments.getByNation(nationId);
        if (parl == null) return;
        boolean changed = false;

        // Revoke any ministries immediately
        if (playerId.equals(parl.cabinet.primeMinisterId)) {
            parl.cabinet.primeMinisterId = null;
            if (parl.cabinet.status == CabinetStatus.ACTIVE) parl.cabinet.status = CabinetStatus.CARETAKER;
            changed = true;
        }
        if (parl.cabinet.ministers.values().removeIf(playerId::equals)) {
            changed = true;
        }

        if (playerId.equals(parl.speakerId)) {
            parl.speakerId = null;
            changed = true;
        }

        Seat seat = parl.seatOf(playerId);
        if (seat != null) {
            String pid = seat.partyId;
            UUID replacement = null;
            if (pid != null && !pid.isBlank()) {
                List<UUID> locked = parl.lockedPartyLists.get(pid);
                if (locked != null) {
                    for (UUID cand : locked) {
                        if (!cand.equals(playerId) && w.isPlayerCitizenOfNation(cand, nationId) && !parl.isMember(cand)) {
                            var cp = w.politics.partyOf(nationId, cand);
                            if (cp != null && pid.equals(cp.getString("id"))) {
                                replacement = cand;
                                break;
                            }
                        }
                    }
                }
            }
            if (replacement != null) {
                seat.holderId = replacement;
                seat.holderNameSnapshot = replacement.toString();
                seat.seatedAt = System.currentTimeMillis();
                seat.role = ParliamentRole.MEMBER;
                parl.recordHistory("SEAT", "Vacated Seat #" + (seat.seatIndex + 1) + " filled from locked party list", replacement);
            } else {
                seat.holderId = null;
                seat.holderNameSnapshot = "";
                seat.partyId = "";
                seat.role = ParliamentRole.MEMBER;
                parl.recordHistory("SEAT", "Seat #" + (seat.seatIndex + 1) + " became vacant (member departed nation)", playerId);
            }
            changed = true;
        }

        if (changed) w.parliaments.markLeadershipChanged();
    }

    // =========================================================================
    // 3. GOVERNMENT FORMATION, COALITIONS, CONFIDENCE & MINISTRIES
    // =========================================================================

    /** Forms a single-party majority government (or initiates confidence vote if constitutionally required). */
    public static Cabinet formSinglePartyGovernment(MinecraftServer server, WorldRegistry w, Nation nation, UUID actor,
                                                    UUID primeMinisterId, String program) {
        Parliament parl = requireParliament(w, nation.id());
        check(w.isPlayerCitizenOfNation(primeMinisterId, nation.id()), "Prime Minister must be a citizen.");
        var party = w.politics.partyOf(nation.id(), actor);
        check(party != null && actor.equals(party.getUUID("leader")), "Only a party leader may form a party government.");
        String pid = party.getString("id");
        int partySeats = parl.partySeats(pid);
        check(partySeats > 0, "Your party holds no seats in Parliament.");
        int filled = Math.max(1, parl.filledSeatCount());
        boolean majority = partySeats * 2 > filled;
        boolean confReq = parl.constitution != null && parl.constitution.rules.confidenceVoteRequired;
        check(majority || confReq, "A single-party government requires a parliamentary majority or a confidence vote.");

        Cabinet cab = parl.cabinet;
        cab.id = UUID.randomUUID();
        cab.primeMinisterId = primeMinisterId;
        cab.rulingPartyId = pid;
        cab.coalitionPartyIds.clear();
        cab.coalitionPartyIds.add(pid);
        cab.ministers.clear();
        cab.ministers.put(Ministry.PRIME_MINISTER, primeMinisterId);
        cab.program = program == null ? "" : program.strip();
        cab.formedAt = System.currentTimeMillis();
        cab.noConfidenceVote = null;
        cab.noConfidenceSponsors.clear();

        if (confReq) {
            cab.status = CabinetStatus.FORMING;
            cab.confidenceGranted = false;
            cab.confidenceVote = createVoteSession("CONFIDENCE", cab.id, parl, false,
                    1, 2, false, PoliticsConfig.BILL_VOTE_DURATION_HOURS.get() * HOUR);
            parl.recordHistory("GOVERNMENT", "Single-party government proposed by " + party.getString("name") + " (confidence vote open)", actor);
        } else {
            activateCabinet(w, nation, parl, cab);
            parl.recordHistory("GOVERNMENT", "Single-party government formed by " + party.getString("name"), actor);
        }
        w.parliaments.markLeadershipChanged();
        return cab;
    }

    /** Creates a multi-party coalition proposal requiring unanimous partner party leader approval. */
    public static CoalitionProposal proposeCoalition(WorldRegistry w, Nation nation, UUID actor,
                                                     UUID primeMinisterId, List<String> partnerPartyIds, String program) {
        Parliament parl = requireParliament(w, nation.id());
        check(PoliticsConfig.ALLOW_COALITIONS.get() && (parl.constitution == null || parl.constitution.rules.coalitionsAllowed),
                "Coalition governments are not permitted under this constitution.");
        var proposerParty = w.politics.partyOf(nation.id(), actor);
        check(proposerParty != null && actor.equals(proposerParty.getUUID("leader")),
                "Only a party leader may propose a coalition.");
        String pid = proposerParty.getString("id");
        check(parl.partySeats(pid) > 0, "Proposing party must hold at least one seat.");
        check(w.isPlayerCitizenOfNation(primeMinisterId, nation.id()), "Proposed Prime Minister must be a citizen.");

        List<String> partners = new ArrayList<>();
        partners.add(pid);
        for (String other : partnerPartyIds) {
            if (other != null && !other.isBlank() && !partners.contains(other)) {
                check(!w.politics.partyTag(nation.id(), other).isEmpty(), "Unknown partner party: " + other);
                check(parl.partySeats(other) > 0, "Coalition partner party must hold seats in Parliament.");
                partners.add(other);
            }
        }
        check(partners.size() >= 2, "A coalition requires at least two parliamentary parties.");

        CoalitionProposal cp = new CoalitionProposal();
        cp.proposerId = actor;
        cp.proposerPartyId = pid;
        cp.primeMinisterId = primeMinisterId;
        cp.partnerPartyIds.addAll(partners);
        cp.partnerApprovals.put(pid, true);
        for (int i = 1; i < partners.size(); i++) cp.partnerApprovals.put(partners.get(i), false);
        cp.proposedMinisters.put(Ministry.PRIME_MINISTER, primeMinisterId);
        cp.program = program == null ? "" : program.strip();
        cp.createdAt = System.currentTimeMillis();
        cp.expiresAt = cp.createdAt + 48L * HOUR;
        cp.active = true;
        parl.coalitionProposals.add(cp);
        parl.recordHistory("COALITION", "Coalition proposed by " + proposerParty.getString("name") + " (" + partners.size() + " parties)", actor);
        w.parliaments.markChanged();
        return cp;
    }

    /** Partner party leader accepts or rejects a coalition proposal. When all partners approve, government enters confidence/active state. */
    public static void respondCoalition(WorldRegistry w, Nation nation, UUID actor, UUID proposalId, boolean accept) {
        Parliament parl = requireParliament(w, nation.id());
        CoalitionProposal cp = parl.coalitionProposals.stream().filter(p -> p.active && p.id.equals(proposalId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Active coalition proposal not found."));
        var party = w.politics.partyOf(nation.id(), actor);
        check(party != null && actor.equals(party.getUUID("leader")), "Only a partner party leader may approve or decline.");
        String pid = party.getString("id");
        check(cp.partnerPartyIds.contains(pid), "Your party is not part of this coalition proposal.");

        if (!accept) {
            cp.active = false;
            parl.recordHistory("COALITION", "Coalition proposal declined by " + party.getString("name"), actor);
            w.parliaments.markChanged();
            return;
        }

        cp.partnerApprovals.put(pid, true);
        if (cp.allPartnersApproved()) {
            cp.active = false;
            Cabinet cab = parl.cabinet;
            cab.id = UUID.randomUUID();
            cab.primeMinisterId = cp.primeMinisterId;
            cab.rulingPartyId = cp.proposerPartyId;
            cab.coalitionPartyIds.clear();
            cab.coalitionPartyIds.addAll(cp.partnerPartyIds);
            cab.ministers.clear();
            cab.ministers.putAll(cp.proposedMinisters);
            cab.ministers.put(Ministry.PRIME_MINISTER, cp.primeMinisterId);
            cab.program = cp.program;
            cab.formedAt = System.currentTimeMillis();
            cab.noConfidenceVote = null;
            cab.noConfidenceSponsors.clear();

            boolean confReq = parl.constitution != null && parl.constitution.rules.confidenceVoteRequired;
            if (confReq) {
                cab.status = CabinetStatus.FORMING;
                cab.confidenceGranted = false;
                cab.confidenceVote = createVoteSession("CONFIDENCE", cab.id, parl, false,
                        1, 2, false, PoliticsConfig.BILL_VOTE_DURATION_HOURS.get() * HOUR);
                parl.recordHistory("COALITION", "Coalition approved by all partners; confidence vote opened", actor);
            } else {
                activateCabinet(w, nation, parl, cab);
                parl.recordHistory("COALITION", "Coalition government formed", actor);
            }
            w.parliaments.markLeadershipChanged();
        } else {
            w.parliaments.markChanged();
        }
    }

    /** Casts an individual MP's vote in a Confidence or No-Confidence vote. Party leaders CANNOT vote for other MPs! */
    public static void castConfidenceBallot(WorldRegistry w, Nation nation, UUID actor, boolean isNoConfidence, VoteChoice choice) {
        Parliament parl = requireParliament(w, nation.id());
        Seat seat = parl.seatOf(actor);
        check(seat != null && w.isPlayerCitizenOfNation(actor, nation.id()), "Only seated Members of Parliament may vote.");
        VoteSession vs = isNoConfidence ? parl.cabinet.noConfidenceVote : parl.cabinet.confidenceVote;
        check(vs != null && !vs.closed, isNoConfidence ? "No active no-confidence vote." : "No active confidence vote.");
        check(System.currentTimeMillis() < vs.endsAt, "Voting window has closed.");
        check(!vs.ballots.containsKey(actor), "You have already voted in this motion.");

        vs.ballots.put(actor, choice);
        recordSeatVote(seat, choice);
        if (vs.ballots.size() >= Math.max(1, vs.filledSeatsSnapshot)) {
            resolveConfidenceVote(w, nation, parl, isNoConfidence, System.currentTimeMillis());
        }
        w.parliaments.markChanged();
    }

    /** Sponsors / initiates a motion of no-confidence. Blocked against directly elected Presidents! */
    public static boolean sponsorNoConfidence(WorldRegistry w, Nation nation, UUID actor) {
        Parliament parl = requireParliament(w, nation.id());
        Politics.Government gov = parl.constitution != null ? parl.constitution.rules.governmentType : w.politics.government(nation.id());
        check(gov != Politics.Government.PRESIDENTIAL_REPUBLIC,
                "A parliamentary no-confidence motion cannot remove a directly elected President.");
        check(gov != Politics.Government.ABSOLUTE_MONARCHY && gov != Politics.Government.MILITARY_GOVERNMENT,
                "No-confidence motions are not available under this government type.");
        check(parl.cabinet.status == CabinetStatus.ACTIVE, "There is no active cabinet to challenge.");
        check(parl.cabinet.noConfidenceVote == null || parl.cabinet.noConfidenceVote.closed, "A no-confidence vote is already active.");
        Seat seat = parl.seatOf(actor);
        check(seat != null, "Only Members of Parliament may sponsor a no-confidence motion.");

        long now = System.currentTimeMillis();
        long cooldownMs = PoliticsConfig.NO_CONFIDENCE_COOLDOWN_HOURS.get() * HOUR;
        check(now - parl.cabinet.lastNoConfidenceAt >= cooldownMs, "No-confidence cooldown is still active.");

        parl.cabinet.noConfidenceSponsors.add(actor);
        int thresholdPct = parl.constitution != null ? parl.constitution.rules.noConfidenceThresholdPercent
                : PoliticsConfig.NO_CONFIDENCE_THRESHOLD_PERCENT.get();
        int filled = Math.max(1, parl.filledSeatCount());
        boolean triggered = (long) parl.cabinet.noConfidenceSponsors.size() * 100L >= (long) thresholdPct * (long) filled;
        if (triggered) {
            parl.cabinet.noConfidenceSponsors.clear();
            parl.cabinet.lastNoConfidenceAt = now;
            parl.cabinet.noConfidenceVote = createVoteSession("NO_CONFIDENCE", parl.cabinet.id, parl, false,
                    1, 2, false, PoliticsConfig.BILL_VOTE_DURATION_HOURS.get() * HOUR);
            parl.recordHistory("NO_CONFIDENCE", "Motion of No Confidence opened against the Government", actor);
        }
        w.parliaments.markChanged();
        return triggered;
    }

    public static void resolveConfidenceVote(WorldRegistry w, Nation nation, Parliament parl, boolean isNoConfidence, long now) {
        VoteSession vs = isNoConfidence ? parl.cabinet.noConfidenceVote : parl.cabinet.confidenceVote;
        if (vs == null || vs.closed) return;
        vs.closed = true;
        boolean passed = vs.quorumMet() && vs.majorityMet();
        vs.passed = passed;
        vs.summary = "YES=" + vs.yesCount() + " NO=" + vs.noCount() + " ABSTAIN=" + vs.abstainCount()
                + (vs.quorumMet() ? "" : " (QUORUM FAILED)");

        if (!isNoConfidence) {
            if (passed) {
                activateCabinet(w, nation, parl, parl.cabinet);
                parl.recordHistory("GOVERNMENT", "Government won parliamentary confidence (" + vs.summary + ")", parl.cabinet.primeMinisterId);
            } else {
                parl.cabinet.status = CabinetStatus.NONE;
                parl.cabinet.confidenceGranted = false;
                parl.cabinet.ministers.clear();
                parl.recordHistory("GOVERNMENT", "Proposed government failed confidence vote (" + vs.summary + ")", null);
            }
        } else {
            if (passed) {
                // Cabinet falls -> CARETAKER, ministers revoked immediately! Directly elected president / monarch / wars / economy untouched!
                parl.cabinet.status = CabinetStatus.CARETAKER;
                parl.cabinet.confidenceGranted = false;
                parl.cabinet.ministers.clear();
                parl.recordHistory("NO_CONFIDENCE", "No-Confidence motion PASSED (" + vs.summary + "). Government dismissed to caretaker.", null);
                dev.zeorez.historicalnations.chronicle.ChronicleService.onParliamentaryMilestone(
                        w, nation,
                        dev.zeorez.historicalnations.chronicle.ChronicleModels.EventCategory.POLITICAL,
                        dev.zeorez.historicalnations.chronicle.ChronicleModels.EventImportance.MAJOR,
                        "Government Dismissed: " + nation.name(),
                        "A parliamentary No-Confidence motion passed in " + nation.name() + " (" + vs.summary + ").",
                        null, "noconf:" + parl.cabinet.id + ":" + now, true);
            } else {
                parl.recordHistory("NO_CONFIDENCE", "Government survived No-Confidence vote (" + vs.summary + ")", parl.cabinet.primeMinisterId);
            }
        }
        w.parliaments.markLeadershipChanged();
    }

    private static void activateCabinet(WorldRegistry w, Nation nation, Parliament parl, Cabinet cab) {
        cab.status = CabinetStatus.ACTIVE;
        cab.confidenceGranted = true;
        cab.formedAt = System.currentTimeMillis();
        // Update MP seat roles
        for (Seat s : parl.seats) {
            if (s.role == ParliamentRole.PRIME_MINISTER || s.role == ParliamentRole.MINISTER) s.role = ParliamentRole.MEMBER;
            if (s.holderId != null && s.holderId.equals(cab.primeMinisterId)) s.role = ParliamentRole.PRIME_MINISTER;
            else if (s.holderId != null && cab.ministers.containsValue(s.holderId)) s.role = ParliamentRole.MINISTER;
        }
        // In Parliamentary Republic / Constitutional Monarchy, PM becomes executive head of government (Monarch stays Monarch!)
        Politics.Government gov = parl.constitution != null ? parl.constitution.rules.governmentType : w.politics.government(nation.id());
        if ((gov == Politics.Government.PARLIAMENTARY_REPUBLIC || gov == Politics.Government.CONSTITUTIONAL_MONARCHY)
                && cab.primeMinisterId != null) {
            w.politics.setExecutive(nation.id(), cab.primeMinisterId);
            w.politics.setRulingParty(nation.id(), cab.rulingPartyId);
        }
        boolean coalition = cab.coalitionPartyIds.size() >= 2;
        Map<String, String> partyMeta = w.politics.partyIdentitySnapshotMap(nation.id(), cab.rulingPartyId);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onParliamentaryMilestone(
                w, nation,
                dev.zeorez.historicalnations.chronicle.ChronicleModels.EventCategory.POLITICAL,
                dev.zeorez.historicalnations.chronicle.ChronicleModels.EventImportance.MAJOR,
                (coalition ? "Coalition Government Formed: " : "New Government Formed: ") + nation.name(),
                nation.name() + " inaugurated a new " + (coalition ? ("coalition government (" + cab.coalitionPartyIds.size() + " parties)") : "government") + ".",
                cab.primeMinisterId, "cabinet:" + cab.id, true, partyMeta);
    }

    public static void appointMinister(WorldRegistry w, Nation nation, UUID actor, Ministry ministry, UUID targetPlayer) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.canAppointMinisters(w, nation, actor), "You are not authorized to appoint ministers.");
        check(w.isPlayerCitizenOfNation(targetPlayer, nation.id()), "Minister must be a citizen of this nation.");
        if (parl.cabinet.status == CabinetStatus.NONE) {
            // Presidential/Executive cabinet creation
            parl.cabinet.status = CabinetStatus.ACTIVE;
            parl.cabinet.primeMinisterId = w.leader(nation);
            parl.cabinet.formedAt = System.currentTimeMillis();
        }
        if (ministry == Ministry.PRIME_MINISTER) {
            parl.cabinet.primeMinisterId = targetPlayer;
        }
        parl.cabinet.ministers.put(ministry, targetPlayer);
        Seat s = parl.seatOf(targetPlayer);
        if (s != null && s.role == ParliamentRole.MEMBER) {
            s.role = ministry == Ministry.PRIME_MINISTER ? ParliamentRole.PRIME_MINISTER : ParliamentRole.MINISTER;
        }
        parl.recordHistory("MINISTRY", "Appointed " + ministry.name() + " minister", targetPlayer);
        w.parliaments.markLeadershipChanged();
    }

    public static void dismissMinister(WorldRegistry w, Nation nation, UUID actor, Ministry ministry) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.canAppointMinisters(w, nation, actor), "You are not authorized to dismiss ministers.");
        UUID prev = parl.cabinet.ministers.remove(ministry);
        check(prev != null, "No minister is currently assigned to " + ministry.name() + ".");
        if (ministry == Ministry.PRIME_MINISTER) parl.cabinet.primeMinisterId = null;
        Seat s = parl.seatOf(prev);
        if (s != null && (s.role == ParliamentRole.MINISTER || s.role == ParliamentRole.PRIME_MINISTER)) {
            s.role = ParliamentRole.MEMBER;
        }
        parl.recordHistory("MINISTRY", "Dismissed " + ministry.name() + " minister (powers revoked immediately)", actor);
        w.parliaments.markLeadershipChanged();
    }

    // =========================================================================
    // 4. LEGISLATIVE BILLS, VOTING, PRESIDENTIAL VETO & OVERRIDE
    // =========================================================================

    public static LegislativeBill submitBill(WorldRegistry w, Nation nation, UUID actor, String title, String summary,
                                             String body, BillType type, LawEffect effect, boolean secretVote) {
        Parliament parl = requireParliament(w, nation.id());
        boolean eligibleSponsor = GovernmentAuthority.isParliamentMember(w, nation.id(), actor)
                || GovernmentAuthority.isPrimeMinister(w, nation.id(), actor)
                || GovernmentAuthority.isExecutiveLeader(w, nation, actor)
                || !GovernmentAuthority.ministriesOf(w, nation.id(), actor).isEmpty();
        check(eligibleSponsor, "Only Members of Parliament, Ministers, or the Head of State may submit bills.");
        check(title != null && !title.isBlank() && title.strip().length() <= 80, "Bill title must be 1–80 characters.");
        check(summary != null && summary.length() <= 200, "Bill summary exceeds 200 characters.");
        check(body != null && body.length() <= 2000, "Bill body exceeds 2000 characters.");

        // Anti-spam limits
        long activeCount = parl.bills.stream().filter(b -> b.status.isActivePipeline()).count();
        check(activeCount < PoliticsConfig.MAX_ACTIVE_BILLS_PER_NATION.get(),
                "Maximum active bills per nation reached (" + PoliticsConfig.MAX_ACTIVE_BILLS_PER_NATION.get() + ").");
        long now = System.currentTimeMillis();
        List<Long> subs = parl.dailyBillSubmissions.computeIfAbsent(actor, k -> new ArrayList<>());
        subs.removeIf(ts -> now - ts > DAY);
        check(subs.size() < PoliticsConfig.MAX_BILLS_PER_PLAYER_PER_DAY.get(),
                "Daily bill submission limit reached (" + PoliticsConfig.MAX_BILLS_PER_PLAYER_PER_DAY.get() + "/day).");

        // Strictly validate effect before allowing submission!
        LawEffectEngine.validate(w, parl, effect);

        LegislativeBill bill = new LegislativeBill();
        bill.billNumber = parl.nextBillNumber++;
        bill.nationId = nation.id();
        bill.title = title.strip();
        bill.summary = summary.strip();
        bill.body = body.strip();
        bill.type = type;
        bill.status = BillStatus.SUBMITTED;
        bill.sponsorId = actor;
        var pTag = w.politics.partyOf(nation.id(), actor);
        bill.sponsorPartyId = pTag == null ? "" : pTag.getString("id");
        bill.effect = effect.copy();
        bill.secretVote = secretVote;
        bill.createdAt = now;
        bill.submittedAt = now;
        parl.bills.add(bill);
        subs.add(now);
        parl.recordHistory("BILL", "Bill #" + bill.billNumber + " submitted: " + bill.title, actor);
        w.parliaments.markChanged();
        return bill;
    }

    public static void openBillVoting(WorldRegistry w, Nation nation, UUID actor, UUID billId, Integer durationHoursOverride) {
        Parliament parl = requireParliament(w, nation.id());
        LegislativeBill bill = parl.findBill(billId);
        check(bill != null, "Bill not found.");
        check(bill.status == BillStatus.SUBMITTED || bill.status == BillStatus.UNDER_DISCUSSION || bill.status == BillStatus.DRAFT,
                "Bill is not in a submittable state (" + bill.status + ").");
        boolean canOpen = GovernmentAuthority.canPresideParliament(w, nation, actor)
                || actor.equals(bill.sponsorId) && parl.speakerId == null;
        check(canOpen, "Only the Speaker, Prime Minister, or Leader may open voting on a bill.");
        check(parl.filledSeatCount() > 0, "Parliament has no seated members to vote.");

        // Re-validate effect right before vote opens (e.g. prevent constitutional amendment if election started!)
        LawEffectEngine.validate(w, parl, bill.effect);

        ConstitutionalRules rules = parl.constitution != null ? parl.constitution.rules : new ConstitutionalRules();
        boolean isConst = bill.type == BillType.CONSTITUTIONAL_AMENDMENT || bill.effect.kind == EffectKind.AMEND_CONSTITUTION;
        int majNum = isConst ? rules.amendmentMajorityNum : rules.ordinaryMajorityNum;
        int majDen = isConst ? rules.amendmentMajorityDen : rules.ordinaryMajorityDen;
        long durMs = (durationHoursOverride != null && durationHoursOverride > 0
                ? durationHoursOverride : PoliticsConfig.BILL_VOTE_DURATION_HOURS.get()) * HOUR;

        bill.activeVote = createVoteSession("BILL", bill.id, parl, bill.secretVote, majNum, majDen, isConst, durMs);
        bill.status = BillStatus.VOTING;
        parl.recordHistory("VOTE_OPEN", "Voting opened on Bill #" + bill.billNumber + ": " + bill.title, actor);
        w.parliaments.markChanged();
    }

    public static void castBillVote(ServerPlayer actor, UUID billId, VoteChoice choice) {
        WorldRegistry w = WorldRegistry.get(actor.server);
        Nation nation = w.country(actor.getUUID());
        Parliament parl = requireParliament(w, nation.id());
        castBillVoteInternal(w, nation, parl, actor.getUUID(), actor, billId, choice);
    }

    /** Server-authoritative bill vote (handles both ordinary bill votes and veto-override votes). */
    public static void castBillVoteInternal(WorldRegistry w, Nation nation, Parliament parl, UUID actorId, ServerPlayer playerOrNull,
                                            UUID billId, VoteChoice choice) {
        check(w.isPlayerCitizenOfNation(actorId, nation.id()), "You are not a citizen of this nation.");
        Seat seat = parl.seatOf(actorId);
        check(seat != null, "Only seated Members of Parliament may vote on legislation.");

        if (PoliticsConfig.REQUIRE_PHYSICAL_ATTENDANCE.get() && parl.location != null && playerOrNull != null) {
            boolean inDim = playerOrNull.serverLevel().dimension().location().equals(parl.location.dimension);
            double distSq = playerOrNull.blockPosition().distSqr(new net.minecraft.core.BlockPos(parl.location.x, parl.location.y, parl.location.z));
            check(inDim && distSq <= 64.0 * 64.0, "Physical attendance inside the Parliament Chamber is required to vote.");
        }

        LegislativeBill bill = parl.findBill(billId);
        check(bill != null, "Bill not found.");

        boolean isOverride = bill.status == BillStatus.VETOED && bill.overrideVote != null && !bill.overrideVote.closed;
        VoteSession vs = isOverride ? bill.overrideVote : bill.activeVote;
        check((bill.status == BillStatus.VOTING || isOverride) && vs != null && !vs.closed,
                "Voting is not currently open on Bill #" + bill.billNumber + ".");
        long now = System.currentTimeMillis();
        check(now < vs.endsAt, "Voting window has expired.");
        check(!vs.ballots.containsKey(actorId), "You have already voted on this bill.");

        vs.ballots.put(actorId, choice);
        recordSeatVote(seat, choice);
        // Auto-close cleanly only if EVERY filled seat has voted
        if (vs.ballots.size() >= Math.max(1, vs.filledSeatsSnapshot)) {
            if (isOverride) resolveOverrideVote(w, nation, parl, bill, now);
            else resolveBillVote(w, nation, parl, bill, now);
        }
        w.parliaments.markChanged();
    }

    public static void resolveBillVote(WorldRegistry w, Nation nation, Parliament parl, LegislativeBill bill, long now) {
        VoteSession vs = bill.activeVote;
        if (vs == null || vs.closed) return;
        vs.closed = true;
        boolean passed = vs.quorumMet() && vs.majorityMet();
        vs.passed = passed;
        vs.summary = "YES=" + vs.yesCount() + " NO=" + vs.noCount() + " ABSTAIN=" + vs.abstainCount()
                + (vs.quorumMet() ? "" : " (QUORUM NOT MET)");

        if (!passed) {
            bill.status = BillStatus.REJECTED;
            bill.resolvedAt = now;
            parl.recordHistory("BILL_REJECTED", "Bill #" + bill.billNumber + " rejected (" + vs.summary + ")", null);
            w.parliaments.markChanged();
            return;
        }

        ConstitutionalRules rules = parl.constitution != null ? parl.constitution.rules : new ConstitutionalRules();
        boolean isConst = bill.type == BillType.CONSTITUTIONAL_AMENDMENT || bill.effect.kind == EffectKind.AMEND_CONSTITUTION;

        // Advisory council bills require executive ratification (veto/sign window) or remain advisory
        if (isConst && (rules.referendumRequiredForAmendments || PoliticsConfig.REQUIRE_REFERENDUM_FOR_AMENDMENTS.get())) {
            bill.status = BillStatus.PENDING_REFERENDUM;
            Referendum ref = createReferendumInternal(w, nation, parl,
                    "Constitutional Amendment: " + bill.title,
                    "Do you approve Constitutional Amendment Bill #" + bill.billNumber + ": " + bill.title + "?",
                    true, bill.id, PoliticsConfig.REFERENDUM_DURATION_HOURS.get(), now);
            bill.referendumId = ref.id;
            parl.recordHistory("REFERENDUM", "Bill #" + bill.billNumber + " passed Parliament and sent to binding referendum", null);
            w.parliaments.markChanged();
            return;
        }

        if (rules.presidentialVetoEnabled) {
            bill.status = BillStatus.PASSED;
            bill.vetoDeadline = now + rules.vetoWindowHours * HOUR;
            parl.recordHistory("BILL_PASSED", "Bill #" + bill.billNumber + " passed Parliament (" + vs.summary + "); awaiting executive review", null);
            w.parliaments.markChanged();
            return;
        }

        // Parliamentary republic / constitutional monarchy without presidential veto -> enact immediately!
        LawEffectEngine.executeAndEnact(w, parl, bill, null, now);
    }

    /** Executive signs a PASSED bill immediately (skipping remainder of veto window). */
    public static EnactedLaw signBill(WorldRegistry w, Nation nation, UUID actor, UUID billId) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.canVetoBill(w, nation, actor), "You do not have executive assent/veto authority.");
        LegislativeBill bill = parl.findBill(billId);
        check(bill != null && bill.status == BillStatus.PASSED, "Bill is not awaiting executive signature.");
        return LawEffectEngine.executeAndEnact(w, parl, bill, actor, System.currentTimeMillis());
    }

    /** Presidential / Head-of-State veto during the veto window. */
    public static void vetoBill(WorldRegistry w, Nation nation, UUID actor, UUID billId, String reason) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.canVetoBill(w, nation, actor), "Your office does not have constitutional veto power.");
        LegislativeBill bill = parl.findBill(billId);
        check(bill != null && bill.status == BillStatus.PASSED, "Only passed bills awaiting review can be vetoed.");
        long now = System.currentTimeMillis();
        check(bill.vetoDeadline <= 0 || now < bill.vetoDeadline, "Veto review window has already expired.");

        bill.status = BillStatus.VETOED;
        bill.vetoedBy = actor;
        bill.vetoReason = reason == null ? "" : reason.strip();
        parl.recordHistory("VETO", "Bill #" + bill.billNumber + " VETOED" + (bill.vetoReason.isBlank() ? "" : ": " + bill.vetoReason), actor);
        w.parliaments.markChanged();
    }

    /** Opens a constitutional veto override vote (default 2/3 of Parliament seats). */
    public static void openVetoOverride(WorldRegistry w, Nation nation, UUID actor, UUID billId) {
        Parliament parl = requireParliament(w, nation.id());
        LegislativeBill bill = parl.findBill(billId);
        check(bill != null && bill.status == BillStatus.VETOED, "Bill is not currently vetoed.");
        check(bill.overrideVote == null, "A veto override vote has already been held on this bill.");
        check(GovernmentAuthority.canPresideParliament(w, nation, actor) || GovernmentAuthority.isParliamentMember(w, nation.id(), actor),
                "Only Members of Parliament may initiate a veto override.");
        ConstitutionalRules rules = parl.constitution != null ? parl.constitution.rules : new ConstitutionalRules();
        bill.overrideVote = createVoteSession("VETO_OVERRIDE", bill.id, parl, false,
                rules.vetoOverrideNum, rules.vetoOverrideDen, true, PoliticsConfig.BILL_VOTE_DURATION_HOURS.get() * HOUR);
        parl.recordHistory("VETO_OVERRIDE", "Veto override vote opened on Bill #" + bill.billNumber
                + " (requires " + rules.vetoOverrideNum + "/" + rules.vetoOverrideDen + " of seats)", actor);
        w.parliaments.markChanged();
    }

    public static void resolveOverrideVote(WorldRegistry w, Nation nation, Parliament parl, LegislativeBill bill, long now) {
        VoteSession vs = bill.overrideVote;
        if (vs == null || vs.closed) return;
        vs.closed = true;
        boolean passed = vs.quorumMet() && vs.majorityMet();
        vs.passed = passed;
        vs.summary = "OVERRIDE YES=" + vs.yesCount() + " NO=" + vs.noCount() + " ABSTAIN=" + vs.abstainCount();
        if (passed) {
            parl.recordHistory("VETO_OVERRIDE", "Veto OVERRIDDEN on Bill #" + bill.billNumber + " (" + vs.summary + ")", null);
            LawEffectEngine.executeAndEnact(w, parl, bill, null, now);
        } else {
            bill.status = BillStatus.REJECTED;
            bill.resolvedAt = now;
            parl.recordHistory("VETO_OVERRIDE", "Veto sustained on Bill #" + bill.billNumber + " (" + vs.summary + ")", null);
            w.parliaments.markChanged();
        }
    }

    // =========================================================================
    // 5. PUBLIC BUDGET DISBURSEMENTS (ANTI-MINTING / ANTI-DOUBLE-SPEND)
    // =========================================================================

    public static void disburseBudget(WorldRegistry w, Nation nation, UUID actor, UUID budgetId, UUID recipientId, boolean recipientIsTown, long amount, String note) {
        Parliament parl = requireParliament(w, nation.id());
        BudgetAuthorization budget = parl.budgets.stream().filter(b -> b.id.equals(budgetId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Budget authorization not found."));
        check(budget.active, "This budget authorization is no longer active.");
        check(budget.expiresAt <= 0 || System.currentTimeMillis() < budget.expiresAt, "Budget authorization has expired.");
        check(GovernmentAuthority.canDisburseBudget(w, nation, actor, budget), "You are not authorized to draw from this budget.");
        check(amount > 0 && amount <= budget.remaining(), "Amount exceeds remaining budget authorization (" + budget.remaining() + " " + budget.currency + ").");
        long treasury = w.nationTreasuryBalance(nation.id(), budget.currency);
        check(treasury >= amount, "Insufficient nation treasury balance (" + treasury + " < " + amount + " " + budget.currency + ").");

        // Strictly transfers real funds from Nation Treasury (never mints currency!)
        w.transferNationBudget(nation.id(), recipientId, recipientIsTown, amount, budget.currency,
                actor.toString(), "Budget [" + budget.category + "] " + (note == null ? "" : note));
        budget.spentAmount += amount;
        budget.disbursements.add(amount + " " + budget.currency + " -> " + recipientId + (note == null || note.isBlank() ? "" : " (" + note + ")"));
        if (budget.disbursements.size() > 50) budget.disbursements.remove(0);
        parl.recordHistory("BUDGET", "Disbursed " + amount + " " + budget.currency + " from budget [" + budget.category + "]", actor);
        w.parliaments.markChanged();
    }

    // =========================================================================
    // 6. PHYSICAL REFERENDUMS
    // =========================================================================

    public static Referendum createReferendum(WorldRegistry w, Nation nation, UUID actor, String title, String question,
                                              boolean binding, UUID attachedBillId, int durationHours) {
        Parliament parl = requireParliament(w, nation.id());
        check(GovernmentAuthority.isExecutiveLeader(w, nation, actor)
                || GovernmentAuthority.isPrimeMinister(w, nation.id(), actor)
                || GovernmentAuthority.isSpeaker(w, nation.id(), actor),
                "Only the Leader, Prime Minister, or Speaker may call a national referendum.");
        check(parl.activeReferendum() == null, "A national referendum is already active.");
        check(title != null && !title.isBlank() && title.length() <= 80, "Referendum title must be 1–80 characters.");
        check(question != null && !question.isBlank() && question.length() <= 200, "Referendum question must be 1–200 characters.");
        if (attachedBillId != null) {
            LegislativeBill b = parl.findBill(attachedBillId);
            check(b != null, "Attached bill not found.");
        }
        int dur = Math.max(1, Math.min(720, durationHours > 0 ? durationHours : PoliticsConfig.REFERENDUM_DURATION_HOURS.get()));
        Referendum ref = createReferendumInternal(w, nation, parl, title.strip(), question.strip(), binding, attachedBillId, dur, System.currentTimeMillis());
        parl.recordHistory("REFERENDUM", (binding ? "Binding" : "Advisory") + " referendum opened: " + ref.title, actor);
        w.parliaments.markChanged();
        return ref;
    }

    private static Referendum createReferendumInternal(WorldRegistry w, Nation nation, Parliament parl, String title,
                                                       String question, boolean binding, UUID attachedBillId, int durationHours, long now) {
        Referendum ref = new Referendum();
        ref.nationId = nation.id();
        ref.title = title;
        ref.question = question;
        ref.binding = binding;
        ref.attachedBillId = attachedBillId;
        ref.startedAt = now;
        ref.endsAt = now + durationHours * HOUR;
        ref.status = "VOTING_OPEN";
        // Build eligible citizen roll at referendum start
        for (var town : w.towns()) {
            if (w.getTownNation(town.id()).map(n -> n.id().equals(nation.id())).orElse(false)) {
                for (UUID citizen : w.members(town.id())) {
                    ref.roll.add(citizen);
                }
            }
        }
        ref.eligibleVoters = ref.roll.size();
        parl.referendums.add(ref);
        return ref;
    }

    public static void onReferendumVoteDeposited(MinecraftServer server, WorldRegistry w, UUID nationId, Referendum ref) {
        w.parliaments.markChanged();
    }

    public static void closeReferendum(WorldRegistry w, Nation nation, Parliament parl, Referendum ref, long now) {
        if (ref == null || ref.closed) return;
        ref.closed = true;
        int totalCast = ref.yesVotes + ref.noVotes;
        boolean quorumOk = ref.quorumPercent <= 0 || ((long) totalCast * 100L >= (long) ref.quorumPercent * Math.max(1L, ref.eligibleVoters));
        // Zero votes NEVER pass a referendum!
        boolean passed = totalCast > 0 && quorumOk && ref.yesVotes > ref.noVotes;
        ref.passed = passed;
        ref.status = passed ? "APPROVED" : "REJECTED";

        parl.recordHistory("REFERENDUM", "Referendum '" + ref.title + "' " + ref.status
                + " (EVET=" + ref.yesVotes + ", HAYIR=" + ref.noVotes + ")", null);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onParliamentaryMilestone(
                w, nation,
                dev.zeorez.historicalnations.chronicle.ChronicleModels.EventCategory.ELECTION,
                dev.zeorez.historicalnations.chronicle.ChronicleModels.EventImportance.NORMAL,
                "Referendum " + ref.status + ": " + ref.title,
                nation.name() + " concluded national referendum '" + ref.title + "' — " + ref.status
                        + " (YES=" + ref.yesVotes + ", NO=" + ref.noVotes + ").",
                null, "ref:" + ref.id, false);

        if (ref.binding && ref.attachedBillId != null && !ref.effectApplied) {
            LegislativeBill bill = parl.findBill(ref.attachedBillId);
            if (bill != null && !bill.effectExecuted) {
                ref.effectApplied = true;
                if (passed) {
                    LawEffectEngine.executeAndEnact(w, parl, bill, null, now);
                } else {
                    bill.status = BillStatus.REJECTED;
                    bill.resolvedAt = now;
                    parl.recordHistory("BILL_REJECTED", "Bill #" + bill.billNumber + " rejected by national referendum", null);
                }
            }
        }
        w.parliaments.markChanged();
    }

    // =========================================================================
    // 7. ADMIN OVERRIDE & AUDIT SYSTEM
    // =========================================================================

    public static void adminForceResolveBill(WorldRegistry w, Nation nation, UUID adminId, UUID billId, String reason) {
        Parliament parl = requireParliament(w, nation.id());
        LegislativeBill bill = parl.findBill(billId);
        check(bill != null, "Bill not found.");
        String before = bill.status.name();
        long now = System.currentTimeMillis();
        if (bill.status == BillStatus.VOTING && bill.activeVote != null && !bill.activeVote.closed) {
            resolveBillVote(w, nation, parl, bill, now);
        } else if (bill.status == BillStatus.PASSED) {
            LawEffectEngine.executeAndEnact(w, parl, bill, adminId, now);
        } else if (bill.status == BillStatus.VETOED && bill.overrideVote != null && !bill.overrideVote.closed) {
            resolveOverrideVote(w, nation, parl, bill, now);
        }
        parl.recordAdminAudit(adminId, "FORCE_RESOLVE_BILL #" + bill.billNumber, reason, before, bill.status.name());
        w.parliaments.markChanged();
    }

    public static void adminDissolveParliament(WorldRegistry w, Nation nation, UUID adminId, String reason) {
        Parliament parl = requireParliament(w, nation.id());
        String before = "Term#" + parl.termId + " filled=" + parl.filledSeatCount();
        for (Seat s : parl.seats) {
            s.holderId = null;
            s.holderNameSnapshot = "";
            s.partyId = "";
            s.role = ParliamentRole.MEMBER;
        }
        parl.speakerId = null;
        parl.cabinet.status = CabinetStatus.CARETAKER;
        parl.cabinet.ministers.clear();
        parl.recordAdminAudit(adminId, "DISSOLVE_PARLIAMENT", reason, before, "ALL_SEATS_VACATED");
        parl.recordHistory("ADMIN", "Parliament dissolved by server administrator: " + reason, adminId);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onParliamentDissolved(w, nation, adminId, reason);
        dev.zeorez.historicalnations.ideology.NationalModifierEngine.invalidate(nation.id());
        w.parliaments.markLeadershipChanged();
    }

    public static void adminSetSeatCount(WorldRegistry w, Nation nation, UUID adminId, int seats, String reason) {
        Parliament parl = requireParliament(w, nation.id());
        check(seats >= PoliticsConfig.MIN_SEAT_COUNT.get() && seats <= PoliticsConfig.MAX_SEAT_COUNT.get(), "Seat count out of range.");
        String before = String.valueOf(parl.totalSeats);
        parl.resizeSeats(seats);
        if (parl.constitution != null) parl.constitution.rules.parliamentSeats = seats;
        parl.recordAdminAudit(adminId, "SET_SEAT_COUNT", reason, before, String.valueOf(seats));
        w.parliaments.markChanged();
    }

    public static void adminCloseReferendum(WorldRegistry w, Nation nation, UUID adminId, String reason) {
        Parliament parl = requireParliament(w, nation.id());
        Referendum ref = parl.activeReferendum();
        check(ref != null, "No active referendum.");
        String before = ref.status;
        closeReferendum(w, nation, parl, ref, System.currentTimeMillis());
        parl.recordAdminAudit(adminId, "CLOSE_REFERENDUM", reason, before, ref.status);
        w.parliaments.markChanged();
    }

    public static void adminCancelBill(WorldRegistry w, Nation nation, UUID adminId, UUID billId, String reason) {
        Parliament parl = requireParliament(w, nation.id());
        LegislativeBill bill = parl.findBill(billId);
        check(bill != null && !bill.status.isTerminal(), "Active bill not found.");
        String before = bill.status.name();
        bill.status = BillStatus.EXPIRED;
        if (bill.activeVote != null) bill.activeVote.closed = true;
        if (bill.overrideVote != null) bill.overrideVote.closed = true;
        bill.resolvedAt = System.currentTimeMillis();
        parl.recordAdminAudit(adminId, "CANCEL_BILL #" + bill.billNumber, reason, before, "EXPIRED");
        w.parliaments.markChanged();
    }

    // =========================================================================
    // 8. SERVER TICK DEADLINE PROCESSOR (O(1) IDLE CHECK)
    // =========================================================================

    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 40 != 0) return;
        if (!PoliticsConfig.ENABLED.get() || !PoliticsConfig.PARLIAMENT_ENABLED.get()) return;
        WorldRegistry w = WorldRegistry.get(event.getServer());
        long now = System.currentTimeMillis();
        if (!w.parliaments.hasDueDeadlines(now)) return;

        for (Parliament parl : List.copyOf(w.parliaments.all())) {
            Nation nation = w.getNationById(parl.nationId).orElse(null);
            if (nation == null) continue;

            for (LegislativeBill bill : parl.bills) {
                if (bill.status == BillStatus.VOTING && bill.activeVote != null && !bill.activeVote.closed && now >= bill.activeVote.endsAt) {
                    resolveBillVote(w, nation, parl, bill, now);
                } else if (bill.status == BillStatus.PASSED && bill.vetoDeadline > 0L && now >= bill.vetoDeadline) {
                    VetoExpiryBehavior beh = parl.constitution != null ? parl.constitution.rules.vetoExpiryBehavior : VetoExpiryBehavior.AUTO_ENACT;
                    if (beh == VetoExpiryBehavior.AUTO_ENACT) {
                        LawEffectEngine.executeAndEnact(w, parl, bill, null, now);
                    } else {
                        bill.status = BillStatus.EXPIRED;
                        bill.resolvedAt = now;
                        parl.recordHistory("BILL_EXPIRED", "Bill #" + bill.billNumber + " expired at veto deadline", null);
                        w.parliaments.markChanged();
                    }
                } else if (bill.status == BillStatus.VETOED && bill.overrideVote != null && !bill.overrideVote.closed && now >= bill.overrideVote.endsAt) {
                    resolveOverrideVote(w, nation, parl, bill, now);
                }
            }

            if (parl.cabinet.confidenceVote != null && !parl.cabinet.confidenceVote.closed && now >= parl.cabinet.confidenceVote.endsAt) {
                resolveConfidenceVote(w, nation, parl, false, now);
            }
            if (parl.cabinet.noConfidenceVote != null && !parl.cabinet.noConfidenceVote.closed && now >= parl.cabinet.noConfidenceVote.endsAt) {
                resolveConfidenceVote(w, nation, parl, true, now);
            }
            for (CoalitionProposal cp : parl.coalitionProposals) {
                if (cp.active && cp.expiresAt > 0L && now >= cp.expiresAt) {
                    cp.active = false;
                    w.parliaments.markChanged();
                }
            }
            for (Referendum ref : parl.referendums) {
                if (!ref.closed && ref.endsAt > 0L && now >= ref.endsAt) {
                    closeReferendum(w, nation, parl, ref, now);
                }
            }
        }
        w.parliaments.recomputeNextDeadline();
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    public static Parliament requireParliament(WorldRegistry w, UUID nationId) {
        Parliament parl = w.parliaments.getByNation(nationId);
        check(parl != null, "This nation has not established a National Parliament yet.");
        return parl;
    }

    private static VoteSession createVoteSession(String kind, UUID subjectId, Parliament parl, boolean secret,
                                                 int majNum, int majDen, boolean constBase, long durationMs) {
        long now = System.currentTimeMillis();
        VoteSession vs = new VoteSession();
        vs.kind = kind;
        vs.subjectId = subjectId;
        vs.startedAt = now;
        vs.endsAt = now + Math.max(1000L, durationMs);
        vs.secret = secret;
        vs.totalSeatsSnapshot = parl.totalSeats;
        vs.filledSeatsSnapshot = parl.filledSeatCount();
        vs.quorumPercentSnapshot = parl.constitution != null ? parl.constitution.rules.quorumPercent : PoliticsConfig.DEFAULT_QUORUM_PERCENT.get();
        vs.majorityNumSnapshot = majNum;
        vs.majorityDenSnapshot = majDen;
        vs.requiresConstitutionalBase = constBase;
        return vs;
    }

    private static void recordSeatVote(Seat seat, VoteChoice choice) {
        seat.votesCast++;
        switch (choice) {
            case YES -> seat.votesYes++;
            case NO -> seat.votesNo++;
            case ABSTAIN -> seat.votesAbstain++;
        }
    }

    public static String resolvePlayerName(MinecraftServer server, UUID uuid) {
        if (uuid == null) return "—";
        if (server != null) {
            ServerPlayer online = server.getPlayerList().getPlayer(uuid);
            if (online != null) return online.getGameProfile().getName();
            var cached = server.getProfileCache() == null ? Optional.<com.mojang.authlib.GameProfile>empty() : server.getProfileCache().get(uuid);
            if (cached.isPresent() && cached.get().getName() != null) return cached.get().getName();
        }
        return uuid.toString().substring(0, 8);
    }
}
