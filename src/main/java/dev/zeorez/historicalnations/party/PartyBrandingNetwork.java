package dev.zeorez.historicalnations.party;

import com.mojang.authlib.GameProfile;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Bounded Forge network channel for Political Party Customization, chunked logo uploads,
 * server-side independent validation, lightweight branding invalidations, and on-demand
 * chunked logo downloads.
 *
 * Zero client-only imports so Dedicated Servers start cleanly.
 */
public final class PartyBrandingNetwork {
    private static final String PROTOCOL = "2";
    public static final int HARD_MAX_CHUNK_BYTES = 28_672;

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "party_branding"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals
    );

    public interface ClientHandler {
        default void flagChanged(boolean national, UUID owner, String hash) {}
        default void entryFlags(FlagPackets.Entry entry) {}
        void onOpenPartyScreen(CompoundTag snapshot, boolean editMode, boolean focusLogo);
        void onPartyActionAck(boolean success, String messageKey, String detail, CompoundTag updatedSnapshot);
        void onUploadResult(UUID sessionId, boolean success, String errorKey, String detail,
                            String newLogoHash, int newLogoRevision, CompoundTag updatedSnapshot);
        void onBrandingMetaBroadcast(UUID nationId, String partyId, String colorHex, String logoHash, int logoRevision);
        void onLogoDownloadChunk(String logoHash, int chunkIndex, int totalChunks, int totalBytes, byte[] data);
    }

    static volatile ClientHandler clientHandler;

    public static void setClientHandler(ClientHandler handler) {
        clientHandler = handler;
    }

    // ==================== BOUNDED UPLOAD SESSION STATE ====================

    private static final class UploadSession {
        final UUID sessionId;
        final UUID ownerId;
        final UUID nationId;
        final String partyId;
        final int totalBytes;
        final int totalChunks;
        final String expectedSha256;
        final long createdAtMs;
        final byte[][] chunks;
        final BitSet receivedMask;
        FlagPackets.Change flag;
        int receivedChunks = 0;
        int accumulatedBytes = 0;

        UploadSession(UUID sessionId, UUID ownerId, UUID nationId, String partyId,
                      int totalBytes, int totalChunks, String expectedSha256) {
            this.sessionId = sessionId;
            this.ownerId = ownerId;
            this.nationId = nationId;
            this.partyId = partyId;
            this.totalBytes = totalBytes;
            this.totalChunks = totalChunks;
            this.expectedSha256 = expectedSha256;
            this.createdAtMs = System.currentTimeMillis();
            this.chunks = new byte[totalChunks][];
            this.receivedMask = new BitSet(totalChunks);
        }
    }

    private static final Map<UUID, UploadSession> ACTIVE_UPLOADS = new ConcurrentHashMap<>();
    private static final Map<UUID, Deque<Long>> DOWNLOAD_RATE_WINDOW = new ConcurrentHashMap<>();

    private PartyBrandingNetwork() {}

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(RequestPartyScreenPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RequestPartyScreenPacket::encode)
                .decoder(RequestPartyScreenPacket::decode)
                .consumerMainThread(RequestPartyScreenPacket::handle)
                .add();
        CHANNEL.messageBuilder(OpenPartyScreenPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenPartyScreenPacket::encode)
                .decoder(OpenPartyScreenPacket::decode)
                .consumerMainThread(OpenPartyScreenPacket::handle)
                .add();
        CHANNEL.messageBuilder(SavePartyIdentityPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SavePartyIdentityPacket::encode)
                .decoder(SavePartyIdentityPacket::decode)
                .consumerMainThread(SavePartyIdentityPacket::handle)
                .add();
        CHANNEL.messageBuilder(AdminPartyLogoActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(AdminPartyLogoActionPacket::encode)
                .decoder(AdminPartyLogoActionPacket::decode)
                .consumerMainThread(AdminPartyLogoActionPacket::handle)
                .add();
        CHANNEL.messageBuilder(PartyActionAckPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PartyActionAckPacket::encode)
                .decoder(PartyActionAckPacket::decode)
                .consumerMainThread(PartyActionAckPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogoUploadBeginPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LogoUploadBeginPacket::encode)
                .decoder(LogoUploadBeginPacket::decode)
                .consumerMainThread(LogoUploadBeginPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogoUploadChunkPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LogoUploadChunkPacket::encode)
                .decoder(LogoUploadChunkPacket::decode)
                .consumerMainThread(LogoUploadChunkPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogoUploadResultPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LogoUploadResultPacket::encode)
                .decoder(LogoUploadResultPacket::decode)
                .consumerMainThread(LogoUploadResultPacket::handle)
                .add();
        CHANNEL.messageBuilder(PartyBrandingMetaPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PartyBrandingMetaPacket::encode)
                .decoder(PartyBrandingMetaPacket::decode)
                .consumerMainThread(PartyBrandingMetaPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogoRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LogoRequestPacket::encode)
                .decoder(LogoRequestPacket::decode)
                .consumerMainThread(LogoRequestPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogoDownloadChunkPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LogoDownloadChunkPacket::encode)
                .decoder(LogoDownloadChunkPacket::decode)
                .consumerMainThread(LogoDownloadChunkPacket::handle)
                .add();
        FlagPackets.register(id);
    }

    public static void clearServerSessions() {
        ACTIVE_UPLOADS.clear();
        DOWNLOAD_RATE_WINDOW.clear();
    }

    public static boolean openPartyScreenOnClient(ServerPlayer viewer, UUID nationId, String partyId,
                                                  boolean editMode, boolean focusLogo) {
        if (viewer == null || viewer.server == null || !CHANNEL.isRemotePresent(viewer.connection.connection)) {
            return false;
        }
        WorldRegistry w = WorldRegistry.get(viewer.server);
        Nation nation = nationId != null ? w.getNationById(nationId).orElse(null) : w.getPlayerNation(viewer.getUUID()).orElse(null);
        if (nation == null) {
            throw new IllegalArgumentException("You must belong to a nation.");
        }
        CompoundTag party = (partyId == null || partyId.isBlank())
                ? w.politics.partyOf(nation.id(), viewer.getUUID())
                : w.politics.partyTag(nation.id(), partyId);
        if (party == null || party.isEmpty() || !party.contains("id")) {
            throw new IllegalArgumentException("Political party not found. Create or select a party first.");
        }
        boolean isAdmin = viewer.hasPermissions(2);
        boolean isLeader = party.hasUUID("leader") && viewer.getUUID().equals(party.getUUID("leader"));
        if (editMode && !isLeader && !isAdmin) {
            throw new IllegalArgumentException("Only the party leader may customize party branding.");
        }
        CompoundTag snap = buildPartySnapshot(viewer, w, nation, party);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new OpenPartyScreenPacket(snap, editMode, focusLogo));
        return true;
    }

    public static void broadcastPartyBrandingUpdate(MinecraftServer server, UUID nationId, CompoundTag party) {
        if (server == null || nationId == null || party == null || party.isEmpty()) return;
        String pid = party.getString("id");
        String col = PartyColorUtil.normalizeOrDefault(party.getString("color"), PartyColorUtil.DEFAULT_PARTY_HEX);
        String hash = party.getString("logoHash");
        int rev = party.getInt("logoRevision");
        PartyBrandingMetaPacket pkt = new PartyBrandingMetaPacket(nationId, pid, col, hash, rev);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (CHANNEL.isRemotePresent(sp.connection.connection)) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
            }
        }
    }

    public static CompoundTag buildPartySnapshot(ServerPlayer viewer, WorldRegistry w, Nation nation, CompoundTag party) {
        CompoundTag tag = new CompoundTag();
        String pid = party.getString("id");
        tag.putUUID("NationId", nation.id());
        tag.putString("NationName", nation.name());
        tag.putString("PartyId", pid);
        tag.putString("Name", party.getString("name"));
        tag.putString("Abbr", party.getString("abbreviation"));
        tag.putString("Ideology", party.getString("ideology"));
        tag.putString("Symbol", party.getString("symbol").isEmpty() ? "STAR" : party.getString("symbol"));
        tag.putString("Color", PartyColorUtil.normalizeOrDefault(party.getString("color"), "#D6B870"));
        tag.putString("Description", party.getString("description"));

        UUID leaderId = party.hasUUID("leader") ? party.getUUID("leader") : null;
        if (leaderId != null) {
            tag.putUUID("LeaderId", leaderId);
            tag.putString("LeaderName", resolveName(viewer.server, leaderId));
        } else {
            tag.putString("LeaderName", "-");
        }

        long foundedMs = party.getLong("founded");
        tag.putLong("FoundedEpochMs", foundedMs);
        String foundedLabel;
        if (party.contains("foundedHistSec")) {
            long hSec = party.getLong("foundedHistSec");
            tag.putLong("FoundedHistSec", hSec);
            foundedLabel = HistoricalCalendar.formatFullDate(hSec);
        } else if (foundedMs > 0L) {
            foundedLabel = java.time.Instant.ofEpochMilli(foundedMs).toString().substring(0, 10);
        } else {
            foundedLabel = "1 January 1936";
        }
        tag.putString("FoundedLabel", foundedLabel);

        CompoundTag membersMap = party.getCompound("members");
        ListTag memberList = new ListTag();
        for (String midKey : membersMap.getAllKeys().stream().sorted().toList()) {
            try {
                UUID mu = UUID.fromString(midKey);
                CompoundTag mRow = new CompoundTag();
                mRow.putUUID("Id", mu);
                mRow.putString("Name", resolveName(viewer.server, mu));
                mRow.putBoolean("IsLeader", mu.equals(leaderId));
                memberList.add(mRow);
            } catch (Exception ignored) {}
        }
        tag.putInt("MemberCount", memberList.size());
        tag.put("Members", memberList);

        ParliamentModels.Parliament parl = w.parliaments.getByNation(nation.id());
        int seats = parl == null ? 0 : parl.partySeats(pid);
        int totalSeats = parl == null ? 0 : parl.totalSeats;
        tag.putBoolean("HasParliament", parl != null);
        tag.putInt("ParliamentSeats", seats);
        tag.putInt("TotalParliamentSeats", totalSeats);

        String rulingId = w.politics.rulingParty(nation.id());
        String status;
        if (parl != null && parl.cabinet.status == ParliamentModels.CabinetStatus.ACTIVE) {
            if (pid.equals(parl.cabinet.rulingPartyId)) {
                status = "GOVERNMENT_PARTY";
            } else if (parl.cabinet.coalitionPartyIds.contains(pid)) {
                status = "COALITION_PARTNER";
            } else if (seats > 0) {
                status = "OPPOSITION";
            } else {
                status = "EXTRAPARLIAMENTARY";
            }
        } else if (pid.equals(rulingId)) {
            status = "GOVERNMENT_PARTY";
        } else if (seats > 0) {
            status = "OPPOSITION";
        } else {
            status = "EXTRAPARLIAMENTARY";
        }
        tag.putString("PoliticalStatus", status);

        String logoHash = party.getString("logoHash");
        tag.putString("LogoHash", logoHash);
        tag.putInt("LogoRevision", party.getInt("logoRevision"));
        tag.putInt("LogoBytes", party.getInt("logoBytes"));
        tag.putLong("LogoUpdatedAt", party.getLong("logoUpdatedAt"));
        if (party.hasUUID("logoUploadedBy")) {
            tag.putUUID("LogoUploadedBy", party.getUUID("logoUploadedBy"));
            tag.putString("LogoUploaderName", resolveName(viewer.server, party.getUUID("logoUploadedBy")));
        }
        String prevHash = party.getString("prevLogoHash");
        tag.putBoolean("HasPrevLogo", !prevHash.isEmpty() && PartyLogoStorage.logoExists(viewer.server, prevHash));

        boolean isAdmin = viewer.hasPermissions(2);
        boolean isLeader = viewer.getUUID().equals(leaderId);
        boolean isMember = membersMap.contains(viewer.getUUID().toString());
        CompoundTag viewerParty = w.politics.partyOf(nation.id(), viewer.getUUID());
        tag.putBoolean("CanEdit", isLeader || isAdmin);
        tag.putBoolean("IsLeader", isLeader);
        tag.putBoolean("IsAdmin", isAdmin);
        tag.putBoolean("IsMember", isMember);
        tag.putBoolean("IsCitizenOfNation", w.isPlayerCitizenOfNation(viewer.getUUID(), nation.id()));
        tag.putBoolean("ViewerHasParty", viewerParty != null && !viewerParty.isEmpty());
        tag.putBoolean("ElectionActive", w.politics.electionActive(nation.id()));

        tag.putBoolean("ConfigAllowLogos", PoliticsConfig.customLogosEnabled());
        tag.putBoolean("ConfigAllowColors", PoliticsConfig.customColorsEnabled());
        tag.putInt("ConfigMaxBytes", PoliticsConfig.maxLogoUploadBytes());
        tag.putInt("ConfigMaxW", PoliticsConfig.maxSourceImageWidth());
        tag.putInt("ConfigMaxH", PoliticsConfig.maxSourceImageHeight());
        tag.putInt("ConfigNormSize", PoliticsConfig.normalizedLogoSize());
        tag.putInt("ConfigChunkBytes", PoliticsConfig.logoChunkBytes());
        tag.putBoolean("ConfigAllowPng", PoliticsConfig.allowLogoPng());
        tag.putBoolean("ConfigAllowJpeg", PoliticsConfig.allowLogoJpeg());
        tag.putBoolean("ConfigLiveColorPreview", PoliticsConfig.enableLiveColorPreview());
        return tag;
    }

    private static String resolveName(MinecraftServer server, UUID id) {
        if (id == null) return "-";
        if (server != null) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null) return online.getGameProfile().getName();
            var cache = server.getProfileCache();
            if (cache != null) {
                Optional<GameProfile> opt = cache.get(id);
                if (opt.isPresent()) return opt.get().getName();
            }
        }
        return id.toString().substring(0, 8);
    }

    // ==================== PACKET DEFINITIONS ====================

    public record RequestPartyScreenPacket(UUID nationId, String partyId, boolean editMode, boolean focusLogo) {
        public static void encode(RequestPartyScreenPacket p, FriendlyByteBuf b) {
            b.writeBoolean(p.nationId != null);
            if (p.nationId != null) b.writeUUID(p.nationId);
            b.writeUtf(p.partyId == null ? "" : p.partyId, 64);
            b.writeBoolean(p.editMode);
            b.writeBoolean(p.focusLogo);
        }

        public static RequestPartyScreenPacket decode(FriendlyByteBuf b) {
            UUID nat = b.readBoolean() ? b.readUUID() : null;
            return new RequestPartyScreenPacket(nat, b.readUtf(64), b.readBoolean(), b.readBoolean());
        }

        public static void handle(RequestPartyScreenPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sp = ctx.get().getSender();
            if (sp == null) return;
            try {
                openPartyScreenOnClient(sp, pkt.nationId, pkt.partyId, pkt.editMode, pkt.focusLogo);
            } catch (IllegalArgumentException | RuleViolation ex) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new PartyActionAckPacket(false, "hn.party.err.generic", ex.getMessage(), new CompoundTag()));
            }
        }
    }

    public record OpenPartyScreenPacket(CompoundTag snapshot, boolean editMode, boolean focusLogo) {
        public static void encode(OpenPartyScreenPacket p, FriendlyByteBuf b) {
            b.writeNbt(p.snapshot);
            b.writeBoolean(p.editMode);
            b.writeBoolean(p.focusLogo);
        }

        public static OpenPartyScreenPacket decode(FriendlyByteBuf b) {
            CompoundTag t = b.readNbt();
            return new OpenPartyScreenPacket(t == null ? new CompoundTag() : t, b.readBoolean(), b.readBoolean());
        }

        public static void handle(OpenPartyScreenPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ClientHandler h = clientHandler;
            if (h != null) h.onOpenPartyScreen(pkt.snapshot, pkt.editMode, pkt.focusLogo);
        }
    }

    public record SavePartyIdentityPacket(
            UUID nationId,
            String partyId,
            String name,
            String abbr,
            String ideology,
            String colorHex,
            String description,
            boolean removeLogo
    ) {
        public static void encode(SavePartyIdentityPacket p, FriendlyByteBuf b) {
            b.writeUUID(p.nationId);
            b.writeUtf(p.partyId == null ? "" : p.partyId, 64);
            b.writeUtf(p.name == null ? "" : p.name, 64);
            b.writeUtf(p.abbr == null ? "" : p.abbr, 16);
            b.writeUtf(p.ideology == null ? "" : p.ideology, 32);
            b.writeUtf(p.colorHex == null ? "" : p.colorHex, 16);
            b.writeUtf(p.description == null ? "" : p.description, 160);
            b.writeBoolean(p.removeLogo);
        }

        public static SavePartyIdentityPacket decode(FriendlyByteBuf b) {
            return new SavePartyIdentityPacket(
                    b.readUUID(),
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readUtf(16),
                    b.readUtf(32),
                    b.readUtf(16),
                    b.readUtf(160),
                    b.readBoolean()
            );
        }

        public static void handle(SavePartyIdentityPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sp = ctx.get().getSender();
            if (sp == null || sp.server == null || dev.zeorez.historicalnations.property.Justice.refuse(sp)) return;
            WorldRegistry w = WorldRegistry.get(sp.server);
            try {
                Nation nation = w.getNationById(pkt.nationId).orElse(null);
                if (nation == null) throw new IllegalArgumentException("Nation not found.");
                boolean isAdmin = sp.hasPermissions(2);
                CompoundTag updated = w.politics.updatePartyIdentity(
                        nation, sp.getUUID(), isAdmin, pkt.partyId,
                        pkt.name, pkt.abbr, pkt.ideology, pkt.colorHex, pkt.description);
                if (pkt.removeLogo) {
                    updated = w.politics.removePartyLogo(
                            sp.server, nation, sp.getUUID(), sp.getGameProfile().getName(),
                            isAdmin, false, pkt.partyId, "Removed by party customization");
                }
                broadcastPartyBrandingUpdate(sp.server, nation.id(), updated);
                CompoundTag snap = buildPartySnapshot(sp, w, nation, updated);
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new PartyActionAckPacket(true, "hn.party.saved", "", snap));
            } catch (Exception ex) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new PartyActionAckPacket(false, "hn.party.err.generic",
                                ex.getMessage() == null ? "Failed to save party customization." : ex.getMessage(),
                                new CompoundTag()));
            }
        }
    }

    public record AdminPartyLogoActionPacket(UUID nationId, String partyId, String action, String reason) {
        public static void encode(AdminPartyLogoActionPacket p, FriendlyByteBuf b) {
            b.writeUUID(p.nationId);
            b.writeUtf(p.partyId == null ? "" : p.partyId, 64);
            b.writeUtf(p.action == null ? "" : p.action, 24);
            b.writeUtf(p.reason == null ? "" : p.reason, 160);
        }

        public static AdminPartyLogoActionPacket decode(FriendlyByteBuf b) {
            return new AdminPartyLogoActionPacket(b.readUUID(), b.readUtf(64), b.readUtf(24), b.readUtf(160));
        }

        public static void handle(AdminPartyLogoActionPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sp = ctx.get().getSender();
            if (sp == null || sp.server == null) return;
            if (!sp.hasPermissions(2)) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new PartyActionAckPacket(false, "hn.party.err.unauthorized", "Administrator permissions required.", new CompoundTag()));
                return;
            }
            WorldRegistry w = WorldRegistry.get(sp.server);
            try {
                if ("PURGE".equalsIgnoreCase(pkt.action)) {
                    var res = PartyLogoStorage.garbageCollectUnreferenced(sp.server, w);
                    PartyLogoStorage.recordAudit(sp.server, "ADMIN_PURGE", sp.getUUID(), sp.getGameProfile().getName(),
                            pkt.nationId, "", "", "", "", (int) res.freedBytes(),
                            "Purged " + res.deletedFiles() + " unreferenced files");
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                            new PartyActionAckPacket(true, "hn.party.admin.purged",
                                    res.deletedFiles() + " files (" + (res.freedBytes() / 1024) + " KB)", new CompoundTag()));
                    return;
                }
                Nation nation = w.getNationById(pkt.nationId).orElse(null);
                if (nation == null) throw new IllegalArgumentException("Nation not found.");
                CompoundTag updated;
                String msgKey;
                if ("REMOVE".equalsIgnoreCase(pkt.action)) {
                    updated = w.politics.removePartyLogo(
                            sp.server, nation, sp.getUUID(), sp.getGameProfile().getName(),
                            true, true, pkt.partyId, pkt.reason.isEmpty() ? "Administrative moderation" : pkt.reason);
                    msgKey = "hn.party.admin.removed";
                } else if ("RESTORE".equalsIgnoreCase(pkt.action)) {
                    updated = w.politics.adminRestorePartyLogo(
                            sp.server, nation, sp.getUUID(), sp.getGameProfile().getName(), pkt.partyId);
                    msgKey = "hn.party.admin.restored";
                } else {
                    throw new IllegalArgumentException("Unknown admin action: " + pkt.action);
                }
                broadcastPartyBrandingUpdate(sp.server, nation.id(), updated);
                CompoundTag snap = buildPartySnapshot(sp, w, nation, updated);
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new PartyActionAckPacket(true, msgKey, "", snap));
            } catch (Exception ex) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new PartyActionAckPacket(false, "hn.party.err.generic",
                                ex.getMessage() == null ? "Moderation action failed." : ex.getMessage(), new CompoundTag()));
            }
        }
    }

    public record PartyActionAckPacket(boolean success, String messageKey, String detail, CompoundTag updatedSnapshot) {
        public static void encode(PartyActionAckPacket p, FriendlyByteBuf b) {
            b.writeBoolean(p.success);
            b.writeUtf(p.messageKey == null ? "" : p.messageKey, 64);
            b.writeUtf(p.detail == null ? "" : p.detail, 240);
            b.writeNbt(p.updatedSnapshot);
        }

        public static PartyActionAckPacket decode(FriendlyByteBuf b) {
            boolean ok = b.readBoolean();
            String k = b.readUtf(64);
            String d = b.readUtf(240);
            CompoundTag s = b.readNbt();
            return new PartyActionAckPacket(ok, k, d, s == null ? new CompoundTag() : s);
        }

        public static void handle(PartyActionAckPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ClientHandler h = clientHandler;
            if (h != null) h.onPartyActionAck(pkt.success, pkt.messageKey, pkt.detail, pkt.updatedSnapshot);
        }
    }

    public record LogoUploadBeginPacket(
            UUID sessionId,
            UUID nationId,
            String partyId,
            int totalBytes,
            int totalChunks,
            String expectedSha256
    ) {
        public static void encode(LogoUploadBeginPacket p, FriendlyByteBuf b) {
            b.writeUUID(p.sessionId);
            b.writeUUID(p.nationId);
            b.writeUtf(p.partyId == null ? "" : p.partyId, 64);
            b.writeVarInt(p.totalBytes);
            b.writeVarInt(p.totalChunks);
            b.writeUtf(p.expectedSha256 == null ? "" : p.expectedSha256, 64);
        }

        public static LogoUploadBeginPacket decode(FriendlyByteBuf b) {
            return new LogoUploadBeginPacket(
                    b.readUUID(),
                    b.readUUID(),
                    b.readUtf(64),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readUtf(64)
            );
        }

        public static void handle(LogoUploadBeginPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sp = ctx.get().getSender();
            if (sp == null || sp.server == null || dev.zeorez.historicalnations.property.Justice.refuse(sp)) return;
            begin(sp, pkt, null);
        }

        static void begin(ServerPlayer sp, LogoUploadBeginPacket pkt, FlagPackets.Change flag) {
            pruneExpiredUploads();

            WorldRegistry w = WorldRegistry.get(sp.server);
            boolean isAdmin = sp.hasPermissions(2);
            try {
                if (flag == null && !PoliticsConfig.customLogosEnabled() && !isAdmin) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.disabled", "Custom party logos are disabled.");
                    return;
                }
                String pid;
                if (flag != null) {
                    if (!w.canEditFlag(sp.getUUID(), pkt.nationId, flag.national())) {
                        sendUploadError(sp, pkt.sessionId, "hn.flag.denied", "");
                        return;
                    }
                    pid = (flag.national() ? "nation/" : "town/") + pkt.nationId;
                } else {
                    Nation nation = w.getNationById(pkt.nationId).orElseThrow(() -> new IllegalArgumentException("Nation not found."));
                    pid = w.politics.requireEditableParty(nation, sp.getUUID(), isAdmin, pkt.partyId).getString("id");
                }

                int waitSec = PartyLogoStorage.remainingUploadCooldownSeconds(sp.getUUID(), pid, isAdmin);
                if (waitSec > 0) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.cooldown", waitSec + "s");
                    return;
                }

                // Prevent concurrent uploads from the same player or exceeding server concurrency cap
                for (UploadSession existing : ACTIVE_UPLOADS.values()) {
                    if (existing.ownerId.equals(sp.getUUID())) {
                        sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.busy", "An upload is already in progress.");
                        return;
                    }
                }
                if (ACTIVE_UPLOADS.size() >= PoliticsConfig.maxConcurrentLogoUploads()) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.busy", "Server upload queue is full; try again shortly.");
                    return;
                }

                int maxBytes = PoliticsConfig.maxLogoUploadBytes();
                if (pkt.totalBytes <= 0 || pkt.totalBytes > maxBytes) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.too_large",
                            pkt.totalBytes + " / " + maxBytes + " bytes");
                    return;
                }
                int chunkMax = PoliticsConfig.logoChunkBytes();
                int expectedChunks = (pkt.totalBytes + chunkMax - 1) / chunkMax;
                if (pkt.totalChunks <= 0 || pkt.totalChunks > 512 || pkt.totalChunks != expectedChunks) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.malformed", "Invalid chunk count.");
                    return;
                }
                if (!PartyLogoImageProcessor.isValidSha256Hex(pkt.expectedSha256)) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.malformed", "Invalid SHA-256 digest.");
                    return;
                }

                UploadSession session = new UploadSession(
                        pkt.sessionId, sp.getUUID(), pkt.nationId, pid,
                        pkt.totalBytes, pkt.totalChunks, pkt.expectedSha256);
                session.flag = flag;
                if (ACTIVE_UPLOADS.putIfAbsent(pkt.sessionId, session) != null)
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.busy", "");
            } catch (Exception ex) {
                sendUploadError(sp, pkt.sessionId, "hn.party.err.unauthorized",
                        ex.getMessage() == null ? "Unauthorized logo upload." : ex.getMessage());
            }
        }
    }

    /** Both editors send their payload through the same bounded chunk protocol. */
    public static void sendUploadChunks(UUID session, byte[] payload, int chunkSize) {
        for (int offset=0, index=0; offset<payload.length; offset+=chunkSize, index++) {
            byte[] part=Arrays.copyOfRange(payload,offset,Math.min(payload.length,offset+chunkSize));
            CHANNEL.sendToServer(new LogoUploadChunkPacket(session,index,part));
        }
    }

    public record LogoUploadChunkPacket(UUID sessionId, int chunkIndex, byte[] chunkData) {
        public static void encode(LogoUploadChunkPacket p, FriendlyByteBuf b) {
            b.writeUUID(p.sessionId);
            b.writeVarInt(p.chunkIndex);
            b.writeByteArray(p.chunkData);
        }

        public static LogoUploadChunkPacket decode(FriendlyByteBuf b) {
            UUID sid = b.readUUID();
            int idx = b.readVarInt();
            byte[] arr = b.readByteArray(HARD_MAX_CHUNK_BYTES);
            return new LogoUploadChunkPacket(sid, idx, arr);
        }

        public static void handle(LogoUploadChunkPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sp = ctx.get().getSender();
            if (sp == null || sp.server == null) return;
            pruneExpiredUploads();

            UploadSession session = ACTIVE_UPLOADS.get(pkt.sessionId);
            if (session == null || !session.ownerId.equals(sp.getUUID())) {
                sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.timeout", "Upload session expired or unknown.");
                return;
            }

            int chunkMax = PoliticsConfig.logoChunkBytes();
            if (pkt.chunkIndex < 0 || pkt.chunkIndex >= session.totalChunks
                    || pkt.chunkData == null || pkt.chunkData.length == 0 || pkt.chunkData.length > chunkMax) {
                ACTIVE_UPLOADS.remove(pkt.sessionId);
                sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.malformed", "Invalid upload chunk bounds.");
                return;
            }
            if (session.receivedMask.get(pkt.chunkIndex)) {
                ACTIVE_UPLOADS.remove(pkt.sessionId);
                sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.malformed", "Duplicate upload chunk rejected.");
                return;
            }
            if (session.accumulatedBytes + pkt.chunkData.length > session.totalBytes) {
                ACTIVE_UPLOADS.remove(pkt.sessionId);
                sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.too_large", "Transfer exceeded declared byte length.");
                return;
            }

            session.chunks[pkt.chunkIndex] = pkt.chunkData;
            session.receivedMask.set(pkt.chunkIndex);
            session.receivedChunks++;
            session.accumulatedBytes += pkt.chunkData.length;

            if (session.receivedChunks < session.totalChunks) {
                return;
            }

            // Complete transfer arrived -> remove session first, then verify & normalize independently on server!
            ACTIVE_UPLOADS.remove(pkt.sessionId);
            if (session.accumulatedBytes != session.totalBytes) {
                sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.malformed", "Incomplete byte count.");
                return;
            }

            ByteArrayOutputStream assembled = new ByteArrayOutputStream(session.totalBytes);
            for (byte[] part : session.chunks) {
                if (part == null) {
                    sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.malformed", "Missing upload chunk.");
                    return;
                }
                assembled.writeBytes(part);
            }
            byte[] rawBytes = assembled.toByteArray();

            String actualSha = PartyLogoImageProcessor.sha256Hex(rawBytes);
            if (!session.expectedSha256.equals(actualSha)) {
                sendUploadError(sp, pkt.sessionId, "hn.party.logo.err.checksum", "SHA-256 content verification failed.");
                return;
            }

            WorldRegistry w = WorldRegistry.get(sp.server);
            boolean isAdmin = sp.hasPermissions(2);
            try {
                if (session.flag != null) {
                    if (!w.canEditFlag(sp.getUUID(), session.nationId, session.flag.national())) {
                        sendUploadError(sp, pkt.sessionId, "hn.flag.denied", "");
                        return;
                    }
                    var source = PartyLogoImageProcessor.validateAndDecodeSource(rawBytes);
                    var image = PartyLogoImageProcessor.renderFlag(source, session.flag.crop(), PoliticsConfig.normalizedLogoSize());
                    PartyLogoStorage.storeNormalizedPng(sp.server, image.sha256Hex(), image.pngBytes());
                    FlagPackets.update(sp, session.flag, image.sha256Hex());
                    PartyLogoStorage.markUploadCompleted(sp.getUUID(), session.partyId);
                    return;
                }
                Nation nation = w.getNationById(session.nationId).orElse(null);
                if (nation == null) throw new IllegalArgumentException("Nation not found.");

                // Re-verify authorization immediately before applying (prevents race with leader transfer)
                w.politics.requireEditableParty(nation, sp.getUUID(), isAdmin, session.partyId);

                // Server-side independent header check, full decode, metadata strip & 256x256 RGBA PNG re-encode!
                PartyLogoImageProcessor.NormalizedLogo norm = PartyLogoImageProcessor.validateAndNormalize(
                        rawBytes, PartyLogoImageProcessor.CropParams.DEFAULT_FIT);

                int storedBytes = PartyLogoStorage.storeNormalizedPng(sp.server, norm.sha256Hex(), norm.pngBytes());
                CompoundTag updated = w.politics.applyPartyLogo(
                        sp.server, nation, sp.getUUID(), sp.getGameProfile().getName(),
                        isAdmin, session.partyId, norm.sha256Hex(), storedBytes);
                PartyLogoStorage.markUploadCompleted(sp.getUUID(), session.partyId);

                broadcastPartyBrandingUpdate(sp.server, nation.id(), updated);
                CompoundTag snap = buildPartySnapshot(sp, w, nation, updated);
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new LogoUploadResultPacket(pkt.sessionId, true, "", "",
                                norm.sha256Hex(), updated.getInt("logoRevision"), snap));
            } catch (PartyLogoImageProcessor.LogoValidationException lve) {
                sendUploadError(sp, pkt.sessionId, lve.reason().translationKey(), lve.detail());
            } catch (Exception ex) {
                sendUploadError(sp, pkt.sessionId, "hn.party.err.generic",
                        ex.getMessage() == null ? "Logo upload rejected." : ex.getMessage());
            }
        }
    }

    static void sendUploadError(ServerPlayer sp, UUID sessionId, String errorKey, String detail) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                new LogoUploadResultPacket(sessionId, false, errorKey, detail == null ? "" : detail, "", 0, new CompoundTag()));
    }

    private static void pruneExpiredUploads() {
        long now = System.currentTimeMillis();
        long timeoutMs = PoliticsConfig.logoUploadTimeoutSeconds() * 1000L;
        ACTIVE_UPLOADS.entrySet().removeIf(e -> now - e.getValue().createdAtMs > timeoutMs);
    }

    public record LogoUploadResultPacket(
            UUID sessionId,
            boolean success,
            String errorKey,
            String detail,
            String newLogoHash,
            int newLogoRevision,
            CompoundTag updatedSnapshot
    ) {
        public static void encode(LogoUploadResultPacket p, FriendlyByteBuf b) {
            b.writeUUID(p.sessionId);
            b.writeBoolean(p.success);
            b.writeUtf(p.errorKey == null ? "" : p.errorKey, 64);
            b.writeUtf(p.detail == null ? "" : p.detail, 200);
            b.writeUtf(p.newLogoHash == null ? "" : p.newLogoHash, 64);
            b.writeVarInt(p.newLogoRevision);
            b.writeNbt(p.updatedSnapshot);
        }

        public static LogoUploadResultPacket decode(FriendlyByteBuf b) {
            UUID sid = b.readUUID();
            boolean ok = b.readBoolean();
            String err = b.readUtf(64);
            String det = b.readUtf(200);
            String hash = b.readUtf(64);
            int rev = b.readVarInt();
            CompoundTag snap = b.readNbt();
            return new LogoUploadResultPacket(sid, ok, err, det, hash, rev, snap == null ? new CompoundTag() : snap);
        }

        public static void handle(LogoUploadResultPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ClientHandler h = clientHandler;
            if (h != null) {
                h.onUploadResult(pkt.sessionId, pkt.success, pkt.errorKey, pkt.detail,
                        pkt.newLogoHash, pkt.newLogoRevision, pkt.updatedSnapshot);
            }
        }
    }

    public record PartyBrandingMetaPacket(
            UUID nationId,
            String partyId,
            String colorHex,
            String logoHash,
            int logoRevision
    ) {
        public static void encode(PartyBrandingMetaPacket p, FriendlyByteBuf b) {
            b.writeUUID(p.nationId);
            b.writeUtf(p.partyId == null ? "" : p.partyId, 64);
            b.writeUtf(p.colorHex == null ? "" : p.colorHex, 16);
            b.writeUtf(p.logoHash == null ? "" : p.logoHash, 64);
            b.writeVarInt(p.logoRevision);
        }

        public static PartyBrandingMetaPacket decode(FriendlyByteBuf b) {
            return new PartyBrandingMetaPacket(
                    b.readUUID(),
                    b.readUtf(64),
                    b.readUtf(16),
                    b.readUtf(64),
                    b.readVarInt()
            );
        }

        public static void handle(PartyBrandingMetaPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ClientHandler h = clientHandler;
            if (h != null) {
                h.onBrandingMetaBroadcast(pkt.nationId, pkt.partyId, pkt.colorHex, pkt.logoHash, pkt.logoRevision);
            }
        }
    }

    public record LogoRequestPacket(String logoHash) {
        public static void encode(LogoRequestPacket p, FriendlyByteBuf b) {
            b.writeUtf(p.logoHash == null ? "" : p.logoHash, 64);
        }

        public static LogoRequestPacket decode(FriendlyByteBuf b) {
            return new LogoRequestPacket(b.readUtf(64));
        }

        public static void handle(LogoRequestPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sp = ctx.get().getSender();
            if (sp == null || sp.server == null) return;
            if (!PartyLogoImageProcessor.isValidSha256Hex(pkt.logoHash)) return;
            if (!allowDownloadRequest(sp.getUUID())) return;

            byte[] png = PartyLogoStorage.readLogoBytes(sp.server, pkt.logoHash);
            if (png == null || png.length == 0) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new LogoDownloadChunkPacket(pkt.logoHash, 0, 0, 0, new byte[0]));
                return;
            }

            int chunkMax = PoliticsConfig.logoChunkBytes();
            int totalChunks = (png.length + chunkMax - 1) / chunkMax;
            for (int i = 0; i < totalChunks; i++) {
                int start = i * chunkMax;
                int len = Math.min(chunkMax, png.length - start);
                byte[] slice = Arrays.copyOfRange(png, start, start + len);
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                        new LogoDownloadChunkPacket(pkt.logoHash, i, totalChunks, png.length, slice));
            }
        }
    }

    private static boolean allowDownloadRequest(UUID playerId) {
        long now = System.currentTimeMillis();
        Deque<Long> q = DOWNLOAD_RATE_WINDOW.computeIfAbsent(playerId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() > 5_000L) {
                q.pollFirst();
            }
            if (q.size() >= 64) return false;
            q.addLast(now);
            return true;
        }
    }

    public record LogoDownloadChunkPacket(
            String logoHash,
            int chunkIndex,
            int totalChunks,
            int totalBytes,
            byte[] data
    ) {
        public static void encode(LogoDownloadChunkPacket p, FriendlyByteBuf b) {
            b.writeUtf(p.logoHash == null ? "" : p.logoHash, 64);
            b.writeVarInt(p.chunkIndex);
            b.writeVarInt(p.totalChunks);
            b.writeVarInt(p.totalBytes);
            b.writeByteArray(p.data == null ? new byte[0] : p.data);
        }

        public static LogoDownloadChunkPacket decode(FriendlyByteBuf b) {
            return new LogoDownloadChunkPacket(
                    b.readUtf(64),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readByteArray(HARD_MAX_CHUNK_BYTES)
            );
        }

        public static void handle(LogoDownloadChunkPacket pkt, Supplier<NetworkEvent.Context> ctx) {
            ClientHandler h = clientHandler;
            if (h != null) {
                h.onLogoDownloadChunk(pkt.logoHash, pkt.chunkIndex, pkt.totalChunks, pkt.totalBytes, pkt.data);
            }
        }
    }
}
