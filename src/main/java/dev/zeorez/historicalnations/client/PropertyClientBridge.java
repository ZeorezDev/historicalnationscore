package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.property.PropertyNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Client-only packet bridge for {@link PropertyNetwork} so server classes never load Minecraft client GUI types.
 */
public final class PropertyClientBridge {
    private static Screen pendingMarketReturn = null;
    private static Screen pendingPlotReturn = null;

    private PropertyClientBridge() {}

    public static void requestOpenMarket(
            PropertyNetwork.MarketTab tab,
            java.util.UUID townScopeId,
            java.util.UUID nationScopeId,
            Screen returnTo
    ) {
        pendingMarketReturn = returnTo;
        PropertyNetwork.sendMarketToServer(new PropertyNetwork.MarketRequest(
                tab == null ? PropertyNetwork.MarketTab.FOR_SALE : tab,
                "", "", "", "", 0L, true, townScopeId, nationScopeId, 0));
    }

    public static void requestOpenParcel(java.util.UUID parcelId, Screen returnTo) {
        pendingPlotReturn = returnTo;
        PropertyNetwork.sendPlotToServer(new PropertyNetwork.PlotRequest(
                PropertyNetwork.PlotOp.REFRESH, parcelId, false, "", "", "", 0));
    }

    public static void handlePlotSnapshot(PropertyNetwork.PlotSnapshot snap) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof PlotManagementScreen current && !snap.open()) {
            current.accept(snap.data(), snap.feedback(), snap.success());
            return;
        }
        Screen parent = pendingPlotReturn != null ? pendingPlotReturn : (mc.screen instanceof PlotManagementScreen ? null : mc.screen);
        pendingPlotReturn = null;
        PlotManagementScreen screen = new PlotManagementScreen(parent, snap.data());
        if (snap.feedback() != null && !snap.feedback().getString().isEmpty()) {
            screen.accept(snap.data(), snap.feedback(), snap.success());
        }
        mc.setScreen(screen);
    }

    public static void handleMarketSnapshot(PropertyNetwork.MarketSnapshot snap) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof PropertyMarketScreen current && !snap.open()) {
            current.accept(snap.data());
            return;
        }
        Screen parent = pendingMarketReturn != null ? pendingMarketReturn : (mc.screen instanceof PropertyMarketScreen ? null : mc.screen);
        pendingMarketReturn = null;
        mc.setScreen(new PropertyMarketScreen(parent, snap.data()));
    }
}
