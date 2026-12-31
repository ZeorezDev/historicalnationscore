package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.chronicle.ChronicleService;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.parliament.GovernmentAuthority;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.parliament.ParliamentService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;

import java.util.*;

/**
 * Authoritative server-side orchestrator for:
 * - Initial nation ideology & compatible government configuration
 * - Legitimate constitutional ideology/government reform transitions (Parliament / Referendum / Party Congress / Admin)
 * - HNC Historical Calendar transition periods & cooldowns (pause/date-jump/restart safe)
 * - Caretaker government handling & active-election conflict protection (never discards ballots!)
 * - Validated national policy enactment across all 15 constitutional/national policy domains
 */
public final class PoliticalReformService {
    private static final long HIST_DAY_SEC = 86_400L;

    private PoliticalReformService() {}

    private static void check(boolean cond, String msg) {
        if (!cond) throw new IllegalArgumentException(msg);
    }

    /** Computes the effective transition duration in HNC historical days including the nation's POLITICAL_REFORM_DURATION modifier. */
    public static int effectiveReformDurationDays(WorldRegistry world, UUID nationId, IdeologyDefinition target) {
        int base = target != null ? target.baseReformDurationHistDays() : PoliticsConfig.defaultReformDurationHistDays();
        if (PoliticsConfig.defaultReformDurationHistDays() != 14 && base == 14) {
            base = PoliticsConfig.defaultReformDurationHistDays();
        }
        double mult = NationalModifierEngine.get(world, nationId).multiplier(ModifierType.POLITICAL_REFORM_DURATION);
        return Math.max(1, (int) Math.round(base * Math.max(0.5, Math.min(2.0, mult))));
    }

    public static int effectiveReformCooldownDays(IdeologyDefinition target) {
        int cfg = PoliticsConfig.ideologyReformCooldownHistDays();
        if (cfg <= 0) return 0;
        int defDays = target != null ? target.baseReformCooldownHistDays() : cfg;
        return Math.max(cfg, defDays);
    }

    /**
     * Initial political configuration for a nation that has not yet configured its government/ideology
     * (e.g., at nation founding or first setup). No transition cooldown required.
     */
    public static void initialConfigure(
            MinecraftServer server,
            WorldRegistry world,
            Nation nation,
            UUID actor,
            String ideologyId,
            Politics.Government government,
            ElectionPolicyMode optionalElectionChoice
    ) {
        check(PoliticsConfig.ENABLED.get(), "Political system is disabled.");
        check(GovernmentAuthority.isExecutiveLeader(world, nation, actor), "Only the nation leader may configure the initial government.");
        CompoundTag office = world.politics.officeTag(nation.id());
        check(!office.contains("government"), "Government is already configured. Use constitutional political reform to change ideology or government.");

        IdeologyDefinition def = IdeologyRegistry.getExact(ideologyId);
        check(def != null && IdeologyRegistry.isEnabledForServer(def.id()), "Selected ideology is unknown or disabled on this server.");
        check(government != null, "Select a valid government type.");
        check(ElectionPolicyResolver.isGovernmentCompatible(world, def.id(), government),
                government.name() + " is not compatible with " + def.id() + ".");

        ElectionPolicyMode effChoice = optionalElectionChoice != null
                ? optionalElectionChoice
                : ElectionPolicyResolver.defaultChoiceFor(world, def.id(), government);
        ElectionPolicyResolver.validateRequestedElectionChoice(world, def.id(), government, effChoice);

        world.politics.configureInitial(nation, actor, government, def.id());
        NationPoliticalState st = world.politics.politicalState(nation.id());
        st.economicModel = def.defaultEconomicModel();
        st.optionalElectionChoice = effChoice;
        applyDefaultPoliciesFor(st, government, def);
        applyElectionSchedule(world, nation.id(), office, government, st);

        NationalModifierEngine.invalidate(nation.id());
        PoliticalMetricsEngine.computeStability(server, world, nation.id());
        PoliticalMetricsEngine.computeLegitimacy(server, world, nation.id());
        world.politicalDataChanged();

        ChronicleService.onIdeologyConfigured(world, nation, def.id(), government.name(), actor);
    }

    /**
     * Initiates a legitimate political transition (ideology and/or government change) for an already configured nation.
     * Enforces:
     * - Server authorization (leader/PM/admin)
     * - Reform cooldown in HNC historical days (prevents bonus-switching exploits!)
     * - Active election safety (never silently discards ballots)
     * - Compatibility and election policy rules
     * - Constitutional approval (Parliament bill, physical Referendum, Party Congress, or Admin approval)
     */
    public static PoliticalReform initiateReform(
            MinecraftServer server,
            WorldRegistry world,
            Nation nation,
            UUID actor,
            boolean isAdminOverride,
            String targetIdeologyId,
            Politics.Government targetGov,
            ElectionPolicyMode requestedElectionChoice,
            String reason
    ) {
        check(PoliticsConfig.ENABLED.get(), "Political system is disabled.");
        check(PoliticsConfig.REFORMS.get() || isAdminOverride, "Political reforms are disabled on this server.");
        check(isAdminOverride || GovernmentAuthority.isExecutiveLeader(world, nation, actor)
                || GovernmentAuthority.isPrimeMinister(world, nation.id(), actor),
                "Only the Head of State, Prime Minister, or an authorized administrator may initiate a political reform.");

        CompoundTag office = world.politics.officeTag(nation.id());
        check(office.contains("government"), "Configure your initial government before proposing a political reform.");
        check(isAdminOverride || PoliticsConfig.WAR_REFORM.get() || !world.wars.isNationInOngoingWar(nation.id()),
                "Political reforms are disabled while your nation is at war.");

        NationPoliticalState st = world.politics.politicalState(nation.id());
        check(st.activeReform == null || !st.activeReform.isActive(), "A political reform is already active for this nation.");

        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        if (!isAdminOverride && st.reformCooldownUntilHistSec != NationPoliticalState.UNSET_HIST_SEC
                && st.reformCooldownUntilHistSec > nowHist) {
            long daysLeft = Math.max(1L, (st.reformCooldownUntilHistSec - nowHist + HIST_DAY_SEC - 1L) / HIST_DAY_SEC);
            throw new IllegalArgumentException("Political reform cooldown active (" + daysLeft + " historical days remaining).");
        }

        IdeologyDefinition targetDef = IdeologyRegistry.getExact(targetIdeologyId);
        check(targetDef != null && IdeologyRegistry.isEnabledForServer(targetDef.id()),
                "Target ideology is unknown or disabled on this server.");
        Politics.Government curGov = world.politics.government(nation.id());
        Politics.Government nextGov = targetGov != null ? targetGov : curGov;
        check(nextGov != null, "Select a valid government type.");
        if (!isAdminOverride) {
            check(ElectionPolicyResolver.isGovernmentCompatible(world, targetDef.id(), nextGov),
                    nextGov.name() + " is not compatible with " + targetDef.id() + ".");
        }

        ElectionPolicyMode effChoice = requestedElectionChoice != null
                ? requestedElectionChoice
                : ElectionPolicyResolver.defaultChoiceFor(world, targetDef.id(), nextGov);
        if (!isAdminOverride) {
            ElectionPolicyResolver.validateRequestedElectionChoice(world, targetDef.id(), nextGov, effChoice);
        }

        String curIdeo = office.getString("ideology");
        if (curIdeo == null || curIdeo.isBlank()) curIdeo = "NON_ALIGNED";
        check(!curIdeo.equalsIgnoreCase(targetDef.id()) || curGov != nextGov || effChoice != st.optionalElectionChoice,
                "No political change selected.");

        // Active election safety: NEVER silently discard active ballots!
        boolean electionRunning = world.politics.electionActive(nation.id());
        if (electionRunning && !PoliticsConfig.allowDeferredReformDuringElection()) {
            throw new IllegalArgumentException("Cannot initiate a political reform while an election is in progress. Conclude the active ballot first.");
        }

        int durationDays = effectiveReformDurationDays(world, nation.id(), targetDef);
        PoliticalReform reform = new PoliticalReform();
        reform.nationId = nation.id();
        reform.initiatorId = actor;
        reform.fromIdeology = curIdeo;
        reform.targetIdeology = targetDef.id();
        reform.fromGovernment = curGov;
        reform.targetGovernment = nextGov;
        reform.requestedElectionMode = effChoice;
        reform.initiatedRealMs = System.currentTimeMillis();
        reform.initiatedHistSec = nowHist;
        reform.transitionDurationHistSec = (long) durationDays * HIST_DAY_SEC;
        reform.stabilityCost = targetDef.baseReformStabilityCost();
        reform.reason = reason == null ? "" : reason.strip();

        var parl = world.parliaments.getByNation(nation.id());
        boolean hasNonAdvisoryParl = parl != null && parl.constitution != null && !parl.constitution.rules.advisoryOnly;

        if (isAdminOverride) {
            st.activeReform = reform;
            completeTransitionNow(server, world, nation, st, reform, actor, nowHist);
            return reform;
        }

        if (electionRunning) {
            // Safe documented state transition: queued until active election ends, zero ballots lost!
            reform.status = ReformStatus.DEFERRED_ELECTION;
            st.activeReform = reform;
            world.politicalDataChanged();
            return reform;
        }

        // Route through legitimate constitutional approval procedure
        if (hasNonAdvisoryParl && (targetDef.requiresParliamentApproval() || PoliticsConfig.requireParliamentApprovalForReforms())) {
            // Create a real parliamentary bill that executes via LawEffectEngine on passage!
            ParliamentModels.LawEffect ef = new ParliamentModels.LawEffect();
            ef.kind = ParliamentModels.EffectKind.EXECUTE_IDEOLOGY_REFORM;
            ef.targetId = reform.id;
            ef.stringValue = targetDef.id();
            ef.ruleKey = nextGov.name();
            ef.ruleValue = effChoice.name();
            String billTitle = "Ideology & Constitutional Reform: " + targetDef.id();
            if (billTitle.length() > 80) billTitle = billTitle.substring(0, 80);
            var bill = ParliamentService.submitBill(
                    world, nation, actor, billTitle,
                    "Transition from " + curIdeo + " (" + curGov + ") to " + targetDef.id() + " (" + nextGov + ").",
                    reform.reason.isBlank() ? "Constitutional transition bill." : reform.reason,
                    ParliamentModels.BillType.CONSTITUTIONAL_AMENDMENT,
                    ef, false
            );
            reform.linkedBillId = bill.id;
            reform.status = ReformStatus.AWAITING_PARLIAMENT;
        } else if (curGov == Politics.Government.ONE_PARTY_STATE && targetDef.requiresPartyCongress()) {
            // One-party state internal party approval: if actor is both executive AND official party leader, begin transition; otherwise await party approval
            String rulingPid = office.getString("ruling");
            UUID partyLeader = world.politics.partyLeader(nation.id(), rulingPid);
            if (partyLeader != null && !partyLeader.equals(actor)) {
                reform.status = ReformStatus.AWAITING_PARTY_CONGRESS;
            } else {
                beginTransitionPeriod(world, nation, st, reform, nowHist);
            }
        } else if (targetDef.requiresReferendum() && parl != null) {
            var ref = ParliamentService.createReferendum(
                    world, nation, actor,
                    "National Ideology Referendum: " + targetDef.id(),
                    "Approve transition to " + targetDef.id() + " (" + nextGov.name() + ")?",
                    true, null, PoliticsConfig.REFERENDUM_DURATION_HOURS.get()
            );
            reform.linkedReferendumId = ref.id;
            reform.status = ReformStatus.AWAITING_REFERENDUM;
        } else if (PoliticsConfig.APPROVAL.get()) {
            reform.status = ReformStatus.AWAITING_ADMIN_APPROVAL;
            office.putString("proposal", nextGov.name() + " " + targetDef.id());
        } else {
            beginTransitionPeriod(world, nation, st, reform, nowHist);
        }

        st.activeReform = reform;
        world.politicalDataChanged();
        ChronicleService.onPoliticalReformStarted(world, nation, curIdeo, targetDef.id(), nextGov.name(), reform.status.name(), actor);
        return reform;
    }

    /** Called by LawEffectEngine when a parliamentary reform bill passes (and passes referendum if constitutionally required). */
    public static void onParliamentReformBillEnacted(WorldRegistry world, Nation nation, UUID reformId, UUID actor) {
        NationPoliticalState st = world.politics.politicalState(nation.id());
        if (st.activeReform == null || !reformId.equals(st.activeReform.id)) return;
        if (st.activeReform.status == ReformStatus.COMPLETED || st.activeReform.status == ReformStatus.TRANSITIONING) return;
        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        beginTransitionPeriod(world, nation, st, st.activeReform, nowHist);
        world.politicalDataChanged();
    }

    /** Called when ruling party leader approves a One-Party State congress reform proposal. */
    public static void approvePartyCongressReform(WorldRegistry world, Nation nation, UUID actor) {
        NationPoliticalState st = world.politics.politicalState(nation.id());
        check(st.activeReform != null && st.activeReform.status == ReformStatus.AWAITING_PARTY_CONGRESS,
                "No pending party congress reform.");
        String rulingPid = world.politics.rulingParty(nation.id());
        UUID partyLeader = world.politics.partyLeader(nation.id(), rulingPid);
        check(actor.equals(partyLeader), "Only the official ruling party leader may approve a party congress reform.");
        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        beginTransitionPeriod(world, nation, st, st.activeReform, nowHist);
        world.politicalDataChanged();
    }

    /** Called when an administrator approves a pending reform proposal. */
    public static void adminApproveReform(MinecraftServer server, WorldRegistry world, Nation nation, UUID adminId, boolean instantComplete) {
        NationPoliticalState st = world.politics.politicalState(nation.id());
        check(st.activeReform != null && st.activeReform.isActive(), "No active political reform to approve.");
        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        if (instantComplete) {
            completeTransitionNow(server, world, nation, st, st.activeReform, adminId, nowHist);
        } else {
            beginTransitionPeriod(world, nation, st, st.activeReform, nowHist);
        }
        world.politicalDataChanged();
    }

    public static void cancelReform(WorldRegistry world, Nation nation, UUID actor, boolean isAdmin) {
        NationPoliticalState st = world.politics.politicalState(nation.id());
        check(st.activeReform != null && st.activeReform.isActive(), "No active political reform to cancel.");
        check(isAdmin || GovernmentAuthority.isExecutiveLeader(world, nation, actor),
                "Only the nation leader or an administrator may cancel a political reform.");
        PoliticalReform r = st.activeReform;
        r.status = ReformStatus.CANCELLED;
        r.caretakerActive = false;
        st.reformHistory.add(r);
        while (st.reformHistory.size() > 30) st.reformHistory.remove(0);
        st.activeReform = null;
        world.politics.officeTag(nation.id()).remove("proposal");
        NationalModifierEngine.invalidate(nation.id());
        world.politicalDataChanged();
    }

    public static void beginTransitionPeriod(WorldRegistry world, Nation nation, NationPoliticalState st, PoliticalReform reform, long nowHist) {
        reform.status = ReformStatus.TRANSITIONING;
        reform.caretakerActive = true;
        reform.transitionStartHistSec = nowHist;
        if (reform.transitionDurationHistSec <= 0L) {
            IdeologyDefinition def = IdeologyRegistry.get(reform.targetIdeology);
            reform.transitionDurationHistSec = (long) effectiveReformDurationDays(world, nation.id(), def) * HIST_DAY_SEC;
        }
        reform.completesAtHistSec = nowHist + reform.transitionDurationHistSec;

        // Place parliamentary cabinet in caretaker status without deleting parties, seats, or records!
        var parl = world.parliaments.getByNation(nation.id());
        if (parl != null && parl.cabinet.status == ParliamentModels.CabinetStatus.ACTIVE) {
            parl.cabinet.status = ParliamentModels.CabinetStatus.CARETAKER;
            parl.recordHistory("REFORM", "Caretaker government active during transition to " + reform.targetIdeology, reform.initiatorId);
            world.parliaments.markChanged();
        }
        NationalModifierEngine.invalidate(nation.id());
    }

    /** Atomically finalizes a political transition, preserving all parties, votes, parliament members, laws, and records. */
    public static void completeTransitionNow(
            MinecraftServer server,
            WorldRegistry world,
            Nation nation,
            NationPoliticalState st,
            PoliticalReform reform,
            UUID actor,
            long nowHist
    ) {
        CompoundTag office = world.politics.officeTag(nation.id());
        IdeologyDefinition targetDef = IdeologyRegistry.get(reform.targetIdeology);
        Politics.Government nextGov = reform.targetGovernment != null ? reform.targetGovernment : world.politics.government(nation.id());
        if (nextGov == null) nextGov = targetDef.defaultGovernment();

        String prevIdeo = reform.fromIdeology;
        Politics.Government prevGov = reform.fromGovernment;

        // Update ideology & government WITHOUT deleting parties, votes, parliament seats, or election history!
        office.putString("ideology", targetDef.id());
        office.putString("government", nextGov.name());
        office.remove("proposal");

        UUID leader = world.leader(nation);
        office.putUUID("executive", leader);
        if (nextGov == Politics.Government.CONSTITUTIONAL_MONARCHY || nextGov == Politics.Government.ABSOLUTE_MONARCHY) {
            if (!office.hasUUID("monarch")) office.putUUID("monarch", leader);
        } else {
            office.remove("monarch");
            office.remove("heir");
        }

        // Update optional election preference & schedule safely
        st.optionalElectionChoice = reform.requestedElectionMode;
        applyElectionSchedule(world, nation.id(), office, nextGov, st);

        // Update compatible default economic/policy rules for incompatible old policies ONLY (preserving compatible custom policies!)
        st.economicModel = targetDef.defaultEconomicModel();
        for (PolicyDomain dom : PolicyDomain.values()) {
            String curOpt = st.activePolicies.get(dom);
            PolicyOption existing = NationalPolicyCatalog.byId(curOpt);
            if (existing == null || !existing.isCompatible(targetDef.id(), nextGov)) {
                st.activePolicies.put(dom, NationalPolicyCatalog.defaultOptionFor(dom, nextGov, targetDef));
            }
        }

        // Sync Parliament constitutional rules cleanly if parliament exists (NEVER deletes seats/laws!)
        var parl = world.parliaments.getByNation(nation.id());
        if (parl != null && parl.constitution != null) {
            parl.constitution.rules.governmentType = nextGov;
            if (nextGov == Politics.Government.PRESIDENTIAL_REPUBLIC) {
                parl.constitution.rules.presidentialVetoEnabled = true;
                parl.constitution.rules.confidenceVoteRequired = false;
                parl.constitution.rules.advisoryOnly = false;
                parl.constitution.rules.electoralSystem = ParliamentModels.ElectoralSystem.PROPORTIONAL_DHONDT;
            } else if (nextGov == Politics.Government.PARLIAMENTARY_REPUBLIC || nextGov == Politics.Government.CONSTITUTIONAL_MONARCHY) {
                parl.constitution.rules.confidenceVoteRequired = true;
                parl.constitution.rules.advisoryOnly = false;
                parl.constitution.rules.electoralSystem = ParliamentModels.ElectoralSystem.PROPORTIONAL_DHONDT;
            } else if (nextGov == Politics.Government.ONE_PARTY_STATE) {
                parl.constitution.rules.electoralSystem = ParliamentModels.ElectoralSystem.SINGLE_PARTY_LIST;
                parl.constitution.rules.coalitionsAllowed = false;
                parl.constitution.rules.advisoryOnly = false;
            } else {
                parl.constitution.rules.electoralSystem = ParliamentModels.ElectoralSystem.APPOINTED_COUNCIL;
                parl.constitution.rules.advisoryOnly = true;
            }
            parl.constitution.version++;
            parl.constitution.archiveRevision(actor != null ? actor : reform.initiatorId,
                    "Political transition to " + targetDef.id() + " (" + nextGov.name() + ")");
            parl.recordHistory("IDEOLOGY", "Completed transition from " + prevIdeo + " to " + targetDef.id() + " (" + nextGov.name() + ")", actor);
            world.parliaments.markLeadershipChanged();
        }

        // Apply bounded stability cost & start historical-day reform cooldown
        st.temporaryStabilityDelta = Math.max(-40.0, st.temporaryStabilityDelta - Math.max(0, reform.stabilityCost));
        st.lastStabilityDecayHistSec = nowHist;
        int cdDays = effectiveReformCooldownDays(targetDef);
        st.reformCooldownUntilHistSec = nowHist + (long) cdDays * HIST_DAY_SEC;

        reform.status = ReformStatus.COMPLETED;
        reform.caretakerActive = false;
        reform.completesAtHistSec = nowHist;
        st.reformHistory.add(reform);
        while (st.reformHistory.size() > 30) st.reformHistory.remove(0);
        st.activeReform = null;

        // Immediately remove obsolete modifiers and recompute cleanly!
        NationalModifierEngine.invalidate(nation.id());
        PoliticalMetricsEngine.computeStability(server, world, nation.id());
        PoliticalMetricsEngine.computeLegitimacy(server, world, nation.id());
        world.politicalDataChanged();

        ChronicleService.onIdeologyChanged(world, nation, prevIdeo, targetDef.id(),
                prevGov != null ? prevGov.name() : "", nextGov.name(), actor != null ? actor : reform.initiatorId);

        if (server != null) {
            Component notice = Component.translatable("hn.ideology.transition_complete",
                    nation.name(), Component.translatable(targetDef.titleKey()));
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                if (world.isPlayerCitizenOfNation(sp.getUUID(), nation.id())) {
                    sp.sendSystemMessage(notice);
                }
            }
        }
    }

    /** Enacts or proposes a validated National Policy change (respecting constitutional rules and LawEffectEngine). */
    public static String enactOrProposePolicy(
            MinecraftServer server,
            WorldRegistry world,
            Nation nation,
            UUID actor,
            boolean isAdmin,
            PolicyDomain domain,
            String optionId
    ) {
        check(domain != null, "Unknown policy domain.");
        PolicyOption opt = NationalPolicyCatalog.byId(optionId);
        check(opt != null && opt.domain() == domain, "Invalid policy option " + optionId + " for " + domain.name() + ".");

        Politics.Government gov = world.politics.government(nation.id());
        String ideo = world.politics.stateIdeology(nation.id());
        if (ideo == null || ideo.isBlank()) ideo = "NON_ALIGNED";
        if (!isAdmin) {
            check(opt.isCompatible(ideo, gov), "Policy " + opt.id() + " is not compatible with " + ideo + " / " + gov + ".");
        }

        // Democratic mandatory election safeguard on electoral & term policies
        if (!isAdmin && ElectionPolicyResolver.isDemocratic(gov)) {
            if (domain == PolicyDomain.ELECTORAL_SYSTEM && ("APPOINTED_COUNCIL".equals(opt.id()) || "SINGLE_PARTY_LIST".equals(opt.id()))) {
                throw new IllegalArgumentException("Democratic governments cannot adopt appointed or single-party electoral systems.");
            }
            if (domain == PolicyDomain.TERM_DURATION) {
                int days = parseTermOptionDays(opt.id());
                ElectionPolicyResolver.enforceDemocraticTermDays(gov, days);
            }
        }

        var parl = world.parliaments.getByNation(nation.id());
        boolean requiresParliament = !isAdmin && parl != null && parl.constitution != null && !parl.constitution.rules.advisoryOnly;

        if (requiresParliament) {
            ParliamentModels.LawEffect ef = new ParliamentModels.LawEffect();
            ef.kind = ParliamentModels.EffectKind.SET_NATIONAL_POLICY;
            ef.ruleKey = domain.name();
            ef.ruleValue = opt.id();
            ef.stringValue = opt.id();
            var bill = ParliamentService.submitBill(
                    world, nation, actor,
                    "Policy Act: " + opt.id().replace('_', ' '),
                    "Enact " + opt.id() + " under " + domain.name(),
                    "National policy reform submitted via Political Dashboard.",
                    domain.constitutional ? ParliamentModels.BillType.CONSTITUTIONAL_AMENDMENT : ParliamentModels.BillType.PUBLIC_BUDGET,
                    ef, false
            );
            return "PROPOSED_BILL:" + bill.billNumber;
        }

        check(isAdmin || GovernmentAuthority.isExecutiveLeader(world, nation, actor)
                || GovernmentAuthority.isPrimeMinister(world, nation.id(), actor),
                "Only the nation leader or Prime Minister may enact national policies directly.");

        applyValidatedPolicyDirect(server, world, nation, domain, opt, actor);
        return "ENACTED:" + opt.id();
    }

    /** Direct server-authoritative policy application (called by LawEffectEngine or executive decree when permitted). */
    public static void applyValidatedPolicyDirect(
            MinecraftServer server,
            WorldRegistry world,
            Nation nation,
            PolicyDomain domain,
            PolicyOption opt,
            UUID actor
    ) {
        NationPoliticalState st = world.politics.politicalState(nation.id());
        String prev = st.activePolicies.put(domain, opt.id());
        if (!opt.id().equals(prev)) {
            st.temporaryStabilityDelta = Math.max(-40.0, st.temporaryStabilityDelta - Math.min(8, opt.stabilityImpactOnChange()));
        }

        // Sync directly with existing HNC systems where applicable!
        var parl = world.parliaments.getByNation(nation.id());
        switch (domain) {
            case ECONOMIC_OWNERSHIP -> st.economicModel = EconomicModel.parse(opt.id(), st.economicModel);
            case CITIZENSHIP_POLICY -> {
                if (parl != null) {
                    try { parl.citizenshipPolicy = ParliamentModels.CitizenshipPolicy.valueOf(opt.id()); } catch (Exception ignored) {}
                }
            }
            case TERM_DURATION -> {
                int days = parseTermOptionDays(opt.id());
                if (parl != null && parl.constitution != null) {
                    parl.constitution.rules.termDays = days;
                }
            }
            case MILITARY_SERVICE_POLICY -> {
                var law = dev.zeorez.historicalnations.military.ServiceLaw.parse(opt.id());
                if (law != null) {
                    dev.zeorez.historicalnations.military.MilitaryService.applyLaw(world, nation.id(), law, actor);
                }
            }
            default -> {}
        }

        NationalModifierEngine.invalidate(nation.id());
        PoliticalMetricsEngine.computeStability(server, world, nation.id());
        PoliticalMetricsEngine.computeLegitimacy(server, world, nation.id());
        world.politicalDataChanged();
    }

    public static void applyDefaultPoliciesFor(NationPoliticalState st, Politics.Government gov, IdeologyDefinition def) {
        for (PolicyDomain dom : PolicyDomain.values()) {
            if (!st.activePolicies.containsKey(dom)) {
                st.activePolicies.put(dom, NationalPolicyCatalog.defaultOptionFor(dom, gov, def));
            }
        }
    }

    public static void applyElectionSchedule(
            WorldRegistry world,
            UUID nationId,
            CompoundTag office,
            Politics.Government gov,
            NationPoliticalState st
    ) {
        ElectionKind kind = ElectionPolicyResolver.primaryKindFor(world, nationId, gov);
        boolean enabled = ElectionPolicyResolver.resolve(world, office.getString("ideology"), gov, kind)
                .isEnabledForNation(st.optionalElectionChoice);
        if (enabled) {
            if (office.getLong("next") <= 0L) {
                int termDays = PoliticsConfig.TERM.get();
                String termOpt = st.activePolicies.get(PolicyDomain.TERM_DURATION);
                if (termOpt != null) termDays = parseTermOptionDays(termOpt);
                office.putLong("next", System.currentTimeMillis() + (long) termDays * 24L * 3_600_000L);
            }
        } else {
            office.putLong("next", 0L);
        }
    }

    public static int parseTermOptionDays(String optId) {
        return switch (optId == null ? "" : optId.toUpperCase(Locale.ROOT)) {
            case "TERM_7_DAYS" -> 7;
            case "TERM_21_DAYS" -> 21;
            case "TERM_30_DAYS" -> 30;
            default -> 14;
        };
    }

    // =========================================================================
    // SERVER TICK: HISTORICAL-DAY TRANSITION PROGRESSION, DRIFT & OVERDUE ELECTIONS
    // =========================================================================

    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 80 != 0) return;
        if (!PoliticsConfig.ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        WorldRegistry world = WorldRegistry.get(server);
        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        boolean calPaused = world.chronicle.calendar().isPaused();

        for (Nation nation : world.nations()) {
            UUID nid = nation.id();
            NationPoliticalState st = world.politics.politicalState(nid);

            // 1. Advance active political reform safely using HNC Historical Calendar!
            if (st.activeReform != null && st.activeReform.isActive()) {
                PoliticalReform r = st.activeReform;
                if (r.status == ReformStatus.DEFERRED_ELECTION && !world.politics.electionActive(nid)) {
                    // Active election concluded safely — now enter approval/transition without losing any ballots!
                    beginTransitionPeriod(world, nation, st, r, nowHist);
                    world.politicalDataChanged();
                } else if (r.status == ReformStatus.AWAITING_REFERENDUM && r.linkedReferendumId != null) {
                    var parl = world.parliaments.getByNation(nid);
                    if (parl != null) {
                        for (var ref : parl.referendums) {
                            if (r.linkedReferendumId.equals(ref.id) && ref.closed) {
                                if (ref.passed) {
                                    beginTransitionPeriod(world, nation, st, r, nowHist);
                                } else {
                                    r.status = ReformStatus.REJECTED;
                                    st.reformHistory.add(r);
                                    st.activeReform = null;
                                }
                                world.politicalDataChanged();
                                break;
                            }
                        }
                    }
                } else if (r.status == ReformStatus.TRANSITIONING && !calPaused) {
                    // Clamp backward administrative date changes safely so timers never lock indefinitely!
                    if (nowHist < r.transitionStartHistSec) {
                        r.transitionStartHistSec = nowHist;
                        r.completesAtHistSec = nowHist + r.transitionDurationHistSec;
                        world.politicalDataChanged();
                    } else if (nowHist >= r.completesAtHistSec) {
                        completeTransitionNow(server, world, nation, st, r, r.initiatorId, nowHist);
                    }
                }
            }

            // 2. Clamp reform cooldown safely if admin moved historical date backwards
            if (st.reformCooldownUntilHistSec != NationPoliticalState.UNSET_HIST_SEC) {
                long maxPossible = nowHist + 730L * HIST_DAY_SEC;
                if (st.reformCooldownUntilHistSec > maxPossible) {
                    st.reformCooldownUntilHistSec = maxPossible;
                }
            }

            // 3. Daily historical drift for NPC popularity & stability recovery (pauses cleanly when calendar paused!)
            if (!calPaused) {
                PoliticalMetricsEngine.tickDailyDrift(server, world, nid, nowHist);
            }
        }
    }
}
