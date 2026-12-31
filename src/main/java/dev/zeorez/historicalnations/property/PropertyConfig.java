package dev.zeorez.historicalnations.property;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Server-authoritative balancing configuration for the Functional Plots, Ownership & Property Market system
 * ({@code historical_nations-property.toml}).
 *
 * Every getter safely falls back to deterministic defaults when accessed in offline unit tests before Forge loads config.
 */
public final class PropertyConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENABLE_PROPERTY_MARKET;
    public static final ForgeConfigSpec.BooleanValue USE_HISTORICAL_CALENDAR_RENTALS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_COMMUNIST_PRIVATE_RESIDENTIAL;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_GOV_APPROVAL_FASCISM_SALES;
    public static final ForgeConfigSpec.BooleanValue ALLOW_PUBLIC_HOUSING_SATISFACTION;
    public static final ForgeConfigSpec.BooleanValue DEFAULT_ARENA_KEEP_INVENTORY;

    public static final ForgeConfigSpec.IntValue MAX_SALE_TAX_BPS;
    public static final ForgeConfigSpec.IntValue MAX_RENTAL_TAX_BPS;
    public static final ForgeConfigSpec.IntValue DEFAULT_RENT_GRACE_DAYS;
    public static final ForgeConfigSpec.IntValue BELONGINGS_RETRIEVAL_HOURS;
    public static final ForgeConfigSpec.IntValue MAX_DEPOSIT_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue MAX_RENTAL_INTERVAL_DAYS;
    public static final ForgeConfigSpec.IntValue MAX_RENTAL_DURATION_INTERVALS;
    public static final ForgeConfigSpec.IntValue MAX_HISTORY_ENTRIES;
    public static final ForgeConfigSpec.IntValue MAX_COLLECTIVE_MEMBERS;

    public static final ForgeConfigSpec.IntValue PUBLIC_SERVICE_DAILY_UPKEEP;
    public static final ForgeConfigSpec.IntValue PUBLIC_HOUSING_DAILY_SUBSIDY;
    public static final ForgeConfigSpec.DoubleValue MAX_PUBLIC_SERVICE_SATISFACTION_BONUS;
    public static final ForgeConfigSpec.IntValue MAX_INN_LODGING_FEE;
    public static final ForgeConfigSpec.IntValue MAX_BANK_SERVICE_FEE_BPS;
    public static final ForgeConfigSpec.IntValue MAX_STATION_TICKET_FEE;

    public static final ForgeConfigSpec.IntValue SOCIAL_DEMOCRACY_RENT_CAP;
    public static final ForgeConfigSpec.IntValue SOCIALISM_RENT_CAP;
    public static final ForgeConfigSpec.IntValue COMMUNISM_RENT_CAP;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("general");
        ENABLE_PROPERTY_MARKET = b.comment("Master toggle for ownership models, property market sales, rentals, public housing, and plot functions.")
                .define("enablePropertyMarket", true);
        USE_HISTORICAL_CALENDAR_RENTALS = b.comment("Use Historical Nations Calendar days for rental payment periods by default (false = real-time 24h days).")
                .define("useHistoricalCalendarForRentals", true);
        ALLOW_COMMUNIST_PRIVATE_RESIDENTIAL = b.comment("Allow personal private residential/apartment housing under Communism while restricting productive land privatization.")
                .define("allowCommunistPrivateResidential", true);
        REQUIRE_GOV_APPROVAL_FASCISM_SALES = b.comment("Require government executive approval for productive property sales under Fascist property policy.")
                .define("requireGovApprovalForFascismProductiveSales", true);
        ALLOW_PUBLIC_HOUSING_SATISFACTION = b.comment("Allow funded public services and funded public housing to contribute bounded citizen satisfaction/stability.")
                .define("allowPublicHousingSatisfaction", true);
        DEFAULT_ARENA_KEEP_INVENTORY = b.comment("Default keep-inventory / non-lethal duel protection inside Arena plots.")
                .define("defaultArenaKeepInventory", true);
        b.pop();

        b.push("taxes_and_rentals");
        MAX_SALE_TAX_BPS = b.comment("Maximum property sale tax in basis points (1000 = 10%, max 3500 = 35%).")
                .defineInRange("maxSaleTaxBps", 3500, 0, 5000);
        MAX_RENTAL_TAX_BPS = b.comment("Maximum rental income tax in basis points (1000 = 10%, max 3500 = 35%).")
                .defineInRange("maxRentalTaxBps", 3500, 0, 5000);
        DEFAULT_RENT_GRACE_DAYS = b.comment("Grace period in days after a missed rent payment before the lease expires.")
                .defineInRange("defaultRentGraceDays", 3, 1, 30);
        BELONGINGS_RETRIEVAL_HOURS = b.comment("Hours after rental expiry during which an ex-tenant may safely retrieve belongings without breaking blocks.")
                .defineInRange("belongingsRetrievalHours", 48, 1, 336);
        MAX_DEPOSIT_MULTIPLIER = b.comment("Maximum security deposit as a multiple of one period's rent (0 disables deposits).")
                .defineInRange("maxSecurityDepositMultiplier", 3, 0, 12);
        MAX_RENTAL_INTERVAL_DAYS = b.comment("Maximum days per rental payment interval.")
                .defineInRange("maxRentalIntervalDays", 90, 1, 365);
        MAX_RENTAL_DURATION_INTERVALS = b.comment("Maximum number of payment intervals per rental lease.")
                .defineInRange("maxRentalDurationIntervals", 36, 1, 120);
        MAX_HISTORY_ENTRIES = b.comment("Maximum transaction/governance history entries stored per parcel.")
                .defineInRange("maxHistoryEntriesPerParcel", 48, 8, 200);
        MAX_COLLECTIVE_MEMBERS = b.comment("Maximum members per collective property parcel.")
                .defineInRange("maxCollectiveMembersPerParcel", 32, 2, 128);
        b.pop();

        b.push("public_services_and_plots");
        PUBLIC_SERVICE_DAILY_UPKEEP = b.comment("Default daily treasury upkeep for an operational PUBLIC service plot.")
                .defineInRange("publicServiceDailyUpkeep", 20, 0, 10000);
        PUBLIC_HOUSING_DAILY_SUBSIDY = b.comment("Default daily treasury expenditure per subsidized public housing allocation.")
                .defineInRange("publicHousingDailySubsidy", 25, 0, 10000);
        MAX_PUBLIC_SERVICE_SATISFACTION_BONUS = b.comment("Maximum national stability/satisfaction bonus from funded PUBLIC plots and public housing (0.08 = +8%).")
                .defineInRange("maxPublicServiceSatisfactionBonus", 0.08, 0.0, 0.25);
        MAX_INN_LODGING_FEE = b.comment("Maximum configurable lodging fee for INN plots.")
                .defineInRange("maxInnLodgingFee", 10000, 0, 1000000);
        MAX_BANK_SERVICE_FEE_BPS = b.comment("Maximum branch exchange/service fee in basis points on BANK plots.")
                .defineInRange("maxBankServiceFeeBps", 500, 0, 2000);
        MAX_STATION_TICKET_FEE = b.comment("Maximum configurable passenger ticket fee on STATION plots.")
                .defineInRange("maxStationTicketFee", 10000, 0, 1000000);
        b.pop();

        b.push("rent_caps");
        SOCIAL_DEMOCRACY_RENT_CAP = b.comment("Default optional rent limit under Social Democracy (0 = unlimited).")
                .defineInRange("socialDemocracyRentCap", 500, 0, 1000000);
        SOCIALISM_RENT_CAP = b.comment("Default rent limit under Socialism (0 = unlimited).")
                .defineInRange("socialismRentCap", 300, 0, 1000000);
        COMMUNISM_RENT_CAP = b.comment("Default rent limit under Communism (0 = unlimited).")
                .defineInRange("communismRentCap", 150, 0, 1000000);
        b.pop();

        SPEC = b.build();
    }

    private PropertyConfig() {}

    public static boolean enabled() {
        return !SPEC.isLoaded() || ENABLE_PROPERTY_MARKET.get();
    }

    public static boolean useHistoricalCalendarRentals() {
        return !SPEC.isLoaded() || USE_HISTORICAL_CALENDAR_RENTALS.get();
    }

    public static boolean allowCommunistPrivateResidential() {
        return !SPEC.isLoaded() || ALLOW_COMMUNIST_PRIVATE_RESIDENTIAL.get();
    }

    public static boolean requireGovApprovalFascismSales() {
        return !SPEC.isLoaded() || REQUIRE_GOV_APPROVAL_FASCISM_SALES.get();
    }

    public static boolean allowPublicHousingSatisfaction() {
        return !SPEC.isLoaded() || ALLOW_PUBLIC_HOUSING_SATISFACTION.get();
    }

    public static boolean defaultArenaKeepInventory() {
        return !SPEC.isLoaded() || DEFAULT_ARENA_KEEP_INVENTORY.get();
    }

    public static int maxSaleTaxBps() {
        return SPEC.isLoaded() ? MAX_SALE_TAX_BPS.get() : 3500;
    }

    public static int maxRentalTaxBps() {
        return SPEC.isLoaded() ? MAX_RENTAL_TAX_BPS.get() : 3500;
    }

    public static int defaultRentGraceDays() {
        return SPEC.isLoaded() ? DEFAULT_RENT_GRACE_DAYS.get() : 3;
    }

    public static int belongingsRetrievalHours() {
        return SPEC.isLoaded() ? BELONGINGS_RETRIEVAL_HOURS.get() : 48;
    }

    public static int maxDepositMultiplier() {
        return SPEC.isLoaded() ? MAX_DEPOSIT_MULTIPLIER.get() : 3;
    }

    public static int maxRentalIntervalDays() {
        return SPEC.isLoaded() ? MAX_RENTAL_INTERVAL_DAYS.get() : 90;
    }

    public static int maxRentalDurationIntervals() {
        return SPEC.isLoaded() ? MAX_RENTAL_DURATION_INTERVALS.get() : 36;
    }

    public static int maxHistoryEntries() {
        return SPEC.isLoaded() ? MAX_HISTORY_ENTRIES.get() : 48;
    }

    public static int maxCollectiveMembers() {
        return SPEC.isLoaded() ? MAX_COLLECTIVE_MEMBERS.get() : 32;
    }

    public static int publicServiceDailyUpkeep() {
        return SPEC.isLoaded() ? PUBLIC_SERVICE_DAILY_UPKEEP.get() : 20;
    }

    public static int publicHousingDailySubsidy() {
        return SPEC.isLoaded() ? PUBLIC_HOUSING_DAILY_SUBSIDY.get() : 25;
    }

    public static double maxPublicServiceSatisfactionBonus() {
        return SPEC.isLoaded() ? MAX_PUBLIC_SERVICE_SATISFACTION_BONUS.get() : 0.08;
    }

    public static int maxInnLodgingFee() {
        return SPEC.isLoaded() ? MAX_INN_LODGING_FEE.get() : 10000;
    }

    public static int maxBankServiceFeeBps() {
        return SPEC.isLoaded() ? MAX_BANK_SERVICE_FEE_BPS.get() : 500;
    }

    public static int maxStationTicketFee() {
        return SPEC.isLoaded() ? MAX_STATION_TICKET_FEE.get() : 10000;
    }

    public static int socialDemocracyRentCap() {
        return SPEC.isLoaded() ? SOCIAL_DEMOCRACY_RENT_CAP.get() : 500;
    }

    public static int socialismRentCap() {
        return SPEC.isLoaded() ? SOCIALISM_RENT_CAP.get() : 300;
    }

    public static int communismRentCap() {
        return SPEC.isLoaded() ? COMMUNISM_RENT_CAP.get() : 150;
    }
}
