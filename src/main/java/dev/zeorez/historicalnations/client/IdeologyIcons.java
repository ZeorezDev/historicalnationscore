package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.HistoricalNations;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.Locale;
import java.util.Set;

/**
 * High-resolution 128x128 Wikimedia Commons ideology medallion renderer supporting both
 * the Historical Pack and the server-configurable Neutral Icon Pack.
 */
public final class IdeologyIcons {
    private static final Set<String> BUNDLED_IDS = Set.of(
            "liberalism", "conservatism", "social_democracy", "socialism",
            "communism", "fascism", "monarchism", "nationalism", "agrarianism", "non_aligned"
    );

    private static volatile boolean clientUseNeutralPack = false;

    private IdeologyIcons() {}

    public static void setUseNeutralPack(boolean neutral) {
        clientUseNeutralPack = neutral;
    }

    public static boolean isUsingNeutralPack() {
        return clientUseNeutralPack;
    }

    public static ResourceLocation texture(String iconId, boolean neutralPack) {
        String norm = (iconId == null || iconId.isBlank()) ? "non_aligned" : iconId.trim().toLowerCase(Locale.ROOT);
        if (!BUNDLED_IDS.contains(norm)) norm = "non_aligned";
        String folder = neutralPack ? "neutral" : "historical";
        return ResourceLocation.fromNamespaceAndPath(
                HistoricalNations.ID,
                "textures/gui/ideology/" + folder + "/" + norm + ".png"
        );
    }

    public static void drawIcon(GuiGraphics gg, String iconId, boolean neutralPack, int x, int y, int size) {
        ResourceLocation loc = texture(iconId, neutralPack);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        gg.blit(loc, x, y, size, size, 0.0F, 0.0F, 128, 128, 128, 128);
        RenderSystem.disableBlend();
    }

    public static void drawIcon(GuiGraphics gg, String iconId, int x, int y, int size) {
        drawIcon(gg, iconId, clientUseNeutralPack, x, y, size);
    }
}
