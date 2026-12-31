# Historical Nations Core — Agricultural System, Agrarianism & Farm Economy Architecture

This document describes the complete server-authoritative agricultural architecture implemented in **Historical Nations Core** (`dev.zeorez.historicalnations.agriculture`, `ideology`, `property`, `population`, `mixin`, `compat.create`, and `client`) for **Hearts of Steel II** (Minecraft Forge 1.20.1, Java 17, 1936–1950 historical period, 1:500 Earth map, English & Turkish).

> **Design Principle:** Agriculture is integrated directly into Historical Nations Core's existing `FARM` parcel/quarter architecture (`PropertyBook.effectiveParcel`), `IdeologyRegistry`, `NationalModifierEngine`, `PopulationData` / `WorkerOrders`, `TradeBook`, `DailyFinance`, `Banking`, and optional companion mods (**Historical Nations Seasons**, **Villager Workers**, **Create 6.0.8**, and **Historical Nations Arsenal / Immersive Vehicles**). No duplicate territory, economy, workforce, or seasonal calendar frameworks are created.

---

## 1. System Overview & Core Components

| Package / File | Responsibility |
|---|---|
| `ideology/IdeologyRegistry.java` + `data/historical_nations/ideologies/agrarianism.json` | Registers **Agrarianism** (`AGRARIANISM` / *Tarımcılık (Agraryanizm)*, olive green `#5D7A32`, Wikimedia Commons wheat sheaf emblem) alongside all 9 existing ideologies with configurable agricultural profiles. |
| `ideology/ModifierType.java` & `NationalModifierEngine.java` | Adds 12 functional agricultural and industrial trade-off modifiers (31 categories total) with dedicated configurable agricultural ceiling (`maxAgriculturalModifierPercent`, default `±40%`) so Agrarianism (`+30%`) and Communism (`+35%`) are never prematurely clipped at the general `±25%` political cap. |
| `ideology/NationalPolicyCatalog.java` | Adds `EconomicModel.AGRARIAN_RURAL` and the 16th policy domain `PolicyDomain.AGRICULTURAL_POLICY` containing 10 ideology-aligned agricultural policy presets. |
| `agriculture/FarmEnterpriseType.java` | Defines the 4 agricultural enterprise classifications (`PRIVATE_FARM`, `MUNICIPAL_FARM`, `STATE_FARM`, `COLLECTIVE_FARM`) attached as metadata to existing `FARM` parcels. |
| `agriculture/FarmModels.java` | Pure NBT-serializable domain models for `FarmEnterprise`, `ParcelFarmMeta`, `FarmRole`, `FarmPermission`, `StorageLink`, `RegisteredVehicle`, `ProductionBucket`, `AgriculturalTradeStats`, and `AgricultureAdminOverrides`. |
| `agriculture/AgricultureBook.java` | Persisted inside `WorldRegistry` (`RegistryStorage`), maintains O(1) parcel-to-enterprise, nation, town, and worker UUID indexes, bounded fractional yield accumulators, and idempotent versioned legacy `FARM` parcel migration (`schemaVersion = 1`). |
| `agriculture/AgricultureModifierEngine.java` | Centralized deterministic modifier resolution keyed strictly by `PropertyBook.effectiveParcel(server, dim, pos)` with bounded LRU cache (4,096 entries) and instant generation-counter invalidation. |
| `agriculture/HnsClimateBridge.java` | Zero-compile-dependency reflection bridge to **Historical Nations Seasons (`hns`)** (`HNS.active`, `HNS.at`, `Farms.crop`, `Farms.score`, `Farms.stress`, and greenhouse shelter detection). |
| `agriculture/AgricultureGameplayHooks.java` + `mixin/CropHarvestYieldMixin.java` | Functional crop growth acceleration (`CropGrowEvent.Pre` LOW + `CropGrowEvent.Post`), single authoritative harvest yield injection (`BlockBehaviour.getDrops` / `m_49635_` at Mixin priority `1100`), anti-duplication guards, and livestock breeding/growth/egg/milk/wool hooks. |
| `agriculture/AgricultureService.java` & `AgricultureBridge.java` | Server-authoritative CRUD for multi-plot enterprises, voluntary collective invites, ownership & anti-confiscation validation, physical storage registration, real treasury-funded infrastructure/irrigation upgrades, and parcel lifecycle synchronization. |
| `agriculture/AgricultureNetwork.java` & `FarmCommands.java` | Dedicated `historical_nations:agriculture` SimpleChannel packet protocol, live server snapshots, `/farm` player command tree, and `/hnc admin agriculture` balancing controls. |
| `api/AgricultureApi.java` | Public read-only & machine-activity API for companion mods (Create, HNA, HNS, third-party addons) with zero circular dependencies. |
| `client/FarmManagementScreen.java` & `client/PoliticalOverviewScreen.java` | HOI4-inspired dedicated Farm Management GUI (Overview, Active Modifiers, and all 9 management sections) + National Agricultural Economy tab + Admin Agricultural Balancing controls. |

---

## 2. Agrarianism (`AGRARIANISM`) Ideology

- **Identifiers:** `AGRARIANISM` (`Politics.Ideology.AGRARIANISM`, `IdeologyRegistry` id `"AGRARIANISM"`).
- **Localized Names:** `Agrarianism` (EN) / `Tarımcılık (Agraryanizm)` (TR).
- **Palette & Iconography:** Olive green `#5D7A32` with antique gold accent `#E0C572`.
  - Historical icon (`textures/gui/ideology/historical/agrarianism.png`): Golden wheat sheaf (*garb*) from Wikimedia Commons (`File:Wheat garb.svg`, CC0 1.0 by LadyofHats).
  - Neutral icon (`textures/gui/ideology/neutral/agrarianism.png`): Stylized wheat stalks (`File:Wheat - Lorc - game-icons.svg`, CC BY 3.0 by Lorc).
  - Legacy strip atlas (`textures/gui/ideologies.png`): Extended cleanly to 10 slots (`320×32`, slot index 9).
  - Full attribution and licensing are documented in [IDEOLOGY_ASSET_CREDITS.md](IDEOLOGY_ASSET_CREDITS.md).
- **Compatible Governments (Configurable):** `PRESIDENTIAL_REPUBLIC`, `PARLIAMENTARY_REPUBLIC` (default), `CONSTITUTIONAL_MONARCHY`, `ABSOLUTE_MONARCHY`, `ONE_PARTY_STATE`.
- **Election Policy:** Determined strictly by `ElectionPolicyResolver` and constitutional rules (`MANDATORY` under democratic republics & constitutional monarchies, `DISABLED` under absolute monarchy, `OPTIONAL` under one-party states).
- **Default Economic Model & Policies:** `AGRARIAN_RURAL`, `AGRARIAN_SPECIALIZATION_RURAL_DEV`, `FREE_TRADE`, `MULTIPARTY_FREE`.
- **Integration Coverage:** Appears across `IdeologySelectionScreen`, political party creation/customization (`/party ideology AGRARIANISM`), HOI4 ideological popularity pie charts, `PoliticalOverviewScreen` (Overview, Ideology, Policies, Agriculture, Admin), constitutional reforms, national policies, and `NationalModifierEngine`.

---

## 3. Functional Crop, Harvest & Livestock Mechanics

### 3.1 Crop Growth (`AgricultureGameplayHooks.onCropGrowPre` / `onCropGrowPost`)
- Listens to `BlockEvent.CropGrowEvent.Pre` at `EventPriority.LOW` (strictly **after** HNS `Farms.growth` runs at `NORMAL`) and `BlockEvent.CropGrowEvent.Post`.
- **Zero Double Climate Application:** Because HNS already applied climate throttling during `CropGrowEvent.Pre`, HNC checks `event.getResult() == Event.Result.DENY` first and **never overrides** an HNS denial or an outdoor frost restriction (`forbidsOutdoorGrowth()`).
- Inside eligible `FARM` plots/quarters where growth was allowed, HNC computes the **non-climate** growth bonus (`(1 + finalNationalCropGrowth) * (1 + infraBonus) - 1`) and probabilistically advances eligible crops (`CropBlock`, `CocoaBlock`, `SugarCaneBlock`, `StemBlock`, `SweetBerryBushBlock`, `NetherWartBlock`, and any modded `CropBlock`) by 1 additional growth stage without altering `randomTickSpeed` or ticking crops globally.

### 3.2 Single Authoritative Harvest Yield (`CropHarvestYieldMixin`)
- Mixes into `BlockBehaviour#getDrops` (`{"getDrops", "m_49635_"}`, `remap = false`) at **priority `1100`** (strictly after HNS `YieldMixin` at priority `1000`).
- **One Authoritative Path Across All Harvesters:** Player breaking, NPC Farmers (`WorkerFarming` pushes `HarvestSource.NPC`), Create Mechanical Harvesters (`HarvesterGuard` pushes `HarvestSource.CREATE`), and HNA/MTS agricultural implements (`MtsAgriculturalEffectorMixin` pushes `HarvestSource.HNA`) all pass through this single hook. Harvest bonuses are **never** stacked twice across HNC, Create, HNA, or Villager Workers.
- **Anti-Duplication Safeguards:**
  1. Only mature crops (`CropBlock.isMaxAge`, mature `CocoaBlock` age 2, `SweetBerryBushBlock` age 3, `NetherWartBlock` age 3, or natural `Melon`/`Pumpkin`/`SugarCane`) qualify.
  2. **Silk Touch Excluded:** Tools carrying `Enchantments.SILK_TOUCH` receive zero bonus yield.
  3. **Player-Placed Produce Excluded:** `EntityPlaceEvent` tracks player-placed `Melon`, `Pumpkin`, and `SugarCane` positions in a bounded LRU map; breaking them grants zero bonus.
  4. **Same-Tick Deduplication:** Per `(dimension, blockPos, gameTick)` cache prevents duplicate `getDrops` callbacks on the same block from ever awarding bonus items or double-counting production statistics.
  5. **Seed-Safe Yield Scaling:** For seeded crops (`Wheat`, `Beetroot`), seed stacks are preserved unmodified while harvestable crop items receive bounded fractional yield accumulation per `(enterpriseOrParcelId, itemId)` (e.g., 20 mature wheat harvests at `+35%` produce deterministically `+7` extra wheat with zero RNG inflation).

### 3.3 Livestock & Animal Husbandry (`AgricultureGameplayHooks`)
- Supports **Cattle (`Cow`, `MushroomCow`)**, **Sheep**, **Chickens**, **Pigs**, **Rabbits**, **Goats**, and **Horses/Donkeys** physically located inside eligible `FARM` plots/quarters.
- **Breeding Cooldown Reduction:** `BabyEntitySpawnEvent` verifies both parents are inside an eligible `FARM` parcel and records a one-shot pending cooldown multiplier (`HncBreedScale`) on each parent. On the next `LivingTickEvent`, the vanilla `6000`-tick breeding cooldown is scaled once (e.g., Agrarianism `-20%` → `4800` ticks) and the pending flag is cleared immediately. Moving animals across parcel borders **never** resets or re-scales cooldowns.
- **Unified Livestock Productivity (Zero Double-Counting):**
  - Baby animal growth acceleration (sampled every 40 ticks, scaled by `finalLivestock`).
  - Chicken egg-laying timer acceleration (sampled every 40 ticks, bounded so `eggTime` never drops below `20`).
  - Sheep wool regrowth & bounded bonus wool drop on shearing (tracked with `HncLastShearTick` anti-spam guard).
  - Cow milk productivity via bounded cooldown-gated bonus bucket/production tracking (`HncLastMilkTick`, minimum 2,400 ticks between bonus eligibility; never generates unlimited milk).
  - Agrarianism's `+30%` milk & egg productivity is **unified inside its `+30%` `LIVESTOCK_PRODUCTIVITY` modifier**—never applied twice.

---

## 4. National Agricultural Policies (10 Presets)

All 10 presets live in `PolicyDomain.AGRICULTURAL_POLICY` inside `NationalPolicyCatalog.java`, enactable via Parliament bills (in parliamentary nations) or executive decree (in non-parliamentary nations), and never confiscate existing authorized property:

| Policy ID | Target Ideology Focus | Gameplay Effects |
|---|---|---|
| `COLLECTIVE_STATE_AGRICULTURE` | Communism | `-5%` Agri Infra Cost, `-5%` Irrigation Cost, `+4%` Admin Costs |
| `COOPERATIVE_PUBLIC_INVESTMENT` | Socialism | `-6%` Irrigation Cost, `-4%` Agri Infra Cost, `+4%` Gov Expenditure |
| `AGRICULTURAL_SUBSIDIES_RURAL_SERVICES` | Social Democracy | `+3%` Citizen Satisfaction, `-5%` Agri Infra Cost, `+5%` Gov Expenditure + real daily treasury subsidies to eligible farms (`DailyFinance`) |
| `PRIVATE_AGRIBUSINESS_FOOD_TRADE` | Liberalism | `-8%` Agri Export Admin Cost, `+3%` Trade Efficiency, `+4%` Agri Infra Cost |
| `FAMILY_FARMS_SMALL_PRODUCERS` | Conservatism | `+2` Stability, `-5%` Breeding Cooldown, `-3%` Machinery Efficiency |
| `DOMESTIC_FOOD_SELF_SUFFICIENCY` | Nationalism | `+5%` Agricultural Productivity, `-4%` Irrigation Cost, `-4%` Trade Efficiency |
| `AGRICULTURAL_ESTATES_RURAL_DEV` | Monarchism | `+2` Legitimacy, `-5%` Agri Infra Cost, `+4%` Reform Duration |
| `CENTRALIZED_AGRICULTURAL_ADMIN` | Fascism | `-5%` Agri Fuel Consumption, `-4%` Citizen Satisfaction, `+5%` Admin Costs |
| `AGRARIAN_SPECIALIZATION_RURAL_DEV` | Agrarianism | `-5%` Agri Export Admin Cost, `-5%` Irrigation Cost, `+4%` Heavy Industry Construction Cost |
| `FLEXIBLE_AGRICULTURAL_POLICIES` | Non-Aligned | Neutral (`0%` across all categories) |

---

## 5. Economic & Trade Integration

- **Municipal Food Depots (`PopulationService` & `PopulationSites`):**
  - `PopulationService.maxFoodDepotsForTown(world, townId)` scales the town's municipal depot cap by `1 + municipalStorageCapacityBonus` (e.g., Communist nations receive `+20%` → `12` depots vs base `10`).
  - `PopulationSites.inspectTownFoodReserves(server, world, townId)` reads physical food stacks from loaded depot chunks **without force-loading unloaded chunks**, reporting exact `(loadedDepots / totalDepots)` counts honestly.
- **International Agricultural Trade (`TradeBook`):**
  - Identifies real agricultural goods (`TradeBook.isAgriculturalGood(ItemStack)` covering crops, seeds, produce, bread, meat, eggs, milk, wool, leather, sugar, honey).
  - Cross-border agricultural exports apply `AGRICULTURAL_EXPORT_ADMIN_COST` (e.g., Agrarianism `-15%`) directly to the real tariff/duty calculation—never minting currency—and record genuine `exportedItems`, `exportValue`, `importedItems`, and `importValue` per nation in `AgricultureBook.tradeStats`.
- **Daily Treasury Subsidies & Public Farm Maintenance (`DailyFinance`):**
  - Under `AGRICULTURAL_SUBSIDIES_RURAL_SERVICES`, nations pay real daily subsidies from the **national treasury** to registered farms (zero minting; skipped cleanly when treasury lacks funds).
  - Upgraded public/collective farms (`MUNICIPAL_FARM`, `STATE_FARM`, `COLLECTIVE_FARM` with `infraLevel > 0` or `irrigLevel > 0`) incur real daily public infrastructure maintenance deducted from the administering town/nation treasury.
  - Nations with `HEAVY_INDUSTRIAL_CONSTRUCTION_COST` (e.g., Agrarianism `+10%` ideology + `+4%` policy) pay proportionally higher industrial town upkeep.

---

## 6. Commands & Graphical Interfaces

### Player & Manager Commands (`/farm`)
- `/farm` or `/farm gui` — Opens `FarmManagementScreen` for the FARM plot/quarter you are standing in.
- `/farm info` — Displays effective parcel UUID, enterprise classification, active modifiers, and HNS climate summary.
- `/farm create <type> <name>` — Registers a new agricultural enterprise on the current eligible FARM parcel.
- `/farm list` — Lists registered enterprises in your nation.
- `/farm addplot` / `/farm removeplot` — Attaches or detaches the standing FARM parcel from your enterprise (with adjacency & permission validation).
- `/farm classify <PRIVATE_FARM|MUNICIPAL_FARM|STATE_FARM|COLLECTIVE_FARM>` — Reclassifies standalone or enterprise classification (enforcing ownership rules).
- `/farm rename <name>` / `/farm delete` — Renames or dissolves an enterprise without touching underlying plots.
- `/farm invite <player>` / `/farm accept <enterprise>` / `/farm kick <player>` / `/farm role <player> <role>` — Voluntary cooperative membership and role management.
- `/farm storage add [label]` / `/farm storage remove` — Registers physical warehouse/depot chests on the enterprise.
- `/farm upgrade infra|irrigation` — Purchases real treasury-funded infrastructure or irrigation levels.
- `/farm worker assign <uuid>` / `/farm worker unassign <uuid>` — Links existing HNC citizen NPC farmers by persistent citizen UUID.

### Administrator Balancing Commands (`/hnc admin agriculture`)
- `/hnc admin agriculture status` — Shows active overrides, enterprise totals, and HNS connection state.
- `/hnc admin agriculture setmatrix <ideology> <enterpriseType> <percent>` — Sets a persisted server-side override on the 10×4 Ideology × Enterprise crop growth matrix.
- `/hnc admin agriculture resetmatrix` — Clears matrix overrides back to config defaults.
- `/hnc admin agriculture togglehns <true|false>` — Toggles HNS climate enforcement (`respectHnsClimateRestrictions`).
- `/hnc admin agriculture cap <percent>` — Adjusts maximum modifier stacking cap.
- `/hnc admin agriculture reload` — Reloads configuration and invalidates all modifier caches immediately.

### Graphical Interfaces
- **`FarmManagementScreen`:** HOI4 dark steel-blue, charcoal, olive-green, antique-gold, and ivory interface featuring:
  - Header with ideology medallion, enterprise name/type, town/nation, Historical Calendar date, and Refresh button.
  - Left navigation rail with **Overview** (`Genel Bakış`) + all **9 required management sections**: `Enterprise Settings`, `Land Management`, `Workforce`, `Agri Storage`, `Machinery`, `Livestock`, `Production Stats` (with 14-day stacked harvest/bonus bar chart), `Climate` (with live HNS per-crop suitability progress bars & shelter flags), and `Permissions`.
- **`PoliticalOverviewScreen` — `Agriculture` / `Tarım` Tab:** National Agricultural Economy Overview displaying total enterprises, FARM plot/quarter counts, area breakdown (`P/M/S/C`), NPC workforce & machinery, municipal food reserves, active agricultural policy, active modifiers, real harvest/trade statistics, capital climate, and a clickable enterprise directory that opens `FarmManagementScreen` directly.
- **`PoliticalOverviewScreen` — `Admin` Tab:** Extended with Agricultural Balancing Controls alongside the 10-ideology registry controls.
