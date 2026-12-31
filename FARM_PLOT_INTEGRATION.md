# Historical Nations Core — Existing FARM Plot & 3D Quarter Integration

This document specifies how the agricultural expansion integrates directly with Historical Nations Core's existing property and claim protection architecture (`Parcel`, `ParcelView`, `PropertyBook`, `PropertyCommands`, `QuarterCommands`, `ParcelProtection`, `TerritoryHooks`, and Open Parties and Claims).

---

## 1. Authoritative Parcel Resolution (`PropertyBook.effectiveParcel`)

Every agricultural operation—crop growth, harvest yield, livestock breeding/productivity, NPC farmer work scheduling, Create harvester/plough operations, HNA tractor/implement operations, and GUI inspection—resolves land exclusively through the existing HNC method:

```java
Optional<ParcelView> effective = PropertyBook.effectiveParcel(server, dimension, blockPos);
```

### Verified Quarter-First, Plot-Second Resolution Semantics
In `PropertyBook.java`:
1. Converts `(dimension, blockPos)` into `Territory.Location` (chunk coordinates).
2. Verifies town ownership via `new TownTerritories(server).verified(loc)` (which cross-checks HNC registry state against Open Parties and Claims).
3. Checks `plot.quarter(blockPos)` **first**: if the exact `(x, y, z)` block position lies inside any 3D `Box` of a registered quarter, that quarter's `ParcelView` is returned (`isQuarter() == true`).
4. Otherwise, returns the chunk plot's `ParcelView` (`isQuarter() == false`).
5. If the chunk is unclaimed wilderness or unreadable, returns `Optional.empty()`.

`ParcelView` exposes `kind()` (e.g., `"FARM"`, `"RESIDENTIAL"`, `"INDUSTRIAL"`, `"APARTMENT"`) and `isQuarter()` cleanly without exposing mutable internal `Parcel` state.

---

## 2. Mandatory Boundary & Eligibility Rules

All rules below are enforced centrally in `AgricultureModifierEngine.resolveParcelProfile(server, dim, pos)` and verified by dedicated server integration tests (`AgricultureServerTest`):

| Scenario | Effective Parcel Resolved | Agricultural Ideology / Enterprise Bonuses | Climate (HNS) Applied? |
|---|---|---|---|
| **Wilderness (Unclaimed chunk)** | `Optional.empty()` | **0% (Ineligible)** — Wilderness farming works normally with vanilla drops & growth. | Yes (HNS outdoor rules apply) |
| **Non-FARM Plot** (`RESIDENTIAL`, `INDUSTRIAL`, `SHOP`, `EMBASSY`, `JAIL`, `WILDS`, etc.) | `kind != "FARM"` | **0% (Ineligible)** — Non-agricultural plots never receive agricultural specialization bonuses. | Yes |
| **Registered `FARM` Plot** (in verified town/nation, unoccupied) | `kind == "FARM"`, `isQuarter == false` | **Active** — Resolves controlling nation's ideology, policies, and enterprise classification. | Yes |
| **3D `FARM` Quarter inside a Non-FARM Plot** (e.g., rooftop greenhouse inside a `RESIDENTIAL` plot) | Inside 3D box: `kind == "FARM"`, `isQuarter == true`; 1 block outside X/Y/Z bounds: parent `RESIDENTIAL` plot | **Active strictly inside exact 3D boundaries**; **0%** even 1 block above, below, or beside the quarter box. | Yes |
| **Non-FARM 3D Quarter inside a `FARM` Plot** (e.g., `APARTMENT` barn office inside a `FARM` plot) | `kind == "APARTMENT"`, `isQuarter == true` | **0% (Ineligible)** — Non-FARM quarters **never** inherit agricultural bonuses from their enclosing `FARM` plot. | Yes |
| **War-Occupied `FARM` Plot** (`data.wars.occupationAt(loc) != null`) | Occupied chunk | **0% (Ineligible)** — Occupied farms do not grant peacetime national bonuses. | Yes |
| **Foreign Player Harvesting Domestic `FARM` Plot** | Controlling nation of the parcel's parent town | Uses the **nation controlling the effective FARM parcel**, NEVER the personal nationality or ideology of the player performing the harvest. | Yes |

---

## 3. Immediate Cache Invalidation & Lifecycle Synchronization

`AgricultureModifierEngine` maintains a bounded LRU profile cache (4,096 entries) keyed by `(parcelId, cacheGeneration)`. Any state change immediately bumps the generation counter or invalidates affected parcels through `AgricultureBridge` hooks installed directly in:

1. **`PropertyCommands.Cursor.changed()`** (plot/quarter type change, ownership assignment, eviction, unclaiming, claim purchase, name/permission edits):
   - Immediately calls `AgricultureBridge.onChunkPropertyChanged(level, data, loc)`.
   - If a registered `FARM` plot/quarter is converted to a non-`FARM` type (e.g. `FARM → RESIDENTIAL`), `AgricultureBridge` **immediately detaches** that parcel UUID from its `FarmEnterprise`, clears its `ParcelFarmMeta`, and invalidates modifier caches so bonuses drop to `0%` on the very next tick.
   - If a `FARM` plot changes legal owner (sale, eviction, `/plot set owner`), `AgricultureBridge` verifies enterprise compatibility and detaches unauthorized public/private mismatches while preserving valid private ownership.
2. **`TerritoryHooks.onChunkUnclaimed(...)` / `WorldRegistry` town unclaim, deletion, annexation, or nation join/leave**:
   - Immediately calls `AgricultureBridge.onChunkLost(data, loc)` or `onTownNationChanged(data, townId)` to safely remove lost parcels from enterprises and recalculate modifiers under the new nation.
3. **`Politics`, `PoliticalReformService`, `LawEffectEngine`, `NationalModifierEngine.invalidate(...)`**:
   - Whenever national ideology, active agricultural policy, or admin overrides change, `AgricultureModifierEngine.invalidateAll()` clears stale cached profiles immediately.

---

## 4. Protection & OPaC Preservation

- **Open Parties and Claims (`OPaC`):** All existing OPaC chunk protections remain strictly enforced. `ParcelProtection` checks `AgricultureBridge.evaluateFarmParcelAccess` only as an additive authorization check for verified `FarmEnterprise` members performing agricultural actions (`BREAK`, `BUILD`, `CONTAINER`, `SWITCH`, `ITEM_USE`) inside their own enterprise's `FARM` parcel—never granting bypasses on non-FARM plots, foreign chunks, shop chests, or OPaC-locked territory.
- **Create Contraption & Villager Worker Boundaries:** `HarvesterGuard`, `PloughGuard`, and `WorkerFarming` validate every individual crop block position (`pos`) against `CreateProtectionLogic` / `WorkerOrders.allowed`, ensuring machines or NPC farmers crossing plot borders respect each parcel's individual permissions and bonuses.

---

## 5. Versioned Backward-Compatible Data Migration

On world load (`RegistryStorage` → `AgricultureBook.load` → `migrateExistingFarmParcelsIfNeeded()`):
- Tracks `AgricultureSchemaVersion` (current version: `1`).
- On legacy worlds (`schemaVersion < 1`), inspects all existing `PropertyBook` plots and quarters whose `kind == FARM`:
  - Privately owned `FARM` parcels (`owner != null`) initialize clean `ParcelFarmMeta` as `PRIVATE_FARM`.
  - Ownerless municipal `FARM` parcels (`owner == null`) initialize clean `ParcelFarmMeta` as `MUNICIPAL_FARM`.
  - **Never** automatically creates `STATE_FARM` or `COLLECTIVE_FARM` classifications without explicit player/government authorization.
  - Preserves 100% of existing parcel UUIDs, owners, trusted players, sale offers, prices, currencies, and plot groups.
- Strictly **idempotent**: subsequent server restarts observe `schemaVersion == 1` and perform zero duplicate mutations.
