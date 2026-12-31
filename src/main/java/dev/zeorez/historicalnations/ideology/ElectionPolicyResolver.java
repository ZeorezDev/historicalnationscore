package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import net.minecraft.nbt.CompoundTag;

import java.util.Locale;
import java.util.UUID;

/**
 * Single authoritative server-side resolver for election policies across commands, GUIs,
 * Parliament, and physical ballot box handlers.
 *
 * Enforces:
 * - Presidential Republic: mandatory executive elections (and parliamentary elections if parliament exists).
 * - Parliamentary Republic: mandatory parliamentary elections.
 * - Constitutional Monarchy: mandatory parliamentary elections with hereditary monarch preserved.
 * - Absolute Monarchy: elections disabled by default.
 * - One-Party State: configurable internal party/public elections (disabled by default under Fascism preset).
 * - Military Government: elections disabled by default.
 * - Democratic mandatory elections CANNOT be permanently disabled or endlessly extended by ordinary leaders.
 * - Server administrators may explicitly configure overrides per (ideology, government) pair.
 */
public final class ElectionPolicyResolver {
    private ElectionPolicyResolver() {}

    public record Resolution(
            ElectionPolicyMode mode,
            boolean lockedByConstitutionOrServer,
            String reasonKey
    ) {
        public boolean isEnabledForNation(ElectionPolicyMode nationOptionalChoice) {
            return switch (mode) {
                case MANDATORY -> true;
                case DISABLED -> false;
                case OPTIONAL -> nationOptionalChoice != ElectionPolicyMode.DISABLED;
            };
        }
    }

    /** Resolves the authoritative base policy mode for a given (ideology, government, election kind) combination. */
    public static Resolution resolve(
            WorldRegistry world,
            String ideologyId,
            Politics.Government government,
            ElectionKind kind
    ) {
        if (!PoliticsConfig.electionsEnabled()) {
            return new Resolution(ElectionPolicyMode.DISABLED, true, "hn.election.policy.server_disabled");
        }
        if (kind == ElectionKind.MUNICIPAL) {
            return PoliticsConfig.localElectionsEnabled()
                    ? new Resolution(ElectionPolicyMode.OPTIONAL, false, "hn.election.policy.municipal_optional")
                    : new Resolution(ElectionPolicyMode.DISABLED, true, "hn.election.policy.municipal_disabled");
        }
        if (kind == ElectionKind.REFERENDUM) {
            return new Resolution(ElectionPolicyMode.OPTIONAL, false, "hn.election.policy.referendum_optional");
        }
        if (government == null) {
            return new Resolution(ElectionPolicyMode.OPTIONAL, false, "hn.election.policy.unconfigured");
        }

        String normIdeo = (ideologyId == null || ideologyId.isBlank()) ? "NON_ALIGNED" : ideologyId.trim().toUpperCase(Locale.ROOT);
        IdeologyDefinition def = IdeologyRegistry.get(normIdeo);

        // 1. Explicit Server Administrator Override for (ideology, government) pair takes highest precedence
        ElectionPolicyMode adminOverride = world != null ? world.politics.adminElectionPolicyOverride(normIdeo, government) : null;
        if (adminOverride != null) {
            boolean locked = adminOverride != ElectionPolicyMode.OPTIONAL;
            return new Resolution(adminOverride, locked, "hn.election.policy.admin_override");
        }

        // 2. Standard authoritative government + ideology rules
        if (kind == ElectionKind.INTERNAL_PARTY) {
            if (government == Politics.Government.ONE_PARTY_STATE) {
                if (def != null && def.restrictCompetitiveElectionsInOneParty()) {
                    return new Resolution(ElectionPolicyMode.DISABLED, true, "hn.election.policy.fascist_one_party_disabled");
                }
                return new Resolution(ElectionPolicyMode.OPTIONAL, false, "hn.election.policy.one_party_internal_optional");
            }
            return new Resolution(ElectionPolicyMode.OPTIONAL, false, "hn.election.policy.internal_optional");
        }

        return switch (government) {
            case PRESIDENTIAL_REPUBLIC -> {
                if (kind == ElectionKind.EXECUTIVE) {
                    yield new Resolution(ElectionPolicyMode.MANDATORY, true, "hn.election.policy.presidential_mandatory");
                }
                yield new Resolution(ElectionPolicyMode.MANDATORY, true, "hn.election.policy.parliamentary_mandatory");
            }
            case PARLIAMENTARY_REPUBLIC -> {
                if (kind == ElectionKind.PARLIAMENTARY) {
                    yield new Resolution(ElectionPolicyMode.MANDATORY, true, "hn.election.policy.parliamentary_mandatory");
                }
                // Executive ballot remains permitted as mandatory fallback if nation has not established Parliament yet
                yield new Resolution(ElectionPolicyMode.MANDATORY, true, "hn.election.policy.democratic_mandatory");
            }
            case CONSTITUTIONAL_MONARCHY -> {
                if (kind == ElectionKind.PARLIAMENTARY) {
                    yield new Resolution(ElectionPolicyMode.MANDATORY, true, "hn.election.policy.const_monarchy_mandatory");
                }
                yield new Resolution(ElectionPolicyMode.MANDATORY, true, "hn.election.policy.const_monarchy_mandatory");
            }
            case ABSOLUTE_MONARCHY -> new Resolution(ElectionPolicyMode.DISABLED, true, "hn.election.policy.absolute_monarchy_disabled");
            case MILITARY_GOVERNMENT -> new Resolution(ElectionPolicyMode.DISABLED, true, "hn.election.policy.military_disabled");
            case ONE_PARTY_STATE -> {
                if (def != null && def.restrictCompetitiveElectionsInOneParty()) {
                    yield new Resolution(ElectionPolicyMode.DISABLED, true, "hn.election.policy.fascist_one_party_disabled");
                }
                ElectionPolicyMode defMode = def != null
                        ? def.defaultElectionPolicies().getOrDefault(government, ElectionPolicyMode.OPTIONAL)
                        : ElectionPolicyMode.OPTIONAL;
                yield new Resolution(defMode, defMode != ElectionPolicyMode.OPTIONAL,
                        defMode == ElectionPolicyMode.DISABLED
                                ? "hn.election.policy.one_party_disabled"
                                : "hn.election.policy.one_party_optional");
            }
        };
    }

    /** Returns the primary election kind associated with a government type. */
    public static ElectionKind primaryKindFor(WorldRegistry world, UUID nationId, Politics.Government gov) {
        if (gov == null) return ElectionKind.EXECUTIVE;
        boolean hasParl = world != null && nationId != null && world.parliaments.getByNation(nationId) != null;
        return switch (gov) {
            case PARLIAMENTARY_REPUBLIC, CONSTITUTIONAL_MONARCHY -> hasParl ? ElectionKind.PARLIAMENTARY : ElectionKind.EXECUTIVE;
            case PRESIDENTIAL_REPUBLIC -> ElectionKind.EXECUTIVE;
            case ONE_PARTY_STATE -> ElectionKind.INTERNAL_PARTY;
            case ABSOLUTE_MONARCHY, MILITARY_GOVERNMENT -> ElectionKind.EXECUTIVE;
        };
    }

    /** Resolves whether a specific election kind is currently permitted to run for this nation. */
    public static boolean isElectionAllowed(WorldRegistry world, UUID nationId, ElectionKind kind) {
        if (world == null || nationId == null) return false;
        Politics.Government gov = world.politics.government(nationId);
        String ideo = world.politics.stateIdeology(nationId);
        Resolution res = resolve(world, ideo, gov, kind);
        NationPoliticalState st = world.politics.politicalState(nationId);
        return res.isEnabledForNation(st.optionalElectionChoice);
    }

    /** Resolves whether the nation is constitutionally obligated to hold periodic elections (MANDATORY). */
    public static boolean hasMandatoryElections(WorldRegistry world, UUID nationId) {
        if (world == null || nationId == null) return false;
        Politics.Government gov = world.politics.government(nationId);
        if (gov == null) return false;
        String ideo = world.politics.stateIdeology(nationId);
        ElectionKind primary = primaryKindFor(world, nationId, gov);
        return resolve(world, ideo, gov, primary).mode() == ElectionPolicyMode.MANDATORY;
    }

    /** Checks if a nation's mandatory periodic election is overdue (causing stability & legitimacy penalties). */
    public static boolean isMandatoryElectionOverdue(WorldRegistry world, UUID nationId, long nowMs) {
        if (!hasMandatoryElections(world, nationId)) return false;
        if (!PoliticsConfig.electionsEnabled()) return false;
        if (!PoliticsConfig.allowElectionsDuringWar() && world.wars.isNationInOngoingWar(nationId)) return false;
        if (world.politics.electionActive(nationId)) return false;

        CompoundTag office = world.politics.officeTag(nationId);
        long nextExec = office.getLong("next");
        var parl = world.parliaments.getByNation(nationId);
        Politics.Government gov = world.politics.government(nationId);

        // Give a 1-hour grace window before flagging overdue
        long grace = 3_600_000L;
        if ((gov == Politics.Government.PARLIAMENTARY_REPUBLIC || gov == Politics.Government.CONSTITUTIONAL_MONARCHY) && parl != null) {
            return parl.termEnd > 0L && nowMs > parl.termEnd + grace;
        }
        return nextExec > 0L && nowMs > nextExec + grace;
    }

    /** Resolves the authoritative default election mode for (ideology, government). */
    public static ElectionPolicyMode defaultChoiceFor(
            WorldRegistry world,
            String ideologyId,
            Politics.Government gov
    ) {
        if (gov == null) return ElectionPolicyMode.OPTIONAL;
        ElectionKind kind = gov == Politics.Government.ONE_PARTY_STATE
                ? ElectionKind.INTERNAL_PARTY
                : (gov == Politics.Government.PARLIAMENTARY_REPUBLIC || gov == Politics.Government.CONSTITUTIONAL_MONARCHY
                ? ElectionKind.PARLIAMENTARY : ElectionKind.EXECUTIVE);
        return resolve(world, ideologyId, gov, kind).mode();
    }

    /** Validates whether a nation leader can pick a given election policy choice for (targetIdeology, targetGov). */
    public static void validateRequestedElectionChoice(
            WorldRegistry world,
            String targetIdeology,
            Politics.Government targetGov,
            ElectionPolicyMode requested
    ) {
        ElectionKind kind = targetGov == Politics.Government.ONE_PARTY_STATE
                ? ElectionKind.INTERNAL_PARTY
                : (targetGov == Politics.Government.PARLIAMENTARY_REPUBLIC || targetGov == Politics.Government.CONSTITUTIONAL_MONARCHY
                ? ElectionKind.PARLIAMENTARY : ElectionKind.EXECUTIVE);
        Resolution res = resolve(world, targetIdeology, targetGov, kind);
        if (res.mode() == ElectionPolicyMode.MANDATORY && requested != ElectionPolicyMode.MANDATORY) {
            throw new IllegalArgumentException("Mandatory democratic elections cannot be disabled under " + targetGov.name() + ".");
        }
        if (res.mode() == ElectionPolicyMode.DISABLED && requested != ElectionPolicyMode.DISABLED) {
            throw new IllegalArgumentException("Public elections are disabled by server/government rules for " + targetIdeology + " + " + targetGov.name() + ".");
        }
    }

    /** Enforces democratic maximum term length so ordinary leaders cannot endlessly extend terms. */
    public static int enforceDemocraticTermDays(Politics.Government gov, int requestedDays) {
        int clamped = Math.max(1, Math.min(365, requestedDays));
        if (isDemocratic(gov)) {
            int maxDem = PoliticsConfig.maxDemocraticTermDays();
            if (clamped > maxDem) {
                throw new IllegalArgumentException("Democratic term length cannot exceed " + maxDem + " days.");
            }
        }
        return clamped;
    }

    public static boolean isDemocratic(Politics.Government gov) {
        return gov == Politics.Government.PRESIDENTIAL_REPUBLIC
                || gov == Politics.Government.PARLIAMENTARY_REPUBLIC
                || gov == Politics.Government.CONSTITUTIONAL_MONARCHY;
    }

    /** Checks whether (ideology, government) is allowed by registry + server admin overrides. */
    public static boolean isGovernmentCompatible(WorldRegistry world, String ideologyId, Politics.Government gov) {
        if (gov == null) return false;
        IdeologyDefinition def = IdeologyRegistry.get(ideologyId);
        if (def == null) return false;
        if (!PoliticsConfig.enforceIdeologyGovernmentCompatibility()) return true;
        Boolean adminAllow = world != null ? world.politics.adminGovCompatibilityOverride(def.id(), gov) : null;
        if (adminAllow != null) return adminAllow;
        return def.supportsGovernment(gov);
    }
}
