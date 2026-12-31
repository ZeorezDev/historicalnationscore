# Historical Nations Core — Functional Plots, Ownership & Property Market Test Report

**Date:** December 31, 2026  
**Environment:** Windows, Java 17 (`C:\Program Files\Java\jdk-17`), Minecraft `1.20.1`, Forge `47.4.28`, Workspace `D:\historicalnationscore`  
**Build Artifact:** `D:\historicalnationscore\build\libs\historical_nations-14.4.0.jar`

> **Engineering Honesty Policy:** Only genuinely executed and passed tests are reported as verified below. Every unverified scenario or environment limitation is explicitly listed in Section 5.

---

## 1. Offline Unit & Persistence Test Suites (`gradlew.bat build check integrationJar --no-daemon`)

**Result:** **BUILD SUCCESSFUL — 8 / 8 Offline Suites PASSED**

| Suite | Result | Verified Coverage |
|---|---|---|
| `:propertyMarketEngineTest` | **PASS** | All 10 ideological property presets, `JAIL` hard protection against privatization, residential vs. productive separation under Communism, legislative overrides (`PROPERTY_OWNERSHIP_POLICY` & `HOUSING_RENTAL_POLICY`), admin overrides, tax basis-point math, bidirectional `OwnershipModel ↔ FarmEnterpriseType / FactoryRegistry.Ownership` sync, `PropertyMarketBook` NBT round-trip, `SCHEMA_VERSION = 1` legacy migration, and tx idempotency journal. |
| `:ideologyEngineTest` | **PASS** | All 10 ideologies (including Agrarianism), **18 policy domains** (including the 2 new property & housing domains), election policies, 100.00% popularity math, v0→v2 migration & API. |
| `:agricultureEngineTest` | **PASS** | Agrarianism, 10×4 crop growth matrices, Communist specialization, HNS `1.62x` & frost `0.0x`, fractional yield & NBT persistence. |
| `:populationPersistenceTest` | **PASS** | 10,001 citizen records NBT round-trip (`399,809 bytes`), housing revocation, workplace permissions, transfer rollback. |
| `:militaryPersistenceTest` | **PASS** | Manpower formula, law parsing, registry NBT round-trip, indexes & reservations. |
| `:justiceBookTest` | **PASS** | Sentence timers, offline counting policy, NBT round-trip. |
| `:townClaimLimitTest` | **PASS** | Town level claim limits (`16/64/256/768/5000`), OPaC capacity expansion, clamping. |
| `:atlasIndexTest` | **PASS** | Geographical settlement index synthetic fixture regression. |

---

## 2. Dedicated Forge 47.4.28 Server Integration Tests (`PropertyServerTest`)

Executed via `build/run-property-check.ps1` across two full server lifecycles (**setup phase → clean shutdown → cold restart phase**):

### 2.1 Minimal Stack (`property-check` — HNC + OPaC 0.33.0 only)
- **Logs:** `build/property-check/propertySetup.log`, `build/property-check/propertyRestart.log`
- **Result:** `HN INTEGRATION PASS propertySetup` & `HN INTEGRATION PASS propertyRestart` (**100% PASS**).
- Confirmed zero missing-class crashes when optional mods (Create, HNS, HNA, MTS, Workers, Recruits) are absent.

### 2.2 Full Companion Mod Stack (`property-fullstack` — HNC + OPaC + Create 6.0.8 + HNS + SereneSeasons + GlitchCore + HNA + MTS + Workers 2.1.0 + Recruits 1.15.2)
- **Logs:** `build/property-fullstack/propertySetup.log`, `build/property-fullstack/propertyRestart.log`
- **Result:** `HN INTEGRATION PASS propertySetup` & `HN INTEGRATION PASS propertyRestart` (**100% PASS**).

### 2.3 Server-Side Scenarios Verified in Both Runs
1. **All 13 Existing `Parcel.Kind` Types:** Verified operational status evaluation and genuine mechanics across `RESIDENTIAL`, `APARTMENT`, `SHOP`, `INDUSTRIAL`, `EMBASSY` (foreign nation accreditation & ambassador), `INN` (registered bed + paid check-in via `Banking`), `PUBLIC` (treasury-funded upkeep & bounded stability contribution via `PoliticalMetricsEngine`), `ARENA` (opt-in PvP combat gating, keep-inventory, non-lethal duel mode), `WILDS` (granular timber/flora/stone harvest rules), `BANK` (exchange/branch service fee), `JAIL` (hard lock against privatization), `STATION` (code/line/ticket registration), and `FARM` (shared ownership sync with `AgricultureBook`).
2. **All 4 Ownership Models:** Verified `PRIVATE`, `MUNICIPAL`, `STATE`, and `COLLECTIVE` transitions, collective member roles/permissions, and `Ledger.Kind.COLLECTIVE` treasury isolation.
3. **Multi-Currency Taxed Atomic Sales & Race Protection:**
   - Verified real registered-currency sales in both custom national currency (`LBD`) and reference currency (`TRY`), atomic buyer debit (`price + tax`), seller credit (`price`), and treasury tax credit (`tax`) with zero currency minting.
   - Verified simultaneous/duplicate purchase protection via optimistic `revision` mismatch and duplicate `txId` idempotency rejection.
   - Verified **parent plot sale preserves independently owned 3D `APARTMENT` quarter** (owner, governance, and boundaries untouched).
   - Verified unauthorized purchase/transfer/listing attempts and `JAIL` privatization are rejected server-side.
4. **Persistent Rentals & Refundable `ESCROW` Deposits:**
   - Verified rental listing, lease signing, first-period rent + rental tax settlement, and security deposit lock in `Ledger.Kind.ESCROW`.
   - Verified tenant permission enforcement during active lease, lease termination, automatic escrow refund to tenant on clean exit, revocation of temporary tenant permissions, and safe post-expiry **Belongings Retrieval Window** (`48h`).
   - Verified zero negative balances and zero tenant inventory confiscation.
5. **Ideological Property Policies & Zero Confiscation:**
   - Verified **Communism** blocks new private productive `FARM`/`INDUSTRIAL`/`SHOP` sales while allowing personal residential housing and public/free housing.
   - Verified **Nationalism** blocks foreign purchase/rental attempts.
   - Verified **Fascism** requires executive government sale approval before completing productive property sales.
   - Verified **ideology change never confiscates or alters existing private player property**.
   - Verified `/plot admin policy` runtime overrides and persistence across server restart.
6. **Public Housing & Restart Persistence:**
   - Verified `FREE_HOUSING` and treasury-funded `SUBSIDIZED_HOUSING` allocation without transferring legal title or duplicating beds/citizens.
   - Verified full cold-restart persistence (`propertyRestart`) of all parcels, 3D quarters, ownership models, collective members, active rentals, escrow balances, allocations, plot function configs, history logs, and admin policy overrides.

---

## 3. Regression Suites on Final Built JAR

| Regression Fixture | Command | Result |
|---|---|---|
| **Agriculture Regression** (`agri-regression`, minimal stack) | `build/run-agriculture-check.ps1 -Fixture agri-regression -MinimalOptionalMods` | **PASS** (`HN INTEGRATION PASS agricultureSetup` & `agricultureRestart`; verified shared `FARM` compatibility under Communism's new productive-sale restriction). |
| **Ideology Regression** (`ideology-regression`, minimal stack) | `build/run-ideology-check.ps1 -Fixture ideology-regression -MinimalOptionalMods` | **PASS** (`HN INTEGRATION PASS ideologySetup` & `ideologyRestart`; 100% persistence verified). |

---

## 4. Live Forge 1.20.1 Client Visual Verification (`PropertyVisualClientTest`)

Executed via `gradlew.bat runClient -PhnTestClient=HnNetA -PhnPropertyVisualTest --no-daemon` at `1280×720` across **English (`en_us`)**, **Turkish (`tr_tr`)**, **GUI Scale 2**, and **GUI Scale 3** (`16` captured screenshots under `build/property-visual/screenshots/`):

- **Captured & Visually Inspected Views:**
  - `PlotManagementScreen` across all 8 tabs: `Overview` (Scale 2 EN/TR + Scale 3 EN), `Ownership` (Communism restrictions EN/TR), `Sale` (Tax breakdown & confirmation EN/TR), `Rental` (Active lease & escrow), `Allocation` (Public housing), `Functionality` (`ARENA` & `STATION` dynamic editors), `Permissions` (Matrix), and `History` (Audit log).
  - `PropertyMarketScreen`: `For Sale` directory in Scale 2 (EN/TR) and Scale 3 (EN).
- **Layout Issues Found & Fixed During Inspection:**
  1. Footer `Property Market` / `Mülkiyet Pazarı` button clipped at `78px` → widened to `104px`.
  2. Header & directory `Locate` / `Haritada Bul` buttons clipped in Turkish → widened to `70–72px`.
  3. GUI Scale 3 `Overview` bottom summary card overflowed panel border → made card heights responsive to viewport height.
  4. `STATION` functionality input boxes touched card left border → shifted `x` right for clean padding.
  5. Raw `SUBSIDIZED_HOUSING` enum string shown on Overview card → routed through localized translation key.
- Re-ran `runClient -PhnPropertyVisualTest` after fixes and visually re-inspected all modified PNGs: **zero overlap, zero clipping, clean Turkish diacritics (`ğ, ş, ı, İ, ö, ü, ç`) across EN, TR, Scale 2, and Scale 3.**
- **Localization Parity Verified:** `en_us.json` = `2,207` keys, `tr_tr.json` = `2,207` keys (`0` missing keys in either locale).

---

## 5. Honest Limitations & Unverified Items

- **Live Multi-Client TCP Packet Click-Race:** Simultaneous purchase locking (`revision` + idempotent `txId`) and packet authorization were verified directly through server-side integration tests (`PropertyServerTest`), not with two separate live Forge GUI clients clicking Buy simultaneously over real TCP sockets.
- **Visual Harness Data Source:** `PropertyVisualClientTest` exercises the real compiled `PlotManagementScreen` and `PropertyMarketScreen` inside a live Forge 1.20.1 client with server-shaped snapshots; live client-to-server button click round-trips over a running multiplayer server were not executed manually in a live client session.
- **Long-Running Real-Time / Historical Calendar Multi-Day Drift:** Rental scheduling (`tickRentals`), grace-period expiration, and daily `PUBLIC` / `SUBSIDIZED_HOUSING` upkeep were verified via controlled server ticks and simulated timestamps rather than multi-day wall-clock uptime.
- **Repository Safety:** No production world was modified and no commits were pushed to GitHub.
