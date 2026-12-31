package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.api.NationalModifierApi;
import dev.zeorez.historicalnations.compat.create.CreateCompat;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.ModList;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Authoritative, deterministic, Nation-UUID-keyed National Modifier Engine.
 *
 * Guarantees:
 * - Zero duplicate modifier application (contributions are indexed by unique {@code sourceId} before summing).
 * - Deterministic stacking order: Ideology -> Active National Policies -> Government/Transition -> Stability effects.
 * - Strict clamping to safe server-defined bounds so no stacking exploit can produce runaway bonuses or negative costs.
 * - Immediate cache invalidation whenever ideology, government, laws, policies, config, or stability change.
 * - Honest integration status tagging: never marks an unintegrated external-API-only modifier as active.
 */
public final class NationalModifierEngine {
    private static final Map<UUID, ComputedNationalModifiers> CACHE = new ConcurrentHashMap<>();
    private static final AtomicLong REVISION_GEN = new AtomicLong(1L);
    private static volatile long lastKnownRegistryRev = -1L;

    private NationalModifierEngine() {}

    public static void invalidate(UUID nationId) {
        if (nationId == null) CACHE.clear();
        else CACHE.remove(nationId);
        dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.invalidateNation(nationId);
        dev.zeorez.historicalnations.property.PropertyPolicyEngine.invalidate(nationId);
    }

    public static void invalidateAll() {
        CACHE.clear();
        dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.invalidateAll();
        dev.zeorez.historicalnations.property.PropertyPolicyEngine.invalidateAll();
    }

    public static ComputedNationalModifiers get(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return emptySnapshot(nationId);
        return get(WorldRegistry.get(server), nationId);
    }

    public static ComputedNationalModifiers get(WorldRegistry world, UUID nationId) {
        if (world == null || nationId == null || !world.getNationById(nationId).isPresent()) {
            return emptySnapshot(nationId);
        }
        if (lastKnownRegistryRev != IdeologyRegistry.revision()) {
            CACHE.clear();
            lastKnownRegistryRev = IdeologyRegistry.revision();
        }
        return CACHE.computeIfAbsent(nationId, id -> compute(world, id));
    }

    /**
     * Pure computation entry point (also directly usable by offline unit tests without a live MinecraftServer).
     */
    public static ComputedNationalModifiers compute(WorldRegistry world, UUID nationId) {
        if (!PoliticsConfig.ideologyModifiersEnabled()) {
            return emptySnapshot(nationId);
        }
        CompoundTag office = world.politics.officeTag(nationId);
        boolean configured = office.contains("government") || office.contains("ideology");
        String ideologyId = office.getString("ideology");
        if (ideologyId == null || ideologyId.isBlank()) ideologyId = "NON_ALIGNED";
        Politics.Government gov = world.politics.government(nationId);
        NationPoliticalState state = world.politics.politicalState(nationId);
        IdeologyDefinition def = IdeologyRegistry.get(ideologyId);

        // Deduplicated map: (ModifierType -> (sourceId -> ModifierContribution))
        Map<ModifierType, Map<String, ModifierContribution>> byType = new EnumMap<>(ModifierType.class);
        for (ModifierType t : ModifierType.values()) {
            byType.put(t, new LinkedHashMap<>());
        }

        // 1. Base Ideology Modifiers (only applied when nation has a configured ideology/government OR explicit state)
        if (configured && def != null) {
            boolean transitioning = state.activeReform != null && state.activeReform.status == ReformStatus.TRANSITIONING;
            double scale = transitioning ? 0.50 : 1.0; // During caretaker transition, old ideological bonuses fade by 50%
            Map<ModifierType, Double> adminOverrides = world.politics.adminIdeologyModifierOverrides(def.id());
            for (ModifierType mt : ModifierType.values()) {
                double val = adminOverrides.containsKey(mt) ? adminOverrides.get(mt) : def.modifier(mt);
                val *= scale;
                if (Math.abs(val) >= 1e-6) {
                    putContribution(byType, new ModifierContribution(
                            "ideology:" + def.id(),
                            "IDEOLOGY",
                            def.titleKey(),
                            transitioning ? "transition" : "",
                            mt,
                            val
                    ));
                }
            }
        }

        // 2. Active Whitelisted National Policies (strictly validated; deduplicated per PolicyDomain)
        if (configured) {
            for (var entry : state.activePolicies.entrySet()) {
                PolicyDomain dom = entry.getKey();
                PolicyOption opt = NationalPolicyCatalog.byId(entry.getValue());
                if (opt == null || opt.domain() != dom) continue;
                for (var me : opt.modifiers().entrySet()) {
                    if (Math.abs(me.getValue()) < 1e-6) continue;
                    putContribution(byType, new ModifierContribution(
                            "policy:" + dom.name(),
                            "POLICY",
                            opt.titleKey(),
                            dom.name(),
                            me.getKey(),
                            me.getValue()
                    ));
                }
            }
        }

        // 3. Caretaker Transition / Reform Penalty
        if (state.activeReform != null && state.activeReform.status == ReformStatus.TRANSITIONING) {
            putContribution(byType, new ModifierContribution(
                    "transition:caretaker",
                    "TRANSITION",
                    "hn.ideology.source.caretaker_transition",
                    "",
                    ModifierType.ADMINISTRATIVE_COSTS,
                    0.08
            ));
            putContribution(byType, new ModifierContribution(
                    "transition:caretaker",
                    "TRANSITION",
                    "hn.ideology.source.caretaker_transition",
                    "",
                    ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY,
                    -0.05
            ));
        }

        // 4. National Stability Feedback Modifiers (high stability rewards order; low stability degrades output)
        if (configured && PoliticsConfig.stabilitySystemEnabled()) {
            int stab = state.cachedStability;
            if (stab >= 75) {
                double bonus = Math.min(0.05, ((stab - 70) / 30.0) * 0.05);
                putContribution(byType, new ModifierContribution(
                        "stability:band", "STABILITY", "hn.ideology.source.high_stability", "",
                        ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, round3(bonus)));
                putContribution(byType, new ModifierContribution(
                        "stability:band", "STABILITY", "hn.ideology.source.high_stability", "",
                        ModifierType.TAX_COLLECTION_EFFICIENCY, round3(bonus)));
            } else if (stab < 35) {
                double penalty = -Math.min(0.10, ((35 - stab) / 35.0) * 0.10);
                putContribution(byType, new ModifierContribution(
                        "stability:band", "STABILITY", "hn.ideology.source.low_stability", "",
                        ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, round3(penalty)));
                putContribution(byType, new ModifierContribution(
                        "stability:band", "STABILITY", "hn.ideology.source.low_stability", "",
                        ModifierType.TAX_COLLECTION_EFFICIENCY, round3(penalty)));
                putContribution(byType, new ModifierContribution(
                        "stability:band", "STABILITY", "hn.ideology.source.low_stability", "",
                        ModifierType.POLITICAL_REFORM_DURATION, round3(Math.abs(penalty) * 1.5)));
            }
        }

        // 5. Monarchy Succession Crisis Modifier (when monarchy has no designated heir)
        if (configured && (gov == Politics.Government.ABSOLUTE_MONARCHY || gov == Politics.Government.CONSTITUTIONAL_MONARCHY)) {
            if (office.hasUUID("monarch") && !office.hasUUID("heir")) {
                putContribution(byType, new ModifierContribution(
                        "succession:no_heir", "CRISIS", "hn.ideology.source.no_heir_crisis", "",
                        ModifierType.POLITICAL_LEGITIMACY, -10.0));
                putContribution(byType, new ModifierContribution(
                        "succession:no_heir", "CRISIS", "hn.ideology.source.no_heir_crisis", "",
                        ModifierType.NATIONAL_STABILITY, -6.0));
            }
        }

        // Finalize deterministic clamped totals
        Map<ModifierType, Double> totals = new EnumMap<>(ModifierType.class);
        List<ModifierContribution> flatList = new ArrayList<>();
        Map<ModifierType, ModifierIntegrationStatus> statuses = new EnumMap<>(ModifierType.class);
        double globalCapPct = PoliticsConfig.maxModifierAbsolutePercent() / 100.0;
        double agriCapPct = dev.zeorez.historicalnations.agriculture.AgricultureConfig.maxNationalAgriculturalCap();

        for (ModifierType mt : ModifierType.values()) {
            double sum = 0.0;
            for (ModifierContribution mc : byType.get(mt).values()) {
                sum += mc.value();
                flatList.add(mc);
            }
            double clamped = mt.clamp(sum);
            double effectiveCap = mt.isAgriculturalModifier() ? agriCapPct : globalCapPct;
            if (mt.percentage && effectiveCap > 0.0) {
                clamped = Math.max(-effectiveCap, Math.min(effectiveCap, clamped));
            }
            totals.put(mt, round4(clamped));
            statuses.put(mt, resolveIntegrationStatus(mt));
        }

        return new ComputedNationalModifiers(
                nationId,
                REVISION_GEN.incrementAndGet(),
                def != null ? def.id() : "NON_ALIGNED",
                gov,
                Collections.unmodifiableMap(totals),
                List.copyOf(flatList),
                Collections.unmodifiableMap(statuses)
        );
    }

    private static void putContribution(Map<ModifierType, Map<String, ModifierContribution>> byType, ModifierContribution c) {
        // Keying by sourceId guarantees a source can NEVER stack twice for the same ModifierType!
        byType.get(c.type()).put(c.sourceId(), c);
    }

    public static ModifierIntegrationStatus resolveIntegrationStatus(ModifierType type) {
        if (type == ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT) {
            return NationalModifierApi.hasExternalConsumer(type)
                    ? ModifierIntegrationStatus.OPTIONAL_MOD_ACTIVE
                    : ModifierIntegrationStatus.EXTERNAL_API_ONLY;
        }
        if (type == ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY
                || type == ModifierType.PUBLIC_FACTORY_EFFICIENCY
                || type == ModifierType.PRIVATE_FACTORY_EFFICIENCY) {
            if (safeCreateLoaded() || NationalModifierApi.hasExternalConsumer(type)) {
                return ModifierIntegrationStatus.ACTIVE;
            }
            return ModifierIntegrationStatus.ACTIVE; // Always active in FactoryRegistry / FactoryPayroll / IndustryStats even without Create!
        }
        return type.coreIntegrated ? ModifierIntegrationStatus.ACTIVE : ModifierIntegrationStatus.EXTERNAL_API_ONLY;
    }

    private static boolean safeCreateLoaded() {
        try {
            return CreateCompat.isCreateLoaded();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isOptionalModLoaded(String modId) {
        try {
            return ModList.get() != null && ModList.get().isLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static ComputedNationalModifiers emptySnapshot(UUID nationId) {
        Map<ModifierType, Double> totals = new EnumMap<>(ModifierType.class);
        Map<ModifierType, ModifierIntegrationStatus> statuses = new EnumMap<>(ModifierType.class);
        for (ModifierType mt : ModifierType.values()) {
            totals.put(mt, 0.0);
            statuses.put(mt, resolveIntegrationStatus(mt));
        }
        return new ComputedNationalModifiers(
                nationId, 0L, "NON_ALIGNED", null,
                Collections.unmodifiableMap(totals), List.of(), Collections.unmodifiableMap(statuses)
        );
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
