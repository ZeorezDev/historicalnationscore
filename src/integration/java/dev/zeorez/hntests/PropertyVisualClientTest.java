package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.client.PlotManagementScreen;
import dev.zeorez.historicalnations.client.PropertyMarketScreen;
import dev.zeorez.historicalnations.ideology.IdeologyRegistry;
import dev.zeorez.historicalnations.property.PropertyNetwork.MarketTab;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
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
 * Live Forge 1.20.1 client visual screenshot verification for the Universal Plot Management GUI
 * (all key sections & plot types) and Property Market Directory in BOTH English (en_us) and
 * Turkish (tr_tr) across GUI Scale 2 (1280x720) and GUI Scale 3 (compact).
 *
 * Run via: gradlew.bat runClient -PhnTestClient=HnNetA -PhnPropertyVisualTest
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class PropertyVisualClientTest {
    private static final File DIR = new File("D:/historicalnationscore/build/property-visual");

    private record Shot(String lang, int scale, String id) {}

    private static final List<Shot> SHOTS = List.of(
            // English — GUI Scale 2 (1280x720 -> 640x360 logical)
            new Shot("en_us", 2, "plot_overview_apartment"),
            new Shot("en_us", 2, "plot_ownership_communism"),
            new Shot("en_us", 2, "plot_sale_breakdown"),
            new Shot("en_us", 2, "plot_rental_active"),
            new Shot("en_us", 2, "plot_allocation_housing"),
            new Shot("en_us", 2, "plot_func_arena"),
            new Shot("en_us", 2, "plot_func_station"),
            new Shot("en_us", 2, "plot_permissions_matrix"),
            new Shot("en_us", 2, "plot_history"),
            new Shot("en_us", 2, "property_market_sale"),
            // Turkish — GUI Scale 2
            new Shot("tr_tr", 2, "plot_overview_apartment"),
            new Shot("tr_tr", 2, "plot_ownership_communism"),
            new Shot("tr_tr", 2, "plot_sale_breakdown"),
            new Shot("tr_tr", 2, "property_market_sale"),
            // Compact layout verification — GUI Scale 3
            new Shot("en_us", 3, "plot_overview_apartment"),
            new Shot("en_us", 3, "property_market_sale")
    );

    private static int step = -1;
    private static int wait = 0;
    private static String lastShown = "";

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.propertyVisual") || event.phase != TickEvent.Phase.END) return;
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
            LogUtils.getLogger().info("HN PROPERTY VISUAL DONE {}", DIR.getAbsolutePath());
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
            switch (shot.id()) {
                case "plot_overview_apartment" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("APARTMENT", "MUNICIPAL", "SOCIAL_DEMOCRACY", true, false, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.OVERVIEW);
                    mc.setScreen(s);
                }
                case "plot_ownership_communism" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("INDUSTRIAL", "COLLECTIVE", "COMMUNISM", false, false, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.OWNERSHIP);
                    mc.setScreen(s);
                }
                case "plot_sale_breakdown" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("SHOP", "PRIVATE", "LIBERALISM", false, true, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.SALE);
                    mc.setScreen(s);
                }
                case "plot_rental_active" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("RESIDENTIAL", "PRIVATE", "SOCIAL_DEMOCRACY", false, false, true));
                    s.selectSectionForPreview(PlotManagementScreen.Section.RENTAL);
                    mc.setScreen(s);
                }
                case "plot_allocation_housing" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("APARTMENT", "MUNICIPAL", "COMMUNISM", true, false, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.ALLOCATION);
                    mc.setScreen(s);
                }
                case "plot_func_arena" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("ARENA", "MUNICIPAL", "NATIONALISM", false, false, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.FUNCTIONALITY);
                    mc.setScreen(s);
                }
                case "plot_func_station" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("STATION", "STATE", "SOCIALISM", false, false, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.FUNCTIONALITY);
                    mc.setScreen(s);
                }
                case "plot_permissions_matrix" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("RESIDENTIAL", "PRIVATE", "CONSERVATISM", false, false, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.PERMISSIONS);
                    mc.setScreen(s);
                }
                case "plot_history" -> {
                    PlotManagementScreen s = new PlotManagementScreen(null, samplePlot("SHOP", "PRIVATE", "LIBERALISM", false, true, false));
                    s.selectSectionForPreview(PlotManagementScreen.Section.HISTORY);
                    mc.setScreen(s);
                }
                case "property_market_sale" -> {
                    PropertyMarketScreen s = new PropertyMarketScreen(null, sampleMarket());
                    s.selectTabForPreview(MarketTab.FOR_SALE);
                    mc.setScreen(s);
                }
            }
            lastShown = fileName;
            wait = 8;
            return;
        }

        Screenshot.grab(DIR, fileName, mc.getMainRenderTarget(), msg -> {});
        LogUtils.getLogger().info("HN PROPERTY SHOT SAVED {}", fileName);
        step++;
        wait = 4;
    }

    private static CompoundTag samplePlot(String kind, String model, String ideo, boolean withAlloc, boolean forSale, boolean withRental) {
        CompoundTag t = new CompoundTag();
        t.putUUID("parcelId", UUID.randomUUID());
        t.putString("name", switch (kind) {
            case "APARTMENT" -> "Kizilay Residence #4B";
            case "INDUSTRIAL" -> "Eregli Steel Works";
            case "SHOP" -> "Grand Bazaar Emporium";
            case "ARENA" -> "Ankara Martial Arena";
            case "STATION" -> "Haydarpasa Rail Hub";
            default -> "Cankaya Villa #12";
        });
        t.putString("kind", kind);
        t.putBoolean("isQuarter", "APARTMENT".equals(kind) || "STATION".equals(kind));
        t.putUUID("townId", UUID.randomUUID());
        t.putString("townName", "Ankara");
        t.putString("nationName", "Turkey");
        t.putString("ideology", ideo);
        t.putString("histDate", "14 May, 1938");
        t.putInt("blockX", 4120);
        t.putInt("blockY", 68);
        t.putInt("blockZ", -2890);
        t.putInt("areaBlocks", "APARTMENT".equals(kind) ? 64 : 256);
        t.putLong("revision", 4L);
        t.putString("ownershipModel", model);
        t.putString("ownerLabel", "PRIVATE".equals(model) ? "Zeorez17" : ("COLLECTIVE".equals(model) ? "Anatolian Steel Co-op" : "Ankara"));
        t.putBoolean("canManage", true);
        t.putBoolean("canSellTransfer", true);
        t.putBoolean("canManageRentals", true);
        t.putBoolean("canManageFunction", true);
        t.putBoolean("isGovOfficial", true);
        t.putBoolean("operational", true);
        t.putString("statusKey", "hn.property.status.operational");

        CompoundTag perm = new CompoundTag();
        boolean commProd = "COMMUNISM".equals(ideo) && ("INDUSTRIAL".equals(kind) || "FARM".equals(kind) || "SHOP".equals(kind));
        perm.putBoolean("PRIVATE", !commProd);
        perm.putBoolean("MUNICIPAL", true);
        perm.putBoolean("STATE", true);
        perm.putBoolean("COLLECTIVE", true);
        t.put("permittedModels", perm);

        CompoundTag pol = new CompoundTag();
        pol.putBoolean("allowSales", !commProd);
        pol.putBoolean("allowRentals", true);
        pol.putBoolean("allowForeignBuy", "LIBERALISM".equals(ideo));
        pol.putBoolean("allowPublicHousing", true);
        pol.putInt("saleTaxBps", "LIBERALISM".equals(ideo) ? 200 : 600);
        pol.putInt("rentalTaxBps", 500);
        pol.putLong("rentCap", "COMMUNISM".equals(ideo) ? 150L : ("SOCIAL_DEMOCRACY".equals(ideo) ? 500L : 0L));
        t.put("policy", pol);

        ListTag bonuses = new ListTag();
        bonuses.add(StringTag.valueOf("Beds: 4 | NPC Residents: 3"));
        bonuses.add(StringTag.valueOf("Funded Public Housing (+Stability)"));
        bonuses.add(StringTag.valueOf("National Ideology Active: " + ideo));
        t.put("bonuses", bonuses);
        t.put("missing", new ListTag());

        ListTag curs = new ListTag();
        curs.add(StringTag.valueOf("TRL"));
        curs.add(StringTag.valueOf("TRY"));
        t.put("currencies", curs);
        t.putString("defaultCurrency", "TRL");
        CompoundTag bals = new CompoundTag();
        bals.putLong("TRL", 3500L);
        bals.putLong("TRY", 1200L);
        t.put("viewerBalances", bals);

        CompoundTag sale = new CompoundTag();
        sale.putBoolean("listed", forSale);
        sale.putLong("basePrice", 1200L);
        sale.putString("currency", "TRL");
        sale.putInt("taxBps", 200);
        sale.putLong("tax", 24L);
        sale.putLong("total", 1224L);
        sale.putBoolean("hasActiveRental", true);
        sale.putBoolean("eligible", true);
        t.put("sale", sale);

        CompoundTag col = new CompoundTag();
        col.putString("name", "Anatolian Steel Co-op");
        col.putLong("balance", 840L);
        col.putString("currency", "TRL");
        ListTag members = new ListTag();
        for (String[] m : new String[][]{{"Zeorez17", "DIRECTOR"}, {"Kemal", "MANAGER"}, {"Mehmet", "MEMBER"}}) {
            CompoundTag mr = new CompoundTag();
            mr.putUUID("id", UUID.randomUUID());
            mr.putString("name", m[0]);
            mr.putString("role", m[1]);
            members.add(mr);
        }
        col.put("members", members);
        t.put("collective", col);

        if (withRental) {
            CompoundTag rc = new CompoundTag();
            rc.putString("tenantName", "Ismet");
            rc.putString("Status", "ACTIVE");
            rc.putInt("PaidIntervals", 2);
            rc.putInt("TotalIntervals", 6);
            rc.putLong("Rent", 120L);
            rc.putString("Currency", "TRL");
            rc.putInt("IntervalDays", 7);
            rc.putLong("escrowHeld", 240L);
            rc.putBoolean("HistCal", true);
            rc.putLong("NextDueHist", -11500L);
            rc.putLong("curHistDay", -11505L);
            rc.putBoolean("isViewerTenant", true);
            rc.putBoolean("AutoRenew", true);
            ListTag ph = new ListTag();
            ph.add(StringTag.valueOf("1938-05-07 | Rent paid 120 + tax 6 TRL (auto)"));
            ph.add(StringTag.valueOf("1938-04-30 | Initial rent 120 + tax 6 + deposit 240 TRL"));
            rc.put("PayHist", ph);
            t.put("activeRental", rc);
        }

        if (withAlloc) {
            CompoundTag al = new CompoundTag();
            al.putString("recipientName", "Ayse");
            al.putString("Mode", "SUBSIDIZED_HOUSING");
            al.putLong("Subsidy", 25L);
            al.putString("Currency", "TRL");
            al.putBoolean("Funded", true);
            al.putBoolean("isViewerRecipient", false);
            t.put("allocation", al);
        }

        CompoundTag fn = new CompoundTag();
        fn.putInt("beds", 4);
        fn.putInt("npcResidents", 3);
        fn.putBoolean("ArenaPvp", true);
        fn.putBoolean("ArenaKeepInv", true);
        fn.putBoolean("ArenaNonLethal", true);
        fn.putBoolean("ArenaOptIn", true);
        fn.putInt("arenaParticipantCount", 6);
        fn.putString("StaMode", "RAIL");
        fn.putString("StaRoute", "Ankara-Istanbul Express");
        fn.putLong("StaFee", 15L);
        fn.putLong("StaDepotPos", new net.minecraft.core.BlockPos(4122, 68, -2888).asLong());
        t.put("function", fn);

        ListTag tr = new ListTag();
        for (String name : List.of("Kemal", "Ismet")) {
            CompoundTag row = new CompoundTag();
            row.putUUID("id", UUID.randomUUID());
            row.putString("name", name);
            tr.add(row);
        }
        t.put("trusted", tr);
        CompoundTag rules = new CompoundTag();
        rules.putBoolean("INTERACT.CITIZEN", true);
        rules.putBoolean("BUILD.TRUSTED", true);
        rules.putBoolean("DESTROY.OUTSIDER", false);
        t.put("rules", rules);

        ListTag hist = new ListTag();
        for (String[] h : new String[][]{
                {"SALE", "1938-05-12", "Zeorez17", "Listed for sale at 1200 TRL"},
                {"RENT_PAYMENT", "1938-05-07", "Ismet", "Rent payment #2 (120 TRL)"},
                {"OWNERSHIP", "1938-04-20", "Zeorez17", "MUNICIPAL -> PRIVATE"},
                {"ALLOCATION", "1938-03-15", "Ankara", "Subsidized housing allocated"}
        }) {
            CompoundTag hr = new CompoundTag();
            hr.putString("Cat", h[0]);
            hr.putString("HistDate", h[1]);
            hr.putString("actorName", h[2]);
            hr.putString("Sum", h[3]);
            hist.add(hr);
        }
        t.put("history", hist);
        return t;
    }

    private static CompoundTag sampleMarket() {
        CompoundTag root = new CompoundTag();
        root.putString("tab", "FOR_SALE");
        ListTag curs = new ListTag();
        curs.add(StringTag.valueOf("TRL"));
        curs.add(StringTag.valueOf("GOLD"));
        root.put("currencies", curs);

        ListTag entries = new ListTag();
        Object[][] rows = {
                {"Kizilay Residence #4B", "APARTMENT", true, "MUNICIPAL", "Ankara", "Turkey", 450L, "TRL", 4120, -2890},
                {"Grand Bazaar Corner", "SHOP", false, "PRIVATE", "Istanbul", "Turkey", 1200L, "TRL", 3840, -2710},
                {"Anatolian Collective #3", "FARM", false, "COLLECTIVE", "Konya", "Turkey", 850L, "TRL", 4080, -3050},
                {"Izmir Harbor Warehouse", "INDUSTRIAL", false, "STATE", "Izmir", "Turkey", 2400L, "TRL", 3610, -3010},
                {"Bosphorus Grand Inn", "INN", false, "PRIVATE", "Istanbul", "Turkey", 600L, "GOLD", 3855, -2702},
                {"Haydarpasa Rail Depot", "STATION", true, "STATE", "Istanbul", "Turkey", 900L, "TRL", 3862, -2714}
        };
        for (Object[] r : rows) {
            CompoundTag row = new CompoundTag();
            row.putUUID("parcelId", UUID.randomUUID());
            row.putString("name", (String) r[0]);
            row.putString("kind", (String) r[1]);
            row.putBoolean("isQuarter", (Boolean) r[2]);
            row.putString("ownership", (String) r[3]);
            row.putUUID("townId", UUID.randomUUID());
            row.putString("townName", (String) r[4]);
            row.putString("nationName", (String) r[5]);
            row.putLong("price", (Long) r[6]);
            row.putString("currency", (String) r[7]);
            row.putBoolean("forSale", true);
            row.putInt("blockX", (Integer) r[8]);
            row.putInt("blockY", 68);
            row.putInt("blockZ", (Integer) r[9]);
            entries.add(row);
        }
        root.put("entries", entries);
        root.putInt("total", entries.size());
        return root;
    }
}
