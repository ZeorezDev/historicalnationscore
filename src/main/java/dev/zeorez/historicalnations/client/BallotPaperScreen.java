package dev.zeorez.historicalnations.client;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import dev.zeorez.historicalnations.core.PollingBlocks;
import dev.zeorez.historicalnations.gui.*;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.time.*;
import java.util.*;

public final class BallotPaperScreen extends Screen {
    private static final int INK=0xff302b25;
    private static final ResourceLocation PAPER=texture("ballot_paper"),STAMP=texture("evet"),RING=texture("ballot_circle");
    private static ResourceLocation texture(String id){return new ResourceLocation("historical_nations","textures/gui/"+id+".png");}
    private final CompoundTag payload;
    private final ListTag elections;
    private final Map<UUID,ResourceLocation> portraits=new HashMap<>();
    private int index,page,chosen=-1;
    private boolean waiting;
    private long stamped;
    private BallotPaperScreen(CompoundTag data) {
        super(Component.translatable("hn.poll.official"));payload=data;elections=data.getList("elections",Tag.TAG_COMPOUND);
        index=elections.size()==1?0:-1;
    }
    public static void receive(CompoundTag data) {
        var mc=Minecraft.getInstance();
        if(data==null || mc.player==null)return;
        if(data.hasUUID("sealed") || data.hasUUID("denied")) {
            if(mc.screen instanceof BallotPaperScreen screen && screen.payload.hasUUID("session") &&
                    screen.payload.getUUID("session").equals(data.getUUID(data.hasUUID("sealed")?"sealed":"denied"))) {
                if(data.hasUUID("denied") || data.getBoolean("reissued")) screen.onClose();
                else {
                    screen.stamped=Util.getMillis();
                    mc.player.playSound(PollingBlocks.STAMP.get(),.74f,1);
                }
            }
        } else mc.setScreen(new BallotPaperScreen(data));
    }
    private int paperW(){return Math.min(width-16,600);}
    private int paperH(){return Math.min(height-12,310);}
    private int x(){return (width-paperW())/2;}
    private int y(){return (height-paperH())/2;}
    private int columns(){return Math.max(1,Math.min(5,(paperW()-16)/88));}
    private int circleY(){return y()+paperH()-67;}
    private int radius(){return Math.max(9,Math.min(18,paperH()/12));}
    private CompoundTag election(){return elections.getCompound(index);}
    private ListTag choices(){return election().getList("options",Tag.TAG_COMPOUND);}
    public int visibleOptionCount() { return index < 0 ? 0 : choices().size(); }
    public CompoundTag optionTagAt(int idx) { return choices().getCompound(idx); }
    public void selectAndSubmitForTest(int optionIdx) {
        if (index < 0 && !elections.isEmpty()) { index = 0; rebuildWidgets(); }
        this.chosen = optionIdx;
        rebuildWidgets();
        submit(false);
    }
    private int cellX(int i){return x()+9+(paperW()-18)*i/columns();}
    private void button(String label,int x,int y,int w,Runnable run){
        addRenderableWidget(Button.builder(Component.literal(label),b->run.run()).bounds(x,y,w,18).build());
    }
    @Override protected void init(){
        if(payload.getBoolean("information")) return;
        int mid=width/2;
        if(index<0){
            for(int i=0;i<elections.size();i++){final int n=i;var e=elections.getCompound(i);
                button(e.getString("name")+" / "+e.getString("kind"),x()+15,y()+65+i*22,paperW()-30,()->{index=n;rebuildWidgets();});}
            return;
        }
        if(waiting)return;
        int bottom=y()+paperH()-29;
        if(election().getBoolean("pending")){
            button(Component.translatable("hn.poll.replace").getString(),mid-76,bottom,152,()->submit(true));return;
        }
        if(chosen>=0){button(Component.translatable("hn.poll.stamp").getString(),mid-43,bottom,86,()->submit(false));}
        int count=choices().size();
        if(page>0) button("<",x()+12,bottom,24,()->{page--;chosen=-1;rebuildWidgets();});
        if((page+1)*columns()<count) button(">",x()+paperW()-36,bottom,24,()->{page++;chosen=-1;rebuildWidgets();});
        if(!election().getBoolean("referendum")) {
            for(int i=page*columns();i<Math.min(count,(page+1)*columns());i++) loadPortrait(choices().getCompound(i));
        }
    }
    private void loadPortrait(CompoundTag c){
        UUID id=c.getUUID("player");if(portraits.containsKey(id))return;
        var info=minecraft.getConnection()==null?null:minecraft.getConnection().getPlayerInfo(id);
        portraits.put(id,info==null?DefaultPlayerSkin.getDefaultSkin(id):info.getSkinLocation());
        if(info==null) {
            var profile=new GameProfile(id,c.getString("name"));
            java.util.concurrent.CompletableFuture.supplyAsync(()->minecraft.getMinecraftSessionService().fillProfileProperties(profile,true),Util.backgroundExecutor())
                    .thenAcceptAsync(filled->{if(filled!=null && minecraft.screen==this)
                        minecraft.getSkinManager().registerSkins(filled,(type,loc,texture)->{
                            if(type==MinecraftProfileTexture.Type.SKIN) portraits.put(id,loc);
                        },true);},minecraft).exceptionally(error->null);
        }
    }
    private void submit(boolean reissue){
        if(waiting || !reissue && chosen<0)return;
        waiting=true;
        var choice=reissue?new UUID(0,0):choices().getCompound(chosen).getUUID("key");
        PanelNetwork.CHANNEL.sendToServer(new BallotNetwork.Seal(payload.getUUID("session"),election().getUUID("id"),choice,reissue));
        rebuildWidgets();
    }
    private void centered(GuiGraphics g,String value,int cx,int yy,int max){
        String text=font.plainSubstrByWidth(value,Math.max(1,max));g.drawString(font,text,cx-font.width(text)/2,yy,INK,false);
    }
    private void picture(GuiGraphics g,ResourceLocation image,int x,int y,int w,int h,int source){
        g.blit(image,x,y,w,h,0,0,source,source,source,source);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        renderBackground(g);long now=Util.getMillis();
        int x=x(),y=y(),w=paperW(),h=paperH(),cx=width/2;
        g.fill(x+3,y+4,x+w+3,y+h+4,0x72000000);
        picture(g,PAPER,x,y,w,h,128);g.renderOutline(x+6,y+5,w-12,h-10,0xff776548);
        if(payload.getBoolean("information")){
            centered(g,payload.getString("town")+" / "+payload.getString("nation"),cx,y+18,w-24);
            int yy=y+45;
            for(Tag tag:elections){var row=(CompoundTag)tag;
                centered(g,row.getString("name")+" / "+row.getString("phase"),cx,yy,w-24);
                centered(g,"Ballots at this box: "+row.getInt("count")+(row.getLong("end")>0?"   ·   "+Instant.ofEpochMilli(row.getLong("end")):""),cx,yy+14,w-24);yy+=43;}
        } else if(index<0){centered(g,title.getString(),cx,y+28,w-24);}
        else {
            var e=election();centered(g,e.getString("name").toUpperCase(Locale.ROOT),cx,y+12,w-22);
            centered(g,e.getString("kind"),cx,y+24,w-22);
            String date=Instant.ofEpochMilli(e.getLong("date")).atZone(ZoneOffset.UTC).toLocalDate().toString();
            centered(g,title.getString()+"  ·  "+date,cx,y+38,w-22);
            if(e.getBoolean("pending")) centered(g,Component.translatable("hn.poll.uncast").getString(),cx,y+h/2,w-24);
            else if(e.getBoolean("referendum")) {
                int r=radius(),cy=circleY();
                g.hLine(x+9,x+w-10,y+52,INK);
                centered(g,e.getString("title"),cx,y+58,w-28);
                centered(g,e.getString("question"),cx,y+72,w-28);
                g.hLine(x+24,x+w-24,y+86,0xff80735e);
                int count=Math.min(2,choices().size());
                for(int i=0;i<count;i++){
                    var c=choices().getCompound(i);
                    int left=x+9+(w-18)*i/2,right=x+9+(w-18)*(i+1)/2,middle=(left+right)/2,room=right-left-10;
                    if(i>0) g.vLine(left,y+87,y+h-38,0xff80735e);
                    int color=PartyColorUtil.parseRgb(c.getString("color"), 0x8d887b);
                    g.fill(middle-36,y+96,middle+36,y+100,0xff000000|color);
                    g.renderOutline(middle-36,y+96,72,4,PartyColorUtil.contrastOutlineArgb(color,false));
                    centered(g,c.getString("name"),middle,y+106,room);
                    centered(g,c.getString("party"),middle,y+120,room);
                    picture(g,RING,middle-r,cy-r,r*2,r*2,96);
                    if(chosen==i){
                        if(stamped!=0){float progress=Math.min(1,(now-stamped)/240f);int sz=Math.round((2*r+5)*(1.0f+.32f*(1-progress)-.12f*(float)Math.sin(progress*Math.PI)));picture(g,STAMP,middle-sz/2,cy-sz/2,sz,sz,96);}
                        else g.renderOutline(middle-r-3,cy-r-3,r*2+6,r*2+6,0xff9e7640);
                    }
                }
            }
            else {
                int count=choices().size(),r=radius(),cy=circleY();
                boolean showLogos = !e.contains("showLogos") || e.getBoolean("showLogos");
                g.hLine(x+9,x+w-10,y+52,INK);
                for(int i=0;i<columns() && page*columns()+i<count;i++){
                    int n=page*columns()+i;var c=choices().getCompound(n);
                    int left=cellX(i),right=cellX(i+1),middle=(left+right)/2,room=right-left-5;
                    if(i>0)g.vLine(left,y+53,y+h-38,0xff80735e);

                    String partyId = c.getString("partyId");
                    String resolvedHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(partyId, c.getString("color"));
                    int color = PartyColorUtil.parseRgb(resolvedHex, 0x8d887b);

                    // Top Party HEX Color Header Accent Bar (with contrast border so #FFFFFF stays crisp on light paper)
                    int hdrW = Math.max(18, room - 4);
                    g.fill(middle - hdrW / 2, y + 54, middle + hdrW / 2, y + 58, 0xff000000 | color);
                    g.renderOutline(middle - hdrW / 2, y + 54, hdrW, 4, PartyColorUtil.contrastOutlineArgb(color, false));

                    int bodyTop = y + 60;
                    int bodyBottom = cy - r - 4;
                    int availH = Math.max(36, bodyBottom - bodyTop);
                    int curY = bodyTop;

                    // Custom Uploaded Party Logo (preserving original artwork & alpha transparency)
                    if (c.getBoolean("isParty")) {
                        int logoSz = Math.max(12, Math.min(26, availH / 5));
                        PartyLogoRenderer.drawPartyLogoOrFallback(
                                g, font, null, partyId, c.getString("logoHash"),
                                c.getString("ideology"), c.getString("abbr"), resolvedHex,
                                middle - logoSz / 2, curY, logoSz, showLogos);
                        curY += logoSz + 2;
                    }

                    // Party Name & Party Abbreviation
                    centered(g, c.getString("party"), middle, curY, room);
                    curY += 10;
                    centered(g, c.getString("abbr"), middle, curY, room);
                    curY += 10;
                    g.fill(middle - 14, curY, middle + 14, curY + 1, 0xff000000 | color);
                    curY += 3;

                    // Candidate Minecraft Skin Portrait & Candidate Name
                    int portrait = Math.max(8, Math.min(34, bodyBottom - curY - 11));
                    if (portrait >= 8) {
                        PlayerFaceRenderer.draw(g, portraits.getOrDefault(c.getUUID("player"),
                                DefaultPlayerSkin.getDefaultSkin(c.getUUID("player"))),
                                middle - portrait / 2, curY, portrait);
                        curY += portrait + 2;
                    }
                    centered(g, c.getString("name"), middle, Math.min(curY, cy - r - 10), room);

                    // Existing Voting Circle + EVET Stamp Animation
                    picture(g,RING,middle-r,cy-r,r*2,r*2,96);
                    if(chosen==n){
                        if(stamped!=0){float progress=Math.min(1,(now-stamped)/240f);int sz=Math.round((2*r+5)*(1.0f+.32f*(1-progress)-.12f*(float)Math.sin(progress*Math.PI)));picture(g,STAMP,middle-sz/2,cy-sz/2,sz,sz,96);}
                        else g.renderOutline(middle-r-3,cy-r-3,r*2+6,r*2+6,0xff9e7640);
                    }
                }
            }
        }
        super.render(g,mx,my,delta);
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(super.mouseClicked(mx,my,button))return true;
        if(button!=0 || index<0 || waiting || payload.getBoolean("information") || election().getBoolean("pending"))return false;
        if(election().getBoolean("referendum")) {
            int w=paperW(),xx=x();
            for(int i=0;i<Math.min(2,choices().size());i++){
                int left=xx+9+(w-18)*i/2,right=xx+9+(w-18)*(i+1)/2;
                double dx=mx-(left+right)/2.0,dy=my-circleY();
                if(dx*dx+dy*dy<=radius()*radius()){chosen=i;rebuildWidgets();return true;}
            }
            return false;
        }
        for(int i=0;i<columns() && page*columns()+i<choices().size();i++){
            double dx=mx-(cellX(i)+cellX(i+1))/2.0,dy=my-circleY();
            if(dx*dx+dy*dy<=radius()*radius()){chosen=page*columns()+i;rebuildWidgets();return true;}
        }
        return false;
    }
    @Override public void tick(){if(stamped!=0 && Util.getMillis()-stamped>=380)onClose();}
    @Override public boolean isPauseScreen(){return false;}
}
