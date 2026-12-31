# Historical Nations Core — Ideological Property Policies, Sales, Rentals & Public Housing

This document details the ideological property policy engine, atomic property sales, persistent rental contracts, refundable escrow deposits, public housing allocations, commands, and server configuration (`historical_nations-property.toml`).

> **Balancing Disclaimer:** All ideological property presets below are fictional gameplay balancing parameters designed to create distinct economic playstyles across Hearts of Steel II nations, not historical or political claims. Changing a nation's ideology **never** confiscates existing player property.

---

## 1. Ideological Property Policy Presets (All 10 Ideologies)

Resolved by `PropertyPolicyEngine` and combined with enacted Parliament policies and Server Administrator overrides:

| Ideology | Sales | Productive Sales (`FARM`/`INDUSTRIAL`/`SHOP`) | Rentals | Foreign Buy / Rent | Sale Tax | Rental Tax | Agri Sale / Rent Tax | Default Rent Cap | Public / Free Housing | Gov. Sale Approval | Productive `PRIVATE` Permitted |
|---|:---:|:---:|:---:|:---:|---:|---:|---:|---:|:---:|:---:|:---:|
| **Liberalism** | Yes | Yes | Yes | Yes / Yes | 2% | 2% | 2% / 2% | Unlimited (`0`) | Yes / No | No | Yes |
| **Conservatism** | Yes | Yes | Yes | Yes / Yes | 4% | 4% | 3% / 3% | Unlimited (`0`) | Yes / No | No | Yes |
| **Social Democracy** | Yes | Yes | Yes | Yes / Yes | 6% | 5% | 4% / 4% | `500` (cfg) | Yes / Yes | No | Yes |
| **Socialism** | Yes | **No** | Yes | No / Yes | 8% | 6% | 5% / 4% | `300` (cfg) | Yes / Yes | No | `FARM`/`SHOP` yes; `INDUSTRIAL` public/collective |
| **Communism** | Residential only (cfg) | **No** | Yes | No / No | 10% | 5% | 8% / 4% | `150` (cfg) | Yes / Yes | No | **No** (`MUNICIPAL`/`STATE`/`COLLECTIVE` only) |
| **Fascism** | Yes | Yes (with approval) | Yes | No / No | 6% | 6% | 6% / 6% | Unlimited (`0`) | Yes / No | **Yes** (cfg) | Yes |
| **Monarchism** | Yes | Yes | Yes | No / Yes | 5% | 5% | 4% / 4% | Unlimited (`0`) | Yes / Yes | No | Yes |
| **Nationalism** | Yes | Yes | Yes | No / No | 5% | 5% | 4% / 4% | Unlimited (`0`) | Yes / No | No | Yes |
| **Agrarianism** | Yes | Yes | Yes | No / Yes | 5% | 4% | **2% / 2%** | Unlimited (`0`) | Yes / No | No | Yes (all 4 farm models) |
| **Non-Aligned** | Yes | Yes | Yes | Yes / Yes | 3% | 3% | 3% / 3% | Unlimited (`0`) | Yes / Yes | No | Yes |

### Hard Invariants
- **`JAIL` Protection:** Across all ideologies, legislative policies, and admin overrides, `JAIL` parcels are locked to `MUNICIPAL` or `STATE` ownership.
- **Residential vs. Productive Separation:** Under Communism, `allowCommunistPrivateResidential = true` (default) allows personal private `RESIDENTIAL`/`APARTMENT` property while restricting productive `FARM`/`INDUSTRIAL`/`SHOP` privatization.
- **Legislative Policy Domains (Parliament / Constitution):** Added two new domains to `IdeologyModels.PolicyDomain` and `NationalPolicyCatalog` (now **18 total policy domains**):
  - `PROPERTY_OWNERSHIP_POLICY` (7 options): `FREE_PROPERTY_MARKET`, `MIXED_PROPERTY_REGIME`, `COOPERATIVE_PUBLIC_PROPERTY`, `SOCIALIST_PRODUCTIVE_CONTROL`, `STATE_OVERSIGHT_PROPERTY`, `DOMESTIC_CITIZEN_PROPERTY`, `AGRARIAN_LAND_PROTECTION`.
  - `HOUSING_RENTAL_POLICY` (4 options): `UNREGULATED_RENTAL_MARKET`, `TENANT_PROTECTION_RENT_CAPS`, `PUBLIC_SUBSIDIZED_HOUSING`, `UNIVERSAL_FREE_HOUSING`.

---

## 2. Reworked Property Sale System

Both `/plot forsale|notforsale|claim` (and `/quarter ...`) and the **Sale** tab in `PlotManagementScreen` execute through `PropertyService`:

1. **Listing Validation:** Checks authorization (legal owner, town/nation official, or collective manager), verifies registered currency in `WorldRegistry.ledger.market.currencies`, verifies ideological sales policy (including productive land rules), and blocks privatizing `JAIL`.
2. **Pre-Purchase Breakdown:** Displays parcel name/type, legal owner, ownership model, base price, currency, applicable tax bps & tax amount, total buyer cost, active rental warning, and government approval state.
3. **Atomic Multi-Leg Settlement (`Banking.settlePropertySale`):**
   - Validates optimistic `ParcelGovernance.revision` and records an idempotent transaction ID in `PropertyMarketBook` (`MAX_TX_JOURNAL = 2048`) to prevent duplicate clicks or simultaneous purchase races.
   - Atomically debits the buyer for `price + tax` (never creates negative balances or mints money), credits the legitimate seller (`PLAYER`, `TOWN`, `NATION`, or `COLLECTIVE` account) with `price`, and routes `tax` to the national treasury (or town bank for independent towns).
   - Transfers ownership of **only** the targeted parcel; independently owned 3D quarters inside a sold parent plot retain their owners, contracts, and protections untouched.

---

## 3. Persistent Property Rental System & Refundable Escrow

- **Configuration:** Owners/managers configure rent amount, registered currency, interval length (`1–90` days), total duration (`1–36` intervals), optional refundable security deposit (capped by `maxSecurityDepositMultiplier`, default `3×` rent), auto-renew allowance, foreign tenant allowance, **Historical Calendar vs. Real-Time period mode** (`useHistoricalCalendarForRentals`), and granular tenant permissions.
- **Security Deposit Escrow (`Ledger.Kind.ESCROW`):** When a lease is signed, the first period's rent is paid to the landlord (with applicable rental tax routed to the treasury) and the security deposit is locked inside an isolated `ESCROW` account tied to the contract UUID (`Banking.settleRentalPayment`). On normal termination or expiration, the deposit is returned via `Banking.releaseRentalEscrow` (or applied toward unpaid rent arrears if terminated for non-payment).
- **Bounded Scheduler (`PropertyBridge.onServerTick` → `PropertyService.tickRentals`):** Runs every `100` ticks (5 seconds) over the indexed active-lease set only (never scans every plot or force-loads chunks):
  - Sends upcoming payment notifications to online tenants.
  - Collects scheduled auto-renew rent when authorized by the tenant and funds are sufficient; otherwise transitions the contract into the configurable grace period (`defaultRentGraceDays`, default `3` days) without creating negative balances.
  - Upon expiry, revokes temporary tenant permissions and opens a safe **Belongings Retrieval Window** (`belongingsRetrievalHours`, default `48` hours) allowing the ex-tenant to access containers and recover items without confiscating inventories or permitting griefing.
- **Offline & Restart Safety:** All contracts, due timestamps, grace timers, escrow balances, and retrieval deadlines persist in `WorldRegistry` across server restarts and offline players.

---

## 4. Public Housing & Property Allocation

Authorized `MUNICIPAL`, `STATE`, and `COLLECTIVE` managers can allocate parcels without requiring purchase:

| Allocation Mode (`AllocationMode`) | Behavior |
|---|---|
| `FREE_HOUSING` | Free residential/apartment occupancy (requires `allowFreeHousing` policy). |
| `SUBSIDIZED_HOUSING` | Subsidized housing whose daily upkeep (`publicHousingDailySubsidy`, default `25`) is paid from the real municipal/national treasury during `DailyFinance`; only genuinely funded allocations contribute bounded stability/satisfaction. |
| `TEMPORARY_USAGE` | Time-limited revocable usage rights for civic, commercial, or workshop premises. |
| `PERMANENT_REVOCABLE` | Indefinite revocable occupancy/usage rights retaining legal public ownership. |
| `AGRICULTURAL_USAGE` | Grants farming/harvest access on public/collective `FARM` parcels without transferring title. |
| `COLLECTIVE_MEMBERSHIP` | Grants cooperative occupancy/work rights aligned with collective membership. |

Integrated with `PopulationSites` so authorized public housing managers and occupants can register beds without creating duplicate citizens or beds.

---

## 5. Commands & Configuration Reference

### Player & Governance Commands
- `/plot gui` · `/quarter gui` — Open the 8-tab **Universal Plot Management GUI** for the plot or 3D quarter you stand in.
- `/plot market` — Open the **Property Market Directory** GUI.
- `/plot ownership <private|municipal|state|collective>` (and `/quarter ownership ...`) — Change ownership model subject to ideological policy and authorization.
- `/plot forsale <price> [currency]` · `/plot notforsale` · `/plot claim` (and `/quarter ...`) — Routed through the reworked taxed atomic sale engine.
- `/plot rent offer <price> <currency> <intervalDays> <duration> [deposit]` · `/plot rent cancel` · `/plot rent accept [autoRenew]` · `/plot rent pay` · `/plot rent end` (and `/quarter rent ...`).
- `/plot allocate <player> <mode>` · `/plot allocate revoke` (and `/quarter allocate ...`).
- `/plot arena join|leave` — Join or leave an opt-in Arena roster.
- `/plot inn checkin` — Pay lodging fee and check into an `INN` plot.

### Administrator Balancing Commands (Permission Level 2+)
- `/plot admin policy <ideology> <key> <value>` — Runtime persistent override per ideology. Supported keys:
  `saletaxbps`, `rentaltaxbps`, `rentcap`, `allowsales`, `allowproductivesales`, `allowrentals`, `allowforeignbuy`, `allowforeignrent`, `allowpublichousing`, `allowfreehousing`, `requiregovapproval`, `allowprivateproductive`, `reset`.

### Server Config (`world/serverconfig/historical_nations-property.toml`)
- `[general]`: `enablePropertyMarket`, `useHistoricalCalendarForRentals`, `allowCommunistPrivateResidential`, `requireGovApprovalForFascismProductiveSales`, `allowPublicHousingSatisfaction`, `defaultArenaKeepInventory`.
- `[taxes_and_rentals]`: `maxSaleTaxBps` (`3500`), `maxRentalTaxBps` (`3500`), `defaultRentGraceDays` (`3`), `belongingsRetrievalHours` (`48`), `maxSecurityDepositMultiplier` (`3`), `maxRentalIntervalDays` (`90`), `maxRentalDurationIntervals` (`36`), `maxHistoryEntriesPerParcel` (`48`), `maxCollectiveMembersPerParcel` (`32`).
- `[public_services_and_plots]`: `publicServiceDailyUpkeep` (`20`), `publicHousingDailySubsidy` (`25`), `maxPublicServiceSatisfactionBonus` (`0.08`), `maxInnLodgingFee` (`10000`), `maxBankServiceFeeBps` (`500`), `maxStationTicketFee` (`10000`).
- `[rent_caps]`: `socialDemocracyRentCap` (`500`), `socialismRentCap` (`300`), `communismRentCap` (`150`).
