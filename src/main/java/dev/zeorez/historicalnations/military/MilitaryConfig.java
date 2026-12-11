package dev.zeorez.historicalnations.military;

import net.minecraftforge.common.ForgeConfigSpec;
import java.util.List;

/** Server configuration (historical_nations-military.toml). Clients cannot change any value here. */
public final class MilitaryConfig {
    private MilitaryConfig() {}
    private static final ForgeConfigSpec.Builder B = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue ENABLED, DISABLE_FACTIONS, NATION_AUTHORITY, HNC_DIPLOMACY,
            REQUIRE_CITIZEN, PREVENT_BYPASS, PRESERVE_AI, PRESERVE_GROUPS, DEMOBILIZATION, CASUALTIES, HNC_FUNDING,
            WAR_RULES, DISABLE_CLAIMS, REQUIRE_WAR_FOR_TOTAL;
    public static final ForgeConfigSpec.IntValue FUNDING_PRICE, RECRUIT_RANGE;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> CLASSES;
    public static final ForgeConfigSpec.ConfigValue<String> DEFAULT_POLICY;
    public static final ForgeConfigSpec.IntValue DISARMED, VOLUNTEER, LIMITED, EXTENSIVE, REQUIREMENT, ALL_ADULTS, SCRAPING;
    public static final ForgeConfigSpec.BooleanValue HUD_ENABLED, HUD_SHOW_AVAILABLE, HUD_PLAYER_TOGGLE;
    public static final ForgeConfigSpec.BooleanValue ORIGINAL_ASSETS, ORIGINAL_ICONS;

    static {
        B.push("recruitsIntegration");
        ENABLED = B.comment("Master switch for the Villager Recruits integration. Ignored when Recruits is not installed.").define("enabled", true);
        DISABLE_FACTIONS = B.comment("Reject independent Recruits faction, diplomacy, treaty, embargo and claim operations.").define("disableIndependentFactions", true);
        NATION_AUTHORITY = B.define("useHncNationAuthority", true);
        HNC_DIPLOMACY = B.comment("Resolve soldier friend/foe decisions from HNC nations, alliances, wars and truces.").define("useHncDiplomacy", true);
        REQUIRE_CITIZEN = B.comment("Every national soldier must be converted from one registered living adult citizen.").define("requireRegisteredCitizen", true);
        PREVENT_BYPASS = B.comment("Deny native hiring paths (noble trades, guards, spawn eggs) that would not consume a registered citizen.").define("preventRecruitmentBypasses", true);
        PRESERVE_AI = B.define("preserveNativeCombatAI", true);
        PRESERVE_GROUPS = B.define("preserveNativeArmyGroups", true);
        DEMOBILIZATION = B.define("enableDemobilization", true);
        CASUALTIES = B.define("trackMilitaryCasualties", true);
        HNC_FUNDING = B.comment("Pay recruitment from the national treasury instead of the native hiring currency. Never charges both.")
                .define("enableHncMilitaryFunding", false);
        FUNDING_PRICE = B.comment("Treasury units per native currency item when enableHncMilitaryFunding is true.")
                .defineInRange("hncFundingUnitsPerCurrencyItem", 10, 1, 1_000_000);
        WAR_RULES = B.comment("Soldiers only fight foreign nations during an ACTIVE HNC war inside the war window and without truce.").define("respectExistingWarRules", true);
        DISABLE_CLAIMS = B.comment("Suspend native Recruits claims and sieges; HNC territory and Flag War stay authoritative.").define("disableNativeClaims", true);
        RECRUIT_RANGE = B.comment("Maximum distance in blocks between an official and a citizen for physical (sneak + use) recruitment.")
                .defineInRange("physicalRecruitmentRange", 6, 2, 32);
        CLASSES = B.comment("Native Recruits entity types offered for national recruitment. Types missing from the registry are ignored.")
                .defineListAllowEmpty(List.of("militaryClasses"), List.of("recruits:recruit", "recruits:recruit_shieldman",
                        "recruits:bowman", "recruits:crossbowman", "recruits:horseman", "recruits:nomad"),
                        o -> o instanceof String s && net.minecraft.resources.ResourceLocation.tryParse(s) != null);
        B.pop();

        B.push("manpower");
        DEFAULT_POLICY = B.comment("Service law for nations without an enacted law.").define("defaultMilitaryServicePolicy", "VOLUNTEER_ONLY",
                o -> o instanceof String s && ServiceLaw.parse(s) != null);
        DISARMED = B.defineInRange("disarmedNationPercent", 0, 0, 100);
        VOLUNTEER = B.defineInRange("volunteerOnlyPercent", 5, 0, 100);
        LIMITED = B.defineInRange("limitedConscriptionPercent", 10, 0, 100);
        EXTENSIVE = B.defineInRange("extensiveConscriptionPercent", 25, 0, 100);
        REQUIREMENT = B.defineInRange("serviceByRequirementPercent", 40, 0, 100);
        ALL_ADULTS = B.defineInRange("allAdultsServePercent", 50, 0, 100);
        SCRAPING = B.defineInRange("scrapingTheBarrelPercent", 100, 0, 100);
        REQUIRE_WAR_FOR_TOTAL = B.comment("All Adults Serve and Scraping the Barrel require the nation to be in an ongoing HNC war.")
                .define("requireWarForTotalMobilization", true);
        B.pop();

        B.push("militaryHud");
        HUD_ENABLED = B.define("enabled", true);
        HUD_SHOW_AVAILABLE = B.define("showAvailableManpower", true);
        HUD_PLAYER_TOGGLE = B.define("allowPlayerToggle", true);
        B.pop();

        B.push("militaryInterface");
        ORIGINAL_ASSETS = B.define("useOriginalHoi4Assets", true);
        ORIGINAL_ICONS = B.define("enableOriginalConscriptionIcons", true);
        B.pop();
    }
    public static final ForgeConfigSpec SPEC = B.build();

    public static int percent(ServiceLaw law) {
        return switch (law) {
            case DISARMED_NATION -> DISARMED.get();
            case VOLUNTEER_ONLY -> VOLUNTEER.get();
            case LIMITED_CONSCRIPTION -> LIMITED.get();
            case EXTENSIVE_CONSCRIPTION -> EXTENSIVE.get();
            case SERVICE_BY_REQUIREMENT -> REQUIREMENT.get();
            case ALL_ADULTS_SERVE -> ALL_ADULTS.get();
            case SCRAPING_THE_BARREL -> SCRAPING.get();
        };
    }
    public static ServiceLaw defaultLaw() {
        ServiceLaw law = ServiceLaw.parse(DEFAULT_POLICY.get());
        return law == null ? ServiceLaw.VOLUNTEER_ONLY : law;
    }
}
