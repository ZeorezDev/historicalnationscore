package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.shop.ShopModels;
import dev.zeorez.historicalnations.shop.ShopModels.ManagementViewDto;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopModels.StaffPermission;
import dev.zeorez.historicalnations.shop.ShopModels.StaffViewDto;
import dev.zeorez.historicalnations.shop.ShopModels.TransactionRecord;
import dev.zeorez.historicalnations.shop.ShopNetwork;
import dev.zeorez.historicalnations.shop.ShopNetwork.ManageAction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Professional 3-Tab Shop Management GUI opened via Shift + Right-Click on a shop chest/sign (Stage 15).
 *
 * Tabs:
 *  0 - OVERVIEW (Mode, Status, Price, Bulk Size, Currency, Gold Reserve Fund/Collect, Stock Chest, Remove)
 *  1 - STAFF (Add/Remove/Clear staff & toggle granular Withdraw / Price / Mode permissions)
 *  2 - HISTORY (Paginated transaction log)
 */
public final class ShopManagementScreen extends Screen {
    private static final int BG_MAIN = 0xFF1B2224;
    private static final int BG_CARD = 0xFF252E31;
    private static final int GOLD = 0xFFE5C579;
    private static final int CREAM = 0xFFEDE6D5;
    private static final int MUTED = 0xFFA4B0B2;
    private static final int BORDER = 0xFF71654C;
    private static final int GREEN = 0xFF78D996;
    private static final int RED = 0xFFFF7A6E;

    private ManagementViewDto view;
    private Component feedback = Component.empty();
    private boolean ok = true;
    private int activeTab = 0;
    private int staffScroll = 0;

    private int left, top, panelW = 368, panelH = 248;

    private EditBox priceBox;
    private EditBox sizeBox;
    private EditBox currencyBox;
    private EditBox goldAmountBox;
    private EditBox staffNameBox;

    private ShopManagementScreen(ManagementViewDto view, Component feedback, boolean ok) {
        super(Component.translatable("hn.shop.management_title"));
        this.view = view;
        this.feedback = feedback == null ? Component.empty() : feedback;
        this.ok = ok;
    }

    public static void receive(ShopNetwork.OpenManagementPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof ShopManagementScreen existing && existing.matchesShop(pkt.view().shopId())) {
            existing.view = pkt.view();
            existing.feedback = pkt.feedback();
            existing.ok = pkt.success();
            existing.rebuildWidgets();
        } else {
            mc.setScreen(new ShopManagementScreen(pkt.view(), pkt.feedback(), pkt.success()));
        }
    }

    public boolean matchesShop(UUID shopId) {
        return view != null && view.shopId().equals(shopId);
    }

    private void sendAction(ManageAction action, long num, String text, UUID targetPlayer, int permOrd, int histPage) {
        ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopManageRequestPacket(
                view.shopId(),
                view.configRevision(),
                action,
                num,
                text == null ? "" : text,
                targetPlayer,
                permOrd,
                histPage
        ));
    }

    @Override
    protected void init() {
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        priceBox = null;
        sizeBox = null;
        currencyBox = null;
        goldAmountBox = null;
        staffNameBox = null;

        // Top close button
        addBtn(left + panelW - 50, top + 4, 44, 16, Component.translatable("hn.panel.back"), false, this::onClose);

        // 3 Navigation Tabs
        int tabY = top + 26;
        int tabW = (panelW - 20) / 3;
        addBtn(left + 8, tabY, tabW - 2, 16, Component.literal("OVERVIEW"), activeTab == 0, () -> {
            activeTab = 0;
            rebuildWidgets();
        });
        addBtn(left + 8 + tabW, tabY, tabW - 2, 16, Component.literal("STAFF (" + view.staff().size() + ")"), activeTab == 1, () -> {
            activeTab = 1;
            rebuildWidgets();
        });
        addBtn(left + 8 + tabW * 2, tabY, tabW, 16, Component.literal("HISTORY (" + view.totalTransactions() + ")"), activeTab == 2, () -> {
            activeTab = 2;
            rebuildWidgets();
        });

        if (activeTab == 0) {
            initOverviewTab();
        } else if (activeTab == 1) {
            initStaffTab();
        } else {
            initHistoryTab();
        }
    }

    private void initOverviewTab() {
        int ctrlX = left + 188;
        int y = top + 48;

        // Mode toggle
        ShopMode nextMode = view.mode() == ShopMode.SELL ? ShopMode.BUY : ShopMode.SELL;
        Button modeBtn = addBtn(ctrlX, y, 84, 16, Component.literal("Mode: " + view.mode().name()), true,
                () -> sendAction(ManageAction.SET_MODE, nextMode == ShopMode.BUY ? 1L : 0L, "", null, 0, view.historyPage()));
        modeBtn.active = view.canChangeMode();
        modeBtn.setTooltip(Tooltip.create(Component.literal("Click to switch between SELL and BUY mode")));

        // Enable / Disable toggle
        boolean isActive = view.status() == ShopStatus.ACTIVE;
        Button statusBtn = addBtn(ctrlX + 88, y, 84, 16,
                Component.literal(isActive ? "ACTIVE" : "DISABLED"), isActive,
                () -> sendAction(ManageAction.SET_ENABLED, isActive ? 0L : 1L, "", null, 0, view.historyPage()));
        statusBtn.active = view.viewerIsOwner();

        // Price input
        y += 22;
        priceBox = addEditBox(ctrlX, y, 108, 16, String.valueOf(view.price()), "Price");
        priceBox.setEditable(view.canChangePrice());
        Button setPriceBtn = addBtn(ctrlX + 112, y, 60, 16, Component.literal("Set Price"), false, () -> {
            Long val = parsePositive(priceBox.getValue());
            if (val != null) sendAction(ManageAction.SET_PRICE, val, "", null, 0, view.historyPage());
        });
        setPriceBtn.active = view.canChangePrice();

        // Bulk Size input
        y += 22;
        sizeBox = addEditBox(ctrlX, y, 108, 16, String.valueOf(view.bulkSize()), "Bulk Size");
        sizeBox.setEditable(view.canChangeMode());
        Button setSizeBtn = addBtn(ctrlX + 112, y, 60, 16, Component.literal("Set Size"), false, () -> {
            Long val = parsePositive(sizeBox.getValue());
            if (val != null) sendAction(ManageAction.SET_BULK_SIZE, val, "", null, 0, view.historyPage());
        });
        setSizeBtn.active = view.canChangeMode();

        // Currency input + Quick Cycle + Set
        y += 22;
        currencyBox = addEditBox(ctrlX, y, 74, 16, view.currency(), "Currency");
        currencyBox.setEditable(view.viewerIsOwner());
        Button cycleCurrBtn = addBtn(ctrlX + 77, y, 31, 16, Component.literal("↻"), false, () -> {
            List<String> list = view.availableCurrencies();
            if (!list.isEmpty()) {
                int idx = list.indexOf(currencyBox.getValue().toUpperCase());
                String next = list.get((idx + 1) % list.size());
                currencyBox.setValue(next);
            }
        });
        cycleCurrBtn.active = view.viewerIsOwner() && view.availableCurrencies().size() > 1;
        cycleCurrBtn.setTooltip(Tooltip.create(Component.literal("Cycle registered currencies")));

        Button setCurrBtn = addBtn(ctrlX + 112, y, 60, 16, Component.literal("Currency"), false, () ->
                sendAction(ManageAction.SET_CURRENCY, 0L, currencyBox.getValue().strip(), null, 0, view.historyPage()));
        setCurrBtn.active = view.viewerIsOwner();

        // Physical Gold Reserve Deposit / Collect
        y += 24;
        goldAmountBox = addEditBox(ctrlX, y, 56, 16, "16", "Gold");
        goldAmountBox.setEditable(view.viewerIsOwner());
        Button fundBtn = addBtn(ctrlX + 60, y, 54, 16, Component.literal("Fund Au"), false, () -> {
            Long val = parsePositive(goldAmountBox.getValue());
            if (val != null) sendAction(ManageAction.DEPOSIT_GOLD, val, "", null, 0, view.historyPage());
        });
        fundBtn.active = view.viewerIsOwner() && view.playerGoldInInventory() > 0;
        fundBtn.setTooltip(Tooltip.create(Component.literal("Deposit physical Gold Ingots into BUY shop reserve")));

        Button collectBtn = addBtn(ctrlX + 118, y, 54, 16, Component.literal("Collect"), false, () -> {
            Long val = parsePositive(goldAmountBox.getValue());
            sendAction(ManageAction.COLLECT_GOLD, val == null ? 0L : val, "", null, 0, view.historyPage());
        });
        collectBtn.active = view.viewerIsOwner() && view.goldReserve() > 0;
        collectBtn.setTooltip(Tooltip.create(Component.literal("Withdraw physical Gold Ingots from shop reserve")));

        // Bottom actions: Open Stock Chest & Remove Shop
        int botY = top + panelH - 26;
        addBtn(left + 10, botY, 168, 18, Component.literal("Open Physical Stock Chest"), false,
                () -> sendAction(ManageAction.OPEN_STOCK_CHEST, 0L, "", null, 0, view.historyPage()));

        Button removeBtn = addBtn(ctrlX, botY, 172, 18, Component.literal("Remove / Close Shop"), false, () -> {
            if (minecraft != null) {
                minecraft.setScreen(new ConfirmScreen(confirmed -> {
                    minecraft.setScreen(this);
                    if (confirmed) {
                        sendAction(ManageAction.REMOVE_SHOP, 0L, "", null, 0, view.historyPage());
                    }
                }, Component.literal("Close Player Shop?"),
                        Component.literal("This unregisters the shop and removes its sign. Items remain in the chest and any Gold Reserve returns to your inventory.")));
            }
        });
        removeBtn.active = view.viewerIsOwner();
    }

    private void initStaffTab() {
        int x = left + 10;
        int y = top + 48;

        staffNameBox = addEditBox(x, y, 180, 16, "", "Player username");
        staffNameBox.setEditable(view.viewerIsOwner());
        Button addStaffBtn = addBtn(x + 186, y, 80, 16, Component.literal("Add Staff"), false, () -> {
            String name = staffNameBox.getValue().strip();
            if (!name.isEmpty()) {
                sendAction(ManageAction.ADD_STAFF, 0L, name, null, 0, view.historyPage());
                staffNameBox.setValue("");
            }
        });
        addStaffBtn.active = view.viewerIsOwner();

        Button clearBtn = addBtn(x + 270, y, 78, 16, Component.literal("Clear All"), false,
                () -> sendAction(ManageAction.CLEAR_STAFF, 0L, "", null, 0, view.historyPage()));
        clearBtn.active = view.viewerIsOwner() && !view.staff().isEmpty();

        List<StaffViewDto> list = view.staff();
        int maxRows = 6;
        staffScroll = Math.max(0, Math.min(Math.max(0, list.size() - maxRows), staffScroll));
        int rowY = y + 24;

        for (int i = 0; i < maxRows && (staffScroll + i) < list.size(); i++) {
            StaffViewDto st = list.get(staffScroll + i);
            int ry = rowY + i * 22;

            boolean wOn = st.has(StaffPermission.WITHDRAW_STOCK);
            boolean pOn = st.has(StaffPermission.CHANGE_PRICE);
            boolean mOn = st.has(StaffPermission.CHANGE_MODE);

            Button bW = addBtn(x + 136, ry + 2, 62, 15, Component.literal("Take:" + (wOn ? "ON" : "OFF")), wOn,
                    () -> sendAction(ManageAction.TOGGLE_STAFF_PERM, 0L, "", st.playerId(), StaffPermission.WITHDRAW_STOCK.ordinal(), view.historyPage()));
            bW.active = view.viewerIsOwner();

            Button bP = addBtn(x + 201, ry + 2, 60, 15, Component.literal("Price:" + (pOn ? "ON" : "OFF")), pOn,
                    () -> sendAction(ManageAction.TOGGLE_STAFF_PERM, 0L, "", st.playerId(), StaffPermission.CHANGE_PRICE.ordinal(), view.historyPage()));
            bP.active = view.viewerIsOwner();

            Button bM = addBtn(x + 264, ry + 2, 58, 15, Component.literal("Mode:" + (mOn ? "ON" : "OFF")), mOn,
                    () -> sendAction(ManageAction.TOGGLE_STAFF_PERM, 0L, "", st.playerId(), StaffPermission.CHANGE_MODE.ordinal(), view.historyPage()));
            bM.active = view.viewerIsOwner();

            Button bDel = addBtn(x + 325, ry + 2, 22, 15, Component.literal("✕"), false,
                    () -> sendAction(ManageAction.REMOVE_STAFF, 0L, "", st.playerId(), 0, view.historyPage()));
            bDel.active = view.viewerIsOwner();
        }
    }

    private void initHistoryTab() {
        int botY = top + panelH - 24;
        Button prev = addBtn(left + panelW - 92, botY, 38, 16, Component.literal("◀"), false,
                () -> sendAction(ManageAction.PAGE_HISTORY, 0L, "", null, 0, Math.max(0, view.historyPage() - 1)));
        prev.active = view.historyPage() > 0;

        Button next = addBtn(left + panelW - 50, botY, 38, 16, Component.literal("▶"), false,
                () -> sendAction(ManageAction.PAGE_HISTORY, 0L, "", null, 0, Math.min(view.historyTotalPages() - 1, view.historyPage() + 1)));
        next.active = view.historyPage() + 1 < view.historyTotalPages();
    }

    private EditBox addEditBox(int x, int y, int w, int h, String initial, String hint) {
        EditBox box = new EditBox(font, x + 3, y + 3, w - 6, h - 4, Component.literal(hint));
        box.setMaxLength(32);
        box.setBordered(false);
        box.setHint(Component.literal(hint));
        box.setValue(initial);
        addRenderableWidget(box);
        return box;
    }

    private Button addBtn(int x, int y, int w, int h, Component label, boolean selected, Runnable click) {
        Button b = new Button(x, y, w, h, label, btn -> click.run(), s -> s.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mx, int my, float pt) {
                int bx = getX(), by = getY();
                int bg = !active ? 0xFF202628 : (isHoveredOrFocused() ? 0xFF3F4E4F : (selected ? 0xFF364137 : 0xFF2B3538));
                g.fill(bx, by, bx + width, by + height, bg);
                g.renderOutline(bx, by, width, height, !active ? 0xFF474942 : (selected || isHoveredOrFocused() ? GOLD : BORDER));
                int col = !active ? MUTED : (selected ? GOLD : CREAM);
                String txt = font.plainSubstrByWidth(getMessage().getString(), Math.max(8, width - 6));
                g.drawCenteredString(font, txt, bx + width / 2, by + (height - 8) / 2, col);
            }
        };
        return addRenderableWidget(b);
    }

    private static Long parsePositive(String s) {
        if (s == null) return null;
        String clean = s.strip();
        if (!clean.matches("^[0-9]{1,13}$")) return null;
        try {
            long v = Long.parseLong(clean);
            return v > 0 ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        renderBackground(g);

        // Main container
        g.fill(left, top, left + panelW, top + panelH, BG_MAIN);
        g.renderOutline(left, top, panelW, panelH, BORDER);
        g.fill(left + 1, top + 1, left + panelW - 1, top + 3, GOLD);
        g.fillGradient(left + 2, top + 3, left + panelW - 2, top + 24, 0xFF393B31, 0xFF272E2E);
        g.drawString(font, "SHOP MANAGEMENT  —  " + view.townName().toUpperCase(), left + 10, top + 8, GOLD, false);

        // Draw EditBox frames before widgets render text
        drawBoxFrame(g, priceBox);
        drawBoxFrame(g, sizeBox);
        drawBoxFrame(g, currencyBox);
        drawBoxFrame(g, goldAmountBox);
        drawBoxFrame(g, staffNameBox);

        int iconHoverX = -1, iconHoverY = -1;
        if (activeTab == 0) {
            int cardX = left + 10;
            int cardY = top + 48;
            int cardW = 170;
            int cardH = 152;
            g.fill(cardX, cardY, cardX + cardW, cardY + cardH, BG_CARD);
            g.renderOutline(cardX, cardY, cardW, cardH, 0xFF3E484A);

            iconHoverX = cardX + 6;
            iconHoverY = cardY + 6;
            g.fill(iconHoverX, iconHoverY, iconHoverX + 22, iconHoverY + 22, 0xFF1B2224);
            g.renderOutline(iconHoverX, iconHoverY, 22, 22, GOLD);
            g.renderItem(view.product(), iconHoverX + 3, iconHoverY + 3);

            g.drawString(font, font.plainSubstrByWidth(view.product().getHoverName().getString(), cardW - 36),
                    cardX + 32, cardY + 8, GOLD, false);
            g.drawString(font, "Owner: " + view.ownerName(), cardX + 32, cardY + 19, MUTED, false);

            int ly = cardY + 34;
            String curr = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(view.currency()) ? "Gold" : view.currency();
            drawStat(g, cardX + 6, ly, cardW - 12, "Price / Bulk:", view.price() + " " + curr + " (x" + view.bulkSize() + ")", CREAM);
            ly += 14;
            boolean stockOk = view.currentStock() >= view.bulkSize();
            drawStat(g, cardX + 6, ly, cardW - 12, "Current Stock:", String.valueOf(view.currentStock()), stockOk ? GREEN : RED);
            ly += 14;
            drawStat(g, cardX + 6, ly, cardW - 12, "Chest Space:", String.valueOf(view.availableSpace()), CREAM);
            ly += 14;
            String stTxt = view.occupied() ? "OCCUPIED" : view.status().name();
            int stCol = (!view.occupied() && view.status() == ShopStatus.ACTIVE) ? GREEN : RED;
            drawStat(g, cardX + 6, ly, cardW - 12, "Shop Status:", stTxt, stCol);
            ly += 14;
            drawStat(g, cardX + 6, ly, cardW - 12, "Gold Reserve:", view.goldReserve() + " Au", GOLD);
            ly += 14;
            drawStat(g, cardX + 6, ly, cardW - 12, "Items Sold:", String.valueOf(view.totalItemsSold()), GREEN);
            ly += 14;
            drawStat(g, cardX + 6, ly, cardW - 12, "Items Bought:", String.valueOf(view.totalItemsBought()), 0xFF6CD4FF);
            ly += 14;
            g.drawString(font, font.plainSubstrByWidth("Rev: " + view.revenueSummary(), cardW - 12),
                    cardX + 6, ly, GOLD, false);
        } else if (activeTab == 1) {
            int x = left + 10;
            int rowY = top + 72;
            List<StaffViewDto> list = view.staff();
            if (list.isEmpty()) {
                g.drawCenteredString(font, "No staff members assigned to this shop.", left + panelW / 2, rowY + 30, MUTED);
            } else {
                for (int i = 0; i < 6 && (staffScroll + i) < list.size(); i++) {
                    StaffViewDto st = list.get(staffScroll + i);
                    int ry = rowY + i * 22;
                    g.fill(x, ry, x + panelW - 20, ry + 19, i % 2 == 0 ? 0xFF263033 : 0xFF212A2D);
                    g.drawString(font, font.plainSubstrByWidth(st.playerName(), 128), x + 6, ry + 6, CREAM, false);
                }
            }
        } else {
            int x = left + 10;
            int y = top + 48;
            List<TransactionRecord> rows = view.historyRows();
            if (rows.isEmpty()) {
                g.drawCenteredString(font, "No transactions recorded yet.", left + panelW / 2, y + 40, MUTED);
            } else {
                for (int i = 0; i < rows.size(); i++) {
                    TransactionRecord r = rows.get(i);
                    int ry = y + i * 20;
                    g.fill(x, ry, x + panelW - 20, ry + 18, i % 2 == 0 ? 0xFF263033 : 0xFF212A2D);
                    String ts = Instant.ofEpochMilli(r.timestampMs()).toString().substring(5, 16).replace('T', ' ');
                    String curr = ShopModels.CURRENCY_GOLD.equalsIgnoreCase(r.currency()) ? "Gold" : r.currency();
                    String tag = r.mode() == ShopMode.SELL ? "SOLD" : "BOUGHT";
                    int tagCol = r.mode() == ShopMode.SELL ? GREEN : 0xFF6CD4FF;
                    g.drawString(font, "[" + ts + "]", x + 4, ry + 5, MUTED, false);
                    g.drawString(font, tag, x + 76, ry + 5, tagCol, false);
                    String detail = r.customerName() + " • x" + r.itemCount() + " • " + r.grossPrice() + " " + curr;
                    if (r.townTax() > 0 || r.customsDuty() > 0) {
                        detail += " (tax:" + r.townTax() + (r.customsDuty() > 0 ? " duty:" + r.customsDuty() : "") + ")";
                    }
                    g.drawString(font, font.plainSubstrByWidth(detail, panelW - 145), x + 122, ry + 5, CREAM, false);
                }
            }
            g.drawString(font, "Page " + (view.historyPage() + 1) + " / " + view.historyTotalPages(),
                    left + 12, top + panelH - 20, MUTED, false);
        }

        if (feedback != null && !feedback.getString().isEmpty()) {
            g.drawString(font, font.plainSubstrByWidth(feedback.getString(), panelW - 120),
                    left + 12, top + panelH - 38, ok ? GREEN : RED, false);
        }

        super.render(g, mx, my, partialTick);

        if (activeTab == 0 && iconHoverX >= 0 && mx >= iconHoverX && mx < iconHoverX + 22 && my >= iconHoverY && my < iconHoverY + 22) {
            g.renderTooltip(font, view.product(), mx, my);
        }
    }

    private void drawBoxFrame(GuiGraphics g, EditBox box) {
        if (box == null) return;
        int bx = box.getX() - 3;
        int by = box.getY() - 3;
        int bw = box.getWidth() + 6;
        int bh = box.getHeight() + 4;
        g.fill(bx, by, bx + bw, by + bh, 0xFF141A1C);
        g.renderOutline(bx, by, bw, bh, box.isFocused() ? GOLD : BORDER);
    }

    private void drawStat(GuiGraphics g, int x, int y, int w, String label, String val, int col) {
        g.drawString(font, label, x, y, MUTED, false);
        String trimmed = font.plainSubstrByWidth(val, Math.max(36, w - font.width(label) - 4));
        g.drawString(font, trimmed, x + w - font.width(trimmed), y, col, false);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (activeTab == 1 && delta != 0) {
            int step = delta > 0 ? -1 : 1;
            staffScroll = Math.max(0, Math.min(Math.max(0, view.staff().size() - 6), staffScroll + step));
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public void tick() {
        if (priceBox != null) priceBox.tick();
        if (sizeBox != null) sizeBox.tick();
        if (currencyBox != null) currencyBox.tick();
        if (goldAmountBox != null) goldAmountBox.tick();
        if (staffNameBox != null) staffNameBox.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
