package dev.zeorez.historicalnations.client;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork.ActionKind;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork.ActionPacket;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork.SnapshotPacket;
import dev.zeorez.historicalnations.party.PartyBrandingNetwork;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

/**
 * 8-tab NATIONAL PARLIAMENT GUI with Interactive Semicircular Seat Chart (cached geometry + skin tooltips)
 * and integrated Live Legislative Voting view.
 *
 * Dark anthracite & gold Hearts of Steel theme; responsive from 480x270 up to 4K.
 */
public final class ParliamentScreen extends Screen {
    private static final int BG = 0xFF14191D;
    private static final int CARD = 0xFF1C2328;
    private static final int HEADER_BG = 0xFF232C32;
    private static final int BORDER = 0xFF3E4B52;
    private static final int GOLD = 0xFFD8B979;
    private static final int CREAM = 0xFFEAE5D9;
    private static final int MUTED = 0xFF96A3AA;
    private static final int GREEN = 0xFF5EC47D;
    private static final int RED = 0xFFE06C62;
    private static final int AMBER = 0xFFE5B869;

    private static final String[] TAB_KEYS = {
            "hn.parliament.tab.overview",
            "hn.parliament.tab.members",
            "hn.parliament.tab.parties",
            "hn.parliament.tab.government",
            "hn.parliament.tab.legislation",
            "hn.parliament.tab.constitution",
            "hn.parliament.tab.referendums",
            "hn.parliament.tab.history"
    };

    private record SeatPoint(int seatIndex, float x, float y, int radius) {}

    private CompoundTag snapshot;
    private int activeTab = 0;
    private UUID focusBillId = null;
    private String partyFilterId = "";
    private int scrollOffset = 0;

    // Cached semicircular geometry (recomputed ONLY when screen size or seat count changes!)
    private final List<SeatPoint> cachedSeats = new ArrayList<>();
    private int cachedGeomW = -1, cachedGeomH = -1, cachedGeomSeats = -1;
    private boolean cachedGeomVoteMode = false;

    private final Map<UUID, ResourceLocation> skins = new HashMap<>();

    public ParliamentScreen(CompoundTag snapshot) {
        super(Component.translatable("hn.parliament.title"));
        applySnapshot(snapshot, true);
    }

    public static void handleSnapshot(SnapshotPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (pkt == null || pkt.data() == null || mc.player == null) return;
        boolean refresh = pkt.data().contains("OpenRequested") && !pkt.data().getBoolean("OpenRequested");
        if (mc.screen instanceof ParliamentScreen open) {
            if (refresh && !java.util.Objects.equals(open.nationId(), pkt.data().hasUUID("NationId")
                    ? pkt.data().getUUID("NationId") : null)) return;
            open.applySnapshot(pkt.data(), false);
        } else if (!refresh) {
            mc.setScreen(new ParliamentScreen(pkt.data()));
        }
    }

    public int currentTab() { return activeTab; }
    public UUID nationId() { return snapshot != null && snapshot.hasUUID("NationId") ? snapshot.getUUID("NationId") : null; }
    public UUID focusBillId() { return focusBillId; }
    public int cachedSeatCount() { return cachedSeats.size(); }

    private void applySnapshot(CompoundTag data, boolean initial) {
        this.snapshot = data;
        if (initial || data.getBoolean("OpenRequested") || data.hasUUID("FocusBillId")) {
            if (data.getBoolean("OpenRequested")) scrollOffset = 0;
            this.activeTab = Math.max(0, Math.min(TAB_KEYS.length - 1, data.getInt("InitialTab")));
            this.focusBillId = data.hasUUID("FocusBillId") ? data.getUUID("FocusBillId") : null;
        }
        preloadSeatSkins();
        cachedGeomSeats = -1; // Force geometry recalc on seat change
        if (!initial && minecraft != null) {
            rebuildWidgets();
        }
    }

    private void preloadSeatSkins() {
        if (snapshot == null || !snapshot.contains("Seats", Tag.TAG_LIST)) return;
        ListTag seats = snapshot.getList("Seats", Tag.TAG_COMPOUND);
        for (Tag t : seats) {
            CompoundTag s = (CompoundTag) t;
            if (!s.getBoolean("Vacant") && s.hasUUID("Holder")) {
                loadSkin(s.getUUID("Holder"), s.getString("Name"));
            }
        }
    }

    private void loadSkin(UUID id, String name) {
        if (skins.containsKey(id) || minecraft == null) return;
        var info = minecraft.getConnection() == null ? null : minecraft.getConnection().getPlayerInfo(id);
        skins.put(id, info == null ? DefaultPlayerSkin.getDefaultSkin(id) : info.getSkinLocation());
        if (info == null) {
            GameProfile profile = new GameProfile(id, name);
            java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> minecraft.getMinecraftSessionService().fillProfileProperties(profile, true), Util.backgroundExecutor())
                    .thenAcceptAsync(filled -> {
                        if (filled != null && minecraft.screen == this) {
                            minecraft.getSkinManager().registerSkins(filled, (type, loc, tex) -> {
                                if (type == MinecraftProfileTexture.Type.SKIN) skins.put(id, loc);
                            }, true);
                        }
                    }, minecraft).exceptionally(err -> null);
        }
    }

    private int panelW() { return Math.min(width - 12, 620); }
    private int panelH() { return Math.min(height - 12, 340); }
    private int px() { return (width - panelW()) / 2; }
    private int py() { return (height - panelH()) / 2; }

    @Override
    protected void init() {
        super.init();
        int x = px(), y = py(), w = panelW(), h = panelH();

        // Top close & refresh buttons
        addRenderableWidget(Button.builder(Component.literal("✕"), b -> onClose())
                .bounds(x + w - 22, y + 4, 18, 16).build());
        addRenderableWidget(Button.builder(Component.literal("↻"), b -> sendAction(ActionKind.REFRESH, focusBillId, String.valueOf(activeTab), ""))
                .bounds(x + w - 42, y + 4, 18, 16).build());

        // 8 Tab buttons (2 compact rows if narrow screen, 1 row if wide)
        int tabTop = y + 24;
        boolean twoRows = w < 520;
        int perRow = twoRows ? 4 : 8;
        int tabW = (w - 12 - (perRow - 1) * 2) / perRow;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            final int idx = i;
            int row = twoRows ? (i / 4) : 0;
            int col = twoRows ? (i % 4) : i;
            int bx = x + 6 + col * (tabW + 2);
            int by = tabTop + row * 18;
            String label = Component.translatable(TAB_KEYS[i]).getString();
            if (idx == activeTab) label = "[" + label + "]";
            addRenderableWidget(Button.builder(Component.literal(label), b -> {
                activeTab = idx;
                if (idx != 4) focusBillId = null;
                scrollOffset = 0;
                rebuildWidgets();
            }).bounds(bx, by, tabW, 16).build());
        }

        if (snapshot == null || !snapshot.getBoolean("HasParliament")) return;

        int contentTop = tabTop + (twoRows ? 40 : 22);
        int contentBottom = y + h - 18;

        // Tab-specific interactive widgets
        if (activeTab == 0) {
            // Overview session control + clear filter
            if (snapshot.getBoolean("CanPreside")) {
                boolean active = snapshot.getBoolean("SessionActive");
                addRenderableWidget(Button.builder(
                        Component.translatable(active ? "hn.parliament.btn.close_session" : "hn.parliament.btn.open_session"),
                        b -> sendAction(active ? ActionKind.CLOSE_SESSION : ActionKind.OPEN_SESSION, null, "", "")
                ).bounds(x + w - 126, contentBottom - 20, 118, 16).build());
            }
            if (!partyFilterId.isEmpty()) {
                addRenderableWidget(Button.builder(Component.literal("Clear Filter"), b -> {
                    partyFilterId = "";
                    rebuildWidgets();
                }).bounds(x + 8, contentBottom - 20, 82, 16).build());
            }
        } else if (activeTab == 3) {
            // Government Tab: Confidence / No-Confidence / Coalition approval buttons
            CompoundTag cab = snapshot.getCompound("Cabinet");
            int btnY = contentBottom - 20;
            if (cab.contains("ConfVote", Tag.TAG_COMPOUND) && snapshot.getBoolean("IsMember")) {
                CompoundTag cv = cab.getCompound("ConfVote");
                if (!cv.getBoolean("ViewerVoted")) {
                    addRenderableWidget(Button.builder(Component.literal("CONF: YES"), b -> sendAction(ActionKind.CONFIDENCE_VOTE, null, "YES", ""))
                            .bounds(x + 8, btnY, 72, 16).build());
                    addRenderableWidget(Button.builder(Component.literal("CONF: NO"), b -> sendAction(ActionKind.CONFIDENCE_VOTE, null, "NO", ""))
                            .bounds(x + 84, btnY, 68, 16).build());
                    addRenderableWidget(Button.builder(Component.literal("ABSTAIN"), b -> sendAction(ActionKind.CONFIDENCE_VOTE, null, "ABSTAIN", ""))
                            .bounds(x + 156, btnY, 68, 16).build());
                }
            } else if (cab.contains("NoConfVote", Tag.TAG_COMPOUND) && snapshot.getBoolean("IsMember")) {
                CompoundTag ncv = cab.getCompound("NoConfVote");
                if (!ncv.getBoolean("ViewerVoted")) {
                    addRenderableWidget(Button.builder(Component.literal("NO-CONF: YES"), b -> sendAction(ActionKind.NO_CONFIDENCE_VOTE, null, "YES", ""))
                            .bounds(x + 8, btnY, 84, 16).build());
                    addRenderableWidget(Button.builder(Component.literal("NO-CONF: NO"), b -> sendAction(ActionKind.NO_CONFIDENCE_VOTE, null, "NO", ""))
                            .bounds(x + 96, btnY, 80, 16).build());
                    addRenderableWidget(Button.builder(Component.literal("ABSTAIN"), b -> sendAction(ActionKind.NO_CONFIDENCE_VOTE, null, "ABSTAIN", ""))
                            .bounds(x + 180, btnY, 64, 16).build());
                }
            } else if ("ACTIVE".equals(cab.getString("Status")) && snapshot.getBoolean("IsMember")
                    && !"PRESIDENTIAL_REPUBLIC".equals(snapshot.getString("GovType"))) {
                addRenderableWidget(Button.builder(Component.translatable("hn.parliament.btn.no_confidence"),
                        b -> sendAction(ActionKind.NO_CONFIDENCE_SPONSOR, null, "", ""))
                        .bounds(x + w - 134, btnY, 126, 16).build());
            }

            ListTag props = snapshot.getList("CoalitionProposals", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(2, props.size()); i++) {
                CompoundTag cp = props.getCompound(i);
                if (cp.getBoolean("CanRespond")) {
                    UUID pid = cp.getUUID("Id");
                    addRenderableWidget(Button.builder(Component.literal("Accept Coalition"),
                            b -> sendAction(ActionKind.COALITION_RESPOND, pid, "accept", ""))
                            .bounds(x + 8, btnY - 20 - i * 18, 96, 16).build());
                    addRenderableWidget(Button.builder(Component.literal("Decline"),
                            b -> sendAction(ActionKind.COALITION_RESPOND, pid, "decline", ""))
                            .bounds(x + 108, btnY - 20 - i * 18, 60, 16).build());
                }
            }
        } else if (activeTab == 4) {
            if (focusBillId != null) {
                initLiveBillVoteWidgets(x, w, contentTop, contentBottom);
            } else {
                initBillsListWidgets(x, w, contentTop, contentBottom);
            }
        }
    }

    private void initBillsListWidgets(int x, int w, int top, int bottom) {
        ListTag bills = snapshot.getList("Bills", Tag.TAG_COMPOUND);
        int rowH = 26;
        int visible = Math.max(1, (bottom - top - 24) / rowH);
        int start = Math.max(0, Math.min(scrollOffset, Math.max(0, bills.size() - visible)));
        for (int i = 0; i < visible && start + i < bills.size(); i++) {
            CompoundTag b = bills.getCompound(start + i);
            UUID bid = b.getUUID("Id");
            String st = b.getString("Status");
            int ry = top + 16 + i * rowH;
            if ("VOTING".equals(st) || ("VETOED".equals(st) && b.contains("Vote", Tag.TAG_COMPOUND))) {
                addRenderableWidget(Button.builder(Component.translatable("hn.parliament.btn.live_vote"),
                        btn -> { focusBillId = bid; rebuildWidgets(); })
                        .bounds(x + w - 76, ry + 3, 68, 16).build());
            } else if ("SUBMITTED".equals(st) && snapshot.getBoolean("CanPreside")) {
                addRenderableWidget(Button.builder(Component.translatable("hn.parliament.btn.open_vote"),
                        btn -> sendAction(ActionKind.OPEN_BILL_VOTE, bid, "", ""))
                        .bounds(x + w - 76, ry + 3, 68, 16).build());
            } else if ("PASSED".equals(st) && snapshot.getBoolean("CanVeto")) {
                addRenderableWidget(Button.builder(Component.literal("Sign"),
                        btn -> sendAction(ActionKind.SIGN_BILL, bid, "", ""))
                        .bounds(x + w - 94, ry + 3, 40, 16).build());
                addRenderableWidget(Button.builder(Component.literal("Veto"),
                        btn -> sendAction(ActionKind.VETO_BILL, bid, "Executive veto", ""))
                        .bounds(x + w - 50, ry + 3, 42, 16).build());
            } else if ("VETOED".equals(st) && snapshot.getBoolean("IsMember") && !b.contains("Vote", Tag.TAG_COMPOUND)) {
                addRenderableWidget(Button.builder(Component.literal("Override"),
                        btn -> sendAction(ActionKind.OPEN_VETO_OVERRIDE, bid, "", ""))
                        .bounds(x + w - 68, ry + 3, 60, 16).build());
            }
        }
    }

    private void initLiveBillVoteWidgets(int x, int w, int top, int bottom) {
        addRenderableWidget(Button.builder(Component.literal("< Back to Bills"), b -> {
            focusBillId = null;
            rebuildWidgets();
        }).bounds(x + 8, top + 2, 92, 16).build());

        CompoundTag bill = findBill(focusBillId);
        if (bill == null || !bill.contains("Vote", Tag.TAG_COMPOUND)) return;
        CompoundTag vote = bill.getCompound("Vote");
        boolean open = !vote.getBoolean("Closed");
        boolean canVote = open && snapshot.getBoolean("IsMember") && !vote.getBoolean("ViewerVoted");
        if (canVote) {
            int bw = 72;
            int totalW = bw * 3 + 12;
            int bx = x + (w - totalW) / 2;
            int by = bottom - 22;
            UUID bid = bill.getUUID("Id");
            addRenderableWidget(Button.builder(Component.literal("YES"), b -> sendAction(ActionKind.VOTE_BILL, bid, "YES", ""))
                    .bounds(bx, by, bw, 18).build());
            addRenderableWidget(Button.builder(Component.literal("NO"), b -> sendAction(ActionKind.VOTE_BILL, bid, "NO", ""))
                    .bounds(bx + bw + 6, by, bw, 18).build());
            addRenderableWidget(Button.builder(Component.literal("ABSTAIN"), b -> sendAction(ActionKind.VOTE_BILL, bid, "ABSTAIN", ""))
                    .bounds(bx + (bw + 6) * 2, by, bw, 18).build());
        }
    }

    private CompoundTag findBill(UUID id) {
        if (snapshot == null || id == null) return null;
        ListTag bills = snapshot.getList("Bills", Tag.TAG_COMPOUND);
        for (Tag t : bills) {
            CompoundTag b = (CompoundTag) t;
            if (b.hasUUID("Id") && id.equals(b.getUUID("Id"))) return b;
        }
        return null;
    }

    private void sendAction(ActionKind kind, UUID targetId, String arg1, String arg2) {
        UUID nid = nationId();
        if (nid == null) return;
        ParliamentNetwork.sendToServer(new ActionPacket(nid, kind, targetId, arg1, arg2));
    }

    /** Computes and caches semicircular seat arc coordinates ONLY when dimensions or seat count change. */
    private void ensureSeatGeometry(int centerX, int baseY, int outerRadius, int seatCount, boolean voteMode) {
        if (cachedGeomW == width && cachedGeomH == height && cachedGeomSeats == seatCount && cachedGeomVoteMode == voteMode) {
            return;
        }
        cachedSeats.clear();
        cachedGeomW = width;
        cachedGeomH = height;
        cachedGeomSeats = seatCount;
        cachedGeomVoteMode = voteMode;
        if (seatCount <= 0) return;

        int rows = seatCount <= 10 ? 1 : (seatCount <= 25 ? 2 : (seatCount <= 55 ? 3 : 4));
        int innerRadius = Math.max(24, outerRadius - (rows - 1) * Math.max(12, outerRadius / (rows + 1)));
        int dotRadius = seatCount <= 15 ? 6 : (seatCount <= 40 ? 5 : (seatCount <= 70 ? 4 : 3));

        // Distribute seats proportionally across semicircular arcs
        int[] perRow = new int[rows];
        double totalWeight = 0;
        double[] weights = new double[rows];
        for (int r = 0; r < rows; r++) {
            double rad = rows == 1 ? outerRadius : innerRadius + (outerRadius - innerRadius) * (r / (double) (rows - 1));
            weights[r] = rad;
            totalWeight += rad;
        }
        int assigned = 0;
        for (int r = 0; r < rows; r++) {
            perRow[r] = Math.max(1, (int) Math.round(seatCount * (weights[r] / totalWeight)));
            assigned += perRow[r];
        }
        while (assigned > seatCount) {
            for (int r = rows - 1; r >= 0 && assigned > seatCount; r--) {
                if (perRow[r] > 1) { perRow[r]--; assigned--; }
            }
        }
        while (assigned < seatCount) {
            perRow[rows - 1]++;
            assigned++;
        }

        int idx = 0;
        for (int r = 0; r < rows; r++) {
            float rad = rows == 1 ? outerRadius : innerRadius + (outerRadius - innerRadius) * (r / (float) (rows - 1));
            int countInRow = perRow[r];
            for (int i = 0; i < countInRow && idx < seatCount; i++) {
                double frac = countInRow == 1 ? 0.5 : i / (double) (countInRow - 1);
                double angle = Math.PI * (1.0 - frac); // Left (PI) -> Right (0)
                float sx = centerX + (float) (Math.cos(angle) * rad);
                float sy = baseY - (float) (Math.sin(angle) * rad);
                cachedSeats.add(new SeatPoint(idx++, sx, sy, dotRadius));
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        renderBackground(g);
        int x = px(), y = py(), w = panelW(), h = panelH();
        boolean twoRows = w < 520;
        int contentTop = y + 24 + (twoRows ? 40 : 22);
        int contentBottom = y + h - 18;

        // Outer frame
        g.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x80000000);
        g.fill(x, y, x + w, y + h, BG);
        g.fill(x + 1, y + 1, x + w - 1, y + 22, HEADER_BG);
        g.fill(x + 1, y + 22, x + w - 1, y + 23, GOLD);
        g.renderOutline(x, y, w, h, BORDER);

        String headerTitle = snapshot != null && snapshot.getBoolean("HasParliament")
                ? snapshot.getString("ParliamentName").toUpperCase(Locale.ROOT) + "  ·  " + snapshot.getString("NationName")
                : Component.translatable("hn.parliament.title").getString().toUpperCase(Locale.ROOT);
        g.drawString(font, font.plainSubstrByWidth(headerTitle, w - 58), x + 8, y + 7, GOLD, true);

        if (snapshot == null || !snapshot.getBoolean("HasParliament")) {
            g.drawCenteredString(font, Component.translatable("hn.parliament.not_established"), x + w / 2, y + h / 2 - 10, CREAM);
            g.drawCenteredString(font, Component.literal("Leader: /parliament establish PARLIAMENTARY_REPUBLIC 7 National Assembly"),
                    x + w / 2, y + h / 2 + 6, MUTED);
            super.render(g, mx, my, delta);
            return;
        }

        // Content Card Area
        g.fill(x + 6, contentTop, x + w - 6, contentBottom, CARD);
        g.renderOutline(x + 6, contentTop, w - 12, contentBottom - contentTop, BORDER);

        CompoundTag hoveredSeat = null;
        switch (activeTab) {
            case 0 -> hoveredSeat = renderOverview(g, mx, my, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
            case 1 -> renderMembers(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
            case 2 -> renderParties(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
            case 3 -> renderGovernment(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
            case 4 -> {
                if (focusBillId != null) {
                    hoveredSeat = renderLiveBillVote(g, mx, my, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
                } else {
                    renderBillsAndLaws(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
                }
            }
            case 5 -> renderConstitution(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
            case 6 -> renderReferendums(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
            case 7 -> renderHistory(g, x + 10, contentTop + 6, w - 20, contentBottom - contentTop - 12);
        }

        // Bottom feedback status bar
        String fb = snapshot.getString("Feedback");
        if (!fb.isEmpty()) {
            boolean err = fb.startsWith("ERR:");
            String msg = err ? fb.substring(4) : fb;
            g.drawString(font, font.plainSubstrByWidth(msg, w - 16), x + 8, y + h - 13, err ? RED : GREEN, false);
        } else {
            String footer = "Term #" + snapshot.getInt("TermId") + "  ·  " + snapshot.getString("GovType").replace('_', ' ')
                    + "  ·  Seats: " + snapshot.getInt("FilledSeats") + "/" + snapshot.getInt("TotalSeats");
            g.drawString(font, font.plainSubstrByWidth(footer, w - 16), x + 8, y + h - 13, MUTED, false);
        }

        super.render(g, mx, my, delta);

        // Render Seat Tooltip (with PlayerFaceRenderer skin!) ABOVE widgets
        if (hoveredSeat != null) {
            renderSeatTooltip(g, mx, my, hoveredSeat);
        }
    }

    private CompoundTag renderOverview(GuiGraphics g, int mx, int my, int x, int y, int w, int h) {
        ListTag seats = snapshot.getList("Seats", Tag.TAG_COMPOUND);
        int chartW = Math.min(w - 160, Math.max(160, w * 58 / 100));
        int chartCenterX = x + chartW / 2;
        int outerR = Math.max(36, Math.min(chartW / 2 - 14, h - 42));
        int baseY = y + outerR + 18;

        ensureSeatGeometry(chartCenterX, baseY, outerR, seats.size(), false);

        g.drawCenteredString(font, Component.translatable("hn.parliament.hemicycle"), chartCenterX, y + 2, GOLD);
        CompoundTag hovered = drawHemicycle(g, mx, my, seats, null, false);

        // Seat counter in center of hemicycle
        g.drawCenteredString(font, snapshot.getInt("FilledSeats") + " / " + snapshot.getInt("TotalSeats"),
                chartCenterX, baseY - 12, CREAM);

        // Right-hand KPI summary column (with Ruling Party custom logo!)
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        int rx = x + chartW + 8;
        int rw = Math.max(80, w - chartW - 10);
        g.vLine(rx - 4, y + 2, y + h - 24, BORDER);
        int ty = y + 4;
        CompoundTag cab = snapshot.getCompound("Cabinet");
        String rPid = cab.getString("RulingPartyId");
        if (!rPid.isEmpty()) {
            String rHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(rPid, cab.getString("RulingPartyColor"));
            int rRgb = parseHex(rHex, GOLD);
            g.fill(rx, ty, rx + rw, ty + 20, 0xCC182024);
            g.fill(rx, ty, rx + 3, ty + 20, 0xFF000000 | rRgb);
            PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, rPid, cab.getString("RulingPartyLogoHash"),
                    cab.getString("RulingPartyIdeology"), cab.getString("RulingPartyAbbr"), rHex,
                    rx + 6, ty + 2, 16, showLogos);
            g.drawString(font, font.plainSubstrByWidth(cab.getString("RulingParty"), Math.max(20, rw - 28)),
                    rx + 25, ty + 6, PartyColorUtil.readableLabelOnDark(rRgb), false);
            ty += 23;
        }
        ty = drawKv(g, rx, ty, rw, "Government", snapshot.getString("GovType").replace('_', ' '), GOLD);
        ty = drawKv(g, rx, ty, rw, "Head of State", snapshot.getString("HeadOfState"), CREAM);
        ty = drawKv(g, rx, ty, rw, "Prime Minister", cab.getString("PM"), CREAM);
        ty = drawKv(g, rx, ty, rw, "Speaker", snapshot.getString("SpeakerName"), CREAM);
        ty = drawKv(g, rx, ty, rw, "Cabinet", cab.getString("Status"), GREEN);
        ty = drawKv(g, rx, ty, rw, "Gov. Seats", snapshot.getInt("GovSeats") + " / " + snapshot.getInt("TotalSeats"), GOLD);
        ty = drawKv(g, rx, ty, rw, "Session", snapshot.getBoolean("SessionActive") ? "IN SESSION" : "Adjourned",
                snapshot.getBoolean("SessionActive") ? GREEN : MUTED);
        if (snapshot.contains("Location")) {
            drawKv(g, rx, ty, rw, "Chamber", snapshot.getString("Location"), MUTED);
        }
        return hovered;
    }

    private CompoundTag drawHemicycle(GuiGraphics g, int mx, int my, ListTag seats, CompoundTag voteSession, boolean secretVote) {
        CompoundTag hovered = null;
        CompoundTag seatBallots = (voteSession != null && !secretVote) ? voteSession.getCompound("SeatBallots") : null;

        for (SeatPoint pt : cachedSeats) {
            if (pt.seatIndex() >= seats.size()) break;
            CompoundTag s = seats.getCompound(pt.seatIndex());
            boolean vacant = s.getBoolean("Vacant");
            int r = pt.radius();
            int cx = Math.round(pt.x());
            int cy = Math.round(pt.y());

            boolean dimmed = !partyFilterId.isEmpty() && !vacant && !partyFilterId.equals(s.getString("PartyId"));
            int fillColor;
            int outlineColor = 0xFF101417;

            if (vacant) {
                fillColor = 0xFF23292E;
                outlineColor = 0xFF606B74;
            } else if (voteSession != null) {
                if (secretVote) {
                    fillColor = 0xFF6C7A89;
                } else {
                    String uid = s.hasUUID("Holder") ? s.getUUID("Holder").toString() : "";
                    String ch = seatBallots != null ? seatBallots.getString(uid) : "";
                    fillColor = switch (ch) {
                        case "YES" -> GREEN;
                        case "NO" -> RED;
                        case "ABSTAIN" -> AMBER;
                        default -> 0xFF55626B;
                    };
                }
            } else {
                String pid = s.getString("PartyId");
                String liveHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, s.getString("Color"));
                int rgb = parseHex(liveHex, 0x8D99A4);
                fillColor = (dimmed ? 0x55000000 : 0xFF000000) | rgb;
                String pst = s.getString("PartyStatus");
                if ("GOVERNMENT".equals(pst) || "COALITION_PARTNER".equals(pst)) {
                    outlineColor = GOLD;
                } else {
                    outlineColor = PartyColorUtil.contrastOutlineArgb(rgb, true);
                }
            }

            g.fill(cx - r, cy - r, cx + r + 1, cy + r + 1, fillColor);
            g.renderOutline(cx - r, cy - r, r * 2 + 1, r * 2 + 1, outlineColor);

            if (Math.abs(mx - cx) <= r + 1 && Math.abs(my - cy) <= r + 1) {
                g.renderOutline(cx - r - 1, cy - r - 1, r * 2 + 3, r * 2 + 3, 0xFFFFFFFF);
                hovered = s;
            }
        }
        return hovered;
    }

    private void renderSeatTooltip(GuiGraphics g, int mx, int my, CompoundTag seat) {
        boolean vacant = seat.getBoolean("Vacant");
        int tw = 166;
        int th = vacant ? 34 : 58;
        int tx = Math.min(width - tw - 6, mx + 10);
        int ty = Math.min(height - th - 6, my + 8);
        g.fill(tx, ty, tx + tw, ty + th, 0xF212171B);
        g.renderOutline(tx, ty, tw, th, GOLD);

        if (vacant) {
            g.drawString(font, "Seat #" + (seat.getInt("Idx") + 1) + " — VACANT", tx + 6, ty + 6, MUTED, false);
            g.drawString(font, "No seated representative", tx + 6, ty + 18, 0xFF7A858C, false);
            return;
        }
        UUID holder = seat.hasUUID("Holder") ? seat.getUUID("Holder") : new UUID(0, 0);
        ResourceLocation skin = skins.getOrDefault(holder, DefaultPlayerSkin.getDefaultSkin(holder));
        PlayerFaceRenderer.draw(g, skin, tx + 6, ty + 6, 20);

        String pid = seat.getString("PartyId");
        String liveHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, seat.getString("Color"));
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        if (!pid.isEmpty()) {
            PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, pid, seat.getString("LogoHash"),
                    seat.getString("Ideology"), seat.getString("PartyAbbr"), liveHex,
                    tx + tw - 24, ty + 6, 18, showLogos);
        }
        g.drawString(font, font.plainSubstrByWidth(seat.getString("Name"), tw - 56), tx + 30, ty + 6, GOLD, true);
        String pLine = seat.getString("PartyName") + (seat.getString("PartyAbbr").isEmpty() ? "" : (" [" + seat.getString("PartyAbbr") + "]"));
        g.drawString(font, font.plainSubstrByWidth(pLine, tw - 56), tx + 30, ty + 17,
                PartyColorUtil.readableLabelOnDark(parseHex(liveHex, CREAM)), false);
        g.drawString(font, "Role: " + seat.getString("Role") + "  ·  Term #" + seat.getInt("Term"), tx + 6, ty + 31, MUTED, false);
        g.drawString(font, "Votes: " + seat.getInt("VCast") + " (Y:" + seat.getInt("VYes") + " N:" + seat.getInt("VNo") + " A:" + seat.getInt("VAbs") + ")",
                tx + 6, ty + 43, 0xFF9AC5E8, false);
    }

    private void renderMembers(GuiGraphics g, int x, int y, int w, int h) {
        ListTag seats = snapshot.getList("Seats", Tag.TAG_COMPOUND);
        g.drawString(font, "Members of Parliament (" + snapshot.getInt("FilledSeats") + "/" + snapshot.getInt("TotalSeats") + ")", x, y, GOLD, false);
        int rowH = 18;
        int maxRows = Math.max(1, (h - 18) / rowH);
        int start = Math.max(0, Math.min(scrollOffset, Math.max(0, seats.size() - maxRows)));
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        for (int i = 0; i < maxRows && start + i < seats.size(); i++) {
            CompoundTag s = seats.getCompound(start + i);
            int ry = y + 15 + i * rowH;
            boolean vacant = s.getBoolean("Vacant");
            g.fill(x, ry, x + w, ry + rowH - 2, (i & 1) == 0 ? 0xFF20282E : 0xFF1A2126);
            String pid = s.getString("PartyId");
            String liveHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, s.getString("Color"));
            int rgb = parseHex(liveHex, 0x606B74);
            g.fill(x + 2, ry + 2, x + 6, ry + rowH - 4, 0xFF000000 | rgb);
            if (!vacant && s.hasUUID("Holder")) {
                UUID uid = s.getUUID("Holder");
                PlayerFaceRenderer.draw(g, skins.getOrDefault(uid, DefaultPlayerSkin.getDefaultSkin(uid)), x + 10, ry + 2, 12);
                int nameX = x + 26;
                if (!pid.isEmpty()) {
                    PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, pid, s.getString("LogoHash"),
                            s.getString("Ideology"), s.getString("PartyAbbr"), liveHex, x + 24, ry + 2, 12, showLogos);
                    nameX = x + 39;
                }
                String left = "#" + (s.getInt("Idx") + 1) + " " + s.getString("Name") + " [" + s.getString("Role") + "]";
                String right = s.getString("PartyName") + " · V:" + s.getInt("VCast");
                g.drawString(font, font.plainSubstrByWidth(left, w / 2 + 10), nameX, ry + 4, CREAM, false);
                g.drawString(font, font.plainSubstrByWidth(right, w / 2 - 36), x + w - font.width(font.plainSubstrByWidth(right, w / 2 - 36)) - 4, ry + 4,
                        PartyColorUtil.readableLabelOnDark(rgb), false);
            } else {
                g.drawString(font, "#" + (s.getInt("Idx") + 1) + " VACANT SEAT", x + 12, ry + 4, MUTED, false);
            }
        }
    }

    private void renderParties(GuiGraphics g, int x, int y, int w, int h) {
        ListTag parties = snapshot.getList("Parties", Tag.TAG_COMPOUND);
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        g.drawString(font, "Political Parties (" + parties.size() + ") — Left-click: Filter Seats · Right-click: Party Profile", x, y, GOLD, false);
        int rowH = 23;
        int maxRows = Math.max(1, (h - 18) / rowH);
        int start = Math.max(0, Math.min(scrollOffset, Math.max(0, parties.size() - maxRows)));
        for (int i = 0; i < maxRows && start + i < parties.size(); i++) {
            CompoundTag p = parties.getCompound(start + i);
            int ry = y + 15 + i * rowH;
            g.fill(x, ry, x + w, ry + rowH - 2, (i & 1) == 0 ? 0xFF20282E : 0xFF1A2126);
            String pid = p.getString("Id");
            String liveHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, p.getString("Color"));
            int rgb = parseHex(liveHex, 0xD6B870);
            g.fill(x + 2, ry + 2, x + 6, ry + rowH - 4, 0xFF000000 | rgb);
            PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, pid, p.getString("LogoHash"),
                    p.getString("Ideology"), p.getString("Abbr"), liveHex, x + 9, ry + 2, 17, showLogos);
            String title = p.getString("Name") + " (" + p.getString("Abbr") + ") · " + p.getString("Ideology") + " · " + liveHex;
            String sub = "Leader: " + p.getString("Leader") + " · Members: " + p.getInt("Members")
                    + " · Seats: " + p.getInt("Seats") + " · " + p.getString("Status").replace('_', ' ');
            g.drawString(font, font.plainSubstrByWidth(title, w - 34), x + 30, ry + 2, PartyColorUtil.readableLabelOnDark(rgb), false);
            g.drawString(font, font.plainSubstrByWidth(sub, w - 34), x + 30, ry + 11, MUTED, false);
        }
    }

    private void renderGovernment(GuiGraphics g, int x, int y, int w, int h) {
        CompoundTag cab = snapshot.getCompound("Cabinet");
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        int ty = y;
        g.drawString(font, "Cabinet Status: " + cab.getString("Status") + "  ·  PM: " + cab.getString("PM"), x, ty, GOLD, false);
        ty += 13;

        ListTag coalDetails = cab.getList("CoalitionPartyDetails", Tag.TAG_COMPOUND);
        if (!coalDetails.isEmpty()) {
            int cx = x;
            g.drawString(font, "Coalition:", cx, ty + 4, MUTED, false);
            cx += font.width("Coalition:") + 6;
            for (int i = 0; i < coalDetails.size() && cx + 56 <= x + w; i++) {
                CompoundTag cd = coalDetails.getCompound(i);
                String pid = cd.getString("Id");
                String cHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, cd.getString("Color"));
                int cRgb = parseHex(cHex, GOLD);
                String badgeTxt = cd.getString("Abbr") + " (" + cd.getInt("Seats") + ")";
                int bw = 20 + font.width(badgeTxt) + 8;
                g.fill(cx, ty, cx + bw, ty + 16, 0xCC1B2328);
                g.renderOutline(cx, ty, bw, 16, 0xFF000000 | cRgb);
                PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, pid, cd.getString("LogoHash"),
                        cd.getString("Ideology"), cd.getString("Abbr"), cHex, cx + 2, ty + 1, 14, showLogos);
                g.drawString(font, badgeTxt, cx + 19, ty + 4, PartyColorUtil.readableLabelOnDark(cRgb), false);
                cx += bw + 5;
            }
            ty += 19;
        } else {
            ListTag coal = cab.getList("CoalitionParties", Tag.TAG_STRING);
            List<String> coalList = new ArrayList<>();
            for (Tag t : coal) coalList.add(t.getAsString());
            g.drawString(font, font.plainSubstrByWidth("Ruling Coalition: " + (coalList.isEmpty() ? "—" : String.join(" + ", coalList)), w), x, ty, CREAM, false);
            ty += 13;
        }

        ListTag mins = cab.getList("Ministers", Tag.TAG_COMPOUND);
        int colW = w / 2 - 4;
        for (int i = 0; i < mins.size(); i++) {
            CompoundTag m = mins.getCompound(i);
            int mx = x + (i % 2) * (colW + 8);
            int my = ty + (i / 2) * 12;
            String line = m.getString("Ministry").replace('_', ' ') + ": " + m.getString("Holder");
            g.drawString(font, font.plainSubstrByWidth(line, colW), mx, my, CREAM, false);
        }
        ty += ((mins.size() + 1) / 2) * 12 + 6;

        ListTag buds = snapshot.getList("Budgets", Tag.TAG_COMPOUND);
        if (!buds.isEmpty()) {
            g.drawString(font, "Authorized Public Budgets (" + buds.size() + "):", x, ty, GOLD, false);
            ty += 11;
            for (int i = 0; i < Math.min(3, buds.size()); i++) {
                CompoundTag bg = buds.getCompound(i);
                String bl = "[" + bg.getString("Category") + "] " + bg.getLong("Spent") + "/" + bg.getLong("Auth") + " " + bg.getString("Currency")
                        + " (" + bg.getString("Ministry") + ")" + (bg.getBoolean("Active") ? "" : " INACTIVE");
                g.drawString(font, font.plainSubstrByWidth(bl, w), x + 4, ty, MUTED, false);
                ty += 11;
            }
        }
    }

    private void renderBillsAndLaws(GuiGraphics g, int x, int y, int w, int h) {
        ListTag bills = snapshot.getList("Bills", Tag.TAG_COMPOUND);
        ListTag laws = snapshot.getList("Laws", Tag.TAG_COMPOUND);
        g.drawString(font, "Legislative Bills (" + bills.size() + ")  ·  Enacted Laws (" + laws.size() + ")", x, y, GOLD, false);
        int rowH = 26;
        int visible = Math.max(1, (h - 24) / rowH);
        int start = Math.max(0, Math.min(scrollOffset, Math.max(0, bills.size() - visible)));
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        for (int i = 0; i < visible && start + i < bills.size(); i++) {
            CompoundTag b = bills.getCompound(start + i);
            int ry = y + 14 + i * rowH;
            g.fill(x, ry, x + w, ry + rowH - 2, (i & 1) == 0 ? 0xFF20282E : 0xFF1A2126);
            String st = b.getString("Status");
            int stCol = switch (st) {
                case "ENACTED", "PASSED" -> GREEN;
                case "VOTING" -> GOLD;
                case "REJECTED", "VETOED", "IMPLEMENTATION_FAILED" -> RED;
                default -> MUTED;
            };
            int textX = x + 4;
            String spPid = b.getString("SponsorPartyId");
            if (!spPid.isEmpty()) {
                String spHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(spPid, b.getString("SponsorPartyColor"));
                g.fill(x + 1, ry + 1, x + 4, ry + rowH - 3, 0xFF000000 | parseHex(spHex, GOLD));
                PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, spPid, b.getString("SponsorPartyLogoHash"),
                        b.getString("SponsorPartyIdeology"), b.getString("SponsorPartyAbbr"), spHex,
                        x + 6, ry + 4, 16, showLogos);
                textX = x + 26;
            }
            String spTag = b.getString("SponsorPartyAbbr").isEmpty() ? "" : (" [" + b.getString("SponsorPartyAbbr") + "]");
            String line1 = "#" + b.getInt("Num") + " [" + st + "] " + b.getString("Title") + spTag;
            String line2 = b.getString("Effect") + (b.getString("ImplErr").isEmpty() ? "" : " | ERR: " + b.getString("ImplErr"));
            g.drawString(font, font.plainSubstrByWidth(line1, w - 122), textX, ry + 3, stCol, false);
            g.drawString(font, font.plainSubstrByWidth(line2, w - 122), textX, ry + 13, MUTED, false);
        }
    }

    private CompoundTag renderLiveBillVote(GuiGraphics g, int mx, int my, int x, int y, int w, int h) {
        CompoundTag bill = findBill(focusBillId);
        if (bill == null) {
            g.drawCenteredString(font, "Bill not found.", x + w / 2, y + h / 2, MUTED);
            return null;
        }
        CompoundTag vote = bill.getCompound("Vote");
        boolean secret = vote.getBoolean("Secret");
        g.drawString(font, font.plainSubstrByWidth("LIVE VOTE: Bill #" + bill.getInt("Num") + " — " + bill.getString("Title"), w - 104),
                x + 100, y + 4, GOLD, true);
        g.drawString(font, font.plainSubstrByWidth("Effect: " + bill.getString("Effect"), w), x, y + 22, CREAM, false);

        long remSec = Math.max(0L, (vote.getLong("EndsAt") - System.currentTimeMillis()) / 1000L);
        String tally = "YES: " + vote.getInt("Yes") + "  ·  NO: " + vote.getInt("No") + "  ·  ABSTAIN: " + vote.getInt("Abstain")
                + "  ·  Quorum: " + vote.getInt("Quorum") + "%" + (secret ? "  ·  [SECRET BALLOT]" : "")
                + "  ·  " + (vote.getBoolean("Closed") ? "CLOSED" : (remSec / 60 + "m " + (remSec % 60) + "s"));
        g.drawString(font, font.plainSubstrByWidth(tally, w), x, y + 34, AMBER, false);

        ListTag seats = snapshot.getList("Seats", Tag.TAG_COMPOUND);
        int outerR = Math.max(28, Math.min(w / 2 - 20, h - 88));
        int cx = x + w / 2;
        int baseY = y + 48 + outerR;
        ensureSeatGeometry(cx, baseY, outerR, seats.size(), true);
        CompoundTag hovered = drawHemicycle(g, mx, my, seats, vote, secret);

        String viewerNote = vote.getBoolean("Closed")
                ? ("Result: " + (vote.getBoolean("Passed") ? "PASSED" : "REJECTED") + " (" + vote.getString("Summary") + ")")
                : (!snapshot.getBoolean("IsMember") ? "Citizen Observer Mode (Read-Only)"
                : (vote.getBoolean("ViewerVoted") ? ("Your vote recorded: " + vote.getString("ViewerChoice")) : "Cast your parliamentary vote below:"));
        g.drawCenteredString(font, viewerNote, cx, baseY + 6, vote.getBoolean("Closed") ? GOLD : MUTED);
        return hovered;
    }

    private void renderConstitution(GuiGraphics g, int x, int y, int w, int h) {
        CompoundTag c = snapshot.getCompound("Constitution");
        CompoundTag r = c.getCompound("Rules");
        g.drawString(font, c.getString("Title") + " (v" + c.getInt("Ver") + ", " + c.getInt("Revisions") + " revisions)", x, y, GOLD, true);
        String ruleSummary1 = "Gov: " + r.getString("Gov").replace('_', ' ') + " | Seats: " + r.getInt("Seats")
                + " | Term: " + r.getInt("TermDays") + "d | Threshold: " + r.getInt("Threshold") + "%";
        String ruleSummary2 = "Quorum: " + r.getInt("Quorum") + "% | Amend: " + r.getInt("AmdNum") + "/" + r.getInt("AmdDen")
                + " | Veto: " + (r.getBoolean("Veto") ? (r.getInt("VetoHours") + "h") : "Disabled")
                + " | War: " + r.getString("WarAuth");
        g.drawString(font, font.plainSubstrByWidth(ruleSummary1, w), x, y + 13, CREAM, false);
        g.drawString(font, font.plainSubstrByWidth(ruleSummary2, w), x, y + 24, MUTED, false);
        g.hLine(x, x + w, y + 36, BORDER);

        ListTag arts = c.getList("Articles", Tag.TAG_COMPOUND);
        int ty = y + 40;
        for (int i = 0; i < arts.size() && ty + 20 < y + h; i++) {
            CompoundTag a = arts.getCompound(i);
            g.drawString(font, font.plainSubstrByWidth("Article " + a.getInt("Num") + ": " + a.getString("Title"), w), x, ty, GOLD, false);
            ty += 11;
            g.drawString(font, font.plainSubstrByWidth(a.getString("Body"), w - 4), x + 4, ty, CREAM, false);
            ty += 13;
        }
    }

    private void renderReferendums(GuiGraphics g, int x, int y, int w, int h) {
        ListTag refs = snapshot.getList("Referendums", Tag.TAG_COMPOUND);
        g.drawString(font, "National Referendums (" + refs.size() + ") — Vote physically at a Voting Booth & Ballot Box", x, y, GOLD, false);
        int ty = y + 16;
        for (int i = 0; i < refs.size() && ty + 32 < y + h; i++) {
            CompoundTag r = refs.getCompound(i);
            g.fill(x, ty, x + w, ty + 32, (i & 1) == 0 ? 0xFF20282E : 0xFF1A2126);
            String hdr = "[" + r.getString("Status") + "] " + (r.getBoolean("Binding") ? "(BINDING) " : "(ADVISORY) ") + r.getString("Title");
            g.drawString(font, font.plainSubstrByWidth(hdr, w - 8), x + 4, ty + 3, r.getBoolean("Passed") ? GREEN : GOLD, false);
            g.drawString(font, font.plainSubstrByWidth(r.getString("Question"), w - 8), x + 4, ty + 13, CREAM, false);
            String stats = "EVET: " + r.getInt("Yes") + "  ·  HAYIR: " + r.getInt("No") + "  ·  Eligible: " + r.getInt("Eligible")
                    + (r.getBoolean("ViewerVoted") ? "  ·  [YOU VOTED]" : "");
            g.drawString(font, font.plainSubstrByWidth(stats, w - 8), x + 4, ty + 22, MUTED, false);
            ty += 35;
        }
    }

    private void renderHistory(GuiGraphics g, int x, int y, int w, int h) {
        ListTag hist = snapshot.getList("History", Tag.TAG_COMPOUND);
        boolean showLogos = !snapshot.contains("ShowLogos") || snapshot.getBoolean("ShowLogos");
        int curY = y;
        if (snapshot.contains("LatestElectionRows", Tag.TAG_LIST)) {
            ListTag elecRows = snapshot.getList("LatestElectionRows", Tag.TAG_COMPOUND);
            int totVotes = Math.max(1, snapshot.getInt("LatestElectionTotalVotes"));
            g.drawString(font, "Latest Parliamentary Election Results:", x, curY, GOLD, false);
            curY += 12;
            int ex = x;
            for (int i = 0; i < Math.min(5, elecRows.size()) && ex + 72 <= x + w; i++) {
                CompoundTag er = elecRows.getCompound(i);
                String pid = er.getString("PartyId");
                String eHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, er.getString("Color"));
                int eRgb = parseHex(eHex, 0x8D887B);
                int pct = Math.round((er.getInt("Votes") * 100.0F) / totVotes);
                String txt = (er.getString("Abbr").isEmpty() ? er.getString("Label") : er.getString("Abbr"))
                        + ": " + er.getInt("Seats") + "s (" + pct + "%)";
                int bw = (pid.isEmpty() ? 6 : 20) + font.width(txt) + 6;
                g.fill(ex, curY, ex + bw, curY + 16, 0xCC1A2227);
                g.renderOutline(ex, curY, bw, 16, 0xFF000000 | eRgb);
                if (!pid.isEmpty()) {
                    PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, pid, er.getString("LogoHash"),
                            er.getString("Ideology"), er.getString("Abbr"), eHex, ex + 2, curY + 1, 14, showLogos);
                    g.drawString(font, txt, ex + 18, curY + 4, PartyColorUtil.readableLabelOnDark(eRgb), false);
                } else {
                    g.drawString(font, txt, ex + 4, curY + 4, CREAM, false);
                }
                ex += bw + 4;
            }
            curY += 20;
        }
        g.drawString(font, "Parliamentary & Constitutional History (" + hist.size() + ")", x, curY, GOLD, false);
        int rowH = 13;
        int maxRows = Math.max(1, (y + h - curY - 16) / rowH);
        int start = Math.max(0, Math.min(scrollOffset, Math.max(0, hist.size() - maxRows)));
        for (int i = 0; i < maxRows && start + i < hist.size(); i++) {
            CompoundTag row = hist.getCompound(start + i);
            String dt = Instant.ofEpochMilli(row.getLong("At")).atZone(ZoneOffset.UTC).toLocalDate().toString();
            String line = dt + " [" + row.getString("Cat") + "] " + row.getString("Sum");
            g.drawString(font, font.plainSubstrByWidth(line, w), x, curY + 14 + i * rowH, (i & 1) == 0 ? CREAM : MUTED, false);
        }
    }

    private int drawKv(GuiGraphics g, int x, int y, int w, String label, String val, int valColor) {
        g.drawString(font, label + ":", x, y, MUTED, false);
        String trimmed = font.plainSubstrByWidth(val, Math.max(20, w - font.width(label) - 8));
        g.drawString(font, trimmed, x + font.width(label) + 6, y, valColor, false);
        return y + 12;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if ((button == 0 || button == 1) && activeTab == 2 && snapshot != null && snapshot.getBoolean("HasParliament")) {
            int x = px() + 10;
            int w = panelW() - 20;
            boolean twoRows = panelW() < 520;
            int y = py() + 24 + (twoRows ? 40 : 22) + 21;
            ListTag parties = snapshot.getList("Parties", Tag.TAG_COMPOUND);
            int rowH = 23;
            int maxRows = Math.max(1, (panelH() - 60) / rowH);
            int start = Math.max(0, Math.min(scrollOffset, Math.max(0, parties.size() - maxRows)));
            for (int i = 0; i < maxRows && start + i < parties.size(); i++) {
                int ry = y + i * rowH;
                if (mx >= x && mx <= x + w && my >= ry && my < ry + rowH - 2) {
                    String pid = parties.getCompound(start + i).getString("Id");
                    if (button == 1) {
                        PartyBrandingNetwork.CHANNEL.sendToServer(
                                new PartyBrandingNetwork.RequestPartyScreenPacket(nationId(), pid, false, false));
                    } else {
                        partyFilterId = pid;
                        activeTab = 0;
                        rebuildWidgets();
                    }
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scrollOffset = Math.max(0, scrollOffset - (int) Math.signum(delta));
        if (activeTab == 4 && focusBillId == null) rebuildWidgets();
        return true;
    }

    private static int parseHex(String hex, int fallback) {
        return PartyColorUtil.parseRgb(hex, fallback);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
