package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Shared client GUI renderer for custom uploaded political party logos, fallback ideology/emblem badges,
 * checkerboard alpha backdrops, and separate 9-icon ideology emblems.
 *
 * Never stretches aspect ratios and never tints/recolors uploaded player artwork with the party color.
 */
public final class PartyLogoRenderer {
    public static final ResourceLocation IDEOLOGY_ATLAS =
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "textures/gui/ideologies.png");
    public static final int IDEOLOGY_ICON_SIZE = 32;
    public static final int IDEOLOGY_ATLAS_WIDTH = 32 * 9;

    private PartyLogoRenderer() {}

    /** Renders a checkerboard transparency background inside [x..x+w, y..y+h]. */
    public static void drawCheckerboard(GuiGraphics gg, int x, int y, int w, int h, int tileSize) {
        int step = Math.max(2, tileSize);
        for (int yy = 0; yy < h; yy += step) {
            int dh = Math.min(step, h - yy);
            int rowIdx = yy / step;
            for (int xx = 0; xx < w; xx += step) {
                int dw = Math.min(step, w - xx);
                int colIdx = xx / step;
                int c = ((rowIdx + colIdx) & 1) == 0 ? 0xFF2C3135 : 0xFF1F2326;
                gg.fill(x + xx, y + yy, x + xx + dw, y + yy + dh, c);
            }
        }
    }

    /** Renders the standalone 32x32 historical ideology icon scaled cleanly to {@code size x size}. */
    public static void drawIdeologyIcon(GuiGraphics gg, String ideologyName, int x, int y, int size) {
        PartyColorUtil.IdeologyVisual vis = PartyColorUtil.visualFor(ideologyName);
        int u = vis.atlasIndex() * IDEOLOGY_ICON_SIZE;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        gg.blit(IDEOLOGY_ATLAS, x, y, size, size, u, 0, IDEOLOGY_ICON_SIZE, IDEOLOGY_ICON_SIZE, IDEOLOGY_ATLAS_WIDTH, IDEOLOGY_ICON_SIZE);
        RenderSystem.disableBlend();
    }

    /**
     * Renders a party's custom uploaded logo at {@code (x, y)} in a {@code size x size} square,
     * preserving 100% of its original colors and alpha transparency.
     * If {@code overrideTexture} is non-null (e.g. local live preview), uses it directly;
     * otherwise looks up/requests {@code logoHash} via {@link ClientPartyLogoCache}.
     * Falls back cleanly to the party's ideology/abbreviation badge when no custom logo is set.
     */
    public static boolean drawPartyLogoOrFallback(
            GuiGraphics gg,
            Font font,
            ResourceLocation overrideTexture,
            String partyId,
            String logoHash,
            String ideologyName,
            String partyAbbr,
            String colorHex,
            int x,
            int y,
            int size,
            boolean customLogosAllowed
    ) {
        ResourceLocation tex = overrideTexture;
        if (tex == null && customLogosAllowed) {
            String resolvedHash = ClientPartyLogoCache.INSTANCE.resolveCurrentLogoHash(partyId, logoHash);
            if (resolvedHash != null && !resolvedHash.isEmpty()) {
                tex = ClientPartyLogoCache.INSTANCE.getOrRequestTexture(resolvedHash);
            }
        }

        if (tex != null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            gg.blit(tex, x, y, size, size, 0.0F, 0.0F, 256, 256, 256, 256);
            RenderSystem.disableBlend();
            return true;
        }

        // Clean fallback when party has no custom uploaded logo (or while downloading)
        String resolvedColor = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(partyId, colorHex);
        int rgb = PartyColorUtil.parseRgb(resolvedColor, PartyColorUtil.DEFAULT_PARTY_RGB);
        if (ideologyName != null && !ideologyName.isBlank()) {
            drawIdeologyIcon(gg, ideologyName, x, y, size);
            // Subtle bottom accent bar in the party's custom HEX color
            int barH = Math.max(2, size / 8);
            gg.fill(x + 1, y + size - barH, x + size - 1, y + size, 0xFF000000 | rgb);
        } else {
            gg.fill(x, y, x + size, y + size, 0xFF000000 | rgb);
            gg.renderOutline(x, y, size, size, PartyColorUtil.contrastOutlineArgb(rgb, true));
            if (font != null && size >= 12) {
                String lbl = (partyAbbr == null || partyAbbr.isBlank()) ? "P" : partyAbbr.substring(0, Math.min(2, partyAbbr.length()));
                int textCol = PartyColorUtil.readableTextOn(rgb);
                gg.drawCenteredString(font, lbl, x + size / 2, y + (size - 8) / 2, textCol);
            }
        }
        return false;
    }

    /** Renders a contrast-safe party color swatch with crisp outline. */
    public static void drawColorSwatch(GuiGraphics gg, String colorHex, int x, int y, int w, int h, boolean onDarkSurface) {
        int rgb = PartyColorUtil.parseRgb(colorHex, PartyColorUtil.DEFAULT_PARTY_RGB);
        gg.fill(x, y, x + w, y + h, 0xFF000000 | rgb);
        gg.renderOutline(x, y, w, h, PartyColorUtil.contrastOutlineArgb(rgb, onDarkSurface));
    }
}
