package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.HistoricalNations;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.List;

/**
 * Compact manpower indicator placed directly left of the historical date bar, using the original
 * topbar manpower icon. A tooltip with the full breakdown appears when the cursor rests on it while
 * chat (or any screen without its own HUD) is open.
 */
@Mod.EventBusSubscriber(modid = HistoricalNations.ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ManpowerHud {
    private ManpowerHud() {}
    private static int bx = -1, by, bw, bh;

    static String compact(int n) {
        if (n >= 1_000_000) return String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0);
        if (n >= 10_000) return String.format(java.util.Locale.ROOT, "%.1fK", n / 1_000.0);
        return Integer.toString(n);
    }

    @SubscribeEvent
    public static void render(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay() != VanillaGuiOverlay.HOTBAR.type()) return;
        var mc = Minecraft.getInstance();
        bx = -1;
        if (mc.player == null || mc.options.hideGui || mc.options.renderDebug || !ClientMilitaryState.visible()) return;
        int sw = event.getWindow().getGuiScaledWidth();
        var cal = ClientCalendarState.INSTANCE;
        int top = 6;
        if (!mc.player.getActiveEffects().isEmpty())
            top += mc.player.getActiveEffects().stream().anyMatch(e -> !e.getEffect().isBeneficial()) ? 54 : 28;
        int right = sw - 6;
        float scale = 1f;
        if (cal.shouldRenderHud()) {
            double maxScale = Math.max(0.55D, (sw * 0.36D) / (double) Hoi4Assets.DATE_HUD_W);
            scale = (float) Math.min(cal.hudScale(), maxScale);
            int dateW = Math.round(Hoi4Assets.DATE_HUD_W * scale);
            int dateX = Math.max(4, sw - dateW - 6 + cal.hudOffsetX());
            right = dateX - 4;
            top = Math.max(4, top + cal.hudOffsetY());
        }
        String text = compact(ClientMilitaryState.available());
        int icon = Math.max(12, Math.round(18 * Math.min(1f, scale)));
        int w = icon + 6 + mc.font.width(text) + 6;
        int h = Math.max(icon + 4, 16);
        int x = right - w;
        if (x < 4) return;   // never overlap the date bar on very narrow windows
        var gg = event.getGuiGraphics();
        gg.fill(x, top, x + w, top + h, 0xC0141410);
        gg.renderOutline(x, top, w, h, 0xFF8C7A4E);
        RenderSystem.enableBlend();
        if (ClientMilitaryState.originalIcons()) gg.blit(Hoi4Assets.MANPOWER_ICON, x + 3, top + (h - icon) / 2, icon, icon, 0, 0, 27, 27, 27, 27);
        else gg.fill(x + 3, top + (h - icon) / 2, x + 3 + icon, top + (h + icon) / 2, 0xFF6E7F4A);
        RenderSystem.disableBlend();
        int color = ClientMilitaryState.available() > 0 ? 0xFFE8DDB5 : 0xFFE06A5A;
        gg.drawString(mc.font, text, x + icon + 6, top + (h - 8) / 2, color, true);
        bx = x; by = top; bw = w; bh = h;
    }

    @SubscribeEvent
    public static void tooltip(ScreenEvent.Render.Post event) {
        if (bx < 0 || !(event.getScreen() instanceof ChatScreen)) return;
        int mx = event.getMouseX(), my = event.getMouseY();
        if (mx < bx || mx >= bx + bw || my < by || my >= by + bh) return;
        var law = ClientMilitaryState.law();
        List<Component> lines = List.of(
                Component.translatable("hn.military.manpower").withStyle(net.minecraft.ChatFormatting.GOLD),
                Component.translatable("hn.military.hud.available", ClientMilitaryState.available()),
                Component.translatable("hn.military.hud.adults", ClientMilitaryState.adults()),
                Component.translatable("hn.military.hud.soldiers", ClientMilitaryState.soldiers()),
                Component.translatable("hn.military.hud.quota", ClientMilitaryState.quota()),
                Component.translatable("hn.military.hud.law", law.isEmpty() ? Component.literal("-")
                        : Component.translatable("hn.military.law." + law.toLowerCase(java.util.Locale.ROOT))),
                Component.translatable("hn.military.hud.open").withStyle(net.minecraft.ChatFormatting.GRAY));
        event.getGuiGraphics().renderComponentTooltip(Minecraft.getInstance().font, lines, mx, my);
    }

    @SubscribeEvent
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (bx < 0 || event.getButton() != 0 || !(event.getScreen() instanceof ChatScreen)) return;
        double mx = event.getMouseX(), my = event.getMouseY();
        if (mx < bx || mx >= bx + bw || my < by || my >= by + bh) return;
        event.setCanceled(true);
        MilitaryScreen.open(dev.zeorez.historicalnations.military.MilitaryNetwork.Tab.OVERVIEW);
    }
}
