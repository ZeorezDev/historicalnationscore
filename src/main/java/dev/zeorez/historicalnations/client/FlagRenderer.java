package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.party.FlagPackets.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid=HistoricalNations.ID,value=Dist.CLIENT)
public final class FlagRenderer {
    private static final Map<UUID,String> towns=new HashMap<>(), nations=new HashMap<>();
    private static Entry entry;
    private static int start;
    static void update(boolean national, UUID id, String hash) {
        var map=national?nations:towns;
        if (hash.isEmpty()) map.remove(id); else map.put(id,hash);
    }
    static void clear() { towns.clear(); nations.clear(); entry=null; }
    static void enter(Entry message) {
        entry=message.town()==null?null:message;
        start=Minecraft.getInstance().gui.getGuiTicks();
    }
    public static String hash(boolean national,UUID id) { return (national?nations:towns).get(id); }
    static boolean draw(GuiGraphics g, boolean national, UUID id, int x,int y,int w,int h) {
        return ClientPartyLogoCache.INSTANCE.drawFitted(g,hash(national,id),x,y,w,h);
    }
    @SubscribeEvent public static void overlay(RenderGuiOverlayEvent.Post e) {
        if (entry==null || e.getOverlay()!=VanillaGuiOverlay.TITLE_TEXT.type()) return;
        var mc=Minecraft.getInstance();
        float ticks=mc.gui.getGuiTicks()-start+e.getPartialTick();
        int end=entry.fadeIn()+entry.stay()+entry.fadeOut();
        if (ticks>=end) { entry=null; return; }
        if (mc.options.hideGui) return;
        float alpha=Math.min(1,Math.min((ticks+1)/Math.max(1,entry.fadeIn()),(end-ticks)/Math.max(1,entry.fadeOut())));
        int center=e.getWindow().getGuiScaledWidth()/2, y=e.getWindow().getGuiScaledHeight()/2-54;
        boolean both=hash(false,entry.town())!=null && hash(true,entry.nation())!=null;
        var g=e.getGuiGraphics();
        g.setColor(1,1,1,alpha);
        draw(g,false,entry.town(),center-(both?42:20),y,40,18);
        draw(g,true,entry.nation(),center+(both?2:-20),y,40,18);
        g.setColor(1,1,1,1);
    }
}