# Living Nations development progress

## v14.3.1+ — Agrarianism, Agricultural Ideologies & Farm Plot System Expansion (December 30)

Extended the ideology rework and existing `FARM` parcel/quarter architecture into a complete server-authoritative agricultural economy integrated with Historical Nations Seasons, Villager Workers, Create 6.0.8, and Historical Nations Arsenal / Immersive Vehicles:

- **Agrarianism (`AGRARIANISM`) & 10-Ideology Agricultural Profiles:** Added `AGRARIANISM` (*Agrarianism* / *Tarımcılık (Agraryanizm)*, olive green `#5D7A32`) with Wikimedia Commons wheat sheaf emblems (`File:Wheat garb.svg` CC0 1.0 historical; `File:Wheat - Lorc - game-icons.svg` CC BY 3.0 neutral; documented in `IDEOLOGY_ASSET_CREDITS.md`) and 10-slot strip atlas. Added 12 new functional agricultural/industrial trade-off modifiers (31 categories total), `EconomicModel.AGRARIAN_RURAL`, and the 16th policy domain (`PolicyDomain.AGRICULTURAL_POLICY` with 10 ideology-aligned presets).
- **Existing FARM Parcel Reuse & Multi-Plot Farm Enterprises (`agriculture` package + `api.AgricultureApi`):** Built `FarmEnterpriseType` (`PRIVATE_FARM`, `MUNICIPAL_FARM`, `STATE_FARM`, `COLLECTIVE_FARM`), `FarmModels`, `AgricultureConfig` (`historical_nations-agriculture.toml`), `AgricultureBook` (spatial indexes + idempotent schema v1 legacy `FARM` migration), `AgricultureModifierEngine` (strict `PropertyBook.effectiveParcel` quarter-first lookup, 10×4 final crop growth matrix without double-stacking, Communist public/collective specialization, Agrarianism specialization with industrial trade-offs, bounded LRU cache with instant invalidation), `AgricultureService`, `AgricultureBridge`, `AgricultureNetwork`, and `FarmCommands` (`/farm` + `/hnc admin agriculture`).
- **Functional Gameplay & Optional Mod Integrations:** Implemented `HnsClimateBridge` (zero-dependency reflection verified against live `hns.jar` `HNS.active(Level, BlockPos)` / `HNS.at(Level, BlockPos)` / `Farms.score`), `AgricultureGameplayHooks`, `CropHarvestYieldMixin` (single authoritative `BlockBehaviour.getDrops`/`m_49635_` hook at priority `1100` with maturity/Silk Touch/player-placed/same-tick dedup & bounded fractional accumulator), livestock breeding/egg/wool/milk hooks, `WorkerFarming` scheduling efficiency & HNS seasonal planting, Create `HarvesterGuard`/`PloughGuard`/`KineticEfficiencyMixin`, and MTS/HNA `MtsAgriculturalEngineMixin`/`MtsAgriculturalEffectorMixin`. Wired into `DailyFinance`, `TradeBook`, and `PopulationService`/`PopulationSites`.
- **HOI4-Inspired Farm Management GUI & National Agriculture Overview:** Built `FarmManagementScreen` (Overview, Active Modifiers, and all 9 management sections with 14-day stacked production chart and live HNS crop suitability bars), added the `Agriculture` / `Tarım` tab and Admin Agricultural Balancing controls to `PoliticalOverviewScreen`, and reached 100% EN/TR parity (`1,909` keys each).
- **Real Verification Performed:** Passed `gradlew.bat build check integrationJar` (all 7 offline suites including `agricultureEngineTest` & `ideologyEngineTest`), dedicated Forge 47.4.28 server suites `agriculture-minimal` (OPaC only, setup + restart), `agriculture-fullstack` (12-mod stack including live HNS, SereneSeasons, GlitchCore, Create 6.0.8, Workers 2.1.0, Recruits 1.15.2, MTS 25.0.0, HNA 0.16.0, OPaC 0.33.0 — setup + restart), and `ideology-regression` (setup + restart), plus 15 visually inspected live Forge 1.20.1 client screenshots (EN & TR, GUI Scale 2 & 3). Full verified findings and honest limitations are documented in `AGRICULTURAL_TEST_REPORT.md` and `COMPATIBILITY.md`. No production worlds modified and nothing pushed to GitHub.

## v14.3.1 — Comprehensive Ideology, Government & Political System Rework (December 29)

Overhauled the political ideology architecture into a data-driven, server-authoritative political simulation while preserving all completed parliament, physical ballot, flag, party logo, chronicle, population, military, and industrial systems:

- **Core Ideology & Modifier Engine (`ideology` package + `api.NationalModifierApi`):** Added `ModifierType` (19 categories), `IdeologyModels`, `IdeologyRegistry` (9 built-in JSON definitions + validated server overrides), `NationalPolicyCatalog` (15 whitelisted policy domains), `NationalModifierEngine` (deterministic UUID-keyed server recomputation with clamping and zero duplicate stacking), `ElectionPolicyResolver` (`MANDATORY`/`OPTIONAL`/`DISABLED` with constitutional democratic locks), `PoliticalMetricsEngine` (0–100 Stability, 0–100 Legitimacy, strict 10,000 bps = 100.00% HOI4 popularity separating real players from simulated NPCs), `PoliticalReformService` (HNC Historical Calendar timers/cooldowns using `Long.MIN_VALUE` sentinel for negative 1936–1950 epoch seconds, caretaker transitions, active-election deferral), `PoliticsMigration` (idempotent v0→v2 migration), and `NationalGameplayHooks` (strict public/private/foreign factory ownership isolation, territory construction/crop modifiers, optional Create `KineticEfficiencyMixin`).
- **Wikimedia Commons Iconography & Redesigned Grand-Strategy GUIs:** Verified and locally rasterized 9 Historical + 9 Neutral 128×128 RGBA emblems from Wikimedia Commons (`IDEOLOGY_ASSET_CREDITS.md`), updated `ideologies.png`, and built `IdeologyIcons`, `IdeologySelectionScreen` (searchable selector, detailed dossier, government compatibility/election policy bar, zero-bleed confirmation diff modal), `PoliticalOverviewScreen` (4 tabs, circular HOI4 donut chart, stability/legitimacy factor tooltips, distinct custom party branding, citizen stance picker, admin tab), and `IdeologyNetwork` (`historical_nations:ideology` v1). Complete EN & TR localization (`1,667` keys each, 0 mismatches).
- **Real Verification Performed:** Passed `gradlew.bat build check integrationJar` (all 6 offline suites including `ideologyEngineTest`), full dedicated Forge 47.4.28 server `ideologySetup`/`ideologyRestart` both WITH (`OPaC + Workers + Recruits`) and WITHOUT optional mods (`OPaC` only), regression runs for `parliamentSetup`/`parliamentRestart` and `militarySetup`/`militaryRestart`, and 14 live Forge 1.20.1 client GUI screenshots (EN & TR, Historical & Neutral packs, GUI Scale 2 & 3) visually inspected and refined. See `POLITICAL_TEST_REPORT.md` for full results and honest limitations (Create 6.0.8 runtime JAR not installed in headless server fixture; `RESEARCH_TECHNOLOGY_DEVELOPMENT` is `[API]`-only awaiting HNA; live two-client multiplayer packet test not run). No changes pushed to GitHub.

## v14.2.1 — National & Municipal Flags

Town and Nation offices share the party branding transport, source validation, disk quota and dynamic texture cache. Each registry record persists its own optional flag hash. The client receives ownership metadata at login and on edits, and requests pixels when a flag becomes visible.

Target: v14.0.0, followed by v14.1.0 and v14.2.0. Baseline: local HNC 13.2.0, Forge 47.4.28, Java 17. The current build is a development prerelease.

## Implemented in the working tree

- Added the population package (PopulationData, PopulationSites, PopulationService, PopulationConfig, PopulationPages and PopulationCommands), the VillagerBirth mixin and the municipal_food item tag.
- Separate world SavedData stores independent citizen and entity UUIDs, town affiliation, timestamps, age/role, location, lifecycle, reservations, food balances and online immigration deadlines. Nation affiliation uses WorldRegistry.
- Plot and Quarter registration resolves the effective property at the bed and verifies its owner. Municipal properties use the current mayor. Existing plot ownership, voting, claims and player membership remain in their original systems.
- Configurable immigration, municipal inventory consumption, vanilla breeding integration, child maturation, population commands and administrative migration preview/registration.
- Town and Nation population tabs, paginated citizen data and a political map population overlay. Added English and Turkish strings, a map protocol revision, config registration and resource metadata.
- Added PopulationPersistenceTest and two dedicated-server fixture phases in PrototypeServerTest. Gradle check runs the compressed NBT persistence test.

## Compatibility inspection

In Earth Map Singleplayer the installed jars are Workers 2.0.3 and Recruits 1.15.2. Other profiles contain older versions. The inspected Workers metadata declares a dependency on Recruits 1.15.0 or later. Both jars declare all rights reserved. Neither is bundled. Workers 2.0.3 exposes trades, work areas and an Allay conversion path in VillagerEvents. Recruits 1.15.2 has separate createRecruit, createHiredRecruitFromVillager and spawnHiredRecruit boundaries. Do not infer these hooks from the old Workers reference branch.

## Verification and release gates

- Compile and Gradle build run with JDK 17 and a private dependency cache under build on D:. Cached dependencies were sufficient.
- Compressed NBT round trip, unique entity/citizen binding, fractional food credit, immigration deadline, housing revocation and existing atlas regression checked by Gradle.
- Normal dedicated-server networking failed during Netty selector initialization: the environment denies loopback connections. This prevents the requested real remote-client acceptance test. Socketless fixture results must be reported separately.
- Further work before a v14.0.0 release: exercise actual housing, immigration, reproduction and transfer/revocation cases on a dedicated server, fault-injection across independent entity/chunk and SavedData saves, population history and welfare notifications, large live entity benchmarks and a real two-client permission/GUI run.
- No release checkpoint for v14.0.0, v14.1.0 or v14.2.0. Workforce employment/salaries/protection, army service laws, manpower, casualties and demobilization are outstanding. Do not advance the release version based on a successful development build alone.

## 2026-12-09 — client navigation and server verification

The HnNetB crash on December 8 at 18:42 was an assertion in PartyVisualClientTest stage 23. ParliamentNetwork now tags explicit navigation separately from action responses. ParliamentScreen applies a requested tab while open and ignores stale refreshes after closure or a nation switch. The visual test now requests tab 3 with the screen still open. A direct check against the compiled ParliamentScreen passed for navigation, refresh, bill focus and tab bounds. The interactive two-client rerun is pending. The reported launcher startup problem has not been reproduced or linked to this stack trace.

Gradle build succeeded with Java 17. The atlas test and compressed NBT test passed. The latter saved 10,001 records in 58.13 ms (398,964 bytes) and read them in 58.96 ms. A separate, socketless Forge 47.4.28 test world passed populationSetup and populationRestart with OPaC, fake players, real blocks and a villager. Tests covered denial to an outsider, owner registration, duplicate registration rejection, a barrel, a safe arrival point, preview and registration, player/NPC counts, restart and revocation. These fixtures did not test immigration timing or breeding.

### Active entity benchmark

Dedicated flat test world, Java 17, 2 GiB max heap, 3 active processors. Each stage used 40 warm-up ticks and 100 sampled ticks. The benchmark kept nine chunks active in its own test world. It measured vanilla villagers with AI and HNC loaded. The short run covers the following samples only.

| Active villagers | Approx. TPS | Mean MSPT | Used heap MiB |
| ---: | ---: | ---: | ---: |
| 0 | 19.99 | 1.03 | 814 |
| 25 | 20.02 | 10.32 | 931 |
| 100 | 20.05 | 20.45 | 964 |
| 250 | 20.06 | 42.22 | 843 |

Next population step: exercise scheduled migration, stock consumption, birth and recovery in the dedicated fixture. Validate two real clients when loopback is available. No change has been installed in a PrismLauncher profile.

## 14.1.0-alpha.1 workforce development checkpoint

The user requested starting 14.1 while 14.0 live multiplayer acceptance remains open. This is an opt-in development preview. The 14.0 alpha artifact remains in build/libs.

- Added Workforce.java. PopulationData stores an optional job under each citizen with employer, municipal flag, parcel, occupation, start time and job UUID. Existing schema 1 citizens load without a job. PopulationService checks the expected worker type on rejoin. Interrupted reservations load quarantined.
- PopulationPages, PopulationCommands and both language files expose workforce totals and /town workforce. PropertyBook resolves the effective workplace. The preview checks the registered private owner or current mayor. It does not grant work-area permissions.
- Workers 2.1.0 from PrismLauncher registers RecruitsHireTrade entries and has an Allay path. Recruits 1.15.2 meets the declared 1.15.0 minimum. Discover registered AbstractWorkerEntity types from ModEntityTypes. No external mod included in the HNC artifact.
- Updated build.gradle, README, CHANGELOG, PopulationPersistenceTest and PopulationServerTest. Offline Java 17 build passed including atlas, 10,001-record persistence, authorization, duplicate reservation, rollback, interrupted transfer, employment reload and death tests.
- Next trace the native hire packet and payment order, verify the source villager, inventory and replacement with real native entities before calling Transfer.commit. Then implement dismissal, work area and storage enforcement, production, employment details and two-client testing. The registry tests simulate binding only. No assumption that a nearby worker belongs to a citizen.
- Socketless Forge 47.4.28 with OPAC, Workers 2.1.0 and Recruits 1.15.2 passed populationSetup and populationRestart including member and non-member command checks. Logs under build/workforce-fixture include offline network errors and JNA temporary DLL access warnings. No live clients or exact profession-list assertions.

## 14.1.0-alpha.2 continuation, December 11

Supersedes the alpha.1 pending implementation notes. NativeWorkers connects the registered civilian trade boundary in MessageHireFromNobleVillager to the original Workers entity factory and Recruits payment/hiring. Native inventory, name, group, home, citizen ID and timestamps are retained. WorkerEmployment tracks dismissal, owner changes and re-hiring with a persistent EmploymentEnded field. No external mod is bundled.

WorkerOrders implements pause, resume, reassignment, dismissal and explicit food donation. PopulationPages and PoliticalScreen implement searchable town/nation Workforce tabs, private employer details and confirmation actions. /town workforce gui opens the panel. Panel protocol is 7, so server and clients require the same build.

WorkerBlocks and WorkerFarming validate action positions and property rights. The native harvest is attributed to the verified employer through a Forge fake player and a cancellable block event, retaining OPaC checks. WorkerStorage and WorkerStorageTransfer validate initial and cached inventory targets. WorkerPickup targets AbstractWorkerEntity's actual override. Checks deny inactive employment, foreign parcels, protected designations and shop storage. Double chests are intentionally excluded. Other professions' bespoke AI actions have not all been audited.

Verified with Workers 2.1.0, Recruits 1.15.2 and OPaC 0.33.0 on Forge 47.4.28, Java 17. build/workforce-verified-dec11/populationSetup.log and populationRestart.log both report PASS. Tests cover failed payment, native conversion with a real trader and worker, single identity, owned crop harvesting, actual native pickup, foreign harvesting/pickup denial, cached chest denial, food conservation, GUI data privacy, pause/resume/reassignment, dismissal and re-hiring, restart and housing revocation. Native methods are invoked directly in fixtures. End-to-end client packets, visual layout and long-running autonomous AI cycles remain untested.

Optional-mod absence setup and restart passed in build/workforce-pickup-absent-dec11 before the pickup hook target correction. The corrected target is also optional. Gradle build/check, atlas tests and 10,001-person NBT regression passed. Offline update checks and platform performance counters log environment errors but did not fail the fixtures. Loopback sockets now work, so live multiplayer must no longer be described as blocked by loopback.

Remaining release acceptance includes real client UI/network tests and an audit of all supported professions' complete work cycles, including bespoke builder/animal/merchant actions. Next step is client fixture coverage and these profession-specific permissions, not reimplementing the native hiring or food transfer. This is still an alpha, not a completed stable v14.1.0 release. Nothing has been installed in the user's PrismLauncher profile or uploaded to GitHub in this continuation.

## 14.2.0 — National Manpower, Military Recruitment & Unified Military Command (December 11)

Version set to 14.2.0 in build.gradle, META-INF/mods.toml and the integration test mod. Built `build/libs/historical_nations-14.2.0.jar` with JDK 17 (`gradlew build`, offline cache). Nothing was committed, pushed, uploaded or installed into a PrismLauncher profile.

### Implemented

- `military` package: MilitaryConfig, ServiceLaw, MilitaryData (SavedData `hn_military`, schema 1, indexes by citizen/entity/nation, transient reservations, audit log, legacy mapping), Manpower (2 s per-nation cache), MilitaryAuthority, NativeRecruits (reflection adapter, no compile-time Recruits dependency), HncRecruitsNationBridge (faction lockdown, HNC friend-or-foe, legacy backup/preview/mapping), MilitaryService (recruit, discharge, assume command, commanders, laws, casualties, crash recovery, hire/dismiss gating), MilitaryNetwork (channel `historical_nations:military` v1, adaptive page size, rate limit, replay serials, HUD sync every 100 ticks), MilitaryCommands.
- `population/PopulationMilitary` bridge with Enlistment/Discharge transactions; Citizen.militaryClass persisted; soldiers excluded from municipal food (native upkeep feeds them); entity-type check on rejoin quarantines mismatched soldiers.
- Mixins (all `@Pseudo`, `require=0`): RecruitsFactionPackets, RecruitsFactionEvents, RecruitsDiplomacyLock, RecruitsTreatyLock, RecruitsClaimLock, RecruitsClaimEvents, RecruitsRelations, RecruitsTargeting, RecruitsConversion; WorkerTrade extended to route noble hiring of citizens into soldiers through HNC. Target signatures were checked against the Recruits 1.15.2 bytecode with javap.
- Parliament: `BillType.MILITARY_SERVICE`, `EffectKind.SET_MILITARY_SERVICE_LAW` with validation, enactment and repeal recomputation in LawEffectEngine.
- Client: MilitaryScreen (four tabs, compact layouts for small GUI scales), ClientMilitaryState, ManpowerHud, MilitaryClient (keybindings, faction-screen refusal, faction button removal); Military button in PoliticalScreen for the player's own nation; `/n info` chat link.
- HOI4 assets converted locally from `D:\SteamLibrary\steamapps\common\Hearts of Iron IV` (install not modified): seven `gfx/interface/ideas/idea_<law>.dds` icons, `manpower_icon.dds`, `idea_entry_bg.dds`, `army_experience_20x20.dds`. Like the 30 earlier HOI4 textures they are inside the HNC jar, so the jar must stay a private build and must not be published.
- 169 EN and 169 TR keys.

### Verification actually performed

- `gradlew build` / `check`: atlas index, 10,001-record population persistence, workforce unit checks and the new `militaryPersistenceTest` (formula edge cases, law parsing, registry NBT round trip, indexes, reservations, rebind/forget) all PASS. Offline tests moved to a separate `offline` source set so the client test mod no longer splits packages with the main mod.
- Dedicated server, socketless, Forge 47.4.28 + Recruits 1.15.2 + Workers 2.1.0 + OPaC 0.33.0 (`build/run-military-check.ps1`, logs in `build/military-dec11`): `militarySetup` and `militaryRestart` PASS. Checked with real entities: faction creation, join request, independent diplomacy and treaty rejected; vanilla `/team add` still works and creates no faction; 5 adults + 1 child under Volunteer → quota 0 and refusal with Insufficient Manpower; executive change to Service by Requirement creates no entities; total mobilisation locked in peace; quota 2; foreign official, child and non-military class refused; bowman recruited (villager consumed, same citizen UUID, native owner, inventory carried, 6 emeralds charged once, no duplicate); double enlistment refused; quota exhaustion; native hire of an unregistered soldier and direct `spawnHiredRecruit` blocked; canHarmTeam protects own leader, fellow soldiers, stateless player and a neutral nation while monsters keep native combat; all four pages assembled and hidden from a stateless player; `/manpower`, admin status and migration preview; discharge back to a civilian with the same UUID and belongings; casualty counted exactly once; after restart law, casualties, totals, the active soldier and registry agree and the army page lists it.
- Regression: `populationSetup`/`populationRestart` with Workers + Recruits PASS (native Workers hiring still works with the new noble routing), and PASS without Workers/Recruits installed.
- Client visual capture (`-PhnTestClient=HnNetA -PhnMilitaryVisualTest`, 1280×720): 16 screenshots in `build/military-visual/screenshots` (EN/TR × GUI scale 2/3 × four tabs) rendered from page data shaped like the server's. Turkish glyphs render; layouts were corrected for overlap at scale 3. The dev client has no Recruits jar, so vanilla entity names stand in for class names.

### Not verified / known limitations

- No live two-client multiplayer run: packets from a real client, the HUD in a world, the Recruits faction screens being refused on a client with Recruits installed, and the native command-screen faction button removal are untested.
- Not exercised on the server: packet-level `executeServerSide` rejection (the server sinks behind them are), claim/siege suspension, proactive targeting mixin, HOSTILE relation during an active war window, the parliamentary bill path for a law (executive path tested), noble-trade hiring of a citizen into a soldier, profession-block conversion backstop, Defence Minister and appointed-commander authority, legacy migration apply with real legacy data, fault injection during a conversion, large-scale manpower performance.
- Noble-trade route: Recruits takes payment in a separate packet before `createRecruit`; if HNC then refuses (e.g. no manpower) that native payment is not refunded. The message tells the player to use Military Command.
- A commander who leaves the nation keeps native ownership until an authorised official uses Take command (the soldier's nationality is fixed by its record). Soldiers dismissed by native systems (e.g. upkeep) stay national personnel shown as "No commander". The horse of a discharged horseman is not removed.
- The "Hearts Of Steel I" profile contains Recruits 1.14.2.3 and Workers 1.7.9.1; the integration targets Recruits 1.15.2 / Workers 2.1.0 and was not tested with the older versions.
- No Blockbench recruitment desk (optional in the brief); physical interaction is sneak + use on a citizen.
- The 57-item acceptance list is only partly covered by the checks above; items not listed here as performed have not been run.
