# Living Nations development progress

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
