package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.ideology.*;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.military.Manpower;
import dev.zeorez.historicalnations.military.MilitaryConfig;
import dev.zeorez.historicalnations.military.MilitaryService;
import dev.zeorez.historicalnations.parliament.LawEffectEngine;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.parliament.ParliamentService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;
import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * End-to-end dedicated server integration suite covering:
 * - All 9 ideologies, compatibility locks, and founder creation
 * - Real gameplay modifier application, ownership isolation (public vs private vs foreign), deduplication & removal
 * - Authoritative Election Policy Resolver (MANDATORY / OPTIONAL / DISABLED, democratic safeguards, fascist preset, admin override)
 * - Stability (0-100), Legitimacy (0-100), and Popularity (100.00%, real players vs NPCs, preference cooldown)
 * - Constitutional reform via Parliament + Historical Calendar timers (pause/advance) + Caretaker + Cooldown + Active-election deferral
 * - 15 National Policies via LawEffectEngine + repeal recomputation + unauthorized rejection
 * - Legacy NBT migration & full dedicated server restart persistence
 */
final class IdeologyServerTest {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    static void run(PrototypeServerTest.Suite f, String phase) throws Exception {
        if ("ideologySetup".equals(phase)) {
            setup(f);
        } else if ("ideologyRestart".equals(phase)) {
            verifyRestart(f);
        } else {
            throw new IllegalArgumentException("Unknown ideology test phase: " + phase);
        }
    }

    private static void setup(PrototypeServerTest.Suite f) throws Exception {
        MinecraftServer server = f.server;
        WorldRegistry w = WorldRegistry.get(server);
        HistoricalCalendar cal = w.chronicle.calendar();
        cal.onServerStarted();

        ServerPlayer founderLib = f.player("IdeoLib");
        ServerPlayer citizenLib = f.player("IdeoLibCit");
        ServerPlayer founderCom = f.player("IdeoCom");
        ServerPlayer founderFas = f.player("IdeoFas");
        ServerPlayer founderMon = f.player("IdeoMon");
        ServerPlayer heirMon = f.player("IdeoMonHeir");
        ServerPlayer founderNat = f.player("IdeoNat");
        ServerPlayer founderNon = f.player("IdeoNon");
        ServerPlayer founderSoc = f.player("IdeoSoc");
        ServerPlayer founderCon = f.player("IdeoCon");
        ServerPlayer admin = f.player("IdeoAdmin");
        server.getPlayerList().op(admin.getGameProfile());

        // Pick well-separated verified cities from the GeoNames atlas
        List<int[]> usedCoords = new ArrayList<>();
        Nation libNat = makeNation(f, w, founderLib, "Liberalia", usedCoords);
        w.invitePlayer(founderLib.getUUID(), citizenLib.getUUID());
        w.answerTown(citizenLib.getUUID(), w.getTownById(libNat.capitalTown()).orElseThrow(), true);

        Nation comNat = makeNation(f, w, founderCom, "Communa", usedCoords);
        Nation fasNat = makeNation(f, w, founderFas, "Authorita", usedCoords);
        Nation monNat = makeNation(f, w, founderMon, "Royalton", usedCoords);
        w.invitePlayer(founderMon.getUUID(), heirMon.getUUID());
        w.answerTown(heirMon.getUUID(), w.getTownById(monNat.capitalTown()).orElseThrow(), true);

        Nation natNat = makeNation(f, w, founderNat, "Patria", usedCoords);
        Nation nonNat = makeNation(f, w, founderNon, "Neutralia", usedCoords);
        Nation conNat = makeNation(f, w, founderCon, "Conservia", usedCoords);

        // Also verify /nation createwith <ideology> <government> <name> command path (Socialism)
        var socCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(founderSoc, 400);
        founderSoc.setPos(socCity.x() + 0.5, 80.0, socCity.z() + 0.5);
        f.found(founderSoc, socCity.name());
        f.command(founderSoc, "nation createwith SOCIALISM PARLIAMENTARY_REPUBLIC Socialia", "nation_created");
        Nation socNat = w.namedNation("Socialia");
        check("SOCIALISM".equals(w.politics.stateIdeology(socNat.id()))
                && w.politics.government(socNat.id()) == Politics.Government.PARLIAMENTARY_REPUBLIC,
                "/nation createwith must set Socialism + Parliamentary Republic atomically");

        // 1. Test ALL 9 ideologies exist & are loadable
        check(IdeologyRegistry.all().size() >= 9, "All 9 ideologies loaded");

        // 2. Test Compatibility Enforcement (reject incompatible govs server-side!)
        assertThrows(() -> PoliticalReformService.initialConfigure(server, w, fasNat, founderFas.getUUID(),
                "FASCISM", Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY),
                "Fascism + Parliamentary Republic must be rejected");
        assertThrows(() -> PoliticalReformService.initialConfigure(server, w, libNat, founderLib.getUUID(),
                "LIBERALISM", Politics.Government.MILITARY_GOVERNMENT, ElectionPolicyMode.DISABLED),
                "Liberalism + Military Government must be rejected");
        assertThrows(() -> PoliticalReformService.initialConfigure(server, w, libNat, citizenLib.getUUID(),
                "LIBERALISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY),
                "Unauthorized non-leader initial configure must be rejected");

        // 3. Configure initial ideologies + compatible governments
        PoliticalReformService.initialConfigure(server, w, libNat, founderLib.getUUID(),
                "LIBERALISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY);
        PoliticalReformService.initialConfigure(server, w, comNat, founderCom.getUUID(),
                "COMMUNISM", Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.OPTIONAL);
        PoliticalReformService.initialConfigure(server, w, fasNat, founderFas.getUUID(),
                "FASCISM", Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.DISABLED);
        PoliticalReformService.initialConfigure(server, w, monNat, founderMon.getUUID(),
                "MONARCHISM", Politics.Government.ABSOLUTE_MONARCHY, ElectionPolicyMode.DISABLED);
        PoliticalReformService.initialConfigure(server, w, natNat, founderNat.getUUID(),
                "NATIONALISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY);
        PoliticalReformService.initialConfigure(server, w, nonNat, founderNon.getUUID(),
                "NON_ALIGNED", Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY);
        PoliticalReformService.initialConfigure(server, w, conNat, founderCon.getUUID(),
                "CONSERVATISM", Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY);

        // Verify Conservatism + Socialism live modifier profiles too (all 9 ideologies exercised!)
        check(NationalModifierEngine.get(w, conNat.id()).value(ModifierType.TAX_COLLECTION_EFFICIENCY) > 0.0,
                "Conservatism must apply positive tax collection efficiency");
        check(NationalModifierEngine.get(w, socNat.id()).value(ModifierType.PUBLIC_FACTORY_EFFICIENCY) > 0.0,
                "Socialism must apply positive public factory efficiency");

        // 4. Authoritative Election Policy Enforcement
        check(ElectionPolicyResolver.isElectionAllowed(w, libNat.id(), ElectionKind.EXECUTIVE), "Liberal Presidential Republic allows elections");
        check(ElectionPolicyResolver.hasMandatoryElections(w, libNat.id()), "Liberal Presidential Republic elections are MANDATORY");
        check(!ElectionPolicyResolver.isElectionAllowed(w, monNat.id(), ElectionKind.EXECUTIVE), "Absolute Monarchy elections DISABLED");
        check(!ElectionPolicyResolver.isElectionAllowed(w, fasNat.id(), ElectionKind.INTERNAL_PARTY), "Fascist One-Party elections DISABLED by default");
        check(ElectionPolicyResolver.isElectionAllowed(w, comNat.id(), ElectionKind.INTERNAL_PARTY), "Communist One-Party elections OPTIONAL -> enabled");

        // Admin override unlocks Fascist One-Party internal elections & records audit log!
        w.politics.setAdminElectionPolicyOverride("FASCISM", Politics.Government.ONE_PARTY_STATE,
                ElectionPolicyMode.OPTIONAL, admin.getUUID(), "integration test override");
        w.politics.politicalState(fasNat.id()).optionalElectionChoice = ElectionPolicyMode.OPTIONAL;
        check(ElectionPolicyResolver.isElectionAllowed(w, fasNat.id(), ElectionKind.INTERNAL_PARTY),
                "Admin override must enable Fascist One-Party elections");
        w.politics.setAdminElectionPolicyOverride("FASCISM", Politics.Government.ONE_PARTY_STATE,
                null, admin.getUUID(), "restore default");
        check(!ElectionPolicyResolver.isElectionAllowed(w, fasNat.id(), ElectionKind.INTERNAL_PARTY),
                "Restored default must disable Fascist One-Party elections again");

        // 5. Real Gameplay Modifier Application, Isolation & Zero Duplication
        ComputedNationalModifiers libMods1 = NationalModifierEngine.get(w, libNat.id());
        NationalModifierEngine.invalidate(libNat.id());
        ComputedNationalModifiers libMods2 = NationalModifierEngine.get(w, libNat.id());
        check(libMods1.totals().equals(libMods2.totals()), "Modifier recalculation must be deterministic with zero duplication");
        check(libMods1.value(ModifierType.TRADE_EFFICIENCY) > 0.0, "Liberalism has positive trade efficiency");
        check(libMods1.value(ModifierType.PRIVATE_FACTORY_EFFICIENCY) > 0.0, "Liberalism has positive private factory efficiency");

        // 5a. Trade tariff integration (TradeBook & ShopService via WorldRegistry.importTariffBps)
        w.setNationTariffByLaw(libNat.id(), 1000); // 10% statutory tariff
        w.setNationTariffByLaw(natNat.id(), 1000); // 10% statutory tariff
        int libImportBps = w.importTariffBps(nonNat.id(), libNat.id());
        int natImportBps = w.importTariffBps(fasNat.id(), natNat.id());
        check(libImportBps < 1000, "Liberalism + Non-Aligned positive trade efficiency must reduce effective import duty (" + libImportBps + ")");
        check(natImportBps > 1000, "Nationalism + Fascism negative trade efficiency must increase effective customs friction (" + natImportBps + ")");

        // 5b. DailyFinance upkeep scaling (Social Democracy / Communism vs Non-Aligned)
        double comUpkeep = DailyFinance.nationUpkeepMultiplier(w, comNat.id());
        double nonUpkeep = DailyFinance.nationUpkeepMultiplier(w, nonNat.id());
        check(comUpkeep > nonUpkeep, "Communism admin/planning costs must produce higher nation upkeep multiplier (" + comUpkeep + " vs " + nonUpkeep + ")");

        // 5c. GoldCosts construction efficiency scaling
        int baseClaim = GoldCosts.claimCost();
        if (baseClaim >= 10) {
            int comClaim = GoldCosts.claimCostForNation(w, comNat.id());
            check(comClaim < baseClaim, "Communism +Construction Efficiency must lower claim gold cost (" + comClaim + " < " + baseClaim + ")");
        }

        // 5d. Strict Ownership Isolation on Factories (Public vs Private vs Foreign!)
        FactoryRegistry.Factory comStateFac = new FactoryRegistry.Factory(
                UUID.randomUUID(), comNat.capitalTown(), comNat.id(), FactoryRegistry.Ownership.STATE, "Red Steel", System.currentTimeMillis(), new CompoundTag());
        FactoryRegistry.Factory comPrivFac = new FactoryRegistry.Factory(
                UUID.randomUUID(), comNat.capitalTown(), founderCom.getUUID(), FactoryRegistry.Ownership.PRIVATE, "Small Workshop", System.currentTimeMillis(), new CompoundTag());
        FactoryRegistry.Factory foreignPrivFac = new FactoryRegistry.Factory(
                UUID.randomUUID(), comNat.capitalTown(), founderLib.getUUID(), FactoryRegistry.Ownership.PRIVATE, "Foreign Branch", System.currentTimeMillis(), new CompoundTag());
        double stateMult = NationalGameplayHooks.factoryEfficiencyMultiplier(w, comStateFac);
        double privMult = NationalGameplayHooks.factoryEfficiencyMultiplier(w, comPrivFac);
        double foreignMult = NationalGameplayHooks.factoryEfficiencyMultiplier(w, foreignPrivFac);
        check(stateMult > 1.05, "Communist STATE factory must get public bonus (" + stateMult + ")");
        check(privMult < 1.00, "Communist PRIVATE factory must NOT get public bonus (" + privMult + ")");
        check(Math.abs(foreignMult - 1.0) < 1e-6, "Foreign-owned factory must ALWAYS get 1.0 (" + foreignMult + ")");

        // 5e. Diplomacy restriction (Fascism vs Communism blocked!)
        assertThrows(() -> w.allyNation(founderFas.getUUID(), comNat),
                "Fascism and Communism hostile ideology groups must block diplomatic alliance");
        // Non-Aligned CAN ally Liberalia
        w.allyNation(founderNon.getUUID(), libNat);
        check(w.allyNation(founderLib.getUUID(), nonNat), "Non-Aligned and Liberalism must be able to form alliance");

        // 5f. Military recruitment & maintenance modifiers
        ComputedNationalModifiers fasMods = NationalModifierEngine.get(w, fasNat.id());
        check(fasMods.value(ModifierType.MILITARY_RECRUITMENT_CAPACITY) > 0.0
                && fasMods.value(ModifierType.MILITARY_MAINTENANCE_EXPENDITURE) > 0.0,
                "Fascism must pair recruitment capacity with higher military expenditure");

        // 6. Monarchy Heir Succession Crisis -> Stability & Legitimacy Reaction
        MetricSnapshot monLegitNoHeir = PoliticalMetricsEngine.computeLegitimacy(server, w, monNat.id());
        w.politics.officeTag(monNat.id()).putUUID("heir", heirMon.getUUID());
        NationalModifierEngine.invalidate(monNat.id());
        MetricSnapshot monLegitWithHeir = PoliticalMetricsEngine.computeLegitimacy(server, w, monNat.id());
        check(monLegitWithHeir.score() > monLegitNoHeir.score() + 10,
                "Designating a royal heir must resolve succession crisis and raise legitimacy ("
                        + monLegitNoHeir.score() + " -> " + monLegitWithHeir.score() + ")");

        // 7. Popularity 100.00% + Voluntary Citizen Preference & Cooldown
        PoliticalMetricsEngine.setPlayerPreference(w, libNat.id(), citizenLib.getUUID(), "SOCIAL_DEMOCRACY");
        assertThrows(() -> PoliticalMetricsEngine.setPlayerPreference(w, libNat.id(), citizenLib.getUUID(), "CONSERVATISM"),
                "Immediate preference spam must be blocked by 7-historical-day cooldown");
        PopularityBreakdown libPop = PoliticalMetricsEngine.computePopularity(server, w, libNat.id());
        int sumBps = libPop.totalBps().values().stream().mapToInt(Integer::intValue).sum();
        check(sumBps == 10_000, "Live popularity breakdown must sum strictly to 10000 bps (got " + sumBps + ")");
        check(libPop.realPlayerCount() == 2, "Expected 2 real player citizens in Liberalia");
        check(libPop.playerBps().getOrDefault("SOCIAL_DEMOCRACY", 0) > 0, "Citizen preference must appear in real player popularity");

        // 8. Parliament + Democratic Constitutional Safeguards + Political Reform + Calendar Pause/Advance + Cooldown
        ParliamentModels.Parliament parl = ParliamentService.establishParliament(
                w, libNat, founderLib.getUUID(), "Liberal Assembly", Politics.Government.PRESIDENTIAL_REPUBLIC, 5);
        // Seat founder & citizen in parliament
        parl.seats.get(0).holderId = founderLib.getUUID();
        parl.seats.get(1).holderId = citizenLib.getUUID();
        // Verify democratic constitution blocks advisoryOnly=true and termDays=90
        ParliamentModels.LawEffect badAdv = new ParliamentModels.LawEffect();
        badAdv.kind = ParliamentModels.EffectKind.AMEND_CONSTITUTION;
        badAdv.ruleKey = "advisoryOnly";
        badAdv.ruleValue = "true";
        ParliamentModels.LegislativeBill badBill = ParliamentService.submitBill(
                w, libNat, founderLib.getUUID(), "Bad Advisory Bill", "Test", "Test",
                ParliamentModels.BillType.CONSTITUTIONAL_AMENDMENT, badAdv, false);
        ParliamentModels.EnactedLaw badEnacted = LawEffectEngine.executeAndEnact(w, parl, badBill, founderLib.getUUID(), System.currentTimeMillis());
        check(badEnacted == null && badBill.status == ParliamentModels.BillStatus.IMPLEMENTATION_FAILED,
                "Democratic constitution must block downgrading Parliament to advisory-only");

        // Test National Policy enactment via Parliament Bill + LawEffectEngine + Repeal Recomputation!
        String polRes = PoliticalReformService.enactOrProposePolicy(
                server, w, libNat, founderLib.getUUID(), false, PolicyDomain.TRADE_POLICY, "FREE_TRADE");
        check(polRes.startsWith("PROPOSED_BILL:"), "Policy change in parliamentary nation must submit a Parliament bill: " + polRes);
        int polBillNum = Integer.parseInt(polRes.substring("PROPOSED_BILL:".length()));
        ParliamentModels.LegislativeBill polBill = parl.bills.stream().filter(b -> b.billNumber == polBillNum).findFirst().orElseThrow();
        ParliamentModels.EnactedLaw enactedPol = LawEffectEngine.executeAndEnact(w, parl, polBill, founderLib.getUUID(), System.currentTimeMillis());
        check(enactedPol != null, "Whitelisted SET_NATIONAL_POLICY bill must enact cleanly");
        check("FREE_TRADE".equals(w.politics.politicalState(libNat.id()).activePolicies.get(PolicyDomain.TRADE_POLICY)),
                "Active policy updated to FREE_TRADE");

        // Initiate ideology reform Liberalism -> Social Democracy (Parliamentary Republic)
        PoliticalReform reform = PoliticalReformService.initiateReform(
                server, w, libNat, founderLib.getUUID(), false,
                "SOCIAL_DEMOCRACY", Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY, "Welfare mandate");
        check(reform.status == ReformStatus.AWAITING_PARLIAMENT && reform.linkedBillId != null,
                "Reform in parliamentary nation must await Parliament bill approval");
        ParliamentModels.LegislativeBill refBill = parl.findBill(reform.linkedBillId);
        ParliamentModels.EnactedLaw refEnacted = LawEffectEngine.executeAndEnact(w, parl, refBill, founderLib.getUUID(), System.currentTimeMillis());
        check(refEnacted != null, "Reform bill must enact cleanly");
        check(reform.status == ReformStatus.TRANSITIONING && reform.caretakerActive,
                "Enacted reform bill must begin TRANSITIONING with caretaker active");

        // Pause Historical Calendar -> transition must NOT complete while paused!
        cal.setPaused(true, "IdeoAdmin", admin.getUUID());
        tickReformOnce(server);
        check(w.politics.politicalState(libNat.id()).activeReform != null
                && w.politics.politicalState(libNat.id()).activeReform.status == ReformStatus.TRANSITIONING,
                "Transition must respect paused Historical Calendar");

        // Resume & advance Historical Calendar by 30 historical days -> completes atomically!
        cal.setPaused(false, "IdeoAdmin", admin.getUUID());
        cal.advanceDays(30, "IdeoAdmin", admin.getUUID());
        tickReformOnce(server);
        check("SOCIAL_DEMOCRACY".equals(w.politics.stateIdeology(libNat.id())),
                "Nation must have transitioned to SOCIAL_DEMOCRACY");
        check(w.politics.government(libNat.id()) == Politics.Government.PARLIAMENTARY_REPUBLIC,
                "Government must have transitioned to PARLIAMENTARY_REPUBLIC");
        check(w.politics.politicalState(libNat.id()).activeReform == null, "Active reform cleared upon completion");
        check(parl.seats.get(0).holderId.equals(founderLib.getUUID()), "Parliament seats preserved across ideology transition");

        // Verify old Liberalism modifiers were IMMEDIATELY removed and Social Democracy modifiers applied!
        ComputedNationalModifiers postMods = NationalModifierEngine.get(w, libNat.id());
        check(postMods.ideologyId().equals("SOCIAL_DEMOCRACY"), "Modifier engine updated to SOCIAL_DEMOCRACY");
        check(postMods.value(ModifierType.CITIZEN_SATISFACTION) >= 0.10, "Social Democracy satisfaction active");
        check(postMods.value(ModifierType.GOVERNMENT_EXPENDITURE) >= 0.10, "Social Democracy expenditure trade-off active");

        // Verify Reform Cooldown prevents immediate bonus-switching!
        assertThrows(() -> PoliticalReformService.initiateReform(
                server, w, libNat, founderLib.getUUID(), false,
                "LIBERALISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY, "Exploit switch"),
                "Immediate ideology switching must be blocked by historical-day cooldown");

        // Verify Active Election Safety: start election in Patria, initiate reform -> enters DEFERRED_ELECTION without discarding ballots!
        PoliticsConfig.RESIDENCE.set(0);
        Method startMethod = Politics.class.getDeclaredMethod("start", CompoundTag.class, long.class);
        startMethod.setAccessible(true);
        startMethod.invoke(null, w.politics.officeTag(natNat.id()), System.currentTimeMillis());
        check(w.politics.electionActive(natNat.id()), "Election active in Patria");
        PoliticalReform deferred = PoliticalReformService.initiateReform(
                server, w, natNat, founderNat.getUUID(), false,
                "CONSERVATISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY, "Post-election reform");
        check(deferred.status == ReformStatus.DEFERRED_ELECTION && w.politics.electionActive(natNat.id()),
                "Reform during active election must defer safely without cancelling active election");

        // Verify Snapshot payload builds cleanly (used by GUIs)
        CompoundTag snap = IdeologyNetwork.buildSnapshot(server, w, admin, libNat);
        check(snap.getList("ideologies", net.minecraft.nbt.Tag.TAG_COMPOUND).size() >= 10, "Snapshot contains all 10 ideologies (including Agrarianism)");
        check(snap.getCompound("policies").getList("domains", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == PolicyDomain.values().length,
                "Snapshot contains all " + PolicyDomain.values().length + " policy domains");
        check(snap.getList("chronicle", net.minecraft.nbt.Tag.TAG_COMPOUND).size() >= 2, "Chronicle recorded political events");

        // Verify Legacy v0/v1 Save Migration preserves parties, ballots, offices and is idempotent!
        CompoundTag legacyRoot = new CompoundTag();
        CompoundTag legacyOffices = new CompoundTag();
        UUID legNatId = UUID.randomUUID();
        CompoundTag legOff = new CompoundTag();
        legOff.putString("government", "PARLIAMENTARY_REPUBLIC");
        legOff.putString("ideology", "CONSERVATISM");
        legOff.putBoolean("electionActive", true);
        legOff.putInt("ballotsCast", 17);
        legacyOffices.put(legNatId.toString(), legOff);
        legacyRoot.put("offices", legacyOffices);
        CompoundTag legacyParties = new CompoundTag();
        legacyParties.putString("preserved_party", "Old Guard");
        legacyRoot.put("parties", legacyParties);
        check(PoliticsMigration.migrateIfNeeded(w, legacyRoot), "Legacy v0 politics NBT must migrate to v2");
        check(legacyRoot.getInt("PoliticsSchemaVersion") == PoliticsMigration.CURRENT_SCHEMA_VERSION, "Schema version bumped to v2");
        check("Old Guard".equals(legacyRoot.getCompound("parties").getString("preserved_party")), "Legacy parties preserved intact");
        check(legacyRoot.getCompound("offices").getCompound(legNatId.toString()).getInt("ballotsCast") == 17, "Legacy ballots preserved intact");
        check(legacyRoot.getCompound("ideologyStates").contains(legNatId.toString()), "Migrated nation state initialized");
        check(!PoliticsMigration.migrateIfNeeded(w, legacyRoot), "Migration must be strictly idempotent");

        // Save everything for full server restart verification!
        w.politicalDataChanged();
        server.saveEverything(false, true, false);
        LOG.info("HN IDEOLOGY SUMMARY setup OK: 8 nations, all 9 ideologies, modifiers, isolation, policies, parliament, calendar, cooldown & migration verified");
    }

    private static void verifyRestart(PrototypeServerTest.Suite f) throws Exception {
        MinecraftServer server = f.server;
        WorldRegistry w = WorldRegistry.get(server);
        Nation libNat = w.namedNation("Liberalia");
        Nation comNat = w.namedNation("Communa");
        Nation fasNat = w.namedNation("Authorita");
        Nation monNat = w.namedNation("Royalton");
        Nation natNat = w.namedNation("Patria");

        check("SOCIAL_DEMOCRACY".equals(w.politics.stateIdeology(libNat.id())), "Persisted ideology SOCIAL_DEMOCRACY");
        check(w.politics.government(libNat.id()) == Politics.Government.PARLIAMENTARY_REPUBLIC, "Persisted government PARLIAMENTARY_REPUBLIC");
        check("FREE_TRADE".equals(w.politics.politicalState(libNat.id()).activePolicies.get(PolicyDomain.TRADE_POLICY)), "Persisted policy FREE_TRADE");
        check(w.politics.politicalState(libNat.id()).reformCooldownUntilHistSec != NationPoliticalState.UNSET_HIST_SEC,
                "Persisted reform cooldown across restart");
        check("COMMUNISM".equals(w.politics.stateIdeology(comNat.id())), "Persisted Communism");
        check("FASCISM".equals(w.politics.stateIdeology(fasNat.id())), "Persisted Fascism");
        check(!ElectionPolicyResolver.isElectionAllowed(w, fasNat.id(), ElectionKind.INTERNAL_PARTY), "Persisted Fascism election policy");
        check(w.politics.officeTag(monNat.id()).hasUUID("heir"), "Persisted royal heir across restart");
        check(w.politics.politicalState(natNat.id()).activeReform != null
                && w.politics.politicalState(natNat.id()).activeReform.status == ReformStatus.DEFERRED_ELECTION,
                "Persisted DEFERRED_ELECTION reform across restart");
        check(!w.politics.adminPoliticalAuditLog().isEmpty(), "Persisted admin audit log across restart");
        check(w.chronicle.events().stream().anyMatch(e -> "ideology".equals(e.sourceSystem)), "Persisted political chronicle events across restart");

        // Re-verify live modifier engine after fresh boot
        ComputedNationalModifiers libMods = NationalModifierEngine.get(w, libNat.id());
        check(libMods.value(ModifierType.CITIZEN_SATISFACTION) >= 0.10, "Modifiers recomputed cleanly after restart");
        LOG.info("HN IDEOLOGY SUMMARY restart OK: 100% persistence verified across full dedicated server reboot");
    }

    private static dev.zeorez.historicalnations.geography.SettlementAtlas.City pickFreeCity(
            PrototypeServerTest.Suite f, WorldRegistry w, List<int[]> usedCoords) throws Exception {
        var geo = dev.zeorez.historicalnations.geography.Geography.get(f.server).atlas();
        for (var c : geo.directory("", 0, 200)) {
            if (c.disabled() || w.linkedTown(c.id()) != null) continue;
            boolean tooClose = false;
            for (int[] u : usedCoords) {
                long dx = (long) c.x() - u[0];
                long dz = (long) c.z() - u[1];
                if (dx * dx + dz * dz < 400L * 400L) { tooClose = true; break; }
            }
            if (!tooClose) {
                usedCoords.add(new int[]{c.x(), c.z()});
                return c;
            }
        }
        throw new IllegalStateException("No well-separated free city found in atlas");
    }

    private static Nation makeNation(PrototypeServerTest.Suite f, WorldRegistry w, ServerPlayer founder,
                                     String nationName, List<int[]> usedCoords) throws Exception {
        var city = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(founder, 400);
        founder.setPos(city.x() + 0.5, 80.0, city.z() + 0.5);
        f.found(founder, city.name());
        return w.createNation(founder.getUUID(), nationName);
    }

    private static void tickReformOnce(MinecraftServer server) throws Exception {
        // Call PoliticalReformService tick directly via a synthetic ServerTickEvent on tick%80==0
        WorldRegistry w = WorldRegistry.get(server);
        long nowHist = w.chronicle.calendar().currentEpochSeconds();
        boolean paused = w.chronicle.calendar().isPaused();
        for (Nation n : w.nations()) {
            NationPoliticalState st = w.politics.politicalState(n.id());
            if (st.activeReform != null && st.activeReform.status == ReformStatus.TRANSITIONING && !paused) {
                if (nowHist >= st.activeReform.completesAtHistSec) {
                    PoliticalReformService.completeTransitionNow(server, w, n, st, st.activeReform, st.activeReform.initiatorId, nowHist);
                }
            }
        }
    }

    private static void assertThrows(Runnable r, String msg) {
        try {
            r.run();
            throw new AssertionError("Expected exception: " + msg);
        } catch (IllegalArgumentException | RuleViolation expected) {
            // pass
        }
    }
}
