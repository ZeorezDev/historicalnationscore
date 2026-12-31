package dev.zeorez.historicalnations.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * Client-only router connecting {@link dev.zeorez.historicalnations.agriculture.AgricultureNetwork}
 * packets to {@link FarmManagementScreen}.
 */
public final class AgricultureClientBridge {
    private AgricultureClientBridge() {}

    public static void receive(CompoundTag data, Component feedback, boolean success, boolean open) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;

        IdeologyIcons.setUseNeutralPack(data != null && data.getBoolean("useNeutralIcons"));
        Screen current = mc.screen;
        if (current instanceof FarmManagementScreen fms) {
            fms.accept(data, feedback, success);
        } else if (open) {
            FarmManagementScreen screen = new FarmManagementScreen(current, data);
            screen.accept(data, feedback, success);
            mc.setScreen(screen);
        }
    }
}
