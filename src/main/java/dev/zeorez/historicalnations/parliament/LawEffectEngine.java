package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.Travel;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;

import java.util.*;

/**
 * Whitelisted, strictly validated Law Effect Engine.
 * NEVER executes arbitrary Java, scripts, or commands.
 * Guarantees idempotency, failure isolation (IMPLEMENTATION_FAILED), and precedence-based repeal recomputation.
 */
public final class LawEffectEngine {
    private static final long DIPLOMATIC_AUTH_MS = 72L * 3600_000L;

    private LawEffectEngine() {}

    /** Validates effect parameters at bill submission / pre-enactment time. Throws IllegalArgumentException if invalid. */
    public static void validate(WorldRegistry w, Parliament parl, LawEffect effect) {
        if (effect == null || effect.kind == null) throw new IllegalArgumentException("Missing law effect.");
        UUID nationId = parl.nationId;
        switch (effect.kind) {
            case NONE_ROLEPLAY -> {
                if (!PoliticsConfig.ENABLE_ROLEPLAY_LAWS.get()) {
                    throw new IllegalArgumentException("Declarative roleplay laws are disabled on this server.");
                }
            }
            case SET_IMPORT_TAX -> {
                if (effect.intValue < 0 || effect.intValue > 5000) {
                    throw new IllegalArgumentException("Import tax must be between 0 and 5000 bps (0%–50%).");
                }
            }
            case ADD_EMBARGO, REMOVE_EMBARGO -> {
                if (effect.targetId == null || effect.targetId.equals(nationId) || w.getNationById(effect.targetId).isEmpty()) {
                    throw new IllegalArgumentException("Target nation is invalid or does not exist.");
                }
            }
            case AUTHORIZE_PUBLIC_EXPENDITURE -> {
                if (effect.longValue <= 0) throw new IllegalArgumentException("Budget authorization amount must be positive.");
                if (effect.stringValue == null || effect.stringValue.isBlank() || effect.stringValue.length() > 64) {
                    throw new IllegalArgumentException("Budget category must be 1–64 characters.");
                }
                if (effect.currency != null && !effect.currency.isBlank() && !w.isRegisteredCurrency(effect.currency)) {
                    throw new IllegalArgumentException("Unknown currency code: " + effect.currency);
                }
                if (effect.ruleKey != null && !effect.ruleKey.isBlank()) {
                    try { Ministry.valueOf(effect.ruleKey.toUpperCase(Locale.ROOT)); }
                    catch (Exception ex) { throw new IllegalArgumentException("Unknown ministry: " + effect.ruleKey); }
                }
            }
            case INDUSTRIAL_SUBSIDY -> {
                if (effect.longValue <= 0) throw new IllegalArgumentException("Industrial subsidy amount must be positive.");
                if (effect.currency != null && !effect.currency.isBlank() && !w.isRegisteredCurrency(effect.currency)) {
                    throw new IllegalArgumentException("Unknown currency code: " + effect.currency);
                }
            }
            case SET_CITIZENSHIP_POLICY -> {
                try { CitizenshipPolicy.valueOf(effect.stringValue.toUpperCase(Locale.ROOT)); }
                catch (Exception ex) { throw new IllegalArgumentException("Citizenship policy must be OPEN, INVITE_ONLY, or CLOSED."); }
            }
            case SET_NATION_SPAWN_PRICE -> {
                if (effect.longValue < 0) throw new IllegalArgumentException("National spawn price cannot be negative.");
                if (effect.currency != null && !effect.currency.isBlank() && !w.isRegisteredCurrency(effect.currency)) {
                    throw new IllegalArgumentException("Unknown currency code: " + effect.currency);
                }
            }
            case SET_NATION_SPAWN_ACCESS -> {
                // boolean always valid; wartime travel blocks remain enforced by Travel.inspect
            }
            case UPDATE_ELECTION_RULES -> {
                if (w.politics.electionActive(nationId)) {
                    throw new IllegalArgumentException("Cannot change electoral rules while an election is active.");
                }
                validateRuleMutation(effect.ruleKey, effect.ruleValue, false);
            }
            case APPROVE_WAR_DECLARATION, APPROVE_ALLIANCE, APPROVE_PEACE_TREATY -> {
                if (effect.targetId == null || effect.targetId.equals(nationId) || w.getNationById(effect.targetId).isEmpty()) {
                    throw new IllegalArgumentException("Diplomatic target nation is invalid.");
                }
            }
            case AMEND_CONSTITUTION -> {
                if (!PoliticsConfig.ALLOW_CONSTITUTION_AMENDMENTS.get()) {
                    throw new IllegalArgumentException("Constitutional amendments are disabled on this server.");
                }
                if (w.politics.electionActive(nationId)) {
                    throw new IllegalArgumentException("Cannot amend constitutional rules while an election is active.");
                }
                validateRuleMutation(effect.ruleKey, effect.ruleValue, true);
            }
            case REPEAL_LAW -> {
                EnactedLaw target = effect.targetId != null ? parl.findLaw(effect.targetId) : parl.findLawByNumber(effect.intValue);
                if (target == null || target.repealed) {
                    throw new IllegalArgumentException("Target enacted law does not exist or is already repealed.");
                }
            }
            case SET_MILITARY_SERVICE_LAW -> {
                if (dev.zeorez.historicalnations.military.ServiceLaw.parse(effect.stringValue) == null) {
                    throw new IllegalArgumentException("Unknown military service law.");
                }
            }
            case EXECUTE_IDEOLOGY_REFORM -> {
                if (effect.targetId == null || effect.stringValue == null || effect.stringValue.isBlank()) {
                    throw new IllegalArgumentException("Missing ideology reform target.");
                }
                var def = dev.zeorez.historicalnations.ideology.IdeologyRegistry.getExact(effect.stringValue);
                if (def == null || !dev.zeorez.historicalnations.ideology.IdeologyRegistry.isEnabledForServer(w, def.id())) {
                    throw new IllegalArgumentException("Target ideology is unknown or disabled.");
                }
            }
            case SET_NATIONAL_POLICY -> {
                dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain dom;
                try {
                    dom = dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.valueOf(effect.ruleKey.trim().toUpperCase(Locale.ROOT));
                } catch (Exception ex) {
                    throw new IllegalArgumentException("Unknown national policy domain: " + effect.ruleKey);
                }
                String optId = effect.ruleValue != null && !effect.ruleValue.isBlank() ? effect.ruleValue : effect.stringValue;
                var opt = dev.zeorez.historicalnations.ideology.NationalPolicyCatalog.byId(optId);
                if (opt == null || opt.domain() != dom) {
                    throw new IllegalArgumentException("Invalid policy option " + optId + " for domain " + dom.name());
                }
                Politics.Government gov = w.politics.government(nationId);
                String ideo = w.politics.stateIdeology(nationId);
                if (ideo == null || ideo.isBlank()) ideo = "NON_ALIGNED";
                if (!opt.isCompatible(ideo, gov)) {
                    throw new IllegalArgumentException("Policy " + opt.id() + " is incompatible with " + ideo + " / " + gov);
                }
                if (dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.isDemocratic(gov)) {
                    if (dom == dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.ELECTORAL_SYSTEM
                            && ("APPOINTED_COUNCIL".equals(opt.id()) || "SINGLE_PARTY_LIST".equals(opt.id()))) {
                        throw new IllegalArgumentException("Democratic governments cannot adopt non-democratic electoral systems.");
                    }
                    if (dom == dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.TERM_DURATION) {
                        dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.enforceDemocraticTermDays(
                                gov, dev.zeorez.historicalnations.ideology.PoliticalReformService.parseTermOptionDays(opt.id()));
                    }
                }
            }
        }
    }

    private static void validateRuleMutation(String key, String val, boolean allowFullConstitution) {
        if (key == null || key.isBlank() || val == null) throw new IllegalArgumentException("Rule key and value required.");
        String k = key.strip();
        String v = val.strip();
        switch (k) {
            case "electoralThresholdPercent" -> {
                int n = Integer.parseInt(v);
                if (n < 0 || n > 25) throw new IllegalArgumentException("Threshold must be 0–25%.");
            }
            case "parliamentSeats" -> {
                int n = Integer.parseInt(v);
                if (n < PoliticsConfig.MIN_SEAT_COUNT.get() || n > PoliticsConfig.MAX_SEAT_COUNT.get()) {
                    throw new IllegalArgumentException("Seat count out of server range (" + PoliticsConfig.MIN_SEAT_COUNT.get() + "–" + PoliticsConfig.MAX_SEAT_COUNT.get() + ").");
                }
            }
            case "termDays" -> {
                int n = Integer.parseInt(v);
                if (n < 1 || n > 365) throw new IllegalArgumentException("Term days must be 1–365.");
            }
            case "quorumPercent" -> {
                int n = Integer.parseInt(v);
                if (n < 1 || n > 100) throw new IllegalArgumentException("Quorum must be 1–100%.");
            }
            case "governmentType" -> {
                if (!allowFullConstitution) throw new IllegalArgumentException("Use a Constitutional Amendment to change government type.");
                Politics.Government.valueOf(v.toUpperCase(Locale.ROOT));
            }
            case "presidentialVetoEnabled", "coalitionsAllowed", "confidenceVoteRequired",
                    "referendumRequiredForAmendments", "publicBudgetRequiresParliament", "advisoryOnly" -> {
                if (!allowFullConstitution) throw new IllegalArgumentException("Use a Constitutional Amendment for " + k);
                if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) throw new IllegalArgumentException("Expected true or false.");
            }
            case "vetoWindowHours" -> {
                if (!allowFullConstitution) throw new IllegalArgumentException("Use a Constitutional Amendment for vetoWindowHours.");
                int n = Integer.parseInt(v);
                if (n < 1 || n > 168) throw new IllegalArgumentException("Veto window must be 1–168 hours.");
            }
            case "noConfidenceThresholdPercent" -> {
                if (!allowFullConstitution) throw new IllegalArgumentException("Use a Constitutional Amendment.");
                int n = Integer.parseInt(v);
                if (n < 1 || n > 100) throw new IllegalArgumentException("No-confidence threshold must be 1–100%.");
            }
            case "warAuthority" -> {
                if (!allowFullConstitution) throw new IllegalArgumentException("Use a Constitutional Amendment for warAuthority.");
                WarAuthority.valueOf(v.toUpperCase(Locale.ROOT));
            }
            default -> {
                if (allowFullConstitution && k.startsWith("article:")) {
                    if (v.length() > 512) throw new IllegalArgumentException("Article text exceeds 512 characters.");
                    return;
                }
                throw new IllegalArgumentException("Unsupported constitutional/electoral rule key: " + k);
            }
        }
    }

    /**
     * Executes a passed bill's validated effect idempotently.
     * On any failure (e.g., insufficient treasury balance, missing target, active election lock),
     * marks bill as IMPLEMENTATION_FAILED with the exact error reason and returns null.
     */
    public static EnactedLaw executeAndEnact(WorldRegistry w, Parliament parl, LegislativeBill bill, UUID enactedBy, long now) {
        if (bill.effectExecuted) {
            // Strict idempotency: never double-execute a bill effect!
            for (EnactedLaw l : parl.laws) if (bill.id.equals(l.billId)) return l;
            return null;
        }
        try {
            validate(w, parl, bill.effect);
            UUID nationId = parl.nationId;
            Nation nation = w.getNationById(nationId).orElseThrow(() -> new IllegalArgumentException("Nation no longer exists."));
            LawEffect ef = bill.effect;
            EnactedLaw law = new EnactedLaw();
            law.lawNumber = parl.nextLawNumber++;
            law.billId = bill.id;
            law.nationId = nationId;
            law.title = bill.title;
            law.summary = bill.summary;
            law.body = bill.body;
            law.type = bill.type;
            law.effect = ef.copy();
            law.enactedAt = now;
            law.enactedBy = enactedBy;

            switch (ef.kind) {
                case NONE_ROLEPLAY -> {
                    // Declarative only
                }
                case SET_IMPORT_TAX -> w.setNationTariffByLaw(nationId, ef.intValue);
                case ADD_EMBARGO -> w.setNationEmbargoByLaw(nationId, ef.targetId, true);
                case REMOVE_EMBARGO -> w.setNationEmbargoByLaw(nationId, ef.targetId, false);
                case AUTHORIZE_PUBLIC_EXPENDITURE -> {
                    String cur = (ef.currency == null || ef.currency.isBlank()) ? w.officialNationCurrency(nationId) : w.resolveCurrencyCode(ef.currency);
                    Ministry min = Ministry.FINANCE;
                    if (ef.ruleKey != null && !ef.ruleKey.isBlank()) {
                        min = Ministry.valueOf(ef.ruleKey.toUpperCase(Locale.ROOT));
                    }
                    BudgetAuthorization budget = new BudgetAuthorization();
                    budget.lawId = law.id;
                    budget.nationId = nationId;
                    budget.category = ef.stringValue;
                    budget.currency = cur;
                    budget.authorizedAmount = ef.longValue;
                    budget.spentAmount = 0L;
                    budget.authorizedMinistry = min;
                    budget.createdAt = now;
                    budget.expiresAt = now + 30L * 24L * 3600_000L;
                    budget.active = true;
                    parl.budgets.add(budget);
                }
                case INDUSTRIAL_SUBSIDY -> {
                    String cur = (ef.currency == null || ef.currency.isBlank()) ? w.officialNationCurrency(nationId) : w.resolveCurrencyCode(ef.currency);
                    if (ef.targetId != null) {
                        boolean isTown = w.getTownById(ef.targetId).isPresent();
                        // Strictly checks treasury balance; NEVER mints money!
                        long avail = w.nationTreasuryBalance(nationId, cur);
                        if (avail < ef.longValue) {
                            throw new IllegalArgumentException("Insufficient nation treasury funds (" + avail + " < " + ef.longValue + " " + cur + ").");
                        }
                        w.transferNationBudget(nationId, ef.targetId, isTown, ef.longValue, cur,
                                "law#" + law.lawNumber, "Industrial subsidy: " + bill.title);
                    } else {
                        BudgetAuthorization budget = new BudgetAuthorization();
                        budget.lawId = law.id;
                        budget.nationId = nationId;
                        budget.category = ef.stringValue.isBlank() ? "INDUSTRIAL_SUBSIDY" : ef.stringValue;
                        budget.currency = cur;
                        budget.authorizedAmount = ef.longValue;
                        budget.spentAmount = 0L;
                        budget.authorizedMinistry = Ministry.INDUSTRY;
                        budget.createdAt = now;
                        budget.expiresAt = now + 30L * 24L * 3600_000L;
                        budget.active = true;
                        parl.budgets.add(budget);
                    }
                }
                case SET_CITIZENSHIP_POLICY -> parl.citizenshipPolicy = CitizenshipPolicy.valueOf(ef.stringValue.toUpperCase(Locale.ROOT));
                case SET_NATION_SPAWN_PRICE -> Travel.setNationalPolicyByLaw(w, nationId, null, ef.longValue, ef.currency);
                case SET_NATION_SPAWN_ACCESS -> Travel.setNationalPolicyByLaw(w, nationId, ef.boolValue, null, null);
                case UPDATE_ELECTION_RULES -> {
                    applyRuleMutation(w, nation, parl, ef.ruleKey, ef.ruleValue, enactedBy, "Electoral reform law #" + law.lawNumber);
                }
                case APPROVE_WAR_DECLARATION -> parl.warAuthorizations.put(ef.targetId, now + DIPLOMATIC_AUTH_MS);
                case APPROVE_ALLIANCE -> parl.allianceAuthorizations.put(ef.targetId, now + DIPLOMATIC_AUTH_MS);
                case APPROVE_PEACE_TREATY -> parl.peaceAuthorizations.put(ef.targetId, now + DIPLOMATIC_AUTH_MS);
                case AMEND_CONSTITUTION -> {
                    applyRuleMutation(w, nation, parl, ef.ruleKey, ef.ruleValue, enactedBy, "Constitutional amendment law #" + law.lawNumber + ": " + bill.title);
                }
                case REPEAL_LAW -> {
                    EnactedLaw target = ef.targetId != null ? parl.findLaw(ef.targetId) : parl.findLawByNumber(ef.intValue);
                    if (target == null || target.repealed) throw new IllegalArgumentException("Law not found or already repealed.");
                    target.repealed = true;
                    target.repealedAt = now;
                    target.repealedByBillId = bill.id;
                    LegislativeBill origBill = parl.findBill(target.billId);
                    if (origBill != null) origBill.status = BillStatus.REPEALED;
                    recomputeEffectiveStateAfterRepeal(w, parl, target);
                }
                case SET_MILITARY_SERVICE_LAW -> dev.zeorez.historicalnations.military.MilitaryService.applyLaw(w, nationId,
                        dev.zeorez.historicalnations.military.ServiceLaw.parse(ef.stringValue), enactedBy);
                case EXECUTE_IDEOLOGY_REFORM -> dev.zeorez.historicalnations.ideology.PoliticalReformService.onParliamentReformBillEnacted(
                        w, nation, ef.targetId, enactedBy);
                case SET_NATIONAL_POLICY -> {
                    var dom = dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.valueOf(ef.ruleKey.trim().toUpperCase(Locale.ROOT));
                    String optId = ef.ruleValue != null && !ef.ruleValue.isBlank() ? ef.ruleValue : ef.stringValue;
                    var opt = dev.zeorez.historicalnations.ideology.NationalPolicyCatalog.byId(optId);
                    if (opt == null || opt.domain() != dom) throw new IllegalArgumentException("Invalid national policy option.");
                    dev.zeorez.historicalnations.ideology.PoliticalReformService.applyValidatedPolicyDirect(null, w, nation, dom, opt, enactedBy);
                }
            }

            bill.effectExecuted = true;
            bill.status = BillStatus.ENACTED;
            bill.resolvedAt = now;
            parl.laws.add(law);
            parl.recordHistory("LAW_ENACTED", "Law #" + law.lawNumber + " enacted: " + law.title + " (" + ef.describe() + ")", enactedBy);
            boolean isConst = law.type == BillType.CONSTITUTIONAL_AMENDMENT || ef.kind == EffectKind.AMEND_CONSTITUTION;
            dev.zeorez.historicalnations.chronicle.ChronicleService.onParliamentaryMilestone(
                    w, nation,
                    dev.zeorez.historicalnations.chronicle.ChronicleModels.EventCategory.LEGISLATION,
                    isConst ? dev.zeorez.historicalnations.chronicle.ChronicleModels.EventImportance.MAJOR
                            : dev.zeorez.historicalnations.chronicle.ChronicleModels.EventImportance.NORMAL,
                    (isConst ? "Constitutional Amendment: " : "Law Enacted: ") + law.title,
                    nation.name() + " enacted Law #" + law.lawNumber + " — " + law.title + " (" + ef.describe() + ").",
                    enactedBy, "law:" + law.id, isConst);
            w.parliaments.markChanged();
            return law;
        } catch (Exception ex) {
            bill.status = BillStatus.IMPLEMENTATION_FAILED;
            bill.implementationError = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            bill.resolvedAt = now;
            parl.recordHistory("LAW_FAILED", "Bill #" + bill.billNumber + " implementation failed: " + bill.implementationError, enactedBy);
            w.parliaments.markChanged();
            return null;
        }
    }

    private static void applyRuleMutation(WorldRegistry w, Nation nation, Parliament parl, String key, String val, UUID actor, String summary) {
        if (parl.constitution == null) {
            Politics.Government g = Optional.ofNullable(w.politics.government(nation.id())).orElse(Politics.Government.PARLIAMENTARY_REPUBLIC);
            parl.constitution = NationConstitution.createDefault(nation.id(), nation.name(), g, actor);
        }
        ConstitutionalRules r = parl.constitution.rules;
        String k = key.strip();
        String v = val.strip();
        switch (k) {
            case "electoralThresholdPercent" -> r.electoralThresholdPercent = Integer.parseInt(v);
            case "parliamentSeats" -> r.parliamentSeats = Integer.parseInt(v);
            case "termDays" -> {
                int parsed = Integer.parseInt(v);
                r.termDays = dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.enforceDemocraticTermDays(r.governmentType, parsed);
            }
            case "quorumPercent" -> r.quorumPercent = Integer.parseInt(v);
            case "governmentType" -> {
                Politics.Government ng = Politics.Government.valueOf(v.toUpperCase(Locale.ROOT));
                r.governmentType = ng;
                if (ng == Politics.Government.PRESIDENTIAL_REPUBLIC) {
                    r.presidentialVetoEnabled = true;
                    r.confidenceVoteRequired = false;
                } else if (ng == Politics.Government.PARLIAMENTARY_REPUBLIC || ng == Politics.Government.CONSTITUTIONAL_MONARCHY) {
                    r.confidenceVoteRequired = true;
                    r.advisoryOnly = false;
                }
                w.politics.setGovernmentByAmendment(nation, ng);
            }
            case "presidentialVetoEnabled" -> r.presidentialVetoEnabled = Boolean.parseBoolean(v);
            case "vetoWindowHours" -> r.vetoWindowHours = Integer.parseInt(v);
            case "coalitionsAllowed" -> r.coalitionsAllowed = Boolean.parseBoolean(v);
            case "confidenceVoteRequired" -> r.confidenceVoteRequired = Boolean.parseBoolean(v);
            case "noConfidenceThresholdPercent" -> r.noConfidenceThresholdPercent = Integer.parseInt(v);
            case "referendumRequiredForAmendments" -> r.referendumRequiredForAmendments = Boolean.parseBoolean(v);
            case "warAuthority" -> r.warAuthority = WarAuthority.valueOf(v.toUpperCase(Locale.ROOT));
            case "publicBudgetRequiresParliament" -> r.publicBudgetRequiresParliament = Boolean.parseBoolean(v);
            case "advisoryOnly" -> {
                boolean adv = Boolean.parseBoolean(v);
                if (adv && dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.isDemocratic(r.governmentType)) {
                    throw new IllegalArgumentException("Democratic constitutions cannot downgrade Parliament to advisory-only status.");
                }
                r.advisoryOnly = adv;
            }
            default -> {
                if (k.startsWith("article:")) {
                    String[] parts = k.split(":", 3);
                    int num = Integer.parseInt(parts[1]);
                    String title = parts.length >= 3 ? parts[2] : ("Article " + num);
                    parl.constitution.articles.removeIf(a -> a.number == num);
                    parl.constitution.articles.add(new ConstitutionArticle(num, title, v));
                    parl.constitution.articles.sort(Comparator.comparingInt(a -> a.number));
                }
            }
        }
        parl.constitution.version++;
        parl.constitution.archiveRevision(actor, summary);
        w.parliaments.markLeadershipChanged();
    }

    /**
     * Precedence-safe repeal recomputation:
     * If Law A (tax=10%) was enacted, then Law B (tax=15%) was enacted, and Law A is later repealed,
     * this recomputes the active tariff from the latest remaining active SET_IMPORT_TAX law (Law B = 15%)
     * instead of blindly resetting to 0% or restoring an older value!
     */
    public static void recomputeEffectiveStateAfterRepeal(WorldRegistry w, Parliament parl, EnactedLaw repealedLaw) {
        UUID nationId = parl.nationId;
        EffectKind kind = repealedLaw.effect.kind;
        switch (kind) {
            case SET_IMPORT_TAX -> {
                EnactedLaw latest = findLatestActive(parl, EffectKind.SET_IMPORT_TAX, null);
                int effectiveBps = latest != null ? latest.effect.intValue : 0;
                w.setNationTariffByLaw(nationId, effectiveBps);
            }
            case ADD_EMBARGO, REMOVE_EMBARGO -> {
                UUID target = repealedLaw.effect.targetId;
                if (target != null && w.getNationById(target).isPresent()) {
                    EnactedLaw latest = null;
                    for (EnactedLaw l : parl.laws) {
                        if (!l.repealed && target.equals(l.effect.targetId)
                                && (l.effect.kind == EffectKind.ADD_EMBARGO || l.effect.kind == EffectKind.REMOVE_EMBARGO)) {
                            latest = l;
                        }
                    }
                    boolean embargoed = latest != null && latest.effect.kind == EffectKind.ADD_EMBARGO;
                    w.setNationEmbargoByLaw(nationId, target, embargoed);
                }
            }
            case AUTHORIZE_PUBLIC_EXPENDITURE, INDUSTRIAL_SUBSIDY -> {
                for (BudgetAuthorization b : parl.budgets) {
                    if (repealedLaw.id.equals(b.lawId)) b.active = false;
                }
            }
            case SET_CITIZENSHIP_POLICY -> {
                EnactedLaw latest = findLatestActive(parl, EffectKind.SET_CITIZENSHIP_POLICY, null);
                parl.citizenshipPolicy = latest != null
                        ? CitizenshipPolicy.valueOf(latest.effect.stringValue.toUpperCase(Locale.ROOT))
                        : CitizenshipPolicy.OPEN;
            }
            case SET_NATION_SPAWN_PRICE -> {
                EnactedLaw latest = findLatestActive(parl, EffectKind.SET_NATION_SPAWN_PRICE, null);
                if (latest != null) {
                    Travel.setNationalPolicyByLaw(w, nationId, null, latest.effect.longValue, latest.effect.currency);
                } else {
                    Travel.setNationalPolicyByLaw(w, nationId, null, 0L, null);
                }
            }
            case SET_NATION_SPAWN_ACCESS -> {
                EnactedLaw latest = findLatestActive(parl, EffectKind.SET_NATION_SPAWN_ACCESS, null);
                Travel.setNationalPolicyByLaw(w, nationId, latest != null && latest.effect.boolValue, null, null);
            }
            case APPROVE_WAR_DECLARATION -> {
                if (repealedLaw.effect.targetId != null) parl.warAuthorizations.remove(repealedLaw.effect.targetId);
            }
            case APPROVE_ALLIANCE -> {
                if (repealedLaw.effect.targetId != null) parl.allianceAuthorizations.remove(repealedLaw.effect.targetId);
            }
            case APPROVE_PEACE_TREATY -> {
                if (repealedLaw.effect.targetId != null) parl.peaceAuthorizations.remove(repealedLaw.effect.targetId);
            }
            case SET_MILITARY_SERVICE_LAW -> {
                EnactedLaw latest = findLatestActive(parl, EffectKind.SET_MILITARY_SERVICE_LAW, null);
                var law = latest != null ? dev.zeorez.historicalnations.military.ServiceLaw.parse(latest.effect.stringValue) : null;
                dev.zeorez.historicalnations.military.MilitaryService.applyLaw(w, nationId,
                        law != null ? law : dev.zeorez.historicalnations.military.MilitaryConfig.defaultLaw(), null);
            }
            case SET_NATIONAL_POLICY -> {
                try {
                    var dom = dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.valueOf(
                            repealedLaw.effect.ruleKey.trim().toUpperCase(Locale.ROOT));
                    EnactedLaw latest = null;
                    for (EnactedLaw l : parl.laws) {
                        if (!l.repealed && l.effect.kind == EffectKind.SET_NATIONAL_POLICY
                                && dom.name().equalsIgnoreCase(l.effect.ruleKey)) {
                            latest = l;
                        }
                    }
                    String restoreId = latest != null
                            ? (latest.effect.ruleValue.isBlank() ? latest.effect.stringValue : latest.effect.ruleValue)
                            : dev.zeorez.historicalnations.ideology.NationalPolicyCatalog.defaultOptionFor(
                                    dom, w.politics.government(nationId),
                                    dev.zeorez.historicalnations.ideology.IdeologyRegistry.get(w.politics.stateIdeology(nationId)));
                    var opt = dev.zeorez.historicalnations.ideology.NationalPolicyCatalog.byId(restoreId);
                    var nat = w.getNationById(nationId).orElse(null);
                    if (opt != null && nat != null) {
                        dev.zeorez.historicalnations.ideology.PoliticalReformService.applyValidatedPolicyDirect(null, w, nat, dom, opt, null);
                    }
                } catch (Exception ignored) {}
            }
            default -> {
                // Roleplay, constitutional amendments, and repeal laws do not auto-revert prior state
            }
        }
    }

    private static EnactedLaw findLatestActive(Parliament parl, EffectKind kind, UUID targetId) {
        EnactedLaw latest = null;
        for (EnactedLaw l : parl.laws) {
            if (l.repealed || l.effect.kind != kind) continue;
            if (targetId != null && !targetId.equals(l.effect.targetId)) continue;
            latest = l;
        }
        return latest;
    }
}
