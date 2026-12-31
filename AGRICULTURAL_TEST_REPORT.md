# Historical Nations Core — Agricultural Expansion Verification & Test Report

**Date:** 2026-12-30  
**Environment:** Windows 11, JDK 17 (`C:\Program Files\Java\jdk-17`), Minecraft Forge `1.20.1-47.4.28`, Gradle `8.8`, all workspace/test outputs on `D:\historicalnationscore\build\`.  
**Artifact Built:** `D:\historicalnationscore\build\libs\historical_nations-14.3.1.jar`  
**Policy:** Every result below reflects an actual command executed and observed in this workspace. No test results are fabricated, and all untested areas or honest limitations are stated explicitly in Section 5.

---

## 1. Automated Build & Offline Unit Test Suites (`gradlew.bat build check integrationJar`)

Command executed:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; .\gradlew.bat build check integrationJar --no-daemon
```

| Suite / Task | Result | Verified Coverage |
|---|---|---|
| `:compileJava` / `:reobfJar` / `:reobfIntegrationJar` | **PASS** | Full clean compilation & SRG reobfuscation (Java 17). |
| `:agricultureEngineTest` | **PASS** | Agrarianism registry & 12 modifiers; all 10 ideologies × 4 enterprise types crop growth matrix (40 combinations); Communist public/collective (`+35%/+35%/+30%/+20%/-15%/-10%/+20%`) vs Communist private (`+25%/+25%/0%`); Agrarianism industrial/military trade-offs (`-10%/-10%/+10%`); HNS growth formula (`1.0 × 1.0 × 1.35 × 1.20 = 1.62`) & absolute frost=`0.0` invariant; all 10 `AGRICULTURAL_POLICY` presets; deterministic fractional yield accumulator (20 harvests at `+35%` = `+7` bonus); full `AgricultureBook` NBT save/load round-trip. |
| `:ideologyEngineTest` | **PASS** | All 10 ideologies including `AGRARIANISM`, all 16 policy domains (including `AGRICULTURAL_POLICY`), election policy resolver, 10,000 bps (`100.00%`) popularity invariant, v0→v2 migration & `NationalModifierApi`. |
| `:atlasIndexTest` | **PASS** | Geographical settlement atlas regression intact. |
| `:justiceBookTest` | **PASS** | Jail/outlaw persistence regression intact. |
| `:militaryPersistenceTest` | **PASS** | Military manpower & service law persistence intact. |
| `:populationPersistenceTest` | **PASS** | 10,001-citizen NBT round-trip (`399,782` bytes, write `79.96 ms`, read `77.82 ms`), workplace permissions & employment intact. |
| `:townClaimLimitTest` | **PASS** | Town level claim limits (`16/64/256/768/5000`) & OPaC capacity expansion intact. |
| Localization Parity Check (`en_us.json` vs `tr_tr.json`) | **PASS** | `1,909` keys in English, `1,909` keys in Turkish (`0` missing in TR, `0` missing in EN). |

---

## 2. Live Dedicated Forge 1.20.1 Server Integration Suites

Three independent dedicated Forge `47.4.28` server suites were executed end-to-end, each performing a live setup phase followed by a **full server shutdown and restart persistence verification phase**:

### Suite A: `agriculture-minimal` (Optional Mods Absent — HNC + OPaC Only)
Command:
```powershell
powershell -ExecutionPolicy Bypass -File D:\historicalnationscore\build\run-agriculture-check.ps1 -Fixture agriculture-minimal -MinimalOptionalMods -Phases agricultureSetup,agricultureRestart
```
- **Observed Result:** **PASS (`ALL PHASES PASSED (agricultureSetup, agricultureRestart)`)**
- **Key Verified Runtime Output:**
  - `HN AGRICULTURE SUMMARY: HNS=false Agraria=... CommunaKolkhoz=... crops=27 bonus=7 live=1 infraCost=200 irrigCost=160`
  - `HN AGRICULTURE RESTART PASS: Agraria=Anatolia Golden Wheat Estate, Kolkhoz=Red Banner Collective (parcels=2, crops=27, bonus=7)`
- **Confirmed Behaviors:**
  - Clean startup with zero crashes when HNS, Create, Villager Workers, Recruits, MTS, and HNA are all absent.
  - Agrarianism nation founding (`/nation createwith AGRARIANISM PARLIAMENTARY_REPUBLIC Agraria`) & Agrarian political party creation (`/party ideology AGRARIANISM`).
  - Strict `PropertyBook.effectiveParcel` rules: Wilderness `0%`, `RESIDENTIAL` plot `0%`, 1 block above 3D `FARM` quarter `0%`, inside 3D `FARM` quarter eligible, non-`FARM` (`APARTMENT`) 3D quarter inside a `FARM` plot `0%` (no bonus inheritance).
  - Multi-plot Communist Collective (`Red Banner Collective`) referencing 3 independent `FARM` parcels without merging/deleting parcel UUIDs; overlapping enterprise registration rejected; private plot confiscation into a State Farm rejected.
  - Communist Collective (`+35%` crop, `+35%` yield, `+30%` NPC, `+20%` machinery, `-20%` combined infra cost, `-10%` fuel, `+20%` municipal depot cap = `12` vs `10` in Liberalia) vs Communist Private (`+25%` crop, `+25%` yield, `0%` machinery/fuel, `-5%` policy-only infra).
  - Live `BlockBehaviour.getDrops` harvest test: 20 mature wheat harvests yielded **exact `27` wheat (`+7` deterministic fractional bonus)**; same-tick duplicate `getDrops` at the same coordinates awarded `0` extra items; immature wheat, Silk Touch tool, and player-placed `Melon` all awarded `0` bonus items.
  - Live Agrarianism livestock hooks: cow breeding cooldown scaled `6000 → 4800` (`-20%`); moving cow to wilderness and back did **not** reset or re-scale cooldown; chicken `eggTime` accelerated below `6000`.
  - Real `Ledger` treasury-funded upgrades: Lv.1 Infrastructure charged `200` (`-20%` of `250`); Lv.1 Irrigation charged `160` (`-20%` of `200` combining Agrarianism `-15%` and policy `-5%`).
  - Existing NPC citizen UUID assignment to enterprise without duplicating citizen identity.
  - Converting `FARM → RESIDENTIAL` immediately detached the parcel from the enterprise (`3 → 2` parcels) and zeroed bonuses.
  - Full server reboot verified 100% persistence of Agrarianism, enterprises, upgrade levels, storage links, worker UUIDs, production totals, admin matrix overrides, and strict migration idempotence.

### Suite B: `agriculture-fullstack` (Full 12-Mod Live Companion Stack)
Mods loaded simultaneously on the Forge `47.4.28` dedicated server (sourced from `D:\Historical Nations Seasons\.dev\server\mods\`):
- `historical_nations-14.3.1.jar`, `hns.jar` (Historical Nations Seasons), `SereneSeasons-9.1.0.3`, `GlitchCore-0.0.1.1`, `create-1.20.1-6.0.8.jar`, `workers-1.20.1-2.1.0.jar`, `recruits-1.20.1-1.15.2.jar`, `Immersive-Vehicles-1.20.1-25.0.0.jar`, `historical_nations_arsenal-0.16.0.jar`, `open-parties-and-claims-forge-1.20.1-0.33.0.jar`, plus vehicle content packs.

Command:
```powershell
powershell -ExecutionPolicy Bypass -File D:\historicalnationscore\build\run-agriculture-check.ps1 -Fixture agriculture-fullstack -FullCompanionStack -Phases agricultureSetup,agricultureRestart
```
- **Observed Result:** **PASS (`ALL PHASES PASSED (agricultureSetup, agricultureRestart)`)**
- **Key Verified Runtime Output:**
  - `[HNC-Agriculture] Connected cleanly to Historical Nations Seasons (HNS) API.`
  - `HN AGRICULTURE SUMMARY: HNS=true Agraria=... CommunaKolkhoz=... crops=24 bonus=6 live=1 infraCost=200 irrigCost=160`
  - `HN AGRICULTURE RESTART PASS: Agraria=Anatolia Golden Wheat Estate, Kolkhoz=Red Banner Collective (parcels=2, crops=24, bonus=6)`
- **Confirmed Full-Stack Behaviors:**
  - Zero Mixin errors across `CropHarvestYieldMixin`, `WorkerFarming`, `HarvesterGuard`, `PloughGuard`, `KineticEfficiencyMixin`, `MtsAgriculturalEngineMixin`, and `MtsAgriculturalEffectorMixin`.
  - Real HNS `YieldMixin` (priority `1000`) and HNC `CropHarvestYieldMixin` (priority `1100`) composed cleanly in a physical heated glass+magma greenhouse on `1936-01-01`: HNS yielded `18` base wheat across 20 tiles and HNC added `+6` deterministic bonus wheat (`24` total) with zero double-stacking.
  - Real Arctic winter check (`z = -16500` inside calibrated 1:500 Earth bounds) evaluated live HNS climate telemetry and preserved `0.0` effective growth under frost restrictions.

### Suite C: `ideology-regression` (Existing Ideology & Parliament System Regression)
Command:
```powershell
powershell -ExecutionPolicy Bypass -File D:\historicalnationscore\build\run-ideology-check.ps1 -Fixture ideology-regression -Phases ideologySetup,ideologyRestart
```
- **Observed Result:** **PASS (`ALL PHASES PASSED (ideologySetup, ideologyRestart)`)**
- **Confirmed:** All 10 ideologies, all 16 policy domains, factory ownership isolation, diplomacy locks, monarch heir succession, 10,000 bps popularity, Parliament bills, Historical Calendar caretaker transitions, active-election deferral, legacy v0→v2 save migration, and full server restart persistence remain 100% intact.

---

## 3. Real Defects Caught & Fixed During Verification

Running real Forge 1.20.1 server & client suites caught four genuine defects that were fixed and re-verified:
1. **`CropHarvestYieldMixin` Production SRG Target:** HNC intentionally omits a Mixin refMap; targeting only `"getDrops"` failed on SRG dedicated servers. Fixed to `@Inject(method = {"getDrops", "m_49635_"}, ..., remap = false)` (verified via `output.tsrg`).
2. **`HnsClimateBridge` Reflection Signature Mismatch:** Initial reflection lookup queried `HNS.active(ServerLevel, BlockPos)` and `HNS.at(ServerLevel, BlockPos)`, whereas live `hns.jar` declares both methods taking `net.minecraft.world.level.Level`. Caught on `agriculture-fullstack`, inspected with `javap`, fixed to `Level.class`, and confirmed live (`Connected cleanly to Historical Nations Seasons (HNS) API`).
3. **`MtsAgriculturalEffectorMixin` Field Type:** Bytecode inspection (`javap`) of `Immersive-Vehicles-25.0.0.jar` showed `PartEffector.boxTimeSpentAtPosition` is `Map<BoundingBox, Integer>` rather than a primitive `int`. Updated the mixin to accelerate positive integer map entries safely.
4. **Live Client GUI Layout & Localization Polish:** Visual inspection of initial screenshots caught a missing `hn.ideology.group.agrarian` key, a few hardcoded English words (`depots`, `items`, `moisture`, `BLOCKED`) in Turkish screens, and compact GUI Scale 3 text overlap in `FarmManagementScreen` and `PoliticalOverviewScreen`. All were fixed and visually re-verified across re-captured PNGs.

---

## 4. Live Forge 1.20.1 Client Visual Verification (15 Screenshots Captured & Inspected)

Command executed:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; .\gradlew.bat runClient -PhnTestClient=HnNetA -PhnIdeologyVisualTest --no-daemon
```
All 15 live screenshots in `D:\historicalnationscore\build\ideology-visual\screenshots\` were captured and visually inspected:
- **English — GUI Scale 2 (1280×720):** `en_us_scale2_ideology_select_agrarianism.png`, `en_us_scale2_ideology_select_agrarianism_neutral.png`, `en_us_scale2_overview_agriculture.png`, `en_us_scale2_overview_admin.png`, `en_us_scale2_farm_management_overview.png`, `en_us_scale2_farm_management_production.png`, `en_us_scale2_farm_management_climate.png`, `en_us_scale2_farm_management_land.png`.
- **Turkish — GUI Scale 2 (1280×720):** `tr_tr_scale2_ideology_select_agrarianism.png`, `tr_tr_scale2_overview_agriculture.png`, `tr_tr_scale2_farm_management_overview.png`, `tr_tr_scale2_farm_management_climate.png`.
- **Compact Layout — GUI Scale 3 (426×240 logical):** `en_us_scale3_ideology_select_agrarianism.png`, `en_us_scale3_overview_agriculture.png`, `en_us_scale3_farm_management_overview.png`.

All inspected screens show crisp Agrarianism wheat sheaf medallions (both Historical & Neutral packs), clean HOI4 steel-blue/olive-green/antique-gold styling, complete English & Turkish text parity, and zero overlapping or clipped widgets at both Scale 2 and Scale 3.

---

## 5. Honest Unresolved Limitations & Scope Boundaries

- **End-to-End Autonomous Driving/Contraption Tick Tests:** While all Create (`HarvesterGuard`, `PloughGuard`, `KineticEfficiencyMixin`), Villager Workers (`WorkerFarming`), and MTS/HNA (`MtsAgriculturalEngineMixin`, `MtsAgriculturalEffectorMixin`) mixins loaded with zero errors on the live 12-mod `agriculture-fullstack` dedicated server and had their target signatures verified via `javap`, autonomous multi-minute live world runs driving a physical HNA tractor entity or rotating a live Create Mechanical Harvester contraption across chunk boundaries were **not** scripted in the headless server fixture and should be spot-checked in an interactive playtest on the staging server.
- **Live Two-Client Multiplayer Sync Run:** Server-to-client snapshot payloads (`AgricultureNetwork.buildFarmSnapshot` & `buildNationalAgricultureSnapshot`) and `FarmManagementScreen` / `PoliticalOverviewScreen` rendering were verified directly, but an interactive two-player live LAN/dedicated multiplayer session clicking GUI actions concurrently was not executed in this automated run.
- **Unloaded Chunk Telemetry:** Livestock population counts and municipal food depot inventory sums strictly inspect **currently loaded chunks** without force-loading agricultural chunks. When enterprise parcels or food depots lie in unloaded chunks, the GUI honestly displays `(partial)` or `loaded/total` depot counts rather than inventing estimates.
- **Repository & World Safety:** No production world was touched, and no commits were pushed to GitHub.
