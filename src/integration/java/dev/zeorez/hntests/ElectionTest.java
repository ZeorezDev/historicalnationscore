package dev.zeorez.hntests;

import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.gui.PanelQuery;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import static dev.zeorez.hntests.PrototypeServerTest.check;

final class ElectionTest {
    private static void command(ServerPlayer p,String cmd,boolean success) throws Exception {
        // Earlier counting tests exercise the tally service. PhysicalElectionTest checks the player entry points.
        if(cmd.startsWith("election cast ") || cmd.startsWith("election municipal cast ")) {
            boolean local=cmd.startsWith("election municipal");
            var words=cmd.split(" ");var w=WorldRegistry.get(p.server);
            try {
                UUID subject=local?w.home(p.getUUID()).id():w.country(p.getUUID()).id();
                var field=Politics.class.getDeclaredField("root"); field.setAccessible(true);
                var s=((CompoundTag)field.get(w.politics)).getCompound(local?"municipal":"offices").getCompound(subject.toString());
                var cast=Politics.class.getDeclaredMethod("cast",MinecraftServer.class,UUID.class,UUID.class,boolean.class,CompoundTag.class,UUID.class,String.class,long.class,UUID.class);
                cast.setAccessible(true); cast.invoke(w.politics,p.server,p.getUUID(),subject,local,s,UUID.fromString(words[words.length-2]),words[words.length-1],System.currentTimeMillis(),new UUID(0,1));
                check(success,"Expected rejected test ballot");
            } catch(java.lang.reflect.InvocationTargetException | RuleViolation ex) { check(!success,"Unexpected rejected test ballot "+ex); }
            return;
        }
        int result=p.server.getCommands().getDispatcher().execute(cmd,p.createCommandSourceStack());
        check((result==1)==success,cmd+" returned "+result);
    }
    private static CompoundTag state(WorldRegistry w,UUID id) throws Exception {
        var m=Politics.class.getDeclaredMethod("office",UUID.class); m.setAccessible(true);
        return (CompoundTag)m.invoke(w.politics,id);
    }
    private static void closePhase(WorldRegistry w,UUID id,CompoundTag s,MinecraftServer server) throws Exception {
        s.getCompound("election").putLong("end",System.currentTimeMillis()-1);
        var m=Politics.class.getDeclaredMethod("advance",MinecraftServer.class,UUID.class,boolean.class,CompoundTag.class,long.class);
        m.setAccessible(true); m.invoke(w.politics,server,id,false,s,System.currentTimeMillis());
    }
    static void setup(PrototypeServerTest.Suite f) throws Exception {
        var w=WorldRegistry.get(f.server);
        var a=f.player("ElectionFounder"); var b=f.player("ElectionPremier"); var outsider=f.player("ElectionGuest");
        var town=w.createTown(a.getUUID(),"Senate City"); var n=w.createNation(a.getUUID(),"Electoral Republic");
        w.invitePlayer(a.getUUID(),b.getUUID()); w.answerTown(b.getUUID(),town,true);
        check(!w.politics.electionActive(n.id()) && w.isNationLeader(a.getUUID()),"legacy authority");
        command(b,"politics setup PRESIDENTIAL_REPUBLIC SOCIALISM",false);
        command(a,"politics setup PRESIDENTIAL_REPUBLIC NON_ALIGNED",true);
        command(a,"politics setup MILITARY_GOVERNMENT SOCIALISM",false);
        command(b,"politics party create Workers League",true);
        command(b,"politics party create Second Party",false);
        command(b,"politics party ideology SOCIALISM",true);
        var s=state(w,n.id());
        PoliticsConfig.RESIDENCE.set(0);
        f.server.getPlayerList().op(a.getGameProfile());
        command(a,"politics admin start "+n.id()+" integration",true);
        command(a,"election run",true); command(b,"election run",true); command(b,"election run",false);
        closePhase(w,n.id(),s,f.server);
        var e=s.getCompound("election");
        String cast="election cast "+e.getUUID("id")+" ";
        command(b,cast+b.getUUID(),true); command(b,cast+a.getUUID(),false); command(a,cast+a.getUUID(),true);
        command(outsider,cast+b.getUUID(),false);
        var panel=PoliticalPanel.page(b,PanelQuery.open(PanelQuery.View.BALLOT,n.id())).toString();
        check(!panel.contains("votes:") && !panel.contains("voters:"),"secret ballot");
        closePhase(w,n.id(),s,f.server);
        check(e.getBoolean("runoff"),"runoff created");
        command(a,cast+a.getUUID(),false);
        command(b,"election cast "+e.getUUID("id")+" "+b.getUUID(),true);
        if(Boolean.getBoolean("hn.test.interruptAfterVote")) {
            com.mojang.logging.LogUtils.getLogger().info("HN ELECTION CRASH FIXTURE: acknowledged ballot before autosave");
            Runtime.getRuntime().halt(0);
        }
        f.server.saveEverything(false,true,false);
    }
    static void war(PrototypeServerTest.Suite f) throws Exception {
        var w=WorldRegistry.get(f.server);
        var n=w.namedNation("Germany"); var town=w.namedTown("Berlin");
        var mayor=f.a; var successor=f.player("WarCabinet");
        check(w.isNationLeader(mayor.getUUID()) && !w.politics.electionActive(n.id()),"v11 legacy government");
        check(w.wars.isNationInOngoingWar(n.id()),"v11 active war restored");
        var before=new CompoundTag(); w.wars.save(before);
        var links=w.territoryLocations(town.id()).stream().map(w::territory).toList();
        w.invitePlayer(mayor.getUUID(),successor.getUUID()); w.answerTown(successor.getUUID(),town,true);
        command(mayor,"politics setup PRESIDENTIAL_REPUBLIC NON_ALIGNED",true);
        f.server.getPlayerList().op(mayor.getGameProfile());
        PoliticsConfig.RESIDENCE.set(0);
        var s=state(w,n.id());
        for(var candidate:java.util.List.of(successor,mayor)) {
            command(mayor,"politics admin start "+n.id()+" war fixture",true);
            command(candidate,"election run",true);
            closePhase(w,n.id(),s,f.server);
            var e=s.getCompound("election");
            command(candidate,"election cast "+e.getUUID("id")+" "+candidate.getUUID(),true);
            closePhase(w,n.id(),s,f.server);
            var after=new CompoundTag(); w.wars.save(after);
            check(before.equals(after),"war, occupations, alliances and draft terms survive handover");
            check(w.isNationLeader(candidate.getUUID()),"wartime executive");
            check(links.equals(w.territoryLocations(town.id()).stream().map(w::territory).toList()),"wartime claim owners unchanged");
        }
        PoliticsConfig.LOCAL.set(true);
        command(mayor,"election municipal enable",true); command(successor,"election municipal run",true);
        var field=Politics.class.getDeclaredField("root"); field.setAccessible(true);
        var local=((CompoundTag)field.get(w.politics)).getCompound("municipal").getCompound(town.id().toString());
        var advance=Politics.class.getDeclaredMethod("advance",MinecraftServer.class,UUID.class,boolean.class,CompoundTag.class,long.class);
        advance.setAccessible(true);
        var e=local.getCompound("election"); e.putLong("end",System.currentTimeMillis()-1);
        advance.invoke(w.politics,f.server,town.id(),true,local,System.currentTimeMillis());
        command(successor,"election municipal cast "+e.getUUID("id")+" "+successor.getUUID(),true);
        e.putLong("end",System.currentTimeMillis()-1);
        advance.invoke(w.politics,f.server,town.id(),true,local,System.currentTimeMillis());
        check(local.hasUUID("pendingMayor") && town.mayor().equals(w.namedTown("Berlin").mayor()),"claimed mayor transfer stays pending");
        command(mayor,"election municipal transfer",false);
    }
    static void verify(PrototypeServerTest.Suite f) throws Exception {
        var w=WorldRegistry.get(f.server);
        var a=f.player("ElectionFounder"); var b=f.player("ElectionPremier");
        var n=w.namedNation("Electoral Republic"); var s=state(w,n.id()); var e=s.getCompound("election");
        check(e.getBoolean("runoff") && e.getCompound("voters").size()==1,"persisted in-flight ballot");
        command(b,"election cast "+e.getUUID("id")+" "+b.getUUID(),false);
        closePhase(w,n.id(),s,f.server);
        check(w.isNationLeader(b.getUUID()) && !w.isNationLeader(a.getUUID()),"executive authority transferred");
        check(w.namedTown("Senate City").mayor().equals(a.getUUID()),"town ownership preserved");
        check(s.getString("ideology").equals("SOCIALISM") && s.getString("government").equals("PRESIDENTIAL_REPUBLIC"),"independent ideology");
        w.setNationColor(b.getUUID(),0x555555);
        try { w.setNationColor(a.getUUID(),0); throw new AssertionError("former leader retained permission"); } catch(RuleViolation expected) {}
        command(b,"politics reform CONSTITUTIONAL_MONARCHY SOCIALISM",true);
        command(a,"politics admin approve "+n.id()+" integration",true);
        command(a,"politics admin start "+n.id()+" integration",true);
        command(b,"election run",true); closePhase(w,n.id(),s,f.server);
        var monarch=s.getUUID("monarch");
        closePhase(w,n.id(),s,f.server);
        check(s.getUUID("monarch").equals(monarch) && s.getCompound("history").getCompound(s.getString("latest")).getString("status").equals("REPEAT"),"empty election");
        command(a,"politics party create Civic League",true);
        String party=s.getCompound("parties").getAllKeys().stream().filter(k->s.getCompound("parties").getCompound(k).getUUID("leader").equals(a.getUUID())).findFirst().orElseThrow();
        PoliticsConfig.RESIDENCE.set(0);
        for(String regime:java.util.List.of("CONSTITUTIONAL_MONARCHY","PARLIAMENTARY_REPUBLIC","ONE_PARTY_STATE")) {
            var incumbent=w.leader(n).equals(a.getUUID())?a:b;
            if(!regime.equals(s.getString("government"))) {
                command(incumbent,"politics reform "+regime+" CONSERVATISM",true);
                command(a,"politics admin approve "+n.id()+" test",true);
            }
            if(regime.equals("ONE_PARTY_STATE")) command(incumbent,"politics official "+party,true);
            command(a,"politics admin start "+n.id()+" test",true);
            command(a,"election run",true);
            closePhase(w,n.id(),s,f.server);
            var ballot=s.getCompound("election");
            var key=regime.equals("ONE_PARTY_STATE")?a.getUUID().toString():party;
            String ballotCommand="election cast "+ballot.getUUID("id")+" "+key;
            if(regime.equals("ONE_PARTY_STATE")) command(b,ballotCommand,false);
            command(a,ballotCommand,true);
            closePhase(w,n.id(),s,f.server);
            check(w.leader(n).equals(a.getUUID()),regime+" elected leader");
            if(regime.equals("CONSTITUTIONAL_MONARCHY")) check(s.getUUID("monarch").equals(monarch),"head of state preserved");
        }
        command(a,"politics reform ABSOLUTE_MONARCHY MONARCHISM",true);
        command(a,"politics admin approve "+n.id()+" test",true);
        command(a,"politics admin start "+n.id()+" test",false);
        command(a,"politics heir "+b.getUUID(),true);
        command(a,"politics abdicate",true);
        check(w.leader(n).equals(b.getUUID()) && s.getUUID("monarch").equals(b.getUUID()),"succession");
        command(b,"politics reform MILITARY_GOVERNMENT NATIONALISM",true);
        command(a,"politics admin approve "+n.id()+" test",true);
        command(b,"politics appoint "+a.getUUID(),true);
        check(w.leader(n).equals(a.getUUID()),"military succession");
        command(a,"election municipal enable",false);
        PoliticsConfig.LOCAL.set(true);
        command(a,"election municipal enable",true); command(b,"election municipal run",true);
        var field=Politics.class.getDeclaredField("root"); field.setAccessible(true);
        var local=((CompoundTag)field.get(w.politics)).getCompound("municipal").getCompound(n.capitalTown().toString());
        var advance=Politics.class.getDeclaredMethod("advance",MinecraftServer.class,UUID.class,boolean.class,CompoundTag.class,long.class);
        advance.setAccessible(true);
        var municipal=local.getCompound("election"); municipal.putLong("end",System.currentTimeMillis()-1);
        advance.invoke(w.politics,f.server,n.capitalTown(),true,local,System.currentTimeMillis());
        command(b,"election municipal cast "+municipal.getUUID("id")+" "+b.getUUID(),true);
        municipal.putLong("end",System.currentTimeMillis()-1); advance.invoke(w.politics,f.server,n.capitalTown(),true,local,System.currentTimeMillis());
        check(w.namedTown("Senate City").mayor().equals(b.getUUID()) && w.leader(n).equals(a.getUUID()),"municipal and national authority independent");
    }
}
