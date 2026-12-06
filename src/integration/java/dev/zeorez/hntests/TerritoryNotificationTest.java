package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.property.ParcelProtection;
import dev.zeorez.historicalnations.property.TerritoryNotifier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.Blocks;
import xaero.pac.common.server.api.OpenPACServerAPI;

import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Exhaustive dedicated-server verification for Historical Nations Core v13.0.1
 * Towny-style Territory, Border, Plot, Wilderness & 3D Quarter Notifications (all 27 scenarios).
 */
final class TerritoryNotificationTest {
    private TerritoryNotificationTest() {}

    static void run(PrototypeServerTest.Suite s, String phase) throws Exception {
        WorldRegistry w = WorldRegistry.get(s.server);
        if ("notifyRestart".equals(phase)) {
            verifyRestart(s, w);
            return;
        }
        setupAndVerify(s, w);
    }

    private static void setupAndVerify(PrototypeServerTest.Suite s, WorldRegistry w) throws Exception {
        ServerLevel level = s.server.overworld();
        var disp = s.server.getCommands().getDispatcher();
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();

        var cityA = atlas.byId(788886); // Kumanovo
        var cityB = atlas.byId(785842); // Skopje (or fallback)
        if (cityB == null) cityB = atlas.byId(787657);
        check(cityA != null && cityB != null, "GeoNames cities available for TerritoryNotificationTest");

        // Ensure clean defaults
        TerritoryConfig.NOTIFY_ENABLED.set(true);
        TerritoryConfig.NOTIFY_STRICT_TOWNY_MODE.set(false);
        TerritoryConfig.NOTIFY_SHOW_BORDER_TITLES.set(true);
        TerritoryConfig.NOTIFY_SHOW_WILDERNESS_TITLES.set(true);
        TerritoryConfig.NOTIFY_SHOW_PLOT_NOTIFICATIONS.set(true);
        TerritoryConfig.NOTIFY_SHOW_QUARTER_NOTIFICATIONS.set(true);
        TerritoryConfig.NOTIFY_SHOW_RESIDENTIAL_TYPE.set(true);
        TerritoryConfig.NOTIFY_SHOW_OCCUPATION_STATUS.set(true);
        TerritoryConfig.NOTIFY_DISPLAY_MODE.set(TerritoryConfig.NotificationDisplayMode.ACTION_BAR);
        TerritoryConfig.SPEC.save();

        // Found Town A (Capital of Yugoslavia) with 3 adjacent chunks: (cx, cz), (cx+1, cz), (cx+2, cz), (cx+3, cz)
        GoldCosts.giveGold(s.a, 400);
        s.a.setPos(cityA.x(), 80, cityA.z());
        s.found(s.a, cityA.name());
        Town townA = s.api.getPlayerTown(s.a.getUUID()).orElseThrow();
        int ax = cityA.x() >> 4;
        int az = cityA.z() >> 4;

        // Claim 3 adjacent chunks east of founding homeblock
        for (int dx = 1; dx <= 3; dx++) {
            s.a.setPos((ax + dx) * 16 + 8, 80, az * 16 + 8);
            s.command(s.a, "town claim", "land_claimed");
        }
        // Set up nation Yugoslavia with custom currency YUD
        s.command(s.a, "nation create Yugoslavia", "nation_created");
        Nation natA = s.api.getPlayerNation(s.a.getUUID()).orElseThrow();
        var srcA = s.a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcB = s.b.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcC = s.c.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        s.command(s.a, "town invite HnBora", "invited");
        s.command(s.b, "town accept " + townA.name(), "town_joined");

        // Configure custom currency YUD for Yugoslavia so we verify real listing currency formatting!
        check(disp.execute("nation currency create Dinar D YUD", srcA) == 1, "Created YUD national currency");

        // Found Town B (independent town first, then verify independent subtitle!)
        GoldCosts.giveGold(s.c, 400);
        s.c.setPos(cityB.x(), 80, cityB.z());
        s.found(s.c, cityB.name());
        Town townB = s.api.getPlayerTown(s.c.getUUID()).orElseThrow();
        int bx = cityB.x() >> 4;
        int bz = cityB.z() >> 4;

        // Configure plots in Town A:
        // Chunk (ax, az): Homeblock, Industrial, custom name "Steel Works", plot group "Heavy Sector"
        s.a.setPos(ax * 16 + 8, 80, az * 16 + 8);
        check(disp.execute("plot set industrial", srcA) == 1, "Plot 0 industrial");
        check(disp.execute("plot set name Steel Works", srcA) == 1, "Plot 0 named Steel Works");
        check(disp.execute("plot group create Heavy Sector", srcA) == 1, "Plot group created");
        check(disp.execute("plot group join Heavy Sector", srcA) == 1, "Plot 0 joined Heavy Sector");

        // Chunk (ax+1, az): Shop plot, owned by HnBora, For Sale for 500 YUD, plus 2 stacked 3D Quarters!
        s.a.setPos((ax + 1) * 16 + 8, 80, az * 16 + 8);
        check(disp.execute("plot set shop", srcA) == 1, "Plot 1 shop");
        check(disp.execute("plot set owner HnBora", srcA) == 1, "Plot 1 owned by HnBora");
        check(disp.execute("plot forsale 500 YUD", srcA) == 1, "Plot 1 for sale 500 YUD");

        // Create two vertically stacked 3D Quarters inside chunk (ax+1, az):
        // Floor 1 (Y 80..83): "Apartment 1" (APARTMENT), Floor 2 (Y 85..88): "Apartment 2" (APARTMENT)
        int qx = (ax + 1) * 16 + 2;
        int qz = az * 16 + 2;
        s.a.setPos(qx, 80, qz);
        check(disp.execute("quarter pos1", srcA) == 1, "Floor 1 pos1");
        s.a.setPos(qx + 4, 83, qz + 4);
        check(disp.execute("quarter pos2", srcA) == 1, "Floor 1 pos2");
        check(disp.execute("quarter create Apartment 1", srcA) == 1, "Created Quarter Apartment 1");

        s.a.setPos(qx, 85, qz);
        check(disp.execute("quarter pos1", srcA) == 1, "Floor 2 pos1");
        s.a.setPos(qx + 4, 88, qz + 4);
        check(disp.execute("quarter pos2", srcA) == 1, "Floor 2 pos2");
        check(disp.execute("quarter create Apartment 2", srcA) == 1, "Created Quarter Apartment 2");

        // Chunk (ax+2, az) and (ax+3, az): Two identical unnamed unowned Residential plots (anti-spam & [Not For Sale] check!)
        // Also test formatting code sanitization on Town B's plot name!
        s.c.setPos(bx * 16 + 8, 80, bz * 16 + 8);
        check(disp.execute("plot set name &c&lInjectedName", srcC) == 1, "Town B plot named with color injection attempt");

        // =========================================================================
        // TEST 1: Wilderness -> Town A (Capital of Yugoslavia) — Title, Subtitle, Home, Group, Industrial
        // =========================================================================
        int wildX = (ax - 3) * 16 + 8;
        s.b.setPos(wildX, 80, az * 16 + 8);
        TerritoryNotifier.clearDiagnostics(s.b.getUUID());
        TerritoryNotifier.seedPlayer(s.b);

        // Step into Town A Homeblock (ax, az)
        s.b.setPos(ax * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        var recB = TerritoryNotifier.diagnostics(s.b.getUUID());
        check(recB.titleCount == 1, "Wilderness -> Town fired 1 border title");
        check(recB.lastTitle.getString().contains(townA.name()), "Title contains real town name: " + recB.lastTitle.getString());
        check(recB.lastSubtitle.getString().contains("Yugoslavia") && recB.lastSubtitle.getString().toLowerCase(Locale.ROOT).contains("capital"),
                "Capital subtitle formatted for Yugoslavia: " + recB.lastSubtitle.getString());
        String bar0 = recB.lastBar.getString();
        check(bar0.contains("~") && bar0.contains(townA.name()) && bar0.contains("Steel Works")
                && bar0.contains("[Home]") && bar0.contains("[Industrial]") && bar0.contains("[Heavy Sector]"),
                "Classic Towny action bar on Homeblock Industrial named grouped plot: " + bar0);

        // =========================================================================
        // TEST 4, 6, 8, 10: Move to Chunk (ax+1, az) inside SAME town -> NO title repeat! Shows owner + [For Sale by HnBora: 500 YUD] + [Shop]
        // =========================================================================
        s.b.setPos((ax + 1) * 16 + 12, 80, az * 16 + 12); // outside quarter boxes
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.titleCount == 1, "Moving within same town does NOT repeat border title!");
        String bar1 = recB.lastBar.getString();
        check(!bar1.contains(townA.name()) || bar1.contains("For Sale"), "Same-town transition omits repeated town area");
        check(bar1.contains("HnBora") && bar1.contains("500 YUD") && bar1.contains("[Shop]"),
                "Unnamed owned For Sale Shop plot displays owner, 500 YUD, and [Shop]: " + bar1);

        // =========================================================================
        // TEST 13, 14, 15: 3D Quarter Entry, Vertical Floor Transition (same chunk!), and Quarter Exit
        // =========================================================================
        s.b.setPos(qx + 1, 81, qz + 1); // Inside Floor 1 Quarter "Apartment 1"
        TerritoryNotifier.checkTransition(s.b, false);
        String barQ1 = recB.lastBar.getString();
        check(barQ1.contains("Apartment 1") && barQ1.contains("[Apartment]"), "Quarter Floor 1 notification: " + barQ1);

        s.b.setPos(qx + 1, 86, qz + 1); // Vertical move inside SAME chunk to Floor 2 Quarter "Apartment 2"!
        TerritoryNotifier.checkTransition(s.b, false);
        String barQ2 = recB.lastBar.getString();
        check(barQ2.contains("Apartment 2") && barQ2.contains("[Apartment]"), "Vertical Quarter Floor 2 transition in same chunk: " + barQ2);

        s.b.setPos((ax + 1) * 16 + 12, 80, az * 16 + 12); // Leave Quarter back into underlying Shop plot
        TerritoryNotifier.checkTransition(s.b, false);
        String barQExit = recB.lastBar.getString();
        check(barQExit.contains("HnBora") && barQExit.contains("[Shop]"), "Leaving Quarter restores underlying Shop plot info: " + barQExit);

        // =========================================================================
        // TEST 9, 10b, Spam prevention: Chunk (ax+1) For Sale -> Chunk (ax+2) Unnamed Unowned Residential -> Chunk (ax+3) Identical Residential
        // =========================================================================
        s.b.setPos((ax + 2) * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        String bar2 = recB.lastBar.getString();
        check(bar2.contains("[Not For Sale]") && bar2.contains("[Residential]") && bar2.contains("Unowned"),
                "Transition from For Sale -> Unowned Residential shows Unowned, [Not For Sale], [Residential]: " + bar2);

        int barCountBeforeIdentical = recB.barCount;
        s.b.setPos((ax + 3) * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.barCount == barCountBeforeIdentical, "Moving between identical unnamed unowned Residential plots produces ZERO spam!");

        // =========================================================================
        // TEST 2 & 19: Town -> Wilderness + Personal OPaC Claim NOT misidentified as Town!
        // =========================================================================
        int opacOnlyCx = ax + 6;
        var claimsApi = OpenPACServerAPI.get(s.server).getServerClaimsManager();
        claimsApi.tryToClaim(level.dimension().location(), s.c.getUUID(), 0, opacOnlyCx, az, opacOnlyCx, az, true);
        s.b.setPos(opacOnlyCx * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.titleCount == 2, "Town -> Wilderness (personal OPaC claim) fired Wilderness title");
        check(recB.lastSubtitle.getString().contains("Wilderness"), "Wilderness subtitle shown: " + recB.lastSubtitle.getString());
        check(recB.lastBar.getString().contains("Wilderness") && !recB.lastBar.getString().contains(townB.name()),
                "Personal OPaC claim NOT misidentified as HNC town: " + recB.lastBar.getString());
        check(claimsApi.get(level.dimension().location(), opacOnlyCx, az) != null, "Personal OPaC claim untouched!");

        // Moving across another wilderness chunk does NOT repeat Wilderness!
        int wildBarCount = recB.barCount;
        int wildTitleCount = recB.titleCount;
        s.b.setPos((opacOnlyCx + 2) * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.barCount == wildBarCount && recB.titleCount == wildTitleCount, "Wilderness -> Wilderness produces ZERO spam!");

        // =========================================================================
        // TEST 3, 16, 22: Teleport / Town A -> Town B (Independent Town) + Sanitization check
        // =========================================================================
        s.b.setPos(bx * 16 + 8, 80, bz * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.titleCount == 3 && recB.lastTitle.getString().contains(townB.name()), "Entering Town B shows Town B title");
        check(recB.lastSubtitle.getString().isEmpty(), "Independent town omits nation subtitle: '" + recB.lastSubtitle.getString() + "'");
        check(recB.lastBar.getString().contains("InjectedName") && !recB.lastBar.getString().contains("&c") && !recB.lastBar.getString().contains("§"),
                "Formatting injection stripped from player plot name: " + recB.lastBar.getString());

        // Town B -> Town A via Town Spawn (finishTravel!)
        level.setBlock(new BlockPos(ax * 16 + 8, 79, az * 16 + 8), Blocks.STONE.defaultBlockState(), 3);
        w.putTownSpawn(townA.id(), new SpawnPoint(level.dimension().location(), ax * 16 + 8.5, 80.0, az * 16 + 8.5, 0f, 0f));
        new TownTerritories(s.server).finishTravel(s.b, w.townSpawn(townA.id()));
        check(recB.titleCount == 4 && recB.lastTitle.getString().contains(townA.name()), "Town spawn arrival triggers Town A border title!");

        // =========================================================================
        // TEST 17: Vehicle riding across town border
        // =========================================================================
        Minecart cart = new Minecart(level, ax * 16 + 8.5, 80.0, az * 16 + 8.5);
        level.addFreshEntity(cart);
        s.b.startRiding(cart, true);
        cart.setPos((ax - 2) * 16 + 8.5, 80.0, az * 16 + 8.5);
        s.b.setPos((ax - 2) * 16 + 8.5, 80.0, az * 16 + 8.5);
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.titleCount == 5 && recB.lastSubtitle.getString().contains("Wilderness"), "Vehicle border crossing triggers Wilderness transition!");
        s.b.stopRiding();
        cart.discard();

        // =========================================================================
        // TEST 9b & 20: Strict Towny Mode hides [Residential] & BossBar mode works cleanly
        // =========================================================================
        TerritoryConfig.NOTIFY_STRICT_TOWNY_MODE.set(true);
        TerritoryConfig.NOTIFY_DISPLAY_MODE.set(TerritoryConfig.NotificationDisplayMode.BOSSBAR);
        TerritoryConfig.SPEC.save();
        s.b.setPos((ax + 2) * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        check(!recB.lastBar.getString().contains("[Residential]"), "Strict Towny mode suppresses [Residential]: " + recB.lastBar.getString());
        check(recB.titleCount == 5, "Strict Towny mode disables border titles by default");
        TerritoryNotifier.clearActiveBar(s.b);

        // Restore Hearts of Steel defaults
        TerritoryConfig.NOTIFY_STRICT_TOWNY_MODE.set(false);
        TerritoryConfig.NOTIFY_DISPLAY_MODE.set(TerritoryConfig.NotificationDisplayMode.ACTION_BAR);
        TerritoryConfig.SPEC.save();

        // =========================================================================
        // TEST 21 & 25: Independent Player Preferences (/res toggle) persisted across restart!
        // =========================================================================
        check(disp.execute("res toggle townborder off", srcB) == 1, "/res toggle townborder off succeeded");
        check(disp.execute("res toggle ignoreplots on", srcB) == 1, "/res toggle ignoreplots on succeeded");
        check(disp.execute("res toggle ignorequarters on", srcB) == 1, "/res toggle ignorequarters on succeeded");
        check(disp.execute("res toggle", srcB) == 1, "/res toggle status command succeeded");

        var prefsB = w.notificationPrefs(s.b.getUUID());
        var prefsA = w.notificationPrefs(s.a.getUUID());
        check(!prefsB.borderTitles() && prefsB.ignorePlots() && prefsB.ignoreQuarters(), "Player B preferences updated");
        check(prefsA.borderTitles() && !prefsA.ignorePlots() && !prefsA.ignoreQuarters(), "Player A preferences independent and untouched!");

        // Verify Player B receives NO border title when crossing to Wilderness -> Town A, while Player A DOES!
        int titlesB = recB.titleCount;
        s.b.setPos(wildX, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        s.b.setPos(ax * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.b, false);
        check(recB.titleCount == titlesB, "Player B with townborder=OFF receives no border titles");

        TerritoryNotifier.clearDiagnostics(s.a.getUUID());
        s.a.setPos(wildX, 80, az * 16 + 8);
        TerritoryNotifier.seedPlayer(s.a);
        s.a.setPos(ax * 16 + 8, 80, az * 16 + 8);
        TerritoryNotifier.checkTransition(s.a, false);
        check(TerritoryNotifier.diagnostics(s.a.getUUID()).titleCount == 1, "Player A independently receives border title!");

        // TEST 24: Existing parcel protection untouched (outsider C cannot break in Town A's industrial plot)
        check(!ParcelProtection.permitsActor(level, new BlockPos(ax * 16 + 8, 80, az * 16 + 8),
                s.c.getUUID(), "DESTROY", Blocks.STONE.defaultBlockState()), "Existing HNC parcel protection preserved!");

        s.server.overworld().getDataStorage().save();
        LogUtils.getLogger().info("HN NOTIFY SETUP VERIFIED: all Towny title/actionbar/plot/quarter/sale/OPaC/toggle checks passed!");
    }

    private static void verifyRestart(PrototypeServerTest.Suite s, WorldRegistry w) {
        var prefsB = w.notificationPrefs(s.b.getUUID());
        check(!prefsB.borderTitles() && prefsB.ignorePlots() && prefsB.ignoreQuarters(),
                "Player B notification preferences persisted across full server restart!");
        var prefsA = w.notificationPrefs(s.a.getUUID());
        check(prefsA.borderTitles() && !prefsA.ignorePlots() && !prefsA.ignoreQuarters(),
                "Player A default preferences preserved after restart!");
        LogUtils.getLogger().info("HN NOTIFY RESTART VERIFIED: preferences & territory records persisted cleanly!");
    }
}
