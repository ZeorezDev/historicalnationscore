package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.map.MapModels.FocusKind;
import dev.zeorez.historicalnations.property.PropertyModels.AllocationMode;
import dev.zeorez.historicalnations.property.PropertyModels.PublicServiceType;
import dev.zeorez.historicalnations.property.PropertyModels.StationMode;
import dev.zeorez.historicalnations.property.PropertyNetwork;
import dev.zeorez.historicalnations.property.PropertyNetwork.MarketTab;
import dev.zeorez.historicalnations.property.PropertyNetwork.PlotOp;
import dev.zeorez.historicalnations.property.PropertyNetwork.PlotRequest;
import dev.zeorez.historicalnations.property.PropertyOwnership.CollectiveRole;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Universal Hearts of Iron IV-inspired Plot & Quarter Management Interface covering all 13 existing HNC plot kinds.
 *
 * Eight sections:
 * 1. Overview (Genel Bakış)
 * 2. Ownership (Mülkiyet)
 * 3. Sale (Satış)
 * 4. Rental (Kiralama)
 * 5. Allocation (Tahsis)
 * 6. Functionality (İşlev Yönetimi)
 * 7. Permissions (Yetkiler)
 * 8. History (İşlem Geçmişi)
 *
 * Strictly client presentation — every mutation dispatches to {@link PropertyNetwork} and is re-validated server-side.
 */
public final class PlotManagementScreen extends Screen {
    private static final int BG_STEEL = 0xFF131B22;
    private static final int CARD_DARK = 0xFF1A232B;
    private static final int CARD_HOVER = 0xFF24303B;
    private static final int OLIVE_FILL = 0xFF354332;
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

    private static final DateTimeFormatter SHORT_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
    private static int serial = (int) (System.currentTimeMillis() & 0xFFFF);

    public enum Section {
        OVERVIEW("hn.property.sec.overview"),
        OWNERSHIP("hn.property.sec.ownership"),
        SALE("hn.property.sec.sale"),
        RENTAL("hn.property.sec.rental"),
        ALLOCATION("hn.property.sec.allocation"),
        FUNCTIONALITY("hn.property.sec.functionality"),
        PERMISSIONS("hn.property.sec.permissions"),
        HISTORY("hn.property.sec.history");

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
    private int scroll = 0, maxScroll = 0;

    // Interactive draft state synced from snapshot
    private EditBox inputA, inputB;
    private int selectedCurrencyIdx = 0;
    private int rentIntervalDays = 7;
    private int rentDuration = 4;
    private boolean rentAutoRenew = true;
    private boolean rentForeign = false;
    private boolean rentHistCal = true;
    private final EnumSet<PropertyPerm> rentDraftPerms = PropertyPerm.defaultTenantPerms();
    private AllocationMode allocMode = AllocationMode.FREE_HOUSING;
    private CollectiveRole memberRole = CollectiveRole.MEMBER;
    private boolean confirmBuy = false;
    private PublicServiceType pubServiceDraft = PublicServiceType.CIVIC_HALL;
    private StationMode stationModeDraft = StationMode.RAIL;

    private final List<RectAction> clicks = new ArrayList<>();
    private final List<HoverTip> tips = new ArrayList<>();

    private record RectAction(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record HoverTip(int x, int y, int w, int h, List<Component> lines) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public PlotManagementScreen(Screen parent, CompoundTag snapshot) {
        super(Component.translatable("hn.property.screen.title"));
        this.parent = parent;
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        syncDraftFromData();
    }

    public void accept(CompoundTag snapshot, Component fb, boolean ok) {
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        if (fb != null && !fb.getString().isEmpty()) {
            this.feedback = fb;
            this.feedbackOk = ok;
        }
        this.confirmBuy = false;
        syncDraftFromData();
        syncInputsForSection();
    }

    /** Visual-test helper for deterministic screenshot capture across all 8 sections. */
    public void selectSectionForPreview(Section sec) {
        this.activeSection = sec == null ? Section.OVERVIEW : sec;
        this.scroll = 0;
        this.confirmBuy = false;
        syncInputsForSection();
    }

    private void syncDraftFromData() {
        List<String> curs = currencies();
        String defCur = data.getString("defaultCurrency");
        CompoundTag sale = data.getCompound("sale");
        String targetCur = sale.getBoolean("listed") ? sale.getString("currency") : defCur;
        int idx = curs.indexOf(targetCur);
        selectedCurrencyIdx = idx >= 0 ? idx : 0;

        CompoundTag ro = data.getCompound("rentalOffer");
        rentIntervalDays = Math.max(1, ro.contains("IntervalDays") ? ro.getInt("IntervalDays") : 7);
        rentDuration = Math.max(1, ro.contains("Duration") ? ro.getInt("Duration") : 4);
        rentAutoRenew = !ro.contains("AutoRenew") || ro.getBoolean("AutoRenew");
        rentForeign = ro.getBoolean("Foreign");
        rentHistCal = !ro.contains("HistCal") || ro.getBoolean("HistCal");
        rentDraftPerms.clear();
        for (Tag t : ro.getList("Perms", Tag.TAG_STRING)) {
            PropertyPerm pp = PropertyPerm.parse(t.getAsString());
            if (pp != null) rentDraftPerms.add(pp);
        }
        if (rentDraftPerms.isEmpty()) rentDraftPerms.addAll(PropertyPerm.defaultTenantPerms());

        CompoundTag fn = data.getCompound("function");
        pubServiceDraft = PublicServiceType.parse(fn.getString("PubType"));
        stationModeDraft = StationMode.parse(fn.getString("StaMode"));
    }

    private List<String> currencies() {
        List<String> out = new ArrayList<>();
        for (Tag t : data.getList("currencies", Tag.TAG_STRING)) out.add(t.getAsString());
        if (out.isEmpty()) out.add(dev.zeorez.historicalnations.api.EconomyApi.REFERENCE);
        return out;
    }

    private String selectedCurrency() {
        List<String> c = currencies();
        if (selectedCurrencyIdx < 0 || selectedCurrencyIdx >= c.size()) selectedCurrencyIdx = 0;
        return c.get(selectedCurrencyIdx);
    }

    private void send(PlotOp op, String a1, String a2, String a3) {
        UUID pid = data.hasUUID("parcelId") ? data.getUUID("parcelId") : null;
        PropertyNetwork.sendPlotToServer(new PlotRequest(op, pid, data.getBoolean("isQuarter"), a1, a2, a3, ++serial));
    }

    @Override
    protected void init() {
        panelW = Math.min(606, width - 12);
        panelH = Math.min(346, height - 10);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        navX = left + 8;
        navY = top + 34;
        navW = Math.min(114, Math.max(92, panelW / 5));
        navH = panelH - 54;

        bodyX = navX + navW + 6;
        bodyY = top + 34;
        bodyW = (left + panelW - 8) - bodyX;
        bodyH = panelH - 54;

        inputA = addRenderableWidget(new EditBox(font, bodyX + 6, bodyY + 20, Math.max(100, bodyW / 2 - 12), 16, Component.empty()));
        inputA.setMaxLength(64);
        inputB = addRenderableWidget(new EditBox(font, bodyX + bodyW / 2 + 4, bodyY + 20, Math.max(90, bodyW / 2 - 12), 16, Component.empty()));
        inputB.setMaxLength(64);
        syncInputsForSection();
    }

    private void syncInputsForSection() {
        if (inputA == null || inputB == null) return;
        inputA.setVisible(false);
        inputB.setVisible(false);
        boolean canManage = data.getBoolean("canManage");
        boolean canManageRent = data.getBoolean("canManageRentals");
        boolean canManageFunc = data.getBoolean("canManageFunction");
        String kind = data.getString("kind");

        switch (activeSection) {
            case OWNERSHIP -> {
                if (canManage) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 132);
                    inputA.setWidth(Math.min(165, bodyW - 115));
                    inputA.setValue("");
                    inputA.setHint(Component.translatable("hn.property.hint.player_or_collective"));
                }
            }
            case SALE -> {
                if (data.getBoolean("canSellTransfer")) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 24);
                    inputA.setWidth(100);
                    CompoundTag sale = data.getCompound("sale");
                    inputA.setValue(sale.getBoolean("listed") ? String.valueOf(sale.getLong("basePrice")) : "250");
                    inputA.setHint(Component.translatable("hn.property.hint.price"));
                }
            }
            case RENTAL -> {
                if (canManageRent && !data.contains("activeRental", Tag.TAG_COMPOUND)) {
                    CompoundTag ro = data.getCompound("rentalOffer");
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 24);
                    inputA.setWidth(86);
                    inputA.setValue(String.valueOf(ro.getLong("Rent") > 0 ? ro.getLong("Rent") : 50));
                    inputA.setHint(Component.translatable("hn.property.hint.rent"));

                    inputB.setVisible(true);
                    inputB.setPosition(bodyX + 98, bodyY + 24);
                    inputB.setWidth(86);
                    inputB.setValue(String.valueOf(ro.getLong("Deposit")));
                    inputB.setHint(Component.translatable("hn.property.hint.deposit"));
                }
            }
            case ALLOCATION -> {
                if (canManage) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 24);
                    inputA.setWidth(130);
                    inputA.setValue("");
                    inputA.setHint(Component.translatable("hn.property.hint.player_name"));

                    inputB.setVisible(true);
                    inputB.setPosition(bodyX + 142, bodyY + 24);
                    inputB.setWidth(74);
                    inputB.setValue("25");
                    inputB.setHint(Component.translatable("hn.property.hint.subsidy"));
                }
            }
            case FUNCTIONALITY -> {
                CompoundTag fn = data.getCompound("function");
                if ("EMBASSY".equals(kind) && canManageFunc) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 46);
                    inputA.setWidth(125);
                    inputA.setValue(fn.getString("embassyNationName"));
                    inputA.setHint(Component.translatable("hn.property.hint.nation_name"));
                    inputB.setVisible(true);
                    inputB.setPosition(bodyX + 137, bodyY + 46);
                    inputB.setWidth(125);
                    inputB.setValue(fn.getString("ambassadorName"));
                    inputB.setHint(Component.translatable("hn.property.hint.ambassador"));
                } else if ("INN".equals(kind) && canManageFunc) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 48);
                    inputA.setWidth(85);
                    inputA.setValue(String.valueOf(fn.getLong("InnFee")));
                    inputA.setHint(Component.translatable("hn.property.hint.inn_fee"));
                    inputB.setVisible(true);
                    inputB.setPosition(bodyX + 97, bodyY + 48);
                    inputB.setWidth(65);
                    inputB.setValue(String.valueOf(Math.max(1, fn.getInt("InnHours"))));
                    inputB.setHint(Component.translatable("hn.property.hint.hours"));
                } else if ("PUBLIC".equals(kind) && canManageFunc) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 48);
                    inputA.setWidth(95);
                    inputA.setValue(String.valueOf(fn.getLong("PubUpkeep")));
                    inputA.setHint(Component.translatable("hn.property.hint.upkeep"));
                } else if ("WILDS".equals(kind) && canManageFunc) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 96);
                    inputA.setWidth(135);
                    inputA.setValue("");
                    inputA.setHint(Component.translatable("hn.property.hint.player_name"));
                } else if ("BANK".equals(kind)) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 52);
                    inputA.setWidth(100);
                    inputA.setValue("100");
                    inputA.setHint(Component.translatable("hn.property.hint.amount"));
                } else if ("STATION".equals(kind) && canManageFunc) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 14, bodyY + 52);
                    inputA.setWidth(125);
                    inputA.setValue(fn.getString("StaRoute"));
                    inputA.setHint(Component.translatable("hn.property.hint.route"));
                    inputB.setVisible(true);
                    inputB.setPosition(bodyX + 145, bodyY + 52);
                    inputB.setWidth(70);
                    inputB.setValue(String.valueOf(fn.getLong("StaFee")));
                    inputB.setHint(Component.translatable("hn.property.hint.ticket"));
                }
            }
            case PERMISSIONS -> {
                if (canManage) {
                    inputA.setVisible(true);
                    inputA.setPosition(bodyX + 6, bodyY + 24);
                    inputA.setWidth(135);
                    inputA.setValue("");
                    inputA.setHint(Component.translatable("hn.property.hint.player_name"));
                }
            }
            default -> {}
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
        renderSidebar(gg, mouseX, mouseY);

        // Main Body Frame
        gg.fill(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH, BG_STEEL);
        gg.renderOutline(bodyX, bodyY, bodyW, bodyH, GOLD_BORDER);

        switch (activeSection) {
            case OVERVIEW -> renderOverview(gg, mouseX, mouseY);
            case OWNERSHIP -> renderOwnership(gg, mouseX, mouseY);
            case SALE -> renderSale(gg, mouseX, mouseY);
            case RENTAL -> renderRental(gg, mouseX, mouseY);
            case ALLOCATION -> renderAllocation(gg, mouseX, mouseY);
            case FUNCTIONALITY -> renderFunctionality(gg, mouseX, mouseY);
            case PERMISSIONS -> renderPermissions(gg, mouseX, mouseY);
            case HISTORY -> renderHistory(gg, mouseX, mouseY);
        }

        // Bottom feedback strip
        int fy = top + panelH - 16;
        if (!feedback.getString().isEmpty()) {
            gg.drawString(font, font.plainSubstrByWidth(feedback.getString(), panelW - 95),
                    left + 10, fy + 2, feedbackOk ? GOOD : BAD, false);
        } else {
            String coords = "X:" + data.getInt("blockX") + " Y:" + data.getInt("blockY") + " Z:" + data.getInt("blockZ")
                    + " • " + data.getInt("areaBlocks") + " m²";
            gg.drawString(font, coords, left + 10, fy + 2, MUTED, false);
        }

        // Market quick button in footer
        int mbw = 104;
        int mbx = left + panelW - mbw - 8;
        boolean mhov = mouseX >= mbx && mouseX < mbx + mbw && mouseY >= fy - 1 && mouseY < fy + 13;
        drawBtn(gg, mbx, fy - 1, mbw, 14, Component.translatable("hn.property.btn.market"), mhov, false, false);
        clicks.add(new RectAction(mbx, fy - 1, mbw, 14, () ->
                PropertyClientBridge.requestOpenMarket(MarketTab.FOR_SALE, null, null, this)));

        super.render(gg, mouseX, mouseY, partialTick);

        for (HoverTip tip : tips) {
            if (tip.contains(mouseX, mouseY)) {
                gg.renderComponentTooltip(font, tip.lines, mouseX, mouseY);
                break;
            }
        }
    }

    private void renderHeader(GuiGraphics gg, int mouseX, int mouseY) {
        Hoi4Assets.drawHeaderBar(gg, left + 4, top + 4, panelW - 8, 26);
        String kind = data.getString("kind");
        PropertyIcons.drawKindIcon(gg, kind, left + 10, top + 10);

        String pName = data.getString("name");
        if (pName.isEmpty()) pName = "Plot";
        String badge = data.getBoolean("isQuarter") ? " [3D]" : "";
        gg.drawString(font, font.plainSubstrByWidth(pName + badge, 210), left + 28, top + 8, GOLD_BRIGHT, true);

        String kindTitle = Component.translatable("hn.property.kind." + kind.toLowerCase(Locale.ROOT)).getString();
        String ownTitle = Component.translatable("hn.property.ownership." + data.getString("ownershipModel").toLowerCase(Locale.ROOT)).getString();
        String sub = kindTitle + "  •  " + ownTitle + "  •  " + data.getString("townName");
        gg.drawString(font, font.plainSubstrByWidth(sub, 280), left + 28, top + 19, PARCHMENT, false);

        int closeX = left + panelW - 24;
        int closeY = top + 8;
        boolean closeHov = mouseX >= closeX && mouseX < closeX + 18 && mouseY >= closeY && mouseY < closeY + 18;
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, 18, closeHov);
        clicks.add(new RectAction(closeX, closeY, 18, 18, this::onClose));

        int mapW = 72;
        int mapX = closeX - mapW - 4;
        boolean mapHov = mouseX >= mapX && mouseX < mapX + mapW && mouseY >= closeY && mouseY < closeY + 18;
        drawBtn(gg, mapX, closeY, mapW, 18, Component.translatable("hn.property.btn.map"), mapHov, false, false);
        clicks.add(new RectAction(mapX, closeY, mapW, 18, () -> {
            UUID tid = data.hasUUID("townId") ? data.getUUID("townId") : null;
            PoliticalMapScreen.openWithFocus(FocusKind.COORDS, tid, data.getInt("blockX"), data.getInt("blockZ"), this);
        }));

        String hist = data.getString("histDate");
        if (!hist.isEmpty() && mapX - font.width(hist) - 8 > left + 260) {
            gg.drawString(font, hist, mapX - font.width(hist) - 8, top + 13, GOLD_ANTIQUE, false);
        }
    }

    private void renderSidebar(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(navX, navY, navX + navW, navY + navH, 0xFF151E26);
        gg.renderOutline(navX, navY, navW, navH, GOLD_BORDER);
        Section[] secs = Section.values();
        int sh = Math.min(24, (navH - 8) / secs.length);
        for (int i = 0; i < secs.length; i++) {
            Section s = secs[i];
            int sy = navY + 4 + i * sh;
            boolean active = s == activeSection;
            boolean hov = mouseX >= navX + 3 && mouseX < navX + navW - 3 && mouseY >= sy && mouseY < sy + sh - 2;
            int bg = active ? OLIVE_FILL : (hov ? CARD_HOVER : CARD_DARK);
            gg.fill(navX + 3, sy, navX + navW - 3, sy + sh - 2, bg);
            if (active) gg.fill(navX + 3, sy, navX + 5, sy + sh - 2, GOLD_BRIGHT);
            gg.renderOutline(navX + 3, sy, navW - 6, sh - 2, active ? GOLD_ANTIQUE : 0xFF2B3742);
            Component lbl = Component.translatable(s.titleKey);
            gg.drawString(font, font.plainSubstrByWidth(lbl.getString(), navW - 14),
                    navX + 9, sy + (sh - 10) / 2, active ? GOLD_BRIGHT : (hov ? IVORY : PARCHMENT), false);
            clicks.add(new RectAction(navX + 3, sy, navW - 6, sh - 2, () -> {
                activeSection = s;
                scroll = 0;
                confirmBuy = false;
                syncInputsForSection();
            }));
        }
    }

    // =========================================================================
    // 1. OVERVIEW
    // =========================================================================

    private void renderOverview(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        int colW = (w - 6) / 2;
        boolean compact = bodyH < 210;
        int topH = compact ? Math.max(92, (int) (bodyH * 0.57)) : 134;
        int step = compact ? 10 : 13;

        // Left Card: Core Property Dossier
        drawCard(gg, x, y, colW, topH, Component.translatable("hn.property.ov.dossier"));
        int ry = y + (compact ? 16 : 18);
        drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.legal_owner").getString(), data.getString("ownerLabel"), IVORY);
        ry += step;
        String model = data.getString("ownershipModel");
        drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.ownership_model").getString(),
                Component.translatable("hn.property.ownership." + model.toLowerCase(Locale.ROOT)).getString(), GOLD_BRIGHT);
        ry += step;
        String tenantStr = "-";
        if (data.contains("activeRental", Tag.TAG_COMPOUND)) {
            CompoundTag rc = data.getCompound("activeRental");
            tenantStr = rc.getString("tenantName") + " [" + rc.getString("Status") + "]";
        } else if (data.contains("allocation", Tag.TAG_COMPOUND)) {
            CompoundTag al = data.getCompound("allocation");
            AllocationMode am = AllocationMode.parse(al.getString("Mode"));
            String mLbl = am == null ? al.getString("Mode") : Component.translatable(am.titleKey).getString();
            tenantStr = al.getString("recipientName") + " (" + mLbl + ")";
        }
        drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.occupant").getString(), tenantStr, PARCHMENT);
        ry += step;
        String tn = data.getString("townName") + (data.getString("nationName").isEmpty() ? "" : " / " + data.getString("nationName"));
        drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.jurisdiction").getString(), tn, PARCHMENT);
        ry += step;
        String ideo = data.getString("ideology");
        drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.ideology").getString(),
                Component.translatable("hn.ideology." + ideo.toLowerCase(Locale.ROOT) + ".title").getString(), GOLD_ANTIQUE);
        ry += step;
        boolean op = data.getBoolean("operational");
        drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.status").getString(),
                Component.translatable(data.getString("statusKey")).getString(), op ? GOOD : WARN);
        ry += step;
        if (ry + 8 <= y + topH - 2) {
            CompoundTag sale = data.getCompound("sale");
            String marketStatus = sale.getBoolean("listed")
                    ? Component.translatable("hn.property.lbl.for_sale_val", EconomyCommands.format(sale.getLong("basePrice"), sale.getString("currency"))).getString()
                    : (data.getCompound("rentalOffer").getBoolean("Listed")
                    ? Component.translatable("hn.property.lbl.for_rent_val", EconomyCommands.format(data.getCompound("rentalOffer").getLong("Rent"), data.getCompound("rentalOffer").getString("Currency"))).getString()
                    : Component.translatable("hn.property.lbl.off_market").getString());
            drawKv(gg, x + 6, ry, colW - 12, Component.translatable("hn.property.lbl.market").getString(), marketStatus, sale.getBoolean("listed") ? GOOD : MUTED);
        }

        // Right Card: Active Bonuses & Missing Operational Requirements
        int rx = x + colW + 6;
        drawCard(gg, rx, y, colW, topH, Component.translatable("hn.property.ov.effects"));
        int ey = y + (compact ? 16 : 18);
        ListTag bonuses = data.getList("bonuses", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(compact ? 4 : 5, bonuses.size()); i++) {
            if (ey + 9 > y + topH - 2) break;
            gg.drawString(font, "• " + font.plainSubstrByWidth(bonuses.getString(i), colW - 18), rx + 6, ey, GOOD, false);
            ey += compact ? 10 : 12;
        }
        ListTag missing = data.getList("missing", Tag.TAG_STRING);
        if (!missing.isEmpty() && ey + 18 <= y + topH - 2) {
            ey += 3;
            gg.drawString(font, Component.translatable("hn.property.ov.missing"), rx + 6, ey, WARN, false);
            ey += 10;
            for (int i = 0; i < Math.min(3, missing.size()); i++) {
                if (ey + 9 > y + topH - 2) break;
                String txt = Component.translatable(missing.getString(i)).getString();
                gg.drawString(font, "! " + font.plainSubstrByWidth(txt, colW - 18), rx + 6, ey, BAD, false);
                ey += 10;
            }
        }

        // Bottom Card: National Property Policy Summary (strictly bounded within bodyH!)
        int py = y + topH + 5;
        int ph = Math.max(42, (bodyY + bodyH - 6) - py);
        drawCard(gg, x, py, w, ph, Component.translatable("hn.property.ov.policy_rules"));
        CompoundTag pol = data.getCompound("policy");
        int pyi = py + 17;
        String line1 = Component.translatable("hn.property.policy.tax_line",
                String.format(Locale.ROOT, "%.1f%%", pol.getInt("saleTaxBps") / 100.0),
                String.format(Locale.ROOT, "%.1f%%", pol.getInt("rentalTaxBps") / 100.0),
                pol.getLong("rentCap") > 0 ? String.valueOf(pol.getLong("rentCap")) : Component.translatable("hn.property.unlimited").getString()).getString();
        gg.drawString(font, font.plainSubstrByWidth(line1, w - 14), x + 6, pyi, IVORY, false);
        pyi += compact ? 11 : 13;
        if (pyi + 8 <= py + ph - 2) {
            String line2 = Component.translatable("hn.property.policy.flags_line",
                    yesNo(pol.getBoolean("allowSales")),
                    yesNo(pol.getBoolean("allowRentals")),
                    yesNo(pol.getBoolean("allowForeignBuy")),
                    yesNo(pol.getBoolean("allowPublicHousing"))).getString();
            gg.drawString(font, font.plainSubstrByWidth(line2, w - 14), x + 6, pyi, PARCHMENT, false);
        }
        if (pol.getBoolean("reqGovApproval") && pyi + 20 <= py + ph - 2) {
            pyi += 13;
            gg.drawString(font, Component.translatable("hn.property.policy.gov_approval_notice"), x + 6, pyi, WARN, false);
        }
        if ("FARM".equals(data.getString("kind"))) {
            int fbw = 148;
            int fbx = x + w - fbw - 6;
            int fby = py + ph - 22;
            boolean fhov = mouseX >= fbx && mouseX < fbx + fbw && mouseY >= fby && mouseY < fby + 16;
            drawBtn(gg, fbx, fby, fbw, 16, Component.translatable("hn.property.btn.open_farm_gui"), fhov, true, false);
            clicks.add(new RectAction(fbx, fby, fbw, 16, () -> send(PlotOp.OPEN_FARM_GUI, "", "", "")));
        }
    }

    // =========================================================================
    // 2. OWNERSHIP
    // =========================================================================

    private void renderOwnership(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        gg.drawString(font, Component.translatable("hn.property.own.select_header"), x, y, GOLD_BRIGHT, false);

        String curModel = data.getString("ownershipModel");
        CompoundTag permModels = data.getCompound("permittedModels");
        boolean canManage = data.getBoolean("canManage");
        OwnershipModel[] models = OwnershipModel.values();
        int cw = (w - 9) / 4;
        int cy = y + 13;
        int ch = 92;

        for (int i = 0; i < models.length; i++) {
            OwnershipModel m = models[i];
            int cx = x + i * (cw + 3);
            boolean active = m.name().equals(curModel);
            boolean permitted = permModels.getBoolean(m.name());
            boolean locked = !permitted && !data.getBoolean("isAdmin");
            boolean hov = mouseX >= cx && mouseX < cx + cw && mouseY >= cy && mouseY < cy + ch;

            int bg = active ? OLIVE_FILL : (locked ? LOCK_BG : (hov ? CARD_HOVER : CARD_DARK));
            gg.fill(cx, cy, cx + cw, cy + ch, bg);
            gg.renderOutline(cx, cy, cw, ch, active ? GOLD_BRIGHT : (locked ? 0xFF3A4046 : GOLD_BORDER));
            gg.fill(cx + 1, cy + 1, cx + cw - 1, cy + 4, 0xFF000000 | m.accentRgb);

            String title = Component.translatable(m.titleKey).getString();
            gg.drawString(font, font.plainSubstrByWidth(title, cw - 8), cx + 4, cy + 8,
                    locked ? LOCK_TEXT : (active ? GOLD_BRIGHT : IVORY), false);

            var wrapped = font.split(Component.translatable(m.descKey), cw - 8);
            for (int l = 0; l < Math.min(4, wrapped.size()); l++) {
                gg.drawString(font, wrapped.get(l), cx + 4, cy + 22 + l * 10, locked ? LOCK_TEXT : PARCHMENT, false);
            }

            if (active) {
                gg.drawCenteredString(font, Component.translatable("hn.property.badge.active"), cx + cw / 2, cy + ch - 13, GOOD);
            } else if (locked) {
                gg.drawCenteredString(font, Component.translatable("hn.property.badge.restricted"), cx + cw / 2, cy + ch - 13, BAD);
                tips.add(new HoverTip(cx, cy, cw, ch, List.of(
                        Component.translatable("hn.property.tip.ideology_restricted", data.getString("ideology"), title))));
            } else if (canManage) {
                drawBtn(gg, cx + 4, cy + ch - 18, cw - 8, 14, Component.translatable("hn.property.btn.select"), hov, false, false);
                clicks.add(new RectAction(cx, cy, cw, ch, () -> send(PlotOp.CHANGE_OWNERSHIP, m.name(), inputA != null ? inputA.getValue() : "", "")));
            }
        }

        // Direct Transfer & Collective Controls
        int ly = cy + ch + 8;
        gg.drawString(font, Component.translatable("hn.property.own.transfer_or_collective"), x, ly, GOLD_ANTIQUE, false);

        if (canManage) {
            int bx = bodyX + 6 + Math.min(165, bodyW - 115) + 6;
            int by = bodyY + 132;
            if ("COLLECTIVE".equals(curModel)) {
                boolean rh = mouseX >= bx && mouseX < bx + 62 && mouseY >= by && mouseY < by + 16;
                drawBtn(gg, bx, by, 62, 16, Component.literal(memberRole.name()), rh, false, false);
                clicks.add(new RectAction(bx, by, 62, 16, () -> {
                    CollectiveRole[] vals = CollectiveRole.values();
                    memberRole = vals[(memberRole.ordinal() + 1) % vals.length];
                }));
                int ax = bx + 66;
                int aw = Math.max(46, bodyX + bodyW - 8 - ax);
                boolean ah = mouseX >= ax && mouseX < ax + aw && mouseY >= by && mouseY < by + 16;
                drawBtn(gg, ax, by, aw, 16, Component.translatable("hn.property.btn.add"), ah, true, false);
                clicks.add(new RectAction(ax, by, aw, 16, () -> send(PlotOp.COLLECTIVE_ADD_MEMBER, inputA.getValue(), memberRole.name(), "")));
            } else if (data.getBoolean("canSellTransfer")) {
                int aw = Math.min(110, bodyX + bodyW - 8 - bx);
                boolean th = mouseX >= bx && mouseX < bx + aw && mouseY >= by && mouseY < by + 16;
                drawBtn(gg, bx, by, aw, 16, Component.translatable("hn.property.btn.transfer"), th, true, false);
                clicks.add(new RectAction(bx, by, aw, 16, () -> send(PlotOp.TRANSFER_OWNER, inputA.getValue(), "", "")));
            }
        }

        // Collective Member Roster & Treasury Balance
        if ("COLLECTIVE".equals(curModel)) {
            CompoundTag col = data.getCompound("collective");
            int my = bodyY + 154;
            int mh = Math.max(40, bodyH - 160);
            drawCard(gg, x, my, w, mh, Component.translatable("hn.property.own.collective_roster",
                    EconomyCommands.format(col.getLong("balance"), col.getString("currency"))));
            if (col.getLong("balance") > 0L && canManage) {
                int wx = x + w - 74;
                boolean wh = mouseX >= wx && mouseX < wx + 70 && mouseY >= my + 2 && mouseY < my + 15;
                drawBtn(gg, wx, my + 2, 70, 13, Component.translatable("hn.property.btn.withdraw"), wh, true, false);
                clicks.add(new RectAction(wx, my + 2, 70, 13, () ->
                        send(PlotOp.COLLECTIVE_WITHDRAW, String.valueOf(col.getLong("balance")), col.getString("currency"), "")));
            }
            ListTag members = col.getList("members", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(4, members.size()); i++) {
                CompoundTag mr = members.getCompound(i);
                int rowY = my + 18 + i * 14;
                gg.drawString(font, mr.getString("name") + " — " + mr.getString("role"), x + 6, rowY + 2, IVORY, false);
                if (canManage && mr.hasUUID("id")) {
                    int rx = x + w - 52;
                    boolean rh = mouseX >= rx && mouseX < rx + 46 && mouseY >= rowY && mouseY < rowY + 12;
                    drawBtn(gg, rx, rowY, 46, 12, Component.translatable("hn.property.btn.remove"), rh, false, false);
                    String uid = mr.getUUID("id").toString();
                    clicks.add(new RectAction(rx, rowY, 46, 12, () -> send(PlotOp.COLLECTIVE_REMOVE_MEMBER, uid, "", "")));
                }
            }
        }
    }

    // =========================================================================
    // 3. SALE
    // =========================================================================

    private void renderSale(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        CompoundTag sale = data.getCompound("sale");
        boolean canSell = data.getBoolean("canSellTransfer");
        boolean listed = sale.getBoolean("listed");

        if (canSell) {
            gg.drawString(font, Component.translatable("hn.property.sale.seller_controls"), x, y, GOLD_BRIGHT, false);
            int cy = bodyY + 24;
            int curX = bodyX + 112;
            boolean ch = mouseX >= curX && mouseX < curX + 58 && mouseY >= cy && mouseY < cy + 16;
            drawBtn(gg, curX, cy, 58, 16, Component.literal(selectedCurrency()), ch, false, false);
            clicks.add(new RectAction(curX, cy, 58, 16, () -> selectedCurrencyIdx = (selectedCurrencyIdx + 1) % currencies().size()));

            int lx = curX + 62;
            boolean lh = mouseX >= lx && mouseX < lx + 74 && mouseY >= cy && mouseY < cy + 16;
            drawBtn(gg, lx, cy, 74, 16, Component.translatable("hn.property.btn.list_sale"), lh, true, false);
            clicks.add(new RectAction(lx, cy, 74, 16, () -> send(PlotOp.LIST_FOR_SALE, inputA.getValue(), selectedCurrency(), "")));

            if (listed) {
                int cx2 = lx + 78;
                boolean c2h = mouseX >= cx2 && mouseX < cx2 + 64 && mouseY >= cy && mouseY < cy + 16;
                drawBtn(gg, cx2, cy, 64, 16, Component.translatable("hn.property.btn.cancel"), c2h, false, false);
                clicks.add(new RectAction(cx2, cy, 64, 16, () -> send(PlotOp.CANCEL_SALE, "", "", "")));
            }
        }

        // Prospective Transaction Breakdown Card
        int by = canSell ? bodyY + 48 : bodyY + 10;
        drawCard(gg, x, by, w, 152, Component.translatable("hn.property.sale.breakdown"));
        int ry = by + 18;
        if (!listed) {
            gg.drawString(font, Component.translatable("hn.property.sale.not_listed"), x + 8, ry + 6, MUTED, false);
        } else {
            String cur = sale.getString("currency");
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.property").getString(),
                    data.getString("name") + " (" + data.getString("kind") + ")", IVORY);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.legal_owner").getString(),
                    data.getString("ownerLabel") + " [" + data.getString("ownershipModel") + "]", PARCHMENT);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.base_price").getString(),
                    EconomyCommands.format(sale.getLong("basePrice"), cur), IVORY);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.sale_tax",
                    String.format(Locale.ROOT, "%.1f%%", sale.getInt("taxBps") / 100.0)).getString(),
                    EconomyCommands.format(sale.getLong("tax"), cur), WARN);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.total_cost").getString(),
                    EconomyCommands.format(sale.getLong("total"), cur), GOLD_BRIGHT);
            ry += 13;
            long viewerBal = data.getCompound("viewerBalances").getLong(cur);
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.your_balance").getString(),
                    EconomyCommands.format(viewerBal, cur), viewerBal >= sale.getLong("total") ? GOOD : BAD);
            ry += 14;
            if (sale.getBoolean("hasActiveRental")) {
                gg.drawString(font, Component.translatable("hn.property.sale.rental_warning"), x + 8, ry, WARN, false);
                ry += 12;
            }
            if (sale.getBoolean("reqGovApproval")) {
                boolean app = sale.getBoolean("govApproved");
                gg.drawString(font, Component.translatable(app ? "hn.property.sale.gov_approved" : "hn.property.sale.gov_pending"),
                        x + 8, ry, app ? GOOD : BAD, false);
                if (!app && data.getBoolean("isGovOfficial")) {
                    int ax = x + w - 92;
                    boolean ah = mouseX >= ax && mouseX < ax + 84 && mouseY >= ry - 2 && mouseY < ry + 13;
                    drawBtn(gg, ax, ry - 2, 84, 15, Component.translatable("hn.property.btn.approve"), ah, true, false);
                    clicks.add(new RectAction(ax, ry - 2, 84, 15, () -> send(PlotOp.APPROVE_SALE, "", "", "")));
                }
                ry += 14;
            }

            boolean elig = sale.getBoolean("eligible");
            int btnY = by + 126;
            if (elig) {
                Component lbl = Component.translatable(confirmBuy ? "hn.property.btn.confirm_purchase" : "hn.property.btn.purchase");
                boolean bh = mouseX >= x + 8 && mouseX < x + 150 && mouseY >= btnY && mouseY < btnY + 18;
                drawBtn(gg, x + 8, btnY, 142, 18, lbl, bh, true, false);
                clicks.add(new RectAction(x + 8, btnY, 142, 18, () -> {
                    if (!confirmBuy) confirmBuy = true;
                    else {
                        confirmBuy = false;
                        send(PlotOp.BUY_PARCEL, String.valueOf(data.getLong("revision")), UUID.randomUUID().toString(), "");
                    }
                }));
            } else {
                String dk = sale.getString("denialKey");
                if (!dk.isEmpty()) {
                    gg.drawString(font, Component.translatable("historical_nations." + dk), x + 8, btnY + 4, BAD, false);
                }
            }
        }
    }

    // =========================================================================
    // 4. RENTAL
    // =========================================================================

    private void renderRental(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        boolean hasActive = data.contains("activeRental", Tag.TAG_COMPOUND);
        boolean canManageRent = data.getBoolean("canManageRentals");

        if (hasActive) {
            CompoundTag rc = data.getCompound("activeRental");
            drawCard(gg, x, y, w, 176, Component.translatable("hn.property.rent.active_contract"));
            int ry = y + 18;
            String cur = rc.getString("Currency");
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.tenant").getString(), rc.getString("tenantName"), IVORY);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.status").getString(),
                    rc.getString("Status") + " (" + rc.getInt("PaidIntervals") + "/" + rc.getInt("TotalIntervals") + ")",
                    "ACTIVE".equals(rc.getString("Status")) ? GOOD : WARN);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.rent_rate").getString(),
                    EconomyCommands.format(rc.getLong("Rent"), cur) + " / " + rc.getInt("IntervalDays") + "d", GOLD_BRIGHT);
            ry += 13;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.escrow_deposit").getString(),
                    EconomyCommands.format(rc.getLong("escrowHeld"), cur), PARCHMENT);
            ry += 13;
            String dueStr = rc.getBoolean("HistCal") && rc.contains("NextDueHist")
                    ? Component.translatable("hn.property.rent.due_hist", Math.max(0L, rc.getLong("NextDueHist") - rc.getLong("curHistDay"))).getString()
                    : SHORT_DT.format(Instant.ofEpochMilli(Math.max(0L, rc.getLong("NextDueMs"))));
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.next_due").getString(), dueStr, IVORY);
            ry += 15;

            int bx = x + 8;
            if (rc.getBoolean("isViewerTenant")) {
                boolean ph = mouseX >= bx && mouseX < bx + 72 && mouseY >= ry && mouseY < ry + 16;
                drawBtn(gg, bx, ry, 72, 16, Component.translatable("hn.property.btn.pay_rent"), ph, true, false);
                clicks.add(new RectAction(bx, ry, 72, 16, () -> send(PlotOp.PAY_RENT, "", "", "")));
                bx += 76;

                boolean ar = rc.getBoolean("AutoRenew");
                boolean ah = mouseX >= bx && mouseX < bx + 88 && mouseY >= ry && mouseY < ry + 16;
                drawBtn(gg, bx, ry, 88, 16, Component.translatable(ar ? "hn.property.btn.auto_on" : "hn.property.btn.auto_off"), ah, ar, false);
                clicks.add(new RectAction(bx, ry, 88, 16, () -> send(PlotOp.TOGGLE_AUTO_RENEW, String.valueOf(!ar), "", "")));
                bx += 92;

                boolean rh = mouseX >= bx && mouseX < bx + 64 && mouseY >= ry && mouseY < ry + 16;
                drawBtn(gg, bx, ry, 64, 16, Component.translatable("hn.property.btn.renew"), rh, false, false);
                clicks.add(new RectAction(bx, ry, 64, 16, () -> send(PlotOp.RENEW_RENT, "1", "", "")));
                bx += 68;
            }
            if (rc.getBoolean("isViewerTenant") || canManageRent) {
                boolean eh = mouseX >= bx && mouseX < bx + 76 && mouseY >= ry && mouseY < ry + 16;
                drawBtn(gg, bx, ry, 76, 16, Component.translatable("hn.property.btn.end_lease"), eh, false, false);
                clicks.add(new RectAction(bx, ry, 76, 16, () -> send(PlotOp.END_RENTAL, "", "", "")));
            }

            // Recent payment log
            ry += 22;
            ListTag payHist = rc.getList("PayHist", Tag.TAG_STRING);
            for (int i = 0; i < Math.min(4, payHist.size()); i++) {
                gg.drawString(font, font.plainSubstrByWidth(payHist.getString(i), w - 18), x + 8, ry + i * 11, MUTED, false);
            }
        } else {
            CompoundTag ro = data.getCompound("rentalOffer");
            if (canManageRent) {
                gg.drawString(font, Component.translatable("hn.property.rent.config_header"), x, y, GOLD_BRIGHT, false);
                int cy = bodyY + 24;
                int cx = bodyX + 190;
                boolean ch = mouseX >= cx && mouseX < cx + 52 && mouseY >= cy && mouseY < cy + 16;
                drawBtn(gg, cx, cy, 52, 16, Component.literal(selectedCurrency()), ch, false, false);
                clicks.add(new RectAction(cx, cy, 52, 16, () -> selectedCurrencyIdx = (selectedCurrencyIdx + 1) % currencies().size()));

                int ix = cx + 56;
                boolean ih = mouseX >= ix && mouseX < ix + 56 && mouseY >= cy && mouseY < cy + 16;
                drawBtn(gg, ix, cy, 56, 16, Component.literal(rentIntervalDays + "d / " + rentDuration + "x"), ih, false, false);
                clicks.add(new RectAction(ix, cy, 56, 16, () -> {
                    rentIntervalDays = rentIntervalDays == 7 ? 14 : (rentIntervalDays == 14 ? 30 : 7);
                }));

                // Toggles row
                int ty = cy + 22;
                int tx = x;
                boolean ah = mouseX >= tx && mouseX < tx + 86 && mouseY >= ty && mouseY < ty + 15;
                drawBtn(gg, tx, ty, 86, 15, Component.translatable(rentAutoRenew ? "hn.property.btn.auto_on" : "hn.property.btn.auto_off"), ah, rentAutoRenew, false);
                clicks.add(new RectAction(tx, ty, 86, 15, () -> rentAutoRenew = !rentAutoRenew));
                tx += 90;

                boolean fh = mouseX >= tx && mouseX < tx + 82 && mouseY >= ty && mouseY < ty + 15;
                drawBtn(gg, tx, ty, 82, 15, Component.translatable(rentForeign ? "hn.property.btn.foreign_on" : "hn.property.btn.foreign_off"), fh, rentForeign, false);
                clicks.add(new RectAction(tx, ty, 82, 15, () -> rentForeign = !rentForeign));
                tx += 86;

                boolean hch = mouseX >= tx && mouseX < tx + 86 && mouseY >= ty && mouseY < ty + 15;
                drawBtn(gg, tx, ty, 86, 15, Component.translatable(rentHistCal ? "hn.property.btn.cal_hist" : "hn.property.btn.cal_real"), hch, rentHistCal, false);
                clicks.add(new RectAction(tx, ty, 86, 15, () -> rentHistCal = !rentHistCal));

                // Tenant Permissions row
                int py = ty + 20;
                gg.drawString(font, Component.translatable("hn.property.rent.tenant_perms"), x, py + 2, PARCHMENT, false);
                PropertyPerm[] pList = { PropertyPerm.INTERACT, PropertyPerm.STORAGE, PropertyPerm.ITEM_USE, PropertyPerm.BUILD, PropertyPerm.DESTROY };
                int px = x;
                int pby = py + 13;
                int pbw = (w - 12) / pList.length;
                for (int i = 0; i < pList.length; i++) {
                    PropertyPerm pp = pList[i];
                    boolean on = rentDraftPerms.contains(pp);
                    int pbx = px + i * (pbw + 3);
                    boolean ph = mouseX >= pbx && mouseX < pbx + pbw && mouseY >= pby && mouseY < pby + 15;
                    drawBtn(gg, pbx, pby, pbw, 15, Component.translatable(pp.titleKey), ph, on, false);
                    clicks.add(new RectAction(pbx, pby, pbw, 15, () -> {
                        if (rentDraftPerms.contains(pp)) rentDraftPerms.remove(pp);
                        else rentDraftPerms.add(pp);
                    }));
                }

                // Publish / Unlist buttons
                int sy = pby + 20;
                boolean pubH = mouseX >= x && mouseX < x + 115 && mouseY >= sy && mouseY < sy + 16;
                drawBtn(gg, x, sy, 115, 16, Component.translatable("hn.property.btn.list_rental"), pubH, true, false);
                clicks.add(new RectAction(x, sy, 115, 16, () -> sendRentalConfig(true)));

                if (ro.getBoolean("Listed")) {
                    boolean unH = mouseX >= x + 121 && mouseX < x + 210 && mouseY >= sy && mouseY < sy + 16;
                    drawBtn(gg, x + 121, sy, 89, 16, Component.translatable("hn.property.btn.unlist"), unH, false, false);
                    clicks.add(new RectAction(x + 121, sy, 89, 16, () -> sendRentalConfig(false)));
                }
            }

            // Prospective Tenant Offer Box
            int oy = canManageRent ? bodyY + 122 : bodyY + 10;
            drawCard(gg, x, oy, w, 78, Component.translatable("hn.property.rent.offer_card"));
            if (!ro.getBoolean("Listed")) {
                gg.drawString(font, Component.translatable("hn.property.rent.not_offered"), x + 8, oy + 24, MUTED, false);
            } else {
                String cur = ro.getString("Currency");
                drawKv(gg, x + 8, oy + 18, w - 16, Component.translatable("hn.property.lbl.rent_rate").getString(),
                        EconomyCommands.format(ro.getLong("Rent"), cur) + " / " + ro.getInt("IntervalDays") + "d × " + ro.getInt("Duration"), GOLD_BRIGHT);
                drawKv(gg, x + 8, oy + 31, w - 16, Component.translatable("hn.property.lbl.escrow_deposit").getString(),
                        EconomyCommands.format(ro.getLong("Deposit"), cur), PARCHMENT);
                if (!canManageRent || data.getBoolean("isAdmin")) {
                    boolean ah = mouseX >= x + 8 && mouseX < x + 148 && mouseY >= oy + 52 && mouseY < oy + 68;
                    drawBtn(gg, x + 8, oy + 52, 140, 16, Component.translatable("hn.property.btn.sign_lease"), ah, true, false);
                    clicks.add(new RectAction(x + 8, oy + 52, 140, 16, () ->
                            send(PlotOp.ACCEPT_RENTAL, String.valueOf(ro.getBoolean("AutoRenew")), String.valueOf(data.getLong("revision")), "")));
                }
            }
        }

        // Post-Expiry Safe Belongings Retrieval Banner
        if (data.contains("retrievalRental", Tag.TAG_COMPOUND)) {
            CompoundTag rr = data.getCompound("retrievalRental");
            int ry = bodyY + bodyH - 24;
            gg.fill(x, ry, x + w, ry + 18, 0xFF2B2418);
            gg.renderOutline(x, ry, w, 18, WARN);
            String msg = Component.translatable("hn.property.rent.retrieval_banner", rr.getString("tenantName")).getString();
            gg.drawString(font, font.plainSubstrByWidth(msg, w - 12), x + 6, ry + 5, WARN, false);
        }
    }

    private void sendRentalConfig(boolean listed) {
        StringBuilder perms = new StringBuilder();
        for (PropertyPerm p : rentDraftPerms) {
            if (!perms.isEmpty()) perms.append(',');
            perms.append(p.name());
        }
        String payload = listed + "|" + inputA.getValue().strip() + "|" + selectedCurrency() + "|"
                + rentIntervalDays + "|" + rentDuration + "|" + inputB.getValue().strip() + "|"
                + rentAutoRenew + "|" + rentForeign + "|" + rentHistCal;
        send(PlotOp.CONFIGURE_RENTAL, payload, perms.toString(), "");
    }

    // =========================================================================
    // 5. ALLOCATION (PUBLIC HOUSING & USAGE RIGHTS)
    // =========================================================================

    private void renderAllocation(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        boolean canManage = data.getBoolean("canManage");
        String model = data.getString("ownershipModel");
        boolean isPubCol = !"PRIVATE".equals(model);

        if (canManage) {
            gg.drawString(font, Component.translatable("hn.property.alloc.header"), x, y, GOLD_BRIGHT, false);
            int by = bodyY + 24;
            int mx = bodyX + 222;
            int mw = Math.max(90, bodyX + bodyW - 8 - mx);
            boolean mh = mouseX >= mx && mouseX < mx + mw && mouseY >= by && mouseY < by + 16;
            drawBtn(gg, mx, by, mw, 16, Component.translatable(allocMode.titleKey), mh, false, false);
            clicks.add(new RectAction(mx, by, mw, 16, () -> {
                AllocationMode[] vals = AllocationMode.values();
                allocMode = vals[(allocMode.ordinal() + 1) % vals.length];
            }));

            int ay = by + 22;
            boolean ah = mouseX >= x && mouseX < x + 135 && mouseY >= ay && mouseY < ay + 16;
            drawBtn(gg, x, ay, 135, 16, Component.translatable("hn.property.btn.allocate"), ah, true, !isPubCol);
            if (isPubCol) {
                clicks.add(new RectAction(x, ay, 135, 16, () ->
                        send(PlotOp.ALLOCATE_PROPERTY, inputA.getValue(), allocMode.name(), inputB.getValue() + "|0|")));
            }
            if (!isPubCol) {
                gg.drawString(font, Component.translatable("hn.property.alloc.requires_public"), x + 142, ay + 4, WARN, false);
            }
        }

        int cy = canManage ? bodyY + 70 : bodyY + 12;
        drawCard(gg, x, cy, w, 120, Component.translatable("hn.property.alloc.current_card"));
        if (!data.contains("allocation", Tag.TAG_COMPOUND)) {
            gg.drawString(font, Component.translatable("hn.property.alloc.none"), x + 8, cy + 24, MUTED, false);
        } else {
            CompoundTag al = data.getCompound("allocation");
            int ry = cy + 18;
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.occupant").getString(), al.getString("recipientName"), IVORY);
            ry += 13;
            AllocationMode am = AllocationMode.parse(al.getString("Mode"));
            drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.alloc_mode").getString(),
                    am == null ? al.getString("Mode") : Component.translatable(am.titleKey).getString(), GOLD_BRIGHT);
            ry += 13;
            if (al.getLong("Subsidy") > 0L) {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.lbl.daily_subsidy").getString(),
                        EconomyCommands.format(al.getLong("Subsidy"), al.getString("Currency"))
                                + (al.getBoolean("Funded") ? " [FUNDED]" : " [UNFUNDED]"),
                        al.getBoolean("Funded") ? GOOD : BAD);
                ry += 13;
            }
            if (canManage || al.getBoolean("isViewerRecipient")) {
                boolean rh = mouseX >= x + 8 && mouseX < x + 115 && mouseY >= cy + 92 && mouseY < cy + 108;
                drawBtn(gg, x + 8, cy + 92, 107, 16, Component.translatable("hn.property.btn.revoke"), rh, false, false);
                clicks.add(new RectAction(x + 8, cy + 92, 107, 16, () -> send(PlotOp.REVOKE_ALLOCATION, "", "", "")));
            }
        }
    }

    // =========================================================================
    // 6. FUNCTIONALITY (ALL 13 PLOT KINDS)
    // =========================================================================

    private void renderFunctionality(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        String kind = data.getString("kind");
        CompoundTag fn = data.getCompound("function");
        boolean canManage = data.getBoolean("canManageFunction");

        drawCard(gg, x, y, w, bodyH - 12,
                Component.translatable("hn.property.func.title", Component.translatable("hn.property.kind." + kind.toLowerCase(Locale.ROOT))));
        int ry = y + 18;

        switch (kind) {
            case "RESIDENTIAL", "APARTMENT" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.beds").getString(), String.valueOf(fn.getInt("beds")), GOLD_BRIGHT);
                ry += 13;
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.npc_residents").getString(), String.valueOf(fn.getInt("npcResidents")), GOOD);
                ry += 15;
                gg.drawString(font, Component.translatable("hn.property.func.bed_hint"), x + 8, ry, MUTED, false);
                ry += 16;
                ListTag qList = fn.getList("quarters", Tag.TAG_COMPOUND);
                if (!qList.isEmpty()) {
                    gg.drawString(font, Component.translatable("hn.property.func.quarters_list", qList.size()), x + 8, ry, GOLD_ANTIQUE, false);
                    ry += 13;
                    for (int i = 0; i < Math.min(6, qList.size()); i++) {
                        CompoundTag qr = qList.getCompound(i);
                        int qy = ry + i * 16;
                        String line = qr.getString("name") + " (" + qr.getString("kind") + ") — " + qr.getString("owner");
                        gg.drawString(font, font.plainSubstrByWidth(line, w - 80), x + 8, qy + 3, IVORY, false);
                        if (qr.hasUUID("id")) {
                            int qbx = x + w - 62;
                            boolean qh = mouseX >= qbx && mouseX < qbx + 54 && mouseY >= qy && mouseY < qy + 14;
                            drawBtn(gg, qbx, qy, 54, 14, Component.translatable("hn.property.btn.inspect"), qh, false, false);
                            UUID qid = qr.getUUID("id");
                            clicks.add(new RectAction(qbx, qy, 54, 14, () -> PropertyClientBridge.requestOpenParcel(qid, this)));
                        }
                    }
                }
            }
            case "SHOP" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.shop_count").getString(), String.valueOf(fn.getInt("shopCount")), GOLD_BRIGHT);
                ry += 15;
                ListTag sl = fn.getList("shopList", Tag.TAG_COMPOUND);
                if (sl.isEmpty()) {
                    gg.drawString(font, Component.translatable("hn.property.req.create_shop"), x + 8, ry, WARN, false);
                } else {
                    for (int i = 0; i < Math.min(8, sl.size()); i++) {
                        CompoundTag sr = sl.getCompound(i);
                        String txt = "[" + sr.getString("mode") + "] " + sr.getString("item") + " — "
                                + sr.getLong("price") + " " + sr.getString("currency") + " (Stock: " + sr.getInt("stock") + ")";
                        gg.drawString(font, font.plainSubstrByWidth(txt, w - 16), x + 8, ry + i * 13, IVORY, false);
                    }
                }
            }
            case "INDUSTRIAL" -> {
                String fname = fn.getString("factoryName");
                if (fname.isEmpty()) {
                    gg.drawString(font, Component.translatable("hn.property.req.register_factory"), x + 8, ry, WARN, false);
                } else {
                    drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.factory").getString(), fname, GOLD_BRIGHT);
                    ry += 13;
                    drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.sector").getString(), fn.getString("factorySector"), IVORY);
                    ry += 13;
                    drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.approval").getString(), fn.getString("factoryApproval"), GOOD);
                    ry += 13;
                    drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.staff_machines").getString(),
                            fn.getInt("factoryStaff") + " / " + fn.getInt("factoryMachines"), PARCHMENT);
                }
            }
            case "EMBASSY" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.embassy_nation").getString(),
                        fn.getString("embassyNationName").isEmpty() ? "-" : fn.getString("embassyNationName"), GOLD_BRIGHT);
                ry += 13;
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.ambassador").getString(),
                        fn.getString("ambassadorName").isEmpty() ? "-" : fn.getString("ambassadorName"), IVORY);
                if (canManage) {
                    int by = bodyY + 68;
                    boolean sh = mouseX >= x + 8 && mouseX < x + 135 && mouseY >= by && mouseY < by + 16;
                    drawBtn(gg, x + 8, by, 127, 16, Component.translatable("hn.property.btn.save_embassy"), sh, true, false);
                    clicks.add(new RectAction(x + 8, by, 127, 16, () ->
                            send(PlotOp.FUNC_EMBASSY, inputA.getValue(), inputB.getValue(), "true|" + data.getString("name"))));
                }
            }
            case "INN" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.inn_beds_guests").getString(),
                        fn.getInt("beds") + " / " + fn.getInt("innActiveGuests"), GOLD_BRIGHT);
                ry += 13;
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.inn_rate").getString(),
                        EconomyCommands.format(fn.getLong("InnFee"), fn.getString("InnCur")) + " / " + fn.getInt("InnHours") + "h", IVORY);
                if (canManage) {
                    int bx = bodyX + 168;
                    int by = bodyY + 48;
                    boolean ch = mouseX >= bx && mouseX < bx + 54 && mouseY >= by && mouseY < by + 16;
                    drawBtn(gg, bx, by, 54, 16, Component.literal(selectedCurrency()), ch, false, false);
                    clicks.add(new RectAction(bx, by, 54, 16, () -> selectedCurrencyIdx = (selectedCurrencyIdx + 1) % currencies().size()));
                    boolean sh = mouseX >= bx + 58 && mouseX < bx + 124 && mouseY >= by && mouseY < by + 16;
                    drawBtn(gg, bx + 58, by, 66, 16, Component.translatable("hn.property.btn.save"), sh, true, false);
                    clicks.add(new RectAction(bx + 58, by, 66, 16, () ->
                            send(PlotOp.FUNC_INN_CONFIG, inputA.getValue(), selectedCurrency(), inputB.getValue())));
                }
                int cy = bodyY + 82;
                boolean checked = fn.getBoolean("innViewerCheckedIn");
                boolean inh = mouseX >= x + 8 && mouseX < x + 150 && mouseY >= cy && mouseY < cy + 18;
                drawBtn(gg, x + 8, cy, 142, 18,
                        Component.translatable(checked ? "hn.property.func.inn_extend_stay" : "hn.property.func.inn_checkin"), inh, true, false);
                clicks.add(new RectAction(x + 8, cy, 142, 18, () -> send(PlotOp.FUNC_INN_CHECKIN, "", "", "")));
            }
            case "PUBLIC" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.service_type").getString(),
                        Component.translatable(pubServiceDraft.titleKey).getString(), GOLD_BRIGHT);
                ry += 13;
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.funding").getString(),
                        Component.translatable(fn.getBoolean("PubFunded") ? "hn.property.status.funded" : "hn.property.status.unfunded").getString(),
                        fn.getBoolean("PubFunded") ? GOOD : BAD);
                if (canManage) {
                    int by = bodyY + 48;
                    int tx = bodyX + 108;
                    boolean th = mouseX >= tx && mouseX < tx + 96 && mouseY >= by && mouseY < by + 16;
                    drawBtn(gg, tx, by, 96, 16, Component.translatable(pubServiceDraft.titleKey), th, false, false);
                    clicks.add(new RectAction(tx, by, 96, 16, () -> {
                        PublicServiceType[] v = PublicServiceType.values();
                        pubServiceDraft = v[(pubServiceDraft.ordinal() + 1) % v.length];
                    }));
                    boolean sh = mouseX >= tx + 100 && mouseX < tx + 166 && mouseY >= by && mouseY < by + 16;
                    drawBtn(gg, tx + 100, by, 66, 16, Component.translatable("hn.property.btn.save"), sh, true, false);
                    clicks.add(new RectAction(tx + 100, by, 66, 16, () ->
                            send(PlotOp.FUNC_PUBLIC_CONFIG, pubServiceDraft.name(), inputA.getValue(), selectedCurrency() + "|" + fn.getBoolean("PubOpen"))));
                }
            }
            case "ARENA" -> {
                boolean pvp = fn.getBoolean("ArenaPvp");
                boolean keep = fn.getBoolean("ArenaKeepInv");
                boolean nonL = fn.getBoolean("ArenaNonLethal");
                boolean optIn = fn.getBoolean("ArenaOptIn");
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.arena_fighters").getString(),
                        String.valueOf(fn.getInt("arenaParticipantCount")), GOLD_BRIGHT);
                ry += 16;
                if (canManage) {
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.arena_pvp"), pvp,
                            () -> send(PlotOp.FUNC_ARENA_CONFIG, (!pvp) + "|" + keep + "|" + nonL + "|" + optIn, "", ""));
                    ry += 18;
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.arena_keep_inv"), keep,
                            () -> send(PlotOp.FUNC_ARENA_CONFIG, pvp + "|" + (!keep) + "|" + nonL + "|" + optIn, "", ""));
                    ry += 18;
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.arena_non_lethal"), nonL,
                            () -> send(PlotOp.FUNC_ARENA_CONFIG, pvp + "|" + keep + "|" + (!nonL) + "|" + optIn, "", ""));
                    ry += 18;
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.arena_opt_in"), optIn,
                            () -> send(PlotOp.FUNC_ARENA_CONFIG, pvp + "|" + keep + "|" + nonL + "|" + (!optIn), "", ""));
                    ry += 22;
                }
                boolean joined = fn.getBoolean("arenaViewerJoined");
                boolean jh = mouseX >= x + 8 && mouseX < x + 148 && mouseY >= ry && mouseY < ry + 18;
                drawBtn(gg, x + 8, ry, 140, 18,
                        Component.translatable(joined ? "hn.property.btn.arena_leave" : "hn.property.btn.arena_join"), jh, !joined, false);
                clicks.add(new RectAction(x + 8, ry, 140, 18, () ->
                        send(PlotOp.FUNC_ARENA_TOGGLE_PARTICIPANT, joined ? "leave" : "join", "", "")));
            }
            case "WILDS" -> {
                boolean timber = fn.getBoolean("WildsTimber");
                boolean flora = fn.getBoolean("WildsFlora");
                boolean stone = fn.getBoolean("WildsStone");
                boolean permReq = fn.getBoolean("WildsPermitReq");
                if (canManage) {
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.wilds_timber"), timber,
                            () -> send(PlotOp.FUNC_WILDS_CONFIG, (!timber) + "|" + flora + "|" + stone + "|" + permReq, "", ""));
                    ry += 18;
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.wilds_flora"), flora,
                            () -> send(PlotOp.FUNC_WILDS_CONFIG, timber + "|" + (!flora) + "|" + stone + "|" + permReq, "", ""));
                    ry += 18;
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.wilds_stone"), stone,
                            () -> send(PlotOp.FUNC_WILDS_CONFIG, timber + "|" + flora + "|" + (!stone) + "|" + permReq, "", ""));
                    ry += 18;
                    drawToggleRow(gg, x + 8, ry, w - 16, mouseX, mouseY,
                            Component.translatable("hn.property.func.wilds_permit_req"), permReq,
                            () -> send(PlotOp.FUNC_WILDS_CONFIG, timber + "|" + flora + "|" + stone + "|" + (!permReq), "", ""));

                    int px = bodyX + 148;
                    int py = bodyY + 96;
                    boolean gh = mouseX >= px && mouseX < px + 68 && mouseY >= py && mouseY < py + 16;
                    drawBtn(gg, px, py, 68, 16, Component.translatable("hn.property.btn.grant"), gh, true, false);
                    clicks.add(new RectAction(px, py, 68, 16, () -> send(PlotOp.FUNC_WILDS_PERMIT, inputA.getValue(), "grant", "")));
                }
            }
            case "BANK" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.town_treasury").getString(),
                        EconomyCommands.format(fn.getLong("townBankBal"), fn.getString("townBankCur")), GOLD_BRIGHT);
                ry += 13;
                if (fn.contains("nationBankCur")) {
                    drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.nation_treasury").getString(),
                            EconomyCommands.format(fn.getLong("nationBankBal"), fn.getString("nationBankCur")), GOLD_ANTIQUE);
                }
                int by = bodyY + 52;
                int bx = bodyX + 112;
                boolean dh = mouseX >= bx && mouseX < bx + 80 && mouseY >= by && mouseY < by + 16;
                drawBtn(gg, bx, by, 80, 16, Component.translatable("hn.property.btn.deposit_town"), dh, true, false);
                clicks.add(new RectAction(bx, by, 80, 16, () ->
                        send(PlotOp.FUNC_BANK_TREASURY, "town", "deposit", inputA.getValue() + "|" + fn.getString("townBankCur"))));

                boolean wh = mouseX >= bx + 84 && mouseX < bx + 164 && mouseY >= by && mouseY < by + 16;
                drawBtn(gg, bx + 84, by, 80, 16, Component.translatable("hn.property.btn.withdraw_town"), wh, false, false);
                clicks.add(new RectAction(bx + 84, by, 80, 16, () ->
                        send(PlotOp.FUNC_BANK_TREASURY, "town", "withdraw", inputA.getValue() + "|" + fn.getString("townBankCur"))));
            }
            case "JAIL" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.jail_cell").getString(),
                        yesNo(fn.getBoolean("jailHasCell")), fn.getBoolean("jailHasCell") ? GOOD : WARN);
                ry += 13;
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.jail_inmates").getString(),
                        String.valueOf(fn.getInt("jailInmates")), IVORY);
                ry += 16;
                gg.drawString(font, Component.translatable("hn.property.func.jail_protected"), x + 8, ry, MUTED, false);
            }
            case "STATION" -> {
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.station_mode").getString(),
                        Component.translatable(stationModeDraft.titleKey).getString()
                                + (fn.getString("StaRoute").isEmpty() ? "" : " • " + fn.getString("StaRoute")), GOLD_BRIGHT);
                ry += 13;
                String depot = fn.contains("StaDepotPos")
                        ? net.minecraft.core.BlockPos.of(fn.getLong("StaDepotPos")).toShortString() : "-";
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.cargo_depot").getString(), depot, PARCHMENT);
                if (canManage) {
                    int by = bodyY + 52;
                    int mx = bodyX + 221;
                    boolean mh = mouseX >= mx && mouseX < mx + 64 && mouseY >= by && mouseY < by + 16;
                    drawBtn(gg, mx, by, 64, 16, Component.translatable(stationModeDraft.titleKey), mh, false, false);
                    clicks.add(new RectAction(mx, by, 64, 16, () -> {
                        StationMode[] v = StationMode.values();
                        stationModeDraft = v[(stationModeDraft.ordinal() + 1) % v.length];
                    }));
                    int sy = by + 22;
                    boolean sh = mouseX >= x + 8 && mouseX < x + 98 && mouseY >= sy && mouseY < sy + 16;
                    drawBtn(gg, x + 8, sy, 90, 16, Component.translatable("hn.property.btn.save"), sh, true, false);
                    clicks.add(new RectAction(x + 8, sy, 90, 16, () ->
                            send(PlotOp.FUNC_STATION_CONFIG, stationModeDraft.name(), inputA.getValue(),
                                    inputB.getValue() + "|" + selectedCurrency() + "|true")));

                    boolean lh = mouseX >= x + 104 && mouseX < x + 224 && mouseY >= sy && mouseY < sy + 16;
                    drawBtn(gg, x + 104, sy, 120, 16, Component.translatable("hn.property.btn.link_depot"), lh, false, false);
                    clicks.add(new RectAction(x + 104, sy, 120, 16, () -> send(PlotOp.FUNC_STATION_LINK_DEPOT, "", "", "")));
                }
                int ty = bodyY + 100;
                boolean th = mouseX >= x + 8 && mouseX < x + 150 && mouseY >= ty && mouseY < ty + 18;
                drawBtn(gg, x + 8, ty, 142, 18, Component.translatable("hn.property.btn.buy_ticket"), th, true, false);
                clicks.add(new RectAction(x + 8, ty, 142, 18, () -> send(PlotOp.FUNC_STATION_TICKET, "", "", "")));
            }
            case "FARM" -> {
                String ename = fn.getString("farmEnterpriseName");
                drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.farm_ent").getString(),
                        ename.isEmpty() ? Component.translatable("hn.property.func.farm_standalone").getString() : ename, GOLD_BRIGHT);
                ry += 14;
                if (!ename.isEmpty()) {
                    drawKv(gg, x + 8, ry, w - 16, Component.translatable("hn.property.func.farm_stats").getString(),
                            fn.getInt("farmEnterpriseParcels") + " plots / " + fn.getInt("farmEnterpriseWorkers") + " NPCs", GOOD);
                    ry += 16;
                }
                boolean fh = mouseX >= x + 8 && mouseX < x + 168 && mouseY >= ry + 6 && mouseY < ry + 26;
                drawBtn(gg, x + 8, ry + 6, 160, 20, Component.translatable("hn.property.btn.open_farm_gui"), fh, true, false);
                clicks.add(new RectAction(x + 8, ry + 6, 160, 20, () -> send(PlotOp.OPEN_FARM_GUI, "", "", "")));
            }
            default -> {}
        }
    }

    private void drawToggleRow(GuiGraphics gg, int x, int y, int w, int mx, int my, Component label, boolean state, Runnable onClick) {
        gg.drawString(font, label, x, y + 3, IVORY, false);
        int bx = x + w - 58;
        boolean hov = mx >= bx && mx < bx + 58 && my >= y && my < y + 14;
        drawBtn(gg, bx, y, 58, 14, Component.literal(yesNo(state)), hov, state, false);
        clicks.add(new RectAction(bx, y, 58, 14, onClick));
    }

    // =========================================================================
    // 7. PERMISSIONS
    // =========================================================================

    private void renderPermissions(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12;
        boolean canManage = data.getBoolean("canManage");

        if (canManage) {
            gg.drawString(font, Component.translatable("hn.property.perm.trusted_header"), x, y, GOLD_BRIGHT, false);
            int bx = bodyX + 148;
            int by = bodyY + 24;
            boolean ah = mouseX >= bx && mouseX < bx + 78 && mouseY >= by && mouseY < by + 16;
            drawBtn(gg, bx, by, 78, 16, Component.translatable("hn.property.btn.trust_add"), ah, true, false);
            clicks.add(new RectAction(bx, by, 78, 16, () -> send(PlotOp.TRUST_ADD, inputA.getValue(), "", "")));
        }

        // Trusted list
        int ty = canManage ? bodyY + 46 : bodyY + 10;
        ListTag trusted = data.getList("trusted", Tag.TAG_COMPOUND);
        drawCard(gg, x, ty, w, 58, Component.translatable("hn.property.perm.trusted_list", trusted.size()));
        if (trusted.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.property.perm.none_trusted"), x + 8, ty + 22, MUTED, false);
        } else {
            int tx = x + 8;
            for (int i = 0; i < Math.min(4, trusted.size()); i++) {
                CompoundTag tr = trusted.getCompound(i);
                String name = tr.getString("name");
                int pillW = Math.min(95, font.width(name) + (canManage ? 20 : 10));
                int py = ty + 20 + (i / 3) * 18;
                gg.fill(tx, py, tx + pillW, py + 14, CARD_HOVER);
                gg.renderOutline(tx, py, pillW, 14, GOLD_BORDER);
                gg.drawString(font, font.plainSubstrByWidth(name, pillW - 16), tx + 4, py + 3, IVORY, false);
                if (canManage && tr.hasUUID("id")) {
                    gg.drawString(font, "×", tx + pillW - 9, py + 3, BAD, false);
                    String uid = tr.getUUID("id").toString();
                    clicks.add(new RectAction(tx, py, pillW, 14, () -> send(PlotOp.TRUST_REMOVE, uid, "", "")));
                }
                tx += pillW + 4;
            }
        }

        // Parcel Action x Group Matrix (BUILD/DESTROY/INTERACT/ITEM_USE x TRUSTED/CITIZEN/OUTSIDER)
        int my = ty + 64;
        drawCard(gg, x, my, w, 102, Component.translatable("hn.property.perm.matrix"));
        String[] actions = { "BUILD", "DESTROY", "INTERACT", "ITEM_USE" };
        String[] groups = { "TRUSTED", "CITIZEN", "OUTSIDER" };
        CompoundTag rules = data.getCompound("rules");
        int colW = (w - 86) / 3;
        for (int g = 0; g < groups.length; g++) {
            gg.drawCenteredString(font, groups[g], x + 80 + g * colW + colW / 2, my + 16, GOLD_ANTIQUE);
        }
        for (int a = 0; a < actions.length; a++) {
            int rowY = my + 28 + a * 17;
            gg.drawString(font, actions[a], x + 6, rowY + 3, PARCHMENT, false);
            for (int g = 0; g < groups.length; g++) {
                String key = actions[a] + "." + groups[g];
                boolean has = rules.contains(key);
                boolean val = has && rules.getBoolean(key);
                String lbl = !has ? "DEF" : (val ? "ALLOW" : "DENY");
                int bx = x + 80 + g * colW + 2;
                int bw = colW - 4;
                boolean hov = canManage && mouseX >= bx && mouseX < bx + bw && mouseY >= rowY && mouseY < rowY + 14;
                gg.fill(bx, rowY, bx + bw, rowY + 14, !has ? CARD_DARK : (val ? OLIVE_FILL : 0xFF3E2222));
                gg.renderOutline(bx, rowY, bw, 14, hov ? GOLD_BRIGHT : GOLD_BORDER);
                gg.drawCenteredString(font, lbl, bx + bw / 2, rowY + 3, !has ? MUTED : (val ? GOOD : BAD));
                if (canManage) {
                    String next = !has ? "true" : (val ? "false" : "clear");
                    clicks.add(new RectAction(bx, rowY, bw, 14, () -> send(PlotOp.SET_PARCEL_PERM, key, next, "")));
                }
            }
        }
    }

    // =========================================================================
    // 8. HISTORY
    // =========================================================================

    private void renderHistory(GuiGraphics gg, int mouseX, int mouseY) {
        int x = bodyX + 6, y = bodyY + 6, w = bodyW - 12, h = bodyH - 12;
        drawCard(gg, x, y, w, h, Component.translatable("hn.property.hist.title"));
        ListTag hist = data.getList("history", Tag.TAG_COMPOUND);
        int rowH = 22;
        int viewY = y + 18, viewH = h - 22;
        maxScroll = Math.max(0, hist.size() * rowH - viewH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        gg.enableScissor(x + 2, viewY, x + w - 2, viewY + viewH);
        if (hist.isEmpty()) {
            gg.drawCenteredString(font, Component.translatable("hn.property.hist.empty"), x + w / 2, viewY + 20, MUTED);
        } else {
            for (int i = 0; i < hist.size(); i++) {
                int ry = viewY + i * rowH - scroll;
                if (ry + rowH < viewY || ry > viewY + viewH) continue;
                CompoundTag hr = hist.getCompound(i);
                gg.fill(x + 4, ry, x + w - 4, ry + rowH - 2, i % 2 == 0 ? 0xFF172028 : CARD_DARK);
                String cat = hr.getString("Cat");
                String dt = hr.getString("HistDate").isEmpty()
                        ? SHORT_DT.format(Instant.ofEpochMilli(hr.getLong("Ts"))) : hr.getString("HistDate");
                gg.drawString(font, "[" + cat + "] " + dt + " • " + hr.getString("actorName"), x + 8, ry + 2, GOLD_ANTIQUE, false);
                gg.drawString(font, font.plainSubstrByWidth(hr.getString("Sum"), w - 18), x + 8, ry + 11, IVORY, false);
            }
        }
        gg.disableScissor();
    }

    // =========================================================================
    // UI HELPERS
    // =========================================================================

    private void drawCard(GuiGraphics gg, int x, int y, int w, int h, Component title) {
        gg.fill(x, y, x + w, y + h, CARD_DARK);
        gg.renderOutline(x, y, w, h, GOLD_BORDER);
        gg.fill(x + 1, y + 1, x + w - 1, y + 14, 0xFF212D38);
        gg.drawString(font, font.plainSubstrByWidth(title.getString(), w - 10), x + 5, y + 4, GOLD_BRIGHT, false);
    }

    private void drawKv(GuiGraphics gg, int x, int y, int w, String key, String val, int valColor) {
        gg.drawString(font, key + ":", x, y, MUTED, false);
        int vw = Math.max(30, w - font.width(key + ": ") - 4);
        String trimmed = font.plainSubstrByWidth(val == null ? "-" : val, vw);
        gg.drawString(font, trimmed, x + w - font.width(trimmed), y, valColor, false);
    }

    private void drawBtn(GuiGraphics gg, int x, int y, int w, int h, Component text, boolean hover, boolean olive, boolean disabled) {
        int bg = disabled ? LOCK_BG : (olive ? (hover ? OLIVE_HOVER : OLIVE_FILL) : (hover ? CARD_HOVER : CARD_DARK));
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, disabled ? 0xFF3A4046 : (hover ? GOLD_BRIGHT : GOLD_BORDER));
        gg.drawCenteredString(font, font.plainSubstrByWidth(text.getString(), Math.max(8, w - 6)),
                x + w / 2, y + (h - 8) / 2, disabled ? LOCK_TEXT : (hover ? GOLD_BRIGHT : IVORY));
    }

    private String yesNo(boolean b) {
        return Component.translatable(b ? "hn.property.yes" : "hn.property.no").getString();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0) {
            for (int i = clicks.size() - 1; i >= 0; i--) {
                RectAction r = clicks.get(i);
                if (r.contains(mouseX, mouseY)) {
                    r.action.run();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (maxScroll > 0) {
            scroll = (int) Math.max(0, Math.min(maxScroll, scroll - delta * 20));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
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
