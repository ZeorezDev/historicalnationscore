package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.geography.AtlasNetwork;
import dev.zeorez.historicalnations.geography.AtlasNetwork.Marker;
import dev.zeorez.historicalnations.map.MapNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.List;

final class GeographyAdminScreen extends Screen {
    private Marker selected;
    private EditBox search,radius;
    private List<Marker> rows=List.of();
    private int page,ticks,serial;
    private String previous="";
    private boolean disabled;
    GeographyAdminScreen(Marker m){super(Component.literal("Geographical settlement management"));select(m);}
    private void select(Marker m){selected=m;disabled=m!=null && m.status().equals("Disabled");}
    private void button(int x,int y,int w,String label,Runnable fn){addRenderableWidget(Button.builder(Component.literal(label),b->fn.run()).bounds(x,y,w,18).build());}
    @Override protected void init(){
        search=new EditBox(font,10,30,150,18,Component.literal("Settlement search"));search.setMaxLength(128);search.setHint(Component.literal("Search settlements"));addRenderableWidget(search);
        radius=new EditBox(font,10,height-54,35,18,Component.literal("Radius"));radius.setValue(selected==null?"4":String.valueOf(selected.radius()));addRenderableWidget(radius);
        button(50,height-54,92,"Toggle blocked",()->disabled=!disabled);
        button(10,height-30,133,"Save at my position",()->{
            if(selected!=null && radius.getValue().matches("[0-9]{1,2}"))
                minecraft.player.connection.sendCommand("geo admin edit "+selected.id()+" "+radius.getValue()+" "+disabled);
        });
        button(148,height-30,82,"Migration",()->{minecraft.player.connection.sendCommand("geo admin migration");onClose();});
        button(165,30,24,"<",()->page=Math.max(0,page-1));button(191,30,24,">",()->page=rows.size()>pageSize()?page+1:page);
    }
    private int pageSize(){return Math.min(31,Math.max(1,(height-144)/15));}
    @Override public void tick(){
        if(!previous.equals(search.getValue())){previous=search.getValue();page=0;}
        if(ticks++%15==0) MapNetwork.CHANNEL.sendToServer(new AtlasNetwork.Query(++serial,0,0,0,0,search.getValue(),page*pageSize(),AtlasNetwork.Filter.ALL));
    }
    void atlasResult(AtlasNetwork.Result r){if(r.serial()==serial){rows=r.visible();}}
    @Override public void render(GuiGraphics g,int x,int y,float t){
        renderBackground(g);super.render(g,x,y,t);
        g.drawString(font,title,10,10,0xffedd597);
        for(int i=0;i<pageSize() && i<rows.size();i++){
            var m=rows.get(i);g.drawString(font,m.name()+" · "+m.region()+" · "+m.status(),10,55+i*15,0xffc5d0d1);
        }
        if(selected!=null)g.drawString(font,selected.name()+" #"+selected.id()+"  "+selected.x()+", "+selected.z()+"  "+(disabled?"Blocked":"Enabled"),10,height-68,0xffedd597);
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(button==0 && y>=53 && y<53+pageSize()*15){int i=((int)y-53)/15;
            if(i<rows.size()){select(rows.get(i));radius.setValue(String.valueOf(selected.radius()));return true;}}
        return super.mouseClicked(x,y,button);
    }
}
