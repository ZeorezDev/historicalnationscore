# Historical Nations Core — Political & Ideology System Verification Report

**Date:** 2026-12-29  
**Mod Version:** `14.3.1` (`historical_nations-14.3.1.jar`)  
**Minecraft / Forge / Java:** Forge `1.20.1-47.4.28`, OpenJDK `17.0.12`  
**Workspace & Caches:** All Gradle caches, temporary directories, downloaded assets, dedicated test fixtures, and visual capture outputs were stored strictly on `D:\historicalnationscore\build\`.

---

## 1. Executive Summary

| Verification Suite | Environment | Result | Details |
| :--- | :--- | :--- | :--- |
| Full Gradle Build & Reobfuscation | JDK 17 (`gradlew.bat build check integrationJar`) | **PASS** | `historical_nations-14.3.1.jar` and `historical_nations-integration-tests-14.3.1.jar` built cleanly with 0 errors |
| `ideologyEngineTest` (Offline) | Gradle `JavaExec` (`offline` sourceSet) | **PASS** | 9 ideologies, 15 policy domains, election policies, 100.00% popularity math, legacy NBT migration, `NationalModifierApi` |
| Existing Offline Checks (5 suites) | Gradle `check` | **PASS** | `atlasIndexTest`, `justiceBookTest`, `militaryPersistenceTest`, `populationPersistenceTest` (10,001 records), `townClaimLimitTest` |
| Dedicated Server — Ideology Suite (Full Mods) | Stock Forge 47.4.28 (`OPaC + Workers + Recruits`) | **PASS** | `ideologySetup` → full JVM shutdown → `ideologyRestart` (`build/ideology-full/`) |
| Dedicated Server — Ideology Suite (Minimal Mods) | Stock Forge 47.4.28 (`OPaC` only; NO Workers/Recruits/Create) | **PASS** | `ideologySetup` → full JVM shutdown → `ideologyRestart` (`build/ideology-minimal/`) — 0 mixin or `NoClassDefFoundError` failures |
| Dedicated Server — Parliament & Physical Ballots Regression | Stock Forge 47.4.28 (`OPaC + Workers + Recruits`) | **PASS** | `parliamentSetup` → full JVM shutdown → `parliamentRestart` (`build/ideology-reg-parl/`) |
| Dedicated Server — Military / Recruits Regression | Stock Forge 47.4.28 (`OPaC + Workers + Recruits`) | **PASS** | `militarySetup` → full JVM shutdown → `militaryRestart` (`build/ideology-reg-mil/`) |
| Localization Parity Check (`en_us.json` vs `tr_tr.json`) | Python verification script | **PASS** | 1,667 keys in `en_us.json`, 1,667 keys in `tr_tr.json`, 0 missing keys in either language |
| Live Client Visual & Layout Capture (14 Screenshots) | Real Forge 1.20.1 Client (`1280×720`, NVIDIA RTX 3060) | **PASS** | EN & TR, Historical & Neutral Wikimedia icon packs, GUI Scale 2 & compact Scale 3 (`build/ideology-visual/screenshots/`) |

---

## 2. Real Bugs Caught & Fixed During Testing

Real server and client execution uncovered four genuine defects that were fixed and re-verified:

1. **Pre-1970 Historical Calendar Negative Epoch Bug (`PoliticalMetricsEngine`, `PoliticalReformService`, `IdeologyModels`, `IdeologyNetwork`):**
   - *Symptom:* In `ideologySetup` on the real 1936 Historical Calendar, `PoliticalMetricsEngine.setPlayerPreference` threw `Political preference change is on cooldown (12419 historical days remaining)` on a brand-new citizen.
   - *Root Cause:* `1936-01-01` has negative Unix epoch seconds (`-1,072,915,200`), so default `0L` unset cooldown/timestamp fields evaluated as `1970-01-01` (34 years in the future).
   - *Fix:* Replaced `0L` sentinels with `NationPoliticalState.UNSET_HIST_SEC = Long.MIN_VALUE` across all cooldown, decay, drift, and clamp checks, and verified both `ideologySetup` and `ideologyRestart` afterward.
2. **`/nation createwith` Election Policy Default Bug (`NationCommands`, `PoliticalReformService`, `ElectionPolicyResolver`, `IdeologyNetwork`):**
   - *Symptom:* `/nation createwith SOCIALISM PARLIAMENTARY_REPUBLIC Socialia` failed with `Mandatory democratic elections cannot be disabled under PARLIAMENTARY_REPUBLIC`.
   - *Root Cause:* `NationCommands` passed hardcoded `ElectionPolicyMode.OPTIONAL` instead of resolving the authoritative default mode for `(ideology, government)`.
   - *Fix:* Added `ElectionPolicyResolver.defaultChoiceFor(world, ideologyId, gov)` and wired `null` optional-choice handling in `PoliticalReformService.initialConfigure`, `PoliticalReformService.initiateReform`, `NationCommands`, and `IdeologyNetwork`.
3. **HOI4 Donut Pie Chart Invisible in First Client Capture (`PoliticalOverviewScreen`):**
   - *Symptom:* In the first client screenshot capture, the `100%` center label rendered without the colored donut ring.
   - *Root Cause:* `BufferBuilder` triangles wound clockwise in Y-down screen coordinates were culled by OpenGL backface culling, and a local `record Slice` failed reflective access.
   - *Fix:* Promoted `PieSlice` to a typed member record (zero reflection) and added `gg.flush()`, `RenderSystem.disableCull()`, and `RenderSystem.enableCull()` around `BufferUploader.drawWithShader(...)`. Verified crisp rendering in the second client capture.
4. **Confirmation Modal Font Bleed-Through & Scale 3 Clipping (`IdeologySelectionScreen`, `PoliticalOverviewScreen`):**
   - *Symptom:* Underlying `GuiGraphics.drawString` text flushed over the confirmation modal backdrop, `[API]` was truncated on narrow two-column rows, and GUI Scale 3 bottom controls touched the frame edge.
   - *Fix:* Flushed `GuiGraphics` before raising modal pose z-depth (`+260`) over an opaque dark-steel frame, moved `[API]` onto the right-aligned value string, added party-colored `[ABBR]` badge rendering to the Ruling Party card, tightened Scale 3 card heights, and shortened EN/TR footer strings. Re-captured and visually re-verified all screenshots.

---

## 3. Detailed Test Coverage Executed

### 3.1 Offline Unit & Verification Suite (`gradlew.bat check`)
Command:
```powershell
.\gradlew.bat build check integrationJar --no-daemon
```
Verified assertions in `IdeologyEngineTest`:
- All 9 built-in ideology JSON files load cleanly with 0 validation errors; malformed custom JSON definitions are rejected safely.
- All 15 `PolicyDomain` enums and whitelisted `PolicyOption` catalogs validate cleanly with zero executable scripts/commands.
- `ElectionPolicyResolver` resolves `MANDATORY` for `PRESIDENTIAL_REPUBLIC`, `PARLIAMENTARY_REPUBLIC`, and `CONSTITUTIONAL_MONARCHY`, `DISABLED` for `ABSOLUTE_MONARCHY`, `MILITARY_GOVERNMENT`, and default `FASCISM + ONE_PARTY_STATE`, and `OPTIONAL` for `COMMUNISM + ONE_PARTY_STATE`; enforces democratic maximum term caps and refuses disabling mandatory elections.
- `PoliticalMetricsEngine.allocateExactBps` sums strictly to `10,000 bps` (`100.00%`) across arbitrary fractional distributions.
- `PoliticsMigration.migrateIfNeeded` upgrades legacy schema `v0` NBT to `v2` non-destructively (preserving parties, offices, ballots, and existing ideology/government fields) and is strictly idempotent on repeated calls.
- `NationalModifierApi` exposes `RESEARCH_TECHNOLOGY_DEVELOPMENT` honestly as `EXTERNAL_API_ONLY` until an external companion consumer registers.

### 3.2 Dedicated Forge 1.20.1 Server Suite (`IdeologyServerTest`)
Executed via `D:\historicalnationscore\build\run-ideology-check.ps1`:
- **Full optional mods (`build/ideology-full/`):** `open-parties-and-claims`, `workers`, `recruits`, `historical_nations-14.3.1.jar`, `historical_nations-integration-tests-14.3.1.jar`.
- **Minimal optional mods (`build/ideology-minimal/`):** `open-parties-and-claims`, `historical_nations-14.3.1.jar`, `historical_nations-integration-tests-14.3.1.jar` (Workers, Recruits, and Create absent).

Verified live on dedicated server in BOTH configurations:
1. All 9 ideologies (`LIBERALISM`, `CONSERVATISM`, `SOCIAL_DEMOCRACY`, `SOCIALISM`, `COMMUNISM`, `FASCISM`, `MONARCHISM`, `NATIONALISM`, `NON_ALIGNED`) configured and exercised across 8 live nations (including `/nation createwith SOCIALISM PARLIAMENTARY_REPUBLIC Socialia`).
2. Server-side compatibility and authority rejections: `FASCISM + PARLIAMENTARY_REPUBLIC` rejected, `LIBERALISM + MILITARY_GOVERNMENT` rejected, non-leader initial configuration rejected.
3. Authoritative election policies: Liberal Presidential Republic (`MANDATORY`), Absolute Monarchy (`DISABLED`), Fascist One-Party State (`DISABLED` by default), Communist One-Party State (`OPTIONAL` enabled), plus admin override enabling/restoring Fascist One-Party internal elections with persisted audit log entries.
4. Real gameplay modifier application, deduplication, and ownership isolation:
   - Deterministic modifier recomputation after cache invalidation (zero duplicate stacking).
   - `TRADE_EFFICIENCY`: verified `WorldRegistry.importTariffBps` reduced effective customs duty for Liberalia (`< 1000 bps`) and raised customs friction for Patria/Authorita (`> 1000 bps`).
   - `ADMINISTRATIVE_COSTS` / `GOVERNMENT_EXPENDITURE`: verified `DailyFinance.nationUpkeepMultiplier` higher for Communa than Neutralia.
   - `CONSTRUCTION_EFFICIENCY`: verified `GoldCosts.claimCostForNation` lowered claim gold cost for Communa.
   - `PUBLIC_FACTORY_EFFICIENCY` / `PRIVATE_FACTORY_EFFICIENCY`: verified strict ownership isolation in `NationalGameplayHooks.factoryEfficiencyMultiplier` — Communist `STATE` factory received public bonus (`> 1.05x`), Communist domestic `PRIVATE` factory received private trade-off (`< 1.00x`), and foreign-owned factory in Communist territory received exactly `1.00x`.
   - `DIPLOMATIC_FLEXIBILITY`: verified hostile ideology group (`FASCISM` vs `COMMUNISM`) blocked alliance formation while `NON_ALIGNED` + `LIBERALISM` formed an alliance.
   - `MILITARY_RECRUITMENT_CAPACITY` & `MILITARY_MAINTENANCE_EXPENDITURE`: verified Fascism pairs recruitment bonus with elevated military expenditure.
5. Monarchy succession crisis: designating a royal heir resolved the legitimacy penalty (`+10` legitimacy gain verified).
6. Popularity & anti-manipulation: live popularity summed strictly to `10,000 bps` (`100.00%`); real player voluntary preference applied cleanly; immediate second preference change blocked by the 7-historical-day cooldown.
7. Parliament, democratic constitutional safeguards, and reform lifecycle:
   - `ParliamentService.establishParliament` established a 5-seat assembly; attempting to amend `advisoryOnly=true` under a democratic government failed with `IMPLEMENTATION_FAILED`.
   - `PoliticalReformService.enactOrProposePolicy` submitted a `SET_NATIONAL_POLICY` parliamentary bill (`FREE_TRADE`) and enacted it cleanly via `LawEffectEngine`.
   - `PoliticalReformService.initiateReform` (`LIBERALISM` → `SOCIAL_DEMOCRACY`, `PARLIAMENTARY_REPUBLIC`) required parliamentary bill approval, transitioned to `TRANSITIONING` with `caretakerActive = true`, respected `HistoricalCalendar.setPaused(true)`, completed atomically when `HistoricalCalendar.advanceDays(30)` ran, preserved existing parliament seats, immediately removed old Liberalism modifiers and applied Social Democracy modifiers, and enforced the historical-day reform cooldown against exploit switching.
8. Active election safety: starting an election in Patria and initiating a reform deferred the reform cleanly (`DEFERRED_ELECTION`) without discarding the active election.
9. Legacy v0→v2 NBT migration verified on live server, preserving legacy parties and ballots idempotently.
10. Full JVM server shutdown and reboot (`ideologyRestart`): verified 100% persistence of ideologies, governments, policies, cooldowns, deferred reforms, royal heir, admin audit log, political Chronicle events, and fresh modifier recalculation.

### 3.3 Existing System Regression Suites
- `parliamentSetup` + `parliamentRestart` (`build/ideology-reg-parl/`): **PASS** — verified physical ballot boxes, voting booths, sealed voting papers, D'Hondt seat allocation, coalitions, ministries, `LawEffectEngine`, veto/override, repeal precedence, physical referendums, and full restart persistence.
- `militarySetup` + `militaryRestart` (`build/ideology-reg-mil/`): **PASS** — verified Villager Recruits compatibility, `Manpower` capacity scaling, service laws, upkeep, and restart persistence.
- *Note on legacy `ElectionTest`:* `ElectionTest.setup` calls `WorldRegistry.createTown`, which intentionally throws `geo_names_locked` under v12.4+ GeoNames Earth-map enforcement. Physical election, booth, ballot box, and parliamentary seat election compatibility was instead verified via `ParliamentTest` (`parliamentSetup`/`parliamentRestart`).

### 3.4 Real Client Visual & Localization Verification (`IdeologyVisualClientTest`)
Command:
```powershell
.\gradlew.bat runClient -PhnTestClient=HnNetA -PhnIdeologyVisualTest --no-daemon
```
All 14 screenshots were captured in a live Forge 1.20.1 client (`1280×720`) and visually inspected under `D:\historicalnationscore\build\ideology-visual\screenshots\`:
- `en_us_scale2_ideology_select_liberalism.png` — Historical Wikimedia icons, search bar, dossier, `[API]` honesty badge, 6-government bar, mandatory democratic constitutional lock.
- `en_us_scale2_ideology_select_fascism_neutral.png` — Configurable Neutral Icon Pack verified; Fascism authoritarian preset (`One-Party`, `Military`) with democratic governments locked and `Elections: DISABLED (Regime/Server Rule)`.
- `en_us_scale2_ideology_confirm_modal.png` & `tr_tr_scale2_ideology_confirm_modal.png` — Solid zero-bleed modal showing Current vs Proposed emblems, Removed vs Newly Applied modifiers, election rule, stability/caretaker/cooldown impact, Cancel & Confirm buttons.
- `en_us_scale2_overview_dashboard.png` & `tr_tr_scale2_overview_dashboard.png` — National flag, State Ideology medallion, Head of State/Government faces, distinct party-colored `[CLP]` Ruling Party card, Stability & Legitimacy gauges, circular HOI4 donut pie chart (`100%`), legend with trends, Ruling/Opposition/Independent bar, `Players | Sim. NPCs` footer, and Active National Modifiers.
- `en_us_scale2_overview_policies.png` & `tr_tr_scale2_overview_policies.png` — 15 National Policy domains with active highlights and incompatible option locks.
- `en_us_scale2_overview_history.png` — Political Chronicle timeline with historical dates.
- `en_us_scale2_overview_admin.png` — Server Admin tab with Reload JSON, Export Templates, Historical/Neutral icon pack toggle, per-ideology One-Party election override & enable/disable toggles, and Audit Log.
- `en_us_scale3_ideology_select_liberalism.png`, `en_us_scale3_overview_dashboard.png`, `tr_tr_scale3_overview_dashboard.png` — Compact GUI Scale 3 (`426×240` logical) verified readable with zero frame overflow and proper Turkish diacritics (`ğ, ş, ı, İ, ö, ü, ç, â, û`).

---

## 4. Honest Unresolved Limitations & External Scope

1. **Create 6.0.8 Runtime Kinetic Mixin Verification:** `KineticEfficiencyMixin` compiles cleanly against the Create 6.0.8 slim API and skips gracefully when Create is absent (verified in `ideology-full` and `ideology-minimal`). However, the Create 6.0.8 runtime JAR (with Flywheel/Ponder) was not installed in the stock headless dedicated test server fixture, so live kinetic SU output scaling on an in-world Create stress network was not executed at runtime in this test pass and should be verified on a staging server with Create 6.0.8 installed.
2. **Research & Technology Modifier (`RESEARCH_TECHNOLOGY_DEVELOPMENT`):** Standalone Historical Nations Core does not include a technology tree (planned for companion mod *Historical Nations Arsenal*). This modifier is honestly flagged `EXTERNAL_API_ONLY` / `[API]` in all UIs and docs and exposed via `NationalModifierApi` until HNA registers a live consumer.
3. **Live Two-Client Multiplayer Packet Round-Trip:** Server-side `IdeologyNetwork.buildSnapshot(...)` and client-side screen rendering were both executed and verified on real Forge 1.20.1 JVMs, and packet encoders/decoders/rate-limit/serial guards are compiled and registered; however, an interactive two-client multiplayer session over live TCP networking was not executed in this test pass.
4. **Historical Nations Seasons Companion Hooks:** `NationalModifierApi` provides stable public getters (`getModifier`, `getMultiplier`, `registerModifierConsumer`) for *Historical Nations Seasons* and *Historical Nations Arsenal* without circular dependencies; cross-mod consumption requires the companion mods to call `NationalModifierApi`.
