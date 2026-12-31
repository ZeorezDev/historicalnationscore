package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.client.FarmManagementScreen;
import dev.zeorez.historicalnations.client.IdeologyIcons;
import dev.zeorez.historicalnations.client.IdeologySelectionScreen;
import dev.zeorez.historicalnations.client.PoliticalOverviewScreen;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.ideology.ElectionPolicyResolver;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.ideology.IdeologyRegistry;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.ideology.NationalPolicyCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.File;
import java.util.*;

/**
 * Real Forge 1.20.1 client visual capture test for the redesigned Ideology Selection Screen,
 * Confirmation Dialog, and National Political Overview Dashboard in BOTH English and Turkish
 * across GUI scales 2 (standard 1280x720) and 3 (compact).
 *
 * Run via: gradlew.bat runClient -PhnTestClient=HnNetA -PhnIdeologyVisualTest
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class IdeologyVisualClientTest {
    private static final File DIR = new File("D:/historicalnationscore/build/ideology-visual");

    private record Shot(String lang, int scale, String id, boolean neutralPack) {}

    private static final List<Shot> SHOTS = List.of(
            // English — GUI Scale 2 (1280x720 -> 640x360 logical)
            new Shot("en_us", 2, "ideology_select_agrarianism", false),
            new Shot("en_us", 2, "ideology_select_agrarianism_neutral", true),
            new Shot("en_us", 2, "overview_agriculture", false),
            new Shot("en_us", 2, "overview_admin", false),
            new Shot("en_us", 2, "farm_management_overview", false),
            new Shot("en_us", 2, "farm_management_production", false),
            new Shot("en_us", 2, "farm_management_climate", false),
            new Shot("en_us", 2, "farm_management_land", false),
            // Turkish — GUI Scale 2
            new Shot("tr_tr", 2, "ideology_select_agrarianism", false),
            new Shot("tr_tr", 2, "overview_agriculture", false),
            new Shot("tr_tr", 2, "farm_management_overview", false),
            new Shot("tr_tr", 2, "farm_management_climate", false),
            // Compact layout verification — GUI Scale 3 (426x240 logical)
            new Shot("en_us", 3, "ideology_select_agrarianism", false),
            new Shot("en_us", 3, "overview_agriculture", false),
            new Shot("en_us", 3, "farm_management_overview", false)
    );

    private static int step = -1;
    private static int wait = 0;
    private static String lastShown = "";

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.ideologyVisual") || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (step < 0) {
            if (mc.screen == null || mc.getOverlay() != null) return;
            DIR.mkdirs();
            IdeologyRegistry.reload(null);
            step = 0;
            wait = 20;
            return;
        }
        if (mc.getOverlay() != null) return;
        if (wait-- > 0) return;

        if (step >= SHOTS.size()) {
            LogUtils.getLogger().info("HN IDEOLOGY VISUAL DONE {}", DIR.getAbsolutePath());
            mc.stop();
            return;
        }

        Shot shot = SHOTS.get(step);
        if (!mc.getLanguageManager().getSelected().equals(shot.lang())) {
            mc.getLanguageManager().setSelected(shot.lang());
            mc.options.languageCode = shot.lang();
            mc.reloadResourcePacks();
            wait = 20;
            return;
        }
        if (mc.options.guiScale().get() != shot.scale()) {
            mc.options.guiScale().set(shot.scale());
            mc.resizeDisplay();
            wait = 6;
            return;
        }

        String fileName = shot.lang() + "_scale" + shot.scale() + "_" + shot.id() + ".png";
        if (!fileName.equals(lastShown)) {
            IdeologyIcons.setUseNeutralPack(shot.neutralPack());
            CompoundTag snap = buildSampleSnapshot(shot.neutralPack());
            switch (shot.id()) {
                case "ideology_select_agrarianism" -> {
                    IdeologySelectionScreen scr = new IdeologySelectionScreen(null, snap);
                    scr.selectForPreview("AGRARIANISM", Politics.Government.PARLIAMENTARY_REPUBLIC, false);
                    mc.setScreen(scr);
                }
                case "ideology_select_agrarianism_neutral" -> {
                    IdeologySelectionScreen scr = new IdeologySelectionScreen(null, snap);
                    scr.selectForPreview("AGRARIANISM", Politics.Government.PARLIAMENTARY_REPUBLIC, false);
                    mc.setScreen(scr);
                }
                case "overview_agriculture" -> {
                    PoliticalOverviewScreen scr = new PoliticalOverviewScreen(null, snap, PoliticalOverviewScreen.Tab.AGRICULTURE);
                    mc.setScreen(scr);
                }
                case "overview_admin" -> {
                    PoliticalOverviewScreen scr = new PoliticalOverviewScreen(null, snap, PoliticalOverviewScreen.Tab.ADMIN);
                    mc.setScreen(scr);
                }
                case "farm_management_overview" -> {
                    FarmManagementScreen scr = new FarmManagementScreen(null, buildSampleFarmSnapshot(shot.neutralPack()));
                    scr.selectSectionForPreview(FarmManagementScreen.Section.OVERVIEW);
                    mc.setScreen(scr);
                }
                case "farm_management_production" -> {
                    FarmManagementScreen scr = new FarmManagementScreen(null, buildSampleFarmSnapshot(shot.neutralPack()));
                    scr.selectSectionForPreview(FarmManagementScreen.Section.PRODUCTION);
                    mc.setScreen(scr);
                }
                case "farm_management_climate" -> {
                    FarmManagementScreen scr = new FarmManagementScreen(null, buildSampleFarmSnapshot(shot.neutralPack()));
                    scr.selectSectionForPreview(FarmManagementScreen.Section.CLIMATE);
                    mc.setScreen(scr);
                }
                case "farm_management_land" -> {
                    FarmManagementScreen scr = new FarmManagementScreen(null, buildSampleFarmSnapshot(shot.neutralPack()));
                    scr.selectSectionForPreview(FarmManagementScreen.Section.LAND);
                    mc.setScreen(scr);
                }
            }
            lastShown = fileName;
            wait = 8;
            return;
        }

        Screenshot.grab(DIR, fileName, mc.getMainRenderTarget(), m -> {});
        LogUtils.getLogger().info("HN IDEOLOGY VISUAL CAPTURED {}", fileName);
        step++;
        wait = 3;
    }

    private static CompoundTag buildSampleSnapshot(boolean neutralIcons) {
        CompoundTag out = new CompoundTag();
        UUID nationId = UUID.nameUUIDFromBytes("SampleNation".getBytes());
        out.putUUID("nationId", nationId);
        out.putString("nationName", "Republic of Anatolia");
        out.putInt("nationColor", 0x9C2B2B);
        out.putString("flagHash", "");
        out.putBoolean("isAdmin", true);
        out.putBoolean("configured", true);
        out.putBoolean("isCitizen", true);
        out.putBoolean("isLeader", true);
        out.putBoolean("isPrimeMinister", false);
        out.putBoolean("canReform", true);
        out.putBoolean("useNeutralIcons", neutralIcons);
        out.putString("currentIdeology", "LIBERALISM");
        out.putString("currentGovernment", "PRESIDENTIAL_REPUBLIC");
        out.putString("economicModel", "FREE_MARKET");
        out.putString("optionalElectionChoice", "MANDATORY");
        out.putString("histDateStr", "12:00, 14 May, 1938");
        out.putLong("currentHistSec", 10_000_000L);
        out.putBoolean("calendarPaused", false);

        out.putUUID("headOfStateId", UUID.nameUUIDFromBytes("PresidentKemal".getBytes()));
        out.putString("headOfStateName", "President_Ataturk");
        out.putUUID("headOfGovId", UUID.nameUUIDFromBytes("PrimeMinister".getBytes()));
        out.putString("headOfGovName", "PM_Inonu");

        out.putString("rulingPartyId", "chp-1");
        out.putString("rulingPartyName", "Constitutional Liberty Party");
        out.putString("rulingPartyAbbr", "CLP");
        out.putString("rulingPartyColor", "#2E75B6");
        out.putString("rulingPartyLogoHash", "");
        out.putString("rulingPartyIdeology", "LIBERALISM");

        // Stability & Legitimacy with real factor breakdowns
        out.putInt("stability", 74);
        ListTag sFac = new ListTag();
        sFac.add(factor("hn.metric.base", "", 50.0));
        sFac.add(factor("hn.metric.stab.ideology_policies", "LIBERALISM", 5.0));
        sFac.add(factor("hn.metric.stab.food_adequate", "142", 8.0));
        sFac.add(factor("hn.metric.stab.housing_adequate", "156/142", 4.0));
        sFac.add(factor("hn.metric.stab.treasury_healthy", "48500", 5.0));
        sFac.add(factor("hn.metric.stab.alliances", "2", 4.0));
        sFac.add(factor("hn.metric.stab.recent_events", "", -2.0));
        out.put("stabilityFactors", sFac);

        out.putInt("legitimacy", 82);
        ListTag lFac = new ListTag();
        lFac.add(factor("hn.metric.base", "", 50.0));
        lFac.add(factor("hn.metric.legit.electoral_mandate", "3", 14.0));
        lFac.add(factor("hn.metric.legit.constitution", "v4", 8.0));
        lFac.add(factor("hn.metric.legit.parliament_confidence", "", 10.0));
        out.put("legitimacyFactors", lFac);

        // Popularity (exact 10,000 bps = 100.0%)
        CompoundTag pop = new CompoundTag();
        CompoundTag tot = new CompoundTag();
        tot.putInt("LIBERALISM", 3850);
        tot.putInt("SOCIAL_DEMOCRACY", 2250);
        tot.putInt("CONSERVATISM", 1700);
        tot.putInt("NATIONALISM", 1100);
        tot.putInt("SOCIALISM", 650);
        tot.putInt("NON_ALIGNED", 450);
        pop.put("totalBps", tot);
        pop.put("playerBps", tot.copy());
        pop.put("npcBps", tot.copy());
        CompoundTag trend = new CompoundTag();
        trend.putInt("LIBERALISM", 140);
        trend.putInt("SOCIAL_DEMOCRACY", 90);
        trend.putInt("CONSERVATISM", -120);
        pop.put("trendBps", trend);
        pop.putInt("realPlayers", 14);
        pop.putInt("npcCount", 142);
        pop.putInt("rulingBps", 5200);
        pop.putInt("oppBps", 3100);
        pop.putInt("indBps", 1700);
        pop.putString("myPreference", "LIBERALISM");
        out.put("popularity", pop);

        // Active Modifiers
        CompoundTag mods = new CompoundTag();
        CompoundTag mTot = new CompoundTag();
        CompoundTag mStat = new CompoundTag();
        ListTag contribs = new ListTag();
        IdeologyDefinition libDef = IdeologyRegistry.get("LIBERALISM");
        for (var e : libDef.modifiers().entrySet()) {
            mTot.putDouble(e.getKey().name(), e.getValue());
            mStat.putString(e.getKey().name(), NationalModifierEngine.resolveIntegrationStatus(e.getKey()).name());
            CompoundTag c = new CompoundTag();
            c.putString("Src", "ideology:LIBERALISM");
            c.putString("Cat", "IDEOLOGY");
            c.putString("Key", libDef.titleKey());
            c.putString("Arg", "");
            c.putString("Type", e.getKey().name());
            c.putDouble("Val", e.getValue());
            contribs.add(c);
        }
        mods.put("Totals", mTot);
        mods.put("Statuses", mStat);
        mods.put("Contributions", contribs);
        out.put("modifiers", mods);

        // Election & Parliament
        CompoundTag elec = new CompoundTag();
        elec.putString("policyMode", "MANDATORY");
        elec.putBoolean("policyLocked", true);
        elec.putString("policyReasonKey", "hn.election.policy.presidential_mandatory");
        elec.putBoolean("active", false);
        elec.putBoolean("overdue", false);
        elec.putLong("nextMs", System.currentTimeMillis() + 6L * 86_400_000L);
        elec.putBoolean("hasParliament", true);
        elec.putInt("totalSeats", 15);
        elec.putInt("filledSeats", 15);
        elec.putString("cabinetStatus", "ACTIVE");
        ListTag parties = new ListTag();
        parties.add(partyRow("chp-1", "Constitutional Liberty Party", "CLP", "#2E75B6", 7));
        parties.add(partyRow("sdp-2", "Social Democratic Union", "SDU", "#D84B5B", 4));
        parties.add(partyRow("con-3", "National Heritage Party", "NHP", "#3C5A99", 3));
        parties.add(partyRow("nat-4", "Patriotic Front", "PF", "#7A5230", 1));
        elec.put("parties", parties);
        out.put("election", elec);

        // Policies (all 15 domains)
        CompoundTag polRoot = new CompoundTag();
        CompoundTag actPol = new CompoundTag();
        ListTag doms = new ListTag();
        for (PolicyDomain dom : PolicyDomain.values()) {
            String defOpt = NationalPolicyCatalog.defaultOptionFor(dom, Politics.Government.PRESIDENTIAL_REPUBLIC, libDef);
            actPol.putString(dom.name(), defOpt);
            CompoundTag dt = new CompoundTag();
            dt.putString("id", dom.name());
            dt.putString("titleKey", dom.titleKey());
            dt.putBoolean("constitutional", dom.constitutional);
            ListTag opts = new ListTag();
            for (PolicyOption o : NationalPolicyCatalog.optionsFor(dom)) {
                CompoundTag ot = new CompoundTag();
                ot.putString("id", o.id());
                ot.putString("titleKey", o.titleKey());
                ot.putString("descKey", o.descKey());
                ot.putInt("stabCost", o.stabilityImpactOnChange());
                ot.putBoolean("compatible", o.isCompatible("LIBERALISM", Politics.Government.PRESIDENTIAL_REPUBLIC));
                CompoundTag om = new CompoundTag();
                o.modifiers().forEach((k, v) -> om.putDouble(k.name(), v));
                ot.put("modifiers", om);
                opts.add(ot);
            }
            dt.put("options", opts);
            doms.add(dt);
        }
        polRoot.put("active", actPol);
        polRoot.put("domains", doms);
        out.put("policies", polRoot);

        // Political Chronicle History
        ListTag chron = new ListTag();
        chron.add(chronRow("1938-05-02", "POLITICAL", "MAJOR", "Constitutional Charter Amended", "Parliament passed the Free Trade & Civic Safeguards Act by 11-4."));
        chron.add(chronRow("1938-03-18", "ELECTION", "NORMAL", "Parliamentary Seat Election", "Constitutional Liberty Party won 7/15 seats via D'Hondt allocation."));
        chron.add(chronRow("1937-11-04", "DIPLOMACY", "NORMAL", "Alliance Formed: Anatolia & Danubia", "Formal diplomatic pact ratified by Parliament."));
        chron.add(chronRow("1936-01-15", "POLITICAL", "MAJOR", "Government Formed: Republic of Anatolia", "Established a Presidential Republic under Liberalism."));
        out.put("chronicle", chron);

        // Full 9 Ideology Definitions
        ListTag ideos = new ListTag();
        for (IdeologyDefinition def : IdeologyRegistry.all()) {
            CompoundTag it = new CompoundTag();
            it.putString("id", def.id());
            it.putBoolean("enabled", true);
            it.putString("colorHex", def.colorHex());
            it.putString("accentHex", def.accentHex());
            it.putString("iconId", def.iconId());
            it.putString("neutralIconId", def.neutralIconId());
            it.putString("titleKey", def.titleKey());
            it.putString("descKey", def.descKey());
            it.put("chars", strList(def.characteristicsKeys()));
            it.put("advs", strList(def.advantagesKeys()));
            it.put("disadvs", strList(def.disadvantagesKeys()));
            it.putString("defaultGov", def.defaultGovernment().name());
            it.putString("economicModel", def.defaultEconomicModel().name());
            it.putInt("reformDays", def.baseReformDurationHistDays());
            it.putInt("cooldownDays", def.baseReformCooldownHistDays());
            it.putInt("stabCost", def.baseReformStabilityCost());
            it.putBoolean("reqParl", def.requiresParliamentApproval());
            it.putBoolean("reqRef", def.requiresReferendum());
            it.putBoolean("reqCong", def.requiresPartyCongress());
            it.putString("diplomaticGroup", def.diplomaticGroup());

            CompoundTag gc = new CompoundTag();
            CompoundTag ge = new CompoundTag();
            CompoundTag gl = new CompoundTag();
            CompoundTag gr = new CompoundTag();
            for (Politics.Government g : Politics.Government.values()) {
                gc.putBoolean(g.name(), def.supportsGovernment(g));
                ElectionKind k = g == Politics.Government.ONE_PARTY_STATE ? ElectionKind.INTERNAL_PARTY
                        : (g == Politics.Government.PARLIAMENTARY_REPUBLIC || g == Politics.Government.CONSTITUTIONAL_MONARCHY
                        ? ElectionKind.PARLIAMENTARY : ElectionKind.EXECUTIVE);
                var res = ElectionPolicyResolver.resolve(null, def.id(), g, k);
                ge.putString(g.name(), res.mode().name());
                gl.putBoolean(g.name(), res.lockedByConstitutionOrServer());
                gr.putString(g.name(), res.reasonKey());
            }
            it.put("govCompat", gc);
            it.put("govElecMode", ge);
            it.put("govElecLocked", gl);
            it.put("govElecReason", gr);

            CompoundTag im = new CompoundTag();
            CompoundTag is = new CompoundTag();
            for (var e : def.modifiers().entrySet()) {
                im.putDouble(e.getKey().name(), e.getValue());
                is.putString(e.getKey().name(), NationalModifierEngine.resolveIntegrationStatus(e.getKey()).name());
            }
            it.put("modifiers", im);
            it.put("modifierStatuses", is);

            CompoundTag dp = new CompoundTag();
            def.defaultPolicies().forEach((d, o) -> dp.putString(d.name(), o));
            it.put("defaultPolicies", dp);
            ideos.add(it);
        }
        out.put("ideologies", ideos);

        ListTag audit = new ListTag();
        CompoundTag a1 = new CompoundTag();
        a1.putString("Action", "RELOAD_JSON");
        a1.putString("Detail", "loaded=9 custom=0 errors=0");
        audit.add(a1);
        CompoundTag a2 = new CompoundTag();
        a2.putString("Action", "ELECTION_POLICY_OVERRIDE");
        a2.putString("Detail", "FASCISM:ONE_PARTY_STATE -> DISABLED (server default verified)");
        audit.add(a2);
        out.put("adminAudit", audit);

        // National Agricultural Economy Overview sample data
        CompoundTag ag = new CompoundTag();
        ag.putString("ideologyId", "AGRARIANISM");
        ag.putString("agriPolicyId", "AGRARIAN_SPECIALIZATION_RURAL_DEV");
        ag.putDouble("cropMod", 0.30);
        ag.putDouble("yieldMod", 0.25);
        ag.putDouble("livestockMod", 0.30);
        ag.putDouble("npcMod", 0.25);
        ag.putDouble("fuelMod", -0.15);
        ag.putDouble("exportMod", -0.15);
        ag.putInt("enterpriseCount", 4);
        ag.putInt("farmPlots", 22);
        ag.putInt("farmQuarters", 5);
        ag.putInt("areaPrivate", 2560);
        ag.putInt("areaMunicipal", 1536);
        ag.putInt("areaState", 1024);
        ag.putInt("areaCollective", 1792);
        ag.putInt("workers", 9);
        ag.putInt("machines", 6);
        ag.putLong("totalCrops", 4820);
        ag.putLong("totalBonus", 1185);
        ag.putLong("totalLivestock", 312);
        ag.putLong("foodReserveUnits", 1420);
        ag.putInt("loadedDepots", 4);
        ag.putInt("totalDepots", 5);
        ag.putInt("maxDepots", 10);
        ag.putLong("exportedItems", 1640);
        ag.putLong("importedItems", 210);
        ag.putLong("exportValue", 12400);
        ag.putLong("importValue", 1850);
        ag.putLong("exportSavings", 420);
        ag.putBoolean("climateAvailable", true);
        ag.put("climate", buildSampleClimate());
        ListTag ents = new ListTag();
        ents.add(entRow("Konya Steppe Collective", "COLLECTIVE_FARM", 8, 4, 3, 2140, 92));
        ents.add(entRow("Cukurova Grain Estate", "PRIVATE_FARM", 6, 2, 2, 1480, 114));
        ents.add(entRow("Ankara Municipal Depot Farm", "MUNICIPAL_FARM", 5, 2, 1, 790, 64));
        ents.add(entRow("Thrace State Breeding Farm", "STATE_FARM", 3, 1, 0, 410, 42));
        ag.put("enterprises", ents);
        CompoundTag adminBal = new CompoundTag();
        adminBal.putDouble("capCrop", 0.65);
        adminBal.putDouble("capYield", 0.50);
        adminBal.putDouble("capLivestock", 0.50);
        adminBal.putDouble("capTotal", 2.25);
        adminBal.putBoolean("climateEnforced", true);
        ag.put("adminBalancing", adminBal);
        out.put("agriculture", ag);

        return out;
    }

    private static CompoundTag entRow(String name, String type, int parcels, int workers, int machines, long crops, long live) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", UUID.nameUUIDFromBytes(name.getBytes()));
        t.putString("name", name);
        t.putString("type", type);
        t.putInt("parcels", parcels);
        t.putInt("workers", workers);
        t.putInt("machines", machines);
        t.putLong("crops", crops);
        t.putLong("livestock", live);
        return t;
    }

    private static CompoundTag buildSampleClimate() {
        CompoundTag c = new CompoundTag();
        c.putBoolean("hnsLoaded", true);
        c.putString("date", "1938-05-14");
        c.putDouble("lat", 39.9);
        c.putDouble("lon", 32.8);
        c.putString("region", "STEPPE");
        c.putString("season", "SPRING");
        c.putString("phase", "LATE");
        c.putString("weather", "CLEAR");
        c.putDouble("tempC", 19.4);
        c.putDouble("moisture", 0.68);
        c.putBoolean("frost", false);
        c.putBoolean("drought", false);
        c.putBoolean("greenhouse", true);
        c.putBoolean("heated", false);
        c.putBoolean("irrigated", true);
        c.putDouble("suitability", 0.96);
        c.putBoolean("forbidsGrowth", false);
        CompoundTag crops = new CompoundTag();
        crops.putDouble("minecraft:wheat", 0.98);
        crops.putDouble("minecraft:carrots", 0.92);
        crops.putDouble("minecraft:potatoes", 0.90);
        crops.putDouble("minecraft:beetroots", 0.95);
        crops.putDouble("minecraft:sugar_cane", 0.54);
        crops.putDouble("minecraft:melon_stem", 0.68);
        crops.putDouble("minecraft:pumpkin_stem", 0.82);
        crops.putDouble("minecraft:cocoa", 0.0);
        c.put("crops", crops);
        return c;
    }

    private static CompoundTag buildSampleFarmSnapshot(boolean neutralIcons) {
        CompoundTag out = new CompoundTag();
        out.putBoolean("hasEnterprise", true);
        out.putBoolean("eligible", true);
        out.putBoolean("isAdmin", true);
        out.putBoolean("useNeutralIcons", neutralIcons);
        out.putString("histDate", "14 May 1938");
        out.putUUID("enterpriseId", UUID.nameUUIDFromBytes("KonyaCollective".getBytes()));
        out.putString("farmName", "Konya Steppe Collective");
        out.putString("enterpriseType", "COLLECTIVE_FARM");
        out.putString("ownerLabel", "Chairman_Demir");
        out.putString("townName", "Konya");
        out.putString("nationName", "Republic of Anatolia");
        out.putString("ideologyId", "COMMUNISM");
        out.putString("ideologyIcon", "communism");
        out.putString("ideologyNeutralIcon", "communism");
        out.putString("agriPolicyId", "COLLECTIVE_STATE_AGRICULTURE");
        out.putInt("infraLevel", 2);
        out.putInt("irrigLevel", 1);
        out.putInt("maxInfraLevel", 3);
        out.putInt("maxIrrigLevel", 3);
        out.putLong("nextInfraCost", 638);
        out.putLong("nextIrrigCost", 380);
        out.putString("currency", "TRL");
        out.putInt("plotCount", 7);
        out.putInt("quarterCount", 1);
        out.putInt("totalArea", 1856);
        out.putBoolean("canManageSettings", true);
        out.putBoolean("canManageLand", true);
        out.putBoolean("canManageMembers", true);
        out.putBoolean("canAssignWorkers", true);
        out.putBoolean("canAccessStorage", true);

        CompoundTag mods = new CompoundTag();
        mods.putDouble("ideoCrop", 0.25);
        mods.putDouble("entCropDelta", 0.10);
        mods.putDouble("polCrop", 0.0);
        mods.putDouble("finalCrop", 0.35);
        mods.putDouble("ideoYield", 0.25);
        mods.putDouble("entYieldDelta", 0.10);
        mods.putDouble("finalYield", 0.35);
        mods.putDouble("finalLive", 0.20);
        mods.putDouble("finalNpc", 0.30);
        mods.putDouble("machinery", 0.28);
        mods.putDouble("fuel", -0.10);
        mods.putDouble("breeding", 0.0);
        mods.putDouble("infraCost", -0.20);
        mods.putDouble("irrigCost", -0.05);
        mods.putDouble("muniStorage", 0.20);
        mods.putDouble("infraGrowth", 0.22);
        mods.putDouble("effectiveGrowthMult", 1.58);
        out.put("modifiers", mods);
        out.put("climate", buildSampleClimate());

        ListTag parcels = new ListTag();
        for (int i = 0; i < 6; i++) {
            CompoundTag p = new CompoundTag();
            p.putUUID("id", UUID.nameUUIDFromBytes(("P" + i).getBytes()));
            p.putString("name", i == 5 ? "Heated Greenhouse Q1" : "Wheat Sector #" + (i + 1));
            p.putBoolean("quarter", i == 5);
            p.putInt("cx", 140 + (i % 3));
            p.putInt("cz", -82 + (i / 3));
            p.putInt("area", i == 5 ? 64 : 256);
            p.putString("owner", "Municipal");
            parcels.add(p);
        }
        out.put("parcels", parcels);

        ListTag workers = new ListTag();
        for (String wn : List.of("Hasan (Farmer)", "Ali (Farmer)", "Mehmet (Farmer)", "Yusuf (Herdsman)")) {
            CompoundTag w = new CompoundTag();
            w.putUUID("id", UUID.nameUUIDFromBytes(wn.getBytes()));
            w.putString("name", wn);
            w.putString("profession", "workers:farmer");
            w.putString("state", "LOADED");
            workers.add(w);
        }
        out.put("assignedWorkers", workers);

        ListTag vehicles = new ListTag();
        CompoundTag v1 = new CompoundTag();
        v1.putString("kind", "HNA");
        v1.putString("name", "STZ-15/30 Agricultural Tractor");
        v1.putString("posStr", "2254, 68, -1304");
        v1.putLong("ops", 412);
        vehicles.add(v1);
        CompoundTag v2 = new CompoundTag();
        v2.putString("kind", "CREATE");
        v2.putString("name", "Create Mechanical Harvester");
        v2.putString("posStr", "2268, 68, -1298");
        v2.putLong("ops", 1290);
        vehicles.add(v2);
        out.put("vehicles", vehicles);

        CompoundTag live = new CompoundTag();
        live.putBoolean("partialUnloaded", false);
        live.putInt("loadedParcels", 6);
        live.putInt("totalParcels", 6);
        live.putInt("cattle", 18);
        live.putInt("sheep", 26);
        live.putInt("chickens", 34);
        live.putInt("pigs", 14);
        live.putInt("other", 0);
        CompoundTag lo = new CompoundTag();
        lo.putLong("offspring", 28);
        lo.putLong("milk", 42);
        lo.putLong("wool", 56);
        live.put("outputs", lo);
        out.put("livestock", live);

        CompoundTag st = new CompoundTag();
        st.putLong("totalCrops", 2140);
        st.putLong("bonusYield", 554);
        st.putLong("totalLivestock", 126);
        st.putLong("npcDeliveries", 640);
        st.putLong("machineryOps", 1702);
        st.putLong("infraSpent", 780);
        st.putLong("maintPaid", 325);
        st.putLong("subsidies", 240);
        CompoundTag cb = new CompoundTag();
        cb.putLong("minecraft:wheat", 1420);
        cb.putLong("minecraft:potatoes", 480);
        cb.putLong("minecraft:carrots", 240);
        st.put("cropBreakdown", cb);
        ListTag hist = new ListTag();
        int[] daily = {120, 145, 160, 130, 195, 220, 205, 180, 240, 265, 210, 250};
        for (int i = 0; i < daily.length; i++) {
            CompoundTag b = new CompoundTag();
            b.putLong("Day", 850 + i);
            b.putLong("Crops", daily[i]);
            b.putLong("Bonus", Math.round(daily[i] * 0.26));
            b.putLong("P", daily[i] / 4);
            b.putLong("N", daily[i] / 3);
            b.putLong("C", daily[i] / 4);
            b.putLong("H", daily[i] - (daily[i] / 4) * 2 - (daily[i] / 3));
            hist.add(b);
        }
        st.put("history", hist);
        out.put("stats", st);

        return out;
    }

    private static CompoundTag factor(String key, String arg, double delta) {
        CompoundTag t = new CompoundTag();
        t.putString("key", key);
        t.putString("arg", arg);
        t.putDouble("delta", delta);
        return t;
    }

    private static CompoundTag partyRow(String id, String name, String abbr, String color, int seats) {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putString("name", name);
        t.putString("abbr", abbr);
        t.putString("color", color);
        t.putInt("seats", seats);
        return t;
    }

    private static CompoundTag chronRow(String date, String cat, String imp, String title, String desc) {
        CompoundTag t = new CompoundTag();
        t.putString("date", date);
        t.putString("category", cat);
        t.putString("importance", imp);
        t.putString("title", title);
        t.putString("desc", desc);
        return t;
    }

    private static ListTag strList(List<String> src) {
        ListTag l = new ListTag();
        for (String s : src) l.add(StringTag.valueOf(s));
        return l;
    }
}
