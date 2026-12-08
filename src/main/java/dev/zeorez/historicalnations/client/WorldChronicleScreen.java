package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.chronicle.ChronicleNetwork;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.*;

/**
 * Hearts of Iron IV-styled WORLD CHRONICLE archive screen.
 * Uses strictly converted original HOI4 textures (tiled_window_1b_border, tiled_bg, header_bg,
 * tab_small_116, button_123x34, closebutton, and HOI4 category icons).
 */
public final class WorldChronicleScreen extends Screen {
    private static final String[] TAB_KEYS = {
            "ALL", "POLITICAL", "WAR", "DIPLOMACY", "ELECTION", "LEGISLATION", "INDUSTRY", "NATIONS", "TOWNS"
    };
    private static final String[] TAB_LABELS = {
            "World", "Political", "Wars", "Diplomacy", "Elections", "Laws", "Industry", "Nations", "Towns"
    };
    private static final String[] TAB_SHORT_LABELS = {
            "All", "Pol.", "Wars", "Dipl.", "Elec.", "Laws", "Ind.", "Nat.", "Town"
    };

    private record EntitySummary(UUID id, String name, long foundedSec, boolean legacy, boolean dissolved, long dissolvedSec, int colorRgb) {}

    private int activeTab = 0;
    private String minImportance = "";
    private int yearFilter = 0;
    private UUID nationFilter = null;
    private UUID townFilter = null;
    private String searchText = "";
    private int page = 0;
    private int totalPages = 1;
    private int totalCount = 0;
    private long currentHistSec = 0L;

    private final List<ChronicleModels.HistoricalEvent> events = new ArrayList<>();
    private final List<EntitySummary> nations = new ArrayList<>();
    private final List<EntitySummary> towns = new ArrayList<>();
    private ChronicleModels.EntityHistoryMeta selectedMeta = null;
    private int selectedEventIndex = 0;
    private int dirScroll = 0;

    private int panelX, panelY, panelW, panelH;
    private EditBox searchBox;

    // Clickable hitboxes updated each layout/render
    private int closeX, closeY, closeSize = 20;
    private final int[][] tabRects = new int[TAB_KEYS.length][4];
    private int impBtnX, impBtnY, impBtnW, impBtnH;
    private int yrMinusX, yrPlusX, yrBtnY, yrBtnW, yrBtnH;
    private int clearFilterX, clearFilterY, clearFilterW, clearFilterH;
    private int prevBtnX, nextBtnX, pageBtnY, pageBtnW, pageBtnH;
    private int newsBtnX, newsBtnY, newsBtnW, newsBtnH;
    private int mapBtnX, mapBtnY, mapBtnW, mapBtnH;
    private int listX, listY, listW, listH, rowH = 26;
    private int detailX, detailY, detailW, detailH;

    public WorldChronicleScreen(CompoundTag initialPayload) {
        super(Component.translatable("hn.chronicle.title"));
        applyPage(initialPayload);
    }

    public void applyPage(CompoundTag payload) {
        if (payload == null) return;
        String cat = payload.getString("Category");
        if (activeTab < 7) {
            if (cat.isEmpty()) activeTab = 0;
            else {
                for (int i = 1; i < 7; i++) {
                    if (TAB_KEYS[i].equalsIgnoreCase(cat)) {
                        activeTab = i;
                        break;
                    }
                }
            }
        }
        this.minImportance = payload.getString("MinImp");
        this.yearFilter = payload.getInt("YearFilter");
        this.nationFilter = payload.hasUUID("NationFilter") ? payload.getUUID("NationFilter") : null;
        this.townFilter = payload.hasUUID("TownFilter") ? payload.getUUID("TownFilter") : null;
        this.searchText = payload.getString("Search");
        this.page = payload.getInt("Page");
        this.totalPages = Math.max(1, payload.getInt("TotalPages"));
        this.totalCount = payload.getInt("TotalCount");
        this.currentHistSec = payload.getLong("CurrentHistSec");

        this.events.clear();
        for (Tag raw : payload.getList("Events", Tag.TAG_COMPOUND)) {
            this.events.add(ChronicleModels.HistoricalEvent.load((CompoundTag) raw));
        }
        this.selectedEventIndex = this.events.isEmpty() ? -1 : 0;

        this.nations.clear();
        for (Tag raw : payload.getList("Nations", Tag.TAG_COMPOUND)) {
            CompoundTag r = (CompoundTag) raw;
            this.nations.add(new EntitySummary(
                    r.getUUID("Id"), r.getString("Name"), r.getLong("FoundedSec"),
                    r.getBoolean("Legacy"), r.getBoolean("Dissolved"), r.getLong("DissolvedSec"), r.getInt("Color")));
        }

        this.towns.clear();
        for (Tag raw : payload.getList("Towns", Tag.TAG_COMPOUND)) {
            CompoundTag r = (CompoundTag) raw;
            this.towns.add(new EntitySummary(
                    r.getUUID("Id"), r.getString("Name"), r.getLong("FoundedSec"),
                    r.getBoolean("Legacy"), r.getBoolean("Dissolved"), r.getLong("DissolvedSec"), 0));
        }

        this.selectedMeta = payload.contains("SelectedMeta", Tag.TAG_COMPOUND)
                ? ChronicleModels.EntityHistoryMeta.load(payload.getCompound("SelectedMeta"))
                : null;

        if (searchBox != null && !searchBox.getValue().equals(searchText)) {
            searchBox.setValue(searchText);
        }
    }

    private void sendQuery(int newPage) {
        String cat = (activeTab >= 1 && activeTab <= 6) ? TAB_KEYS[activeTab] : "";
        ChronicleNetwork.sendToServer(new ChronicleNetwork.ChronicleQueryPacket(
                cat, minImportance, yearFilter, nationFilter, townFilter, searchText, Math.max(0, newPage)));
    }

    @Override
    protected void init() {
        panelW = Math.min(540, Math.max(320, this.width - 16));
        panelH = Math.min(340, Math.max(210, this.height - 16));
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        closeSize = 18;
        closeX = panelX + panelW - closeSize - 10;
        closeY = panelY + 9;

        // 9 HOI4 tabs across the top strip
        int tabAreaW = panelW - 24;
        int tabW = Math.max(30, tabAreaW / TAB_KEYS.length);
        int tabH = 20;
        int tabY = panelY + 34;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            tabRects[i][0] = panelX + 12 + i * tabW;
            tabRects[i][1] = tabY;
            tabRects[i][2] = tabW - 1;
            tabRects[i][3] = tabH;
        }

        // Filter bar
        int filterY = tabY + tabH + 5;
        int searchW = Math.min(150, Math.max(80, panelW / 3 - 10));
        searchBox = addRenderableWidget(new EditBox(this.font, panelX + 14, filterY + 1, searchW, 16, Component.literal("Search")));
        searchBox.setMaxLength(64);
        searchBox.setHint(Component.translatable("hn.chronicle.search_hint"));
        searchBox.setValue(searchText);
        searchBox.setResponder(val -> {
            if (!Objects.equals(val, searchText)) {
                searchText = val;
                if (activeTab < 7) sendQuery(0);
            }
        });

        impBtnX = panelX + 18 + searchW;
        impBtnY = filterY;
        impBtnW = 68;
        impBtnH = 18;

        yrMinusX = impBtnX + impBtnW + 4;
        yrBtnY = filterY;
        yrBtnW = 18;
        yrBtnH = 18;
        yrPlusX = yrMinusX + yrBtnW + 44;

        clearFilterX = yrPlusX + yrBtnW + 6;
        clearFilterY = filterY;
        clearFilterW = Math.max(54, panelX + panelW - 14 - clearFilterX);
        clearFilterH = 18;

        // Content split: Left list (58%) + Right detail pane (40%)
        int contentTop = filterY + 23;
        int contentBottom = panelY + panelH - 32;
        listX = panelX + 12;
        listY = contentTop;
        listW = (int) ((panelW - 30) * 0.57F);
        listH = Math.max(60, contentBottom - contentTop);

        detailX = listX + listW + 6;
        detailY = contentTop;
        detailW = Math.max(90, panelX + panelW - 12 - detailX);
        detailH = listH;

        // Footer pagination & detail actions
        pageBtnY = panelY + panelH - 27;
        pageBtnW = 54;
        pageBtnH = 18;
        prevBtnX = listX;
        nextBtnX = listX + listW - pageBtnW;

        int halfDetail = Math.max(54, (detailW - 4) / 2);
        newsBtnX = detailX;
        newsBtnY = pageBtnY;
        newsBtnW = halfDetail;
        newsBtnH = 18;

        mapBtnX = detailX + halfDetail + 4;
        mapBtnY = pageBtnY;
        mapBtnW = Math.max(54, detailW - halfDetail - 4);
        mapBtnH = 18;
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gg);

        // 1. Authentic HOI4 tiled metallic frame
        Hoi4Assets.drawTiledPanel(gg, panelX, panelY, panelW, panelH);

        // 2. Authentic HOI4 header bar
        Hoi4Assets.drawHeaderBar(gg, panelX + 8, panelY + 6, panelW - 16, 24);
        gg.drawString(this.font, Component.translatable("hn.chronicle.title"), panelX + 18, panelY + 14, 0xFFEFE6D0, true);
        String dateNow = ClientCalendarState.INSTANCE.isSynced()
                ? ClientCalendarState.INSTANCE.formattedHoi4Date()
                : HistoricalCalendar.formatShortDate(currentHistSec);
        int dateW = this.font.width(dateNow);
        gg.drawString(this.font, dateNow, closeX - dateW - 10, panelY + 14, 0xFFD9BC78, true);

        // Close button
        boolean hoverClose = inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize);
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, closeSize, hoverClose);

        // 3. Nine authentic HOI4 tabs
        for (int i = 0; i < TAB_KEYS.length; i++) {
            int tx = tabRects[i][0], ty = tabRects[i][1], tw = tabRects[i][2], th = tabRects[i][3];
            boolean hovered = inRect(mouseX, mouseY, tx, ty, tw, th);
            Hoi4Assets.drawTab(gg, tx, ty, tw, th, i == activeTab, hovered);
            String rawLbl = this.font.width(TAB_LABELS[i]) <= tw - 6 ? TAB_LABELS[i] : TAB_SHORT_LABELS[i];
            String lbl = this.font.plainSubstrByWidth(rawLbl, tw - 4);
            gg.drawCenteredString(this.font, lbl, tx + tw / 2, ty + 6, i == activeTab ? 0xFFFFE7A8 : 0xFFCFC8B8);
        }

        // 4. Filter bar controls
        String impLbl = minImportance.isEmpty() ? "Imp: All" : ("Imp: " + minImportance);
        Hoi4Assets.drawButton(gg, impBtnX, impBtnY, impBtnW, impBtnH, inRect(mouseX, mouseY, impBtnX, impBtnY, impBtnW, impBtnH), false);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(impLbl, impBtnW - 4), impBtnX + impBtnW / 2, impBtnY + 5, 0xFFE8E2D0);

        Hoi4Assets.drawButton(gg, yrMinusX, yrBtnY, yrBtnW, yrBtnH, inRect(mouseX, mouseY, yrMinusX, yrBtnY, yrBtnW, yrBtnH), false);
        gg.drawCenteredString(this.font, "-", yrMinusX + yrBtnW / 2, yrBtnY + 5, 0xFFE8E2D0);
        String yrText = yearFilter <= 0 ? "All Yrs" : String.valueOf(yearFilter);
        gg.drawCenteredString(this.font, yrText, yrMinusX + yrBtnW + 22, yrBtnY + 5, 0xFFE5C579);
        Hoi4Assets.drawButton(gg, yrPlusX, yrBtnY, yrBtnW, yrBtnH, inRect(mouseX, mouseY, yrPlusX, yrBtnY, yrBtnW, yrBtnH), false);
        gg.drawCenteredString(this.font, "+", yrPlusX + yrBtnW / 2, yrBtnY + 5, 0xFFE8E2D0);

        if (nationFilter != null || townFilter != null || yearFilter > 0 || !minImportance.isEmpty()) {
            String clrLbl = selectedMeta != null ? ("× " + selectedMeta.currentName) : "Reset";
            Hoi4Assets.drawButton(gg, clearFilterX, clearFilterY, clearFilterW, clearFilterH,
                    inRect(mouseX, mouseY, clearFilterX, clearFilterY, clearFilterW, clearFilterH), false);
            gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(clrLbl, clearFilterW - 6),
                    clearFilterX + clearFilterW / 2, clearFilterY + 5, 0xFFF2C8B8);
        }

        // 5. Left Pane: Events List OR Nations/Towns Archive Directory
        gg.fill(listX, listY, listX + listW, listY + listH, 0xAA111514);
        gg.renderOutline(listX, listY, listW, listH, 0xFF5A5240);

        if (activeTab == 7 || activeTab == 8) {
            renderEntityDirectory(gg, mouseX, mouseY, activeTab == 7);
        } else {
            renderEventList(gg, mouseX, mouseY);
        }

        // 6. Right Pane: Selected Event / Entity Detail Card
        gg.fill(detailX, detailY, detailX + detailW, detailY + detailH, 0xBB141917);
        gg.renderOutline(detailX, detailY, detailW, detailH, 0xFF6B6049);
        renderDetailPane(gg);

        // 7. Footer pagination & action buttons
        boolean hasPrev = page > 0;
        boolean hasNext = page + 1 < totalPages;
        Hoi4Assets.drawButton(gg, prevBtnX, pageBtnY, pageBtnW, pageBtnH, hasPrev && inRect(mouseX, mouseY, prevBtnX, pageBtnY, pageBtnW, pageBtnH), !hasPrev);
        gg.drawCenteredString(this.font, "< Prev", prevBtnX + pageBtnW / 2, pageBtnY + 5, hasPrev ? 0xFFE8E2D0 : 0xFF777777);

        String pageInfo = (page + 1) + " / " + totalPages + " (" + totalCount + ")";
        gg.drawCenteredString(this.font, pageInfo, listX + listW / 2, pageBtnY + 5, 0xFFC9C2B0);

        Hoi4Assets.drawButton(gg, nextBtnX, pageBtnY, pageBtnW, pageBtnH, hasNext && inRect(mouseX, mouseY, nextBtnX, pageBtnY, pageBtnW, pageBtnH), !hasNext);
        gg.drawCenteredString(this.font, "Next >", nextBtnX + pageBtnW / 2, pageBtnY + 5, hasNext ? 0xFFE8E2D0 : 0xFF777777);

        ChronicleModels.HistoricalEvent selEv = selectedEvent();
        boolean hasEv = selEv != null;
        Hoi4Assets.drawButton(gg, newsBtnX, newsBtnY, newsBtnW, newsBtnH, hasEv && inRect(mouseX, mouseY, newsBtnX, newsBtnY, newsBtnW, newsBtnH), !hasEv);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth("Newspaper", newsBtnW - 4), newsBtnX + newsBtnW / 2, newsBtnY + 5, hasEv ? 0xFFEFE6D0 : 0xFF777777);

        Hoi4Assets.drawButton(gg, mapBtnX, mapBtnY, mapBtnW, mapBtnH, hasEv && inRect(mouseX, mouseY, mapBtnX, mapBtnY, mapBtnW, mapBtnH), !hasEv);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth("Historical Map", mapBtnW - 4), mapBtnX + mapBtnW / 2, mapBtnY + 5, hasEv ? 0xFFFFE599 : 0xFF777777);

        super.render(gg, mouseX, mouseY, partialTick);
    }

    private void renderEventList(GuiGraphics gg, int mouseX, int mouseY) {
        if (events.isEmpty()) {
            gg.drawCenteredString(this.font, Component.translatable("hn.chronicle.no_events"), listX + listW / 2, listY + listH / 2 - 4, 0xFF9AA39C);
            return;
        }
        int visibleRows = Math.max(1, listH / rowH);
        int count = Math.min(events.size(), visibleRows);
        for (int i = 0; i < count; i++) {
            ChronicleModels.HistoricalEvent ev = events.get(i);
            int ry = listY + i * rowH;
            boolean sel = (i == selectedEventIndex);
            boolean hov = inRect(mouseX, mouseY, listX + 1, ry + 1, listW - 2, rowH - 2);
            int bg = sel ? 0xCC3A4236 : (hov ? 0xAA29312A : ((i & 1) == 0 ? 0x66171C1A : 0x661D2320));
            gg.fill(listX + 1, ry + 1, listX + listW - 1, ry + rowH - 1, bg);
            if (sel) gg.renderOutline(listX + 1, ry + 1, listW - 2, rowH - 2, 0xFFD9BC78);

            // Archived historical party logo (if recorded at event time) OR HOI4 category icon
            String archivedLogoHash = ev.metadata != null ? ev.metadata.getOrDefault("partyLogoHash", "") : "";
            String archivedPartyColor = ev.metadata != null ? ev.metadata.getOrDefault("partyColor", "") : "";
            if (!archivedPartyColor.isEmpty()) {
                int pRgb = PartyColorUtil.parseRgb(archivedPartyColor, 0xD9BC78);
                gg.fill(listX + 1, ry + 1, listX + 3, ry + rowH - 1, 0xFF000000 | pRgb);
            }
            boolean drewHistLogo = false;
            if (!archivedLogoHash.isEmpty() && PoliticsConfig.showLogosInChronicle() && PoliticsConfig.customLogosEnabled()) {
                // Pass empty partyId ("") so archived historical events NEVER get overwritten by later party rebrands!
                drewHistLogo = PartyLogoRenderer.drawPartyLogoOrFallback(
                        gg, this.font, null, "", archivedLogoHash, "", "", archivedPartyColor,
                        listX + 5, ry + 5, 15, true);
            }
            if (!drewHistLogo) {
                ResourceLocation icon = Hoi4Assets.iconFor(ev.category.name());
                RenderSystem.enableBlend();
                if (icon.equals(Hoi4Assets.ICON_INDUSTRY)) {
                    gg.blit(icon, listX + 4, ry + 5, 16, 14, 0, 0, 35, 29, 70, 29);
                } else {
                    gg.blit(icon, listX + 5, ry + 5, 14, 14, 0, 0, 27, 25, 27, 25);
                }
                RenderSystem.disableBlend();
            }

            String dateTag = HistoricalCalendar.formatShortDate(ev.historicalEpochSeconds);
            int titleCol = ev.importance == ChronicleModels.EventImportance.MAJOR ? 0xFFFFDF8E : 0xFFEBE4D4;
            gg.drawString(this.font, this.font.plainSubstrByWidth(ev.title, listW - 28), listX + 24, ry + 4, titleCol, true);
            String sub = dateTag + " · " + ev.category.name() + (ev.primaryNationName.isEmpty() ? "" : (" · " + ev.primaryNationName));
            gg.drawString(this.font, this.font.plainSubstrByWidth(sub, listW - 28), listX + 24, ry + 15, 0xFFA4AEA6, false);
        }
    }

    private void renderEntityDirectory(GuiGraphics gg, int mouseX, int mouseY, boolean isNations) {
        List<EntitySummary> src = isNations ? nations : towns;
        String q = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        List<EntitySummary> filtered = src.stream()
                .filter(e -> q.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(q))
                .toList();
        if (filtered.isEmpty()) {
            gg.drawCenteredString(this.font, "No archived records.", listX + listW / 2, listY + listH / 2 - 4, 0xFF9AA39C);
            return;
        }
        int visibleRows = Math.max(1, listH / rowH);
        int start = Math.max(0, Math.min(dirScroll, Math.max(0, filtered.size() - visibleRows)));
        int end = Math.min(filtered.size(), start + visibleRows);
        for (int idx = start; idx < end; idx++) {
            EntitySummary e = filtered.get(idx);
            int rowIdx = idx - start;
            int ry = listY + rowIdx * rowH;
            boolean hov = inRect(mouseX, mouseY, listX + 1, ry + 1, listW - 2, rowH - 2);
            gg.fill(listX + 1, ry + 1, listX + listW - 1, ry + rowH - 1, hov ? 0xAA2F382E : 0x66191F1C);
            if (isNations) {
                gg.fill(listX + 5, ry + 6, listX + 15, ry + 20, 0xFF000000 | (e.colorRgb() & 0xFFFFFF));
            }
            String title = e.name() + (e.dissolved() ? " [Dissolved]" : "");
            gg.drawString(this.font, this.font.plainSubstrByWidth(title, listW - 24), listX + (isNations ? 20 : 8), ry + 4,
                    e.dissolved() ? 0xFFC59B8E : 0xFFEBE4D4, true);
            String sub = e.legacy()
                    ? "Established before 1 Jan 1936"
                    : ("Founded: " + HistoricalCalendar.formatShortDate(e.foundedSec()));
            gg.drawString(this.font, this.font.plainSubstrByWidth(sub, listW - 24), listX + (isNations ? 20 : 8), ry + 15, 0xFF9EA8A0, false);
        }
    }

    private void renderDetailPane(GuiGraphics gg) {
        int tx = detailX + 7;
        int tw = Math.max(60, detailW - 14);
        int cy = detailY + 7;

        if (selectedMeta != null) {
            gg.drawString(this.font, this.font.plainSubstrByWidth(selectedMeta.currentName, tw), tx, cy, 0xFFFFE599, true);
            cy += 12;
            String fnd = selectedMeta.preCalendarLegacy
                    ? "Est. before 1 Jan 1936"
                    : ("Founded: " + HistoricalCalendar.formatShortDate(selectedMeta.foundedEpochSeconds));
            gg.drawString(this.font, this.font.plainSubstrByWidth(fnd, tw), tx, cy, 0xFFCBD2C8, false);
            cy += 10;
            String st = selectedMeta.dissolved
                    ? ("Dissolved: " + HistoricalCalendar.formatShortDate(selectedMeta.dissolvedEpochSeconds))
                    : ("Active · Age " + HistoricalCalendar.formatAge(selectedMeta.foundedEpochSeconds, Math.max(currentHistSec, selectedMeta.foundedEpochSeconds)));
            gg.drawString(this.font, this.font.plainSubstrByWidth(st, tw), tx, cy, selectedMeta.dissolved ? 0xFFE09A8E : 0xFF9CD49C, false);
            cy += 12;
            gg.fill(tx, cy, tx + tw, cy + 1, 0x6680755C);
            cy += 5;
        }

        ChronicleModels.HistoricalEvent ev = selectedEvent();
        if (ev == null) {
            gg.drawString(this.font, "Select an event to inspect.", tx, cy, 0xFF9AA39C, false);
            return;
        }

        String dateHdr = HistoricalCalendar.formatFullDate(ev.historicalEpochSeconds);
        gg.drawString(this.font, this.font.plainSubstrByWidth(dateHdr, tw), tx, cy, 0xFFD9BC78, true);
        cy += 11;
        for (FormattedCharSequence line : this.font.split(Component.literal(ev.title), tw)) {
            if (cy + 10 > detailY + detailH - 6) break;
            gg.drawString(this.font, line, tx, cy, 0xFFF2ECE0, true);
            cy += 10;
        }
        cy += 4;
        for (FormattedCharSequence line : this.font.split(Component.literal(ev.description), tw)) {
            if (cy + 10 > detailY + detailH - 22) break;
            gg.drawString(this.font, line, tx, cy, 0xFFD0D4CC, false);
            cy += 10;
        }
        if (!ev.primaryNationName.isEmpty() && cy + 12 < detailY + detailH - 4) {
            cy += 4;
            gg.drawString(this.font, this.font.plainSubstrByWidth("Nation: " + ev.primaryNationName, tw), tx, cy, 0xFFB8C9A8, false);
            cy += 12;
        }

        // Historical Party Identity Snapshot (Section 15: preserves party logo & color at time of event!)
        String archPartyName = ev.metadata != null ? ev.metadata.getOrDefault("partyName", "") : "";
        String archPartyAbbr = ev.metadata != null ? ev.metadata.getOrDefault("partyAbbr", "") : "";
        String archPartyColor = ev.metadata != null ? ev.metadata.getOrDefault("partyColor", "") : "";
        String archLogoHash = ev.metadata != null ? ev.metadata.getOrDefault("partyLogoHash", "") : "";
        if (!archPartyName.isEmpty() && cy + 26 <= detailY + detailH - 4) {
            int pRgb = PartyColorUtil.parseRgb(archPartyColor, 0xD6B870);
            gg.fill(tx, cy, tx + tw, cy + 24, 0xAA1B2223);
            gg.renderOutline(tx, cy, tw, 24, 0xFF000000 | pRgb);
            int textStart = tx + 6;
            if (!archLogoHash.isEmpty() && PoliticsConfig.showLogosInChronicle() && PoliticsConfig.customLogosEnabled()) {
                PartyLogoRenderer.drawPartyLogoOrFallback(
                        gg, this.font, null, "", archLogoHash,
                        ev.metadata.getOrDefault("ideology", ""), archPartyAbbr, archPartyColor,
                        tx + 4, cy + 3, 18, true);
                textStart = tx + 26;
            } else if (!archPartyColor.isEmpty()) {
                PartyLogoRenderer.drawColorSwatch(gg, archPartyColor, tx + 4, cy + 5, 14, 14, true);
                textStart = tx + 22;
            }
            String pHdr = archPartyName + (archPartyAbbr.isEmpty() ? "" : (" [" + archPartyAbbr + "]"));
            gg.drawString(this.font, this.font.plainSubstrByWidth(pHdr, Math.max(20, tx + tw - textStart - 4)),
                    textStart, cy + 4, PartyColorUtil.readableLabelOnDark(pRgb), false);
            String pSub = (archPartyColor.isEmpty() ? "" : archPartyColor)
                    + (archLogoHash.isEmpty() ? (" · " + Component.translatable("hn.party.chronicle.no_archived_logo").getString()) : "");
            gg.drawString(this.font, this.font.plainSubstrByWidth(pSub, Math.max(20, tx + tw - textStart - 4)),
                    textStart, cy + 14, 0xFFA5B0B5, false);
        } else if ((ev.category == ChronicleModels.EventCategory.ELECTION || "politics".equals(ev.sourceSystem))
                && cy + 12 <= detailY + detailH - 4) {
            gg.drawString(this.font, this.font.plainSubstrByWidth(
                    Component.translatable("hn.party.chronicle.legacy_record").getString(), tw),
                    tx, cy + 2, 0xFF88928C, false);
        }
    }

    private ChronicleModels.HistoricalEvent selectedEvent() {
        if (selectedEventIndex < 0 || selectedEventIndex >= events.size()) return null;
        return events.get(selectedEventIndex);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize)) {
                this.onClose();
                return true;
            }
            // Tabs
            for (int i = 0; i < TAB_KEYS.length; i++) {
                if (inRect(mouseX, mouseY, tabRects[i][0], tabRects[i][1], tabRects[i][2], tabRects[i][3])) {
                    activeTab = i;
                    dirScroll = 0;
                    if (activeTab < 7) sendQuery(0);
                    return true;
                }
            }
            // Importance filter cycle
            if (inRect(mouseX, mouseY, impBtnX, impBtnY, impBtnW, impBtnH)) {
                minImportance = switch (minImportance) {
                    case "" -> "NORMAL";
                    case "NORMAL" -> "MAJOR";
                    default -> "";
                };
                sendQuery(0);
                return true;
            }
            // Year filter - / +
            if (inRect(mouseX, mouseY, yrMinusX, yrBtnY, yrBtnW, yrBtnH)) {
                int baseYear = HistoricalCalendar.fromEpochSeconds(Math.max(currentHistSec, 0L)).getYear();
                yearFilter = (yearFilter <= 0) ? Math.max(1936, baseYear) : Math.max(1936, yearFilter - 1);
                sendQuery(0);
                return true;
            }
            if (inRect(mouseX, mouseY, yrPlusX, yrBtnY, yrBtnW, yrBtnH)) {
                int baseYear = HistoricalCalendar.fromEpochSeconds(Math.max(currentHistSec, 0L)).getYear();
                yearFilter = (yearFilter <= 0) ? Math.max(1936, baseYear) : yearFilter + 1;
                sendQuery(0);
                return true;
            }
            // Reset filters
            if ((nationFilter != null || townFilter != null || yearFilter > 0 || !minImportance.isEmpty())
                    && inRect(mouseX, mouseY, clearFilterX, clearFilterY, clearFilterW, clearFilterH)) {
                nationFilter = null;
                townFilter = null;
                yearFilter = 0;
                minImportance = "";
                selectedMeta = null;
                sendQuery(0);
                return true;
            }
            // Pagination
            if (page > 0 && inRect(mouseX, mouseY, prevBtnX, pageBtnY, pageBtnW, pageBtnH)) {
                sendQuery(page - 1);
                return true;
            }
            if (page + 1 < totalPages && inRect(mouseX, mouseY, nextBtnX, pageBtnY, pageBtnW, pageBtnH)) {
                sendQuery(page + 1);
                return true;
            }
            // Newspaper & Historical Map buttons
            ChronicleModels.HistoricalEvent selEv = selectedEvent();
            if (selEv != null) {
                if (inRect(mouseX, mouseY, newsBtnX, newsBtnY, newsBtnW, newsBtnH)) {
                    Minecraft.getInstance().setScreen(new Hoi4EventScreen(new ClientCalendarState.MajorNewsItem(
                            selEv.category.name(), selEv.historicalEpochSeconds, selEv.title, selEv.description, selEv.primaryNationName, System.currentTimeMillis())));
                    return true;
                }
                if (inRect(mouseX, mouseY, mapBtnX, mapBtnY, mapBtnW, mapBtnH)) {
                    PoliticalMapScreen.openHistoricalAt(selEv.historicalEpochSeconds, this);
                    return true;
                }
            }
            // List click
            if (inRect(mouseX, mouseY, listX, listY, listW, listH)) {
                int row = (int) ((mouseY - listY) / rowH);
                if (activeTab == 7 || activeTab == 8) {
                    boolean isNations = activeTab == 7;
                    List<EntitySummary> src = isNations ? nations : towns;
                    String q = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
                    List<EntitySummary> filtered = src.stream()
                            .filter(e -> q.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(q))
                            .toList();
                    int idx = dirScroll + row;
                    if (idx >= 0 && idx < filtered.size()) {
                        EntitySummary picked = filtered.get(idx);
                        nationFilter = isNations ? picked.id() : null;
                        townFilter = isNations ? null : picked.id();
                        activeTab = 0;
                        sendQuery(0);
                        return true;
                    }
                } else if (row >= 0 && row < events.size()) {
                    selectedEventIndex = row;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if ((activeTab == 7 || activeTab == 8) && inRect(mouseX, mouseY, listX, listY, listW, listH)) {
            dirScroll = Math.max(0, dirScroll - (int) Math.signum(delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
