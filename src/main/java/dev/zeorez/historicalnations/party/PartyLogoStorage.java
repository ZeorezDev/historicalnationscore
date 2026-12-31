package dev.zeorez.historicalnations.party;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Persistent server-side content-addressed storage, quota enforcement, rate limiting,
 * reference-aware garbage collection, and moderation audit logging for custom political party logos.
 *
 * Directory: {@code <world>/data/historical_nations/party_logos/<sha256>.png}
 * Never uses player-supplied filenames or untrusted raw image streams.
 */
public final class PartyLogoStorage {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String AUDIT_FILE = "moderation_audit.log";

    private static final Map<UUID, Long> PLAYER_LAST_UPLOAD_MS = new ConcurrentHashMap<>();
    private static final Map<String, Long> PARTY_LAST_UPLOAD_MS = new ConcurrentHashMap<>();

    public record StorageReport(
            Path directory,
            int fileCount,
            long totalBytes,
            int referencedHashes,
            int unreferencedFiles
    ) {}

    public record PurgeResult(int deletedFiles, long freedBytes) {}

    private PartyLogoStorage() {}

    public static Path logoDirectory(MinecraftServer server) throws IOException {
        Path dir = server.getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve("historical_nations")
                .resolve("party_logos")
                .normalize();
        Files.createDirectories(dir);
        return dir;
    }

    /** Resolves a validated 64-hex SHA-256 PNG path strictly inside {@code party_logos/}. */
    public static Path resolveLogoFile(MinecraftServer server, String sha256) throws IOException {
        if (!PartyLogoImageProcessor.isValidSha256Hex(sha256)) {
            throw new IllegalArgumentException("Invalid logo content hash.");
        }
        Path dir = logoDirectory(server);
        Path target = dir.resolve(sha256 + ".png").normalize();
        if (!target.startsWith(dir)) {
            throw new SecurityException("Directory traversal blocked.");
        }
        return target;
    }

    public static boolean logoExists(MinecraftServer server, String sha256) {
        if (server == null || !PartyLogoImageProcessor.isValidSha256Hex(sha256)) return false;
        try {
            return Files.isRegularFile(resolveLogoFile(server, sha256));
        } catch (Exception e) {
            return false;
        }
    }

    public static byte[] readLogoBytes(MinecraftServer server, String sha256) {
        if (server == null || !PartyLogoImageProcessor.isValidSha256Hex(sha256)) return null;
        try {
            Path file = resolveLogoFile(server, sha256);
            if (!Files.isRegularFile(file)) return null;
            return Files.readAllBytes(file);
        } catch (Exception e) {
            LOG.warn("Failed to read party logo {}: {}", sha256, e.getMessage());
            return null;
        }
    }

    /**
     * Checks whether the player and party have cleared the upload cooldown.
     * Returns remaining cooldown seconds (>0) if throttled, or 0 if allowed.
     */
    public static int remainingUploadCooldownSeconds(UUID playerId, String partyId, boolean isAdmin) {
        if (isAdmin) return 0;
        int cooldownSec = PoliticsConfig.logoUploadCooldownSeconds();
        if (cooldownSec <= 0) return 0;
        long now = System.currentTimeMillis();
        long cooldownMs = cooldownSec * 1000L;
        long remMs = 0L;
        if (playerId != null) {
            Long last = PLAYER_LAST_UPLOAD_MS.get(playerId);
            if (last != null && now - last < cooldownMs) {
                remMs = Math.max(remMs, cooldownMs - (now - last));
            }
        }
        if (partyId != null && !partyId.isBlank()) {
            Long lastP = PARTY_LAST_UPLOAD_MS.get(partyId);
            if (lastP != null && now - lastP < cooldownMs) {
                remMs = Math.max(remMs, cooldownMs - (now - lastP));
            }
        }
        return remMs <= 0L ? 0 : (int) ((remMs + 999L) / 1000L);
    }

    public static void markUploadCompleted(UUID playerId, String partyId) {
        long now = System.currentTimeMillis();
        if (playerId != null) PLAYER_LAST_UPLOAD_MS.put(playerId, now);
        if (partyId != null && !partyId.isBlank()) PARTY_LAST_UPLOAD_MS.put(partyId, now);
    }

    public static void clearCooldownsForTests() {
        PLAYER_LAST_UPLOAD_MS.clear();
        PARTY_LAST_UPLOAD_MS.clear();
    }

    /**
     * Atomically writes validated, normalized PNG bytes under {@code <sha256>.png},
     * deduplicating identical hashes and enforcing the server's total logo storage quota.
     */
    public static synchronized int storeNormalizedPng(MinecraftServer server, String sha256, byte[] normalizedPngBytes)
            throws IOException {
        if (server == null) throw new IllegalArgumentException("Server unavailable.");
        if (normalizedPngBytes == null || normalizedPngBytes.length == 0) {
            throw new IllegalArgumentException("Empty normalized PNG data.");
        }
        if (!PartyLogoImageProcessor.isValidSha256Hex(sha256)) {
            throw new IllegalArgumentException("Invalid SHA-256 hash.");
        }
        String computed = PartyLogoImageProcessor.sha256Hex(normalizedPngBytes);
        if (!sha256.equals(computed)) {
            throw new SecurityException("Normalized PNG SHA-256 mismatch.");
        }

        Path target = resolveLogoFile(server, sha256);
        if (Files.isRegularFile(target)) {
            return (int) Files.size(target);
        }

        Path dir = logoDirectory(server);
        long currentTotal = currentDirectoryPngBytes(dir);
        long maxTotal = PoliticsConfig.maxLogoStorageBytes();
        if (currentTotal + normalizedPngBytes.length > maxTotal) {
            throw new IllegalStateException("Server party logo storage quota reached ("
                    + (currentTotal / 1024) + " KB / " + (maxTotal / 1024) + " KB).");
        }

        Path tmp = Files.createTempFile(dir, "upload_", ".tmp");
        try {
            Files.write(tmp, normalizedPngBytes, StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
        }
        return normalizedPngBytes.length;
    }

    private static long currentDirectoryPngBytes(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return 0L;
        long sum = 0L;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.toList()) {
                if (Files.isRegularFile(p) && p.getFileName().toString().endsWith(".png")) {
                    sum += Files.size(p);
                }
            }
        }
        return sum;
    }

    /**
     * Collects all SHA-256 logo hashes currently referenced by:
     * 1) Active parties (logoHash + prevLogoHash for admin restore)
     * 2) Active national, parliamentary, and municipal elections (locked choice snapshots)
     * 3) Archived election history & World Chronicle historical events (when enableHistoricalLogoVersions = true)
     */
    public static Set<String> collectReferencedHashes(WorldRegistry reg) {
        Set<String> refs = new HashSet<>();
        if (reg == null) return refs;
        refs.addAll(reg.townFlags.values());
        refs.addAll(reg.nationFlags.values());
        boolean preserveHistorical = PoliticsConfig.enableHistoricalLogoVersions();

        CompoundTag root = reg.politics.rawRootCopy();
        CompoundTag offices = root.getCompound("offices");
        for (String natKey : offices.getAllKeys()) {
            CompoundTag office = offices.getCompound(natKey);
            CompoundTag parties = office.getCompound("parties");
            for (String pid : parties.getAllKeys()) {
                CompoundTag p = parties.getCompound(pid);
                addIfValidHash(refs, p.getString("logoHash"));
                addIfValidHash(refs, p.getString("prevLogoHash"));
            }
            collectElectionChoices(refs, office.getCompound("election"));
            collectElectionChoices(refs, office.getCompound("parliamentElection"));
            if (preserveHistorical) {
                CompoundTag hist = office.getCompound("history");
                for (String hid : hist.getAllKeys()) {
                    CompoundTag rec = hist.getCompound(hid);
                    addIfValidHash(refs, rec.getString("winnerPartyLogoHash"));
                    collectElectionChoices(refs, rec);
                }
            }
        }

        CompoundTag municipal = root.getCompound("municipal");
        for (String townKey : municipal.getAllKeys()) {
            CompoundTag mState = municipal.getCompound(townKey);
            collectElectionChoices(refs, mState.getCompound("election"));
            if (preserveHistorical) {
                CompoundTag hist = mState.getCompound("history");
                for (String hid : hist.getAllKeys()) {
                    collectElectionChoices(refs, hist.getCompound(hid));
                }
            }
        }

        if (preserveHistorical) {
            for (ChronicleModels.HistoricalEvent ev : reg.chronicle.events()) {
                if (ev.metadata != null) {
                    addIfValidHash(refs, ev.metadata.get("partyLogoHash"));
                }
            }
        }
        return refs;
    }

    private static void collectElectionChoices(Set<String> refs, CompoundTag electionOrArchive) {
        if (electionOrArchive == null || electionOrArchive.isEmpty()) return;
        CompoundTag choices = electionOrArchive.getCompound("choices");
        for (String cid : choices.getAllKeys()) {
            addIfValidHash(refs, choices.getCompound(cid).getString("partyLogoHash"));
        }
    }

    private static void addIfValidHash(Set<String> refs, String hash) {
        if (PartyLogoImageProcessor.isValidSha256Hex(hash)) {
            refs.add(hash);
        }
    }

    /** Safely deletes only `.png` logo files that are not referenced by any active or preserved historical record. */
    public static synchronized PurgeResult garbageCollectUnreferenced(MinecraftServer server, WorldRegistry reg) {
        if (server == null || reg == null) return new PurgeResult(0, 0L);
        try {
            Path dir = logoDirectory(server);
            Set<String> referenced = collectReferencedHashes(reg);
            int deleted = 0;
            long freed = 0L;
            try (Stream<Path> stream = Files.list(dir)) {
                for (Path p : stream.toList()) {
                    if (!Files.isRegularFile(p)) continue;
                    String name = p.getFileName().toString();
                    if (!name.endsWith(".png") || name.length() != 68) continue;
                    String stem = name.substring(0, 64);
                    if (!PartyLogoImageProcessor.isValidSha256Hex(stem)) continue;
                    if (!referenced.contains(stem)) {
                        long sz = Files.size(p);
                        if (Files.deleteIfExists(p)) {
                            deleted++;
                            freed += sz;
                        }
                    }
                }
            }
            return new PurgeResult(deleted, freed);
        } catch (IOException e) {
            LOG.warn("Failed to garbage-collect unreferenced party logos: {}", e.getMessage());
            return new PurgeResult(0, 0L);
        }
    }

    public static StorageReport inspectStorage(MinecraftServer server, WorldRegistry reg) {
        try {
            Path dir = logoDirectory(server);
            Set<String> referenced = collectReferencedHashes(reg);
            int files = 0;
            int unref = 0;
            long bytes = 0L;
            try (Stream<Path> stream = Files.list(dir)) {
                for (Path p : stream.toList()) {
                    if (!Files.isRegularFile(p)) continue;
                    String name = p.getFileName().toString();
                    if (!name.endsWith(".png")) continue;
                    files++;
                    bytes += Files.size(p);
                    String stem = name.substring(0, name.length() - 4);
                    if (!referenced.contains(stem)) unref++;
                }
            }
            return new StorageReport(dir, files, bytes, referenced.size(), unref);
        } catch (IOException e) {
            return new StorageReport(Paths.get(""), 0, 0L, 0, 0);
        }
    }

    public static synchronized void recordAudit(
            MinecraftServer server,
            String action,
            UUID actorId,
            String actorName,
            UUID nationId,
            String partyId,
            String partyName,
            String oldHash,
            String newHash,
            int bytes,
            String reason
    ) {
        String cleanReason = reason == null ? "" : reason.replace('\n', ' ').replace('\r', ' ').trim();
        String line = String.format(Locale.ROOT,
                "%s | action=%s | actor=%s(%s) | nation=%s | party=%s(%s) | old=%s | new=%s | bytes=%d | reason=%s%n",
                Instant.now().toString(),
                action,
                actorName == null ? "" : actorName,
                actorId,
                nationId,
                partyName == null ? "" : partyName,
                partyId == null ? "" : partyId,
                oldHash == null || oldHash.isEmpty() ? "-" : oldHash.substring(0, Math.min(16, oldHash.length())),
                newHash == null || newHash.isEmpty() ? "-" : newHash.substring(0, Math.min(16, newHash.length())),
                bytes,
                cleanReason.isEmpty() ? "-" : cleanReason);
        LOG.info("[HNC PartyBranding] {}", line.trim());
        if (server == null) return;
        try {
            Path auditPath = logoDirectory(server).resolve(AUDIT_FILE);
            Files.writeString(auditPath, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.warn("Failed to append party logo audit log: {}", e.getMessage());
        }
    }

    public static List<String> readRecentAuditLines(MinecraftServer server, int maxLines) {
        if (server == null) return List.of();
        try {
            Path auditPath = logoDirectory(server).resolve(AUDIT_FILE);
            if (!Files.isRegularFile(auditPath)) return List.of();
            List<String> all = Files.readAllLines(auditPath, StandardCharsets.UTF_8);
            int start = Math.max(0, all.size() - Math.max(1, maxLines));
            List<String> tail = new ArrayList<>(all.subList(start, all.size()));
            Collections.reverse(tail);
            return tail;
        } catch (IOException e) {
            return List.of();
        }
    }
}
