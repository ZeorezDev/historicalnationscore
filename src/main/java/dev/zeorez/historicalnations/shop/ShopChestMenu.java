package dev.zeorez.historicalnations.shop;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Server-side permission-enforcing ChestMenu for Shop Owners and Staff (Stage 13).
 *
 * Uses vanilla GENERIC_9x3 / GENERIC_9x6 MenuType so standard Forge clients render the familiar
 * chest inventory without needing a custom MenuType registration, while strictly enforcing:
 *   - Staff without WITHDRAW_STOCK cannot remove, swap, quick-move, or throw items out of the chest.
 *   - Staff without WITHDRAW_STOCK may only deposit items matching the shop's exact product template.
 *   - Closing the chest immediately refreshes the shop's stock snapshot and physical sign.
 */
public final class ShopChestMenu extends ChestMenu {
    private final ServerLevel level;
    private final PlayerShop shop;
    private final boolean canDeposit;
    private final boolean canWithdraw;
    private final int chestSlotCount;

    public ShopChestMenu(
            int containerId,
            Inventory playerInventory,
            Container chestContainer,
            int rows,
            ServerLevel level,
            PlayerShop shop,
            boolean canDeposit,
            boolean canWithdraw
    ) {
        super(rows == 6 ? MenuType.GENERIC_9x6 : MenuType.GENERIC_9x3, containerId, playerInventory, chestContainer, rows);
        this.level = level;
        this.shop = shop;
        this.canDeposit = canDeposit;
        this.canWithdraw = canWithdraw;
        this.chestSlotCount = rows * 9;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!canWithdraw || !canDeposit) {
            // Block pickup-all across chest slots if withdraw is disallowed
            if (!canWithdraw && clickType == ClickType.PICKUP_ALL) {
                broadcastChanges();
                return;
            }
            if (slotId >= 0 && slotId < chestSlotCount) {
                Slot targetSlot = this.slots.get(slotId);
                ItemStack existingInChest = targetSlot.getItem();
                ItemStack carried = getCarried();

                if (!canWithdraw && !existingInChest.isEmpty()) {
                    // Only permit topping up an existing matching stack when carrying the exact same item!
                    boolean toppingUpMatching = canDeposit
                            && (clickType == ClickType.PICKUP || clickType == ClickType.QUICK_CRAFT)
                            && !carried.isEmpty()
                            && ShopStockHelper.matchesProduct(shop.productRef(), carried)
                            && ShopStockHelper.matchesProduct(shop.productRef(), existingInChest)
                            && existingInChest.getCount() < Math.min(targetSlot.getMaxStackSize(), existingInChest.getMaxStackSize());
                    if (!toppingUpMatching) {
                        broadcastChanges();
                        return;
                    }
                }

                if (!canDeposit && !carried.isEmpty()) {
                    broadcastChanges();
                    return;
                }

                // Deposit-only staff can only insert the shop's exact product (prevents junk-filling!)
                if (!canWithdraw && canDeposit) {
                    if (clickType == ClickType.SWAP) {
                        ItemStack hotbar = player.getInventory().getItem(button);
                        if (!existingInChest.isEmpty() || (!hotbar.isEmpty() && !ShopStockHelper.matchesProduct(shop.productRef(), hotbar))) {
                            broadcastChanges();
                            return;
                        }
                    } else if (!carried.isEmpty() && !ShopStockHelper.matchesProduct(shop.productRef(), carried)) {
                        broadcastChanges();
                        return;
                    }
                }
            } else if (!canWithdraw && slotId >= chestSlotCount && clickType == ClickType.QUICK_CRAFT) {
                // Safe: dragging inside player inventory
            }
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index >= 0 && index < chestSlotCount) {
            if (!canWithdraw) {
                broadcastChanges();
                return ItemStack.EMPTY;
            }
        } else if (index >= chestSlotCount) {
            if (!canDeposit) {
                broadcastChanges();
                return ItemStack.EMPTY;
            }
            Slot src = this.slots.get(index);
            if (!canWithdraw && src.hasItem() && !ShopStockHelper.matchesProduct(shop.productRef(), src.getItem())) {
                broadcastChanges();
                return ItemStack.EMPTY;
            }
        }
        return super.quickMoveStack(player, index);
    }

    @Override
    public boolean stillValid(Player player) {
        if (player.level() != level || shop == null) return false;
        if (WorldRegistry.get(level.getServer()).shops.byId(shop.shopId).isEmpty()) return false;
        return super.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!level.isClientSide && level.getServer().overworld() != null) {
            WorldRegistry data = WorldRegistry.get(level.getServer());
            PlayerShop live = data.shops.byId(shop.shopId).orElse(null);
            if (live != null) {
                ShopSignManager.refreshShop(level, data, live);
            }
        }
    }

    public static void openFor(ServerPlayer player, ServerLevel level, PlayerShop shop, boolean canDeposit, boolean canWithdraw) {
        ShopStockHelper.ResolvedShopChest resolved = ShopStockHelper.resolveLoadedChest(level, shop);
        if (resolved == null) return;
        int rows = resolved.doubleChest() ? 6 : 3;
        net.minecraft.network.chat.Component title = net.minecraft.network.chat.Component.literal(
                "Shop Stock — " + shop.productRef().getHoverName().getString());
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inv, p) -> new ShopChestMenu(id, inv, resolved.container(), rows, level, shop, canDeposit, canWithdraw),
                title
        ));
    }
}
