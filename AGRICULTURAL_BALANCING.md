# Historical Nations Core — Agricultural Balancing & Configuration Guide

This document explains the gameplay balancing philosophy behind the agricultural ideology profiles, enterprise models, economic trade-offs, administrator balancing controls, and `historical_nations-agriculture.toml` configuration options.

> **Disclaimer:** All ideological agricultural parameters are fictional game-design balancing values intended to create distinct, strategic national playstyles on the Hearts of Steel II 1:500 Earth server. They are not claims about historical agricultural productivity or ideological superiority.

---

## 1. Strategic Playstyles & Trade-Offs

### Agrarianism — *Specialized Rural & Export Breadbasket*
- **Strengths (all 4 enterprise types):** `+30%` crop growth, `+25%` harvest yield, `+30%` livestock productivity (unified across milk, eggs, wool, and juvenile growth), `+25%` NPC farmer efficiency, `-20%` animal breeding cooldown, `-15%` agricultural fuel consumption, `-20%` farm infrastructure cost, `-15%` irrigation cost (`-20%` with default `AGRARIAN_SPECIALIZATION_RURAL_DEV`), `-15%` agricultural export administration cost (`-20%` with policy).
- **Balancing Trade-Offs:**
  - `-10%` general industrial production efficiency (`-14%` with default `AGRARIAN_RURAL` economic model).
  - `-10%` military industrial factory efficiency (`Military` sector factories experience compounded reduction).
  - `+10%` heavy industrial infrastructure construction/upkeep cost (`+14%` with default agricultural policy).
- **Strategic Niche:** Agrarian nations excel at feeding dense urban populations, operating mechanized farms with low fuel bills, breeding livestock rapidly, and exporting surplus food at discounted customs overhead—while relying on international trade or allies for heavy industrial and military-industrial output.

### Communism — *Large-Scale Public & Collective Agricultural Powerhouse*
- **Strengths (exclusively on `MUNICIPAL_FARM`, `STATE_FARM`, and `COLLECTIVE_FARM`):**
  - Final crop growth `+35%`, final harvest yield `+35%`, NPC farmer efficiency `+30%`, agricultural machinery efficiency `+20%`, agricultural infrastructure cost `-15%` (`-20%` with `COLLECTIVE_STATE_AGRICULTURE`), fuel consumption `-10%`, municipal food depot capacity `+20%` (`12` depots vs base `10`).
- **Balancing Trade-Offs:**
  - **Private Farm Isolation:** `PRIVATE_FARM` plots inside Communist nations receive **only** their private profile (`+25%` growth, `+25%` yield, `0%` machinery efficiency, `0%` fuel discount, `0%` extra public infra discount).
  - **Real Expenditure & Upkeep:** High-output public/collective farms require real physical farmland, legitimate crops, NPC/machinery investment, upfront treasury upgrade costs (`250 / 600 / 1250` base), and recurring daily public infrastructure maintenance in `DailyFinance` (`publicFarmDailyMaintenancePerLevel`).
  - **No Confiscation:** Players keep legal ownership of private plots; large collective farms must be organized through public municipal/state land or voluntary cooperative membership.

### Socialism & Social Democracy — *Cooperative & Subsidized Agriculture*
- **Socialism:** Balanced `+15%` private / `+20%` municipal & state / `+25%` collective crop growth, `+15%` yield/livestock/NPC, paired with `COOPERATIVE_PUBLIC_INVESTMENT`.
- **Social Democracy:** `+10%` private / `+15%` public & collective growth, paired with `AGRICULTURAL_SUBSIDIES_RURAL_SERVICES` which pays real treasury subsidies to farms at the cost of higher national government expenditure (`+5%`).

### Liberalism & Conservatism — *Private Estate & Commercial Focus*
- Both reward `PRIVATE_FARM` enterprise (`+15%` final crop growth vs `+5%`/`+10%` on public farms).
- **Liberalism** leans into low export administration overhead (`PRIVATE_AGRIBUSINESS_FOOD_TRADE`: `-8%` export admin cost, `+3%` trade efficiency).
- **Conservatism** leans into stronger livestock husbandry (`+15%` livestock productivity) and family-farm stability (`FAMILY_FARMS_SMALL_PRODUCERS`).

### Nationalism, Monarchism, Fascism & Non-Aligned
- **Nationalism:** Uniform `+10%` crop growth, self-sufficiency focus (`DOMESTIC_FOOD_SELF_SUFFICIENCY`).
- **Monarchism:** Uniform `+5%` growth, `+10%` yield & livestock, estate development (`AGRICULTURAL_ESTATES_RURAL_DEV`).
- **Fascism:** Uniform `+5%` growth/yield/livestock, `+10%` NPC farmer efficiency, centralized fuel savings (`CENTRALIZED_AGRICULTURAL_ADMIN`) balanced by satisfaction & admin penalties.
- **Non-Aligned:** Exact `0%` neutral baseline across every agricultural category and enterprise type.

---

## 2. Deterministic Effective Crop Growth Formula & Caps

```text
EffectiveGrowth = BaseGrowth × ClimateMultiplier × (1 + FinalNationalCropBonus) × (1 + InfrastructureBonus)
```

- **Reference Verification Example (Section 10):**
  - Base = `1.0`, Ideal Climate = `1.0`, Communist Collective = `+35%` (`1.35`), Infrastructure = `+20%` (`1.20`):
  - `1.0 × 1.0 × 1.35 × 1.20 = 1.62` (exact).
- **Absolute Climate Restriction:** Whenever HNS reports `forbidsOutdoorGrowth() == true` or `climateMultiplier <= 0.0`, `EffectiveGrowth` is **strictly `0.0`** regardless of ideology, enterprise, or infrastructure upgrades—unless a legitimate heated greenhouse changes HNS's climate restriction.
- **Stacking Ceilings (Configurable):**
  - `maxAgriculturalModifierPercent` (default `0.40`, i.e. `±40%`) for per-stat agricultural modifiers.
  - `maxTotalEffectiveMultiplier` (default `2.25x`) hard ceiling on final combined crop growth multiplier.
  - `maxYieldMultiplier` (default `1.65x`) hard ceiling on final harvest yield multiplier.

---

## 3. Configuration File (`historical_nations-agriculture.toml`)

All server balancing parameters live in `<world>/serverconfig/historical_nations-agriculture.toml`:

| Section / Key | Default | Description |
|---|---|---|
| `general.enabled` | `true` | Master toggle for agricultural ideology & enterprise modifiers. |
| `general.respectHnsClimateRestrictions` | `true` | Enforces HNS zero outdoor growth / frost restrictions unconditionally. |
| `general.maxAgriculturalModifierPercent` | `0.40` | Ceiling on individual agricultural modifier percentages (`±40%`). |
| `general.maxTotalEffectiveMultiplier` | `2.25` | Hard ceiling on combined `Climate × National × Infra` crop growth multiplier. |
| `general.maxYieldMultiplier` | `1.65` | Hard ceiling on harvest yield multiplier. |
| `enterprises.maxParcelsPerEnterprise` | `64` | Maximum `FARM` plots/quarters per multi-plot enterprise. |
| `enterprises.requireAdjacentMultiPlot` | `true` | Requires chunk adjacency when attaching extra `FARM` plots. |
| `enterprises.dailySubsidyPerEnterprise` | `25` | Daily treasury subsidy paid under `AGRICULTURAL_SUBSIDIES_RURAL_SERVICES` (real treasury transfer; zero minting). |
| `enterprises.publicFarmDailyMaintenancePerLevel` | `8` | Daily public treasury upkeep per upgrade level on `MUNICIPAL`/`STATE`/`COLLECTIVE` farms. |
| `cropMatrix.<IDEOLOGY>_<TYPE>` | *(Section 5 table)* | All 40 entries of the 10×4 Ideology × Enterprise final crop growth matrix are individually configurable. |
| `communismPublic.*` | `+35% / +35% / +20% / -15% / -10% / +20%` | All 6 Communist public/collective specialization parameters. |

---

## 4. Administrator Live Balancing & Anti-Exploit Guards

Administrators (`permission level >= 3`) can adjust agricultural balance live via `/hnc admin agriculture ...` or the `Admin` tab in `PoliticalOverviewScreen`:
- All overrides are persisted in `AgricultureBook.adminOverrides` with timestamped audit entries (`actorId`, `histSec`, `action`, `detail`).
- **Anti-Exploit Summary:**
  - **No Ideology-Switching Exploits:** Political reform cooldowns (`30` historical days) and caretaker transition periods prevent flipping between Agrarianism/Communism/Liberalism for instant bonuses.
  - **No Harvest Duplication:** Per-tick `(dim, pos, tick)` deduplication, maturity check, Silk Touch exclusion, player-placed produce exclusion, seed preservation, and deterministic fractional accumulation eliminate infinite crop exploits.
  - **No Boundary-Hopping Livestock Exploits:** Breeding cooldown scaling is applied once per legitimate birth and cleared immediately; dragging animals across plot lines never resets timers.
  - **No Client Tampering:** All actions, matrix checks, permission verifications, and treasury charges execute 100% server-side.
