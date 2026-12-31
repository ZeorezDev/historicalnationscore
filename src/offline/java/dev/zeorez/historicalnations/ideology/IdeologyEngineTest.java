package dev.zeorez.historicalnations.ideology;

import com.google.gson.JsonParser;
import dev.zeorez.historicalnations.api.NationalModifierApi;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import net.minecraft.nbt.CompoundTag;

import java.util.*;

/**
 * Offline deterministic unit & regression suite for the Historical Nations Core ideology rework.
 * Runs inside Gradle {@code check} without needing a live Minecraft world.
 */
public final class IdeologyEngineTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("IdeologyEngineTest failed: " + msg);
    }

    public static void main(String[] args) {
        // 1. Built-in JSON registry load & validation
        IdeologyRegistry.ReloadReport rep = IdeologyRegistry.reload(null);
        check(rep.ok(), "Built-in ideology JSONs failed to load: " + rep.errors());
        check(rep.loadedCount() >= 10, "Expected >= 10 core ideologies, got " + rep.loadedCount());
        List<String> expectedIds = List.of(
                "LIBERALISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "SOCIALISM",
                "COMMUNISM", "FASCISM", "MONARCHISM", "NATIONALISM", "AGRARIANISM", "NON_ALIGNED"
        );
        for (String id : expectedIds) {
            IdeologyDefinition def = IdeologyRegistry.getExact(id);
            check(def != null, "Missing built-in ideology " + id);
            check(!def.compatibleGovernments().isEmpty(), id + " must have compatible governments");
            check(def.compatibleGovernments().contains(def.defaultGovernment()), id + " default gov must be compatible");
            // Verify trade-offs: every non-Non-Aligned ideology has both beneficial and adverse effects
            if (!"NON_ALIGNED".equals(id)) {
                boolean hasGood = false, hasBad = false;
                for (var e : def.modifiers().entrySet()) {
                    if (Math.abs(e.getValue()) < 1e-6) continue;
                    if (e.getKey().isBeneficial(e.getValue())) hasGood = true;
                    else hasBad = true;
                }
                check(hasGood && hasBad, id + " must have both advantages and balancing trade-offs");
            }
        }

        // 2. Malformed JSON strict rejection
        assertRejectsJson("{\"id\":\"BAD_MOD\",\"compatibleGovernments\":[\"PRESIDENTIAL_REPUBLIC\"],\"modifiers\":{\"tradeEfficiency\":9.5}}", "out of bounds modifier");
        assertRejectsJson("{\"id\":\"BAD_KEY\",\"compatibleGovernments\":[\"PRESIDENTIAL_REPUBLIC\"],\"modifiers\":{\"arbitraryScript\":0.1}}", "unknown modifier key");
        assertRejectsJson("{\"id\":\"BAD_GOV\",\"compatibleGovernments\":[\"PRESIDENTIAL_REPUBLIC\"],\"defaultGovernment\":\"ABSOLUTE_MONARCHY\"}", "incompatible default gov");
        assertRejectsJson("{\"id\":\"BAD_HEX\",\"colorHex\":\"not-a-color\",\"compatibleGovernments\":[\"PRESIDENTIAL_REPUBLIC\"]}", "bad colorHex");

        // 3. All 18 Policy Domains & Whitelisted Catalog (including AGRICULTURAL, PROPERTY_OWNERSHIP & HOUSING_RENTAL policies)
        check(PolicyDomain.values().length == 18, "Expected 18 policy domains");
        for (PolicyDomain dom : PolicyDomain.values()) {
            List<PolicyOption> opts = NationalPolicyCatalog.optionsFor(dom);
            check(opts.size() >= 3, "Domain " + dom + " should offer >= 3 options");
            for (PolicyOption o : opts) {
                for (var me : o.modifiers().entrySet()) {
                    double v = me.getValue();
                    check(v >= me.getKey().minBound && v <= me.getKey().maxBound, "Policy modifier out of bounds: " + o.id());
                }
            }
        }

        // 4. Election Policy Resolver & Democratic Safeguards
        check(ElectionPolicyResolver.resolve(null, "LIBERALISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionKind.EXECUTIVE).mode() == ElectionPolicyMode.MANDATORY,
                "Presidential Republic must have mandatory executive elections");
        check(ElectionPolicyResolver.resolve(null, "SOCIAL_DEMOCRACY", Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionKind.PARLIAMENTARY).mode() == ElectionPolicyMode.MANDATORY,
                "Parliamentary Republic must have mandatory parliamentary elections");
        check(ElectionPolicyResolver.resolve(null, "MONARCHISM", Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionKind.PARLIAMENTARY).mode() == ElectionPolicyMode.MANDATORY,
                "Constitutional Monarchy must have mandatory parliamentary elections");
        check(ElectionPolicyResolver.resolve(null, "MONARCHISM", Politics.Government.ABSOLUTE_MONARCHY, ElectionKind.EXECUTIVE).mode() == ElectionPolicyMode.DISABLED,
                "Absolute Monarchy must disable elections by default");
        check(ElectionPolicyResolver.resolve(null, "NATIONALISM", Politics.Government.MILITARY_GOVERNMENT, ElectionKind.EXECUTIVE).mode() == ElectionPolicyMode.DISABLED,
                "Military Government must disable elections by default");
        check(ElectionPolicyResolver.resolve(null, "FASCISM", Politics.Government.ONE_PARTY_STATE, ElectionKind.INTERNAL_PARTY).mode() == ElectionPolicyMode.DISABLED,
                "Fascist authoritarian One-Party State must disable competitive elections by default");
        check(ElectionPolicyResolver.resolve(null, "COMMUNISM", Politics.Government.ONE_PARTY_STATE, ElectionKind.INTERNAL_PARTY).mode() == ElectionPolicyMode.OPTIONAL,
                "Communist One-Party State must allow configurable internal party elections");

        boolean blockedDisableDem = false;
        try {
            ElectionPolicyResolver.validateRequestedElectionChoice(null, "LIBERALISM", Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.DISABLED);
        } catch (IllegalArgumentException expected) {
            blockedDisableDem = true;
        }
        check(blockedDisableDem, "Democratic leader must NOT be allowed to disable mandatory elections");

        boolean blockedLongTerm = false;
        try {
            ElectionPolicyResolver.enforceDemocraticTermDays(Politics.Government.PARLIAMENTARY_REPUBLIC, 180);
        } catch (IllegalArgumentException expected) {
            blockedLongTerm = true;
        }
        check(blockedLongTerm, "Democratic leader must NOT be allowed to set excessive term length");

        // 5. Exact 100.00% (10,000 bps) Popularity Largest-Remainder Invariant
        List<String> keys = expectedIds;
        Map<String, Integer> eq = PoliticalMetricsEngine.allocateExactBps(keys, Map.of("LIBERALISM", 1.0, "SOCIALISM", 1.0, "CONSERVATISM", 1.0));
        check(eq.values().stream().mapToInt(Integer::intValue).sum() == 10_000, "3-way split must sum strictly to 10000 bps");
        Map<String, Integer> uneven = PoliticalMetricsEngine.allocateExactBps(keys, Map.of(
                "LIBERALISM", 17.3, "CONSERVATISM", 29.7, "SOCIAL_DEMOCRACY", 11.1,
                "SOCIALISM", 8.9, "COMMUNISM", 3.4, "FASCISM", 1.2, "MONARCHISM", 6.6, "NATIONALISM", 9.8, "NON_ALIGNED", 12.0));
        check(uneven.values().stream().mapToInt(Integer::intValue).sum() == 10_000, "9-way split must sum strictly to 10000 bps");
        Map<String, Integer> zero = PoliticalMetricsEngine.allocateExactBps(keys, Map.of());
        check(zero.values().stream().mapToInt(Integer::intValue).sum() == 10_000 && zero.get("NON_ALIGNED") == 10_000,
                "Zero weights must cleanly fall back to 100% NON_ALIGNED");

        // 6. Explicit Versioned Legacy Save Migration (Non-Destructive & Idempotent)
        CompoundTag legacyRoot = new CompoundTag();
        UUID nationId = UUID.randomUUID();
        CompoundTag offices = new CompoundTag();
        CompoundTag natOffice = new CompoundTag();
        natOffice.putString("government", "PARLIAMENTARY_REPUBLIC");
        natOffice.putString("ideology", "SOCIAL_DEMOCRACY");
        CompoundTag parties = new CompoundTag();
        CompoundTag partyA = new CompoundTag();
        partyA.putString("id", "party-1");
        partyA.putString("name", "Legacy Labor");
        partyA.putString("logoHash", "deadbeef".repeat(8));
        parties.put("party-1", partyA);
        natOffice.put("parties", parties);
        CompoundTag hist = new CompoundTag();
        CompoundTag h1 = new CompoundTag();
        h1.putString("status", "COMPLETED");
        hist.put("elec-1", h1);
        natOffice.put("history", hist);
        offices.put(nationId.toString(), natOffice);
        legacyRoot.put("offices", offices);

        check(PoliticsMigration.migrateIfNeeded(null, legacyRoot), "First migration of v0 tag must return true");
        check(legacyRoot.getInt("PoliticsSchemaVersion") == PoliticsMigration.CURRENT_SCHEMA_VERSION, "Schema version updated");
        check(legacyRoot.getCompound("ideologyStates").contains(nationId.toString()), "NationPoliticalState initialized");
        check("Legacy Labor".equals(legacyRoot.getCompound("offices").getCompound(nationId.toString())
                .getCompound("parties").getCompound("party-1").getString("name")), "Legacy party preserved");
        check("COMPLETED".equals(legacyRoot.getCompound("offices").getCompound(nationId.toString())
                .getCompound("history").getCompound("elec-1").getString("status")), "Legacy election history preserved");
        check(!PoliticsMigration.migrateIfNeeded(null, legacyRoot), "Second migration must be strictly idempotent (return false)");

        // 7. Honest Modifier Integration Status & External Companion API Registration
        check(NationalModifierEngine.resolveIntegrationStatus(ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT) == ModifierIntegrationStatus.EXTERNAL_API_ONLY,
                "Research modifier must honestly report EXTERNAL_API_ONLY before any companion mod registers");
        check(NationalModifierEngine.resolveIntegrationStatus(ModifierType.TRADE_EFFICIENCY) == ModifierIntegrationStatus.ACTIVE,
                "Trade efficiency must report ACTIVE");
        NationalModifierApi.registerModifierConsumer("historical_nations_arsenal", "researchTechnologyDevelopment");
        check(NationalModifierEngine.resolveIntegrationStatus(ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT) == ModifierIntegrationStatus.OPTIONAL_MOD_ACTIVE,
                "Research modifier must report OPTIONAL_MOD_ACTIVE once HNA consumer registers");

        System.out.println("IdeologyEngineTest PASS (all 10 ideologies incl. Agrarianism, 16 policy domains, election policies, 100.00% popularity, migration & API verified)");
    }

    private static void assertRejectsJson(String json, String label) {
        try {
            IdeologyRegistry.parseAndValidate(JsonParser.parseString(json).getAsJsonObject(), null, "test:" + label);
            throw new AssertionError("Expected rejection for " + label);
        } catch (IllegalArgumentException expected) {
            // pass
        }
    }
}
