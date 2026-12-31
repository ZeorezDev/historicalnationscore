package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.Banking;
import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.core.WorldRegistry.AccountKind;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.population.PopulationData;
import dev.zeorez.historicalnations.property.PropertyModels.*;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyService.ResolvedParcel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Authoritative functional operations and operational-readiness telemetry for ALL 13 existing HNC plot types:
 * RESIDENTIAL, APARTMENT, SHOP, INDUSTRIAL, EMBASSY, INN, PUBLIC, ARENA, WILDS, BANK, JAIL, STATION, FARM.
 *
 * Strictly reuses existing HNC systems (PopulationSites, ShopService, FactoryRegistry, AgricultureService,
 * Banking/Ledger, Justice, Travel) without duplicating frameworks or generating free resources.
 */
public final class PlotFunctionService {
    private static final long HOUR_MS = 3_600_000L;

    private PlotFunctionService() {}

    public record OperationalStatus(
            boolean operational,
            String statusKey,
            List<String> activeBonuses,
            List<String> missingRequirements
    ) {}

    // =========================================================================
    // 1. OPERATIONAL STATUS & APPLICABLE BONUSES FOR ALL 13 PLOT TYPES
    // =========================================================================

    public static OperationalStatus evaluateOperationalStatus(MinecraftServer server, WorldRegistry data, ResolvedParcel rp) {
        List<String> bonuses = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        boolean operational = true;
        String statusKey = "hn.property.status.operational";

        var mods = rp.nationId == null ? null : NationalModifierEngine.get(data, rp.nationId);
        long nowMs = System.currentTimeMillis();

        switch (rp.parcel.kind) {
            case RESIDENTIAL, APARTMENT -> {
                int beds = countRegisteredBeds(server, rp.parcel.id);
                int npcRes = countRegisteredResidents(server, rp.parcel.id);
                if (beds <= 0) {
                    operational = false;
                    statusKey = "hn.property.status.needs_setup";
                    missing.add("hn.property.req.register_bed");
                } else {
                    bonuses.add("Beds: " + beds + " | NPC Residents: " + npcRes);
                }
                if (rp.gov.ownershipModel.isPublicOrCollective() && rp.gov.hasActiveAllocation(nowMs) && rp.gov.allocation != null) {
                    if (rp.gov.allocation.mode.isHousing() && rp.gov.allocation.subsidyFunded) {
                        bonuses.add("Public Housing Active (" + rp.gov.allocation.mode.name() + ")");
                    } else if (!rp.gov.allocation.subsidyFunded) {
                        missing.add("hn.property.req.treasury_funding");
                    }
                }
            }
            case SHOP -> {
                long shops = data.shops.inTown(rp.townId).stream()
                        .filter(s -> rp.parcel.id.equals(s.parcelId)
                                && s.status == dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.ACTIVE)
                        .count();
                if (shops <= 0) {
                    operational = false;
                    statusKey = "hn.property.status.needs_setup";
                    missing.add("hn.property.req.create_shop");
                } else {
                    bonuses.add("Active Physical Shops: " + shops);
                }
                if (mods != null && Math.abs(mods.value(ModifierType.TRADE_EFFICIENCY)) >= 0.005) {
                    bonuses.add(String.format(Locale.ROOT, "Trade Efficiency: %+.0f%%",
                            mods.value(ModifierType.TRADE_EFFICIENCY) * 100.0));
                }
            }
            case INDUSTRIAL -> {
                var factory = data.industry.atParcelId(rp.parcel.id);
                if (factory == null) {
                    operational = false;
                    statusKey = "hn.property.status.needs_setup";
                    missing.add("hn.property.req.register_factory");
                } else {
                    bonuses.add("Factory: " + factory.name + " (" + factory.approval.name() + ")");
                    if (mods != null) {
                        // Uses shared ownership mapping -> zero double stacking with NationalModifierEngine!
                        double eff = mods.factoryEfficiencyMultiplier(rp.gov.ownershipModel.toFactoryOwnership(), factory.sector);
                        bonuses.add(String.format(Locale.ROOT, "Industrial Efficiency: %.0f%% (%s)",
                                eff * 100.0, rp.gov.ownershipModel.name()));
                    }
                }
            }
            case EMBASSY -> {
                UUID fn = rp.gov.functionConfig.embassyNationId;
                if (fn == null || data.getNationById(fn).isEmpty()) {
                    operational = false;
                    statusKey = "hn.property.status.needs_setup";
                    missing.add("hn.property.req.assign_embassy_nation");
                } else {
                    String nName = data.getNationById(fn).map(Nation::name).orElse("?");
                    bonuses.add("Diplomatic Mission: " + nName);
                    if (rp.gov.functionConfig.ambassadorId != null) {
                        bonuses.add("Ambassador: " + PropertyService.playerName(server, rp.gov.functionConfig.ambassadorId));
                    }
                }
            }
            case INN -> {
                int beds = countRegisteredBeds(server, rp.parcel.id);
                int guests = countActiveInnGuests(rp.gov.functionConfig, nowMs);
                if (beds <= 0) {
                    operational = false;
                    statusKey = "hn.property.status.needs_setup";
                    missing.add("hn.property.req.register_inn_bed");
                } else {
                    bonuses.add("Guest Beds: " + beds + " | Active Guests: " + guests);
                    bonuses.add("Rate: " + EconomyCommands.format(rp.gov.functionConfig.innLodgingFee, rp.gov.functionConfig.innCurrency)
                            + " / " + rp.gov.functionConfig.innStayHours + "h");
                }
            }
            case PUBLIC -> {
                bonuses.add("Service: " + rp.gov.functionConfig.publicServiceType.name());
                if (!rp.gov.functionConfig.publicServiceFunded) {
                    operational = false;
                    statusKey = "hn.property.status.unfunded";
                    missing.add("hn.property.req.treasury_funding");
                } else {
                    bonuses.add("Funded Public Facility (+National Stability Contribution)");
                }
            }
            case ARENA -> {
                bonuses.add("PvP: " + (rp.gov.functionConfig.arenaPvpEnabled ? "ENABLED" : "PAUSED")
                        + " | Keep-Inv: " + (rp.gov.functionConfig.arenaKeepInventory ? "ON" : "OFF")
                        + " | Non-Lethal: " + (rp.gov.functionConfig.arenaNonLethalDuel ? "ON" : "OFF"));
                if (rp.gov.functionConfig.arenaRequireOptIn) {
                    bonuses.add("Opt-In Fighters: " + rp.gov.functionConfig.arenaParticipants.size());
                }
            }
            case WILDS -> {
                List<String> res = new ArrayList<>();
                if (rp.gov.functionConfig.wildsHarvestTimber) res.add("Timber");
                if (rp.gov.functionConfig.wildsHarvestFlora) res.add("Flora");
                if (rp.gov.functionConfig.wildsHarvestStoneOre) res.add("Stone/Ore");
                bonuses.add("Harvesting: " + (res.isEmpty() ? "Protected" : String.join(", ", res)));
                if (rp.gov.functionConfig.wildsPermitRequired) {
                    bonuses.add("Permit Holders: " + rp.gov.functionConfig.wildsPermits.size());
                }
            }
            case BANK -> {
                bonuses.add("Branch: " + (rp.gov.functionConfig.bankBranchName.isBlank() ? rp.parcel.name : rp.gov.functionConfig.bankBranchName));
                if (rp.gov.functionConfig.bankDepositWithdrawEnabled) bonuses.add("Treasury Deposit/Withdraw Ready");
                if (rp.gov.functionConfig.bankExchangeEnabled) bonuses.add("Currency Exchange Active");
            }
            case JAIL -> {
                boolean hasCell = data.justice.cell(rp.townId, rp.location) != null;
                long inmates = data.justice.prisoners.values().stream()
                        .filter(s -> rp.townId.equals(s.town) && rp.location.equals(s.cell)).count();
                if (!hasCell) {
                    operational = false;
                    statusKey = "hn.property.status.needs_setup";
                    missing.add("hn.property.req.set_jail_cell");
                } else {
                    bonuses.add("Cell Registered | Detainees: " + inmates);
                }
            }
            case STATION -> {
                bonuses.add("Mode: " + rp.gov.functionConfig.stationMode.name()
                        + (rp.gov.functionConfig.stationRouteTag.isBlank() ? "" : (" | Route: " + rp.gov.functionConfig.stationRouteTag)));
                if (rp.gov.functionConfig.stationDepotPos != null) {
                    bonuses.add("Cargo Depot: " + rp.gov.functionConfig.stationDepotPos.toShortString());
                } else if (rp.gov.functionConfig.stationCargoEnabled) {
                    missing.add("hn.property.req.link_cargo_depot");
                }
                if (rp.gov.functionConfig.stationTicketFee > 0L) {
                    bonuses.add("Ticket: " + EconomyCommands.format(rp.gov.functionConfig.stationTicketFee, rp.gov.functionConfig.stationCurrency));
                }
            }
            case FARM -> {
                var ent = data.agriculture.enterpriseForParcel(rp.parcel.id);
                var prof = AgricultureModifierEngine.resolveForVerifiedFarmParcel(data, rp.view);
                if (ent != null) {
                    bonuses.add("Enterprise: " + ent.name + " (" + ent.type.name() + ")");
                } else {
                    bonuses.add("Standalone Farm (" + (prof.enterpriseType() == null ? "PRIVATE_FARM" : prof.enterpriseType().name()) + ")");
                }
                bonuses.add(String.format(Locale.ROOT, "Growth: %+.0f%% | Yield: %+.0f%% | Livestock: %+.0f%%",
                        prof.finalNationalCropGrowth() * 100.0,
                        prof.finalHarvestYield() * 100.0,
                        prof.finalLivestock() * 100.0));
            }
        }

        return new OperationalStatus(operational, statusKey, List.copyOf(bonuses), List.copyOf(missing));
    }

    // =========================================================================
    // 2. EMBASSY
    // =========================================================================

    public static void configureEmbassy(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            @Nullable UUID foreignNationId, @Nullable UUID ambassadorId, String missionTitle, boolean diplomaticOpen
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.EMBASSY, "Parcel must be an EMBASSY plot or quarter.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Embassy.");
        if (foreignNationId != null) {
            PropertyService.check(data.getNationById(foreignNationId).isPresent(), "Foreign nation not found.");
        }
        rp.gov.functionConfig.embassyNationId = foreignNationId;
        rp.gov.functionConfig.ambassadorId = ambassadorId;
        rp.gov.functionConfig.missionTitle = missionTitle == null ? "" : missionTitle.strip().substring(0, Math.min(missionTitle.strip().length(), 48));
        rp.gov.functionConfig.diplomaticAccessOpen = diplomaticOpen;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, ambassadorId, 0L, "",
                "Embassy mission updated (" + (foreignNationId == null ? "none" : data.getNationById(foreignNationId).map(Nation::name).orElse("?")) + ")");
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    // =========================================================================
    // 3. INN (PAID TEMPORARY ACCOMMODATION)
    // =========================================================================

    public static void configureInn(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            long lodgingFee, @Nullable String currency, int stayHours
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.INN, "Parcel must be an INN plot or quarter.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Inn.");
        PropertyService.check(lodgingFee >= 0L && lodgingFee <= PropertyConfig.maxInnLodgingFee(),
                "Inn lodging fee must be 0–" + PropertyConfig.maxInnLodgingFee() + ".");
        PropertyService.check(stayHours >= 1 && stayHours <= 168, "Inn stay duration must be 1–168 hours.");
        String cur = Banking.get(server).currency(
                (currency == null || currency.isBlank()) ? data.officialTownCurrency(rp.townId) : currency);
        rp.gov.functionConfig.innLodgingFee = lodgingFee;
        rp.gov.functionConfig.innCurrency = cur;
        rp.gov.functionConfig.innStayHours = stayHours;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, lodgingFee, cur,
                "Inn rate set: " + EconomyCommands.format(lodgingFee, cur) + " / " + stayHours + "h");
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    public static long checkInInn(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID guestId) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.INN, "Target parcel is not an INN.");
        PlotFunctionConfig cfg = rp.gov.functionConfig;
        long nowMs = System.currentTimeMillis();
        // Prune expired guests
        cfg.innGuests.entrySet().removeIf(e -> e.getValue() <= nowMs);
        long fee = Math.max(0L, cfg.innLodgingFee);
        String cur = Banking.get(server).currency(cfg.innCurrency);
        if (fee > 0L && !guestId.equals(rp.parcel.owner)) {
            AccountKind destKind = PropertyService.landlordAccountKind(rp);
            UUID destId = PropertyService.landlordAccountId(rp);
            data.transferFunds(AccountKind.PLAYER, guestId, destKind, destId, fee, cur,
                    guestId.toString(), "inn lodging " + rp.parcel.id);
        }
        long expiresAt = nowMs + (long) cfg.innStayHours * HOUR_MS;
        cfg.innGuests.put(guestId, expiresAt);
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, guestId, rp.parcel.owner, fee, cur,
                "Inn guest check-in: " + PropertyService.playerName(server, guestId) + " (" + cfg.innStayHours + "h)");
        data.setDirty();
        return expiresAt;
    }

    public static boolean isCheckedInInnGuest(PlotFunctionConfig cfg, UUID playerId, long nowMs) {
        Long exp = cfg.innGuests.get(playerId);
        return exp != null && exp > nowMs;
    }

    public static int countActiveInnGuests(PlotFunctionConfig cfg, long nowMs) {
        int n = 0;
        for (Long exp : cfg.innGuests.values()) {
            if (exp != null && exp > nowMs) n++;
        }
        return n;
    }

    // =========================================================================
    // 4. PUBLIC SERVICES
    // =========================================================================

    public static void configurePublicService(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            PublicServiceType type, long dailyUpkeep, @Nullable String currency, boolean openAccess
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.PUBLIC, "Parcel must be a PUBLIC plot.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Public service.");
        PropertyService.check(dailyUpkeep >= 0L && dailyUpkeep <= 10_000L, "Daily upkeep out of bounds.");
        String cur = Banking.get(server).currency(
                (currency == null || currency.isBlank()) ? data.officialTownCurrency(rp.townId) : currency);
        rp.gov.functionConfig.publicServiceType = type == null ? PublicServiceType.CIVIC_HALL : type;
        rp.gov.functionConfig.publicDailyUpkeep = dailyUpkeep;
        rp.gov.functionConfig.publicUpkeepCurrency = cur;
        rp.gov.functionConfig.publicOpenAccess = openAccess;
        // Verify current treasury can fund this service immediately when configured
        AccountKind srcKind = (rp.gov.ownershipModel == OwnershipModel.STATE && rp.nationId != null) ? AccountKind.NATION : AccountKind.TOWN;
        UUID srcId = srcKind == AccountKind.NATION ? rp.nationId : rp.townId;
        rp.gov.functionConfig.publicServiceFunded = dailyUpkeep == 0L || data.accountBalance(srcKind, srcId, cur) >= dailyUpkeep;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, dailyUpkeep, cur,
                "Public service set to " + rp.gov.functionConfig.publicServiceType.name());
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    // =========================================================================
    // 5. ARENA (CONTROLLED PVP & INVENTORY/DUEL RULES)
    // =========================================================================

    public static void configureArena(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            boolean pvpEnabled, boolean keepInventory, boolean nonLethalDuel, boolean requireOptIn
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.ARENA, "Parcel must be an ARENA plot.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Arena.");
        rp.gov.functionConfig.arenaPvpEnabled = pvpEnabled;
        rp.gov.functionConfig.arenaKeepInventory = keepInventory;
        rp.gov.functionConfig.arenaNonLethalDuel = nonLethalDuel;
        rp.gov.functionConfig.arenaRequireOptIn = requireOptIn;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, 0L, "",
                "Arena rules updated (PvP=" + pvpEnabled + ", KeepInv=" + keepInventory + ", NonLethal=" + nonLethalDuel + ")");
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    public static boolean toggleArenaParticipant(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID playerId, boolean join) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.ARENA, "Parcel must be an ARENA plot.");
        boolean changed = join ? rp.gov.functionConfig.arenaParticipants.add(playerId)
                : rp.gov.functionConfig.arenaParticipants.remove(playerId);
        if (changed) {
            rp.gov.bumpRevision();
            data.setDirty();
        }
        return changed;
    }

    // =========================================================================
    // 6. WILDS (CONSERVATION & HARVESTING PERMITS)
    // =========================================================================

    public static void configureWilds(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            boolean timber, boolean flora, boolean stoneOre, boolean permitRequired
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.WILDS, "Parcel must be a WILDS plot.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Wilds.");
        rp.gov.functionConfig.wildsHarvestTimber = timber;
        rp.gov.functionConfig.wildsHarvestFlora = flora;
        rp.gov.functionConfig.wildsHarvestStoneOre = stoneOre;
        rp.gov.functionConfig.wildsPermitRequired = permitRequired;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, 0L, "",
                "Wilds conservation updated (timber=" + timber + ", flora=" + flora + ", stone=" + stoneOre + ", permits=" + permitRequired + ")");
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    public static void toggleWildsPermit(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin, UUID targetId, boolean grant) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.WILDS, "Parcel must be a WILDS plot.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to manage Wilds permits.");
        if (grant) rp.gov.functionConfig.wildsPermits.add(targetId);
        else rp.gov.functionConfig.wildsPermits.remove(targetId);
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, targetId, 0L, "",
                (grant ? "Granted" : "Revoked") + " Wilds permit for " + PropertyService.playerName(server, targetId));
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    // =========================================================================
    // 7. BANK (PHYSICAL BRANCH DEPOSIT / WITHDRAWAL)
    // =========================================================================

    public static void configureBank(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            String branchName, boolean depositWithdraw, boolean exchange, int serviceFeeBps
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.BANK, "Parcel must be a BANK plot.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Bank branch.");
        PropertyService.check(serviceFeeBps >= 0 && serviceFeeBps <= PropertyConfig.maxBankServiceFeeBps(),
                "Bank service fee out of range.");
        rp.gov.functionConfig.bankBranchName = branchName == null ? "" : branchName.strip().substring(0, Math.min(branchName.strip().length(), 48));
        rp.gov.functionConfig.bankDepositWithdrawEnabled = depositWithdraw;
        rp.gov.functionConfig.bankExchangeEnabled = exchange;
        rp.gov.functionConfig.bankServiceFeeBps = serviceFeeBps;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, serviceFeeBps, "",
                "Bank branch updated (" + rp.gov.functionConfig.bankBranchName + ")");
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    public static void executeBankBranchTreasuryOp(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, ServerPlayer player,
            boolean national, boolean deposit, long amount, @Nullable String currency
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.BANK, "Target parcel is not a BANK.");
        PropertyService.check(rp.gov.functionConfig.bankDepositWithdrawEnabled, "Deposit/withdrawal services are disabled at this branch.");
        PropertyService.check(amount > 0L, "Amount must be positive.");
        var bankKind = national ? dev.zeorez.historicalnations.api.EconomyApi.Bank.NATION : dev.zeorez.historicalnations.api.EconomyApi.Bank.TOWN;
        String code = Banking.get(server).currency(
                (currency == null || currency.isBlank()) ? data.officialTownCurrency(rp.townId) : currency);
        if (deposit) {
            Banking.get(server).deposit(player, bankKind, amount, code);
        } else {
            Banking.get(server).withdraw(player, bankKind, amount, code);
        }
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, player.getUUID(), null, amount, code,
                (deposit ? "Bank Deposit (" : "Bank Withdrawal (") + bankKind.name() + "): " + EconomyCommands.format(amount, code));
        data.setDirty();
    }

    // =========================================================================
    // 8. STATION (TRANSPORT STOP, PASSENGER TICKET & PHYSICAL CARGO DEPOT)
    // =========================================================================

    public static void configureStation(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin,
            StationMode mode, String routeTag, long ticketFee, @Nullable String currency, boolean cargoEnabled
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.STATION, "Parcel must be a STATION quarter or plot.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to configure Station.");
        PropertyService.check(ticketFee >= 0L && ticketFee <= PropertyConfig.maxStationTicketFee(),
                "Station ticket fee out of range.");
        String cur = Banking.get(server).currency(
                (currency == null || currency.isBlank()) ? data.officialTownCurrency(rp.townId) : currency);
        rp.gov.functionConfig.stationMode = mode == null ? StationMode.RAIL : mode;
        rp.gov.functionConfig.stationRouteTag = routeTag == null ? "" : routeTag.strip().substring(0, Math.min(routeTag.strip().length(), 48));
        rp.gov.functionConfig.stationTicketFee = ticketFee;
        rp.gov.functionConfig.stationCurrency = cur;
        rp.gov.functionConfig.stationCargoEnabled = cargoEnabled;
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, ticketFee, cur,
                "Station updated (" + rp.gov.functionConfig.stationMode.name() + " / " + rp.gov.functionConfig.stationRouteTag + ")");
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    public static void linkStationCargoDepot(
            MinecraftServer server, WorldRegistry data, ResolvedParcel rp, ServerLevel level, BlockPos pos, UUID actor, boolean isAdmin
    ) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.STATION, "Parcel must be a STATION.");
        PropertyService.check(PropertyService.canManageFunction(data, rp, actor, isAdmin), "Insufficient permissions to link Station cargo depot.");
        ParcelView at = PropertyBook.effectiveParcel(server, level.dimension().location(), pos).orElse(null);
        PropertyService.check(at != null && rp.parcel.id.equals(at.id()), "Cargo container must be physically located inside this STATION parcel.");
        BlockEntity be = level.getBlockEntity(pos);
        PropertyService.check(be instanceof Container, "Target block must be a physical storage container (chest/barrel).");
        rp.gov.functionConfig.stationDepotDim = level.dimension().location();
        rp.gov.functionConfig.stationDepotPos = pos.immutable();
        rp.gov.bumpRevision();
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, actor, null, 0L, "",
                "Linked physical cargo depot at " + pos.toShortString());
        PropertyService.markParcelMutated(server, data, rp.location);
    }

    public static void purchaseStationTicket(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID passengerId) {
        PropertyService.check(rp.parcel.kind == Parcel.Kind.STATION, "Target parcel is not a STATION.");
        long fee = Math.max(0L, rp.gov.functionConfig.stationTicketFee);
        String cur = Banking.get(server).currency(rp.gov.functionConfig.stationCurrency);
        if (fee > 0L && !passengerId.equals(rp.parcel.owner)) {
            AccountKind destKind = PropertyService.landlordAccountKind(rp);
            UUID destId = PropertyService.landlordAccountId(rp);
            data.transferFunds(AccountKind.PLAYER, passengerId, destKind, destId, fee, cur,
                    passengerId.toString(), "station ticket " + rp.parcel.id);
        }
        PropertyService.addHistory(data, rp, HistoryCategory.FUNCTION, passengerId, rp.parcel.owner, fee, cur,
                "Passenger ticket issued to " + PropertyService.playerName(server, passengerId));
        data.setDirty();
    }

    // =========================================================================
    // 9. TELEMETRY HELPERS
    // =========================================================================

    public static int countRegisteredBeds(@Nullable MinecraftServer server, UUID parcelId) {
        if (server == null || parcelId == null) return 0;
        return PopulationData.get(server).countParcelBeds(parcelId);
    }

    public static int countRegisteredResidents(@Nullable MinecraftServer server, UUID parcelId) {
        if (server == null || parcelId == null) return 0;
        return PopulationData.get(server).countParcelResidents(parcelId);
    }
}
