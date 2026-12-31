package dev.zeorez.historicalnations.api;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.ideology.PoliticalMetricsEngine;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Public, read-only server-thread API exposing Historical Nations Core's National Modifier Engine,
 * Ideology identity, National Stability, and Government Legitimacy to companion mods
 * (such as Historical Nations Arsenal and Historical Nations Seasons) without circular dependencies.
 *
 * Companion mods that actively apply an external modifier (for example HNA consuming
 * {@code researchTechnologyDevelopment}) should call {@link #registerModifierConsumer(String, String)}
 * during startup so HNC's political dashboard accurately reports the modifier as actively integrated.
 */
public final class NationalModifierApi {
    private static final Map<ModifierType, Set<String>> REGISTERED_CONSUMERS = new ConcurrentHashMap<>();

    private NationalModifierApi() {}

    /**
     * Registers a companion mod as an active gameplay consumer of a modifier key
     * (e.g. {@code registerModifierConsumer("historical_nations_arsenal", "researchTechnologyDevelopment")}).
     */
    public static void registerModifierConsumer(String modId, String modifierKey) {
        if (modId == null || modId.isBlank()) return;
        ModifierType type = ModifierType.parse(modifierKey);
        if (type == null) return;
        REGISTERED_CONSUMERS.computeIfAbsent(type, k -> ConcurrentHashMap.newKeySet()).add(modId.trim());
    }

    public static Set<String> registeredConsumers(ModifierType type) {
        return type == null ? Set.of() : Set.copyOf(REGISTERED_CONSUMERS.getOrDefault(type, Set.of()));
    }

    public static boolean hasExternalConsumer(ModifierType type) {
        return type != null && !REGISTERED_CONSUMERS.getOrDefault(type, Set.of()).isEmpty();
    }

    /** Returns the nation's active ideology identifier (e.g. "LIBERALISM", "NON_ALIGNED"). */
    public static String getNationIdeology(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return "NON_ALIGNED";
        WorldRegistry w = WorldRegistry.get(server);
        String id = w.politics.stateIdeology(nationId);
        return (id == null || id.isBlank()) ? "NON_ALIGNED" : id;
    }

    /** Returns the raw signed modifier value (e.g. +0.10 for +10%, or +8.0 for flat points). */
    public static double getModifier(MinecraftServer server, UUID nationId, String modifierKey) {
        if (server == null || nationId == null) return 0.0;
        ModifierType type = ModifierType.parse(modifierKey);
        if (type == null) return 0.0;
        return NationalModifierEngine.get(server, nationId).value(type);
    }

    /** Returns {@code 1.0 + modifier} clamped safely for multiplicative systems. */
    public static double getMultiplier(MinecraftServer server, UUID nationId, String modifierKey) {
        if (server == null || nationId == null) return 1.0;
        ModifierType type = ModifierType.parse(modifierKey);
        if (type == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(type);
    }

    /** Ownership-isolated factory efficiency multiplier (for HNA FactoryLine / Create integrations). */
    public static double getFactoryEfficiencyMultiplier(MinecraftServer server, UUID nationId, boolean isPublicFactory) {
        if (server == null || nationId == null) return 1.0;
        FactoryRegistry.Ownership own = isPublicFactory ? FactoryRegistry.Ownership.STATE : FactoryRegistry.Ownership.PRIVATE;
        return NationalModifierEngine.get(server, nationId).factoryEfficiencyMultiplier(own);
    }

    /** Agricultural productivity multiplier (for Historical Nations Seasons & Villager Workers). */
    public static double getAgriculturalProductivityMultiplier(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(ModifierType.AGRICULTURAL_PRODUCTIVITY);
    }

    /** Heavy industrial infrastructure construction cost multiplier (>1.0 means costlier, e.g. Agrarianism 1.10). */
    public static double getHeavyIndustrialConstructionCostMultiplier(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST);
    }

    /** Military industrial factory efficiency multiplier (e.g. Agrarianism 0.90). */
    public static double getMilitaryIndustrialEfficiencyMultiplier(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(ModifierType.MILITARY_INDUSTRIAL_EFFICIENCY);
    }

    /** Research & technology development speed multiplier (for Historical Nations Arsenal). */
    public static double getResearchSpeedMultiplier(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT);
    }

    /** Military recruitment capacity multiplier. */
    public static double getMilitaryRecruitmentMultiplier(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(ModifierType.MILITARY_RECRUITMENT_CAPACITY);
    }

    /** Military maintenance expenditure multiplier (>1.0 means costlier upkeep). */
    public static double getMilitaryMaintenanceMultiplier(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 1.0;
        return NationalModifierEngine.get(server, nationId).multiplier(ModifierType.MILITARY_MAINTENANCE_EXPENDITURE);
    }

    /** Current authoritative National Stability on a 0–100 scale. */
    public static int getNationalStability(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 50;
        return PoliticalMetricsEngine.computeStability(server, WorldRegistry.get(server), nationId).score();
    }

    /** Current authoritative Government Legitimacy on a 0–100 scale. */
    public static int getGovernmentLegitimacy(MinecraftServer server, UUID nationId) {
        if (server == null || nationId == null) return 50;
        return PoliticalMetricsEngine.computeLegitimacy(server, WorldRegistry.get(server), nationId).score();
    }

    /** Returns an immutable snapshot of all active computed national modifiers for inspection. */
    public static IdeologyModels.ComputedNationalModifiers snapshot(MinecraftServer server, UUID nationId) {
        return NationalModifierEngine.get(server, nationId);
    }
}
