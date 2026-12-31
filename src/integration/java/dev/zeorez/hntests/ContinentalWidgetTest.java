package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.ContinentScreen;
import dev.zeorez.historicalnations.rtp.Continent;
import dev.zeorez.historicalnations.rtp.RtpNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import static dev.zeorez.hntests.PrototypeServerTest.check;

@Mod.EventBusSubscriber(modid="hn_integration_tests",value=Dist.CLIENT)
public final class ContinentalWidgetTest {
    private static int step;
    private static Object field(ContinentScreen s,String name) throws Exception {
        var f=ContinentScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(s);
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) throws Exception {
        if(!Boolean.getBoolean("hn.test.rtpWidgets") || e.phase!=TickEvent.Phase.END) return;
        var mc=Minecraft.getInstance();
        if(mc.getOverlay()!=null) return;
        if(step==0 && mc.screen instanceof TitleScreen) {
            var ctor=ContinentScreen.class.getDeclaredConstructor(RtpNetwork.Open.class,Screen.class);
            ctor.setAccessible(true);
            var s=ctor.newInstance(new RtpNetwork.Open(true,0),null);
            for(int width:new int[]{320,426,640,960}) {
                s.init(mc,width,Math.max(240,width*9/16));
                check(s.children().size()==9,"all controls present");
                for(var child:s.children()) {
                    var b=(Button)child;
                    check(b.getX()>=0 && b.getY()>=0 && b.getX()+b.getWidth()<=s.width
                            && b.getY()+b.getHeight()<=s.height,"visible "+b.getMessage());
                }
            }
            mc.setScreen(s);
            check(s.getTitle().getString().equals("Hangi Kıtaya Gitmek İstersiniz?"),"Turkish title");
            int x=(int)field(s,"x"), y=(int)field(s,"y"), w=(int)field(s,"w"), h=(int)field(s,"h");
            int[][] coords={{-4,40},{78,21},{25,-20},{-110,62},{-65,-30},{118,-24},{95,-80}};
            for(var c:Continent.values()) {
                int[] pt=coords[c.ordinal()];
                double mx=x+(pt[0]+180)*w/360.0, my=y+(90-pt[1])*h/180.0;
                check(s.children().stream().noneMatch(b->b.isMouseOver(mx,my)),"click away from labels "+c);
                check(s.mouseClicked(mx,my,0) && field(s,"selected")==c,"direct map click "+c);
            }
            check(!s.mouseClicked(x+w*.1,y+h*.45,0),"Pacific is not selectable");
            ((Button)s.children().get(0)).onPress();
            step=1;
        } else if(step>0 && ++step==12) {
            Screenshot.grab(mc.gameDirectory,"Continental-RTP.png",mc.getMainRenderTarget(),msg->{});
        } else if(step==25) {
            System.out.println("HN INTEGRATION PASS rtpWidgets");
            mc.stop();
        }
    }
}
