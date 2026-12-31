package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.agriculture.AgricultureNetwork;
import dev.zeorez.historicalnations.agriculture.AgricultureNetwork.Op;
import dev.zeorez.historicalnations.agriculture.AgricultureNetwork.Request;
import dev.zeorez.historicalnations.agriculture.FarmEnterpriseType;
import dev.zeorez.historicalnations.agriculture.FarmModels.FarmPermission;
import dev.zeorez.historicalnations.agriculture.FarmModels.FarmRole;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.*;

/**
 * Hearts of Iron IV-inspired Agricultural Plot & Multi-Plot Enterprise Management Screen.
 *
 * Palette:
 * - Dark steel blue (#131B22)
 * - Charcoal grey (#1A232B)
 * - Agricultural olive green (#354332 / #4D5E26)
 * - Antique gold borders (#C8A85A / #E5C579)
 * - Ivory typography (#EDE6D5)
 *
 * Strictly client-side presentation: every mutation is sent to {@link AgricultureNetwork}
 * and re-validated authoritatively on the server.
 */
public final class FarmManagementScreen extends Screen {
    private static final int BG_STEEL = 0xFF131B22;
    private static final int CARD_DARK = 0xFF1A232B;
    private static final int CARD_HOVER = 0xFF24303B;
    private static final int OLIVE_FILL = 0xFF354332;
    private static final int OLIVE_BRIGHT = 0xFF4D5E26;
    private static final int OLIVE_HOVER = 0xFF485A3F;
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

    private static int serial = (int) (System.currentTimeMillis() & 0xFFFF);

    public enum Section {
        OVERVIEW("hn.agriculture.sec.overview"),
        SETTINGS("hn.agriculture.sec.settings"),
        LAND("hn.agriculture.sec.land"),
        WORKFORCE("hn.agriculture.sec.workforce"),
        STORAGE("hn.agriculture.sec.storage"),
        MACHINERY("hn.agriculture.sec.machinery"),
        LIVESTOCK("hn.agriculture.sec.livestock"),
        PRODUCTION("hn.agriculture.sec.production"),
        CLIMATE("hn.agriculture.sec.climate"),
        PERMISSIONS("hn.agriculture.sec.permissions");

        public final String titleKey;

        Section(String titleKey) {
            this.titleKey = titleKey;
        }
    }

    private final Screen parent;
    private CompoundTag data;
    private Section activeSection = Section.OVERVIEW;
    private Component feedback = Component.empty();
    private boolean feedbackOk = true;

    private int left, top, panelW, panelH;
    private int navX, navY, navW, navH;
    private int bodyX, bodyY, bodyW, bodyH;

    private int scroll = 0;
    private int maxScroll = 0;
    private boolean confirmDelete = false;
    private FarmEnterpriseType createDraftType = FarmEnterpriseType.PRIVATE_FARM;

    private EditBox inputBox;
    private final List<RectAction> clicks = new ArrayList<>();
    private final List<HoverTip> tips = new ArrayList<>();

    private record RectAction(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record HoverTip(int x, int y, int w, int h, List<Component> lines) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public FarmManagementScreen(Screen parent, CompoundTag snapshot) {
        super(Component.translatable("hn.agriculture.screen.title"));
        this.parent = parent;
        this.data = snapshot == null ? new CompoundTag() : snapshot;
    }

    public void accept(CompoundTag snapshot, Component fb, boolean ok) {
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        if (fb != null && !fb.getString().isEmpty()) {
            this.feedback = fb;
            this.feedbackOk = ok;
        }
        this.confirmDelete = false;
        syncInputBox();
    }

    /** Visual-test helper to switch sections deterministically during screenshot capture. */
    public void selectSectionForPreview(Section section) {
        this.activeSection = section == null ? Section.OVERVIEW : section;
        this.scroll = 0;
        this.confirmDelete = false;
        syncInputBox();
    }

    private UUID currentEnterpriseId() {
        return data.hasUUID("enterpriseId") ? data.getUUID("enterpriseId") : null;
    }

    private void sendOp(Op op, String a1, String a2, String a3) {
        AgricultureNetwork.sendToServer(new Request(op, currentEnterpriseId(), a1, a2, a3, ++serial));
    }

    private void switchEnterprise(UUID eid) {
        AgricultureNetwork.sendToServer(new Request(Op.REFRESH, eid, "", "", "", ++serial));
    }

    @Override
    protected void init() {
        panelW = Math.min(608, width - 12);
        panelH = Math.min(346, height - 10);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        navW = Math.max(102, Math.min(132, (int) (panelW * 0.22)));
        navX = left + 10;
        navY = top + 36;
        navH = panelH - 52;

        bodyX = navX + navW + 6;
        bodyY = top + 36;
        bodyW = (left + panelW - 10) - bodyX;
        bodyH = panelH - 52;

        inputBox = addRenderableWidget(new EditBox(font, bodyX + 8, bodyY + 26, Math.max(110, bodyW - 130), 15,
                Component.translatable("hn.agriculture.input")));
        inputBox.setMaxLength(48);
        syncInputBox();
    }

    private void syncInputBox() {
        if (inputBox == null) return;
        boolean hasEnt = data.getBoolean("hasEnterprise");
        boolean showForCreate = !hasEnt && activeSection == Section.OVERVIEW && data.getBoolean("eligible");
        boolean showForRename = hasEnt && activeSection == Section.SETTINGS && data.getBoolean("canManageSettings");
        boolean showForInvite = hasEnt && activeSection == Section.PERMISSIONS && data.getBoolean("canManageMembers");
        boolean show = showForCreate || showForRename || showForInvite;
        inputBox.visible = show;
        inputBox.active = show;
        if (showForCreate) {
            inputBox.setPosition(bodyX + 8, bodyY + 128);
            inputBox.setWidth(Math.max(110, bodyW - 124));
            inputBox.setHint(Component.translatable("hn.agriculture.hint.farm_name").withStyle(ChatFormatting.DARK_GRAY));
        } else if (showForRename) {
            inputBox.setPosition(bodyX + 8, bodyY + 24);
            inputBox.setWidth(Math.max(110, bodyW - 110));
            inputBox.setHint(Component.translatable("hn.agriculture.hint.farm_name").withStyle(ChatFormatting.DARK_GRAY));
            if (inputBox.getValue().isEmpty()) inputBox.setValue(data.getString("farmName"));
        } else if (showForInvite) {
            inputBox.setPosition(bodyX + 8, bodyY + 24);
            inputBox.setWidth(Math.max(110, bodyW - 110));
            inputBox.setHint(Component.translatable("hn.agriculture.hint.player_name").withStyle(ChatFormatting.DARK_GRAY));
            inputBox.setValue("");
        }
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        clicks.clear();
        tips.clear();

        Hoi4Assets.drawTiledPanel(gg, left, top, panelW, panelH);
        gg.renderOutline(left + 1, top + 1, panelW - 2, panelH - 2, GOLD_BORDER);

        renderHeader(gg, mouseX, mouseY);
        renderNavRail(gg, mouseX, mouseY);

        // Main Content Frame
        gg.fill(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH, BG_STEEL);
        gg.renderOutline(bodyX, bodyY, bodyW, bodyH, GOLD_BORDER);

        switch (activeSection) {
            case OVERVIEW -> renderOverview(gg, mouseX, mouseY);
            case SETTINGS -> renderSettings(gg, mouseX, mouseY);
            case LAND -> renderLand(gg, mouseX, mouseY);
            case WORKFORCE -> renderWorkforce(gg, mouseX, mouseY);
            case STORAGE -> renderStorage(gg, mouseX, mouseY);
            case MACHINERY -> renderMachinery(gg, mouseX, mouseY);
            case LIVESTOCK -> renderLivestock(gg, mouseX, mouseY);
            case PRODUCTION -> renderProduction(gg, mouseX, mouseY);
            case CLIMATE -> renderClimate(gg, mouseX, mouseY);
            case PERMISSIONS -> renderPermissions(gg, mouseX, mouseY);
        }

        // Render EditBox cleanly if active
        super.render(gg, mouseX, mouseY, partialTick);

        // Footer feedback strip
        if (!feedback.getString().isEmpty()) {
            gg.drawCenteredString(font, font.plainSubstrByWidth(feedback.getString(), panelW - 24),
                    left + panelW / 2, top + panelH - 12, feedbackOk ? GOOD : BAD);
        }

        for (HoverTip tip : tips) {
            if (tip.contains(mouseX, mouseY) && !tip.lines().isEmpty()) {
                gg.renderComponentTooltip(font, tip.lines(), mouseX, mouseY);
                break;
            }
        }
    }

    private void renderHeader(GuiGraphics gg, int mouseX, int mouseY) {
        Hoi4Assets.drawHeaderBar(gg, left + 8, top + 6, panelW - 16, 25);
        // Subtle olive green agricultural accent bar along top header
        gg.fill(left + 9, top + 7, left + 13, top + 30, OLIVE_BRIGHT);

        boolean neutral = data.getBoolean("useNeutralIcons");
        String iconId = neutral ? data.getString("ideologyNeutralIcon") : data.getString("ideologyIcon");
        if (iconId.isBlank()) iconId = "non_aligned";
        IdeologyIcons.drawIcon(gg, iconId, neutral, left + 17, top + 8, 20);

        String farmName = data.getString("farmName");
        if (farmName.isBlank()) farmName = Component.translatable("hn.agriculture.screen.title").getString();
        FarmEnterpriseType type = FarmEnterpriseType.parse(data.getString("enterpriseType"));
        String typeStr = type != null ? Component.translatable(type.titleKey()).getString() : "";

        // Close & Refresh buttons
        int closeX = left + panelW - 26;
        int closeY = top + 9;
        boolean closeHov = mouseX >= closeX && mouseX < closeX + 18 && mouseY >= closeY && mouseY < closeY + 18;
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, 18, closeHov);
        clicks.add(new RectAction(closeX, closeY, 18, 18, this::onClose));

        int refW = 48;
        int refX = closeX - refW - 4;
        boolean refHov = mouseX >= refX && mouseX < refX + refW && mouseY >= closeY && mouseY < closeY + 18;
        drawBtn(gg, refX, closeY, refW, 18, Component.translatable("hn.agriculture.btn.refresh"), refHov, false, false);
        clicks.add(new RectAction(refX, closeY, refW, 18, () -> sendOp(Op.REFRESH, "", "", "")));

        int tx = left + 42;
        String dateStr = data.getString("histDate");
        int rightLimit = refX - 6;
        if (!dateStr.isEmpty() && refX - font.width(dateStr) - 8 > tx + 115) {
            int dateX = refX - font.width(dateStr) - 8;
            gg.drawString(font, dateStr, dateX, top + 14, GOLD_ANTIQUE, false);
            rightLimit = dateX - 8;
        }

        int maxTitleW = Math.max(80, rightLimit - tx);
        gg.drawString(font, font.plainSubstrByWidth(farmName, maxTitleW), tx, top + 10, GOLD_BRIGHT, true);

        String nation = data.getString("nationName");
        String town = data.getString("townName");
        String sub = typeStr + "  •  " + town + (nation.isBlank() || "—".equals(nation) ? "" : " (" + nation + ")");
        gg.drawString(font, font.plainSubstrByWidth(sub, maxTitleW), tx, top + 20, PARCHMENT, false);
    }

    private void renderNavRail(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(navX, navY, navX + navW, navY + navH, 0xFF10171D);
        gg.renderOutline(navX, navY, navW, navH, GOLD_BORDER);

        Section[] secs = Section.values();
        int step = Math.max(15, Math.min(24, (navH - 6) / secs.length));
        int btnH = Math.max(13, step - (step >= 18 ? 2 : 1));
        int y = navY + 3;
        for (Section s : secs) {
            boolean active = s == activeSection;
            boolean hov = mouseX >= navX + 3 && mouseX < navX + navW - 3 && mouseY >= y && mouseY < y + btnH;
            int bg = active ? OLIVE_FILL : (hov ? CARD_HOVER : CARD_DARK);
            int border = active ? GOLD_BRIGHT : (hov ? GOLD_ANTIQUE : 0xFF2D3944);
            gg.fill(navX + 3, y, navX + navW - 3, y + btnH, bg);
            if (active) gg.fill(navX + 3, y, navX + 6, y + btnH, GOLD_BRIGHT);
            gg.renderOutline(navX + 3, y, navW - 6, btnH, border);
            gg.drawString(font, font.plainSubstrByWidth(Component.translatable(s.titleKey).getString(), navW - 14),
                    navX + 9, y + (btnH - 8) / 2, active ? GOLD_BRIGHT : (hov ? IVORY : PARCHMENT), false);
            clicks.add(new RectAction(navX + 3, y, navW - 6, btnH, () -> {
                activeSection = s;
                scroll = 0;
                confirmDelete = false;
                syncInputBox();
            }));
            y += step;
        }
    }

    // =========================================================================
    // SECTION 1: FARM OVERVIEW + ACTIVE MODIFIERS
    // =========================================================================

    private void renderOverview(GuiGraphics gg, int mouseX, int mouseY) {
        boolean hasEnt = data.getBoolean("hasEnterprise");
        boolean eligible = data.getBoolean("eligible");
        int pad = 6;
        int ix = bodyX + pad;
        int iy = bodyY + pad;
        int iw = bodyW - pad * 2;

        if (!hasEnt) {
            renderStandaloneOrCreateCard(gg, ix, iy, iw, bodyH - pad * 2, eligible, mouseX, mouseY);
            return;
        }

        int gap = 6;
        int leftW = (int) (iw * 0.49);
        int rightW = iw - leftW - gap;
        int cardH = bodyH - pad * 2;

        // Left Card: Farm Overview Summary
        drawCard(gg, ix, iy, leftW, cardH, Component.translatable("hn.agriculture.card.overview"));
        int cy = iy + 18;
        int rw = leftW - 12;
        int rx = ix + 6;

        FarmEnterpriseType type = FarmEnterpriseType.parse(data.getString("enterpriseType"));
        String ideoId = data.getString("ideologyId");
        CompoundTag cli = data.getCompound("climate");
        CompoundTag stats = data.getCompound("stats");
        CompoundTag live = data.getCompound("livestock");

        int rowStep = Math.max(10, Math.min(13, (cardH - 22) / 11));
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.enterprise_type",
                type != null ? Component.translatable(type.titleKey()).getString() : "—", type != null ? type.badgeArgb : IVORY);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.owner", data.getString("ownerLabel"), IVORY);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.location",
                data.getString("townName") + " / " + data.getString("nationName"), PARCHMENT);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.ideology",
                Component.translatable("hn.ideology." + ideoId.toLowerCase(Locale.ROOT) + ".title").getString(), GOLD_BRIGHT);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.parcels",
                data.getInt("plotCount") + "P / " + data.getInt("quarterCount") + "Q (" + data.getInt("totalArea") + " m²)", IVORY);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.workforce",
                String.valueOf(data.getList("assignedWorkers", Tag.TAG_COMPOUND).size()), IVORY);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.machinery",
                String.valueOf(data.getList("vehicles", Tag.TAG_COMPOUND).size()), IVORY);
        int animalTotal = live.getInt("cattle") + live.getInt("sheep") + live.getInt("chickens") + live.getInt("pigs") + live.getInt("other");
        String animalTxt = live.getBoolean("partialUnloaded")
                ? (animalTotal + " (" + Component.translatable("hn.agriculture.partial").getString() + ")")
                : String.valueOf(animalTotal);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.livestock", animalTxt, IVORY);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.season_climate",
                cli.getString("season") + " • " + String.format(Locale.ROOT, "%.1f°C", cli.getDouble("tempC")),
                cli.getBoolean("frost") ? BAD : (cli.getBoolean("drought") ? WARN : GOOD));
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.total_harvest",
                stats.getLong("totalCrops") + " (+" + stats.getLong("bonusYield") + ")", GOOD);
        cy = drawKvStep(gg, rx, cy, rw, rowStep, "hn.agriculture.lbl.infra_levels",
                "Lv." + data.getInt("infraLevel") + " / Irr." + data.getInt("irrigLevel"), GOLD_ANTIQUE);

        // Quick switch enterprise bar at bottom of left card if multiple enterprises exist
        ListTag dir = data.getList("directory", Tag.TAG_COMPOUND);
        if (dir.size() > 1 && cy + 20 < iy + cardH) {
            int btnY = iy + cardH - 22;
            UUID curId = currentEnterpriseId();
            int curIdx = 0;
            for (int i = 0; i < dir.size(); i++) {
                if (dir.getCompound(i).hasUUID("id") && dir.getCompound(i).getUUID("id").equals(curId)) {
                    curIdx = i;
                    break;
                }
            }
            int nextIdx = (curIdx + 1) % dir.size();
            UUID nextId = dir.getCompound(nextIdx).getUUID("id");
            boolean hov = mouseX >= rx && mouseX < rx + rw && mouseY >= btnY && mouseY < btnY + 16;
            drawBtn(gg, rx, btnY, rw, 16,
                    Component.translatable("hn.agriculture.btn.next_farm", dir.getCompound(nextIdx).getString("name")),
                    hov, false, false);
            clicks.add(new RectAction(rx, btnY, rw, 16, () -> switchEnterprise(nextId)));
        }

        // Right Card: Active Modifiers (Transparent Breakdown!)
        int rmx = ix + leftW + gap;
        drawCard(gg, rmx, iy, rightW, cardH, Component.translatable("hn.agriculture.card.active_modifiers"));
        CompoundTag m = data.getCompound("modifiers");
        int my = iy + 18;
        int mw = rightW - 12;
        int mx = rmx + 6;

        // Highlight Final Effective Production Multiplier Banner
        double effMult = m.getDouble("effectiveGrowthMult");
        boolean forbidden = cli.getBoolean("forbidsGrowth");
        int banH = cardH < 175 ? 16 : 20;
        gg.fill(mx, my, mx + mw, my + banH, forbidden ? 0xFF3A1A1A : OLIVE_FILL);
        gg.renderOutline(mx, my, mw, banH, forbidden ? BAD : GOLD_BRIGHT);
        String effTxt = forbidden ? "0.00x" : String.format(Locale.ROOT, "%.2fx", effMult);
        int effW = font.width(effTxt);
        String effLbl = font.plainSubstrByWidth(Component.translatable("hn.agriculture.mod.final_effective").getString(),
                Math.max(30, mw - effW - 14));
        gg.drawString(font, effLbl, mx + 5, my + (banH - 8) / 2, IVORY, false);
        gg.drawString(font, effTxt, mx + mw - effW - 5, my + (banH - 8) / 2, forbidden ? BAD : GOLD_BRIGHT, true);
        my += banH + 4;

        int modRows = m.getDouble("muniStorage") > 1e-4 ? 10 : 9;
        int modStep = Math.max(10, Math.min(13, (iy + cardH - 4 - my) / modRows));
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.crop_growth", m.getDouble("finalCrop"), false,
                String.format(Locale.ROOT, "Ideo %+.0f%% / Ent %+.0f%%", m.getDouble("ideoCrop") * 100, m.getDouble("entCropDelta") * 100), mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.harvest_yield", m.getDouble("finalYield"), false,
                String.format(Locale.ROOT, "Ideo %+.0f%% / Ent %+.0f%%", m.getDouble("ideoYield") * 100, m.getDouble("entYieldDelta") * 100), mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.livestock", m.getDouble("finalLive"), false, "", mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.npc_farmer", m.getDouble("finalNpc"), false, "", mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.machinery", m.getDouble("machinery"), false, "", mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.fuel", m.getDouble("fuel"), true, "", mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.breeding_cd", m.getDouble("breeding"), true, "", mouseX, mouseY);
        my = drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.infra_bonus", m.getDouble("infraGrowth"), false, "", mouseX, mouseY);
        my = drawKvStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.climate_factor",
                String.format(Locale.ROOT, "%.0f%%", cli.getDouble("suitability") * 100.0)
                        + (cli.getBoolean("greenhouse") ? " [GH]" : "")
                        + (cli.getBoolean("irrigated") ? " [IRR]" : ""),
                forbidden ? BAD : (cli.getDouble("suitability") >= 0.85 ? GOOD : WARN));
        if (m.getDouble("muniStorage") > 1e-4 && my + 9 <= iy + cardH - 2) {
            drawModRowStep(gg, mx, my, mw, modStep, "hn.agriculture.mod.muni_storage", m.getDouble("muniStorage"), false, "", mouseX, mouseY);
        }
    }

    private void renderStandaloneOrCreateCard(GuiGraphics gg, int x, int y, int w, int h, boolean eligible, int mouseX, int mouseY) {
        drawCard(gg, x, y, w, h, Component.translatable("hn.agriculture.card.parcel_status"));
        int cx = x + 8;
        int cy = y + 20;
        int cw = w - 16;

        String pKind = data.getString("standingParcelKind");
        if (pKind.isBlank()) pKind = "WILDERNESS";
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.standing_parcel", data.getString("standingParcelName"), pKind),
                cx, cy, IVORY, false);
        cy += 14;

        if (!eligible) {
            gg.drawString(font, Component.translatable("hn.agriculture.err.not_farm_parcel"), cx, cy, WARN, false);
            cy += 14;
            gg.drawString(font, Component.translatable("hn.agriculture.note.wilderness_ok"), cx, cy, MUTED, false);
            cy += 22;
        } else {
            CompoundTag m = data.getCompound("modifiers");
            gg.drawString(font, Component.translatable("hn.agriculture.standalone_active",
                    String.format(Locale.ROOT, "%+.0f%%", m.getDouble("finalCrop") * 100),
                    String.format(Locale.ROOT, "%+.0f%%", m.getDouble("finalYield") * 100),
                    String.format(Locale.ROOT, "%.2fx", m.getDouble("effectiveGrowthMult"))), cx, cy, GOOD, false);
            cy += 16;

            // Enterprise Type Picker Row
            gg.drawString(font, Component.translatable("hn.agriculture.lbl.select_type"), cx, cy, GOLD_ANTIQUE, false);
            cy += 12;
            FarmEnterpriseType[] types = FarmEnterpriseType.values();
            int gap = 4;
            int bw = (cw - gap * 3) / 4;
            for (int i = 0; i < types.length; i++) {
                FarmEnterpriseType t = types[i];
                int bx = cx + i * (bw + gap);
                boolean sel = t == createDraftType;
                boolean hov = mouseX >= bx && mouseX < bx + bw && mouseY >= cy && mouseY < cy + 18;
                drawBtn(gg, bx, cy, bw, 18, Component.translatable(t.titleKey()), hov, false, sel);
                clicks.add(new RectAction(bx, cy, bw, 18, () -> createDraftType = t));
            }
            cy += 24;

            // Standalone classify button
            boolean clsHov = mouseX >= cx && mouseX < cx + 150 && mouseY >= cy && mouseY < cy + 17;
            drawBtn(gg, cx, cy, 150, 17, Component.translatable("hn.agriculture.btn.classify_only"), clsHov, false, false);
            clicks.add(new RectAction(cx, cy, 150, 17, () -> sendOp(Op.CLASSIFY_PARCEL, createDraftType.name(), "", "")));

            // Create Multi-Plot Enterprise button beside inputBox (positioned at bodyY + 128)
            int createX = bodyX + bodyW - 108;
            int createY = bodyY + 127;
            boolean crHov = mouseX >= createX && mouseX < createX + 98 && mouseY >= createY && mouseY < createY + 17;
            drawBtn(gg, createX, createY, 98, 17, Component.translatable("hn.agriculture.btn.create_enterprise"), crHov, false, true);
            clicks.add(new RectAction(createX, createY, 98, 17, () -> {
                String nm = inputBox != null && !inputBox.getValue().isBlank() ? inputBox.getValue().trim() : "Farm Enterprise";
                sendOp(Op.CREATE_ENTERPRISE, createDraftType.name(), nm, "");
            }));
            cy = bodyY + 152;
        }

        // Nation Enterprise Directory (quick jump to manage any existing enterprise!)
        ListTag dir = data.getList("directory", Tag.TAG_COMPOUND);
        if (!dir.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.agriculture.lbl.nation_enterprises", dir.size()), cx, cy, GOLD_BRIGHT, false);
            cy += 13;
            for (int i = 0; i < dir.size() && cy + 18 < y + h - 4; i++) {
                CompoundTag row = dir.getCompound(i);
                UUID eid = row.getUUID("id");
                boolean hov = mouseX >= cx && mouseX < cx + cw && mouseY >= cy && mouseY < cy + 16;
                gg.fill(cx, cy, cx + cw, cy + 16, hov ? CARD_HOVER : BG_STEEL);
                gg.renderOutline(cx, cy, cw, 16, hov ? GOLD_BRIGHT : GOLD_BORDER);
                FarmEnterpriseType et = FarmEnterpriseType.parse(row.getString("type"));
                String line = row.getString("name") + "  [" + (et != null ? Component.translatable(et.titleKey()).getString() : "")
                        + "]  •  " + row.getInt("parcels") + " FARM";
                gg.drawString(font, font.plainSubstrByWidth(line, cw - 12), cx + 5, cy + 4, IVORY, false);
                clicks.add(new RectAction(cx, cy, cw, 16, () -> switchEnterprise(eid)));
                cy += 19;
            }
        }
    }

    // =========================================================================
    // SECTION 2: ENTERPRISE SETTINGS (İŞLETME AYARLARI)
    // =========================================================================

    private void renderSettings(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.settings"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        boolean canEdit = data.getBoolean("canManageSettings");
        int rx = ix + 6, rw = iw - 12;

        // Rename button beside inputBox (at bodyY + 24)
        int rnX = bodyX + bodyW - 96;
        int rnY = bodyY + 23;
        boolean rnHov = canEdit && mouseX >= rnX && mouseX < rnX + 86 && mouseY >= rnY && mouseY < rnY + 17;
        drawBtn(gg, rnX, rnY, 86, 17, Component.translatable("hn.agriculture.btn.rename"), rnHov, !canEdit, true);
        if (canEdit) {
            clicks.add(new RectAction(rnX, rnY, 86, 17, () -> {
                if (inputBox != null && !inputBox.getValue().isBlank()) {
                    sendOp(Op.RENAME_ENTERPRISE, inputBox.getValue().trim(), "", "");
                }
            }));
        }

        int cy = bodyY + 48;
        // Reclassify Enterprise Type
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.change_type"), rx, cy, GOLD_ANTIQUE, false);
        cy += 12;
        FarmEnterpriseType curType = FarmEnterpriseType.parse(data.getString("enterpriseType"));
        FarmEnterpriseType[] types = FarmEnterpriseType.values();
        int gap = 4, bw = (rw - gap * 3) / 4;
        for (int i = 0; i < types.length; i++) {
            FarmEnterpriseType t = types[i];
            int bx = rx + i * (bw + gap);
            boolean active = t == curType;
            boolean hov = canEdit && !active && mouseX >= bx && mouseX < bx + bw && mouseY >= cy && mouseY < cy + 18;
            drawBtn(gg, bx, cy, bw, 18, Component.translatable(t.titleKey()), hov, !canEdit || active, active);
            if (canEdit && !active) clicks.add(new RectAction(bx, cy, bw, 18, () -> sendOp(Op.CHANGE_TYPE, t.name(), "", "")));
        }
        cy += 26;

        // Real Treasury-Funded Infrastructure & Irrigation Upgrades
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.upgrades"), rx, cy, GOLD_BRIGHT, false);
        cy += 13;
        int infraLv = data.getInt("infraLevel"), maxInfra = data.getInt("maxInfraLevel");
        int irrigLv = data.getInt("irrigLevel"), maxIrrig = data.getInt("maxIrrigLevel");
        String cur = data.getString("currency");
        CompoundTag m = data.getCompound("modifiers");

        // Infrastructure Row
        gg.fill(rx, cy, rx + rw, cy + 28, BG_STEEL);
        gg.renderOutline(rx, cy, rw, 28, GOLD_BORDER);
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.infra_upgrade", infraLv, maxInfra), rx + 6, cy + 4, IVORY, false);
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.cost_mod",
                data.getLong("nextInfraCost") + " " + cur,
                String.format(Locale.ROOT, "%+.0f%%", m.getDouble("infraCost") * 100.0)), rx + 6, cy + 15, PARCHMENT, false);
        boolean canInfra = canEdit && infraLv < maxInfra;
        int upX = rx + rw - 88;
        boolean infHov = canInfra && mouseX >= upX && mouseX < upX + 82 && mouseY >= cy + 5 && mouseY < cy + 23;
        drawBtn(gg, upX, cy + 5, 82, 18, Component.translatable("hn.agriculture.btn.upgrade"), infHov, !canInfra, true);
        if (canInfra) clicks.add(new RectAction(upX, cy + 5, 82, 18, () -> sendOp(Op.UPGRADE_INFRA, "", "", "")));
        cy += 34;

        // Irrigation Row
        gg.fill(rx, cy, rx + rw, cy + 28, BG_STEEL);
        gg.renderOutline(rx, cy, rw, 28, GOLD_BORDER);
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.irrig_upgrade", irrigLv, maxIrrig), rx + 6, cy + 4, IVORY, false);
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.cost_mod",
                data.getLong("nextIrrigCost") + " " + cur,
                String.format(Locale.ROOT, "%+.0f%%", m.getDouble("irrigCost") * 100.0)), rx + 6, cy + 15, PARCHMENT, false);
        boolean canIrrig = canEdit && irrigLv < maxIrrig;
        boolean irrHov = canIrrig && mouseX >= upX && mouseX < upX + 82 && mouseY >= cy + 5 && mouseY < cy + 23;
        drawBtn(gg, upX, cy + 5, 82, 18, Component.translatable("hn.agriculture.btn.upgrade"), irrHov, !canIrrig, true);
        if (canIrrig) clicks.add(new RectAction(upX, cy + 5, 82, 18, () -> sendOp(Op.UPGRADE_IRRIGATION, "", "", "")));
        cy += 38;

        // Dissolve Enterprise (never deletes underlying parcels!)
        if (canEdit) {
            int delW = 150;
            boolean delHov = mouseX >= rx && mouseX < rx + delW && mouseY >= cy && mouseY < cy + 18;
            drawBtn(gg, rx, cy, delW, 18,
                    Component.translatable(confirmDelete ? "hn.agriculture.btn.confirm_delete" : "hn.agriculture.btn.delete_enterprise"),
                    delHov, false, false);
            clicks.add(new RectAction(rx, cy, delW, 18, () -> {
                if (!confirmDelete) confirmDelete = true;
                else sendOp(Op.DELETE_ENTERPRISE, "", "", "");
            }));
            gg.drawString(font, Component.translatable("hn.agriculture.note.parcels_safe"), rx + delW + 8, cy + 5, MUTED, false);
        }
    }

    // =========================================================================
    // SECTION 3: LAND MANAGEMENT (ARAZİ YÖNETİMİ)
    // =========================================================================

    private void renderLand(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.land"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        boolean canManage = data.getBoolean("canManageLand");
        boolean canAddHere = canManage && "FARM".equals(data.getString("standingParcelKind")) && !data.getBoolean("standingInEnterprise");
        int rx = ix + 6, rw = iw - 12;

        // Top action strip
        int addW = 175;
        boolean addHov = canAddHere && mouseX >= rx && mouseX < rx + addW && mouseY >= iy + 18 && mouseY < iy + 36;
        drawBtn(gg, rx, iy + 18, addW, 18, Component.translatable("hn.agriculture.btn.add_standing_parcel"), addHov, !canAddHere, true);
        if (canAddHere) clicks.add(new RectAction(rx, iy + 18, addW, 18, () -> sendOp(Op.ADD_CURRENT_PARCEL, "", "", "")));

        String areaSummary = data.getInt("plotCount") + " Plots • " + data.getInt("quarterCount") + " Quarters • " + data.getInt("totalArea") + " m²";
        gg.drawString(font, areaSummary, rx + addW + 8, iy + 23, GOLD_ANTIQUE, false);

        ListTag parcels = data.getList("parcels", Tag.TAG_COMPOUND);
        int listY = iy + 40;
        int listH = ih - 46;
        int rowH = 22;
        maxScroll = Math.max(0, parcels.size() * (rowH + 2) - listH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        gg.enableScissor(rx, listY, rx + rw, listY + listH);
        int ry = listY - scroll;
        for (int i = 0; i < parcels.size(); i++) {
            CompoundTag p = parcels.getCompound(i);
            if (ry + rowH >= listY && ry <= listY + listH) {
                gg.fill(rx, ry, rx + rw - 6, ry + rowH, BG_STEEL);
                gg.renderOutline(rx, ry, rw - 6, rowH, 0xFF394754);
                String tag = p.getBoolean("quarter") ? "[3D Q]" : "[PLOT]";
                String line = tag + " " + p.getString("name") + " (" + p.getInt("cx") + ", " + p.getInt("cz") + ") • "
                        + p.getInt("area") + " m² • " + p.getString("owner");
                gg.drawString(font, font.plainSubstrByWidth(line, rw - 76), rx + 5, ry + 7, IVORY, false);
                if (canManage && parcels.size() > 1) {
                    UUID pid = p.getUUID("id");
                    int bx = rx + rw - 62;
                    boolean hov = mouseX >= bx && mouseX < bx + 52 && mouseY >= Math.max(ry + 3, listY) && mouseY < Math.min(ry + 19, listY + listH);
                    drawBtn(gg, bx, ry + 3, 52, 16, Component.translatable("hn.agriculture.btn.remove"), hov, false, false);
                    clicks.add(new RectAction(bx, Math.max(ry + 3, listY), 52, 16, () -> sendOp(Op.REMOVE_PARCEL, pid.toString(), "", "")));
                }
            }
            ry += rowH + 2;
        }
        gg.disableScissor();
        drawScrollbar(gg, rx + rw - 4, listY, listH, scroll, maxScroll);
    }

    // =========================================================================
    // SECTION 4: WORKFORCE MANAGEMENT (İŞÇİ YÖNETİMİ)
    // =========================================================================

    private void renderWorkforce(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.workforce"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        boolean canAssign = data.getBoolean("canAssignWorkers");
        ListTag assigned = data.getList("assignedWorkers", Tag.TAG_COMPOUND);
        ListTag available = data.getList("availableWorkers", Tag.TAG_COMPOUND);
        double npcEff = data.getCompound("modifiers").getDouble("finalNpc");

        int rx = ix + 6, rw = iw - 12;
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.npc_eff_banner",
                String.format(Locale.ROOT, "%+.0f%%", npcEff * 100.0), assigned.size()), rx, iy + 18, GOOD, false);

        int listY = iy + 32;
        int listH = ih - 38;
        int contentH = (assigned.size() + available.size() + 2) * 22 + 12;
        maxScroll = Math.max(0, contentH - listH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        gg.enableScissor(rx, listY, rx + rw, listY + listH);
        int ry = listY - scroll;
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.assigned_workers"), rx, ry, GOLD_BRIGHT, false);
        ry += 13;
        if (assigned.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.agriculture.empty.workers"), rx + 4, ry, MUTED, false);
            ry += 14;
        }
        for (int i = 0; i < assigned.size(); i++) {
            CompoundTag w = assigned.getCompound(i);
            if (ry + 20 >= listY && ry <= listY + listH) {
                gg.fill(rx, ry, rx + rw - 6, ry + 19, BG_STEEL);
                gg.renderOutline(rx, ry, rw - 6, 19, OLIVE_BRIGHT);
                String line = w.getString("name") + " • " + w.getString("profession") + " [" + w.getString("state") + "]";
                gg.drawString(font, font.plainSubstrByWidth(line, rw - 82), rx + 5, ry + 5, IVORY, false);
                if (canAssign) {
                    UUID cid = w.getUUID("id");
                    int bx = rx + rw - 70;
                    boolean hov = mouseX >= bx && mouseX < bx + 60 && mouseY >= Math.max(ry + 2, listY) && mouseY < Math.min(ry + 17, listY + listH);
                    drawBtn(gg, bx, ry + 2, 60, 15, Component.translatable("hn.agriculture.btn.unassign"), hov, false, false);
                    clicks.add(new RectAction(bx, Math.max(ry + 2, listY), 60, 15, () -> sendOp(Op.UNASSIGN_WORKER, cid.toString(), "", "")));
                }
            }
            ry += 22;
        }

        ry += 6;
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.available_workers"), rx, ry, GOLD_ANTIQUE, false);
        ry += 13;
        if (available.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.agriculture.empty.avail_workers"), rx + 4, ry, MUTED, false);
        }
        for (int i = 0; i < available.size(); i++) {
            CompoundTag w = available.getCompound(i);
            if (ry + 20 >= listY && ry <= listY + listH) {
                gg.fill(rx, ry, rx + rw - 6, ry + 19, BG_STEEL);
                gg.renderOutline(rx, ry, rw - 6, 19, 0xFF394754);
                String line = w.getString("name") + " • " + w.getString("profession");
                gg.drawString(font, font.plainSubstrByWidth(line, rw - 82), rx + 5, ry + 5, PARCHMENT, false);
                if (canAssign) {
                    UUID cid = w.getUUID("id");
                    int bx = rx + rw - 70;
                    boolean hov = mouseX >= bx && mouseX < bx + 60 && mouseY >= Math.max(ry + 2, listY) && mouseY < Math.min(ry + 17, listY + listH);
                    drawBtn(gg, bx, ry + 2, 60, 15, Component.translatable("hn.agriculture.btn.assign"), hov, false, true);
                    clicks.add(new RectAction(bx, Math.max(ry + 2, listY), 60, 15, () -> sendOp(Op.ASSIGN_WORKER, cid.toString(), "", "")));
                }
            }
            ry += 22;
        }
        gg.disableScissor();
        drawScrollbar(gg, rx + rw - 4, listY, listH, scroll, maxScroll);
    }

    // =========================================================================
    // SECTION 5: AGRICULTURAL STORAGE (ÜRÜN DEPOSU)
    // =========================================================================

    private void renderStorage(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.storage"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        boolean canStor = data.getBoolean("canAccessStorage");
        ListTag storages = data.getList("storages", Tag.TAG_COMPOUND);
        int rx = ix + 6, rw = iw - 12;

        gg.drawString(font, Component.translatable("hn.agriculture.note.storage_cmd"), rx, iy + 18, PARCHMENT, false);
        int listY = iy + 32;
        int listH = ih - 38;
        maxScroll = Math.max(0, storages.size() * 26 - listH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        if (storages.isEmpty()) {
            drawCenteredMuted(gg, "hn.agriculture.empty.storage");
            return;
        }

        gg.enableScissor(rx, listY, rx + rw, listY + listH);
        int ry = listY - scroll;
        for (int i = 0; i < storages.size(); i++) {
            CompoundTag s = storages.getCompound(i);
            if (ry + 24 >= listY && ry <= listY + listH) {
                gg.fill(rx, ry, rx + rw - 6, ry + 23, BG_STEEL);
                gg.renderOutline(rx, ry, rw - 6, 23, s.getBoolean("depot") ? GOLD_ANTIQUE : 0xFF394754);
                String status = s.getBoolean("loaded")
                        ? (s.getInt("items") + " items (" + s.getInt("usedSlots") + "/" + s.getInt("totalSlots") + " slots)")
                        : Component.translatable("hn.agriculture.unloaded").getString();
                gg.drawString(font, s.getString("label") + " @ " + s.getString("posStr"), rx + 5, ry + 3, IVORY, false);
                gg.drawString(font, status + (s.getBoolean("depot") ? " [DEPOT]" : ""), rx + 5, ry + 13,
                        s.getBoolean("loaded") ? GOOD : WARN, false);
                if (canStor) {
                    long posLong = s.getLong("posLong");
                    int bx = rx + rw - 62;
                    boolean hov = mouseX >= bx && mouseX < bx + 52 && mouseY >= Math.max(ry + 3, listY) && mouseY < Math.min(ry + 20, listY + listH);
                    drawBtn(gg, bx, ry + 3, 52, 16, Component.translatable("hn.agriculture.btn.remove"), hov, false, false);
                    clicks.add(new RectAction(bx, Math.max(ry + 3, listY), 52, 16, () -> sendOp(Op.REMOVE_STORAGE, Long.toString(posLong), "", "")));
                }
            }
            ry += 26;
        }
        gg.disableScissor();
        drawScrollbar(gg, rx + rw - 4, listY, listH, scroll, maxScroll);
    }

    // =========================================================================
    // SECTION 6: AGRICULTURAL MACHINERY (TARIM MAKİNELERİ)
    // =========================================================================

    private void renderMachinery(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.machinery"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        CompoundTag m = data.getCompound("modifiers");
        int rx = ix + 6, rw = iw - 12;
        String summary = String.format(Locale.ROOT, "%s: %+.0f%%   |   %s: %+.0f%%",
                Component.translatable("hn.agriculture.mod.machinery").getString(), m.getDouble("machinery") * 100.0,
                Component.translatable("hn.agriculture.mod.fuel").getString(), m.getDouble("fuel") * 100.0);
        gg.drawString(font, summary, rx, iy + 18, GOLD_BRIGHT, false);

        ListTag vehicles = data.getList("vehicles", Tag.TAG_COMPOUND);
        if (vehicles.isEmpty()) {
            drawCenteredMuted(gg, "hn.agriculture.empty.machinery");
            return;
        }
        int listY = iy + 34;
        int listH = ih - 40;
        maxScroll = Math.max(0, vehicles.size() * 26 - listH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        gg.enableScissor(rx, listY, rx + rw, listY + listH);
        int ry = listY - scroll;
        for (int i = 0; i < vehicles.size(); i++) {
            CompoundTag v = vehicles.getCompound(i);
            if (ry + 24 >= listY && ry <= listY + listH) {
                gg.fill(rx, ry, rx + rw - 6, ry + 23, BG_STEEL);
                gg.renderOutline(rx, ry, rw - 6, 23, 0xFF3F5260);
                String kind = v.getString("kind");
                gg.drawString(font, "[" + kind + "] " + v.getString("name"), rx + 5, ry + 3, IVORY, false);
                gg.drawString(font, "Pos: " + v.getString("posStr") + "  •  Ops: " + v.getLong("ops"), rx + 5, ry + 13, PARCHMENT, false);
            }
            ry += 26;
        }
        gg.disableScissor();
        drawScrollbar(gg, rx + rw - 4, listY, listH, scroll, maxScroll);
    }

    // =========================================================================
    // SECTION 7: LIVESTOCK (HAYVANCILIK)
    // =========================================================================

    private void renderLivestock(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.livestock"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        CompoundTag live = data.getCompound("livestock");
        CompoundTag m = data.getCompound("modifiers");
        int rx = ix + 6, rw = iw - 12, cy = iy + 18;

        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.mod.livestock",
                String.format(Locale.ROOT, "%+.0f%%", m.getDouble("finalLive") * 100.0), GOOD);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.mod.breeding_cd",
                String.format(Locale.ROOT, "%+.0f%%", m.getDouble("breeding") * 100.0),
                m.getDouble("breeding") <= 0 ? GOOD : BAD);
        cy += 6;

        gg.drawString(font, Component.translatable("hn.agriculture.lbl.live_census",
                live.getInt("loadedParcels"), live.getInt("totalParcels")), rx, cy, GOLD_BRIGHT, false);
        cy += 13;

        // 5-tile animal census strip
        int gap = 4, bw = (rw - gap * 4) / 5;
        String[] labels = {"Cattle", "Sheep", "Chickens", "Pigs", "Other"};
        int[] counts = {live.getInt("cattle"), live.getInt("sheep"), live.getInt("chickens"), live.getInt("pigs"), live.getInt("other")};
        for (int i = 0; i < 5; i++) {
            int bx = rx + i * (bw + gap);
            gg.fill(bx, cy, bx + bw, cy + 30, BG_STEEL);
            gg.renderOutline(bx, cy, bw, 30, GOLD_BORDER);
            gg.drawCenteredString(font, String.valueOf(counts[i]), bx + bw / 2, cy + 5, GOLD_BRIGHT);
            gg.drawCenteredString(font, font.plainSubstrByWidth(labels[i], bw - 4), bx + bw / 2, cy + 18, PARCHMENT);
        }
        cy += 38;

        if (live.getBoolean("partialUnloaded")) {
            gg.drawString(font, Component.translatable("hn.agriculture.warn.partial_unloaded"), rx, cy, WARN, false);
            cy += 13;
        }

        // Real recorded livestock production breakdown
        CompoundTag outs = live.getCompound("outputs");
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.recorded_outputs"), rx, cy, GOLD_ANTIQUE, false);
        cy += 13;
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.live.offspring", String.valueOf(outs.getLong("offspring")), IVORY);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.live.milk", String.valueOf(outs.getLong("milk")), IVORY);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.live.wool", String.valueOf(outs.getLong("wool")), IVORY);
    }

    // =========================================================================
    // SECTION 8: PRODUCTION STATISTICS (ÜRETİM İSTATİSTİKLERİ)
    // =========================================================================

    private void renderProduction(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.production"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        CompoundTag st = data.getCompound("stats");
        int rx = ix + 6, rw = iw - 12, cy = iy + 18;

        // Top 4 KPI Tiles
        int gap = 4, bw = (rw - gap * 3) / 4;
        drawKpiTile(gg, rx, cy, bw, 32, Component.translatable("hn.agriculture.kpi.crops").getString(),
                String.valueOf(st.getLong("totalCrops")), GOOD);
        drawKpiTile(gg, rx + bw + gap, cy, bw, 32, Component.translatable("hn.agriculture.kpi.bonus").getString(),
                "+" + st.getLong("bonusYield"), GOLD_BRIGHT);
        drawKpiTile(gg, rx + (bw + gap) * 2, cy, bw, 32, Component.translatable("hn.agriculture.kpi.livestock").getString(),
                String.valueOf(st.getLong("totalLivestock")), IVORY);
        drawKpiTile(gg, rx + (bw + gap) * 3, cy, bw, 32, Component.translatable("hn.agriculture.kpi.npc_mach").getString(),
                st.getLong("npcDeliveries") + " / " + st.getLong("machineryOps"), PARCHMENT);
        cy += 38;

        // 14-day Historical Production Bar Chart
        int chartH = 74;
        gg.fill(rx, cy, rx + rw, cy + chartH, BG_STEEL);
        gg.renderOutline(rx, cy, rw, chartH, GOLD_BORDER);
        gg.drawString(font, Component.translatable("hn.agriculture.lbl.daily_chart"), rx + 5, cy + 4, GOLD_ANTIQUE, false);

        ListTag hist = st.getList("history", Tag.TAG_COMPOUND);
        if (hist.isEmpty()) {
            gg.drawCenteredString(font, Component.translatable("hn.agriculture.empty.stats"), rx + rw / 2, cy + chartH / 2, MUTED);
        } else {
            long peak = 1L;
            for (int i = 0; i < hist.size(); i++) peak = Math.max(peak, hist.getCompound(i).getLong("Crops"));
            int barCount = Math.min(14, hist.size());
            int barAreaW = rw - 16;
            int barW = Math.max(6, (barAreaW - (barCount - 1) * 3) / Math.max(1, barCount));
            int baseLine = cy + chartH - 8;
            int maxBarH = chartH - 26;
            for (int i = 0; i < barCount; i++) {
                CompoundTag b = hist.getCompound(hist.size() - barCount + i);
                long cVal = b.getLong("Crops");
                long bonusVal = b.getLong("Bonus");
                int bh = Math.max(2, (int) Math.round((cVal / (double) peak) * maxBarH));
                int bx = rx + 8 + i * (barW + 3);
                gg.fill(bx, baseLine - bh, bx + barW, baseLine, OLIVE_BRIGHT);
                if (bonusVal > 0) {
                    int bbh = Math.max(1, (int) Math.round((bonusVal / (double) Math.max(1L, cVal)) * bh));
                    gg.fill(bx, baseLine - bh, bx + barW, baseLine - bh + bbh, GOLD_ANTIQUE);
                }
                if (mouseX >= bx && mouseX < bx + barW && mouseY >= baseLine - maxBarH && mouseY <= baseLine) {
                    tips.add(new HoverTip(bx, baseLine - maxBarH, barW, maxBarH, List.of(
                            Component.literal("Day " + b.getLong("Day") + ": " + cVal + " crops (+" + bonusVal + " bonus)"),
                            Component.literal("Player: " + b.getLong("P") + " | NPC: " + b.getLong("N")
                                    + " | Create: " + b.getLong("C") + " | HNA: " + b.getLong("H"))
                    )));
                }
            }
        }
        cy += chartH + 8;

        // Financials + Top Crops Breakdown
        String cur = data.getString("currency");
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.fin.infra_spent", st.getLong("infraSpent") + " " + cur, PARCHMENT);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.fin.maint_paid", st.getLong("maintPaid") + " " + cur, PARCHMENT);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.fin.subsidies", st.getLong("subsidies") + " " + cur, GOOD);

        CompoundTag cb = st.getCompound("cropBreakdown");
        if (!cb.isEmpty() && cy + 12 < iy + ih) {
            StringBuilder sb = new StringBuilder();
            for (String k : cb.getAllKeys()) {
                if (sb.length() > 0) sb.append(" • ");
                String shortKey = k.contains(":") ? k.substring(k.indexOf(':') + 1) : k;
                sb.append(shortKey).append(": ").append(cb.getLong(k));
            }
            gg.drawString(font, font.plainSubstrByWidth(sb.toString(), rw), rx, cy + 4, IVORY, false);
        }
    }

    // =========================================================================
    // SECTION 9: CLIMATE CONDITIONS (İKLİM KOŞULLARI — HNS INTEGRATION)
    // =========================================================================

    private void renderClimate(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.climate"));
        CompoundTag cli = data.getCompound("climate");
        int rx = ix + 6, rw = iw - 12, cy = iy + 18;

        boolean hns = cli.getBoolean("hnsLoaded");
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.cli.engine",
                Component.translatable(hns ? "hn.agriculture.cli.engine_hns" : "hn.agriculture.cli.engine_std").getString(), hns ? GOOD : WARN);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.cli.date_season",
                cli.getString("date") + " • " + cli.getString("season") + " (" + cli.getString("phase") + ")", GOLD_BRIGHT);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.cli.region_weather",
                cli.getString("region") + " • " + cli.getString("weather")
                        + String.format(Locale.ROOT, " (%.1f°, %.1f°)", cli.getDouble("lat"), cli.getDouble("lon")), IVORY);
        cy = drawKv(gg, rx, cy, rw, "hn.agriculture.cli.temp_moisture",
                Component.translatable("hn.agriculture.cli.temp_moist_val",
                        String.format(Locale.ROOT, "%.1f", cli.getDouble("tempC")),
                        String.format(Locale.ROOT, "%.0f", cli.getDouble("moisture") * 100.0)).getString(),
                cli.getBoolean("frost") ? BAD : (cli.getBoolean("drought") ? WARN : GOOD));

        // Status badges: Frost / Drought / Greenhouse / Irrigated
        String flags = (cli.getBoolean("frost") ? "[" + Component.translatable("hn.agriculture.cli.flag_frost").getString() + "] " : "")
                + (cli.getBoolean("drought") ? "[" + Component.translatable("hn.agriculture.cli.flag_drought").getString() + "] " : "")
                + (cli.getBoolean("greenhouse")
                        ? "[" + Component.translatable(cli.getBoolean("heated") ? "hn.agriculture.cli.flag_heated_gh" : "hn.agriculture.cli.flag_gh").getString() + "] "
                        : "[" + Component.translatable("hn.agriculture.cli.flag_outdoor").getString() + "] ")
                + "[" + Component.translatable(cli.getBoolean("irrigated") ? "hn.agriculture.cli.flag_irrigated" : "hn.agriculture.cli.flag_dry").getString() + "]";
        gg.drawString(font, font.plainSubstrByWidth(flags, rw), rx, cy + 2, cli.getBoolean("forbidsGrowth") ? BAD : GOLD_ANTIQUE, false);
        cy += 16;

        // Per-Crop Suitability Progress Bars
        gg.drawString(font, Component.translatable("hn.agriculture.cli.crop_suitability"), rx, cy, GOLD_BRIGHT, false);
        cy += 13;

        CompoundTag crops = cli.getCompound("crops");
        List<String> keys = new ArrayList<>(crops.getAllKeys());
        int colW = (rw - 8) / 2;
        for (int i = 0; i < keys.size(); i++) {
            String k = keys.get(i);
            double suit = Math.max(0.0, Math.min(1.0, crops.getDouble(k)));
            int col = i % 2;
            int row = i / 2;
            int bx = rx + col * (colW + 8);
            int by = cy + row * 20;
            if (by + 18 > iy + ih - 4) break;
            String shortName = k.contains(":") ? k.substring(k.indexOf(':') + 1).replace("_stem", "") : k;
            gg.drawString(font, shortName, bx, by, IVORY, false);
            String pct = suit <= 0.001
                    ? "0% (" + Component.translatable("hn.agriculture.cli.blocked").getString() + ")"
                    : String.format(Locale.ROOT, "%.0f%%", suit * 100.0);
            gg.drawString(font, pct, bx + colW - font.width(pct), by, suit <= 0.001 ? BAD : (suit >= 0.75 ? GOOD : WARN), false);
            gg.fill(bx, by + 10, bx + colW, by + 15, 0xFF0E1419);
            int fillW = (int) Math.round(colW * suit);
            gg.fill(bx, by + 10, bx + fillW, by + 15, suit <= 0.001 ? BAD : (suit >= 0.75 ? OLIVE_BRIGHT : WARN));
            gg.renderOutline(bx, by + 10, colW, 5, 0xFF394754);
        }
    }

    // =========================================================================
    // SECTION 10: PERMISSIONS (YETKİLER)
    // =========================================================================

    private void renderPermissions(GuiGraphics gg, int mouseX, int mouseY) {
        int ix = bodyX + 6, iy = bodyY + 6, iw = bodyW - 12, ih = bodyH - 12;
        drawCard(gg, ix, iy, iw, ih, Component.translatable("hn.agriculture.sec.permissions"));
        if (!data.getBoolean("hasEnterprise")) {
            drawCenteredMuted(gg, "hn.agriculture.need_enterprise");
            return;
        }
        boolean canManage = data.getBoolean("canManageMembers");
        int rx = ix + 6, rw = iw - 12;

        // Invite button beside inputBox (at bodyY + 24)
        int invX = bodyX + bodyW - 96;
        int invY = bodyY + 23;
        boolean invHov = canManage && mouseX >= invX && mouseX < invX + 86 && mouseY >= invY && mouseY < invY + 17;
        drawBtn(gg, invX, invY, 86, 17, Component.translatable("hn.agriculture.btn.invite"), invHov, !canManage, true);
        if (canManage) {
            clicks.add(new RectAction(invX, invY, 86, 17, () -> {
                if (inputBox != null && !inputBox.getValue().isBlank()) {
                    sendOp(Op.INVITE_MEMBER, inputBox.getValue().trim(), "", "");
                }
            }));
        }

        int listY = bodyY + 46;
        if (data.getBoolean("hasPendingInvite")) {
            boolean accHov = mouseX >= rx && mouseX < rx + 160 && mouseY >= listY && mouseY < listY + 17;
            drawBtn(gg, rx, listY, 160, 17, Component.translatable("hn.agriculture.btn.accept_invite"), accHov, false, true);
            clicks.add(new RectAction(rx, listY, 160, 17, () -> sendOp(Op.ACCEPT_INVITE, "", "", "")));
            listY += 22;
        }

        ListTag members = data.getList("members", Tag.TAG_COMPOUND);
        int listH = (iy + ih - 6) - listY;
        maxScroll = Math.max(0, members.size() * 34 - listH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        gg.enableScissor(rx, listY, rx + rw, listY + listH);
        int ry = listY - scroll;
        FarmRole[] roleOrder = {FarmRole.WORKER, FarmRole.MEMBER, FarmRole.MANAGER, FarmRole.DIRECTOR};
        for (int i = 0; i < members.size(); i++) {
            CompoundTag m = members.getCompound(i);
            if (ry + 32 >= listY && ry <= listY + listH) {
                UUID uid = m.getUUID("id");
                String roleStr = m.getString("role");
                gg.fill(rx, ry, rx + rw - 6, ry + 31, BG_STEEL);
                gg.renderOutline(rx, ry, rw - 6, 31, 0xFF394754);
                gg.drawString(font, m.getString("name") + "  [" + roleStr + "]", rx + 5, ry + 4, IVORY, false);

                // Granular permission pills summary
                ListTag perms = m.getList("perms", Tag.TAG_STRING);
                StringBuilder pb = new StringBuilder();
                for (int p = 0; p < perms.size(); p++) {
                    if (p > 0) pb.append(", ");
                    pb.append(perms.getString(p).replace("_", " "));
                }
                gg.drawString(font, font.plainSubstrByWidth(pb.toString(), rw - 120), rx + 5, ry + 17, MUTED, false);

                if (canManage && !"OWNER".equals(roleStr)) {
                    int kickX = rx + rw - 56;
                    boolean kh = mouseX >= kickX && mouseX < kickX + 46 && mouseY >= Math.max(ry + 6, listY) && mouseY < Math.min(ry + 22, listY + listH);
                    drawBtn(gg, kickX, ry + 6, 46, 16, Component.translatable("hn.agriculture.btn.kick"), kh, false, false);
                    clicks.add(new RectAction(kickX, Math.max(ry + 6, listY), 46, 16, () -> sendOp(Op.REMOVE_MEMBER, uid.toString(), "", "")));

                    int roleX = kickX - 58;
                    boolean rh = mouseX >= roleX && mouseX < roleX + 54 && mouseY >= Math.max(ry + 6, listY) && mouseY < Math.min(ry + 22, listY + listH);
                    drawBtn(gg, roleX, ry + 6, 54, 16, Component.translatable("hn.agriculture.btn.role"), rh, false, true);
                    FarmRole curR = FarmRole.parse(roleStr);
                    int nextIdx = 0;
                    for (int r = 0; r < roleOrder.length; r++) {
                        if (roleOrder[r] == curR) { nextIdx = (r + 1) % roleOrder.length; break; }
                    }
                    FarmRole nextRole = roleOrder[nextIdx];
                    clicks.add(new RectAction(roleX, Math.max(ry + 6, listY), 54, 16, () -> sendOp(Op.SET_ROLE, uid.toString(), nextRole.name(), "")));
                }
            }
            ry += 34;
        }
        gg.disableScissor();
        drawScrollbar(gg, rx + rw - 4, listY, listH, scroll, maxScroll);
    }

    // ==================== DRAWING HELPERS ====================

    private int drawKv(GuiGraphics gg, int x, int y, int w, String labelKey, String value, int valColor) {
        return drawKvStep(gg, x, y, w, 13, labelKey, value, valColor);
    }

    private int drawKvStep(GuiGraphics gg, int x, int y, int w, int step, String labelKey, String value, int valColor) {
        String lbl = Component.translatable(labelKey).getString();
        String v = font.plainSubstrByWidth(value == null ? "—" : value, (int) (w * 0.48));
        int valW = font.width(v);
        gg.drawString(font, font.plainSubstrByWidth(lbl, Math.max(24, w - valW - 6)), x, y, MUTED, false);
        gg.drawString(font, v, x + w - valW, y, valColor, false);
        return y + step;
    }

    private int drawModRow(GuiGraphics gg, int x, int y, int w, String labelKey, double val, boolean lowerIsBetter,
                           String detailTip, int mouseX, int mouseY) {
        return drawModRowStep(gg, x, y, w, 13, labelKey, val, lowerIsBetter, detailTip, mouseX, mouseY);
    }

    private int drawModRowStep(GuiGraphics gg, int x, int y, int w, int step, String labelKey, double val, boolean lowerIsBetter,
                               String detailTip, int mouseX, int mouseY) {
        String lbl = Component.translatable(labelKey).getString();
        String vStr = Math.abs(val) < 1e-4 ? "0%" : String.format(Locale.ROOT, "%+.0f%%", val * 100.0);
        int col = Math.abs(val) < 1e-4 ? MUTED : ((lowerIsBetter ? val < 0 : val > 0) ? GOOD : BAD);
        int vw = font.width(vStr);
        gg.drawString(font, font.plainSubstrByWidth(lbl, Math.max(24, w - vw - 6)), x, y, PARCHMENT, false);
        gg.drawString(font, vStr, x + w - vw, y, col, false);
        if (!detailTip.isEmpty() && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + step) {
            tips.add(new HoverTip(x, y, w, step, List.of(Component.literal(detailTip))));
        }
        return y + step;
    }

    private void drawKpiTile(GuiGraphics gg, int x, int y, int w, int h, String label, String val, int valCol) {
        gg.fill(x, y, x + w, y + h, BG_STEEL);
        gg.renderOutline(x, y, w, h, GOLD_BORDER);
        gg.drawCenteredString(font, font.plainSubstrByWidth(val, w - 4), x + w / 2, y + 6, valCol);
        gg.drawCenteredString(font, font.plainSubstrByWidth(label, w - 4), x + w / 2, y + 19, MUTED);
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

    private void drawScrollbar(GuiGraphics gg, int x, int y, int h, int sc, int maxSc) {
        if (maxSc <= 0) return;
        gg.fill(x, y, x + 3, y + h, 0xFF0E1419);
        int th = Math.max(18, (int) (h * ((float) h / (h + maxSc))));
        int ty = y + (int) ((h - th) * ((float) sc / maxSc));
        gg.fill(x, ty, x + 3, ty + th, GOLD_ANTIQUE);
    }

    private void drawCenteredMuted(GuiGraphics gg, String key) {
        gg.drawCenteredString(font, Component.translatable(key), bodyX + bodyW / 2, bodyY + bodyH / 2 - 4, MUTED);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0) {
            for (int i = clicks.size() - 1; i >= 0; i--) {
                if (clicks.get(i).contains(mouseX, mouseY)) {
                    clicks.get(i).action().run();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (delta * 18)));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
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
