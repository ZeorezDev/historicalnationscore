package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.zeorez.historicalnations.HistoricalNations;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;

/** Client wiring for Military Command: keybindings and hiding the disabled Recruits faction interface. */
public final class MilitaryClient {
    private MilitaryClient() {}

    public static final KeyMapping OPEN_MILITARY = new KeyMapping("key.historical_nations.open_military",
            KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), "key.categories.historical_nations");
    public static final KeyMapping TOGGLE_MANPOWER = new KeyMapping("key.historical_nations.toggle_manpower",
            KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), "key.categories.historical_nations");

    private static final String[] FACTION_SCREENS = {
            "com.talhanation.recruits.client.gui.faction.",
            "com.talhanation.recruits.client.gui.diplomacy.",
            "com.talhanation.recruits.client.gui.MessengerTreaty",
            "com.talhanation.recruits.client.gui.worldmap.claim.ClaimEditScreen"
    };
    private static final String FACTION_BUTTON_KEY = "gui.recruits.command.text.team";

    static boolean factionScreen(Object screen) {
        if (screen == null) return false;
        String name = screen.getClass().getName();
        for (var prefix : FACTION_SCREENS) if (name.startsWith(prefix)) return true;
        return false;
    }

    @Mod.EventBusSubscriber(modid = HistoricalNations.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_MILITARY);
            event.register(TOGGLE_MANPOWER);
        }
    }

    @Mod.EventBusSubscriber(modid = HistoricalNations.ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ForgeEvents {
        @SubscribeEvent
        public static void tick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            var mc = Minecraft.getInstance();
            while (OPEN_MILITARY.consumeClick()) if (mc.player != null && mc.screen == null) MilitaryScreen.open(dev.zeorez.historicalnations.military.MilitaryNetwork.Tab.OVERVIEW);
            while (TOGGLE_MANPOWER.consumeClick()) {
                if (!ClientMilitaryState.canToggle()) continue;
                ClientMilitaryState.togglePlayerVisibility();
                if (mc.player != null) mc.player.displayClientMessage(Component.translatable(
                        ClientMilitaryState.hiddenByPlayer() ? "hn.military.hud.hidden" : "hn.military.hud.shown"), true);
            }
        }

        /** Stored or forged openings of faction, diplomacy, treaty and claim screens are refused. */
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void opening(ScreenEvent.Opening event) {
            if (!ClientMilitaryState.factionsDisabled() || !factionScreen(event.getNewScreen())) return;
            event.setCanceled(true);
            var mc = Minecraft.getInstance();
            // Immersive Vehicles opens its panel with the same default key (U), so a driver did not ask for the faction screen.
            if (mc.player != null && !mc.player.isPassenger()) mc.player.displayClientMessage(Component.translatable("hn.military.factions_disabled"), false);
        }

        /** Removes the faction entry from the native command screen while keeping every other control. */
        @SubscribeEvent
        public static void init(ScreenEvent.Init.Post event) {
            if (!ClientMilitaryState.factionsDisabled() || !event.getScreen().getClass().getName().startsWith("com.talhanation.recruits.")) return;
            for (var listener : new ArrayList<>(event.getListenersList())) {
                if (listener instanceof AbstractWidget w && w.getMessage().getContents() instanceof TranslatableContents t
                        && FACTION_BUTTON_KEY.equals(t.getKey())) {
                    event.removeListener(listener);
                }
            }
        }

        @SubscribeEvent
        public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { ClientMilitaryState.reset(); }
    }
}
