package dev.zeorez.historicalnations.core;

import net.minecraftforge.common.ForgeConfigSpec;

public final class PoliticsConfig {
    private static final ForgeConfigSpec.Builder B = new ForgeConfigSpec.Builder();
    public static final ForgeConfigSpec.BooleanValue ENABLED = B.define("enabled", true);
    public static final ForgeConfigSpec.BooleanValue PARTIES = B.define("enablePoliticalParties", true);
    public static final ForgeConfigSpec.BooleanValue ELECTIONS = B.define("enableElections", true);
    public static final ForgeConfigSpec.BooleanValue LOCAL = B.define("enableTownElections", false);
    public static final ForgeConfigSpec.BooleanValue WAR = B.define("allowElectionsDuringWar", true);
    public static final ForgeConfigSpec.BooleanValue REFORMS = B.define("allowGovernmentReforms",true);
    public static final ForgeConfigSpec.BooleanValue APPROVAL = B.define("requireReformApproval",true);
    public static final ForgeConfigSpec.BooleanValue WAR_REFORM = B.define("allowReformsDuringWar", false);
    public static final ForgeConfigSpec.BooleanValue PARTY_IDEOLOGY = B.define("adoptWinningPartyIdeology", true);
    public static final ForgeConfigSpec.IntValue TERM = B.defineInRange("termLengthDays",14,1,365);
    public static final ForgeConfigSpec.IntValue NOMINATE = B.defineInRange("nominationDurationHours",24,1,720);
    public static final ForgeConfigSpec.IntValue VOTE = B.defineInRange("votingDurationHours",24,1,720);
    public static final ForgeConfigSpec.IntValue RUNOFF = B.defineInRange("runoffHours",12,1,720);
    public static final ForgeConfigSpec.IntValue RESIDENCE = B.defineInRange("minimumCitizenshipHours",48,0,8760);
    public static final ForgeConfigSpec.IntValue PLAY = B.defineInRange("minimumPlaytimeHours",0,0,10000);
    public static final ForgeConfigSpec.IntValue LIMIT = B.defineInRange("maxPartiesPerNation",20,1,100);
    public static final ForgeConfigSpec.IntValue INACTIVE = B.defineInRange("inactiveLeaderDays",30,1,3650);
    public static final ForgeConfigSpec.BooleanValue RUNOFF_ENABLED = B.define("enableRunoffElections",true);
    public static final ForgeConfigSpec.IntValue STATIONS=B.defineInRange("pollingStationsPerTown",5,1,128);

    // v13.0.0 Parliament, Constitution, Government, Legislation & Security Configuration
    public static final ForgeConfigSpec.BooleanValue PARLIAMENT_ENABLED;
    public static final ForgeConfigSpec.IntValue DEFAULT_SEAT_COUNT;
    public static final ForgeConfigSpec.IntValue MIN_SEAT_COUNT;
    public static final ForgeConfigSpec.IntValue MAX_SEAT_COUNT;
    public static final ForgeConfigSpec.IntValue PARLIAMENT_TERM_DAYS;
    public static final ForgeConfigSpec.IntValue DEFAULT_THRESHOLD_PERCENT;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_PHYSICAL_ATTENDANCE;

    public static final ForgeConfigSpec.IntValue BILL_VOTE_DURATION_HOURS;
    public static final ForgeConfigSpec.IntValue DEFAULT_QUORUM_PERCENT;
    public static final ForgeConfigSpec.IntValue CONSTITUTIONAL_MAJORITY_NUM;
    public static final ForgeConfigSpec.IntValue CONSTITUTIONAL_MAJORITY_DEN;
    public static final ForgeConfigSpec.IntValue VETO_WINDOW_HOURS;
    public static final ForgeConfigSpec.IntValue VETO_OVERRIDE_NUM;
    public static final ForgeConfigSpec.IntValue VETO_OVERRIDE_DEN;
    public static final ForgeConfigSpec.IntValue REFERENDUM_DURATION_HOURS;

    public static final ForgeConfigSpec.BooleanValue ALLOW_COALITIONS;
    public static final ForgeConfigSpec.IntValue NO_CONFIDENCE_THRESHOLD_PERCENT;
    public static final ForgeConfigSpec.IntValue NO_CONFIDENCE_COOLDOWN_HOURS;

    public static final ForgeConfigSpec.BooleanValue ALLOW_CONSTITUTION_AMENDMENTS;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_REFERENDUM_FOR_AMENDMENTS;

    public static final ForgeConfigSpec.IntValue MAX_ACTIVE_BILLS_PER_NATION;
    public static final ForgeConfigSpec.IntValue MAX_BILLS_PER_PLAYER_PER_DAY;
    public static final ForgeConfigSpec.BooleanValue ENABLE_ROLEPLAY_LAWS;

    public static final ForgeConfigSpec.BooleanValue ENABLE_ADMIN_AUDIT_LOG;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_PHYSICAL_BALLOT_FOR_REFERENDUMS;

    // v13.2.0 Political Identity & Party Visual Overhaul Configuration
    public static final ForgeConfigSpec.BooleanValue ENABLE_CUSTOM_PARTY_LOGOS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_CUSTOM_PARTY_COLORS;
    public static final ForgeConfigSpec.IntValue MAX_LOGO_UPLOAD_BYTES;
    public static final ForgeConfigSpec.IntValue MAX_SOURCE_IMAGE_WIDTH;
    public static final ForgeConfigSpec.IntValue MAX_SOURCE_IMAGE_HEIGHT;
    public static final ForgeConfigSpec.IntValue NORMALIZED_LOGO_SIZE;
    public static final ForgeConfigSpec.IntValue LOGO_UPLOAD_COOLDOWN_SECONDS;
    public static final ForgeConfigSpec.IntValue MAX_CONCURRENT_LOGO_UPLOADS;
    public static final ForgeConfigSpec.LongValue MAX_LOGO_STORAGE_BYTES;
    public static final ForgeConfigSpec.IntValue LOGO_UPLOAD_TIMEOUT_SECONDS;
    public static final ForgeConfigSpec.IntValue LOGO_CHUNK_BYTES;
    public static final ForgeConfigSpec.BooleanValue ALLOW_LOGO_PNG;
    public static final ForgeConfigSpec.BooleanValue ALLOW_LOGO_JPEG;
    public static final ForgeConfigSpec.BooleanValue ENABLE_HISTORICAL_LOGO_VERSIONS;

    public static final ForgeConfigSpec.BooleanValue SHOW_LOGOS_IN_ELECTIONS;
    public static final ForgeConfigSpec.BooleanValue SHOW_LOGOS_IN_PARLIAMENT;
    public static final ForgeConfigSpec.BooleanValue SHOW_LOGOS_IN_PARTY_LISTS;
    public static final ForgeConfigSpec.BooleanValue SHOW_LOGOS_IN_GOVERNMENT;
    public static final ForgeConfigSpec.BooleanValue SHOW_LOGOS_IN_NATION_INFO;
    public static final ForgeConfigSpec.BooleanValue SHOW_LOGOS_IN_CHRONICLE;
    public static final ForgeConfigSpec.BooleanValue ENABLE_LIVE_COLOR_PREVIEW;
    public static final ForgeConfigSpec.IntValue MAX_CLIENT_CACHED_LOGOS;

    // v14.4.0 Comprehensive Ideology, Government, Modifier & Political Simulation Configuration
    public static final ForgeConfigSpec.BooleanValue IDEOLOGY_MODIFIERS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue STABILITY_SYSTEM_ENABLED;
    public static final ForgeConfigSpec.BooleanValue NPC_POPULARITY_SIMULATION_ENABLED;
    public static final ForgeConfigSpec.BooleanValue ENFORCE_IDEOLOGY_GOV_COMPATIBILITY;
    public static final ForgeConfigSpec.BooleanValue USE_NEUTRAL_IDEOLOGY_ICONS;
    public static final ForgeConfigSpec.IntValue MAX_MODIFIER_ABSOLUTE_PERCENT;
    public static final ForgeConfigSpec.IntValue MAX_DEMOCRATIC_TERM_DAYS;
    public static final ForgeConfigSpec.IntValue DEFAULT_REFORM_DURATION_HIST_DAYS;
    public static final ForgeConfigSpec.IntValue IDEOLOGY_REFORM_COOLDOWN_HIST_DAYS;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_PARLIAMENT_APPROVAL_FOR_REFORMS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_DEFERRED_REFORM_DURING_ELECTION;
    public static final ForgeConfigSpec.IntValue BASE_MAX_ALLIANCES_PER_NATION;
    public static final ForgeConfigSpec.BooleanValue ENFORCE_IDEOLOGICAL_ALLIANCE_RESTRICTIONS;
    public static final ForgeConfigSpec.IntValue DAILY_SOLDIER_TREASURY_UPKEEP;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> DISABLED_IDEOLOGIES;

    static {
        B.push("parliament");
        PARLIAMENT_ENABLED = B.define("enabled", true);
        DEFAULT_SEAT_COUNT = B.defineInRange("defaultSeatCount", 7, 3, 100);
        MIN_SEAT_COUNT = B.defineInRange("minSeatCount", 3, 3, 100);
        MAX_SEAT_COUNT = B.defineInRange("maxSeatCount", 100, 3, 100);
        PARLIAMENT_TERM_DAYS = B.defineInRange("termLengthDays", 14, 1, 365);
        DEFAULT_THRESHOLD_PERCENT = B.defineInRange("defaultElectoralThresholdPercent", 0, 0, 25);
        REQUIRE_PHYSICAL_ATTENDANCE = B.define("requirePhysicalAttendance", false);

        B.push("voting");
        BILL_VOTE_DURATION_HOURS = B.defineInRange("billVoteDurationHours", 24, 1, 720);
        DEFAULT_QUORUM_PERCENT = B.defineInRange("defaultQuorumPercent", 50, 1, 100);
        CONSTITUTIONAL_MAJORITY_NUM = B.defineInRange("constitutionalMajorityNumerator", 2, 1, 10);
        CONSTITUTIONAL_MAJORITY_DEN = B.defineInRange("constitutionalMajorityDenominator", 3, 1, 10);
        VETO_WINDOW_HOURS = B.defineInRange("vetoWindowHours", 12, 1, 168);
        VETO_OVERRIDE_NUM = B.defineInRange("vetoOverrideNumerator", 2, 1, 10);
        VETO_OVERRIDE_DEN = B.defineInRange("vetoOverrideDenominator", 3, 1, 10);
        REFERENDUM_DURATION_HOURS = B.defineInRange("referendumDurationHours", 24, 1, 720);
        B.pop();
        B.pop();

        B.push("government");
        ALLOW_COALITIONS = B.define("allowCoalitions", true);
        NO_CONFIDENCE_THRESHOLD_PERCENT = B.defineInRange("noConfidenceThresholdPercent", 20, 1, 100);
        NO_CONFIDENCE_COOLDOWN_HOURS = B.defineInRange("noConfidenceCooldownHours", 72, 0, 720);
        B.pop();

        B.push("constitution");
        ALLOW_CONSTITUTION_AMENDMENTS = B.define("allowConstitutionAmendments", true);
        REQUIRE_REFERENDUM_FOR_AMENDMENTS = B.define("requireReferendumForAmendments", false);
        B.pop();

        B.push("legislation");
        MAX_ACTIVE_BILLS_PER_NATION = B.defineInRange("maxActiveBillsPerNation", 10, 1, 100);
        MAX_BILLS_PER_PLAYER_PER_DAY = B.defineInRange("maxBillsPerPlayerPerDay", 3, 1, 50);
        ENABLE_ROLEPLAY_LAWS = B.define("enableRoleplayLaws", true);
        B.pop();

        B.push("security");
        ENABLE_ADMIN_AUDIT_LOG = B.define("enableAdminAuditLog", true);
        REQUIRE_PHYSICAL_BALLOT_FOR_REFERENDUMS = B.define("requirePhysicalBallotForReferendums", true);
        B.pop();

        B.push("politicalCustomization");
        ENABLE_CUSTOM_PARTY_LOGOS = B.define("enableCustomPartyLogos", true);
        ENABLE_CUSTOM_PARTY_COLORS = B.define("enableCustomPartyColors", true);
        MAX_LOGO_UPLOAD_BYTES = B.defineInRange("maxLogoUploadBytes", 2_097_152, 16_384, 8_388_608);
        MAX_SOURCE_IMAGE_WIDTH = B.defineInRange("maxSourceImageWidth", 2048, 64, 8192);
        MAX_SOURCE_IMAGE_HEIGHT = B.defineInRange("maxSourceImageHeight", 2048, 64, 8192);
        NORMALIZED_LOGO_SIZE = B.defineInRange("normalizedLogoSize", 256, 64, 512);
        LOGO_UPLOAD_COOLDOWN_SECONDS = B.defineInRange("logoUploadCooldownSeconds", 30, 0, 3600);
        MAX_CONCURRENT_LOGO_UPLOADS = B.defineInRange("maxConcurrentUploads", 4, 1, 32);
        MAX_LOGO_STORAGE_BYTES = B.defineInRange("maxTotalLogoStorageBytes", 134_217_728L, 1_048_576L, 2_147_483_647L);
        LOGO_UPLOAD_TIMEOUT_SECONDS = B.defineInRange("uploadSessionTimeoutSeconds", 20, 5, 120);
        LOGO_CHUNK_BYTES = B.defineInRange("maxPacketChunkBytes", 16_384, 4096, 28_672);
        ALLOW_LOGO_PNG = B.define("allowPNG", true);
        ALLOW_LOGO_JPEG = B.define("allowJPEG", true);
        ENABLE_HISTORICAL_LOGO_VERSIONS = B.define("enableHistoricalLogoVersions", true);

        B.push("display");
        SHOW_LOGOS_IN_ELECTIONS = B.define("showLogosInElections", true);
        SHOW_LOGOS_IN_PARLIAMENT = B.define("showLogosInParliament", true);
        SHOW_LOGOS_IN_PARTY_LISTS = B.define("showLogosInPartyLists", true);
        SHOW_LOGOS_IN_GOVERNMENT = B.define("showLogosInGovernment", true);
        SHOW_LOGOS_IN_NATION_INFO = B.define("showLogosInNationInfo", true);
        SHOW_LOGOS_IN_CHRONICLE = B.define("showLogosInChronicle", true);
        ENABLE_LIVE_COLOR_PREVIEW = B.define("enableLiveColorPreview", true);
        MAX_CLIENT_CACHED_LOGOS = B.defineInRange("maxClientCachedLogos", 128, 16, 1024);
        B.pop();
        B.pop();

        B.push("ideology");
        IDEOLOGY_MODIFIERS_ENABLED = B.comment("Enable functional national gameplay modifiers from ideologies and national policies.")
                .define("enableModifiers", true);
        STABILITY_SYSTEM_ENABLED = B.comment("Enable dynamic National Stability (0-100) and Government Legitimacy (0-100) effects.")
                .define("enableStabilitySystem", true);
        NPC_POPULARITY_SIMULATION_ENABLED = B.comment("Blend clearly labeled simulated NPC population support with real player political data.")
                .define("enableNpcPopularitySimulation", true);
        ENFORCE_IDEOLOGY_GOV_COMPATIBILITY = B.comment("Enforce ideology-to-government compatibility rules unless overridden by an administrator.")
                .define("enforceGovernmentCompatibility", true);
        USE_NEUTRAL_IDEOLOGY_ICONS = B.comment("Use the neutral icon pack instead of historical Wikimedia emblems (recommended for restricted regions).")
                .define("useNeutralIconPack", false);
        MAX_MODIFIER_ABSOLUTE_PERCENT = B.comment("Hard server-wide cap on any single percentage national modifier (percent, e.g. 25 = +/-25%).")
                .defineInRange("maxModifierAbsolutePercent", 25, 5, 50);
        MAX_DEMOCRATIC_TERM_DAYS = B.comment("Maximum term length in days for democratic governments so leaders cannot indefinitely postpone elections.")
                .defineInRange("maxDemocraticTermDays", 30, 3, 90);
        DEFAULT_REFORM_DURATION_HIST_DAYS = B.comment("Default political transition duration in HNC historical calendar days.")
                .defineInRange("defaultReformDurationHistoricalDays", 14, 1, 180);
        IDEOLOGY_REFORM_COOLDOWN_HIST_DAYS = B.comment("Cooldown in HNC historical calendar days between ideology reforms to prevent bonus-switching exploits.")
                .defineInRange("ideologyReformCooldownHistoricalDays", 90, 0, 730);
        REQUIRE_PARLIAMENT_APPROVAL_FOR_REFORMS = B.comment("Require parliamentary bill approval for ideology changes when a non-advisory Parliament exists.")
                .define("requireParliamentApprovalForReforms", true);
        ALLOW_DEFERRED_REFORM_DURING_ELECTION = B.comment("Allow a reform initiated during an active election to queue safely until ballots conclude instead of failing.")
                .define("allowDeferredReformDuringElection", true);
        BASE_MAX_ALLIANCES_PER_NATION = B.comment("Base diplomatic alliance slot count before Diplomatic Flexibility modifiers apply (0 = unlimited).")
                .defineInRange("baseMaxAlliancesPerNation", 4, 0, 50);
        ENFORCE_IDEOLOGICAL_ALLIANCE_RESTRICTIONS = B.comment("Apply diplomatic restrictions between incompatible authoritarian/revolutionary ideologies unless allied by treaty.")
                .define("enforceIdeologicalAllianceRestrictions", true);
        DAILY_SOLDIER_TREASURY_UPKEEP = B.comment("Optional daily treasury upkeep per active recruited soldier (0 = disabled, preserving legacy economy; scaled by Military Maintenance modifier).")
                .defineInRange("dailySoldierTreasuryUpkeep", 0, 0, 100_000);
        DISABLED_IDEOLOGIES = B.comment("List of ideology IDs disabled on this server (e.g. [\"FASCISM\"]).")
                .defineListAllowEmpty("disabledIdeologies", java.util.List.of(), o -> o instanceof String s && !s.isBlank());
        B.pop();
    }

    public static boolean customLogosEnabled() {
        try { return ENABLE_CUSTOM_PARTY_LOGOS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean customColorsEnabled() {
        try { return ENABLE_CUSTOM_PARTY_COLORS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static int maxLogoUploadBytes() {
        try { return MAX_LOGO_UPLOAD_BYTES.get(); } catch (IllegalStateException e) { return 2_097_152; }
    }

    public static int maxSourceImageWidth() {
        try { return MAX_SOURCE_IMAGE_WIDTH.get(); } catch (IllegalStateException e) { return 2048; }
    }

    public static int maxSourceImageHeight() {
        try { return MAX_SOURCE_IMAGE_HEIGHT.get(); } catch (IllegalStateException e) { return 2048; }
    }

    public static int normalizedLogoSize() {
        try { return NORMALIZED_LOGO_SIZE.get(); } catch (IllegalStateException e) { return 256; }
    }

    public static int logoUploadCooldownSeconds() {
        try { return LOGO_UPLOAD_COOLDOWN_SECONDS.get(); } catch (IllegalStateException e) { return 30; }
    }

    public static int maxConcurrentLogoUploads() {
        try { return MAX_CONCURRENT_LOGO_UPLOADS.get(); } catch (IllegalStateException e) { return 4; }
    }

    public static long maxLogoStorageBytes() {
        try { return MAX_LOGO_STORAGE_BYTES.get(); } catch (IllegalStateException e) { return 134_217_728L; }
    }

    public static int logoUploadTimeoutSeconds() {
        try { return LOGO_UPLOAD_TIMEOUT_SECONDS.get(); } catch (IllegalStateException e) { return 20; }
    }

    public static int logoChunkBytes() {
        try { return LOGO_CHUNK_BYTES.get(); } catch (IllegalStateException e) { return 16_384; }
    }

    public static boolean allowLogoPng() {
        try { return ALLOW_LOGO_PNG.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean allowLogoJpeg() {
        try { return ALLOW_LOGO_JPEG.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean enableHistoricalLogoVersions() {
        try { return ENABLE_HISTORICAL_LOGO_VERSIONS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean showLogosInElections() {
        try { return SHOW_LOGOS_IN_ELECTIONS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean showLogosInParliament() {
        try { return SHOW_LOGOS_IN_PARLIAMENT.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean showLogosInPartyLists() {
        try { return SHOW_LOGOS_IN_PARTY_LISTS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean showLogosInGovernment() {
        try { return SHOW_LOGOS_IN_GOVERNMENT.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean showLogosInNationInfo() {
        try { return SHOW_LOGOS_IN_NATION_INFO.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean showLogosInChronicle() {
        try { return SHOW_LOGOS_IN_CHRONICLE.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean enableLiveColorPreview() {
        try { return ENABLE_LIVE_COLOR_PREVIEW.get(); } catch (IllegalStateException e) { return true; }
    }

    public static int maxClientCachedLogos() {
        try { return MAX_CLIENT_CACHED_LOGOS.get(); } catch (IllegalStateException e) { return 128; }
    }

    public static boolean electionsEnabled() {
        try { return ELECTIONS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean localElectionsEnabled() {
        try { return LOCAL.get(); } catch (IllegalStateException e) { return false; }
    }

    public static boolean allowElectionsDuringWar() {
        try { return WAR.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean ideologyModifiersEnabled() {
        try { return IDEOLOGY_MODIFIERS_ENABLED.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean stabilitySystemEnabled() {
        try { return STABILITY_SYSTEM_ENABLED.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean npcPopularitySimulationEnabled() {
        try { return NPC_POPULARITY_SIMULATION_ENABLED.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean enforceIdeologyGovernmentCompatibility() {
        try { return ENFORCE_IDEOLOGY_GOV_COMPATIBILITY.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean useNeutralIdeologyIcons() {
        try { return USE_NEUTRAL_IDEOLOGY_ICONS.get(); } catch (IllegalStateException e) { return false; }
    }

    public static int maxModifierAbsolutePercent() {
        try { return MAX_MODIFIER_ABSOLUTE_PERCENT.get(); } catch (IllegalStateException e) { return 25; }
    }

    public static int maxDemocraticTermDays() {
        try { return MAX_DEMOCRATIC_TERM_DAYS.get(); } catch (IllegalStateException e) { return 30; }
    }

    public static int defaultReformDurationHistDays() {
        try { return DEFAULT_REFORM_DURATION_HIST_DAYS.get(); } catch (IllegalStateException e) { return 14; }
    }

    public static int ideologyReformCooldownHistDays() {
        try { return IDEOLOGY_REFORM_COOLDOWN_HIST_DAYS.get(); } catch (IllegalStateException e) { return 90; }
    }

    public static boolean requireParliamentApprovalForReforms() {
        try { return REQUIRE_PARLIAMENT_APPROVAL_FOR_REFORMS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static boolean allowDeferredReformDuringElection() {
        try { return ALLOW_DEFERRED_REFORM_DURING_ELECTION.get(); } catch (IllegalStateException e) { return true; }
    }

    public static int baseMaxAlliancesPerNation() {
        try { return BASE_MAX_ALLIANCES_PER_NATION.get(); } catch (IllegalStateException e) { return 4; }
    }

    public static boolean enforceIdeologicalAllianceRestrictions() {
        try { return ENFORCE_IDEOLOGICAL_ALLIANCE_RESTRICTIONS.get(); } catch (IllegalStateException e) { return true; }
    }

    public static int dailySoldierTreasuryUpkeep() {
        try { return DAILY_SOLDIER_TREASURY_UPKEEP.get(); } catch (IllegalStateException e) { return 0; }
    }

    public static boolean isIdeologyDisabled(String ideologyId) {
        if (ideologyId == null || ideologyId.isBlank()) return false;
        try {
            var list = DISABLED_IDEOLOGIES.get();
            if (list == null) return false;
            for (String s : list) {
                if (s != null && s.trim().equalsIgnoreCase(ideologyId.trim())) return true;
            }
            return false;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    public static final ForgeConfigSpec SPEC = B.build();
}
