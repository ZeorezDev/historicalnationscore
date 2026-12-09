package dev.zeorez.historicalnations.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minimal client-side extension hook allowing companion mods (such as Historical Waterworks)
 * to register an interactive layer mode in HNC's Political World Map without duplicating the map.
 */
public final class CustomMapLayerRegistry {
    public interface MapViewport {
        float worldToScreenX(double worldX);
        float worldToScreenY(double worldZ);
        double screenToWorldX(double screenX);
        double screenToWorldZ(double screenY);
        double pixelsPerBlock();
        int width();
        int height();
        int toolbarHeight();
        int bottomBarHeight();
        int minBlockX();
        int minBlockZ();
        int maxBlockX();
        int maxBlockZ();
    }

    public interface Layer {
        String id();
        Component buttonLabel();
        default boolean isAvailable() { return true; }
        default void onActivated(MapViewport viewport) {}
        default void onViewportTick(MapViewport viewport) {}
        void renderWorldOverlay(GuiGraphics g, MapViewport viewport, int mouseX, int mouseY);
        default void renderScreenChrome(GuiGraphics g, MapViewport viewport, int mouseX, int mouseY) {}
        default boolean mouseClicked(MapViewport viewport, double mouseX, double mouseY, int button) { return false; }
    }

    private static final List<Layer> LAYERS = new CopyOnWriteArrayList<>();

    private CustomMapLayerRegistry() {}

    public static void register(Layer layer) {
        if (layer != null) {
            LAYERS.removeIf(existing -> existing.id().equals(layer.id()));
            LAYERS.add(layer);
        }
    }

    public static List<Layer> layers() {
        return LAYERS;
    }
}
