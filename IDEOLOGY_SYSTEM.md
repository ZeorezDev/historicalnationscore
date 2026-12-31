# Historical Nations Core — Comprehensive Ideology, Government & Political System

This document describes the architecture, gameplay systems, constitutional rules, and server administration controls introduced by the Comprehensive Ideology, Government & Political System Rework for **Historical Nations Core** (Minecraft Forge 1.20.1, Java 17, 1936–1950 historical campaign).

---

## 1. Conceptual Separation of Political Institutions

Historical Nations Core explicitly separates four distinct, interconnected political concepts instead of collapsing every ideology into one rigid template:

1. **National Ideology** (`IdeologyDefinition` in `IdeologyRegistry`) — defines the state's ideological identity, baseline gameplay modifiers, compatible government forms, diplomatic alignment group, default economic model, and transition requirements.
2. **Government Structure** (`Politics.Government`) — preserves all six historical government types:
   - `PRESIDENTIAL_REPUBLIC`
   - `PARLIAMENTARY_REPUBLIC`
   - `CONSTITUTIONAL_MONARCHY`
   - `ABSOLUTE_MONARCHY`
   - `ONE_PARTY_STATE`
   - `MILITARY_GOVERNMENT`
3. **Economic Ownership & National Policies** (`EconomicModel` & 15 `PolicyDomain` categories in `NationalPolicyCatalog`) — configurable through legitimate constitutional/parliamentary procedures using strictly whitelisted gameplay effects.
4. **Ruling Political Party** (`Politics` party registry) — preserves custom party names, abbreviations, HEX colors, and uploaded 256×256 party logos (`PartyLogoStorage`), visually distinct from national ideological emblems.

> All political ideologies are presented in a neutral historical context (1936–1950). Gameplay modifiers are mechanical balancing abstractions, not value judgments or factual claims about real-world ideologies.

---

## 2. Data-Driven Ideology Registry

The nine core ideologies are defined via validated JSON files under `src/main/resources/data/historical_nations/ideologies/`:

| Ideology ID | Default Government | Compatible Governments | Default Economic Model |
|---|---|---|---|
| `LIBERALISM` | `PRESIDENTIAL_REPUBLIC` | Presidential Republic, Parliamentary Republic, Constitutional Monarchy | `FREE_MARKET` |
| `CONSERVATISM` | `PARLIAMENTARY_REPUBLIC` | Presidential Republic, Parliamentary Republic, Constitutional Monarchy, Absolute Monarchy | `MIXED_ECONOMY` |
| `SOCIAL_DEMOCRACY` | `PARLIAMENTARY_REPUBLIC` | Parliamentary Republic, Presidential Republic, Constitutional Monarchy | `MIXED_ECONOMY` |
| `SOCIALISM` | `PARLIAMENTARY_REPUBLIC` | Parliamentary Republic, Presidential Republic, Constitutional Monarchy, One-Party State | `COOPERATIVE_PUBLIC` |
| `COMMUNISM` | `ONE_PARTY_STATE` | One-Party State, Parliamentary Republic | `STATE_PLANNED` |
| `FASCISM` | `ONE_PARTY_STATE` | One-Party State, Military Government | `STATE_PLANNED` |
| `MONARCHISM` | `CONSTITUTIONAL_MONARCHY` | Constitutional Monarchy, Absolute Monarchy | `MIXED_ECONOMY` |
| `NATIONALISM` | `PRESIDENTIAL_REPUBLIC` | Presidential Republic, Parliamentary Republic, Constitutional Monarchy, One-Party State, Military Government | `NATIONAL_PROTECTIONIST` |
| `NON_ALIGNED` | `PARLIAMENTARY_REPUBLIC` | All six government types | `MIXED_ECONOMY` |

### Server Extensibility & Safe Reloading
Administrators can override existing ideologies or introduce new custom ideologies by placing validated JSON files in:
- `<server>/config/historical_nations/ideologies/*.json`
- `<world>/serverconfig/historical_nations/ideologies/*.json`

Every file is validated before loading (`id` format `[A-Z0-9_]{2,32}`, valid HEX colors, valid modifier keys within hard safety bounds, compatible `defaultGovernment`, valid whitelisted default policies). Malformed files are rejected with clear error messages without corrupting active definitions.

---

## 3. Authoritative Election Policy Resolver

`ElectionPolicyResolver` enforces electoral policy server-side across all commands, GUIs, Parliament procedures, and physical ballot box handlers using three modes: `MANDATORY`, `OPTIONAL`, and `DISABLED`.

| Government Type | Default Policy Mode | Notes & Safeguards |
|---|---|---|
| `PRESIDENTIAL_REPUBLIC` | `MANDATORY` (locked) | Periodic executive elections; leaders cannot disable or exceed `maxDemocraticTermDays` (default 30 days). |
| `PARLIAMENTARY_REPUBLIC` | `MANDATORY` (locked) | Periodic parliamentary elections; cannot downgrade Parliament to `advisoryOnly = true`. |
| `CONSTITUTIONAL_MONARCHY` | `MANDATORY` (locked) | Periodic parliamentary elections while preserving the hereditary monarch. |
| `ABSOLUTE_MONARCHY` | `DISABLED` (locked) | Public elections disabled by default; royal succession via designated heir. |
| `MILITARY_GOVERNMENT` | `DISABLED` (locked) | Public elections disabled by default; command succession via appointment. |
| `ONE_PARTY_STATE` | `OPTIONAL` (or `DISABLED` under `FASCISM`) | Configurable internal party / single-list elections under Socialism, Communism, Nationalism, Non-Aligned; competitive public elections disabled by default under the Fascism authoritarian preset. |

- **Server Administrator Overrides:** Administrators (OP level 3+) can explicitly override election policies or government compatibility per `(ideology, government)` pair via `/hnc admin ideology election <ideology> <government> <MANDATORY|OPTIONAL|DISABLED|DEFAULT>` or the Admin tab in `PoliticalOverviewScreen`.
- **Ballot System Preservation:** Physical polling desks, ballot boxes, secret ballot checkpoints, and D'Hondt proportional seat allocation remain intact and are enforced server-side.

---

## 4. Constitution & 15 Whitelisted National Policy Domains

All 15 policy domains in `NationalPolicyCatalog` are routed through `PoliticalReformService` and `LawEffectEngine` (`EffectKind.SET_NATIONAL_POLICY`) with precedence-safe repeal recomputation:

1. Electoral System (`ELECTORAL_SYSTEM`)
2. Government Term Duration (`TERM_DURATION`)
3. Political Party Rules (`POLITICAL_PARTY_RULES`)
4. Executive Authority (`EXECUTIVE_AUTHORITY`)
5. Parliamentary Authority (`PARLIAMENTARY_AUTHORITY`)
6. Constitutional Amendment Procedure (`CONSTITUTIONAL_AMENDMENT`)
7. Citizenship & Border Policy (`CITIZENSHIP_POLICY`, synced with `Parliament.citizenshipPolicy` and NPC immigration)
8. Economic Ownership Model (`ECONOMIC_OWNERSHIP`)
9. Public Welfare Expenditure (`PUBLIC_WELFARE`)
10. Taxation Policy (`TAXATION_POLICY`)
11. Trade & Tariff Policy (`TRADE_POLICY`)
12. Industrial Development Policy (`INDUSTRIAL_POLICY`)
13. Military Service Policy (`MILITARY_SERVICE_POLICY`, synced with `MilitaryService`)
14. Emergency Government Procedures (`EMERGENCY_PROCEDURES`)
15. Royal Succession Rules (`ROYAL_SUCCESSION`)

**Security Guarantees:** Policies contain strictly validated enum/numeric modifier tables—never arbitrary scripts, Java code, or commands. Policies never grant server operator permissions, bypass Open Parties and Claims (OPaC) protections, or confiscate player-owned property.

---

## 5. National Stability, Legitimacy & Ideological Popularity

### National Stability (0–100)
Computed transparently in `PoliticalMetricsEngine.computeStability` from live server state:
- Baseline (50) + Ideology & Policy stability modifiers + Citizen Satisfaction
- Municipal food availability (`PopulationData.hasShortage`) and housing bed coverage
- Municipal public service quality (`CityEvaluation.Category.PUBLIC_BUILDINGS`)
- Treasury reserve health and currency inflation (`WorldRegistry.nationInflationBps`)
- Active transitions, caretaker cabinets, overdue mandatory elections (-18), active wars, alliances, and decaying recent-event deltas

### Government Legitimacy (0–100)
Tailored to each nation's active government type in `PoliticalMetricsEngine.computeLegitimacy`:
- Republics: completed electoral mandates, enacted constitution, parliamentary confidence
- Monarchies: reigning monarch, designated royal heir bonus vs. **no-heir succession crisis penalty**
- One-Party States: official state party designation and ideological alignment
- Military Governments: wartime command legitimacy vs. peacetime junta penalty + active standing forces
- Universal factors: overdue mandatory election penalty (-22) and popular support for the ruling ideology

### HOI4-Inspired Ideological Popularity (Strictly 100.00%)
Computed via deterministic **Largest Remainder** basis-point allocation (`10,000 bps = 100.00%`):
- **Real Player Data (Primary Weight — 60% to 100%):** Derived from citizen political party memberships, voluntary citizen preferences (`/politics preference <ideology>`, 7-historical-day cooldown), and latest real election vote shares.
- **Simulated NPC Population Estimates (Bounded — max 40% when NPCs exist):** Clearly separated in both NBT snapshots and GUI tooltips (`Players: X% | NPC Est: Y%`). Simulated NPC estimates are never misrepresented as real player votes.
- Tracks Ruling Party vs. Opposition vs. Independent/Undecided splits and rolling historical snapshots.

---

## 6. Political Transitions, Historical Calendar & Chronicle

- **Founding Selection:** Founders can pick an initial ideology and compatible government during nation creation (`/nation createwith <ideology> <government> <name>`) or immediately afterward via `/politics ideology`.
- **Constitutional Reforms:** Existing nations must use legitimate constitutional procedures (`EXECUTE_IDEOLOGY_REFORM` parliamentary bills, binding physical referendums, or one-party congress approval).
- **Historical Calendar Timers:** Transition durations (scaled by `POLITICAL_REFORM_DURATION`) and anti-exploit cooldowns (default 90 historical days) run on `HistoricalCalendar` epoch seconds—automatically pausing when the calendar is paused, clamping safely across administrative backward date adjustments, and persisting across restarts.
- **Caretaker Governments & Active Election Safety:** During transition, active parliamentary cabinets enter `CARETAKER` status without deleting parties, seats, laws, or records. If initiated during an active election, the reform safely enters `DEFERRED_ELECTION` until ballots conclude—never silently discarding votes.
- **Chronicle Integration:** Government formation, reforms, ideology transitions, ruling party changes, royal successions, resignations, and parliamentary dissolutions are recorded into `ChronicleService` with exact HNC historical dates without global popup spam.

---

## 7. Grand-Strategy User Interfaces & Commands

- **Ideology Selection Screen (`IdeologySelectionScreen`):** Searchable left card list with 128×128 Wikimedia medallions (Historical & Neutral packs), detailed historical dossier with functional modifier status badges, bottom compatible-government & election-policy bar, and explicit Confirmation Modal comparing Current vs. Proposed ideology and modifier diffs.
- **National Political Overview Dashboard (`PoliticalOverviewScreen`):** Multi-tab dashboard (`Overview`, `Ideology`, `Policies`, `History`, `Admin`) featuring the national flag, separate custom party logo, stability/legitimacy gauges with live factor tooltips, real smooth circular HOI4 donut pie chart, active reform banner, scrollable active modifiers, 15 policy domains, chronicle log, and server admin controls.
- **Commands:**
  - `/politics` or `/politics overview` — Open National Political Overview Dashboard
  - `/politics ideology` — Open Ideology Selection & Government Configuration Screen
  - `/politics policies` — Open National Policies & Constitution tab
  - `/politics preference <ideology>` — Register voluntary personal ideological preference
  - `/politics policy <domain> <option>` — Propose or enact a validated national policy
  - `/nation createwith <ideology> <government> <name>` — Found a nation with initial ideology & compatible government
  - `/hnc admin ideology [reload|export|enable|disable|modifier|election|compat|neutralicons|audit]` — Server administration controls (OP 3+)

---

## 8. Save Migration & Backward Compatibility

`PoliticsMigration` upgrades legacy saves (`PoliticsSchemaVersion` 0/1 → 2) non-destructively on load:
- Preserves all existing nations, towns, parties, uploaded logos, custom HEX colors, ballots, election histories, parliamentary seats, laws, territories, and economy ledgers.
- Initializes `NationPoliticalState` defaults (inheriting existing `Parliament.citizenshipPolicy` when present) and is strictly idempotent across restarts.
