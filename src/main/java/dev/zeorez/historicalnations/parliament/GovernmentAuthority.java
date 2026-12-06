package dev.zeorez.historicalnations.parliament;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Centralized server-side authorization resolver for National Executive, Prime Minister, Ministries,
 * Speaker of Parliament, and Members of Parliament.
 *
 * Security guarantees:
 * - Never grants OPaC bypass or private plot/quarter/factory seizure.
 * - Never grants arbitrary currency minting.
 * - Immediately revokes powers when dismissed, when cabinet falls, or when player leaves nation.
 */
public final class GovernmentAuthority {
    private GovernmentAuthority() {}

    public static boolean isExecutiveLeader(WorldRegistry w, Nation nation, UUID actor) {
        if (w == null || nation == null || actor == null) return false;
        return actor.equals(w.leader(nation));
    }

    public static boolean isMonarch(WorldRegistry w, Nation nation, UUID actor) {
        if (w == null || nation == null || actor == null) return false;
        return actor.equals(w.politics.monarch(nation.id()));
    }

    public static boolean isPrimeMinister(WorldRegistry w, UUID nationId, UUID actor) {
        if (w == null || nationId == null || actor == null) return false;
        if (!w.isPlayerCitizenOfNation(actor, nationId)) return false;
        Parliament p = w.parliaments.getByNation(nationId);
        return p != null && p.cabinet.isActiveOrCaretaker() && actor.equals(p.cabinet.primeMinisterId);
    }

    public static boolean isMinister(WorldRegistry w, UUID nationId, UUID actor, Ministry ministry) {
        if (w == null || nationId == null || actor == null || ministry == null) return false;
        if (!w.isPlayerCitizenOfNation(actor, nationId)) return false;
        Parliament p = w.parliaments.getByNation(nationId);
        if (p == null || !p.cabinet.isActiveOrCaretaker()) return false;
        if (ministry == Ministry.PRIME_MINISTER && actor.equals(p.cabinet.primeMinisterId)) return true;
        return actor.equals(p.cabinet.ministers.get(ministry));
    }

    public static Set<Ministry> ministriesOf(WorldRegistry w, UUID nationId, UUID actor) {
        EnumSet<Ministry> set = EnumSet.noneOf(Ministry.class);
        if (w == null || nationId == null || actor == null || !w.isPlayerCitizenOfNation(actor, nationId)) return set;
        Parliament p = w.parliaments.getByNation(nationId);
        if (p == null || !p.cabinet.isActiveOrCaretaker()) return set;
        if (actor.equals(p.cabinet.primeMinisterId)) set.add(Ministry.PRIME_MINISTER);
        p.cabinet.ministers.forEach((m, holder) -> {
            if (actor.equals(holder)) set.add(m);
        });
        return set;
    }

    public static boolean isSpeaker(WorldRegistry w, UUID nationId, UUID actor) {
        if (w == null || nationId == null || actor == null) return false;
        Parliament p = w.parliaments.getByNation(nationId);
        return p != null && actor.equals(p.speakerId) && p.isMember(actor);
    }

    public static boolean isParliamentMember(WorldRegistry w, UUID nationId, UUID actor) {
        if (w == null || nationId == null || actor == null) return false;
        Parliament p = w.parliaments.getByNation(nationId);
        return p != null && p.isMember(actor) && w.isPlayerCitizenOfNation(actor, nationId);
    }

    /** Can manage trade tariffs & embargoes: Executive Leader, Prime Minister, or Minister of Trade / Finance. */
    public static boolean canManageTrade(WorldRegistry w, Nation nation, UUID actor) {
        if (isExecutiveLeader(w, nation, actor)) return true;
        return isPrimeMinister(w, nation.id(), actor)
                || isMinister(w, nation.id(), actor, Ministry.TRADE)
                || isMinister(w, nation.id(), actor, Ministry.FINANCE);
    }

    /** Can manage alliances & peace treaties: Executive Leader, Prime Minister, or Minister of Foreign Affairs. */
    public static boolean canManageDiplomacy(WorldRegistry w, Nation nation, UUID actor) {
        if (isExecutiveLeader(w, nation, actor)) return true;
        return isPrimeMinister(w, nation.id(), actor)
                || isMinister(w, nation.id(), actor, Ministry.FOREIGN_AFFAIRS);
    }

    /** Can initiate war declarations (subject to constitutional war authority checks!): Executive, PM, or Minister of Defence. */
    public static boolean canInitiateWar(WorldRegistry w, Nation nation, UUID actor) {
        if (isExecutiveLeader(w, nation, actor)) return true;
        return isPrimeMinister(w, nation.id(), actor)
                || isMinister(w, nation.id(), actor, Ministry.DEFENCE);
    }

    /** Checks constitutional war declaration authority (EXECUTIVE_ONLY, PARLIAMENT_REQUIRED, EXECUTIVE_THEN_PARLIAMENT). */
    public static String checkConstitutionalWarAuthority(WorldRegistry w, UUID nationId, UUID targetNationId, long now) {
        Parliament p = w.parliaments.getByNation(nationId);
        if (p == null || p.constitution == null) return null; // Pre-v13 nations keep existing executive behavior
        WarAuthority auth = p.constitution.rules.warAuthority;
        if (auth == WarAuthority.EXECUTIVE_ONLY) return null;
        Long approvedUntil = p.warAuthorizations.get(targetNationId);
        if (approvedUntil != null && approvedUntil > now) return null;
        return "Constitution requires Parliamentary War Authorization before declaring war on this nation.";
    }

    /** Can manage state factories ONLY (never private or municipal factories): Executive, PM, or Minister of Industry. */
    public static boolean canManageStateIndustry(WorldRegistry w, Nation nation, UUID actor) {
        if (isExecutiveLeader(w, nation, actor)) return true;
        return isPrimeMinister(w, nation.id(), actor)
                || isMinister(w, nation.id(), actor, Ministry.INDUSTRY);
    }

    /** Can manage national spawn, travel policy, and town invitations: Executive, PM, or Minister of Interior. */
    public static boolean canManageInterior(WorldRegistry w, Nation nation, UUID actor) {
        if (isExecutiveLeader(w, nation, actor)) return true;
        return isPrimeMinister(w, nation.id(), actor)
                || isMinister(w, nation.id(), actor, Ministry.INTERIOR);
    }

    /** Can disburse authorized public budget funds (strictly within parliament-approved budgets; never mints money). */
    public static boolean canDisburseBudget(WorldRegistry w, Nation nation, UUID actor, BudgetAuthorization budget) {
        if (budget == null || !budget.active) return false;
        if (isExecutiveLeader(w, nation, actor) || isPrimeMinister(w, nation.id(), actor)) return true;
        if (isMinister(w, nation.id(), actor, Ministry.FINANCE)) return true;
        return isMinister(w, nation.id(), actor, budget.authorizedMinistry);
    }

    /** Can veto legislation passed by Parliament (strictly enforced by Constitution & Government type). */
    public static boolean canVetoBill(WorldRegistry w, Nation nation, UUID actor) {
        Parliament p = w.parliaments.getByNation(nation.id());
        if (p == null || p.constitution == null || !p.constitution.rules.presidentialVetoEnabled) return false;
        Politics.Government gov = p.constitution.rules.governmentType;
        if (gov == Politics.Government.ABSOLUTE_MONARCHY) {
            return isMonarch(w, nation, actor) || isExecutiveLeader(w, nation, actor);
        }
        return isExecutiveLeader(w, nation, actor);
    }

    /** Can open/close parliamentary sessions, set agenda, and open bill voting: Speaker, PM, or Executive Leader if no Speaker. */
    public static boolean canPresideParliament(WorldRegistry w, Nation nation, UUID actor) {
        Parliament p = w.parliaments.getByNation(nation.id());
        if (p == null) return false;
        if (p.speakerId != null && p.isMember(p.speakerId)) {
            return actor.equals(p.speakerId);
        }
        return isPrimeMinister(w, nation.id(), actor) || isExecutiveLeader(w, nation, actor);
    }

    /** Can appoint/dismiss ministers: Prime Minister (when cabinet active/forming) or Executive Leader (presidential/monarchy/one-party/military). */
    public static boolean canAppointMinisters(WorldRegistry w, Nation nation, UUID actor) {
        Parliament p = w.parliaments.getByNation(nation.id());
        if (p == null) return isExecutiveLeader(w, nation, actor);
        if (p.cabinet.isActiveOrCaretaker() || p.cabinet.status == CabinetStatus.FORMING) {
            if (actor.equals(p.cabinet.primeMinisterId)) return true;
        }
        Politics.Government gov = p.constitution != null ? p.constitution.rules.governmentType : Politics.Government.PRESIDENTIAL_REPUBLIC;
        if (gov == Politics.Government.PRESIDENTIAL_REPUBLIC || gov == Politics.Government.ABSOLUTE_MONARCHY
                || gov == Politics.Government.ONE_PARTY_STATE || gov == Politics.Government.MILITARY_GOVERNMENT) {
            return isExecutiveLeader(w, nation, actor);
        }
        return false;
    }
}
