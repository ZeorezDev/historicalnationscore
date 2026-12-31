package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.Op;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.Request;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Grand-strategy National Political Overview Dashboard (Hearts of Steel II / HNC visual identity).
 *
 * Displays strictly server-authoritative data:
 * - National flag, name, current ideology emblem, Head of State, Head of Government, Ruling Party (separate custom logo!)
 * - HOI4-inspired circular Ideological Popularity Pie Chart (100.0%) explicitly separating Real Players vs Simulated NPCs
 * - National Stability (0-100) & Government Legitimacy (0-100) gauges with live factor tooltips
 * - Active National Modifiers with source contribution tooltips & honest integration status
 * - Election Policy status, Next Scheduled Election, Parliament Composition & Active Political Reforms
 * - Policies & Constitution tab (15 national policy domains), Political History Chronicle tab, and Admin Controls tab
 */
public final class PoliticalOverviewScreen extends Screen {
    private static final int BG_STEEL = 0xFF131B22;
    private static final int CARD_DARK = 0xFF1A232B;
    private static final int CARD_HOVER = 0xFF24303B;
    private static final int OLIVE_FILL = 0xFF354332;
    private static final int OLIVE_HOVER = 0xFF455742;
    private static final int GOLD_BRIGHT = 0xFFE5C579;
    private static final int GOLD_ANTIQUE = 0xFFC8A85A;
    private static final int GOLD_BORDER = 0xFF7C6942;
    private static final int IVORY = 0xFFEDE6D5;
    private static final int PARCHMENT = 0xFFC8BFA9;
    private static final int MUTED = 0xFF8C97A2;
    private static final int GOOD = 0xFF7CD87C;
    private static final int BAD = 0xFFE87A7A;
    private static final int WARN = 0xFFE8BE63;
    private static final int LOCK_BG = 0xFF1C2024;
    private static final int LOCK_TEXT = 0xFF6E7780;

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
    private static int serial = (int) (System.currentTimeMillis() & 0xFFFF);

    public enum Tab { OVERVIEW, POLICIES, AGRICULTURE, HISTORY, ADMIN }

    private final Screen parent;
    private CompoundTag data;
    private Tab activeTab;
    private Component feedback = Component.empty();
    private boolean feedbackOk = true;

    private int left, top, panelW, panelH;
    private int bodyX, bodyY, bodyW, bodyH;

    private int modScroll = 0, modMaxScroll = 0;
    private int policyScroll = 0, policyMaxScroll = 0;
    private int agriScroll = 0, agriMaxScroll = 0;
    private int historyScroll = 0, historyMaxScroll = 0;
    private int adminScroll = 0, adminMaxScroll = 0;
    private boolean pickingPreference = false;

    private final List<RectAction> clicks = new ArrayList<>();
    private final List<HoverTip> tips = new ArrayList<>();

    private record RectAction(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record HoverTip(int x, int y, int w, int h, List<Component> lines) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public PoliticalOverviewScreen(Screen parent, CompoundTag snapshot, Tab startTab) {
        super(Component.translatable("hn.politics.overview.title"));
        this.parent = parent;
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        this.activeTab = startTab == null ? Tab.OVERVIEW : startTab;
    }

    public void accept(CompoundTag snapshot, Component fb, boolean ok, Tab forceTab) {
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        if (fb != null && !fb.getString().isEmpty()) {
            this.feedback = fb;
            this.feedbackOk = ok;
        }
        if (forceTab != null) this.activeTab = forceTab;
        this.pickingPreference = false;
    }

    public void switchTabForPreview(Tab tab) {
        this.activeTab = tab;
        this.modScroll = 0;
        this.policyScroll = 0;
        this.agriScroll = 0;
        this.historyScroll = 0;
        this.adminScroll = 0;
    }

    private void sendOp(Op op, String a1, String a2, String a3, String a4) {
        UUID nid = data.hasUUID("nationId") ? data.getUUID("nationId") : null;
        ScreenMode mode = switch (activeTab) {
            case POLICIES -> ScreenMode.POLICIES;
            case AGRICULTURE -> ScreenMode.AGRICULTURE;
            case HISTORY -> ScreenMode.HISTORY;
            case ADMIN -> ScreenMode.ADMIN;
            default -> ScreenMode.OVERVIEW;
        };
        IdeologyNetwork.sendToServer(new Request(mode, op, nid, a1, a2, a3, a4, ++serial));
    }

    @Override
    protected void init() {
        panelW = Math.min(604, width - 12);
        panelH = Math.min(344, height - 10);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        bodyX = left + 10;
        bodyY = top + 52;
        bodyW = panelW - 20;
        bodyH = panelH - 66;
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        clicks.clear();
        tips.clear();

        Hoi4Assets.drawTiledPanel(gg, left, top, panelW, panelH);
        gg.renderOutline(left + 1, top + 1, panelW - 2, panelH - 2, GOLD_BORDER);

        // Header Bar with Nation Flag + Name + Ideology Medallion + Historical Date
        renderHeader(gg, mouseX, mouseY);

        // Tab Strip
        renderTabs(gg, mouseX, mouseY);

        // Main Body
        switch (activeTab) {
            case OVERVIEW -> renderOverviewTab(gg, mouseX, mouseY);
            case POLICIES -> renderPoliciesTab(gg, mouseX, mouseY);
            case AGRICULTURE -> renderAgricultureTab(gg, mouseX, mouseY);
            case HISTORY -> renderHistoryTab(gg, mouseX, mouseY);
            case ADMIN -> renderAdminTab(gg, mouseX, mouseY);
        }

        // Citizen Preference Picker Overlay
        if (pickingPreference) {
            renderPreferenceOverlay(gg, mouseX, mouseY);
        }

        // Bottom feedback strip
        if (!feedback.getString().isEmpty()) {
            gg.drawCenteredString(font, font.plainSubstrByWidth(feedback.getString(), panelW - 28),
                    left + panelW / 2, top + panelH - 12, feedbackOk ? GOOD : BAD);
        }

        // Tooltips strictly on top
        for (HoverTip tip : tips) {
            if (tip.contains(mouseX, mouseY) && !tip.lines().isEmpty()) {
                gg.renderComponentTooltip(font, tip.lines(), mouseX, mouseY);
                break;
            }
        }
    }

    private void renderHeader(GuiGraphics gg, int mouseX, int mouseY) {
        Hoi4Assets.drawHeaderBar(gg, left + 8, top + 6, panelW - 16, 24);
        boolean neutralIcons = data.getBoolean("useNeutralIcons");
        String nationName = data.getString("nationName");
        String curIdeo = data.getString("currentIdeology");
        if (curIdeo.isBlank()) curIdeo = "NON_ALIGNED";
        int natColor = data.contains("nationColor") ? data.getInt("nationColor") : 0x5A738E;

        // National Flag (custom uploaded flag via FlagRenderer/ClientPartyLogoCache or colored heraldic banner fallback)
        int fx = left + 14;
        int fy = top + 9;
        int fw = 28, fh = 18;
        UUID nationId = data.hasUUID("nationId") ? data.getUUID("nationId") : null;
        String flagHash = data.getString("flagHash");
        boolean drewFlag = (nationId != null && FlagRenderer.draw(gg, true, nationId, fx, fy, fw, fh))
                || (!flagHash.isEmpty() && ClientPartyLogoCache.INSTANCE.drawFitted(gg, flagHash, fx, fy, fw, fh));
        if (!drewFlag) {
            gg.fill(fx, fy, fx + fw, fy + fh, 0xFF000000 | (natColor & 0xFFFFFF));
            gg.fill(fx, fy + fh / 2 - 2, fx + fw, fy + fh / 2 + 2, 0x44FFFFFF);
        }
        gg.renderOutline(fx, fy, fw, fh, GOLD_ANTIQUE);

        // Ideology Medallion beside flag
        CompoundTag curDef = findIdeology(curIdeo);
        String iconId = curDef != null
                ? (neutralIcons ? curDef.getString("neutralIconId") : curDef.getString("iconId"))
                : curIdeo.toLowerCase(Locale.ROOT);
        IdeologyIcons.drawIcon(gg, iconId, neutralIcons, fx + fw + 5, top + 8, 20);

        String titleTxt = nationName.isEmpty()
                ? Component.translatable("hn.politics.overview.title").getString()
                : nationName.toUpperCase(Locale.ROOT);
        int tx = fx + fw + 29;
        gg.drawString(font, font.plainSubstrByWidth(titleTxt, 180), tx, top + 10, GOLD_BRIGHT, true);
        String ideoLabel = Component.translatable("hn.ideology." + curIdeo.toLowerCase(Locale.ROOT) + ".title").getString();
        String govStr = data.getString("currentGovernment");
        String subLine = ideoLabel + (govStr.isEmpty() ? "" : "  •  " + Component.translatable("hn.gov.short." + govStr.toLowerCase(Locale.ROOT)).getString());
        gg.drawString(font, font.plainSubstrByWidth(subLine, 220), tx, top + 20, PARCHMENT, false);

        // Historical Date badge + Back (when opened from /n info) + Close button
        int closeX = left + panelW - 26;
        int closeY = top + 9;
        boolean closeHov = !pickingPreference && mouseX >= closeX && mouseX < closeX + 18 && mouseY >= closeY && mouseY < closeY + 18;
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, 18, closeHov);
        if (!pickingPreference) clicks.add(new RectAction(closeX, closeY, 18, 18, this::onClose));

        int rightAnchor = closeX;
        if (parent != null) {
            int backW = 42;
            int backX = closeX - backW - 4;
            boolean backHov = !pickingPreference && mouseX >= backX && mouseX < backX + backW && mouseY >= closeY && mouseY < closeY + 18;
            drawBtn(gg, backX, closeY, backW, 18, Component.translatable("hn.politics.btn.back"), backHov, false, false);
            if (!pickingPreference) clicks.add(new RectAction(backX, closeY, backW, 18, this::onClose));
            rightAnchor = backX;
        }

        if (data.hasUUID("nationId")) {
            int propW = 74;
            int propX = rightAnchor - propW - 4;
            boolean propHov = !pickingPreference && mouseX >= propX && mouseX < propX + propW && mouseY >= closeY && mouseY < closeY + 18;
            drawBtn(gg, propX, closeY, propW, 18, Component.translatable("hn.property.btn.market"), propHov, false, false);
            UUID nid = data.getUUID("nationId");
            if (!pickingPreference) clicks.add(new RectAction(propX, closeY, propW, 18, () ->
                    PropertyClientBridge.requestOpenMarket(dev.zeorez.historicalnations.property.PropertyNetwork.MarketTab.FOR_SALE, null, nid, this)));
            rightAnchor = propX;
        }

        String histDate = data.getString("histDateStr");
        if (!histDate.isEmpty()) {
            int dw = font.width(histDate);
            if (rightAnchor - dw - 8 > tx + 110) {
                gg.drawString(font, histDate, rightAnchor - dw - 8, top + 14, data.getBoolean("calendarPaused") ? BAD : GOLD_ANTIQUE, false);
            }
        }
    }

    private void renderTabs(GuiGraphics gg, int mouseX, int mouseY) {
        boolean isAdmin = data.getBoolean("isAdmin");
        List<Object> tabEntries = new ArrayList<>();
        tabEntries.add(Tab.OVERVIEW);
        tabEntries.add("IDEOLOGY_BTN");
        tabEntries.add(Tab.POLICIES);
        tabEntries.add(Tab.AGRICULTURE);
        tabEntries.add(Tab.HISTORY);
        if (isAdmin) tabEntries.add(Tab.ADMIN);

        int tx = left + 10;
        int ty = top + 32;
        int tw = (panelW - 20 - (tabEntries.size() - 1) * 3) / tabEntries.size();
        int th = 17;

        for (int i = 0; i < tabEntries.size(); i++) {
            Object entry = tabEntries.get(i);
            int bx = tx + i * (tw + 3);
            boolean active = entry instanceof Tab t && t == activeTab;
            boolean hov = !pickingPreference && mouseX >= bx && mouseX < bx + tw && mouseY >= ty && mouseY < ty + th;

            Component lbl;
            Runnable onClick;
            if (entry instanceof Tab t) {
                lbl = Component.translatable("hn.politics.tab." + t.name().toLowerCase(Locale.ROOT));
                onClick = () -> activeTab = t;
            } else {
                lbl = Component.translatable("hn.politics.tab.ideology");
                onClick = () -> minecraft.setScreen(new IdeologySelectionScreen(this, data));
            }

            Hoi4Assets.drawTab(gg, bx, ty, tw, th, active, hov);
            gg.drawCenteredString(font, font.plainSubstrByWidth(lbl.getString(), tw - 6),
                    bx + tw / 2, ty + 4, active ? GOLD_BRIGHT : (hov ? IVORY : PARCHMENT));
            if (!pickingPreference) clicks.add(new RectAction(bx, ty, tw, th, onClick));
        }
    }

    // =========================================================================
    // TAB 1: NATIONAL POLITICAL OVERVIEW DASHBOARD
    // =========================================================================

    private record PieSlice(String id, int bps, int rgb) {}

    private void renderOverviewTab(GuiGraphics gg, int mouseX, int mouseY) {
        if (!data.hasUUID("nationId")) {
            gg.drawCenteredString(font, Component.translatable("historical_nations.no_nation"),
                    bodyX + bodyW / 2, bodyY + bodyH / 2 - 4, MUTED);
            return;
        }

        boolean compact = bodyH < 190;
        int gap = compact ? 4 : 6;
        int topRowH = compact ? Math.max(76, (int) (bodyH * 0.45)) : Math.max(96, (int) (bodyH * 0.44));
        int botRowY = bodyY + topRowH + gap;
        int botRowH = Math.max(74, bodyH - topRowH - gap);

        int col1W = (int) (bodyW * 0.37);
        int col2W = (int) (bodyW * 0.31);
        int col3W = bodyW - col1W - col2W - gap * 2;

        // Top-Left: State Leadership & Ruling Party (separate custom logo!)
        renderLeadershipCard(gg, bodyX, bodyY, col1W, topRowH, mouseX, mouseY);

        // Top-Center: Stability (0-100) & Legitimacy (0-100)
        renderStabilityLegitimacyCard(gg, bodyX + col1W + gap, bodyY, col2W, topRowH, mouseX, mouseY);

        // Top-Right: Elections, Parliament & Quick Actions
        renderElectionsParliamentCard(gg, bodyX + col1W + col2W + gap * 2, bodyY, col3W, topRowH, mouseX, mouseY);

        // Bottom-Left: HOI4 Ideological Popularity Pie Chart + Player/NPC Transparency
        int popW = (int) (bodyW * 0.52);
        int modW = bodyW - popW - gap;
        renderPopularityCard(gg, bodyX, botRowY, popW, botRowH, mouseX, mouseY);

        // Bottom-Right: Active Political Reform Banner + Active National Modifiers
        renderModifiersAndReformCard(gg, bodyX + popW + gap, botRowY, modW, botRowH, mouseX, mouseY);
    }

    private void renderLeadershipCard(GuiGraphics gg, int x, int y, int w, int h, int mx, int my) {
        drawCard(gg, x, y, w, h, Component.translatable("hn.politics.card.leadership"));
        boolean compact = h < 92;
        int cy = y + (compact ? 16 : 17);
        int rowStep = compact ? 16 : 18;
        int ix = x + 6;
        int iw = w - 12;

        // Head of State
        drawLeaderRow(gg, ix, cy, iw,
                Component.translatable(data.contains("monarchName") ? "hn.politics.role.monarch" : "hn.politics.role.head_of_state").getString(),
                data.getString("headOfStateName"),
                data.hasUUID("headOfStateId") ? data.getUUID("headOfStateId") : null);
        cy += rowStep;

        // Head of Government
        drawLeaderRow(gg, ix, cy, iw,
                Component.translatable("hn.politics.role.head_of_gov").getString(),
                data.getString("headOfGovName"),
                data.hasUUID("headOfGovId") ? data.getUUID("headOfGovId") : null);
        cy += rowStep;

        // Heir line if monarchy
        if (data.contains("monarchName")) {
            String heir = data.getString("heirName");
            String heirTxt = heir.isEmpty() ? Component.translatable("hn.politics.no_heir_warn").getString() : heir;
            gg.drawString(font, font.plainSubstrByWidth(
                    Component.translatable("hn.politics.role.heir").getString() + ": " + heirTxt, iw),
                    ix, cy, heir.isEmpty() ? BAD : PARCHMENT, false);
            cy += 10;
        }

        // Ruling Party Box (Explicitly separated from Ideology Emblem, displaying custom Party Logo & HEX Color!)
        int py = Math.min(cy + 2, y + h - 26);
        int ph = Math.max(22, y + h - py - 4);
        gg.fill(ix, py, ix + iw, py + ph, BG_STEEL);
        gg.renderOutline(ix, py, iw, ph, 0xFF3E4A56);

        String pId = data.getString("rulingPartyId");
        String pName = data.getString("rulingPartyName");
        String pColor = data.getString("rulingPartyColor");
        String pHash = data.getString("rulingPartyLogoHash");
        String pAbbr = data.getString("rulingPartyAbbr");
        String pIdeo = data.getString("rulingPartyIdeology");

        if (!pId.isEmpty() && !pName.isEmpty()) {
            int pRgb = PartyColorUtil.parseRgb(pColor, 0xD6B870);
            int logoSz = Math.min(22, ph - 4);
            // Party color emblem or uploaded custom party logo (kept distinct from State Ideology!)
            if (!pHash.isEmpty()) {
                PartyLogoRenderer.drawPartyLogoOrFallback(gg, font, null, pId, pHash, pIdeo, pAbbr, pColor,
                        ix + 4, py + (ph - logoSz) / 2, logoSz, true);
            } else {
                int lx = ix + 4;
                int ly = py + (ph - logoSz) / 2;
                gg.fill(lx, ly, lx + logoSz, ly + logoSz, 0xFF000000 | pRgb);
                gg.renderOutline(lx, ly, logoSz, logoSz, GOLD_ANTIQUE);
                String abbrTxt = pAbbr.isEmpty() ? pName.substring(0, Math.min(2, pName.length())).toUpperCase(Locale.ROOT)
                        : pAbbr.substring(0, Math.min(3, pAbbr.length())).toUpperCase(Locale.ROOT);
                gg.drawCenteredString(font, abbrTxt, lx + logoSz / 2, ly + (logoSz - 8) / 2, IVORY);
            }
            int ptx = ix + logoSz + 9;
            int ptw = iw - logoSz - 12;
            gg.drawString(font, font.plainSubstrByWidth(Component.translatable("hn.politics.ruling_party").getString(), ptw), ptx, py + 3, MUTED, false);
            gg.fill(ptx, py + 13, ptx + 3, py + 21, 0xFF000000 | pRgb);
            gg.drawString(font, font.plainSubstrByWidth(pName, ptw - 6), ptx + 6, py + 13, IVORY, false);
            if (ph >= 34 && !pIdeo.isEmpty()) {
                String piLbl = Component.translatable("hn.ideology." + pIdeo.toLowerCase(Locale.ROOT) + ".title").getString();
                String sub = (pAbbr.isEmpty() ? "" : "[" + pAbbr + "]  ") + piLbl;
                gg.drawString(font, font.plainSubstrByWidth(sub, ptw), ptx, py + 24, PARCHMENT, false);
            }
        } else {
            gg.drawString(font, Component.translatable("hn.politics.ruling_party"), ix + 5, py + 3, MUTED, false);
            gg.drawString(font, Component.translatable("hn.politics.no_ruling_party"), ix + 5, py + 13, PARCHMENT, false);
        }
    }

    private void drawLeaderRow(GuiGraphics gg, int x, int y, int w, String role, String name, UUID playerId) {
        PlayerSkinResolver.drawFace(gg, minecraft, playerId, name, x, y + 1, 14);
        gg.renderOutline(x, y + 1, 14, 14, GOLD_BORDER);
        gg.drawString(font, font.plainSubstrByWidth(role, w - 18), x + 18, y, MUTED, false);
        gg.drawString(font, font.plainSubstrByWidth(name.isEmpty() ? "—" : name, w - 18), x + 18, y + 9, IVORY, false);
    }

    private void renderStabilityLegitimacyCard(GuiGraphics gg, int x, int y, int w, int h, int mx, int my) {
        drawCard(gg, x, y, w, h, Component.translatable("hn.politics.card.vitals"));
        boolean compact = h < 92;
        int ix = x + 6;
        int iw = w - 12;
        int cy = y + (compact ? 16 : 19);

        // National Stability (0-100)
        int stab = data.getInt("stability");
        drawMetricGauge(gg, ix, cy, iw, Hoi4Assets.ICON_STABILITY, 27, 24,
                Component.translatable("hn.politics.stability").getString(), stab,
                data.getList("stabilityFactors", Tag.TAG_COMPOUND));
        cy += compact ? 27 : 34;

        // Government Legitimacy (0-100)
        int legit = data.getInt("legitimacy");
        drawMetricGauge(gg, ix, cy, iw, Hoi4Assets.ICON_POL_POWER, 27, 27,
                Component.translatable("hn.politics.legitimacy").getString(), legit,
                data.getList("legitimacyFactors", Tag.TAG_COMPOUND));

        // Economic Model & Constitution version footer
        if (h >= 84) {
            int fy = y + h - 12;
            String econStr = Component.translatable("hn.ideology.econ." + data.getString("economicModel").toLowerCase(Locale.ROOT)).getString();
            gg.drawString(font, font.plainSubstrByWidth(econStr, iw), ix, fy, PARCHMENT, false);
        }
    }

    private void drawMetricGauge(GuiGraphics gg, int x, int y, int w, ResourceLocation icon, int tw, int th,
                                 String label, int score, ListTag factors) {
        RenderSystem.enableBlend();
        gg.blit(icon, x, y + 1, 13, 13, 0, 0, tw, th, tw, th);
        RenderSystem.disableBlend();

        int col = score >= 65 ? GOOD : (score >= 40 ? WARN : BAD);
        String valStr = score + "%";
        gg.drawString(font, font.plainSubstrByWidth(label, w - font.width(valStr) - 20), x + 17, y + 3, IVORY, false);
        gg.drawString(font, valStr, x + w - font.width(valStr), y + 3, col, true);

        int barY = y + 16;
        int barH = 9;
        gg.fill(x, barY, x + w, barY + barH, BG_STEEL);
        int fillW = (int) Math.round((w - 2) * (Math.max(0, Math.min(100, score)) / 100.0));
        gg.fill(x + 1, barY + 1, x + 1 + fillW, barY + barH - 1, col);
        gg.renderOutline(x, barY, w, barH, GOLD_BORDER);

        // Detailed calculation breakdown tooltip!
        List<Component> tip = new ArrayList<>();
        tip.add(Component.literal(label + ": " + score + " / 100").withStyle(ChatFormatting.GOLD));
        for (int i = 0; i < factors.size(); i++) {
            CompoundTag f = factors.getCompound(i);
            double d = f.getDouble("delta");
            String sign = d >= 0 ? "+" : "";
            String arg = f.getString("arg");
            Component line = Component.translatable(f.getString("key"), arg)
                    .append(Component.literal(String.format(Locale.ROOT, ": %s%.1f", sign, d))
                            .withStyle(d >= 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
            tip.add(line);
        }
        tips.add(new HoverTip(x, y, w, 26, tip));
    }

    private void renderElectionsParliamentCard(GuiGraphics gg, int x, int y, int w, int h, int mx, int my) {
        drawCard(gg, x, y, w, h, Component.translatable("hn.politics.card.institutions"));
        CompoundTag elec = data.getCompound("election");
        int ix = x + 6;
        int iw = w - 12;
        int cy = y + 18;

        String pMode = elec.getString("policyMode");
        if (pMode.isBlank()) pMode = "OPTIONAL";
        int pCol = "MANDATORY".equals(pMode) ? GOOD : ("DISABLED".equals(pMode) ? BAD : WARN);
        gg.drawString(font, font.plainSubstrByWidth(
                Component.translatable("hn.ideology.election_mode." + pMode.toLowerCase(Locale.ROOT)).getString(), iw),
                ix, cy, pCol, false);
        cy += 11;

        boolean active = elec.getBoolean("active");
        boolean overdue = elec.getBoolean("overdue");
        long nextMs = elec.getLong("nextMs");
        String schedTxt;
        int schedCol;
        if (active) {
            schedTxt = Component.translatable("hn.politics.election.active", elec.getString("phase")).getString();
            schedCol = GOLD_BRIGHT;
        } else if (overdue) {
            schedTxt = Component.translatable("hn.politics.election.overdue").getString();
            schedCol = BAD;
        } else if (nextMs > 0L) {
            schedTxt = Component.translatable("hn.politics.election.next", SHORT_DATE.format(Instant.ofEpochMilli(nextMs))).getString();
            schedCol = PARCHMENT;
        } else {
            schedTxt = Component.translatable("hn.politics.election.none_scheduled").getString();
            schedCol = MUTED;
        }
        gg.drawString(font, font.plainSubstrByWidth(schedTxt, iw), ix, cy, schedCol, false);
        cy += 12;

        // Parliament composition summary
        if (elec.getBoolean("hasParliament")) {
            int filled = elec.getInt("filledSeats");
            int total = Math.max(1, elec.getInt("totalSeats"));
            String cab = elec.getString("cabinetStatus");
            gg.drawString(font, font.plainSubstrByWidth(
                    Component.translatable("hn.politics.parliament_seats", filled, total, cab).getString(), iw),
                    ix, cy, IVORY, false);
            cy += 11;
            // Mini proportional party seat bar
            gg.fill(ix, cy, ix + iw, cy + 6, BG_STEEL);
            ListTag parties = elec.getList("parties", Tag.TAG_COMPOUND);
            int curBx = ix + 1;
            int barInnerW = iw - 2;
            for (int i = 0; i < parties.size(); i++) {
                CompoundTag p = parties.getCompound(i);
                int seats = p.getInt("seats");
                if (seats <= 0) continue;
                int segW = Math.max(2, (int) Math.round((double) seats / total * barInnerW));
                int rgb = PartyColorUtil.parseRgb(p.getString("color"), 0xD6B870);
                gg.fill(curBx, cy + 1, Math.min(ix + iw - 1, curBx + segW), cy + 5, 0xFF000000 | rgb);
                curBx += segW;
            }
            gg.renderOutline(ix, cy, iw, 6, GOLD_BORDER);
        } else {
            gg.drawString(font, Component.translatable("hn.politics.no_parliament"), ix, cy, MUTED, false);
        }

        // Bottom quick buttons:
        // Row 1 (3 compact buttons): Parties | Ballot | Results (preserving 100% access to legacy civic views!)
        // Row 2 (2 primary buttons): Ideology | Parliament
        UUID nid = data.hasUUID("nationId") ? data.getUUID("nationId") : null;
        boolean compact = h < 96;
        int btnH = compact ? 13 : 15;
        int subH = compact ? 12 : 14;
        int by2 = y + h - btnH - 4;
        int by1 = by2 - subH - 3;

        if (nid != null && by1 >= cy + 8) {
            int g3 = 3;
            int w3 = (iw - g3 * 2) / 3;
            int x1 = ix;
            int x2 = ix + w3 + g3;
            int x3 = x2 + w3 + g3;
            int w3Last = (ix + iw) - x3;
            boolean hp = !pickingPreference && mx >= x1 && mx < x1 + w3 && my >= by1 && my < by1 + subH;
            boolean hb = !pickingPreference && mx >= x2 && mx < x2 + w3 && my >= by1 && my < by1 + subH;
            boolean hr = !pickingPreference && mx >= x3 && mx < x3 + w3Last && my >= by1 && my < by1 + subH;
            drawBtn(gg, x1, by1, w3, subH, Component.translatable("hn.politics.btn.parties"), hp, false, false);
            drawBtn(gg, x2, by1, w3, subH, Component.translatable("hn.politics.btn.ballot"), hb, false, false);
            drawBtn(gg, x3, by1, w3Last, subH, Component.translatable("hn.politics.btn.results"), hr, false, false);
            if (!pickingPreference) {
                clicks.add(new RectAction(x1, by1, w3, subH, () -> PoliticalScreen.openDossier(dev.zeorez.historicalnations.gui.PanelQuery.View.PARTIES, nid, this)));
                clicks.add(new RectAction(x2, by1, w3, subH, () -> PoliticalScreen.openDossier(dev.zeorez.historicalnations.gui.PanelQuery.View.BALLOT, nid, this)));
                clicks.add(new RectAction(x3, by1, w3Last, subH, () -> PoliticalScreen.openDossier(dev.zeorez.historicalnations.gui.PanelQuery.View.RESULTS, nid, this)));
            }
        }

        int bw = (iw - 4) / 2;
        boolean h1 = !pickingPreference && mx >= ix && mx < ix + bw && my >= by2 && my < by2 + btnH;
        drawBtn(gg, ix, by2, bw, btnH, Component.translatable("hn.politics.btn.change_ideology"), h1, false, true);
        if (!pickingPreference) clicks.add(new RectAction(ix, by2, bw, btnH, () -> minecraft.setScreen(new IdeologySelectionScreen(this, data))));

        int b2x = ix + bw + 4;
        boolean h2 = !pickingPreference && mx >= b2x && mx < b2x + bw && my >= by2 && my < by2 + btnH;
        drawBtn(gg, b2x, by2, bw, btnH, Component.translatable("hn.politics.btn.parliament"), h2, false, false);
        if (!pickingPreference) {
            clicks.add(new RectAction(b2x, by2, bw, btnH, () -> {
                if (minecraft.player != null && minecraft.player.connection != null) {
                    minecraft.player.connection.sendCommand("parliament");
                }
            }));
        }
    }

    private void renderPopularityCard(GuiGraphics gg, int x, int y, int w, int h, int mx, int my) {
        drawCard(gg, x, y, w, h, Component.translatable("hn.politics.card.popularity"));
        CompoundTag pop = data.getCompound("popularity");
        CompoundTag totalBps = pop.getCompound("totalBps");
        CompoundTag playerBps = pop.getCompound("playerBps");
        CompoundTag npcBps = pop.getCompound("npcBps");
        CompoundTag trendBps = pop.getCompound("trendBps");
        int realPlayers = pop.getInt("realPlayers");
        int npcCount = pop.getInt("npcCount");

        // Build sorted slice list
        List<PieSlice> slices = new ArrayList<>();
        for (String k : totalBps.getAllKeys()) {
            int bps = totalBps.getInt(k);
            if (bps <= 0) continue;
            CompoundTag def = findIdeology(k);
            int rgb = def != null ? PartyColorUtil.parseRgb(def.getString("colorHex"), 0x7D848A) : 0x7D848A;
            slices.add(new PieSlice(k, bps, rgb));
        }
        slices.sort(Comparator.comparingInt(PieSlice::bps).reversed().thenComparing(PieSlice::id));

        // 1. HOI4 Circular Pie / Donut Chart on the left
        int chartR = Math.max(18, Math.min(34, (h - 46) / 2));
        int chartCx = x + 10 + chartR;
        int chartCy = y + 16 + (h - 44) / 2;
        drawDonutPieChart(gg, chartCx, chartCy, chartR, chartR * 0.46f, slices);
        gg.drawCenteredString(font, "100%", chartCx, chartCy - 4, GOLD_BRIGHT);

        // Transparent Real-Player vs Simulated-NPC hover breakdown on the chart!
        List<Component> chartTip = new ArrayList<>();
        chartTip.add(Component.translatable("hn.politics.pop.tooltip_title").withStyle(ChatFormatting.GOLD));
        chartTip.add(Component.translatable("hn.politics.pop.real_players", realPlayers).withStyle(ChatFormatting.GREEN));
        chartTip.add(Component.translatable("hn.politics.pop.sim_npcs", npcCount).withStyle(ChatFormatting.AQUA));
        for (PieSlice s : slices) {
            String name = Component.translatable("hn.ideology." + s.id.toLowerCase(Locale.ROOT) + ".title").getString();
            double totPct = s.bps / 100.0;
            double pPct = playerBps.getInt(s.id) / 100.0;
            double nPct = npcBps.getInt(s.id) / 100.0;
            chartTip.add(Component.literal(String.format(Locale.ROOT, "%s: %.1f%% (Players: %.1f%% | NPC Est: %.1f%%)",
                    name, totPct, pPct, nPct)).withStyle(ChatFormatting.GRAY));
        }
        tips.add(new HoverTip(chartCx - chartR, chartCy - chartR, chartR * 2, chartR * 2, chartTip));

        // 2. Legend beside the chart
        int lx = chartCx + chartR + 10;
        int lw = x + w - lx - 6;
        int ly = y + 17;
        int rowStep = h < 92 ? 10 : 11;
        int maxRows = Math.max(3, (h - 44) / rowStep);
        for (int i = 0; i < Math.min(slices.size(), maxRows); i++) {
            PieSlice s = slices.get(i);
            gg.fill(lx, ly + 1, lx + 7, ly + 8, 0xFF000000 | s.rgb);
            gg.renderOutline(lx, ly + 1, 7, 7, 0xFF10151A);
            String title = Component.translatable("hn.ideology." + s.id.toLowerCase(Locale.ROOT) + ".title").getString();
            String pct = String.format(Locale.ROOT, "%.1f%%", s.bps / 100.0);
            int tr = trendBps.getInt(s.id);
            String trStr = tr > 0 ? String.format(Locale.ROOT, " +%.1f", tr / 100.0)
                    : (tr < 0 ? String.format(Locale.ROOT, " %.1f", tr / 100.0) : "");
            int rightW = font.width(pct + trStr);
            gg.drawString(font, font.plainSubstrByWidth(title, Math.max(20, lw - rightW - 14)), lx + 10, ly + 1, IVORY, false);
            gg.drawString(font, pct, lx + lw - rightW, ly + 1, GOLD_BRIGHT, false);
            if (!trStr.isEmpty()) {
                gg.drawString(font, trStr, lx + lw - font.width(trStr), ly + 1, tr > 0 ? GOOD : BAD, false);
            }
            ly += rowStep;
        }

        // 3. Ruling vs Opposition vs Independent stacked bar + Data Source Transparency strip + Preference button
        int barY = y + h - 25;
        int barW = w - 12;
        int rBps = pop.getInt("rulingBps");
        int oBps = pop.getInt("oppBps");
        int rW = (int) Math.round(barW * (rBps / 10000.0));
        int oW = (int) Math.round(barW * (oBps / 10000.0));
        gg.fill(x + 6, barY, x + 6 + rW, barY + 4, GOOD);
        gg.fill(x + 6 + rW, barY, x + 6 + rW + oW, barY + 4, BAD);
        gg.fill(x + 6 + rW + oW, barY, x + 6 + barW, barY + 4, 0xFF5D6A75);
        gg.renderOutline(x + 6, barY, barW, 4, GOLD_BORDER);

        int footY = y + h - 18;
        String srcSummary = Component.translatable("hn.politics.pop.footer", realPlayers, npcCount).getString();
        boolean canPref = data.getBoolean("isCitizen");
        int prefBtnW = canPref ? Math.min(72, Math.max(54, w / 3)) : 0;
        gg.drawString(font, font.plainSubstrByWidth(srcSummary, Math.max(20, barW - prefBtnW - 6)), x + 6, footY + 3, MUTED, false);

        if (canPref) {
            int pbx = x + w - prefBtnW - 6;
            boolean phov = !pickingPreference && mx >= pbx && mx < pbx + prefBtnW && my >= footY && my < footY + 14;
            drawBtn(gg, pbx, footY, prefBtnW, 14, Component.translatable("hn.politics.btn.my_stance"), phov, false, false);
            if (!pickingPreference) clicks.add(new RectAction(pbx, footY, prefBtnW, 14, () -> pickingPreference = true));
        }
    }

    private void drawDonutPieChart(GuiGraphics gg, int cx, int cy, float outerR, float innerR, List<PieSlice> slices) {
        gg.flush();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Matrix4f mat = gg.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);

        // Dark outer shadow halo + antique gold rim ring
        addRing(buf, mat, cx, cy, outerR + 2.5f, outerR + 1.2f, 0, (float) (Math.PI * 2), 64, 0xCC0A0E12);
        addRing(buf, mat, cx, cy, outerR + 1.4f, outerR, 0, (float) (Math.PI * 2), 64, 0xFFD4B568);

        // Draw proportional ideology arcs cleanly (zero reflection!)
        double angle = -Math.PI / 2.0;
        for (PieSlice s : slices) {
            double sweep = (s.bps() / 10000.0) * Math.PI * 2.0;
            int segs = Math.max(3, (int) Math.ceil(sweep / (Math.PI * 2.0) * 96));
            addRing(buf, mat, cx, cy, outerR, innerR, (float) angle, (float) (angle + sweep), segs, 0xFF000000 | s.rgb());
            angle += sweep;
        }

        // Inner antique gold ring & dark steel center disc
        addRing(buf, mat, cx, cy, innerR + 1.1f, innerR, 0, (float) (Math.PI * 2), 48, 0xFFC5A358);
        addRing(buf, mat, cx, cy, innerR, 0.0f, 0, (float) (Math.PI * 2), 48, BG_STEEL);

        BufferUploader.drawWithShader(buf.end());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void addRing(BufferBuilder buf, Matrix4f mat, float cx, float cy,
                                float rOut, float rIn, float a0, float a1, int segs, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        for (int i = 0; i < segs; i++) {
            float t0 = a0 + (a1 - a0) * i / segs;
            float t1 = a0 + (a1 - a0) * (i + 1) / segs;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0);
            float c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            float ox0 = cx + c0 * rOut, oy0 = cy + s0 * rOut;
            float ox1 = cx + c1 * rOut, oy1 = cy + s1 * rOut;
            float ix0 = cx + c0 * rIn, iy0 = cy + s0 * rIn;
            float ix1 = cx + c1 * rIn, iy1 = cy + s1 * rIn;

            buf.vertex(mat, ix0, iy0, 0).color(r, g, b, a).endVertex();
            buf.vertex(mat, ox0, oy0, 0).color(r, g, b, a).endVertex();
            buf.vertex(mat, ox1, oy1, 0).color(r, g, b, a).endVertex();

            buf.vertex(mat, ix0, iy0, 0).color(r, g, b, a).endVertex();
            buf.vertex(mat, ox1, oy1, 0).color(r, g, b, a).endVertex();
            buf.vertex(mat, ix1, iy1, 0).color(r, g, b, a).endVertex();
        }
    }

    private void renderModifiersAndReformCard(GuiGraphics gg, int x, int y, int w, int h, int mx, int my) {
        drawCard(gg, x, y, w, h, Component.translatable("hn.politics.card.modifiers"));
        int ix = x + 6;
        int iw = w - 12;
        int cy = y + 17;

        // Active Political Reform Banner if any
        if (data.contains("activeReform", Tag.TAG_COMPOUND)) {
            CompoundTag ref = data.getCompound("activeReform");
            int bh = 30;
            gg.fill(ix, cy, ix + iw, cy + bh, OLIVE_FILL);
            gg.renderOutline(ix, cy, iw, bh, GOLD_BRIGHT);
            String target = ref.getString("TargetIdeo");
            String status = ref.getString("Status");
            long nowHist = data.getLong("currentHistSec");
            long remDays = "TRANSITIONING".equals(status)
                    ? Math.max(0L, (ref.getLong("Completes") - nowHist + 86_399L) / 86_400L) : 0L;
            String head = Component.translatable("hn.politics.reform_banner",
                    Component.translatable("hn.ideology." + target.toLowerCase(Locale.ROOT) + ".title"), status).getString();
            gg.drawString(font, font.plainSubstrByWidth(head, iw - 6), ix + 4, cy + 3, GOLD_BRIGHT, false);

            if ("TRANSITIONING".equals(status)) {
                long dur = Math.max(1L, ref.getLong("TransDur"));
                double pct = Math.max(0.0, Math.min(1.0, (double) Math.max(0L, nowHist - ref.getLong("TransStart")) / dur));
                gg.fill(ix + 4, cy + 16, ix + iw - 54, cy + 23, BG_STEEL);
                gg.fill(ix + 5, cy + 17, ix + 5 + (int) ((iw - 60) * pct), cy + 22, GOLD_ANTIQUE);
                gg.drawString(font, remDays + "d", ix + iw - 48, cy + 15, IVORY, false);
            } else {
                gg.drawString(font, font.plainSubstrByWidth(
                        Component.translatable("hn.ideology.reform_status." + status.toLowerCase(Locale.ROOT)).getString(), iw - 58),
                        ix + 4, cy + 16, PARCHMENT, false);
            }

            if (data.getBoolean("canReform") && !pickingPreference) {
                int cbx = ix + iw - 42;
                boolean ch = mx >= cbx && mx < cbx + 38 && my >= cy + 14 && my < cy + 26;
                drawBtn(gg, cbx, cy + 14, 38, 12, Component.translatable("gui.cancel"), ch, false, false);
                clicks.add(new RectAction(cbx, cy + 14, 38, 12, () -> sendOp(Op.CANCEL_REFORM, "", "", "", "")));
            }
            cy += bh + 4;
        }

        // Scrollable Active Modifiers list
        int listH = Math.max(30, y + h - cy - 5);
        CompoundTag mods = data.getCompound("modifiers");
        CompoundTag totals = mods.getCompound("Totals");
        CompoundTag statuses = mods.getCompound("Statuses");
        ListTag contribs = mods.getList("Contributions", Tag.TAG_COMPOUND);

        List<ModifierType> activeTypes = new ArrayList<>();
        for (ModifierType mt : ModifierType.values()) {
            if (Math.abs(totals.getDouble(mt.name())) >= 1e-5) activeTypes.add(mt);
        }

        modMaxScroll = Math.max(0, activeTypes.size() * 13 - listH + 4);
        modScroll = Math.max(0, Math.min(modScroll, modMaxScroll));

        gg.enableScissor(ix, cy, ix + iw, cy + listH);
        if (activeTypes.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.ideology.none_modifiers"), ix + 4, cy + 4, MUTED, false);
        } else {
            int ry = cy - modScroll;
            for (ModifierType mt : activeTypes) {
                if (ry + 12 >= cy && ry <= cy + listH) {
                    double v = totals.getDouble(mt.name());
                    String st = statuses.getString(mt.name());
                    boolean apiOnly = "EXTERNAL_API_ONLY".equals(st);
                    gg.fill(ix, ry, ix + iw - 5, ry + 11, BG_STEEL);
                    String valTxt = mt.formatSigned(v);
                    int vw = font.width(valTxt);
                    String lbl = Component.translatable(mt.titleKey).getString() + (apiOnly ? " [API]" : "");
                    gg.drawString(font, font.plainSubstrByWidth(lbl, iw - vw - 14), ix + 3, ry + 2, IVORY, false);
                    gg.drawString(font, valTxt, ix + iw - vw - 8, ry + 2, apiOnly ? MUTED : (mt.isBeneficial(v) ? GOOD : BAD), false);

                    // Tooltip listing exact deduplicated contributions
                    List<Component> tip = new ArrayList<>();
                    tip.add(Component.translatable(mt.titleKey).withStyle(ChatFormatting.GOLD));
                    tip.add(Component.translatable(mt.hookKey).withStyle(ChatFormatting.GRAY));
                    for (int i = 0; i < contribs.size(); i++) {
                        CompoundTag c = contribs.getCompound(i);
                        if (mt.name().equals(c.getString("Type"))) {
                            double cv = c.getDouble("Val");
                            tip.add(Component.literal(" • ").append(Component.translatable(c.getString("Key")))
                                    .append(Component.literal(": " + mt.formatSigned(cv))
                                            .withStyle(mt.isBeneficial(cv) ? ChatFormatting.GREEN : ChatFormatting.RED)));
                        }
                    }
                    tip.add(Component.translatable("hn.ideology.mod_status." + st.toLowerCase(Locale.ROOT))
                            .withStyle(apiOnly ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
                    tips.add(new HoverTip(ix, Math.max(ry, cy), iw - 5, 11, tip));
                }
                ry += 13;
            }
        }
        gg.disableScissor();
        drawScrollbar(gg, ix + iw - 3, cy, listH, modScroll, modMaxScroll);
    }

    // =========================================================================
    // TAB 2: NATIONAL POLICIES & CONSTITUTION (15 DOMAINS)
    // =========================================================================

    private void renderPoliciesTab(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH, BG_STEEL);
        gg.renderOutline(bodyX, bodyY, bodyW, bodyH, GOLD_BORDER);

        CompoundTag polRoot = data.getCompound("policies");
        CompoundTag activeMap = polRoot.getCompound("active");
        ListTag domains = polRoot.getList("domains", Tag.TAG_COMPOUND);
        boolean canEdit = data.getBoolean("canReform");

        int rowH = 34;
        policyMaxScroll = Math.max(0, domains.size() * (rowH + 4) - bodyH + 10);
        policyScroll = Math.max(0, Math.min(policyScroll, policyMaxScroll));

        gg.enableScissor(bodyX + 1, bodyY + 1, bodyX + bodyW - 1, bodyY + bodyH - 1);
        int y = bodyY + 5 - policyScroll;
        for (int i = 0; i < domains.size(); i++) {
            CompoundTag dom = domains.getCompound(i);
            if (y + rowH >= bodyY && y <= bodyY + bodyH) {
                int rx = bodyX + 6;
                int rw = bodyW - 16;
                String domId = dom.getString("id");
                String activeOpt = activeMap.getString(domId);

                gg.fill(rx, y, rx + rw, y + rowH, CARD_DARK);
                gg.renderOutline(rx, y, rw, rowH, dom.getBoolean("constitutional") ? GOLD_BORDER : 0xFF3E4B56);

                String domTitle = Component.translatable(dom.getString("titleKey")).getString();
                gg.drawString(font, domTitle, rx + 6, y + 4, dom.getBoolean("constitutional") ? GOLD_BRIGHT : IVORY, false);

                ListTag opts = dom.getList("options", Tag.TAG_COMPOUND);
                if (!opts.isEmpty()) {
                    int gap = 4;
                    int ow = Math.min(132, (rw - 12 - gap * (opts.size() - 1)) / opts.size());
                    int ox = rx + 6;
                    int oy = y + 15;
                    for (int j = 0; j < opts.size(); j++) {
                        CompoundTag opt = opts.getCompound(j);
                        String oid = opt.getString("id");
                        boolean isAct = oid.equalsIgnoreCase(activeOpt);
                        boolean compat = opt.getBoolean("compatible");
                        boolean hov = !pickingPreference && mouseX >= ox && mouseX < ox + ow
                                && mouseY >= Math.max(oy, bodyY) && mouseY < Math.min(oy + 15, bodyY + bodyH);

                        int fill = isAct ? OLIVE_FILL : (!compat ? LOCK_BG : (hov ? CARD_HOVER : BG_STEEL));
                        int border = isAct ? GOLD_BRIGHT : (!compat ? 0xFF333940 : (hov ? GOLD_ANTIQUE : 0xFF4A5662));
                        gg.fill(ox, oy, ox + ow, oy + 15, fill);
                        gg.renderOutline(ox, oy, ow, 15, border);
                        String lbl = (!compat ? "[X] " : "") + Component.translatable(opt.getString("titleKey")).getString();
                        gg.drawCenteredString(font, font.plainSubstrByWidth(lbl, ow - 4), ox + ow / 2, oy + 4,
                                isAct ? GOLD_BRIGHT : (!compat ? LOCK_TEXT : IVORY));

                        // Rich policy option tooltip with whitelisted modifiers
                        List<Component> tip = new ArrayList<>();
                        tip.add(Component.translatable(opt.getString("titleKey")).withStyle(ChatFormatting.GOLD));
                        tip.add(Component.translatable(opt.getString("descKey")).withStyle(ChatFormatting.GRAY));
                        CompoundTag oMods = opt.getCompound("modifiers");
                        for (String mk : oMods.getAllKeys()) {
                            ModifierType mt = ModifierType.parse(mk);
                            if (mt != null) {
                                double v = oMods.getDouble(mk);
                                tip.add(Component.literal(mt.formatSigned(v) + " ")
                                        .append(Component.translatable(mt.titleKey))
                                        .withStyle(mt.isBeneficial(v) ? ChatFormatting.GREEN : ChatFormatting.RED));
                            }
                        }
                        if (!compat) {
                            tip.add(Component.translatable("hn.policy.incompatible_lock").withStyle(ChatFormatting.RED));
                        } else if (!isAct && canEdit) {
                            tip.add(Component.translatable("hn.policy.click_enact", opt.getInt("stabCost")).withStyle(ChatFormatting.YELLOW));
                            clicks.add(new RectAction(ox, Math.max(oy, bodyY), ow, 15,
                                    () -> sendOp(Op.SET_POLICY, domId, oid, "", "")));
                        }
                        tips.add(new HoverTip(ox, Math.max(oy, bodyY), ow, 15, tip));
                        ox += ow + gap;
                    }
                }
            }
            y += rowH + 4;
        }
        gg.disableScissor();
        drawScrollbar(gg, bodyX + bodyW - 5, bodyY + 2, bodyH - 4, policyScroll, policyMaxScroll);
    }

    // =========================================================================
    // TAB 3: NATIONAL AGRICULTURAL ECONOMY OVERVIEW (SECTION 16)
    // =========================================================================

    private void renderAgricultureTab(GuiGraphics gg, int mouseX, int mouseY) {
        if (!data.hasUUID("nationId")) {
            gg.drawCenteredString(font, Component.translatable("historical_nations.no_nation"),
                    bodyX + bodyW / 2, bodyY + bodyH / 2 - 4, MUTED);
            return;
        }
        CompoundTag ag = data.getCompound("agriculture");
        int gap = 6;
        int topH = 42;
        int botY = bodyY + topH + gap;
        int botH = Math.max(80, bodyH - topH - gap);

        // Top KPI Strip: Enterprises | FARM Plots & Quarters | Area Breakdown | Workforce & Machinery
        int kw = (bodyW - gap * 3) / 4;
        drawAgriTile(gg, bodyX, bodyY, kw, topH,
                Component.translatable("hn.agriculture.nat.enterprises").getString(),
                String.valueOf(ag.getInt("enterpriseCount")),
                ag.getInt("farmPlots") + "P / " + ag.getInt("farmQuarters") + "Q", GOLD_BRIGHT);

        int totalArea = ag.getInt("areaPrivate") + ag.getInt("areaMunicipal") + ag.getInt("areaState") + ag.getInt("areaCollective");
        drawAgriTile(gg, bodyX + kw + gap, bodyY, kw, topH,
                Component.translatable("hn.agriculture.nat.area").getString(),
                totalArea + " m²",
                "P:" + fmtArea(ag.getInt("areaPrivate")) + " M:" + fmtArea(ag.getInt("areaMunicipal"))
                        + " S:" + fmtArea(ag.getInt("areaState")) + " C:" + fmtArea(ag.getInt("areaCollective")), IVORY);

        drawAgriTile(gg, bodyX + (kw + gap) * 2, bodyY, kw, topH,
                Component.translatable("hn.agriculture.nat.workforce_mach").getString(),
                ag.getInt("workers") + " NPC / " + ag.getInt("machines") + " M",
                Component.translatable("hn.agriculture.nat.crop_live_short", ag.getLong("totalCrops"), ag.getLong("totalLivestock")).getString(), GOOD);

        String reserveMain = ag.getInt("totalDepots") == 0
                ? Component.translatable("hn.agriculture.unavailable").getString()
                : (ag.getLong("foodReserveUnits") + " u");
        String reserveSub = Component.translatable("hn.agriculture.ui.depots_short",
                ag.getInt("loadedDepots"), ag.getInt("totalDepots"), ag.getInt("maxDepots")).getString();
        drawAgriTile(gg, bodyX + (kw + gap) * 3, bodyY, bodyW - (kw + gap) * 3, topH,
                Component.translatable("hn.agriculture.nat.food_reserves").getString(),
                reserveMain, reserveSub, ag.getInt("loadedDepots") < ag.getInt("totalDepots") ? WARN : GOLD_ANTIQUE);

        // Bottom-Left: Economy, Trade, Policy, Modifiers & Seasonal Climate
        int leftW = (int) (bodyW * 0.50);
        int rightW = bodyW - leftW - gap;
        drawCard(gg, bodyX, botY, leftW, botH, Component.translatable("hn.agriculture.nat.card_economy"));
        int lx = bodyX + 6, lw = leftW - 12, ly = botY + 17;
        int btnY = botY + botH - 20;
        int rowStep = Math.max(10, Math.min(13, (btnY - 3 - ly) / 8));

        String polId = ag.getString("agriPolicyId");
        String polTitle = polId.isBlank() ? "—" : Component.translatable("hn.policy.opt." + polId.toLowerCase(Locale.ROOT) + ".title").getString();
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.policy", polTitle, GOLD_BRIGHT);
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.mods_crop_yield",
                String.format(Locale.ROOT, "%+.0f%% / %+.0f%%", ag.getDouble("cropMod") * 100.0, ag.getDouble("yieldMod") * 100.0), GOOD);
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.mods_live_npc",
                String.format(Locale.ROOT, "%+.0f%% / %+.0f%%", ag.getDouble("livestockMod") * 100.0, ag.getDouble("npcMod") * 100.0), GOOD);
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.mods_fuel_exp",
                String.format(Locale.ROOT, "%+.0f%% / %+.0f%%", ag.getDouble("fuelMod") * 100.0, ag.getDouble("exportMod") * 100.0), PARCHMENT);
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.crops_bonus",
                ag.getLong("totalCrops") + " (+" + ag.getLong("totalBonus") + ")", IVORY);
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.exports",
                Component.translatable("hn.agriculture.ui.items_val", ag.getLong("exportedItems"), ag.getLong("exportValue")).getString(), GOOD);
        ly = drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.imports",
                Component.translatable("hn.agriculture.ui.items_val", ag.getLong("importedItems"), ag.getLong("importValue")).getString(), PARCHMENT);

        if (ag.getBoolean("climateAvailable")) {
            CompoundTag cli = ag.getCompound("climate");
            String cliTxt = cli.getString("season") + " • " + String.format(Locale.ROOT, "%.1f°C", cli.getDouble("tempC"))
                    + " • " + String.format(Locale.ROOT, "%.0f%%", cli.getDouble("suitability") * 100.0);
            drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.climate", cliTxt, cli.getBoolean("frost") ? BAD : GOOD);
        } else {
            drawAgriKvStep(gg, lx, ly, lw, rowStep, btnY - 2, "hn.agriculture.nat.climate",
                    Component.translatable("hn.agriculture.unavailable").getString(), MUTED);
        }

        // Open current-plot Farm Management button at bottom of left card
        boolean openHov = !pickingPreference && mouseX >= lx && mouseX < lx + lw && mouseY >= btnY && mouseY < btnY + 15;
        drawBtn(gg, lx, btnY, lw, 15, Component.translatable("hn.agriculture.nat.open_farm_gui"), openHov, false, true);
        if (!pickingPreference) {
            clicks.add(new RectAction(lx, btnY, lw, 15, () ->
                    dev.zeorez.historicalnations.agriculture.AgricultureNetwork.sendToServer(
                            new dev.zeorez.historicalnations.agriculture.AgricultureNetwork.Request(
                                    dev.zeorez.historicalnations.agriculture.AgricultureNetwork.Op.REFRESH, null, "", "", "", ++serial))));
        }

        // Bottom-Right: Registered Agricultural Enterprises Directory
        int rx = bodyX + leftW + gap;
        drawCard(gg, rx, botY, rightW, botH, Component.translatable("hn.agriculture.nat.card_enterprises"));
        ListTag ents = ag.getList("enterprises", Tag.TAG_COMPOUND);
        if (ents.isEmpty()) {
            gg.drawCenteredString(font, Component.translatable("hn.agriculture.nat.no_enterprises"),
                    rx + rightW / 2, botY + botH / 2 - 4, MUTED);
            return;
        }

        int listX = rx + 5, listY = botY + 17, listW = rightW - 12, listH = botH - 22;
        agriMaxScroll = Math.max(0, ents.size() * 28 - listH);
        agriScroll = Math.max(0, Math.min(agriScroll, agriMaxScroll));

        gg.enableScissor(listX, listY, listX + listW, listY + listH);
        int ry = listY - agriScroll;
        for (int i = 0; i < ents.size(); i++) {
            CompoundTag e = ents.getCompound(i);
            if (ry + 26 >= listY && ry <= listY + listH) {
                boolean hov = !pickingPreference && mouseX >= listX && mouseX < listX + listW - 4
                        && mouseY >= Math.max(ry, listY) && mouseY < Math.min(ry + 25, listY + listH);
                gg.fill(listX, ry, listX + listW - 4, ry + 25, hov ? CARD_HOVER : BG_STEEL);
                gg.renderOutline(listX, ry, listW - 4, 25, hov ? GOLD_BRIGHT : 0xFF394754);
                var et = dev.zeorez.historicalnations.agriculture.FarmEnterpriseType.parse(e.getString("type"));
                gg.fill(listX + 1, ry + 1, listX + 4, ry + 24, et != null ? et.badgeArgb : GOLD_ANTIQUE);
                String typeLbl = et != null ? Component.translatable(et.titleKey()).getString() : "";
                int maxBadgeW = Math.max(50, (int) (listW * 0.42));
                String drawnBadge = font.plainSubstrByWidth(typeLbl, maxBadgeW);
                int badgeW = font.width(drawnBadge);
                int badgeX = listX + listW - 7 - badgeW;
                int maxNameW = Math.max(36, badgeX - (listX + 7) - 6);
                gg.drawString(font, font.plainSubstrByWidth(e.getString("name"), maxNameW), listX + 7, ry + 3, IVORY, false);
                gg.drawString(font, drawnBadge, badgeX, ry + 3, et != null ? et.badgeArgb : PARCHMENT, false);
                String sub = Component.translatable("hn.agriculture.ui.ent_row_sub",
                        e.getInt("parcels"), e.getInt("workers"), e.getInt("machines"), e.getLong("crops")).getString();
                gg.drawString(font, font.plainSubstrByWidth(sub, listW - 14), listX + 7, ry + 14, MUTED, false);
                if (e.hasUUID("id") && !pickingPreference) {
                    UUID eid = e.getUUID("id");
                    clicks.add(new RectAction(listX, Math.max(ry, listY), listW - 4, 25, () ->
                            dev.zeorez.historicalnations.agriculture.AgricultureNetwork.sendToServer(
                                    new dev.zeorez.historicalnations.agriculture.AgricultureNetwork.Request(
                                            dev.zeorez.historicalnations.agriculture.AgricultureNetwork.Op.REFRESH, eid, "", "", "", ++serial))));
                }
            }
            ry += 28;
        }
        gg.disableScissor();
        drawScrollbar(gg, listX + listW - 2, listY, listH, agriScroll, agriMaxScroll);
    }

    private static String fmtArea(int blocks) {
        if (blocks >= 10000) return (blocks / 1000) + "k";
        if (blocks >= 1000) {
            double k = blocks / 1000.0;
            return (Math.abs(k - Math.round(k)) < 0.05) ? (Math.round(k) + "k") : String.format(Locale.ROOT, "%.1fk", k);
        }
        return String.valueOf(blocks);
    }

    private void drawAgriTile(GuiGraphics gg, int x, int y, int w, int h, String title, String main, String sub, int mainCol) {
        gg.fill(x, y, x + w, y + h, CARD_DARK);
        gg.renderOutline(x, y, w, h, GOLD_BORDER);
        gg.drawString(font, font.plainSubstrByWidth(title, w - 8), x + 4, y + 3, MUTED, false);
        gg.drawString(font, font.plainSubstrByWidth(main, w - 8), x + 4, y + 14, mainCol, true);
        gg.drawString(font, font.plainSubstrByWidth(sub, w - 8), x + 4, y + 28, PARCHMENT, false);
    }

    private int drawAgriKvStep(GuiGraphics gg, int x, int y, int w, int step, int maxY, String key, String val, int col) {
        if (y + 8 > maxY) return y + step;
        String lbl = Component.translatable(key).getString();
        String v = font.plainSubstrByWidth(val == null ? "—" : val, (int) (w * 0.54));
        int vw = font.width(v);
        gg.drawString(font, font.plainSubstrByWidth(lbl, Math.max(24, w - vw - 6)), x, y, MUTED, false);
        gg.drawString(font, v, x + w - vw, y, col, false);
        return y + step;
    }

    // =========================================================================
    // TAB 3: POLITICAL CHRONICLE HISTORY
    // =========================================================================

    private void renderHistoryTab(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH, BG_STEEL);
        gg.renderOutline(bodyX, bodyY, bodyW, bodyH, GOLD_BORDER);

        ListTag events = data.getList("chronicle", Tag.TAG_COMPOUND);
        if (events.isEmpty()) {
            gg.drawCenteredString(font, Component.translatable("hn.politics.history.empty"),
                    bodyX + bodyW / 2, bodyY + bodyH / 2 - 4, MUTED);
            return;
        }

        int rowH = 30;
        historyMaxScroll = Math.max(0, events.size() * (rowH + 3) - bodyH + 10);
        historyScroll = Math.max(0, Math.min(historyScroll, historyMaxScroll));

        gg.enableScissor(bodyX + 1, bodyY + 1, bodyX + bodyW - 1, bodyY + bodyH - 1);
        int y = bodyY + 5 - historyScroll;
        for (int i = 0; i < events.size(); i++) {
            CompoundTag ev = events.getCompound(i);
            if (y + rowH >= bodyY && y <= bodyY + bodyH) {
                int rx = bodyX + 6;
                int rw = bodyW - 16;
                boolean major = "MAJOR".equals(ev.getString("importance"));
                gg.fill(rx, y, rx + rw, y + rowH, CARD_DARK);
                gg.fill(rx, y, rx + 3, y + rowH, major ? GOLD_BRIGHT : 0xFF4F667A);
                gg.renderOutline(rx, y, rw, rowH, major ? GOLD_BORDER : 0xFF34404C);

                String dateStr = ev.getString("date");
                String catStr = ev.getString("category");
                gg.drawString(font, dateStr + "  [" + catStr + "]", rx + 8, y + 4, GOLD_ANTIQUE, false);
                int dateW = font.width(dateStr + "  [" + catStr + "]") + 14;
                gg.drawString(font, font.plainSubstrByWidth(ev.getString("title"), rw - dateW - 6), rx + dateW, y + 4, IVORY, major);
                gg.drawString(font, font.plainSubstrByWidth(ev.getString("desc"), rw - 14), rx + 8, y + 16, PARCHMENT, false);
            }
            y += rowH + 3;
        }
        gg.disableScissor();
        drawScrollbar(gg, bodyX + bodyW - 5, bodyY + 2, bodyH - 4, historyScroll, historyMaxScroll);
    }

    // =========================================================================
    // TAB 4: SERVER ADMINISTRATOR IDEOLOGY MANAGEMENT
    // =========================================================================

    private void renderAdminTab(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH, BG_STEEL);
        gg.renderOutline(bodyX, bodyY, bodyW, bodyH, GOLD_BORDER);
        if (!data.getBoolean("isAdmin")) {
            gg.drawCenteredString(font, Component.translatable("hn.ideology.admin.denied"),
                    bodyX + bodyW / 2, bodyY + bodyH / 2 - 4, BAD);
            return;
        }

        int ix = bodyX + 8;
        int iw = bodyW - 20;
        int y = bodyY + 6;

        // Top Admin Action Strip: Reload JSON | Export Templates | Toggle Neutral Icons | Approve Active Reform | Election & Logo Admin
        int bGap = 4;
        int bCount = 5;
        int bw = (iw - bGap * (bCount - 1)) / bCount;

        boolean hReload = mouseX >= ix && mouseX < ix + bw && mouseY >= y && mouseY < y + 18;
        drawBtn(gg, ix, y, bw, 18, Component.translatable("hn.ideology.admin.btn_reload"), hReload, false, true);
        clicks.add(new RectAction(ix, y, bw, 18, () -> sendOp(Op.ADMIN_RELOAD_JSON, "", "", "", "GUI reload")));

        int b2 = ix + bw + bGap;
        boolean hExp = mouseX >= b2 && mouseX < b2 + bw && mouseY >= y && mouseY < y + 18;
        drawBtn(gg, b2, y, bw, 18, Component.translatable("hn.ideology.admin.btn_export"), hExp, false, false);
        clicks.add(new RectAction(b2, y, bw, 18, () -> sendOp(Op.ADMIN_EXPORT_JSON, "", "", "", "GUI export")));

        int b3 = b2 + bw + bGap;
        boolean neutral = data.getBoolean("useNeutralIcons");
        boolean hIcon = mouseX >= b3 && mouseX < b3 + bw && mouseY >= y && mouseY < y + 18;
        drawBtn(gg, b3, y, bw, 18, Component.translatable(neutral ? "hn.ideology.admin.icons_neutral" : "hn.ideology.admin.icons_historical"), hIcon, false, false);
        clicks.add(new RectAction(b3, y, bw, 18, () -> sendOp(Op.ADMIN_TOGGLE_NEUTRAL_ICONS, String.valueOf(!neutral), "", "", "GUI toggle")));

        int b4 = b3 + bw + bGap;
        boolean hasRef = data.contains("activeReform", Tag.TAG_COMPOUND);
        boolean hApp = hasRef && mouseX >= b4 && mouseX < b4 + bw && mouseY >= y && mouseY < y + 18;
        drawBtn(gg, b4, y, bw, 18, Component.translatable("hn.ideology.admin.btn_approve_reform"), hApp, !hasRef, true);
        if (hasRef) clicks.add(new RectAction(b4, y, bw, 18, () -> sendOp(Op.ADMIN_APPROVE_REFORM, "true", "", "", "GUI approve")));

        int b5 = b4 + bw + bGap;
        int b5w = (ix + iw) - b5;
        boolean hElAdmin = mouseX >= b5 && mouseX < b5 + b5w && mouseY >= y && mouseY < y + 18;
        drawBtn(gg, b5, y, b5w, 18, Component.translatable("hn.politics.btn.election_admin"), hElAdmin, false, false);
        UUID adminNatId = data.hasUUID("nationId") ? data.getUUID("nationId") : null;
        clicks.add(new RectAction(b5, y, b5w, 18, () -> PoliticalScreen.openDossier(
                dev.zeorez.historicalnations.gui.PanelQuery.View.POLITICS_ADMIN, adminNatId, this)));

        y += 24;

        // Per-Ideology Enable/Disable + Agricultural Balancing Controls + Audit Log
        int listH = bodyH - 36;
        ListTag ideos = data.getList("ideologies", Tag.TAG_COMPOUND);
        ListTag audit = data.getList("adminAudit", Tag.TAG_COMPOUND);
        int contentH = ideos.size() * 22 + 92 + audit.size() * 12;
        adminMaxScroll = Math.max(0, contentH - listH);
        adminScroll = Math.max(0, Math.min(adminScroll, adminMaxScroll));

        gg.enableScissor(ix, y, ix + iw, y + listH);
        int ry = y - adminScroll;
        for (int i = 0; i < ideos.size(); i++) {
            CompoundTag d = ideos.getCompound(i);
            if (ry + 20 >= y && ry <= y + listH) {
                String id = d.getString("id");
                boolean en = d.getBoolean("enabled");
                gg.fill(ix, ry, ix + iw, ry + 19, CARD_DARK);
                gg.renderOutline(ix, ry, iw, 19, 0xFF394552);
                IdeologyIcons.drawIcon(gg, neutral ? d.getString("neutralIconId") : d.getString("iconId"), neutral, ix + 3, ry + 2, 15);
                gg.drawString(font, Component.translatable(d.getString("titleKey")), ix + 22, ry + 6, en ? IVORY : LOCK_TEXT, false);

                // Enable / Disable button
                int toggleX = ix + iw - 68;
                boolean thov = mouseX >= toggleX && mouseX < toggleX + 64 && mouseY >= Math.max(ry + 2, y) && mouseY < Math.min(ry + 17, y + listH);
                drawBtn(gg, toggleX, ry + 2, 64, 15,
                        Component.translatable(en ? "hn.ideology.admin.enabled" : "hn.ideology.admin.disabled"), thov, false, en);
                clicks.add(new RectAction(toggleX, Math.max(ry + 2, y), 64, 15,
                        () -> sendOp(Op.ADMIN_TOGGLE_IDEOLOGY, id, String.valueOf(!en), "", "GUI toggle")));

                // One-Party Election policy cycle button
                String onePartyMode = d.getCompound("govElecMode").getString("ONE_PARTY_STATE");
                int elecX = toggleX - 110;
                boolean ehov = mouseX >= elecX && mouseX < elecX + 104 && mouseY >= Math.max(ry + 2, y) && mouseY < Math.min(ry + 17, y + listH);
                drawBtn(gg, elecX, ry + 2, 104, 15, Component.literal("1P: " + onePartyMode), ehov, false, false);
                String nextMode = "DISABLED".equals(onePartyMode) ? "OPTIONAL" : ("OPTIONAL".equals(onePartyMode) ? "MANDATORY" : "DISABLED");
                clicks.add(new RectAction(elecX, Math.max(ry + 2, y), 104, 15,
                        () -> sendOp(Op.ADMIN_SET_ELECTION_OVERRIDE, id, "ONE_PARTY_STATE", nextMode, "GUI cycle")));
            }
            ry += 22;
        }

        // Agricultural Balancing Controls (Section 17)
        ry += 6;
        CompoundTag agriAdmin = data.getCompound("agriculture").getCompound("adminBalancing");
        if (ry + 56 >= y && ry <= y + listH) {
            gg.fill(ix, ry, ix + iw, ry + 54, CARD_DARK);
            gg.renderOutline(ix, ry, iw, 54, GOLD_ANTIQUE);
            gg.drawString(font, Component.translatable("hn.agriculture.admin.heading"), ix + 5, ry + 4, GOLD_BRIGHT, false);

            String capLine = String.format(Locale.ROOT, "Crop≤%.0f%%  Yield≤%.0f%%  Live≤%.0f%%  Total≤%.2fx  Climate:%s",
                    agriAdmin.getDouble("capCrop") * 100.0, agriAdmin.getDouble("capYield") * 100.0,
                    agriAdmin.getDouble("capLivestock") * 100.0, agriAdmin.getDouble("capTotal"),
                    agriAdmin.getBoolean("climateEnforced") ? "ON" : "OFF");
            gg.drawString(font, font.plainSubstrByWidth(capLine, iw - 10), ix + 5, ry + 16, PARCHMENT, false);

            int abY = ry + 31;
            int abGap = 4;
            int abW = (iw - 10 - abGap * 4) / 5;
            String[] btnLabels = {"Crop +5%", "Crop -5%", "Yield +5%", "Climate", "Reset"};
            Runnable[] actions = {
                    () -> sendOp(Op.ADMIN_AGRI_ADJUST_CAP, "crop", "0.05", "", ""),
                    () -> sendOp(Op.ADMIN_AGRI_ADJUST_CAP, "crop", "-0.05", "", ""),
                    () -> sendOp(Op.ADMIN_AGRI_ADJUST_CAP, "yield", "0.05", "", ""),
                    () -> sendOp(Op.ADMIN_AGRI_TOGGLE_CLIMATE, "", "", "", ""),
                    () -> sendOp(Op.ADMIN_AGRI_RESET, "", "", "", "")
            };
            for (int b = 0; b < 5; b++) {
                int bx = ix + 5 + b * (abW + abGap);
                boolean hov = mouseX >= bx && mouseX < bx + abW && mouseY >= Math.max(abY, y) && mouseY < Math.min(abY + 17, y + listH);
                drawBtn(gg, bx, abY, abW, 17, Component.literal(btnLabels[b]), hov, false, b == 3);
                clicks.add(new RectAction(bx, Math.max(abY, y), abW, 17, actions[b]));
            }
        }
        ry += 62;

        // Audit Log section
        gg.drawString(font, Component.translatable("hn.ideology.admin.audit_heading"), ix + 2, ry, GOLD_BRIGHT, false);
        ry += 12;
        for (int i = audit.size() - 1; i >= 0; i--) {
            CompoundTag row = audit.getCompound(i);
            if (ry + 10 >= y && ry <= y + listH) {
                String line = "[" + row.getString("Action") + "] " + row.getString("Detail");
                gg.drawString(font, font.plainSubstrByWidth(line, iw - 6), ix + 2, ry, MUTED, false);
            }
            ry += 12;
        }
        gg.disableScissor();
        drawScrollbar(gg, bodyX + bodyW - 5, y, listH, adminScroll, adminMaxScroll);
    }

    private void renderPreferenceOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        gg.flush();
        gg.pose().pushPose();
        gg.pose().translate(0.0f, 0.0f, 260.0f);

        gg.fill(0, 0, width, height, 0xCC06090D);
        int mw = Math.min(340, width - 24);
        int mh = Math.min(248, height - 20);
        int mx = (width - mw) / 2;
        int my = (height - mh) / 2;

        gg.fill(mx + 2, my + 2, mx + mw - 2, my + mh - 2, 0xFF131A22);
        Hoi4Assets.drawTiledPanel(gg, mx, my, mw, mh);
        gg.fill(mx + 5, my + 5, mx + mw - 5, my + mh - 5, 0xF0131A22);
        gg.renderOutline(mx + 1, my + 1, mw - 2, mh - 2, GOLD_BRIGHT);
        gg.drawCenteredString(font, Component.translatable("hn.politics.pref.title"), mx + mw / 2, my + 9, GOLD_BRIGHT);
        gg.drawCenteredString(font, Component.translatable("hn.politics.pref.note"), mx + mw / 2, my + 21, PARCHMENT);

        boolean neutral = data.getBoolean("useNeutralIcons");
        String myPref = data.getCompound("popularity").getString("myPreference");
        ListTag ideos = data.getList("ideologies", Tag.TAG_COMPOUND);

        int count = Math.min(12, ideos.size());
        int cols = count > 9 ? 2 : 3;
        int rows = Math.max(1, (count + cols - 1) / cols);
        int gap = 4;
        int availH = mh - 68;
        int bw = (mw - 24 - gap * (cols - 1)) / cols;
        int bh = Math.max(24, Math.min(34, (availH - gap * (rows - 1)) / rows));
        int sx = mx + 12;
        int sy = my + 35;

        for (int i = 0; i < count; i++) {
            CompoundTag d = ideos.getCompound(i);
            String id = d.getString("id");
            int bx = sx + (i % cols) * (bw + gap);
            int by = sy + (i / cols) * (bh + gap);
            boolean sel = id.equalsIgnoreCase(myPref);
            boolean hov = mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh;
            gg.fill(bx, by, bx + bw, by + bh, sel ? OLIVE_FILL : (hov ? CARD_HOVER : CARD_DARK));
            gg.renderOutline(bx, by, bw, bh, sel ? GOLD_BRIGHT : GOLD_BORDER);
            int iconSz = Math.min(20, bh - 6);
            IdeologyIcons.drawIcon(gg, neutral ? d.getString("neutralIconId") : d.getString("iconId"), neutral, bx + 4, by + (bh - iconSz) / 2, iconSz);
            gg.drawString(font, font.plainSubstrByWidth(Component.translatable(d.getString("titleKey")).getString(), bw - iconSz - 12),
                    bx + iconSz + 9, by + (bh - 8) / 2, sel ? GOLD_BRIGHT : IVORY, false);
            clicks.add(new RectAction(bx, by, bw, bh, () -> sendOp(Op.SET_PREFERENCE, id, "", "", "")));
        }

        int cx = mx + mw / 2 - 44;
        int cy = my + mh - 24;
        boolean ch = mouseX >= cx && mouseX < cx + 88 && mouseY >= cy && mouseY < cy + 16;
        drawBtn(gg, cx, cy, 88, 16, Component.translatable("gui.cancel"), ch, false, false);

        gg.flush();
        gg.pose().popPose();

        clicks.add(new RectAction(cx, cy, 88, 16, () -> pickingPreference = false));
    }

    private CompoundTag findIdeology(String id) {
        ListTag list = data.getList("ideologies", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            if (id != null && id.equalsIgnoreCase(t.getString("id"))) return t;
        }
        return null;
    }

    private void drawCard(GuiGraphics gg, int x, int y, int w, int h, Component title) {
        gg.fill(x, y, x + w, y + h, CARD_DARK);
        gg.fill(x, y, x + w, y + 14, 0xFF202B34);
        gg.fill(x, y + 13, x + w, y + 14, GOLD_BORDER);
        gg.renderOutline(x, y, w, h, GOLD_BORDER);
        gg.drawString(font, font.plainSubstrByWidth(title.getString(), w - 10), x + 6, y + 3, GOLD_BRIGHT, false);
    }

    private void drawBtn(GuiGraphics gg, int x, int y, int w, int h, Component label, boolean hovered, boolean disabled, boolean primary) {
        int bg = disabled ? LOCK_BG : (primary ? (hovered ? OLIVE_HOVER : OLIVE_FILL) : (hovered ? CARD_HOVER : BG_STEEL));
        int border = disabled ? 0xFF39414A : (hovered ? GOLD_BRIGHT : (primary ? GOLD_ANTIQUE : GOLD_BORDER));
        int txt = disabled ? LOCK_TEXT : (hovered ? GOLD_BRIGHT : IVORY);
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, border);
        gg.drawCenteredString(font, font.plainSubstrByWidth(label.getString(), w - 4), x + w / 2, y + (h - 8) / 2, txt);
    }

    private void drawScrollbar(GuiGraphics gg, int x, int y, int h, int scroll, int maxScroll) {
        if (maxScroll <= 0) return;
        gg.fill(x, y, x + 3, y + h, 0xFF0E1419);
        int th = Math.max(18, (int) (h * ((float) h / (h + maxScroll))));
        int ty = y + (int) ((h - th) * ((float) scroll / maxScroll));
        gg.fill(x, ty, x + 3, ty + th, GOLD_ANTIQUE);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int i = clicks.size() - 1; i >= 0; i--) {
                if (clicks.get(i).contains(mouseX, mouseY)) {
                    clicks.get(i).action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int step = (int) (delta * 18);
        switch (activeTab) {
            case OVERVIEW -> modScroll = Math.max(0, Math.min(modMaxScroll, modScroll - step));
            case POLICIES -> policyScroll = Math.max(0, Math.min(policyMaxScroll, policyScroll - step));
            case AGRICULTURE -> agriScroll = Math.max(0, Math.min(agriMaxScroll, agriScroll - step));
            case HISTORY -> historyScroll = Math.max(0, Math.min(historyMaxScroll, historyScroll - step));
            case ADMIN -> adminScroll = Math.max(0, Math.min(adminMaxScroll, adminScroll - step));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (pickingPreference) {
                pickingPreference = false;
                return true;
            }
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
