package dev.zeorez.historicalnations.shop;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.SignSnapshot;
import dev.zeorez.historicalnations.shop.ShopModels.SignVisualState;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Event-driven, non-destructive physical Shop Sign placement, status coloring, and cleanup (Stage 8).
 *
 * - Never overwrites player blocks (only places into air or water).
 * - Waxes signs server-side so forged ServerboundSignUpdatePacket exploits are blocked at protocol level.
 * - Deduplicates sign state via SignSnapshot so unchanged signs never emit block entity packets.
 */
public final class ShopSignManager {
    private ShopSignManager() {}

    public static void ensureAndRefreshSign(ServerLevel level, WorldRegistry data, PlayerShop shop) {
        refreshShop(level, data, shop);
    }

    public static void refreshShop(ServerLevel level, WorldRegistry data, PlayerShop shop) {
        if (level == null || data == null || shop == null) return;
        if (!level.dimension().location().equals(shop.dimension)) return;

        ShopStockHelper.ResolvedShopChest chest = ShopStockHelper.resolveLoadedChest(level, shop);
        if (chest != null) {
            ShopStockHelper.StockSnapshot snap = ShopStockHelper.inspectChest(chest.container(), shop.productRef());
            if (shop.cachedStock != snap.matchingStock() || shop.cachedSpace != snap.availableSpace() || !shop.stockInitialized) {
                shop.cachedStock = snap.matchingStock();
                shop.cachedSpace = snap.availableSpace();
                shop.stockInitialized = true;
                data.setDirty();
            }
        }

        if (!TerritoryConfig.SHOPS_SHOW_SIGNS.get()) {
            removeSignBlock(level, data, shop);
            return;
        }

        if (shop.signPos == null || !isOurValidSignAt(level, shop.signPos)) {
            BlockPos placed = tryPlaceSignNonDestructive(level, data, shop);
            if (!Objects.equals(shop.signPos, placed)) {
                shop.signPos = placed;
                shop.lastSignSnapshot = null;
                data.shops.reindex(shop);
            }
        }

        if (shop.signPos == null) return;
        if (!level.hasChunk(shop.signPos.getX() >> 4, shop.signPos.getZ() >> 4)) return;
        if (!(level.getBlockEntity(shop.signPos) instanceof SignBlockEntity signBe)) return;

        SignSnapshot next = computeSnapshot(data, shop);
        if (next.equals(shop.lastSignSnapshot) && signBe.isWaxed()) {
            return;
        }

        ChatFormatting headerFmt = switch (next.state()) {
            case ACTIVE_OK -> ChatFormatting.DARK_GREEN;
            case LOW_STOCK -> ChatFormatting.GOLD;
            case OUT_OF_STOCK, CHEST_FULL, NO_FUNDS -> ChatFormatting.DARK_RED;
            case OCCUPIED, DISABLED -> ChatFormatting.DARK_GRAY;
        };
        ChatFormatting line4Fmt = switch (next.state()) {
            case ACTIVE_OK -> ChatFormatting.BLACK;
            case LOW_STOCK -> ChatFormatting.GOLD;
            case OUT_OF_STOCK, CHEST_FULL, NO_FUNDS -> ChatFormatting.RED;
            case OCCUPIED, DISABLED -> ChatFormatting.GRAY;
        };
        DyeColor signDye = switch (next.state()) {
            case ACTIVE_OK -> DyeColor.GREEN;
            case LOW_STOCK -> DyeColor.YELLOW;
            case OUT_OF_STOCK, CHEST_FULL, NO_FUNDS -> DyeColor.RED;
            case OCCUPIED, DISABLED -> DyeColor.GRAY;
        };

        Component c1 = Component.literal(next.line1()).withStyle(headerFmt, ChatFormatting.BOLD);
        Component c2 = Component.literal(next.line2()).withStyle(
                next.state() == SignVisualState.DISABLED || next.state() == SignVisualState.OCCUPIED
                        ? ChatFormatting.GRAY : ChatFormatting.BLACK);
        Component c3 = Component.literal(next.line3()).withStyle(
                next.state() == SignVisualState.DISABLED || next.state() == SignVisualState.OCCUPIED
                        ? ChatFormatting.GRAY : ChatFormatting.BLACK);
        Component c4 = Component.literal(next.line4()).withStyle(line4Fmt);

        SignText text = new SignText()
                .setMessage(0, c1)
                .setMessage(1, c2)
                .setMessage(2, c3)
                .setMessage(3, c4)
                .setColor(signDye)
                .setHasGlowingText(false);

        signBe.setText(text, true);
        signBe.setText(text, false);
        signBe.setWaxed(true);
        signBe.setChanged();
        BlockState signState = level.getBlockState(shop.signPos);
        level.sendBlockUpdated(shop.signPos, signState, signState, 3);
        shop.lastSignSnapshot = next;
    }

    public static void removeSignBlock(ServerLevel level, WorldRegistry data, PlayerShop shop) {
        if (shop == null || shop.signPos == null) return;
        BlockPos sp = shop.signPos;
        shop.signPos = null;
        shop.lastSignSnapshot = null;
        if (data != null) {
            data.shops.reindex(shop);
        }
        if (level != null && level.dimension().location().equals(shop.dimension)
                && level.hasChunk(sp.getX() >> 4, sp.getZ() >> 4)) {
            BlockState st = level.getBlockState(sp);
            if (st.getBlock() instanceof SignBlock) {
                boolean water = st.hasProperty(BlockStateProperties.WATERLOGGED)
                        && st.getValue(BlockStateProperties.WATERLOGGED);
                level.setBlock(sp, water ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    public static SignSnapshot computeSnapshot(WorldRegistry data, PlayerShop shop) {
        boolean occupied = TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()
                && (data.wars.occupationAt(shop.primaryChunk()) != null
                || (shop.secondaryChunk() != null && data.wars.occupationAt(shop.secondaryChunk()) != null));

        String prodName = shortenItemName(shop.productRef().getHoverName().getString(), shop.bulkSize);
        String line2 = prodName + " x" + shop.bulkSize;
        String currDisplay = shop.isGoldCurrency() ? "Gold" : shop.currency;
        String line3 = shop.price + " " + currDisplay;

        if (occupied) {
            return new SignSnapshot(SignVisualState.OCCUPIED, "[OCCUPIED]", line2, line3, "War Occupied");
        }
        if (shop.status != ShopStatus.ACTIVE || !TerritoryConfig.SHOPS_ENABLED.get()) {
            return new SignSnapshot(SignVisualState.DISABLED, "[DISABLED]", line2, line3, "Shop Closed");
        }

        int lowPkgThreshold = TerritoryConfig.SHOPS_LOW_STOCK_PACKAGES.get();
        if (shop.mode == ShopMode.SELL) {
            int stock = shop.cachedStock;
            if (stock < shop.bulkSize) {
                return new SignSnapshot(SignVisualState.OUT_OF_STOCK, "[SELL SHOP]", line2, line3, "Stock: " + stock);
            }
            int packages = stock / shop.bulkSize;
            SignVisualState st = packages <= lowPkgThreshold ? SignVisualState.LOW_STOCK : SignVisualState.ACTIVE_OK;
            return new SignSnapshot(st, "[SELL SHOP]", line2, line3, "Stock: " + stock);
        } else {
            int space = shop.cachedSpace;
            if (space < shop.bulkSize) {
                return new SignSnapshot(SignVisualState.CHEST_FULL, "[BUY SHOP]", line2, line3, "Chest Full");
            }
            long ownerFunds = shop.isGoldCurrency()
                    ? shop.goldReserve
                    : (data.isLedgerLocked() ? 0L : data.playerWalletBalance(shop.ownerId, shop.currency));
            if (ownerFunds < shop.price) {
                return new SignSnapshot(SignVisualState.NO_FUNDS, "[BUY SHOP]", line2, line3, "No Funds");
            }
            long affordablePkgs = ownerFunds / shop.price;
            int spacePkgs = space / shop.bulkSize;
            SignVisualState st = (affordablePkgs <= lowPkgThreshold || spacePkgs <= lowPkgThreshold)
                    ? SignVisualState.LOW_STOCK
                    : SignVisualState.ACTIVE_OK;
            return new SignSnapshot(st, "[BUY SHOP]", line2, line3, "Space: " + space);
        }
    }

    private static String shortenItemName(String raw, int bulkSize) {
        String clean = raw == null ? "Item" : raw.strip();
        int maxChars = Math.max(6, 14 - (" x" + bulkSize).length());
        if (clean.length() <= maxChars) return clean;
        return clean.substring(0, maxChars - 1).stripTrailing() + "…";
    }

    private static boolean isOurValidSignAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return true; // Keep signPos while chunk unloaded
        return level.getBlockState(pos).getBlock() instanceof SignBlock;
    }

    private static BlockPos tryPlaceSignNonDestructive(ServerLevel level, WorldRegistry data, PlayerShop shop) {
        if (!level.hasChunk(shop.primaryPos.getX() >> 4, shop.primaryPos.getZ() >> 4)) return null;
        BlockState chestState = level.getBlockState(shop.primaryPos);
        if (!(chestState.getBlock() instanceof ChestBlock)) return null;

        Direction front = chestState.getValue(ChestBlock.FACING);
        List<CandidateSign> candidates = new ArrayList<>();
        // Prefer front face of primary chest (classic EarthMC QuickShop look)
        candidates.add(new CandidateSign(shop.primaryPos.relative(front), front, true));
        if (shop.secondaryPos != null) {
            candidates.add(new CandidateSign(shop.secondaryPos.relative(front), front, true));
        }
        // Horizontal side fallbacks if front is blocked by a counter/slab
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (side == front) continue;
            BlockPos target = shop.primaryPos.relative(side);
            if (shop.secondaryPos != null && target.equals(shop.secondaryPos)) continue;
            candidates.add(new CandidateSign(target, side, true));
        }

        for (CandidateSign c : candidates) {
            if (!level.hasChunk(c.pos.getX() >> 4, c.pos.getZ() >> 4)) continue;
            if (data.shops.atChestOrSign(shop.dimension, c.pos) != null) continue;
            BlockState existing = level.getBlockState(c.pos);
            if (!existing.isAir() && !existing.is(Blocks.WATER)) continue;

            boolean water = existing.getFluidState().getType() == Fluids.WATER;
            BlockState wallSign = Blocks.OAK_WALL_SIGN.defaultBlockState()
                    .setValue(WallSignBlock.FACING, c.facing)
                    .setValue(BlockStateProperties.WATERLOGGED, water);
            if (wallSign.canSurvive(level, c.pos)) {
                level.setBlock(c.pos, wallSign, 3);
                return c.pos.immutable();
            }
        }
        return null;
    }

    private record CandidateSign(BlockPos pos, Direction facing, boolean wall) {}
}
