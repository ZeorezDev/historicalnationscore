package dev.zeorez.historicalnations.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

final class CivicConfirmation extends Screen {
    private final Screen parent;
    private final String command, hint, detail;
    private EditBox input;
    private String government="PRESIDENTIAL_REPUBLIC", ideology="NON_ALIGNED";
    private boolean chooseGovernment() { return command.equals("politics setup") || command.equals("politics reform"); }
    private <T extends Enum<T>> void selector(T[] values,T initial,int x,int y,int width,java.util.function.Consumer<String> select) {
        addRenderableWidget(net.minecraft.client.gui.components.CycleButton.<T>builder(v->Component.literal(v.name().replace('_',' ')))
                .withValues(values).withInitialValue(initial).displayOnlyValue().create(x,y,width,20,Component.empty(),(btn,v)->select.accept(v.name())));
    }
    CivicConfirmation(Screen parent,String label,String detail,String command,String hint) {
        super(Component.literal(label));
        this.parent=parent; this.command=command; this.hint=hint; this.detail=detail;
    }
    @Override protected void init() {
        int w=Math.min(320,width-24), x=(width-w)/2, y=height/2;
        if(chooseGovernment()) {
            var governments=dev.zeorez.historicalnations.core.Politics.Government.values();
            selector(governments,dev.zeorez.historicalnations.core.Politics.Government.valueOf(government),x,y-13,w/2-2,v->government=v);
            var ideologies=dev.zeorez.historicalnations.core.Politics.Ideology.values();
            selector(ideologies,dev.zeorez.historicalnations.core.Politics.Ideology.valueOf(ideology),x+w/2+2,y-13,w/2-2,v->ideology=v);
        } else if(!hint.isEmpty()) {
            input=addRenderableWidget(new EditBox(font,x,y-8,w,18,Component.literal(hint)));
            input.setHint(Component.literal(hint)); input.setMaxLength(160); setInitialFocus(input);
        }
        var confirm=addRenderableWidget(Button.builder(Component.literal("Confirm"),b->{
            String args=chooseGovernment()?government+" "+ideology:input==null?"":input.getValue().strip();
            minecraft.player.connection.sendCommand(command+(args.isEmpty()?"":" "+args));
            minecraft.setScreen(parent);
            ((PoliticalScreen)parent).refreshCivic();
        }).bounds(x,y+18,w/2-2,20).build());
        if(input!=null) {
            confirm.active=false;
            input.setResponder(value->confirm.active=!value.isBlank());
        }
        addRenderableWidget(Button.builder(Component.literal("Cancel"),b->onClose()).bounds(x+w/2+2,y+18,w/2-2,20).build());
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        renderBackground(g);
        g.drawCenteredString(font,title,width/2,height/2-44,0xffe5c579);
        g.drawCenteredString(font,font.plainSubstrByWidth(detail,width-20),width/2,height/2-26,0xffede6d5);
        super.render(g,mx,my,delta);
    }
    @Override public boolean isPauseScreen() { return false; }
}
