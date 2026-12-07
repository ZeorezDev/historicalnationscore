package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.chronicle.ChronicleNetwork;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Authentic Hearts of Iron IV World News Major Event Window (interface/eventwindow.gui EventWindow_News).
 * Renders original event_news_bg.png, category-matched HOI4 photo with aged newsprint overlay,
 * headline, wrapped historical report, and original event_option_entry.png dismiss button.
 */
public final class Hoi4EventScreen extends Screen {
    private static final int NATIVE_W = 528;
    private static final int NATIVE_H = 595;

    private final ClientCalendarState.MajorNewsItem news;
    private int panelX, panelY, panelW, panelH;
    private int optX, optY, optW, optH;
    private int minX, minY, minSize;
    private float scale = 1.0F;

    public Hoi4EventScreen(ClientCalendarState.MajorNewsItem news) {
        super(Component.literal(news != null ? news.title() : "World News"));
        this.news = news;
    }

    @Override
    protected void init() {
        float maxH = Math.max(180.0F, this.height - 20.0F);
        float maxW = Math.max(160.0F, this.width - 20.0F);
        this.scale = Math.min(1.0F, Math.min(maxW / (float) NATIVE_W, maxH / (float) NATIVE_H));
        this.panelW = Math.round(NATIVE_W * scale);
        this.panelH = Math.round(NATIVE_H * scale);
        this.panelX = (this.width - panelW) / 2;
        this.panelY = (this.height - panelH) / 2;

        this.optW = Math.round(352 * scale);
        this.optH = Math.max(18, Math.round(40 * scale));
        this.optX = panelX + (panelW - optW) / 2;
        this.optY = panelY + Math.round(518 * scale);

        this.minSize = Math.max(14, Math.round(28 * scale));
        this.minX = panelX + panelW - minSize - Math.round(28 * scale);
        this.minY = panelY + Math.round(26 * scale);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gg);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        // 1. Folded HOI4 World News newspaper background (528 x 595)
        gg.blit(Hoi4Assets.EVENT_NEWS_BG, panelX, panelY, panelW, panelH, 0, 0, NATIVE_W, NATIVE_H, NATIVE_W, NATIVE_H);

        // 2. Authentic HOI4 news photograph at exact relative frame (59, 91, 397 x 153)
        int picX = panelX + Math.round(59 * scale);
        int picY = panelY + Math.round(91 * scale);
        int picW = Math.round(397 * scale);
        int picH = Math.round(153 * scale);
        ResourceLocation pic = Hoi4Assets.newsPictureFor(news.category(), news.title());
        gg.blit(pic, picX, picY, picW, picH, 0, 0, 397, 153, 397, 153);

        // 3. Aged newsprint picture overlay (399 x 155)
        gg.blit(Hoi4Assets.EVENT_NEWS_PIC_OVERLAY, picX - 1, picY - 1, picW + 2, picH + 2, 0, 0, 399, 155, 399, 155);

        // 4. Minimize / close corner button
        boolean hoverMin = mouseX >= minX && mouseX <= minX + minSize && mouseY >= minY && mouseY <= minY + minSize;
        if (hoverMin) RenderSystem.setShaderColor(1.15F, 1.12F, 1.05F, 1.0F);
        gg.blit(Hoi4Assets.EVENT_MINIMIZE, minX, minY, minSize, minSize, 0, 0, 32, 33, 32, 33);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        // 5. Option dismiss button (event_option_entry.png 352 x 48)
        boolean hoverOpt = mouseX >= optX && mouseX <= optX + optW && mouseY >= optY && mouseY <= optY + optH;
        if (hoverOpt) RenderSystem.setShaderColor(1.15F, 1.12F, 1.05F, 1.0F);
        gg.blit(Hoi4Assets.EVENT_OPTION_ENTRY, optX, optY, optW, optH, 0, 0, 352, 48, 352, 48);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();

        // 6. Newspaper date, headline & wrapped description on aged newsprint
        int textLeft = panelX + Math.round(52 * scale);
        int textWidth = Math.max(80, panelW - Math.round(112 * scale));

        String dateStr = HistoricalCalendar.formatFullDate(news.historicalEpochSeconds());
        int dateY = panelY + Math.round(252 * scale);
        gg.drawCenteredString(this.font, dateStr, panelX + panelW / 2, dateY, 0xFF3A3024);

        int titleY = dateY + 12;
        List<FormattedCharSequence> titleLines = this.font.split(Component.literal(news.title()), textWidth);
        int curY = titleY;
        for (int i = 0; i < Math.min(2, titleLines.size()); i++) {
            gg.drawString(this.font, titleLines.get(i), textLeft, curY, 0xFF1A1510, false);
            curY += 11;
        }
        curY += 4;
        gg.fill(textLeft, curY, textLeft + textWidth, curY + 1, 0x8842372A);
        curY += 6;

        List<FormattedCharSequence> bodyLines = this.font.split(Component.literal(news.description()), textWidth);
        int maxBodyY = optY - 10;
        for (FormattedCharSequence line : bodyLines) {
            if (curY + 10 > maxBodyY) break;
            gg.drawString(this.font, line, textLeft, curY, 0xFF231E18, false);
            curY += 10;
        }

        // Option button label
        Component btnTxt = Component.translatable("hn.chronicle.news_acknowledge");
        gg.drawCenteredString(this.font, btnTxt, optX + optW / 2, optY + (optH - 8) / 2, 0xFFEFE6D2);

        super.render(gg, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (mouseX >= optX && mouseX <= optX + optW && mouseY >= optY && mouseY <= optY + optH) {
                ClientCalendarState.INSTANCE.dismissToast();
                this.onClose();
                return true;
            }
            if (mouseX >= minX && mouseX <= minX + minSize && mouseY >= minY && mouseY <= minY + minSize) {
                ClientCalendarState.INSTANCE.dismissToast();
                this.onClose();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false; // NEVER pauses server or multiplayer clock
    }
}
