# Historical Nations Core — Optional Mod Compatibility Matrix

Historical Nations Core is built for **Minecraft Forge 1.20.1 (Java 17)** with **zero circular dependencies** and **safe degradation** when any optional companion mod is absent.

---

## 1. Companion Mod Integration Matrix

| Mod | Mod ID | Tested Version | Integration Mechanism | Absence Safety |
|---|---|---|---|---|
| **Open Parties and Claims** | `openpartiesandclaims` | `0.33.0` | Required territory backend (`TownTerritories`, `ParcelProtection`, `OpacClaimLimitMixin`). | Required dependency. |
| **Historical Nations Seasons** | `hns` | Local dev build (`hns.jar` + SereneSeasons `9.1.0.3` + GlitchCore `0.0.1.1`) | Pure reflection bridge (`HnsClimateBridge`) invoking verified public APIs: `HNS.active(Level, BlockPos)`, `HNS.at(Level, BlockPos)`, `Farms.crop(Block)`, `Farms.score(ServerLevel, BlockPos, Crop, boolean)`, `Farms.stress(Entity)`. | **100% Safe:** Falls back cleanly to standard climate (`1.0` suitability, shelter & moisture inspection still functional) with zero `ClassNotFoundException`. |
| **Villager Workers** | `workers` | `2.1.0` | `@Pseudo` Mixin (`WorkerFarming`, `require = 0`) targeting `FarmerWorkGoal` (`plantSeeds`, `useBoneMeal`, `pickBushes`, `plowBlocks`, `breakBlocks`, `tick`/`m_8037_`). Enforces `WorkerOrders` enterprise boundaries, HNS seasonal planting, `HarvestSource.NPC` attribution, and real cooldown/break-time scheduling efficiency. | **100% Safe:** Skipped harmlessly by Mixin when absent. |
| **Create** | `create` | `6.0.8` | Gated by `CreateMixinPlugin` (`historical_nations.create.mixins.json`). Integrates `HarvesterGuard` (per-block permissions + `HarvestSource.CREATE` + machine tracking), `PloughGuard` (per-block permissions + machine tracking), and `KineticEfficiencyMixin` (approved factory SU + eligible `FARM` parcel agricultural machinery SU efficiency). | **100% Safe:** `CreateMixinPlugin` disables all Create mixins cleanly when Create is not loaded. |
| **Historical Nations Arsenal & Immersive Vehicles (MTS)** | `historical_nations_arsenal` / `mts` | HNA `0.16.0` + MTS `25.0.0` | `@Pseudo` Mixins (`MtsAgriculturalEngineMixin` on `PartEngine#getTotalFuelConsumption`; `MtsAgriculturalEffectorMixin` on `PartEffector#update`, `require = 0`). Resolves modifiers strictly at the implement/vehicle's exact world position, accelerates `boxTimeSpentAtPosition` proportionally to `machineryEfficiency`, reduces agricultural tractor/harvester fuel consumption, pushes `HarvestSource.HNA`, and registers active machinery on the Farm Enterprise. | **100% Safe:** `@Pseudo` + `require = 0` skips harmlessly when MTS/HNA are absent. |
| **Villager Recruits** | `recruits` | `1.15.2` | `@Pseudo` Mixins (`require = 0`) & `NativeRecruits` reflection adapter for manpower/recruitment laws. | **100% Safe:** Skipped cleanly when absent. |

---

## 2. Single Authoritative Modifier Path (Zero Double-Stacking)

To guarantee that HNC, HNS, Create, Villager Workers, and HNA/MTS **never** apply overlapping crop growth or harvest yield modifiers:

1. **Crop Growth Event Order:**
   - HNS `Farms.growth` runs at `EventPriority.NORMAL` on `CropGrowEvent.Pre` and handles all regional climate/season/frost/greenhouse throttling.
   - HNC `AgricultureGameplayHooks.onCropGrowPre` runs at `EventPriority.LOW` (strictly **after** HNS). If HNS denied the tick, HNC immediately aborts without touching the crop.
   - On `CropGrowEvent.Post`, HNC applies **only the non-climate** multiplier `(1 + NationalCropBonus) × (1 + InfraBonus)` inside eligible `FARM` parcels, guaranteeing climate is never applied twice.
2. **Harvest Yield Mixin Order:**
   - HNS `YieldMixin` runs at default Mixin priority `1000` on `BlockBehaviour.getDrops` (`m_49635_`).
   - HNC `CropHarvestYieldMixin` runs at Mixin priority `1100` (strictly **after** HNS) on `BlockBehaviour.getDrops` (`{"getDrops", "m_49635_"}`, `remap = false`).
   - All four harvesting actors—**Players**, **NPC Farmers (`WorkerFarming`)**, **Create Harvesters (`HarvesterGuard`)**, and **HNA/MTS Implements (`MtsAgriculturalEffectorMixin`)**—route through this single method using a lightweight `ThreadLocal<HarvestSource>` tag.
   - A per-tick `(dimension, blockPos, gameTick)` deduplication guard ensures the same harvested block can never receive two yield bonuses in the same tick.

---

## 3. Zero-Circular-Dependency API Boundary

- HNC **never** declares a compile-time dependency on HNS, HNA, MTS, Workers, or Recruits.
- Companion mods can query HNC cleanly through `dev.zeorez.historicalnations.api.AgricultureApi` and `dev.zeorez.historicalnations.api.NationalModifierApi` without referencing HNC internal classes.
- No chunks are ever force-loaded by HNC to inspect food depots, livestock populations, or machinery activity; unloaded data is transparently flagged as partial or unavailable.
