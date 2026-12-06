package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.parliament.*;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;
import dev.zeorez.historicalnations.war.WarService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Exhaustive dedicated-server integration suite for Historical Nations Core v13.0.0
 * covering all Phase 37 scenarios: D'Hondt, physical elections, government types, coalitions,
 * confidence/no-confidence, ministries, bills, safe LawEffectEngine, veto/override, repeal precedence,
 * physical referendums, admin audit, nation rename stability, and full restart persistence.
 */
final class ParliamentTest {
    private ParliamentTest() {}

    static void run(PrototypeServerTest.Suite s, String phase) throws Exception {
        WorldRegistry w = WorldRegistry.get(s.server);
        if ("parliamentRestart".equals(phase)) {
            verifyRestart(s, w);
            return;
        }
        setupAndVerifyAll(s, w);
    }

    private static void setupAndVerifyAll(PrototypeServerTest.Suite s, WorldRegistry w) throws Exception {
        // 0. Pure D'Hondt allocator & edge-case tests (threshold, independent cap, tie-break, candidate shortage, no multi-seat)
        verifyDHondtMath();

        // Prepare config for fast tests (0h residence)
        PoliticsConfig.RESIDENCE.set(0);
        PoliticsConfig.NO_CONFIDENCE_COOLDOWN_HOURS.set(0);
        PoliticsConfig.SPEC.save();

        ServerLevel level = s.server.overworld();
        var disp = s.server.getCommands().getDispatcher();

        // Extra FakePlayers for realistic multi-party parliament
        var e = s.player("HnEce");
        var f = s.player("HnFuat");
        var g = s.player("HnGokhan");

        // Setup 2 nations using real GeoNames cities
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();
        var cityA = atlas.byId(788886); // Kumanovo
        var cityB = atlas.byId(785842); // Skopje or nearby; fallback to another verified city
        if (cityB == null) cityB = atlas.byId(787657);
        check(cityA != null && cityB != null, "GeoNames test cities available");

        GoldCosts.giveGold(s.a, 400);
        s.a.setPos(cityA.x(), 80, cityA.z());
        s.found(s.a, cityA.name());
        var townA = s.api.getPlayerTown(s.a.getUUID()).orElseThrow();
        s.command(s.a, "nation create Republika", "nation_created");
        Nation natA = s.api.getPlayerNation(s.a.getUUID()).orElseThrow();

        // Add citizens b, c, d, e, f to townA
        for (var p : List.of(s.b, s.c, s.d, e, f)) {
            s.command(s.a, "town invite " + p.getGameProfile().getName(), "invited");
            s.command(p, "town accept " + cityA.name(), "town_joined");
        }

        // Setup second nation (Presidential Republic) with g
        GoldCosts.giveGold(g, 400);
        g.setPos(cityB.x(), 80, cityB.z());
        s.found(g, cityB.name());
        s.command(g, "nation create Presidium", "nation_created");
        Nation natB = s.api.getPlayerNation(g.getUUID()).orElseThrow();

        // Deposit real funds into natA treasury (for legitimate budget disbursement tests; never minted!)
        var srcAdmin = s.a.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        check(disp.execute("economy give nation Republika 100 Initial treasury reserve", srcAdmin) == 1, "Funded Republika treasury with 100");

        // 1. Establish Parliamentary Republic in natA with 7 seats
        var srcA = s.a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcB = s.b.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcC = s.c.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcD = s.d.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcE = e.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcF = f.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcG = g.createCommandSourceStack().withPermission(0).withSuppressedOutput();

        check(disp.execute("parliament establish PARLIAMENTARY_REPUBLIC 7 Grand Assembly", srcA) == 1, "Establish Parliamentary Republic");
        Parliament parlA = w.parliaments.getByNation(natA.id());
        check(parlA != null && parlA.totalSeats == 7 && parlA.constitution != null, "Parliament & Constitution created");
        UUID origParlUuid = parlA.parliamentId;

        // Place Parliament location inside claimed national territory
        s.a.setPos(cityA.x(), 80, cityA.z());
        check(disp.execute("parliament setlocation Assembly Hall", srcA) == 1, "Set parliament location inside claimed territory");
        check(parlA.location != null, "Parliament location stored");

        // 2. Register 2 political parties + 1 independent candidate and run FULL PHYSICAL Voting Booth + Ballot Box parliamentary election!
        check(disp.execute("politics party create Reformists", srcA) == 1, "Party 1 created");
        check(disp.execute("politics party create Labor", srcC) == 1, "Party 2 created");
        String party1Id = w.politics.partyOf(natA.id(), s.a.getUUID()).getString("id");
        String party2Id = w.politics.partyOf(natA.id(), s.c.getUUID()).getString("id");
        check(disp.execute("politics party join " + party1Id, srcB) == 1, "B joined Reformists");
        check(disp.execute("politics party join " + party2Id, srcD) == 1, "D joined Labor");

        check(disp.execute("parliament election start", srcA) == 1, "Parliamentary seat election started");
        check(disp.execute("parliament election nominate HnAlice HnBora", srcA) == 1, "Party 1 submitted candidate list (2 candidates)");
        check(disp.execute("parliament election nominate HnCem HnDeniz", srcC) == 1, "Party 2 submitted candidate list (2 candidates)");
        check(disp.execute("parliament election independent", srcE) == 1, "Independent candidate E registered");

        // Mid-election constitutional amendment MUST BE BLOCKED!
        boolean blockedMidElection = disp.execute("constitution amend electoralThresholdPercent 5 BadTiming", srcA) == 0;
        check(blockedMidElection, "Constitutional amendment blocked during active election");

        check(disp.execute("parliament election open", srcA) == 1, "Parliamentary voting opened");

        // Place real Voting Booth & Ballot Box in townA
        int bx = (cityA.x() >> 4) * 16 + 4;
        int bz = (cityA.z() >> 4) * 16 + 4;
        BlockPos boothPos = new BlockPos(bx, 80, bz);
        BlockPos boxPos = new BlockPos(bx + 2, 80, bz);
        level.setBlock(boothPos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(boxPos.below(), Blocks.STONE.defaultBlockState(), 3);
        net.minecraft.world.level.block.Block boothBlock = PollingBlocks.BOOTH.get();
        net.minecraft.world.level.block.Block boxBlock = PollingBlocks.BOX.get();
        level.setBlockAndUpdate(boothPos, boothBlock.defaultBlockState());
        boothBlock.setPlacedBy(level, boothPos, level.getBlockState(boothPos), s.a, ItemStack.EMPTY);
        level.setBlockAndUpdate(boxPos, boxBlock.defaultBlockState());
        boxBlock.setPlacedBy(level, boxPos, level.getBlockState(boxPos), s.a, ItemStack.EMPTY);
        PollingBlocks.Record boothBe = (PollingBlocks.Record) level.getBlockEntity(boothPos);
        PollingBlocks.Record boxBe = (PollingBlocks.Record) level.getBlockEntity(boxPos);

        UUID parlElectionId = w.politics.officeTag(natA.id()).getCompound("parliamentElection").getUUID("id");

        // Cast physical parliamentary votes via Voting Booth -> Sealed Ballot Paper -> Ballot Box!
        castPhysicalVote(s.a, boothBe, boxBe, parlElectionId, UUID.fromString(party1Id));
        castPhysicalVote(s.b, boothBe, boxBe, parlElectionId, UUID.fromString(party1Id));
        castPhysicalVote(s.c, boothBe, boxBe, parlElectionId, UUID.fromString(party2Id));
        castPhysicalVote(s.d, boothBe, boxBe, parlElectionId, UUID.fromString(party2Id));
        castPhysicalVote(e, boothBe, boxBe, parlElectionId, e.getUUID());

        // Duplicate vote MUST fail!
        boolean dupFailed = false;
        try {
            castPhysicalVote(s.a, boothBe, boxBe, parlElectionId, UUID.fromString(party1Id));
        } catch (Exception expected) {
            dupFailed = true;
        }
        check(dupFailed, "Duplicate parliamentary ballot rejected");

        // Close election -> D'Hondt allocates 7 seats: Reformists (2 votes -> 3 seats, 2 candidates -> 2 filled + 1 vacant),
        // Labor (2 votes -> 3 seats, 2 candidates -> 2 filled + 1 vacant), Independent E (1 vote -> 1 seat filled) = 5 filled, 2 vacant!
        check(disp.execute("parliament election close", srcA) == 1, "Parliamentary election closed");
        check(parlA.filledSeatCount() == 5, "Real-player-only seats filled (5 filled, 2 vacant due to candidate shortage): got " + parlA.filledSeatCount());
        check(parlA.isMember(s.a.getUUID()) && parlA.isMember(s.b.getUUID())
                && parlA.isMember(s.c.getUUID()) && parlA.isMember(s.d.getUUID())
                && parlA.isMember(e.getUUID()), "All 5 real winners seated");
        check(!parlA.isMember(f.getUUID()), "Non-candidate F not seated");
        check(parlA.electionBreakdowns.size() == 1, "Election D'Hondt breakdown archived");

        // 3. Speaker & Session Management
        check(disp.execute("parliament speaker HnAlice", srcA) == 1, "Speaker designated");
        check(disp.execute("parliament session open Budget & Trade Session", srcA) == 1, "Session opened");
        check(parlA.activeSession() != null, "Active session tracked");

        // 4. Multi-party Coalition Proposal, Independent Partner Approval & Confidence Vote
        check(disp.execute("government coalition propose HnAlice Labor Industrial Recovery Pact", srcA) == 1, "Coalition proposed");
        UUID propId = parlA.coalitionProposals.get(0).id;
        // Partner leader C independently accepts
        check(disp.execute("government coalition accept " + propId, srcC) == 1, "Coalition partner leader accepted");
        check(parlA.cabinet.status == CabinetStatus.FORMING && parlA.cabinet.confidenceVote != null, "Confidence vote opened");

        // Individual MP votes (party leader CANNOT vote for other MPs!)
        check(disp.execute("government confidence yes", srcA) == 1, "MP A confidence YES");
        check(disp.execute("government confidence yes", srcB) == 1, "MP B confidence YES");
        check(disp.execute("government confidence yes", srcC) == 1, "MP C confidence YES");
        check(disp.execute("government confidence no", srcD) == 1, "MP D confidence NO");
        check(disp.execute("government confidence abstain", srcE) == 1, "MP E confidence ABSTAIN");
        check(parlA.cabinet.status == CabinetStatus.ACTIVE && parlA.cabinet.confidenceGranted, "Coalition government won confidence!");
        check(parlA.partyStatus(party1Id) == PartyStatus.GOVERNMENT, "Party 1 marked GOVERNMENT");
        check(parlA.partyStatus(party2Id) == PartyStatus.COALITION_PARTNER, "Party 2 marked COALITION_PARTNER");

        // 5. Ministries & Real Permission Enforcement + Instant Revocation + Guardrails
        check(disp.execute("government appoint TRADE HnBora", srcA) == 1, "Appointed Minister of Trade");
        check(disp.execute("government appoint DEFENCE HnCem", srcA) == 1, "Appointed Minister of Defence");
        check(disp.execute("government appoint INDUSTRY HnDeniz", srcA) == 1, "Appointed Minister of Industry");
        check(disp.execute("government appoint FINANCE HnEce", srcA) == 1, "Appointed Minister of Finance");

        // Trade Minister B can adjust tariffs
        check(GovernmentAuthority.canManageTrade(w, natA, s.b.getUUID()), "Minister of Trade has trade authority");
        check(disp.execute("government dismiss TRADE", srcA) == 1, "Dismissed Minister of Trade");
        check(!GovernmentAuthority.canManageTrade(w, natA, s.b.getUUID()), "Dismissed Minister of Trade loses authority IMMEDIATELY");

        // Constitutional War Authority check (PARLIAMENT_REQUIRED in Parliamentary Republic!)
        check(GovernmentAuthority.canInitiateWar(w, natA, s.c.getUUID()), "Minister of Defence has war initiation role");
        boolean warBlockedBeforeParl = false;
        try {
            WarService.declareWar(s.c, natB.name());
        } catch (RuleViolation rv) {
            warBlockedBeforeParl = "war_parliament_required".equals(rv.getMessage());
        }
        check(warBlockedBeforeParl, "Constitution blocks war declaration without Parliamentary War Authorization");

        // Minister of Industry can manage STATE factory, NEVER PRIVATE factory!
        var privateFac = new FactoryRegistry.Factory(UUID.randomUUID(), townA.id(), s.a.getUUID(), FactoryRegistry.Ownership.PRIVATE, "Alice Private Mill", System.currentTimeMillis(), new CompoundTag());
        var stateFac = new FactoryRegistry.Factory(UUID.randomUUID(), townA.id(), natA.id(), FactoryRegistry.Ownership.STATE, "National Foundry", System.currentTimeMillis(), new CompoundTag());
        check(stateFac.controls(w, s.d.getUUID()), "Minister of Industry controls STATE factory");
        check(!privateFac.controls(w, s.d.getUUID()), "Minister of Industry CANNOT seize or control PRIVATE factory");

        // 6. Legislation, Quorum/Tie/Secret-Vote, Enacted Taxation Law, Repeal Precedence, Failed Budget & Disbursement
        // 6a. Taxation Law A = 1000 bps (10.00%)
        check(disp.execute("bill submit tax 1000 Initial Steel Tariff", srcA) == 1, "Submitted Tax Bill #1");
        check(disp.execute("bill open 1", srcA) == 1, "Opened vote on Bill #1");
        // Non-MP F MUST be rejected from voting!
        check(disp.execute("bill vote 1 yes", srcF) == 0, "Non-MP cannot vote on bills");
        check(disp.execute("bill vote 1 yes", srcA) == 1, "MP A YES");
        check(disp.execute("bill vote 1 yes", srcB) == 1, "MP B YES");
        check(disp.execute("bill vote 1 yes", srcC) == 1, "MP C YES");
        check(disp.execute("bill vote 1 no", srcD) == 1, "MP D NO");
        check(disp.execute("bill vote 1 abstain", srcE) == 1, "MP E ABSTAIN");
        check(parlA.findBillByNumber(1).status == BillStatus.ENACTED, "Tax Bill #1 ENACTED");
        check(w.getNationTariffBps(natA.id()) == 1000, "Enacted Taxation Law #1 ACTUALLY set TradeBook tariff to 1000 bps!");

        // Idempotency check: re-running executeAndEnact does NOT double-enact
        int lawsBefore = parlA.laws.size();
        LawEffectEngine.executeAndEnact(w, parlA, parlA.findBillByNumber(1), null, System.currentTimeMillis());
        check(parlA.laws.size() == lawsBefore, "Law execution is strictly idempotent");

        // 6b. Taxation Law B = 1800 bps (18.00%) with SECRET BALLOT!
        check(disp.execute("bill submit secret_tax 1800 Wartime Customs Act", srcA) == 1, "Submitted Secret Tax Bill #2");
        check(disp.execute("bill open 2", srcA) == 1, "Opened vote on Secret Bill #2");
        check(disp.execute("bill vote 2 yes", srcA) == 1, "MP A YES on secret bill");
        // Verify secret vote masks individual SeatBallots in network snapshot!
        CompoundTag snap = ParliamentNetwork.buildSnapshot(s.server, f.getUUID(), natA.id(), 4, parlA.findBillByNumber(2).id, "");
        CompoundTag bill2Tag = snap.getList("Bills", 10).getCompound(0);
        check(bill2Tag.getCompound("Vote").getBoolean("Secret")
                && !bill2Tag.getCompound("Vote").contains("SeatBallots"), "Secret legislative vote hides individual MP ballots in network snapshot!");
        check(disp.execute("bill vote 2 yes", srcB) == 1, "MP B YES");
        check(disp.execute("bill vote 2 yes", srcC) == 1, "MP C YES");
        check(disp.execute("bill vote 2 no", srcD) == 1, "MP D NO");
        check(disp.execute("bill vote 2 yes", srcE) == 1, "MP E YES");
        check(w.getNationTariffBps(natA.id()) == 1800, "Enacted Taxation Law #2 updated tariff to 1800 bps");

        // 6c. Repeal Precedence Test: Repeal Law #1 (1000 bps) -> Tariff MUST STAY 1800 bps (from Law #2)!
        check(disp.execute("law repeal 1 Repeal Old Steel Tariff", srcA) == 1, "Submitted Repeal Bill #3 for Law #1");
        check(disp.execute("bill open 3", srcA) == 1, "Opened vote on Repeal Bill #3");
        for (var mp : List.of(srcA, srcB, srcC, srcD, srcE)) check(disp.execute("bill vote 3 yes", mp) == 1, "Vote YES on Repeal #3");
        check(parlA.findLawByNumber(1).repealed, "Law #1 marked repealed");
        check(w.getNationTariffBps(natA.id()) == 1800, "Precedence-safe repeal: repealing Law #1 keeps Law #2's 1800 bps rate!");

        // 6d. Anti-spam daily limit (3/day) + Tie Vote Rejection Test
        check(disp.execute("bill submit roleplay Fourth Bill By Alice", srcA) == 0, "Daily bill submission limit (3/day) enforced!");
        check(disp.execute("bill submit roleplay Tied Cultural Resolution", srcB) == 1, "Submitted Bill #4 by MP B");
        check(disp.execute("bill open 4", srcA) == 1, "Opened Bill #4");
        check(disp.execute("bill vote 4 yes", srcA) == 1, "A YES");
        check(disp.execute("bill vote 4 yes", srcB) == 1, "B YES");
        check(disp.execute("bill vote 4 no", srcC) == 1, "C NO");
        check(disp.execute("bill vote 4 no", srcD) == 1, "D NO");
        check(disp.execute("bill vote 4 abstain", srcE) == 1, "E ABSTAIN");
        check(parlA.findBillByNumber(4).status == BillStatus.REJECTED, "Tie vote (2-2) strictly REJECTED!");

        // 6e. Public Budget Authorization + Real Disbursement + Zero-Minting Overdraft Rejection!
        String cur = w.officialNationCurrency(natA.id());
        check(disp.execute("bill submit budget 50 " + cur + " FINANCE INFRASTRUCTURE Rail Works Budget", srcB) == 1, "Submitted Budget Bill #5");
        check(disp.execute("bill open 5", srcA) == 1, "Opened Budget Bill #5");
        for (var mp : List.of(srcA, srcB, srcC, srcD, srcE)) check(disp.execute("bill vote 5 yes", mp) == 1, "Vote YES on Budget #5");
        check(parlA.budgets.size() == 1, "Budget authorization created");
        BudgetAuthorization budget = parlA.budgets.get(0);
        long treasBefore = w.nationTreasuryBalance(natA.id(), cur);
        check(disp.execute("government budget disburse " + budget.id + " HnFuat 30", srcE) == 1, "Finance Minister disbursed 30 from authorized budget");
        check(w.nationTreasuryBalance(natA.id(), cur) == treasBefore - 30, "Treasury decreased by exact 30 (zero minting)");
        check(budget.spentAmount == 30 && budget.remaining() == 20, "Budget remaining tracked accurately");
        check(disp.execute("government budget disburse " + budget.id + " HnFuat 25", srcE) == 0, "Exceeding remaining authorized budget REJECTED");

        // 6f. Failed Implementation Test (Subsidy exceeding treasury -> IMPLEMENTATION_FAILED, no minting!)
        check(disp.execute("bill submit subsidy 999999 " + cur + " HnFuat Impossible Subsidy", srcB) == 1, "Submitted Subsidy Bill #6");
        check(disp.execute("bill open 6", srcA) == 1, "Opened Subsidy Bill #6");
        for (var mp : List.of(srcA, srcB, srcC, srcD, srcE)) check(disp.execute("bill vote 6 yes", mp) == 1, "Vote YES on Subsidy #6");
        check(parlA.findBillByNumber(6).status == BillStatus.IMPLEMENTATION_FAILED, "Unfunded subsidy cleanly marked IMPLEMENTATION_FAILED");

        // 6g. Citizenship Policy Law (CLOSED blocks town invitations!) + Foreign Travel Law
        check(disp.execute("bill submit citizenship CLOSED Border Closure Act", srcC) == 1, "Submitted Citizenship Bill #7");
        check(disp.execute("bill open 7", srcA) == 1, "Opened Bill #7");
        for (var mp : List.of(srcA, srcB, srcC, srcD, srcE)) check(disp.execute("bill vote 7 yes", mp) == 1, "Vote YES on Bill #7");
        check(parlA.citizenshipPolicy == CitizenshipPolicy.CLOSED, "Citizenship policy set to CLOSED");
        var outsider = s.player("HnOutsider");
        boolean inviteBlocked = false;
        try { w.invitePlayer(s.a.getUUID(), outsider.getUUID()); }
        catch (RuleViolation rv) { inviteBlocked = "citizenship_closed".equals(rv.getMessage()); }
        check(inviteBlocked, "CLOSED citizenship law actually blocks new town invitations");

        check(disp.execute("bill submit spawn_access true Open Capital Gates", srcC) == 1, "Submitted Travel Bill #8");
        check(disp.execute("bill open 8", srcA) == 1, "Opened Bill #8");
        for (var mp : List.of(srcA, srcB, srcC, srcD, srcE)) check(disp.execute("bill vote 8 yes", mp) == 1, "Vote YES on Bill #8");
        check(Travel.policy(w, new Travel.Target(true, natA.id())).open(), "Foreign Travel Law actually opened National Spawn");

        // 7. No-Confidence Motion -> Cabinet Dismissed to CARETAKER, Economy Preserved, Ministers Immediately Revoked!
        check(disp.execute("government noconfidence", srcC) == 1, "MP C sponsored no-confidence (1/5 = 20% threshold met -> opens vote)");
        check(parlA.cabinet.noConfidenceVote != null && !parlA.cabinet.noConfidenceVote.closed, "No-confidence vote opened");
        check(disp.execute("government noconfidence vote yes", srcC) == 1, "C YES");
        check(disp.execute("government noconfidence vote yes", srcD) == 1, "D YES");
        check(disp.execute("government noconfidence vote yes", srcE) == 1, "E YES");
        check(disp.execute("government noconfidence vote no", srcA) == 1, "A NO");
        check(disp.execute("government noconfidence vote no", srcB) == 1, "B NO");
        check(parlA.cabinet.status == CabinetStatus.CARETAKER && parlA.cabinet.ministers.isEmpty(), "No-confidence passed -> CARETAKER & ministers revoked");
        check(!GovernmentAuthority.isMinister(w, natA.id(), e.getUUID(), Ministry.FINANCE), "Finance Minister power revoked on cabinet fall");
        check(w.nationTreasuryBalance(natA.id(), cur) == treasBefore - 30, "Nation treasury preserved after government fall");

        // 8. Physical Referendum (No Command Bypass + Zero Votes Fail + Binding Physical Approval!)
        check(disp.execute("referendum create false 24 Zero Vote Test | Should zero votes pass?", srcA) == 1, "Advisory referendum created");
        // Command vote MUST fail!
        check(disp.execute("referendum vote yes", srcA) == 0, "Command referendum vote STRICTLY REJECTED");
        ParliamentService.closeReferendum(w, natA, parlA, parlA.activeReferendum(), System.currentTimeMillis());
        check(!parlA.referendums.get(0).passed, "Zero-vote referendum NEVER passes!");

        // Enable referendum requirement for constitutional amendments, then pass 2/3 amendment -> goes to physical referendum!
        parlA.constitution.rules.referendumRequiredForAmendments = true;
        check(disp.execute("constitution amend electoralThresholdPercent 5 Five Percent Threshold Amendment", srcD) == 1, "Constitutional Amendment Bill #9 submitted");
        check(disp.execute("bill open 9", srcA) == 1, "Opened Bill #9");
        // Need 2/3 of 7 seats = 5 YES votes!
        for (var mp : List.of(srcA, srcB, srcC, srcD, srcE)) check(disp.execute("bill vote 9 yes", mp) == 1, "MP YES on 2/3 Amendment #9");
        check(parlA.findBillByNumber(9).status == BillStatus.PENDING_REFERENDUM, "Amendment Bill #9 passed 2/3 and entered PENDING_REFERENDUM");
        Referendum bindRef = parlA.activeReferendum();
        check(bindRef != null && bindRef.binding, "Binding constitutional referendum auto-opened");

        // Cast physical EVET/HAYIR ballots at Voting Booth & Ballot Box!
        castPhysicalVote(s.a, boothBe, boxBe, bindRef.id, Referendum.CHOICE_YES);
        castPhysicalVote(s.b, boothBe, boxBe, bindRef.id, Referendum.CHOICE_YES);
        castPhysicalVote(s.c, boothBe, boxBe, bindRef.id, Referendum.CHOICE_NO);
        check(bindRef.yesVotes == 2 && bindRef.noVotes == 1, "Physical referendum ballots tallied (2 EVET, 1 HAYIR)");

        // Close binding referendum -> applies constitutional amendment automatically!
        ParliamentService.closeReferendum(w, natA, parlA, bindRef, System.currentTimeMillis());
        check(bindRef.passed && parlA.constitution.rules.electoralThresholdPercent == 5 && parlA.constitution.version == 2,
                "Binding physical referendum approved and enacted Constitutional Amendment v2 (5% threshold)!");

        // 9. Presidential Republic (natB): Veto + 2/3 Override + No-Confidence Blocked Against Directly Elected President!
        check(disp.execute("parliament establish PRESIDENTIAL_REPUBLIC 3 Senate of Presidium", srcG) == 1, "Established Presidential Republic");
        Parliament parlB = w.parliaments.getByNation(natB.id());
        // Seat g in parlB for presidential veto/override verification
        parlB.seats.get(0).holderId = g.getUUID();
        parlB.seats.get(0).holderNameSnapshot = g.getGameProfile().getName();
        parlB.seats.get(1).holderId = g.getUUID(); // Note: in real election multi-seat is prevented; use 2 distinct citizens instead!
        var h = s.player("HnHakan");
        var j = s.player("HnJale");
        s.command(g, "town invite HnHakan", "invited");
        s.command(h, "town accept " + cityB.name(), "town_joined");
        s.command(g, "town invite HnJale", "invited");
        s.command(j, "town accept " + cityB.name(), "town_joined");
        parlB.seats.get(1).holderId = h.getUUID();
        parlB.seats.get(1).holderNameSnapshot = "HnHakan";
        parlB.seats.get(2).holderId = j.getUUID();
        parlB.seats.get(2).holderNameSnapshot = "HnJale";
        var srcH = h.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcJ = j.createCommandSourceStack().withPermission(0).withSuppressedOutput();

        // No-confidence MUST BE BLOCKED in Presidential Republic!
        check(disp.execute("government noconfidence", srcH) == 0, "No-confidence strictly blocked against directly elected President!");

        // Pass bill -> Presidential Veto -> 2/3 Override!
        check(disp.execute("bill submit tax 750 Presidential Tariff Test", srcH) == 1, "Submitted Bill #1 in Presidium");
        check(disp.execute("bill open 1", srcG) == 1, "Opened Bill #1 in Presidium");
        check(disp.execute("bill vote 1 yes", srcH) == 1, "H YES");
        check(disp.execute("bill vote 1 yes", srcJ) == 1, "J YES");
        check(disp.execute("bill vote 1 no", srcG) == 1, "G NO");
        check(parlB.findBillByNumber(1).status == BillStatus.PASSED, "Passed bill awaits Presidential review/veto");
        check(disp.execute("bill veto 1 Fiscal objection", srcG) == 1, "President G vetoed Bill #1");
        check(parlB.findBillByNumber(1).status == BillStatus.VETOED, "Bill #1 marked VETOED");
        check(disp.execute("bill override 1", srcH) == 1, "Parliament opened 2/3 veto override vote");
        check(disp.execute("bill vote 1 yes", srcH) == 1, "H YES override");
        check(disp.execute("bill vote 1 yes", srcJ) == 1, "J YES override (2/3 of 3 seats = 2!)");
        check(disp.execute("bill vote 1 no", srcG) == 1, "G NO override");
        check(parlB.findBillByNumber(1).status == BillStatus.ENACTED && w.getNationTariffBps(natB.id()) == 750,
                "2/3 Veto Override SUCCEEDED and enacted Tariff = 750 bps!");

        // 10. Admin Override & Audit Log + Nation Rename Stability!
        var srcOp = s.a.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        check(disp.execute("hnc admin politics Republika seats 9 Expansion test", srcOp) == 1, "Admin updated seat count with audit log");
        check(parlA.totalSeats == 9 && !parlA.adminAudit.isEmpty(), "Admin audit log persisted");

        // Nation Rename preserves Parliament UUID!
        w.renameNation(s.a.getUUID(), "FederatedRepublika");
        Parliament afterRename = w.parliaments.getByNation(natA.id());
        check(afterRename != null && afterRename.parliamentId.equals(origParlUuid), "Parliament UUID survives Nation rename!");

        // Persist explicitly before restart check
        s.server.overworld().getDataStorage().save();
        LogUtils.getLogger().info("HN PARLIAMENT SETUP VERIFIED: seats={}/{}, laws={}, budgets={}, refs={}, audit={}",
                parlA.filledSeatCount(), parlA.totalSeats, parlA.laws.size(), parlA.budgets.size(), parlA.referendums.size(), parlA.adminAudit.size());
    }

    private static void verifyRestart(PrototypeServerTest.Suite s, WorldRegistry w) {
        Nation natA = w.nations().stream().filter(n -> n.name().equals("FederatedRepublika")).findFirst()
                .orElseThrow(() -> new AssertionError("Renamed nation FederatedRepublika missing after restart"));
        Parliament parlA = w.parliaments.getByNation(natA.id());
        check(parlA != null, "Parliament persisted across full dedicated server restart");
        check(parlA.totalSeats == 9 && parlA.filledSeatCount() == 5, "Persisted seat layout (5/9): " + parlA.filledSeatCount() + "/" + parlA.totalSeats);
        check(parlA.constitution != null && parlA.constitution.version == 2 && parlA.constitution.rules.electoralThresholdPercent == 5,
                "Persisted Constitution v2 with 5% threshold");
        check(parlA.constitution.revisions.size() >= 2, "Persisted Constitution revision archive");
        check(w.getNationTariffBps(natA.id()) == 1800, "Persisted effective Tariff Law (1800 bps)");
        check(parlA.citizenshipPolicy == CitizenshipPolicy.CLOSED, "Persisted Citizenship Policy");
        check(parlA.budgets.size() == 1 && parlA.budgets.get(0).spentAmount == 30, "Persisted Budget Authorization accounting");
        check(parlA.referendums.size() == 2 && parlA.referendums.get(1).passed, "Persisted Referendums");
        check(!parlA.adminAudit.isEmpty(), "Persisted Admin Audit Log");
        check(parlA.location != null, "Persisted Parliament chamber location");

        Nation natB = w.nations().stream().filter(n -> n.name().equals("Presidium")).findFirst().orElseThrow();
        check(w.getNationTariffBps(natB.id()) == 750, "Persisted veto-overridden Presidential Republic law (750 bps)");
        LogUtils.getLogger().info("HN PARLIAMENT RESTART VERIFIED: all state intact across full server restart!");
    }

    private static void castPhysicalVote(net.minecraft.server.level.ServerPlayer voter, PollingBlocks.Record booth,
                                         PollingBlocks.Record box, UUID ballotId, UUID choiceId) {
        BlockPos bp = ((net.minecraft.world.level.block.entity.BlockEntity) booth).getBlockPos();
        BlockPos xp = ((net.minecraft.world.level.block.entity.BlockEntity) box).getBlockPos();
        voter.setPos(bp.getX() + 0.5, bp.getY(), bp.getZ() + 0.5);
        voter.getInventory().clearContent();
        PhysicalBallots.use(voter, booth, false, InteractionHand.MAIN_HAND);
        UUID nonce = extractSessionNonce(voter);
        PhysicalBallots.seal(voter, nonce, ballotId, choiceId, false);
        ItemStack paper = ItemStack.EMPTY;
        for (int i = 0; i < voter.getInventory().getContainerSize(); i++) {
            ItemStack st = voter.getInventory().getItem(i);
            if (st.is(PollingBlocks.PAPER.get())) { paper = st; break; }
        }
        check(!paper.isEmpty(), "Physical Sealed Ballot Paper issued to " + voter.getGameProfile().getName());
        voter.setPos(xp.getX() + 0.5, xp.getY(), xp.getZ() + 0.5);
        PhysicalBallots.deposit(voter, box, paper);
    }

    @SuppressWarnings("unchecked")
    private static UUID extractSessionNonce(net.minecraft.server.level.ServerPlayer voter) {
        try {
            var field = PhysicalBallots.class.getDeclaredField("sessions");
            field.setAccessible(true);
            var map = (Map<?, ?>) field.get(null);
            Object session = map.get(voter);
            check(session != null, "Polling booth session created for " + voter.getGameProfile().getName());
            var nonceMethod = session.getClass().getDeclaredMethod("nonce");
            nonceMethod.setAccessible(true);
            return (UUID) nonceMethod.invoke(session);
        } catch (Exception ex) {
            throw new RuntimeException("Failed to read polling session nonce in test", ex);
        }
    }

    private static void verifyDHondtMath() {
        UUID u1 = UUID.randomUUID(), u2 = UUID.randomUUID(), u3 = UUID.randomUUID(), u4 = UUID.randomUUID();
        UUID u5 = UUID.randomUUID(), u6 = UUID.randomUUID(), u7 = UUID.randomUUID(), u8 = UUID.randomUUID();
        // 100 total votes, 5% threshold:
        // Party A: 50 votes, 4 candidates -> should win 4 seats
        // Party B: 30 votes, 2 candidates -> wins 2 seats
        // Party C: 4 votes (< 5% threshold!) -> 0 seats!
        // Independent I: 16 votes -> wins at most 1 seat (even if quotients would give more!)
        var res = DHondtAllocator.allocate(UUID.randomUUID(), 1000L, 7, 5, List.of(
                new DHondtAllocator.Entry("partyA", "Party A", false, 50, 100L, List.of(u1, u2, u3, u4)),
                new DHondtAllocator.Entry("partyB", "Party B", false, 30, 110L, List.of(u5, u6)),
                new DHondtAllocator.Entry("partyC", "Party C", false, 4, 120L, List.of(u7)),
                new DHondtAllocator.Entry("indI", "Ind I", true, 16, 130L, List.of(u8))
        ));
        check(res.assignments().size() == 7, "Exact 7 seats returned");
        long seatsA = res.assignments().stream().filter(a -> "partyA".equals(a.entryId())).count();
        long seatsB = res.assignments().stream().filter(a -> "partyB".equals(a.entryId())).count();
        long seatsC = res.assignments().stream().filter(a -> "partyC".equals(a.entryId())).count();
        long seatsI = res.assignments().stream().filter(a -> "indI".equals(a.entryId())).count();
        check(seatsC == 0, "Party C below 5% threshold gets 0 seats");
        check(seatsI == 1, "Independent candidate capped at max 1 seat (got " + seatsI + ")");
        check(seatsA == 4 && seatsB == 2, "Exact D'Hondt allocation: A=4, B=2, I=1 (got A=" + seatsA + " B=" + seatsB + ")");

        // Candidate shortage + multi-seat prevention check
        var shortage = DHondtAllocator.allocate(UUID.randomUUID(), 2000L, 5, 0, List.of(
                new DHondtAllocator.Entry("shortP", "Short Party", false, 100, 100L, List.of(u1, u1, u2))
        ));
        long filled = shortage.assignments().stream().filter(a -> a.holderId() != null).count();
        long vacant = shortage.assignments().stream().filter(a -> a.holderId() == null).count();
        check(filled == 2 && vacant == 3, "Candidate shortage & multi-seat prevention: 2 filled, 3 vacant");
    }
}
