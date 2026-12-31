package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/**
 * Pure server- and client-safe domain models for the comprehensive ideology, national policy,
 * election policy, modifier engine, stability/legitimacy, popular support, and reform transition systems.
 */
public final class IdeologyModels {
    private IdeologyModels() {}

    public enum ElectionPolicyMode {
        MANDATORY,
        OPTIONAL,
        DISABLED;

        public static ElectionPolicyMode parse(String raw, ElectionPolicyMode fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return fallback; }
        }
    }

    public enum ElectionKind {
        EXECUTIVE,
        PARLIAMENTARY,
        MUNICIPAL,
        INTERNAL_PARTY,
        REFERENDUM
    }

    public enum ModifierIntegrationStatus {
        /** Directly integrated and active inside core Historical Nations Core systems. */
        ACTIVE,
        /** Integrated via optional companion mod currently loaded/registered (e.g., Create, HNA, HNS, Workers, Recruits). */
        OPTIONAL_MOD_ACTIVE,
        /** Computed and exposed through NationalModifierApi; awaiting a companion mod consumer to apply in-world. */
        EXTERNAL_API_ONLY
    }

    public enum EconomicModel {
        FREE_MARKET,
        MIXED_ECONOMY,
        COOPERATIVE_PUBLIC,
        STATE_PLANNED,
        NATIONAL_PROTECTIONIST,
        AGRARIAN_RURAL;

        public static EconomicModel parse(String raw, EconomicModel fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return fallback; }
        }
    }

    public enum PolicyDomain {
        ELECTORAL_SYSTEM(true),
        TERM_DURATION(true),
        POLITICAL_PARTY_RULES(true),
        EXECUTIVE_AUTHORITY(true),
        PARLIAMENTARY_AUTHORITY(true),
        CONSTITUTIONAL_AMENDMENT(true),
        CITIZENSHIP_POLICY(false),
        ECONOMIC_OWNERSHIP(false),
        PUBLIC_WELFARE(false),
        TAXATION_POLICY(false),
        TRADE_POLICY(false),
        INDUSTRIAL_POLICY(false),
        AGRICULTURAL_POLICY(false),
        PROPERTY_OWNERSHIP_POLICY(false),
        HOUSING_RENTAL_POLICY(false),
        MILITARY_SERVICE_POLICY(false),
        EMERGENCY_PROCEDURES(true),
        ROYAL_SUCCESSION(true);

        public final boolean constitutional;

        PolicyDomain(boolean constitutional) {
            this.constitutional = constitutional;
        }

        public String titleKey() {
            return "hn.policy.domain." + name().toLowerCase(Locale.ROOT);
        }

        public static PolicyDomain parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return null; }
        }
    }

    /**
     * Whitelisted, statically validated national policy option.
     * NEVER contains arbitrary scripts, commands, or Java execution.
     */
    public record PolicyOption(
            String id,
            PolicyDomain domain,
            String titleKey,
            String descKey,
            Map<ModifierType, Double> modifiers,
            Set<String> allowedIdeologies, // empty = all ideologies
            Set<Politics.Government> allowedGovernments, // empty = all governments
            int stabilityImpactOnChange
    ) {
        public boolean isCompatible(String ideologyId, Politics.Government gov) {
            if (!allowedIdeologies.isEmpty() && (ideologyId == null || !allowedIdeologies.contains(ideologyId.toUpperCase(Locale.ROOT)))) {
                return false;
            }
            if (!allowedGovernments.isEmpty() && (gov == null || !allowedGovernments.contains(gov))) {
                return false;
            }
            return true;
        }
    }

    public record IdeologyDefinition(
            String id,
            boolean enabled,
            int sortOrder,
            String colorHex,
            String accentHex,
            String iconId,
            String neutralIconId,
            String titleKey,
            String descKey,
            List<String> characteristicsKeys,
            List<String> advantagesKeys,
            List<String> disadvantagesKeys,
            Set<Politics.Government> compatibleGovernments,
            Politics.Government defaultGovernment,
            EconomicModel defaultEconomicModel,
            Map<Politics.Government, ElectionPolicyMode> defaultElectionPolicies,
            Map<PolicyDomain, String> defaultPolicies,
            Map<ModifierType, Double> modifiers,
            int baseReformDurationHistDays,
            int baseReformCooldownHistDays,
            int baseReformStabilityCost,
            boolean requiresParliamentApproval,
            boolean requiresReferendum,
            boolean requiresPartyCongress,
            boolean restrictCompetitiveElectionsInOneParty,
            int maxAllianceSlotDelta,
            Set<String> hostileIdeologyGroups,
            String diplomaticGroup
    ) {
        public Politics.Ideology coreEnumOrNull() {
            try {
                return Politics.Ideology.valueOf(id.toUpperCase(Locale.ROOT));
            } catch (Exception e) {
                return null;
            }
        }

        public boolean supportsGovernment(Politics.Government gov) {
            return gov != null && compatibleGovernments.contains(gov);
        }

        public double modifier(ModifierType type) {
            return modifiers.getOrDefault(type, 0.0);
        }
    }

    public record ModifierContribution(
            String sourceId,
            String category,
            String labelKey,
            String labelArg,
            ModifierType type,
            double value
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Src", sourceId);
            t.putString("Cat", category);
            t.putString("Key", labelKey);
            t.putString("Arg", labelArg == null ? "" : labelArg);
            t.putString("Type", type.name());
            t.putDouble("Val", value);
            return t;
        }

        public static ModifierContribution load(CompoundTag t) {
            ModifierType mt = ModifierType.parse(t.getString("Type"));
            if (mt == null) mt = ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY;
            return new ModifierContribution(
                    t.getString("Src"),
                    t.getString("Cat"),
                    t.getString("Key"),
                    t.getString("Arg"),
                    mt,
                    t.getDouble("Val")
            );
        }
    }

    public record ComputedNationalModifiers(
            UUID nationId,
            long revision,
            String ideologyId,
            Politics.Government government,
            Map<ModifierType, Double> totals,
            List<ModifierContribution> contributions,
            Map<ModifierType, ModifierIntegrationStatus> statuses
    ) {
        public double value(ModifierType type) {
            return totals.getOrDefault(type, 0.0);
        }

        public double multiplier(ModifierType type) {
            return Math.max(0.25, 1.0 + value(type));
        }

        public double flat(ModifierType type) {
            return value(type);
        }

        /**
         * Ownership-isolated factory efficiency multiplier:
         * - STATE & MUNICIPAL factories receive INDUSTRIAL_PRODUCTION_EFFICIENCY + PUBLIC_FACTORY_EFFICIENCY.
         * - PRIVATE factories receive INDUSTRIAL_PRODUCTION_EFFICIENCY + PRIVATE_FACTORY_EFFICIENCY.
         * Public factory bonuses NEVER apply to private factories and vice versa.
         */
        public double factoryEfficiencyMultiplier(FactoryRegistry.Ownership ownership) {
            return factoryEfficiencyMultiplier(ownership, null);
        }

        /**
         * Ownership- and sector-isolated factory efficiency multiplier:
         * - STATE & MUNICIPAL factories receive INDUSTRIAL_PRODUCTION_EFFICIENCY + PUBLIC_FACTORY_EFFICIENCY.
         * - PRIVATE factories receive INDUSTRIAL_PRODUCTION_EFFICIENCY + PRIVATE_FACTORY_EFFICIENCY.
         * - MILITARY sector factories additionally apply MILITARY_INDUSTRIAL_EFFICIENCY (e.g. Agrarianism -10%).
         */
        public double factoryEfficiencyMultiplier(FactoryRegistry.Ownership ownership, FactoryRegistry.Sector sector) {
            double base = value(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY);
            double specific = (ownership == FactoryRegistry.Ownership.PRIVATE)
                    ? value(ModifierType.PRIVATE_FACTORY_EFFICIENCY)
                    : value(ModifierType.PUBLIC_FACTORY_EFFICIENCY);
            double sectorMod = (sector == FactoryRegistry.Sector.MILITARY)
                    ? value(ModifierType.MILITARY_INDUSTRIAL_EFFICIENCY)
                    : 0.0;
            return Math.max(0.45, Math.min(1.60, 1.0 + base + specific + sectorMod));
        }

        public ModifierIntegrationStatus status(ModifierType type) {
            return statuses.getOrDefault(type, ModifierIntegrationStatus.ACTIVE);
        }

        public CompoundTag toNbt() {
            CompoundTag t = new CompoundTag();
            if (nationId != null) t.putUUID("Nation", nationId);
            t.putLong("Rev", revision);
            t.putString("Ideology", ideologyId == null ? "NON_ALIGNED" : ideologyId);
            t.putString("Gov", government == null ? "" : government.name());
            CompoundTag tot = new CompoundTag();
            CompoundTag st = new CompoundTag();
            for (ModifierType mt : ModifierType.values()) {
                tot.putDouble(mt.name(), value(mt));
                st.putString(mt.name(), status(mt).name());
            }
            t.put("Totals", tot);
            t.put("Statuses", st);
            ListTag cl = new ListTag();
            for (ModifierContribution c : contributions) cl.add(c.save());
            t.put("Contributions", cl);
            return t;
        }
    }

    public record MetricFactor(String labelKey, String detail, double delta) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Key", labelKey);
            t.putString("Detail", detail == null ? "" : detail);
            t.putDouble("Delta", delta);
            return t;
        }

        public static MetricFactor load(CompoundTag t) {
            return new MetricFactor(t.getString("Key"), t.getString("Detail"), t.getDouble("Delta"));
        }
    }

    public record MetricSnapshot(int score, List<MetricFactor> factors) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("Score", score);
            ListTag fl = new ListTag();
            for (MetricFactor f : factors) fl.add(f.save());
            t.put("Factors", fl);
            return t;
        }

        public static MetricSnapshot load(CompoundTag t) {
            List<MetricFactor> list = new ArrayList<>();
            for (Tag raw : t.getList("Factors", Tag.TAG_COMPOUND)) list.add(MetricFactor.load((CompoundTag) raw));
            return new MetricSnapshot(t.getInt("Score"), list);
        }
    }

    public enum ReformStatus {
        NONE,
        AWAITING_PARLIAMENT,
        AWAITING_REFERENDUM,
        AWAITING_PARTY_CONGRESS,
        AWAITING_ADMIN_APPROVAL,
        DEFERRED_ELECTION,
        TRANSITIONING,
        COMPLETED,
        CANCELLED,
        REJECTED
    }

    /** Active or pending constitutional political transition / ideology reform record. */
    public static final class PoliticalReform {
        public UUID id = UUID.randomUUID();
        public UUID nationId;
        public UUID initiatorId;
        public String fromIdeology = "NON_ALIGNED";
        public String targetIdeology = "NON_ALIGNED";
        public Politics.Government fromGovernment = null;
        public Politics.Government targetGovernment = null;
        public ElectionPolicyMode requestedElectionMode = ElectionPolicyMode.MANDATORY;
        public ReformStatus status = ReformStatus.NONE;
        public UUID linkedBillId = null;
        public UUID linkedReferendumId = null;
        public boolean caretakerActive = false;
        public long initiatedRealMs = 0L;
        public long initiatedHistSec = 0L;
        public long transitionStartHistSec = 0L;
        public long transitionDurationHistSec = 0L;
        public long completesAtHistSec = 0L;
        public int stabilityCost = 0;
        public String reason = "";

        public boolean isActive() {
            return status == ReformStatus.AWAITING_PARLIAMENT
                    || status == ReformStatus.AWAITING_REFERENDUM
                    || status == ReformStatus.AWAITING_PARTY_CONGRESS
                    || status == ReformStatus.AWAITING_ADMIN_APPROVAL
                    || status == ReformStatus.DEFERRED_ELECTION
                    || status == ReformStatus.TRANSITIONING;
        }

        public double progressRatio(long currentHistSec) {
            if (status != ReformStatus.TRANSITIONING || transitionDurationHistSec <= 0L) return 0.0;
            long elapsed = Math.max(0L, currentHistSec - transitionStartHistSec);
            return Math.max(0.0, Math.min(1.0, (double) elapsed / (double) transitionDurationHistSec));
        }

        public long remainingHistDays(long currentHistSec) {
            if (status != ReformStatus.TRANSITIONING) return Math.max(0L, (transitionDurationHistSec + 86_399L) / 86_400L);
            long rem = Math.max(0L, completesAtHistSec - currentHistSec);
            return (rem + 86_399L) / 86_400L;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            if (nationId != null) t.putUUID("Nation", nationId);
            if (initiatorId != null) t.putUUID("Initiator", initiatorId);
            t.putString("FromIdeo", fromIdeology == null ? "NON_ALIGNED" : fromIdeology);
            t.putString("TargetIdeo", targetIdeology == null ? "NON_ALIGNED" : targetIdeology);
            if (fromGovernment != null) t.putString("FromGov", fromGovernment.name());
            if (targetGovernment != null) t.putString("TargetGov", targetGovernment.name());
            t.putString("ReqElec", requestedElectionMode.name());
            t.putString("Status", status.name());
            if (linkedBillId != null) t.putUUID("BillId", linkedBillId);
            if (linkedReferendumId != null) t.putUUID("RefId", linkedReferendumId);
            t.putBoolean("Caretaker", caretakerActive);
            t.putLong("InitReal", initiatedRealMs);
            t.putLong("InitHist", initiatedHistSec);
            t.putLong("TransStart", transitionStartHistSec);
            t.putLong("TransDur", transitionDurationHistSec);
            t.putLong("Completes", completesAtHistSec);
            t.putInt("StabCost", stabilityCost);
            t.putString("Reason", reason == null ? "" : reason);
            return t;
        }

        public static PoliticalReform load(CompoundTag t) {
            PoliticalReform r = new PoliticalReform();
            if (t.hasUUID("Id")) r.id = t.getUUID("Id");
            if (t.hasUUID("Nation")) r.nationId = t.getUUID("Nation");
            if (t.hasUUID("Initiator")) r.initiatorId = t.getUUID("Initiator");
            r.fromIdeology = t.getString("FromIdeo");
            if (r.fromIdeology.isBlank()) r.fromIdeology = "NON_ALIGNED";
            r.targetIdeology = t.getString("TargetIdeo");
            if (r.targetIdeology.isBlank()) r.targetIdeology = "NON_ALIGNED";
            try { if (!t.getString("FromGov").isBlank()) r.fromGovernment = Politics.Government.valueOf(t.getString("FromGov")); } catch (Exception ignored) {}
            try { if (!t.getString("TargetGov").isBlank()) r.targetGovernment = Politics.Government.valueOf(t.getString("TargetGov")); } catch (Exception ignored) {}
            r.requestedElectionMode = ElectionPolicyMode.parse(t.getString("ReqElec"), ElectionPolicyMode.MANDATORY);
            try { r.status = ReformStatus.valueOf(t.getString("Status")); } catch (Exception ignored) { r.status = ReformStatus.NONE; }
            if (t.hasUUID("BillId")) r.linkedBillId = t.getUUID("BillId");
            if (t.hasUUID("RefId")) r.linkedReferendumId = t.getUUID("RefId");
            r.caretakerActive = t.getBoolean("Caretaker");
            r.initiatedRealMs = t.getLong("InitReal");
            r.initiatedHistSec = t.getLong("InitHist");
            r.transitionStartHistSec = t.getLong("TransStart");
            r.transitionDurationHistSec = Math.max(0L, t.getLong("TransDur"));
            r.completesAtHistSec = t.getLong("Completes");
            r.stabilityCost = t.getInt("StabCost");
            r.reason = t.getString("Reason");
            return r;
        }
    }

    public record PopularityHistoryPoint(long histEpochSec, Map<String, Integer> bpsByIdeology) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Hist", histEpochSec);
            CompoundTag m = new CompoundTag();
            bpsByIdeology.forEach(m::putInt);
            t.put("Map", m);
            return t;
        }

        public static PopularityHistoryPoint load(CompoundTag t) {
            Map<String, Integer> map = new LinkedHashMap<>();
            CompoundTag m = t.getCompound("Map");
            for (String k : m.getAllKeys()) map.put(k, m.getInt(k));
            return new PopularityHistoryPoint(t.getLong("Hist"), map);
        }
    }

    public record PopularityBreakdown(
            Map<String, Integer> totalBps,        // strictly sums to 10000 (= 100.00%)
            Map<String, Integer> playerBps,       // real player party/vote/preference share (0..10000)
            Map<String, Integer> npcEstimateBps,  // clearly separated simulated NPC population share (0..10000)
            Map<String, Integer> trendDeltaBps,   // delta vs previous historical snapshot
            int realPlayerCount,
            int npcPopulationCount,
            int rulingPartyBps,
            int oppositionBps,
            int independentUndecidedBps,
            List<PopularityHistoryPoint> history
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.put("Total", saveMap(totalBps));
            t.put("Player", saveMap(playerBps));
            t.put("Npc", saveMap(npcEstimateBps));
            t.put("Trend", saveMap(trendDeltaBps));
            t.putInt("RealPlayers", realPlayerCount);
            t.putInt("NpcCount", npcPopulationCount);
            t.putInt("RulingBps", rulingPartyBps);
            t.putInt("OppositionBps", oppositionBps);
            t.putInt("IndependentBps", independentUndecidedBps);
            ListTag hl = new ListTag();
            for (PopularityHistoryPoint p : history) hl.add(p.save());
            t.put("History", hl);
            return t;
        }

        private static CompoundTag saveMap(Map<String, Integer> map) {
            CompoundTag m = new CompoundTag();
            map.forEach(m::putInt);
            return m;
        }

        public static PopularityBreakdown load(CompoundTag t) {
            List<PopularityHistoryPoint> hist = new ArrayList<>();
            for (Tag raw : t.getList("History", Tag.TAG_COMPOUND)) hist.add(PopularityHistoryPoint.load((CompoundTag) raw));
            return new PopularityBreakdown(
                    loadMap(t.getCompound("Total")),
                    loadMap(t.getCompound("Player")),
                    loadMap(t.getCompound("Npc")),
                    loadMap(t.getCompound("Trend")),
                    t.getInt("RealPlayers"),
                    t.getInt("NpcCount"),
                    t.getInt("RulingBps"),
                    t.getInt("OppositionBps"),
                    t.getInt("IndependentBps"),
                    hist
            );
        }

        private static Map<String, Integer> loadMap(CompoundTag m) {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (String k : m.getAllKeys()) out.put(k, m.getInt(k));
            return out;
        }
    }

    /** Persistent per-nation extended political state (stored in Politics NBT keyed by Nation UUID). */
    public static final class NationPoliticalState {
        public static final int SCHEMA_VERSION = 2;
        /** Sentinel for unset historical epoch timestamps (1936-1950 epoch seconds are negative!). */
        public static final long UNSET_HIST_SEC = Long.MIN_VALUE;

        public UUID nationId;
        public int schemaVersion = SCHEMA_VERSION;
        public EconomicModel economicModel = EconomicModel.MIXED_ECONOMY;
        public final Map<PolicyDomain, String> activePolicies = new EnumMap<>(PolicyDomain.class);
        public ElectionPolicyMode optionalElectionChoice = ElectionPolicyMode.OPTIONAL;
        public PoliticalReform activeReform = null;
        public final List<PoliticalReform> reformHistory = new ArrayList<>();
        public long reformCooldownUntilHistSec = UNSET_HIST_SEC;
        public double temporaryStabilityDelta = 0.0;
        public long lastStabilityDecayHistSec = UNSET_HIST_SEC;
        public long lastCrisisChronicleHistSec = UNSET_HIST_SEC;
        public final Map<UUID, String> playerPreferences = new LinkedHashMap<>();
        public final Map<UUID, Long> playerPreferenceCooldownUntilHistSec = new LinkedHashMap<>();
        public final Map<String, Double> npcPopularityWeights = new LinkedHashMap<>();
        public long lastPopularityDriftHistSec = UNSET_HIST_SEC;
        public final List<PopularityHistoryPoint> popularityHistory = new ArrayList<>();
        public int cachedStability = 50;
        public int cachedLegitimacy = 50;

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (nationId != null) t.putUUID("Nation", nationId);
            t.putInt("Schema", schemaVersion);
            t.putString("EconModel", economicModel.name());
            CompoundTag pol = new CompoundTag();
            activePolicies.forEach((d, opt) -> { if (opt != null && !opt.isBlank()) pol.putString(d.name(), opt); });
            t.put("Policies", pol);
            t.putString("OptElec", optionalElectionChoice.name());
            if (activeReform != null) t.put("ActiveReform", activeReform.save());
            ListTag rh = new ListTag();
            for (PoliticalReform pr : reformHistory) rh.add(pr.save());
            t.put("ReformHistory", rh);
            if (reformCooldownUntilHistSec != UNSET_HIST_SEC) t.putLong("CooldownHist", reformCooldownUntilHistSec);
            t.putDouble("TempStab", temporaryStabilityDelta);
            if (lastStabilityDecayHistSec != UNSET_HIST_SEC) t.putLong("LastDecayHist", lastStabilityDecayHistSec);
            if (lastCrisisChronicleHistSec != UNSET_HIST_SEC) t.putLong("LastCrisisHist", lastCrisisChronicleHistSec);
            CompoundTag prefs = new CompoundTag();
            playerPreferences.forEach((u, v) -> prefs.putString(u.toString(), v));
            t.put("PlayerPrefs", prefs);
            CompoundTag pcd = new CompoundTag();
            playerPreferenceCooldownUntilHistSec.forEach((u, v) -> pcd.putLong(u.toString(), v));
            t.put("PrefCooldowns", pcd);
            CompoundTag npc = new CompoundTag();
            npcPopularityWeights.forEach(npc::putDouble);
            t.put("NpcWeights", npc);
            if (lastPopularityDriftHistSec != UNSET_HIST_SEC) t.putLong("LastPopDrift", lastPopularityDriftHistSec);
            ListTag ph = new ListTag();
            for (PopularityHistoryPoint pt : popularityHistory) ph.add(pt.save());
            t.put("PopHistory", ph);
            t.putInt("CachedStab", cachedStability);
            t.putInt("CachedLegit", cachedLegitimacy);
            return t;
        }

        public static NationPoliticalState load(UUID nationId, CompoundTag t) {
            NationPoliticalState s = new NationPoliticalState();
            s.nationId = nationId != null ? nationId : (t.hasUUID("Nation") ? t.getUUID("Nation") : null);
            s.schemaVersion = t.contains("Schema", Tag.TAG_INT) ? t.getInt("Schema") : SCHEMA_VERSION;
            s.economicModel = EconomicModel.parse(t.getString("EconModel"), EconomicModel.MIXED_ECONOMY);
            CompoundTag pol = t.getCompound("Policies");
            for (String k : pol.getAllKeys()) {
                PolicyDomain d = PolicyDomain.parse(k);
                if (d != null && !pol.getString(k).isBlank()) s.activePolicies.put(d, pol.getString(k));
            }
            s.optionalElectionChoice = ElectionPolicyMode.parse(t.getString("OptElec"), ElectionPolicyMode.OPTIONAL);
            if (t.contains("ActiveReform", Tag.TAG_COMPOUND)) {
                PoliticalReform pr = PoliticalReform.load(t.getCompound("ActiveReform"));
                if (pr.status != ReformStatus.NONE) s.activeReform = pr;
            }
            for (Tag raw : t.getList("ReformHistory", Tag.TAG_COMPOUND)) s.reformHistory.add(PoliticalReform.load((CompoundTag) raw));
            s.reformCooldownUntilHistSec = t.contains("CooldownHist", Tag.TAG_LONG) ? t.getLong("CooldownHist") : UNSET_HIST_SEC;
            s.temporaryStabilityDelta = Math.max(-40.0, Math.min(25.0, t.getDouble("TempStab")));
            s.lastStabilityDecayHistSec = t.contains("LastDecayHist", Tag.TAG_LONG) ? t.getLong("LastDecayHist") : UNSET_HIST_SEC;
            s.lastCrisisChronicleHistSec = t.contains("LastCrisisHist", Tag.TAG_LONG) ? t.getLong("LastCrisisHist") : UNSET_HIST_SEC;
            CompoundTag prefs = t.getCompound("PlayerPrefs");
            for (String k : prefs.getAllKeys()) {
                try { s.playerPreferences.put(UUID.fromString(k), prefs.getString(k)); } catch (Exception ignored) {}
            }
            CompoundTag pcd = t.getCompound("PrefCooldowns");
            for (String k : pcd.getAllKeys()) {
                try { s.playerPreferenceCooldownUntilHistSec.put(UUID.fromString(k), pcd.getLong(k)); } catch (Exception ignored) {}
            }
            CompoundTag npc = t.getCompound("NpcWeights");
            for (String k : npc.getAllKeys()) {
                double val = npc.getDouble(k);
                if (Double.isFinite(val) && val >= 0.0) s.npcPopularityWeights.put(k, val);
            }
            s.lastPopularityDriftHistSec = t.contains("LastPopDrift", Tag.TAG_LONG) ? t.getLong("LastPopDrift") : UNSET_HIST_SEC;
            for (Tag raw : t.getList("PopHistory", Tag.TAG_COMPOUND)) s.popularityHistory.add(PopularityHistoryPoint.load((CompoundTag) raw));
            s.cachedStability = t.contains("CachedStab", Tag.TAG_INT) ? Math.max(0, Math.min(100, t.getInt("CachedStab"))) : 50;
            s.cachedLegitimacy = t.contains("CachedLegit", Tag.TAG_INT) ? Math.max(0, Math.min(100, t.getInt("CachedLegit"))) : 50;
            return s;
        }
    }
}
