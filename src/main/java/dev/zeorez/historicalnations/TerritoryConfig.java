package dev.zeorez.historicalnations;

import net.minecraftforge.common.ForgeConfigSpec;

public final class TerritoryConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    public static final int DEFAULT_CLAIM_LIMIT_LEVEL_1 = 16;
    public static final int DEFAULT_CLAIM_LIMIT_LEVEL_2 = 64;
    public static final int DEFAULT_CLAIM_LIMIT_LEVEL_3 = 256;
    public static final int DEFAULT_CLAIM_LIMIT_LEVEL_4 = 768;
    public static final int DEFAULT_CLAIM_LIMIT_LEVEL_5 = 5000;

    /** @deprecated Town claim limits are now configured per development level under [claims.levelLimits]. */
    @Deprecated
    public static final ForgeConfigSpec.IntValue LIMIT = BUILDER
            .comment("Deprecated legacy setting. Town claim limits are now determined by town development level under [claims.levelLimits].")
            .defineInRange("maxChunksPerTown", 64, 0, Integer.MAX_VALUE);
    public static final ForgeConfigSpec.IntValue QUARTERS = BUILDER.defineInRange("maxQuartersPerTown", 128, 0, 10000);
    public static final ForgeConfigSpec.IntValue VOLUME = BUILDER.defineInRange("maxCuboidVolume", 16384, 1, 16000000);
    public static final ForgeConfigSpec.IntValue PARTS = BUILDER.defineInRange("maxCuboidsPerQuarter", 16, 1, 128);
    public static final ForgeConfigSpec.BooleanValue ENTRY = BUILDER.define("quarterEntryMessages", true);
    public enum Liquidation { REQUIRE_EMPTY, PAY_LEADER }
    public enum MapMode { POLITICAL, TERRAIN, WAR, TRADE, INDUSTRY, HISTORICAL, POPULATION }
    public enum NotificationDisplayMode { ACTION_BAR, CHAT, BOSSBAR, NONE }
    public static final ForgeConfigSpec.ConfigValue<String> CURRENCY = BUILDER.define("currencyName", "Lira");
    public static final ForgeConfigSpec.ConfigValue<String> SYMBOL = BUILDER.define("currencySymbol", "₺");
    public static final ForgeConfigSpec.LongValue STARTING = BUILDER.defineInRange("startingBalance", 0L, 0L, Long.MAX_VALUE);
    public static final ForgeConfigSpec.EnumValue<Liquidation> LIQUIDATION =
            BUILDER.defineEnum("bankLiquidation", Liquidation.REQUIRE_EMPTY);
    public static final ForgeConfigSpec.LongValue ISSUE_LIMIT = BUILDER.defineInRange("dailyIssueLimit", 10000L, 0L, Long.MAX_VALUE);
    public static final ForgeConfigSpec.IntValue FX_LIMIT = BUILDER.defineInRange("dailyFxLimitBps", 300, 0, 2000);
    public static final ForgeConfigSpec.IntValue ACTIVITY = BUILDER.defineInRange("economicActivityBaseline", 1000, 1, Integer.MAX_VALUE);
    public static final ForgeConfigSpec.BooleanValue INDEX_FEES = BUILDER.define("indexTaxesAndUpkeep", false);
    public static final ForgeConfigSpec.BooleanValue ENABLE_GOLD_COSTS;
    public static final ForgeConfigSpec.IntValue TOWN_CREATION_GOLD_COST;
    public static final ForgeConfigSpec.IntValue NATION_CREATION_GOLD_COST;
    public static final ForgeConfigSpec.IntValue CLAIM_GOLD_COST;
    public static final ForgeConfigSpec.BooleanValue REFUND_ON_UNCLAIM;
    public static final ForgeConfigSpec.BooleanValue GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC;
    public static final ForgeConfigSpec.IntValue CLAIM_LIMIT_LEVEL_1;
    public static final ForgeConfigSpec.IntValue CLAIM_LIMIT_LEVEL_2;
    public static final ForgeConfigSpec.IntValue CLAIM_LIMIT_LEVEL_3;
    public static final ForgeConfigSpec.IntValue CLAIM_LIMIT_LEVEL_4;
    public static final ForgeConfigSpec.IntValue CLAIM_LIMIT_LEVEL_5;

    public static final ForgeConfigSpec.BooleanValue MAP_ENABLED;
    public static final ForgeConfigSpec.EnumValue<MapMode> DEFAULT_MAP_MODE;
    public static final ForgeConfigSpec.BooleanValue SHOW_NATION_BORDERS;
    public static final ForgeConfigSpec.BooleanValue SHOW_TOWN_BORDERS;
    public static final ForgeConfigSpec.BooleanValue SHOW_TOWN_NAMES;
    public static final ForgeConfigSpec.BooleanValue SHOW_NATION_NAMES;
    public static final ForgeConfigSpec.BooleanValue ENABLE_TOWN_INFO_POPUP;
    public static final ForgeConfigSpec.BooleanValue ENABLE_MAP_SEARCH;
    public static final ForgeConfigSpec.BooleanValue LOCK_CAMERA_TO_BOUNDS;

    public static final ForgeConfigSpec.IntValue EARTH_SCALE;
    public static final ForgeConfigSpec.ConfigValue<String> EARTH_DIMENSION;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_MAP_CALIBRATION;
    public static final ForgeConfigSpec.BooleanValue ENFORCE_WORLD_BOUNDS;
    public static final ForgeConfigSpec.IntValue EARTH_MIN_BLOCK_X;
    public static final ForgeConfigSpec.IntValue EARTH_MAX_BLOCK_X;
    public static final ForgeConfigSpec.IntValue EARTH_MIN_BLOCK_Z;
    public static final ForgeConfigSpec.IntValue EARTH_MAX_BLOCK_Z;
    public static final ForgeConfigSpec.IntValue EARTH_ORIGIN_BLOCK_X;
    public static final ForgeConfigSpec.IntValue EARTH_ORIGIN_BLOCK_Z;
    public static final ForgeConfigSpec.DoubleValue EARTH_BLOCKS_PER_DEGREE;
    public static final ForgeConfigSpec.ConfigValue<String> MAP_TILE_DIRECTORY;

    public static final ForgeConfigSpec.BooleanValue ENABLE_TILE_CACHE;
    public static final ForgeConfigSpec.BooleanValue ENABLE_REGION_BASED_SYNC;
    public static final ForgeConfigSpec.BooleanValue ENABLE_CLAIM_DELTA_UPDATES;
    public static final ForgeConfigSpec.IntValue MAX_VISIBLE_LABELS;
    public static final ForgeConfigSpec.IntValue MAX_CACHED_TILES;

    // v11.0.0 Flag War & Territorial Conquest configuration
    public static final ForgeConfigSpec.BooleanValue WAR_ENABLED;
    public static final ForgeConfigSpec.IntValue WAR_PREPARATION_HOURS;
    public static final ForgeConfigSpec.IntValue WAR_TRUCE_HOURS;
    public static final ForgeConfigSpec.BooleanValue WAR_ALLOW_INDEPENDENT_TOWNS;

    public static final ForgeConfigSpec.IntValue WAR_CAPTURE_TIME_SECONDS;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_FLAG_ITEM;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> WAR_ALLOWED_FLAG_ITEMS;
    public static final ForgeConfigSpec.BooleanValue WAR_REQUIRE_SKY_ACCESS;
    public static final ForgeConfigSpec.BooleanValue WAR_REQUIRE_ATTACKER_NEARBY;
    public static final ForgeConfigSpec.IntValue WAR_ATTACKER_PRESENCE_RADIUS;
    public static final ForgeConfigSpec.IntValue WAR_ABANDON_CANCEL_SECONDS;
    public static final ForgeConfigSpec.IntValue WAR_FLAG_NO_BUILD_RADIUS;
    public static final ForgeConfigSpec.IntValue WAR_MAX_ACTIVE_FLAGS_PER_PLAYER;
    public static final ForgeConfigSpec.IntValue WAR_MAX_ACTIVE_FLAGS_PER_NATION;
    public static final ForgeConfigSpec.BooleanValue WAR_BORDER_ONLY;
    public static final ForgeConfigSpec.BooleanValue WAR_ALLOW_DIAGONAL_ADVANCE;
    public static final ForgeConfigSpec.IntValue WAR_FRONTIER_STAGING_DISTANCE_CHUNKS;

    public static final ForgeConfigSpec.BooleanValue WAR_PROTECT_BUILDINGS;
    public static final ForgeConfigSpec.BooleanValue WAR_ALLOW_BLOCK_DESTRUCTION;
    public static final ForgeConfigSpec.BooleanValue WAR_ALLOW_CHEST_LOOTING;
    public static final ForgeConfigSpec.BooleanValue WAR_PAUSE_WHEN_WINDOW_CLOSED;
    public static final ForgeConfigSpec.BooleanValue WAR_REQUIRE_ONLINE_DEFENDERS_TO_START;
    public static final ForgeConfigSpec.IntValue WAR_DEFENDER_LOGOUT_GRACE_SECONDS;
    public static final ForgeConfigSpec.IntValue WAR_SPAWN_PROTECTION_RADIUS_CHUNKS;

    public static final ForgeConfigSpec.BooleanValue WAR_SCHEDULE_ENABLED;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_TIMEZONE;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_MONDAY;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_TUESDAY;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_WEDNESDAY;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_THURSDAY;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_FRIDAY;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_SATURDAY;
    public static final ForgeConfigSpec.ConfigValue<String> WAR_SUNDAY;

    public static final ForgeConfigSpec.BooleanValue WAR_REQUIRE_PEACE_TREATY_FOR_ANNEXATION;
    public static final ForgeConfigSpec.BooleanValue WAR_ENABLE_OCCUPATION_OVERLAY;

    // v12.3.0 Player Chest Shops & Market Economy configuration
    public static final ForgeConfigSpec.BooleanValue SHOPS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue SHOPS_REQUIRE_SHOP_PLOT;
    public static final ForgeConfigSpec.ConfigValue<String> SHOPS_DEFAULT_CURRENCY;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_PHYSICAL_GOLD;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_NATIONAL_CURRENCIES;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_DOUBLE_CHESTS;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_BUY_SHOPS;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_SELL_SHOPS;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_OFFLINE_TRADING;
    public static final ForgeConfigSpec.IntValue SHOPS_MAX_PER_PLAYER;
    public static final ForgeConfigSpec.IntValue SHOPS_MAX_STAFF_PER_SHOP;
    public static final ForgeConfigSpec.IntValue SHOPS_MAX_BULK_AMOUNT;
    public static final ForgeConfigSpec.IntValue SHOPS_CREATION_TIMEOUT_SECONDS;

    public static final ForgeConfigSpec.BooleanValue SHOPS_SHOW_SIGNS;
    public static final ForgeConfigSpec.BooleanValue SHOPS_SHOW_FLOATING_ITEMS;
    public static final ForgeConfigSpec.IntValue SHOPS_FLOATING_ITEM_DISTANCE;
    public static final ForgeConfigSpec.IntValue SHOPS_LOW_STOCK_PACKAGES;

    public static final ForgeConfigSpec.BooleanValue SHOPS_ENABLE_TOWN_SALES_TAX;
    public static final ForgeConfigSpec.IntValue SHOPS_DEFAULT_TOWN_SALES_TAX;
    public static final ForgeConfigSpec.IntValue SHOPS_MAX_TOWN_SALES_TAX;
    public static final ForgeConfigSpec.BooleanValue SHOPS_APPLY_EXISTING_EMBARGOES;
    public static final ForgeConfigSpec.BooleanValue SHOPS_APPLY_EXISTING_TARIFFS;

    public static final ForgeConfigSpec.BooleanValue SHOPS_BLOCK_ENEMY_TRADE;
    public static final ForgeConfigSpec.BooleanValue SHOPS_DISABLE_OCCUPIED_SHOPS;

    public static final ForgeConfigSpec.BooleanValue SHOPS_PROTECT_CHESTS;
    public static final ForgeConfigSpec.BooleanValue SHOPS_PROTECT_SIGNS;
    public static final ForgeConfigSpec.BooleanValue SHOPS_ALLOW_UNVERIFIED_AUTOMATION;
    public static final ForgeConfigSpec.BooleanValue SHOPS_REQUIRE_NEARBY_CUSTOMER;
    public static final ForgeConfigSpec.DoubleValue SHOPS_MAX_CUSTOMER_DISTANCE;

    // v12.5.0 Create Industrial Integration configuration
    public static final ForgeConfigSpec.BooleanValue CREATE_INTEGRATION_ENABLED;
    public static final ForgeConfigSpec.BooleanValue CREATE_REQUIRE_INDUSTRIAL_PLOT_FOR_HEAVY_MACHINES;
    public static final ForgeConfigSpec.BooleanValue CREATE_ALLOW_AGRICULTURAL_ON_FARM_PLOTS;
    public static final ForgeConfigSpec.BooleanValue CREATE_ALLOW_DOMESTIC_MECHANISMS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_MOVING_CONTRAPTIONS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_DEPLOYERS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_MECHANICAL_DRILLS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_MECHANICAL_SAWS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_HARVESTERS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_SCHEMATICANNON;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_ITEM_TRANSFERS;
    public static final ForgeConfigSpec.BooleanValue CREATE_PROTECT_FLUID_TRANSFERS;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> CREATE_HEAVY_INDUSTRIAL_MACHINES;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> CREATE_AGRICULTURAL_MACHINES;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> CREATE_DOMESTIC_MECHANISMS;

    // v12.6.0 Factory Ownership & Employment configuration
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_FACTORIES_ENABLED;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ALLOW_PRIVATE_FACTORIES;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ALLOW_MUNICIPAL_FACTORIES;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ALLOW_STATE_FACTORIES;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_REQUIRE_INDUSTRIAL_PLOT;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_REQUIRE_ADMIN_APPROVAL;
    public static final ForgeConfigSpec.IntValue INDUSTRY_MAX_FACTORIES_SERVER;
    public static final ForgeConfigSpec.IntValue INDUSTRY_MAX_FACTORIES_PER_TOWN;

    public static final ForgeConfigSpec.BooleanValue INDUSTRY_EMPLOYMENT_ENABLED;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ENABLE_AUTOMATIC_SALARIES;
    public static final ForgeConfigSpec.IntValue INDUSTRY_MAX_EMPLOYEES_PER_FACTORY;
    public static final ForgeConfigSpec.IntValue INDUSTRY_INVITE_TIMEOUT_SECONDS;

    // v12.7.0 National Industry Statistics, Map & Performance configuration
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ENABLE_MACHINE_TRACKING;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ENABLE_PRODUCTION_TRACKING;
    public static final ForgeConfigSpec.IntValue INDUSTRY_ACTIVE_FACTORY_WINDOW_HOURS;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PRODUCTION_HISTORY_DAYS;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_ENABLE_RANKINGS;
    public static final ForgeConfigSpec.IntValue INDUSTRY_DAILY_RECIPE_DIMINISHING_THRESHOLD;

    public static final ForgeConfigSpec.BooleanValue INDUSTRY_MAP_ENABLED;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_MAP_SHOW_PLOTS;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_MAP_SHOW_FACTORIES;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_MAP_SHOW_STATUS;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_MAP_SHOW_PRIVATE_PRODUCTION_DETAILS;

    public static final ForgeConfigSpec.BooleanValue INDUSTRY_WAR_PROTECT_DURING_OCCUPATION;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_WAR_RESTRICT_ENEMY_INFO;

    public static final ForgeConfigSpec.BooleanValue INDUSTRY_PERF_ENABLE_MACHINE_LIMITS;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PERF_MAX_MACHINES_PER_PLAYER;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PERF_MAX_MACHINES_PER_PLOT;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PERF_MAX_MACHINES_PER_FACTORY;
    public static final ForgeConfigSpec.BooleanValue INDUSTRY_PERF_ENABLE_CONTRAPTION_LIMITS;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PERF_MAX_CONTRAPTIONS_PER_TOWN;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PERF_PERMISSION_CACHE_TICKS;
    public static final ForgeConfigSpec.IntValue INDUSTRY_PERF_CHUNK_SCAN_BATCH_PER_TICK;

    // v13.0.1 Towny-style Territory & Border Notifications configuration
    public static final ForgeConfigSpec.BooleanValue NOTIFY_ENABLED;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_STRICT_TOWNY_MODE;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_BORDER_TITLES;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_WILDERNESS_TITLES;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_PLOT_NOTIFICATIONS;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_QUARTER_NOTIFICATIONS;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_RESIDENTIAL_TYPE;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_OCCUPATION_STATUS;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_SHOW_PVP_STATUS;
    public static final ForgeConfigSpec.EnumValue<NotificationDisplayMode> NOTIFY_DISPLAY_MODE;
    public static final ForgeConfigSpec.IntValue NOTIFY_ACTION_BAR_DURATION_SECONDS;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_BOSSBAR_COLOR;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_BOSSBAR_OVERLAY;
    public static final ForgeConfigSpec.DoubleValue NOTIFY_BOSSBAR_PROGRESS;

    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_TITLE_TOWN;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_SUBTITLE_TOWN;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_TITLE_WILDERNESS;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_SUBTITLE_WILDERNESS;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_NATION_NAME_FORMAT;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_NATION_CAPITAL_FORMAT;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_INDEPENDENT_TOWN_FORMAT;
    public static final ForgeConfigSpec.BooleanValue NOTIFY_USE_CAPITAL_SUBTITLE_FOR_CAPITALS;
    public static final ForgeConfigSpec.IntValue NOTIFY_TITLE_FADE_IN_TICKS;
    public static final ForgeConfigSpec.IntValue NOTIFY_TITLE_DURATION_TICKS;
    public static final ForgeConfigSpec.IntValue NOTIFY_TITLE_FADE_OUT_TICKS;

    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_WRAPPER;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_SPLITTER;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_AREA_WILDERNESS;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_AREA_TOWN;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_OWNER;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_NO_OWNER;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_PLOT_SPLITTER;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_PLOT_WRAPPER;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_HOMEBLOCK;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_OUTPOSTBLOCK;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_FOR_SALE_BY;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_NOT_FOR_SALE;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_PLOT_TYPE;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_GROUP;
    public static final ForgeConfigSpec.ConfigValue<String> NOTIFY_FMT_OCCUPIED;

    // v13.1.0 Historical Calendar, World Chronicle & Historical Map configuration
    public static final ForgeConfigSpec.BooleanValue CAL_ENABLED;
    public static final ForgeConfigSpec.IntValue CAL_START_YEAR;
    public static final ForgeConfigSpec.IntValue CAL_START_MONTH;
    public static final ForgeConfigSpec.IntValue CAL_START_DAY;
    public static final ForgeConfigSpec.IntValue CAL_START_HOUR;
    public static final ForgeConfigSpec.IntValue CAL_START_MINUTE;
    public static final ForgeConfigSpec.IntValue CAL_DAYS_PER_REAL_DAY;
    public static final ForgeConfigSpec.IntValue CAL_DEFAULT_SPEED;
    public static final ForgeConfigSpec.BooleanValue CAL_ADVANCE_WHILE_OFFLINE;
    public static final ForgeConfigSpec.IntValue CAL_MAX_OFFLINE_ADVANCE_DAYS;
    public static final ForgeConfigSpec.BooleanValue CAL_ALLOW_BACKWARD_TIME_CHANGES;

    public static final ForgeConfigSpec.BooleanValue CAL_HUD_ENABLED;
    public static final ForgeConfigSpec.BooleanValue CAL_HUD_ALLOW_PLAYER_TOGGLE;
    public static final ForgeConfigSpec.DoubleValue CAL_HUD_SCALE;
    public static final ForgeConfigSpec.IntValue CAL_HUD_OFFSET_X;
    public static final ForgeConfigSpec.IntValue CAL_HUD_OFFSET_Y;

    public static final ForgeConfigSpec.DoubleValue CAL_SPEED_1_MULT;
    public static final ForgeConfigSpec.DoubleValue CAL_SPEED_2_MULT;
    public static final ForgeConfigSpec.DoubleValue CAL_SPEED_3_MULT;
    public static final ForgeConfigSpec.DoubleValue CAL_SPEED_4_MULT;
    public static final ForgeConfigSpec.DoubleValue CAL_SPEED_5_MULT;

    public static final ForgeConfigSpec.BooleanValue CHRONICLE_ENABLED;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_RECORD_POLITICAL;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_RECORD_WAR;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_RECORD_DIPLOMACY;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_RECORD_ELECTION;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_RECORD_LEGISLATION;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_RECORD_INDUSTRY;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_ENABLE_MAJOR_EVENT_POPUP;
    public static final ForgeConfigSpec.BooleanValue CHRONICLE_DEFAULT_TOAST_ONLY;
    public static final ForgeConfigSpec.IntValue CHRONICLE_MAX_EVENTS_PER_PAGE;

    public static final ForgeConfigSpec.BooleanValue HIST_MAP_ENABLED;
    public static final ForgeConfigSpec.BooleanValue HIST_MAP_RECORD_CHANGES;
    public static final ForgeConfigSpec.IntValue HIST_MAP_CHECKPOINT_INTERVAL_DAYS;
    public static final ForgeConfigSpec.IntValue HIST_MAP_MAX_CHECKPOINTS;
    public static final ForgeConfigSpec.BooleanValue HIST_MAP_ALLOW_ALL_PLAYERS;

    public static final ForgeConfigSpec.BooleanValue SEC_REQUIRE_ADMIN_TIME_CONTROLS;
    public static final ForgeConfigSpec.BooleanValue SEC_REQUIRE_ADMIN_DATE_SET;
    public static final ForgeConfigSpec.BooleanValue SEC_REQUIRE_CONFIRM_BACKWARD_DATE;
    public static final ForgeConfigSpec.BooleanValue SEC_AUDIT_ADMIN_TIME_CHANGES;

    static {
        BUILDER.push("economy");
        ENABLE_GOLD_COSTS = BUILDER
                .comment("Require vanilla Gold Ingots for town creation, nation creation, and town chunk claims.")
                .define("enableGoldCosts", true);
        BUILDER.pop();

        BUILDER.push("town");
        TOWN_CREATION_GOLD_COST = BUILDER
                .comment("Vanilla Gold Ingots required to found a town (includes the free initial town chunk).")
                .defineInRange("creationGoldCost", 2, 0, Integer.MAX_VALUE);
        BUILDER.pop();

        BUILDER.push("nation");
        NATION_CREATION_GOLD_COST = BUILDER
                .comment("Vanilla Gold Ingots required to found a nation.")
                .defineInRange("creationGoldCost", 128, 0, Integer.MAX_VALUE);
        BUILDER.pop();

        BUILDER.push("claims");
        CLAIM_GOLD_COST = BUILDER
                .comment("Flat vanilla Gold Ingots required for each additional town chunk claim.")
                .defineInRange("claimGoldCost", 1, 0, Integer.MAX_VALUE);
        REFUND_ON_UNCLAIM = BUILDER
                .comment("Whether unclaiming a paid town chunk refunds Gold Ingots.")
                .define("refundOnUnclaim", false);
        GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC = BUILDER
                .comment("Automatically expand a town mayor's OPAC claim capacity by their town's level-based claim limit so City/Metropolis towns are not capped at OPAC's default 500-chunk personal limit. Personal (non-town) OPAC claims stay capped at OPAC's base limit.")
                .define("grantTownClaimCapacityInOpac", true);

        BUILDER.push("levelLimits");
        CLAIM_LIMIT_LEVEL_1 = BUILDER
                .comment("Maximum linked OPAC chunks for a Level 1 town (Settlement / Yerleşim).")
                .defineInRange("level1Settlement", DEFAULT_CLAIM_LIMIT_LEVEL_1, 0, Integer.MAX_VALUE);
        CLAIM_LIMIT_LEVEL_2 = BUILDER
                .comment("Maximum linked OPAC chunks for a Level 2 town (Village / Köy).")
                .defineInRange("level2Village", DEFAULT_CLAIM_LIMIT_LEVEL_2, 0, Integer.MAX_VALUE);
        CLAIM_LIMIT_LEVEL_3 = BUILDER
                .comment("Maximum linked OPAC chunks for a Level 3 town (Town / Kasaba).")
                .defineInRange("level3Town", DEFAULT_CLAIM_LIMIT_LEVEL_3, 0, Integer.MAX_VALUE);
        CLAIM_LIMIT_LEVEL_4 = BUILDER
                .comment("Maximum linked OPAC chunks for a Level 4 town (City / Şehir).")
                .defineInRange("level4City", DEFAULT_CLAIM_LIMIT_LEVEL_4, 0, Integer.MAX_VALUE);
        CLAIM_LIMIT_LEVEL_5 = BUILDER
                .comment("Maximum linked OPAC chunks for a Level 5 town (Metropolis / Metropol). Ensure OPAC maxPlayerClaims is at least this high for mayors to use the full limit.")
                .defineInRange("level5Metropolis", DEFAULT_CLAIM_LIMIT_LEVEL_5, 0, Integer.MAX_VALUE);
        BUILDER.pop();
        BUILDER.pop();

        BUILDER.push("politicalMap");
        MAP_ENABLED = BUILDER.comment("Enable the interactive Political World Map system.")
                .define("enabled", true);
        DEFAULT_MAP_MODE = BUILDER.comment("Initial map layer mode when opened by a player.")
                .defineEnum("defaultMapMode", MapMode.POLITICAL);
        SHOW_NATION_BORDERS = BUILDER.define("showNationBorders", true);
        SHOW_TOWN_BORDERS = BUILDER.define("showTownBorders", true);
        SHOW_TOWN_NAMES = BUILDER.define("showTownNames", true);
        SHOW_NATION_NAMES = BUILDER.define("showNationNames", true);
        ENABLE_TOWN_INFO_POPUP = BUILDER.define("enableTownInfoPopup", true);
        ENABLE_MAP_SEARCH = BUILDER.define("enableSearch", true);
        LOCK_CAMERA_TO_BOUNDS = BUILDER.comment("Lock Political World Map camera zoom and panning strictly inside the configured Earth map bounds.")
                .define("lockCameraToBounds", true);
        BUILDER.pop();

        BUILDER.push("earthMap");
        EARTH_SCALE = BUILDER.comment("Nominal cartographic scale of the Earth map (e.g. 500 for 1:500).")
                .defineInRange("scale", 500, 1, 100000);
        EARTH_DIMENSION = BUILDER.comment("Dimension rendered by the Political World Map.")
                .define("dimension", "minecraft:overworld");
        REQUIRE_MAP_CALIBRATION = BUILDER.comment("Require calibration.json verification before showing geographic degree readouts.")
                .define("requireMapCalibration", true);
        ENFORCE_WORLD_BOUNDS = BUILDER.comment("Prevent players, vehicles, teleports, and chunk claims from crossing outside the configured rectangular Earth map bounds in-game.")
                .define("enforceWorldBounds", true);
        EARTH_MIN_BLOCK_X = BUILDER.comment("Western block boundary (MOTFE 1:500 default: -36864).")
                .defineInRange("minBlockX", -36864, -30000000, 30000000);
        EARTH_MAX_BLOCK_X = BUILDER.comment("Eastern block boundary (MOTFE 1:500 default: 36863).")
                .defineInRange("maxBlockX", 36863, -30000000, 30000000);
        EARTH_MIN_BLOCK_Z = BUILDER.comment("Northern block boundary (MOTFE 1:500 default: -18432).")
                .defineInRange("minBlockZ", -18432, -30000000, 30000000);
        EARTH_MAX_BLOCK_Z = BUILDER.comment("Southern block boundary (MOTFE 1:500 default: 18431).")
                .defineInRange("maxBlockZ", 18431, -30000000, 30000000);
        EARTH_ORIGIN_BLOCK_X = BUILDER.comment("Block X corresponding to 0 deg Longitude.")
                .defineInRange("originBlockX", 0, -30000000, 30000000);
        EARTH_ORIGIN_BLOCK_Z = BUILDER.comment("Block Z corresponding to 0 deg Latitude.")
                .defineInRange("originBlockZ", 0, -30000000, 30000000);
        EARTH_BLOCKS_PER_DEGREE = BUILDER.comment("Blocks per geographic degree (MOTFE 1:500 equirectangular: 73728 / 360 = 204.8).")
                .defineInRange("blocksPerDegree", 204.8D, 0.01D, 100000.0D);
        MAP_TILE_DIRECTORY = BUILDER.comment("Directory containing pre-generated map terrain tiles (absolute path or relative to server root).")
                .define("tileDirectory", "D:/HeartsOfSteel/MapTiles");
        BUILDER.pop();

        BUILDER.push("mapPerformance");
        ENABLE_TILE_CACHE = BUILDER.define("enableTileCache", true);
        ENABLE_REGION_BASED_SYNC = BUILDER.define("enableRegionBasedSync", true);
        ENABLE_CLAIM_DELTA_UPDATES = BUILDER.define("enableClaimDeltaUpdates", true);
        MAX_VISIBLE_LABELS = BUILDER.defineInRange("maxVisibleLabels", 150, 10, 2000);
        MAX_CACHED_TILES = BUILDER.defineInRange("maxCachedTiles", 256, 32, 4096);
        BUILDER.pop();

        BUILDER.push("war");
        WAR_ENABLED = BUILDER.comment("Master switch for the Historical Nations Flag War & Territorial Conquest system.")
                .define("enabled", true);
        WAR_PREPARATION_HOURS = BUILDER.comment("Preparation countdown in hours after /war declare before chunk capture is allowed.")
                .defineInRange("preparationHours", 24, 0, 720);
        WAR_TRUCE_HOURS = BUILDER.comment("Default truce duration in hours enforced after a peace treaty concludes a war.")
                .defineInRange("truceHours", 48, 0, 720);
        WAR_ALLOW_INDEPENDENT_TOWNS = BUILDER.comment("Allow declaring war against towns that do not belong to any nation.")
                .define("allowIndependentTownWars", false);

        BUILDER.push("capture");
        WAR_CAPTURE_TIME_SECONDS = BUILDER.comment("Seconds required to hold a War Capture Flag to occupy an enemy chunk.")
                .defineInRange("captureTimeSeconds", 300, 5, 7200);
        WAR_FLAG_ITEM = BUILDER.comment("Primary vanilla fence block item used to place a War Capture Flag.")
                .define("flagItem", "minecraft:oak_fence");
        WAR_ALLOWED_FLAG_ITEMS = BUILDER.comment("Additional fence block registry IDs allowed to initiate a War Capture Flag.")
                .defineListAllowEmpty("allowedFlagItems", java.util.List.of("minecraft:oak_fence"),
                        v -> v instanceof String s && s.contains(":"));
        WAR_REQUIRE_SKY_ACCESS = BUILDER.comment("Require unobstructed vertical sky access above a War Capture Flag (prevents indoor/underground/underwater flags).")
                .define("requireSkyAccess", true);
        WAR_REQUIRE_ATTACKER_NEARBY = BUILDER.comment("Require at least one attacking citizen within attackerPresenceRadius for the capture timer to advance.")
                .define("requireAttackerNearby", true);
        WAR_ATTACKER_PRESENCE_RADIUS = BUILDER.comment("Horizontal/3D radius in blocks around the flag within which an attacker must remain.")
                .defineInRange("attackerPresenceRadius", 32, 4, 128);
        WAR_ABANDON_CANCEL_SECONDS = BUILDER.comment("Seconds an unattended capture flag stays paused before automatically cancelling (0 disables auto-cancel).")
                .defineInRange("abandonCancelSeconds", 180, 0, 3600);
        WAR_FLAG_NO_BUILD_RADIUS = BUILDER.comment("Horizontal block radius around an active flag where building/buckets are blocked to prevent entombing.")
                .defineInRange("flagNoBuildRadius", 3, 1, 8);
        WAR_MAX_ACTIVE_FLAGS_PER_PLAYER = BUILDER.comment("Maximum simultaneous active capture flags placed by a single player.")
                .defineInRange("maxActiveFlagsPerPlayer", 2, 1, 32);
        WAR_MAX_ACTIVE_FLAGS_PER_NATION = BUILDER.comment("Maximum simultaneous active capture flags across an entire attacking nation.")
                .defineInRange("maxActiveFlagsPerNation", 10, 1, 128);
        WAR_BORDER_ONLY = BUILDER.comment("Require chunk attacks to advance strictly along enemy borders / occupied frontline / frontier staging.")
                .define("borderOnly", true);
        WAR_ALLOW_DIAGONAL_ADVANCE = BUILDER.comment("Allow diagonal corner-touching chunks to count as valid frontline adjacency.")
                .define("allowDiagonalAdvance", false);
        WAR_FRONTIER_STAGING_DISTANCE_CHUNKS = BUILDER.comment("Maximum unclaimed wilderness chunks across which a frontline chunk can stage an initial border attack.")
                .defineInRange("frontierStagingDistanceChunks", 3, 0, 16);
        BUILDER.pop();

        BUILDER.push("protection");
        WAR_PROTECT_BUILDINGS = BUILDER.comment("Preserve OPAC and municipal building protections in enemy cities during war.")
                .define("protectBuildings", true);
        WAR_ALLOW_BLOCK_DESTRUCTION = BUILDER.comment("Allow attackers to destroy general city blocks outside War Capture Flags.")
                .define("allowGeneralBlockDestruction", false);
        WAR_ALLOW_CHEST_LOOTING = BUILDER.comment("Allow attackers to open enemy containers/chests in claimed or occupied chunks.")
                .define("allowChestLooting", false);
        WAR_PAUSE_WHEN_WINDOW_CLOSED = BUILDER.comment("Pause active capture timers and block new flags outside scheduled war hours.")
                .define("pauseWhenWarWindowClosed", true);
        WAR_REQUIRE_ONLINE_DEFENDERS_TO_START = BUILDER.comment("Require at least one online defender (or recent logout within grace period) to start a new flag.")
                .define("requireOnlineDefendersToStart", true);
        WAR_DEFENDER_LOGOUT_GRACE_SECONDS = BUILDER.comment("Grace window in seconds after the last defender logs out during which attackers can still press the frontline.")
                .defineInRange("defenderLogoutGraceSeconds", 300, 0, 3600);
        WAR_SPAWN_PROTECTION_RADIUS_CHUNKS = BUILDER.comment("Chunk radius around world spawn where war capture flags are forbidden.")
                .defineInRange("spawnProtectionRadiusChunks", 2, 0, 64);
        BUILDER.pop();

        BUILDER.push("schedule");
        WAR_SCHEDULE_ENABLED = BUILDER.comment("Enforce scheduled weekly war time windows.")
                .define("scheduleEnabled", true);
        WAR_TIMEZONE = BUILDER.comment("IANA timezone ID used to evaluate war windows (default: Europe/Istanbul).")
                .define("timezone", "Europe/Istanbul");
        WAR_MONDAY = BUILDER.define("monday", "");
        WAR_TUESDAY = BUILDER.define("tuesday", "");
        WAR_WEDNESDAY = BUILDER.define("wednesday", "");
        WAR_THURSDAY = BUILDER.define("thursday", "");
        WAR_FRIDAY = BUILDER.define("friday", "");
        WAR_SATURDAY = BUILDER.comment("Time ranges HH:mm-HH:mm (comma-separated if multiple). Default: 18:00-23:00.")
                .define("saturday", "18:00-23:00");
        WAR_SUNDAY = BUILDER.comment("Time ranges HH:mm-HH:mm (comma-separated if multiple). Default: 18:00-23:00.")
                .define("sunday", "18:00-23:00");
        BUILDER.pop();

        BUILDER.push("occupation");
        WAR_REQUIRE_PEACE_TREATY_FOR_ANNEXATION = BUILDER.comment("Require a mutually approved Peace Treaty to permanently annex occupied chunks.")
                .define("requirePeaceTreatyForAnnexation", true);
        WAR_ENABLE_OCCUPATION_OVERLAY = BUILDER.comment("Render occupied chunks and active capture flags on the Political World Map.")
                .define("enableOccupationOverlay", true);
        BUILDER.pop();

        BUILDER.pop();

        BUILDER.push("shops");
        SHOPS_ENABLED = BUILDER.comment("Master switch for Player Chest Shops & Market Economy.")
                .define("enabled", true);
        SHOPS_REQUIRE_SHOP_PLOT = BUILDER.comment("Require shops to be built exclusively inside SHOP plots or SHOP 3D quarters.")
                .define("requireShopPlot", true);
        SHOPS_DEFAULT_CURRENCY = BUILDER.comment("Default currency code for newly created shops (GOLD or a registered national currency code such as TRY).")
                .define("defaultCurrency", "GOLD");
        SHOPS_ALLOW_PHYSICAL_GOLD = BUILDER.comment("Allow shops priced in physical vanilla Gold Ingots (minecraft:gold_ingot).")
                .define("allowPhysicalGold", true);
        SHOPS_ALLOW_NATIONAL_CURRENCIES = BUILDER.comment("Allow shops priced in registered HNC national currencies.")
                .define("allowNationalCurrencies", true);
        SHOPS_ALLOW_DOUBLE_CHESTS = BUILDER.comment("Support double chests as a single unified player shop.")
                .define("allowDoubleChests", true);
        SHOPS_ALLOW_BUY_SHOPS = BUILDER.comment("Allow BUY shops that purchase items from visiting players.")
                .define("allowBuyShops", true);
        SHOPS_ALLOW_SELL_SHOPS = BUILDER.comment("Allow SELL shops that sell stocked items to visiting players.")
                .define("allowSellShops", true);
        SHOPS_ALLOW_OFFLINE_TRADING = BUILDER.comment("Allow visitors to buy from and sell to shops while the shop owner is offline.")
                .define("allowOfflineTrading", true);
        SHOPS_MAX_PER_PLAYER = BUILDER.comment("Maximum active/registered chest shops owned by a single player.")
                .defineInRange("maxShopsPerPlayer", 50, 1, 10000);
        SHOPS_MAX_STAFF_PER_SHOP = BUILDER.comment("Maximum staff members assigned to a single shop.")
                .defineInRange("maxStaffPerShop", 10, 0, 100);
        SHOPS_MAX_BULK_AMOUNT = BUILDER.comment("Maximum items per single package (/qs size).")
                .defineInRange("maxBulkAmount", 64, 1, 576);
        SHOPS_CREATION_TIMEOUT_SECONDS = BUILDER.comment("Timeout in seconds for chat-based shop creation price input.")
                .defineInRange("creationTimeoutSeconds", 45, 10, 300);

        BUILDER.push("visuals");
        SHOPS_SHOW_SIGNS = BUILDER.comment("Automatically place and update status-colored physical signs on chest shops.")
                .define("showShopSigns", true);
        SHOPS_SHOW_FLOATING_ITEMS = BUILDER.comment("Render a rotating 3D preview of the product floating above nearby shop chests.")
                .define("showFloatingItems", true);
        SHOPS_FLOATING_ITEM_DISTANCE = BUILDER.comment("Maximum client render distance in blocks for floating 3D shop items.")
                .defineInRange("floatingItemRenderDistance", 24, 4, 96);
        SHOPS_LOW_STOCK_PACKAGES = BUILDER.comment("Remaining package threshold at or below which shop signs turn yellow (low stock).")
                .defineInRange("lowStockThresholdPackages", 2, 1, 32);
        BUILDER.pop();

        BUILDER.push("economy");
        SHOPS_ENABLE_TOWN_SALES_TAX = BUILDER.comment("Allow mayors to configure a municipal sales tax (/t shop tax) on national-currency shop sales.")
                .define("enableTownSalesTax", true);
        SHOPS_DEFAULT_TOWN_SALES_TAX = BUILDER.comment("Default municipal shop sales tax percentage for towns.")
                .defineInRange("defaultTownSalesTax", 0, 0, 50);
        SHOPS_MAX_TOWN_SALES_TAX = BUILDER.comment("Maximum municipal shop sales tax percentage a mayor may set.")
                .defineInRange("maxTownSalesTax", 15, 0, 50);
        SHOPS_APPLY_EXISTING_EMBARGOES = BUILDER.comment("Block shop transactions between citizens of nations with active HNC trade embargoes.")
                .define("applyExistingEmbargoes", true);
        SHOPS_APPLY_EXISTING_TARIFFS = BUILDER.comment("Apply existing HNC national import tariffs on cross-border national-currency shop trades.")
                .define("applyExistingTariffs", true);
        BUILDER.pop();

        BUILDER.push("war");
        SHOPS_BLOCK_ENEMY_TRADE = BUILDER.comment("Block shop transactions between citizens of opposing belligerents during any ongoing war.")
                .define("blockEnemyTrade", true);
        SHOPS_DISABLE_OCCUPIED_SHOPS = BUILDER.comment("Temporarily disable shops located inside enemy-occupied chunks while preserving ownership, stock, and earnings.")
                .define("disableOccupiedShops", true);
        BUILDER.pop();

        BUILDER.push("security");
        SHOPS_PROTECT_CHESTS = BUILDER.comment("Protect shop chests against unauthorized opening, breaking, explosions, and pistons.")
                .define("protectShopChests", true);
        SHOPS_PROTECT_SIGNS = BUILDER.comment("Protect shop signs against manual text editing, waxing, breaking, explosions, and pistons.")
                .define("protectShopSigns", true);
        SHOPS_ALLOW_UNVERIFIED_AUTOMATION = BUILDER.comment("Allow unverified automation (such as external modded item pipes) to insert items into shop chests. Item extraction is always blocked.")
                .define("allowUnverifiedAutomation", false);
        SHOPS_REQUIRE_NEARBY_CUSTOMER = BUILDER.comment("Require the customer to be physically near the shop chest in the same loaded level to trade.")
                .define("requireNearbyCustomer", true);
        SHOPS_MAX_CUSTOMER_DISTANCE = BUILDER.comment("Maximum distance in blocks between customer and shop chest.")
                .defineInRange("maxCustomerDistance", 8.0D, 2.0D, 16.0D);
        BUILDER.pop();

        BUILDER.pop();

        BUILDER.push("createIntegration");
        CREATE_INTEGRATION_ENABLED = BUILDER.comment("Master switch for Create 6.0.8 industrial integration & protections.")
                .define("enabled", true);
        CREATE_REQUIRE_INDUSTRIAL_PLOT_FOR_HEAVY_MACHINES = BUILDER
                .comment("Require heavy Create production machines to be placed and operated inside INDUSTRIAL plots or quarters.")
                .define("requireIndustrialPlotForHeavyMachines", true);
        CREATE_ALLOW_AGRICULTURAL_ON_FARM_PLOTS = BUILDER
                .comment("Allow agricultural Create machines (Harvester, Plough, agricultural Deployer) on FARM plots/quarters in addition to INDUSTRIAL areas.")
                .define("allowAgriculturalMachinesOnFarmPlots", true);
        CREATE_ALLOW_DOMESTIC_MECHANISMS = BUILDER
                .comment("Allow domestic mechanisms (shafts, cogwheels, belts, elevators, doors, railways) outside industrial plots subject to parcel permissions.")
                .define("allowDomesticMechanisms", true);
        CREATE_PROTECT_MOVING_CONTRAPTIONS = BUILDER.define("protectMovingContraptions", true);
        CREATE_PROTECT_DEPLOYERS = BUILDER.define("protectDeployers", true);
        CREATE_PROTECT_MECHANICAL_DRILLS = BUILDER.define("protectMechanicalDrills", true);
        CREATE_PROTECT_MECHANICAL_SAWS = BUILDER.define("protectMechanicalSaws", true);
        CREATE_PROTECT_HARVESTERS = BUILDER.define("protectHarvesters", true);
        CREATE_PROTECT_SCHEMATICANNON = BUILDER.define("protectSchematicannon", true);
        CREATE_PROTECT_ITEM_TRANSFERS = BUILDER.define("protectItemTransfers", true);
        CREATE_PROTECT_FLUID_TRANSFERS = BUILDER.define("protectFluidTransfers", true);
        CREATE_HEAVY_INDUSTRIAL_MACHINES = BUILDER
                .comment("Block registry IDs requiring INDUSTRIAL plot/quarter placement and operation.")
                .defineListAllowEmpty("heavyIndustrialMachines", java.util.List.of(
                        "create:mechanical_press",
                        "create:mechanical_mixer",
                        "create:crushing_wheel",
                        "create:crushing_wheel_controller",
                        "create:mechanical_crafter",
                        "create:mechanical_saw",
                        "create:steam_engine",
                        "create:powered_shaft",
                        "create:millstone",
                        "create:basin",
                        "create:blaze_burner",
                        "create:lit_blaze_burner",
                        "create:spout",
                        "create:item_drain",
                        "create:encased_fan",
                        "create:mechanical_drill",
                        "create:mechanical_arm",
                        "create:hose_pulley"
                ), v -> v instanceof String s && s.contains(":"));
        CREATE_AGRICULTURAL_MACHINES = BUILDER
                .comment("Block registry IDs allowed in both INDUSTRIAL and FARM plots/quarters.")
                .defineListAllowEmpty("agriculturalMachines", java.util.List.of(
                        "create:mechanical_harvester",
                        "create:mechanical_plough",
                        "create:deployer"
                ), v -> v instanceof String s && s.contains(":"));
        CREATE_DOMESTIC_MECHANISMS = BUILDER
                .comment("Explicitly whitelisted domestic mechanisms (all other non-heavy Create blocks also follow domestic rules when allowDomesticMechanisms = true).")
                .defineListAllowEmpty("domesticMechanisms", java.util.List.of(
                        "create:shaft",
                        "create:cogwheel",
                        "create:large_cogwheel",
                        "create:gearbox",
                        "create:belt",
                        "create:hand_crank",
                        "create:elevator_pulley",
                        "create:track",
                        "create:track_station",
                        "create:track_signal",
                        "create:track_observer"
                ), v -> v instanceof String s && s.contains(":"));
        BUILDER.pop();

        BUILDER.push("industry");

        BUILDER.push("factories");
        INDUSTRY_FACTORIES_ENABLED = BUILDER.define("enabled", true);
        INDUSTRY_ALLOW_PRIVATE_FACTORIES = BUILDER.define("allowPrivateFactories", true);
        INDUSTRY_ALLOW_MUNICIPAL_FACTORIES = BUILDER.define("allowMunicipalFactories", true);
        INDUSTRY_ALLOW_STATE_FACTORIES = BUILDER.define("allowStateFactories", true);
        INDUSTRY_REQUIRE_INDUSTRIAL_PLOT = BUILDER.define("requireIndustrialPlot", true);
        INDUSTRY_REQUIRE_ADMIN_APPROVAL = BUILDER
                .comment("Create machines on industrial land get no power until an admin approves the factory (/factory request).")
                .define("requireAdminApproval", true);
        INDUSTRY_MAX_FACTORIES_SERVER = BUILDER.comment("0 disables global cap.")
                .defineInRange("maxFactoriesServer", 0, 0, 100000);
        INDUSTRY_MAX_FACTORIES_PER_TOWN = BUILDER.comment("0 disables per-town cap.")
                .defineInRange("maxFactoriesPerTown", 64, 0, 10000);
        BUILDER.pop();

        BUILDER.push("employment");
        INDUSTRY_EMPLOYMENT_ENABLED = BUILDER.define("enabled", true);
        INDUSTRY_ENABLE_AUTOMATIC_SALARIES = BUILDER
                .comment("Enable scheduled automatic worker salary payouts from authorized accounts/reserves (disabled by default).")
                .define("enableAutomaticSalaries", false);
        INDUSTRY_MAX_EMPLOYEES_PER_FACTORY = BUILDER.comment("0 disables employee cap per factory.")
                .defineInRange("maxEmployeesPerFactory", 32, 0, 1000);
        INDUSTRY_INVITE_TIMEOUT_SECONDS = BUILDER.defineInRange("inviteTimeoutSeconds", 300, 30, 86400);
        BUILDER.pop();

        BUILDER.push("statistics");
        INDUSTRY_ENABLE_MACHINE_TRACKING = BUILDER.define("enableMachineTracking", true);
        INDUSTRY_ENABLE_PRODUCTION_TRACKING = BUILDER.define("enableProductionTracking", true);
        INDUSTRY_ACTIVE_FACTORY_WINDOW_HOURS = BUILDER
                .comment("Hours within which verified recipe completion classifies a factory as Active.")
                .defineInRange("activeFactoryWindowHours", 24, 1, 720);
        INDUSTRY_PRODUCTION_HISTORY_DAYS = BUILDER
                .comment("Days to retain aggregated production buckets before automatic pruning.")
                .defineInRange("productionHistoryDays", 30, 1, 365);
        INDUSTRY_ENABLE_RANKINGS = BUILDER.define("enableIndustrialRankings", true);
        INDUSTRY_DAILY_RECIPE_DIMINISHING_THRESHOLD = BUILDER
                .comment("Daily output threshold per single recipe ID before logarithmic diminishing returns apply to Industrial Power.")
                .defineInRange("dailyRecipeDiminishingThreshold", 512, 16, 1000000);
        BUILDER.pop();

        BUILDER.push("map");
        INDUSTRY_MAP_ENABLED = BUILDER.define("enableIndustrialLayer", true);
        INDUSTRY_MAP_SHOW_PLOTS = BUILDER.define("showIndustrialPlots", true);
        INDUSTRY_MAP_SHOW_FACTORIES = BUILDER.define("showFactories", true);
        INDUSTRY_MAP_SHOW_STATUS = BUILDER.define("showFactoryStatus", true);
        INDUSTRY_MAP_SHOW_PRIVATE_PRODUCTION_DETAILS = BUILDER.define("showPrivateProductionDetails", false);
        BUILDER.pop();

        BUILDER.push("war");
        INDUSTRY_WAR_PROTECT_DURING_OCCUPATION = BUILDER.define("protectFactoriesDuringOccupation", true);
        INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES = BUILDER.define("suspendOccupiedFactories", false);
        INDUSTRY_WAR_RESTRICT_ENEMY_INFO = BUILDER.define("restrictEnemyIndustrialInformation", true);
        BUILDER.pop();

        BUILDER.push("performance");
        INDUSTRY_PERF_ENABLE_MACHINE_LIMITS = BUILDER.define("enableMachineLimits", false);
        INDUSTRY_PERF_MAX_MACHINES_PER_PLAYER = BUILDER.defineInRange("maxMachinesPerPlayer", 512, 1, 100000);
        INDUSTRY_PERF_MAX_MACHINES_PER_PLOT = BUILDER.defineInRange("maxMachinesPerPlot", 256, 1, 100000);
        INDUSTRY_PERF_MAX_MACHINES_PER_FACTORY = BUILDER.defineInRange("maxMachinesPerFactory", 1024, 1, 100000);
        INDUSTRY_PERF_ENABLE_CONTRAPTION_LIMITS = BUILDER.define("enableContraptionLimits", false);
        INDUSTRY_PERF_MAX_CONTRAPTIONS_PER_TOWN = BUILDER.defineInRange("maxActiveContraptionsPerTown", 32, 1, 10000);
        INDUSTRY_PERF_PERMISSION_CACHE_TICKS = BUILDER.defineInRange("permissionCacheTicks", 40, 1, 600);
        INDUSTRY_PERF_CHUNK_SCAN_BATCH_PER_TICK = BUILDER.defineInRange("chunkScanBatchPerTick", 4, 1, 64);
        BUILDER.pop();

        BUILDER.pop();

        // v13.0.1 Classic Towny Territory & Border Notifications
        BUILDER.push("territoryNotifications");
        NOTIFY_ENABLED = BUILDER.comment("Enable classic Towny-style territory, border, plot, and quarter notifications.")
                .define("enabled", true);
        NOTIFY_STRICT_TOWNY_MODE = BUILDER.comment("Strict upstream Towny defaults preset: hides [Residential], hides [Occupied], uses upstream title templates, and disables border titles.")
                .define("strictTownyMode", false);
        NOTIFY_SHOW_BORDER_TITLES = BUILDER.comment("Show vanilla Minecraft Title/Subtitle when crossing into a town (enabled by default for Hearts of Steel).")
                .define("showBorderTitles", true);
        NOTIFY_SHOW_WILDERNESS_TITLES = BUILDER.comment("Show vanilla Minecraft Title/Subtitle when leaving a town into wilderness.")
                .define("showWildernessTitles", true);
        NOTIFY_SHOW_PLOT_NOTIFICATIONS = BUILDER.comment("Show classic Towny plot name, owner, type, sale, homeblock, and group notifications.")
                .define("showPlotNotifications", true);
        NOTIFY_SHOW_QUARTER_NOTIFICATIONS = BUILDER.comment("Show Towny-style 3D Quarter notifications (also respects quarterEntryMessages).")
                .define("showQuarterNotifications", true);
        NOTIFY_SHOW_RESIDENTIAL_TYPE = BUILDER.comment("Explicitly display [Residential] on residential plots (true for Hearts of Steel; upstream Towny suppresses it).")
                .define("showResidentialType", true);
        NOTIFY_SHOW_OCCUPATION_STATUS = BUILDER.comment("Show optional [Occupied] tag on war-occupied chunks without altering legal town ownership.")
                .define("showOccupationStatus", true);
        NOTIFY_SHOW_PVP_STATUS = BUILDER.comment("Show (PvP) / (No PvP) tag when crossing into/out of PvP arenas.")
                .define("showPvpStatus", true);
        NOTIFY_DISPLAY_MODE = BUILDER.comment("Where chunk/plot notifications appear: ACTION_BAR, CHAT, BOSSBAR, or NONE.")
                .defineEnum("displayMode", NotificationDisplayMode.ACTION_BAR);
        NOTIFY_ACTION_BAR_DURATION_SECONDS = BUILDER.comment("Duration in seconds for action bar or bossbar territory notifications (Towny default: 15).")
                .defineInRange("actionBarDurationSeconds", 15, 1, 120);
        NOTIFY_BOSSBAR_COLOR = BUILDER.comment("BossBar color when displayMode = BOSSBAR (blue, green, pink, purple, red, white, yellow).")
                .define("bossBarColor", "white");
        NOTIFY_BOSSBAR_OVERLAY = BUILDER.comment("BossBar overlay when displayMode = BOSSBAR (progress, notched_6, notched_10, notched_12, notched_20).")
                .define("bossBarOverlay", "progress");
        NOTIFY_BOSSBAR_PROGRESS = BUILDER.comment("BossBar fill progress between 0.0 and 1.0.")
                .defineInRange("bossBarProgress", 0.0D, 0.0D, 1.0D);

        BUILDER.push("titles");
        NOTIFY_TITLE_TOWN = BUILDER.comment("Title shown when entering a town. Supports Towny placeholders: {townname}, {town_motd}, {town_residents}, {town_residents_online}, {nationname}, {nationcapital}, {nation_motd}, {nation_residents}, {nation_residents_online}.")
                .define("townTitle", "&b{townname}");
        NOTIFY_SUBTITLE_TOWN = BUILDER.comment("Subtitle shown when entering a town.")
                .define("townSubtitle", "&6{nationname}");
        NOTIFY_TITLE_WILDERNESS = BUILDER.comment("Title shown when leaving a town into wilderness. Supports {wilderness} and {townname}.")
                .define("wildernessTitle", "");
        NOTIFY_SUBTITLE_WILDERNESS = BUILDER.comment("Subtitle shown when leaving a town into wilderness.")
                .define("wildernessSubtitle", "&2{wilderness}");
        NOTIFY_NATION_NAME_FORMAT = BUILDER.comment("Format for {nationname} placeholder (%s = nation name).")
                .define("nationNameFormat", "Nation of %s");
        NOTIFY_NATION_CAPITAL_FORMAT = BUILDER.comment("Format for {nationcapital} placeholder (%n = nation name, %t = town name).")
                .define("nationCapitalFormat", "Capital City of %n");
        NOTIFY_INDEPENDENT_TOWN_FORMAT = BUILDER.comment("Subtitle text used for {nationname} when a town has no nation (empty omits subtitle).")
                .define("independentTownFormat", "");
        NOTIFY_USE_CAPITAL_SUBTITLE_FOR_CAPITALS = BUILDER.comment("When true and townSubtitle uses {nationname}, automatically substitute nationCapitalFormat for nation capitals.")
                .define("useCapitalSubtitleForCapitals", true);
        NOTIFY_TITLE_FADE_IN_TICKS = BUILDER.defineInRange("fadeInTicks", 10, 0, 200);
        NOTIFY_TITLE_DURATION_TICKS = BUILDER.comment("Duration in ticks the border title stays visible (Minecraft & Towny default: 70 ticks = 3.5s).")
                .defineInRange("durationTicks", 70, 1, 600);
        NOTIFY_TITLE_FADE_OUT_TICKS = BUILDER.defineInRange("fadeOutTicks", 20, 0, 200);
        BUILDER.pop();

        BUILDER.push("format");
        NOTIFY_FMT_WRAPPER = BUILDER.define("format", "&6 ~ %s");
        NOTIFY_FMT_SPLITTER = BUILDER.define("splitter", "&7 - ");
        NOTIFY_FMT_AREA_WILDERNESS = BUILDER.define("area_wilderness", "&2%s");
        NOTIFY_FMT_AREA_TOWN = BUILDER.define("area_town", "&6%s");
        NOTIFY_FMT_OWNER = BUILDER.define("owner", "&a%s");
        NOTIFY_FMT_NO_OWNER = BUILDER.define("no_owner", "&a%s");
        NOTIFY_FMT_PLOT_SPLITTER = BUILDER.define("plot_splitter", " ");
        NOTIFY_FMT_PLOT_WRAPPER = BUILDER.define("plot_format", "%s");
        NOTIFY_FMT_HOMEBLOCK = BUILDER.define("homeblock", "&b[Home]");
        NOTIFY_FMT_OUTPOSTBLOCK = BUILDER.define("outpostblock", "&b[Outpost]");
        NOTIFY_FMT_FOR_SALE_BY = BUILDER.define("forsaleby", "&e[For Sale by %s: %s]");
        NOTIFY_FMT_NOT_FOR_SALE = BUILDER.define("notforsale", "&e[Not For Sale]");
        NOTIFY_FMT_PLOT_TYPE = BUILDER.define("plot_type", "&6[%s]");
        NOTIFY_FMT_GROUP = BUILDER.define("group", "&f[%s]");
        NOTIFY_FMT_OCCUPIED = BUILDER.define("occupied", "&c[%s]");
        BUILDER.pop();

        BUILDER.pop();

        // v13.1.0 Historical Calendar, World Chronicle & Historical Map
        BUILDER.push("historicalCalendar");
        CAL_ENABLED = BUILDER.comment("Master switch for the server-authoritative Historical Calendar system.")
                .define("enabled", true);
        CAL_START_YEAR = BUILDER.comment("Initial historical year when a world initializes its calendar for the first time (default: 1936).")
                .defineInRange("startYear", 1936, 1, 9999);
        CAL_START_MONTH = BUILDER.defineInRange("startMonth", 1, 1, 12);
        CAL_START_DAY = BUILDER.defineInRange("startDay", 1, 1, 31);
        CAL_START_HOUR = BUILDER.defineInRange("startHour", 12, 0, 23);
        CAL_START_MINUTE = BUILDER.defineInRange("startMinute", 0, 0, 59);
        CAL_DAYS_PER_REAL_DAY = BUILDER.comment("Historical days elapsed per 1 real-world 24h day at normal speed (Speed 3 = 1.0x). Default: 7.")
                .defineInRange("historicalDaysPerRealDay", 7, 1, 3650);
        CAL_DEFAULT_SPEED = BUILDER.comment("Initial historical clock speed level (1=0.25x, 2=0.5x, 3=1.0x, 4=2.0x, 5=4.0x).")
                .defineInRange("defaultSpeed", 3, 1, 5);
        CAL_ADVANCE_WHILE_OFFLINE = BUILDER.comment("Whether historical time advances while the server is shut down (false = pauses cleanly on shutdown).")
                .define("advanceWhileOffline", false);
        CAL_MAX_OFFLINE_ADVANCE_DAYS = BUILDER.comment("Maximum historical days allowed to elapse during a single offline period when advanceWhileOffline = true (0 = unlimited).")
                .defineInRange("maxOfflineAdvanceDays", 0, 0, 36500);
        CAL_ALLOW_BACKWARD_TIME_CHANGES = BUILDER.comment("Allow administrators to set the historical calendar date backward (blocked by default to protect archive chronology).")
                .define("allowBackwardTimeChanges", false);

        BUILDER.push("hud");
        CAL_HUD_ENABLED = BUILDER.comment("Display the persistent Hearts of Iron IV upper-right historical date HUD.")
                .define("enabled", true);
        CAL_HUD_ALLOW_PLAYER_TOGGLE = BUILDER.comment("Allow players to hide or show the HOI4 Date HUD via /calendar togglehud.")
                .define("allowPlayerToggle", true);
        CAL_HUD_SCALE = BUILDER.comment("Base render scale multiplier for the HOI4 Date HUD.")
                .defineInRange("scale", 1.0D, 0.5D, 2.0D);
        CAL_HUD_OFFSET_X = BUILDER.comment("Horizontal pixel offset for the HOI4 Date HUD.")
                .defineInRange("offsetX", 0, -500, 500);
        CAL_HUD_OFFSET_Y = BUILDER.comment("Vertical pixel offset for the HOI4 Date HUD.")
                .defineInRange("offsetY", 0, -500, 500);
        BUILDER.pop();

        BUILDER.push("speeds");
        CAL_SPEED_1_MULT = BUILDER.defineInRange("speed1Multiplier", 0.25D, 0.01D, 100.0D);
        CAL_SPEED_2_MULT = BUILDER.defineInRange("speed2Multiplier", 0.50D, 0.01D, 100.0D);
        CAL_SPEED_3_MULT = BUILDER.defineInRange("speed3Multiplier", 1.00D, 0.01D, 100.0D);
        CAL_SPEED_4_MULT = BUILDER.defineInRange("speed4Multiplier", 2.00D, 0.01D, 100.0D);
        CAL_SPEED_5_MULT = BUILDER.defineInRange("speed5Multiplier", 4.00D, 0.01D, 100.0D);
        BUILDER.pop();

        BUILDER.pop();

        BUILDER.push("worldChronicle");
        CHRONICLE_ENABLED = BUILDER.comment("Enable automatic World Chronicle historical event recording and archive GUI.")
                .define("enabled", true);
        CHRONICLE_RECORD_POLITICAL = BUILDER.define("recordPoliticalEvents", true);
        CHRONICLE_RECORD_WAR = BUILDER.define("recordWarEvents", true);
        CHRONICLE_RECORD_DIPLOMACY = BUILDER.define("recordDiplomacyEvents", true);
        CHRONICLE_RECORD_ELECTION = BUILDER.define("recordElectionEvents", true);
        CHRONICLE_RECORD_LEGISLATION = BUILDER.define("recordLegislationEvents", true);
        CHRONICLE_RECORD_INDUSTRY = BUILDER.define("recordIndustryEvents", true);
        CHRONICLE_ENABLE_MAJOR_EVENT_POPUP = BUILDER.comment("Enable HOI4-style World News major event notifications.")
                .define("enableMajorEventPopup", true);
        CHRONICLE_DEFAULT_TOAST_ONLY = BUILDER.comment("Deliver major world news as a non-blocking toast by default (click/command opens full HOI4 newspaper window).")
                .define("defaultMajorEventToastOnly", true);
        CHRONICLE_MAX_EVENTS_PER_PAGE = BUILDER.defineInRange("maxEventsPerPage", 25, 5, 100);
        BUILDER.pop();

        BUILDER.push("historicalMap");
        HIST_MAP_ENABLED = BUILDER.comment("Enable the Historical Political Map timeline mode inside the Political World Map.")
                .define("enabled", true);
        HIST_MAP_RECORD_CHANGES = BUILDER.comment("Record incremental territorial border changes and periodic checkpoints for historical map reconstruction.")
                .define("recordTerritorialChanges", true);
        HIST_MAP_CHECKPOINT_INTERVAL_DAYS = BUILDER.comment("Historical days between periodic compressed territorial checkpoints.")
                .defineInRange("checkpointIntervalHistoricalDays", 30, 1, 3650);
        HIST_MAP_MAX_CHECKPOINTS = BUILDER.defineInRange("maxCheckpoints", 500, 10, 5000);
        HIST_MAP_ALLOW_ALL_PLAYERS = BUILDER.define("allowHistoricalMapForAllPlayers", true);
        BUILDER.pop();

        BUILDER.push("security");
        SEC_REQUIRE_ADMIN_TIME_CONTROLS = BUILDER.define("requireAdminForTimeControls", true);
        SEC_REQUIRE_ADMIN_DATE_SET = BUILDER.define("requireAdminForDateSet", true);
        SEC_REQUIRE_CONFIRM_BACKWARD_DATE = BUILDER.define("requireConfirmationForBackwardDate", true);
        SEC_AUDIT_ADMIN_TIME_CHANGES = BUILDER.define("auditAdminTimeChanges", true);
        BUILDER.pop();
    }

    public enum GeoNaming { MODERN, HISTORICAL }
    public static final ForgeConfigSpec.ConfigValue<String> GEO_DATA = BUILDER.define("geography.datasetPath","config/geography/cities500.zip");
    public static final ForgeConfigSpec.EnumValue<GeoNaming> GEO_NAMING = BUILDER.defineEnum("geography.namingMode",GeoNaming.MODERN);
    public static final ForgeConfigSpec.IntValue GEO_YEAR = BUILDER.defineInRange("geography.referenceYear",1936,1,9999);
    public static final ForgeConfigSpec.IntValue GEO_LABELS = BUILDER.defineInRange("geography.maxLabels",100,1,150);
    public static final ForgeConfigSpec.IntValue JUSTICE_MAX_MINUTES = BUILDER
            .comment("Longest sentence a mayor or deputy can give with /town jail, in minutes.")
            .defineInRange("justice.maxSentenceMinutes", 1440, 1, 525600);
    public static final ForgeConfigSpec.BooleanValue JUSTICE_OFFLINE_TIME = BUILDER
            .comment("Whether a sentence also runs while the prisoner is offline. When false, only time spent online in jail counts.")
            .define("justice.offlineTimeCounts", true);
    public static final ForgeConfigSpec.BooleanValue JUSTICE_OUTLAWS_IN_WAR = BUILDER
            .comment("Whether outlaws are still kept out while their side is in an active war against the town.",
                    "When true, a town can make itself unattackable by outlawing its enemies.")
            .define("justice.enforceOutlawsInActiveWar", false);
    public static final ForgeConfigSpec SPEC = BUILDER.build();

    public static ForgeConfigSpec.IntValue claimLimitOption(int level) {
        return switch (Math.max(1, Math.min(5, level))) {
            case 1 -> CLAIM_LIMIT_LEVEL_1;
            case 2 -> CLAIM_LIMIT_LEVEL_2;
            case 3 -> CLAIM_LIMIT_LEVEL_3;
            case 4 -> CLAIM_LIMIT_LEVEL_4;
            default -> CLAIM_LIMIT_LEVEL_5;
        };
    }

    public static int defaultClaimLimitForLevel(int level) {
        return switch (Math.max(1, Math.min(5, level))) {
            case 1 -> DEFAULT_CLAIM_LIMIT_LEVEL_1;
            case 2 -> DEFAULT_CLAIM_LIMIT_LEVEL_2;
            case 3 -> DEFAULT_CLAIM_LIMIT_LEVEL_3;
            case 4 -> DEFAULT_CLAIM_LIMIT_LEVEL_4;
            default -> DEFAULT_CLAIM_LIMIT_LEVEL_5;
        };
    }

    public static int claimLimitForLevel(int level) {
        int clamped = Math.max(1, Math.min(5, level));
        return SPEC.isLoaded() ? claimLimitOption(clamped).get() : defaultClaimLimitForLevel(clamped);
    }

    public static int maxTownClaimLimit() {
        int max = 0;
        for (int level = 1; level <= 5; level++) {
            max = Math.max(max, claimLimitForLevel(level));
        }
        return max;
    }

    private TerritoryConfig() {}
}
