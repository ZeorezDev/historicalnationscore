package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Persistent upper-right Hearts of Iron IV Date & Time HUD overlay.
 *
 * Uses ONLY authentic converted HOI4 textures via Hoi4Assets, never blocks gameplay input,
 * adapts cleanly to screen resolution / GUI scale, avoids status-effect icons, and does not
 * interfere with Towny action-bar / title notifications.
 */
@Mod.EventBusSubscriber(modid = HistoricalNations.ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class Hoi4DateHud {
    private Hoi4DateHud() {}

    @SubscribeEvent
    public static void onRenderOverlay(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay() != VanillaGuiOverlay.HOTBAR.type()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.options.renderDebug) return;
        ClientCalendarState state = ClientCalendarState.INSTANCE;
        if (!state.shouldRenderHud()) return;

        int screenW = event.getWindow().getGuiScaledWidth();
        int screenH = event.getWindow().getGuiScaledHeight();

        // Responsive scale: stays crisp at 1080p/1440p/4K and fits gracefully on compact windows
        double maxScaleForWidth = Math.max(0.55D, (screenW * 0.36D) / (double) Hoi4Assets.DATE_HUD_W);
        float scale = (float) Math.min(state.hudScale(), maxScaleForWidth);
        int drawW = Math.round(Hoi4Assets.DATE_HUD_W * scale);
        int drawH = Math.round(Hoi4Assets.DATE_HUD_H * scale);

        int marginRight = 6;
        int marginTop = 6;

        // Avoid overlapping Minecraft's top-right potion/status effect icons when active
        if (!mc.player.getActiveEffects().isEmpty()) {
            boolean hasHarmful = mc.player.getActiveEffects().stream()
                    .anyMatch(eff -> !eff.getEffect().isBeneficial());
            marginTop += hasHarmful ? 54 : 28;
        }

        int x = Math.max(4, screenW - drawW - marginRight + state.hudOffsetX());
        int y = Math.max(4, Math.min(screenH - drawH - 4, marginTop + state.hudOffsetY()));

        GuiGraphics gg = event.getGuiGraphics();
        Hoi4Assets.drawDateControlWidget(
                gg,
                mc.font,
                x,
                y,
                scale,
                state.formattedHoi4Date(),
                state.speed(),
                state.isPaused(),
                System.currentTimeMillis()
        );

        // Optional non-blocking World News toast right beneath the date bar
        ClientCalendarState.MajorNewsItem toast = state.activeToast();
        if (toast != null && mc.screen == null) {
            int toastW = Math.min(Math.max(drawW, 180), screenW - 12);
            int toastH = 34;
            int tx = screenW - toastW - marginRight;
            int ty = y + drawH + 5;
            if (ty + toastH < screenH - 40) {
                gg.fill(tx, ty, tx + toastW, ty + toastH, 0xCC1A1D1B);
                gg.renderOutline(tx, ty, toastW, toastH, 0xFFD0B272);
                String hdr = "WORLD NEWS · " + HistoricalCalendar.formatShortDate(toast.historicalEpochSeconds());
                gg.drawString(mc.font, mc.font.plainSubstrByWidth(hdr, toastW - 10), tx + 5, ty + 4, 0xFFD9BC78, true);
                gg.drawString(mc.font, mc.font.plainSubstrByWidth(toast.title(), toastW - 10), tx + 5, ty + 14, 0xFFF2ECE0, true);
                gg.drawString(mc.font, mc.font.plainSubstrByWidth("[N] Read Newspaper", toastW - 10), tx + 5, ty + 24, 0xFFAAB8A0, false);
            }
        }
    }
}
