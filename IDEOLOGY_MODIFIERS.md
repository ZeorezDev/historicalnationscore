# Historical Nations Core — National & Agricultural Modifier Engine Integration Matrix

This document specifies every modifier supported by `NationalModifierEngine` (`dev.zeorez.historicalnations.ideology`) and `AgricultureModifierEngine` (`dev.zeorez.historicalnations.agriculture`), including all **10 ideologies** (with **Agrarianism**), all **31 modifier categories**, the **10×4 Ideology × Enterprise matrix**, safety bounds, stacking rules, and **exact verified gameplay integration points**.

> **Engineering Honesty Policy:** Historical Nations Core never marks a modifier as active unless its underlying server-side gameplay integration actually exists. All agricultural ideology parameters are fictional gameplay balancing values, not claims about historical agricultural productivity or ideological superiority.

---

## 1. Engine Architecture & Security Guarantees

- **Nation-UUID & Parcel-UUID Keyed Caches:** Political modifiers are computed per nation UUID (`NationalModifierEngine.get(world, nationId)`), while agricultural parcel profiles are computed strictly per effective `FARM` parcel UUID (`AgricultureModifierEngine.resolveParcelProfile(server, dim, pos)`). Clients render server snapshots only and cannot tamper with values.
- **Zero Duplicate Application:**
  - `NationalModifierEngine` indexes every contribution by unique `sourceId` inside `Map<ModifierType, Map<String, ModifierContribution>>`.
  - `AgricultureModifierEngine` uses **final combined table lookup** for the 10×4 Ideology × Enterprise crop growth matrix (never stacking enterprise bonuses twice on top of base ideology bonuses), applies harvest yield through **one single authoritative hook** (`CropHarvestYieldMixin` at priority `1100`), and unifies milk & egg productivity inside `LIVESTOCK_PRODUCTIVITY` (zero double-counting).
- **Separate Political vs. Agricultural Clamping:**
  - General political/economic modifiers clamp to `maxModifierAbsolutePercent` (default `±25%`).
  - Agricultural modifiers (`ModifierType.isAgriculturalModifier()`) clamp to `maxAgriculturalModifierPercent` (default `±40%`, configurable in `historical_nations-agriculture.toml`) so Agrarianism (`+30%`) and Communist public/collective farms (`+35%`) operate at full configured values without artificial clipping.
- **Immediate Removal on Change:** Ideology shifts, policy changes, parcel type conversions (`FARM → RESIDENTIAL`), ownership transfers, annexations, and admin reloads immediately invalidate caches.
- **Strict Property Isolation:** Agricultural ideology bonuses apply **only** inside verified, unoccupied `FARM` plots and 3D `FARM` quarters under the controlling nation. Industrial factory bonuses isolate `STATE`/`MUNICIPAL` vs `PRIVATE` vs foreign factories (`1.0x`), and military factories additionally apply `MILITARY_INDUSTRIAL_EFFICIENCY`.

---

## 2. Agricultural Ideology Modifier Profiles (All 10 Ideologies)

Base configurable agricultural profiles defined in `data/historical_nations/ideologies/*.json` and `historical_nations-agriculture.toml`:

| Ideology | Crop Growth | Harvest Yield | Livestock Productivity | NPC Farmer Efficiency | Additional Specializations / Trade-offs |
|---|---:|---:|---:|---:|---|
| **Agrarianism** | `+30%` | `+25%` | `+30%` | `+25%` | Breeding Cooldown `-20%`, Agri Fuel `-15%`, Agri Infra Cost `-20%`, Irrigation Cost `-15%`, Agri Export Admin `-15%`; **Trade-offs:** Industrial Efficiency `-10%`, Military Factory Efficiency `-10%`, Heavy Industry Construction Cost `+10%`. |
| **Communism** | `+25%` | `+25%` | `+20%` | `+30%` | **Public/Collective Farm Specialization (`MUNICIPAL`/`STATE`/`COLLECTIVE`):** Final Crop Growth `+35%`, Final Harvest Yield `+35%`, NPC Farmer `+30%`, Machinery Efficiency `+20%`, Agri Infra Cost `-15%`, Agri Fuel `-10%`, Municipal Food Storage Cap `+20%`. Private farms receive private profile only. |
| **Socialism** | `+15%` | `+15%` | `+15%` | `+15%` | Enhanced Municipal (`+20%`), State (`+20%`), and Collective (`+25%`) crop growth. |
| **Social Democracy** | `+10%` | `+10%` | `+10%` | `+10%` | Enhanced Municipal/State/Collective (`+15%`) crop growth; treasury-funded farm subsidies via policy. |
| **Conservatism** | `+10%` | `+10%` | `+15%` | `+5%` | Enhanced Private Farm crop growth (`+15%`). |
| **Liberalism** | `+5%` | `+10%` | `+5%` | `+5%` | Enhanced Private Farm crop growth (`+15%`) and commercial food trade policy. |
| **Nationalism** | `+10%` | `+10%` | `+5%` | `+5%` | Uniform `+10%` crop growth; domestic food self-sufficiency policy. |
| **Monarchism** | `+5%` | `+10%` | `+10%` | `+5%` | Uniform `+5%` crop growth; rural estate development policy. |
| **Fascism** | `+5%` | `+5%` | `+5%` | `+10%` | Uniform `+5%` crop growth; centralized agricultural administration policy. |
| **Non-Aligned** | `0%` | `0%` | `0%` | `0%` | Exact neutral baseline (`0%`) across all enterprise types. |

---

## 3. Final Ideology × Enterprise Crop Growth Matrix (10 × 4)

These configurable values represent the **final combined ideology-plus-enterprise crop growth modifier** (NOT stacked additively on top of the base ideology column):

| Ideology | Private Farm | Municipal Farm | State Farm | Collective Farm |
|---|---:|---:|---:|---:|
| **Communism** | `+25%` | `+35%` | `+35%` | `+35%` |
| **Agrarianism** | `+30%` | `+30%` | `+30%` | `+30%` |
| **Socialism** | `+15%` | `+20%` | `+20%` | `+25%` |
| **Social Democracy** | `+10%` | `+15%` | `+15%` | `+15%` |
| **Conservatism** | `+15%` | `+10%` | `+10%` | `+10%` |
| **Liberalism** | `+15%` | `+5%` | `+5%` | `+5%` |
| **Nationalism** | `+10%` | `+10%` | `+10%` | `+10%` |
| **Monarchism** | `+5%` | `+5%` | `+5%` | `+5%` |
| **Fascism** | `+5%` | `+5%` | `+5%` | `+5%` |
| **Non-Aligned** | `0%` | `0%` | `0%` | `0%` |

---

## 4. Complete Modifier Integration Matrix (All 31 Categories)

### 4.1 Political, Economic & Military Modifiers (19 Categories)

| Modifier (`ModifierType`) | JSON Key | Bounds | Sign | Status | Verified Gameplay Integration |
|---|---|---|---|---|---|
| `INDUSTRIAL_PRODUCTION_EFFICIENCY` | `industrialProductionEfficiency` | `-40%..+40%` | Higher better | **ACTIVE** | `IndustryStats.computeIndustrialPower` + optional Create `KineticEfficiencyMixin` (scales added SU capacity of approved domestic factories; preserves physical recipe costs). |
| `PUBLIC_FACTORY_EFFICIENCY` | `publicFactoryEfficiency` | `-40%..+40%` | Higher better | **ACTIVE** | `NationalGameplayHooks.factoryEfficiencyMultiplier` — strictly isolated to `STATE` and `MUNICIPAL` factories. |
| `PRIVATE_FACTORY_EFFICIENCY` | `privateFactoryEfficiency` | `-40%..+40%` | Higher better | **ACTIVE** | `NationalGameplayHooks.factoryEfficiencyMultiplier` — strictly isolated to citizen-owned `PRIVATE` factories. |
| `CONSTRUCTION_EFFICIENCY` | `constructionEfficiency` | `-35%..+35%` | Higher better | **ACTIVE** | `NationalGameplayHooks.onBreakSpeed` (inside verified HNC territory) + `GoldCosts.claimCostForNation`. |
| `AGRICULTURAL_PRODUCTIVITY` | `agriculturalProductivity` | `-40%..+40%` | Higher better | **ACTIVE** | `PopulationService.tick` (municipal NPC food consumption efficiency) + agricultural policy contribution feed into `AgricultureModifierEngine`. |
| `TAX_COLLECTION_EFFICIENCY` | `taxCollectionEfficiency` | `-35%..+35%` | Higher better | **ACTIVE** | `DailyFinance.collectTax` (zero currency minting). |
| `GOVERNMENT_EXPENDITURE` | `governmentExpenditure` | `-35%..+50%` | Lower better | **ACTIVE** | `DailyFinance.nationUpkeepMultiplier`. |
| `ADMINISTRATIVE_COSTS` | `administrativeCosts` | `-35%..+50%` | Lower better | **ACTIVE** | `DailyFinance.nationUpkeepMultiplier` (100% weight) & `townUpkeepMultiplier` (50% weight). |
| `CITIZEN_SATISFACTION` | `citizenSatisfaction` | `-40%..+40%` | Higher better | **ACTIVE** | `PoliticalMetricsEngine.computeStability`, `PopulationService.tick`, `PopulationService.managedBirth`. |
| `IMMIGRATION_ATTRACTIVENESS` | `immigrationAttractiveness` | `-40%..+45%` | Higher better | **ACTIVE** | `PopulationService.tick` (paused if `CitizenshipPolicy == CLOSED`). |
| `NATIONAL_STABILITY` | `nationalStability` | `-30..+30` | Higher better | **ACTIVE** | `PoliticalMetricsEngine.computeStability` (0–100 score). |
| `POLITICAL_LEGITIMACY` | `politicalLegitimacy` | `-30..+30` | Higher better | **ACTIVE** | `PoliticalMetricsEngine.computeLegitimacy` (0–100 score). |
| `TRADE_EFFICIENCY` | `tradeEfficiency` | `-40%..+40%` | Higher better | **ACTIVE** | `TradeBook.effectiveDutyRate` (shared with `ShopService`) + `Travel.inspect`. |
| `INFRASTRUCTURE_MAINTENANCE` | `infrastructureMaintenance` | `-35%..+50%` | Lower better | **ACTIVE** | `DailyFinance.nationUpkeepMultiplier` & `townUpkeepMultiplier`. |
| `MILITARY_RECRUITMENT_CAPACITY` | `militaryRecruitmentCapacity` | `-35%..+40%` | Higher better | **ACTIVE** | `Manpower.compute`. |
| `MILITARY_MAINTENANCE_EXPENDITURE` | `militaryMaintenanceExpenditure` | `-35%..+50%` | Lower better | **ACTIVE** | `MilitaryService.recruit` & `classes` + `DailyFinance` soldier upkeep. |
| `DIPLOMATIC_FLEXIBILITY` | `diplomaticFlexibility` | `-40%..+40%` | Higher better | **ACTIVE** | `WorldRegistry.allyNation` & `WarService.declareWar`. |
| `RESEARCH_TECHNOLOGY_DEVELOPMENT` | `researchTechnologyDevelopment` | `-35%..+35%` | Higher better | **EXTERNAL_API_ONLY** | Exposed via `NationalModifierApi` for companion mods (e.g., HNA); upgrades to `OPTIONAL_MOD_ACTIVE` upon registration. |
| `POLITICAL_REFORM_DURATION` | `politicalReformDuration` | `-40%..+60%` | Lower better | **ACTIVE** | `PoliticalReformService.effectiveReformDurationDays`. |

### 4.2 Agricultural & Industrial Trade-Off Modifiers (12 New Categories)

| Modifier (`ModifierType`) | JSON Key | Bounds | Sign | Status | Verified Gameplay Integration |
|---|---|---|---|---|---|
| `AGRICULTURAL_CROP_GROWTH` | `agriculturalCropGrowth` | `-40%..+50%` | Higher better | **ACTIVE** | `AgricultureGameplayHooks.onCropGrowPost` (strictly inside eligible `FARM` parcels; combined with enterprise matrix & HNS climate via `Base × Climate × National × Infra`; frost = `0.0`). |
| `AGRICULTURAL_HARVEST_YIELD` | `agriculturalHarvestYield` | `-40%..+50%` | Higher better | **ACTIVE** | `CropHarvestYieldMixin` → `AgricultureGameplayHooks.applyAuthoritativeHarvestYield` (single authoritative `BlockBehaviour.getDrops` path with bounded fractional accumulator & anti-dupe). |
| `LIVESTOCK_PRODUCTIVITY` | `livestockProductivity` | `-40%..+50%` | Higher better | **ACTIVE** | `AgricultureGameplayHooks` (unified baby growth, chicken egg timer, sheep wool regrowth/shearing, and cooldown-gated cow milk productivity inside eligible `FARM` parcels; zero double-counting). |
| `NPC_FARMER_EFFICIENCY` | `npcFarmerEfficiency` | `-40%..+50%` | Higher better | **ACTIVE** | `mixin/WorkerFarming.hnApplyNpcFarmerEfficiency` (scales `FarmerWorkGoal.cooldown` & `blockBreakTime` strictly inside eligible `FARM` parcels; never creates virtual items). |
| `ANIMAL_BREEDING_COOLDOWN` | `animalBreedingCooldown` | `-40%..+40%` | Lower better | **ACTIVE** | `AgricultureGameplayHooks.onAnimalBreed` + `onLivingTick` (one-shot scaling of `6000`-tick cooldown at actual birth parcel; immune to border-hopping). |
| `AGRICULTURAL_MACHINERY_EFFICIENCY` | `agriculturalMachineryEfficiency` | `-40%..+50%` | Higher better | **ACTIVE** | `compat/create/mixin/KineticEfficiencyMixin` (SU capacity inside eligible `FARM` parcels) + `mixin/MtsAgriculturalEffectorMixin` (`PartEffector.boxTimeSpentAtPosition` processing acceleration at exact implement coordinates). |
| `AGRICULTURAL_FUEL_CONSUMPTION` | `agriculturalFuelConsumption` | `-40%..+40%` | Lower better | **ACTIVE** | `mixin/MtsAgriculturalEngineMixin` (`PartEngine.getTotalFuelConsumption` for agricultural vehicles/tractors inside eligible `FARM` parcels). |
| `AGRICULTURAL_INFRASTRUCTURE_COST` | `agriculturalInfrastructureCost` | `-40%..+40%` | Lower better | **ACTIVE** | `AgricultureService.computeUpgradeCost(..., false)` on real treasury-funded farm infrastructure upgrades. |
| `IRRIGATION_INFRASTRUCTURE_COST` | `irrigationInfrastructureCost` | `-40%..+40%` | Lower better | **ACTIVE** | `AgricultureService.computeUpgradeCost(..., true)` on real treasury-funded farm irrigation upgrades. |
| `AGRICULTURAL_EXPORT_ADMIN_COST` | `agriculturalExportAdminCost` | `-40%..+40%` | Lower better | **ACTIVE** | `TradeBook.effectiveDutyRate` (reduces customs/export administration duty strictly on cross-border trades of `isAgriculturalGood` items). |
| `MUNICIPAL_FOOD_STORAGE_CAPACITY` | `municipalFoodStorageCapacity` | `-25%..+40%` | Higher better | **ACTIVE** | `PopulationService.maxFoodDepotsForTown` (scales maximum municipal food depots per town; e.g., Communist `+20%` → 12 depots vs base 10). |
| `MILITARY_INDUSTRIAL_EFFICIENCY` | `militaryIndustrialEfficiency` | `-40%..+40%` | Higher better | **ACTIVE** | `ComputedNationalModifiers.factoryEfficiencyMultiplier(Ownership, Sector)` applied to `FactoryRegistry.Sector.MILITARY` factories (Agrarianism `-10%`). |
| `HEAVY_INDUSTRIAL_CONSTRUCTION_COST` | `heavyIndustrialConstructionCost` | `-35%..+40%` | Lower better | **ACTIVE** | `DailyFinance.townUpkeepMultiplier` (applied to towns operating heavy/industrial factories; Agrarianism `+10%` ideology + `+4%` policy). |

---

## 5. Ideological Property Market & Ownership Policies (2 Additional Legislative Domains)

In addition to the 31 numeric modifier categories above, `NationalPolicyCatalog` now defines **18 total policy domains** (adding `PROPERTY_OWNERSHIP_POLICY` with 7 presets and `HOUSING_RENTAL_POLICY` with 4 presets) consumed by `PropertyPolicyEngine`:

- **Ideological Property Policies:** Control allowed `OwnershipModel` (`PRIVATE`, `MUNICIPAL`, `STATE`, `COLLECTIVE`) per plot type, sale/rental eligibility, foreign purchase/rental rules, sale & rental taxes (including preferential agricultural tax rates under Agrarianism), optional rent caps, government sale approval, and free/public housing availability.
- **Zero Confiscation & Zero Double-Stacking:** Changing ideology invalidates `PropertyPolicyEngine` immediately for future transactions without ever confiscating existing player property. `FARM` and `INDUSTRIAL` parcels synchronize their ownership model through `PropertyService.syncOwnershipConsistency` so ideological modifiers apply once via `AgricultureModifierEngine` and `NationalModifierEngine`.
- **Funded Public Facilities & Public Housing:** Genuinely treasury-funded `PUBLIC` service plots and `SUBSIDIZED_HOUSING` allocations contribute bounded stability/satisfaction through `PoliticalMetricsEngine` (capped by `maxPublicServiceSatisfactionBonus`, default `+8%`). See `PROPERTY_SYSTEM.md` and `PROPERTY_MARKET_AND_RENTALS.md` for full tables.

---

## 6. Companion Mod Public APIs (`NationalModifierApi` & `AgricultureApi`)

```java
// Read agricultural modifiers strictly at a world position (resolves PropertyBook.effectiveParcel)
double cropMult  = AgricultureApi.getEffectiveCropGrowthMultiplier(serverLevel, pos, Blocks.WHEAT);
double yieldMult = AgricultureApi.getHarvestYieldMultiplier(serverLevel, pos);
double machMult  = AgricultureApi.getAgriculturalMachineryEfficiency(serverLevel, pos);
double fuelMult  = AgricultureApi.getAgriculturalFuelMultiplier(serverLevel, pos);
double npcMult   = AgricultureApi.getNpcFarmerEfficiency(serverLevel, pos);
boolean eligible = AgricultureApi.isEligibleFarmPosition(serverLevel, pos);

// Read national political & ownership-isolated factory multipliers
double researchMult = NationalModifierApi.getMultiplier(server, nationId, "researchTechnologyDevelopment");
double milFacMult   = NationalModifierApi.getFactoryEfficiencyMultiplier(
        server, nationId, FactoryRegistry.Ownership.PRIVATE, FactoryRegistry.Sector.MILITARY);
```
