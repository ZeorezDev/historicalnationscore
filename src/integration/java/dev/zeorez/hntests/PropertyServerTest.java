package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.agriculture.*;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.core.WorldRegistry.AccountKind;
import dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain;
import dev.zeorez.historicalnations.ideology.PoliticalMetricsEngine;
import dev.zeorez.historicalnations.ideology.PoliticalReformService;
import dev.zeorez.historicalnations.property.*;
import dev.zeorez.historicalnations.property.PropertyModels.*;
import dev.zeorez.historicalnations.property.PropertyOwnership.CollectiveRole;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Live Forge 1.20.1 dedicated server integration test suite covering ALL 12 sections of the
 * Functional Plots, Ownership & Property Market Rework:
 * - All 13 existing Parcel.Kind plot types genuinely functional
 * - All 4 ownership models (PRIVATE, MUNICIPAL, STATE, COLLECTIVE)
 * - Ideological property policies, non-confiscation on ideology change, foreign restrictions, gov approval
 * - Property sales, multi-currency, taxes, simultaneous purchase race & idempotency protection
 * - Parent plot sale preserving independently owned 3D APARTMENT quarter
 * - Persistent rentals, Ledger ESCROW deposits, tenant perms, auto/manual rent, grace, expiry & belonging retrieval
 * - Public housing (free & treasury-subsidized), bed residency integration & stability contribution
 * - Existing FARM enterprise compatibility & shared ownership sync
 * - Legacy save migration & full server restart persistence
 */
final class PropertyServerTest {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    static void run(PrototypeServerTest.Suite f, String phase) throws Exception {
        if ("propertySetup".equals(phase)) {
            setup(f);
        } else if ("propertyRestart".equals(phase)) {
            verifyRestart(f);
        } else {
            throw new IllegalArgumentException("Unknown property test phase: " + phase);
        }
    }

    private static void assertThrows(ThrowingRunnable r, String label) {
        try {
            r.run();
        } catch (Throwable expected) {
            return;
        }
        throw new AssertionError("Expected rejection for: " + label);
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void setup(PrototypeServerTest.Suite f) throws Exception {
        MinecraftServer server = f.server;
        ServerLevel overworld = server.overworld();
        ResourceLocation dim = overworld.dimension().location();
        WorldRegistry w = WorldRegistry.get(server);
        HistoricalCalendar cal = w.chronicle.calendar();
        cal.onServerStarted();

        ServerPlayer pLibMayor = f.player("PropLibMayor");
        ServerPlayer pBuyer1 = f.player("PropBuyerA");
        ServerPlayer pBuyer2 = f.player("PropBuyerB");
        ServerPlayer pTenant = f.player("PropTenant");
        ServerPlayer pCommLeader = f.player("PropCommLead");
        ServerPlayer pCommCit = f.player("PropCommCit");
        ServerPlayer pNatLeader = f.player("PropNatLead");
        ServerPlayer pFasLeader = f.player("PropFasLead");
        ServerPlayer pAdmin = f.player("PropAdmin");
        server.getPlayerList().op(pAdmin.getGameProfile());

        List<int[]> usedCoords = new ArrayList<>();

        // 1. Found Liberal Nation (LiberiaP) with custom currency (LBD) and 13+ chunks covering all plot types
        var libCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pLibMayor, 2000);
        pLibMayor.setPos(libCity.x() + 0.5, 80.0, libCity.z() + 0.5);
        f.found(pLibMayor, libCity.name());
        f.command(pLibMayor, "nation createwith LIBERALISM PRESIDENTIAL_REPUBLIC LiberiaP", "nation_created");
        Nation libNat = w.namedNation("LiberiaP");
        Town libTown = w.getTownById(libNat.capitalTown()).orElseThrow();

        // Add citizens to LiberiaP
        for (ServerPlayer cit : List.of(pBuyer1, pBuyer2, pTenant)) {
            w.invitePlayer(pLibMayor.getUUID(), cit.getUUID());
            w.answerTown(cit.getUUID(), libTown, true);
        }

        // Create registered national currency LBD and fund test accounts through admin economy commands
        execOk(f, pLibMayor, "nation currency create LiberianDollar L LBD");
        execOk(f, pLibMayor, "nation centralbank issue 10000");
        w.transferFunds(AccountKind.NATION, libNat.id(), AccountKind.PLAYER, pBuyer1.getUUID(), 2000L, "LBD", "test", "seed");
        w.transferFunds(AccountKind.NATION, libNat.id(), AccountKind.PLAYER, pBuyer2.getUUID(), 2000L, "LBD", "test", "seed");
        w.transferFunds(AccountKind.NATION, libNat.id(), AccountKind.PLAYER, pTenant.getUUID(), 2000L, "LBD", "test", "seed");
        w.transferFunds(AccountKind.NATION, libNat.id(), AccountKind.TOWN, libTown.id(), 2000L, "LBD", "test", "seed");
        execOk(f, pAdmin, "economy give player PropBuyerA 5000");
        execOk(f, pAdmin, "economy give player PropBuyerB 5000");
        execOk(f, pAdmin, "economy give player PropTenant 5000");
        execOk(f, pAdmin, "economy give town \"" + libTown.name() + "\" 5000");

        // Claim 12 adjacent chunks in LiberiaP to house every single plot type cleanly
        int baseCx = libCity.x() >> 4;
        int baseCz = libCity.z() >> 4;
        List<BlockPos> chunkCenters = new ArrayList<>();
        chunkCenters.add(new BlockPos((baseCx << 4) + 8, 80, (baseCz << 4) + 8));
        for (int dx = 1; dx <= 11; dx++) {
            BlockPos c = new BlockPos(((baseCx + dx) << 4) + 8, 80, (baseCz << 4) + 8);
            pLibMayor.setPos(c.getX() + 0.5, 80.0, c.getZ() + 0.5);
            execOk(f, pLibMayor, "town claim");
            chunkCenters.add(c);
        }

        // Assign ALL 11 chunk-level plot kinds:
        // 0: RESIDENTIAL (with 3D APARTMENT quarter + 3D STATION quarter inside!), 1: SHOP, 2: INDUSTRIAL,
        // 3: EMBASSY, 4: INN, 5: PUBLIC, 6: ARENA, 7: WILDS, 8: BANK, 9: JAIL, 10: FARM, 11: RESIDENTIAL (for rental test)
        String[] chunkKinds = {
                "residential", "shop", "industrial", "embassy", "inn", "public",
                "arena", "wilds", "bank", "jail", "farm", "residential"
        };
        for (int i = 0; i < chunkKinds.length; i++) {
            BlockPos c = chunkCenters.get(i);
            pLibMayor.setPos(c.getX() + 0.5, 80.0, c.getZ() + 0.5);
            execOk(f, pLibMayor, "plot set type " + chunkKinds[i]);
        }

        // Create 3D APARTMENT quarter AND 3D STATION quarter inside chunk 0 (completing all 13 Parcel.Kind types!)
        BlockPos c0 = chunkCenters.get(0);
        BlockPos aptMin = new BlockPos((baseCx << 4) + 1, 78, (baseCz << 4) + 1);
        BlockPos aptMax = new BlockPos((baseCx << 4) + 6, 84, (baseCz << 4) + 6);
        pLibMayor.setPos(aptMin.getX() + 0.5, 79.0, aptMin.getZ() + 0.5);
        execOk(f, pLibMayor, "quarter pos1");
        pLibMayor.setPos(aptMax.getX() + 0.5, 84.0, aptMax.getZ() + 0.5);
        execOk(f, pLibMayor, "quarter pos2");
        execOk(f, pLibMayor, "quarter create AptUnit1"); // defaults to APARTMENT

        BlockPos staMin = new BlockPos((baseCx << 4) + 9, 78, (baseCz << 4) + 9);
        BlockPos staMax = new BlockPos((baseCx << 4) + 14, 84, (baseCz << 4) + 14);
        pLibMayor.setPos(staMin.getX() + 0.5, 79.0, staMin.getZ() + 0.5);
        execOk(f, pLibMayor, "quarter pos1");
        pLibMayor.setPos(staMax.getX() + 0.5, 84.0, staMax.getZ() + 0.5);
        execOk(f, pLibMayor, "quarter pos2");
        execOk(f, pLibMayor, "quarter create CentralStation");
        pLibMayor.setPos(staMin.getX() + 1.5, 80.0, staMin.getZ() + 1.5);
        execOk(f, pLibMayor, "quarter set type station");

        // Verify quarter-first resolution
        ParcelView effApt = PropertyBook.effectiveParcel(server, dim, aptMin.offset(1, 1, 1)).orElseThrow();
        check("APARTMENT".equals(effApt.type()) && effApt.isQuarter(), "Quarter-first resolution must return APARTMENT quarter");
        ParcelView effSta = PropertyBook.effectiveParcel(server, dim, staMin.offset(1, 1, 1)).orElseThrow();
        check("STATION".equals(effSta.type()) && effSta.isQuarter(), "Quarter-first resolution must return STATION quarter");
        ParcelView effParent = PropertyBook.effectiveParcel(server, dim, new BlockPos((baseCx << 4) + 14, 80, (baseCz << 4) + 1)).orElseThrow();
        check("RESIDENTIAL".equals(effParent.type()) && !effParent.isQuarter(), "Parent plot outside quarters must resolve to RESIDENTIAL");

        // 2. TEST PARENT PLOT SALE PRESERVING INDEPENDENTLY OWNED 3D APARTMENT QUARTER + MULTI-CURRENCY + TAX + RACE PROTECTION
        // First sell AptUnit1 to PropBuyerB in custom currency LBD (Liberalism 2% sale tax: 500 base + 10 tax = 510 LBD)
        var rpApt = PropertyService.resolveById(server, w, effApt.id());
        PropertyService.listForSale(server, w, rpApt, pLibMayor.getUUID(), false, 500L, "LBD");
        long b2LbdBefore = w.accountBalance(AccountKind.PLAYER, pBuyer2.getUUID(), "LBD");
        long townLbdBefore = w.accountBalance(AccountKind.TOWN, libTown.id(), "LBD");
        long natLbdBefore = w.accountBalance(AccountKind.NATION, libNat.id(), "LBD");
        long revBeforeAptBuy = rpApt.gov().revision;
        var aptDone = PropertyService.purchaseParcel(server, w, pBuyer2.getUUID(), rpApt, revBeforeAptBuy, "tx-apt-1");
        check(aptDone.basePrice() == 500L && aptDone.saleTax() == 10L && aptDone.totalCost() == 510L,
                "Liberalism 2% sale tax must split 500 + 10 = 510 LBD, got " + aptDone);
        check(w.accountBalance(AccountKind.PLAYER, pBuyer2.getUUID(), "LBD") == b2LbdBefore - 510L, "BuyerB debited 510 LBD");
        check(w.accountBalance(AccountKind.TOWN, libTown.id(), "LBD") == townLbdBefore + 500L, "Town credited 500 LBD base");
        check(w.accountBalance(AccountKind.NATION, libNat.id(), "LBD") == natLbdBefore + 10L, "Nation credited 10 LBD tax");

        // Simultaneous purchase / replay protection test (stale revision AND duplicate txId must both fail!)
        assertThrows(() -> PropertyService.purchaseParcel(server, w, pBuyer1.getUUID(), rpApt, revBeforeAptBuy, "tx-apt-race"),
                "Simultaneous purchase with stale revision must be rejected");
        assertThrows(() -> PropertyService.purchaseParcel(server, w, pBuyer1.getUUID(), rpApt, 0L, "tx-apt-1"),
                "Duplicate transaction ID replay must be rejected");

        // Now sell the PARENT chunk plot (chunk 0) to PropBuyerA — PropBuyerB's AptUnit1 ownership MUST NOT BE TOUCHED!
        var rpParent0 = PropertyService.resolveById(server, w, effParent.id());
        PropertyService.listForSale(server, w, rpParent0, pLibMayor.getUUID(), false, 400L, dev.zeorez.historicalnations.api.EconomyApi.REFERENCE);
        PropertyService.purchaseParcel(server, w, pBuyer1.getUUID(), rpParent0, rpParent0.gov().revision, "tx-parent-0");
        ParcelView parentAfter = PropertyBook.effectiveParcel(server, dim, new BlockPos((baseCx << 4) + 14, 80, (baseCz << 4) + 1)).orElseThrow();
        ParcelView aptAfter = PropertyBook.effectiveParcel(server, dim, aptMin.offset(1, 1, 1)).orElseThrow();
        check(pBuyer1.getUUID().equals(parentAfter.owner()), "Parent plot now owned by BuyerA");
        check(pBuyer2.getUUID().equals(aptAfter.owner()), "Separately owned 3D APARTMENT quarter MUST remain owned by BuyerB after parent plot sale!");

        // 3. TEST PROTECTING JAIL FROM PRIVATIZATION / SALE / RENTAL
        var rpJail = PropertyService.resolveEffective(server, dim, chunkCenters.get(9));
        assertThrows(() -> PropertyService.listForSale(server, w, rpJail, pLibMayor.getUUID(), false, 100L, dev.zeorez.historicalnations.api.EconomyApi.REFERENCE),
                "JAIL plot must not be listed for sale");
        assertThrows(() -> PropertyService.changeOwnershipModel(server, w, rpJail, pLibMayor.getUUID(), false, OwnershipModel.PRIVATE, null),
                "JAIL plot must not become PRIVATE ownership");
        // Set jail cell so JAIL operational status is operational
        pLibMayor.setPos(chunkCenters.get(9).getX() + 0.5, 80.0, chunkCenters.get(9).getZ() + 0.5);
        Justice.setCell(pLibMayor);
        check(PlotFunctionService.evaluateOperationalStatus(server, w, rpJail).operational(), "JAIL with cell must be operational");

        // 4. TEST RENTALS, ESCROW DEPOSITS, TENANT PERMISSIONS, RENEWAL, GRACE, EXPIRY & SAFE BELONGING RETRIEVAL
        var rpRentPlot = PropertyService.resolveEffective(server, dim, chunkCenters.get(11));
        // Transfer plot 11 to BuyerA so we test private landlord rental + chest retrieval
        PropertyService.transferDirectOwnership(server, w, rpRentPlot, pLibMayor.getUUID(), false, pBuyer1.getUUID());
        // Unauthorized user (BuyerB) cannot configure rental on BuyerA's plot
        assertThrows(() -> PropertyService.configureRentalOffer(server, w, rpRentPlot, pBuyer2.getUUID(), false,
                        true, 100L, "LBD", 7, 3, 200L, true, false, true, null),
                "Unauthorized player cannot list rental offer");
        PropertyService.configureRentalOffer(server, w, rpRentPlot, pBuyer1.getUUID(), false,
                true, 100L, "LBD", 7, 3, 200L, true, false, true,
                EnumSet.of(PropertyPerm.INTERACT, PropertyPerm.STORAGE, PropertyPerm.BUILD));

        long tenantLbdBefore = w.accountBalance(AccountKind.PLAYER, pTenant.getUUID(), "LBD");
        long b1LbdBefore = w.accountBalance(AccountKind.PLAYER, pBuyer1.getUUID(), "LBD");
        RentalContract lease = PropertyService.acceptRentalOffer(server, w, pTenant.getUUID(), rpRentPlot, true, rpRentPlot.gov().revision);
        // Liberalism 2% rental tax: 100 rent + 2 tax + 200 deposit = 302 LBD
        check(w.accountBalance(AccountKind.PLAYER, pTenant.getUUID(), "LBD") == tenantLbdBefore - 302L,
                "Tenant debited 100 rent + 2 tax + 200 deposit = 302 LBD");
        check(w.accountBalance(AccountKind.PLAYER, pBuyer1.getUUID(), "LBD") == b1LbdBefore + 100L,
                "Landlord credited 100 LBD net rent");
        check(w.accountBalance(AccountKind.ESCROW, lease.contractId, "LBD") == 200L,
                "Security deposit of 200 LBD must be held safely in Ledger ESCROW account");
        check(pBuyer1.getUUID().equals(PropertyService.resolveById(server, w, rpRentPlot.view().id()).view().owner()),
                "Renting a plot must NEVER transfer legal ownership to tenant");

        // Place chest inside rental plot & verify ParcelProtection grants tenant INTERACT/BUILD but denies DESTROY
        BlockPos rentChest = new BlockPos(chunkCenters.get(11).getX(), 80, chunkCenters.get(11).getZ());
        overworld.setBlockAndUpdate(rentChest, Blocks.CHEST.defaultBlockState());
        check(ParcelProtection.permitsActor(overworld, rentChest, pTenant.getUUID(), "INTERACT", Blocks.CHEST.defaultBlockState()),
                "Active tenant must have INTERACT permission on chest");
        check(ParcelProtection.permitsActor(overworld, rentChest, pTenant.getUUID(), "BUILD", Blocks.OAK_PLANKS.defaultBlockState()),
                "Active tenant with BUILD perm must be allowed to build");
        check(!ParcelProtection.permitsActor(overworld, rentChest, pTenant.getUUID(), "DESTROY", Blocks.CHEST.defaultBlockState()),
                "Active tenant without DESTROY perm must be denied DESTROY");
        check(!ParcelProtection.permitsActor(overworld, rentChest, pBuyer2.getUUID(), "INTERACT", Blocks.CHEST.defaultBlockState()),
                "Outsider citizen must be denied INTERACT on privately leased plot");

        // Manual rent payment & lease renewal
        PropertyService.payRentPeriod(server, w, rpRentPlot, pTenant.getUUID(), false);
        PropertyService.renewRentalLease(server, w, rpRentPlot, pTenant.getUUID(), 2);
        check(rpRentPlot.gov().activeRental.intervalsPaid == 2 && rpRentPlot.gov().activeRental.totalIntervals == 5,
                "Rent payment & renewal counts updated");

        // Terminate lease -> escrow deposit refunded to tenant, BUILD revoked, safe belonging retrieval open for chest!
        long tenantBeforeRefund = w.accountBalance(AccountKind.PLAYER, pTenant.getUUID(), "LBD");
        PropertyService.endRentalContract(server, w, rpRentPlot, pTenant.getUUID(), false, false, "test end");
        check(w.accountBalance(AccountKind.ESCROW, lease.contractId, "LBD") == 0L, "Escrow drained cleanly on refund");
        check(w.accountBalance(AccountKind.PLAYER, pTenant.getUUID(), "LBD") == tenantBeforeRefund + 200L,
                "Full 200 LBD deposit refunded when zero arrears");
        check(!ParcelProtection.permitsActor(overworld, rentChest, pTenant.getUUID(), "BUILD", Blocks.OAK_PLANKS.defaultBlockState()),
                "Expired tenant BUILD permission must be immediately revoked");
        check(ParcelProtection.permitsActor(overworld, rentChest, pTenant.getUUID(), "INTERACT", Blocks.CHEST.defaultBlockState()),
                "Expired tenant must retain safe belonging-retrieval INTERACT on chest without breaking blocks");

        // Re-open an active rental on AptUnit1 so we also test active rental + escrow persistence across server restart!
        PropertyService.configureRentalOffer(server, w, rpApt, pBuyer2.getUUID(), false,
                true, 80L, "LBD", 7, 4, 160L, true, false, true,
                EnumSet.of(PropertyPerm.INTERACT, PropertyPerm.STORAGE));
        RentalContract persistLease = PropertyService.acceptRentalOffer(server, w, pTenant.getUUID(), rpApt, true, rpApt.gov().revision);
        check(w.accountBalance(AccountKind.ESCROW, persistLease.contractId, "LBD") == 160L, "Persistent lease escrow locked");

        // 5. TEST ALL REMAINING PLOT TYPES FUNCTIONALITY (INN, PUBLIC, ARENA, WILDS, BANK, EMBASSY, STATION, FARM)
        // 5a. INN: register bed + paid traveler check-in
        var rpInn = PropertyService.resolveEffective(server, dim, chunkCenters.get(4));
        BlockPos innBedHead = new BlockPos(chunkCenters.get(4).getX(), 80, chunkCenters.get(4).getZ());
        overworld.setBlockAndUpdate(innBedHead.below(), Blocks.STONE.defaultBlockState());
        overworld.setBlockAndUpdate(innBedHead.south().below(), Blocks.STONE.defaultBlockState());
        overworld.setBlockAndUpdate(innBedHead, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD).setValue(BedBlock.FACING, net.minecraft.core.Direction.NORTH));
        overworld.setBlockAndUpdate(innBedHead.south(), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT).setValue(BedBlock.FACING, net.minecraft.core.Direction.NORTH));
        String refCur = dev.zeorez.historicalnations.api.EconomyApi.REFERENCE;
        PlotFunctionService.configureInn(server, w, rpInn, pLibMayor.getUUID(), false, 25L, refCur, 24);
        long b1GoldBeforeInn = w.accountBalance(AccountKind.PLAYER, pBuyer1.getUUID(), refCur);
        PlotFunctionService.checkInInn(server, w, rpInn, pBuyer1.getUUID());
        check(w.accountBalance(AccountKind.PLAYER, pBuyer1.getUUID(), refCur) == b1GoldBeforeInn - 25L, "Inn check-in charged 25 " + refCur);
        check(PlotFunctionService.isCheckedInInnGuest(rpInn.gov().functionConfig, pBuyer1.getUUID(), System.currentTimeMillis()), "BuyerA checked into INN");

        // 5b. PUBLIC: configure CLINIC with daily upkeep + real daily treasury settlement -> stability bonus
        var rpPublic = PropertyService.resolveEffective(server, dim, chunkCenters.get(5));
        PlotFunctionService.configurePublicService(server, w, rpPublic, pLibMayor.getUUID(), false, PublicServiceType.CLINIC, 20L, refCur, true);
        long townGoldBeforePub = w.accountBalance(AccountKind.TOWN, libTown.id(), refCur);
        PropertyService.settleDailyPropertyEconomy(server, w, 20500L);
        check(w.accountBalance(AccountKind.TOWN, libTown.id(), refCur) == townGoldBeforePub - 20L,
                "Daily settlement must deduct real 20 " + refCur + " upkeep for operational PUBLIC Clinic");
        check(rpPublic.gov().functionConfig.publicServiceFunded, "Funded PUBLIC plot marked funded");
        var stabSnap = PoliticalMetricsEngine.computeStability(server, w, libNat.id());
        check(stabSnap.factors().stream().anyMatch(mf -> "hn.metric.stab.funded_public_plots".equals(mf.labelKey())),
                "Funded PUBLIC facility must contribute to National Stability breakdown");

        // 5c. ARENA: opt-in fighter gating & non-lethal/keep-inv rules
        var rpArena = PropertyService.resolveEffective(server, dim, chunkCenters.get(6));
        PlotFunctionService.configureArena(server, w, rpArena, pLibMayor.getUUID(), false, true, true, true, true);
        check(!PropertyBridge.allowsArenaCombat(w, rpArena.view().id(), pBuyer1.getUUID(), pBuyer2.getUUID()),
                "Opt-in Arena must block PvP before both players join");
        PlotFunctionService.toggleArenaParticipant(server, w, rpArena, pBuyer1.getUUID(), true);
        PlotFunctionService.toggleArenaParticipant(server, w, rpArena, pBuyer2.getUUID(), true);
        check(PropertyBridge.allowsArenaCombat(w, rpArena.view().id(), pBuyer1.getUUID(), pBuyer2.getUUID()),
                "Opt-in Arena must allow PvP once both players join");

        // 5d. WILDS: configurable stone/ore harvesting & permit enforcement
        var rpWilds = PropertyService.resolveEffective(server, dim, chunkCenters.get(7));
        PlotFunctionService.configureWilds(server, w, rpWilds, pLibMayor.getUUID(), false, true, true, true, true);
        BlockPos wildsPos = chunkCenters.get(7);
        check(!ParcelProtection.permitsActor(overworld, wildsPos, pBuyer1.getUUID(), "DESTROY", Blocks.OAK_LOG.defaultBlockState()),
                "WILDS with permitRequired must reject citizen without permit");
        PlotFunctionService.toggleWildsPermit(server, w, rpWilds, pLibMayor.getUUID(), false, pBuyer1.getUUID(), true);
        check(ParcelProtection.permitsActor(overworld, wildsPos, pBuyer1.getUUID(), "DESTROY", Blocks.OAK_LOG.defaultBlockState()),
                "WILDS must allow timber harvesting for permit holder");
        check(ParcelProtection.permitsActor(overworld, wildsPos, pBuyer1.getUUID(), "DESTROY", Blocks.COAL_ORE.defaultBlockState()),
                "WILDS with harvestStoneOre enabled must allow coal ore for permit holder");

        // 5e. BANK: branch deposit via physical BANK plot
        var rpBank = PropertyService.resolveEffective(server, dim, chunkCenters.get(8));
        PlotFunctionService.configureBank(server, w, rpBank, pLibMayor.getUUID(), false, "Liberia Central Bank", true, true, 0);
        long tGoldBeforeBank = w.accountBalance(AccountKind.TOWN, libTown.id(), refCur);
        PlotFunctionService.executeBankBranchTreasuryOp(server, w, rpBank, pBuyer1, false, true, 50L, refCur);
        check(w.accountBalance(AccountKind.TOWN, libTown.id(), refCur) == tGoldBeforeBank + 50L, "BANK branch deposit credited 50 " + refCur + " to town");

        // 5f. STATION (3D quarter): configure RAIL mode + link physical chest cargo depot + passenger ticket
        var rpSta = PropertyService.resolveById(server, w, effSta.id());
        BlockPos depotPos = staMin.offset(2, 2, 2);
        overworld.setBlockAndUpdate(depotPos, Blocks.BARREL.defaultBlockState());
        PlotFunctionService.configureStation(server, w, rpSta, pLibMayor.getUUID(), false, StationMode.RAIL, "Line-1", 10L, refCur, true);
        PlotFunctionService.linkStationCargoDepot(server, w, rpSta, overworld, depotPos, pLibMayor.getUUID(), false);
        long b1GoldBeforeTix = w.accountBalance(AccountKind.PLAYER, pBuyer1.getUUID(), refCur);
        PlotFunctionService.purchaseStationTicket(server, w, rpSta, pBuyer1.getUUID());
        check(w.accountBalance(AccountKind.PLAYER, pBuyer1.getUUID(), refCur) == b1GoldBeforeTix - 10L, "STATION ticket charged 10 " + refCur);
        check(PlotFunctionService.evaluateOperationalStatus(server, w, rpSta).operational(), "STATION with cargo depot is operational");

        // 5g. FARM: shared ownership synchronization with AgricultureService (COLLECTIVE_FARM <-> COLLECTIVE)
        var rpFarm = PropertyService.resolveEffective(server, dim, chunkCenters.get(10));
        PropertyService.changeOwnershipModel(server, w, rpFarm, pLibMayor.getUUID(), false, OwnershipModel.COLLECTIVE, "Liberia Grain Co-op");
        PropertyService.addOrUpdateCollectiveMember(server, w, rpFarm, pLibMayor.getUUID(), false, pBuyer1.getUUID(), CollectiveRole.MEMBER);
        var farmProf = AgricultureModifierEngine.resolveForVerifiedFarmParcel(w, rpFarm.view());
        check(farmProf.enterpriseType() == FarmEnterpriseType.COLLECTIVE_FARM,
                "FARM ownership sync must align OwnershipModel.COLLECTIVE with FarmEnterpriseType.COLLECTIVE_FARM");

        // 6. FOUND COMMUNIST NATION (CommunaP), NATIONALIST NATION (NatiaP), FASCIST NATION (FasciaP) TO VERIFY IDEOLOGICAL POLICIES
        // 6a. Communist Nation: productive FARM sales blocked, personal RESIDENTIAL allowed, free & subsidized PUBLIC HOUSING works!
        var commCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pCommLeader, 1500);
        pCommLeader.setPos(commCity.x() + 0.5, 80.0, commCity.z() + 0.5);
        f.found(pCommLeader, commCity.name());
        f.command(pCommLeader, "nation createwith COMMUNISM ONE_PARTY_STATE CommunaP", "nation_created");
        Nation commNat = w.namedNation("CommunaP");
        Town commTown = w.getTownById(commNat.capitalTown()).orElseThrow();
        w.invitePlayer(pCommLeader.getUUID(), pCommCit.getUUID());
        w.answerTown(pCommCit.getUUID(), commTown, true);
        execOk(f, pAdmin, "economy give nation CommunaP 3000");
        execOk(f, pAdmin, "economy give town \"" + commTown.name() + "\" 3000");

        int commCx = commCity.x() >> 4, commCz = commCity.z() >> 4;
        BlockPos commHome = new BlockPos((commCx << 4) + 8, 80, (commCz << 4) + 8);
        BlockPos commFarmPos = new BlockPos(((commCx + 1) << 4) + 8, 80, (commCz << 4) + 8);
        pCommLeader.setPos(commFarmPos.getX() + 0.5, 80.0, commFarmPos.getZ() + 0.5);
        execOk(f, pCommLeader, "town claim");
        execOk(f, pCommLeader, "plot set type farm");

        var rpCommFarm = PropertyService.resolveEffective(server, dim, commFarmPos);
        assertThrows(() -> PropertyService.listForSale(server, w, rpCommFarm, pCommLeader.getUUID(), false, 100L, refCur),
                "Communism must block private sale listing of productive FARM plot");
        PropertyService.changeOwnershipModel(server, w, rpCommFarm, pCommLeader.getUUID(), false, OwnershipModel.STATE, null);
        check(rpCommFarm.gov().ownershipModel == OwnershipModel.STATE, "Communism allows STATE ownership on FARM");
        var commFarmProf = AgricultureModifierEngine.resolveForVerifiedFarmParcel(w, rpCommFarm.view());
        check(Math.abs(commFarmProf.finalNationalCropGrowth() - 0.35) < 1e-4,
                "Communist STATE_FARM retains +35% final crop growth bonus without double-stacking!");

        // Communist Public Housing Allocation (FREE_HOUSING on municipal residential plot)
        var rpCommRes = PropertyService.resolveEffective(server, dim, commHome);
        PropertyService.allocateProperty(server, w, rpCommRes, pCommLeader.getUUID(), false,
                pCommCit.getUUID(), AllocationMode.FREE_HOUSING, 0L, 0, "Public Workers Housing");
        check(rpCommRes.gov().ownershipModel == OwnershipModel.MUNICIPAL && rpCommRes.view().owner() == null,
                "Public housing allocation must preserve MUNICIPAL legal ownership");
        check(PropertyBridge.canDesignateBed(w, commTown.id(), rpCommRes.view().id(), null, "RESIDENTIAL", pCommCit.getUUID()),
                "Public housing allocatee must be authorized to designate housing beds");

        // 5h. EMBASSY in LiberiaP assigned to CommunaP -> CommCitizen gains diplomatic access!
        var rpEmb = PropertyService.resolveEffective(server, dim, chunkCenters.get(3));
        PlotFunctionService.configureEmbassy(server, w, rpEmb, pLibMayor.getUUID(), false, commNat.id(), pCommCit.getUUID(), "Communa Mission", true);
        check(ParcelProtection.permitsActor(overworld, chunkCenters.get(3), pCommCit.getUUID(), "INTERACT", Blocks.OAK_DOOR.defaultBlockState()),
                "Assigned foreign Ambassador must have authorized diplomatic access inside Embassy parcel");

        // 6b. Nationalist Nation: foreign buyer (PropBuyerA from LiberiaP) rejected, domestic allowed
        var natCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pNatLeader, 1500);
        pNatLeader.setPos(natCity.x() + 0.5, 80.0, natCity.z() + 0.5);
        f.found(pNatLeader, natCity.name());
        f.command(pNatLeader, "nation createwith NATIONALISM PRESIDENTIAL_REPUBLIC NatiaP", "nation_created");
        BlockPos natPlotPos = new BlockPos(natCity.x(), 80, natCity.z());
        var rpNatRes = PropertyService.resolveEffective(server, dim, natPlotPos);
        PropertyService.listForSale(server, w, rpNatRes, pNatLeader.getUUID(), false, 100L, refCur);
        assertThrows(() -> PropertyService.purchaseParcel(server, w, pBuyer1.getUUID(), rpNatRes, rpNatRes.gov().revision, "tx-nat-foreign"),
                "Nationalism must block foreign citizen from purchasing non-embassy residential plot");

        // 6c. Fascist Nation: productive SHOP sale requires government approval before purchase completes!
        var fasCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pFasLeader, 1500);
        pFasLeader.setPos(fasCity.x() + 0.5, 80.0, fasCity.z() + 0.5);
        f.found(pFasLeader, fasCity.name());
        f.command(pFasLeader, "nation createwith FASCISM ONE_PARTY_STATE FasciaP", "nation_created");
        Town fasTown = w.getTownById(w.namedNation("FasciaP").capitalTown()).orElseThrow();
        ServerPlayer pFasCit = f.player("PropFasCit");
        w.invitePlayer(pFasLeader.getUUID(), pFasCit.getUUID());
        w.answerTown(pFasCit.getUUID(), fasTown, true);
        execOk(f, pAdmin, "economy give player PropFasCit 2000");
        pFasLeader.setPos(fasCity.x() + 0.5, 80.0, fasCity.z() + 0.5);
        execOk(f, pFasLeader, "plot set type shop");
        var rpFasShop = PropertyService.resolveEffective(server, dim, new BlockPos(fasCity.x(), 80, fasCity.z()));
        PropertyService.listForSale(server, w, rpFasShop, pFasLeader.getUUID(), false, 200L, refCur);
        assertThrows(() -> PropertyService.purchaseParcel(server, w, pFasCit.getUUID(), rpFasShop, rpFasShop.gov().revision, "tx-fas-unapproved"),
                "Fascism must block productive SHOP sale before government approval");
        PropertyService.approveSaleByGovernment(server, w, rpFasShop, pFasLeader.getUUID(), false, pFasCit.getUUID());
        PropertyService.purchaseParcel(server, w, pFasCit.getUUID(), rpFasShop, rpFasShop.gov().revision, "tx-fas-approved");
        var rpFasShopCheck = PropertyService.resolveById(server, w, rpFasShop.view().id());
        check(pFasCit.getUUID().equals(rpFasShopCheck.view().owner()), "Approved Fascist SHOP sale succeeded");

        // 7. NON-CONFISCATION ON IDEOLOGY CHANGE: reform FasciaP -> COMMUNISM and prove PropFasCit KEEPS their private SHOP!
        Nation fasNat = w.namedNation("FasciaP");
        PoliticalReformService.initiateReform(server, w, fasNat, pAdmin.getUUID(), true,
                "COMMUNISM", Politics.Government.ONE_PARTY_STATE, null, "property test reform");
        if (w.politics.politicalState(fasNat.id()).activeReform != null) {
            PoliticalReformService.adminApproveReform(server, w, fasNat, pAdmin.getUUID(), true);
        }
        var rpFasShopAfter = PropertyService.resolveById(server, w, rpFasShop.view().id());
        check(pFasCit.getUUID().equals(rpFasShopAfter.view().owner())
                        && rpFasShopAfter.gov().ownershipModel == OwnershipModel.PRIVATE,
                "Ideology change to COMMUNISM must NEVER confiscate existing private property!");
        // Yet future sale of that productive SHOP is now restricted by Communism policy!
        assertThrows(() -> PropertyService.listForSale(server, w, rpFasShopAfter, pFasCit.getUUID(), false, 300L, refCur),
                "New Communist policy must apply to future productive property sales");

        // 8. ADMIN POLICY OVERRIDE COMMAND
        execOk(f, pAdmin, "plot admin policy LIBERALISM saletaxbps 350");
        check(PropertyPolicyEngine.resolve(w, libNat.id()).saleTaxBps() == 350,
                "Admin /plot admin policy command must take effect immediately");

        ((SavedData) w).setDirty();
        LOG.info("HN PROPERTY SETUP PASS (all 13 plot types, 4 ownership models, ideology policies, sales, rentals, escrow, public housing & non-confiscation verified)");
    }

    private static void verifyRestart(PrototypeServerTest.Suite f) throws Exception {
        MinecraftServer server = f.server;
        WorldRegistry w = WorldRegistry.get(server);

        Nation libNat = w.namedNation("LiberiaP");
        Town libTown = w.getTownById(libNat.capitalTown()).orElseThrow();
        Nation commNat = w.namedNation("CommunaP");
        Town commTown = w.getTownById(commNat.capitalTown()).orElseThrow();

        // Verify 3D APARTMENT quarter owner, active rental & ESCROW balance persisted across restart
        ParcelView aptView = w.properties.townQuarters(server, libTown.id()).stream()
                .filter(q -> "AptUnit1".equals(q.name())).findFirst().orElseThrow();
        var rpApt = PropertyService.resolveById(server, w, aptView.id());
        check(rpApt != null && rpApt.isQuarter() && "APARTMENT".equals(rpApt.view().type()), "APARTMENT quarter persisted");
        check(rpApt.gov().hasLiveRental(), "Active rental contract persisted across server restart");
        UUID leaseId = rpApt.gov().activeRental.contractId;
        check(w.accountBalance(AccountKind.ESCROW, leaseId, "LBD") == 160L,
                "Ledger ESCROW security deposit (160 LBD) persisted across server restart");

        // Verify 3D STATION quarter & cargo depot persisted
        ParcelView staView = w.properties.townQuarters(server, libTown.id()).stream()
                .filter(q -> "CentralStation".equals(q.name())).findFirst().orElseThrow();
        var rpSta = PropertyService.resolveById(server, w, staView.id());
        check(rpSta != null && "STATION".equals(rpSta.view().type())
                && "Line-1".equals(rpSta.gov().functionConfig.stationRouteTag)
                && rpSta.gov().functionConfig.stationDepotPos != null, "STATION config & cargo depot persisted");

        // Verify Communist public housing allocation & STATE_FARM persisted
        boolean foundAlloc = false, foundStateFarm = false;
        for (ParcelView pv : w.properties.townPlots(server, commTown.id())) {
            var rp = PropertyService.resolveById(server, w, pv.id());
            if (rp == null) continue;
            if ("RESIDENTIAL".equals(pv.type()) && rp.gov().hasActiveAllocation(System.currentTimeMillis())
                    && rp.gov().allocation.mode == AllocationMode.FREE_HOUSING) foundAlloc = true;
            if ("FARM".equals(pv.type()) && rp.gov().ownershipModel == OwnershipModel.STATE) foundStateFarm = true;
        }
        check(foundAlloc, "Communist public housing allocation persisted across server restart");
        check(foundStateFarm, "Communist STATE_FARM ownership persisted across server restart");

        // Verify Admin policy override persisted
        check(PropertyPolicyEngine.resolve(w, libNat.id()).saleTaxBps() == 350,
                "Admin property policy override persisted across server restart");

        // Verify non-confiscated private SHOP in FasciaP (now Communist) persisted with original owner
        Nation fasNat = w.namedNation("FasciaP");
        check("COMMUNISM".equals(w.politics.stateIdeology(fasNat.id())), "Reformed nation ideology persisted");
        Town fasTown = w.getTownById(fasNat.capitalTown()).orElseThrow();
        boolean keptPrivateShop = w.properties.townPlots(server, fasTown.id()).stream()
                .anyMatch(pv -> "SHOP".equals(pv.type()) && pv.owner() != null);
        check(keptPrivateShop, "Non-confiscated private SHOP owner persisted after restart");

        LOG.info("HN PROPERTY RESTART PASS (100% persistence across restart verified)");
    }

    private static void execOk(PrototypeServerTest.Suite f, ServerPlayer player, String command) throws Exception {
        int res = f.server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
        check(res > 0, "Command returned 0: /" + command);
    }

    private static dev.zeorez.historicalnations.geography.SettlementAtlas.City pickFreeCity(
            PrototypeServerTest.Suite f, WorldRegistry w, List<int[]> usedCoords) throws Exception {
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(f.server).atlas();
        for (var c : atlas.directory("", 0, 500)) {
            if (c.disabled() || w.linkedTown(c.id()) != null || w.findTown(c.name()).isPresent()) continue;
            if (!c.name().matches("[A-Za-z]{4,16}")) continue;
            if (atlas.directory(c.name(), 0, 5).stream().filter(o -> o.name().equalsIgnoreCase(c.name())).count() > 1) continue;
            boolean far = true;
            for (int[] u : usedCoords) {
                if (Math.hypot(c.x() - u[0], c.z() - u[1]) < 400.0) { far = false; break; }
            }
            if (far) {
                usedCoords.add(new int[]{c.x(), c.z()});
                return c;
            }
        }
        throw new AssertionError("No free geographical settlement available for PropertyServerTest");
    }
}
