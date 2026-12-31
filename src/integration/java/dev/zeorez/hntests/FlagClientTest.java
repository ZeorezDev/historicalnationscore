package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.*;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.awt.Color;
import java.nio.file.*;
import java.util.*;

@Mod.EventBusSubscriber(modid="hn_integration_tests",value=Dist.CLIENT)
public final class FlagClientTest {
    private static final String ROOT=System.getProperty("hn.test.flags");
    private static final boolean LOCAL=Boolean.getBoolean("hn.test.flagLocal");
    private static int step, poll, round;
    private static UUID town,nation;
    private static String first;
    private static Path file(String name) { return Path.of(ROOT,name); }
    private static void click(Minecraft mc,String key) {
        var label=Component.translatable("hn.flag."+key).getString();
        var button=mc.screen.children().stream().filter(b->b instanceof Button btn && btn.getMessage().getString().equals(label))
                .map(Button.class::cast).findFirst().orElseThrow();
        if (!button.active || button.getX()<0 || button.getY()+button.getHeight()>mc.screen.height)
            throw new AssertionError("Unreachable "+key);
        button.onPress();
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) throws Exception {
        if(ROOT==null || e.phase!=TickEvent.Phase.END || ++poll%10!=0) return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.getConnection()==null) return;
        if(town==null) {
            String[] ids=Files.readString(file("owners.txt")).split(" ");
            town=UUID.fromString(ids[0]); nation=UUID.fromString(ids[1]);
        }
        if (LOCAL && System.getProperty("hn.test.client").equals("HnNetB")) {
            if(step==0) { PoliticalScreen.openDossier(View.NATION,nation,null); step++; }
            String hash=FlagRenderer.hash(true,nation);
            if(hash==null || !ClientPartyLogoCache.INSTANCE.hasCachedTexture(hash)) return;
            if (FlagRenderer.hash(false,town)!=null) throw new AssertionError("removed flag reappeared");
            Files.writeString(file("viewer-pass"),"PASS");
            mc.stop();
            return;
        }
        if (LOCAL && step==5 && mc.screen instanceof PoliticalScreen) verifyLocal(mc);
        if(System.getProperty("hn.test.client").equals("HnNetA")) author(mc); else observer(mc);
    }
    private static void verifyLocal(Minecraft mc) throws Exception {
        String hash=FlagRenderer.hash(round==2,round==2?nation:town);
        if(round<3) {
            if(hash==null || (round==1 && hash.equals(first))) throw new AssertionError("missing flag update");
            if(round==0) first=hash;
            if(ClientPartyLogoCache.INSTANCE.getOrRequestTexture(hash)==null) return;
        } else if(hash!=null || FlagRenderer.hash(true,nation)==null) throw new AssertionError("flag removal scope");
        Files.writeString(file("seen"+round),"PASS");
    }
    private static void author(Minecraft mc) throws Exception {
        boolean national=round==2;
        switch(step) {
            case 0 -> {
                if(!LOCAL && !Files.exists(file("watching"))) return;
                PoliticalScreen.openDossier(national?View.NATION_OFFICE:View.TOWN_OFFICE,national?nation:town,null);
                step++;
            }
            case 1 -> {
                if(!(mc.screen instanceof PoliticalScreen)) return;
                click(mc,"edit"); step++;
            }
            case 2 -> {
                if(round==3) { click(mc,"remove"); step=5; return; }
                var path=file(round==1?"replacement.jpg":"flag"+round+".png");
                byte[] bytes=round==1?PartyVisualTest.createJpeg(240,480,Color.WHITE,Color.RED):
                        PartyVisualTest.createTransparentPng(600,300,national?Color.BLUE:Color.RED,Color.WHITE);
                Files.write(path,bytes);
                if(round==1) {
                    NativeFilePicker.setTestOverride(()->path);
                    click(mc,"choose");
                } else mc.screen.onFilesDrop(List.of(path));
                mc.options.guiScale().set(2); mc.resizeDisplay();
                step++;
            }
            case 3 -> {
                if(round==0) {
                    double x=mc.screen.width/2.,y=mc.screen.height/2.-30;
                    if(!mc.screen.mouseScrolled(x,y,1) || !mc.screen.mouseClicked(x,y,0)) throw new AssertionError("crop interaction");
                    mc.screen.mouseDragged(x+3,y,0,3,0); mc.screen.mouseReleased(x+3,y,0);
                }
                mc.options.guiScale().set(3); mc.resizeDisplay(); step++;
            }
            case 4 -> { click(mc,"save"); step++; }
            case 5 -> {
                if(!(mc.screen instanceof PoliticalScreen) || !Files.exists(file("seen"+round))) return;
                if(++round==4) { Files.writeString(file("complete"),"PASS"); mc.stop(); return; }
                step=0;
            }
        }
    }
    private static void observer(Minecraft mc) throws Exception {
        if(step==0) {
            PoliticalScreen.openDossier(View.TOWN,town,null);
            Files.writeString(file("watching"),"ready"); step++;
        }
        boolean national=round==2;
        String hash=FlagRenderer.hash(national,national?nation:town);
        if(round<3) {
            if(hash==null || hash.equals(first) || !ClientPartyLogoCache.INSTANCE.hasCachedTexture(hash)) return;
            if(round==0) first=hash;
        } else if(hash!=null || FlagRenderer.hash(true,nation)==null) return;
        Files.writeString(file("seen"+round),"PASS");
        if(++round==4) { mc.stop(); return; }
        if(round==2) PoliticalScreen.openDossier(View.NATION,nation,null);
    }
}