package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.rtp.Continent;
import dev.zeorez.historicalnations.rtp.RtpNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.stream.IntStream;

public final class ContinentScreen extends Screen {
    private static final int GOLD=0xffe5c579, IVORY=0xffede6d5, BRASS=0xff88754c;
    private static final int[][] CENTRES={{17,54},{94,47},{18,6},{-105,50},{-59,-16},{137,-25},{14,-78}};
    private static final ResourceLocation[] MAP=IntStream.range(0,8).mapToObj(n->
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID,"textures/gui/rtp/atlas_"+n+".png"))
            .toArray(ResourceLocation[]::new);
    private final boolean first;
    private final long ready;
    private final Screen parent;
    private final Button[] labels=new Button[7];
    private Continent selected,hover;
    private Button confirm;
    private int x,y,w,h;

    private static Component tr(String key,Object... args) { return Component.translatable("hn.rtp."+key,args); }
    public static void request() {
        var mc=Minecraft.getInstance();
        if(mc.getConnection()!=null && RtpNetwork.available(mc.getConnection().getConnection())) RtpNetwork.request(null);
        else if(mc.player!=null) mc.player.displayClientMessage(tr("auth"),true);
    }
    public static void open(RtpNetwork.Open packet) {
        var mc=Minecraft.getInstance();
        if(mc.player==null || !mc.player.isAlive() || mc.screen instanceof ContinentScreen) return;
        if(packet.first() && mc.screen!=null && !(mc.screen instanceof PoliticalScreen)) return;
        mc.setScreen(new ContinentScreen(packet,mc.screen));
    }
    private ContinentScreen(RtpNetwork.Open packet,Screen parent) {
        super(tr("title"));
        first=packet.first();
        ready=System.currentTimeMillis()+1000L*packet.cooldown();
        this.parent=parent;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    private int seconds() { return (int)Math.max(0,(ready-System.currentTimeMillis()+999)/1000); }
    private void submit() {
        if(selected==null || seconds()>0) return;
        RtpNetwork.request(selected);
        minecraft.setScreen(null);
    }
    @Override protected void init() {
        h=Math.min(360,Math.min((width-22)/2,height-86));
        w=2*h; x=(width-w)/2; y=(height-h)/2-2;
        for(var c:Continent.values()) {
            int n=c.ordinal();
            int cx=x+(CENTRES[n][0]+180)*w/360,cy=y+(90-CENTRES[n][1])*h/180;
            var text=tr("c"+n);
            int size=font.width(text)+10;
            labels[n]=addRenderableWidget(new Plate(cx-size/2,cy-7,size,14,text,c,()->selected=c));
        }
        confirm=addRenderableWidget(new Plate(x+w-92,y+h+16,92,18,tr("go"),null,this::submit));
        confirm.active=false;
        addRenderableWidget(new Plate(x,y+h+16,49,18,tr("back"),null,this::onClose));
    }

    private class Plate extends Button {
        final Continent region;
        Plate(int x,int y,int w,int h,Component label,Continent region,Runnable click) {
            super(x,y,w,h,label,b->click.run(),DEFAULT_NARRATION);
            this.region=region;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta) {
            int a=getX(),b=getY();
            boolean chosen=region!=null && selected==region;
            boolean hot=active && (isHovered() || isFocused() && minecraft.getLastInputType().isKeyboard()
                    || region!=null && hover==region);
            g.fill(a,b,a+width,b+height,chosen || hot?GOLD:active?BRASS:0xff495352);
            g.fillGradient(a+1,b+1,a+width-1,b+height-1,chosen?0xff687549:hot?0xff495952:0xf52e393c,0xf51a2326);
            g.drawCenteredString(font,getMessage(),a+width/2,b+(height-8)/2,!active?0xff899493:chosen || hot?GOLD:IVORY);
        }
    }

    private Continent hit(double mx,double my) {
        if(mx<x || my<y || mx>=x+w || my>=y+h) return null;
        for(var c:Continent.values()) if(labels[c.ordinal()].isMouseOver(mx,my)) return c;
        // The artwork samples the centre of each 4x4 mask cell. Hit-test the same texel
        // so a river narrower than a displayed pixel cannot leave a dead spot on land.
        int u=(int)((mx-x)*1152/w),v=(int)((my-y)*576/h);
        return Continent.at((u+.5)*360/1152-180,90-(v+.5)*180/576);
    }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        if(super.mouseClicked(mx,my,button)) return true;
        Continent c=hit(mx,my);
        if(button!=0 || c==null) return false;
        selected=c;
        return true;
    }
    private void layer(GuiGraphics g,int id) {
        g.blit(MAP[id],x,y,w,h,0,0,1152,576,1152,576);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        renderBackground(g);
        int top=y-36, bottom=y+h+39;
        g.fill(x-8,top-2,x+w+8,bottom+2,0xff12191c);
        g.fill(x-7,top-1,x+w+7,bottom+1,BRASS);
        g.fillGradient(x-6,top,x+w+6,bottom,0xff3b4645,0xff1d272b);
        g.fill(x,top+17,x+w,top+18,BRASS);
        g.drawCenteredString(font,title,width/2,top+5,GOLD);
        g.drawCenteredString(font,tr(first?"first":"manual"),width/2,top+22,IVORY);
        hover=hit(mx,my);
        g.fill(x-1,y-1,x+w+1,y+h+1,BRASS);
        layer(g,0);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if(selected!=null) layer(g,selected.ordinal()+1);
        if(hover!=null && hover!=selected) layer(g,hover.ordinal()+1);
        RenderSystem.disableBlend();
        int remain=seconds();
        confirm.active=selected!=null && remain==0;
        Component hint=remain>0?tr("cooldown",remain):selected==null?tr("pick"):tr("chosen",tr("c"+selected.ordinal()));
        g.drawCenteredString(font,hint,width/2,y+h+4,GOLD);
        super.render(g,mx,my,tick);
    }
}
