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
    public static final ForgeConfigSpec SPEC = B.build();
}
