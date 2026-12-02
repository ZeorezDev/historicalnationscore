package dev.zeorez.hntests;

import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.war.WarModels.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import java.util.UUID;
import static dev.zeorez.hntests.PrototypeServerTest.check;

final class TravelTest {
    private static void run(ServerPlayer p,String command)throws Exception {
        check(p.server.getCommands().getDispatcher().execute(command,p.createCommandSourceStack().withPermission(0))==1,command);
    }
    static void verify(PrototypeServerTest.Suite s,boolean restart)throws Exception {
        var d=WorldRegistry.get(s.server);var bank=Banking.get(s.server);var level=s.server.overworld();
        if(restart){
            var t=d.namedTown("Berlin");var n=d.namedNation("Germany");
            check(Travel.policy(d,new Travel.Target(false,t.id())).price()==12 && Travel.policy(d,new Travel.Target(true,n.id())).open(),"saved policies");
            check(bank.getTownBalance(t.id())==24 && bank.getNationBalance(n.id())==18,"saved transfers");
            var sp=d.townSpawn(t.id());
            s.a.setPos(sp.x(),sp.y(),sp.z());s.b.setPos(sp.x(),sp.y(),sp.z());
            s.checkBuild(s.a,s.b,true);
            var view=dev.zeorez.historicalnations.gui.PanelQuery.View.TOWN;
            var dossier=PoliticalPanel.page(s.b,dev.zeorez.historicalnations.gui.PanelQuery.open(view,t.id()));
            check(dossier.getList("rows",10).getCompound(0).getString("travel").endsWith(t.id().toString()),"dossier uses verified UUID route");
            return;
        }
        BlockPos berlin=new BlockPos(328,96,8);
        for(var p:java.util.List.of(s.a,s.b)){
            var pos=p==s.a?berlin:berlin.east(64);
            level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
            p.setPos(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5);GoldCosts.giveGold(p,200);
            run(p,"town create "+(p==s.a?"Berlin":"Belgrade"));run(p,"nation create "+(p==s.a?"Germany":"Yugoslavia"));
        }
        var town=d.namedTown("Berlin");var host=d.namedNation("Germany");var origin=d.namedNation("Yugoslavia");
        d.invitePlayer(s.b.getUUID(),s.c.getUUID());d.answerTown(s.c.getUUID(),d.home(s.b.getUUID()),true);
        s.command(s.c,"t spawn toggle","!mayor_only");s.command(s.c,"n spawn toggle","!leader_only");
        s.command(s.b,"town spawn Berlin","!spawn_restricted");run(s.a,"t spawn toggle");run(s.a,"t spawn price 0");
        run(s.b,"town spawn Berlin");check(s.b.blockPosition().equals(berlin),"free arrival");
        run(s.a,"t spawn price 12 TRY");run(s.a,"n spawn toggle");run(s.a,"n spawn price 18");
        var neutralPos=berlin.east(128);level.setBlockAndUpdate(neutralPos.below(),Blocks.STONE.defaultBlockState());
        s.d.setPos(neutralPos.getX()+0.5,neutralPos.getY(),neutralPos.getZ()+0.5);GoldCosts.giveGold(s.d,200);
        run(s.d,"town create Novi Sad");run(s.d,"t spawn toggle");run(s.d,"t spawn price 5");
        run(s.b,"town spawn Novi Sad");var independentQuote=Travel.pending(s.b);
        run(s.b,"nation invite Novi Sad");run(s.d,"nation accept Yugoslavia");
        s.command(s.b,"t spawn confirm "+independentQuote,"!travel_changed");
        run(s.b,"town spawn Novi Sad");check(Travel.pending(s.b)==null,"same nation town is free after joining");
        run(s.a,"t spawn");check(Travel.pending(s.a)==null,"domestic free");
        s.b.setPos(400,96,8);
        run(s.b,"t spawn Berlin");s.command(s.b,"t spawn confirm "+Travel.pending(s.b),"!insufficient_funds");
        check(!s.b.blockPosition().equals(berlin),"insufficient funds did not move");
        EconomyTest.operator(s.server,"give player HnBora 100 travel fixture");EconomyTest.operator(s.server,"give player HnCem 100 travel fixture");
        run(s.b,"t spawn Berlin");UUID stale=Travel.pending(s.b);run(s.a,"t spawn price 13");
        s.command(s.b,"t spawn confirm "+stale,"!travel_changed");run(s.a,"t spawn price 12");
        run(s.b,"t spawn Berlin");run(s.c,"town spawn Berlin");var first=Travel.pending(s.b);
        run(s.b,"t spawn confirm "+first);run(s.c,"t spawn confirm "+Travel.pending(s.c));s.command(s.b,"t spawn confirm "+first,"!travel_changed");
        run(s.b,"nation spawn Germany");run(s.b,"n spawn confirm "+Travel.pending(s.b));
        check(bank.getBalance(s.b.getUUID())==70 && bank.getBalance(s.c.getUUID())==88,"wallet accounting");
        run(s.b,"t spawn Berlin");var unsafe=Travel.pending(s.b);
        level.setBlockAndUpdate(berlin.below(),Blocks.LAVA.defaultBlockState());s.command(s.b,"t spawn confirm "+unsafe,"!spawn_obstructed");
        level.setBlockAndUpdate(berlin.below(),Blocks.STONE.defaultBlockState());
        run(s.b,"t spawn Berlin");var moved=Travel.pending(s.b);var sp=d.townSpawn(town.id());d.putTownSpawn(town.id(),null);
        s.command(s.b,"t spawn confirm "+moved,"!no_spawn");d.putTownSpawn(town.id(),sp);
        run(s.b,"t spawn Berlin");var warQuote=Travel.pending(s.b);
        var war=new WarRecord(UUID.randomUUID(),UUID.randomUUID(),host.id(),false,0,0,WarState.PREPARING);
        war.attackerNations.add(origin.id());d.wars.addWar(war);
        s.command(s.b,"t spawn confirm "+warQuote,"!travel_war");
        d.wars.putOccupation(war,new OccupiedChunk(sp.chunkLocation(),war.warId,town.id(),host.id(),origin.id(),s.b.getUUID(),0,false));
        s.command(s.a,"town spawn","!travel_war");d.wars.removeOccupation(war,sp.chunkLocation());
        s.command(s.b,"t spawn visit "+town.id(),"!travel_war");
        s.command(s.b,"n spawn visit "+host.id(),"!travel_war");
        for(var state:java.util.List.of(WarState.PREPARING,WarState.ACTIVE,WarState.PAUSED)){
            war.state=state;s.command(s.b,"town spawn Berlin","!travel_war");s.command(s.a,"n spawn Yugoslavia","!travel_war");
        }
        s.command(s.c,"town leave","!in_active_war");
        var settings=Travel.policy(d,new Travel.Target(false,town.id()));
        s.command(s.a,"town spawn configure "+town.id()+" "+(settings.revision()-1)+" true 0 TRY","!travel_changed");
        s.command(s.a,"town spawn price 1 NOSUCH","!unknown_currency");
        war.state=WarState.CONCLUDED;run(s.b,"n spawn Germany");
        Travel.tag(s.b);s.command(s.b,"n spawn confirm "+Travel.pending(s.b),"!travel_combat");
        check(bank.getTownBalance(town.id())==24 && bank.getNationBalance(host.id())==18,"rejections preserve ledger");
        s.server.saveEverything(false,true,false);
    }
}
