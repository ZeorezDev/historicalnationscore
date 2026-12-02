package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.api.Nation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraftforge.event.TickEvent;
import java.util.*;
import java.time.Instant;

public final class Politics {
    public enum Government {
        PRESIDENTIAL_REPUBLIC, PARLIAMENTARY_REPUBLIC, CONSTITUTIONAL_MONARCHY,
        ABSOLUTE_MONARCHY, ONE_PARTY_STATE, MILITARY_GOVERNMENT;
        boolean ballots() { return this != ABSOLUTE_MONARCHY && this != MILITARY_GOVERNMENT; }
        boolean lists() { return this == PARLIAMENTARY_REPUBLIC || this == CONSTITUTIONAL_MONARCHY; }
    }
    public enum Emblem { STAR, WHEAT, BOOK, HAMMER, GEAR, TREE, SUN, SHIELD }
    public enum Ideology { LIBERALISM, CONSERVATISM, SOCIAL_DEMOCRACY, SOCIALISM, COMMUNISM, FASCISM, MONARCHISM, NATIONALISM, NON_ALIGNED }
    static final long HOUR = 3600000L;
    private final WorldRegistry world;
    CompoundTag root = new CompoundTag();
    Politics(WorldRegistry world) { this.world = world; }
    static void check(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }
    static CompoundTag child(CompoundTag parent, String key) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) parent.put(key,new CompoundTag());
        return parent.getCompound(key);
    }
    CompoundTag office(UUID id) { return root.getCompound("offices").getCompound(id.toString()); }
    CompoundTag requireOffice(UUID id) {
        CompoundTag state = office(id);
        check(state.contains("government"), "Configure the government first.");
        return state;
    }
    public String stateIdeology(UUID nation) { return office(nation).getString("ideology"); }
    public boolean electionActive(UUID nation) { return office(nation).contains("election"); }
    UUID executive(Nation n) {
        CompoundTag s = office(n.id());
        if (s.hasUUID("executive") && world.isPlayerCitizenOfNation(s.getUUID("executive"),n.id()))
            return s.getUUID("executive");
        return world.getTownById(n.capitalTown()).orElseThrow().mayor();
    }
    void joined(UUID player) {
        child(root,"joined").putLong(player.toString(),System.currentTimeMillis());
    }
    void leftTown(UUID player,UUID townId) {
        var state=root.getCompound("municipal").getCompound(townId.toString());
        var e=state.getCompound("election");
        if(e.getCompound("roll").contains(player.toString())) child(e,"disqualified").putBoolean(player.toString(),true);
        var choice=e.getCompound("choices").getCompound(player.toString());
        if(!choice.isEmpty()) choice.putBoolean("withdrawn",true);
        if(state.hasUUID("pendingMayor") && state.getUUID("pendingMayor").equals(player)) state.remove("pendingMayor");
        root.getCompound("townJoined").remove(player.toString());
    }
    void departed(UUID player, UUID nation) {
        if (nation == null) return;
        CompoundTag state = office(nation);
        CompoundTag party = membership(state,player);
        if (party != null) {
            var members = party.getCompound("members");
            members.remove(player.toString());
            if (party.getUUID("leader").equals(player)) {
                var next = members.getAllKeys().stream().sorted().findFirst();
                if (next.isPresent()) party.putUUID("leader",UUID.fromString(next.get()));
                else {
                    String id=party.getString("id");
                    state.getCompound("parties").remove(id);
                    if (id.equals(state.getString("ruling"))) state.remove("ruling");
                }
            }
        }
        if(state.hasUUID("monarch") && state.getUUID("monarch").equals(player)) {
            var n=world.nations.get(nation);
            UUID successor=state.hasUUID("heir")?state.getUUID("heir"):world.towns.get(n.capitalTown()).mayor();
            state.putUUID("monarch",successor); state.remove("heir");
            if("ABSOLUTE_MONARCHY".equals(state.getString("government"))) state.putUUID("executive",successor);
        }
        for (String key : List.of("executive","monarch","heir"))
            if (state.hasUUID(key) && player.equals(state.getUUID(key))) state.remove(key);
        child(root,"joined").remove(player.toString());
        var election=state.getCompound("election");
        if(election.getCompound("roll").contains(player.toString())) child(election,"disqualified").putBoolean(player.toString(),true);
        for (String key : List.copyOf(election.getCompound("choices").getAllKeys())) {
            var choice=election.getCompound("choices").getCompound(key);
            if (choice.getUUID("player").equals(player)) choice.putBoolean("withdrawn",true);
        }
    }
    void configure(Nation n, UUID actor, Government g, Ideology ideology, boolean reform) {
        var s=child(child(root,"offices"),n.id().toString());
        check(reform == s.contains("government"), "Government already configured or first setup required.");
        check(!s.contains("election"), "An election is active.");
        UUID leader=executive(n);
        s.putString("government",g.name());
        s.putString("ideology",ideology.name());
        s.putUUID("executive",leader);
        s.putLong("installed",System.currentTimeMillis());
        if (g==Government.CONSTITUTIONAL_MONARCHY || g==Government.ABSOLUTE_MONARCHY) {
            if (!s.hasUUID("monarch")) s.putUUID("monarch",leader);
        } else { s.remove("monarch"); s.remove("heir"); }
        s.remove("proposal");
        s.putLong("next",g.ballots()?System.currentTimeMillis()+PoliticsConfig.TERM.get()*24L*HOUR:0);
        world.setDirty();
    }
    static CompoundTag membership(CompoundTag s, UUID player) {
        var parties=s.getCompound("parties");
        for (String id:parties.getAllKeys()) {
            var p=parties.getCompound(id);
            if (p.getCompound("members").contains(player.toString())) return p;
        }
        return null;
    }
    void party(Nation nation, UUID actor, String action, String value) {
        check(PoliticsConfig.PARTIES.get(),"Political parties are disabled.");
        var s=requireOffice(nation.id());
        var parties=child(s,"parties");
        var mine=membership(s,actor);
        if (action.equals("create")) {
            check(mine==null && parties.size()<PoliticsConfig.LIMIT.get(),"Already a member or party limit reached.");
            String name=partyName(value,parties,"");
            var p=new CompoundTag();
            String id=UUID.randomUUID().toString();
            p.putString("id",id); p.putString("name",name); p.putString("ideology","NON_ALIGNED");
            p.putString("abbreviation",name.substring(0,Math.min(name.length(),4)).toUpperCase(Locale.ROOT));
            p.putString("symbol","STAR"); p.putString("color","D6B870"); p.putUUID("leader",actor); p.putLong("founded",System.currentTimeMillis());
            child(p,"members").putBoolean(actor.toString(),true);
            parties.put(id,p);
        } else if (action.equals("join")) {
            check(mine==null,"Leave your current party first.");
            var p=parties.getCompound(value);
            check(p.contains("id"),"Unknown party.");
            child(p,"members").putBoolean(actor.toString(),true);
        } else {
            check(mine!=null,"You have no party.");
            boolean leader=actor.equals(mine.getUUID("leader"));
            if (action.equals("leave")) {
                check(!leader,"Transfer leadership or dissolve the party first.");
                if(singleParty(s) && s.contains("election")) child(s.getCompound("election"),"disqualified").putBoolean(actor.toString(),true);
                mine.getCompound("members").remove(actor.toString());
            } else {
                check(leader && !s.contains("election"),"Party leadership and a closed election are required.");
                switch(action) {
                    case "leader" -> {
                        UUID successor=UUID.fromString(value);
                        check(mine.getCompound("members").contains(successor.toString()),"Select a party member.");
                        mine.putUUID("leader",successor);
                    }
                    case "name" -> mine.putString("name",partyName(value,parties,mine.getString("id")));
                    case "ideology" -> mine.putString("ideology",Ideology.valueOf(value.toUpperCase(Locale.ROOT)).name());
                    case "symbol" -> mine.putString("symbol",Emblem.valueOf(value.toUpperCase(Locale.ROOT)).name());
                    case "color" -> { check(value.matches("[0-9a-fA-F]{6}"),"Use six hexadecimal digits."); mine.putString("color",value); }
                    case "abbreviation" -> { check(value.matches("[\\p{L}0-9]{1,8}"),"Use 1–8 letters or digits."); mine.putString(action,value); }
                    case "description" -> { check(value.length()<=160,"Description exceeds 160 characters."); mine.putString(action,value); }
                    case "dissolve" -> {
                        parties.remove(mine.getString("id"));
                        if (mine.getString("id").equals(s.getString("ruling"))) s.remove("ruling");
                    }
                    default -> throw new IllegalArgumentException("Unknown party action.");
                }
            }
        }
        world.setDirty();
    }
    private static String partyName(String input, CompoundTag parties,String except) {
        String name=input.strip();
        check(name.matches("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} _-]{0,63}"),"Use a party name of 1–64 characters.");
        check(parties.getAllKeys().stream().noneMatch(k->!k.equals(except) && parties.getCompound(k).getString("name").equalsIgnoreCase(name)),"Party name already taken.");
        return name;
    }
    static void start(CompoundTag state, long now) {
        check(!state.contains("election"),"An election is already active.");
        var e=new CompoundTag();
        e.putUUID("id",UUID.randomUUID()); e.putLong("started",now); e.putString("phase","NOMINATIONS_OPEN");
        e.putLong("end",now+HOUR*PoliticsConfig.NOMINATE.get());
        state.put("election",e);
    }
    void nominate(UUID actor,String display,CompoundTag s,String statement,long now) {
        var e=s.getCompound("election");
        check(e.getString("phase").equals("NOMINATIONS_OPEN") && now<e.getLong("end"),"Nominations are closed.");
        check(statement.length()<=160,"Statement exceeds 160 characters.");
        var choices=child(e,"choices");
        var p=membership(s,actor);
        String id=actor.toString();
        String label=display;
        if (isLists(s)) {
            check(p!=null && p.getUUID("leader").equals(actor),"Only party leaders may submit a list.");
            id=p.getString("id"); label=p.getString("name");
        }
        if (singleParty(s)) check(p!=null && p.getString("id").equals(s.getString("ruling")),"Official party members only.");
        check(!choices.contains(id) && choices.size()<200,"Already nominated or ballot full.");
        var c=new CompoundTag(); c.putString("label",label); c.putUUID("player",actor);
        c.putString("ideology",p==null?"NON_ALIGNED":p.getString("ideology"));
        if(p!=null) c.putString("party",p.getString("id"));
        c.putString("statement",statement); choices.put(id,c); world.setDirty();
    }
    private static boolean singleParty(CompoundTag s) { return "ONE_PARTY_STATE".equals(s.getString("government")); }
    private static boolean isLists(CompoundTag s) {
        String g=s.getString("government");
        return g.equals("PARLIAMENTARY_REPUBLIC") || g.equals("CONSTITUTIONAL_MONARCHY");
    }
    private boolean eligible(UUID actor, UUID subject, boolean local) {
        return local ? subject.equals(world.playerTowns.get(actor)) : world.isPlayerCitizenOfNation(actor,subject);
    }
    void cast(MinecraftServer server,UUID actor, UUID subject, boolean local, CompoundTag s, UUID election,String choice,long now,UUID box) {
        var e=s.getCompound("election");
        check(e.hasUUID("id") && e.getUUID("id").equals(election) && e.getString("phase").equals("VOTING_OPEN") && now<e.getLong("end"),"This ballot has closed.");
        check(eligible(actor,subject,local) && !e.getCompound("disqualified").contains(actor.toString()) && e.getCompound("roll").contains(actor.toString()),"You are not on this electoral roll.");
        var votes=child(e,"voters");
        check(!votes.contains(actor.toString()),"You have already voted.");
        var c=e.getCompound("choices").getCompound(choice);
        check(c.hasUUID("player") && !c.getBoolean("withdrawn") && eligible(c.getUUID("player"),subject,local),"Invalid candidate.");
        if (!local) {
            var locks=child(root,"lastBallot");
            var lock=locks.getCompound(actor.toString());
            check(lock.getLong("until")<=e.getLong("started") || subject.toString().equals(lock.getString("nation")),"You have voted in an overlapping national election.");
            persistDeposit(server,subject,local,e,actor,choice,box);
            lock.putLong("until",e.getLong("end")); lock.putString("nation",subject.toString()); locks.put(actor.toString(),lock);
        }
        if(local) persistDeposit(server,subject,true,e,actor,choice,box);
        votes.putBoolean(actor.toString(),true);
        c.putInt("votes",c.getInt("votes")+1); world.politicalDataChanged();
    }
    private void persistDeposit(MinecraftServer server,UUID subject,boolean local,CompoundTag e,UUID actor,String choice,UUID box) {
        var pending=e.getCompound("pending").copy(); pending.remove(actor.toString());
        var boxes=e.getCompound("boxes").copy(); String key=box.toString(); boxes.putInt(key,boxes.getInt(key)+1);
        BallotCheckpoint.record(server,world,subject,local,e,actor,choice,pending,boxes);
        e.put("pending",pending); e.put("boxes",boxes);
    }
    private void openVoting(MinecraftServer server,UUID subject,boolean local,CompoundTag state,CompoundTag e,long now) {
        var roll=new CompoundTag();
        for (UUID voter:world.playerTowns.keySet()) {
            if (!eligible(voter,subject,local)) continue;
            if (singleParty(state)) {
                var p=membership(state,voter);
                if (p==null || !p.getString("id").equals(state.getString("ruling"))) continue;
            }
            if(e.getLong("end")-root.getCompound(local?"townJoined":"joined").getLong(voter.toString())<PoliticsConfig.RESIDENCE.get()*HOUR) continue;
            if(PoliticsConfig.PLAY.get()>0) {
                var online=server.getPlayerList().getPlayer(voter);
                int ticks=online==null?root.getCompound("playtime").getInt(voter.toString()):
                        online.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
                if (ticks<PoliticsConfig.PLAY.get()*72000L) continue;
            }
            roll.putBoolean(voter.toString(),true);
        }
        e.put("roll",roll); e.putString("phase","VOTING_OPEN");
        e.putLong("end",e.getLong("end")+PoliticsConfig.VOTE.get()*HOUR);
    }
    void advance(MinecraftServer server,UUID subject,boolean local,CompoundTag s,long now) {
        var e=s.getCompound("election");
        boolean defer=!local && !PoliticsConfig.WAR.get() && world.wars.isNationInOngoingWar(subject);
        if(defer && s.contains("election") && !e.getString("phase").equals("PAUSED")) {
            e.putString("warPhase",e.getString("phase")); e.putLong("remaining",Math.max(0,e.getLong("end")-now));
            e.putString("phase","PAUSED"); world.setDirty(); return;
        }
        if(!defer && e.contains("warPhase")) {
            e.putString("phase",e.getString("warPhase")); e.remove("warPhase"); e.putLong("end",now+e.getLong("remaining"));
            world.setDirty();
        }
        if (!s.contains("election")) {
            if(s.getLong("next")<=0 || now<s.getLong("next") || s.hasUUID("pendingMayor")) return;
            if (!local && (!PoliticsConfig.WAR.get() && world.wars.isNationInOngoingWar(subject) || singleParty(s) && s.getString("ruling").isEmpty())) return;
            start(s,now);
        } else {
            if("PAUSED".equals(e.getString("phase")) || now<e.getLong("end")) return;
            if(e.getString("phase").equals("NOMINATIONS_OPEN") && !e.getCompound("choices").isEmpty()) {
                openVoting(server,subject,local,s,e,now);
                if(now>=e.getLong("end")) finish(server,subject,local,s,e,now);
            } else finish(server,subject,local,s,e,now);
        }
        world.setDirty();
        server.overworld().getDataStorage().save();
    }
    public static void recover(MinecraftServer server) { BallotCheckpoint.recover(server,WorldRegistry.get(server)); }
    private void finish(MinecraftServer server,UUID subject,boolean local,CompoundTag s,CompoundTag e,long now) {
        var choices=e.getCompound("choices");
        int best=0;
        List<String> winners=new ArrayList<>();
        for(String id:choices.getAllKeys().stream().sorted().toList()) {
            var c=choices.getCompound(id);
            if(c.getBoolean("withdrawn") || !eligible(c.getUUID("player"),subject,local)) continue;
            int votes=c.getInt("votes");
            if(votes<=0 || votes<best) continue;
            if(votes>best) winners.clear();
            best=votes; winners.add(id);
        }
        if(winners.size()>1 && PoliticsConfig.RUNOFF_ENABLED.get() && !e.getBoolean("runoff")) {
            archive(s,e,"TIED",now);
            var finalists=new CompoundTag();
            for(String id:winners) {
                var copy=choices.getCompound(id).copy(); copy.remove("votes"); finalists.put(id,copy);
            }
            e.put("choices",finalists); e.remove("voters"); e.remove("pending"); e.remove("boxes"); e.putBoolean("runoff",true);
            e.putUUID("id",UUID.randomUUID()); e.putLong("end",now+PoliticsConfig.RUNOFF.get()*HOUR);
            return;
        }
        String result=winners.size()==1?"COMPLETED":"REPEAT";
        if(winners.size()==1) {
            var c=choices.getCompound(winners.get(0));
            UUID winner=c.getUUID("player");
            e.putString("winner",c.getString("label"));
            if(local) {
                s.remove("pendingMayor");
                var town=world.getTownById(subject).orElseThrow();
                if(!winner.equals(town.mayor())) {
                    if(world.territoryLocations(subject).isEmpty()) world.transferMayor(town.mayor(),winner);
                    else { s.putUUID("pendingMayor",winner); result="TRANSFER_PENDING"; }
                }
            } else {
                s.putUUID("executive",winner);
                s.putLong("installed",now);
                String party=c.getString("party");
                s.putString("ruling",s.getCompound("parties").contains(party)?party:"");
                if(singleParty(s)) s.getCompound("parties").getCompound(party).putUUID("leader",winner);
                if(PoliticsConfig.PARTY_IDEOLOGY.get()) s.putString("ideology",c.getString("ideology"));
            }
        }
        archive(s,e,result,now); s.remove("election");
        s.putLong("next",now+(winners.size()==1?24L*PoliticsConfig.TERM.get():PoliticsConfig.RUNOFF.get())*HOUR);
        if(server!=null) for(ServerPlayer player:server.getPlayerList().getPlayers())
            if(eligible(player.getUUID(),subject,local)) player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Election: "+result+" "+e.getString("winner")));
    }
    static void archive(CompoundTag s,CompoundTag e,String result,long now) {
        var record=new CompoundTag();
        record.putString("status",result); record.putLong("date",now); record.putString("winner",e.getString("winner"));
        record.putInt("voted",e.getCompound("voters").size()); record.putInt("eligible",e.getCompound("roll").size());
        record.put("boxes",e.getCompound("boxes").copy());
        record.put("choices",e.getCompound("choices").copy());
        var history=child(s,"history"); history.put(e.getUUID("id").toString(),record);
        s.putString("latest",e.getUUID("id").toString());
    }
    public static void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || event.getServer().getTickCount()%100!=0 || !PoliticsConfig.ENABLED.get() || !PoliticsConfig.ELECTIONS.get()) return;
        var book=WorldRegistry.get(event.getServer()).politics;
        long now=System.currentTimeMillis();
        for(String group:List.of("offices","municipal")) {
            boolean local=group.equals("municipal");
            if(local && !PoliticsConfig.LOCAL.get()) continue;
            var states=book.root.getCompound(group);
            for(String id:states.getAllKeys()) book.advance(event.getServer(),UUID.fromString(id),local,states.getCompound(id),now);
        }
    }
}
