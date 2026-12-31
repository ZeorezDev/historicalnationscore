package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.map.MapModels.FocusKind;
import dev.zeorez.historicalnations.property.PropertyNetwork;
import dev.zeorez.historicalnations.property.PropertyNetwork.MarketRequest;
import dev.zeorez.historicalnations.property.PropertyNetwork.MarketTab;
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
 * HOI4-inspired Property Market Directory integrated with Town, Nation, Political Overview,
 * and the existing Political World Map (locates parcels without auto-teleportation).
 */
public final class PropertyMarketScreen extends Screen {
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
    private static final int WARN = 0xFFE8BE63;

    private static final String[] KIND_CYCLE = {
            "", "RESIDENTIAL", "APARTMENT", "SHOP", "INDUSTRIAL", "FARM",
            "INN", "EMBASSY", "PUBLIC", "ARENA", "WILDS", "BANK", "STATION"
    };
    private static final String[] OWNER_CYCLE = { "", "PRIVATE", "MUNICIPAL", "STATE", "COLLECTIVE" };
    private static final long[] MAX_PRICE_CYCLE = { 0L, 100L, 500L, 1000L, 5000L, 25000L };

    private static int serial = 1;

    private final Screen parent;
    private CompoundTag data;
    private MarketTab activeTab = MarketTab.FOR_SALE;
    private String searchText = "";
    private int kindIdx = 0;
    private int ownerIdx = 0;
    private int curIdx = 0;
    private int priceIdx = 0;
    private boolean onlyAvailable = true;
    private UUID townScopeId = null;
    private UUID nationScopeId = null;

    private int left, top, panelW, panelH;
    private int listX, listY, listW, listH;
    private int scroll = 0, maxScroll = 0;
    private int searchDebounce = 0;
    private EditBox searchBox;

    private final List<RectAction> clicks = new ArrayList<>();
    private final List<HoverTip> tips = new ArrayList<>();

    private record RectAction(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record HoverTip(int x, int y, int w, int h, List<Component> lines) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public PropertyMarketScreen(Screen parent, CompoundTag snapshot) {
        super(Component.translatable("hn.property.market.title"));
        this.parent = parent;
        accept(snapshot);
    }

    public void accept(CompoundTag snapshot) {
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        try {
            if (data.contains("tab")) this.activeTab = MarketTab.valueOf(data.getString("tab"));
        } catch (Exception ignored) {}
        this.townScopeId = data.hasUUID("townScopeId") ? data.getUUID("townScopeId") : null;
        this.nationScopeId = data.hasUUID("nationScopeId") ? data.getUUID("nationScopeId") : null;
        this.scroll = 0;
    }

    public void selectTabForPreview(MarketTab tab) {
        this.activeTab = tab;
        this.scroll = 0;
    }

    private List<String> currencyOptions() {
        List<String> out = new ArrayList<>();
        out.add("");
        for (Tag t : data.getList("currencies", Tag.TAG_STRING)) out.add(t.getAsString());
        return out;
    }

    private void queryServer() {
        List<String> curs = currencyOptions();
        String cur = curIdx < curs.size() ? curs.get(curIdx) : "";
        PropertyNetwork.sendMarketToServer(new MarketRequest(
                activeTab,
                searchText,
                KIND_CYCLE[kindIdx],
                OWNER_CYCLE[ownerIdx],
                cur,
                MAX_PRICE_CYCLE[priceIdx],
                onlyAvailable,
                townScopeId,
                nationScopeId,
                ++serial
        ));
    }

    @Override
    protected void init() {
        panelW = Math.min(600, width - 12);
        panelH = Math.min(340, height - 10);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        listX = left + 10;
        listY = top + 74;
        listW = panelW - 20;
        listH = panelH - 92;

        searchBox = addRenderableWidget(new EditBox(font, left + 10, top + 52, 130, 16,
                Component.translatable("hn.property.market.search")));
        searchBox.setMaxLength(48);
        searchBox.setValue(searchText);
        searchBox.setHint(Component.translatable("hn.property.market.search"));
        searchBox.setResponder(v -> {
            if (!v.equals(searchText)) {
                searchText = v;
                searchDebounce = 6;
            }
        });
    }

    @Override
    public void tick() {
        super.tick();
        if (searchDebounce > 0 && --searchDebounce == 0) {
            queryServer();
        }
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        clicks.clear();
        tips.clear();

        Hoi4Assets.drawTiledPanel(gg, left, top, panelW, panelH);
        gg.renderOutline(left + 1, top + 1, panelW - 2, panelH - 2, GOLD_BORDER);

        // Header
        Hoi4Assets.drawHeaderBar(gg, left + 4, top + 4, panelW - 8, 24);
        String scope = "";
        if (!data.getString("townScopeName").isEmpty()) scope = " — " + data.getString("townScopeName");
        else if (!data.getString("nationScopeName").isEmpty()) scope = " — " + data.getString("nationScopeName");
        gg.drawString(font, font.plainSubstrByWidth(getTitle().getString() + scope, panelW - 110),
                left + 12, top + 12, GOLD_BRIGHT, true);

        int closeX = left + panelW - 24;
        int closeY = top + 7;
        boolean closeHov = mouseX >= closeX && mouseX < closeX + 18 && mouseY >= closeY && mouseY < closeY + 18;
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, 18, closeHov);
        clicks.add(new RectAction(closeX, closeY, 18, 18, this::onClose));

        if (townScopeId != null || nationScopeId != null) {
            int gx = closeX - 58;
            boolean gh = mouseX >= gx && mouseX < gx + 54 && mouseY >= closeY && mouseY < closeY + 18;
            drawPill(gg, gx, closeY, 54, 18, Component.translatable("hn.property.market.global"), gh, false);
            clicks.add(new RectAction(gx, closeY, 54, 18, () -> {
                townScopeId = null;
                nationScopeId = null;
                queryServer();
            }));
        }

        // 5 Category Tabs
        MarketTab[] tabs = MarketTab.values();
        int tx = left + 10;
        int ty = top + 31;
        int tw = (panelW - 20 - (tabs.length - 1) * 3) / tabs.length;
        for (int i = 0; i < tabs.length; i++) {
            MarketTab t = tabs[i];
            int bx = tx + i * (tw + 3);
            boolean active = t == activeTab;
            boolean hov = mouseX >= bx && mouseX < bx + tw && mouseY >= ty && mouseY < ty + 17;
            Hoi4Assets.drawTab(gg, bx, ty, tw, 17, active, hov);
            Component lbl = Component.translatable("hn.property.market.tab." + t.name().toLowerCase(Locale.ROOT));
            gg.drawCenteredString(font, font.plainSubstrByWidth(lbl.getString(), tw - 6),
                    bx + tw / 2, ty + 4, active ? GOLD_BRIGHT : (hov ? IVORY : PARCHMENT));
            clicks.add(new RectAction(bx, ty, tw, 17, () -> {
                activeTab = t;
                queryServer();
            }));
        }

        // Filter Bar (right of searchBox)
        int fx = left + 144;
        int fy = top + 52;
        int remW = (left + panelW - 10) - fx;
        int fw = Math.max(46, (remW - 12) / 4);

        String kLabel = KIND_CYCLE[kindIdx].isEmpty()
                ? Component.translatable("hn.property.filter.all_types").getString()
                : Component.translatable("hn.property.kind." + KIND_CYCLE[kindIdx].toLowerCase(Locale.ROOT)).getString();
        boolean kh = mouseX >= fx && mouseX < fx + fw && mouseY >= fy && mouseY < fy + 16;
        drawPill(gg, fx, fy, fw, 16, Component.literal(kLabel), kh, kindIdx != 0);
        clicks.add(new RectAction(fx, fy, fw, 16, () -> { kindIdx = (kindIdx + 1) % KIND_CYCLE.length; queryServer(); }));

        int fx2 = fx + fw + 4;
        String oLabel = OWNER_CYCLE[ownerIdx].isEmpty()
                ? Component.translatable("hn.property.filter.all_owners").getString()
                : Component.translatable("hn.property.ownership." + OWNER_CYCLE[ownerIdx].toLowerCase(Locale.ROOT)).getString();
        boolean oh = mouseX >= fx2 && mouseX < fx2 + fw && mouseY >= fy && mouseY < fy + 16;
        drawPill(gg, fx2, fy, fw, 16, Component.literal(oLabel), oh, ownerIdx != 0);
        clicks.add(new RectAction(fx2, fy, fw, 16, () -> { ownerIdx = (ownerIdx + 1) % OWNER_CYCLE.length; queryServer(); }));

        int fx3 = fx2 + fw + 4;
        List<String> curs = currencyOptions();
        if (curIdx >= curs.size()) curIdx = 0;
        String curStr = curs.get(curIdx).isEmpty() ? Component.translatable("hn.property.filter.all_cur").getString() : curs.get(curIdx);
        boolean ch = mouseX >= fx3 && mouseX < fx3 + fw && mouseY >= fy && mouseY < fy + 16;
        drawPill(gg, fx3, fy, fw, 16, Component.literal(curStr), ch, curIdx != 0);
        clicks.add(new RectAction(fx3, fy, fw, 16, () -> { curIdx = (curIdx + 1) % Math.max(1, curs.size()); queryServer(); }));

        int fx4 = fx3 + fw + 4;
        int fw4 = Math.max(40, (left + panelW - 10) - fx4);
        String pLabel = MAX_PRICE_CYCLE[priceIdx] == 0L
                ? Component.translatable("hn.property.filter.any_price").getString()
                : ("<= " + MAX_PRICE_CYCLE[priceIdx]);
        boolean ph = mouseX >= fx4 && mouseX < fx4 + fw4 && mouseY >= fy && mouseY < fy + 16;
        drawPill(gg, fx4, fy, fw4, 16, Component.literal(pLabel), ph, priceIdx != 0);
        clicks.add(new RectAction(fx4, fy, fw4, 16, () -> { priceIdx = (priceIdx + 1) % MAX_PRICE_CYCLE.length; queryServer(); }));

        // Entries List
        gg.fill(listX, listY, listX + listW, listY + listH, 0xFF131B22);
        gg.renderOutline(listX, listY, listW, listH, GOLD_BORDER);

        ListTag entries = data.getList("entries", Tag.TAG_COMPOUND);
        int rowH = 26;
        int contentH = entries.size() * rowH + 6;
        maxScroll = Math.max(0, contentH - listH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        gg.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
        if (entries.isEmpty()) {
            gg.drawCenteredString(font, Component.translatable("hn.property.market.empty"),
                    listX + listW / 2, listY + listH / 2 - 4, MUTED);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                int ry = listY + 3 + i * rowH - scroll;
                if (ry + rowH < listY || ry > listY + listH) continue;
                CompoundTag row = entries.getCompound(i);
                boolean rowHov = mouseX >= listX + 3 && mouseX < listX + listW - 3
                        && mouseY >= Math.max(listY, ry) && mouseY < Math.min(listY + listH, ry + rowH - 2);
                gg.fill(listX + 3, ry, listX + listW - 3, ry + rowH - 2, rowHov ? CARD_HOVER : CARD_DARK);
                gg.renderOutline(listX + 3, ry, listW - 6, rowH - 2, 0xFF2D3944);

                String kind = row.getString("kind");
                String ownership = row.getString("ownership");
                PropertyIcons.drawKindIcon(gg, kind, listX + 7, ry + 5);

                String name = row.getString("name") + (row.getBoolean("isQuarter") ? " [3D]" : "");
                gg.drawString(font, font.plainSubstrByWidth(name, 155), listX + 25, ry + 3, IVORY, false);

                PropertyIcons.drawOwnershipDot(gg, ownership, listX + 25, ry + 14);
                String locSub = row.getString("townName")
                        + (row.getString("nationName").isEmpty() ? "" : " • " + row.getString("nationName"));
                gg.drawString(font, font.plainSubstrByWidth(locSub, 155), listX + 34, ry + 13, MUTED, false);

                // Price / status middle column
                int midX = listX + Math.max(185, listW - 230);
                String priceLine;
                if (activeTab == MarketTab.PUBLIC_HOUSING) {
                    priceLine = Component.translatable(row.getBoolean("allocated")
                            ? "hn.property.status.allocated" : "hn.property.status.available").getString();
                } else if (activeTab == MarketTab.FOR_RENT || activeTab == MarketTab.MY_RENTALS) {
                    priceLine = EconomyCommands.format(row.getLong("price"), row.getString("currency"))
                            + " / " + Math.max(1, row.getInt("intervalDays")) + "d";
                } else if (row.getBoolean("forSale")) {
                    priceLine = EconomyCommands.format(row.getLong("price"), row.getString("currency"));
                } else {
                    priceLine = Component.translatable("hn.property.ownership." + ownership.toLowerCase(Locale.ROOT)).getString();
                }
                gg.drawString(font, font.plainSubstrByWidth(priceLine, 105), midX, ry + 3, GOLD_BRIGHT, false);
                String coords = "X:" + row.getInt("blockX") + " Z:" + row.getInt("blockZ");
                gg.drawString(font, coords, midX, ry + 13, PARCHMENT, false);

                // Action buttons: Inspect + Locate on Map (no auto-teleport!)
                int mapBtnW = 70;
                int insBtnW = 54;
                int mapX = listX + listW - mapBtnW - 6;
                int insX = mapX - insBtnW - 4;
                int btnY = ry + 4;

                boolean insHov = mouseX >= insX && mouseX < insX + insBtnW && mouseY >= btnY && mouseY < btnY + 16
                        && mouseY >= listY && mouseY < listY + listH;
                drawPill(gg, insX, btnY, insBtnW, 16, Component.translatable("hn.property.btn.inspect"), insHov, true);
                if (row.hasUUID("parcelId")) {
                    UUID pid = row.getUUID("parcelId");
                    clicks.add(new RectAction(insX, btnY, insBtnW, 16, () -> PropertyClientBridge.requestOpenParcel(pid, this)));
                }

                boolean mapHov = mouseX >= mapX && mouseX < mapX + mapBtnW && mouseY >= btnY && mouseY < btnY + 16
                        && mouseY >= listY && mouseY < listY + listH;
                drawPill(gg, mapX, btnY, mapBtnW, 16, Component.translatable("hn.property.btn.map"), mapHov, false);
                UUID tid = row.hasUUID("townId") ? row.getUUID("townId") : null;
                int bx = row.getInt("blockX");
                int bz = row.getInt("blockZ");
                clicks.add(new RectAction(mapX, btnY, mapBtnW, 16, () ->
                        PoliticalMapScreen.openWithFocus(FocusKind.COORDS, tid, bx, bz, this)));
                tips.add(new HoverTip(mapX, btnY, mapBtnW, 16,
                        List.of(Component.translatable("hn.property.tip.locate_on_map", bx, bz))));
            }
        }
        gg.disableScissor();

        // Footer
        String footer = Component.translatable("hn.property.market.count", entries.size()).getString();
        gg.drawString(font, footer, left + 12, top + panelH - 13, MUTED, false);

        super.render(gg, mouseX, mouseY, partialTick);

        for (HoverTip tip : tips) {
            if (tip.contains(mouseX, mouseY)) {
                gg.renderComponentTooltip(font, tip.lines, mouseX, mouseY);
                break;
            }
        }
    }

    private void drawPill(GuiGraphics gg, int x, int y, int w, int h, Component label, boolean hover, boolean olive) {
        int bg = olive ? (hover ? OLIVE_HOVER : OLIVE_FILL) : (hover ? CARD_HOVER : CARD_DARK);
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, hover ? GOLD_BRIGHT : GOLD_BORDER);
        gg.drawCenteredString(font, font.plainSubstrByWidth(label.getString(), w - 6),
                x + w / 2, y + (h - 8) / 2, hover ? GOLD_BRIGHT : IVORY);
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
            scroll = (int) Math.max(0, Math.min(maxScroll, scroll - delta * 24));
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
