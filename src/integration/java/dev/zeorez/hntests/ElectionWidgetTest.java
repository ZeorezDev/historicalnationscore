package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.BallotPaperScreen;
import dev.zeorez.historicalnations.gui.PanelQuery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.UUID;

@Mod.EventBusSubscriber(modid="hn_integration_tests",value=Dist.CLIENT)
public final class ElectionWidgetTest {
    private static boolean ran;
    private static java.lang.reflect.Field field(String key) throws Exception {
        var f=BallotPaperScreen.class.getDeclaredField(key); f.setAccessible(true); return f;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(ran || !Boolean.getBoolean("hn.test.electionWidgets") || event.phase!=TickEvent.Phase.END) return;
        var mc=Minecraft.getInstance(); if(mc.getOverlay()!=null || !(mc.screen instanceof TitleScreen)) return;
        ran=true;
        try {
            var ctor=BallotPaperScreen.class.getDeclaredConstructor(CompoundTag.class); ctor.setAccessible(true);
            var data=new CompoundTag(); data.putUUID("session",UUID.randomUUID());
            var elections=new ListTag(); var election=new CompoundTag(); election.putUUID("id",UUID.randomUUID());
            election.putString("name","Yugoslavia");election.putString("kind","PRESIDENTIAL ELECTION");
            var choices=new ListTag();
            for(int i=0;i<12;i++){
                var c=new CompoundTag();c.putUUID("player",UUID.randomUUID());c.putUUID("key",UUID.randomUUID());
                c.putString("name","Candidate"+i);c.putString("party","Party "+i);choices.add(c);
            }
            election.put("options",choices);elections.add(election);data.put("elections",elections);
            for(int[] size:new int[][]{{320,240},{854,480},{1280,720}}) {
                var screen=ctor.newInstance(data);mc.setScreen(screen);screen.resize(mc,size[0],size[1]);
                var cell=BallotPaperScreen.class.getDeclaredMethod("cellX",int.class);cell.setAccessible(true);
                var cy=BallotPaperScreen.class.getDeclaredMethod("circleY");cy.setAccessible(true);
                double x=((int)cell.invoke(screen,1)+(int)cell.invoke(screen,2))/2.0;
                screen.mouseClicked(x,(int)cy.invoke(screen),0);
                PrototypeServerTest.check(field("chosen").getInt(screen)==1,"Correct column at "+size[0]);
                screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(b->b.getMessage().getString().equals(">")).findFirst().orElseThrow().onPress();
                PrototypeServerTest.check(field("page").getInt(screen)==1 && field("chosen").getInt(screen)==-1,"Paging clears selection");
            }
            var settingsClass=Class.forName("dev.zeorez.historicalnations.client.TravelSettingsScreen");
            var settingsCtor=settingsClass.getDeclaredConstructors()[0];settingsCtor.setAccessible(true);
            var policy=new CompoundTag();policy.putLong("fee",50);policy.putString("currency","TRY");
            var settings=(Screen)settingsCtor.newInstance(null,policy);
            mc.setScreen(settings);
            for(int[] size:new int[][]{{320,240},{854,480}}){
                settings.resize(mc,size[0],size[1]);
                var fields=settings.children().stream().filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                        .map(net.minecraft.client.gui.components.EditBox.class::cast).toList();
                var save=settings.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(b->b.getMessage().getString().equals("Save settings")).findFirst().orElseThrow();
                fields.get(0).setValue("-1");PrototypeServerTest.check(!save.active,"negative fee rejected");
                fields.get(0).setValue("45");PrototypeServerTest.check(save.active,"valid fee allowed");
            }
            dev.zeorez.historicalnations.client.TravelScreens.confirm(new dev.zeorez.historicalnations.gui.TravelNetwork.Prompt(
                    UUID.randomUUID(),"Berlin (Germany) · 50 TRY",false));
            PrototypeServerTest.check(mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen,"paid trip opens confirmation");
            mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(b->b.getMessage().equals(net.minecraft.network.chat.Component.translatable("gui.cancel"))).findFirst().orElseThrow().onPress();
            PrototypeServerTest.check(mc.screen==settings,"cancel returns to previous screen");
            com.mojang.logging.LogUtils.getLogger().info("HN INTEGRATION PASS electionWidgets + travelWidgets");
        } catch(Exception | AssertionError e) {
            com.mojang.logging.LogUtils.getLogger().error("HN INTEGRATION FAIL electionWidgets",e);
        } finally { mc.stop(); }
    }
}
