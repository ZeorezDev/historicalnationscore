# Historical Nations Core — Agricultural Enterprises & Multi-Plot Farm Management

This document details the four agricultural enterprise classifications, multi-plot enterprise rules, voluntary cooperative governance, roles/permissions, physical storage, NPC workforce assignment, and real treasury-funded infrastructure upgrades implemented in `dev.zeorez.historicalnations.agriculture`.

---

## 1. Enterprise Classifications (`FarmEnterpriseType`)

Enterprise classifications are **management and ownership metadata** attached to existing `FARM` plots and 3D `FARM` quarters—never separate claim types.

| Enum ID | English Name | Turkish Name | Managing Authority | Legal Ownership Semantics |
|---|---|---|---|---|
| `PRIVATE_FARM` | Private Farm | Özel Çiftlik | Legal parcel owner (player) | Privately owned player parcel(s); private inventories, authorized employees, commercial trade. |
| `MUNICIPAL_FARM` | Municipal Farm | Belediye Çiftliği | Town Mayor / municipal officials | Town-owned unowned (`owner == null`) `FARM` parcel(s); municipal workers & food depot supply. |
| `STATE_FARM` | State Farm | Devlet Çiftliği | National Head of State / Prime Minister / authorized officials | Nationally administered public `FARM` parcel(s) (`owner == null`); public investment & distribution. |
| `COLLECTIVE_FARM` | Collective Farm | Kolektif Çiftlik | Voluntarily organized cooperative members & elected directors | Voluntarily pooled `FARM` parcels (either unowned public land authorized by officials or private parcels voluntarily contributed by their owners). |

### Anti-Confiscation & Property Rights Invariants
- **No Ownerless Misclassification:** Unowned `FARM` plots default to `MUNICIPAL_FARM` only after verifying `parcel.owner == null` inside a verified HNC town; they are **never** automatically converted into `STATE_FARM` or `COLLECTIVE_FARM`.
- **No Ideological Confiscation:** Changing a nation's ideology (e.g., Liberalism → Communism) **never** confiscates, transfers, or reclassifies privately owned `FARM` plots. Existing parcel UUIDs, owners, `/plot trust` permissions, sale prices, and currencies remain 100% untouched.
- **Strict Ownership Validation:** `AgricultureService` rejects any attempt by a town mayor or national leader to register a player-owned `FARM` plot as a `MUNICIPAL_FARM` or `STATE_FARM` (`hn.agriculture.err.no_confiscation`). Similarly, standalone `ParcelFarmMeta` cannot masquerade as `STATE_FARM`/`MUNICIPAL_FARM` while legally owned by a private player (`AgricultureModifierEngine` enforces `PRIVATE_FARM` fallback).
- **Voluntary Cooperative Consent:** Adding a privately owned plot to a `COLLECTIVE_FARM` requires either the plot's legal owner executing the action or holding accepted cooperative membership with explicit ownership consent.

---

## 2. Multi-Plot Agricultural Enterprises (`FarmEnterprise`)

Authorized players, mayors, and national officials may combine multiple `FARM` plots and 3D `FARM` quarters into a single registered **Agricultural Enterprise** (for example, a 16-plot collective farm operating under unified management).

### Persisted Data Schema (`FarmEnterprise`)
Every enterprise stores:
- **Stable Enterprise UUID (`id`)** — Persists across renames, ownership transfers, parcel edits, and server restarts.
- **Custom Name (`name`)** — Validated (1–48 characters, formatting/control characters stripped).
- **Enterprise Type (`type`)** — One of the four `FarmEnterpriseType` values.
- **Nation & Town Affiliation (`nationId`, `townId`)** — Bound to the governing town/nation.
- **Owner / Managing Institution (`ownerId`, `ownerLabel`)**.
- **Registered Parcel Membership (`parcelIds`)** — Ordered `LinkedHashSet<UUID>` referencing existing `Parcel.id` UUIDs. **Underlying parcels are NEVER merged, deleted, or replaced**; each parcel retains its own UUID, boundaries, owner, and OPaC protections.
- **Member Roster & Roles (`members`, `customPermissions`, `pendingInvites`)**.
- **Assigned NPC Workers (`assignedWorkers`)** — References existing HNC citizen UUIDs from `PopulationData` (never creates duplicate citizens).
- **Registered Physical Storage (`storages`)** — Verified container positions (`Chest`, `Barrel`, `Shulker`, `Crate`, etc.) inside registered enterprise parcels.
- **Active Agricultural Machinery (`vehicles`)** — Tracked Create contraptions & HNA/MTS tractors/harvesters observed operating on enterprise parcels.
- **Real Production Telemetry (`totalCropsHarvested`, `totalBonusYieldItems`, `totalLivestockOutputs`, `totalNpcDeliveries`, `totalMachineryOps`, `cropBreakdown`, 14-day `history` buckets)**.
- **Infrastructure & Financial Records (`infrastructureLevel`, `irrigationLevel`, `totalInfrastructureSpent`, `totalMaintenancePaid`, `totalSubsidiesReceived`)**.

### Adjacency & Anti-Overlap Rules
- **Single-Enterprise Membership:** A `FARM` parcel UUID may belong to **at most one** active `FarmEnterprise` (`parcelToEnterprise` index in `AgricultureBook`). Overlapping registration is rejected server-side (`hn.agriculture.err.parcel_already_registered`).
- **Adjacency Validation:** When `requireAdjacentMultiPlot = true` (default), newly added parcels must be in the same town and chunk-adjacent (Chebyshev distance `<= 1` chunk, or a 3D `FARM` quarter within an already-registered/adjacent chunk).
- **Maximum Plots Cap:** Bounded by `maxParcelsPerEnterprise` (default `64`) in `historical_nations-agriculture.toml`.
- **Safe Lifecycle Detachment:** When a parcel is sold, evicted, unclaimed, annexed by war, or converted from `FARM` to another type (`RESIDENTIAL`, `INDUSTRIAL`, `SHOP`, etc.), `AgricultureBridge` immediately detaches obsolete parcel memberships, clears stale enterprise references, and invalidates all affected modifier caches without deleting the remaining enterprise parcels.

---

## 3. Roles & Granular Permissions (`FarmRole` / `FarmPermission`)

| Role | Default Permissions |
|---|---|
| `OWNER` / `DIRECTOR` | All 9 permissions (`HARVEST_CROPS`, `PLANT_CROPS`, `TEND_LIVESTOCK`, `ACCESS_STORAGE`, `OPERATE_MACHINERY`, `ASSIGN_WORKERS`, `MANAGE_LAND`, `MANAGE_MEMBERS`, `MANAGE_SETTINGS`) |
| `MANAGER` | All except `MANAGE_SETTINGS` (cannot rename, reclassify, or dissolve enterprise) |
| `MEMBER` | `HARVEST_CROPS`, `PLANT_CROPS`, `TEND_LIVESTOCK`, `ACCESS_STORAGE`, `OPERATE_MACHINERY` |
| `WORKER` | `HARVEST_CROPS`, `PLANT_CROPS`, `TEND_LIVESTOCK`, `ACCESS_STORAGE` |

- Members of an enterprise receive authorized agricultural access (`AgricultureBridge.evaluateFarmParcelAccess`) on enterprise parcels strictly within the scope of their `FarmPermission` without modifying or corrupting independent `/plot trust` lists or bypassing OPaC protections.
- Plot permission groups (`/plot group`) remain completely separate from legal `FarmEnterprise` ownership.

---

## 4. Real Treasury-Funded Infrastructure & Irrigation Upgrades

Agricultural infrastructure bonuses are earned strictly through **real economic expenditure** via HNC's existing `Banking` / `Ledger` system:
- **Infrastructure Levels (`0..3`):** Each level grants `+6%` crop growth and `+4%` machinery efficiency inside the enterprise's `FARM` parcels.
  - Base costs: Level 1 = `250`, Level 2 = `600`, Level 3 = `1,250` (in official town/nation currency), scaled by `AGRICULTURAL_INFRASTRUCTURE_COST` (e.g., Agrarianism `-20%` → Lv.1 costs `200`; Communist Collective `-15%` specialization + `-5%` `COLLECTIVE_STATE_AGRICULTURE` policy → `-20%`).
- **Irrigation Levels (`0..3`):** Each level grants `+4%` crop growth and improves moisture resilience.
  - Base costs: Level 1 = `200`, Level 2 = `500`, Level 3 = `1,000`, scaled by `IRRIGATION_INFRASTRUCTURE_COST` (e.g., Agrarianism `-15%` ideology + `-5%` `AGRARIAN_SPECIALIZATION_RURAL_DEV` policy → Lv.1 costs `160`).
- **Payer Isolation:** Private farms pay from the owner's personal bank balance; Municipal farms pay from the town treasury; State farms pay from the national treasury; Collective farms pay from the acting director's or town treasury depending on ownership. Zero currency is ever minted.
- **Public Farm Upkeep Balance:** Upgraded `MUNICIPAL_FARM`, `STATE_FARM`, and `COLLECTIVE_FARM` enterprises incur real daily maintenance in `DailyFinance` proportional to their total upgrade levels so strong public/collective yields remain economically balanced by public expenditure.
