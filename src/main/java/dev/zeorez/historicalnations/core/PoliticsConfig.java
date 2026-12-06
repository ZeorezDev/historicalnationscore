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
    }

    public static final ForgeConfigSpec SPEC = B.build();
}
