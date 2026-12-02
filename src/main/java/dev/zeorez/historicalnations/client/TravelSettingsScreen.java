package dev.zeorez.historicalnations.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;

final class TravelSettingsScreen extends Screen {
    private final PoliticalScreen parent;
    private final CompoundTag data;
    private boolean open;
    TravelSettingsScreen(PoliticalScreen parent,CompoundTag data) {
        super(Component.literal("Spawn & visitor access"));
        this.parent=parent;this.data=data;open=data.getBoolean("public");
    }
    private Component access(){return Component.literal(open?"International access: ON":"International access: OFF");}
    @Override protected void init(){
        int x=width/2-100,y=height/2;
        addRenderableWidget(Button.builder(access(),b->{open=!open;b.setMessage(access());}).bounds(x,y-40,200,20).build());
        var price=addRenderableWidget(new EditBox(font,x,y+2,110,18,Component.literal("Travel fee")));
        var code=addRenderableWidget(new EditBox(font,x+115,y+2,85,18,Component.literal("Currency")));
        price.setValue(Long.toString(data.getLong("fee")));code.setValue(data.getString("currency"));
        var save=addRenderableWidget(Button.builder(Component.literal("Save settings"),b->{
            minecraft.player.connection.sendCommand(data.getString("editTravel")+" "+open+" "+price.getValue()+" "+code.getValue());
            minecraft.setScreen(parent);parent.refreshCivic();
        }).bounds(x,y+28,126,20).build());
        Runnable check=()->{try{save.active=Long.parseLong(price.getValue())>=0 && code.getValue().matches("[A-Za-z0-9_]{1,16}");}
            catch(NumberFormatException e){save.active=false;}};
        price.setResponder(v->check.run());code.setResponder(v->check.run());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"),b->onClose()).bounds(x+130,y+28,70,20).build());
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        renderBackground(g);int y=height/2,x=width/2-100;
        g.drawCenteredString(font,title,width/2,y-70,0xffe5c579);
        g.drawCenteredString(font,"Spawn: "+data.getString("location"),width/2,y-56,0xffede6d5);
        g.drawString(font,"Travel fee",x,y-10,0xffede6d5);g.drawString(font,"Currency",x+115,y-10,0xffede6d5);
        super.render(g,mx,my,delta);
    }
}
