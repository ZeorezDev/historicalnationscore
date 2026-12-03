package dev.zeorez.historicalnations.shop;

import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic server-thread item matching, physical chest stock inspection,
 * and pre-validated atomic slot mutation plans (Stages 11, 12, 21).
 */
public final class ShopStockHelper {
    private ShopStockHelper() {}

    public record ResolvedShopChest(
            ChestBlockEntity primary,
            ChestBlockEntity secondary,
            Container container,
            boolean doubleChest
    ) {}

    public record StockSnapshot(int matchingStock, int availableSpace) {}

    public record SlotMutation(int slot, ItemStack newStack) {}

    public record PlayerInventoryPlan(
            List<SlotMutation> mainMutations,
            List<SlotMutation> offhandMutations
    ) {
        public void apply(ServerPlayer player) {
            Inventory inv = player.getInventory();
            for (SlotMutation m : mainMutations) {
                inv.items.set(m.slot(), m.newStack());
            }
            for (SlotMutation m : offhandMutations) {
                inv.offhand.set(m.slot(), m.newStack());
            }
            inv.setChanged();
            if (player.connection != null) {
                player.inventoryMenu.broadcastChanges();
            }
        }
    }

    /**
     * Strict modded-safe item equality: checks exact Registry Item, full NBT (durability, enchantments,
     * custom names, modded tags), and Forge item capabilities via ItemStack.isSameItemSameTags.
     */
    public static boolean matchesProduct(ItemStack template, ItemStack candidate) {
        if (template == null || candidate == null || template.isEmpty() || candidate.isEmpty()) return false;
        if (!ItemStack.isSameItemSameTags(template, candidate)) return false;
        return template.getDamageValue() == candidate.getDamageValue();
    }

    /**
     * Resolves a shop's physical chest(s) ONLY if the chunk(s) are currently loaded.
     * NEVER force-loads chunks!
     */
    public static ResolvedShopChest resolveLoadedChest(ServerLevel level, PlayerShop shop) {
        if (level == null || shop == null || !level.dimension().location().equals(shop.dimension)) return null;
        BlockPos p1 = shop.primaryPos;
        if (!level.hasChunk(p1.getX() >> 4, p1.getZ() >> 4)) return null;
        BlockState s1 = level.getBlockState(p1);
        if (!(s1.getBlock() instanceof ChestBlock) || !s1.is(Blocks.CHEST)) return null;
        if (!(level.getBlockEntity(p1) instanceof ChestBlockEntity be1)) return null;

        if (shop.secondaryPos != null) {
            BlockPos p2 = shop.secondaryPos;
            if (!level.hasChunk(p2.getX() >> 4, p2.getZ() >> 4)) return null;
            BlockState s2 = level.getBlockState(p2);
            if (s1.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                    && s2.getBlock() instanceof ChestBlock
                    && s2.is(Blocks.CHEST)
                    && s2.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                    && p1.relative(ChestBlock.getConnectedDirection(s1)).equals(p2)
                    && level.getBlockEntity(p2) instanceof ChestBlockEntity be2) {
                return new ResolvedShopChest(be1, be2, new CompoundContainer(be1, be2), true);
            }
        }
        return new ResolvedShopChest(be1, null, be1, false);
    }

    public static BlockPos findPartnerChestPos(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof ChestBlock && state.is(Blocks.CHEST)
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Direction dir = ChestBlock.getConnectedDirection(state);
            return pos.relative(dir);
        }
        return null;
    }

    public static StockSnapshot inspectChest(Container container, ItemStack productTemplate) {
        int stock = 0;
        int space = 0;
        int maxPerSlot = Math.min(container.getMaxStackSize(), productTemplate.getMaxStackSize());
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack cur = container.getItem(i);
            if (cur.isEmpty()) {
                space += maxPerSlot;
            } else if (matchesProduct(productTemplate, cur)) {
                stock += cur.getCount();
                if (cur.getCount() < maxPerSlot) {
                    space += (maxPerSlot - cur.getCount());
                }
            }
        }
        return new StockSnapshot(stock, space);
    }

    public static int countMatchingInPlayer(ServerPlayer player, ItemStack productTemplate) {
        Inventory inv = player.getInventory();
        long total = 0;
        for (ItemStack s : inv.items) {
            if (matchesProduct(productTemplate, s)) total += s.getCount();
        }
        for (ItemStack s : inv.offhand) {
            if (matchesProduct(productTemplate, s)) total += s.getCount();
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /** Pre-computes exact slot writes to remove {@code amount} matching items from {@code container}. */
    public static List<SlotMutation> planContainerRemoval(Container container, ItemStack template, int amount) {
        if (amount <= 0) return List.of();
        List<SlotMutation> out = new ArrayList<>();
        int remaining = amount;
        for (int i = 0; i < container.getContainerSize() && remaining > 0; i++) {
            ItemStack cur = container.getItem(i);
            if (!matchesProduct(template, cur)) continue;
            int take = Math.min(remaining, cur.getCount());
            int left = cur.getCount() - take;
            out.add(new SlotMutation(i, left <= 0 ? ItemStack.EMPTY : cur.copyWithCount(left)));
            remaining -= take;
        }
        return remaining == 0 ? out : null;
    }

    /** Pre-computes exact slot writes to insert {@code amount} copies of {@code template} into {@code container}. */
    public static List<SlotMutation> planContainerInsertion(Container container, ItemStack template, int amount) {
        if (amount <= 0) return List.of();
        int maxPerSlot = Math.min(container.getMaxStackSize(), template.getMaxStackSize());
        if (maxPerSlot <= 0) return null;
        ItemStack[] sim = new ItemStack[container.getContainerSize()];
        boolean[] touched = new boolean[container.getContainerSize()];
        for (int i = 0; i < sim.length; i++) {
            sim[i] = container.getItem(i).copy();
        }

        int remaining = amount;
        // Pass 1: top up existing partial stacks
        for (int i = 0; i < sim.length && remaining > 0; i++) {
            ItemStack cur = sim[i];
            if (cur.isEmpty() || !matchesProduct(template, cur) || cur.getCount() >= maxPerSlot) continue;
            int add = Math.min(remaining, maxPerSlot - cur.getCount());
            sim[i] = cur.copyWithCount(cur.getCount() + add);
            touched[i] = true;
            remaining -= add;
        }
        // Pass 2: fill empty slots (correctly handles maxStackSize == 1 unstackables!)
        for (int i = 0; i < sim.length && remaining > 0; i++) {
            if (!sim[i].isEmpty()) continue;
            int add = Math.min(remaining, maxPerSlot);
            sim[i] = template.copyWithCount(add);
            touched[i] = true;
            remaining -= add;
        }
        if (remaining > 0) return null;

        List<SlotMutation> out = new ArrayList<>();
        for (int i = 0; i < sim.length; i++) {
            if (touched[i]) out.add(new SlotMutation(i, sim[i]));
        }
        return out;
    }

    public static void applyContainerPlan(Container container, List<SlotMutation> mutations) {
        for (SlotMutation m : mutations) {
            container.setItem(m.slot(), m.newStack());
        }
        container.setChanged();
    }

    /**
     * Simulates a customer buying {@code itemAmount} items from a SELL shop, optionally paying {@code goldCost}
     * physical Gold Ingots first, and placing all bought items cleanly into the player's 36 main slots.
     */
    public static PlayerInventoryPlan planCustomerBuyFromSellShop(
            ServerPlayer buyer,
            ItemStack productTemplate,
            int itemAmount,
            int goldCost
    ) {
        Inventory inv = buyer.getInventory();
        ItemStack[] mainSim = copyList(inv.items);
        ItemStack[] offSim = copyList(inv.offhand);

        if (goldCost > 0) {
            int remGold = drainGoldSim(mainSim, goldCost);
            remGold = drainGoldSim(offSim, remGold);
            if (remGold > 0) return null;
        }

        if (!insertSim(mainSim, inv.getMaxStackSize(), productTemplate, itemAmount)) {
            return null;
        }
        return diffPlayerSim(inv, mainSim, offSim);
    }

    /**
     * Simulates a customer selling {@code itemAmount} items to a BUY shop, removing the sold items first
     * and optionally placing {@code goldPayout} physical Gold Ingots into the player's 36 main slots.
     */
    public static PlayerInventoryPlan planCustomerSellToBuyShop(
            ServerPlayer seller,
            ItemStack productTemplate,
            int itemAmount,
            int goldPayout
    ) {
        Inventory inv = seller.getInventory();
        ItemStack[] mainSim = copyList(inv.items);
        ItemStack[] offSim = copyList(inv.offhand);

        int remItems = drainProductSim(mainSim, productTemplate, itemAmount);
        remItems = drainProductSim(offSim, productTemplate, remItems);
        if (remItems > 0) return null;

        if (goldPayout > 0) {
            ItemStack goldTemplate = new ItemStack(Items.GOLD_INGOT, 1);
            if (!insertSim(mainSim, inv.getMaxStackSize(), goldTemplate, goldPayout)) {
                return null;
            }
        }
        return diffPlayerSim(inv, mainSim, offSim);
    }

    /** How many vanilla Gold Ingots can fit into the player's 36 main slots right now without dropping any? */
    public static int maxInsertableGold(ServerPlayer player) {
        Inventory inv = player.getInventory();
        ItemStack goldTemplate = new ItemStack(Items.GOLD_INGOT, 1);
        int maxPerSlot = Math.min(inv.getMaxStackSize(), goldTemplate.getMaxStackSize());
        int space = 0;
        for (ItemStack cur : inv.items) {
            if (cur.isEmpty()) {
                space += maxPerSlot;
            } else if (GoldCosts.isVanillaGoldIngot(cur) && cur.getCount() < maxPerSlot) {
                space += (maxPerSlot - cur.getCount());
            }
        }
        return space;
    }

    // --- Crash-Recovery Reconciliation Helpers ---

    public static void forceDrainFromChests(ChestBlockEntity primary, ChestBlockEntity secondary, ItemStack template, int amount) {
        Container c = secondary == null ? primary : new CompoundContainer(primary, secondary);
        int rem = amount;
        for (int i = 0; i < c.getContainerSize() && rem > 0; i++) {
            ItemStack cur = c.getItem(i);
            if (!matchesProduct(template, cur)) continue;
            int take = Math.min(rem, cur.getCount());
            cur.shrink(take);
            if (cur.isEmpty()) c.setItem(i, ItemStack.EMPTY);
            rem -= take;
        }
        c.setChanged();
    }

    public static void forceInsertIntoChests(ChestBlockEntity primary, ChestBlockEntity secondary, ItemStack template, int amount) {
        Container c = secondary == null ? primary : new CompoundContainer(primary, secondary);
        List<SlotMutation> plan = planContainerInsertion(c, template, amount);
        if (plan != null) {
            applyContainerPlan(c, plan);
            return;
        }
        int maxPerSlot = Math.min(c.getMaxStackSize(), template.getMaxStackSize());
        int rem = amount;
        for (int i = 0; i < c.getContainerSize() && rem > 0; i++) {
            ItemStack cur = c.getItem(i);
            if (cur.isEmpty()) {
                int add = Math.min(rem, maxPerSlot);
                c.setItem(i, template.copyWithCount(add));
                rem -= add;
            } else if (matchesProduct(template, cur) && cur.getCount() < maxPerSlot) {
                int add = Math.min(rem, maxPerSlot - cur.getCount());
                cur.grow(add);
                rem -= add;
            }
        }
        c.setChanged();
    }

    public static void giveItemsToPlayer(ServerPlayer player, ItemStack template, int amount) {
        Inventory inv = player.getInventory();
        int maxStack = Math.max(1, Math.min(inv.getMaxStackSize(), template.getMaxStackSize()));
        int rem = amount;
        while (rem > 0) {
            int batch = Math.min(rem, maxStack);
            ItemStack stack = template.copyWithCount(batch);
            if (!inv.add(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
            rem -= batch;
        }
        inv.setChanged();
        if (player.connection != null) player.inventoryMenu.broadcastChanges();
    }

    public static void drainItemsFromPlayer(ServerPlayer player, ItemStack template, int amount) {
        Inventory inv = player.getInventory();
        int rem = amount;
        for (int i = 0; i < inv.items.size() && rem > 0; i++) {
            ItemStack cur = inv.items.get(i);
            if (!matchesProduct(template, cur)) continue;
            int take = Math.min(rem, cur.getCount());
            cur.shrink(take);
            if (cur.isEmpty()) inv.items.set(i, ItemStack.EMPTY);
            rem -= take;
        }
        for (int i = 0; i < inv.offhand.size() && rem > 0; i++) {
            ItemStack cur = inv.offhand.get(i);
            if (!matchesProduct(template, cur)) continue;
            int take = Math.min(rem, cur.getCount());
            cur.shrink(take);
            if (cur.isEmpty()) inv.offhand.set(i, ItemStack.EMPTY);
            rem -= take;
        }
        inv.setChanged();
        if (player.connection != null) player.inventoryMenu.broadcastChanges();
    }

    // --- Internal Simulation Helpers ---

    private static ItemStack[] copyList(List<ItemStack> src) {
        ItemStack[] arr = new ItemStack[src.size()];
        for (int i = 0; i < src.size(); i++) arr[i] = src.get(i).copy();
        return arr;
    }

    private static int drainGoldSim(ItemStack[] slots, int remaining) {
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            ItemStack s = slots[i];
            if (!GoldCosts.isVanillaGoldIngot(s)) continue;
            int take = Math.min(remaining, s.getCount());
            int left = s.getCount() - take;
            slots[i] = left <= 0 ? ItemStack.EMPTY : s.copyWithCount(left);
            remaining -= take;
        }
        return remaining;
    }

    private static int drainProductSim(ItemStack[] slots, ItemStack template, int remaining) {
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            ItemStack s = slots[i];
            if (!matchesProduct(template, s)) continue;
            int take = Math.min(remaining, s.getCount());
            int left = s.getCount() - take;
            slots[i] = left <= 0 ? ItemStack.EMPTY : s.copyWithCount(left);
            remaining -= take;
        }
        return remaining;
    }

    private static boolean insertSim(ItemStack[] slots, int invMaxStack, ItemStack template, int amount) {
        int maxPerSlot = Math.min(invMaxStack, template.getMaxStackSize());
        if (maxPerSlot <= 0) return false;
        int rem = amount;
        for (int i = 0; i < slots.length && rem > 0; i++) {
            ItemStack cur = slots[i];
            if (cur.isEmpty() || !matchesProduct(template, cur) || cur.getCount() >= maxPerSlot) continue;
            int add = Math.min(rem, maxPerSlot - cur.getCount());
            slots[i] = cur.copyWithCount(cur.getCount() + add);
            rem -= add;
        }
        for (int i = 0; i < slots.length && rem > 0; i++) {
            if (!slots[i].isEmpty()) continue;
            int add = Math.min(rem, maxPerSlot);
            slots[i] = template.copyWithCount(add);
            rem -= add;
        }
        return rem == 0;
    }

    private static PlayerInventoryPlan diffPlayerSim(Inventory inv, ItemStack[] mainSim, ItemStack[] offSim) {
        List<SlotMutation> mainOut = new ArrayList<>();
        List<SlotMutation> offOut = new ArrayList<>();
        for (int i = 0; i < mainSim.length; i++) {
            if (!exactSlotEqual(inv.items.get(i), mainSim[i])) {
                mainOut.add(new SlotMutation(i, mainSim[i]));
            }
        }
        for (int i = 0; i < offSim.length; i++) {
            if (!exactSlotEqual(inv.offhand.get(i), offSim[i])) {
                offOut.add(new SlotMutation(i, offSim[i]));
            }
        }
        return new PlayerInventoryPlan(mainOut, offOut);
    }

    private static boolean exactSlotEqual(ItemStack a, ItemStack b) {
        if (a.isEmpty() && b.isEmpty()) return true;
        if (a.isEmpty() != b.isEmpty()) return false;
        return a.getCount() == b.getCount() && matchesProduct(a, b);
    }
}
