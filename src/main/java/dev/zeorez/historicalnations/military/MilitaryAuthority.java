package dev.zeorez.historicalnations.military;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.GovernmentAuthority;
import dev.zeorez.historicalnations.parliament.ParliamentModels.Ministry;
import java.util.UUID;

/**
 * Military permissions derived from existing HNC offices. Grants nothing outside the military:
 * no treasury withdrawal, claim, property or administrative access. Re-evaluated on every request.
 */
public final class MilitaryAuthority {
    private MilitaryAuthority() {}

    /** Head of state, Prime Minister or Minister of Defence: may change laws and appoint commanders. */
    public static boolean isHighCommand(WorldRegistry w, Nation nation, UUID actor) {
        if (w == null || nation == null || actor == null || !w.isPlayerCitizenOfNation(actor, nation.id())) return false;
        return GovernmentAuthority.isExecutiveLeader(w, nation, actor)
                || GovernmentAuthority.isPrimeMinister(w, nation.id(), actor)
                || GovernmentAuthority.isMinister(w, nation.id(), actor, Ministry.DEFENCE);
    }

    /** High command, or a citizen explicitly authorized as commander by high command. */
    public static boolean canCommand(WorldRegistry w, Nation nation, UUID actor) {
        if (isHighCommand(w, nation, actor)) return true;
        if (w == null || nation == null || actor == null || !w.isPlayerCitizenOfNation(actor, nation.id())) return false;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && MilitaryData.get(server).existing(nation.id())
                .map(n -> n.commanders.contains(actor)).orElse(false);
    }

    /** Any citizen of the nation may view aggregate statistics; personnel detail is limited to commanders. */
    public static boolean canView(WorldRegistry w, Nation nation, UUID actor) {
        return w != null && nation != null && actor != null && w.isPlayerCitizenOfNation(actor, nation.id());
    }
}
