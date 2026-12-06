package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.StaffPermission;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Central decoupled bridge between Historical Nations Core property/shop/territory/war systems,
 * the Factory Ownership & Employment engine, and the optional Create 6.0.8 compatibility layer.
 *
 * Safe to load when Create is absent: contains zero direct Create class references.
 */
public final class IndustryBridge {
    private static final ThreadLocal<UUID> VERIFIED_AUTOMATION_ACTOR = new ThreadLocal<>();
    private static final AtomicLong PERMISSION_GENERATION = new AtomicLong(1L);
    private static final int MAX_CACHE_ENTRIES = 16384;

    private record CacheKey(ResourceLocation dim, long posLong, @Nullable UUID actor, String action) {}
    private record CacheValue(boolean allowed, long generation, long expiresGameTime) {}

    // Accessed strictly on the logical server thread.
    private static final Map<CacheKey, CacheValue> PERMISSION_CACHE = new HashMap<>();

    public interface Delegate {
        default @Nullable Boolean evaluateFactoryParcelAccess(
                ServerLevel level,
                WorldRegistry data,
                UUID townId,
                UUID parcelId,
                BlockPos pos,
                UUID actorId,
                String action,
                BlockState state
        ) {
            return null;
        }

        default boolean hasAnyChunkFactoryEmployment(
                MinecraftServer server,
                WorldRegistry data,
                Location loc,
                UUID actorId
        ) {
            return false;
        }

        default boolean isParcelRegisteredToFactory(WorldRegistry data, UUID parcelId) {
            return false;
        }

        default boolean hasLinkedFactoryShopRestock(WorldRegistry data, PlayerShop shop, UUID actorId) {
            return false;
        }

        default void onChunkPropertyChanged(@Nullable ServerLevel level, WorldRegistry data, Location loc) {}

        default void onChunkPropertyRemoved(WorldRegistry data, Location loc) {}

        default void onPlayerDepartedProperty(WorldRegistry data, UUID playerId) {}

        default void onTownNationChanged(
                @Nullable MinecraftServer server,
                WorldRegistry data,
                UUID townId,
                @Nullable UUID oldNationId,
                @Nullable UUID newNationId
        ) {}
    }

    private static volatile Delegate delegate = new Delegate() {};

    private IndustryBridge() {}

    public static void setDelegate(Delegate next) {
        delegate = Objects.requireNonNull(next);
        invalidatePermissions();
    }

    public static Delegate delegate() {
        return delegate;
    }

    public static void invalidatePermissions() {
        PERMISSION_GENERATION.incrementAndGet();
        PERMISSION_CACHE.clear();
    }

    public static long permissionGeneration() {
        return PERMISSION_GENERATION.get();
    }

    @Nullable
    public static Boolean getCachedPermission(
            ServerLevel level,
            BlockPos pos,
            @Nullable UUID actor,
            String action
    ) {
        if (!level.getServer().isSameThread()) return null;
        long gen = PERMISSION_GENERATION.get();
        long now = level.getGameTime();
        CacheKey key = new CacheKey(level.dimension().location(), pos.asLong(), actor, action);
        CacheValue cached = PERMISSION_CACHE.get(key);
        if (cached == null) return null;
        if (cached.generation != gen || now >= cached.expiresGameTime) {
            PERMISSION_CACHE.remove(key);
            return null;
        }
        return cached.allowed;
    }

    public static void putCachedPermission(
            ServerLevel level,
            BlockPos pos,
            @Nullable UUID actor,
            String action,
            boolean allowed
    ) {
        if (!level.getServer().isSameThread()) return;
        if (PERMISSION_CACHE.size() >= MAX_CACHE_ENTRIES) {
            PERMISSION_CACHE.clear();
        }
        int ttl = Math.max(1, TerritoryConfig.INDUSTRY_PERF_PERMISSION_CACHE_TICKS.get());
        CacheKey key = new CacheKey(level.dimension().location(), pos.asLong(), actor, action);
        PERMISSION_CACHE.put(key, new CacheValue(allowed, PERMISSION_GENERATION.get(), level.getGameTime() + ttl));
    }

    @Nullable
    public static UUID currentAutomationActor() {
        return VERIFIED_AUTOMATION_ACTOR.get();
    }

    public static <T> T withAutomationActor(@Nullable UUID actor, Supplier<T> task) {
        UUID prev = VERIFIED_AUTOMATION_ACTOR.get();
        VERIFIED_AUTOMATION_ACTOR.set(actor);
        try {
            return task.get();
        } finally {
            if (prev == null) {
                VERIFIED_AUTOMATION_ACTOR.remove();
            } else {
                VERIFIED_AUTOMATION_ACTOR.set(prev);
            }
        }
    }

    public static void runWithAutomationActor(@Nullable UUID actor, Runnable task) {
        UUID prev = VERIFIED_AUTOMATION_ACTOR.get();
        VERIFIED_AUTOMATION_ACTOR.set(actor);
        try {
            task.run();
        } finally {
            if (prev == null) {
                VERIFIED_AUTOMATION_ACTOR.remove();
            } else {
                VERIFIED_AUTOMATION_ACTOR.set(prev);
            }
        }
    }

    public static boolean canAutomationRestockShop(
            ServerLevel level,
            WorldRegistry data,
            PlayerShop shop,
            @Nullable UUID actorId
    ) {
        if (shop == null || shop.status != ShopStatus.ACTIVE) return false;
        if (TerritoryConfig.SHOPS_DISABLE_OCCUPIED_SHOPS.get()) {
            Location loc = new Location(shop.dimension, shop.primaryPos.getX() >> 4, shop.primaryPos.getZ() >> 4);
            if (data.wars.occupationAt(loc) != null) return false;
        }
        if (TerritoryConfig.SHOPS_ALLOW_UNVERIFIED_AUTOMATION.get()) {
            return true;
        }
        if (actorId == null) {
            return false;
        }
        if (actorId.equals(shop.ownerId) || shop.hasStaffPermission(actorId, StaffPermission.DEPOSIT_STOCK)) {
            return true;
        }
        return delegate.hasLinkedFactoryShopRestock(data, shop, actorId);
    }

    public static void onChunkPropertyChanged(@Nullable ServerLevel level, WorldRegistry data, Location loc) {
        invalidatePermissions();
        delegate.onChunkPropertyChanged(level, data, loc);
    }

    public static void onChunkPropertyRemoved(WorldRegistry data, Location loc) {
        invalidatePermissions();
        delegate.onChunkPropertyRemoved(data, loc);
    }

    public static void onPlayerDepartedProperty(WorldRegistry data, UUID playerId) {
        invalidatePermissions();
        delegate.onPlayerDepartedProperty(data, playerId);
    }

    public static void onTownNationChanged(
            @Nullable MinecraftServer server,
            WorldRegistry data,
            UUID townId,
            @Nullable UUID oldNationId,
            @Nullable UUID newNationId
    ) {
        invalidatePermissions();
        delegate.onTownNationChanged(server, data, townId, oldNationId, newNationId);
    }
}
