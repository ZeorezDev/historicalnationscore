package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import java.time.Instant;
import java.util.*;

final class CivicPage {
    static boolean supports(View view) {
        return switch(view) { case GOVERNMENT,PARTIES,BALLOT,RESULTS,LOCAL_BALLOT,LOCAL_RESULTS,POLITICS_ADMIN -> true; default -> false; };
    }
    private static CompoundTag row(String label,String value) {
        var r=new CompoundTag(); var cells=new ListTag();
        cells.add(StringTag.valueOf(label)); cells.add(StringTag.valueOf(value)); r.put("cells",cells); return r;
    }
    private static void link(List<CompoundTag> list,String label,View view,UUID id) {
        var r=row(label,">"); r.putUUID("id",id); r.putString("view",view.name()); list.add(r);
    }
    private static void action(List<CompoundTag> list,String label,String value,String cmd,String hint) {
        var r=row(label,value); r.putString("civic",cmd); r.putString("prompt",hint); list.add(r);
    }
    private static void admin(WorldRegistry w,PanelQuery q,CompoundTag out,ListTag rows) {
        out.putString("title","Election administration");
        var nations=w.nations().stream().sorted(Comparator.comparing(n->n.name())).toList();
        if(q.target()==null) {
            int pages=Math.max(1,(nations.size()+q.size()-1)/q.size());
            int page=Math.min(q.page(),pages-1);
            out.putInt("pages",pages); out.putInt("page",page);
            for(var n:nations.subList(page*q.size(),Math.min(nations.size(),(page+1)*q.size()))) {
                var r=row(n.name(),w.politics.office(n.id()).getString("government")); r.putUUID("id",n.id());
                r.putString("view",View.POLITICS_ADMIN.name()); rows.add(r);
            }
            return;
        }
        var n=w.getNationById(q.target()).orElse(null);
        if(n==null) return;
        var s=w.politics.office(n.id()); var items=new ArrayList<CompoundTag>();
        items.add(row(n.name(),s.getString("government"))); items.add(row("Proposed reform",s.getString("proposal")));
        items.add(row("Latest intervention",s.getString("lastIntervention")));
        String id=" "+n.id();
        for(String op:List.of("start","cancel","approve","inactive"))
            action(items,op,n.name(),"politics admin "+op+id,"Reason for intervention");
        rows.addAll(items);
    }
    private static String date(long ms) { return ms==0?"—":Instant.ofEpochMilli(ms).toString(); }
    private static String name(ServerPlayer viewer,UUID id) {
        return viewer.server.getProfileCache().get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString());
    }
    private static String pct(int votes,int total) {
        return String.format(Locale.ROOT,"%d (%.1f%%)",votes,total==0?0:100.0*votes/total);
    }
    static void build(ServerPlayer p,WorldRegistry w,PanelQuery q,CompoundTag out,ListTag rows) {
        var view=q.view(); boolean local=view==View.LOCAL_BALLOT || view==View.LOCAL_RESULTS;
        UUID actor=p.getUUID();
        var town=w.getPlayerTown(actor).orElse(null);
        var nation=w.getPlayerNation(actor).orElse(null);
        UUID id=q.target()!=null?q.target():local?(town==null?null:town.id()):(nation==null?null:nation.id());
        boolean member=local?town!=null && town.id().equals(id):nation!=null && nation.id().equals(id);
        if(view==View.POLITICS_ADMIN && p.hasPermissions(3)) { admin(w,q,out,rows); return; }
        if(view==View.POLITICS_ADMIN || id==null || (local?!w.towns.containsKey(id):!w.nations.containsKey(id)) || !PoliticsConfig.ENABLED.get()) {
            out.putString("title","No political register"); return;
        }
        var s=local?w.politics.root.getCompound("municipal").getCompound(id.toString()):w.politics.office(id);
        var e=s.getCompound("election");
        List<CompoundTag> list=new ArrayList<>();
        out.putString("title",(local?w.towns.get(id).name():w.nations.get(id).name())+" / "+view.name().replace('_',' '));
        switch(view) {
            case GOVERNMENT -> {
                list.add(row("Government",s.contains("government")?s.getString("government"):"Legacy administration"));
                list.add(row("State ideology",s.contains("ideology")?s.getString("ideology"):"NON_ALIGNED"));
                list.add(row("Head of government",name(p,w.leader(w.nations.get(id)))));
                list.add(row("Head of state",name(p,s.hasUUID("monarch")?s.getUUID("monarch"):w.leader(w.nations.get(id)))));
                list.add(row("Ruling party",s.getCompound("parties").getCompound(s.getString("ruling")).getString("name")));
                var parl = w.parliaments.getByNation(id);
                if (parl != null) {
                    list.add(row("Parliament", parl.name + " (" + parl.filledSeatCount() + "/" + parl.totalSeats + " seats)"));
                    list.add(row("Cabinet", parl.cabinet.status.name() + (parl.cabinet.primeMinisterId != null ? " · PM: " + name(p, parl.cabinet.primeMinisterId) : "")));
                    list.add(row("Active Laws", "" + parl.laws.stream().filter(l -> !l.repealed).count()));
                }
                list.add(row("Next election",date(s.getLong("next"))));
                list.add(row("Nation ID",id.toString()));
                link(list,"Political parties",View.PARTIES,id); link(list,"Election ballot",View.BALLOT,id);
                link(list,"Previous results",View.RESULTS,id);
                if(p.hasPermissions(3)) link(list,"Election administration",View.POLITICS_ADMIN,id);
                if(member && w.isNationLeader(actor))
                    action(list,s.contains("government")?"Propose reform":"Configure government","Government + ideology",
                            s.contains("government")?"politics reform":"politics setup","Government type and ideology");
            }
            case PARTIES -> {
                var parties=s.getCompound("parties"); var mine=Politics.membership(s,actor);
                if(member && mine==null) action(list,"Create a party","Free","politics party create","Party name");
                for(String key:parties.getAllKeys().stream().sorted().toList()) {
                    var party=parties.getCompound(key);
                    var parl = w.parliaments.getByNation(id);
                    String parlBadge = "";
                    if (parl != null) {
                        int seats = parl.partySeats(key);
                        String st = parl.partyStatus(key).name().replace('_', ' ');
                        parlBadge = " [" + st + " · " + seats + "/" + parl.totalSeats + " seats]";
                    }
                    String label=party.getString("name")+" ("+party.getString("abbreviation")+")"+parlBadge;
                    var details=row(label,party.getString("ideology")+" / "+name(p,party.getUUID("leader"))+" / "+party.getCompound("members").size()+" members");
                    details.putString("partyColor",party.getString("color")); list.add(details);
                    list.add(row("Emblem",party.getString("symbol"))); list.add(row("Party ID",key)); list.add(row("Founded",date(party.getLong("founded"))));
                    if(!party.getString("description").isBlank()) list.add(row("Manifesto",party.getString("description")));
                    if(member && mine==null) action(list,"Join",label,"politics party join "+key,"");
                }
                if(member && mine!=null) {
                    boolean leader=mine.getUUID("leader").equals(actor);
                    if(leader) {
                        for(String v:List.of("name","abbreviation","description","color","symbol","ideology","leader"))
                            action(list,"Edit "+v,mine.getString("name"),"politics party "+v,v.equals("leader")?"New leader UUID":v);
                        action(list,"Dissolve party",mine.getString("name"),"politics party dissolve","");
                        if(w.isNationLeader(actor) && "ONE_PARTY_STATE".equals(s.getString("government")))
                            action(list,"Designate official party",mine.getString("name"),"politics official "+mine.getString("id"),"");
                    } else action(list,"Leave party",mine.getString("name"),"politics party leave","");
                }
            }
            case BALLOT,LOCAL_BALLOT -> {
                String cmd=local?"election municipal ":"election ";
                String phase=e.getString("phase");
                list.add(row("Election",phase.isEmpty()?"No active election":phase));
                list.add(row("Deadline (UTC)",date(e.getLong("end"))));
                if(e.contains("end")) list.add(row("Time remaining",Math.max(0,(e.getLong("end")-System.currentTimeMillis())/60000)+" min"));
                if(member && local && town.mayor().equals(actor) && s.hasUUID("pendingMayor"))
                    action(list,"Complete pending transfer",name(p,s.getUUID("pendingMayor")),cmd+"transfer","");
                if(member && local && s.isEmpty() && town.mayor().equals(actor))
                    action(list,"Enable municipal elections","Mayor election",cmd+"enable","");
                if(member && phase.equals("NOMINATIONS_OPEN"))
                    action(list,"Stand for election","Candidate statement",cmd+"run","Candidate statement");
                if(member && e.getCompound("voters").contains(actor.toString())) list.add(row("Ballot","Your vote has been recorded"));
                if(phase.equals("VOTING_OPEN")) list.add(row("Polling station","Visit a voting booth to seal your ballot."));
                list.add(row("Electoral roll",""+e.getCompound("roll").size()));
                var choices=e.getCompound("choices");
                for(String key:choices.getAllKeys().stream().sorted().toList()) {
                    var c=choices.getCompound(key);
                    list.add(row(c.getString("label"),c.getBoolean("withdrawn")?"Withdrawn":c.getString("ideology")));
                    if(!c.getString("statement").isEmpty()) list.add(row("Statement",c.getString("statement")));

                }
                link(list,"Election results",local?View.LOCAL_RESULTS:View.RESULTS,id);
            }
            case RESULTS,LOCAL_RESULTS -> {
                var history=s.getCompound("history");
                for(String key:history.getAllKeys().stream().sorted(Comparator.comparingLong((String k)->history.getCompound(k).getLong("date")).reversed()).toList()) {
                    var rec=history.getCompound(key); list.add(row(date(rec.getLong("date")),rec.getString("status")));
                    list.add(row("Winner",rec.getString("winner"))); list.add(row("Turnout",pct(rec.getInt("voted"),rec.getInt("eligible"))));
                    var choices=rec.getCompound("choices");
                    for(String k:choices.getAllKeys().stream().sorted().toList()) {
                        var c=choices.getCompound(k); list.add(row(c.getString("label"),pct(c.getInt("votes"),rec.getInt("voted"))));
                    }
                }
                if(history.isEmpty()) list.add(row("Election history","No completed elections"));
            }
            default -> {}
        }
        int pages=Math.max(1,(list.size()+q.size()-1)/q.size());
        int page=Math.min(q.page(),pages-1);
        out.putInt("page",page); out.putInt("pages",pages);
        list.subList(page*q.size(),Math.min(list.size(),(page+1)*q.size())).forEach(rows::add);
    }
}
