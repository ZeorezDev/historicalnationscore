package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.CityEvaluation;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.military.Manpower;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.population.PopulationData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

import java.util.*;

/**
 * Authoritative server-side engine for:
 * - National Stability (0–100) with transparent gameplay factor breakdowns
 * - Government Legitimacy (0–100) tailored to the active government structure
 * - HOI4-inspired Ideological Popularity (strictly summing to 10,000 bps = 100.00%,
 *   explicitly distinguishing real player party/vote/preference data from simulated NPC population data)
 */
public final class PoliticalMetricsEngine {
    private static final int TOTAL_BPS = 10_000;
    private static final long PREF_COOLDOWN_HIST_SEC = 7L * 86_400L; // 7 historical days to prevent preference-spam

    private PoliticalMetricsEngine() {}

    // =========================================================================
    // 1. NATIONAL STABILITY (0–100)
    // =========================================================================

    public static MetricSnapshot computeStability(MinecraftServer server, WorldRegistry world, UUID nationId) {
        List<MetricFactor> factors = new ArrayList<>();
        double total = 50.0;
        factors.add(new MetricFactor("hn.metric.base", "", 50.0));

        if (world == null || nationId == null || world.getNationById(nationId).isEmpty()) {
            return new MetricSnapshot(50, List.copyOf(factors));
        }

        NationPoliticalState state = world.politics.politicalState(nationId);
        ComputedNationalModifiers mods = NationalModifierEngine.get(world, nationId);
        List<Town> towns = world.getNationTowns(nationId);

        // 1. Ideology & Policy Stability Modifier
        double ideoStab = mods.flat(ModifierType.NATIONAL_STABILITY);
        if (Math.abs(ideoStab) >= 0.05) {
            total += ideoStab;
            factors.add(new MetricFactor("hn.metric.stab.ideology_policies", mods.ideologyId(), ideoStab));
        }

        // 2. Citizen Satisfaction contribution
        double sat = mods.value(ModifierType.CITIZEN_SATISFACTION);
        if (Math.abs(sat) >= 0.001) {
            double satDelta = Math.max(-12.0, Math.min(12.0, sat * 60.0));
            total += satDelta;
            factors.add(new MetricFactor("hn.metric.stab.citizen_satisfaction",
                    String.format(Locale.ROOT, "%+.0f%%", sat * 100.0), round1(satDelta)));
        }

        // 3. Food Availability & Housing Coverage (from real HNC PopulationData when server present)
        if (server != null && !towns.isEmpty()) {
            PopulationData pop = PopulationData.get(server);
            int shortageTowns = 0;
            int totalNpcs = 0;
            int totalBeds = 0;
            var counts = pop.mapCounts();
            for (Town t : towns) {
                if (pop.hasShortage(t.id())) shortageTowns++;
                var c = counts.get(t.id());
                if (c != null) {
                    totalNpcs += c.citizens();
                    totalBeds += c.beds();
                }
            }
            if (shortageTowns > 0) {
                double pen = -Math.min(20.0, 10.0 + (shortageTowns - 1) * 5.0);
                total += pen;
                factors.add(new MetricFactor("hn.metric.stab.food_shortage", shortageTowns + "/" + towns.size(), pen));
            } else if (totalNpcs > 0) {
                total += 8.0;
                factors.add(new MetricFactor("hn.metric.stab.food_adequate", String.valueOf(totalNpcs), 8.0));
            }
            if (totalNpcs > 0) {
                if (totalBeds >= totalNpcs) {
                    total += 4.0;
                    factors.add(new MetricFactor("hn.metric.stab.housing_adequate", totalBeds + "/" + totalNpcs, 4.0));
                } else {
                    double deficitRatio = (double) (totalNpcs - totalBeds) / Math.max(1, totalNpcs);
                    double pen = -Math.min(8.0, Math.round(deficitRatio * 10.0));
                    if (pen < 0) {
                        total += pen;
                        factors.add(new MetricFactor("hn.metric.stab.housing_shortage", totalBeds + "/" + totalNpcs, pen));
                    }
                }
            }
        }

        // 4. Public Service Availability (CityEvaluation PUBLIC_BUILDINGS average across member towns)
        int evalCount = 0;
        double pubServiceSum = 0.0;
        for (Town t : towns) {
            CityEvaluation ev = world.evaluation(t.id());
            if (ev != null) {
                evalCount++;
                pubServiceSum += ev.draft().score(CityEvaluation.Category.PUBLIC_BUILDINGS);
            }
        }
        if (evalCount > 0) {
            double avgPub = pubServiceSum / evalCount; // out of 20
            double pubDelta = Math.max(-4.0, Math.min(8.0, (avgPub - 8.0) * 0.65));
            if (Math.abs(pubDelta) >= 0.5) {
                total += pubDelta;
                factors.add(new MetricFactor("hn.metric.stab.public_services",
                        String.format(Locale.ROOT, "%.1f/20", avgPub), round1(pubDelta)));
            }
        }

        // 4b. Funded Operational PUBLIC Service Plots & Funded Public Housing (real treasury-backed)
        if (dev.zeorez.historicalnations.property.PropertyConfig.allowPublicHousingSatisfaction()) {
            int fundedPub = world.propertyMarket.countOperationalPublicFacilities(nationId);
            if (fundedPub > 0) {
                double maxBonusPts = Math.min(8.0, dev.zeorez.historicalnations.property.PropertyConfig.maxPublicServiceSatisfactionBonus() * 100.0);
                double facBonus = Math.min(maxBonusPts, fundedPub * 1.5);
                if (facBonus >= 0.5) {
                    total += facBonus;
                    factors.add(new MetricFactor("hn.metric.stab.funded_public_plots",
                            String.valueOf(fundedPub), round1(facBonus)));
                }
            }
        }

        // 5. Economic Performance (Treasury reserves & currency inflation)
        if (!world.isLedgerLocked()) {
            long treasury = world.nationTreasuryBalance(nationId, null);
            if (treasury > 0) {
                double econBonus = Math.min(6.0, Math.log10(treasury + 10.0) * 1.5);
                total += econBonus;
                factors.add(new MetricFactor("hn.metric.stab.treasury_healthy", String.valueOf(treasury), round1(econBonus)));
            } else {
                total -= 4.0;
                factors.add(new MetricFactor("hn.metric.stab.treasury_empty", "0", -4.0));
            }
            int inflationBps = world.nationInflationBps(nationId);
            if (inflationBps > 500) { // > 5% inflation
                double infPen = -Math.min(12.0, (inflationBps - 500) / 150.0);
                total += infPen;
                factors.add(new MetricFactor("hn.metric.stab.inflation",
                        String.format(Locale.ROOT, "%.2f%%", inflationBps / 100.0), round1(infPen)));
            }
        }

        // 6. Government Transitions & Caretaker / Political Crisis state
        if (state.activeReform != null && state.activeReform.status == ReformStatus.TRANSITIONING) {
            total -= 10.0;
            factors.add(new MetricFactor("hn.metric.stab.transition", state.activeReform.targetIdeology, -10.0));
        }
        var parl = world.parliaments.getByNation(nationId);
        if (parl != null && parl.cabinet.status == ParliamentModels.CabinetStatus.CARETAKER) {
            total -= 6.0;
            factors.add(new MetricFactor("hn.metric.stab.caretaker", "", -6.0));
        }

        // 7. Unfulfilled Mandatory Election Obligation
        if (ElectionPolicyResolver.isMandatoryElectionOverdue(world, nationId, System.currentTimeMillis())) {
            total -= 18.0;
            factors.add(new MetricFactor("hn.metric.stab.election_overdue", "", -18.0));
        }

        // 8. Warfare & Diplomacy Conditions
        var activeWars = world.wars.ongoingWarsOfNation(nationId);
        if (!activeWars.isEmpty()) {
            double warPen = -Math.min(15.0, activeWars.size() * 7.0);
            total += warPen;
            factors.add(new MetricFactor("hn.metric.stab.active_wars", String.valueOf(activeWars.size()), warPen));
        } else {
            int allies = world.wars.alliesOf(nationId).size();
            if (allies > 0) {
                double allyBonus = Math.min(5.0, allies * 2.0);
                total += allyBonus;
                factors.add(new MetricFactor("hn.metric.stab.alliances", String.valueOf(allies), allyBonus));
            }
        }

        // 9. Temporary Event / Reform Stability Delta (decays over historical days)
        if (Math.abs(state.temporaryStabilityDelta) >= 0.5) {
            total += state.temporaryStabilityDelta;
            factors.add(new MetricFactor("hn.metric.stab.recent_events", "", round1(state.temporaryStabilityDelta)));
        }

        int clamped = (int) Math.round(Math.max(0.0, Math.min(100.0, total)));
        if (state.cachedStability != clamped) {
            state.cachedStability = clamped;
        }
        return new MetricSnapshot(clamped, List.copyOf(factors));
    }

    // =========================================================================
    // 2. GOVERNMENT LEGITIMACY (0–100)
    // =========================================================================

    public static MetricSnapshot computeLegitimacy(MinecraftServer server, WorldRegistry world, UUID nationId) {
        List<MetricFactor> factors = new ArrayList<>();
        double total = 50.0;
        factors.add(new MetricFactor("hn.metric.base", "", 50.0));

        if (world == null || nationId == null || world.getNationById(nationId).isEmpty()) {
            return new MetricSnapshot(50, List.copyOf(factors));
        }

        CompoundTag office = world.politics.officeTag(nationId);
        Politics.Government gov = world.politics.government(nationId);
        NationPoliticalState state = world.politics.politicalState(nationId);
        ComputedNationalModifiers mods = NationalModifierEngine.get(world, nationId);
        var parl = world.parliaments.getByNation(nationId);

        // 1. Ideology & Policy Legitimacy modifier
        double modLegit = mods.flat(ModifierType.POLITICAL_LEGITIMACY);
        if (Math.abs(modLegit) >= 0.05) {
            total += modLegit;
            factors.add(new MetricFactor("hn.metric.legit.ideology_policies", mods.ideologyId(), modLegit));
        }

        // 2. Government-specific institutional legitimacy
        if (gov == null) {
            total -= 10.0;
            factors.add(new MetricFactor("hn.metric.legit.unconfigured", "", -10.0));
        } else {
            switch (gov) {
                case PRESIDENTIAL_REPUBLIC, PARLIAMENTARY_REPUBLIC -> {
                    // Electoral mandate from election history
                    int completedElections = countCompletedElections(office);
                    if (completedElections > 0) {
                        double mandate = Math.min(14.0, 8.0 + completedElections * 2.0);
                        total += mandate;
                        factors.add(new MetricFactor("hn.metric.legit.electoral_mandate", String.valueOf(completedElections), mandate));
                    } else {
                        total -= 5.0;
                        factors.add(new MetricFactor("hn.metric.legit.no_election_yet", "", -5.0));
                    }
                    // Constitution & Parliament confidence
                    if (parl != null && parl.constitution != null) {
                        total += 8.0;
                        factors.add(new MetricFactor("hn.metric.legit.constitution", "v" + parl.constitution.version, 8.0));
                        if (parl.cabinet.status == ParliamentModels.CabinetStatus.ACTIVE && parl.cabinet.confidenceGranted) {
                            total += 10.0;
                            factors.add(new MetricFactor("hn.metric.legit.parliament_confidence", "", 10.0));
                        } else if (parl.cabinet.status == ParliamentModels.CabinetStatus.CARETAKER) {
                            total -= 8.0;
                            factors.add(new MetricFactor("hn.metric.legit.caretaker", "", -8.0));
                        }
                    }
                }
                case CONSTITUTIONAL_MONARCHY -> {
                    if (office.hasUUID("monarch")) {
                        total += 10.0;
                        factors.add(new MetricFactor("hn.metric.legit.monarch_reign", "", 10.0));
                        if (office.hasUUID("heir")) {
                            total += 6.0;
                            factors.add(new MetricFactor("hn.metric.legit.heir_designated", "", 6.0));
                        } else {
                            total -= 8.0;
                            factors.add(new MetricFactor("hn.metric.legit.no_heir", "", -8.0));
                        }
                    }
                    if (parl != null && parl.cabinet.status == ParliamentModels.CabinetStatus.ACTIVE) {
                        total += 10.0;
                        factors.add(new MetricFactor("hn.metric.legit.parliament_confidence", "", 10.0));
                    }
                }
                case ABSOLUTE_MONARCHY -> {
                    if (office.hasUUID("monarch")) {
                        total += 14.0;
                        factors.add(new MetricFactor("hn.metric.legit.monarch_reign", "", 14.0));
                        if (office.hasUUID("heir")) {
                            total += 10.0;
                            factors.add(new MetricFactor("hn.metric.legit.heir_designated", "", 10.0));
                        } else {
                            total -= 16.0;
                            factors.add(new MetricFactor("hn.metric.legit.no_heir", "", -16.0));
                        }
                    } else {
                        total -= 20.0;
                        factors.add(new MetricFactor("hn.metric.legit.vacant_throne", "", -20.0));
                    }
                }
                case ONE_PARTY_STATE -> {
                    String ruling = office.getString("ruling");
                    CompoundTag party = office.getCompound("parties").getCompound(ruling);
                    if (!ruling.isBlank() && !party.isEmpty()) {
                        total += 10.0;
                        factors.add(new MetricFactor("hn.metric.legit.official_party", party.getString("name"), 10.0));
                        String stateIdeo = office.getString("ideology");
                        if (!stateIdeo.isBlank() && stateIdeo.equalsIgnoreCase(party.getString("ideology"))) {
                            total += 6.0;
                            factors.add(new MetricFactor("hn.metric.legit.party_ideology_aligned", stateIdeo, 6.0));
                        } else {
                            total -= 6.0;
                            factors.add(new MetricFactor("hn.metric.legit.party_ideology_mismatch", "", -6.0));
                        }
                    } else {
                        total -= 14.0;
                        factors.add(new MetricFactor("hn.metric.legit.no_official_party", "", -14.0));
                    }
                }
                case MILITARY_GOVERNMENT -> {
                    boolean atWar = !world.wars.ongoingWarsOfNation(nationId).isEmpty();
                    if (atWar) {
                        total += 12.0;
                        factors.add(new MetricFactor("hn.metric.legit.wartime_command", "", 12.0));
                    } else {
                        total -= 8.0;
                        factors.add(new MetricFactor("hn.metric.legit.peacetime_junta", "", -8.0));
                    }
                    if (server != null) {
                        var mp = Manpower.of(server, nationId);
                        if (mp.soldiers() > 0) {
                            double armyLegit = Math.min(10.0, mp.soldiers() * 2.0);
                            total += armyLegit;
                            factors.add(new MetricFactor("hn.metric.legit.military_strength", String.valueOf(mp.soldiers()), armyLegit));
                        }
                    }
                }
            }
        }

        // 3. Overdue mandatory election penalty
        if (ElectionPolicyResolver.isMandatoryElectionOverdue(world, nationId, System.currentTimeMillis())) {
            total -= 22.0;
            factors.add(new MetricFactor("hn.metric.legit.election_overdue", "", -22.0));
        }

        // 4. Ruling Ideology Popular Support alignment bonus/penalty
        PopularityBreakdown pop = computePopularity(server, world, nationId);
        String stateIdeo = mods.ideologyId();
        int supportBps = pop.totalBps().getOrDefault(stateIdeo, 0);
        double popDelta = ((supportBps / 100.0) - 35.0) * 0.25; // >35% gives bonus up to +16, <35% gives penalty down to -9
        popDelta = Math.max(-10.0, Math.min(12.0, popDelta));
        if (Math.abs(popDelta) >= 0.5) {
            total += popDelta;
            factors.add(new MetricFactor("hn.metric.legit.popular_support",
                    String.format(Locale.ROOT, "%.1f%%", supportBps / 100.0), round1(popDelta)));
        }

        int clamped = (int) Math.round(Math.max(0.0, Math.min(100.0, total)));
        if (state.cachedLegitimacy != clamped) {
            state.cachedLegitimacy = clamped;
        }
        return new MetricSnapshot(clamped, List.copyOf(factors));
    }

    private static int countCompletedElections(CompoundTag office) {
        int count = 0;
        CompoundTag history = office.getCompound("history");
        for (String k : history.getAllKeys()) {
            String st = history.getCompound(k).getString("status");
            if ("COMPLETED".equals(st) || "PARLIAMENT_COMPLETED".equals(st)) count++;
        }
        return count;
    }

    // =========================================================================
    // 3. IDEOLOGICAL POPULARITY (STRICTLY SUMS TO 10,000 BPS = 100.00%)
    // =========================================================================

    /** Lets a citizen voluntarily declare their personal ideological preference (with historical-day anti-manipulation cooldown). */
    public static void setPlayerPreference(WorldRegistry world, UUID nationId, UUID playerId, String ideologyId) {
        if (!world.isPlayerCitizenOfNation(playerId, nationId)) {
            throw new IllegalArgumentException("You must be a citizen of this nation to register a political preference.");
        }
        IdeologyDefinition def = IdeologyRegistry.getExact(ideologyId);
        if (def == null || !IdeologyRegistry.isEnabledForServer(def.id())) {
            throw new IllegalArgumentException("Unknown or disabled ideology: " + ideologyId);
        }
        NationPoliticalState st = world.politics.politicalState(nationId);
        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        long until = st.playerPreferenceCooldownUntilHistSec.getOrDefault(playerId, NationPoliticalState.UNSET_HIST_SEC);
        if (until != NationPoliticalState.UNSET_HIST_SEC && until > nowHist && !def.id().equals(st.playerPreferences.get(playerId))) {
            long daysLeft = Math.max(1L, (until - nowHist + 86_399L) / 86_400L);
            throw new IllegalArgumentException("Political preference change is on cooldown (" + daysLeft + " historical days remaining).");
        }
        st.playerPreferences.put(playerId, def.id());
        st.playerPreferenceCooldownUntilHistSec.put(playerId, nowHist + PREF_COOLDOWN_HIST_SEC);
        world.politicalDataChanged();
    }

    /**
     * Computes exact HOI4-inspired ideological popularity breakdown:
     * - Real player party membership, voluntary political preferences, and latest real election results.
     * - Clearly identified simulated NPC population estimates (NEVER falsely presented as real player votes).
     * - Total displayed popularity ALWAYS sums strictly to 10,000 bps (100.00%).
     */
    public static PopularityBreakdown computePopularity(MinecraftServer server, WorldRegistry world, UUID nationId) {
        List<IdeologyDefinition> allDefs = IdeologyRegistry.all();
        List<String> keys = allDefs.stream().map(IdeologyDefinition::id).toList();
        if (world == null || nationId == null || world.getNationById(nationId).isEmpty()) {
            Map<String, Integer> fallback = allocateExactBps(keys, Map.of("NON_ALIGNED", 1.0));
            return new PopularityBreakdown(fallback, Map.of(), fallback, Map.of(), 0, 0, 0, 0, TOTAL_BPS, List.of());
        }

        CompoundTag office = world.politics.officeTag(nationId);
        NationPoliticalState st = world.politics.politicalState(nationId);
        String stateIdeo = office.getString("ideology");
        if (stateIdeo == null || stateIdeo.isBlank() || !IdeologyRegistry.exists(stateIdeo)) stateIdeo = "NON_ALIGNED";
        String rulingPid = office.getString("ruling");
        var parl = world.parliaments.getByNation(nationId);
        if (parl != null && !parl.cabinet.rulingPartyId.isBlank()) {
            rulingPid = parl.cabinet.rulingPartyId;
        }

        // --- A. Real Player Data (Party Membership + Voluntary Preference + Latest Real Votes) ---
        List<UUID> citizens = new ArrayList<>();
        for (Town t : world.getNationTowns(nationId)) {
            citizens.addAll(world.members(t.id()));
        }
        int realPlayers = citizens.size();
        Map<String, Double> playerWeights = new LinkedHashMap<>();
        for (String k : keys) playerWeights.put(k, 0.0);

        int rulingMembers = 0;
        int oppositionMembers = 0;
        int independentMembers = 0;

        for (UUID uid : citizens) {
            CompoundTag party = world.politics.partyOf(nationId, uid);
            if (party != null && !party.isEmpty()) {
                String pid = party.getString("id");
                String pIdeo = normalizeIdeologyId(party.getString("ideology"));
                playerWeights.merge(pIdeo, 1.0, Double::sum);
                if (pid.equals(rulingPid) || (parl != null && parl.cabinet.coalitionPartyIds.contains(pid))) {
                    rulingMembers++;
                } else {
                    oppositionMembers++;
                }
            } else {
                independentMembers++;
                String pref = st.playerPreferences.get(uid);
                if (pref != null && IdeologyRegistry.exists(pref)) {
                    playerWeights.merge(pref, 1.0, Double::sum);
                } else {
                    playerWeights.merge("NON_ALIGNED", 1.0, Double::sum);
                }
            }
        }

        // Blend recent real election ballot shares (capped at 35% of real-player signal so current party changes still respond)
        String latestId = office.getString("latest");
        if (!latestId.isBlank()) {
            CompoundTag rec = office.getCompound("history").getCompound(latestId);
            int voted = rec.getInt("voted");
            if (voted > 0 && realPlayers > 0) {
                CompoundTag choices = rec.getCompound("choices");
                double voteScale = Math.min(realPlayers * 0.5, voted);
                for (String ck : choices.getAllKeys()) {
                    CompoundTag c = choices.getCompound(ck);
                    int v = c.getInt("votes");
                    if (v > 0) {
                        String cIdeo = normalizeIdeologyId(c.getString("ideology"));
                        playerWeights.merge(cIdeo, ((double) v / voted) * voteScale, Double::sum);
                    }
                }
            }
        }

        Map<String, Integer> playerBps = realPlayers > 0
                ? allocateExactBps(keys, playerWeights)
                : zeroMap(keys);

        // --- B. Simulated NPC Population Data (explicitly tracked & separated!) ---
        int npcCount = 0;
        if (server != null) {
            PopulationData pop = PopulationData.get(server);
            var counts = pop.mapCounts();
            for (Town t : world.getNationTowns(nationId)) {
                var c = counts.get(t.id());
                if (c != null) npcCount += c.citizens();
            }
        }
        ensureNpcWeightsInitialized(st, stateIdeo, keys);
        Map<String, Integer> npcBps = allocateExactBps(keys, st.npcPopularityWeights);

        // --- C. Combined National Popularity (Bounded Weighting: Real Players always primary!) ---
        // When NPC simulation is enabled and NPCs exist, NPCs contribute at most 40% (scaled smoothly by population size),
        // ensuring real players always carry at least 60% weight (or 100% when no NPCs or simulation disabled).
        double npcShare = 0.0;
        if (PoliticsConfig.npcPopularitySimulationEnabled() && npcCount > 0) {
            if (realPlayers == 0) {
                npcShare = 1.0;
            } else {
                npcShare = Math.min(0.40, (double) npcCount / (double) (npcCount + realPlayers * 15));
            }
        }
        double playerShare = 1.0 - npcShare;

        Map<String, Double> combined = new LinkedHashMap<>();
        for (String k : keys) {
            double pVal = realPlayers > 0 ? playerBps.getOrDefault(k, 0) : (k.equals(stateIdeo) ? 6000.0 : (k.equals("NON_ALIGNED") ? 4000.0 : 0.0));
            double nVal = npcBps.getOrDefault(k, 0);
            combined.put(k, pVal * playerShare + nVal * npcShare);
        }
        Map<String, Integer> totalBps = allocateExactBps(keys, combined);

        // Ruling / Opposition / Independent split (strictly summing to 10000 bps)
        Map<String, Double> splitWeights = new LinkedHashMap<>();
        if (realPlayers > 0) {
            splitWeights.put("RULING", (double) rulingMembers);
            splitWeights.put("OPPOSITION", (double) oppositionMembers);
            splitWeights.put("INDEPENDENT", (double) independentMembers);
        } else {
            splitWeights.put("RULING", 0.0);
            splitWeights.put("OPPOSITION", 0.0);
            splitWeights.put("INDEPENDENT", 1.0);
        }
        Map<String, Integer> splitBps = allocateExactBps(List.of("RULING", "OPPOSITION", "INDEPENDENT"), splitWeights);

        // Historical trend delta compared against earliest recent snapshot (or last snapshot)
        Map<String, Integer> trend = new LinkedHashMap<>();
        if (!st.popularityHistory.isEmpty()) {
            PopularityHistoryPoint prev = st.popularityHistory.get(Math.max(0, st.popularityHistory.size() - 2));
            for (String k : keys) {
                int diff = totalBps.getOrDefault(k, 0) - prev.bpsByIdeology().getOrDefault(k, 0);
                if (diff != 0) trend.put(k, diff);
            }
        }

        return new PopularityBreakdown(
                totalBps,
                playerBps,
                npcCount > 0 ? npcBps : zeroMap(keys),
                Collections.unmodifiableMap(trend),
                realPlayers,
                npcCount,
                splitBps.getOrDefault("RULING", 0),
                splitBps.getOrDefault("OPPOSITION", 0),
                splitBps.getOrDefault("INDEPENDENT", 0),
                List.copyOf(st.popularityHistory)
        );
    }

    /** Advances bounded NPC population ideological drift and records historical snapshots on HNC calendar days. */
    public static void tickDailyDrift(MinecraftServer server, WorldRegistry world, UUID nationId, long currentHistSec) {
        NationPoliticalState st = world.politics.politicalState(nationId);
        // Handle backward admin calendar jumps safely without corrupting timers
        if (st.lastPopularityDriftHistSec != NationPoliticalState.UNSET_HIST_SEC && st.lastPopularityDriftHistSec > currentHistSec) {
            st.lastPopularityDriftHistSec = currentHistSec;
        }
        if (st.lastStabilityDecayHistSec != NationPoliticalState.UNSET_HIST_SEC && st.lastStabilityDecayHistSec > currentHistSec) {
            st.lastStabilityDecayHistSec = currentHistSec;
        }

        // Decay temporary stability delta gently toward 0 (1.0 point per historical day)
        if (st.lastStabilityDecayHistSec == NationPoliticalState.UNSET_HIST_SEC) {
            st.lastStabilityDecayHistSec = currentHistSec;
        } else if (currentHistSec - st.lastStabilityDecayHistSec >= 86_400L) {
            long days = Math.min(30L, (currentHistSec - st.lastStabilityDecayHistSec) / 86_400L);
            st.lastStabilityDecayHistSec += days * 86_400L;
            if (Math.abs(st.temporaryStabilityDelta) > 0.01) {
                double step = days * 1.0;
                if (st.temporaryStabilityDelta > 0) st.temporaryStabilityDelta = Math.max(0.0, st.temporaryStabilityDelta - step);
                else st.temporaryStabilityDelta = Math.min(0.0, st.temporaryStabilityDelta + step);
                NationalModifierEngine.invalidate(nationId);
            }
        }

        // Drift NPC popularity slowly once per historical day (strictly bounded max +/- 1.5% per day!)
        if (st.lastPopularityDriftHistSec == NationPoliticalState.UNSET_HIST_SEC) {
            st.lastPopularityDriftHistSec = currentHistSec;
            recordPopularitySnapshot(server, world, nationId, st, currentHistSec);
            return;
        }
        long elapsed = currentHistSec - st.lastPopularityDriftHistSec;
        if (elapsed < 86_400L) return;
        long days = Math.min(14L, elapsed / 86_400L);
        st.lastPopularityDriftHistSec += days * 86_400L;

        List<String> keys = IdeologyRegistry.all().stream().map(IdeologyDefinition::id).toList();
        String stateIdeo = normalizeIdeologyId(world.politics.stateIdeology(nationId));
        ensureNpcWeightsInitialized(st, stateIdeo, keys);

        int stability = computeStability(server, world, nationId).score();
        int legitimacy = computeLegitimacy(server, world, nationId).score();
        // Bounded daily drift: healthy nation gently reinforces state ideology; low stability pushes NPCs toward NON_ALIGNED/opposition
        double driftStrength = Math.min(0.08, days * 0.012);
        String target = (stability >= 55 && legitimacy >= 50) ? stateIdeo : "NON_ALIGNED";
        for (String k : keys) {
            double cur = st.npcPopularityWeights.getOrDefault(k, 0.0);
            double goal = k.equals(target) ? 0.55 : (k.equals(stateIdeo) ? 0.25 : 0.20 / Math.max(1, keys.size() - 1));
            double next = cur + (goal - cur) * driftStrength;
            st.npcPopularityWeights.put(k, Math.max(0.01, Math.min(0.85, next)));
        }
        recordPopularitySnapshot(server, world, nationId, st, currentHistSec);
    }

    private static void recordPopularitySnapshot(MinecraftServer server, WorldRegistry world, UUID nationId, NationPoliticalState st, long histSec) {
        PopularityBreakdown pop = computePopularity(server, world, nationId);
        st.popularityHistory.add(new PopularityHistoryPoint(histSec, pop.totalBps()));
        while (st.popularityHistory.size() > 30) {
            st.popularityHistory.remove(0);
        }
        world.politicalDataChanged();
    }

    private static void ensureNpcWeightsInitialized(NationPoliticalState st, String stateIdeo, List<String> keys) {
        if (!st.npcPopularityWeights.isEmpty()) return;
        for (String k : keys) {
            if (k.equals(stateIdeo)) st.npcPopularityWeights.put(k, 0.52);
            else if (k.equals("NON_ALIGNED")) st.npcPopularityWeights.put(k, 0.20);
            else st.npcPopularityWeights.put(k, 0.28 / Math.max(1, keys.size() - 2));
        }
    }

    private static String normalizeIdeologyId(String raw) {
        if (raw == null || raw.isBlank()) return "NON_ALIGNED";
        String up = raw.trim().toUpperCase(Locale.ROOT);
        return IdeologyRegistry.exists(up) ? up : "NON_ALIGNED";
    }

    private static Map<String, Integer> zeroMap(List<String> keys) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, 0);
        return Collections.unmodifiableMap(out);
    }

    /**
     * Exact Largest Remainder allocation over {@code 10_000} basis points (100.00%).
     * Guarantees sum of all returned entries == 10_000 with deterministic tie-breaking.
     */
    public static Map<String, Integer> allocateExactBps(List<String> keys, Map<String, Double> weights) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (keys.isEmpty()) return result;

        double sum = 0.0;
        for (String k : keys) {
            double w = Math.max(0.0, weights.getOrDefault(k, 0.0));
            if (Double.isFinite(w)) sum += w;
        }
        if (sum <= 0.0) {
            String defKey = keys.contains("NON_ALIGNED") ? "NON_ALIGNED" : keys.get(0);
            for (String k : keys) result.put(k, k.equals(defKey) ? TOTAL_BPS : 0);
            return Collections.unmodifiableMap(result);
        }

        record Rem(String key, int floor, double frac) {}
        List<Rem> rems = new ArrayList<>(keys.size());
        int assigned = 0;
        for (String k : keys) {
            double w = Math.max(0.0, weights.getOrDefault(k, 0.0));
            double exact = (w / sum) * TOTAL_BPS;
            int fl = (int) Math.floor(exact);
            rems.add(new Rem(k, fl, exact - fl));
            result.put(k, fl);
            assigned += fl;
        }
        int remaining = TOTAL_BPS - assigned;
        rems.sort(Comparator.comparingDouble(Rem::frac).reversed().thenComparing(Rem::key));
        for (int i = 0; i < remaining && i < rems.size(); i++) {
            String k = rems.get(i).key();
            result.put(k, result.get(k) + 1);
        }
        return Collections.unmodifiableMap(result);
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
