package dev.zeorez.historicalnations.client;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live, zero-stale-cache player skin resolver shared by all Historical Nations Core GUIs
 * (PoliticalOverviewScreen, PoliticalScreen, ParliamentScreen, BallotPaperScreen,
 * FactoryManagementScreen, PartyCustomizationScreen).
 *
 * Resolution order (re-evaluated live every render frame so skin updates apply immediately):
 *   1. Optional HOS Skin mod ({@code modid = "hosskin"}, {@code tr.hos.skin.client.ClientSkinCache})
 *      queried by UUID (and online/offline-UUID fallbacks when a player name is known).
 *      Works seamlessly for BOTH online AND offline players because HOS Skin syncs all server
 *      skin assignments in {@code S2CSyncAllSkinsPacket} and updates them live via
 *      {@code S2CPlayerSkinUpdatePacket}.
 *   2. Live online {@link PlayerInfo#getSkinLocation()} / local {@code minecraft.player.getSkinTextureLocation()}.
 *   3. Bounded async Mojang session profile fallback (5-minute TTL) ONLY when neither HOS Skin nor
 *      an online {@link PlayerInfo} provides a skin; never overrides a live HOS Skin texture.
 *   4. {@link DefaultPlayerSkin#getDefaultSkin(UUID)}.
 *
 * Zero compile-time dependency on {@code hosskin}: 100% safe when {@code hosskin} is absent.
 */
public final class PlayerSkinResolver {
    private static final Logger LOG = LogUtils.getLogger();
    private static final long FALLBACK_TTL_MS = 300_000L; // 5 minutes
    private static final int MAX_FALLBACK_ENTRIES = 256;

    private static volatile boolean hosSkinInitialized = false;
    private static volatile boolean hosSkinAvailable = false;
    private static Method mHosCacheGet;            // ClientSkinCache.get()
    private static Method mHosResolveTexture;      // ClientSkinCache.resolvePlayerTexture(UUID)
    private static Method mHosStateGet;            // ClientSkinState.get()
    private static Method mHosResolveHash;         // ClientSkinState.resolveEffectiveHash(UUID)

    private record FallbackSkin(ResourceLocation location, long fetchedAtMs) {}

    private static final Map<UUID, FallbackSkin> mojangFallbacks = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> pendingMojangLookups = new ConcurrentHashMap<>();

    private PlayerSkinResolver() {}

    /** Clears session-scoped fallback caches when disconnecting from a server. */
    public static void clearSessionCache() {
        mojangFallbacks.clear();
        pendingMojangLookups.clear();
    }

    /** Convenience helper: resolves live player skin and draws the 2D face + hat overlay cleanly. */
    public static void drawFace(
            GuiGraphics gg,
            @Nullable Minecraft mc,
            @Nullable UUID playerId,
            @Nullable String playerName,
            int x,
            int y,
            int size
    ) {
        ResourceLocation skin = resolve(mc, playerId, playerName);
        RenderSystem.enableBlend();
        PlayerFaceRenderer.draw(gg, skin, x, y, size);
    }

    /**
     * Resolves the most up-to-date skin {@link ResourceLocation} for the given player LIVE.
     * Never pins an old cached skin over a newly applied HOS Skin or online PlayerInfo update.
     */
    public static ResourceLocation resolve(
            @Nullable Minecraft mc,
            @Nullable UUID playerId,
            @Nullable String playerName
    ) {
        UUID safeId = playerId != null ? playerId : new UUID(0L, 0L);
        String cleanName = playerName == null ? "" : playerName.trim();

        // 1. Live HOS Skin check by primary UUID (covers online + offline players & instant updates)
        if (playerId != null) {
            ResourceLocation hos = resolveHosSkin(playerId);
            if (hos != null) return hos;
        }

        // 2. Live online player / PlayerInfo check (also cross-checks HOS Skin under live profile UUID)
        if (mc != null) {
            if (mc.player != null && playerId != null && playerId.equals(mc.player.getUUID())) {
                ResourceLocation localHos = resolveHosSkin(mc.player.getUUID());
                if (localHos != null) return localHos;
                return mc.player.getSkinTextureLocation();
            }
            ClientPacketListener conn = mc.getConnection();
            if (conn != null) {
                PlayerInfo info = playerId != null ? conn.getPlayerInfo(playerId) : null;
                if (info == null && !cleanName.isEmpty()) {
                    info = conn.getPlayerInfo(cleanName);
                }
                if (info != null) {
                    UUID liveUuid = info.getProfile() != null ? info.getProfile().getId() : null;
                    if (liveUuid != null && !liveUuid.equals(playerId)) {
                        ResourceLocation liveHos = resolveHosSkin(liveUuid);
                        if (liveHos != null) return liveHos;
                    }
                    // If HOS Skin explicitly knows a hash for this player that is still downloading,
                    // PlayerInfoMixin will return it the instant the chunk finishes; otherwise returns current skin.
                    return info.getSkinLocation();
                }
            }
        }

        // 3. Offline UUID fallback into HOS Skin (handles legacy online-UUID records on offline/hnauth servers)
        if (!cleanName.isEmpty()) {
            UUID offlineId = UUID.nameUUIDFromBytes(("OfflinePlayer:" + cleanName).getBytes(StandardCharsets.UTF_8));
            if (!offlineId.equals(playerId)) {
                ResourceLocation offlineHos = resolveHosSkin(offlineId);
                if (offlineHos != null) return offlineHos;
            }
        }

        // 4. If HOS Skin has an active hash assigned for this player and is currently downloading it,
        // wait briefly on default skin rather than fetching an obsolete Mojang texture over it.
        if (playerId != null && hasPendingHosSkin(playerId)) {
            return DefaultPlayerSkin.getDefaultSkin(safeId);
        }

        // 5. Bounded async Mojang fallback for offline players without HOS Skin
        if (mc != null && playerId != null) {
            FallbackSkin cached = mojangFallbacks.get(playerId);
            long now = System.currentTimeMillis();
            if (cached != null && now - cached.fetchedAtMs < FALLBACK_TTL_MS) {
                return cached.location;
            }
            requestMojangFallback(mc, playerId, cleanName, now);
            if (cached != null) return cached.location;
        }

        return DefaultPlayerSkin.getDefaultSkin(safeId);
    }

    private static void ensureHosSkinInit() {
        if (hosSkinInitialized) return;
        synchronized (PlayerSkinResolver.class) {
            if (hosSkinInitialized) return;
            try {
                boolean loaded = ModList.get() != null && ModList.get().isLoaded("hosskin");
                if (loaded) {
                    Class<?> cacheCls = Class.forName("tr.hos.skin.client.ClientSkinCache");
                    Class<?> stateCls = Class.forName("tr.hos.skin.client.ClientSkinState");
                    mHosCacheGet = cacheCls.getMethod("get");
                    mHosResolveTexture = cacheCls.getMethod("resolvePlayerTexture", UUID.class);
                    mHosStateGet = stateCls.getMethod("get");
                    mHosResolveHash = stateCls.getMethod("resolveEffectiveHash", UUID.class);
                    hosSkinAvailable = true;
                    LOG.info("[HNC-Client] Connected cleanly to HOS Skin (hosskin) live portrait resolver.");
                }
            } catch (Throwable ex) {
                hosSkinAvailable = false;
                LOG.warn("[HNC-Client] HOS Skin bridge unavailable ({}); using vanilla PlayerInfo fallback.", ex.toString());
            } finally {
                hosSkinInitialized = true;
            }
        }
    }

    @Nullable
    private static ResourceLocation resolveHosSkin(UUID playerId) {
        if (playerId == null) return null;
        ensureHosSkinInit();
        if (!hosSkinAvailable || mHosCacheGet == null || mHosResolveTexture == null) return null;
        try {
            Object cache = mHosCacheGet.invoke(null);
            if (cache == null) return null;
            Object res = mHosResolveTexture.invoke(cache, playerId);
            return res instanceof ResourceLocation loc ? loc : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean hasPendingHosSkin(UUID playerId) {
        if (playerId == null) return false;
        ensureHosSkinInit();
        if (!hosSkinAvailable || mHosStateGet == null || mHosResolveHash == null) return false;
        try {
            Object state = mHosStateGet.invoke(null);
            if (state == null) return false;
            Object res = mHosResolveHash.invoke(state, playerId);
            return res instanceof String s && !s.isBlank();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void requestMojangFallback(Minecraft mc, UUID playerId, String playerName, long now) {
        // Skip Mojang lookup for v3 offline UUIDs when no Mojang session could possibly match
        if (playerId.version() == 3) return;
        Long last = pendingMojangLookups.get(playerId);
        if (last != null && now - last < FALLBACK_TTL_MS) return;
        if (pendingMojangLookups.size() > MAX_FALLBACK_ENTRIES) pendingMojangLookups.clear();
        pendingMojangLookups.put(playerId, now);

        GameProfile profile = new GameProfile(playerId, playerName);
        CompletableFuture.supplyAsync(
                        () -> mc.getMinecraftSessionService().fillProfileProperties(profile, true),
                        Util.backgroundExecutor())
                .thenAcceptAsync(filled -> {
                    if (filled == null) return;
                    mc.getSkinManager().registerSkins(filled, (type, loc, tex) -> {
                        if (type == MinecraftProfileTexture.Type.SKIN && loc != null) {
                            if (mojangFallbacks.size() > MAX_FALLBACK_ENTRIES) mojangFallbacks.clear();
                            mojangFallbacks.put(playerId, new FallbackSkin(loc, System.currentTimeMillis()));
                        }
                    }, true);
                }, mc)
                .exceptionally(err -> null);
    }
}
