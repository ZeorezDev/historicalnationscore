package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity;
import dev.zeorez.historicalnations.compat.create.CreateEventHooks;
import dev.zeorez.historicalnations.compat.create.CreateMachineOwnership;
import dev.zeorez.historicalnations.compat.create.CreateMachinePolicy;
import dev.zeorez.historicalnations.compat.create.CreateMachineTracker;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryNetwork;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.industry.FactoryRegistry.*;
import dev.zeorez.historicalnations.property.ParcelProtection;
import dev.zeorez.historicalnations.war.WarModels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Create 6.0.8 specific integration checks (isolated so IndustryTest never loads Create classes
 * when Create is absent in industryAbsent).
 */
final class IndustryCreateChecks {
    private IndustryCreateChecks() {}

    static void runAll(
            PrototypeServerTest.Suite s,
            ServerLevel level,
            ResourceLocation dim,
            WorldRegistry data,
            FactoryRegistry book,
            int baseX,
            int baseZ,
            int rivalX,
            int rivalZ,
            UUID townAId,
            UUID nationAId,
            UUID townBId,
            UUID nationBId,
            CommandSourceStack srcA,
            CommandSourceStack srcB,
            CommandSourceStack srcC,
            CommandSourceStack srcD,
            CommandSourceStack opSrc
    ) throws Exception {
        var dispatcher = s.server.getCommands().getDispatcher();

        Block pressBlock = requireBlock("create:mechanical_press");
        Block mixerBlock = requireBlock("create:mechanical_mixer");
        Block crusherBlock = requireBlock("create:crushing_wheel");
        Block sawBlock = requireBlock("create:mechanical_saw");
        Block harvesterBlock = requireBlock("create:mechanical_harvester");
        Block cogBlock = requireBlock("create:cogwheel");
        Block shaftBlock = requireBlock("create:shaft");
        Block elevatorBlock = requireBlock("create:elevator_pulley");

        // --- A. Machine Classification & Placement Zoning Policy ---
        check(CreateMachinePolicy.classify(pressBlock.defaultBlockState()) == CreateMachinePolicy.Category.HEAVY_INDUSTRIAL, "Press classified HEAVY_INDUSTRIAL");
        check(CreateMachinePolicy.classify(mixerBlock.defaultBlockState()) == CreateMachinePolicy.Category.HEAVY_INDUSTRIAL, "Mixer classified HEAVY_INDUSTRIAL");
        check(CreateMachinePolicy.classify(crusherBlock.defaultBlockState()) == CreateMachinePolicy.Category.HEAVY_INDUSTRIAL, "Crusher classified HEAVY_INDUSTRIAL");
        check(CreateMachinePolicy.classify(sawBlock.defaultBlockState()) == CreateMachinePolicy.Category.HEAVY_INDUSTRIAL, "Saw classified HEAVY_INDUSTRIAL");
        check(CreateMachinePolicy.classify(harvesterBlock.defaultBlockState()) == CreateMachinePolicy.Category.AGRICULTURAL, "Harvester classified AGRICULTURAL");
        check(CreateMachinePolicy.classify(cogBlock.defaultBlockState()) == CreateMachinePolicy.Category.DOMESTIC, "Cogwheel classified DOMESTIC");
        check(CreateMachinePolicy.classify(shaftBlock.defaultBlockState()) == CreateMachinePolicy.Category.DOMESTIC, "Shaft classified DOMESTIC");
        check(CreateMachinePolicy.classify(elevatorBlock.defaultBlockState()) == CreateMachinePolicy.Category.DOMESTIC, "Elevator Pulley classified DOMESTIC");

        BlockPos posA = new BlockPos(baseX, 80, baseZ);
        check(CreateMachinePolicy.checkZoneViolation(level, posA, pressBlock.defaultBlockState(), false) != null,
                "Heavy machine (Press) BLOCKED on RESIDENTIAL plot");
        // Real survival right-click placement on RESIDENTIAL plot: must fail AND preserve item in hand!
        level.setBlockAndUpdate(posA.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(posA, Blocks.AIR.defaultBlockState());
        s.a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        s.a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(pressBlock.asItem(), 1));
        var hitRes = new net.minecraft.world.phys.BlockHitResult(
                net.minecraft.world.phys.Vec3.atCenterOf(posA.below()),
                net.minecraft.core.Direction.UP, posA.below(), false);
        s.a.gameMode.useItemOn(s.a, level, s.a.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hitRes);
        check(level.getBlockState(posA).isAir(), "Survival Press NOT placed on RESIDENTIAL plot");
        check(s.a.getMainHandItem().is(pressBlock.asItem()) && s.a.getMainHandItem().getCount() == 1,
                "Survival Press item PRESERVED in inventory after rejected placement");
        s.a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        check(CreateMachinePolicy.checkZoneViolation(level, posA, harvesterBlock.defaultBlockState(), false) != null,
                "Agricultural machine (Harvester) BLOCKED on RESIDENTIAL plot");
        check(CreateMachinePolicy.checkZoneViolation(level, posA, cogBlock.defaultBlockState(), false) == null,
                "Domestic mechanism (Cogwheel) ALLOWED on RESIDENTIAL plot");
        check(CreateMachinePolicy.checkZoneViolation(level, posA, elevatorBlock.defaultBlockState(), false) == null,
                "Elevator Pulley ALLOWED on RESIDENTIAL plot");

        // Convert base chunk to INDUSTRIAL via /plot set industrial
        s.a.setPos(baseX, 80, baseZ);
        check(dispatcher.execute("plot set industrial", srcA) == 1, "/plot set industrial succeeded");
        check(CreateMachinePolicy.checkZoneViolation(level, posA, pressBlock.defaultBlockState(), false) == null,
                "Heavy machine ALLOWED on INDUSTRIAL plot");

        // Convert chunk (+1, 0) to FARM via /plot set type farm -> Harvester allowed, Press blocked
        BlockPos posFarm = new BlockPos(baseX + 16, 80, baseZ);
        s.a.setPos(baseX + 16, 80, baseZ);
        check(dispatcher.execute("plot set type farm", srcA) == 1, "/plot set type farm succeeded");
        check(CreateMachinePolicy.checkZoneViolation(level, posFarm, harvesterBlock.defaultBlockState(), false) == null,
                "Harvester ALLOWED on FARM plot");
        check(CreateMachinePolicy.checkZoneViolation(level, posFarm, pressBlock.defaultBlockState(), false) != null,
                "Heavy Press BLOCKED on FARM plot");

        // --- B. 3D Quarter Vertical Isolation (Ground Industrial Quarter + Upper Residential Quarter in SAME chunk (0, +1)) ---
        int qMinX = (baseX >> 4) * 16 + 1;
        int qMaxX = (baseX >> 4) * 16 + 14;
        int qMinZ = ((baseZ + 16) >> 4) * 16 + 1;
        int qMaxZ = ((baseZ + 16) >> 4) * 16 + 14;
        s.a.setPos(qMinX, 78, qMinZ);
        check(dispatcher.execute("quarter pos1", srcA) == 1, "Ground quarter pos1");
        s.a.setPos(qMaxX, 84, qMaxZ);
        check(dispatcher.execute("quarter pos2", srcA) == 1, "Ground quarter pos2");
        check(dispatcher.execute("quarter create GroundFactory", srcA) == 1, "Ground 3D quarter created");
        s.a.setPos(baseX, 80, baseZ + 16);
        check(dispatcher.execute("quarter set industrial", srcA) == 1, "Ground 3D quarter set INDUSTRIAL");

        s.a.setPos(qMinX, 86, qMinZ);
        check(dispatcher.execute("quarter pos1", srcA) == 1, "Upper quarter pos1");
        s.a.setPos(qMaxX, 92, qMaxZ);
        check(dispatcher.execute("quarter pos2", srcA) == 1, "Upper quarter pos2");
        check(dispatcher.execute("quarter create UpperFlat", srcA) == 1, "Upper 3D quarter created");
        s.a.setPos(baseX, 88, baseZ + 16);
        check(dispatcher.execute("quarter set owner HnBora", srcA) == 1, "HnBora assigned owner of UpperFlat 3D quarter");

        BlockPos groundPos = new BlockPos(baseX, 80, baseZ + 16);
        BlockPos upperPos = new BlockPos(baseX, 88, baseZ + 16);
        check(CreateMachinePolicy.checkZoneViolation(level, groundPos, pressBlock.defaultBlockState(), false) == null,
                "Press ALLOWED inside ground-floor INDUSTRIAL 3D quarter");
        check(CreateMachinePolicy.checkZoneViolation(level, upperPos, pressBlock.defaultBlockState(), false) != null,
                "Press BLOCKED inside upper-floor RESIDENTIAL 3D quarter in same chunk");

        // Ground-floor Create machine owned by HnAlice CANNOT break/interact into HnBora's upper-floor 3D residential quarter!
        level.setBlockAndUpdate(groundPos, pressBlock.defaultBlockState());
        CreateEventHooks.stampAndIndex(level, groundPos, pressBlock.defaultBlockState(), s.a.getUUID());
        var groundBe = level.getBlockEntity(groundPos);
        check(!CreateProtectionLogic.canStationaryMachineAct(level, groundPos, groundBe, upperPos, "DESTROY", Blocks.STONE.defaultBlockState(), false),
                "Ground-floor Create automation BLOCKED from breaking upper-floor residential 3D quarter");
        check(!CreateProtectionLogic.canTransferItems(level, groundPos, groundBe, upperPos, true),
                "Ground-floor Create logistics BLOCKED from pulling upper-floor residential 3D quarter containers");

        // --- C. Create Factories (MUNICIPAL + STATE + PRIVATE) with zero gold cost ---
        s.a.setPos(baseX, 80, baseZ);
        check(dispatcher.execute("factory create municipal Kumanovo Steel Works", srcA) == 1, "Municipal factory created");
        Factory kumanovo = book.factories.values().stream()
                .filter(f -> f.name.equals("Kumanovo Steel Works")).findFirst().orElseThrow();
        check(kumanovo.ownership == Ownership.MUNICIPAL && kumanovo.owner.equals(townAId), "Municipal owner = town UUID");
        check(dispatcher.execute("factory sector metallurgy", srcA) == 1, "Sector set to METALLURGY");
        check(dispatcher.execute("factory description Heavy steel pressing plant", srcA) == 1, "Description updated");

        s.a.setPos(baseX, 80, baseZ + 16);
        check(dispatcher.execute("factory create state State Quarter Foundry", srcA) == 1, "State factory created on 3D quarter");
        Factory stateFac = book.factories.values().stream()
                .filter(f -> f.name.equals("State Quarter Foundry")).findFirst().orElseThrow();
        check(stateFac.ownership == Ownership.STATE && stateFac.owner.equals(nationAId), "State owner = nation UUID");

        s.a.setPos(baseX + 16, 80, baseZ);
        check(dispatcher.execute("plot set industrial", srcA) == 1, "Chunk (+1,0) converted to industrial");
        check(dispatcher.execute("plot forsale 0", srcA) == 1, "Plot (+1,0) listed for sale");
        s.b.setPos(baseX + 16, 80, baseZ);
        check(dispatcher.execute("plot claim", srcB) == 1, "HnBora claimed private industrial plot");
        check(dispatcher.execute("factory create private Bora Machine Shop", srcB) == 1, "Private factory created by HnBora");
        Factory boraFac = book.factories.values().stream()
                .filter(f -> f.name.equals("Bora Machine Shop")).findFirst().orElseThrow();
        check(boraFac.ownership == Ownership.PRIVATE && boraFac.owner.equals(s.b.getUUID()), "Private owner = player UUID");

        // Unauthorized town citizen (HnCem) CANNOT access HnBora's private industrial plot machines!
        check(!ParcelProtection.permitsActor(level, posFarm, s.c.getUUID(), "INTERACT", pressBlock.defaultBlockState()),
                "Unauthorized citizen BLOCKED from private industrial plot machines");
        // Fallback Create Deployer UUID ALWAYS blocked on protected parcel!
        UUID fallbackDeployer = UUID.fromString("9e2faded-cafe-4ec2-c314-dad129ae971d");
        check(!ParcelProtection.permitsActor(level, posFarm, fallbackDeployer, "DESTROY", Blocks.STONE.defaultBlockState()),
                "Create fallback Deployer UUID blocked on protected parcel");

        // Place press in Bora's factory -> verify machine indexing + deletion preserves physical block + plot sale revokes authority
        level.setBlockAndUpdate(posFarm, pressBlock.defaultBlockState());
        CreateEventHooks.stampAndIndex(level, posFarm, pressBlock.defaultBlockState(), s.b.getUUID());
        check(boraFac.machines.size() == 1, "Machine indexed in private factory");
        check(kumanovo.machines.values().stream().noneMatch(m -> m.x == posFarm.getX() && m.z == posFarm.getZ()),
                "Single machine never duplicated across factories");

        s.b.setPos(baseX + 16, 80, baseZ);
        check(dispatcher.execute("factory delete confirm", srcB) == 1, "Private factory deleted");
        check(level.getBlockState(posFarm).is(pressBlock), "Deleting factory PRESERVED physical Create block");
        check(dispatcher.execute("plot forsale 0", srcB) == 1, "HnBora lists plot for sale");
        s.a.setPos(baseX + 16, 80, baseZ);
        check(dispatcher.execute("plot claim", srcA) == 1, "HnAlice claims plot from HnBora");
        var soldBe = level.getBlockEntity(posFarm);
        check(!CreateProtectionLogic.canStationaryMachineProcess(level, posFarm, soldBe, false),
                "Old owner HnBora's machine dynamically halted after plot sale");

        // --- D. Real Mechanical Press Runtime Halting + Anti-Fake Production + Multi-Process Verified Production ---
        level.setBlockAndUpdate(posA, pressBlock.defaultBlockState());
        CreateEventHooks.stampAndIndex(level, posA, pressBlock.defaultBlockState(), s.a.getUUID());
        var press = (MechanicalPressBlockEntity) level.getBlockEntity(posA);
        check(press != null, "Real MechanicalPressBlockEntity created");
        check(s.a.getUUID().equals(CreateMachineOwnership.resolveOwner(level, posA, press)), "Persistent machine owner stamped");

        checkApproval(s, level, book, kumanovo, press, baseX, baseZ, srcA, srcB, opSrc);

        var input = new TransportedItemStack(new ItemStack(Items.IRON_INGOT));
        var output = new ArrayList<ItemStack>();
        check(press.tryProcessOnBelt(input, output, true) && kumanovo.total() == 0,
                "Press simulation does NOT record production");
        check(press.tryProcessOnBelt(input, output, false) && output.size() == 1 && kumanovo.total() == 1,
                "Real Mechanical Press belt output recorded once");

        // Runtime Zoning Halt: convert plot to RESIDENTIAL -> physical block stays, pressing HALTS!
        s.a.setPos(baseX, 80, baseZ);
        check(dispatcher.execute("plot set type residential", srcA) == 1, "Plot converted to residential");
        check(level.getBlockState(posA).is(pressBlock), "Physical press NOT deleted on zone conversion");
        check(!press.tryProcessOnBelt(new TransportedItemStack(new ItemStack(Items.IRON_INGOT)), new ArrayList<>(), false)
                && kumanovo.total() == 1, "Runtime halting stopped press on residential plot");

        // Restore plot to INDUSTRIAL -> pressing resumes!
        check(dispatcher.execute("plot set industrial", srcA) == 1, "Plot restored to industrial");
        check(press.tryProcessOnBelt(new TransportedItemStack(new ItemStack(Items.IRON_INGOT)), new ArrayList<>(), false)
                && kumanovo.total() == 2, "Press resumed cleanly after restoring industrial plot");

        // Sequenced Assembly anti-fake check: transitional item ("SequencedAssembly") MUST NOT be counted!
        ItemStack transitional = new ItemStack(Items.IRON_INGOT);
        CompoundTag seqTag = new CompoundTag();
        seqTag.putString("id", "create:precision_mechanism");
        transitional.getOrCreateTag().put("SequencedAssembly", seqTag);
        FactoryProduction.recordAt(level, posA, ResourceLocation.parse("create:deployer"),
                ResourceLocation.parse("create:deploying"), List.of(transitional), null, "DEPLOYING");
        check(kumanovo.total() == 2, "Transitional SequencedAssembly item NOT counted");

        // Verified Mixing + Crushing outputs recorded cleanly
        FactoryProduction.recordAt(level, posA, ResourceLocation.parse("create:mechanical_mixer"),
                ResourceLocation.parse("create:mixing"), List.of(new ItemStack(Items.GOLD_INGOT, 1)), null, "MIXING");
        FactoryProduction.recordAt(level, posA, ResourceLocation.parse("create:crushing_wheel"),
                ResourceLocation.parse("create:crushing"), List.of(new ItemStack(Items.COAL, 1)), null, "CRUSHING");
        check(kumanovo.total() == 4, "Verified multi-process outputs recorded (total=4)");
        check(kumanovo.computeStatus() == FactoryStatus.ACTIVE, "Producing factory marked ACTIVE");

        // Live machine state refresh (zero forced chunk loading)
        CreateMachineTracker.refreshFactoryMachines(s.server, kumanovo);
        var rec = kumanovo.machines.values().stream().filter(m -> m.x == posA.getX() && m.z == posA.getZ()).findFirst().orElseThrow();
        check(rec.state == MachineState.NO_POWER || rec.state == MachineState.OPERATIONAL || rec.state == MachineState.IDLE,
                "Live machine state resolved: " + rec.state);

        // --- E. Cross-Border Security Matrix (Foreign Town + Fluids + Schematicannon) ---
        BlockPos rivalPos = new BlockPos(rivalX, 80, rivalZ);
        check(!CreateProtectionLogic.canStationaryMachineAct(level, posA, press, rivalPos, "DESTROY", Blocks.STONE.defaultBlockState(), false),
                "Cross-border Drill/Saw/Contraption BLOCKED against foreign town");
        check(!CreateProtectionLogic.canTransferItems(level, posA, press, rivalPos, true),
                "Cross-border Chute/Funnel/Arm/PSI/Frogport BLOCKED against foreign town");
        check(!CreateProtectionLogic.canTransferFluids(level, posA, press, rivalPos),
                "Cross-border Fluid Pipe/Hose Pulley/OpenEndedPipe BLOCKED against foreign town");
        check(!CreateProtectionLogic.canActorPerformAt(level, rivalPos, s.a.getUUID(), "BUILD", Blocks.STONE.defaultBlockState()),
                "Schematicannon BLOCKED from placing in foreign town");
        check(CreateMachinePolicy.checkZoneViolation(level, upperPos, pressBlock.defaultBlockState(), false) != null,
                "Schematicannon BLOCKED from placing heavy machine into residential 3D quarter");

        // --- F. War Compatibility: enemy Create automation blocked & occupied factory handling ---
        UUID warId = UUID.randomUUID();
        WarModels.WarRecord war = new WarModels.WarRecord(
                warId, nationBId, nationAId, false, System.currentTimeMillis(), System.currentTimeMillis(), WarModels.WarState.ACTIVE);
        data.wars.addWar(war);
        check(!CreateProtectionLogic.canActorPerformAt(level, posA, s.d.getUUID(), "DESTROY", Blocks.STONE.defaultBlockState()),
                "Enemy nation Create automation BLOCKED during active war");

        Location locA = new Location(dim, baseX >> 4, baseZ >> 4);
        data.wars.putOccupation(war, new WarModels.OccupiedChunk(
                locA, warId, townAId, nationAId, nationBId, s.d.getUUID(), System.currentTimeMillis(), true));
        dev.zeorez.historicalnations.TerritoryConfig.INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES.set(true);
        try {
            dev.zeorez.historicalnations.industry.IndustryBridge.invalidatePermissions();
            check(!CreateProtectionLogic.canStationaryMachineProcess(level, posA, press, false),
                    "Occupied factory machine halted when suspendOccupiedFactories is active");
        } finally {
            dev.zeorez.historicalnations.TerritoryConfig.INDUSTRY_WAR_SUSPEND_OCCUPIED_FACTORIES.set(false);
            dev.zeorez.historicalnations.industry.IndustryBridge.invalidatePermissions();
        }
        var enemySnap = FactoryNetwork.buildSnapshot(s.d, kumanovo, 0);
        check(!enemySnap.canViewPrivate() && enemySnap.prod24h() == 0,
                "Enemy wartime industrial intelligence restricted in FactorySnapshotPacket");
        check(kumanovo.owner.equals(townAId), "Factory original owner preserved during wartime occupation");

        // Clean up test war so restart test verifies clean active factory
        data.wars.clearWarOccupations(war);
        war.state = WarModels.WarState.CONCLUDED;
    }

    /** Motor -> shaft -> millstone column; returns the shaft and the millstone. */
    private static KineticBlockEntity[] powerLine(PrototypeServerTest.Suite s, ServerLevel level, BlockPos base) {
        var up = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        level.setBlockAndUpdate(base, requireBlock("create:creative_motor").defaultBlockState()
                .setValue(up, net.minecraft.core.Direction.UP));
        level.setBlockAndUpdate(base.above(), requireBlock("create:shaft").defaultBlockState());
        level.setBlockAndUpdate(base.above(2), requireBlock("create:millstone").defaultBlockState());
        var line = new KineticBlockEntity[3];
        for (int i = 0; i < 3; i++) {
            BlockPos pos = base.above(i);
            CreateEventHooks.stampAndIndex(level, pos, level.getBlockState(pos), s.a.getUUID());
            line[i] = (KineticBlockEntity) level.getBlockEntity(pos);
        }
        tick(line);
        check(line[1].getTheoreticalSpeed() != 0 && line[2].getTheoreticalSpeed() != 0, "Motor drives the shaft line");
        return new KineticBlockEntity[]{line[1], line[2], line[0]};
    }

    private static void tick(KineticBlockEntity... line) {
        for (int i = 0; i < 5; i++) for (var be : line) be.tick();
    }

    private static boolean fails(net.minecraft.server.MinecraftServer server, String command, CommandSourceStack src) {
        try {
            server.getCommands().getDispatcher().execute(command, src);
            return false;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException expected) {
            return true;
        }
    }

    private static void checkApproval(PrototypeServerTest.Suite s, ServerLevel level, FactoryRegistry book, Factory f,
            MechanicalPressBlockEntity press, int baseX, int baseZ, CommandSourceStack srcA, CommandSourceStack srcB,
            CommandSourceStack opSrc) throws Exception {
        var d = s.server.getCommands().getDispatcher();
        BlockPos base = new BlockPos(baseX + 3, 80, baseZ + 3);
        var line = powerLine(s, level, base);
        check(f.approval == Approval.DRAFT && f.computeStatus() == FactoryStatus.UNAPPROVED, "New factory starts unapproved");
        check(line[0].getSpeed() == 0 && line[1].getSpeed() == 0, "Unapproved factory has no power");
        check(!press.tryProcessOnBelt(new TransportedItemStack(new ItemStack(Items.IRON_INGOT)), new ArrayList<>(), false)
                && f.total() == 0, "Unapproved factory cannot process");
        CreateMachineTracker.refreshFactoryMachines(s.server, f);
        check(f.machines.values().stream().allMatch(m -> m.state == MachineState.BLOCKED), "Machines reported BLOCKED");

        // What a client decodes from the sync packet must be stopped too, with an explanation
        var copy = (KineticBlockEntity) ((net.minecraft.world.level.block.EntityBlock) line[1].getBlockState().getBlock())
                .newBlockEntity(line[1].getBlockPos(), line[1].getBlockState());
        copy.setLevel(level);
        copy.readClient(line[1].getUpdateTag());
        var tip = new ArrayList<net.minecraft.network.chat.Component>();
        check(copy.getTheoreticalSpeed() != 0 && copy.getSpeed() == 0 && copy.addToTooltip(tip, false) && tip.size() == 2,
                "Power hold and tooltip synced to clients");

        // Power outside factories is untouched, unregistered industrial land is not a loophole
        BlockPos far = new BlockPos(baseX + 32 + 3, 80, baseZ + 3);
        s.a.setPos(baseX + 32, 80, baseZ);
        var other = powerLine(s, level, far);
        check(other[0].getSpeed() != 0, "Shaft on a residential plot keeps its power");
        check(d.execute("plot set industrial", srcA) == 1, "Second plot industrial");
        FactoryRegistry.get(s.server).changed();
        tick(other);
        check(other[0].getSpeed() == 0 && other[1].getSpeed() == 0, "Industrial plot without a factory has no power");

        s.a.setPos(baseX, 80, baseZ);
        s.b.setPos(baseX, 80, baseZ);
        check(fails(s.server, "factory request", srcB), "Outsider cannot request approval");
        check(fails(s.server, "hnc admin industry approve " + f.id, srcA), "Player cannot approve");
        check(d.execute("factory request", srcA) == 1 && f.approval == Approval.PENDING, "Approval requested");
        check(fails(s.server, "factory request", srcA), "Duplicate request refused");
        tick(line);
        check(line[1].getSpeed() == 0 && f.computeStatus() == FactoryStatus.PENDING_APPROVAL, "Pending factory has no power");
        check(d.execute("hnc admin industry requests", opSrc) == 1, "Admin lists the request");

        check(d.execute("hnc admin industry reject " + f.id + " Build a real hall", opSrc) == 1, "Admin rejects");
        tick(line);
        check(f.approval == Approval.REJECTED && f.reviewReason.equals("Build a real hall") && line[1].getSpeed() == 0,
                "Rejected factory has no power");

        check(d.execute("factory request", srcA) == 1, "Request again after rejection");
        check(d.execute("hnc admin industry visit " + f.id, opSrc) == 1
                && s.a.blockPosition().getX() >> 4 == baseX >> 4 && s.a.blockPosition().getZ() >> 4 == baseZ >> 4, "Admin visits");
        s.a.setPos(baseX, 80, baseZ);
        check(d.execute("hnc admin industry approve", opSrc) == 1 && f.approval == Approval.APPROVED, "Admin approves on site");
        tick(line);
        check(line[0].getSpeed() != 0 && line[1].getSpeed() != 0, "Power arrives by itself after approval");
        check(fails(s.server, "factory request", srcA), "Approved factory needs no new request");

        // Land added later needs its own review and never stops the reviewed part
        s.a.setPos(baseX + 32, 80, baseZ);
        check(d.execute("factory plot add " + f.id, srcA) == 1, "Extension linked");
        tick(line); tick(other);
        check(line[1].getSpeed() != 0 && other[1].getSpeed() == 0, "Extension waits, approved part runs: main=" + line[1].getSpeed() + "/" + line[1].getTheoreticalSpeed()
                + " ext=" + other[1].getSpeed() + "/" + other[1].getTheoreticalSpeed() + " approved=" + f.approvedLand
                + " land=" + f.land + " suspended=" + f.suspended + ":" + f.suspendedReason);
        check(d.execute("factory request", srcA) == 1, "Extension requested");
        check(d.execute("hnc admin industry reject " + f.id, opSrc) == 1, "Extension rejected");
        tick(line); tick(other);
        check(line[1].getSpeed() != 0 && other[1].getSpeed() == 0, "Rejected extension leaves approved part running");
        check(d.execute("factory plot remove", srcA) == 1, "Extension unlinked");
        for (int i = 2; i >= 0; i--) level.setBlockAndUpdate(far.above(i), Blocks.AIR.defaultBlockState());

        // Suspension and later withdrawal both cut the power again
        s.server.getPlayerList().op(s.a.getGameProfile()); // suspend/resume check the player, not the source
        check(d.execute("hnc admin industry suspend " + f.id, opSrc) == 1, "Suspend");
        tick(line);
        check(line[1].getSpeed() == 0, "Suspended factory has no power");
        check(d.execute("hnc admin industry resume " + f.id, opSrc) == 1, "Resume");
        tick(line);
        check(line[1].getSpeed() != 0, "Resumed factory has power");
        s.server.getPlayerList().deop(s.a.getGameProfile());
        check(d.execute("hnc admin industry reject " + f.id, opSrc) == 1, "Approval withdrawn");
        tick(line);
        check(line[1].getSpeed() == 0 && f.approvedLand.isEmpty(), "Withdrawn approval cuts power");
        check(d.execute("hnc admin industry approve " + f.id, opSrc) == 1, "Approved again");
        tick(line);
        tick(press);
        check(!press.isOverStressed() && line[1].getSpeed() != 0, "Second approval restores every machine");

        // A buyer can register over the previous owner's stale factory
        s.a.setPos(baseX + 16, 80, baseZ);
        check(d.execute("factory create private Old Owner Works", srcA) == 1, "Old owner factory");
        check(d.execute("plot forsale 0", srcA) == 1, "Factory plot listed");
        s.b.setPos(baseX + 16, 80, baseZ);
        check(d.execute("plot claim", srcB) == 1, "Factory plot sold");
        check(d.execute("factory create private New Owner Works", srcB) == 1
                && book.factories.values().stream().noneMatch(x -> x.name.equals("Old Owner Works")), "Buyer replaces stale factory");
        s.a.setPos(baseX, 80, baseZ);
        LogUtils.getLogger().info("HN FACTORY APPROVAL VERIFIED");
    }

    private static Block requireBlock(String id) {
        Block b = ForgeRegistries.BLOCKS.getValue(ResourceLocation.parse(id));
        check(b != null && b != Blocks.AIR, "Create 6.0.8 block exists: " + id);
        return b;
    }
}
