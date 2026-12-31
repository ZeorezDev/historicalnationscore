package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateCompat;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.gui.CityNetwork;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.industry.*;
import dev.zeorez.historicalnations.industry.FactoryRegistry.*;
import dev.zeorez.historicalnations.property.ParcelProtection;
import dev.zeorez.historicalnations.property.PropertyBook;
import dev.zeorez.historicalnations.shop.ShopModels;
import dev.zeorez.historicalnations.shop.ShopService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Comprehensive dedicated-server integration test suite for v12.5.0 + v12.6.0 + v12.7.0.
 * Zero direct Create imports in this class so industryAbsent boots cleanly without Create JAR.
 */
final class IndustryTest {
    static void run(PrototypeServerTest.Suite s, String phase) throws Exception {
        if (phase.equals("industryAbsent")) {
            check(!CreateCompat.isCreateLoaded(), "Create must be absent in industryAbsent phase");
            check(s.api.getPlayerTown(s.a.getUUID()).isEmpty(), "Base HNC registry operational without Create");
            var dispatcher = s.server.getCommands().getDispatcher();
            var src = s.a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
            var cityA = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas().byId(788886);
            check(cityA != null, "Kumanovo GeoNames city loaded");
            GoldCosts.giveGold(s.a, 100);
            s.a.setPos(cityA.x(), 80, cityA.z());
            s.found(s.a, cityA.name());
            check(dispatcher.execute("plot set industrial", src) == 1, "Existing /plot set industrial works without Create");
            boolean factoryRejected = false;
            try {
                dispatcher.execute("factory list", src);
            } catch (Exception expected) {
                factoryRejected = true;
            }
            check(factoryRejected, "/factory commands safely disabled when Create is absent");
            LogUtils.getLogger().info("HN INDUSTRY ABSENT VERIFIED: zero NoClassDefFoundError, HNC core intact");
            return;
        }

        check(CreateCompat.isCreateLoaded(), "Create 6.0.8 must be loaded for " + phase);
        var book = FactoryRegistry.get(s.server);
        var data = WorldRegistry.get(s.server);

        if (phase.equals("industryRestart")) {
            var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();
            var cityA = atlas.byId(788886);
            int baseX = (cityA.x() >> 4) * 16 + 8;
            int baseZ = (cityA.z() >> 4) * 16 + 8;
            check(book.factories.size() >= 2, "Persisted factories after full server restart: " + book.factories.size());
            var kumanovo = book.factories.values().stream()
                    .filter(f -> f.name.equals("Kumanovo Steel Works")).findFirst().orElseThrow();
            check(kumanovo.sector == Sector.METALLURGY, "Persisted factory sector");
            check(kumanovo.ownership == Ownership.MUNICIPAL, "Persisted municipal ownership");
            check(kumanovo.approval == Approval.APPROVED && kumanovo.approvedLand.equals(kumanovo.land.keySet()),
                    "Persisted admin approval");
            check(!FactoryApproval.holdsPower(s.server.overworld(), new BlockPos(baseX, 80, baseZ)), "Approved power after restart");
            check(kumanovo.total() >= 4, "Persisted verified total production: " + kumanovo.total());
            check(kumanovo.recent(24) >= 4, "Persisted 24h production: " + kumanovo.recent(24));
            check(kumanovo.recent(168) >= 4, "Persisted 7d production: " + kumanovo.recent(168));
            check(kumanovo.machines.size() >= 1, "Persisted machine index: " + kumanovo.machines.size());
            check(!book.adminAuditLog.isEmpty(), "Persisted admin audit log");
            var pressPos = new BlockPos(baseX, 80, baseZ);
            var blockId = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(
                    s.server.overworld().getBlockState(pressPos).getBlock());
            check(blockId != null && blockId.toString().equals("create:mechanical_press"),
                    "Physical Create block preserved after restart");
            LogUtils.getLogger().info("HN INDUSTRY RESTART VERIFIED: factories={}, prod={}, machines={}, audit={}",
                    book.factories.size(), kumanovo.total(), kumanovo.machines.size(), book.adminAuditLog.size());
            return;
        }

        ServerLevel level = s.server.overworld();
        ResourceLocation dim = level.dimension().location();
        var dispatcher = s.server.getCommands().getDispatcher();
        var srcA = s.a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcB = s.b.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcC = s.c.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcD = s.d.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var opSrc = s.a.createCommandSourceStack().withPermission(4).withSuppressedOutput();

        // 1. Setup Town A (Kumanovo -> Yugoslavia) and Town B (Skopje -> Bulgaria) at real GeoNames Earth coordinates
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();
        var cityA = atlas.byId(788886); // Kumanovo
        var cityB = atlas.byId(785842); // Skopje
        check(cityA != null && cityB != null, "Real GeoNames cities loaded");
        int baseX = (cityA.x() >> 4) * 16 + 8;
        int baseZ = (cityA.z() >> 4) * 16 + 8;
        int rivalX = (cityB.x() >> 4) * 16 + 8;
        int rivalZ = (cityB.z() >> 4) * 16 + 8;

        s.a.setPos(cityA.x(), 80, cityA.z());
        GoldCosts.giveGold(s.a, 400);
        s.found(s.a, cityA.name());
        s.command(s.a, "nation create Yugoslavia", "nation_created");
        var townA = s.api.getPlayerTown(s.a.getUUID()).orElseThrow();
        var nationA = s.api.getPlayerNation(s.a.getUUID()).orElseThrow();

        s.command(s.a, "town invite HnBora", "invited");
        s.command(s.b, "town accept " + cityA.name(), "town_joined");
        s.command(s.a, "town invite HnCem", "invited");
        s.command(s.c, "town accept " + cityA.name(), "town_joined");

        s.a.setPos(baseX + 16, 80, baseZ); // adjacent chunk (+1, 0)
        s.command(s.a, "town claim", "land_claimed");
        s.a.setPos(baseX + 32, 80, baseZ); // adjacent chunk (+2, 0)
        s.command(s.a, "town claim", "land_claimed");
        s.a.setPos(baseX, 80, baseZ + 16); // adjacent chunk (0, +1)
        s.command(s.a, "town claim", "land_claimed");

        // Setup rival Town B (Skopje -> Bulgaria) via real GeoNames founding
        s.d.setPos(cityB.x(), 80, cityB.z());
        GoldCosts.giveGold(s.d, 400);
        s.found(s.d, cityB.name());
        s.command(s.d, "nation create Bulgaria", "nation_created");
        UUID townBId = s.api.getPlayerTown(s.d.getUUID()).orElseThrow().id();
        UUID nationBId = s.api.getPlayerNation(s.d.getUUID()).orElseThrow().id();

        // 2. Run Create 6.0.8 specific zoning, 3D quarter, security, war & production verification
        IndustryCreateChecks.runAll(s, level, dim, data, book, baseX, baseZ, rivalX, rivalZ,
                townA.id(), nationA.id(), townBId, nationBId,
                srcA, srcB, srcC, srcD, opSrc);

        // 3. Test Factory Employment, Roles, Granular Permissions, Independent Trust Preservation
        s.a.setPos(baseX, 80, baseZ);
        var kumanovo = book.factories.values().stream()
                .filter(f -> f.name.equals("Kumanovo Steel Works")).findFirst().orElseThrow();

        s.a.setPos(baseX, 100, baseZ + 16);
        check(dispatcher.execute("plot trust add HnCem", srcA) == 1, "Independent plot trust granted to HnCem");
        var trustParcelBefore = PropertyBook.effectiveParcel(s.server, dim, new BlockPos(baseX, 100, baseZ + 16)).orElseThrow();
        check(trustParcelBefore.trusted().contains(s.c.getUUID()), "HnCem trusted on independent parcel");

        s.a.setPos(baseX, 80, baseZ);
        check(dispatcher.execute("factory staff invite HnCem", srcA) == 1, "Factory staff invite");
        check(dispatcher.execute("factory staff accept " + kumanovo.id, srcC) == 1, "Factory staff accept");
        check(kumanovo.staff.get(s.c.getUUID()) == Role.WORKER, "Default role WORKER");
        check(ParcelProtection.permitsActor(level, new BlockPos(baseX, 80, baseZ), s.c.getUUID(), "INTERACT", Blocks.STONE.defaultBlockState()),
                "Factory employee granted scoped parcel access");
        check(dispatcher.execute("factory staff role HnCem engineer", srcA) == 1, "Role updated to ENGINEER");
        check(kumanovo.staff.get(s.c.getUUID()) == Role.ENGINEER, "ENGINEER role persisted");
        check(dispatcher.execute("factory staff perm HnCem manage_employees true", srcA) == 1, "Granular perm override allow");
        check(kumanovo.hasPermission(data, s.c.getUUID(), Permission.MANAGE_EMPLOYEES), "Override granted MANAGE_EMPLOYEES");

        // 4. Test Optional Salaries (default disabled -> enable -> offer -> accept -> single payout -> no double payout -> cancel)
        check(!TerritoryConfig.INDUSTRY_ENABLE_AUTOMATIC_SALARIES.get(), "Automatic salaries disabled by default");
        TerritoryConfig.INDUSTRY_ENABLE_AUTOMATIC_SALARIES.set(true);
        TerritoryConfig.SPEC.save();
        try {
            var econ = dev.zeorez.historicalnations.api.EconomyApi.get(s.server);
            String cur = dev.zeorez.historicalnations.api.EconomyApi.REFERENCE;
            check(dispatcher.execute("economy give town " + cityA.name() + " 500 funding", s.server.createCommandSourceStack()) == 1,
                    "Funded town bank for payroll test");
            long townBalBefore = econ.getTownBalance(townA.id(), cur);
            long empBalBefore = econ.getBalance(s.c.getUUID(), cur);
            TerritoryConfig.INDUSTRY_ENABLE_AUTOMATIC_SALARIES.set(true);
            check(dispatcher.execute("factory salary offer HnCem 50 " + cur + " 1", srcA) == 1, "Salary offer");
            s.c.setPos(baseX, 80, baseZ);
            check(dispatcher.execute("factory salary accept", srcC) == 1, "Salary accept");
            var contract = kumanovo.contracts.getCompound(s.c.getUUID().toString());
            contract.putLong("due", System.currentTimeMillis() - 10_000L);
            kumanovo.contracts.put(s.c.getUUID().toString(), contract);
            FactoryPayroll.runDuePayouts(s.server, System.currentTimeMillis());
            check(econ.getTownBalance(townA.id(), cur) == townBalBefore - 50L,
                    "Town bank debited exact salary (no minting)");
            check(econ.getBalance(s.c.getUUID(), cur) == empBalBefore + 50L,
                    "Employee wallet credited exact salary");
            FactoryPayroll.runDuePayouts(s.server, System.currentTimeMillis());
            check(econ.getBalance(s.c.getUUID(), cur) == empBalBefore + 50L,
                    "Double payout prevented");
            check(dispatcher.execute("factory salary cancel HnCem", srcA) == 1, "Salary contract cancelled");
        } finally {
            TerritoryConfig.INDUSTRY_ENABLE_AUTOMATIC_SALARIES.set(false);
            TerritoryConfig.SPEC.save();
        }

        // Remove staff and verify independent /plot trust on (0, +1) was NOT wiped!
        check(dispatcher.execute("factory staff remove HnCem", srcA) == 1, "Factory staff remove");
        check(!kumanovo.staff.containsKey(s.c.getUUID()), "HnCem removed from factory");
        var trustParcelAfter = PropertyBook.effectiveParcel(s.server, dim, new BlockPos(baseX, 100, baseZ + 16)).orElseThrow();
        check(trustParcelAfter.trusted().contains(s.c.getUUID()), "Independent /plot trust preserved after factory dismissal");

        // 5. Test Shop Chest Protection + Linked Factory Verified Restocking
        s.a.setPos(baseX + 32, 80, baseZ); // chunk (+2, 0)
        check(dispatcher.execute("plot set shop", srcA) == 1, "Shop plot created");
        BlockPos shopChestPos = new BlockPos(baseX + 32, 80, baseZ);
        level.setBlockAndUpdate(shopChestPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(shopChestPos.above(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(shopChestPos, Blocks.CHEST.defaultBlockState());
        ShopModels.PlayerShop shop = ShopService.createShopCommit(
                s.a, level, shopChestPos, new ItemStack(Items.IRON_INGOT), 5L, "GOLD");
        check(shop != null, "Real PlayerShop created on SHOP plot");
        var chestBe = (ChestBlockEntity) level.getBlockEntity(shopChestPos);
        chestBe.setItem(0, new ItemStack(Items.IRON_INGOT, 10));
        // Unverified automation receives empty capability (completely blocked)
        check(!chestBe.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).isPresent(),
                "Unverified automation blocked from Shop chest capability");

        // Foreign automation actor also blocked
        IndustryBridge.runWithAutomationActor(s.d.getUUID(), () -> {
            check(!chestBe.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).isPresent(),
                    "Foreign automation actor blocked from Shop chest capability");
        });

        // Verified owner actor gets insert-only capability: extraction ALWAYS blocked, restock insertion ALLOWED
        IndustryBridge.runWithAutomationActor(s.a.getUUID(), () -> {
            var cap = chestBe.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP)
                    .orElseThrow(() -> new AssertionError("Owner verified automation missing insert-only handler"));
            check(cap.extractItem(0, 1, false).isEmpty(), "Shop chest automation extraction ALWAYS blocked");
            ItemStack rem = cap.insertItem(0, new ItemStack(Items.IRON_INGOT, 2), false);
            check(rem.isEmpty() && chestBe.getItem(0).getCount() == 12, "Owner verified automation restock allowed");
        });
        kumanovo.linkedShops.add(shop.shopId);
        check(IndustryBridge.canAutomationRestockShop(level, data, shop, s.a.getUUID()), "Linked factory restock permitted");

        // 6. Test Town & Nation Industry Stats, Anti-Spam Industrial Power, 7 Directory Sorts, City Telemetry, Admin Commands
        var townSum = IndustryStats.town(data, townA.id());
        var nationSum = IndustryStats.nation(data, nationA.id());
        check(townSum.registeredFactories() >= 2, "Town summary registered factories: " + townSum.registeredFactories());
        check(townSum.production24h() >= 4, "Town summary 24h production: " + townSum.production24h());
        check(nationSum.industrialPower() > 0, "Nation Industrial Power > 0: " + nationSum.industrialPower());

        // Anti-spam ranking test: 100 idle presses (0 production) must score LESS than 1 active producing factory!
        Factory spamFactory = new Factory(UUID.randomUUID(), townBId, s.d.getUUID(), Ownership.PRIVATE,
                "Idle Spam Plant", System.currentTimeMillis(), new CompoundTag());
        spamFactory.sector = Sector.GENERAL;
        for (int i = 0; i < 100; i++) {
            MachineRecord mr = new MachineRecord(dim.toString(), 328 + i, 80, 8, "create:mechanical_press", "HEAVY_INDUSTRIAL");
            mr.state = MachineState.IDLE;
            spamFactory.machines.put(mr.key(), mr);
        }
        long spamPower = IndustryStats.computeIndustrialPower(List.of(spamFactory));
        long activePower = IndustryStats.computeIndustrialPower(List.of(kumanovo));
        check(activePower > spamPower, "Active producing factory (" + activePower + ") outranks 100 idle presses (" + spamPower + ")");

        for (PanelQuery.Sort sort : List.of(
                PanelQuery.Sort.FACTORIES, PanelQuery.Sort.ACTIVE_FACTORIES, PanelQuery.Sort.INDUSTRIAL_LAND,
                PanelQuery.Sort.WORKFORCE, PanelQuery.Sort.MACHINES, PanelQuery.Sort.PRODUCTION, PanelQuery.Sort.INDUSTRIAL_POWER)) {
            CompoundTag nPage = PoliticalPanel.page(s.a, new PanelQuery(PanelQuery.View.NATIONS, null, sort, true, "", 0, 6, 1));
            check(nPage.getList("rows", 10).size() >= 1, "Nation directory sort " + sort + " returned rows");
            CompoundTag tPage = PoliticalPanel.page(s.a, new PanelQuery(PanelQuery.View.TOWNS, null, sort, true, "", 0, 6, 1));
            check(tPage.getList("rows", 10).size() >= 1, "Town directory sort " + sort + " returned rows");
        }

        // City Evaluation read-only industrial telemetry (must NOT alter level=1, rating=0, score=-1)
        s.server.getPlayerList().op(s.a.getGameProfile());
        CompoundTag cityPage = CityPanel.page(s.a,
                new CityNetwork.Query(1, townA.id(), 0, 6, "", "", 0, -1, CityNetwork.Sort.NAME, 0));
        check(cityPage.getInt("level") == 1 && cityPage.getInt("rating") == 0 && cityPage.getInt("score") == -1,
                "City evaluation tier/stars/score untouched by industry");
        check(cityPage.getInt("registeredFactories") >= 2, "City evaluation exposes read-only factory count");

        // Admin Industry commands
        check(dispatcher.execute("hnc admin industry suspend " + kumanovo.id, opSrc) == 1, "Admin suspend");
        check(kumanovo.suspended && kumanovo.computeStatus() == FactoryStatus.SUSPENDED, "Factory suspended state");
        check(dispatcher.execute("hnc admin industry resume " + kumanovo.id, opSrc) == 1, "Admin resume");
        check(!kumanovo.suspended, "Factory resumed");
        check(dispatcher.execute("hnc admin industry repair " + kumanovo.id, opSrc) == 1, "Admin repair");
        check(dispatcher.execute("hnc admin industry rescan", opSrc) == 1, "Admin bounded rescan");
        check(!book.adminAuditLog.isEmpty(), "Admin audit log recorded");

        var snapFriendly = FactoryNetwork.buildSnapshot(s.a, kumanovo, 0);
        check(snapFriendly.canViewPrivate() && snapFriendly.prod24h() >= 4, "Friendly snapshot includes full production");

        // Measure real server tick performance (average MSPT)
        double avgMspt = s.server.getAverageTickTime();
        double estTps = avgMspt <= 50.0 ? 20.0 : (1000.0 / avgMspt);
        LogUtils.getLogger().info("HN INDUSTRY TELEMETRY: avgMspt={}ms, estTps={}, factories={}, totalProd={}, activePower={}, spamPower={}",
                String.format(Locale.ROOT, "%.2f", avgMspt),
                String.format(Locale.ROOT, "%.2f", estTps),
                book.factories.size(), kumanovo.total(), activePower, spamPower);
        data.industryChanged();
    }
}
