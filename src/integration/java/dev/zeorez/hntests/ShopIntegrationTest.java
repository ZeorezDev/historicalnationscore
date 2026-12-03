package dev.zeorez.hntests;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.EconomyApi;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.map.PoliticalMapServer;
import dev.zeorez.historicalnations.shop.ShopChestMenu;
import dev.zeorez.historicalnations.shop.ShopModels;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.SignVisualState;
import dev.zeorez.historicalnations.shop.ShopModels.StaffPermission;
import dev.zeorez.historicalnations.shop.ShopNetwork;
import dev.zeorez.historicalnations.shop.ShopProtection;
import dev.zeorez.historicalnations.shop.ShopService;
import dev.zeorez.historicalnations.shop.ShopSignManager;
import dev.zeorez.historicalnations.shop.ShopStockHelper;
import dev.zeorez.historicalnations.war.WarModels.OccupiedChunk;
import dev.zeorez.historicalnations.war.WarModels.WarRecord;
import dev.zeorez.historicalnations.war.WarModels.WarState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.items.IItemHandler;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.config.ServerConfig;

import java.util.List;
import java.util.UUID;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Exhaustive dedicated-server verification suite for Historical Nations Core v12.3.0
 * covering Mandatory Scenarios 1 through 34 (with Scenario 35 exercised in ShopClientTest + shopNetwork).
 */
final class ShopIntegrationTest {
    private final PrototypeServerTest.Suite s;

    ShopIntegrationTest(PrototypeServerTest.Suite suite) {
        this.s = suite;
    }

    private static void placeSingleChest(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos.relative(facing), Blocks.AIR.defaultBlockState(), 3);
        BlockState st = Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, facing)
                .setValue(ChestBlock.TYPE, ChestType.SINGLE);
        level.setBlock(pos, st, 3);
    }

    private static void placeDoubleChest(ServerLevel level, BlockPos leftPos, BlockPos rightPos, Direction facing) {
        level.setBlock(leftPos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(rightPos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(leftPos.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(rightPos.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(leftPos.relative(facing), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(rightPos.relative(facing), Blocks.AIR.defaultBlockState(), 3);
        // For FACING = SOUTH, ChestBlock.getConnectedDirection: LEFT connects EAST, RIGHT connects WEST
        level.setBlock(leftPos, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, facing)
                .setValue(ChestBlock.TYPE, ChestType.LEFT), 3);
        level.setBlock(rightPos, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, facing)
                .setValue(ChestBlock.TYPE, ChestType.RIGHT), 3);
    }

    private static void lookAt(ServerPlayer player, BlockPos target) {
        player.setPos(target.getX() + 0.5D, target.getY(), target.getZ() + 2.0D);
        Vec3 eye = player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(target);
        double dx = center.x - eye.x;
        double dy = center.y - eye.y;
        double dz = center.z - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horiz)));
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
        player.setYHeadRot(yaw);
    }

    private static PlayerInteractEvent.LeftClickBlock fireLeftClick(ServerPlayer player, BlockPos pos, ItemStack hand) {
        player.setItemInHand(InteractionHand.MAIN_HAND, hand);
        var evt = new PlayerInteractEvent.LeftClickBlock(player, pos, Direction.SOUTH);
        MinecraftForge.EVENT_BUS.post(evt);
        return evt;
    }

    private static ServerChatEvent fireChat(ServerPlayer player, String rawText) {
        var evt = new ServerChatEvent(player, rawText, Component.literal(rawText));
        ShopProtection.onServerChat(evt);
        return evt;
    }

    void setup() throws Exception {
        var server = s.server;
        var level = server.overworld();
        var dim = level.dimension().location();
        var data = WorldRegistry.get(server);
        var bank = EconomyApi.get(server);

        TerritoryConfig.LIMIT.set(64);
        ServerConfig.CONFIG.maxPlayerClaims.set(128);

        // Found Yugoslavia -> Kumanovo (chunk 10, 0..3, mayor s.a) and Germany -> Berlin (chunk 16, 0, mayor s.b)
        // Citizen s.c in Kumanovo; Citizen s.d in Berlin
        GoldCosts.giveGold(s.a, 250);
        s.a.setPos(10 * 16 + 8, 80, 8);
        s.command(s.a, "town create Kumanovo", "town_created");
        s.a.setPos(11 * 16 + 8, 80, 8);
        s.command(s.a, "town claim", "land_claimed");
        s.a.setPos(12 * 16 + 8, 80, 8);
        s.command(s.a, "town claim", "land_claimed");
        s.a.setPos(10 * 16 + 8, 80, 8);
        s.command(s.a, "nation create Yugoslavia", "nation_created");
        s.command(s.a, "nation currency create Dinar D YUD", "updated");
        s.command(s.a, "nation centralbank issue 5000", "updated");
        s.command(s.a, "nation bank withdraw 5000 YUD", "payment_done");

        GoldCosts.giveGold(s.b, 250);
        s.b.setPos(16 * 16 + 8, 80, 8);
        s.command(s.b, "town create Berlin", "town_created");
        s.command(s.b, "nation create Germany", "nation_created");

        s.command(s.a, "town invite HnCem", "invited");
        s.command(s.c, "town accept Kumanovo", "town_joined");
        s.command(s.b, "town invite HnDeniz", "invited");
        s.command(s.d, "town accept Berlin", "town_joined");

        // Fund wallets in YUD and TRY
        s.command(s.a, "money pay HnBora 1000 YUD", "payment_done");
        s.command(s.a, "money pay HnCem 500 YUD", "payment_done");
        s.command(s.a, "money pay HnDeniz 500 YUD", "payment_done");
        EconomyTest.operator(server, "give player HnBora 500 shop try test");

        // --- TEST 2: Block shop creation on Wilderness, Personal OPAC Claim, and Normal RESIDENTIAL Plot ---
        BlockPos wildChest = new BlockPos(8 * 16 + 5, 80, 5); // unclaimed wilderness chunk (8,0)
        placeSingleChest(level, wildChest, Direction.SOUTH);
        s.a.setPos(wildChest.getX() + 0.5, 80, wildChest.getZ() + 1.5);
        var wildClick = fireLeftClick(s.a, wildChest, new ItemStack(Items.BREAD, 1));
        check(!wildClick.isCanceled() && !ShopService.hasPendingCreation(s.a.getUUID())
                && data.shops.atChest(dim, wildChest) == null, "Test 2a: Wilderness shop blocked & vanilla break preserved");

        // Personal OPAC claim at chunk (9, 0)
        OpenPACServerAPI.get(server).getServerClaimsManager().claim(dim, s.a.getUUID(), 0, 9, 0, false);
        BlockPos personalChest = new BlockPos(9 * 16 + 5, 80, 5);
        placeSingleChest(level, personalChest, Direction.SOUTH);
        s.a.setPos(personalChest.getX() + 0.5, 80, personalChest.getZ() + 1.5);
        var persClick = fireLeftClick(s.a, personalChest, new ItemStack(Items.BREAD, 1));
        check(!persClick.isCanceled() && !ShopService.hasPendingCreation(s.a.getUUID()), "Test 2b: Personal OPAC claim not treated as shop plot");

        // Normal RESIDENTIAL town plot at chunk (10, 0)
        BlockPos resChest = new BlockPos(10 * 16 + 4, 80, 4);
        placeSingleChest(level, resChest, Direction.SOUTH);
        lookAt(s.a, resChest);
        var resClick = fireLeftClick(s.a, resChest, new ItemStack(Items.BREAD, 1));
        check(!resClick.isCanceled() && !ShopService.hasPendingCreation(s.a.getUUID()), "Test 2c: Residential plot blocks shop & preserves chest break");
        s.command(s.a, "qs create 5", "!shop_plot_required");

        // --- TEST 1: Shop Plot creation (/plot set shop) ---
        s.a.setPos(10 * 16 + 4, 80, 4);
        s.command(s.a, "plot set shop", "updated");
        s.command(s.a, "plot set name MainBazaar", "updated");

        // Unauthorized citizen (s.c) cannot create shop on unowned municipal SHOP plot without ownership/trust
        lookAt(s.c, resChest);
        var unauthClick = fireLeftClick(s.c, resChest, new ItemStack(Items.BREAD, 1));
        check(unauthClick.isCanceled() && !ShopService.hasPendingCreation(s.c.getUUID()), "Unauthorized citizen blocked on municipal shop plot");

        // --- TEST 3: 3D Quarter Ownership & Shop Permissions inside same chunk (11, 0) ---
        // Ground floor Quarter (Y 80..83) = SHOP owned by s.c; Upper floor Quarter (Y 85..88) = APARTMENT owned by s.a
        s.a.setPos(11 * 16 + 2, 80, 2);
        s.command(s.a, "quarter pos1", "corner");
        s.a.setPos(11 * 16 + 10, 83, 10);
        s.command(s.a, "quarter pos2", "corner");
        s.command(s.a, "quarter create GroundBakery", "updated");
        s.a.setPos(11 * 16 + 4, 80, 4);
        s.command(s.a, "quarter set type shop", "updated");
        s.command(s.a, "quarter set owner HnCem", "updated");

        s.a.setPos(11 * 16 + 2, 85, 2);
        s.command(s.a, "quarter pos1", "corner");
        s.a.setPos(11 * 16 + 10, 88, 10);
        s.command(s.a, "quarter pos2", "corner");
        s.command(s.a, "quarter create UpperFlat", "updated"); // Kind = APARTMENT

        BlockPos groundQuarterChest = new BlockPos(11 * 16 + 5, 80, 5);
        BlockPos upperQuarterChest = new BlockPos(11 * 16 + 5, 85, 5);
        placeSingleChest(level, groundQuarterChest, Direction.SOUTH);
        placeSingleChest(level, upperQuarterChest, Direction.SOUTH);

        // s.a (even as Mayor!) cannot intrude into s.c's privately owned GroundBakery quarter, nor open shop in APARTMENT quarter!
        lookAt(s.a, groundQuarterChest);
        fireLeftClick(s.a, groundQuarterChest, new ItemStack(Items.BREAD, 1));
        check(!ShopService.hasPendingCreation(s.a.getUUID()), "Test 3a: Other player cannot open shop in s.c's private quarter");

        s.a.setPos(upperQuarterChest.getX() + 0.5, 85, upperQuarterChest.getZ() + 1.5);
        fireLeftClick(s.a, upperQuarterChest, new ItemStack(Items.BREAD, 1));
        check(!ShopService.hasPendingCreation(s.a.getUUID()), "Test 3b: APARTMENT quarter above SHOP quarter rejects shop");

        // s.c CAN create a shop in their own GroundBakery SHOP quarter!
        lookAt(s.c, groundQuarterChest);
        var qClick = fireLeftClick(s.c, groundQuarterChest, new ItemStack(Items.COOKIE, 1));
        check(qClick.isCanceled() && ShopService.hasPendingCreation(s.c.getUUID()), "Test 3c: Quarter owner starts shop creation");
        var qChat = fireChat(s.c, "3");
        check(qChat.isCanceled() && data.shops.atChest(dim, groundQuarterChest) != null, "Test 3d: Quarter shop created");

        // --- TEST 4, 5, 6: Left-Click Creation, Chat Input Security & Validation, SELL SHOP ---
        BlockPos breadShopPos = resChest; // on chunk (10, 0) SHOP plot
        // Place a decorative block on EAST side to verify sign placement never overwrites player blocks!
        level.setBlock(breadShopPos.east(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 3);
        lookAt(s.a, breadShopPos);
        var createClick = fireLeftClick(s.a, breadShopPos, new ItemStack(Items.BREAD, 8));
        check(createClick.isCanceled() && ShopService.hasPendingCreation(s.a.getUUID()), "Test 4: Left-click starts pending creation");

        // Invalid chat inputs: all must cancel global chat AND reject creation!
        for (String bad : List.of("-5", "0", "free", "99999999999999999999999")) {
            var badEvt = fireChat(s.a, bad);
            check(badEvt.isCanceled(), "Test 5a: Chat price input never broadcasts globally (" + bad + ")");
            check(ShopService.hasPendingCreation(s.a.getUUID()) && data.shops.atChest(dim, breadShopPos) == null,
                    "Test 5b: Invalid input rejected (" + bad + ")");
        }
        // Test CANCEL
        check(fireChat(s.a, "CANCEL").isCanceled() && !ShopService.hasPendingCreation(s.a.getUUID()), "Test 5c: CANCEL aborts session");

        // Restart and test distance auto-cancel
        fireLeftClick(s.a, breadShopPos, new ItemStack(Items.BREAD, 1));
        s.a.setPos(breadShopPos.getX() + 30, 80, breadShopPos.getZ() + 30);
        ShopService.checkPendingCreationTimeoutAndDistance(s.a);
        check(!ShopService.hasPendingCreation(s.a.getUUID()), "Test 5d: Moving away cancels session");

        // Valid creation with price = 5 (Gold default)
        lookAt(s.a, breadShopPos);
        fireLeftClick(s.a, breadShopPos, new ItemStack(Items.BREAD, 1));
        var okChat = fireChat(s.a, "5");
        check(okChat.isCanceled(), "Test 5e: Valid price chat canceled from global broadcast");

        PlayerShop breadShop = data.shops.atChest(dim, breadShopPos);
        check(breadShop != null && breadShop.mode == ShopMode.SELL && breadShop.price == 5 && breadShop.isGoldCurrency(),
                "Test 6: SELL SHOP created with 5 Gold");
        check(level.getBlockState(breadShopPos.east()).is(Blocks.CHISELED_STONE_BRICKS), "Player decorative block preserved");

        // --- TEST 10, 13, 14: Bulk Size, Sign Colors (Red -> Green -> Yellow -> Red), and Zero Server ItemEntities ---
        check(breadShop.signPos != null && level.getBlockEntity(breadShop.signPos) instanceof SignBlockEntity, "Physical shop sign placed");
        SignBlockEntity breadSign = (SignBlockEntity) level.getBlockEntity(breadShop.signPos);
        check(breadSign.isWaxed(), "Test 31a: Shop sign waxed server-side against forged SignUpdatePacket");
        check(breadSign.getFrontText().getColor() == DyeColor.RED, "Test 13a: Empty shop sign starts RED (Out of Stock)");
        check(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(breadShopPos).inflate(4.0D)).isEmpty(),
                "Test 14: Zero physical ItemEntities spawned on server for 3D floating display");

        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs size 16", "shop_size_changed");
        check(breadShop.bulkSize == 16, "Test 10: /qs size 16 updated bulkSize");

        // Stock 48 Bread (3 packages of 16 -> GREEN sign!)
        ChestBlockEntity breadChestBe = (ChestBlockEntity) level.getBlockEntity(breadShopPos);
        breadChestBe.setItem(0, new ItemStack(Items.BREAD, 48));
        ShopSignManager.refreshShop(level, data, breadShop);
        check(breadSign.getFrontText().getColor() == DyeColor.GREEN, "Test 13b: Stocked shop sign turns GREEN");

        // --- TEST 8, 22, 23: Physical Gold Purchase, Insufficient Gold, Full Inventory, and /qs collect ---
        s.b.getInventory().clearContent();
        s.b.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);

        // Test 22 (Gold): Buyer has 0 Gold -> rejected!
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 5L),
                "shop_insufficient_gold", "Test 22a: Insufficient Gold rejected");

        // Test 23: Buyer has 20 Gold in offhand, ALL 36 main slots full of Dirt -> rejected with zero gold lost!
        for (int i = 0; i < s.b.getInventory().items.size(); i++) {
            s.b.getInventory().items.set(i, new ItemStack(Items.DIRT, 64));
        }
        s.b.getInventory().offhand.set(0, new ItemStack(Items.GOLD_INGOT, 20));
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 5L),
                "trade_full", "Test 23: Full buyer inventory rejected before taking Gold");
        check(GoldCosts.countGold(s.b) == 20 && breadShop.goldReserve == 0, "Test 23b: Zero Gold lost on full inventory");

        s.b.getInventory().clearContent();
        GoldCosts.giveGold(s.b, 20);

        // Buy 1 package (16 Bread for 5 Gold) -> leaves 32 Bread (2 packages <= lowStockThreshold=2 -> YELLOW sign!)
        UUID req1 = UUID.randomUUID();
        ShopService.executeAtomicTrade(s.b, level, breadShop, req1, breadShop.configRevision, ShopMode.SELL, 1, 5L);
        check(GoldCosts.countGold(s.b) == 15 && s.b.getInventory().countItem(Items.BREAD) == 16
                && breadShop.goldReserve == 5 && breadShop.cachedStock == 32, "Test 8a: Physical Gold trade exact");
        check(breadSign.getFrontText().getColor() == DyeColor.YELLOW, "Test 13c: Low stock (2 packages left) sign turns YELLOW");

        // Replay exact same txRequestId -> rejected!
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, breadShop, req1, breadShop.configRevision, ShopMode.SELL, 1, 5L),
                "shop_duplicate_request", "Test 31b: Duplicate txRequestId blocked");

        // Buy remaining 2 packages (32 Bread for 10 Gold) -> stock becomes 0 -> RED sign!
        ShopService.executeAtomicTrade(s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 2, 10L);
        check(GoldCosts.countGold(s.b) == 5 && s.b.getInventory().countItem(Items.BREAD) == 48
                && breadShop.goldReserve == 15 && breadShop.cachedStock == 0, "Test 8b: Multi-package Gold purchase");
        check(breadSign.getFrontText().getColor() == DyeColor.RED, "Test 13d: Out of stock immediately flips sign to RED");

        // Owner collects earned physical Gold Ingots via /qs collect
        int ownerGoldBefore = GoldCosts.countGold(s.a);
        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs collect", "shop_collected_gold");
        check(GoldCosts.countGold(s.a) == ownerGoldBefore + 15 && breadShop.goldReserve == 0,
                "Test 8c: /qs collect withdraws physical Gold Ingots");

        // --- TEST 11: 64-Item Bulk Sale for 1 Gold ---
        BlockPos bulkStonePos = new BlockPos(10 * 16 + 7, 80, 4);
        placeSingleChest(level, bulkStonePos, Direction.SOUTH);
        lookAt(s.a, bulkStonePos);
        s.a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 64));
        s.command(s.a, "qs create 1", "shop_created_success");
        s.command(s.a, "qs size 64", "shop_size_changed");
        PlayerShop stoneShop = data.shops.atChest(dim, bulkStonePos);
        ((ChestBlockEntity) level.getBlockEntity(bulkStonePos)).setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        ShopSignManager.refreshShop(level, data, stoneShop);

        s.b.setPos(bulkStonePos.getX() + 0.5, 80, bulkStonePos.getZ() + 1.5);
        ShopService.executeAtomicTrade(s.b, level, stoneShop, UUID.randomUUID(), stoneShop.configRevision, ShopMode.SELL, 1, 1L);
        check(s.b.getInventory().countItem(Items.COBBLESTONE) == 64 && GoldCosts.countGold(s.b) == 4
                && stoneShop.goldReserve == 1, "Test 11: 64-item bulk package sold for 1 Gold");

        // --- TEST 7, 20, 24: BUY SHOP Mode, Reserve Exhaustion, and Full Chest Rejection ---
        BlockPos buyIronPos = new BlockPos(10 * 16 + 10, 80, 4);
        placeSingleChest(level, buyIronPos, Direction.SOUTH);
        lookAt(s.a, buyIronPos);
        s.a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 1));
        s.command(s.a, "qs create 4", "shop_created_success");
        s.command(s.a, "qs buy", "shop_mode_changed");
        s.command(s.a, "qs size 8", "shop_size_changed");
        PlayerShop buyIronShop = data.shops.atChest(dim, buyIronPos);
        check(buyIronShop.mode == ShopMode.BUY, "Test 7: Switched to BUY SHOP");

        // Unfunded BUY shop -> sign is RED (No Funds) and selling fails!
        ShopSignManager.refreshShop(level, data, buyIronShop);
        check(ShopSignManager.computeSnapshot(data, buyIronShop).state() == SignVisualState.NO_FUNDS, "Test 20a: Unfunded BUY shop shows NO_FUNDS");

        // Fund 4 Gold (enough for exactly 1 package of 8 Iron Ingots!)
        s.command(s.a, "qs fund 4", "shop_funded_gold");
        s.b.getInventory().add(new ItemStack(Items.IRON_INGOT, 16));
        s.b.setPos(buyIronPos.getX() + 0.5, 80, buyIronPos.getZ() + 1.5);
        ShopService.executeAtomicTrade(s.b, level, buyIronShop, UUID.randomUUID(), buyIronShop.configRevision, ShopMode.BUY, 1, 4L);
        check(GoldCosts.countGold(s.b) == 8 && buyIronShop.goldReserve == 0
                && ((ChestBlockEntity) level.getBlockEntity(buyIronPos)).countItem(Items.IRON_INGOT) == 8,
                "Test 7b: Customer sold 8 Iron Ingots to BUY SHOP for 4 Gold");

        // Second sale fails because Gold Reserve is now exhausted (0 < 4)!
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, buyIronShop, UUID.randomUUID(), buyIronShop.configRevision, ShopMode.BUY, 1, 4L),
                "shop_no_funds", "Test 20b: Exhausted BUY SHOP Gold Reserve rejects trade cleanly");

        // Test 24: Fund Gold, fill all 27 chest slots completely -> rejected with shop_chest_full!
        lookAt(s.a, buyIronPos);
        s.command(s.a, "qs fund 10", "shop_funded_gold");
        ChestBlockEntity buyChestBe = (ChestBlockEntity) level.getBlockEntity(buyIronPos);
        for (int slot = 0; slot < buyChestBe.getContainerSize(); slot++) {
            buyChestBe.setItem(slot, new ItemStack(Items.IRON_INGOT, 64));
        }
        ShopSignManager.refreshShop(level, data, buyIronShop);
        check(ShopSignManager.computeSnapshot(data, buyIronShop).state() == SignVisualState.CHEST_FULL, "Test 24a: Full BUY chest sign state");
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, buyIronShop, UUID.randomUUID(), buyIronShop.configRevision, ShopMode.BUY, 1, 4L),
                "shop_chest_full", "Test 24b: Full BUY chest rejects sale before taking items/gold");
        buyChestBe.clearContent();
        ShopSignManager.refreshShop(level, data, buyIronShop);

        // --- TEST 9 & Stage 16: National Currency (YUD), Municipal Sales Tax (/t shop tax 10), Embargo & Tariff ---
        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs currency FAKECODE", "!unknown_currency");
        s.command(s.a, "qs currency YUD", "shop_currency_changed");
        s.command(s.a, "qs price 20", "shop_price_changed");
        s.command(s.a, "t shop tax 10", "town_shop_tax_set"); // 10% municipal sales tax -> 2 YUD to Kumanovo bank, 18 YUD to s.a!

        breadChestBe.setItem(0, new ItemStack(Items.BREAD, 64));
        breadChestBe.setItem(1, new ItemStack(Items.BREAD, 64));
        ShopSignManager.refreshShop(level, data, breadShop);

        UUID kumanovoId = data.namedTown("Kumanovo").id();
        UUID berlinId = data.namedTown("Berlin").id();
        UUID yugoId = data.namedNation("Yugoslavia").id();
        UUID germanyId = data.namedNation("Germany").id();

        var supplyBefore = data.save(new net.minecraft.nbt.CompoundTag()).toString().length(); // sanity
        long saBalBefore = bank.getBalance(s.a.getUUID(), "YUD");
        long sbBalBefore = bank.getBalance(s.b.getUUID(), "YUD");
        long townBankBefore = bank.getTownBalance(kumanovoId, "YUD");
        long gerTreasuryBefore = bank.getNationBalance(germanyId, "YUD");

        // Germany sets 5% import tariff (/nation tariff set 5) -> 20 YUD * 5% = 1 YUD customs duty!
        s.command(s.b, "nation tariff set 5", "trade_tariff");
        s.b.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);
        // Total buyer cost = 20 YUD + 1 YUD duty = 21 YUD!
        ShopService.executeAtomicTrade(s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 21L);
        check(bank.getBalance(s.b.getUUID(), "YUD") == sbBalBefore - 21L, "Test 9a: Buyer charged gross + customs duty (21 YUD)");
        check(bank.getBalance(s.a.getUUID(), "YUD") == saBalBefore + 18L, "Test 9b: Seller received net 18 YUD");
        check(bank.getTownBalance(kumanovoId, "YUD") == townBankBefore + 2L, "Test 9c: Kumanovo bank received 2 YUD (10% tax)");
        check(bank.getNationBalance(germanyId, "YUD") == gerTreasuryBefore + 1L, "Test 9d: Importing nation received 1 YUD tariff once");
        // Conservation of money: (-21) + (+18) + (+2) + (+1) == 0!
        s.command(s.b, "nation tariff clear", "trade_tariff");

        // --- TEST 26: Embargo Rules ---
        s.command(s.a, "nation embargo add Germany", "trade_bans");
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 20L),
                "trade_embargo", "Test 26: HNC Embargo blocks cross-border shop trade");
        s.command(s.a, "nation embargo remove Germany", "trade_bans");

        // --- TEST 12: Double Chest Support (Unified 54-slot shop, >27 stacks, no duplicate shop on 2nd half) ---
        BlockPos dcLeft = new BlockPos(10 * 16 + 3, 80, 10);
        BlockPos dcRight = new BlockPos(10 * 16 + 4, 80, 10);
        placeDoubleChest(level, dcLeft, dcRight, Direction.SOUTH);
        lookAt(s.a, dcLeft);
        s.a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 1));
        s.command(s.a, "qs create 2", "shop_created_success");
        PlayerShop wheatDoubleShop = data.shops.atChest(dim, dcLeft);
        check(wheatDoubleShop != null && data.shops.atChest(dim, dcRight) == wheatDoubleShop,
                "Test 12a: Both halves of Double Chest map to the single PlayerShop");
        lookAt(s.a, dcRight);
        s.command(s.a, "qs create 5", "!shop_already_exists");

        // Stock 40 stacks (2,560 Wheat) across both halves of the double chest!
        var resolvedDouble = ShopStockHelper.resolveLoadedChest(level, wheatDoubleShop);
        check(resolvedDouble != null && resolvedDouble.doubleChest() && resolvedDouble.container().getContainerSize() == 54,
                "Test 12b: 54-slot CompoundContainer resolved");
        for (int slot = 0; slot < 40; slot++) {
            resolvedDouble.container().setItem(slot, new ItemStack(Items.WHEAT, 64));
        }
        ShopSignManager.refreshShop(level, data, wheatDoubleShop);
        check(wheatDoubleShop.cachedStock == 2560, "Test 12c: Combined stock across both halves = 2560");

        // --- TEST 15 & 16: Modded NBT / Custom Tag Preservation & Enchantment / Durability Differentiation ---
        BlockPos riflePos = new BlockPos(10 * 16 + 8, 80, 10);
        placeSingleChest(level, riflePos, Direction.SOUTH);
        ItemStack enchantedPick = new ItemStack(Items.DIAMOND_PICKAXE, 1);
        enchantedPick.enchant(Enchantments.BLOCK_EFFICIENCY, 3);
        enchantedPick.setHoverName(Component.literal("Karabiner Industrial Drill"));
        enchantedPick.getOrCreateTag().putString("FactorySerial", "HOS-1941-A9");

        lookAt(s.a, riflePos);
        s.a.setItemInHand(InteractionHand.MAIN_HAND, enchantedPick.copy());
        s.command(s.a, "qs create 25", "shop_created_success");
        PlayerShop specialShop = data.shops.atChest(dim, riflePos);

        ChestBlockEntity specialBe = (ChestBlockEntity) level.getBlockEntity(riflePos);
        // Put 1 plain pickaxe, 1 damaged enchanted pickaxe, and 2 exact matching enchanted pickaxes into chest!
        ItemStack plainPick = new ItemStack(Items.DIAMOND_PICKAXE, 1);
        ItemStack damagedPick = enchantedPick.copy();
        damagedPick.setDamageValue(15);
        specialBe.setItem(0, plainPick);
        specialBe.setItem(1, damagedPick);
        specialBe.setItem(2, enchantedPick.copy());
        specialBe.setItem(3, enchantedPick.copy());
        ShopSignManager.refreshShop(level, data, specialShop);
        check(specialShop.cachedStock == 2, "Test 16a: Plain & damaged pickaxes excluded; only exact 2 matching counted");

        GoldCosts.giveGold(s.b, 60);
        s.b.setPos(riflePos.getX() + 0.5, 80, riflePos.getZ() + 1.5);
        // Buy 2 unstackable enchanted pickaxes at once -> placed in 2 separate inventory slots with exact NBT!
        ShopService.executeAtomicTrade(s.b, level, specialShop, UUID.randomUUID(), specialShop.configRevision, ShopMode.SELL, 2, 50L);
        long matchingInBuyer = s.b.getInventory().items.stream()
                .filter(st -> st.getCount() == 1 && st.hasTag()
                        && "HOS-1941-A9".equals(st.getTag().getString("FactorySerial"))
                        && st.getEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY) == 3
                        && st.getDamageValue() == 0)
                .count();
        check(matchingInBuyer == 2 && specialShop.cachedStock == 0,
                "Test 15 & 16b: Unstackable modded-NBT + enchanted items delivered into separate slots; plain/damaged untouched");

        // --- TEST 17 & 18: Shop Staff Add/Remove & Unauthorized Withdrawal / Money Blocking ---
        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs staff add HnCem", "shop_staff_added");
        check(breadShop.isStaff(s.c.getUUID()), "Test 17a: Staff added");

        // Staff CANNOT collect gold, CANNOT remove shop, CANNOT change price without permission!
        lookAt(s.c, breadShopPos);
        s.command(s.c, "qs collect", "!shop_owner_only");
        s.command(s.c, "qs remove", "!shop_owner_only");
        s.command(s.c, "qs price 999", "!shop_no_permission");

        // Staff opens ShopChestMenu: cannot withdraw existing Bread from slot 0, CAN deposit Bread!
        ShopChestMenu staffMenu = new ShopChestMenu(1, s.c.getInventory(), breadChestBe, 3, level, breadShop, true, false);
        int chestBreadBefore = breadChestBe.getItem(0).getCount();
        ItemStack quickOut = staffMenu.quickMoveStack(s.c, 0);
        check(quickOut.isEmpty() && breadChestBe.getItem(0).getCount() == chestBreadBefore,
                "Test 18: Default staff blocked from quick-moving/stealing stock out of chest");

        // Owner grants price permission -> staff CAN change price; then remove & clear staff
        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs staff perm HnCem price true", "updated");
        lookAt(s.c, breadShopPos);
        s.command(s.c, "qs price 20", "shop_price_changed");
        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs staff remove HnCem", "shop_staff_removed");
        check(!breadShop.isStaff(s.c.getUUID()), "Test 17b: Staff removed");
        s.command(s.a, "qs staff add HnCem", "shop_staff_added");
        s.command(s.a, "qs staff clear", "shop_staff_cleared");
        check(breadShop.staff.isEmpty(), "Test 17c: Staff cleared");

        // --- TEST 19: Offline Shop Owner Trading & Login Sales Report ---
        // Note: FakePlayer s.a is NOT in server.getPlayerList().getPlayers() -> server treats s.a as OFFLINE!
        check(server.getPlayerList().getPlayer(s.a.getUUID()) == null, "Test 19 precondition: owner is offline");
        data.shops.consumeOfflineReport(s.a.getUUID()); // reset clean counter
        s.b.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);
        ShopService.executeAtomicTrade(s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 2, 40L);
        var offlineRep = data.shops.peekOfflineReport(s.a.getUUID());
        check(offlineRep != null && offlineRep.itemsSold == 32 && offlineRep.transactions == 1
                && offlineRep.netRevenueByCurrency.getOrDefault("YUD", 0L) == 36L,
                "Test 19a: Offline sales report accumulated 32 items & 36 YUD net");
        MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(s.a));
        check(data.shops.peekOfflineReport(s.a.getUUID()) == null, "Test 19b: Login delivered & cleared offline report");

        // --- TEST 21: Simultaneous Last-Item Race Condition ---
        // Leave EXACTLY 16 Bread (1 package) in breadChestBe!
        breadChestBe.clearContent();
        breadChestBe.setItem(0, new ItemStack(Items.BREAD, 16));
        ShopSignManager.refreshShop(level, data, breadShop);
        s.b.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);
        s.d.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);
        long bBalRace = bank.getBalance(s.b.getUUID(), "YUD");
        long dBalRace = bank.getBalance(s.d.getUUID(), "YUD");

        int successes = 0;
        for (ServerPlayer contender : List.of(s.b, s.d)) {
            try {
                ShopService.executeAtomicTrade(contender, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 20L);
                successes++;
            } catch (RuleViolation expectedLoser) {
                check("shop_out_of_stock".equals(expectedLoser.getMessage()), "Test 21a: Second contender got shop_out_of_stock");
            }
        }
        check(successes == 1 && breadChestBe.isEmpty()
                && bank.getBalance(s.b.getUUID(), "YUD") == bBalRace - 20L
                && bank.getBalance(s.d.getUUID(), "YUD") == dBalRace,
                "Test 21b: Exactly ONE buyer got the last 16 Bread; loser charged ZERO");

        // Restock breadChestBe for remaining tests
        breadChestBe.setItem(0, new ItemStack(Items.BREAD, 64));
        ShopSignManager.refreshShop(level, data, breadShop);

        // --- TEST 25 & 27: Flag War Belligerent Trade Block (all states + allies) & Occupied Shop Safe Disable ---
        WarRecord war = new WarRecord(UUID.randomUUID(), germanyId, yugoId, false, 0L, 0L, WarState.PREPARING);
        war.attackerNations.add(germanyId);
        war.defenderNations.add(yugoId);
        data.wars.addWar(war);

        for (WarState ws : List.of(WarState.PREPARING, WarState.ACTIVE, WarState.PAUSED)) {
            war.state = ws;
            assertRuleViolation(() -> ShopService.executeAtomicTrade(
                    s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 20L),
                    "shop_war_blocked", "Test 25: Enemy trade blocked during war state " + ws);
        }

        // Test 27: Occupy chunk (10, 0) -> shop becomes OCCUPIED even for friendly citizen s.c, while preserving owner/stock!
        Location chunk10 = new Location(dim, 10, 0);
        data.wars.putOccupation(war, new OccupiedChunk(chunk10, war.warId, kumanovoId, yugoId, germanyId, s.b.getUUID(), 0L, true));
        ShopSignManager.refreshShop(level, data, breadShop);
        check(ShopSignManager.computeSnapshot(data, breadShop).state() == SignVisualState.OCCUPIED, "Test 27a: Occupied shop sign turns GRAY [OCCUPIED]");
        s.c.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);
        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.c, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 20L),
                "shop_occupied_disabled", "Test 27b: Occupied shop temporarily disabled");
        check(breadShop.ownerId.equals(s.a.getUUID()) && breadChestBe.countItem(Items.BREAD) == 64,
                "Test 27c: Occupation preserves shop owner and chest stock");

        // Occupier s.b cannot break chest!
        var occBreak = new BlockEvent.BreakEvent(level, breadShopPos, level.getBlockState(breadShopPos), s.b);
        MinecraftForge.EVENT_BUS.post(occBreak);
        check(occBreak.isCanceled(), "Test 27d: Occupier cannot break shop chest");

        // Conclude war & clear occupation -> shop resumes immediately!
        data.wars.clearWarOccupations(war);
        war.state = WarState.CONCLUDED;
        ShopSignManager.refreshShop(level, data, breadShop);
        ShopService.executeAtomicTrade(s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 20L);
        check(breadChestBe.countItem(Items.BREAD) == 48, "Test 27e: Peace restores shop operation");

        // --- TEST 28 & 30: Chest/Sign Break, Piston, Hopper, Hopper Minecart, and Modded Capability Protection ---
        var ownerDirectBreak = new BlockEvent.BreakEvent(level, breadShopPos, level.getBlockState(breadShopPos), s.a);
        MinecraftForge.EVENT_BUS.post(ownerDirectBreak);
        check(ownerDirectBreak.isCanceled(), "Test 28a: Even owner must /qs remove before breaking shop chest");

        var pistonEvt = new PistonEvent.Pre(level, breadShopPos.north(), Direction.SOUTH, PistonEvent.PistonMoveType.EXTEND);
        MinecraftForge.EVENT_BUS.post(pistonEvt);
        check(pistonEvt.isCanceled(), "Test 28b: Piston blocked from pushing shop chest");

        // Test 30a: Hopper below shop chest CANNOT suck items out!
        BlockPos underHopper = breadShopPos.below();
        level.setBlock(underHopper, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN), 3);
        HopperBlockEntity hopperBe = (HopperBlockEntity) level.getBlockEntity(underHopper);
        boolean sucked = HopperBlockEntity.suckInItems(level, hopperBe);
        check(!sucked && hopperBe.isEmpty() && breadChestBe.countItem(Items.BREAD) == 48,
                "Test 30a: Hopper below shop chest blocked from stealing stock");
        level.setBlock(underHopper, Blocks.STONE.defaultBlockState(), 3);

        // Test 30b: MinecartHopper under shop chest CANNOT suck items out!
        MinecartHopper cart = new MinecartHopper(level, breadShopPos.getX() + 0.5, breadShopPos.getY() - 0.5, breadShopPos.getZ() + 0.5);
        check(!HopperBlockEntity.suckInItems(level, cart) && cart.isEmpty() && breadChestBe.countItem(Items.BREAD) == 48,
                "Test 30b: MinecartHopper blocked from stealing stock");

        // Test 30c: Modded IItemHandler capability blocked by default, and extractItem blocked even when enabled!
        check(!breadChestBe.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).isPresent(),
                "Test 30c: Unverified modded pipe capability blocked by default");
        TerritoryConfig.SHOPS_ALLOW_UNVERIFIED_AUTOMATION.set(true);
        try {
            IItemHandler capHandler = breadChestBe.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP)
                    .orElseThrow(AssertionError::new);
            check(capHandler.extractItem(0, 16, false).isEmpty(), "Test 30d: Modded pipe extractItem ALWAYS returns EMPTY");
            check(!capHandler.insertItem(0, new ItemStack(Items.DIRT, 4), false).isEmpty(), "Test 30e: Non-matching item rejected");
            check(capHandler.insertItem(0, new ItemStack(Items.BREAD, 4), false).isEmpty() && breadChestBe.countItem(Items.BREAD) == 52,
                    "Test 30f: Matching item restock allowed when enabled");
        } finally {
            TerritoryConfig.SHOPS_ALLOW_UNVERIFIED_AUTOMATION.set(false);
        }

        // --- TEST 29: Plot Ownership Transfer & Safe Evacuation ---
        // Chunk (12, 0): s.a makes SHOP plot, gives to s.c, s.c creates Apple shop with 32 Apples & 5 Gold Reserve;
        // then plot is transferred to another citizen -> shop becomes EVACUATING, new owner cannot steal, old owner reclaims!
        s.a.setPos(12 * 16 + 5, 80, 5);
        s.command(s.a, "plot set shop", "updated");
        s.command(s.a, "plot set owner HnCem", "updated");
        BlockPos evacChestPos = new BlockPos(12 * 16 + 5, 80, 5);
        placeSingleChest(level, evacChestPos, Direction.SOUTH);
        lookAt(s.c, evacChestPos);
        s.c.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, 1));
        s.command(s.c, "qs create 3", "shop_created_success");
        PlayerShop evacShop = data.shops.atChest(dim, evacChestPos);
        GoldCosts.giveGold(s.c, 10);
        s.command(s.c, "qs fund 5", "shop_funded_gold");
        ((ChestBlockEntity) level.getBlockEntity(evacChestPos)).setItem(0, new ItemStack(Items.APPLE, 32));
        ShopSignManager.refreshShop(level, data, evacShop);

        // Mayor s.a reassigns plot to a new citizen HnNewBuyer!
        var newOwner = s.player("HnNewBuyer");
        s.command(s.a, "town invite HnNewBuyer", "invited");
        s.command(newOwner, "town accept Kumanovo", "town_joined");
        s.a.setPos(12 * 16 + 5, 80, 5);
        s.command(s.a, "plot set owner HnNewBuyer", "updated");

        check(evacShop.status == ShopStatus.EVACUATING, "Test 29a: Plot transfer immediately puts old owner's shop into EVACUATING");
        // New plot owner right-clicks chest -> blocked from opening!
        var stealClick = ShopProtection.handleDirectUseOnShop(newOwner, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(evacChestPos), Direction.SOUTH, evacChestPos, false));
        check(stealClick != null && newOwner.containerMenu == newOwner.inventoryMenu,
                "Test 29b: New plot owner CANNOT open evacuated shop chest to steal items");
        // New plot owner breaks chest to clear plot -> items & gold evacuate atomically to s.c, chest empties so 0 items drop!
        var clearBreak = new BlockEvent.BreakEvent(level, evacChestPos, level.getBlockState(evacChestPos), newOwner);
        MinecraftForge.EVENT_BUS.post(clearBreak);
        check(!clearBreak.isCanceled() && ((ChestBlockEntity) level.getBlockEntity(evacChestPos)).isEmpty()
                && data.shops.atChest(dim, evacChestPos) == null, "Test 29c: Chest emptied into Evacuation Storage before break");

        s.c.getInventory().clearContent();
        s.c.setPos(10 * 16 + 8, 80, 8); // Anywhere in world, not looking at a shop
        s.command(s.c, "qs collect evacuated", "shop_collected_evacuated");
        check(s.c.getInventory().countItem(Items.APPLE) == 32 && GoldCosts.countGold(s.c) == 5,
                "Test 29d: Original shop owner safely reclaimed all 32 Apples & 5 Gold Ingots");

        // --- TEST 31: Spoofed Client Packets (Non-Owner Manage, Far-Away Trade/Manage, Negative Qty) ---
        ShopService.handleManagePacket(s.b, new ShopNetwork.ShopManageRequestPacket(
                breadShop.shopId, breadShop.configRevision, ShopNetwork.ManageAction.SET_PRICE, 1L, "", null, 0, 0));
        check(breadShop.price == 20L, "Test 31c: Spoofed non-owner SET_PRICE packet rejected");

        s.a.setPos(breadShopPos.getX() + 100, 80, breadShopPos.getZ() + 100);
        ShopService.handleManagePacket(s.a, new ShopNetwork.ShopManageRequestPacket(
                breadShop.shopId, breadShop.configRevision, ShopNetwork.ManageAction.SET_PRICE, 1L, "", null, 0, 0));
        check(breadShop.price == 20L, "Test 31d: Remote out-of-range owner manage packet rejected");
        s.a.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);

        assertRuleViolation(() -> ShopService.executeAtomicTrade(
                s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, -3, 20L),
                "bad_amount", "Test 31e: Negative package packet rejected");

        // --- Stage 18: Town Market Directory & Political World Map Trade Overlay & CityEvaluation Isolation ---
        check(data.evaluation(kumanovoId) == null, "Stage 18a: Active shops never auto-inflate manual CityEvaluation");
        var marketPage = dev.zeorez.historicalnations.core.PoliticalPanel.page(
                s.b, new PanelQuery(PanelQuery.View.TOWN_MARKET, kumanovoId, PanelQuery.Sort.NAME, false, "Bread", 0, 6, 1));
        check(marketPage.getInt("total") == 1 && !marketPage.getList("rows", 10).getCompound(0).contains("action"),
                "Stage 18b: Town MARKET tab filters by product name & offers zero remote-buy action");
        var tradeOverlay = PoliticalMapServer.get(server).buildTradeOverlayPacket();
        check(tradeOverlay.compressedOverlay().length > 0, "Stage 18c: Political World Map TRADE & MARKETS overlay generated");

        // Leave 5 Gold Reserve in stoneShop and staff HnCem on breadShop to verify full persistence across restart (Test 32)!
        lookAt(s.a, bulkStonePos);
        s.command(s.a, "qs fund 4", "shop_funded_gold"); // 1 earned + 4 funded = 5 Gold Reserve
        lookAt(s.a, breadShopPos);
        s.command(s.a, "qs staff add HnCem", "shop_staff_added");
        s.command(s.a, "qs staff perm HnCem mode true", "updated");

        server.saveEverything(false, true, false);
    }

    /** Test 32 & 34: Separate JVM restart process verifies full persistence & existing economy health. */
    void verifyRestart() throws Exception {
        var server = s.server;
        var level = server.overworld();
        var dim = level.dimension().location();
        var data = WorldRegistry.get(server);
        var bank = EconomyApi.get(server);

        BlockPos breadShopPos = new BlockPos(10 * 16 + 4, 80, 4);
        BlockPos bulkStonePos = new BlockPos(10 * 16 + 7, 80, 4);
        BlockPos dcLeft = new BlockPos(10 * 16 + 3, 80, 10);
        BlockPos dcRight = new BlockPos(10 * 16 + 4, 80, 10);

        PlayerShop breadShop = data.shops.atChest(dim, breadShopPos);
        check(breadShop != null && breadShop.price == 20L && "YUD".equals(breadShop.currency)
                && breadShop.bulkSize == 16 && breadShop.hasStaffPermission(s.c.getUUID(), StaffPermission.CHANGE_MODE)
                && !breadShop.history.isEmpty(), "Test 32a: Bread shop, currency, bulkSize, staff perms & history persisted");

        PlayerShop stoneShop = data.shops.atChest(dim, bulkStonePos);
        check(stoneShop != null && stoneShop.goldReserve == 5L, "Test 32b: Physical Gold Reserve persisted");

        PlayerShop dcShop = data.shops.atChest(dim, dcLeft);
        check(dcShop != null && data.shops.atChest(dim, dcRight) == dcShop, "Test 32c: Double chest index persisted");

        UUID kumanovoId = data.namedTown("Kumanovo").id();
        check(data.shops.townSalesTax(kumanovoId) == 10, "Test 32d: Town sales tax persisted");

        // Test 28c: /qs remove cleanly closes shop, returns Gold Reserve, removes sign, and lets owner break chest!
        int goldBeforeRemove = GoldCosts.countGold(s.a);
        lookAt(s.a, bulkStonePos);
        s.command(s.a, "qs remove", "shop_removed_success");
        check(data.shops.atChest(dim, bulkStonePos) == null && GoldCosts.countGold(s.a) == goldBeforeRemove + 5,
                "Test 28c: /qs remove returned Gold Reserve & unregistered shop");
        var afterRemoveBreak = new BlockEvent.BreakEvent(level, bulkStonePos, level.getBlockState(bulkStonePos), s.a);
        MinecraftForge.EVENT_BUS.post(afterRemoveBreak);
        check(!afterRemoveBreak.isCanceled(), "Test 28d: Owner can break chest normally after /qs remove");

        // Test 34: Existing Town/Nation EconomyApi still works without interference
        long townBal = bank.getTownBalance(kumanovoId, "YUD");
        s.command(s.a, "money pay HnCem 25 YUD", "payment_done");
        check(bank.getTownBalance(kumanovoId, "YUD") == townBal, "Test 34: Existing EconomyApi unaffected");
    }

    /**
     * Test 33 Part A: Commits a real shop trade AFTER saving SavedData + Chunk + Player state, and then
     * abruptly terminates the JVM (halt(0)) WITHOUT flushing SavedData/Chunk so disk lags behind WAL!
     */
    void crashBeforeFlush() throws Exception {
        var server = s.server;
        var level = server.overworld();
        var dim = level.dimension().location();
        var data = WorldRegistry.get(server);

        BlockPos breadShopPos = new BlockPos(10 * 16 + 4, 80, 4);
        PlayerShop breadShop = data.shops.atChest(dim, breadShopPos);
        ChestBlockEntity chestBe = (ChestBlockEntity) level.getBlockEntity(breadShopPos);
        chestBe.clearContent();
        chestBe.setItem(0, new ItemStack(Items.BREAD, 64));
        ShopSignManager.refreshShop(level, data, breadShop);

        // Flush clean baseline to disk FIRST
        server.saveEverything(false, true, false);

        long buyerYudBefore = EconomyApi.get(server).getBalance(s.b.getUUID(), "YUD");
        long ownerYudBefore = EconomyApi.get(server).getBalance(s.a.getUUID(), "YUD");
        java.nio.file.Files.writeString(java.nio.file.Path.of("shop-crash-baseline.txt"),
                buyerYudBefore + "," + ownerYudBefore);

        // Execute atomic trade (writes + fsyncs WAL immediately, while SavedData & Chunk .mca are NOT saved!)
        s.b.setPos(breadShopPos.getX() + 0.5, 80, breadShopPos.getZ() + 1.5);
        ShopService.executeAtomicTrade(s.b, level, breadShop, UUID.randomUUID(), breadShop.configRevision, ShopMode.SELL, 1, 20L);

        com.mojang.logging.LogUtils.getLogger().info("HN INTEGRATION PASS shopCrashBeforeHalt");
        Runtime.getRuntime().halt(0);
    }

    /**
     * Test 33 Part B: Boots fresh dedicated server on the crashed world and proves ShopRecoveryJournal
     * reconciled WorldRegistry balances, town tax, chest stock, and customer inventory with ZERO loss/duplication!
     */
    void verifyCrashRecovery() throws Exception {
        var server = s.server;
        var level = server.overworld();
        var dim = level.dimension().location();
        var data = WorldRegistry.get(server);
        var bank = EconomyApi.get(server);

        String[] parts = java.nio.file.Files.readString(java.nio.file.Path.of("shop-crash-baseline.txt")).strip().split(",");
        long buyerBefore = Long.parseLong(parts[0]);
        long ownerBefore = Long.parseLong(parts[1]);

        BlockPos breadShopPos = new BlockPos(10 * 16 + 4, 80, 4);
        // Ensure chunk (10, 0) is loaded and reconciled
        level.getChunk(10, 0);
        dev.zeorez.historicalnations.shop.ShopRecoveryJournal.get(server).reconcileChunk(level, new Location(dim, 10, 0));

        ChestBlockEntity chestBe = (ChestBlockEntity) level.getBlockEntity(breadShopPos);
        check(chestBe.countItem(Items.BREAD) == 48, "Test 33a: Chest stock reconciled from 64 -> 48 after crash");
        check(bank.getBalance(s.b.getUUID(), "YUD") == buyerBefore - 20L, "Test 33b: Buyer wallet reconciled (-20 YUD) after crash");
        check(bank.getBalance(s.a.getUUID(), "YUD") == ownerBefore + 18L, "Test 33c: Owner wallet reconciled (+18 YUD net) after crash");

        // Reconcile player on login -> receives the 16 Bread exactly once!
        s.b.getInventory().clearContent();
        ShopProtection.onPlayerLogin(new PlayerEvent.PlayerLoggedInEvent(s.b));
        check(s.b.getInventory().countItem(Items.BREAD) == 16, "Test 33d: Customer inventory reconciled (+16 Bread) on login");

        // Second login does NOT duplicate items!
        ShopProtection.onPlayerLogin(new PlayerEvent.PlayerLoggedInEvent(s.b));
        check(s.b.getInventory().countItem(Items.BREAD) == 16, "Test 33e: Idempotent watermark prevents duplicate recovery");
    }

    private static void assertRuleViolation(Runnable r, String expectedKey, String label) {
        try {
            r.run();
            throw new AssertionError(label + " — expected RuleViolation(" + expectedKey + ") but succeeded!");
        } catch (RuleViolation rv) {
            check(expectedKey.equals(rv.getMessage()), label + " — got " + rv.getMessage() + ", expected " + expectedKey);
        }
    }
}
