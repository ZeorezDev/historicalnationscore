# Historical Nations Core — Functional Plots & Property Ownership Architecture

This document describes the reworked **Functional Plots, Ownership Models & Universal Property Management** architecture in Historical Nations Core (`dev.zeorez.historicalnations.property`), designed for Hearts of Steel II (Forge 1.20.1, Java 17, 1936–1950, 1:500 Earth map).

---

## 1. Core Architectural Principles

- **Zero Duplicate Territory Frameworks:** Reuses existing `Parcel`, `ParcelView`, `PropertyBook`, 3D `Quarter` bounding boxes, plot permission groups (`PropertyBook.GroupKey`), and Open Parties and Claims (`OPaC`) protections.
- **Zero New Plot Types:** Preserves the exact **13 existing `Parcel.Kind` types** and makes every single one genuinely functional.
- **Quarter-First Effective Parcel Resolution:** Every server-side interaction, permission check, GUI lookup, sale, rental, allocation, and plot function resolves through the authoritative `PropertyBook.effectiveParcel(server, dimension, position)` / `PropertyService.resolveEffective(...)` pipeline (3D Quarter first, parent chunk Plot second).
- **Legal Ownership vs. Occupancy Separation:** Legal ownership (`Parcel.owner` + `ParcelGovernance.ownershipModel`) is strictly separated from temporary tenancy (`RentalContract`), public housing/usage occupancy (`PublicAllocation`), employee work access (`FactoryRegistry` / `AgricultureBook`), and trusted player flags (`Parcel.trusted`).
- **Zero Silent Quarter Transfers & Zero Confiscation:** Selling or transferring a parent plot **never** transfers separately owned 3D quarters inside it. Changing a nation's ideology **never** confiscates, transfers, or deletes existing properties; new rules govern future transactions only.

---

## 2. Four Property Ownership Models

Implemented in `PropertyOwnership.OwnershipModel` and persisted per parcel UUID in `PropertyMarketBook` (`ParcelGovernance`):

| Model | English | Turkish | Managing Authority | Economy Account (`Ledger.Kind`) |
|---|---|---|---|---|
| `PRIVATE` | Private Property | Özel Mülkiyet | Legal player owner (`Parcel.owner`) | Player account (`PLAYER`) |
| `MUNICIPAL` | Municipal Property | Belediye Mülkiyeti | Town Mayor / Assistant (`WorldRegistry.canManageTown`) | Town bank (`TOWN`) |
| `STATE` | State Property | Devlet Mülkiyeti | Nation Leader / Interior or Industry Minister (`GovernmentAuthority`) | National treasury (`NATION`) |
| `COLLECTIVE` | Collective Property | Kolektif Mülkiyet | Authorized collective `CHAIR` / `MANAGER` members (`CollectiveState`) | Dedicated parcel collective account (`COLLECTIVE`) |

### Shared Ownership Resolver (FARM & INDUSTRIAL Sync)
- `PropertyService.syncOwnershipConsistency(...)` and `PropertyOwnership.toFarmEnterpriseType()` / `toFactoryOwnership()` keep plot ownership synchronized with existing **Farm Enterprises** (`PRIVATE_FARM`, `MUNICIPAL_FARM`, `STATE_FARM`, `COLLECTIVE_FARM`) and **Industrial Factories** (`PRIVATE`, `MUNICIPAL`, `STATE`) so ideological production bonuses never contradict or double-stack.
- Renting a `FARM` or `INDUSTRIAL` parcel grants the tenant contract permissions without altering legal ownership or duplicating national modifiers.

### Collective Property Management (`CollectiveState`)
- Supports up to `maxCollectiveMembersPerParcel` (default `32`) members with configurable roles (`CHAIR`, `MANAGER`, `MEMBER`, `OCCUPANT`) and granular permissions (`BUILD`, `DESTROY`, `SWITCH`, `ITEM_USE`, `CONTAINER`, `MANAGE_MEMBERS`, `MANAGE_RENTALS`, `MANAGE_FINANCES`, `MANAGE_FUNCTIONS`).
- Dedicated `Ledger.Kind.COLLECTIVE` treasury backed by `WorldRegistry.ledger` (zero negative balances, zero currency minting).

---

## 3. All 13 Existing Plot Types — Genuine Gameplay Functionality

Evaluated and operated through `PlotFunctionService.java`, `PropertyBridge.java`, and the **Functionality (`İşlev Yönetimi`)** tab of `PlotManagementScreen`:

| Plot Type (`Parcel.Kind`) | Quarter Eligible | Implemented Functionality | Operational Readiness Requirement |
|---|:---:|---|---|
| `RESIDENTIAL` | Yes | Housing, registered `PopulationSites` bed capacity, NPC residency, private/public sales, rentals, and public housing allocations. | At least 1 registered bed (`PopulationSites`). |
| `APARTMENT` | Quarter only | Independent 3D residential units inside multi-story buildings; independent sales, rentals, and public housing allocation without tying ownership to the parent chunk plot. | At least 1 registered bed inside the 3D quarter. |
| `SHOP` | Yes | Physical inventory-based chest shops (`ShopService`) using registered currencies, plus ideological `TRADE_EFFICIENCY` display. | At least 1 active physical player shop on the parcel. |
| `INDUSTRIAL` | Yes | Links directly to `FactoryRegistry` factories (Create 6.0.8 approval, workforce, production, and ownership-isolated `NationalModifierEngine` industrial efficiency). | Registered `FactoryRegistry` factory on the parcel. |
| `EMBASSY` | Yes | Registered foreign diplomatic mission (`embassyNationId`, `ambassadorId`, diplomatic access flags) granting authorized diplomatic interaction rights to the accredited nation. | Accredited foreign nation assigned. |
| `INN` | Yes | Paid temporary lodging using registered `PopulationSites` beds (`innLodgingFee`, `innCurrency`, `innStayHours`); check-in via `/plot inn checkin`, GUI, or interacting with a registered bed transfers real payment via `Banking` and grants timed guest access. | At least 1 registered guest bed on the parcel. |
| `PUBLIC` | Yes | Configurable municipal/state public services (`COMMUNITY_HALL`, `HOSPITAL`, `SCHOOL`, `LIBRARY`, `PARK`, `ADMINISTRATION`) funded by real daily treasury upkeep (`DailyFinance` → `PropertyService.settleDailyPropertyEconomy`); funded facilities contribute bounded stability/satisfaction via `PoliticalMetricsEngine`. | Active daily treasury funding (`publicServiceFunded`). |
| `ARENA` | Yes | Controlled PvP zone (`arenaPvpEnabled`, `arenaRequireOptIn`, `arenaKeepInventory`, `arenaNonLethalDuel`, opt-in roster via `/plot arena join|leave` or GUI). Non-lethal mode resolves lethal hits inside the arena without item loss. | Ready immediately (configurable toggles). |
| `WILDS` | Yes | Natural area conservation with granular harvest permissions (`wildsHarvestTimber`, `wildsHarvestFlora`, `wildsHarvestStoneOre`, `wildsMembersOnly`) enforced through `ParcelProtection`. | Ready immediately (configurable harvest flags). |
| `BANK` | Yes | Branch banking integration with `Banking` / `Ledger` (configurable currency exchange/service fee in bps, deposits, withdrawals, foreign exchange access). | Ready immediately (links to existing `Banking`). |
| `JAIL` | Yes | Protected government facility integrating `JusticeBook` active sentences and cell coordinates; hard-locked to `MUNICIPAL` or `STATE` ownership (never privatizable into ordinary private property). | Ready when a `Justice` cell is registered (`Justice.markCell`). |
| `STATION` | Quarter only | Transport stop registration (`stationCode`, `stationLineName`, `stationTicketFee`, `stationCurrency`, `stationAllowPassengers`, `stationAllowCargo`) for passenger tickets and physical cargo logistics. | Non-empty station code / line registration. |
| `FARM` | Yes | Full existing Agricultural Enterprise System (`AgricultureService`, `AgricultureModifierEngine`, HNS climate, Create/HNA/Workers hooks) with direct button to open `FarmManagementScreen`. | Linked or registered agricultural enterprise / active farm classification. |

---

## 4. Universal Plot Management GUI & Property Market Directory

- **Universal Plot Management GUI (`PlotManagementScreen.java`):** Opened via `/plot gui`, `/quarter gui`, or inspecting any listing in the Property Market Directory. Uses the Hearts of Iron IV-inspired palette (dark steel blue, charcoal grey, muted olive, antique gold borders, ivory text) with custom 14×14 property-type icons (`PropertyIcons.java`) across **8 tabs**:
  1. **Overview (`Genel Bakış`)** — Name, type, legal owner, ownership model, active tenant/occupant, town/nation, ideology, operational status, active bonuses, missing requirements, and quick Locate-on-Map.
  2. **Ownership (`Mülkiyet`)** — Ownership model switcher with ideological restriction explanations, direct ownership transfer, and collective member management.
  3. **Sale (`Satış`)** — Listing price, registered currency selector, full pre-purchase breakdown (price, tax rate, tax amount, total cost, active lease notice, government approval status), purchase confirmation, and listing cancellation.
  4. **Rental (`Kiralama`)** — Rent amount, currency, interval days, lease duration, optional refundable security deposit, historical-calendar vs real-time period toggle, auto-renew, tenant permissions, lease signing, manual rent payment, and termination.
  5. **Allocation (`Tahsis`)** — Free/subsidized public housing and revocable usage assignments for `MUNICIPAL`, `STATE`, and `COLLECTIVE` parcels.
  6. **Functionality (`İşlev Yönetimi`)** — Dynamic controls tailored to each of the 13 `Parcel.Kind` types (including direct shortcut to `FarmManagementScreen` for `FARM` parcels).
  7. **Permissions (`Yetkiler`)** — Trusted players, tenant permission flags, and collective roles.
  8. **History (`İşlem Geçmişi`)** — Persistent chronological log of sales, rentals, allocations, ownership changes, and administrative updates.
- **Property Market Directory (`PropertyMarketScreen.java`):** Opened via `/plot market`, the Town dossier (`PoliticalScreen`), the Nation dashboard header (`PoliticalOverviewScreen`), or the Plot Management footer. Features 5 tabs (`For Sale`, `For Rent`, `Public Housing`, `My Properties`, `My Rentals`), text/type/ownership/currency/price filters, visibility filtering (respecting foreign restrictions and ownership privacy), **Inspect** (opens `PlotManagementScreen`), and **Locate on Map** (opens existing `PoliticalMapScreen.openWithFocus(FocusKind.COORDS, ...)` without auto-teleporting).

---

## 5. Security, OPaC Protection & Versioned Persistence

- **Unified Authoritative Pipeline:** Both GUI network packets (`PropertyNetwork`, channel `historical_nations:property`) and `/plot` / `/quarter` commands execute through the exact same server-side validation methods in `PropertyService` and `PlotFunctionService`.
- **OPaC & Parcel Protection (`ParcelProtection.java` + `PropertyBridge.java`):**
  - Grants tenants only their explicitly contracted flags (`BUILD`, `DESTROY`, `SWITCH`, `ITEM_USE`, `CONTAINER`) during active leases.
  - Grants expired ex-tenants temporary read/container access strictly for belonging retrieval (`belongingsRetrievalHours`, default `48h`) without allowing block breaking or permanent occupancy.
  - Grants public housing/usage occupants and collective members only their authorized flags without conferring legal ownership.
- **Versioned Save Migration (`PropertyMarketBook.SCHEMA_VERSION = 1`):**
  - Saved in `WorldRegistry` under key `property_market` alongside existing `properties`, `agriculture`, `industry`, and `ledger` data.
  - `migrateLegacyParcels(PropertyBook)` performs a one-time idempotent migration on pre-rework worlds:
    - Existing player-owned parcels (`Parcel.owner != null`) migrate to `OwnershipModel.PRIVATE`.
    - Existing ownerless parcels (`Parcel.owner == null`) migrate to `OwnershipModel.MUNICIPAL` (preserving `FARM` enterprise mappings if already `STATE_FARM`/`COLLECTIVE_FARM`).
    - All existing parcel UUIDs, owners, prices, currencies, trusted players, quarters, farms, factories, and ledger balances remain untouched.
  - `Ledger` adds `AccountKind.ESCROW` and `AccountKind.COLLECTIVE` while preserving 100% compatibility with existing v1/v2 ledger saves.
