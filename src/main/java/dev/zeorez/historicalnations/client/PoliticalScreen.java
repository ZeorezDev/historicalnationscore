package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.core.OfficeActions;
import dev.zeorez.historicalnations.gui.PanelNetwork;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.map.MapModels.FocusKind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import static dev.zeorez.historicalnations.gui.PanelQuery.View;
import static dev.zeorez.historicalnations.gui.PanelQuery.Sort;

/** One navigation stack for the directories, dossiers and the two offices. */
public final class PoliticalScreen extends Screen {
    private static final int GOLD=0xffe5c579, CREAM=0xffede6d5, MUTED=0xffa7b2b2, BORDER=0xff71654c;
    private static final int STEP=18;
    private static final View[] NAV={View.TOWN,View.NATION,View.TOWNS,View.NATIONS,View.WAR_DIPLOMACY,View.PLAYER,View.GOVERNMENT};
    private static final String[] NAV_KEYS={"my_town","my_nation","town_directory","nations","war_diplomacy","player","government"};
    private static final ResourceLocation SEALS=ResourceLocation.fromNamespaceAndPath("historical_nations","textures/gui/offices.png");
    private static int sequence;
    private static Screen pendingReturnScreen;
    private final Screen returnScreen;
    private final Deque<PanelQuery> history=new ArrayDeque<>();
    private PanelQuery query;
    private CompoundTag data;
    private Component feedback=Component.empty();
    private boolean ok, focusSearch;
    private int expected, left, top, panelWidth, bottom, body, visible, offset, debounce;
    private int editCursor;
    private String search="", draft="";
    private EditBox editor;
    private OfficeActions editing;
    private Button submit;
    private PoliticalScreen(Screen returnScreen) { super(tr("home")); this.returnScreen=returnScreen; }
    private static Component tr(String key) { return Component.translatable("hn.panel."+key); }
    private static Component label(String value) {
        if (value.startsWith("@@")) return Component.literal(value.substring(1));
        if (value.startsWith("@tr:")) {
            String[] parts = value.substring(4).split("\\|");
            var out = Component.empty();
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) out.append(Component.literal(" · "));
                String p = parts[i];
                if (p.startsWith("=")) out.append(Component.literal(p.substring(1)));
                else if (p.contains("=")) {
                    int eq = p.indexOf('=');
                    out.append(Component.translatable(p.substring(0, eq), p.substring(eq + 1)));
                } else {
                    out.append(Component.translatable(p));
                }
            }
            return out;
        }
        return value.startsWith("@") ? tr(value.substring(1)) : Component.literal(value);
    }
    Screen returnScreen() { return returnScreen; }
    private static void openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode mode, UUID nationId) {
        dev.zeorez.historicalnations.ideology.IdeologyNetwork.sendToServer(
                dev.zeorez.historicalnations.ideology.IdeologyNetwork.Request.open(mode, nationId));
    }
    public static void openDossier(View view, UUID targetId, Screen returnTo) {
        if (view == View.GOVERNMENT) {
            openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, targetId);
            return;
        }
        pendingReturnScreen = returnTo;
        PanelNetwork.CHANNEL.sendToServer(PanelQuery.open(view, targetId));
    }
    public static void refreshTown(UUID id) {
        if (Minecraft.getInstance().screen instanceof PoliticalScreen screen && screen.query.view()==View.TOWN
                && screen.data.hasUUID("subject") && id.equals(screen.data.getUUID("subject")))
            screen.send(screen.request(View.TOWN,id,Sort.NAME,false,"",0));
    }
    public static void receive(PanelNetwork.Page page) {
        var mc=Minecraft.getInstance();
        if (mc.player==null) return;
        PoliticalScreen screen;
        if (page.q().serial()==0) {
            screen=new PoliticalScreen(pendingReturnScreen);
            pendingReturnScreen=null;
        }
        else if (mc.screen instanceof PoliticalScreen current && current.expected==page.q().serial()) screen=current;
        else return;
        if (screen.debounce>0 && page.q().view()==screen.query.view() && !screen.search.equals(page.q().search())) return;
        if (screen.editor!=null && screen.editing==null) {
            screen.focusSearch=screen.editor.isFocused(); screen.editCursor=screen.editor.getCursorPosition();
        }
        screen.query=page.q(); screen.data=page.data(); screen.search=page.q().search();
        screen.feedback=page.feedback(); screen.ok=page.success(); screen.editing=null; screen.offset=0;
        if(mc.screen!=screen) mc.setScreen(screen); else screen.rebuildWidgets();
    }
    private int pageSize() { return Math.max(1,Math.min(12,(bottom-top-108)/STEP)); }
    private PanelQuery request(View view,UUID id,Sort sort,boolean desc,String filter,int page) {
        return new PanelQuery(view,id,sort,desc,filter,page,pageSize(),++sequence);
    }
    private void send(PanelQuery q) {
        expected=q.serial(); debounce=0; PanelNetwork.CHANNEL.sendToServer(q);
    }
    private void navigate(View view,UUID target) {
        if (view == View.GOVERNMENT) {
            UUID natId = target != null ? target : (national() && data.hasUUID("subject") ? data.getUUID("subject") : null);
            openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, natId);
            return;
        }
        history.push(query); focusSearch=false;
        send(request(view,target,Sort.NAME,false,"",0));
    }
    private void previous() {
        if(editing!=null) { editing=null; rebuildWidgets(); return; }
        if(history.isEmpty()) { onClose(); return; }
        var p=history.pop();
        send(request(p.view(),p.target(),p.sort(),p.descending(),p.search(),p.page()));
    }
    @Override public void onClose() {
        if (minecraft != null) minecraft.setScreen(returnScreen);
    }
    private boolean directory() { return query.view()==View.TOWNS || query.view()==View.NATIONS || query.view()==View.MEMBER_TOWNS; }
    private boolean national() { return switch(query.view()) { case NATION,NATIONS,NATION_OFFICE,MEMBER_TOWNS,NATION_INDUSTRY,NATION_POPULATION,NATION_WORKFORCE -> true; default -> false; }; }
    private void turnPage(int delta) {
        int p=data.getInt("page")+delta;
        if(p>=0 && p<data.getInt("pages")) send(request(query.view(),query.target(),query.sort(),query.descending(),search,p));
    }
    private void order(Sort sort) {
        send(request(query.view(),query.target(),sort,query.sort()==sort?!query.descending():sort!=Sort.NAME,search,0));
    }
    private class Tab extends Button {
        final boolean selected; final int icon;
        Tab(int x,int y,int w,Component text,boolean selected,int icon,Runnable click) {
            super(x,y,w,16,text,b->click.run(),DEFAULT_NARRATION); this.selected=selected; this.icon=icon;
            setTooltip(Tooltip.create(text));
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
            int x=getX(),y=getY();
            g.fill(x,y,x+width,y+height,!active?0xff242a2b:isHoveredOrFocused()?0xff465350:selected?0xff3d443c:0xff2f3739);
            g.fill(x,y+height-1,x+width,y+height,selected?GOLD:BORDER);
            int start=x+4;
            if(icon>=0) { g.blit(SEALS,start,y+3,(float)(Math.min(4,icon)*10),0,10,10,50,10); start+=13; }
            String text=font.plainSubstrByWidth(getMessage().getString(),Math.max(0,x+width-start-2));
            g.drawString(font,text,start,y+4,!active?MUTED:selected?GOLD:CREAM,false);
        }
    }
    private void homeCards(int x,int w) {
        int y=top+32, gap=5;
        int lines=(NAV.length+1)/2;
        int h=Math.min(66,(bottom-27-y-(lines-1)*gap)/lines);
        for(int i=0;i<NAV.length;i++) {
            final int icon=i;
            int sealIdx = i==4 || i==6 ? 1 : (i==5 ? 4 : i);
            int tile=(w-gap)/2;
            int a=x+(i%2)*(tile+gap), b=y+(i/2)*(h+gap);
            Component detail=switch(i) {
                case 0,1 -> label(rows().getCompound(i).getList("cells",Tag.TAG_STRING).getString(1));
                case 2,3 -> Component.translatable("hn.panel.records",data.getInt(i==2?"townCount":"nationCount"));
                case 4 -> Component.translatable("hn.war.active_count",data.getInt("warCount"));
                case 6 -> tr("political_parties");
                default -> minecraft.player.getDisplayName();
            };
            var tileButton=new Button(a,b,tile,h,tr(NAV_KEYS[i]),btn->navigate(NAV[icon],null),supplier->supplier.get()) {
                @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
                    int xx=getX(), yy=getY(), cy=yy+height/2;
                    g.fillGradient(xx,yy,xx+width,yy+height,isHoveredOrFocused()?0xff46524d:0xff343e3e,0xff252d2f);
                    g.renderOutline(xx,yy,width,height,isHoveredOrFocused()?GOLD:BORDER);
                    g.fill(xx+1,yy+2,xx+3,yy+height-2,0xffa99566);
                    g.blit(SEALS,xx+8,cy-5,(float)(sealIdx*10),0,10,10,50,10);
                    g.drawString(font,trim(getMessage().getString(),width-32),xx+24,cy-10,GOLD,false);
                    g.drawString(font,trim(detail.getString(),width-32),xx+24,cy+3,CREAM,false);
                }
            };
            addRenderableWidget(tileButton);
        }
    }
    private Tab tab(int x,int y,int w,Component text,boolean active,Runnable click) {
        return addRenderableWidget(new Tab(x,y,w,text,active,-1,click));
    }
    @Override protected void init() {
        panelWidth=Math.min(820,width-12); left=(width-panelWidth)/2;
        int h=Math.min(400,height-10); top=(height-h)/2; bottom=top+h;
        editor=null; submit=null;
        int x=left+7, w=panelWidth-14;
        tab(left+panelWidth-46,top+5,39,tr("back"),false,this::previous);
        UUID subjectId=data.hasUUID("subject")?data.getUUID("subject"):null;
        if(query.view()==View.HOME) {
            tab(left+panelWidth-193,top+5,66,Component.translatable("hn.rtp.menu"),false,ContinentScreen::request);
            tab(left+panelWidth-124,top+5,75,Component.translatable("hn.map.open_btn"),false,
                    ()->PoliticalMapScreen.openWithFocus(FocusKind.PLAYER,null,0,0,this));
            homeCards(x,w); return;
        }
        if(query.view()==View.WAR_DIPLOMACY) {
            tab(left+panelWidth-134,top+5,85,Component.translatable("hn.war.open_war_map"),false,
                    ()->PoliticalMapScreen.openInMode(dev.zeorez.historicalnations.TerritoryConfig.MapMode.WAR,this));
        } else if(subjectId!=null && query.view()!=View.MEMBER && query.view()!=View.PLAYER) {
            boolean isNat=national();
            tab(left+panelWidth-132,top+5,83,Component.translatable("hn.map.view_on_map"),false,
                    ()->PoliticalMapScreen.openWithFocus(isNat?FocusKind.NATION:FocusKind.TOWN,subjectId,0,0,this));
            if(isNat && data.getBoolean("ownNation")) {
                tab(left+panelWidth-222,top+5,88,Component.translatable("hn.military.button"),false,
                        ()->MilitaryScreen.open(dev.zeorez.historicalnations.military.MilitaryNetwork.Tab.OVERVIEW));
                tab(left+panelWidth-304,top+5,80,Component.translatable("hn.politics.tab.ideology"),false,
                        ()->openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.IDEOLOGY_SELECTOR, subjectId));
            } else if(isNat) {
                tab(left+panelWidth-224,top+5,89,Component.translatable("hn.politics.btn.dashboard"),false,
                        ()->openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, subjectId));
            } else {
                tab(left+panelWidth-224,top+5,89,Component.translatable("hn.property.btn.market"),false,
                        ()->PropertyClientBridge.requestOpenMarket(dev.zeorez.historicalnations.property.PropertyNetwork.MarketTab.FOR_SALE, subjectId, null, this));
            }
        }
        if(query.view()==View.GOVERNMENT) {
            tab(left+panelWidth-140,top+5,91,Component.translatable("hn.politics.btn.dashboard"),false,
                    ()->openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, subjectId));
            tab(left+panelWidth-224,top+5,81,Component.translatable("hn.politics.tab.ideology"),false,
                    ()->openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.IDEOLOGY_SELECTOR, subjectId));
        }
        for(int i=0;i<NAV.length;i++) {
            View v=NAV[i]; int a=x+w*i/NAV.length,b=x+w*(i+1)/NAV.length;
            int sealIdx = i==4 || i==6 ? 1 : (i==5 ? 4 : i);
            addRenderableWidget(new Tab(a,top+25,b-a-1,tr(NAV_KEYS[i]),query.view()==v,sealIdx,()->navigate(v,null)));
        }
        int y=top+50;
        if(editing!=null) { form(x,y,w); return; }
        UUID id=data.hasUUID("subject")?data.getUUID("subject"):null;
        if(id!=null && (query.view()!=View.MEMBER && query.view()!=View.PLAYER && query.view()!=View.WAR_DIPLOMACY && query.view()!=View.FACTORY && query.view()!=View.INDUSTRY_ADMIN)) {
            boolean nation=national();
            List<View> views=nation
                    ? new ArrayList<>(List.of(View.NATION,View.MEMBER_TOWNS))
                    : new ArrayList<>(List.of(View.TOWN,View.RESIDENTS,View.TOWN_MARKET));
            if(dev.zeorez.historicalnations.compat.create.CreateCompat.isCreateLoaded()) {
                views.add(nation ? View.NATION_INDUSTRY : View.TOWN_INDUSTRY);
            }
            views.add(nation ? View.NATION_POPULATION : View.TOWN_POPULATION);
            views.add(nation ? View.NATION_WORKFORCE : View.TOWN_WORKFORCE);
            if(data.getBoolean("office")) views.add(nation?View.NATION_OFFICE:View.TOWN_OFFICE);
            for(int i=0;i<views.size();i++) {
                View v=views.get(i);
                String key=switch(v) {
                    case TOWN, NATION -> "overview";
                    case RESIDENTS -> "residents";
                    case TOWN_MARKET -> "market";
                    case TOWN_POPULATION,NATION_POPULATION -> "population";
                    case MEMBER_TOWNS -> "member_towns";
                    case TOWN_WORKFORCE,NATION_WORKFORCE -> "workforce";
                    case TOWN_INDUSTRY, NATION_INDUSTRY -> "industry";
                    default -> "management";
                };
                tab(x+w*i/views.size(),y,w/views.size()-1,tr(key),query.view()==v,()->navigate(v,id));
            }
            y+=20;
        } else if(query.view()==View.MEMBER && data.hasUUID("parent")) {
            tab(x,y,w,tr("residents"),false,()->navigate(View.RESIDENTS,data.getUUID("parent"))); y+=20;
        }
        if(data.getBoolean("editFlag")) {
            tab(x,y,w,Component.translatable("hn.flag.edit"),false,()->minecraft.setScreen(new FlagScreen(this,id,national(),data)));
            y+=19;
        }
        if(directory() || query.view()==View.TOWN_MARKET || query.view()==View.TOWN_POPULATION || query.view()==View.NATION_POPULATION || query.view()==View.TOWN_WORKFORCE || query.view()==View.NATION_WORKFORCE) {
            Component searchHint = query.view()==View.TOWN_MARKET ? tr("search_product") : tr("search");
            editor=addRenderableWidget(new EditBox(font,x+1,y+1,w-2,15,searchHint));
            editor.setMaxLength(32); editor.setHint(searchHint); editor.setValue(search);
            if(focusSearch) { setInitialFocus(editor); editor.setCursorPosition(Math.min(search.length(),editCursor)); }
            editor.setResponder(s->{search=s; debounce=5;});
            y+=20;
        }
        if((query.view()==View.TOWNS || query.view()==View.NATIONS) && dev.zeorez.historicalnations.compat.create.CreateCompat.isCreateLoaded()) {
            Sort[] indSorts = {Sort.FACTORIES, Sort.ACTIVE_FACTORIES, Sort.INDUSTRIAL_LAND, Sort.WORKFORCE, Sort.MACHINES, Sort.PRODUCTION, Sort.INDUSTRIAL_POWER};
            String[] indKeys = {"sort_factories", "sort_active_factories", "sort_ind_land", "sort_workforce", "sort_machines", "sort_production", "sort_ind_power"};
            for (int i = 0; i < indSorts.length; i++) {
                final Sort s = indSorts[i];
                int sx = x + w * i / indSorts.length;
                int sw = x + w * (i + 1) / indSorts.length - sx - 1;
                boolean sel = query.sort() == s;
                Component lbl = sel ? Component.literal(query.descending() ? "▼ " : "▲ ").append(tr(indKeys[i])) : tr(indKeys[i]);
                tab(sx, y, sw, lbl, sel, () -> order(s));
            }
            y += 18;
        }
        if(directory() || query.view()==View.RESIDENTS || query.view()==View.TOWN_MARKET) { headers(x,y,w); y+=18; }
        if((query.view()==View.TOWN_INDUSTRY || query.view()==View.NATION_INDUSTRY) && data.contains("charts", Tag.TAG_COMPOUND)) {
            y += 86;
        }
        body=y+2; visible=Math.max(1,(bottom-(feedback.getString().isEmpty()?27:42)-body)/STEP);
        int page=data.getInt("page"), pages=data.getInt("pages");
        if(pages>1) {
            tab(left+panelWidth-82,bottom-21,35,Component.literal("◀"),false,()->turnPage(-1)).active=page>0;
            tab(left+panelWidth-44,bottom-21,35,Component.literal("▶"),false,()->turnPage(1)).active=page+1<pages;
        }
        int extra=rows().size()-visible;
        if(extra>0) {
            tab(x,bottom-21,27,Component.literal("▲"),false,()->scrollRows(-1));
            tab(x+30,bottom-21,27,Component.literal("▼"),false,()->scrollRows(1));
        }
    }
    private void form(int x,int y,int w) {
        y+=34;
        if(!editing.input.isEmpty()) {
            editor=addRenderableWidget(new EditBox(font,x+2,y,w-4,18,tr(editing.input)));
            editor.setMaxLength(256); editor.setValue(draft); editor.setHint(tr(editing.input)); setInitialFocus(editor);
            editor.setResponder(s->{ draft=s; submit.active=!s.isBlank(); }); y+=26;
        }
        submit=tab(x,y,w/2-2,tr("apply"),true,this::submit);
        submit.active=editing.input.isEmpty() || !draft.isBlank();
        tab(x+w/2,y,w/2,tr("cancel"),false,()->{editing=null;rebuildWidgets();});
    }
    private void submit() {
        var action=editing;
        boolean resident=query.view()==View.MEMBER;
        var q=request(resident?View.TOWN_OFFICE:query.view(),data.getUUID(resident?"parent":"subject"),Sort.NAME,false,"",0);
        Runnable dispatch=()->{
            editing=null; expected=q.serial(); rebuildWidgets();
            PanelNetwork.CHANNEL.sendToServer(new PanelNetwork.Action(q,action,draft));
        };
        if(action.confirm) minecraft.setScreen(new ConfirmScreen(answer->{
            minecraft.setScreen(this);
            if(answer) dispatch.run();
        },tr("confirm"),Component.translatable("hn.panel.confirm_action",tr("act_"+action.name().toLowerCase(Locale.ROOT)),
                data.getString("title"),draft)));
        else dispatch.run();
    }
    private String[] columns() {
        return switch(query.view()) {
            case NATIONS -> new String[]{"name","capital","leader","people","towns","land","assets","travel"};
            case TOWNS -> new String[]{"name","nation","mayor","people","land","travel"};
            case MEMBER_TOWNS -> new String[]{"name","status","mayor","people","land","travel"};
            case TOWN_MARKET -> new String[]{"shop_product","shop_owner","shop_price","shop_location"};
            default -> new String[]{"name","town_rank","status"};
        };
    }
    private int[] weights() {
        return switch(query.view()) {
            case NATIONS -> new int[]{20,13,12,8,7,7,11,22}; case TOWNS,MEMBER_TOWNS -> new int[]{22,18,18,10,10,22};
            case TOWN_MARKET -> new int[]{36,18,24,22};
            case RESIDENTS -> new int[]{42,33,25}; default -> new int[]{39,61};
        };
    }
    private void headers(int x,int y,int w) {
        String[] cols=columns(); int[] weights=weights(); int used=0;
        for(int i=0;i<cols.length;i++) {
            int start=x+used*w/100; used+=weights[i]; int cw=x+used*w/100-start-1;
            Sort s=switch(cols[i]) {case "name"->Sort.NAME;case "people"->Sort.PEOPLE;case "towns"->Sort.TOWNS;
                case "land"->Sort.LAND;case "assets"->Sort.TREASURY;default->null;};
            boolean sortable=s!=null && directory(), selected=sortable && query.sort()==s;
            var text=tr(cols[i]).copy();
            if(selected) text=Component.literal(query.descending()?"▼ ":"▲ ").append(text);
            var btn=tab(start,y,cw,text,selected,()->order(s)); btn.active=sortable;
            if(sortable) btn.setTooltip(Tooltip.create(Component.translatable("hn.panel.sort",tr(cols[i]))));
        }
    }
    private ListTag rows() { return data.getList("rows",Tag.TAG_COMPOUND); }
    private String trim(String s,int width) {
        if(font.width(s)<=width) return s;
        return font.plainSubstrByWidth(s,Math.max(0,width-font.width("…")))+"…";
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        renderBackground(g);
        g.fill(left,top,left+panelWidth,bottom,0xff1b2224);
        g.renderOutline(left,top,panelWidth,bottom-top,BORDER);
        g.fill(left+1,top+1,left+panelWidth-1,top+3,GOLD);
        g.fillGradient(left+2,top+3,left+panelWidth-2,top+24,0xff393b31,0xff272e2e);
        int seal = switch(query.view()) {
            case NATION,NATION_OFFICE,MEMBER_TOWNS,WAR_DIPLOMACY -> 1; case TOWNS -> 2; case NATIONS -> 3;
            case MEMBER,PLAYER,RESIDENTS -> 4; default -> 0;
        };
        g.renderOutline(left+7,top+5,17,16,BORDER);
        boolean flagDrawn=data.hasUUID("flagNation")
                ? FlagRenderer.draw(g,true,data.getUUID("flagNation"),left+8,top+6,15,14)
                : data.hasUUID("subject") && FlagRenderer.draw(g,national(),data.getUUID("subject"),left+8,top+6,15,14);
        if (!flagDrawn) g.blit(SEALS,left+11,top+8,(float)(seal*10),0,10,10,50,10);
        g.drawString(font,trim(label(data.getString("title")).getString(),panelWidth-(query.view()==View.HOME?228:168)),left+30,top+9,GOLD,false);
        g.fill(left+5,bottom-24,left+panelWidth-5,bottom-23,0xff4a5350);
        if(editing==null && data.contains("total")) {
            int start=left+(rows().size()>visible?70:10);
            g.drawString(font,Component.translatable("hn.panel.records",data.getInt("total")),start,bottom-15,MUTED,false);
        }
        if(editing!=null) {
            g.drawString(font,tr("act_"+editing.name().toLowerCase(Locale.ROOT)),left+9,top+52,GOLD,false);
            if(!editing.input.isEmpty()) g.drawString(font,tr(editing.input),left+9,top+66,MUTED,false);
        } else {
            if(query.view()!=View.HOME) {
                if((query.view()==View.TOWN_INDUSTRY || query.view()==View.NATION_INDUSTRY) && data.contains("charts", Tag.TAG_COMPOUND)) {
                    drawIndustryCharts(g, left + 7, body - 86, panelWidth - 14, 82, data.getCompound("charts"));
                }
                drawRows(g,mx,my);
            }
            int pages=data.getInt("pages");
            if(pages>1) g.drawCenteredString(font,(data.getInt("page")+1)+" / "+pages,width/2,bottom-16,MUTED);
        }
        if(!feedback.getString().isEmpty()) {
            String msg=trim(feedback.getString(),panelWidth-24);
            g.fill(left+5,bottom-39,left+panelWidth-5,bottom-25,0xff253234);
            g.drawString(font,msg,left+9,bottom-36,ok?0xff95d8ad:0xffffa697,false);
            if(my>=bottom-39 && my<bottom-25) setTooltipForNextRenderPass(font.split(feedback,panelWidth-20));
        }
        super.render(g,mx,my,partial);
    }
    private void drawRows(GuiGraphics g,int mx,int my) {
        var rows=rows(); int x=left+7,w=panelWidth-14; int[] widths=weights();
        if(rows.isEmpty()) g.drawCenteredString(font,tr("empty"),width/2,body+5,MUTED);
        for(int slot=0;slot<visible && offset+slot<rows.size();slot++) {
            int i=offset+slot,y=body+slot*STEP; var r=rows.getCompound(i);
            boolean hover=mx>=x && mx<x+w && my>=y && my<y+STEP-1;
            g.fill(x,y,x+w,y+STEP-1,hover?0xff3d4a4b:i%2==0?0xff2a3335:0xff252d30);
            int rank=data.getInt("page")*query.size()+i;
            String rowPartyId = r.getString("partyId");
            String rowPartyCol = r.contains("partyColor")
                    ? ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(rowPartyId, r.getString("partyColor"))
                    : "";
            int accent = !rowPartyCol.isEmpty()
                    ? (0xFF000000 | dev.zeorez.historicalnations.party.PartyColorUtil.parseRgb(rowPartyCol, GOLD))
                    : (directory() && query.sort()!=Sort.NAME && rank<3 ? new int[]{GOLD,0xffbbc4c8,0xffc49270}[rank]:0xff506568);
            g.fill(x,y,x+2,y+STEP-1,accent);
            var cells=r.getList("cells",Tag.TAG_STRING); int used=0;
            for(int j=0;j<cells.size();j++) {
                int at=x+w*used/100,end;
                if(cells.size()==1) end=x+w; else { used+=widths[j]; end=x+w*used/100; }
                int start=at+4;
                if (j==0 && directory() && r.hasUUID("id") &&
                        FlagRenderer.draw(g,query.view()==View.NATIONS,r.getUUID("id"),start,y+2,19,13)) start+=23;
                if(j==0 && r.hasUUID("head")) {
                    var id=r.getUUID("head");
                    String rowName = cells.size() > 0 ? cells.getString(0) : "";
                    PlayerSkinResolver.drawFace(g, minecraft, id, rowName.startsWith("@") ? "" : rowName, start, y + 2, 13);
                    start+=17;
                } else if (j==0 && (r.contains("partyLogoHash") || r.contains("openPartyProfile") || r.contains("openPartyCustomize"))) {
                    PartyLogoRenderer.drawPartyLogoOrFallback(
                            g, font, null, rowPartyId, r.getString("partyLogoHash"),
                            r.getString("partyIdeology"), r.getString("partyAbbr"),
                            rowPartyCol.isEmpty() ? "#D6B870" : rowPartyCol,
                            start, y + 2, 13, dev.zeorez.historicalnations.core.PoliticsConfig.customLogosEnabled());
                    start += 17;
                }
                String raw=cells.getString(j),value=label(raw).getString();
                int color=j==1 && cells.getString(0).equals("@rating") && !raw.startsWith("@") ? GOLD :
                        raw.equals("@online")?0xff91d2ad:raw.equals("@offline")?MUTED:j==0?CREAM:0xffc7d3d4;
                if(j==0 && !rowPartyCol.isEmpty()) {
                    color = dev.zeorez.historicalnations.party.PartyColorUtil.readableLabelOnDark(
                            dev.zeorez.historicalnations.party.PartyColorUtil.parseRgb(rowPartyCol, CREAM));
                }
                g.drawString(font,trim(value,end-start-2),start,y+5,color,false);
                if(hover && mx>=at && mx<end && font.width(value)>end-start-2)
                    setTooltipForNextRenderPass(font.split(label(raw),Math.max(100,panelWidth-28)));
            }
            if((directory() && r.hasUUID("id")) || (query.view()==View.TOWN_MARKET && r.contains("shopX"))) {
                int pinX=x+w-15;
                boolean hoverPin=hover && mx>=pinX && mx<x+w-2;
                g.drawString(font,"⌖",pinX+3,y+5,hoverPin?GOLD:MUTED,false);
                if(hoverPin) setTooltipForNextRenderPass(font.split(Component.translatable("hn.map.view_on_map"),160));
            }
        }
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(super.mouseClicked(x,y,button)) return true;
        if(query.view()==View.HOME || editing!=null || button!=0 || x<left+7 || x>=left+panelWidth-7 || y<body || y>=body+visible*STEP) return false;
        int i=offset+(int)((y-body)/STEP);
        if(i>=rows().size()) return false;
        var r=rows().getCompound(i);
        if(r.hasUUID("workerId") && r.contains("workerOrder")) {
            var order=dev.zeorez.historicalnations.population.WorkerOrders.Order.valueOf(r.getString("workerOrder"));
            var id=r.getUUID("workerId");
            minecraft.setScreen(new ConfirmScreen(answer->{
                minecraft.setScreen(this);
                if(answer) {
                    var next=request(query.view(),query.target(),query.sort(),query.descending(),query.search(),query.page());
                    expected=next.serial();
                    PanelNetwork.CHANNEL.sendToServer(new PanelNetwork.WorkOrder(next,id,order));
                }
            },tr("confirm"),label(r.getList("cells",Tag.TAG_STRING).getString(1))));
            return true;
        }
        if(query.view()==View.TOWN_MARKET && r.contains("shopX")) {
            PoliticalMapScreen.openWithFocus(FocusKind.COORDS, null, r.getInt("shopX"), r.getInt("shopZ"), this);
            return true;
        }
        if(r.hasUUID("openIdeologySelector")) {
            openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.IDEOLOGY_SELECTOR, r.getUUID("openIdeologySelector"));
            return true;
        }
        if(r.hasUUID("openPoliticsOverview")) {
            openIdeologyScreen(dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, r.getUUID("openPoliticsOverview"));
            return true;
        }
        if(r.contains("openPartyCustomize")) {
            UUID natId = r.hasUUID("partyNationId") ? r.getUUID("partyNationId") : null;
            dev.zeorez.historicalnations.party.PartyBrandingNetwork.CHANNEL.sendToServer(
                    new dev.zeorez.historicalnations.party.PartyBrandingNetwork.RequestPartyScreenPacket(
                            natId, r.getString("openPartyCustomize"), true, false));
            return true;
        }
        if(r.contains("openPartyProfile")) {
            UUID natId = r.hasUUID("partyNationId") ? r.getUUID("partyNationId") : null;
            dev.zeorez.historicalnations.party.PartyBrandingNetwork.CHANNEL.sendToServer(
                    new dev.zeorez.historicalnations.party.PartyBrandingNetwork.RequestPartyScreenPacket(
                            natId, r.getString("openPartyProfile"), false, false));
            return true;
        }
        if(r.contains("editTravel")) { minecraft.setScreen(new TravelSettingsScreen(this,r));return true; }
        if(r.contains("travel")) { minecraft.setScreen(null);minecraft.player.connection.sendCommand(r.getString("travel"));return true; }
        if(r.contains("civic")) {
            var cells=r.getList("cells",Tag.TAG_STRING);
            minecraft.setScreen(new CivicConfirmation(this,cells.getString(0),cells.getString(1),r.getString("civic"),r.getString("prompt")));
            return true;
        }
        if(r.hasUUID("openFactoryGui")) {
            dev.zeorez.historicalnations.industry.FactoryNetwork.CHANNEL.sendToServer(
                    new dev.zeorez.historicalnations.industry.FactoryNetwork.ActionPacket(
                            r.getUUID("openFactoryGui"),
                            dev.zeorez.historicalnations.industry.FactoryNetwork.Action.REFRESH,
                            "", "", 0));
            return true;
        }
        if(r.hasUUID("warId")) {
            PeaceTreatyScreen.requestOpen(r.getUUID("warId"), this);
            return true;
        }
        if(r.hasUUID("id")) {
            int rowRight=left+panelWidth-7;
            if(directory() && x>=rowRight-16) {
                boolean isNat=r.getString("view").equals(View.NATION.name());
                PoliticalMapScreen.openWithFocus(isNat?FocusKind.NATION:FocusKind.TOWN,r.getUUID("id"),0,0,this);
                return true;
            }
            if(directory() && x>=left+7+(panelWidth-14)*78/100){
                if(r.contains("directoryTravel")){minecraft.setScreen(null);minecraft.player.connection.sendCommand(r.getString("directoryTravel"));}
                return true;
            }
            navigate(View.valueOf(r.getString("view")),r.getUUID("id"));
        }
        else if(r.contains("action")) {
            editing=OfficeActions.valueOf(r.getString("action")); draft=query.view()==View.MEMBER?query.target().toString():""; feedback=Component.empty();rebuildWidgets();
        }
        return true;
    }
    void refreshCivic() { send(request(query.view(),query.target(),query.sort(),query.descending(),query.search(),query.page())); }
    private void scrollRows(int step) { offset=Math.max(0,Math.min(Math.max(0,rows().size()-visible),offset+step)); }
    @Override public boolean mouseScrolled(double x,double y,double delta) {
        if(query.view()==View.HOME || editing!=null || delta==0) return false;
        int step=delta>0?-1:1, old=offset; scrollRows(step);
        if(old==offset) turnPage(step);
        return true;
    }
    @Override public void tick() {
        if(editor!=null) editor.tick();
        if(debounce>0 && --debounce==0) send(request(query.view(),query.target(),query.sort(),query.descending(),search,0));
    }
    private void drawIndustryCharts(GuiGraphics g, int x, int y, int w, int h, CompoundTag charts) {
        int half = (w - 6) / 2;
        // Left: 7-Day Verified Production Bar Chart
        g.fill(x, y, x + half, y + h, 0xFF232C2E);
        g.renderOutline(x, y, half, h, BORDER);
        g.drawString(font, Component.translatable("hn.industry.gui.chart_7d_title"), x + 5, y + 4, GOLD, false);
        long[] daily = charts.getLongArray("daily7d");
        long max = 0L;
        for (long v : daily) max = Math.max(max, v);
        if (daily.length < 7 || max <= 0L) {
            g.drawCenteredString(font, Component.translatable("hn.industry.gui.no_data"), x + half / 2, y + h / 2, MUTED);
        } else {
            int pl = x + 8, pr = x + half - 8, pb = y + h - 14, pt = y + 18;
            int ph = Math.max(8, pb - pt);
            g.fill(pl, pb, pr, pb + 1, BORDER);
            int sw = (pr - pl) / 7;
            int bw = Math.max(8, sw - 8);
            for (int i = 0; i < 7; i++) {
                int bh = (int) Math.round((daily[i] / (double) max) * ph);
                int bx = pl + i * sw + (sw - bw) / 2;
                g.fill(bx, pb - bh, bx + bw, pb, i == 6 ? GOLD : 0xFF7BC896);
                String lbl = i == 6 ? "0d" : ("-" + (6 - i));
                g.drawCenteredString(font, lbl, bx + bw / 2, pb + 3, MUTED);
            }
        }

        // Right: Sector / Town Distribution Horizontal Bars
        int rx = x + half + 6;
        g.fill(rx, y, rx + half, y + h, 0xFF232C2E);
        g.renderOutline(rx, y, half, h, BORDER);
        CompoundTag towns = charts.getCompound("towns");
        CompoundTag sectors = charts.getCompound("sectors");
        boolean useTowns = !towns.isEmpty();
        CompoundTag dist = useTowns ? towns : sectors;
        g.drawString(font, Component.translatable(useTowns ? "hn.industry.gui.chart_towns" : "hn.industry.gui.chart_sectors"), rx + 5, y + 4, GOLD, false);
        if (dist.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("hn.industry.gui.no_data"), rx + half / 2, y + h / 2, MUTED);
        } else {
            long maxV = 1L;
            List<Map.Entry<String, Long>> items = new ArrayList<>();
            for (String k : dist.getAllKeys()) {
                long v = useTowns ? dist.getLong(k) : dist.getInt(k);
                maxV = Math.max(maxV, v);
                items.add(Map.entry(k, v));
            }
            items.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            int rowY = y + 16;
            int barLeft = rx + half / 2;
            int barMaxW = Math.max(20, half / 2 - 28);
            for (int i = 0; i < Math.min(5, items.size()); i++) {
                var e = items.get(i);
                int bw = Math.max(2, (int) Math.round((e.getValue() / (double) maxV) * barMaxW));
                g.drawString(font, trim(e.getKey(), half / 2 - 8), rx + 5, rowY, CREAM, false);
                g.fill(barLeft, rowY + 1, barLeft + bw, rowY + 8, i == 0 ? GOLD : 0xFF7CA7C9);
                g.drawString(font, String.valueOf(e.getValue()), barLeft + bw + 3, rowY, MUTED, false);
                rowY += 12;
            }
        }
    }
    @Override public boolean isPauseScreen() { return false; }
}
