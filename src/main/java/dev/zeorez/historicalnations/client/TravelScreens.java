package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.gui.TravelNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

public final class TravelScreens {
    public static void confirm(TravelNetwork.Prompt p) {
        var mc=Minecraft.getInstance();
        var parent=mc.screen;
        mc.setScreen(new ConfirmScreen(ok->{
            mc.setScreen(ok?null:parent);
            if(ok && mc.player!=null) mc.player.connection.sendCommand((p.national()?"nation":"town")+" spawn confirm "+p.token());
        },Component.literal("International Travel"),Component.literal(p.detail()),Component.literal("Confirm travel"),Component.translatable("gui.cancel")));
    }
    public static void status(TravelNetwork.Status s) {
        if(Minecraft.getInstance().screen instanceof PoliticalMapScreen map) map.travelStatus=s;
    }
}
