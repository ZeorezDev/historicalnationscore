package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.ideology.IdeologyNetwork;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * Client-only router connecting {@link IdeologyNetwork} packets to {@link PoliticalOverviewScreen}
 * and {@link IdeologySelectionScreen}, and synchronizing the neutral icon pack setting.
 */
public final class IdeologyClientBridge {
    private IdeologyClientBridge() {}

    public static void receive(
            ScreenMode mode,
            CompoundTag data,
            Component feedback,
            boolean success,
            boolean open
    ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;

        IdeologyIcons.setUseNeutralPack(data != null && data.getBoolean("useNeutralIcons"));
        Screen current = mc.screen;

        if (mode == ScreenMode.IDEOLOGY_SELECTOR) {
            if (current instanceof IdeologySelectionScreen sel) {
                sel.accept(data, feedback, success);
            } else {
                mc.setScreen(new IdeologySelectionScreen(current, data));
            }
            return;
        }

        PoliticalOverviewScreen.Tab targetTab = switch (mode) {
            case POLICIES -> PoliticalOverviewScreen.Tab.POLICIES;
            case AGRICULTURE -> PoliticalOverviewScreen.Tab.AGRICULTURE;
            case HISTORY -> PoliticalOverviewScreen.Tab.HISTORY;
            case ADMIN -> PoliticalOverviewScreen.Tab.ADMIN;
            default -> PoliticalOverviewScreen.Tab.OVERVIEW;
        };

        if (current instanceof PoliticalOverviewScreen ov) {
            ov.accept(data, feedback, success, open ? targetTab : null);
        } else if (current instanceof IdeologySelectionScreen sel && !open) {
            // Returning to Political Overview after configuring or initiating reform
            Screen grandParent = sel.parentScreen() instanceof PoliticalOverviewScreen prevOv
                    ? prevOv : sel.parentScreen();
            if (grandParent instanceof PoliticalOverviewScreen prevOv) {
                prevOv.accept(data, feedback, success, targetTab);
                mc.setScreen(prevOv);
            } else {
                PoliticalOverviewScreen opened = new PoliticalOverviewScreen(grandParent, data, targetTab);
                opened.accept(data, feedback, success, targetTab);
                mc.setScreen(opened);
            }
        } else {
            // Avoid stacking PoliticalOverviewScreen -> PoliticalScreen (Parties/Ballot) -> PoliticalOverviewScreen loops
            if (current instanceof PoliticalScreen ps && ps.returnScreen() instanceof PoliticalOverviewScreen prevOv) {
                prevOv.accept(data, feedback, success, targetTab);
                mc.setScreen(prevOv);
            } else {
                PoliticalOverviewScreen screen = new PoliticalOverviewScreen(current, data, targetTab);
                screen.accept(data, feedback, success, targetTab);
                mc.setScreen(screen);
            }
        }
    }
}
