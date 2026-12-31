package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** Pure server-safe data models for Historical Nations Core v13.0.0 Parliament, Constitution & Legislation. */
public final class ParliamentModels {
    private ParliamentModels() {}

    public enum ElectoralSystem {
        PROPORTIONAL_DHONDT, SINGLE_PARTY_LIST, APPOINTED_COUNCIL
    }

    public enum WarAuthority {
        EXECUTIVE_ONLY, PARLIAMENT_REQUIRED, EXECUTIVE_THEN_PARLIAMENT
    }

    public enum VetoExpiryBehavior {
        AUTO_ENACT, POCKET_VETO_EXPIRE
    }

    public enum ParliamentRole {
        MEMBER, SPEAKER, PRIME_MINISTER, MINISTER, OPPOSITION_LEADER
    }

    public enum PartyStatus {
        GOVERNMENT, COALITION_PARTNER, OPPOSITION, INDEPENDENT, UNREPRESENTED
    }

    public enum Ministry {
        PRIME_MINISTER, FOREIGN_AFFAIRS, FINANCE, DEFENCE, INTERIOR, INDUSTRY, TRADE
    }

    public enum CabinetStatus {
        NONE, FORMING, ACTIVE, CARETAKER
    }

    public enum VoteChoice {
        YES, NO, ABSTAIN
    }

    public enum CitizenshipPolicy {
        OPEN, INVITE_ONLY, CLOSED
    }

    public enum BillType {
        TAXATION,
        TRADE_POLICY,
        PUBLIC_BUDGET,
        IMMIGRATION_CITIZENSHIP,
        INDUSTRIAL_DEVELOPMENT,
        FOREIGN_TRAVEL,
        ELECTORAL_REFORM,
        DIPLOMATIC_RESOLUTION,
        CONSTITUTIONAL_AMENDMENT,
        DECLARATIVE_ROLEPLAY,
        MILITARY_SERVICE
    }

    public enum BillStatus {
        DRAFT,
        SUBMITTED,
        UNDER_DISCUSSION,
        VOTING,
        PASSED,
        REJECTED,
        VETOED,
        PENDING_REFERENDUM,
        ENACTED,
        IMPLEMENTATION_FAILED,
        REPEALED,
        EXPIRED;

        public boolean isTerminal() {
            return this == REJECTED || this == ENACTED || this == IMPLEMENTATION_FAILED || this == REPEALED || this == EXPIRED;
        }

        public boolean isActivePipeline() {
            return !isTerminal();
        }
    }

    public enum EffectKind {
        NONE_ROLEPLAY,
        SET_IMPORT_TAX,
        ADD_EMBARGO,
        REMOVE_EMBARGO,
        AUTHORIZE_PUBLIC_EXPENDITURE,
        INDUSTRIAL_SUBSIDY,
        SET_CITIZENSHIP_POLICY,
        SET_NATION_SPAWN_PRICE,
        SET_NATION_SPAWN_ACCESS,
        UPDATE_ELECTION_RULES,
        APPROVE_WAR_DECLARATION,
        APPROVE_ALLIANCE,
        APPROVE_PEACE_TREATY,
        AMEND_CONSTITUTION,
        REPEAL_LAW,
        SET_MILITARY_SERVICE_LAW,
        EXECUTE_IDEOLOGY_REFORM,
        SET_NATIONAL_POLICY
    }

    public static final class LawEffect {
        public EffectKind kind = EffectKind.NONE_ROLEPLAY;
        public int intValue = 0;
        public long longValue = 0L;
        public boolean boolValue = false;
        public String stringValue = "";
        public UUID targetId = null;
        public String currency = "";
        public String ruleKey = "";
        public String ruleValue = "";

        public LawEffect copy() {
            LawEffect c = new LawEffect();
            c.kind = kind;
            c.intValue = intValue;
            c.longValue = longValue;
            c.boolValue = boolValue;
            c.stringValue = stringValue;
            c.targetId = targetId;
            c.currency = currency;
            c.ruleKey = ruleKey;
            c.ruleValue = ruleValue;
            return c;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Kind", kind.name());
            t.putInt("Int", intValue);
            t.putLong("Long", longValue);
            t.putBoolean("Bool", boolValue);
            t.putString("Str", stringValue == null ? "" : stringValue);
            if (targetId != null) t.putUUID("Target", targetId);
            t.putString("Currency", currency == null ? "" : currency);
            t.putString("RuleKey", ruleKey == null ? "" : ruleKey);
            t.putString("RuleValue", ruleValue == null ? "" : ruleValue);
            return t;
        }

        public static LawEffect load(CompoundTag t) {
            LawEffect e = new LawEffect();
            try { e.kind = EffectKind.valueOf(t.getString("Kind")); } catch (Exception ignored) { e.kind = EffectKind.NONE_ROLEPLAY; }
            e.intValue = t.getInt("Int");
            e.longValue = t.getLong("Long");
            e.boolValue = t.getBoolean("Bool");
            e.stringValue = t.getString("Str");
            if (t.hasUUID("Target")) e.targetId = t.getUUID("Target");
            e.currency = t.getString("Currency");
            e.ruleKey = t.getString("RuleKey");
            e.ruleValue = t.getString("RuleValue");
            return e;
        }

        public String describe() {
            return switch (kind) {
                case NONE_ROLEPLAY -> "ROLEPLAY LAW — NO AUTOMATIC GAMEPLAY EFFECT";
                case SET_IMPORT_TAX -> String.format(Locale.ROOT, "Set National Import Tariff to %.2f%% (%d bps)", intValue / 100.0, intValue);
                case ADD_EMBARGO -> "Impose Trade Embargo on " + (stringValue.isBlank() ? String.valueOf(targetId) : stringValue);
                case REMOVE_EMBARGO -> "Lift Trade Embargo on " + (stringValue.isBlank() ? String.valueOf(targetId) : stringValue);
                case AUTHORIZE_PUBLIC_EXPENDITURE -> "Authorize Public Budget [" + stringValue + "] up to " + longValue + " " + currency + " (Ministry: " + ruleKey + ")";
                case INDUSTRIAL_SUBSIDY -> "Industrial Development Subsidy: " + longValue + " " + currency + " -> " + (stringValue.isBlank() ? "State Industry" : stringValue);
                case SET_CITIZENSHIP_POLICY -> "Set Citizenship Policy to " + stringValue;
                case SET_NATION_SPAWN_PRICE -> "Set National Spawn Fee to " + longValue + " " + currency;
                case SET_NATION_SPAWN_ACCESS -> "Set National Spawn Access: " + (boolValue ? "OPEN" : "CLOSED");
                case UPDATE_ELECTION_RULES -> "Electoral Reform (" + ruleKey + " = " + ruleValue + ") for future elections";
                case APPROVE_WAR_DECLARATION -> "Parliamentary War Authorization against " + (stringValue.isBlank() ? String.valueOf(targetId) : stringValue);
                case APPROVE_ALLIANCE -> "Parliamentary Alliance Ratification with " + (stringValue.isBlank() ? String.valueOf(targetId) : stringValue);
                case APPROVE_PEACE_TREATY -> "Parliamentary Peace Treaty Approval with " + (stringValue.isBlank() ? String.valueOf(targetId) : stringValue);
                case AMEND_CONSTITUTION -> "Constitutional Amendment (" + ruleKey + " = " + ruleValue + ")";
                case REPEAL_LAW -> "Repeal Enacted Law #" + intValue + (stringValue.isBlank() ? "" : " (" + stringValue + ")");
                case SET_MILITARY_SERVICE_LAW -> "Set Military Service Law to " + stringValue;
                case EXECUTE_IDEOLOGY_REFORM -> "Constitutional Ideology Reform: " + stringValue + (ruleKey.isBlank() ? "" : " (" + ruleKey + ")");
                case SET_NATIONAL_POLICY -> "Enact National Policy [" + ruleKey + "] = " + (ruleValue.isBlank() ? stringValue : ruleValue);
            };
        }
    }

    public static final class ConstitutionalRules {
        public Politics.Government governmentType = Politics.Government.PARLIAMENTARY_REPUBLIC;
        public int parliamentSeats = 7;
        public int termDays = 14;
        public ElectoralSystem electoralSystem = ElectoralSystem.PROPORTIONAL_DHONDT;
        public int electoralThresholdPercent = 0;
        public int quorumPercent = 50;
        public int ordinaryMajorityNum = 1;
        public int ordinaryMajorityDen = 2; // strictly greater than num/den unless >= required
        public int amendmentMajorityNum = 2;
        public int amendmentMajorityDen = 3;
        public boolean presidentialVetoEnabled = false;
        public int vetoWindowHours = 12;
        public int vetoOverrideNum = 2;
        public int vetoOverrideDen = 3;
        public VetoExpiryBehavior vetoExpiryBehavior = VetoExpiryBehavior.AUTO_ENACT;
        public boolean coalitionsAllowed = true;
        public boolean confidenceVoteRequired = true;
        public int noConfidenceThresholdPercent = 20;
        public boolean referendumRequiredForAmendments = false;
        public WarAuthority warAuthority = WarAuthority.PARLIAMENT_REQUIRED;
        public boolean publicBudgetRequiresParliament = true;
        public boolean advisoryOnly = false;
        public boolean royalAssentAdvisory = false;

        public ConstitutionalRules copy() {
            ConstitutionalRules c = new ConstitutionalRules();
            c.governmentType = governmentType;
            c.parliamentSeats = parliamentSeats;
            c.termDays = termDays;
            c.electoralSystem = electoralSystem;
            c.electoralThresholdPercent = electoralThresholdPercent;
            c.quorumPercent = quorumPercent;
            c.ordinaryMajorityNum = ordinaryMajorityNum;
            c.ordinaryMajorityDen = ordinaryMajorityDen;
            c.amendmentMajorityNum = amendmentMajorityNum;
            c.amendmentMajorityDen = amendmentMajorityDen;
            c.presidentialVetoEnabled = presidentialVetoEnabled;
            c.vetoWindowHours = vetoWindowHours;
            c.vetoOverrideNum = vetoOverrideNum;
            c.vetoOverrideDen = vetoOverrideDen;
            c.vetoExpiryBehavior = vetoExpiryBehavior;
            c.coalitionsAllowed = coalitionsAllowed;
            c.confidenceVoteRequired = confidenceVoteRequired;
            c.noConfidenceThresholdPercent = noConfidenceThresholdPercent;
            c.referendumRequiredForAmendments = referendumRequiredForAmendments;
            c.warAuthority = warAuthority;
            c.publicBudgetRequiresParliament = publicBudgetRequiresParliament;
            c.advisoryOnly = advisoryOnly;
            c.royalAssentAdvisory = royalAssentAdvisory;
            return c;
        }

        public static ConstitutionalRules forGovernment(Politics.Government gov) {
            ConstitutionalRules r = new ConstitutionalRules();
            r.governmentType = gov;
            r.parliamentSeats = PoliticsConfig.DEFAULT_SEAT_COUNT.get();
            r.termDays = PoliticsConfig.PARLIAMENT_TERM_DAYS.get();
            r.electoralThresholdPercent = PoliticsConfig.DEFAULT_THRESHOLD_PERCENT.get();
            r.quorumPercent = PoliticsConfig.DEFAULT_QUORUM_PERCENT.get();
            r.amendmentMajorityNum = PoliticsConfig.CONSTITUTIONAL_MAJORITY_NUM.get();
            r.amendmentMajorityDen = PoliticsConfig.CONSTITUTIONAL_MAJORITY_DEN.get();
            r.vetoWindowHours = PoliticsConfig.VETO_WINDOW_HOURS.get();
            r.vetoOverrideNum = PoliticsConfig.VETO_OVERRIDE_NUM.get();
            r.vetoOverrideDen = PoliticsConfig.VETO_OVERRIDE_DEN.get();
            r.coalitionsAllowed = PoliticsConfig.ALLOW_COALITIONS.get();
            r.noConfidenceThresholdPercent = PoliticsConfig.NO_CONFIDENCE_THRESHOLD_PERCENT.get();
            r.referendumRequiredForAmendments = PoliticsConfig.REQUIRE_REFERENDUM_FOR_AMENDMENTS.get();

            switch (gov) {
                case PRESIDENTIAL_REPUBLIC -> {
                    r.electoralSystem = ElectoralSystem.PROPORTIONAL_DHONDT;
                    r.presidentialVetoEnabled = true;
                    r.confidenceVoteRequired = false;
                    r.warAuthority = WarAuthority.EXECUTIVE_THEN_PARLIAMENT;
                    r.advisoryOnly = false;
                }
                case PARLIAMENTARY_REPUBLIC -> {
                    r.electoralSystem = ElectoralSystem.PROPORTIONAL_DHONDT;
                    r.presidentialVetoEnabled = false;
                    r.confidenceVoteRequired = true;
                    r.warAuthority = WarAuthority.PARLIAMENT_REQUIRED;
                    r.advisoryOnly = false;
                }
                case CONSTITUTIONAL_MONARCHY -> {
                    r.electoralSystem = ElectoralSystem.PROPORTIONAL_DHONDT;
                    r.presidentialVetoEnabled = false;
                    r.royalAssentAdvisory = true;
                    r.confidenceVoteRequired = true;
                    r.warAuthority = WarAuthority.PARLIAMENT_REQUIRED;
                    r.advisoryOnly = false;
                }
                case ABSOLUTE_MONARCHY -> {
                    r.electoralSystem = ElectoralSystem.APPOINTED_COUNCIL;
                    r.presidentialVetoEnabled = true;
                    r.coalitionsAllowed = false;
                    r.confidenceVoteRequired = false;
                    r.warAuthority = WarAuthority.EXECUTIVE_ONLY;
                    r.publicBudgetRequiresParliament = false;
                    r.advisoryOnly = true;
                }
                case ONE_PARTY_STATE -> {
                    r.electoralSystem = ElectoralSystem.SINGLE_PARTY_LIST;
                    r.presidentialVetoEnabled = true;
                    r.coalitionsAllowed = false;
                    r.confidenceVoteRequired = false;
                    r.warAuthority = WarAuthority.EXECUTIVE_ONLY;
                    r.advisoryOnly = false;
                }
                case MILITARY_GOVERNMENT -> {
                    r.electoralSystem = ElectoralSystem.APPOINTED_COUNCIL;
                    r.presidentialVetoEnabled = true;
                    r.coalitionsAllowed = false;
                    r.confidenceVoteRequired = false;
                    r.warAuthority = WarAuthority.EXECUTIVE_ONLY;
                    r.publicBudgetRequiresParliament = false;
                    r.advisoryOnly = true;
                }
            }
            return r;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Gov", governmentType.name());
            t.putInt("Seats", parliamentSeats);
            t.putInt("TermDays", termDays);
            t.putString("Electoral", electoralSystem.name());
            t.putInt("Threshold", electoralThresholdPercent);
            t.putInt("Quorum", quorumPercent);
            t.putInt("OrdNum", ordinaryMajorityNum);
            t.putInt("OrdDen", ordinaryMajorityDen);
            t.putInt("AmdNum", amendmentMajorityNum);
            t.putInt("AmdDen", amendmentMajorityDen);
            t.putBoolean("Veto", presidentialVetoEnabled);
            t.putInt("VetoHours", vetoWindowHours);
            t.putInt("VetoOvNum", vetoOverrideNum);
            t.putInt("VetoOvDen", vetoOverrideDen);
            t.putString("VetoExp", vetoExpiryBehavior.name());
            t.putBoolean("Coalitions", coalitionsAllowed);
            t.putBoolean("ConfReq", confidenceVoteRequired);
            t.putInt("NoConfPct", noConfidenceThresholdPercent);
            t.putBoolean("RefAmd", referendumRequiredForAmendments);
            t.putString("WarAuth", warAuthority.name());
            t.putBoolean("BudgetParl", publicBudgetRequiresParliament);
            t.putBoolean("Advisory", advisoryOnly);
            t.putBoolean("RoyalAssent", royalAssentAdvisory);
            return t;
        }

        public static ConstitutionalRules load(CompoundTag t) {
            ConstitutionalRules r = new ConstitutionalRules();
            try { r.governmentType = Politics.Government.valueOf(t.getString("Gov")); } catch (Exception ignored) {}
            r.parliamentSeats = Math.max(3, Math.min(100, t.getInt("Seats")));
            r.termDays = Math.max(1, t.getInt("TermDays"));
            try { r.electoralSystem = ElectoralSystem.valueOf(t.getString("Electoral")); } catch (Exception ignored) {}
            r.electoralThresholdPercent = Math.max(0, Math.min(25, t.getInt("Threshold")));
            r.quorumPercent = Math.max(1, Math.min(100, t.getInt("Quorum")));
            r.ordinaryMajorityNum = Math.max(1, t.getInt("OrdNum"));
            r.ordinaryMajorityDen = Math.max(1, t.getInt("OrdDen"));
            r.amendmentMajorityNum = Math.max(1, t.getInt("AmdNum"));
            r.amendmentMajorityDen = Math.max(1, t.getInt("AmdDen"));
            r.presidentialVetoEnabled = t.getBoolean("Veto");
            r.vetoWindowHours = Math.max(1, t.getInt("VetoHours"));
            r.vetoOverrideNum = Math.max(1, t.getInt("VetoOvNum"));
            r.vetoOverrideDen = Math.max(1, t.getInt("VetoOvDen"));
            try { r.vetoExpiryBehavior = VetoExpiryBehavior.valueOf(t.getString("VetoExp")); } catch (Exception ignored) {}
            r.coalitionsAllowed = t.getBoolean("Coalitions");
            r.confidenceVoteRequired = t.getBoolean("ConfReq");
            r.noConfidenceThresholdPercent = Math.max(1, Math.min(100, t.getInt("NoConfPct")));
            r.referendumRequiredForAmendments = t.getBoolean("RefAmd");
            try { r.warAuthority = WarAuthority.valueOf(t.getString("WarAuth")); } catch (Exception ignored) {}
            r.publicBudgetRequiresParliament = t.getBoolean("BudgetParl");
            r.advisoryOnly = t.getBoolean("Advisory");
            r.royalAssentAdvisory = t.getBoolean("RoyalAssent");
            return r;
        }
    }

    public static final class ConstitutionArticle {
        public int number;
        public String title;
        public String body;

        public ConstitutionArticle(int number, String title, String body) {
            this.number = number;
            this.title = title;
            this.body = body;
        }

        public ConstitutionArticle copy() { return new ConstitutionArticle(number, title, body); }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("Num", number);
            t.putString("Title", title);
            t.putString("Body", body);
            return t;
        }

        public static ConstitutionArticle load(CompoundTag t) {
            return new ConstitutionArticle(t.getInt("Num"), t.getString("Title"), t.getString("Body"));
        }
    }

    public static final class ConstitutionRevision {
        public int version;
        public long enactedAt;
        public UUID amendedBy;
        public String summary;
        public ConstitutionalRules rulesSnapshot;
        public List<ConstitutionArticle> articlesSnapshot = new ArrayList<>();

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("Ver", version);
            t.putLong("At", enactedAt);
            if (amendedBy != null) t.putUUID("By", amendedBy);
            t.putString("Summary", summary == null ? "" : summary);
            t.put("Rules", rulesSnapshot.save());
            ListTag list = new ListTag();
            for (ConstitutionArticle a : articlesSnapshot) list.add(a.save());
            t.put("Articles", list);
            return t;
        }

        public static ConstitutionRevision load(CompoundTag t) {
            ConstitutionRevision rev = new ConstitutionRevision();
            rev.version = t.getInt("Ver");
            rev.enactedAt = t.getLong("At");
            if (t.hasUUID("By")) rev.amendedBy = t.getUUID("By");
            rev.summary = t.getString("Summary");
            rev.rulesSnapshot = ConstitutionalRules.load(t.getCompound("Rules"));
            for (Tag tag : t.getList("Articles", Tag.TAG_COMPOUND)) {
                rev.articlesSnapshot.add(ConstitutionArticle.load((CompoundTag) tag));
            }
            return rev;
        }
    }

    public static final class NationConstitution {
        public UUID nationId;
        public int version = 1;
        public String title = "National Constitution";
        public ConstitutionalRules rules = new ConstitutionalRules();
        public List<ConstitutionArticle> articles = new ArrayList<>();
        public List<ConstitutionRevision> revisions = new ArrayList<>();

        public static NationConstitution createDefault(UUID nationId, String nationName, Politics.Government gov, UUID founder) {
            NationConstitution c = new NationConstitution();
            c.nationId = nationId;
            c.version = 1;
            c.title = "Constitution of " + nationName;
            c.rules = ConstitutionalRules.forGovernment(gov);
            c.articles.add(new ConstitutionArticle(1, "Sovereignty & Form of Government",
                    nationName + " is governed as a " + gov.name().replace('_', ' ') + " under the authority of this Constitution."));
            c.articles.add(new ConstitutionArticle(2, "The Legislature",
                    "Legislative authority rests with the National Parliament of " + c.rules.parliamentSeats + " seats elected by citizens."));
            c.articles.add(new ConstitutionArticle(3, "Executive & Ministries",
                    "Executive ministries act within constitutional mandates and statutory budgets without infringing citizen property."));
            c.articles.add(new ConstitutionArticle(4, "Constitutional Amendments",
                    "Amendments require a " + c.rules.amendmentMajorityNum + "/" + c.rules.amendmentMajorityDen + " legislative supermajority."));
            c.archiveRevision(founder, "Initial constitutional enactment");
            return c;
        }

        public void archiveRevision(UUID actor, String summary) {
            ConstitutionRevision rev = new ConstitutionRevision();
            rev.version = version;
            rev.enactedAt = System.currentTimeMillis();
            rev.amendedBy = actor;
            rev.summary = summary;
            rev.rulesSnapshot = rules.copy();
            for (ConstitutionArticle a : articles) rev.articlesSnapshot.add(a.copy());
            revisions.add(rev);
            if (revisions.size() > 50) revisions.remove(0);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Nation", nationId);
            t.putInt("Ver", version);
            t.putString("Title", title);
            t.put("Rules", rules.save());
            ListTag al = new ListTag();
            for (ConstitutionArticle a : articles) al.add(a.save());
            t.put("Articles", al);
            ListTag rl = new ListTag();
            for (ConstitutionRevision r : revisions) rl.add(r.save());
            t.put("Revisions", rl);
            return t;
        }

        public static NationConstitution load(CompoundTag t) {
            NationConstitution c = new NationConstitution();
            if (t.hasUUID("Nation")) c.nationId = t.getUUID("Nation");
            c.version = Math.max(1, t.getInt("Ver"));
            c.title = t.getString("Title");
            c.rules = ConstitutionalRules.load(t.getCompound("Rules"));
            for (Tag tag : t.getList("Articles", Tag.TAG_COMPOUND)) c.articles.add(ConstitutionArticle.load((CompoundTag) tag));
            for (Tag tag : t.getList("Revisions", Tag.TAG_COMPOUND)) c.revisions.add(ConstitutionRevision.load((CompoundTag) tag));
            return c;
        }
    }

    public static final class Seat {
        public int seatIndex;
        public UUID seatId = UUID.randomUUID();
        public UUID holderId = null;
        public String holderNameSnapshot = "";
        public String partyId = "";
        public UUID electionId = null;
        public long seatedAt = 0L;
        public int termId = 1;
        public ParliamentRole role = ParliamentRole.MEMBER;
        public int votesCast = 0;
        public int votesYes = 0;
        public int votesNo = 0;
        public int votesAbstain = 0;

        public boolean isVacant() { return holderId == null; }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("Idx", seatIndex);
            t.putUUID("SeatId", seatId);
            if (holderId != null) t.putUUID("Holder", holderId);
            t.putString("HolderName", holderNameSnapshot == null ? "" : holderNameSnapshot);
            t.putString("Party", partyId == null ? "" : partyId);
            if (electionId != null) t.putUUID("Election", electionId);
            t.putLong("SeatedAt", seatedAt);
            t.putInt("Term", termId);
            t.putString("Role", role.name());
            t.putInt("VCast", votesCast);
            t.putInt("VYes", votesYes);
            t.putInt("VNo", votesNo);
            t.putInt("VAbs", votesAbstain);
            return t;
        }

        public static Seat load(CompoundTag t) {
            Seat s = new Seat();
            s.seatIndex = t.getInt("Idx");
            s.seatId = t.hasUUID("SeatId") ? t.getUUID("SeatId") : UUID.randomUUID();
            if (t.hasUUID("Holder")) s.holderId = t.getUUID("Holder");
            s.holderNameSnapshot = t.getString("HolderName");
            s.partyId = t.getString("Party");
            if (t.hasUUID("Election")) s.electionId = t.getUUID("Election");
            s.seatedAt = t.getLong("SeatedAt");
            s.termId = t.getInt("Term");
            try { s.role = ParliamentRole.valueOf(t.getString("Role")); } catch (Exception ignored) { s.role = ParliamentRole.MEMBER; }
            s.votesCast = t.getInt("VCast");
            s.votesYes = t.getInt("VYes");
            s.votesNo = t.getInt("VNo");
            s.votesAbstain = t.getInt("VAbs");
            return s;
        }
    }

    public static final class VoteSession {
        public UUID id = UUID.randomUUID();
        public String kind = "BILL"; // BILL, VETO_OVERRIDE, CONFIDENCE, NO_CONFIDENCE
        public UUID subjectId = null;
        public long startedAt = 0L;
        public long endsAt = 0L;
        public boolean secret = false;
        public int totalSeatsSnapshot = 0;
        public int filledSeatsSnapshot = 0;
        public int quorumPercentSnapshot = 50;
        public int majorityNumSnapshot = 1;
        public int majorityDenSnapshot = 2;
        public boolean requiresConstitutionalBase = false; // true = fraction of total seats (e.g. 2/3 of seats); false = YES > NO (or fraction of yes+no)
        public final Map<UUID, VoteChoice> ballots = new LinkedHashMap<>();
        public boolean closed = false;
        public boolean passed = false;
        public String summary = "";

        public int yesCount() { return (int) ballots.values().stream().filter(v -> v == VoteChoice.YES).count(); }
        public int noCount() { return (int) ballots.values().stream().filter(v -> v == VoteChoice.NO).count(); }
        public int abstainCount() { return (int) ballots.values().stream().filter(v -> v == VoteChoice.ABSTAIN).count(); }
        public int totalCast() { return ballots.size(); }

        /** Exact integer quorum check: cast * 100 >= quorumPercent * filledSeats (and filledSeats > 0). */
        public boolean quorumMet() {
            int base = Math.max(1, filledSeatsSnapshot);
            return (long) totalCast() * 100L >= (long) quorumPercentSnapshot * (long) base;
        }

        /** Exact integer majority check without floating-point drift. */
        public boolean majorityMet() {
            int yes = yesCount();
            int no = noCount();
            if (yes <= 0) return false;
            if (requiresConstitutionalBase) {
                int seatBase = Math.max(1, totalSeatsSnapshot);
                return (long) yes * (long) majorityDenSnapshot >= (long) majorityNumSnapshot * (long) seatBase;
            }
            if (majorityNumSnapshot == 1 && majorityDenSnapshot == 2) {
                return yes > no; // Ties always fail
            }
            int decisive = yes + no;
            if (decisive <= 0) return false;
            return (long) yes * (long) majorityDenSnapshot >= (long) majorityNumSnapshot * (long) decisive && yes > no;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putString("Kind", kind);
            if (subjectId != null) t.putUUID("Subj", subjectId);
            t.putLong("Start", startedAt);
            t.putLong("End", endsAt);
            t.putBoolean("Secret", secret);
            t.putInt("TotalSeats", totalSeatsSnapshot);
            t.putInt("FilledSeats", filledSeatsSnapshot);
            t.putInt("Quorum", quorumPercentSnapshot);
            t.putInt("MajNum", majorityNumSnapshot);
            t.putInt("MajDen", majorityDenSnapshot);
            t.putBoolean("ConstBase", requiresConstitutionalBase);
            CompoundTag b = new CompoundTag();
            ballots.forEach((k, v) -> b.putString(k.toString(), v.name()));
            t.put("Ballots", b);
            t.putBoolean("Closed", closed);
            t.putBoolean("Passed", passed);
            t.putString("Summary", summary == null ? "" : summary);
            return t;
        }

        public static VoteSession load(CompoundTag t) {
            VoteSession v = new VoteSession();
            if (t.hasUUID("Id")) v.id = t.getUUID("Id");
            v.kind = t.getString("Kind");
            if (t.hasUUID("Subj")) v.subjectId = t.getUUID("Subj");
            v.startedAt = t.getLong("Start");
            v.endsAt = t.getLong("End");
            v.secret = t.getBoolean("Secret");
            v.totalSeatsSnapshot = t.getInt("TotalSeats");
            v.filledSeatsSnapshot = t.getInt("FilledSeats");
            v.quorumPercentSnapshot = t.getInt("Quorum");
            v.majorityNumSnapshot = Math.max(1, t.getInt("MajNum"));
            v.majorityDenSnapshot = Math.max(1, t.getInt("MajDen"));
            v.requiresConstitutionalBase = t.getBoolean("ConstBase");
            CompoundTag b = t.getCompound("Ballots");
            for (String k : b.getAllKeys()) {
                try { v.ballots.put(UUID.fromString(k), VoteChoice.valueOf(b.getString(k))); } catch (Exception ignored) {}
            }
            v.closed = t.getBoolean("Closed");
            v.passed = t.getBoolean("Passed");
            v.summary = t.getString("Summary");
            return v;
        }
    }

    public static final class Cabinet {
        public UUID id = UUID.randomUUID();
        public CabinetStatus status = CabinetStatus.NONE;
        public UUID primeMinisterId = null;
        public String rulingPartyId = "";
        public final List<String> coalitionPartyIds = new ArrayList<>();
        public final Map<Ministry, UUID> ministers = new EnumMap<>(Ministry.class);
        public String program = "";
        public long formedAt = 0L;
        public boolean confidenceGranted = false;
        public VoteSession confidenceVote = null;
        public VoteSession noConfidenceVote = null;
        public long lastNoConfidenceAt = 0L;
        public final Set<UUID> noConfidenceSponsors = new LinkedHashSet<>();

        public boolean isActiveOrCaretaker() {
            return status == CabinetStatus.ACTIVE || status == CabinetStatus.CARETAKER;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putString("Status", status.name());
            if (primeMinisterId != null) t.putUUID("PM", primeMinisterId);
            t.putString("Ruling", rulingPartyId == null ? "" : rulingPartyId);
            ListTag cp = new ListTag();
            for (String p : coalitionPartyIds) cp.add(StringTag.valueOf(p));
            t.put("Coalition", cp);
            CompoundTag m = new CompoundTag();
            ministers.forEach((k, v) -> { if (v != null) m.putUUID(k.name(), v); });
            t.put("Ministers", m);
            t.putString("Program", program == null ? "" : program);
            t.putLong("FormedAt", formedAt);
            t.putBoolean("ConfGranted", confidenceGranted);
            if (confidenceVote != null) t.put("ConfVote", confidenceVote.save());
            if (noConfidenceVote != null) t.put("NoConfVote", noConfidenceVote.save());
            t.putLong("LastNoConf", lastNoConfidenceAt);
            ListTag sp = new ListTag();
            for (UUID u : noConfidenceSponsors) sp.add(StringTag.valueOf(u.toString()));
            t.put("NoConfSponsors", sp);
            return t;
        }

        public static Cabinet load(CompoundTag t) {
            Cabinet c = new Cabinet();
            if (t.hasUUID("Id")) c.id = t.getUUID("Id");
            try { c.status = CabinetStatus.valueOf(t.getString("Status")); } catch (Exception ignored) { c.status = CabinetStatus.NONE; }
            if (t.hasUUID("PM")) c.primeMinisterId = t.getUUID("PM");
            c.rulingPartyId = t.getString("Ruling");
            for (Tag tag : t.getList("Coalition", Tag.TAG_STRING)) c.coalitionPartyIds.add(tag.getAsString());
            CompoundTag m = t.getCompound("Ministers");
            for (String k : m.getAllKeys()) {
                try { if (m.hasUUID(k)) c.ministers.put(Ministry.valueOf(k), m.getUUID(k)); } catch (Exception ignored) {}
            }
            c.program = t.getString("Program");
            c.formedAt = t.getLong("FormedAt");
            c.confidenceGranted = t.getBoolean("ConfGranted");
            if (t.contains("ConfVote", Tag.TAG_COMPOUND)) c.confidenceVote = VoteSession.load(t.getCompound("ConfVote"));
            if (t.contains("NoConfVote", Tag.TAG_COMPOUND)) c.noConfidenceVote = VoteSession.load(t.getCompound("NoConfVote"));
            c.lastNoConfidenceAt = t.getLong("LastNoConf");
            for (Tag tag : t.getList("NoConfSponsors", Tag.TAG_STRING)) {
                try { c.noConfidenceSponsors.add(UUID.fromString(tag.getAsString())); } catch (Exception ignored) {}
            }
            return c;
        }
    }

    public static final class CoalitionProposal {
        public UUID id = UUID.randomUUID();
        public UUID proposerId;
        public String proposerPartyId = "";
        public UUID primeMinisterId;
        public final List<String> partnerPartyIds = new ArrayList<>();
        public final Map<String, Boolean> partnerApprovals = new LinkedHashMap<>();
        public final Map<Ministry, UUID> proposedMinisters = new EnumMap<>(Ministry.class);
        public String program = "";
        public long createdAt;
        public long expiresAt;
        public boolean active = true;

        public boolean allPartnersApproved() {
            if (partnerPartyIds.isEmpty()) return false;
            for (String pid : partnerPartyIds) {
                if (!Boolean.TRUE.equals(partnerApprovals.get(pid))) return false;
            }
            return true;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            if (proposerId != null) t.putUUID("Proposer", proposerId);
            t.putString("ProposerParty", proposerPartyId == null ? "" : proposerPartyId);
            if (primeMinisterId != null) t.putUUID("PM", primeMinisterId);
            ListTag pp = new ListTag();
            for (String s : partnerPartyIds) pp.add(StringTag.valueOf(s));
            t.put("Partners", pp);
            CompoundTag app = new CompoundTag();
            partnerApprovals.forEach(app::putBoolean);
            t.put("Approvals", app);
            CompoundTag m = new CompoundTag();
            proposedMinisters.forEach((k, v) -> { if (v != null) m.putUUID(k.name(), v); });
            t.put("Ministers", m);
            t.putString("Program", program == null ? "" : program);
            t.putLong("Created", createdAt);
            t.putLong("Expires", expiresAt);
            t.putBoolean("Active", active);
            return t;
        }

        public static CoalitionProposal load(CompoundTag t) {
            CoalitionProposal p = new CoalitionProposal();
            if (t.hasUUID("Id")) p.id = t.getUUID("Id");
            if (t.hasUUID("Proposer")) p.proposerId = t.getUUID("Proposer");
            p.proposerPartyId = t.getString("ProposerParty");
            if (t.hasUUID("PM")) p.primeMinisterId = t.getUUID("PM");
            for (Tag tag : t.getList("Partners", Tag.TAG_STRING)) p.partnerPartyIds.add(tag.getAsString());
            CompoundTag app = t.getCompound("Approvals");
            for (String k : app.getAllKeys()) p.partnerApprovals.put(k, app.getBoolean(k));
            CompoundTag m = t.getCompound("Ministers");
            for (String k : m.getAllKeys()) {
                try { if (m.hasUUID(k)) p.proposedMinisters.put(Ministry.valueOf(k), m.getUUID(k)); } catch (Exception ignored) {}
            }
            p.program = t.getString("Program");
            p.createdAt = t.getLong("Created");
            p.expiresAt = t.getLong("Expires");
            p.active = t.getBoolean("Active");
            return p;
        }
    }

    public static final class LegislativeBill {
        public UUID id = UUID.randomUUID();
        public int billNumber = 1;
        public UUID nationId;
        public String title = "";
        public String summary = "";
        public String body = "";
        public BillType type = BillType.DECLARATIVE_ROLEPLAY;
        public BillStatus status = BillStatus.DRAFT;
        public UUID sponsorId;
        public String sponsorPartyId = "";
        public final List<UUID> cosponsors = new ArrayList<>();
        public LawEffect effect = new LawEffect();
        public boolean secretVote = false;
        public UUID targetLawId = null;
        public long createdAt = 0L;
        public long submittedAt = 0L;
        public long vetoDeadline = 0L;
        public UUID vetoedBy = null;
        public String vetoReason = "";
        public VoteSession activeVote = null;
        public VoteSession overrideVote = null;
        public UUID referendumId = null;
        public String implementationError = "";
        public boolean effectExecuted = false;
        public long resolvedAt = 0L;

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putInt("Num", billNumber);
            if (nationId != null) t.putUUID("Nation", nationId);
            t.putString("Title", title);
            t.putString("Summary", summary);
            t.putString("Body", body);
            t.putString("Type", type.name());
            t.putString("Status", status.name());
            if (sponsorId != null) t.putUUID("Sponsor", sponsorId);
            t.putString("SponsorParty", sponsorPartyId == null ? "" : sponsorPartyId);
            ListTag cs = new ListTag();
            for (UUID u : cosponsors) cs.add(StringTag.valueOf(u.toString()));
            t.put("Cosponsors", cs);
            t.put("Effect", effect.save());
            t.putBoolean("Secret", secretVote);
            if (targetLawId != null) t.putUUID("TargetLaw", targetLawId);
            t.putLong("Created", createdAt);
            t.putLong("Submitted", submittedAt);
            t.putLong("VetoDeadline", vetoDeadline);
            if (vetoedBy != null) t.putUUID("VetoedBy", vetoedBy);
            t.putString("VetoReason", vetoReason == null ? "" : vetoReason);
            if (activeVote != null) t.put("ActiveVote", activeVote.save());
            if (overrideVote != null) t.put("OverrideVote", overrideVote.save());
            if (referendumId != null) t.putUUID("RefId", referendumId);
            t.putString("ImplErr", implementationError == null ? "" : implementationError);
            t.putBoolean("Executed", effectExecuted);
            t.putLong("Resolved", resolvedAt);
            return t;
        }

        public static LegislativeBill load(CompoundTag t) {
            LegislativeBill b = new LegislativeBill();
            if (t.hasUUID("Id")) b.id = t.getUUID("Id");
            b.billNumber = t.getInt("Num");
            if (t.hasUUID("Nation")) b.nationId = t.getUUID("Nation");
            b.title = t.getString("Title");
            b.summary = t.getString("Summary");
            b.body = t.getString("Body");
            try { b.type = BillType.valueOf(t.getString("Type")); } catch (Exception ignored) {}
            try { b.status = BillStatus.valueOf(t.getString("Status")); } catch (Exception ignored) {}
            if (t.hasUUID("Sponsor")) b.sponsorId = t.getUUID("Sponsor");
            b.sponsorPartyId = t.getString("SponsorParty");
            for (Tag tag : t.getList("Cosponsors", Tag.TAG_STRING)) {
                try { b.cosponsors.add(UUID.fromString(tag.getAsString())); } catch (Exception ignored) {}
            }
            b.effect = LawEffect.load(t.getCompound("Effect"));
            b.secretVote = t.getBoolean("Secret");
            if (t.hasUUID("TargetLaw")) b.targetLawId = t.getUUID("TargetLaw");
            b.createdAt = t.getLong("Created");
            b.submittedAt = t.getLong("Submitted");
            b.vetoDeadline = t.getLong("VetoDeadline");
            if (t.hasUUID("VetoedBy")) b.vetoedBy = t.getUUID("VetoedBy");
            b.vetoReason = t.getString("VetoReason");
            if (t.contains("ActiveVote", Tag.TAG_COMPOUND)) b.activeVote = VoteSession.load(t.getCompound("ActiveVote"));
            if (t.contains("OverrideVote", Tag.TAG_COMPOUND)) b.overrideVote = VoteSession.load(t.getCompound("OverrideVote"));
            if (t.hasUUID("RefId")) b.referendumId = t.getUUID("RefId");
            b.implementationError = t.getString("ImplErr");
            b.effectExecuted = t.getBoolean("Executed");
            b.resolvedAt = t.getLong("Resolved");
            return b;
        }
    }

    public static final class EnactedLaw {
        public UUID id = UUID.randomUUID();
        public int lawNumber = 1;
        public UUID billId;
        public UUID nationId;
        public String title = "";
        public String summary = "";
        public String body = "";
        public BillType type = BillType.DECLARATIVE_ROLEPLAY;
        public LawEffect effect = new LawEffect();
        public long enactedAt = 0L;
        public UUID enactedBy = null;
        public boolean repealed = false;
        public long repealedAt = 0L;
        public UUID repealedByBillId = null;

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putInt("Num", lawNumber);
            if (billId != null) t.putUUID("Bill", billId);
            if (nationId != null) t.putUUID("Nation", nationId);
            t.putString("Title", title);
            t.putString("Summary", summary);
            t.putString("Body", body);
            t.putString("Type", type.name());
            t.put("Effect", effect.save());
            t.putLong("EnactedAt", enactedAt);
            if (enactedBy != null) t.putUUID("EnactedBy", enactedBy);
            t.putBoolean("Repealed", repealed);
            t.putLong("RepealedAt", repealedAt);
            if (repealedByBillId != null) t.putUUID("RepealedBy", repealedByBillId);
            return t;
        }

        public static EnactedLaw load(CompoundTag t) {
            EnactedLaw l = new EnactedLaw();
            if (t.hasUUID("Id")) l.id = t.getUUID("Id");
            l.lawNumber = t.getInt("Num");
            if (t.hasUUID("Bill")) l.billId = t.getUUID("Bill");
            if (t.hasUUID("Nation")) l.nationId = t.getUUID("Nation");
            l.title = t.getString("Title");
            l.summary = t.getString("Summary");
            l.body = t.getString("Body");
            try { l.type = BillType.valueOf(t.getString("Type")); } catch (Exception ignored) {}
            l.effect = LawEffect.load(t.getCompound("Effect"));
            l.enactedAt = t.getLong("EnactedAt");
            if (t.hasUUID("EnactedBy")) l.enactedBy = t.getUUID("EnactedBy");
            l.repealed = t.getBoolean("Repealed");
            l.repealedAt = t.getLong("RepealedAt");
            if (t.hasUUID("RepealedBy")) l.repealedByBillId = t.getUUID("RepealedBy");
            return l;
        }
    }

    public static final class BudgetAuthorization {
        public UUID id = UUID.randomUUID();
        public UUID lawId;
        public UUID nationId;
        public String category = "GENERAL";
        public String currency = "";
        public long authorizedAmount = 0L;
        public long spentAmount = 0L;
        public Ministry authorizedMinistry = Ministry.FINANCE;
        public long createdAt = 0L;
        public long expiresAt = 0L;
        public boolean active = true;
        public final List<String> disbursements = new ArrayList<>();

        public long remaining() { return Math.max(0L, authorizedAmount - spentAmount); }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            if (lawId != null) t.putUUID("Law", lawId);
            if (nationId != null) t.putUUID("Nation", nationId);
            t.putString("Category", category);
            t.putString("Currency", currency);
            t.putLong("Auth", authorizedAmount);
            t.putLong("Spent", spentAmount);
            t.putString("Min", authorizedMinistry.name());
            t.putLong("Created", createdAt);
            t.putLong("Expires", expiresAt);
            t.putBoolean("Active", active);
            ListTag dl = new ListTag();
            for (String d : disbursements) dl.add(StringTag.valueOf(d));
            t.put("Disbursements", dl);
            return t;
        }

        public static BudgetAuthorization load(CompoundTag t) {
            BudgetAuthorization b = new BudgetAuthorization();
            if (t.hasUUID("Id")) b.id = t.getUUID("Id");
            if (t.hasUUID("Law")) b.lawId = t.getUUID("Law");
            if (t.hasUUID("Nation")) b.nationId = t.getUUID("Nation");
            b.category = t.getString("Category");
            b.currency = t.getString("Currency");
            b.authorizedAmount = t.getLong("Auth");
            b.spentAmount = t.getLong("Spent");
            try { b.authorizedMinistry = Ministry.valueOf(t.getString("Min")); } catch (Exception ignored) {}
            b.createdAt = t.getLong("Created");
            b.expiresAt = t.getLong("Expires");
            b.active = t.getBoolean("Active");
            for (Tag tag : t.getList("Disbursements", Tag.TAG_STRING)) b.disbursements.add(tag.getAsString());
            return b;
        }
    }

    public static final class Referendum {
        public static final UUID CHOICE_YES = UUID.fromString("00000000-0000-0000-0000-000000000001");
        public static final UUID CHOICE_NO = UUID.fromString("00000000-0000-0000-0000-000000000002");

        public UUID id = UUID.randomUUID();
        public UUID nationId;
        public String title = "";
        public String question = "";
        public boolean binding = true;
        public UUID attachedBillId = null;
        public long startedAt = 0L;
        public long endsAt = 0L;
        public int quorumPercent = 0; // 0 = any valid vote > 0, else % of eligible roll
        public int majorityNum = 1;
        public int majorityDen = 2;
        public boolean closed = false;
        public boolean passed = false;
        public int yesVotes = 0;
        public int noVotes = 0;
        public int eligibleVoters = 0;
        public final Set<UUID> roll = new LinkedHashSet<>();
        public final Set<UUID> voters = new LinkedHashSet<>();
        public final Map<UUID, PendingToken> pending = new LinkedHashMap<>();
        public final Map<String, Integer> boxCounts = new LinkedHashMap<>();
        public String status = "VOTING_OPEN";
        public boolean effectApplied = false;

        public record PendingToken(UUID token, UUID choice, long issuedAt) {}

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            if (nationId != null) t.putUUID("Nation", nationId);
            t.putString("Title", title);
            t.putString("Question", question);
            t.putBoolean("Binding", binding);
            if (attachedBillId != null) t.putUUID("Bill", attachedBillId);
            t.putLong("Start", startedAt);
            t.putLong("End", endsAt);
            t.putInt("Quorum", quorumPercent);
            t.putInt("MajNum", majorityNum);
            t.putInt("MajDen", majorityDen);
            t.putBoolean("Closed", closed);
            t.putBoolean("Passed", passed);
            t.putInt("Yes", yesVotes);
            t.putInt("No", noVotes);
            t.putInt("Eligible", eligibleVoters);
            CompoundTag r = new CompoundTag();
            for (UUID u : roll) r.putBoolean(u.toString(), true);
            t.put("Roll", r);
            CompoundTag v = new CompoundTag();
            for (UUID u : voters) v.putBoolean(u.toString(), true);
            t.put("Voters", v);
            CompoundTag p = new CompoundTag();
            pending.forEach((k, pt) -> {
                CompoundTag row = new CompoundTag();
                row.putUUID("Token", pt.token());
                row.putUUID("Choice", pt.choice());
                row.putLong("Issued", pt.issuedAt());
                p.put(k.toString(), row);
            });
            t.put("Pending", p);
            CompoundTag bc = new CompoundTag();
            boxCounts.forEach(bc::putInt);
            t.put("Boxes", bc);
            t.putString("Status", status);
            t.putBoolean("Applied", effectApplied);
            return t;
        }

        public static Referendum load(CompoundTag t) {
            Referendum ref = new Referendum();
            if (t.hasUUID("Id")) ref.id = t.getUUID("Id");
            if (t.hasUUID("Nation")) ref.nationId = t.getUUID("Nation");
            ref.title = t.getString("Title");
            ref.question = t.getString("Question");
            ref.binding = t.getBoolean("Binding");
            if (t.hasUUID("Bill")) ref.attachedBillId = t.getUUID("Bill");
            ref.startedAt = t.getLong("Start");
            ref.endsAt = t.getLong("End");
            ref.quorumPercent = t.getInt("Quorum");
            ref.majorityNum = Math.max(1, t.getInt("MajNum"));
            ref.majorityDen = Math.max(1, t.getInt("MajDen"));
            ref.closed = t.getBoolean("Closed");
            ref.passed = t.getBoolean("Passed");
            ref.yesVotes = t.getInt("Yes");
            ref.noVotes = t.getInt("No");
            ref.eligibleVoters = t.getInt("Eligible");
            for (String k : t.getCompound("Roll").getAllKeys()) {
                try { ref.roll.add(UUID.fromString(k)); } catch (Exception ignored) {}
            }
            for (String k : t.getCompound("Voters").getAllKeys()) {
                try { ref.voters.add(UUID.fromString(k)); } catch (Exception ignored) {}
            }
            CompoundTag p = t.getCompound("Pending");
            for (String k : p.getAllKeys()) {
                try {
                    CompoundTag row = p.getCompound(k);
                    if (row.hasUUID("Token") && row.hasUUID("Choice")) {
                        ref.pending.put(UUID.fromString(k), new PendingToken(row.getUUID("Token"), row.getUUID("Choice"), row.getLong("Issued")));
                    }
                } catch (Exception ignored) {}
            }
            CompoundTag bc = t.getCompound("Boxes");
            for (String k : bc.getAllKeys()) ref.boxCounts.put(k, bc.getInt(k));
            ref.status = t.getString("Status");
            ref.effectApplied = t.getBoolean("Applied");
            return ref;
        }
    }

    public static final class ParliamentLocation {
        public ResourceLocation dimension;
        public int x, y, z;
        public String label = "Parliament Chamber";

        public ParliamentLocation(ResourceLocation dimension, int x, int y, int z, String label) {
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.label = label == null ? "Parliament Chamber" : label;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Dim", dimension.toString());
            t.putInt("X", x);
            t.putInt("Y", y);
            t.putInt("Z", z);
            t.putString("Label", label);
            return t;
        }

        public static ParliamentLocation load(CompoundTag t) {
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("Dim"));
            if (dim == null) return null;
            return new ParliamentLocation(dim, t.getInt("X"), t.getInt("Y"), t.getInt("Z"), t.getString("Label"));
        }
    }

    public static final class SessionRecord {
        public UUID id = UUID.randomUUID();
        public long startedAt;
        public long endedAt;
        public UUID openedBy;
        public String agenda = "";
        public boolean active = true;

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putLong("Start", startedAt);
            t.putLong("End", endedAt);
            if (openedBy != null) t.putUUID("By", openedBy);
            t.putString("Agenda", agenda);
            t.putBoolean("Active", active);
            return t;
        }

        public static SessionRecord load(CompoundTag t) {
            SessionRecord s = new SessionRecord();
            if (t.hasUUID("Id")) s.id = t.getUUID("Id");
            s.startedAt = t.getLong("Start");
            s.endedAt = t.getLong("End");
            if (t.hasUUID("By")) s.openedBy = t.getUUID("By");
            s.agenda = t.getString("Agenda");
            s.active = t.getBoolean("Active");
            return s;
        }
    }

    public static final class ElectionBreakdown {
        public UUID electionId;
        public long date;
        public int totalSeats;
        public int thresholdPercent;
        public int totalVotes;
        public final List<PartyAllocationRow> rows = new ArrayList<>();

        public record PartyAllocationRow(String entryId, String label, boolean independent, int votes, int seatsWon, int seatsFilled, int vacantSeats, boolean belowThreshold) {
            public CompoundTag save() {
                CompoundTag t = new CompoundTag();
                t.putString("Id", entryId);
                t.putString("Label", label);
                t.putBoolean("Ind", independent);
                t.putInt("Votes", votes);
                t.putInt("Won", seatsWon);
                t.putInt("Filled", seatsFilled);
                t.putInt("Vacant", vacantSeats);
                t.putBoolean("Below", belowThreshold);
                return t;
            }
            public static PartyAllocationRow load(CompoundTag t) {
                return new PartyAllocationRow(t.getString("Id"), t.getString("Label"), t.getBoolean("Ind"),
                        t.getInt("Votes"), t.getInt("Won"), t.getInt("Filled"), t.getInt("Vacant"), t.getBoolean("Below"));
            }
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (electionId != null) t.putUUID("Id", electionId);
            t.putLong("Date", date);
            t.putInt("Seats", totalSeats);
            t.putInt("Threshold", thresholdPercent);
            t.putInt("Votes", totalVotes);
            ListTag l = new ListTag();
            for (PartyAllocationRow r : rows) l.add(r.save());
            t.put("Rows", l);
            return t;
        }

        public static ElectionBreakdown load(CompoundTag t) {
            ElectionBreakdown b = new ElectionBreakdown();
            if (t.hasUUID("Id")) b.electionId = t.getUUID("Id");
            b.date = t.getLong("Date");
            b.totalSeats = t.getInt("Seats");
            b.thresholdPercent = t.getInt("Threshold");
            b.totalVotes = t.getInt("Votes");
            for (Tag tag : t.getList("Rows", Tag.TAG_COMPOUND)) b.rows.add(PartyAllocationRow.load((CompoundTag) tag));
            return b;
        }
    }

    public static final class HistoryEntry {
        public long timestamp;
        public String category;
        public String summary;
        public UUID actorId;

        public HistoryEntry(long timestamp, String category, String summary, UUID actorId) {
            this.timestamp = timestamp;
            this.category = category;
            this.summary = summary;
            this.actorId = actorId;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("At", timestamp);
            t.putString("Cat", category);
            t.putString("Sum", summary);
            if (actorId != null) t.putUUID("Actor", actorId);
            return t;
        }

        public static HistoryEntry load(CompoundTag t) {
            return new HistoryEntry(t.getLong("At"), t.getString("Cat"), t.getString("Sum"),
                    t.hasUUID("Actor") ? t.getUUID("Actor") : null);
        }
    }

    public static final class AdminAuditEntry {
        public long timestamp;
        public UUID adminId;
        public String action;
        public String reason;
        public String beforeState;
        public String afterState;

        public AdminAuditEntry(long timestamp, UUID adminId, String action, String reason, String beforeState, String afterState) {
            this.timestamp = timestamp;
            this.adminId = adminId;
            this.action = action;
            this.reason = reason;
            this.beforeState = beforeState;
            this.afterState = afterState;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("At", timestamp);
            if (adminId != null) t.putUUID("Admin", adminId);
            t.putString("Act", action);
            t.putString("Reason", reason);
            t.putString("Before", beforeState);
            t.putString("After", afterState);
            return t;
        }

        public static AdminAuditEntry load(CompoundTag t) {
            return new AdminAuditEntry(t.getLong("At"), t.hasUUID("Admin") ? t.getUUID("Admin") : null,
                    t.getString("Act"), t.getString("Reason"), t.getString("Before"), t.getString("After"));
        }
    }

    /** Persistent parliamentary institution bound to a Nation UUID (survives nation renames). */
    public static final class Parliament {
        public UUID parliamentId = UUID.randomUUID();
        public UUID nationId;
        public String name = "National Parliament";
        public int termId = 1;
        public long termStart = 0L;
        public long termEnd = 0L;
        public int totalSeats = 7;
        public UUID speakerId = null;
        public NationConstitution constitution;
        public final List<Seat> seats = new ArrayList<>();
        public final Map<String, List<UUID>> lockedPartyLists = new LinkedHashMap<>();
        public Cabinet cabinet = new Cabinet();
        public final List<CoalitionProposal> coalitionProposals = new ArrayList<>();
        public ParliamentLocation location = null;
        public final List<SessionRecord> sessions = new ArrayList<>();
        public int nextBillNumber = 1;
        public int nextLawNumber = 1;
        public final List<LegislativeBill> bills = new ArrayList<>();
        public final List<EnactedLaw> laws = new ArrayList<>();
        public final List<BudgetAuthorization> budgets = new ArrayList<>();
        public final List<Referendum> referendums = new ArrayList<>();
        public final List<ElectionBreakdown> electionBreakdowns = new ArrayList<>();
        public final List<HistoryEntry> history = new ArrayList<>();
        public final List<AdminAuditEntry> adminAudit = new ArrayList<>();
        public CitizenshipPolicy citizenshipPolicy = CitizenshipPolicy.OPEN;
        public final Map<UUID, Long> warAuthorizations = new LinkedHashMap<>(); // targetNation -> expiresAt
        public final Map<UUID, Long> allianceAuthorizations = new LinkedHashMap<>();
        public final Map<UUID, Long> peaceAuthorizations = new LinkedHashMap<>();
        public final Map<UUID, List<Long>> dailyBillSubmissions = new LinkedHashMap<>();

        public void resizeSeats(int count) {
            this.totalSeats = count;
            while (seats.size() < count) {
                Seat s = new Seat();
                s.seatIndex = seats.size();
                s.termId = termId;
                seats.add(s);
            }
            while (seats.size() > count) {
                seats.remove(seats.size() - 1);
            }
            for (int i = 0; i < seats.size(); i++) seats.get(i).seatIndex = i;
        }

        public int filledSeatCount() {
            int c = 0;
            for (Seat s : seats) if (!s.isVacant()) c++;
            return c;
        }

        public Seat seatOf(UUID playerId) {
            if (playerId == null) return null;
            for (Seat s : seats) if (playerId.equals(s.holderId)) return s;
            return null;
        }

        public boolean isMember(UUID playerId) {
            return seatOf(playerId) != null;
        }

        public int partySeats(String partyId) {
            if (partyId == null || partyId.isBlank()) return 0;
            int c = 0;
            for (Seat s : seats) if (!s.isVacant() && partyId.equals(s.partyId)) c++;
            return c;
        }

        public int governmentSeats() {
            if (!cabinet.isActiveOrCaretaker()) return 0;
            Set<String> govParties = new HashSet<>(cabinet.coalitionPartyIds);
            if (!cabinet.rulingPartyId.isBlank()) govParties.add(cabinet.rulingPartyId);
            int c = 0;
            for (Seat s : seats) if (!s.isVacant() && govParties.contains(s.partyId)) c++;
            return c;
        }

        public PartyStatus partyStatus(String partyId) {
            if (partyId == null || partyId.isBlank()) return PartyStatus.INDEPENDENT;
            if (partySeats(partyId) == 0) return PartyStatus.UNREPRESENTED;
            if (cabinet.isActiveOrCaretaker()) {
                if (partyId.equals(cabinet.rulingPartyId)) return PartyStatus.GOVERNMENT;
                if (cabinet.coalitionPartyIds.contains(partyId)) return PartyStatus.COALITION_PARTNER;
            }
            return PartyStatus.OPPOSITION;
        }

        public SessionRecord activeSession() {
            for (int i = sessions.size() - 1; i >= 0; i--) {
                if (sessions.get(i).active) return sessions.get(i);
            }
            return null;
        }

        public Referendum activeReferendum() {
            for (int i = referendums.size() - 1; i >= 0; i--) {
                if (!referendums.get(i).closed) return referendums.get(i);
            }
            return null;
        }

        public LegislativeBill findBill(UUID billId) {
            for (LegislativeBill b : bills) if (b.id.equals(billId)) return b;
            return null;
        }

        public LegislativeBill findBillByNumber(int number) {
            for (LegislativeBill b : bills) if (b.billNumber == number) return b;
            return null;
        }

        public EnactedLaw findLaw(UUID lawId) {
            for (EnactedLaw l : laws) if (l.id.equals(lawId)) return l;
            return null;
        }

        public EnactedLaw findLawByNumber(int number) {
            for (EnactedLaw l : laws) if (l.lawNumber == number) return l;
            return null;
        }

        public void recordHistory(String category, String summary, UUID actor) {
            history.add(new HistoryEntry(System.currentTimeMillis(), category, summary, actor));
            if (history.size() > 200) history.remove(0);
        }

        public void recordAdminAudit(UUID adminId, String action, String reason, String beforeState, String afterState) {
            if (!PoliticsConfig.ENABLE_ADMIN_AUDIT_LOG.get()) return;
            adminAudit.add(new AdminAuditEntry(System.currentTimeMillis(), adminId, action, reason, beforeState, afterState));
            if (adminAudit.size() > 200) adminAudit.remove(0);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("ParlId", parliamentId);
            t.putUUID("Nation", nationId);
            t.putString("Name", name);
            t.putInt("TermId", termId);
            t.putLong("TermStart", termStart);
            t.putLong("TermEnd", termEnd);
            t.putInt("TotalSeats", totalSeats);
            if (speakerId != null) t.putUUID("Speaker", speakerId);
            if (constitution != null) t.put("Constitution", constitution.save());
            ListTag sl = new ListTag();
            for (Seat s : seats) sl.add(s.save());
            t.put("Seats", sl);
            CompoundTag lpl = new CompoundTag();
            lockedPartyLists.forEach((pid, list) -> {
                ListTag ul = new ListTag();
                for (UUID u : list) ul.add(StringTag.valueOf(u.toString()));
                lpl.put(pid, ul);
            });
            t.put("LockedLists", lpl);
            t.put("Cabinet", cabinet.save());
            ListTag cpl = new ListTag();
            for (CoalitionProposal cp : coalitionProposals) cpl.add(cp.save());
            t.put("Coalitions", cpl);
            if (location != null) t.put("Location", location.save());
            ListTag ses = new ListTag();
            for (SessionRecord s : sessions) ses.add(s.save());
            t.put("Sessions", ses);
            t.putInt("NextBill", nextBillNumber);
            t.putInt("NextLaw", nextLawNumber);
            ListTag bl = new ListTag();
            for (LegislativeBill b : bills) bl.add(b.save());
            t.put("Bills", bl);
            ListTag ll = new ListTag();
            for (EnactedLaw l : laws) ll.add(l.save());
            t.put("Laws", ll);
            ListTag bgl = new ListTag();
            for (BudgetAuthorization bg : budgets) bgl.add(bg.save());
            t.put("Budgets", bgl);
            ListTag rfl = new ListTag();
            for (Referendum r : referendums) rfl.add(r.save());
            t.put("Referendums", rfl);
            ListTag ebl = new ListTag();
            for (ElectionBreakdown eb : electionBreakdowns) ebl.add(eb.save());
            t.put("ElectionBreakdowns", ebl);
            ListTag hl = new ListTag();
            for (HistoryEntry h : history) hl.add(h.save());
            t.put("History", hl);
            ListTag al = new ListTag();
            for (AdminAuditEntry a : adminAudit) al.add(a.save());
            t.put("AdminAudit", al);
            t.putString("CitizenshipPolicy", citizenshipPolicy.name());
            t.put("WarAuths", saveUuidLongMap(warAuthorizations));
            t.put("AllianceAuths", saveUuidLongMap(allianceAuthorizations));
            t.put("PeaceAuths", saveUuidLongMap(peaceAuthorizations));
            return t;
        }

        public static Parliament load(CompoundTag t) {
            Parliament p = new Parliament();
            if (t.hasUUID("ParlId")) p.parliamentId = t.getUUID("ParlId");
            if (t.hasUUID("Nation")) p.nationId = t.getUUID("Nation");
            p.name = t.getString("Name");
            if (p.name.isBlank()) p.name = "National Parliament";
            p.termId = Math.max(1, t.getInt("TermId"));
            p.termStart = t.getLong("TermStart");
            p.termEnd = t.getLong("TermEnd");
            p.totalSeats = Math.max(3, Math.min(100, t.getInt("TotalSeats")));
            if (t.hasUUID("Speaker")) p.speakerId = t.getUUID("Speaker");
            if (t.contains("Constitution", Tag.TAG_COMPOUND)) p.constitution = NationConstitution.load(t.getCompound("Constitution"));
            for (Tag tag : t.getList("Seats", Tag.TAG_COMPOUND)) p.seats.add(Seat.load((CompoundTag) tag));
            if (p.seats.size() != p.totalSeats) p.resizeSeats(p.totalSeats);
            CompoundTag lpl = t.getCompound("LockedLists");
            for (String k : lpl.getAllKeys()) {
                List<UUID> list = new ArrayList<>();
                for (Tag tag : lpl.getList(k, Tag.TAG_STRING)) {
                    try { list.add(UUID.fromString(tag.getAsString())); } catch (Exception ignored) {}
                }
                p.lockedPartyLists.put(k, list);
            }
            if (t.contains("Cabinet", Tag.TAG_COMPOUND)) p.cabinet = Cabinet.load(t.getCompound("Cabinet"));
            for (Tag tag : t.getList("Coalitions", Tag.TAG_COMPOUND)) p.coalitionProposals.add(CoalitionProposal.load((CompoundTag) tag));
            if (t.contains("Location", Tag.TAG_COMPOUND)) p.location = ParliamentLocation.load(t.getCompound("Location"));
            for (Tag tag : t.getList("Sessions", Tag.TAG_COMPOUND)) p.sessions.add(SessionRecord.load((CompoundTag) tag));
            p.nextBillNumber = Math.max(1, t.getInt("NextBill"));
            p.nextLawNumber = Math.max(1, t.getInt("NextLaw"));
            for (Tag tag : t.getList("Bills", Tag.TAG_COMPOUND)) p.bills.add(LegislativeBill.load((CompoundTag) tag));
            for (Tag tag : t.getList("Laws", Tag.TAG_COMPOUND)) p.laws.add(EnactedLaw.load((CompoundTag) tag));
            for (Tag tag : t.getList("Budgets", Tag.TAG_COMPOUND)) p.budgets.add(BudgetAuthorization.load((CompoundTag) tag));
            for (Tag tag : t.getList("Referendums", Tag.TAG_COMPOUND)) p.referendums.add(Referendum.load((CompoundTag) tag));
            for (Tag tag : t.getList("ElectionBreakdowns", Tag.TAG_COMPOUND)) p.electionBreakdowns.add(ElectionBreakdown.load((CompoundTag) tag));
            for (Tag tag : t.getList("History", Tag.TAG_COMPOUND)) p.history.add(HistoryEntry.load((CompoundTag) tag));
            for (Tag tag : t.getList("AdminAudit", Tag.TAG_COMPOUND)) p.adminAudit.add(AdminAuditEntry.load((CompoundTag) tag));
            try { p.citizenshipPolicy = CitizenshipPolicy.valueOf(t.getString("CitizenshipPolicy")); } catch (Exception ignored) {}
            loadUuidLongMap(t.getCompound("WarAuths"), p.warAuthorizations);
            loadUuidLongMap(t.getCompound("AllianceAuths"), p.allianceAuthorizations);
            loadUuidLongMap(t.getCompound("PeaceAuths"), p.peaceAuthorizations);
            return p;
        }

        private static CompoundTag saveUuidLongMap(Map<UUID, Long> map) {
            CompoundTag t = new CompoundTag();
            map.forEach((k, v) -> t.putLong(k.toString(), v));
            return t;
        }

        private static void loadUuidLongMap(CompoundTag t, Map<UUID, Long> map) {
            for (String k : t.getAllKeys()) {
                try { map.put(UUID.fromString(k), t.getLong(k)); } catch (Exception ignored) {}
            }
        }
    }
}
