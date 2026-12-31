package dev.zeorez.historicalnations.shop;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Parcels;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.property.ParcelProtection;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.StaffPermission;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Server-side Forge & Mixin protection layer for Player Chest Shops (Stages 4, 10, 11, 19, 20).
 *
 * Enforces:
 * - Left-click chest with item on SHOP plot -> initiates secure chat price session.
 * - Right-click shop chest or sign -> Customer opens Trade GUI (never raw chest), Owner/Staff opens
 *   Management GUI (Shift+Right-Click) or permission-checked Stock Chest (Right-Click).
 * - Blocks unauthorized chest/sign breaking, sign editing/waxing, explosions, pistons, hopper theft,
 *   and cross-plot / unauthorized double-chest merges.
 */
public final class ShopProtection {
    private static final Queue<Location> PENDING_CHUNK_RECONCILE = new ConcurrentLinkedQueue<>();

    private ShopProtection() {}

    /**
     * Called from ServerPlayerGameModeMixin BEFORE OPAC runs when clicking a registered Shop Chest or Sign,
     * and also mirrored by onRightClickBlock for synthetic/mod-dispatched Forge events.
     * Returns null if the target block is NOT a registered shop chest or shop sign.
     */
    public static InteractionResult handleDirectUseOnShop(
            ServerPlayer player,
            ServerLevel level,
            ItemStack heldStack,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        if (player == null || level == null || hit == null || player.isSpectator()
                || dev.zeorez.historicalnations.property.Justice.isPrisoner(player)) return null;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        BlockPos pos = hit.getBlockPos();

        PlayerShop chestShop = data.shops.atChest(dim, pos);
        PlayerShop signShop = chestShop == null ? data.shops.atSign(dim, pos) : null;
        PlayerShop shop = chestShop != null ? chestShop : signShop;
        if (shop == null) return null;

        // Only act on MAIN_HAND so offhand does not double-fire GUI packets
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.CONSUME;
        }

        boolean clickedSign = (signShop != null);
        boolean isOwner = shop.ownerId.equals(player.getUUID());
        boolean isStaff = shop.isStaff(player.getUUID());

        // Refresh sign/stock snapshot lazily on interaction
        ShopSignManager.refreshShop(level, data, shop);

        if (isOwner || isStaff) {
            if (player.isShiftKeyDown()) {
                if (isOwner || shop.hasStaffPermission(player.getUUID(), StaffPermission.VIEW_MANAGEMENT)) {
                    ShopService.openManagementScreen(player, level, shop, 0, null, true);
                } else {
                    player.displayClientMessage(Component.translatable("historical_nations.shop_no_permission"), true);
                }
                return InteractionResult.CONSUME;
            }

            if (clickedSign) {
                // Normal right-click on the sign previews the customer Trade GUI!
                ShopService.openTradeScreen(player, level, shop, null, true);
                return InteractionResult.CONSUME;
            }

            // Normal right-click on the chest by Owner or authorized Staff opens the Stock Chest!
            boolean canWithdraw = isOwner || shop.hasStaffPermission(player.getUUID(), StaffPermission.WITHDRAW_STOCK);
            boolean canDeposit = isOwner || shop.hasStaffPermission(player.getUUID(), StaffPermission.DEPOSIT_STOCK);
            if (canWithdraw || canDeposit || shop.hasStaffPermission(player.getUUID(), StaffPermission.VIEW_STOCK)) {
                ShopChestMenu.openFor(player, level, shop, canDeposit, canWithdraw);
            } else {
                player.displayClientMessage(Component.translatable("historical_nations.shop_no_permission"), true);
            }
            return InteractionResult.CONSUME;
        }

        // Ordinary Customer (including foreign visitors & new plot owners if shop is EVACUATING!):
        // NEVER open the physical chest or edit the sign!
        if (shop.status == ShopStatus.EVACUATING) {
            // Allow the current plot owner or mayor to safely evict an abandoned EVACUATING shop chest via Shift+Right-Click?
            // No, keep Shift+Right-Click strictly blocked for non-owners; eviction uses /qs remove or breaking by authorized plot admin!
            player.displayClientMessage(Component.translatable("historical_nations.shop_disabled_status"), true);
            return InteractionResult.CONSUME;
        }

        ShopService.openTradeScreen(player, level, shop, null, true);
        return InteractionResult.CONSUME;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        if (!(e.getEntity() instanceof ServerPlayer player)) return;

        InteractionResult res = handleDirectUseOnShop(player, level, e.getItemStack(), e.getHand(), e.getHitVec());
        if (res != null) {
            e.setUseBlock(Event.Result.DENY);
            e.setUseItem(Event.Result.DENY);
            e.setCanceled(true);
            e.setCancellationResult(res);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        if (!(e.getEntity() instanceof ServerPlayer player)) return;
        if (e.getHand() != InteractionHand.MAIN_HAND || dev.zeorez.historicalnations.property.Justice.isPrisoner(player)) return;

        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        BlockPos pos = e.getPos();

        // 1. Registered shop chest or shop sign: protect against breaking!
        PlayerShop existing = data.shops.atChestOrSign(dim, pos);
        if (existing != null) {
            if (TerritoryConfig.SHOPS_PROTECT_CHESTS.get() || TerritoryConfig.SHOPS_PROTECT_SIGNS.get()) {
                if (existing.ownerId.equals(player.getUUID())) {
                    player.displayClientMessage(Component.translatable("historical_nations.shop_use_remove_first"), true);
                } else {
                    player.displayClientMessage(Component.translatable("historical_nations.shop_protected"), true);
                }
                e.setCanceled(true);
            }
            return;
        }

        // 2. Potential EarthMC-style Shop Creation: Left-click a normal vanilla Chest while holding an item (not sneaking)
        if (player.isShiftKeyDown() || player.isSpectator()) return;
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) return;

        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock) || !state.is(Blocks.CHEST)) return;

        // Check partner half if double chest so we don't start creation on an already-registered chest
        BlockPos partner = ShopStockHelper.findPartnerChestPos(pos, state);
        if (partner != null && data.shops.atChest(dim, partner) != null) {
            e.setCanceled(true);
            return;
        }

        // Attempt to start shop creation ONLY if inside a verified town plot; otherwise preserve vanilla breaking!
        ShopService.CreationAttemptResult attempt = ShopService.tryStartChatCreationOnLeftClick(player, level, pos, state, held);
        if (attempt == ShopService.CreationAttemptResult.STARTED || attempt == ShopService.CreationAttemptResult.BLOCKED_CANCEL_BREAK) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlockBreak(BlockEvent.BreakEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        if (!(e.getPlayer() instanceof ServerPlayer player)) return;

        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        BlockPos pos = e.getPos();

        PlayerShop shop = data.shops.atChest(dim, pos);
        if (shop != null) {
            // If shop is in EVACUATING state and the new plot owner / mayor / OP breaks it, safely evacuate all items & gold to old owner!
            if (shop.status == ShopStatus.EVACUATING && ShopService.canAdminOrNewOwnerEvict(player, level, data, shop)) {
                ShopService.evacuateAndDecommissionShop(level, data, shop);
                player.displayClientMessage(Component.translatable("historical_nations.shop_evacuated_cleared"), true);
                // Allow chest block itself to break after its items have been moved to Evacuation Storage!
                return;
            }
            if (TerritoryConfig.SHOPS_PROTECT_CHESTS.get()) {
                if (shop.ownerId.equals(player.getUUID())) {
                    player.displayClientMessage(Component.translatable("historical_nations.shop_use_remove_first"), true);
                } else {
                    player.displayClientMessage(Component.translatable("historical_nations.shop_protected"), true);
                }
                e.setCanceled(true);
            }
            return;
        }

        PlayerShop signShop = data.shops.atSign(dim, pos);
        if (signShop != null && TerritoryConfig.SHOPS_PROTECT_SIGNS.get()) {
            player.displayClientMessage(Component.translatable("historical_nations.shop_protected"), true);
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        BlockState placed = e.getPlacedBlock();
        if (!(placed.getBlock() instanceof ChestBlock) || !placed.is(Blocks.CHEST)) return;
        if (placed.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return;

        BlockPos placedPos = e.getPos();
        BlockPos partnerPos = ShopStockHelper.findPartnerChestPos(placedPos, placed);
        if (partnerPos == null) return;

        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        PlayerShop existingShop = data.shops.atChest(dim, partnerPos);
        if (existingShop == null) return;

        // Merging a newly placed chest onto an existing Shop Chest!
        if (!TerritoryConfig.SHOPS_ALLOW_DOUBLE_CHESTS.get()) {
            e.setCanceled(true);
            return;
        }
        if (!(e.getEntity() instanceof ServerPlayer player) || !existingShop.ownerId.equals(player.getUUID())) {
            e.setCanceled(true);
            return;
        }
        if (ParcelProtection.crosses(level, partnerPos, placedPos)
                || !ShopService.isValidShopParcelForOwner(level, data, placedPos, existingShop.ownerId, player.hasPermissions(2))) {
            player.displayClientMessage(Component.translatable("historical_nations.shop_double_chest_boundary"), true);
            e.setCanceled(true);
            return;
        }

        // Valid expansion of owner's single-chest shop into a unified double-chest shop!
        existingShop.secondaryPos = placedPos.immutable();
        existingShop.bumpRevision();
        data.shops.reindex(existingShop);
        level.getServer().execute(() -> {
            if (level.getServer().overworld() == null) return;
            ShopSignManager.refreshShop(level, data, existingShop);
            ShopNetwork.broadcastChunkVisuals(level, existingShop.primaryChunk());
        });
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosionDetonate(ExplosionEvent.Detonate e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        e.getAffectedBlocks().removeIf(pos -> {
            if (TerritoryConfig.SHOPS_PROTECT_CHESTS.get() && data.shops.atChest(dim, pos) != null) return true;
            return TerritoryConfig.SHOPS_PROTECT_SIGNS.get() && data.shops.atSign(dim, pos) != null;
        });
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPistonPre(PistonEvent.Pre e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        ResourceLocation dim = level.dimension().location();
        var helper = e.getStructureHelper();
        if (helper != null && helper.resolve()) {
            for (BlockPos p : helper.getToPush()) {
                if (data.shops.atChestOrSign(dim, p) != null) {
                    e.setCanceled(true);
                    return;
                }
            }
            for (BlockPos p : helper.getToDestroy()) {
                if (data.shops.atChestOrSign(dim, p) != null) {
                    e.setCanceled(true);
                    return;
                }
            }
        } else {
            BlockPos front = e.getPos().relative(e.getDirection());
            if (data.shops.atChestOrSign(dim, front) != null) {
                e.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerChat(ServerChatEvent e) {
        ServerPlayer player = e.getPlayer();
        if (player == null) return;
        if (ShopService.hasPendingCreation(player.getUUID())) {
            // NEVER broadcast shop creation price inputs to global chat!
            e.setCanceled(true);
            String raw = e.getRawText();
            if (player.server.isSameThread()) {
                ShopService.handlePendingCreationChat(player, raw);
            } else {
                player.server.execute(() -> ShopService.handlePendingCreationChat(player, raw));
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer player)) return;
        if (player.tickCount % 20 == 0) {
            ShopService.checkPendingCreationTimeoutAndDistance(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer player)) return;
        ShopRecoveryJournal.get(player.server).reconcilePlayer(player);
        ShopService.sendLoginReports(player);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer player) {
            ShopService.cancelPendingCreation(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        var cpos = e.getChunk().getPos();
        PENDING_CHUNK_RECONCILE.add(new Location(level.dimension().location(), cpos.x, cpos.z));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || PENDING_CHUNK_RECONCILE.isEmpty()) return;
        var server = e.getServer();
        if (server == null || server.overworld() == null) return;
        ShopRecoveryJournal journal = ShopRecoveryJournal.get(server);
        int processed = 0;
        Location loc;
        while (processed++ < 64 && (loc = PENDING_CHUNK_RECONCILE.poll()) != null) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.dimension().location().equals(loc.dimension())) {
                    journal.reconcileChunk(level, loc);
                    break;
                }
            }
        }
    }

    @SubscribeEvent
    public static void onChunkWatch(ChunkWatchEvent.Watch e) {
        ServerPlayer player = e.getPlayer();
        ServerLevel level = e.getLevel();
        var cpos = e.getPos();
        if (player != null && level != null) {
            ShopNetwork.syncChunkVisualsToPlayer(player, level, cpos.x, cpos.z);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        PENDING_CHUNK_RECONCILE.clear();
        ShopRecoveryJournal.clearServer(e.getServer());
        ShopService.clearRuntimeState();
    }

    // --- Hopper & Automation Hooks Called From Mixins ---

    public static boolean blocksHopperPull(Level level, BlockPos containerPos) {
        if (!(level instanceof ServerLevel sl) || !sl.getServer().isSameThread() || sl.getServer().overworld() == null) {
            return false;
        }
        WorldRegistry data = WorldRegistry.get(sl.getServer());
        ResourceLocation dim = sl.dimension().location();
        if (data.shops.atChest(dim, containerPos) != null) {
            return true; // Hoppers and Hopper Minecarts may NEVER extract items from any shop chest!
        }
        BlockState state = sl.getBlockState(containerPos);
        BlockPos partner = ShopStockHelper.findPartnerChestPos(containerPos, state);
        return partner != null && data.shops.atChest(dim, partner) != null;
    }

    public static boolean blocksHopperPush(Level level, BlockPos hopperPos, BlockPos targetPos, HopperBlockEntity source) {
        if (!(level instanceof ServerLevel sl) || !sl.getServer().isSameThread() || sl.getServer().overworld() == null) {
            return false;
        }
        WorldRegistry data = WorldRegistry.get(sl.getServer());
        ResourceLocation dim = sl.dimension().location();
        PlayerShop shop = data.shops.atChest(dim, targetPos);
        if (shop == null) {
            BlockState st = sl.getBlockState(targetPos);
            BlockPos partner = ShopStockHelper.findPartnerChestPos(targetPos, st);
            if (partner != null) shop = data.shops.atChest(dim, partner);
        }
        if (shop == null) return false;

        if (shop.status != ShopStatus.ACTIVE) return true;
        if (ParcelProtection.crosses(sl, hopperPos, shop.primaryPos)) return true;

        // Verify all items inside hopper match the shop's exact product
        for (int i = 0; i < source.getContainerSize(); i++) {
            ItemStack item = source.getItem(i);
            if (!item.isEmpty() && !ShopStockHelper.matchesProduct(shop.productRef(), item)) {
                return true;
            }
        }

        if (!TerritoryConfig.SHOPS_ALLOW_UNVERIFIED_AUTOMATION.get()) {
            // Only allow if the exact parcel containing the hopper is explicitly privately owned by shop.ownerId!
            Optional<ParcelView> quarter = Parcels.quarter(sl.getServer(), dim, hopperPos);
            Optional<ParcelView> effective = quarter.isPresent() ? quarter : Parcels.plot(sl.getServer(), dim, hopperPos);
            if (effective.isEmpty() || effective.get().owner() == null || !effective.get().owner().equals(shop.ownerId)) {
                return true;
            }
        }
        return false;
    }

    public static void onHopperRestocked(Level level, BlockPos targetPos) {
        if (!(level instanceof ServerLevel sl) || !sl.getServer().isSameThread() || sl.getServer().overworld() == null) {
            return;
        }
        WorldRegistry data = WorldRegistry.get(sl.getServer());
        ResourceLocation dim = sl.dimension().location();
        PlayerShop shop = data.shops.atChest(dim, targetPos);
        if (shop == null) {
            BlockState st = sl.getBlockState(targetPos);
            BlockPos partner = ShopStockHelper.findPartnerChestPos(targetPos, st);
            if (partner != null) shop = data.shops.atChest(dim, partner);
        }
        if (shop != null) {
            ShopSignManager.refreshShop(sl, data, shop);
        }
    }
}
