# Historical Nations Core — Political & Ideological Balancing Guide

This document outlines the initial balancing profiles across all nine core ideologies, explains every trade-off, and documents the server administrator tuning levers available in `historical_nations-politics.toml` and JSON definitions.

---

## 1. Core Balancing Philosophy

1. **Moderate, Meaningful Margins (5–15%):** Baseline ideology modifiers remain within realistic strategic margins so player skill, industrial design, diplomacy, and logistics remain decisive.
2. **Every Ideology Has Real Trade-Offs:** No ideology is universally optimal. Production, trade, welfare, recruitment, and stability advantages are counterbalanced by real fiscal upkeep, administrative overhead, ownership restrictions, reform friction, or diplomatic constraints.
3. **Anti-Exploit Safeguards:**
   - **No Ideology-Switching Exploits:** Switching ideologies requires constitutional approval (Parliament / Referendum / Party Congress), a multi-day HNC Historical Calendar caretaker transition (with `-5%` production and `+8%` admin cost), a stability penalty, and a 90-historical-day cooldown.
   - **No Stacked Runaway Modifiers:** All percentage modifiers are deduplicated per source and hard-capped by `maxModifierAbsolutePercent` (default `±25%`).
   - **Strict Factory Ownership Isolation:** Switching to Communism will never buff private citizen workshops; switching to Liberalism will never buff state-owned mills.

---

## 2. Ideology Profile Comparison Matrix

| Ideology | Primary Strengths | Balancing Trade-Offs | Reform Days / Cooldown / Stability |
|---|---|---|---|
| **Liberalism** | Trade `+12%`, Private Factories `+12%`, Diplomatic Flexibility `+10%`, Immigration `+8%`, Research API `+6%`, Reform Speed `-10%` | Public Factories `-8%`, Gov Expenditure `+8%`, Recruitment `-5%` | 12d / 30d / -8 |
| **Conservatism** | Stability `+8`, Legitimacy `+6`, Tax Efficiency `+10%`, Admin Costs `-8%`, Infra Maint `-5%`, Agriculture `+5%` | Reform Duration `+20%`, Immigration `-4%` | 18d / 40d / -10 |
| **Social Democracy** | Satisfaction `+14%`, Immigration `+12%`, Legitimacy `+6`, Stability `+4`, Public & Private Factories `+5%` each, Research API `+4%` | Gov Expenditure `+14%`, Admin Costs `+8%`, Military Upkeep `+6%` | 14d / 30d / -8 |
| **Socialism** | Public Factories `+12%`, Construction `+8%`, Satisfaction `+8%`, Infra Maint `-8%`, Agriculture `+6%` | Admin Costs `+10%`, Gov Expenditure `+8%`, Private Factories `-10%`, Trade `-5%` | 16d / 35d / -12 |
| **Communism** | Public Factories `+14%`, Construction `+10%`, Recruitment `+10%`, Infra Maint `-10%`, Industrial Prod `+6%`, Agriculture `+4%` | Admin Costs `+14%`, Gov Expenditure `+10%`, Private Factories `-14%`, Trade `-10%`, Diplomacy `-12%`, Satisfaction `-4%` | 20d / 45d / -15 |
| **Fascism** | Industrial Prod `+8%`, Recruitment `+12%`, Construction `+8%`, Reform Speed `-12%` | Military Upkeep `+14%`, Diplomacy `-16%`, Stability `-8`, Satisfaction `-10%`, Immigration `-12%`, Trade `-8%`, Admin Costs `+6%` | 18d / 45d / -16 |
| **Monarchism** | Legitimacy `+12`, Stability `+8`, Tax Efficiency `+6%`, Agriculture `+6%`, Diplomacy `+4%` | Reform Duration `+15%`, Gov Expenditure `+6%`, Private Factories `-4%`, **No-Heir Succession Crisis** (`-10` Legitimacy / `-6` Stability) | 16d / 40d / -12 |
| **Nationalism** | Industrial Prod `+8%`, Agriculture `+8%`, Recruitment `+8%`, Construction `+6%`, Stability `+6`, Public & Private Factories `+4%` each | Trade `-10%`, Immigration `-8%`, Diplomacy `-8%`, Military Upkeep `+6%` | 14d / 35d / -10 |
| **Non-Aligned** | Diplomatic Flexibility `+12%`, Trade `+5%`, Stability `+4`, Reform Speed `-15%`, All 6 governments & broadest policies | No high specialization bonuses in industry, welfare, or military | 10d / 20d / -6 |

---

## 3. Server Administrator Configuration Reference (`historical_nations-politics.toml` `[ideology]`)

| Key | Default | Description |
|---|---|---|
| `enableModifiers` | `true` | Master toggle for functional national gameplay modifiers. |
| `enableStabilitySystem` | `true` | Enables stability feedback modifiers on industry, taxes, and reform duration. |
| `enableNpcPopularitySimulation` | `true` | Blends clearly separated simulated NPC population support (capped ≤40% weight) with real player data. |
| `enforceGovernmentCompatibility` | `true` | Enforces ideology-to-government compatibility rules unless overridden by an admin. |
| `useNeutralIconPack` | `false` | Switches all clients from Historical Wikimedia emblems to the Neutral Icon Pack (ideal for regions with historical symbol restrictions). |
| `maxModifierAbsolutePercent` | `25` | Hard server-wide cap (`±%`) on any single percentage modifier. |
| `maxDemocraticTermDays` | `30` | Hard upper limit on democratic election term lengths (prevents permanent term extensions). |
| `defaultReformDurationHistoricalDays` | `14` | Default transition length in HNC historical calendar days. |
| `ideologyReformCooldownHistoricalDays` | `90` | Minimum HNC historical calendar days between completed ideology transitions. |
| `requireParliamentApprovalForReforms` | `true` | Routes reforms through Parliament when a non-advisory Parliament exists. |
| `allowDeferredReformDuringElection` | `true` | Safely queues reforms initiated during an active ballot instead of failing or cancelling ballots. |
| `baseMaxAlliancesPerNation` | `4` | Base diplomatic alliance slot count scaled by `DIPLOMATIC_FLEXIBILITY` (`0` = unlimited). |
| `enforceIdeologicalAllianceRestrictions` | `true` | Enforces hostile diplomatic group restrictions (e.g., Fascism vs. Communism). |
| `dailySoldierTreasuryUpkeep` | `0` | Optional daily treasury upkeep per active soldier (default `0` preserves legacy economy; scaled by `MILITARY_MAINTENANCE_EXPENDITURE` when >0). |
| `disabledIdeologies` | `[]` | List of ideology IDs disabled server-wide (e.g. `["FASCISM"]`). |

Live runtime overrides are also available via `/hnc admin ideology ...` and the **Admin** tab of `PoliticalOverviewScreen` with persistent audit logging.
