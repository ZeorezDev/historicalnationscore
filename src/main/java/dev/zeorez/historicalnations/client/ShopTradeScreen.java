package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.shop.ShopModels;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopModels.TradeViewDto;
import dev.zeorez.historicalnations.shop.ShopNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/**
 * EarthMC-inspired physical Player Shop customer screen (Stage 10).
 * Dark anthracite + gold HNC visual design language with multi-package selector,
 * live item NBT/enchantment hover tooltip, and exact pre-purchase total breakdown.
 */
public final class ShopTradeScreen extends Screen {
    private static final int BG_MAIN = 0xFF1B2224;
    private static final int BG_CARD = 0xFF252E31;
    private static final int GOLD = 0xFFE5C579;
    private static final int CREAM = 0xFFEDE6D5;
    private static final int MUTED = 0xFFA4B0B2;
    private static final int BORDER = 0xFF71654C;
    private static final int GREEN = 0xFF78D996;
    private static final int RED = 0xFFFF7A6E;

    private TradeViewDto view;
    private Component feedback = Component.empty();
    private boolean ok = true;
    private int packages = 1;

    private int left, top, panelW = 296, panelH = 228;
    private Button confirmBtn;

    private ShopTradeScreen(TradeViewDto view, Component feedback, boolean ok) {
        super(Component.translatable("hn.shop.trade_title"));
        this.view = view;
        this.feedback = feedback == null ? Component.empty() : feedback;
        this.ok = ok;
        clampPackages();
    }

    public static void receive(ShopNetwork.OpenTradePacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof ShopTradeScreen existing && existing.matchesShop(pkt.view().shopId())) {
            existing.view = pkt.view();
            existing.feedback = pkt.feedback();
            existing.ok = pkt.success();
            existing.clampPackages();
            existing.rebuildWidgets();
        } else {
            mc.setScreen(new ShopTradeScreen(pkt.view(), pkt.feedback(), pkt.success()));
        }
    }

    public boolean matchesShop(UUID shopId) {
        return view != null && view.shopId().equals(shopId);
    }

    private int maxSelectablePackages() {
        if (view == null || view.bulkSize() <= 0) return 1;
        int byCapacity;
        if (view.mode() == ShopMode.SELL) {
            byCapacity = view.availableStock() / view.bulkSize();
        } else {
            int bySpace = view.availableSpace() / view.bulkSize();
            int byOwnerFunds = (int) Math.min(64L, view.ownerAffordablePackages());
            byCapacity = Math.min(bySpace, byOwnerFunds);
        }
        return Math.max(1, Math.min(64, byCapacity));
    }

    private void clampPackages() {
        packages = Math.max(1, Math.min(maxSelectablePackages(), packages));
    }

    private void adjustPackages(int delta) {
        packages = Math.max(1, Math.min(maxSelectablePackages(), packages + delta));
        updateButtonStates();
    }

    private long computeGross() {
        return view.packagePrice() * (long) packages;
    }

    private long computeTownTax(long gross) {
        if (ShopModels.CURRENCY_GOLD.equalsIgnoreCase(view.currency()) || view.townTaxPct() <= 0) return 0L;
        return (gross * view.townTaxPct()) / 100L;
    }

    private long computeDuty(long gross) {
        if (ShopModels.CURRENCY_GOLD.equalsIgnoreCase(view.currency()) || view.customsTariffBps() <= 0) return 0L;
        int bps = view.customsTariffBps();
        return (gross / 10000L) * bps + ((gross % 10000L) * bps + 9999L) / 10000L;
    }

    private long computeExpectedMetric() {
        long gross = computeGross();
        long tax = computeTownTax(gross);
        long duty = computeDuty(gross);
        if (view.mode() == ShopMode.SELL) {
            return gross + duty;
        } else {
            if (tax + duty >= gross) duty = Math.max(0L, gross - tax);
            return Math.max(0L, gross - tax - duty);
        }
    }

    private String currLabel() {
        return ShopModels.CURRENCY_GOLD.equalsIgnoreCase(view.currency()) ? "Gold" : view.currency();
    }

    @Override
    protected void init() {
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        int qtyY = top + 140;
        int cx = left + panelW / 2;

        addStyledBtn(cx - 134, qtyY, 28, 16, Component.literal("-10"), () -> adjustPackages(-10));
        addStyledBtn(cx - 103, qtyY, 24, 16, Component.literal("-1"), () -> adjustPackages(-1));
        addStyledBtn(cx + 43, qtyY, 24, 16, Component.literal("+1"), () -> adjustPackages(1));
        addStyledBtn(cx + 70, qtyY, 28, 16, Component.literal("+10"), () -> adjustPackages(10));
        addStyledBtn(cx + 101, qtyY, 33, 16, Component.literal("MAX"), () -> {
            packages = maxSelectablePackages();
            updateButtonStates();
        });

        int btnY = top + panelH - 26;
        Component actionLabel = Component.translatable(view.mode() == ShopMode.SELL ? "hn.shop.buy_btn" : "hn.shop.sell_btn");
        confirmBtn = addStyledBtn(left + 12, btnY, 130, 18, actionLabel, this::submitTrade);
        addStyledBtn(left + panelW - 142, btnY, 130, 18, Component.translatable("hn.panel.cancel"), this::onClose);

        if (view.viewerCanManage()) {
            addStyledBtn(left + panelW - 76, top + 4, 68, 16, Component.translatable("hn.shop.manage_btn"), () ->
                    ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopManageRequestPacket(
                            view.shopId(), view.configRevision(), ShopNetwork.ManageAction.REFRESH, 0L, "", null, 0, 0
                    )));
        }

        updateButtonStates();
    }

    private void updateButtonStates() {
        if (confirmBtn == null) return;
        boolean affordable = view.mode() != ShopMode.SELL || view.customerBalance() >= computeExpectedMetric();
        confirmBtn.active = view.tradeAllowed() && affordable;
    }

    private void submitTrade() {
        if (!view.tradeAllowed()) return;
        ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopTradeRequestPacket(
                UUID.randomUUID(),
                view.shopId(),
                view.configRevision(),
                view.mode(),
                packages,
                computeExpectedMetric()
        ));
    }

    private Button addStyledBtn(int x, int y, int w, int h, Component label, Runnable onClick) {
        Button b = new Button(x, y, w, h, label, btn -> onClick.run(), s -> s.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mx, int my, float pt) {
                int bx = getX(), by = getY();
                int bg = !active ? 0xFF202628 : (isHoveredOrFocused() ? 0xFF3F4E4F : 0xFF2D383B);
                g.fill(bx, by, bx + width, by + height, bg);
                g.renderOutline(bx, by, width, height, !active ? 0xFF49483E : (isHoveredOrFocused() ? GOLD : BORDER));
                int col = !active ? MUTED : (this == confirmBtn ? GOLD : CREAM);
                g.drawCenteredString(font, getMessage(), bx + width / 2, by + (height - 8) / 2, col);
            }
        };
        return addRenderableWidget(b);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        renderBackground(g);

        // Main panel frame
        g.fill(left, top, left + panelW, top + panelH, BG_MAIN);
        g.renderOutline(left, top, panelW, panelH, BORDER);
        g.fill(left + 1, top + 1, left + panelW - 1, top + 3, GOLD);
        g.fillGradient(left + 2, top + 3, left + panelW - 2, top + 24, 0xFF393B31, 0xFF272E2E);

        String modeBadge = view.mode() == ShopMode.SELL ? "[SELL SHOP]" : "[BUY SHOP]";
        int badgeCol = view.mode() == ShopMode.SELL ? GREEN : 0xFF6CD4FF;
        g.drawString(font, "PLAYER SHOP", left + 10, top + 8, GOLD, false);
        g.drawString(font, modeBadge, left + 86, top + 8, badgeCol, false);

        // Product icon card + metadata
        int iconBoxX = left + 12;
        int iconBoxY = top + 31;
        g.fill(iconBoxX, iconBoxY, iconBoxX + 26, iconBoxY + 26, BG_CARD);
        g.renderOutline(iconBoxX, iconBoxY, 26, 26, GOLD);
        g.renderItem(view.product(), iconBoxX + 5, iconBoxY + 5);
        g.renderItemDecorations(font, view.product(), iconBoxX + 5, iconBoxY + 5);

        String prodTitle = view.product().getHoverName().getString() + "  (x" + view.bulkSize() + " / pkg)";
        g.drawString(font, font.plainSubstrByWidth(prodTitle, panelW - 56), iconBoxX + 34, iconBoxY + 3, CREAM, false);
        String locLine = "Owner: " + view.ownerName() + "  •  " + view.townName() + " (" + view.nationName() + ")";
        g.drawString(font, font.plainSubstrByWidth(locLine, panelW - 56), iconBoxX + 34, iconBoxY + 15, MUTED, false);

        // Info table
        int infoX = left + 12;
        int infoY = top + 64;
        int infoW = panelW - 24;
        g.fill(infoX, infoY, infoX + infoW, infoY + 70, BG_CARD);
        g.renderOutline(infoX, infoY, infoW, infoY + 70 - infoY, 0xFF3E484A);

        String curr = currLabel();
        drawRow(g, infoX + 6, infoY + 6, infoW - 12, "Package Price:", view.packagePrice() + " " + curr, GOLD);
        drawRow(g, infoX + 6, infoY + 19, infoW - 12, "Quantity per Package:", String.valueOf(view.bulkSize()), CREAM);

        if (view.mode() == ShopMode.SELL) {
            boolean inStock = view.availableStock() >= view.bulkSize();
            drawRow(g, infoX + 6, infoY + 32, infoW - 12, "Available Stock:",
                    String.valueOf(view.availableStock()), inStock ? GREEN : RED);
        } else {
            boolean okSpace = view.availableSpace() >= view.bulkSize() && view.ownerAffordablePackages() > 0;
            String spaceTxt = view.availableSpace() + " items (Max " + view.ownerAffordablePackages() + " pkgs funded)";
            drawRow(g, infoX + 6, infoY + 32, infoW - 12, "Shop Capacity:", spaceTxt, okSpace ? GREEN : RED);
        }

        long bal = view.customerBalance();
        boolean balOk = view.mode() != ShopMode.SELL || bal >= computeExpectedMetric();
        drawRow(g, infoX + 6, infoY + 45, infoW - 12, "Your Balance:", bal + " " + curr, balOk ? GREEN : RED);

        long gross = computeGross();
        long duty = computeDuty(gross);
        if (view.townTaxPct() > 0 || duty > 0) {
            String taxInfo = "Town Tax: " + view.townTaxPct() + "% (" + computeTownTax(gross) + " " + curr + ")"
                    + (duty > 0 ? ("  •  Customs: +" + duty + " " + curr) : "");
            g.drawString(font, font.plainSubstrByWidth(taxInfo, infoW - 12), infoX + 6, infoY + 58, MUTED, false);
        } else if (!view.statusReason().isEmpty()) {
            g.drawString(font, font.plainSubstrByWidth(view.statusReason(), infoW - 12), infoX + 6, infoY + 58, RED, false);
        }

        // Package selector readout in center
        int qtyY = top + 140;
        int cx = left + panelW / 2;
        g.fill(cx - 76, qtyY, cx + 40, qtyY + 16, BG_CARD);
        g.renderOutline(cx - 76, qtyY, 116, 16, BORDER);
        int totalItems = packages * view.bulkSize();
        g.drawCenteredString(font, packages + " pkg (" + totalItems + "x)", cx - 18, qtyY + 4, CREAM);

        // Total summary banner before [BUY]/[SELL]
        int sumY = top + 162;
        g.fill(infoX, sumY, infoX + infoW, sumY + 20, 0xFF212B2D);
        g.renderOutline(infoX, sumY, infoW, 20, GOLD);
        long metric = computeExpectedMetric();
        String totalTxt = (view.mode() == ShopMode.SELL ? "Total Cost: " : "Total Payout: ")
                + metric + " " + curr + "  for  " + totalItems + " × " + view.product().getHoverName().getString();
        g.drawCenteredString(font, font.plainSubstrByWidth(totalTxt, infoW - 8), left + panelW / 2, sumY + 6, GOLD);

        // Feedback banner
        if (feedback != null && !feedback.getString().isEmpty()) {
            g.drawCenteredString(font, font.plainSubstrByWidth(feedback.getString(), panelW - 16),
                    left + panelW / 2, top + 187, ok ? GREEN : RED);
        } else if (!view.statusReason().isEmpty() && (view.townTaxPct() > 0 || duty > 0)) {
            g.drawCenteredString(font, font.plainSubstrByWidth(view.statusReason(), panelW - 16),
                    left + panelW / 2, top + 187, RED);
        }

        super.render(g, mx, my, partialTick);

        // Hover tooltip on product icon (shows exact enchantments, durability, custom names, modded stats!)
        if (mx >= iconBoxX && mx < iconBoxX + 26 && my >= iconBoxY && my < iconBoxY + 26) {
            g.renderTooltip(font, view.product(), mx, my);
        }
    }

    private void drawRow(GuiGraphics g, int x, int y, int w, String label, String val, int valColor) {
        g.drawString(font, label, x, y, MUTED, false);
        String trimmed = font.plainSubstrByWidth(val, Math.max(40, w - font.width(label) - 8));
        g.drawString(font, trimmed, x + w - font.width(trimmed), y, valColor, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
