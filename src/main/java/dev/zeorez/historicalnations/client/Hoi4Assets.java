package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Registry and faithful drawing helpers for the authentic converted Hearts of Iron IV
 * UI textures located in assets/historical_nations/textures/gui/hoi4/.
 */
public final class Hoi4Assets {
    private Hoi4Assets() {}

    private static ResourceLocation tex(String file) {
        return ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "textures/gui/hoi4/" + file);
    }

    // Topbar Date & Time Control (interface/topbar.gui time_control_window)
    public static final ResourceLocation DATE_PAUSE_BG = tex("date_pause_button_bg.png");        // 206 x 28
    public static final ResourceLocation DATE_PAUSE_ANIM = tex("date_pause_button.png");         // 412 x 28 (2 frames of 206 x 28)
    public static final ResourceLocation SPEED_STEP = tex("speed_step.png");                     // 84 x 10 (3 frames of 28 x 10)
    public static final ResourceLocation ZOOM_OUT = tex("zoom_out.png");                         // 27 x 27 (-)
    public static final ResourceLocation ZOOM_IN = tex("zoom_in.png");                           // 27 x 27 (+)
    public static final ResourceLocation TOPBAR_DATE_OVERLAY = tex("topbar_date_overlay.png");   // 366 x 93

    // World News Event Window (interface/eventwindow.gui EventWindow_News)
    public static final ResourceLocation EVENT_NEWS_BG = tex("event_news_bg.png");               // 528 x 595
    public static final ResourceLocation EVENT_NEWS_PIC_OVERLAY = tex("event_news_pic_overlay.png"); // 399 x 155
    public static final ResourceLocation EVENT_OPTION_ENTRY = tex("event_option_entry.png");     // 352 x 48
    public static final ResourceLocation EVENT_MINIMIZE = tex("event_button_minimize.png");      // 32 x 33

    public static final ResourceLocation NEWS_PIC_POLITICAL = tex("news_pic_political.png");     // 397 x 153
    public static final ResourceLocation NEWS_PIC_DIPLOMACY = tex("news_pic_diplomacy.png");     // 397 x 153
    public static final ResourceLocation NEWS_PIC_WAR = tex("news_pic_war.png");                 // 397 x 153
    public static final ResourceLocation NEWS_PIC_PEACE = tex("news_pic_peace.png");             // 397 x 153
    public static final ResourceLocation NEWS_PIC_INDUSTRY = tex("news_pic_industry.png");       // 397 x 153

    // Chronicle & Historical Map Panel Chrome (interface/core.gfx & general_stuff.gfx)
    public static final ResourceLocation TILED_BORDER = tex("tiled_window_1b_border.png");       // 190 x 190
    public static final ResourceLocation TILED_BG = tex("tiled_bg.png");                         // 192 x 192
    public static final ResourceLocation HEADER_BG = tex("header_bg.png");                       // 543 x 41
    public static final ResourceLocation CLOSE_BUTTON = tex("closebutton.png");                  // 32 x 33
    public static final ResourceLocation BUTTON_123 = tex("button_123x34.png");                  // 123 x 36
    public static final ResourceLocation BUTTON_261 = tex("button_261x34.png");                  // 261 x 34
    public static final ResourceLocation TAB_SMALL_116 = tex("tab_small_116.png");               // 232 x 36 (2 frames of 116 x 36)

    // HOI4 Icons
    public static final ResourceLocation ICON_WORLD_TENSION = tex("world_tension_icon.png");     // 29 x 25
    public static final ResourceLocation ICON_POL_POWER = tex("pol_power_icon.png");             // 27 x 27
    public static final ResourceLocation ICON_WAR_SUPPORT = tex("war_support_icon.png");         // 26 x 24
    public static final ResourceLocation ICON_STABILITY = tex("stability_icon.png");             // 27 x 24
    public static final ResourceLocation ICON_INDUSTRY = tex("industrial_capacity_icon.png");    // 70 x 29 (2 frames)

    // Native dimensions of the HOI4 Date HUD widget
    // Military Command (interface/ideas.gfx conscription ideas, topbar manpower icon, idea entry frame)
    public static final ResourceLocation MANPOWER_ICON = tex("manpower_icon.png");               // 27 x 27
    public static final ResourceLocation IDEA_ENTRY_BG = tex("idea_entry_bg.png");               // 337 x 75
    public static final ResourceLocation ARMY_EXPERIENCE = tex("army_experience.png");           // 14 x 14
    public static ResourceLocation lawIcon(String lawId) {                                        // 64 x 64
        return tex("law_" + lawId.toLowerCase(java.util.Locale.ROOT) + ".png");
    }

    public static final int DATE_HUD_W = 206;
    public static final int DATE_HUD_H = 38;

    public static ResourceLocation newsPictureFor(String category, String title) {
        String t = title == null ? "" : title.toLowerCase();
        if (t.contains("peace") || t.contains("treaty") || t.contains("barış")) return NEWS_PIC_PEACE;
        ChronicleModels.EventCategory cat = ChronicleModels.EventCategory.parse(category);
        return switch (cat) {
            case WAR -> NEWS_PIC_WAR;
            case DIPLOMACY -> NEWS_PIC_DIPLOMACY;
            case INDUSTRY -> NEWS_PIC_INDUSTRY;
            default -> NEWS_PIC_POLITICAL;
        };
    }

    public static ResourceLocation iconFor(String category) {
        ChronicleModels.EventCategory cat = ChronicleModels.EventCategory.parse(category);
        return switch (cat) {
            case WAR -> ICON_WAR_SUPPORT;
            case DIPLOMACY -> ICON_WORLD_TENSION;
            case INDUSTRY -> ICON_INDUSTRY;
            case ELECTION, LEGISLATION -> ICON_STABILITY;
            default -> ICON_POL_POWER;
        };
    }

    /**
     * Renders the exact Hearts of Iron IV Date & Speed HUD widget (interface/topbar.gui time_control_window).
     * Base coordinate footprint is 206 x 38 pixels, scaled smoothly by `scale`.
     */
    public static void drawDateControlWidget(
            GuiGraphics gg,
            Font font,
            int x,
            int y,
            float scale,
            String dateText,
            int speed,
            boolean paused,
            long nowMs
    ) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        var pose = gg.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0F);
        pose.scale(scale, scale, 1.0F);

        // 1. Main dark pill date bar with metallic border + green play arrow
        gg.blit(DATE_PAUSE_BG, 0, 0, 0, 0, 206, 28, 206, 28);

        // 2. When paused, overlay HOI4's animated red/dark pause border frame (2 frames of 206x28)
        if (paused) {
            int frame = ((nowMs / 550L) & 1L) == 0L ? 0 : 1;
            gg.blit(DATE_PAUSE_ANIM, 0, 0, frame * 206, 0, 206, 28, 412, 28);
        }

        // 3. Speed - and + brass circular buttons (exact topbar.gui positions: x=2, y=1 and x=177, y=1)
        gg.blit(ZOOM_OUT, 2, 1, 0, 0, 27, 27, 27, 27);
        gg.blit(ZOOM_IN, 177, 1, 0, 0, 27, 27, 27, 27);

        // 4. Five speed indicator bars (speed_step.png: 3 frames of 28x10, 25px stride at x=38+i*25, y=27)
        int clampedSpeed = Math.max(1, Math.min(5, speed));
        for (int i = 0; i < 5; i++) {
            int frame = (i < clampedSpeed) ? (paused ? 2 : 1) : 0;
            gg.blit(SPEED_STEP, 38 + i * 25, 27, frame * 28, 0, 28, 10, 84, 10);
        }

        // 5. Right-aligned HOI4 DateText ("12:00, 1 Jan, 1936") inside the dark readout bar (x=42..172)
        String txt = dateText == null ? "" : dateText;
        int availW = 130;
        int txtW = font.width(txt);
        int textColor = paused ? 0xFFF2C8C0 : 0xFFE8E2D0;
        if (txtW <= availW) {
            gg.drawString(font, txt, 172 - txtW, 10, textColor, true);
        } else {
            float ts = Math.max(0.65F, (float) availW / (float) txtW);
            pose.pushPose();
            pose.translate(172.0F - txtW * ts, 10.0F + (1.0F - ts) * 4.0F, 0.0F);
            pose.scale(ts, ts, 1.0F);
            gg.drawString(font, txt, 0, 0, textColor, true);
            pose.popPose();
        }

        pose.popPose();
        RenderSystem.disableBlend();
    }

    /** Draws a crisp 9-slice HOI4 metallic bordered panel with tiled dark background. */
    public static void drawTiledPanel(GuiGraphics gg, int x, int y, int w, int h) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        // Inner dark textured background tiled cleanly
        int innerX = x + 10;
        int innerY = y + 10;
        int innerW = Math.max(0, w - 20);
        int innerH = Math.max(0, h - 20);
        for (int ty = 0; ty < innerH; ty += 192) {
            int drawH = Math.min(192, innerH - ty);
            for (int tx = 0; tx < innerW; tx += 192) {
                int drawW = Math.min(192, innerW - tx);
                gg.blit(TILED_BG, innerX + tx, innerY + ty, 0, 0, drawW, drawH, 192, 192);
            }
        }

        // 9-slice metallic frame from tiled_window_1b_border.png (190 x 190, border = 24px)
        int b = Math.min(24, Math.min(w / 2, h / 2));
        int midW = Math.max(0, w - b * 2);
        int midH = Math.max(0, h - b * 2);
        int srcMid = 190 - 48;

        // Four corners
        gg.blit(TILED_BORDER, x, y, 0, 0, b, b, 190, 190);
        gg.blit(TILED_BORDER, x + w - b, y, 190 - b, 0, b, b, 190, 190);
        gg.blit(TILED_BORDER, x, y + h - b, 0, 190 - b, b, b, 190, 190);
        gg.blit(TILED_BORDER, x + w - b, y + h - b, 190 - b, 190 - b, b, b, 190, 190);

        // Top & bottom tiled edges
        for (int tx = 0; tx < midW; tx += srcMid) {
            int seg = Math.min(srcMid, midW - tx);
            gg.blit(TILED_BORDER, x + b + tx, y, 24, 0, seg, b, 190, 190);
            gg.blit(TILED_BORDER, x + b + tx, y + h - b, 24, 190 - b, seg, b, 190, 190);
        }
        // Left & right tiled edges
        for (int ty = 0; ty < midH; ty += srcMid) {
            int seg = Math.min(srcMid, midH - ty);
            gg.blit(TILED_BORDER, x, y + b + ty, 0, 24, b, seg, 190, 190);
            gg.blit(TILED_BORDER, x + w - b, y + b + ty, 190 - b, 24, b, seg, 190, 190);
        }

        RenderSystem.disableBlend();
    }

    public static void drawHeaderBar(GuiGraphics gg, int x, int y, int w, int h) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        gg.blit(HEADER_BG, x, y, w, h, 0, 0, 543, 41, 543, 41);
        RenderSystem.disableBlend();
    }

    public static void drawButton(GuiGraphics gg, int x, int y, int w, int h, boolean hovered, boolean disabled) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if (disabled) {
            RenderSystem.setShaderColor(0.55F, 0.55F, 0.55F, 0.85F);
        } else if (hovered) {
            RenderSystem.setShaderColor(1.16F, 1.14F, 1.08F, 1.0F);
        } else {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        if (w >= 190) {
            gg.blit(BUTTON_261, x, y, w, h, 0, 0, 261, 34, 261, 34);
        } else {
            gg.blit(BUTTON_123, x, y, w, h, 0, 0, 123, 36, 123, 36);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    public static void drawTab(GuiGraphics gg, int x, int y, int w, int h, boolean active, boolean hovered) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if (!active && hovered) {
            RenderSystem.setShaderColor(1.12F, 1.10F, 1.04F, 1.0F);
        } else {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        int srcU = active ? 116 : 0;
        gg.blit(TAB_SMALL_116, x, y, w, h, srcU, 0, 116, 36, 232, 36);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    public static void drawCloseButton(GuiGraphics gg, int x, int y, int size, boolean hovered) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if (hovered) RenderSystem.setShaderColor(1.18F, 1.15F, 1.10F, 1.0F);
        gg.blit(CLOSE_BUTTON, x, y, size, size, 0, 0, 32, 33, 32, 33);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }
}
