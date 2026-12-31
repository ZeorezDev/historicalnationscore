package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dedicated Forge 1.20.1 network channel for the 8-tab NATIONAL PARLIAMENT GUI and Live Legislative Voting GUI.
 * Zero Dist.CLIENT imports; rate-limited; strictly server-validated.
 */
public final class ParliamentNetwork {
    public static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "parliament"),
            () -> PROTOCOL,
            NetworkRegistry.acceptMissingOr(PROTOCOL),
            NetworkRegistry.acceptMissingOr(PROTOCOL)
    );

    public interface ClientHandler {
        void onParliamentSnapshot(SnapshotPacket pkt);
    }

    private static volatile ClientHandler clientHandler;

    public static void setClientHandler(ClientHandler handler) {
        clientHandler = handler;
    }

    private static final Map<UUID, Long> LAST_PACKET_MS = new ConcurrentHashMap<>();

    private static boolean allowRate(ServerPlayer player) {
        long now = System.currentTimeMillis();
        Long prev = LAST_PACKET_MS.put(player.getUUID(), now);
        return prev == null || (now - prev) >= 120L;
    }

    public enum ActionKind {
        REFRESH,
        VOTE_BILL,
        OPEN_BILL_VOTE,
        SIGN_BILL,
        VETO_BILL,
        OPEN_VETO_OVERRIDE,
        OPEN_SESSION,
        CLOSE_SESSION,
        COALITION_RESPOND,
        CONFIDENCE_VOTE,
        NO_CONFIDENCE_SPONSOR,
        NO_CONFIDENCE_VOTE
    }

    public record RequestOpenPacket(UUID nationId, int initialTab, UUID focusBillId) {
        public void encode(FriendlyByteBuf b) {
            b.writeBoolean(nationId != null);
            if (nationId != null) b.writeUUID(nationId);
            b.writeVarInt(initialTab);
            b.writeBoolean(focusBillId != null);
            if (focusBillId != null) b.writeUUID(focusBillId);
        }
        public static RequestOpenPacket decode(FriendlyByteBuf b) {
            UUID nid = b.readBoolean() ? b.readUUID() : null;
            int tab = b.readVarInt();
            UUID bid = b.readBoolean() ? b.readUUID() : null;
            return new RequestOpenPacket(nid, tab, bid);
        }
    }

    public record ActionPacket(UUID nationId, ActionKind action, UUID targetId, String arg1, String arg2) {
        public void encode(FriendlyByteBuf b) {
            b.writeUUID(nationId);
            b.writeEnum(action);
            b.writeBoolean(targetId != null);
            if (targetId != null) b.writeUUID(targetId);
            b.writeUtf(arg1 == null ? "" : arg1, 160);
            b.writeUtf(arg2 == null ? "" : arg2, 160);
        }
        public static ActionPacket decode(FriendlyByteBuf b) {
            UUID nid = b.readUUID();
            ActionKind act = b.readEnum(ActionKind.class);
            UUID tid = b.readBoolean() ? b.readUUID() : null;
            String a1 = b.readUtf(160);
            String a2 = b.readUtf(160);
            return new ActionPacket(nid, act, tid, a1, a2);
        }
    }

    public record SnapshotPacket(CompoundTag data) {
        public void encode(FriendlyByteBuf b) { b.writeNbt(data); }
        public static SnapshotPacket decode(FriendlyByteBuf b) { return new SnapshotPacket(b.readNbt()); }
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(RequestOpenPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RequestOpenPacket::encode)
                .decoder(RequestOpenPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sp = ctx.get().getSender();
                    if (sp == null || !allowRate(sp)) return;
                    WorldRegistry w = WorldRegistry.get(sp.server);
                    UUID nid = pkt.nationId() != null ? pkt.nationId() : w.getPlayerNation(sp.getUUID()).map(Nation::id).orElse(null);
                    if (nid == null) {
                        sp.sendSystemMessage(Component.translatable("hn.parliament.no_nation"));
                        return;
                    }
                    sendSnapshot(sp, nid, pkt.initialTab(), pkt.focusBillId(), "");
                }).add();

        CHANNEL.messageBuilder(ActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ActionPacket::encode)
                .decoder(ActionPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ServerPlayer sp = ctx.get().getSender();
                    if (sp == null || !allowRate(sp) || dev.zeorez.historicalnations.property.Justice.refuse(sp)) return;
                    handleAction(sp, pkt);
                }).add();

        CHANNEL.messageBuilder(SnapshotPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SnapshotPacket::encode)
                .decoder(SnapshotPacket::decode)
                .consumerMainThread((pkt, ctx) -> {
                    ClientHandler h = clientHandler;
                    if (h != null) h.onParliamentSnapshot(pkt);
                }).add();
    }

    public static void sendToServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }

    public static boolean canSend(ServerPlayer player) {
        return player != null && !player.hasDisconnected()
                && player.connection != null && player.connection.connection != null
                && player.connection.connection.isConnected()
                && CHANNEL.isRemotePresent(player.connection.connection);
    }

    public static void sendSnapshot(ServerPlayer viewer, UUID nationId, int initialTab, UUID focusBillId, String statusFeedback) {
        sendSnapshot(viewer, nationId, initialTab, focusBillId, statusFeedback, true);
    }

    private static void sendSnapshot(ServerPlayer viewer, UUID nationId, int initialTab, UUID focusBillId,
                                     String statusFeedback, boolean openRequested) {
        if (!canSend(viewer)) return;
        CompoundTag payload = buildSnapshot(viewer.server, viewer.getUUID(), nationId, initialTab, focusBillId, statusFeedback);
        if (payload != null) {
            payload.putBoolean("OpenRequested", openRequested);
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new SnapshotPacket(payload));
        }
    }

    private static void handleAction(ServerPlayer sp, ActionPacket pkt) {
        WorldRegistry w = WorldRegistry.get(sp.server);
        Nation nation = w.getNationById(pkt.nationId()).orElse(null);
        if (nation == null) return;
        String feedback = "";
        int tab = 0;
        UUID focusBill = null;
        try {
            switch (pkt.action()) {
                case REFRESH -> {
                    try { tab = Integer.parseInt(pkt.arg1()); } catch (Exception ignored) {}
                    focusBill = pkt.targetId();
                }
                case VOTE_BILL -> {
                    VoteChoice ch = VoteChoice.valueOf(pkt.arg1().toUpperCase(Locale.ROOT));
                    ParliamentService.castBillVote(sp, pkt.targetId(), ch);
                    feedback = "Vote recorded: " + ch.name();
                    tab = 4;
                    focusBill = pkt.targetId();
                }
                case OPEN_BILL_VOTE -> {
                    ParliamentService.openBillVoting(w, nation, sp.getUUID(), pkt.targetId(), null);
                    feedback = "Parliamentary voting opened.";
                    tab = 4;
                    focusBill = pkt.targetId();
                }
                case SIGN_BILL -> {
                    ParliamentService.signBill(w, nation, sp.getUUID(), pkt.targetId());
                    feedback = "Bill signed into law.";
                    tab = 4;
                }
                case VETO_BILL -> {
                    ParliamentService.vetoBill(w, nation, sp.getUUID(), pkt.targetId(), pkt.arg1());
                    feedback = "Bill vetoed.";
                    tab = 4;
                }
                case OPEN_VETO_OVERRIDE -> {
                    ParliamentService.openVetoOverride(w, nation, sp.getUUID(), pkt.targetId());
                    feedback = "Veto override vote opened.";
                    tab = 4;
                    focusBill = pkt.targetId();
                }
                case OPEN_SESSION -> {
                    ParliamentService.openSession(w, nation, sp.getUUID(), pkt.arg1());
                    feedback = "Parliamentary session opened.";
                }
                case CLOSE_SESSION -> {
                    ParliamentService.closeSession(w, nation, sp.getUUID());
                    feedback = "Parliamentary session adjourned.";
                }
                case COALITION_RESPOND -> {
                    boolean acc = "accept".equalsIgnoreCase(pkt.arg1());
                    ParliamentService.respondCoalition(w, nation, sp.getUUID(), pkt.targetId(), acc);
                    feedback = acc ? "Coalition approved." : "Coalition declined.";
                    tab = 3;
                }
                case CONFIDENCE_VOTE -> {
                    VoteChoice ch = VoteChoice.valueOf(pkt.arg1().toUpperCase(Locale.ROOT));
                    ParliamentService.castConfidenceBallot(w, nation, sp.getUUID(), false, ch);
                    feedback = "Confidence vote recorded: " + ch.name();
                    tab = 3;
                }
                case NO_CONFIDENCE_SPONSOR -> {
                    boolean trig = ParliamentService.sponsorNoConfidence(w, nation, sp.getUUID());
                    feedback = trig ? "Motion of No Confidence opened!" : "No-confidence sponsorship recorded.";
                    tab = 3;
                }
                case NO_CONFIDENCE_VOTE -> {
                    VoteChoice ch = VoteChoice.valueOf(pkt.arg1().toUpperCase(Locale.ROOT));
                    ParliamentService.castConfidenceBallot(w, nation, sp.getUUID(), true, ch);
                    feedback = "No-confidence vote recorded: " + ch.name();
                    tab = 3;
                }
            }
        } catch (Exception ex) {
            feedback = "ERR:" + (ex.getMessage() == null ? "Action failed." : ex.getMessage());
        }
        sendSnapshot(sp, nation.id(), tab, focusBill, feedback, false);
    }

    /** Builds a bounded, server-authoritative NBT snapshot of the Nation's Parliament (respecting secret votes!). */
    public static CompoundTag buildSnapshot(MinecraftServer server, UUID viewerId, UUID nationId,
                                            int initialTab, UUID focusBillId, String feedback) {
        WorldRegistry w = WorldRegistry.get(server);
        Nation nation = w.getNationById(nationId).orElse(null);
        if (nation == null) return null;

        Parliament parl = w.parliaments.getByNation(nationId);
        CompoundTag out = new CompoundTag();
        out.putUUID("NationId", nationId);
        out.putString("NationName", nation.name());
        out.putInt("InitialTab", initialTab);
        if (focusBillId != null) out.putUUID("FocusBillId", focusBillId);
        out.putString("Feedback", feedback == null ? "" : feedback);
        out.putBoolean("HasParliament", parl != null);
        out.putBoolean("IsCitizen", w.isPlayerCitizenOfNation(viewerId, nationId));
        out.putBoolean("IsLeader", GovernmentAuthority.isExecutiveLeader(w, nation, viewerId));

        Politics.Government gov = w.politics.government(nationId);
        out.putString("GovType", gov == null ? "UNCONFIGURED" : gov.name());
        out.putString("Ideology", w.politics.stateIdeology(nationId));
        out.putString("HeadOfState", ParliamentService.resolvePlayerName(server,
                w.politics.monarch(nationId) != null ? w.politics.monarch(nationId) : w.leader(nation)));

        if (parl == null) return out;

        out.putUUID("ParliamentId", parl.parliamentId);
        out.putString("ParliamentName", parl.name);
        out.putInt("TermId", parl.termId);
        out.putLong("TermStart", parl.termStart);
        out.putLong("TermEnd", parl.termEnd);
        out.putInt("TotalSeats", parl.totalSeats);
        out.putInt("FilledSeats", parl.filledSeatCount());
        out.putInt("GovSeats", parl.governmentSeats());
        out.putString("SpeakerName", parl.speakerId == null ? "—" : ParliamentService.resolvePlayerName(server, parl.speakerId));
        out.putBoolean("IsMember", parl.isMember(viewerId));
        out.putBoolean("CanPreside", GovernmentAuthority.canPresideParliament(w, nation, viewerId));
        out.putBoolean("CanVeto", GovernmentAuthority.canVetoBill(w, nation, viewerId));
        out.putString("CitizenshipPolicy", parl.citizenshipPolicy.name());
        out.putBoolean("SessionActive", parl.activeSession() != null);
        if (parl.activeSession() != null) out.putString("SessionAgenda", parl.activeSession().agenda);
        if (parl.location != null) {
            out.putString("Location", parl.location.label + " (" + parl.location.x + ", " + parl.location.y + ", " + parl.location.z + ")");
        }
        out.putBoolean("ParlElectionActive", w.politics.parliamentElectionActive(nationId));
        out.putBoolean("ShowLogos", dev.zeorez.historicalnations.core.PoliticsConfig.showLogosInParliament()
                && dev.zeorez.historicalnations.core.PoliticsConfig.customLogosEnabled());

        // Seats (for Semicircular Seat Chart & Members Tab)
        ListTag seatsTag = new ListTag();
        for (Seat s : parl.seats) {
            CompoundTag st = new CompoundTag();
            st.putInt("Idx", s.seatIndex);
            st.putBoolean("Vacant", s.isVacant());
            if (s.holderId != null) {
                st.putUUID("Holder", s.holderId);
                st.putString("Name", ParliamentService.resolvePlayerName(server, s.holderId));
            }
            String pid = s.partyId == null ? "" : s.partyId;
            CompoundTag pTag = s.isVacant() ? new CompoundTag() : w.politics.partyTag(nationId, pid);
            st.putString("PartyId", pid);
            st.putString("PartyName", s.isVacant() ? "Vacant" : w.politics.partyName(nationId, pid));
            st.putString("PartyAbbr", pTag.isEmpty() ? (s.isVacant() ? "" : "IND") : pTag.getString("abbreviation"));
            st.putString("Ideology", pTag.isEmpty() ? "" : pTag.getString("ideology"));
            st.putString("LogoHash", pTag.isEmpty() ? "" : pTag.getString("logoHash"));
            st.putString("Color", s.isVacant() ? "#4A4F55" : w.politics.partyColor(nationId, pid));
            st.putString("Role", s.role.name());
            st.putString("PartyStatus", s.isVacant() ? "VACANT" : parl.partyStatus(s.partyId).name());
            st.putInt("Term", s.termId);
            st.putInt("VCast", s.votesCast);
            st.putInt("VYes", s.votesYes);
            st.putInt("VNo", s.votesNo);
            st.putInt("VAbs", s.votesAbstain);
            seatsTag.add(st);
        }
        out.put("Seats", seatsTag);

        // Political Parties
        ListTag partiesTag = new ListTag();
        var partiesNbt = w.politics.officeTag(nationId).getCompound("parties");
        for (String pid : partiesNbt.getAllKeys().stream().sorted().toList()) {
            var p = partiesNbt.getCompound(pid);
            CompoundTag pt = new CompoundTag();
            pt.putString("Id", pid);
            pt.putString("Name", p.getString("name"));
            pt.putString("Abbr", p.getString("abbreviation"));
            pt.putString("Ideology", p.getString("ideology"));
            pt.putString("Color", dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(p.getString("color"), "#D6B870"));
            pt.putString("LogoHash", p.getString("logoHash"));
            pt.putString("Leader", p.hasUUID("leader") ? ParliamentService.resolvePlayerName(server, p.getUUID("leader")) : "—");
            pt.putInt("Members", p.getCompound("members").size());
            pt.putInt("Seats", parl.partySeats(pid));
            pt.putString("Status", parl.partyStatus(pid).name());
            partiesTag.add(pt);
        }
        out.put("Parties", partiesTag);

        // Cabinet & Coalitions
        CompoundTag cabTag = new CompoundTag();
        cabTag.putString("Status", parl.cabinet.status.name());
        cabTag.putString("PM", parl.cabinet.primeMinisterId == null ? "—" : ParliamentService.resolvePlayerName(server, parl.cabinet.primeMinisterId));
        String rPid = parl.cabinet.rulingPartyId == null ? "" : parl.cabinet.rulingPartyId;
        CompoundTag rPartyTag = w.politics.partyTag(nationId, rPid);
        cabTag.putString("RulingPartyId", rPid);
        cabTag.putString("RulingParty", rPid.isBlank() ? "—" : w.politics.partyName(nationId, rPid));
        cabTag.putString("RulingPartyAbbr", rPartyTag.isEmpty() ? "" : rPartyTag.getString("abbreviation"));
        cabTag.putString("RulingPartyColor", rPartyTag.isEmpty() ? "#9AA0A6" : w.politics.partyColor(nationId, rPid));
        cabTag.putString("RulingPartyLogoHash", rPartyTag.isEmpty() ? "" : rPartyTag.getString("logoHash"));
        cabTag.putString("RulingPartyIdeology", rPartyTag.isEmpty() ? "" : rPartyTag.getString("ideology"));
        cabTag.putString("Program", parl.cabinet.program);
        ListTag coalNames = new ListTag();
        ListTag coalDetails = new ListTag();
        for (String cid : parl.cabinet.coalitionPartyIds) {
            coalNames.add(StringTag.valueOf(w.politics.partyName(nationId, cid)));
            CompoundTag cpTag = w.politics.partyTag(nationId, cid);
            if (!cpTag.isEmpty()) {
                CompoundTag cd = new CompoundTag();
                cd.putString("Id", cid);
                cd.putString("Name", cpTag.getString("name"));
                cd.putString("Abbr", cpTag.getString("abbreviation"));
                cd.putString("Color", w.politics.partyColor(nationId, cid));
                cd.putString("LogoHash", cpTag.getString("logoHash"));
                cd.putString("Ideology", cpTag.getString("ideology"));
                cd.putInt("Seats", parl.partySeats(cid));
                coalDetails.add(cd);
            }
        }
        cabTag.put("CoalitionParties", coalNames);
        cabTag.put("CoalitionPartyDetails", coalDetails);
        ListTag minsTag = new ListTag();
        for (Ministry m : Ministry.values()) {
            UUID holder = parl.cabinet.ministers.get(m);
            CompoundTag mt = new CompoundTag();
            mt.putString("Ministry", m.name());
            mt.putString("Holder", holder == null ? "Vacant" : ParliamentService.resolvePlayerName(server, holder));
            minsTag.add(mt);
        }
        cabTag.put("Ministers", minsTag);
        if (parl.cabinet.confidenceVote != null && !parl.cabinet.confidenceVote.closed) {
            cabTag.put("ConfVote", encodeVoteSummary(parl.cabinet.confidenceVote, viewerId));
        }
        if (parl.cabinet.noConfidenceVote != null && !parl.cabinet.noConfidenceVote.closed) {
            cabTag.put("NoConfVote", encodeVoteSummary(parl.cabinet.noConfidenceVote, viewerId));
        }
        cabTag.putInt("NoConfSponsors", parl.cabinet.noConfidenceSponsors.size());
        out.put("Cabinet", cabTag);

        ListTag propTag = new ListTag();
        for (CoalitionProposal cp : parl.coalitionProposals) {
            if (!cp.active) continue;
            CompoundTag pt = new CompoundTag();
            pt.putUUID("Id", cp.id);
            pt.putString("ProposerPartyId", cp.proposerPartyId);
            pt.putString("ProposerParty", w.politics.partyName(nationId, cp.proposerPartyId));
            CompoundTag propPartyTag = w.politics.partyTag(nationId, cp.proposerPartyId);
            pt.putString("ProposerPartyAbbr", propPartyTag.isEmpty() ? "" : propPartyTag.getString("abbreviation"));
            pt.putString("ProposerPartyColor", w.politics.partyColor(nationId, cp.proposerPartyId));
            pt.putString("ProposerPartyLogoHash", propPartyTag.isEmpty() ? "" : propPartyTag.getString("logoHash"));
            pt.putString("ProposerPartyIdeology", propPartyTag.isEmpty() ? "" : propPartyTag.getString("ideology"));
            pt.putString("PM", ParliamentService.resolvePlayerName(server, cp.primeMinisterId));
            pt.putString("Program", cp.program);
            var myParty = w.politics.partyOf(nationId, viewerId);
            boolean canApprove = myParty != null && viewerId.equals(myParty.getUUID("leader"))
                    && cp.partnerPartyIds.contains(myParty.getString("id"))
                    && !Boolean.TRUE.equals(cp.partnerApprovals.get(myParty.getString("id")));
            pt.putBoolean("CanRespond", canApprove);
            propTag.add(pt);
        }
        out.put("CoalitionProposals", propTag);

        // Bills (bounded to latest 40)
        ListTag billsTag = new ListTag();
        int bStart = Math.max(0, parl.bills.size() - 40);
        for (int i = parl.bills.size() - 1; i >= bStart; i--) {
            LegislativeBill b = parl.bills.get(i);
            CompoundTag bt = new CompoundTag();
            bt.putUUID("Id", b.id);
            bt.putInt("Num", b.billNumber);
            bt.putString("Title", b.title);
            bt.putString("Summary", b.summary);
            bt.putString("Body", b.body);
            bt.putString("Type", b.type.name());
            bt.putString("Status", b.status.name());
            bt.putString("Sponsor", ParliamentService.resolvePlayerName(server, b.sponsorId));
            CompoundTag sponsorParty = w.politics.partyOf(nationId, b.sponsorId);
            if (sponsorParty != null && !sponsorParty.isEmpty()) {
                String spId = sponsorParty.getString("id");
                bt.putString("SponsorPartyId", spId);
                bt.putString("SponsorPartyName", sponsorParty.getString("name"));
                bt.putString("SponsorPartyAbbr", sponsorParty.getString("abbreviation"));
                bt.putString("SponsorPartyColor", w.politics.partyColor(nationId, spId));
                bt.putString("SponsorPartyLogoHash", sponsorParty.getString("logoHash"));
                bt.putString("SponsorPartyIdeology", sponsorParty.getString("ideology"));
            }
            bt.putString("Effect", b.effect.describe());
            bt.putBoolean("Secret", b.secretVote);
            bt.putLong("VetoDeadline", b.vetoDeadline);
            bt.putString("VetoReason", b.vetoReason);
            bt.putString("ImplErr", b.implementationError);
            VoteSession vs = (b.status == BillStatus.VETOED && b.overrideVote != null) ? b.overrideVote : b.activeVote;
            if (vs != null) bt.put("Vote", encodeVoteSummary(vs, viewerId));
            billsTag.add(bt);
        }
        out.put("Bills", billsTag);

        // Enacted Laws (latest 40)
        ListTag lawsTag = new ListTag();
        int lStart = Math.max(0, parl.laws.size() - 40);
        for (int i = parl.laws.size() - 1; i >= lStart; i--) {
            EnactedLaw l = parl.laws.get(i);
            CompoundTag lt = new CompoundTag();
            lt.putUUID("Id", l.id);
            lt.putInt("Num", l.lawNumber);
            lt.putString("Title", l.title);
            lt.putString("Type", l.type.name());
            lt.putString("Effect", l.effect.describe());
            lt.putBoolean("Repealed", l.repealed);
            lt.putLong("EnactedAt", l.enactedAt);
            lawsTag.add(lt);
        }
        out.put("Laws", lawsTag);

        // Budgets
        ListTag budTag = new ListTag();
        for (BudgetAuthorization bg : parl.budgets) {
            CompoundTag bt = new CompoundTag();
            bt.putUUID("Id", bg.id);
            bt.putString("Category", bg.category);
            bt.putString("Currency", bg.currency);
            bt.putLong("Auth", bg.authorizedAmount);
            bt.putLong("Spent", bg.spentAmount);
            bt.putString("Ministry", bg.authorizedMinistry.name());
            bt.putBoolean("Active", bg.active);
            budTag.add(bt);
        }
        out.put("Budgets", budTag);

        // Constitution
        if (parl.constitution != null) {
            CompoundTag ct = new CompoundTag();
            ct.putInt("Ver", parl.constitution.version);
            ct.putString("Title", parl.constitution.title);
            ct.put("Rules", parl.constitution.rules.save());
            ListTag arts = new ListTag();
            for (ConstitutionArticle a : parl.constitution.articles) arts.add(a.save());
            ct.put("Articles", arts);
            ct.putInt("Revisions", parl.constitution.revisions.size());
            out.put("Constitution", ct);
        }

        // Referendums
        ListTag refTag = new ListTag();
        for (int i = parl.referendums.size() - 1; i >= Math.max(0, parl.referendums.size() - 20); i--) {
            Referendum r = parl.referendums.get(i);
            CompoundTag rt = new CompoundTag();
            rt.putUUID("Id", r.id);
            rt.putString("Title", r.title);
            rt.putString("Question", r.question);
            rt.putBoolean("Binding", r.binding);
            rt.putString("Status", r.status);
            rt.putBoolean("Closed", r.closed);
            rt.putBoolean("Passed", r.passed);
            rt.putInt("Yes", r.yesVotes);
            rt.putInt("No", r.noVotes);
            rt.putInt("Eligible", r.eligibleVoters);
            rt.putLong("EndsAt", r.endsAt);
            rt.putBoolean("ViewerVoted", r.voters.contains(viewerId));
            refTag.add(rt);
        }
        out.put("Referendums", refTag);

        // History (latest 50)
        ListTag histTag = new ListTag();
        for (int i = parl.history.size() - 1; i >= Math.max(0, parl.history.size() - 50); i--) {
            HistoryEntry h = parl.history.get(i);
            CompoundTag ht = new CompoundTag();
            ht.putLong("At", h.timestamp);
            ht.putString("Cat", h.category);
            ht.putString("Sum", h.summary);
            histTag.add(ht);
        }
        out.put("History", histTag);

        // Latest Parliamentary Election Result Breakdown (with party logos & HEX colors)
        if (!parl.electionBreakdowns.isEmpty()) {
            var latestBr = parl.electionBreakdowns.get(parl.electionBreakdowns.size() - 1);
            ListTag brList = new ListTag();
            for (var r : latestBr.rows) {
                CompoundTag brt = new CompoundTag();
                brt.putString("PartyId", r.independent() ? "" : r.entryId());
                brt.putString("Label", r.label());
                brt.putBoolean("Independent", r.independent());
                brt.putInt("Votes", r.votes());
                brt.putInt("Seats", r.seatsWon());
                if (!r.independent()) {
                    CompoundTag pTag = w.politics.partyTag(nationId, r.entryId());
                    brt.putString("Abbr", pTag.isEmpty() ? "" : pTag.getString("abbreviation"));
                    brt.putString("Color", w.politics.partyColor(nationId, r.entryId()));
                    brt.putString("LogoHash", pTag.isEmpty() ? "" : pTag.getString("logoHash"));
                    brt.putString("Ideology", pTag.isEmpty() ? "" : pTag.getString("ideology"));
                } else {
                    brt.putString("Color", "#8D887B");
                }
                brList.add(brt);
            }
            out.put("LatestElectionRows", brList);
            out.putInt("LatestElectionTotalVotes", latestBr.totalVotes);
        }
        return out;
    }

    private static CompoundTag encodeVoteSummary(VoteSession vs, UUID viewerId) {
        CompoundTag vt = new CompoundTag();
        vt.putUUID("Id", vs.id);
        vt.putString("Kind", vs.kind);
        vt.putLong("EndsAt", vs.endsAt);
        vt.putBoolean("Secret", vs.secret);
        vt.putBoolean("Closed", vs.closed);
        vt.putBoolean("Passed", vs.passed);
        vt.putInt("Yes", vs.yesCount());
        vt.putInt("No", vs.noCount());
        vt.putInt("Abstain", vs.abstainCount());
        vt.putInt("Filled", vs.filledSeatsSnapshot);
        vt.putInt("Quorum", vs.quorumPercentSnapshot);
        vt.putString("Summary", vs.summary);
        vt.putBoolean("ViewerVoted", vs.ballots.containsKey(viewerId));
        if (vs.ballots.containsKey(viewerId)) {
            vt.putString("ViewerChoice", vs.ballots.get(viewerId).name());
        }
        // Only reveal individual seat votes when NOT a secret vote!
        if (!vs.secret) {
            CompoundTag map = new CompoundTag();
            vs.ballots.forEach((uid, ch) -> map.putString(uid.toString(), ch.name()));
            vt.put("SeatBallots", map);
        }
        return vt;
    }
}
