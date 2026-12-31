package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.agriculture.*;
import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.NationalFarmProfile;
import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.api.AgricultureApi;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.ideology.*;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.population.PopulationData;
import dev.zeorez.historicalnations.population.PopulationService;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.living.BabyEntitySpawnEvent;
import net.minecraftforge.event.level.BlockEvent;

import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Comprehensive dedicated-server integration test suite verifying all 19 sections of the
 * Agrarianism, Agricultural Ideologies & Farm Plot System Expansion on a live Forge 1.20.1 server.
 */
final class AgricultureServerTest {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    static void run(PrototypeServerTest.Suite f, String phase) throws Exception {
        if ("agricultureSetup".equals(phase)) {
            setup(f);
        } else if ("agricultureRestart".equals(phase)) {
            verifyRestart(f);
        } else {
            throw new IllegalArgumentException("Unknown agriculture test phase: " + phase);
        }
    }

    private static void approx(double actual, double expected, String label) {
        if (Math.abs(actual - expected) > 1e-4) {
            throw new AssertionError("Mismatch [" + label + "]: expected " + expected + ", got " + actual);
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

        ServerPlayer pAgr = f.player("AgriFounder");
        ServerPlayer pAgrCit = f.player("AgriCitizen");
        ServerPlayer pCom = f.player("CommFounder");
        ServerPlayer pComCit = f.player("CommCitizen");
        ServerPlayer pLib = f.player("LibFounder");
        ServerPlayer pNon = f.player("NonFounder");
        ServerPlayer pAdmin = f.player("AgriAdmin");
        server.getPlayerList().op(pAdmin.getGameProfile());

        List<int[]> usedCoords = new ArrayList<>();

        // 1. Found Agrarian Nation via /nation createwith AGRARIANISM PARLIAMENTARY_REPUBLIC
        var agrCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pAgr, 600);
        pAgr.setPos(agrCity.x() + 0.5, 80.0, agrCity.z() + 0.5);
        f.found(pAgr, agrCity.name());
        f.command(pAgr, "nation createwith AGRARIANISM PARLIAMENTARY_REPUBLIC Agraria", "nation_created");
        Nation agrNat = w.namedNation("Agraria");
        Town agrTown = w.getTownById(agrNat.capitalTown()).orElseThrow();
        check("AGRARIANISM".equals(w.politics.stateIdeology(agrNat.id())), "Agraria ideology must be AGRARIANISM");
        check(w.politics.government(agrNat.id()) == Politics.Government.PARLIAMENTARY_REPUBLIC, "Agraria government check");

        // Add citizen to Agraria & create Agrarian political party
        w.invitePlayer(pAgr.getUUID(), pAgrCit.getUUID());
        w.answerTown(pAgrCit.getUUID(), agrTown, true);
        execOk(f, pAgr, "party create Peasant Union");
        execOk(f, pAgr, "party ideology AGRARIANISM");
        var partyTag = w.politics.partyOf(agrNat.id(), pAgr.getUUID());
        check(partyTag != null && "AGRARIANISM".equals(partyTag.getString("ideology")),
                "Agrarian political party must persist AGRARIANISM ideology");

        // Verify Agrarianism base ideology definition AND live stacked NationalModifierEngine totals!
        var agrDef = IdeologyRegistry.get("AGRARIANISM");
        approx(agrDef.modifiers().getOrDefault(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.0), -0.10, "Agrarianism base industrial (-10%)");
        approx(agrDef.modifiers().getOrDefault(ModifierType.MILITARY_INDUSTRIAL_EFFICIENCY, 0.0), -0.10, "Agrarianism base military industrial (-10%)");
        approx(agrDef.modifiers().getOrDefault(ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST, 0.0), 0.10, "Agrarianism base heavy industry cost (+10%)");

        var agrMods = NationalModifierEngine.get(w, agrNat.id());
        approx(agrMods.value(ModifierType.AGRICULTURAL_CROP_GROWTH), 0.30, "Agraria live crop growth (+30%)");
        approx(agrMods.value(ModifierType.AGRICULTURAL_HARVEST_YIELD), 0.25, "Agraria live yield (+25%)");
        approx(agrMods.value(ModifierType.LIVESTOCK_PRODUCTIVITY), 0.30, "Agraria live livestock (+30%)");
        approx(agrMods.value(ModifierType.NPC_FARMER_EFFICIENCY), 0.25, "Agraria live NPC (+25%)");
        approx(agrMods.value(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY), -0.14, "Agraria live industrial (-10% ideo -4% AGRARIAN_RURAL)");
        approx(agrMods.value(ModifierType.MILITARY_INDUSTRIAL_EFFICIENCY), -0.10, "Agraria live military industrial (-10%)");
        approx(agrMods.value(ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST), 0.14, "Agraria live heavy industry cost (+10% ideo +4% policy)");
        // Verify military factory efficiency multiplier genuinely includes -10% military penalty
        double agrMilFac = agrMods.factoryEfficiencyMultiplier(FactoryRegistry.Ownership.PRIVATE, FactoryRegistry.Sector.MILITARY);
        check(agrMilFac < 0.85, "Agrarian military factory efficiency must be reduced by both industrial & military trade-offs, got " + agrMilFac);

        // 2. Found Communist Nation (Communa), Liberal Nation (Liberia), Non-Aligned Nation (Neutralia)
        var comCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pCom, 600);
        pCom.setPos(comCity.x() + 0.5, 80.0, comCity.z() + 0.5);
        f.found(pCom, comCity.name());
        f.command(pCom, "nation createwith COMMUNISM ONE_PARTY_STATE Communa", "nation_created");
        Nation comNat = w.namedNation("Communa");
        Town comTown = w.getTownById(comNat.capitalTown()).orElseThrow();
        w.invitePlayer(pCom.getUUID(), pComCit.getUUID());
        w.answerTown(pComCit.getUUID(), comTown, true);

        var libCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pLib, 400);
        pLib.setPos(libCity.x() + 0.5, 80.0, libCity.z() + 0.5);
        f.found(pLib, libCity.name());
        f.command(pLib, "nation createwith LIBERALISM PRESIDENTIAL_REPUBLIC Liberia", "nation_created");
        Nation libNat = w.namedNation("Liberia");

        var nonCity = pickFreeCity(f, w, usedCoords);
        GoldCosts.giveGold(pNon, 400);
        pNon.setPos(nonCity.x() + 0.5, 80.0, nonCity.z() + 0.5);
        f.found(pNon, nonCity.name());
        f.command(pNon, "nation createwith NON_ALIGNED PRESIDENTIAL_REPUBLIC Neutralia", "nation_created");
        Nation nonNat = w.namedNation("Neutralia");

        // 3. Claim adjacent chunks in Communa and Agraria and set up FARM plots + 3D FARM & non-FARM quarters!
        int comCx = comCity.x() >> 4, comCz = comCity.z() >> 4;
        BlockPos comPlot1Pos = new BlockPos((comCx << 4) + 8, 80, (comCz << 4) + 8);
        BlockPos comPlot2Pos = new BlockPos(((comCx + 1) << 4) + 8, 80, (comCz << 4) + 8);
        BlockPos comPlot3Pos = new BlockPos(((comCx + 2) << 4) + 8, 80, (comCz << 4) + 8);
        BlockPos comResPlotPos = new BlockPos((comCx << 4) + 8, 80, ((comCz + 1) << 4) + 8);
        BlockPos wildPos = new BlockPos(((comCx + 10) << 4) + 8, 80, ((comCz + 10) << 4) + 8);

        claimAt(f, pCom, comPlot2Pos);
        claimAt(f, pCom, comPlot3Pos);
        claimAt(f, pCom, comResPlotPos);

        // Plot 1 & Plot 2 = FARM (unowned -> public/collective); Plot 3 = FARM (owned by CommCitizen -> private!); Plot 4 = RESIDENTIAL
        moveAndCmd(f, pCom, comPlot1Pos, "plot set type farm");
        moveAndCmd(f, pCom, comPlot2Pos, "plot set type farm");
        moveAndCmd(f, pCom, comPlot3Pos, "plot set type farm");
        // Pre-existing private farm (assigned by admin since Communism restricts new productive FARM sales by default)
        pAdmin.setPos(comPlot3Pos.getX() + 0.5, comPlot3Pos.getY(), comPlot3Pos.getZ() + 0.5);
        f.server.getCommands().getDispatcher().execute("plot set owner CommCitizen", pAdmin.createCommandSourceStack());

        // Create a 3D FARM quarter INSIDE the RESIDENTIAL plot (Plot 4): [x+2..x+6, 78..82, z+2..z+6]
        BlockPos q1 = new BlockPos((comCx << 4) + 2, 78, ((comCz + 1) << 4) + 2);
        BlockPos q2 = new BlockPos((comCx << 4) + 6, 82, ((comCz + 1) << 4) + 6);
        BlockPos insideFarmQ = new BlockPos((comCx << 4) + 4, 80, ((comCz + 1) << 4) + 4);
        BlockPos aboveFarmQ = new BlockPos((comCx << 4) + 4, 84, ((comCz + 1) << 4) + 4); // Outside 3D Y bound!
        BlockPos besideFarmQ = new BlockPos((comCx << 4) + 10, 80, ((comCz + 1) << 4) + 10); // Outside 3D XZ bound!
        moveAndCmd(f, pCom, q1, "quarter pos1");
        moveAndCmd(f, pCom, q2, "quarter pos2");
        moveAndCmd(f, pCom, insideFarmQ, "quarter create GreenhouseQ");
        moveAndCmd(f, pCom, insideFarmQ, "quarter set type farm");

        // Create a 3D non-FARM (APARTMENT) quarter INSIDE FARM Plot 2 to verify non-FARM quarters do NOT inherit FARM bonuses!
        BlockPos nq1 = new BlockPos(((comCx + 1) << 4) + 2, 78, (comCz << 4) + 2);
        BlockPos nq2 = new BlockPos(((comCx + 1) << 4) + 5, 82, (comCz << 4) + 5);
        BlockPos insideNonFarmQ = new BlockPos(((comCx + 1) << 4) + 3, 80, (comCz << 4) + 3);
        moveAndCmd(f, pCom, nq1, "quarter pos1");
        moveAndCmd(f, pCom, nq2, "quarter pos2");
        moveAndCmd(f, pCom, insideNonFarmQ, "quarter create BarnOffice");

        // Verify strict Section 3 effectiveParcel rules!
        NationalFarmProfile wildProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, wildPos);
        check(!wildProf.eligible() && wildProf.finalNationalCropGrowth() == 0.0, "Wilderness MUST receive 0% bonuses");

        NationalFarmProfile resPlotProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, besideFarmQ);
        check(!resPlotProf.eligible() && resPlotProf.finalNationalCropGrowth() == 0.0, "RESIDENTIAL plot MUST receive 0% bonuses");

        NationalFarmProfile aboveQProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, aboveFarmQ);
        check(!aboveQProf.eligible() && aboveQProf.finalNationalCropGrowth() == 0.0, "1 block above 3D FARM quarter MUST receive 0% bonuses");

        NationalFarmProfile insideQProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, insideFarmQ);
        check(insideQProf.eligible() && insideQProf.isQuarter() && insideQProf.finalNationalCropGrowth() > 0.0,
                "Inside 3D FARM quarter MUST receive agricultural bonuses");

        NationalFarmProfile nonFarmQInsideFarmPlot = AgricultureModifierEngine.resolveParcelProfile(server, dim, insideNonFarmQ);
        check(!nonFarmQInsideFarmPlot.eligible() && nonFarmQInsideFarmPlot.finalNationalCropGrowth() == 0.0,
                "Non-FARM quarter inside FARM plot MUST NOT inherit agricultural bonuses!");

        // 4. Create Communist COLLECTIVE_FARM multi-plot enterprise across Plot 1, Plot 2, and GreenhouseQ!
        ParcelView comP1 = PropertyBook.effectiveParcel(server, dim, comPlot1Pos).orElseThrow();
        ParcelView comP2 = PropertyBook.effectiveParcel(server, dim, comPlot2Pos).orElseThrow();
        ParcelView comP3 = PropertyBook.effectiveParcel(server, dim, comPlot3Pos).orElseThrow();
        ParcelView comQ = PropertyBook.effectiveParcel(server, dim, insideFarmQ).orElseThrow();

        FarmEnterprise kolkhoz = AgricultureService.createEnterprise(
                server, w, pCom.getUUID(), false, "Red Banner Collective", FarmEnterpriseType.COLLECTIVE_FARM, comP1);
        AgricultureService.addParcelToEnterprise(server, w, pCom.getUUID(), false, kolkhoz.id, comP2);
        AgricultureService.addParcelToEnterprise(server, w, pCom.getUUID(), false, kolkhoz.id, comQ);
        check(kolkhoz.parcelIds.size() == 3, "Multi-plot enterprise must hold 3 separate FARM parcels without merging");
        // Verify underlying parcels retain their exact independent UUIDs!
        check(w.properties.parcelById(server, comP1.id()).isPresent()
                && w.properties.parcelById(server, comP2.id()).isPresent()
                && w.properties.parcelById(server, comQ.id()).isPresent(),
                "Underlying parcels must retain their independent UUIDs");

        // Reject duplicate/overlapping enterprise registration for comP2
        assertThrows(() -> AgricultureService.createEnterprise(
                server, w, pCom.getUUID(), false, "Overlap Farm", FarmEnterpriseType.STATE_FARM, comP2),
                "Overlapping parcel membership in second enterprise must be rejected");

        // Reject unauthorized confiscation of CommCitizen's private FARM plot (comP3) into a State/Municipal farm!
        assertThrows(() -> AgricultureService.createEnterprise(
                server, w, pCom.getUUID(), false, "Confiscated State", FarmEnterpriseType.STATE_FARM, comP3),
                "Confiscating a player-owned private FARM plot for a State Farm MUST be rejected!");

        // Verify Communist COLLECTIVE_FARM (+35%/+35%/+30%/+20%/-15%/-10%/+20%) vs Communist PRIVATE_FARM (+25%/+25%/0%...)!
        NationalFarmProfile kolkhozProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, comPlot1Pos);
        approx(kolkhozProf.finalNationalCropGrowth(), 0.35, "Communist Collective crop growth (+35%)");
        approx(kolkhozProf.finalHarvestYield(), 0.35, "Communist Collective harvest yield (+35%)");
        approx(kolkhozProf.finalNpcFarmer(), 0.30, "Communist Collective NPC efficiency (+30%)");
        approx(kolkhozProf.machineryEfficiency(), 0.20, "Communist Collective machinery (+20%)");
        approx(kolkhozProf.agriInfraCostDelta(), -0.20, "Communist Collective infra cost (-15% specialization -5% COLLECTIVE_STATE_AGRICULTURE policy)");
        approx(kolkhozProf.fuelConsumptionDelta(), -0.10, "Communist Collective fuel (-10%)");
        approx(kolkhozProf.municipalStorageCapacityBonus(), 0.20, "Communist Collective municipal storage (+20%)");

        NationalFarmProfile comPrivProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, comPlot3Pos);
        check(comPrivProf.enterpriseType() == FarmEnterpriseType.PRIVATE_FARM, "Owned plot defaults to PRIVATE_FARM");
        approx(comPrivProf.finalNationalCropGrowth(), 0.25, "Communist Private crop growth (+25%)");
        approx(comPrivProf.finalHarvestYield(), 0.25, "Communist Private yield (+25%)");
        approx(comPrivProf.machineryEfficiency(), 0.00, "Communist Private machinery must be 0%");
        approx(comPrivProf.fuelConsumptionDelta(), 0.00, "Communist Private fuel must be 0%");
        approx(comPrivProf.agriInfraCostDelta(), -0.05, "Communist Private gets only policy infra delta (-5%), NOT public -15%");

        // Verify Communist municipal food depot cap (+20% -> 12 depots vs base 10 in Liberia!)
        check(PopulationService.maxFoodDepotsForTown(w, comTown.id()) == 12, "Communist town municipal depot cap must be 12 (+20%)");
        check(PopulationService.maxFoodDepotsForTown(w, libNat.capitalTown()) == 10, "Liberal town municipal depot cap must be 10 (base)");

        // 5. Real Crop Harvest Yield, Anti-Duplication & Per-Tick Dedup (via live BlockBehaviour.getDrops!)
        overworld.setChunkForced(comCx, comCz, true);
        BlockPos cropPos = new BlockPos((comCx << 4) + 9, 80, (comCz << 4) + 9);
        // Build a genuine heated greenhouse enclosure + moist farmland around cropPos so that when HNS is loaded,
        // climate suitability is genuinely optimal regardless of the test city's latitude/date.
        for (int dx = -1; dx <= 4; dx++) {
            for (int dz = -1; dz <= 5; dz++) {
                overworld.setBlock(cropPos.offset(dx, -1, dz),
                        Blocks.FARMLAND.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, 7), 2);
                overworld.setBlock(cropPos.offset(dx, 3, dz), Blocks.GLASS.defaultBlockState(), 2);
                if (dx == -1 || dx == 4 || dz == -1 || dz == 5) {
                    overworld.setBlock(cropPos.offset(dx, 0, dz), Blocks.GLASS.defaultBlockState(), 2);
                    overworld.setBlock(cropPos.offset(dx, 1, dz), Blocks.GLASS.defaultBlockState(), 2);
                    overworld.setBlock(cropPos.offset(dx, 2, dz), Blocks.GLASS.defaultBlockState(), 2);
                }
            }
        }
        overworld.setBlock(cropPos.offset(1, -1, 1), Blocks.MAGMA_BLOCK.defaultBlockState(), 2);
        overworld.setBlock(cropPos.offset(2, -1, 3), Blocks.MAGMA_BLOCK.defaultBlockState(), 2);
        BlockState matureWheat = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7);
        BlockState immatureWheat = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 3);
        w.agriculture.clearFractionalAccumulators();

        int wheatDropped = 0;
        for (int i = 0; i < 20; i++) {
            BlockPos stepPos = cropPos.offset(i % 4, 0, i / 4); // Distinct positions avoid same-tick dedup
            LootParams.Builder lp = new LootParams.Builder(overworld)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(stepPos))
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY);
            List<ItemStack> drops = matureWheat.getDrops(lp);
            for (ItemStack s : drops) {
                if (s.is(Items.WHEAT)) wheatDropped += s.getCount();
            }
        }
        // Under HNS, heated greenhouse still verifies positive HNC harvest yield bonuses; without HNS exact 27 wheat.
        if (HnsClimateBridge.isHnsLoaded()) {
            check(wheatDropped >= 20 && kolkhoz.totalBonusYieldItems > 0,
                    "With HNS loaded, heated greenhouse harvests at +35% must grant real bonus yield (wheat=" + wheatDropped
                            + ", bonus=" + kolkhoz.totalBonusYieldItems + ")");
        } else {
            // 20 harvests at +35% = 20 base + 7 deterministic fractional bonus = 27 wheat!
            check(wheatDropped == 27, "Expected exactly 27 wheat over 20 mature harvests at +35% (got " + wheatDropped + ")");
            check(kolkhoz.totalCropsHarvested >= 27 && kolkhoz.totalBonusYieldItems == 7,
                    "Real production statistics must track 27 harvested & 7 bonus items (got " + kolkhoz.totalCropsHarvested + "/+" + kolkhoz.totalBonusYieldItems + ")");
        }

        // Anti-dupe A: Same-tick repeat getDrops at SAME pos must NOT award another bonus!
        long beforeTotal = kolkhoz.totalCropsHarvested;
        LootParams.Builder dupLp = new LootParams.Builder(overworld)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(cropPos))
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY);
        matureWheat.getDrops(dupLp);
        check(kolkhoz.totalCropsHarvested == beforeTotal, "Same-tick duplicate getDrops MUST NOT double-count or double-bonus!");

        // Anti-dupe B: Immature crop must NOT receive bonus
        LootParams.Builder immLp = new LootParams.Builder(overworld)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(cropPos.above(2)))
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY);
        List<ItemStack> immDrops = immatureWheat.getDrops(immLp);
        check(immDrops.stream().noneMatch(s -> s.is(Items.WHEAT)), "Immature wheat must never yield wheat bonus");

        // Anti-dupe C: Silk Touch tool must NOT receive bonus
        ItemStack silkAxe = new ItemStack(Items.IRON_AXE);
        silkAxe.enchant(Enchantments.SILK_TOUCH, 1);
        long beforeSilk = kolkhoz.totalBonusYieldItems;
        LootParams.Builder silkLp = new LootParams.Builder(overworld)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(cropPos.above(3)))
                .withParameter(LootContextParams.TOOL, silkAxe);
        matureWheat.getDrops(silkLp);
        check(kolkhoz.totalBonusYieldItems == beforeSilk, "Silk Touch harvest MUST NEVER receive harvest yield bonus!");

        // Anti-dupe D: Player-placed MELON broken immediately MUST NOT receive harvest bonus!
        BlockPos placedMelonPos = cropPos.above(4);
        MinecraftForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(
                BlockSnapshot.create(overworld.dimension(), overworld, placedMelonPos),
                Blocks.AIR.defaultBlockState(), pCom));
        // Mark via actual BlockState melon place event
        overworld.setBlock(placedMelonPos, Blocks.MELON.defaultBlockState(), 2);
        MinecraftForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(
                BlockSnapshot.create(overworld.dimension(), overworld, placedMelonPos),
                Blocks.AIR.defaultBlockState(), pCom));
        long beforeMelon = kolkhoz.totalBonusYieldItems;
        LootParams.Builder melonLp = new LootParams.Builder(overworld)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(placedMelonPos))
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY);
        Blocks.MELON.defaultBlockState().getDrops(melonLp);
        check(kolkhoz.totalBonusYieldItems == beforeMelon, "Player-placed melon MUST NOT grant harvest yield bonus!");

        // 6. Real Agrarianism Farm Enterprise + Livestock Breeding Cooldown & Anti-Boundary-Hopping!
        int agrCx = agrCity.x() >> 4, agrCz = agrCity.z() >> 4;
        overworld.setChunkForced(agrCx, agrCz, true);
        BlockPos agrPlotPos = new BlockPos((agrCx << 4) + 8, 80, (agrCz << 4) + 8);
        moveAndCmd(f, pAgr, agrPlotPos, "plot set type farm");
        ParcelView agrP1 = PropertyBook.effectiveParcel(server, dim, agrPlotPos).orElseThrow();
        FarmEnterprise agrFarm = AgricultureService.createEnterprise(
                server, w, pAgr.getUUID(), false, "Anatolia Golden Wheat Estate", FarmEnterpriseType.PRIVATE_FARM, agrP1);

        // Verify Agrarianism livestock breeding cooldown (-20% -> 6000 becomes 4800) & anti-exploit!
        Cow cowA = EntityType.COW.create(overworld);
        Cow cowB = EntityType.COW.create(overworld);
        cowA.setPos(agrPlotPos.getX() + 0.5, agrPlotPos.getY(), agrPlotPos.getZ() + 0.5);
        cowB.setPos(agrPlotPos.getX() + 1.5, agrPlotPos.getY(), agrPlotPos.getZ() + 0.5);
        overworld.addFreshEntity(cowA);
        overworld.addFreshEntity(cowB);
        // Under HNS severe winter stress, BabyEntitySpawnEvent can be stochastically cancelled; retry until a real uncancelled birth occurs
        boolean bred = false;
        for (int attempt = 0; attempt < 12 && !bred; attempt++) {
            BabyEntitySpawnEvent breedEvt = new BabyEntitySpawnEvent(cowA, cowB, EntityType.COW.create(overworld));
            MinecraftForge.EVENT_BUS.post(breedEvt);
            if (!breedEvt.isCanceled()) bred = true;
        }
        check(bred, "Agrarian farm breeding succeeded");
        cowA.setAge(6000);
        // Fire LivingTickEvent once -> scales 6000 to 4800 and clears pending flag!
        MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent(cowA));
        check(cowA.getAge() == 4800, "Agrarianism -20% breeding cooldown must scale 6000 -> 4800 (got " + cowA.getAge() + ")");
        // Moving cow out and back MUST NOT reset cooldown!
        cowA.setPos(wildPos.getX(), wildPos.getY(), wildPos.getZ());
        MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent(cowA));
        cowA.setPos(agrPlotPos.getX() + 0.5, agrPlotPos.getY(), agrPlotPos.getZ() + 0.5);
        MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent(cowA));
        check(cowA.getAge() == 4800, "Moving cow across farm borders MUST NEVER re-scale or reset breeding cooldown!");
        check(agrFarm.totalLivestockOutputs >= 1, "Breeding offspring recorded on Agrarian enterprise");

        // Verify Chicken egg timer acceleration inside Agrarian FARM plot (use tickCount=41 so HNS tickCount%20==0 stress doesn't interfere on the same tick)
        Chicken hen = EntityType.CHICKEN.create(overworld);
        hen.setPos(agrPlotPos.getX() + 0.5, agrPlotPos.getY(), agrPlotPos.getZ() + 0.5);
        hen.eggTime = 6000;
        hen.tickCount = 40;
        overworld.addFreshEntity(hen);
        // Clear stress interference check: our hook fires on tickCount%40==0, while HNS livestock stress fires on tickCount%20==0.
        // At +30% livestock productivity, our hook reduces eggTime by 12 ticks (40 * 0.30); even with max HNS winter stress (9 ticks), net eggTime < 6000!
        MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent(hen));
        check(hen.eggTime < 6000, "Agrarian livestock productivity (+30%) must accelerate chicken egg timer (got " + hen.eggTime + ")");

        // 7. Physical Storage Registration + Real Treasury Infrastructure & Irrigation Upgrades!
        BlockPos chestPos = agrPlotPos.offset(2, 0, 0);
        overworld.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        AgricultureService.registerStorage(overworld, w, pAgr.getUUID(), false, agrFarm.id, chestPos, "Main Grain Silo", false);
        check(agrFarm.storages.size() == 1, "Physical storage chest registered");

        // Fund AgrFounder with real ledger funds (via admin deposit or minting test setup) & verify -20% infra discount!
        String agrCur = w.officialTownCurrency(agrTown.id());
        // Seed player balance cleanly for upgrade test via ledger mint/initial balance helper
        seedTestFunds(server, pAgr.getUUID(), agrCur, 1000L);
        long beforeBal = Banking.get(server).getBalance(pAgr.getUUID(), agrCur);
        long infraPaid = AgricultureService.upgradeEnterprise(server, w, pAgr.getUUID(), false, agrFarm.id, false);
        // Base 250 * 0.80 (-20% Agrarianism) = 200!
        check(infraPaid == 200L, "Agrarianism Lv1 infrastructure cost must be 200 (-20% of 250), got " + infraPaid);
        check(Banking.get(server).getBalance(pAgr.getUUID(), agrCur) == beforeBal - infraPaid, "Real funds deducted without minting");
        long irrigPaid = AgricultureService.upgradeEnterprise(server, w, pAgr.getUUID(), false, agrFarm.id, true);
        // Base 200 * 0.80 (-15% Agrarianism - 5% Agrarian Specialization policy = -20%) = 160!
        check(irrigPaid == 160L, "Agrarianism Lv1 irrigation cost must be 160 (-20% of 200), got " + irrigPaid);
        check(agrFarm.infrastructureLevel == 1 && agrFarm.irrigationLevel == 1, "Upgrade levels persisted");

        // 8. NPC Farmer Enterprise Assignment (preserves citizen UUID!)
        PopulationData popData = PopulationData.get(server);
        UUID npcId = popData.registerSyntheticWorkerForTest(comTown.id(), "Ivan_Farmer",
                new PopulationData.Site(dim.toString(), comPlot1Pos.asLong()));
        AgricultureService.assignNpcWorker(server, w, pCom.getUUID(), false, kolkhoz.id, npcId);
        check(kolkhoz.assignedWorkers.contains(npcId) && w.agriculture.enterpriseForWorker(npcId) == kolkhoz,
                "NPC citizen UUID linked cleanly to multi-plot farm enterprise");

        // 9. Plot Type Conversion (FARM -> RESIDENTIAL): MUST IMMEDIATELY remove bonuses & detach parcel!
        moveAndCmd(f, pCom, comPlot2Pos, "plot set type residential");
        check(!kolkhoz.parcelIds.contains(comP2.id()), "Converting FARM plot to RESIDENTIAL must immediately detach it from enterprise!");
        NationalFarmProfile convertedProf = AgricultureModifierEngine.resolveParcelProfile(server, dim, comPlot2Pos);
        check(!convertedProf.eligible() && convertedProf.finalNationalCropGrowth() == 0.0,
                "Converted RESIDENTIAL plot must immediately have 0% agricultural bonuses!");

        // 10. HNS Climate Compatibility Check (live when HNS loaded, clean fallback when absent!)
        boolean hnsLoaded = HnsClimateBridge.isHnsLoaded();
        var climateSnap = HnsClimateBridge.evaluate(overworld, agrPlotPos, Blocks.WHEAT);
        check(climateSnap != null && !climateSnap.cropSuitabilities().isEmpty(), "Climate snapshot evaluated cleanly (HNS=" + hnsLoaded + ")");
        var greenhouseSnap = HnsClimateBridge.evaluate(overworld, cropPos, Blocks.WHEAT);
        check(greenhouseSnap.greenhouseProtected() && greenhouseSnap.heatedGreenhouse(),
                "Physical glass + 3-wall + magma greenhouse must be detected accurately (roof="
                        + greenhouseSnap.greenhouseProtected() + ", heated=" + greenhouseSnap.heatedGreenhouse() + ")");
        if (hnsLoaded) {
            check(greenhouseSnap.hnsLoaded() && greenhouseSnap.cropSuitability() > 0.0,
                    "Live HNS bridge must connect and compute positive heated greenhouse wheat suitability (got "
                            + greenhouseSnap.cropSuitability() + ", season=" + greenhouseSnap.seasonName()
                            + ", region=" + greenhouseSnap.regionName() + ")");
            // Verify high-latitude northern winter outdoor block (~80°N inside 1:500 Earth map bounds) returns live frost telemetry
            BlockPos arcticPos = new BlockPos(0, 80, -16500);
            var arcticClimate = HnsClimateBridge.evaluate(overworld, arcticPos, Blocks.MELON_STEM);
            check(arcticClimate.hnsLoaded(), "Live HNS bridge evaluated Arctic outdoor position cleanly");
            if (arcticClimate.forbidsOutdoorGrowth()) {
                double effFrost = AgricultureModifierEngine.computeEffectiveGrowthFormula(
                        1.0, arcticClimate.cropSuitability(), true, 0.35, 0.24, 2.25);
                check(effFrost == 0.0, "Live HNS Arctic frost MUST keep effective crop growth strictly 0.0");
            }
        }
        // Verify absolute zero climate formula invariant
        check(AgricultureModifierEngine.computeEffectiveGrowthFormula(1.0, 0.0, true, 0.35, 0.24, 2.25) == 0.0,
                "Zero climate suitability must remain 0.0 regardless of ideology & infra bonuses");

        // 11. Verify Network Snapshots build cleanly with zero errors (Farm GUI + National Agriculture Overview)
        CompoundTag farmSnap = AgricultureNetwork.buildFarmSnapshot(server, w, pAgr, agrFarm.id, agrP1);
        check(farmSnap.getBoolean("hasEnterprise") && "Anatolia Golden Wheat Estate".equals(farmSnap.getString("farmName")),
                "FarmManagementScreen snapshot valid");
        CompoundTag natAgriSnap = AgricultureNetwork.buildNationalAgricultureSnapshot(server, w, agrNat);
        check(natAgriSnap.getInt("enterpriseCount") >= 1 && natAgriSnap.getInt("farmPlots") >= 1,
                "National Agriculture Overview snapshot valid");

        // 12. Admin Override Persistence Check
        w.agriculture.adminOverrides.cropMatrixOverrides.put(
                AgricultureAdminOverrides.matrixKey("LIBERALISM", FarmEnterpriseType.PRIVATE_FARM), 0.18);
        w.agriculture.adminOverrides.recordAudit(pAdmin.getUUID(), cal.currentEpochSeconds(), "TEST_OVERRIDE", "LIBERALISM:PRIVATE=18%");
        AgricultureModifierEngine.invalidateAll();
        ((net.minecraft.world.level.saveddata.SavedData) w).setDirty();

        overworld.setChunkForced(comCx, comCz, false);
        overworld.setChunkForced(agrCx, agrCz, false);

        LOG.info("HN AGRICULTURE SUMMARY: HNS={} Agraria={} CommunaKolkhoz={} crops={} bonus={} live={} infraCost={} irrigCost={}",
                hnsLoaded, agrFarm.id, kolkhoz.id, kolkhoz.totalCropsHarvested, kolkhoz.totalBonusYieldItems,
                agrFarm.totalLivestockOutputs, infraPaid, irrigPaid);
    }

    private static void verifyRestart(PrototypeServerTest.Suite f) throws Exception {
        MinecraftServer server = f.server;
        WorldRegistry w = WorldRegistry.get(server);

        Nation agrNat = w.namedNation("Agraria");
        Nation comNat = w.namedNation("Communa");
        check("AGRARIANISM".equals(w.politics.stateIdeology(agrNat.id())), "Agrarianism ideology persisted after restart");

        var agrEnts = w.agriculture.enterprisesInNation(agrNat.id());
        check(agrEnts.size() == 1, "Agraria enterprise persisted after restart");
        FarmEnterprise agrFarm = agrEnts.get(0);
        check("Anatolia Golden Wheat Estate".equals(agrFarm.name)
                && agrFarm.infrastructureLevel == 1 && agrFarm.irrigationLevel == 1
                && agrFarm.storages.size() == 1 && agrFarm.totalLivestockOutputs >= 1
                && agrFarm.totalInfrastructureSpent == 360L,
                "Agrarian enterprise levels, storage, livestock stats, and financials persisted cleanly");

        var comEnts = w.agriculture.enterprisesInNation(comNat.id());
        check(comEnts.size() == 1, "Communa enterprise persisted after restart");
        FarmEnterprise kolkhoz = comEnts.get(0);
        check("Red Banner Collective".equals(kolkhoz.name)
                && kolkhoz.type == FarmEnterpriseType.COLLECTIVE_FARM
                && kolkhoz.parcelIds.size() == 2 // Plot 2 was converted to RESIDENTIAL & detached!
                && kolkhoz.assignedWorkers.size() == 1
                && kolkhoz.totalCropsHarvested >= 20
                && kolkhoz.totalBonusYieldItems > 0,
                "Communist collective enterprise multi-plot membership, worker UUID, and production persisted cleanly");

        // Verify admin override persisted & idempotent migration returns false on second load
        Double ovVal = w.agriculture.adminOverrides.cropMatrixOverrides.get("LIBERALISM:PRIVATE_FARM");
        check(ovVal != null && Math.abs(ovVal - 0.18) < 1e-4, "Admin agricultural matrix override persisted after restart");
        check(!w.agriculture.migrateExistingFarmParcelsIfNeeded(), "Migration must be strictly idempotent after restart");

        LOG.info("HN AGRICULTURE RESTART PASS: Agraria={}, Kolkhoz={} (parcels={}, crops={}, bonus={})",
                agrFarm.name, kolkhoz.name, kolkhoz.parcelIds.size(), kolkhoz.totalCropsHarvested, kolkhoz.totalBonusYieldItems);
    }

    private static void execOk(PrototypeServerTest.Suite f, ServerPlayer p, String cmd) throws Exception {
        var source = p.createCommandSourceStack().withSuppressedOutput().withPermission(0);
        int res = f.server.getCommands().getDispatcher().execute(cmd, source);
        check(res >= 1, "Command failed (" + res + "): /" + cmd);
    }

    private static void claimAt(PrototypeServerTest.Suite f, ServerPlayer p, BlockPos pos) throws Exception {
        p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        execOk(f, p, "town claim");
    }

    private static void moveAndCmd(PrototypeServerTest.Suite f, ServerPlayer p, BlockPos pos, String cmd) throws Exception {
        p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        execOk(f, p, cmd);
    }

    private static void seedTestFunds(MinecraftServer server, UUID playerId, String currency, long amount) throws Exception {
        // Use existing WorldRegistry ledger via reflection to seed player test funds in isolated disposable fixture
        WorldRegistry w = WorldRegistry.get(server);
        var fLedger = WorldRegistry.class.getDeclaredField("ledger");
        fLedger.setAccessible(true);
        Object ledger = fLedger.get(w);
        Class<?> accCls = Class.forName("dev.zeorez.historicalnations.core.Ledger$Account");
        var mPlayer = accCls.getDeclaredMethod("player", UUID.class);
        mPlayer.setAccessible(true);
        var mIn = accCls.getDeclaredMethod("in", String.class);
        mIn.setAccessible(true);
        Object acc = mIn.invoke(mPlayer.invoke(null, playerId), currency);
        var mPost = ledger.getClass().getDeclaredMethod("post", accCls, accCls, long.class, String.class, String.class);
        mPost.setAccessible(true);
        mPost.invoke(ledger, null, acc, amount, "test-seed", "agriculture test setup");
    }

    private static dev.zeorez.historicalnations.geography.SettlementAtlas.City pickFreeCity(
            PrototypeServerTest.Suite f, WorldRegistry w, List<int[]> usedCoords) throws Exception {
        var geo = dev.zeorez.historicalnations.geography.Geography.get(f.server).atlas();
        for (var c : geo.directory("", 0, 200)) {
            if (c.disabled() || w.linkedTown(c.id()) != null) continue;
            boolean tooClose = false;
            for (int[] u : usedCoords) {
                long dx = (long) c.x() - u[0];
                long dz = (long) c.z() - u[1];
                if (dx * dx + dz * dz < 400L * 400L) { tooClose = true; break; }
            }
            if (!tooClose) {
                usedCoords.add(new int[]{c.x(), c.z()});
                return c;
            }
        }
        throw new IllegalStateException("No free settlement available for agriculture test");
    }
}
