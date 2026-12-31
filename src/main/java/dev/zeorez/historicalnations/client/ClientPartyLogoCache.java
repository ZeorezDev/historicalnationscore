package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.party.PartyBrandingNetwork;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import dev.zeorez.historicalnations.party.PartyLogoImageProcessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded, GPU-safe client dynamic texture cache and network coordinator for custom political party logos.
 *
 * Guarantees:
 * - Never decodes images every render frame.
 * - Deduplicates in-flight chunked download requests and negative cache entries.
 * - Registers and releases {@link DynamicTexture} strictly on the Minecraft render thread.
 * - Invalidates superseded party logo revisions immediately upon metadata broadcast.
 * - Enforces an LRU GPU texture cap and clears all server textures on disconnect (zero memory leaks).
 */
public final class ClientPartyLogoCache implements PartyBrandingNetwork.ClientHandler {
    private static final Logger LOG = LogUtils.getLogger();
    public static final ClientPartyLogoCache INSTANCE = new ClientPartyLogoCache();

    public record LivePartyBranding(String colorHex, String logoHash, int logoRevision) {}

    private static final class CachedTexture {
        final String logoHash;
        final ResourceLocation location;
        final DynamicTexture dynamicTexture;
        final int width;
        final int height;
        long lastAccessedMs;

        CachedTexture(String logoHash, ResourceLocation location, DynamicTexture dynamicTexture, int width, int height) {
            this.logoHash = logoHash;
            this.location = location;
            this.dynamicTexture = dynamicTexture;
            this.width = width;
            this.height = height;
            this.lastAccessedMs = System.currentTimeMillis();
        }
    }

    private static final class DownloadAssembly {
        final int totalChunks;
        final int totalBytes;
        final byte[][] parts;
        final BitSet received;
        final long startedMs = System.currentTimeMillis();
        int count = 0;
        int bytes = 0;

        DownloadAssembly(int totalChunks, int totalBytes) {
            this.totalChunks = totalChunks;
            this.totalBytes = totalBytes;
            this.parts = new byte[totalChunks][];
            this.received = new BitSet(totalChunks);
        }
    }

    private final Map<String, CachedTexture> texturesByHash = new LinkedHashMap<>();
    private final Map<String, Long> inFlightRequests = new ConcurrentHashMap<>();
    private final Map<String, DownloadAssembly> assemblies = new ConcurrentHashMap<>();
    private final Map<String, Long> missingHashes = new ConcurrentHashMap<>();
    private final Map<String, LivePartyBranding> liveBrandingByParty = new ConcurrentHashMap<>();

    private ClientPartyLogoCache() {}

    /**
     * Returns the live-overridden {@code logoHash} if a newer revision broadcast arrived during this session,
     * or {@code fallbackHash} if no broadcast has superseded it.
     */
    public String resolveCurrentLogoHash(String partyId, String fallbackHash) {
        if (partyId != null && !partyId.isEmpty()) {
            LivePartyBranding live = liveBrandingByParty.get(partyId);
            if (live != null) {
                return live.logoHash();
            }
        }
        return fallbackHash == null ? "" : fallbackHash;
    }

    /**
     * Returns the live-overridden {@code #RRGGBB} party color if a newer broadcast arrived during this session,
     * or {@code fallbackColor} otherwise.
     */
    public String resolveCurrentColorHex(String partyId, String fallbackColor) {
        if (partyId != null && !partyId.isEmpty()) {
            LivePartyBranding live = liveBrandingByParty.get(partyId);
            if (live != null && live.colorHex() != null && !live.colorHex().isEmpty()) {
                return live.colorHex();
            }
        }
        return PartyColorUtil.normalizeOrDefault(fallbackColor, PartyColorUtil.DEFAULT_PARTY_HEX);
    }

    /**
     * Looks up a registered GPU texture for {@code logoHash}. If not yet cached, dispatches a single
     * deduplicated on-demand download request to the server and returns {@code null} until ready.
     */
    public ResourceLocation getOrRequestTexture(String logoHash) {
        if (!PartyLogoImageProcessor.isValidSha256Hex(logoHash)) {
            return null;
        }
        long now = System.currentTimeMillis();
        synchronized (texturesByHash) {
            CachedTexture hit = texturesByHash.get(logoHash);
            if (hit != null) {
                hit.lastAccessedMs = now;
                return hit.location;
            }
        }

        Long negAt = missingHashes.get(logoHash);
        if (negAt != null && now - negAt < 30_000L) {
            return null;
        }

        Long reqAt = inFlightRequests.get(logoHash);
        if (reqAt != null && now - reqAt < 12_000L) {
            return null;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            inFlightRequests.put(logoHash, now);
            PartyBrandingNetwork.CHANNEL.sendToServer(new PartyBrandingNetwork.LogoRequestPacket(logoHash));
        }
        return null;
    }

    public boolean drawFitted(net.minecraft.client.gui.GuiGraphics g, String hash, int x, int y, int w, int h) {
        ResourceLocation loc = getOrRequestTexture(hash);
        if (loc == null) return false;
        CachedTexture tex = texturesByHash.get(hash);
        if (tex == null) return false;
        float scale = Math.min(w / (float)tex.width, h / (float)tex.height);
        int dw = Math.max(1, Math.round(tex.width * scale)), dh = Math.max(1, Math.round(tex.height * scale));
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(loc,x+(w-dw)/2,y+(h-dh)/2,dw,dh,0,0,tex.width,tex.height,tex.width,tex.height);
        return true;
    }

    @Override public void flagChanged(boolean national, UUID id, String hash) { FlagRenderer.update(national,id,hash); }
    @Override public void entryFlags(dev.zeorez.historicalnations.party.FlagPackets.Entry entry) { FlagRenderer.enter(entry); }

    public int cachedTextureCount() {
        synchronized (texturesByHash) {
            return texturesByHash.size();
        }
    }

    public boolean hasCachedTexture(String logoHash) {
        synchronized (texturesByHash) {
            return texturesByHash.containsKey(logoHash);
        }
    }

    /** Registers validated PNG bytes directly on the render thread (also used immediately after local upload). */
    public void registerPngOnRenderThread(String logoHash, byte[] pngBytes) {
        if (!PartyLogoImageProcessor.isValidSha256Hex(logoHash) || pngBytes == null || pngBytes.length == 0) return;
        Minecraft mc = Minecraft.getInstance();
        Runnable task = () -> {
            synchronized (texturesByHash) {
                if (texturesByHash.containsKey(logoHash)) {
                    inFlightRequests.remove(logoHash);
                    missingHashes.remove(logoHash);
                    return;
                }
            }
            try {
                NativeImage nativeImg = NativeImage.read(new ByteArrayInputStream(pngBytes));
                int w = nativeImg.getWidth();
                int h = nativeImg.getHeight();
                if (w <= 0 || h <= 0 || w > 1024 || h > 1024) {
                    nativeImg.close();
                    missingHashes.put(logoHash, System.currentTimeMillis());
                    return;
                }
                DynamicTexture dyn = new DynamicTexture(nativeImg);
                dyn.setFilter(false, false);
                TextureManager tm = mc.getTextureManager();
                ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(
                        HistoricalNations.ID, "party_logo/" + logoHash.substring(0, 24));
                tm.register(loc, dyn);

                synchronized (texturesByHash) {
                    evictIfNeededLocked(tm);
                    CachedTexture prev = texturesByHash.put(logoHash, new CachedTexture(logoHash, loc, dyn, w, h));
                    if (prev != null) {
                        releaseTextureQuietly(tm, prev);
                    }
                }
                inFlightRequests.remove(logoHash);
                missingHashes.remove(logoHash);
            } catch (Exception e) {
                LOG.warn("Failed to register party logo texture {}: {}", logoHash, e.getMessage());
                inFlightRequests.remove(logoHash);
                missingHashes.put(logoHash, System.currentTimeMillis());
            }
        };
        if (mc.isSameThread()) {
            task.run();
        } else {
            mc.execute(task);
        }
    }

    public void invalidateLogoHash(String logoHash) {
        if (logoHash == null || logoHash.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        Runnable task = () -> {
            CachedTexture removed;
            synchronized (texturesByHash) {
                removed = texturesByHash.remove(logoHash);
            }
            if (removed != null) {
                releaseTextureQuietly(mc.getTextureManager(), removed);
            }
        };
        if (mc.isSameThread()) task.run();
        else mc.execute(task);
    }

    /** Releases all server-specific GPU textures and clears session state on disconnect. */
    public void clearAll() {
        inFlightRequests.clear();
        assemblies.clear();
        missingHashes.clear();
        liveBrandingByParty.clear();
        FlagRenderer.clear();

        Minecraft mc = Minecraft.getInstance();
        Runnable task = () -> {
            List<CachedTexture> toClose;
            synchronized (texturesByHash) {
                toClose = new ArrayList<>(texturesByHash.values());
                texturesByHash.clear();
            }
            TextureManager tm = mc.getTextureManager();
            for (CachedTexture ct : toClose) {
                releaseTextureQuietly(tm, ct);
            }
        };
        if (mc.isSameThread()) task.run();
        else mc.execute(task);
    }

    private void evictIfNeededLocked(TextureManager tm) {
        int cap = Math.max(16, PoliticsConfig.maxClientCachedLogos());
        while (texturesByHash.size() >= cap) {
            CachedTexture oldest = null;
            for (CachedTexture ct : texturesByHash.values()) {
                if (oldest == null || ct.lastAccessedMs < oldest.lastAccessedMs) {
                    oldest = ct;
                }
            }
            if (oldest == null) break;
            texturesByHash.remove(oldest.logoHash);
            releaseTextureQuietly(tm, oldest);
        }
    }

    private static void releaseTextureQuietly(TextureManager tm, CachedTexture ct) {
        try {
            if (tm != null) tm.release(ct.location);
        } catch (Exception ignored) {}
        try {
            ct.dynamicTexture.close();
        } catch (Exception ignored) {}
    }

    // ==================== NETWORK CLIENT HANDLER ====================

    @Override
    public void onOpenPartyScreen(CompoundTag snapshot, boolean editMode, boolean focusLogo) {
        Minecraft mc = Minecraft.getInstance();
        if (snapshot == null || snapshot.isEmpty()) return;
        updateLiveFromSnapshot(snapshot);
        if (editMode && snapshot.getBoolean("CanEdit")) {
            mc.setScreen(new PartyCustomizationScreen(mc.screen, snapshot, focusLogo));
        } else {
            mc.setScreen(new PartyProfileScreen(mc.screen, snapshot));
        }
    }

    @Override
    public void onPartyActionAck(boolean success, String messageKey, String detail, CompoundTag updatedSnapshot) {
        Minecraft mc = Minecraft.getInstance();
        if (updatedSnapshot != null && !updatedSnapshot.isEmpty()) {
            updateLiveFromSnapshot(updatedSnapshot);
        }
        if (mc.screen instanceof PartyCustomizationScreen pcs) {
            pcs.handleServerActionAck(success, messageKey, detail, updatedSnapshot);
        } else if (mc.screen instanceof PartyProfileScreen pps) {
            pps.handleServerActionAck(success, messageKey, detail, updatedSnapshot);
        } else if (mc.player != null && messageKey != null && !messageKey.isEmpty()) {
            Component msg = detail == null || detail.isEmpty()
                    ? Component.translatable(messageKey)
                    : Component.literal(Component.translatable(messageKey).getString() + " " + detail);
            mc.player.displayClientMessage(msg, false);
        }
    }

    @Override
    public void onUploadResult(UUID sessionId, boolean success, String errorKey, String detail,
                               String newLogoHash, int newLogoRevision, CompoundTag updatedSnapshot) {
        Minecraft mc = Minecraft.getInstance();
        if (updatedSnapshot != null && !updatedSnapshot.isEmpty()) {
            updateLiveFromSnapshot(updatedSnapshot);
        }
        if (mc.screen instanceof FlagScreen flag) flag.result(sessionId,success,errorKey,detail);
        if (mc.screen instanceof PartyCustomizationScreen pcs) {
            pcs.handleUploadResult(sessionId, success, errorKey, detail, newLogoHash, newLogoRevision, updatedSnapshot);
        }
    }

    @Override
    public void onBrandingMetaBroadcast(UUID nationId, String partyId, String colorHex, String logoHash, int logoRevision) {
        if (partyId == null || partyId.isEmpty()) return;
        LivePartyBranding prev = liveBrandingByParty.put(partyId,
                new LivePartyBranding(PartyColorUtil.normalizeOrDefault(colorHex, PartyColorUtil.DEFAULT_PARTY_HEX),
                        logoHash == null ? "" : logoHash, logoRevision));
        if (prev != null && !prev.logoHash().isEmpty() && !prev.logoHash().equals(logoHash)) {
            missingHashes.remove(logoHash);
        }
        if (logoHash != null && !logoHash.isEmpty()) {
            missingHashes.remove(logoHash);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PoliticalScreen ps) {
            ps.refreshCivic();
        }
    }

    @Override
    public void onLogoDownloadChunk(String logoHash, int chunkIndex, int totalChunks, int totalBytes, byte[] data) {
        if (!PartyLogoImageProcessor.isValidSha256Hex(logoHash)) return;
        if (totalChunks <= 0 || totalBytes <= 0) {
            inFlightRequests.remove(logoHash);
            assemblies.remove(logoHash);
            missingHashes.put(logoHash, System.currentTimeMillis());
            return;
        }
        if (totalChunks > 512 || totalBytes > PoliticsConfig.maxLogoUploadBytes() || chunkIndex < 0 || chunkIndex >= totalChunks) {
            inFlightRequests.remove(logoHash);
            assemblies.remove(logoHash);
            return;
        }

        DownloadAssembly asm = assemblies.compute(logoHash, (k, existing) -> {
            if (existing == null || existing.totalChunks != totalChunks || existing.totalBytes != totalBytes
                    || System.currentTimeMillis() - existing.startedMs > 20_000L) {
                return new DownloadAssembly(totalChunks, totalBytes);
            }
            return existing;
        });

        byte[] fullBytes = null;
        synchronized (asm) {
            if (!asm.received.get(chunkIndex) && data != null) {
                asm.parts[chunkIndex] = data;
                asm.received.set(chunkIndex);
                asm.count++;
                asm.bytes += data.length;
                if (asm.count == asm.totalChunks) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream(asm.totalBytes);
                    boolean ok = (asm.bytes == asm.totalBytes);
                    if (ok) {
                        for (byte[] p : asm.parts) {
                            if (p == null) { ok = false; break; }
                            out.writeBytes(p);
                        }
                    }
                    if (ok) {
                        fullBytes = out.toByteArray();
                    }
                }
            }
        }

        if (fullBytes != null) {
            assemblies.remove(logoHash);
            String sha = PartyLogoImageProcessor.sha256Hex(fullBytes);
            if (logoHash.equals(sha)) {
                registerPngOnRenderThread(logoHash, fullBytes);
            } else {
                inFlightRequests.remove(logoHash);
                missingHashes.put(logoHash, System.currentTimeMillis());
            }
        }
    }

    private void updateLiveFromSnapshot(CompoundTag snap) {
        String pid = snap.getString("PartyId");
        if (!pid.isEmpty()) {
            liveBrandingByParty.put(pid, new LivePartyBranding(
                    PartyColorUtil.normalizeOrDefault(snap.getString("Color"), PartyColorUtil.DEFAULT_PARTY_HEX),
                    snap.getString("LogoHash"),
                    snap.getInt("LogoRevision")));
        }
    }
}
