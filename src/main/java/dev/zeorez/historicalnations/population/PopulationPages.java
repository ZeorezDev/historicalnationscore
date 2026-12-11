package dev.zeorez.historicalnations.population;

import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.gui.PanelQuery;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.*;
import java.util.*;
import static dev.zeorez.historicalnations.population.PopulationData.*;

public final class PopulationPages {
    private static CompoundTag row(String label,String value) {
        var cells=new ListTag(); cells.add(StringTag.valueOf(label)); cells.add(StringTag.valueOf(value));
        var tag=new CompoundTag(); tag.put("cells",cells); return tag;
    }
    public static boolean build(ServerPlayer player,PanelQuery q,CompoundTag out,ListTag rows) {
        boolean jobs=q.view()==PanelQuery.View.TOWN_WORKFORCE || q.view()==PanelQuery.View.NATION_WORKFORCE;
        boolean national=q.view()==PanelQuery.View.NATION_POPULATION || q.view()==PanelQuery.View.NATION_WORKFORCE;
        if(!jobs && !national && q.view()!=PanelQuery.View.TOWN_POPULATION) return false;
        var world=WorldRegistry.get(player.server); var data=PopulationData.get(player.server);
        var towns=new HashSet<UUID>(); var id=q.target();
        if(id==null) return true;
        List<Town> group;
        if(national) {
            var n=world.getNationById(id).orElse(null);
            if(n==null) return true;
            group=world.getNationTowns(id); out.putString("title",n.name());
        } else {
            var t=world.getTownById(id).orElse(null);
            if(t==null) return true;
            group=List.of(t); out.putString("title",t.name());
        }
        out.putUUID("subject",id);
        if(jobs) {
            workforce(player,q,out,rows,data,group);
            return true;
        }
        var entries=new ArrayList<CompoundTag>(); long food=0,beds=0,players=0;
        long next=Long.MAX_VALUE; double debt=0; boolean arrival=false;
        for(var t:group) {
            arrival |= !PopulationService.available(player.server,data,t.id(),Use.ARRIVAL).isEmpty();
            debt+=Math.max(0,data.foodDebt.getOrDefault(t.id(),0d)); towns.add(t.id()); players+=world.members(t.id()).size();
            beds+=PopulationService.available(player.server,data,t.id(),Use.BED).size();
            food+=PopulationService.food(player.server,data,t.id(),false);
            next=Math.min(next,data.nextArrival.getOrDefault(t.id(),Long.MAX_VALUE));
        }
        var workforce=new Workforce.Summary();
        var counts=new EnumMap<Role,Integer>(Role.class);
        long since=System.currentTimeMillis()-86400000L; int dead=0,homeless=0,recentDeaths=0,growth=0;
        for(var c:data.citizens.values()) if(towns.contains(c.town)) {
            workforce.count(c);
            if(c.arrived>=since) growth++;
            if(c.state==State.DECEASED) { dead++; if(c.died>=since) recentDeaths++; }
            else { counts.merge(c.role,1,Integer::sum); if(c.home==null) homeless++; }
        }
        if(q.search().isEmpty()) {
            long npc=counts.values().stream().mapToLong(Integer::longValue).sum();
            entries.add(row("@population_players",""+players)); entries.add(row("@population_npc",""+npc));
            entries.add(row("@population_total",""+(npc+players)));
            for(var role:Role.values()) entries.add(row("@population_"+role.name().toLowerCase(Locale.ROOT),""+counts.getOrDefault(role,0)));
            entries.add(row("@population_adults",""+workforce.adult));
            entries.add(row("@population_available",""+workforce.available));
            entries.add(row("@population_unemployed",""+workforce.unemployed));
            entries.add(row("@population_employed",""+workforce.employed));
            workforce.professions.forEach((name,count)->entries.add(row(name,""+count)));
            entries.add(row("@population_beds",""+beds)); entries.add(row("@population_homeless",""+homeless));
            entries.add(row("@population_food",""+food)); entries.add(row("@population_deaths",""+dead));
            double hourly=counts.getOrDefault(Role.CHILD,0)*PopulationConfig.CHILD.get()
                    +(npc-counts.getOrDefault(Role.CHILD,0))*PopulationConfig.ADULT.get();
            entries.add(row("@population_daily",String.format(Locale.ROOT,"%.1f",hourly*24)));
            if(hourly>0) entries.add(row("@population_hours",String.format(Locale.ROOT,"%.1f",Math.max(0,food-debt)/hourly)));
            entries.add(row("@population_growth",String.valueOf(growth-recentDeaths)));
            if(!national) {
                String status=!arrival?"arrival":beds==0?"housing":food<=debt?"food":
                        !PopulationService.room(data,id)?"quota":"ready";
                entries.add(row("@population_immigration","@population_status_"+status));
            }
            if(next!=Long.MAX_VALUE) entries.add(row("@population_next",""+(Math.max(0,next-data.onlineMillis)+59999)/60000));
        }
        String query=q.search().toLowerCase(Locale.ROOT);
        for(var c:data.citizens.values()) if(towns.contains(c.town)
                && (c.name.toLowerCase(Locale.ROOT).contains(query) || c.id.toString().contains(query))) {
            entries.add(row(c.name+" · "+c.id,c.role+" · "+c.state));
        }
        paginate(q,out,rows,entries);
        return true;
    }
    private static void workforce(ServerPlayer player,PanelQuery q,CompoundTag out,ListTag rows,
                                  PopulationData data,List<Town> group) {
        var entries=new ArrayList<CompoundTag>();
        var totals=new Workforce.Summary();
        var search=q.search().toLowerCase(Locale.ROOT);
        for(var town:group) for(var c:data.byTown.getOrDefault(town.id(),List.of())) totals.count(c);
        if(search.isEmpty()) {
            entries.add(row("@population_adults",""+totals.adult));
            entries.add(row("@population_available",""+totals.available));
            entries.add(row("@population_unemployed",""+totals.unemployed));
            entries.add(row("@population_employed",""+totals.employed));
            totals.professions.forEach((key,count)->entries.add(row(key,""+count)));
        }
        for(var town:group) for(var c:data.byTown.getOrDefault(town.id(),List.of())) {
            if(c.state==State.DECEASED || c.role==Role.CHILD || c.role==Role.RECRUIT) continue;
            var job=c.job;
            String title=job==null?"civilian":job.profession();
            if(!(c.name+" "+title+" "+town.name()+" "+c.id).toLowerCase(Locale.ROOT).contains(search)) continue;
            entries.add(row(c.name,job==null?"@population_civilian":title));
            if(job==null) continue;
            var employer=job.employer();
            boolean owner=employer.actor().equals(player.getUUID());
            var worker=WorkerOrders.loaded(player,c);
            String status=c.state.name().toLowerCase(Locale.ROOT);
            if(worker!=null) {
                if(!Workforce.permitted(player.serverLevel(),worker.blockPosition(),c.town,employer)) status="outside";
                else if(worker.isNoAi()) status="paused";
                else status=NativeWorkers.working(worker)?"working":"idle";
            }
            if(c.employmentEnded) status="dismissed";
            entries.add(row("@wf_status","@wf_"+status));
            if(!owner && !town.mayor().equals(player.getUUID())) continue;
            var online=player.server.getPlayerList().getPlayer(employer.actor());
            String actor=online==null?employer.actor().toString():online.getGameProfile().getName();
            entries.add(row(employer.municipal()?"@wf_municipal":"@wf_private",actor));
            entries.add(row("@wf_parcel",town.name()+" / "+employer.parcel().toString().substring(0,8)));
            entries.add(row("@wf_started",java.time.Instant.ofEpochMilli(job.started()).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()));
            if(!owner || worker==null || c.employmentEnded) continue;
            for(var order:WorkerOrders.Order.values()) {
                if(order==WorkerOrders.Order.RESUME && !worker.getPersistentData().getBoolean("HncWorkPause")
                        || order==WorkerOrders.Order.PAUSE && worker.isNoAi()) continue;
                var button=row(c.name,"@wf_"+order.name().toLowerCase(Locale.ROOT));
                button.putUUID("workerId",c.id);
                button.putString("workerOrder",order.name());
                entries.add(button);
            }
        }
        paginate(q,out,rows,entries);
    }
    private static void paginate(PanelQuery q,CompoundTag out,ListTag rows,List<CompoundTag> entries) {
        int pages=Math.max(1,(entries.size()+q.size()-1)/q.size());
        int page=Math.min(q.page(),pages-1);
        rows.addAll(entries.subList(page*q.size(),Math.min(entries.size(),(page+1)*q.size())));
        out.putInt("page",page); out.putInt("pages",pages);
    }
}
