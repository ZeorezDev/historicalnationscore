package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.zeorez.historicalnations.party.FlagPackets;
import dev.zeorez.historicalnations.party.PartyBrandingNetwork;
import dev.zeorez.historicalnations.party.PartyLogoImageProcessor;
import dev.zeorez.historicalnations.party.PartyLogoImageProcessor.CropParams;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class FlagScreen extends Screen {
    private final Screen parent;
    private final UUID owner;
    private final boolean national;
    private final CompoundTag config;
    private UUID pending;
    private ResourceLocation preview;
    private byte[] source;
    private CropParams crop=CropParams.DEFAULT_FIT;
    private int pixelW,pixelH,left,top,w,h,frameX,frameY,frameW,frameH;
    private Component status=Component.empty();
    private Button save,remove,select;
    private boolean dragging;
    FlagScreen(Screen parent,UUID owner,boolean national,CompoundTag config) {
        super(tr(national?"nation":"town"));
        this.parent=parent; this.owner=owner; this.national=national; this.config=config;
    }
    private static Component tr(String key) { return Component.translatable("hn.flag."+key); }
    private Button button(Component label,int x,int y,int width,Runnable action) {
        return addRenderableWidget(Button.builder(label,b->action.run()).bounds(x,y,width,18).build());
    }
    @Override protected void init() {
        w=Math.min(400,width-12); h=Math.min(260,height-10); left=(width-w)/2; top=(height-h)/2;
        int x=left+9, y=top+h-63, inner=w-18;
        select=button(tr("choose"),x,y,inner/2-2,()->NativeFilePicker.openLogoFileDialogAsync(
                title.getString(),config.getBoolean("flagPng"),config.getBoolean("flagJpeg"),this::selectFile,()->{}));
        button(tr("reset"),x+inner/2,y,inner/2,()->crop=CropParams.DEFAULT_FIT);
        remove=button(tr("remove"),x,y+22,inner/3-2,()->submit(true));
        button(Component.translatable("gui.cancel"),x+inner/3,y+22,inner/3-2,this::onClose);
        save=button(tr("save"),x+2*inner/3,y+22,inner-2*inner/3,()->submit(false));
    }
    @Override public void onFilesDrop(List<Path> paths) { if(paths.size()==1) selectFile(paths.get(0)); }
    private void selectFile(Path path) {
        if(minecraft.screen!=this || pending!=null) return;
        try (InputStream file=Files.newInputStream(path)) {
            int limit=config.getInt("flagBytes");
            byte[] bytes=file.readNBytes(limit+1);
            var decoded=PartyLogoImageProcessor.validateAndDecodeSource(bytes,limit,config.getInt("flagW"),
                    config.getInt("flagH"),config.getBoolean("flagPng"),config.getBoolean("flagJpeg"));
            var fitted=PartyLogoImageProcessor.renderFlag(decoded,CropParams.DEFAULT_FIT,config.getInt("flagSize"));
            var texture=new DynamicTexture(NativeImage.read(new ByteArrayInputStream(fitted.pngBytes())));
            release();
            preview=minecraft.getTextureManager().register("flag_preview",texture);
            pixelW=fitted.image().getWidth(); pixelH=fitted.image().getHeight();
            source=bytes; crop=CropParams.DEFAULT_FIT; status=Component.empty();
        } catch(PartyLogoImageProcessor.LogoValidationException ex) {
            status=Component.translatable(ex.reason().translationKey());
        } catch(IOException ex) { status=tr("read_error"); }
    }
    private void submit(boolean erase) {
        if(pending!=null || (!erase && source==null)) return;
        int chunk=config.getInt("flagChunk"), bytes=erase?0:source.length;
        int count=(bytes+chunk-1)/chunk;
        pending=UUID.randomUUID(); status=tr("saving");
        var begin=new PartyBrandingNetwork.LogoUploadBeginPacket(pending,owner,"",bytes,count,
                erase?"":PartyLogoImageProcessor.sha256Hex(source));
        PartyBrandingNetwork.CHANNEL.sendToServer(new FlagPackets.Change(national,erase,begin,crop));
        if (!erase) PartyBrandingNetwork.sendUploadChunks(pending,source,chunk);
    }
    void result(UUID session,boolean ok,String key,String detail) {
        if(!session.equals(pending)) return;
        pending=null;
        if(ok) onClose();
        else {
            status = switch (key) {
                case "hn.party.err.generic" -> tr("save_error");
                case "hn.party.logo.err.busy" -> tr("busy");
                case "hn.party.logo.err.cooldown" -> Component.translatable("hn.flag.cooldown",detail);
                default -> Component.translatable(key);
            };
        }
    }
    private void release() {
        if(preview!=null) { minecraft.getTextureManager().release(preview); preview=null; }
    }
    @Override public void removed() { release(); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    private boolean inFrame(double x,double y) {
        return x>=frameX && x<frameX+frameW && y>=frameY && y<frameY+frameH;
    }
    @Override public boolean mouseClicked(double x,double y,int btn) {
        dragging=btn==0 && preview!=null && inFrame(x,y);
        return dragging || super.mouseClicked(x,y,btn);
    }
    @Override public boolean mouseReleased(double x,double y,int btn) {
        dragging=false; return super.mouseReleased(x,y,btn);
    }
    @Override public boolean mouseDragged(double x,double y,int btn,double dx,double dy) {
        if(!dragging) return super.mouseDragged(x,y,btn,dx,dy);
        crop=new CropParams(crop.zoom(),crop.panX()+(float)dx/frameW,crop.panY()+(float)dy/frameH,true).clamped();
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double delta) {
        if(preview==null || !inFrame(x,y)) return super.mouseScrolled(x,y,delta);
        crop=new CropParams(crop.zoom()*(float)Math.pow(1.15,delta),crop.panX(),crop.panY(),true).clamped();
        return true;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        renderBackground(g);
        Hoi4Assets.drawTiledPanel(g,left,top,w,h);
        Hoi4Assets.drawHeaderBar(g,left+5,top+4,w-10,21);
        g.drawCenteredString(font,title,width/2,top+10,0xffe5c579);
        int bw=w-22,bh=Math.max(10,h-120),x=left+11,y=top+29;
        g.fill(x,y,x+bw,y+bh,0xff202728);
        if(preview==null) {
            if(!FlagRenderer.draw(g,national,owner,x+4,y+4,bw-8,bh-8))
                g.drawCenteredString(font,tr("drop"),width/2,y+bh/2-4,0xffc7c6b6);
        } else {
            float fit=Math.min((bw-4f)/pixelW,(bh-4f)/pixelH);
            frameW=Math.max(1,Math.round(pixelW*fit)); frameH=Math.max(1,Math.round(pixelH*fit));
            frameX=x+(bw-frameW)/2; frameY=y+(bh-frameH)/2;
            g.renderOutline(frameX-1,frameY-1,frameW+2,frameH+2,0xffa48f61);
            g.enableScissor(frameX,frameY,frameX+frameW,frameY+frameH);
            int dw=Math.max(1,Math.round(frameW*crop.zoom())),dh=Math.max(1,Math.round(frameH*crop.zoom()));
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            g.blit(preview,frameX+(frameW-dw)/2+Math.round(crop.panX()*frameW),
                    frameY+(frameH-dh)/2+Math.round(crop.panY()*frameH),dw,dh,0,0,pixelW,pixelH,pixelW,pixelH);
            g.disableScissor();
        }
        g.drawCenteredString(font,tr("adjust"),width/2,y+bh+6,0xffc7c6b6);
        g.drawCenteredString(font,font.plainSubstrByWidth(status.getString(),w-12),width/2,top+h-17,0xffe5c579);
        save.active=pending==null && source!=null; select.active=pending==null;
        remove.active=pending==null && FlagRenderer.hash(national,owner)!=null;
        super.render(g,mx,my,tick);
    }
}