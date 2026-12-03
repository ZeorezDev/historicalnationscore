package dev.zeorez.historicalnations.shop;

import com.mojang.authlib.GameProfile;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Parcels;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.PollingBlocks;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.PoliticalMapServer;
import dev.zeorez.historicalnations.shop.ShopModels.EvacuatedAssets;
import dev.zeorez.historicalnations.shop.ShopModels.ManagementViewDto;
import dev.zeorez.historicalnations.shop.ShopModels.OfflineSalesReport;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.StaffPermission;
import dev.zeorez.historicalnations.shop.ShopModels.StaffViewDto;
import dev.zeorez.historicalnations.shop.ShopModels.TradeViewDto;
import dev.zeorez.historicalnations.shop.ShopModels.TransactionRecord;
import dev.zeorez.historicalnations.war.WarModels.WarRecord;
import dev.zeorez.historicalnations.war.WarModels.WarSide;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Core server-side domain service for Historical Nations Core v12.3.0 Player Chest Shops:
 * - Shop Plot & 3D Quarter verification
 * - Secure chat-based shop creation sessions
 * - Atomic BUY / SELL execution with durable WAL crash recovery
 * - Physical Gold Ingot & HNC National Currency accounting
 * - Municipal sales tax, HNC embargoes, customs tariffs, and Flag War integration
 * - Staff permissions, offline sales reports, and plot-transfer safe evacuation
 */
public final class ShopService {
    private ShopService() {}

    public enum CreationAttemptResult {
        IGNORE_ALLOW_VANILLA,
        STARTED,
        BLOCKED_CANCEL_BREAK
    }

    public record PendingCreation(
            UUID playerId,
            ResourceLocation dimension,
            BlockPos primaryPos,
            BlockPos secondaryPos,
            UUID townId,
            UUID parcelId,
            ItemStack productTemplate,
            String currency,
            long expiresAtEpochMs
    ) {}

    public record FinancialBreakdown(
            long grossPrice,
            long townTax,
            long customsDuty,
            long totalBuyerCost,
            long netOwnerRevenue,
            long netSellerPayout,
            int townTaxPct,
            int tariffBps,
            UUID sellerNationId,
            UUID buyerNationId,
            UUID importingNationId
    ) {}

    private static final Map<UUID, PendingCreation> PENDING_CREATIONS = new HashMap<>();
    private static final Set<UUID> ACTIVE_SHOP_LOCKS = new HashSet<>();
    private static final LinkedHashSet<UUID> PROCESSED_TX_REQUESTS = new LinkedHashSet<>();
    private static final int MAX_PROCESSED_REQUEST_CACHE = 2048;

    public static void clearRuntimeState() {
        PENDING_CREATIONS.clear();
        ACTIVE_SHOP_LOCKS.clear();
        PROCESSED_TX_REQUESTS.clear();
    }

    // =========================================================================
    // 1. SHOP PLOT & 3D QUARTER AUTHORIZATION (Stage 3)
    // =========================================================================

    public record VerifiedParcelContext(UUID townId, UUID townMayorId, ParcelView parcel) {}

    public static VerifiedParcelContext resolveParcelAt(MinecraftServer server, ResourceLocation dim, BlockPos pos) {
        Location loc = new Location(dim, pos.getX() >> 4, pos.getZ() >> 4);
        Territory link = new TownTerritories(server).verified(loc);
        if (link == null) return null; // Wilderness or personal OPAC claim -> NEVER valid!

        Optional<ParcelView> quarter = Parcels.quarter(server, dim, pos);
        Optional<ParcelView> effective = quarter.isPresent() ? quarter : Parcels.plot(server, dim, pos);
        if (effective.isEmpty()) return null;

        return new VerifiedParcelContext(link.town(), link.owner(), effective.get());
    }

    public static boolean isShopParcelKind(ParcelView parcel) {
        if (parcel == null) return false;
        if (!TerritoryConfig.SHOPS_REQUIRE_SHOP_PLOT.get()) return true;
        return "SHOP".equalsIgnoreCase(parcel.type());
    }

    public static boolean isPlayerAuthorizedOnShopParcel(
            WorldRegistry data,
            VerifiedParcelContext ctx,
            UUID playerId,
            boolean isAdminOp
    ) {
        if (ctx == null || playerId == null) return false;
        if (isAdminOp) return true;

        ParcelView p = ctx.parcel();
        boolean citizen = data.getPlayerTown(playerId).map(t -> t.id().equals(ctx.townId())).orElse(false);

        if (p.owner() != null) {
            // Privately owned Plot or Quarter: ONLY the parcel owner or explicitly trusted citizens!
            // Mayor does NOT automatically intrude into another citizen's private plot/quarter!
            if (playerId.equals(p.owner()) && citizen) return true;
            if (citizen && p.trusted().contains(playerId)) {
                Boolean buildRule = p.permissions().get("BUILD.TRUSTED");
                return buildRule == null || buildRule;
            }
            return false;
        } else {
            // Municipal (unowned) SHOP plot/quarter: Mayor, Deputy (if citizen), or explicitly trusted citizen
            if (playerId.equals(ctx.townMayorId())) return true;
            if (citizen && playerId.equals(data.deputy(ctx.townId()))) return true;
            if (citizen && p.trusted().contains(playerId)) return true;
            return Boolean.TRUE.equals(p.permissions().get("BUILD.CITIZEN")) && citizen;
        }
    }

    public static boolean isValidShopParcelForOwner(
            ServerLevel level,
            WorldRegistry data,
            BlockPos pos,
            UUID ownerId,
            boolean adminOverride
    ) {
        VerifiedParcelContext ctx = resolveParcelAt(level.getServer(), level.dimension().location(), pos);
        if (ctx == null || !isShopParcelKind(ctx.parcel())) return false;
        return isPlayerAuthorizedOnShopParcel(data, ctx, ownerId, adminOverride);
    }

    /**
     * Re-validates all shops in a chunk after any plot/quarter ownership, type, trust, or geometry change (Stage 20).
     * Any shop whose parcel is no longer SHOP or whose owner lost parcel authority is safely transitioned to EVACUATING.
     */
    public static void revalidateChunkShops(ServerLevel level, WorldRegistry data, Location loc) {
        if (data == null || loc == null) return;
        List<PlayerShop> shops = List.copyOf(data.shops.inChunk(loc));
        if (shops.isEmpty()) return;

        MinecraftServer server = level != null ? level.getServer() : null;
        boolean changedAny = false;
        for (PlayerShop shop : shops) {
            if (server == null) continue;
            boolean valid = isShopStillAuthorizedOnParcel(server, data, shop);
            if (!valid && shop.status != ShopStatus.EVACUATING) {
                shop.status = ShopStatus.EVACUATING;
                shop.bumpRevision();
                changedAny = true;
            }
            if (level != null) {
                ShopSignManager.refreshShop(level, data, shop);
            }
        }
        if (changedAny) {
            data.setDirty();
            if (level != null) {
                ShopNetwork.broadcastChunkVisuals(level, loc);
                PoliticalMapServer.get(level.getServer()).markTradeOverlayDirty();
            }
        }
    }

    public static boolean isShopStillAuthorizedOnParcel(MinecraftServer server, WorldRegistry data, PlayerShop shop) {
        VerifiedParcelContext c1 = resolveParcelAt(server, shop.dimension, shop.primaryPos);
        if (c1 == null || !c1.townId().equals(shop.townId) || !isShopParcelKind(c1.parcel())) {
            return false;
        }
        if (!isPlayerAuthorizedOnShopParcel(data, c1, shop.ownerId, false)) {
            return false;
        }
        if (shop.secondaryPos != null) {
            VerifiedParcelContext c2 = resolveParcelAt(server, shop.dimension, shop.secondaryPos);
            if (c2 == null || !c2.parcel().id().equals(c1.parcel().id())) {
                return false;
            }
        }
        return true;
    }

    public static boolean canAdminOrNewOwnerEvict(ServerPlayer actor, ServerLevel level, WorldRegistry data, PlayerShop shop) {
        if (actor.hasPermissions(2)) return true;
        if (actor.getUUID().equals(shop.ownerId)) return true;
        VerifiedParcelContext ctx = resolveParcelAt(level.getServer(), shop.dimension, shop.primaryPos);
        if (ctx == null) return false;
        if (actor.getUUID().equals(ctx.townMayorId())) return true;
        return ctx.parcel().owner() != null && actor.getUUID().equals(ctx.parcel().owner());
    }

    /**
     * Atomically evacuates all physical items from a disabled/evicted shop's chest into the original owner's
     * persistent Evacuation Storage (emptying the physical chest completely so zero items drop or transfer to
     * the new plot owner!) and unregisters the shop.
     */
    public static void evacuateAndDecommissionShop(ServerLevel level, WorldRegistry data, PlayerShop shop) {
        EvacuatedAssets evac = data.shops.getOrCreateEvacuation(shop.ownerId);
        if (shop.goldReserve > 0) {
            evac.goldIngots += shop.goldReserve;
            shop.goldReserve = 0;
        }
        ShopStockHelper.ResolvedShopChest resolved = ShopStockHelper.resolveLoadedChest(level, shop);
        if (resolved != null) {
            Container c = resolved.container();
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack stack = c.getItem(i);
                if (!stack.isEmpty()) {
                    evac.items.add(stack.copy());
                    c.setItem(i, ItemStack.EMPTY);
                }
            }
            c.setChanged();
        }
        ShopSignManager.removeSignBlock(level, data, shop);
        data.shops.unregister(shop.shopId);
        data.shops.pruneEmptyEvacuation(shop.ownerId);
        data.setDirty();
        ShopNetwork.broadcastChunkVisuals(level, shop.primaryChunk());
        PoliticalMapServer.get(level.getServer()).markTradeOverlayDirty();

        ServerPlayer onlineOldOwner = level.getServer().getPlayerList().getPlayer(shop.ownerId);
        if (onlineOldOwner != null) {
            onlineOldOwner.sendSystemMessage(Component.translatable("historical_nations.shop_evacuated_owner_notice")
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    // =========================================================================
    // 2. EARTHMC-STYLE SHOP CREATION & CHAT INPUT SESSION (Stage 4)
    // =========================================================================

    public static boolean hasPendingCreation(UUID playerId) {
        return PENDING_CREATIONS.containsKey(playerId);
    }

    public static void cancelPendingCreation(UUID playerId) {
        PENDING_CREATIONS.remove(playerId);
    }

    public static CreationAttemptResult tryStartChatCreationOnLeftClick(
            ServerPlayer player,
            ServerLevel level,
            BlockPos clickedPos,
            BlockState chestState,
            ItemStack heldStack
    ) {
        if (!TerritoryConfig.SHOPS_ENABLED.get()) {
            return CreationAttemptResult.IGNORE_ALLOW_VANILLA;
        }
        ResourceLocation dim = level.dimension().location();
        WorldRegistry data = WorldRegistry.get(level.getServer());
        VerifiedParcelContext ctx = resolveParcelAt(level.getServer(), dim, clickedPos);
        if (ctx == null) {
            // Wilderness or personal OPAC claim: preserve normal vanilla chest breaking!
            return CreationAttemptResult.IGNORE_ALLOW_VANILLA;
        }

        if (!isShopParcelKind(ctx.parcel())) {
            // Inside a verified town plot/quarter that is NOT set to SHOP:
            // Show subtle actionbar hint if player is citizen/owner, and DO NOT cancel vanilla breaking!
            if (isPlayerAuthorizedOnShopParcel(data, ctx, player.getUUID(), player.hasPermissions(2))) {
                player.displayClientMessage(Component.translatable("historical_nations.shop_plot_required"), true);
            }
            return CreationAttemptResult.IGNORE_ALLOW_VANILLA;
        }

        // Inside an actual SHOP plot / SHOP quarter!
        if (!isPlayerAuthorizedOnShopParcel(data, ctx, player.getUUID(), player.hasPermissions(2))) {
            player.displayClientMessage(Component.translatable("historical_nations.shop_no_plot_permission"), true);
            return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
        }

        if (heldStack.is(PollingBlocks.PAPER.get())) {
            player.displayClientMessage(Component.translatable("historical_nations.shop_invalid_item"), true);
            return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
        }

        Location chunkLoc = new Location(dim, clickedPos.getX() >> 4, clickedPos.getZ() >> 4);
        if (TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get() && data.wars.occupationAt(chunkLoc) != null) {
            player.displayClientMessage(Component.translatable("historical_nations.shop_occupied_disabled"), true);
            return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
        }

        BlockPos partnerPos = ShopStockHelper.findPartnerChestPos(clickedPos, chestState);
        if (partnerPos != null) {
            if (!TerritoryConfig.SHOPS_ALLOW_DOUBLE_CHESTS.get()) {
                player.displayClientMessage(Component.translatable("historical_nations.shop_double_chest_disabled"), true);
                return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
            }
            VerifiedParcelContext partnerCtx = resolveParcelAt(level.getServer(), dim, partnerPos);
            if (partnerCtx == null || !partnerCtx.parcel().id().equals(ctx.parcel().id())) {
                player.displayClientMessage(Component.translatable("historical_nations.shop_double_chest_boundary"), true);
                return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
            }
        }

        if (!player.hasPermissions(2)
                && data.shops.countByOwner(player.getUUID()) >= TerritoryConfig.SHOPS_MAX_PER_PLAYER.get()) {
            player.displayClientMessage(Component.translatable(
                    "historical_nations.shop_limit_reached", TerritoryConfig.SHOPS_MAX_PER_PLAYER.get()), true);
            return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
        }

        String defaultCurrency;
        try {
            defaultCurrency = resolveDefaultShopCurrency(data, ctx.townId());
        } catch (RuleViolation rv) {
            player.displayClientMessage(Component.translatable("historical_nations." + rv.getMessage()), true);
            return CreationAttemptResult.BLOCKED_CANCEL_BREAK;
        }

        long timeoutMs = TerritoryConfig.SHOPS_CREATION_TIMEOUT_SECONDS.get() * 1000L;
        PendingCreation session = new PendingCreation(
                player.getUUID(),
                dim,
                clickedPos.immutable(),
                partnerPos == null ? null : partnerPos.immutable(),
                ctx.townId(),
                ctx.parcel().id(),
                heldStack.copyWithCount(1),
                defaultCurrency,
                System.currentTimeMillis() + timeoutMs
        );
        PENDING_CREATIONS.put(player.getUUID(), session);

        String currLabel = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(defaultCurrency) ? "Gold Ingot" : defaultCurrency;
        player.sendSystemMessage(Component.literal("━━━━━━━━━━━━━━━━━━━━").withStyle(ChatFormatting.DARK_GRAY));
        player.sendSystemMessage(Component.translatable("historical_nations.shop_create_banner_title")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        player.sendSystemMessage(Component.translatable("historical_nations.shop_create_banner_product",
                heldStack.getHoverName().getString(), currLabel).withStyle(ChatFormatting.YELLOW));
        player.sendSystemMessage(Component.translatable("historical_nations.shop_create_banner_prompt")
                .withStyle(ChatFormatting.WHITE));
        player.sendSystemMessage(Component.translatable("historical_nations.shop_create_banner_cancel")
                .withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(Component.literal("━━━━━━━━━━━━━━━━━━━━").withStyle(ChatFormatting.DARK_GRAY));
        return CreationAttemptResult.STARTED;
    }

    public static void checkPendingCreationTimeoutAndDistance(ServerPlayer player) {
        PendingCreation session = PENDING_CREATIONS.get(player.getUUID());
        if (session == null) return;
        long now = System.currentTimeMillis();
        if (now > session.expiresAtEpochMs()) {
            PENDING_CREATIONS.remove(player.getUUID());
            player.sendSystemMessage(Component.translatable("historical_nations.shop_create_timeout")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        double maxDist = TerritoryConfig.SHOPS_MAX_CUSTOMER_DISTANCE.get();
        if (!player.serverLevel().dimension().location().equals(session.dimension())
                || player.distanceToSqr(Vec3.atCenterOf(session.primaryPos())) > (maxDist + 2.0D) * (maxDist + 2.0D)) {
            PENDING_CREATIONS.remove(player.getUUID());
            player.sendSystemMessage(Component.translatable("historical_nations.shop_create_moved_away")
                    .withStyle(ChatFormatting.RED));
        }
    }

    public static void handlePendingCreationChat(ServerPlayer player, String rawInput) {
        PendingCreation session = PENDING_CREATIONS.get(player.getUUID());
        if (session == null) return;

        String trimmed = rawInput == null ? "" : rawInput.strip();
        if (trimmed.equalsIgnoreCase("cancel") || trimmed.equalsIgnoreCase("iptal")) {
            PENDING_CREATIONS.remove(player.getUUID());
            player.sendSystemMessage(Component.translatable("historical_nations.shop_create_cancelled")
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }

        long now = System.currentTimeMillis();
        if (now > session.expiresAtEpochMs()) {
            PENDING_CREATIONS.remove(player.getUUID());
            player.sendSystemMessage(Component.translatable("historical_nations.shop_create_timeout")
                    .withStyle(ChatFormatting.RED));
            return;
        }

        double maxDist = TerritoryConfig.SHOPS_MAX_CUSTOMER_DISTANCE.get() + 2.0D;
        if (!player.serverLevel().dimension().location().equals(session.dimension())
                || player.distanceToSqr(Vec3.atCenterOf(session.primaryPos())) > maxDist * maxDist) {
            PENDING_CREATIONS.remove(player.getUUID());
            player.sendSystemMessage(Component.translatable("historical_nations.shop_create_moved_away")
                    .withStyle(ChatFormatting.RED));
            return;
        }

        Long parsedPrice = parseStrictPositivePrice(trimmed, session.currency());
        if (parsedPrice == null) {
            player.sendSystemMessage(Component.translatable("historical_nations.shop_invalid_price_input")
                    .withStyle(ChatFormatting.RED));
            return;
        }

        PENDING_CREATIONS.remove(player.getUUID());
        try {
            PlayerShop created = createShopCommit(
                    player,
                    player.serverLevel(),
                    session.primaryPos(),
                    session.productTemplate(),
                    parsedPrice,
                    session.currency()
            );
            String currLabel = created.isGoldCurrency() ? "Gold" : created.currency;
            player.sendSystemMessage(Component.translatable(
                    "historical_nations.shop_created_success",
                    created.productRef().getHoverName().getString(),
                    created.bulkSize,
                    created.price,
                    currLabel
            ).withStyle(ChatFormatting.GREEN));
        } catch (RuleViolation rv) {
            player.sendSystemMessage(Component.translatable("historical_nations." + rv.getMessage())
                    .withStyle(ChatFormatting.RED));
        }
    }

    public static PlayerShop createShopCommit(
            ServerPlayer player,
            ServerLevel level,
            BlockPos chestPos,
            ItemStack productTemplate,
            long price,
            String requestedCurrency
    ) {
        WorldRegistry.require(TerritoryConfig.SHOPS_ENABLED.get(), "shop_system_disabled");
        WorldRegistry data = WorldRegistry.get(level.getServer());
        WorldRegistry.require(!data.shops.isLocked(), "shop_data_locked");
        ResourceLocation dim = level.dimension().location();

        WorldRegistry.require(level.hasChunk(chestPos.getX() >> 4, chestPos.getZ() >> 4), "shop_chest_missing");
        BlockState state = level.getBlockState(chestPos);
        WorldRegistry.require(state.getBlock() instanceof ChestBlock && state.is(Blocks.CHEST), "shop_chest_missing");
        WorldRegistry.require(data.shops.atChest(dim, chestPos) == null, "shop_already_exists");
        WorldRegistry.require(!productTemplate.isEmpty() && !productTemplate.is(PollingBlocks.PAPER.get()), "shop_invalid_item");

        VerifiedParcelContext ctx = resolveParcelAt(level.getServer(), dim, chestPos);
        WorldRegistry.require(ctx != null, "shop_plot_required");
        WorldRegistry.require(isShopParcelKind(ctx.parcel()), "shop_plot_required");
        WorldRegistry.require(isPlayerAuthorizedOnShopParcel(data, ctx, player.getUUID(), player.hasPermissions(2)),
                "shop_no_plot_permission");

        Location chunkLoc = new Location(dim, chestPos.getX() >> 4, chestPos.getZ() >> 4);
        if (TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()) {
            WorldRegistry.require(data.wars.occupationAt(chunkLoc) == null, "shop_occupied_disabled");
        }

        BlockPos partnerPos = ShopStockHelper.findPartnerChestPos(chestPos, state);
        if (partnerPos != null) {
            WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_DOUBLE_CHESTS.get(), "shop_double_chest_disabled");
            WorldRegistry.require(data.shops.atChest(dim, partnerPos) == null, "shop_already_exists");
            VerifiedParcelContext pCtx = resolveParcelAt(level.getServer(), dim, partnerPos);
            WorldRegistry.require(pCtx != null && pCtx.parcel().id().equals(ctx.parcel().id()), "shop_double_chest_boundary");
        }

        if (!player.hasPermissions(2)) {
            WorldRegistry.require(data.shops.countByOwner(player.getUUID()) < TerritoryConfig.SHOPS_MAX_PER_PLAYER.get(),
                    "shop_limit_reached_short");
        }

        String validCurrency = validateAndNormalizeCurrency(data, requestedCurrency);
        long maxAllowed = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(validCurrency)
                ? ShopModels.MAX_GOLD_PRICE
                : ShopModels.MAX_NATIONAL_PRICE;
        WorldRegistry.require(price >= 1L && price <= maxAllowed, "shop_invalid_price");

        ShopMode initialMode;
        if (TerritoryConfig.SHOPS_ALLOW_SELL_SHOPS.get()) {
            initialMode = ShopMode.SELL;
        } else if (TerritoryConfig.SHOPS_ALLOW_BUY_SHOPS.get()) {
            initialMode = ShopMode.BUY;
        } else {
            throw new RuleViolation("shop_mode_disabled");
        }

        PlayerShop shop = new PlayerShop(
                UUID.randomUUID(),
                player.getUUID(),
                ctx.townId(),
                ctx.parcel().id(),
                dim,
                chestPos,
                partnerPos,
                null,
                initialMode,
                productTemplate.copyWithCount(1),
                1,
                price,
                validCurrency,
                System.currentTimeMillis(),
                ShopStatus.ACTIVE,
                1L
        );

        data.shops.register(shop);
        ShopSignManager.ensureAndRefreshSign(level, data, shop);
        ShopNetwork.broadcastChunkVisuals(level, shop.primaryChunk());
        PoliticalMapServer.get(level.getServer()).markTradeOverlayDirty();
        return shop;
    }

    public static Long parseStrictPositivePrice(String input, String currency) {
        if (input == null || !input.matches("^[0-9]{1,13}$")) return null;
        try {
            long val = Long.parseLong(input);
            long max = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(currency)
                    ? ShopModels.MAX_GOLD_PRICE
                    : ShopModels.MAX_NATIONAL_PRICE;
            if (val < 1L || val > max) return null;
            return val;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static String resolveDefaultShopCurrency(WorldRegistry data, UUID townId) {
        String cfg = TerritoryConfig.SHOPS_DEFAULT_CURRENCY.get();
        if (cfg != null && ShopModels.CURRENCY_GOLD.equalsIgnoreCase(cfg.strip())) {
            if (TerritoryConfig.SHOPS_ALLOW_PHYSICAL_GOLD.get()) {
                return ShopModels.CURRENCY_GOLD;
            }
            if (TerritoryConfig.SHOPS_ALLOW_NATIONAL_CURRENCIES.get()) {
                return data.officialTownCurrency(townId);
            }
            throw new RuleViolation("shop_currency_disabled");
        }
        if (TerritoryConfig.SHOPS_ALLOW_NATIONAL_CURRENCIES.get()) {
            if (cfg != null && data.isRegisteredCurrency(cfg.strip())) {
                return cfg.strip().toUpperCase(Locale.ROOT);
            }
            return data.officialTownCurrency(townId);
        }
        if (TerritoryConfig.SHOPS_ALLOW_PHYSICAL_GOLD.get()) {
            return ShopModels.CURRENCY_GOLD;
        }
        throw new RuleViolation("shop_currency_disabled");
    }

    public static String validateAndNormalizeCurrency(WorldRegistry data, String rawCurrency) {
        if (rawCurrency == null || rawCurrency.isBlank()) {
            throw new RuleViolation("unknown_currency");
        }
        String code = rawCurrency.strip().toUpperCase(Locale.ROOT);
        if (ShopModels.CURRENCY_GOLD.equals(code)) {
            WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_PHYSICAL_GOLD.get(), "shop_gold_disabled");
            return ShopModels.CURRENCY_GOLD;
        }
        WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_NATIONAL_CURRENCIES.get(), "shop_national_currency_disabled");
        return data.resolveCurrencyCode(code);
    }

    // =========================================================================
    // 3. WAR, EMBARGO, TARIFF & TAX ENGINE (Stages 6, 16, 17, 21)
    // =========================================================================

    public static boolean areBelligerentEnemies(
            WorldRegistry data,
            UUID shopTownId,
            UUID shopOwnerId,
            UUID customerId
    ) {
        if (!TerritoryConfig.SHOPS_BLOCK_ENEMY_TRADE.get()) return false;
        UUID shopNationId = data.getTownNation(shopTownId).map(Nation::id).orElse(null);
        UUID ownerNationId = data.getPlayerNation(shopOwnerId).map(Nation::id).orElse(null);
        UUID custTownId = data.getPlayerTown(customerId).map(Town::id).orElse(null);
        UUID custNationId = data.getPlayerNation(customerId).map(Nation::id).orElse(null);

        for (WarRecord war : data.wars.ongoingWars()) {
            WarSide shopSide = resolveWarSide(war, shopTownId, shopNationId);
            if (shopSide == null && ownerNationId != null) {
                shopSide = resolveWarSide(war, null, ownerNationId);
            }
            WarSide custSide = resolveWarSide(war, custTownId, custNationId);
            if (shopSide != null && custSide != null && shopSide != custSide) {
                return true;
            }
        }
        return false;
    }

    private static WarSide resolveWarSide(WarRecord war, UUID townId, UUID nationId) {
        if (nationId != null) {
            if (war.attackerNations.contains(nationId)) return WarSide.ATTACKER;
            if (!war.independentDefenderTown && war.defenderNations.contains(nationId)) return WarSide.DEFENDER;
        }
        if (townId != null && war.independentDefenderTown && war.primaryDefenderId.equals(townId)) {
            return WarSide.DEFENDER;
        }
        return null;
    }

    public static boolean isEmbargoBlocking(WorldRegistry data, UUID shopTownId, UUID shopOwnerId, UUID customerId) {
        if (!TerritoryConfig.SHOPS_APPLY_EXISTING_EMBARGOES.get()) return false;
        UUID custNation = data.getPlayerNation(customerId).map(Nation::id).orElse(null);
        if (custNation == null) return false;
        UUID shopNation = data.getTownNation(shopTownId).map(Nation::id).orElse(null);
        if (shopNation != null && data.isTradeEmbargoed(shopNation, custNation)) return true;
        UUID ownerNation = data.getPlayerNation(shopOwnerId).map(Nation::id).orElse(null);
        return ownerNation != null && data.isTradeEmbargoed(ownerNation, custNation);
    }

    public static FinancialBreakdown computeFinancials(
            WorldRegistry data,
            PlayerShop shop,
            UUID customerId,
            int packages
    ) {
        long pkgs = Math.max(1, packages);
        long gross = Math.multiplyExact(shop.price, pkgs);
        UUID shopNationId = data.getTownNation(shop.townId).map(Nation::id).orElse(null);
        UUID custNationId = data.getPlayerNation(customerId).map(Nation::id).orElse(null);

        if (shop.isGoldCurrency()) {
            if (shop.mode == ShopMode.SELL) {
                return new FinancialBreakdown(gross, 0L, 0L, gross, gross, 0L, 0, 0, shopNationId, custNationId, null);
            } else {
                return new FinancialBreakdown(gross, 0L, 0L, 0L, 0L, gross, 0, 0, shopNationId, custNationId, null);
            }
        }

        int townTaxPct = data.shops.townSalesTax(shop.townId);
        long townTax = townTaxPct > 0 ? (gross * townTaxPct) / 100L : 0L;

        int tariffBps = 0;
        long duty = 0L;
        UUID importingNationId = null;
        if (TerritoryConfig.SHOPS_APPLY_EXISTING_TARIFFS.get()
                && shopNationId != null && custNationId != null && !shopNationId.equals(custNationId)) {
            if (shop.mode == ShopMode.SELL) {
                importingNationId = custNationId;
                tariffBps = data.importTariffBps(shopNationId, custNationId);
            } else {
                importingNationId = shopNationId;
                tariffBps = data.importTariffBps(custNationId, shopNationId);
            }
            if (tariffBps > 0) {
                duty = (gross / 10000L) * tariffBps + ((gross % 10000L) * tariffBps + 9999L) / 10000L;
            }
        }

        if (shop.mode == ShopMode.SELL) {
            long totalBuyerCost = Math.addExact(gross, duty);
            long netOwner = Math.max(0L, gross - townTax);
            return new FinancialBreakdown(gross, townTax, duty, totalBuyerCost, netOwner, 0L,
                    townTaxPct, tariffBps, shopNationId, custNationId, importingNationId);
        } else {
            // In BUY mode, owner never pays more than their configured gross price; taxes/duties deduct from seller payout
            if (townTax + duty >= gross) {
                duty = Math.max(0L, gross - townTax);
            }
            long netSeller = Math.max(0L, gross - townTax - duty);
            return new FinancialBreakdown(gross, townTax, duty, 0L, 0L, netSeller,
                    townTaxPct, tariffBps, shopNationId, custNationId, importingNationId);
        }
    }

    // =========================================================================
    // 4. ATOMIC TRADE EXECUTION (Stage 21)
    // =========================================================================

    public static void handleTradePacket(ServerPlayer customer, ShopNetwork.ShopTradeRequestPacket pkt) {
        ServerLevel level = customer.serverLevel();
        WorldRegistry data = WorldRegistry.get(customer.server);
        PlayerShop shop = data.shops.byId(pkt.shopId()).orElse(null);
        if (shop == null) {
            ShopNetwork.sendToPlayer(customer, new ShopNetwork.CloseShopScreenPacket(
                    pkt.shopId(), Component.translatable("historical_nations.shop_not_found")));
            return;
        }

        try {
            Component receipt = executeAtomicTrade(
                    customer,
                    level,
                    shop,
                    pkt.txRequestId(),
                    pkt.expectedRevision(),
                    pkt.expectedMode(),
                    pkt.packages(),
                    pkt.expectedTotalOrNet()
            );
            openTradeScreen(customer, level, shop, receipt, true);
        } catch (RuleViolation rv) {
            Component err = Component.translatable("historical_nations." + rv.getMessage());
            openTradeScreen(customer, level, shop, err, false);
        }
    }

    public static Component executeAtomicTrade(
            ServerPlayer customer,
            ServerLevel level,
            PlayerShop shop,
            UUID txRequestId,
            long expectedRevision,
            ShopMode expectedMode,
            int packages,
            long expectedTotalOrNet
    ) {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("Shop trades must run on the logical server thread");
        }
        WorldRegistry data = WorldRegistry.get(level.getServer());

        // Idempotency guard against replayed packets
        if (txRequestId != null && PROCESSED_TX_REQUESTS.contains(txRequestId)) {
            throw new RuleViolation("shop_duplicate_request");
        }

        if (!ACTIVE_SHOP_LOCKS.add(shop.shopId)) {
            throw new RuleViolation("shop_busy");
        }
        try {
            // Check 1: Shop valid, registered, enabled
            WorldRegistry.require(TerritoryConfig.SHOPS_ENABLED.get(), "shop_system_disabled");
            WorldRegistry.require(!data.shops.isLocked(), "shop_data_locked");
            WorldRegistry.require(data.shops.byId(shop.shopId).orElse(null) == shop, "shop_not_found");
            WorldRegistry.require(shop.status == ShopStatus.ACTIVE, "shop_disabled_status");
            if (shop.mode == ShopMode.SELL) {
                WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_SELL_SHOPS.get(), "shop_mode_disabled");
            } else {
                WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_BUY_SHOPS.get(), "shop_mode_disabled");
            }
            WorldRegistry.require(!customer.getUUID().equals(shop.ownerId), "shop_cannot_trade_own");

            ServerPlayer onlineOwner = level.getServer().getPlayerList().getPlayer(shop.ownerId);
            if (!TerritoryConfig.SHOPS_ALLOW_OFFLINE_TRADING.get() && onlineOwner == null) {
                throw new RuleViolation("shop_owner_offline_disabled");
            }

            // Check 2: Customer alive, not spectator, same loaded level, within physical proximity
            WorldRegistry.require(customer.isAlive() && !customer.isSpectator(), "invalid_actor");
            WorldRegistry.require(level.dimension().location().equals(shop.dimension), "shop_too_far");
            if (TerritoryConfig.SHOPS_REQUIRE_NEARBY_CUSTOMER.get()) {
                double maxD = TerritoryConfig.SHOPS_MAX_CUSTOMER_DISTANCE.get();
                double d1 = customer.distanceToSqr(Vec3.atCenterOf(shop.primaryPos));
                double d2 = shop.secondaryPos == null ? d1 : customer.distanceToSqr(Vec3.atCenterOf(shop.secondaryPos));
                WorldRegistry.require(Math.min(d1, d2) <= (maxD + 0.75D) * (maxD + 0.75D), "shop_too_far");
            }

            // Check 3: Live Shop Plot / Quarter ownership & kind verification
            if (!isShopStillAuthorizedOnParcel(level.getServer(), data, shop)) {
                shop.status = ShopStatus.EVACUATING;
                shop.bumpRevision();
                ShopSignManager.refreshShop(level, data, shop);
                data.setDirty();
                throw new RuleViolation("shop_disabled_status");
            }

            // Check 4: War occupation, belligerent war trade block, and international embargoes
            if (TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()) {
                WorldRegistry.require(data.wars.occupationAt(shop.primaryChunk()) == null
                        && (shop.secondaryChunk() == null || data.wars.occupationAt(shop.secondaryChunk()) == null),
                        "shop_occupied_disabled");
            }
            if (areBelligerentEnemies(data, shop.townId, shop.ownerId, customer.getUUID())) {
                throw new RuleViolation("shop_war_blocked");
            }
            if (isEmbargoBlocking(data, shop.townId, shop.ownerId, customer.getUUID())) {
                throw new RuleViolation("trade_embargo");
            }

            // Check 5: Settings / price / currency / revision unchanged since customer previewed
            WorldRegistry.require(packages >= 1 && packages <= 64, "bad_amount");
            WorldRegistry.require(shop.configRevision == expectedRevision && shop.mode == expectedMode, "shop_settings_changed");
            String validCurrency = validateAndNormalizeCurrency(data, shop.currency);

            long totalItemsLong = (long) shop.bulkSize * (long) packages;
            WorldRegistry.require(totalItemsLong >= 1L && totalItemsLong <= 2304L, "bad_amount");
            int totalItems = (int) totalItemsLong;

            FinancialBreakdown fin;
            try {
                fin = computeFinancials(data, shop, customer.getUUID(), packages);
            } catch (ArithmeticException overflow) {
                throw new RuleViolation("balance_limit");
            }

            long actualExpectedMetric = shop.mode == ShopMode.SELL ? fin.totalBuyerCost() : fin.netSellerPayout();
            if (expectedTotalOrNet >= 0 && actualExpectedMetric != expectedTotalOrNet) {
                throw new RuleViolation("shop_settings_changed");
            }

            // Check 6, 7, 8, 9, 10: Physical Chest existence, double-chest integrity, stock, space, and funds!
            ShopStockHelper.ResolvedShopChest resolvedChest = ShopStockHelper.resolveLoadedChest(level, shop);
            WorldRegistry.require(resolvedChest != null, "shop_chest_missing");
            if (shop.secondaryPos != null && !resolvedChest.doubleChest()) {
                // Double chest was separated externally -> detach cleanly and require re-confirmation
                shop.secondaryPos = null;
                shop.bumpRevision();
                data.shops.reindex(shop);
                ShopSignManager.refreshShop(level, data, shop);
                throw new RuleViolation("shop_settings_changed");
            }

            List<ShopStockHelper.SlotMutation> chestPlan;
            ShopStockHelper.PlayerInventoryPlan playerPlan;

            if (shop.mode == ShopMode.SELL) {
                chestPlan = ShopStockHelper.planContainerRemoval(resolvedChest.container(), shop.productRef(), totalItems);
                WorldRegistry.require(chestPlan != null, "shop_out_of_stock");

                if (shop.isGoldCurrency()) {
                    WorldRegistry.require(fin.totalBuyerCost() <= Integer.MAX_VALUE, "balance_limit");
                    int goldCost = (int) fin.totalBuyerCost();
                    WorldRegistry.require(GoldCosts.countGold(customer) >= goldCost, "shop_insufficient_gold");
                    WorldRegistry.require(shop.goldReserve <= ShopModels.MAX_GOLD_RESERVE - goldCost, "balance_limit");
                    playerPlan = ShopStockHelper.planCustomerBuyFromSellShop(customer, shop.productRef(), totalItems, goldCost);
                    WorldRegistry.require(playerPlan != null, "trade_full");
                } else {
                    data.checkShopCurrencyTrade(true, customer.getUUID(), shop.ownerId, shop.townId,
                            fin.importingNationId(), validCurrency, fin.grossPrice(), fin.townTax(), fin.customsDuty(),
                            fin.netOwnerRevenue(), 0L);
                    playerPlan = ShopStockHelper.planCustomerBuyFromSellShop(customer, shop.productRef(), totalItems, 0);
                    WorldRegistry.require(playerPlan != null, "trade_full");
                }
            } else {
                // BUY SHOP: Customer sells items to Shop
                int customerHas = ShopStockHelper.countMatchingInPlayer(customer, shop.productRef());
                WorldRegistry.require(customerHas >= totalItems, "shop_customer_lacks_items");

                chestPlan = ShopStockHelper.planContainerInsertion(resolvedChest.container(), shop.productRef(), totalItems);
                WorldRegistry.require(chestPlan != null, "shop_chest_full");

                if (shop.isGoldCurrency()) {
                    WorldRegistry.require(shop.goldReserve >= fin.grossPrice(), "shop_no_funds");
                    WorldRegistry.require(fin.netSellerPayout() <= Integer.MAX_VALUE, "balance_limit");
                    int goldPayout = (int) fin.netSellerPayout();
                    playerPlan = ShopStockHelper.planCustomerSellToBuyShop(customer, shop.productRef(), totalItems, goldPayout);
                    WorldRegistry.require(playerPlan != null, "trade_full");
                } else {
                    data.checkShopCurrencyTrade(false, customer.getUUID(), shop.ownerId, shop.townId,
                            fin.importingNationId(), validCurrency, fin.grossPrice(), fin.townTax(), fin.customsDuty(),
                            0L, fin.netSellerPayout());
                    playerPlan = ShopStockHelper.planCustomerSellToBuyShop(customer, shop.productRef(), totalItems, 0);
                    WorldRegistry.require(playerPlan != null, "shop_customer_lacks_items");
                }
            }

            // ALL 10 CHECKS PASSED! Commit via Durable WAL + Atomic In-Memory Application!
            UUID txId = UUID.randomUUID();
            long nowMs = System.currentTimeMillis();
            boolean ownerOffline = (onlineOwner == null);
            String customerName = customer.getGameProfile().getName();

            ShopRecoveryJournal journal = ShopRecoveryJournal.get(level.getServer());
            long txSeq = journal.allocateNextSeq(data);
            ShopRecoveryJournal.JournalEntry walEntry = new ShopRecoveryJournal.JournalEntry(
                    txSeq,
                    txId,
                    nowMs,
                    shop.shopId,
                    shop.ownerId,
                    customer.getUUID(),
                    customerName,
                    shop.townId,
                    fin.sellerNationId(),
                    fin.buyerNationId(),
                    fin.importingNationId(),
                    shop.dimension,
                    shop.primaryPos,
                    shop.secondaryPos,
                    shop.mode,
                    shop.product(),
                    totalItems,
                    validCurrency,
                    fin.grossPrice(),
                    fin.townTax(),
                    fin.customsDuty(),
                    fin.netOwnerRevenue(),
                    fin.netSellerPayout(),
                    ownerOffline,
                    false,
                    false
            );
            journal.recordCommit(data, walEntry);

            // Apply physical chest & player inventory plans
            ShopStockHelper.applyContainerPlan(resolvedChest.container(), chestPlan);
            playerPlan.apply(customer);

            // Apply financial settlement
            if (shop.isGoldCurrency()) {
                if (shop.mode == ShopMode.SELL) {
                    shop.goldReserve += fin.grossPrice();
                } else {
                    shop.goldReserve -= fin.grossPrice();
                }
            } else {
                data.settleShopCurrencyTrade(
                        txId, shop.shopId, shop.mode == ShopMode.SELL,
                        customer.getUUID(), shop.ownerId, shop.townId,
                        fin.sellerNationId(), fin.buyerNationId(), fin.importingNationId(),
                        shop.product(), totalItems, validCurrency,
                        fin.grossPrice(), fin.townTax(), fin.customsDuty(),
                        fin.netOwnerRevenue(), fin.netSellerPayout()
                );
            }

            // Update shop stats, bounded history, and watermarks
            shop.totalTransactions++;
            if (shop.mode == ShopMode.SELL) {
                shop.totalItemsSold += totalItems;
                shop.totalRevenueByCurrency.merge(validCurrency, fin.netOwnerRevenue(), Long::sum);
            } else {
                shop.totalItemsBought += totalItems;
            }
            shop.appendHistory(new TransactionRecord(
                    txId, nowMs, customer.getUUID(), customerName, shop.mode,
                    totalItems, fin.grossPrice(), fin.townTax(), fin.customsDuty(), validCurrency
            ));

            if (ownerOffline) {
                OfflineSalesReport rep = data.shops.getOrCreateOfflineReport(shop.ownerId);
                if (shop.mode == ShopMode.SELL) {
                    rep.recordSale(totalItems, validCurrency, fin.netOwnerRevenue());
                } else {
                    rep.recordPurchase(totalItems, validCurrency, fin.grossPrice());
                }
            }

            ShopRecoveryJournal.markChestSeq(resolvedChest.primary(), resolvedChest.secondary(), txSeq);
            customer.getPersistentData().putLong(ShopRecoveryJournal.NBT_SEQ_KEY, txSeq);
            data.shops.advanceSavedTxSeq(txSeq);
            data.setDirty();

            if (txRequestId != null) {
                if (PROCESSED_TX_REQUESTS.size() >= MAX_PROCESSED_REQUEST_CACHE) {
                    var it = PROCESSED_TX_REQUESTS.iterator();
                    if (it.hasNext()) {
                        it.next();
                        it.remove();
                    }
                }
                PROCESSED_TX_REQUESTS.add(txRequestId);
            }

            // Refresh physical sign & map market telemetry
            ShopSignManager.refreshShop(level, data, shop);
            PoliticalMapServer.get(level.getServer()).markTradeOverlayDirty();

            String currLabel = shop.isGoldCurrency() ? "Gold" : validCurrency;
            if (onlineOwner != null) {
                if (shop.mode == ShopMode.SELL) {
                    onlineOwner.sendSystemMessage(Component.translatable(
                            "historical_nations.shop_owner_sale_notice",
                            customerName, totalItems, shop.productRef().getHoverName().getString(),
                            fin.netOwnerRevenue(), currLabel
                    ).withStyle(ChatFormatting.GREEN));
                } else {
                    onlineOwner.sendSystemMessage(Component.translatable(
                            "historical_nations.shop_owner_buy_notice",
                            customerName, totalItems, shop.productRef().getHoverName().getString(),
                            fin.grossPrice(), currLabel
                    ).withStyle(ChatFormatting.AQUA));
                }
            }

            if (shop.mode == ShopMode.SELL) {
                return Component.translatable(
                        "historical_nations.shop_customer_bought",
                        totalItems, shop.productRef().getHoverName().getString(), fin.totalBuyerCost(), currLabel
                );
            } else {
                return Component.translatable(
                        "historical_nations.shop_customer_sold",
                        totalItems, shop.productRef().getHoverName().getString(), fin.netSellerPayout(), currLabel
                );
            }
        } finally {
            ACTIVE_SHOP_LOCKS.remove(shop.shopId);
        }
    }

    // =========================================================================
    // 5. MANAGEMENT OPERATIONS, GOLD RESERVE & STAFF CONTROLS (Stages 5-15)
    // =========================================================================

    public static void setShopMode(ServerPlayer actor, ServerLevel level, PlayerShop shop, ShopMode newMode) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireManagePermission(actor, shop, StaffPermission.CHANGE_MODE);
        if (newMode == ShopMode.SELL) {
            WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_SELL_SHOPS.get(), "shop_mode_disabled");
        } else {
            WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_BUY_SHOPS.get(), "shop_mode_disabled");
        }
        shop.mode = newMode;
        shop.bumpRevision();
        data.setDirty();
        ShopSignManager.refreshShop(level, data, shop);
    }

    public static void setShopPrice(ServerPlayer actor, ServerLevel level, PlayerShop shop, long newPrice) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireManagePermission(actor, shop, StaffPermission.CHANGE_PRICE);
        long max = shop.isGoldCurrency() ? ShopModels.MAX_GOLD_PRICE : ShopModels.MAX_NATIONAL_PRICE;
        WorldRegistry.require(newPrice >= 1L && newPrice <= max, "shop_invalid_price");
        shop.price = newPrice;
        shop.bumpRevision();
        data.setDirty();
        ShopSignManager.refreshShop(level, data, shop);
    }

    public static void setShopBulkSize(ServerPlayer actor, ServerLevel level, PlayerShop shop, int newSize) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireManagePermission(actor, shop, StaffPermission.CHANGE_MODE);
        int maxBulk = TerritoryConfig.SHOPS_MAX_BULK_AMOUNT.get();
        WorldRegistry.require(newSize >= 1 && newSize <= maxBulk, "shop_invalid_bulk_size");
        shop.bulkSize = newSize;
        shop.bumpRevision();
        data.setDirty();
        ShopSignManager.refreshShop(level, data, shop);
    }

    public static void setShopCurrency(ServerPlayer actor, ServerLevel level, PlayerShop shop, String rawCurrency) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        String valid = validateAndNormalizeCurrency(data, rawCurrency);
        long max = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(valid) ? ShopModels.MAX_GOLD_PRICE : ShopModels.MAX_NATIONAL_PRICE;
        if (shop.price > max) {
            shop.price = max;
        }
        shop.currency = valid;
        shop.bumpRevision();
        data.setDirty();
        ShopSignManager.refreshShop(level, data, shop);
    }

    public static void setShopEnabled(ServerPlayer actor, ServerLevel level, PlayerShop shop, boolean enable) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        if (enable) {
            WorldRegistry.require(isShopStillAuthorizedOnParcel(level.getServer(), data, shop), "shop_plot_required");
            shop.status = ShopStatus.ACTIVE;
        } else {
            shop.status = ShopStatus.DISABLED;
        }
        shop.bumpRevision();
        data.setDirty();
        ShopSignManager.refreshShop(level, data, shop);
        ShopNetwork.broadcastChunkVisuals(level, shop.primaryChunk());
        PoliticalMapServer.get(level.getServer()).markTradeOverlayDirty();
    }

    public static int fundGoldReserve(ServerPlayer actor, ServerLevel level, PlayerShop shop, int amount) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        WorldRegistry.require(TerritoryConfig.SHOPS_ALLOW_PHYSICAL_GOLD.get(), "shop_gold_disabled");
        WorldRegistry.require(amount >= 1, "bad_amount");
        WorldRegistry.require(shop.goldReserve <= ShopModels.MAX_GOLD_RESERVE - amount, "balance_limit");
        WorldRegistry.require(GoldCosts.hasGold(actor, amount), "shop_insufficient_gold");
        WorldRegistry.require(GoldCosts.takeGold(actor, amount), "shop_insufficient_gold");
        shop.goldReserve += amount;
        data.setDirty();
        ShopSignManager.refreshShop(level, data, shop);
        return amount;
    }

    public static int collectGoldReserve(ServerPlayer actor, ServerLevel level, PlayerShop shop, int requestedAmount) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        WorldRegistry.require(shop.goldReserve > 0, "shop_no_gold_to_collect");

        int desired = requestedAmount <= 0
                ? (int) Math.min(Integer.MAX_VALUE, shop.goldReserve)
                : (int) Math.min(requestedAmount, shop.goldReserve);
        int invRoom = ShopStockHelper.maxInsertableGold(actor);
        WorldRegistry.require(invRoom > 0, "inventory_full");

        int withdraw = Math.min(desired, invRoom);
        shop.goldReserve -= withdraw;
        GoldCosts.giveGold(actor, withdraw);
        data.setDirty();
        if (level != null) {
            ShopSignManager.refreshShop(level, data, shop);
        }
        return withdraw;
    }

    public static String collectEvacuatedAssets(ServerPlayer player) {
        WorldRegistry data = WorldRegistry.get(player.server);
        EvacuatedAssets evac = data.shops.peekEvacuation(player.getUUID());
        WorldRegistry.require(evac != null && !evac.isEmpty(), "shop_no_evacuated_assets");

        int collectedGold = 0;
        if (evac.goldIngots > 0) {
            int room = ShopStockHelper.maxInsertableGold(player);
            int take = (int) Math.min(evac.goldIngots, room);
            if (take > 0) {
                evac.goldIngots -= take;
                GoldCosts.giveGold(player, take);
                collectedGold = take;
            }
        }

        int collectedStacks = 0;
        var it = evac.items.iterator();
        while (it.hasNext()) {
            ItemStack st = it.next();
            if (st.isEmpty()) {
                it.remove();
                continue;
            }
            ShopStockHelper.PlayerInventoryPlan plan = ShopStockHelper.planCustomerBuyFromSellShop(player, st.copyWithCount(1), st.getCount(), 0);
            if (plan != null) {
                plan.apply(player);
                it.remove();
                collectedStacks++;
            }
        }

        WorldRegistry.require(collectedGold > 0 || collectedStacks > 0, "inventory_full");
        data.shops.pruneEmptyEvacuation(player.getUUID());
        data.setDirty();
        return collectedGold + " Gold, " + collectedStacks + " item stacks";
    }

    public static void addStaff(ServerPlayer actor, PlayerShop shop, UUID targetId) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        WorldRegistry.require(targetId != null && !targetId.equals(shop.ownerId), "invalid_actor");
        if (!shop.staff.containsKey(targetId)) {
            WorldRegistry.require(shop.staff.size() < TerritoryConfig.SHOPS_MAX_STAFF_PER_SHOP.get(), "shop_staff_limit");
            shop.staff.put(targetId, StaffPermission.defaultStaffSet());
            data.setDirty();
        }
    }

    public static void removeStaff(ServerPlayer actor, PlayerShop shop, UUID targetId) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        if (shop.staff.remove(targetId) != null) {
            data.setDirty();
        }
    }

    public static void clearStaff(ServerPlayer actor, PlayerShop shop) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        if (!shop.staff.isEmpty()) {
            shop.staff.clear();
            data.setDirty();
        }
    }

    public static void setStaffPermission(ServerPlayer actor, PlayerShop shop, UUID staffId, StaffPermission perm, boolean allowed) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        requireOwnerOnly(actor, shop);
        EnumSet<StaffPermission> set = shop.staff.get(staffId);
        WorldRegistry.require(set != null, "shop_not_staff");
        if (allowed) set.add(perm);
        else set.remove(perm);
        data.setDirty();
    }

    public static void removeShop(ServerPlayer actor, ServerLevel level, PlayerShop shop) {
        WorldRegistry data = WorldRegistry.get(actor.server);
        boolean isOwner = shop.ownerId.equals(actor.getUUID());
        boolean canEvictDisabled = shop.status == ShopStatus.EVACUATING && canAdminOrNewOwnerEvict(actor, level, data, shop);
        WorldRegistry.require(isOwner || actor.hasPermissions(2) || canEvictDisabled, "shop_owner_only");

        if (!isOwner && canEvictDisabled) {
            evacuateAndDecommissionShop(level, data, shop);
            return;
        }

        // Return any physical gold reserve directly to owner (require inventory space if owner is removing)
        if (shop.goldReserve > 0) {
            if (isOwner) {
                int room = ShopStockHelper.maxInsertableGold(actor);
                WorldRegistry.require(room >= shop.goldReserve, "shop_collect_gold_before_remove");
                int give = (int) shop.goldReserve;
                shop.goldReserve = 0;
                GoldCosts.giveGold(actor, give);
            } else {
                // Admin removing another player's shop -> preserve their gold in Evacuation Storage!
                EvacuatedAssets evac = data.shops.getOrCreateEvacuation(shop.ownerId);
                evac.goldIngots += shop.goldReserve;
                shop.goldReserve = 0;
            }
        }

        ShopSignManager.removeSignBlock(level, data, shop);
        data.shops.unregister(shop.shopId);
        data.setDirty();
        ShopNetwork.broadcastChunkVisuals(level, shop.primaryChunk());
        PoliticalMapServer.get(level.getServer()).markTradeOverlayDirty();
    }

    private static void requireOwnerOnly(ServerPlayer actor, PlayerShop shop) {
        WorldRegistry.require(shop.ownerId.equals(actor.getUUID()), "shop_owner_only");
    }

    private static void requireManagePermission(ServerPlayer actor, PlayerShop shop, StaffPermission perm) {
        WorldRegistry.require(shop.hasStaffPermission(actor.getUUID(), perm), "shop_no_permission");
    }

    // =========================================================================
    // 6. GUI VIEW BUILDERS & PACKET HANDLERS (Stages 10, 15, 19)
    // =========================================================================

    public static void openTradeScreen(
            ServerPlayer viewer,
            ServerLevel level,
            PlayerShop shop,
            Component feedback,
            boolean success
    ) {
        WorldRegistry data = WorldRegistry.get(viewer.server);
        ShopSignManager.refreshShop(level, data, shop);

        String ownerName = resolvePlayerName(viewer.server, shop.ownerId);
        String townName = data.getTownById(shop.townId).map(Town::name).orElse("Unknown");
        String nationName = data.getTownNation(shop.townId).map(Nation::name).orElse("Independent");

        long customerBal = shop.isGoldCurrency()
                ? GoldCosts.countGold(viewer)
                : (data.isLedgerLocked() ? 0L : data.playerWalletBalance(viewer.getUUID(), shop.currency));

        long ownerFunds = shop.isGoldCurrency()
                ? shop.goldReserve
                : (data.isLedgerLocked() ? 0L : data.playerWalletBalance(shop.ownerId, shop.currency));
        long ownerAffordablePkgs = shop.price > 0 ? (ownerFunds / shop.price) : 0L;

        FinancialBreakdown unitFin = computeFinancials(data, shop, viewer.getUUID(), 1);

        boolean allowed = true;
        String statusReason = "";
        if (!TerritoryConfig.SHOPS_ENABLED.get()) {
            allowed = false;
            statusReason = "Shops disabled";
        } else if (shop.status != ShopStatus.ACTIVE) {
            allowed = false;
            statusReason = "Shop is disabled";
        } else if (TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()
                && (data.wars.occupationAt(shop.primaryChunk()) != null
                || (shop.secondaryChunk() != null && data.wars.occupationAt(shop.secondaryChunk()) != null))) {
            allowed = false;
            statusReason = "Temporarily disabled (War Occupation)";
        } else if (areBelligerentEnemies(data, shop.townId, shop.ownerId, viewer.getUUID())) {
            allowed = false;
            statusReason = "Blocked: Ongoing War";
        } else if (isEmbargoBlocking(data, shop.townId, shop.ownerId, viewer.getUUID())) {
            allowed = false;
            statusReason = "Blocked: Trade Embargo";
        } else if (viewer.getUUID().equals(shop.ownerId)) {
            allowed = false;
            statusReason = "You own this shop (Shift+Right-Click chest to manage)";
        } else if (shop.mode == ShopMode.SELL && shop.cachedStock < shop.bulkSize) {
            allowed = false;
            statusReason = "Out of Stock";
        } else if (shop.mode == ShopMode.BUY && shop.cachedSpace < shop.bulkSize) {
            allowed = false;
            statusReason = "Shop Chest Full";
        } else if (shop.mode == ShopMode.BUY && ownerAffordablePkgs <= 0) {
            allowed = false;
            statusReason = "Shop Owner Out of Funds";
        }

        boolean viewerCanManage = shop.ownerId.equals(viewer.getUUID())
                || shop.hasStaffPermission(viewer.getUUID(), StaffPermission.VIEW_MANAGEMENT);

        TradeViewDto dto = new TradeViewDto(
                shop.shopId,
                shop.configRevision,
                ownerName,
                townName,
                nationName,
                shop.mode,
                shop.product(),
                shop.bulkSize,
                shop.price,
                shop.currency,
                shop.cachedStock,
                shop.cachedSpace,
                customerBal,
                ownerAffordablePkgs,
                unitFin.townTaxPct(),
                unitFin.tariffBps(),
                allowed,
                statusReason,
                viewerCanManage
        );

        if (ShopNetwork.canSend(viewer)) {
            ShopNetwork.sendToPlayer(viewer, new ShopNetwork.OpenTradePacket(dto, feedback, success));
        } else if (feedback != null && !feedback.getString().isEmpty()) {
            viewer.sendSystemMessage(feedback);
        }
    }

    public static void openManagementScreen(
            ServerPlayer viewer,
            ServerLevel level,
            PlayerShop shop,
            int historyPage,
            Component feedback,
            boolean success
    ) {
        WorldRegistry data = WorldRegistry.get(viewer.server);
        boolean isOwner = shop.ownerId.equals(viewer.getUUID());
        if (!isOwner && !shop.hasStaffPermission(viewer.getUUID(), StaffPermission.VIEW_MANAGEMENT)) {
            viewer.displayClientMessage(Component.translatable("historical_nations.shop_no_permission"), true);
            return;
        }
        ShopSignManager.refreshShop(level, data, shop);

        int permMask = isOwner ? 0xFF : StaffViewDto.toMask(shop.staff.get(viewer.getUUID()));
        String ownerName = resolvePlayerName(viewer.server, shop.ownerId);
        String townName = data.getTownById(shop.townId).map(Town::name).orElse("Unknown");
        boolean occupied = TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()
                && data.wars.occupationAt(shop.primaryChunk()) != null;

        long ownerWallet = (!isOwner || shop.isGoldCurrency() || data.isLedgerLocked())
                ? 0L
                : data.playerWalletBalance(shop.ownerId, shop.currency);
        int playerGold = GoldCosts.countGold(viewer);

        List<String> currencies = new ArrayList<>();
        if (TerritoryConfig.SHOPS_ALLOW_PHYSICAL_GOLD.get()) currencies.add(ShopModels.CURRENCY_GOLD);
        if (TerritoryConfig.SHOPS_ALLOW_NATIONAL_CURRENCIES.get()) currencies.addAll(data.registeredCurrencyCodes());

        List<StaffViewDto> staffDtos = new ArrayList<>(shop.staff.size());
        shop.staff.forEach((uid, set) -> staffDtos.add(new StaffViewDto(
                uid, resolvePlayerName(viewer.server, uid), StaffViewDto.toMask(set)
        )));

        List<TransactionRecord> allHist = new ArrayList<>(shop.history);
        Collections.reverse(allHist);
        int totalPages = Math.max(1, (allHist.size() + ShopModels.HISTORY_PAGE_SIZE - 1) / ShopModels.HISTORY_PAGE_SIZE);
        int clampedPage = Math.max(0, Math.min(totalPages - 1, historyPage));
        int from = clampedPage * ShopModels.HISTORY_PAGE_SIZE;
        int to = Math.min(allHist.size(), from + ShopModels.HISTORY_PAGE_SIZE);
        List<TransactionRecord> pageRows = allHist.subList(from, to);

        String revSummary = formatRevenueMap(shop.totalRevenueByCurrency);

        ManagementViewDto dto = new ManagementViewDto(
                shop.shopId,
                shop.configRevision,
                isOwner,
                permMask,
                ownerName,
                townName,
                shop.mode,
                shop.status,
                occupied,
                shop.product(),
                shop.bulkSize,
                shop.price,
                shop.currency,
                shop.cachedStock,
                shop.cachedSpace,
                shop.goldReserve,
                ownerWallet,
                playerGold,
                shop.totalItemsSold,
                shop.totalItemsBought,
                shop.totalTransactions,
                revSummary,
                currencies,
                staffDtos,
                clampedPage,
                totalPages,
                pageRows
        );
        ShopNetwork.sendToPlayer(viewer, new ShopNetwork.OpenManagementPacket(dto, feedback, success));
    }

    public static void handleManagePacket(ServerPlayer sender, ShopNetwork.ShopManageRequestPacket pkt) {
        ServerLevel level = sender.serverLevel();
        WorldRegistry data = WorldRegistry.get(sender.server);
        PlayerShop shop = data.shops.byId(pkt.shopId()).orElse(null);
        if (shop == null) {
            ShopNetwork.sendToPlayer(sender, new ShopNetwork.CloseShopScreenPacket(
                    pkt.shopId(), Component.translatable("historical_nations.shop_not_found")));
            return;
        }

        // Verify physical proximity for management packets! (Blocks remote packet manipulation exploits!)
        double maxD = TerritoryConfig.SHOPS_MAX_CUSTOMER_DISTANCE.get() + 2.0D;
        if (!level.dimension().location().equals(shop.dimension)
                || sender.distanceToSqr(Vec3.atCenterOf(shop.primaryPos)) > maxD * maxD) {
            ShopNetwork.sendToPlayer(sender, new ShopNetwork.CloseShopScreenPacket(
                    pkt.shopId(), Component.translatable("historical_nations.shop_too_far")));
            return;
        }

        try {
            Component msg = Component.translatable("historical_nations.updated");
            switch (pkt.action()) {
                case SET_MODE -> {
                    ShopMode m = pkt.numericValue() == 1 ? ShopMode.BUY : ShopMode.SELL;
                    setShopMode(sender, level, shop, m);
                }
                case SET_PRICE -> setShopPrice(sender, level, shop, pkt.numericValue());
                case SET_BULK_SIZE -> setShopBulkSize(sender, level, shop, (int) pkt.numericValue());
                case SET_CURRENCY -> setShopCurrency(sender, level, shop, pkt.textValue());
                case SET_ENABLED -> setShopEnabled(sender, level, shop, pkt.numericValue() != 0);
                case DEPOSIT_GOLD -> {
                    int dep = fundGoldReserve(sender, level, shop, (int) Math.min(Integer.MAX_VALUE, pkt.numericValue()));
                    msg = Component.translatable("historical_nations.shop_funded_gold", dep, shop.goldReserve);
                }
                case COLLECT_GOLD -> {
                    int col = collectGoldReserve(sender, level, shop, (int) Math.min(Integer.MAX_VALUE, pkt.numericValue()));
                    msg = Component.translatable("historical_nations.shop_collected_gold", col, shop.goldReserve);
                }
                case ADD_STAFF -> {
                    String targetName = pkt.textValue() == null ? "" : pkt.textValue().strip();
                    UUID targetId = resolveUuidByName(sender.server, targetName);
                    WorldRegistry.require(targetId != null, "single_player");
                    addStaff(sender, shop, targetId);
                    msg = Component.translatable("historical_nations.shop_staff_added", targetName);
                }
                case REMOVE_STAFF -> {
                    WorldRegistry.require(pkt.targetPlayerId() != null, "single_player");
                    removeStaff(sender, shop, pkt.targetPlayerId());
                }
                case CLEAR_STAFF -> clearStaff(sender, shop);
                case TOGGLE_STAFF_PERM -> {
                    WorldRegistry.require(pkt.targetPlayerId() != null, "single_player");
                    StaffPermission[] vals = StaffPermission.values();
                    WorldRegistry.require(pkt.permOrdinal() >= 0 && pkt.permOrdinal() < vals.length, "invalid_actor");
                    StaffPermission p = vals[pkt.permOrdinal()];
                    EnumSet<StaffPermission> cur = shop.staff.get(pkt.targetPlayerId());
                    WorldRegistry.require(cur != null, "shop_not_staff");
                    setStaffPermission(sender, shop, pkt.targetPlayerId(), p, !cur.contains(p));
                }
                case PAGE_HISTORY, REFRESH -> msg = Component.empty();
                case OPEN_STOCK_CHEST -> {
                    boolean isOwner = shop.ownerId.equals(sender.getUUID());
                    boolean canW = isOwner || shop.hasStaffPermission(sender.getUUID(), StaffPermission.WITHDRAW_STOCK);
                    boolean canD = isOwner || shop.hasStaffPermission(sender.getUUID(), StaffPermission.DEPOSIT_STOCK);
                    WorldRegistry.require(canW || canD || shop.hasStaffPermission(sender.getUUID(), StaffPermission.VIEW_STOCK),
                            "shop_no_permission");
                    ShopChestMenu.openFor(sender, level, shop, canD, canW);
                    return;
                }
                case REMOVE_SHOP -> {
                    removeShop(sender, level, shop);
                    ShopNetwork.sendToPlayer(sender, new ShopNetwork.CloseShopScreenPacket(
                            pkt.shopId(), Component.translatable("historical_nations.shop_removed_success")));
                    return;
                }
            }
            openManagementScreen(sender, level, shop, pkt.historyPage(), msg, true);
        } catch (RuleViolation rv) {
            openManagementScreen(sender, level, shop, pkt.historyPage(),
                    Component.translatable("historical_nations." + rv.getMessage()), false);
        }
    }

    /** Raycasts up to 6.0 blocks to find the PlayerShop (chest or sign) the player is looking at. */
    public static PlayerShop raycastLookedAtShop(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        HitResult hit = player.pick(6.0D, 1.0F, false);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        WorldRegistry data = WorldRegistry.get(player.server);
        return data.shops.atChestOrSign(level.dimension().location(), bhr.getBlockPos());
    }

    public static BlockPos raycastLookedAtChestPos(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        HitResult hit = player.pick(6.0D, 1.0F, false);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockState st = level.getBlockState(bhr.getBlockPos());
        return (st.getBlock() instanceof ChestBlock && st.is(Blocks.CHEST)) ? bhr.getBlockPos() : null;
    }

    public static void sendLoginReports(ServerPlayer player) {
        WorldRegistry data = WorldRegistry.get(player.server);
        OfflineSalesReport rep = data.shops.consumeOfflineReport(player.getUUID());
        if (rep != null && !rep.isEmpty()) {
            player.sendSystemMessage(Component.literal("━━━━━━━━━━━━━━━━━━━━").withStyle(ChatFormatting.DARK_GRAY));
            player.sendSystemMessage(Component.translatable("historical_nations.shop_offline_report_title")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            if (rep.itemsSold > 0) {
                player.sendSystemMessage(Component.translatable("historical_nations.shop_offline_report_sold", rep.itemsSold)
                        .withStyle(ChatFormatting.YELLOW));
            }
            if (rep.itemsBought > 0) {
                player.sendSystemMessage(Component.translatable("historical_nations.shop_offline_report_bought", rep.itemsBought)
                        .withStyle(ChatFormatting.AQUA));
            }
            player.sendSystemMessage(Component.translatable("historical_nations.shop_offline_report_tx", rep.transactions)
                    .withStyle(ChatFormatting.WHITE));
            if (!rep.netRevenueByCurrency.isEmpty()) {
                player.sendSystemMessage(Component.translatable("historical_nations.shop_offline_report_rev",
                        formatRevenueMap(rep.netRevenueByCurrency)).withStyle(ChatFormatting.GREEN));
            }
            if (!rep.spentByCurrency.isEmpty()) {
                player.sendSystemMessage(Component.translatable("historical_nations.shop_offline_report_spent",
                        formatRevenueMap(rep.spentByCurrency)).withStyle(ChatFormatting.GRAY));
            }
            player.sendSystemMessage(Component.literal("━━━━━━━━━━━━━━━━━━━━").withStyle(ChatFormatting.DARK_GRAY));
        }

        EvacuatedAssets evac = data.shops.peekEvacuation(player.getUUID());
        if (evac != null && !evac.isEmpty()) {
            player.sendSystemMessage(Component.translatable("historical_nations.shop_evacuated_owner_notice")
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    public static String resolvePlayerName(MinecraftServer server, UUID id) {
        if (id == null) return "Unknown";
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        return server.getProfileCache().get(id).map(GameProfile::getName).orElse(id.toString().substring(0, 8));
    }

    public static UUID resolveUuidByName(MinecraftServer server, String name) {
        if (name == null || name.isBlank()) return null;
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return online.getUUID();
        return server.getProfileCache().get(name).map(GameProfile::getId).orElse(null);
    }

    public static String formatRevenueMap(Map<String, Long> map) {
        if (map == null || map.isEmpty()) return "0";
        List<String> parts = new ArrayList<>(map.size());
        map.forEach((curr, val) -> {
            if (val > 0) {
                parts.add(ShopModels.CURRENCY_GOLD.equalsIgnoreCase(curr)
                        ? (val + " Gold")
                        : EconomyCommands.format(val, curr));
            }
        });
        return parts.isEmpty() ? "0" : String.join(", ", parts);
    }
}
