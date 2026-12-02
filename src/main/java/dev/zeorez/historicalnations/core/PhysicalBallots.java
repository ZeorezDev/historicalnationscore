package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.gui.BallotNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.sounds.*;
import java.util.*;
import static dev.zeorez.historicalnations.core.Politics.check;

/** All entry points run on the server thread. Only the opaque token leaves the election register. */
public final class PhysicalBallots {
    private record Scope(UUID id,boolean local,String name,CompoundTag state) {
        CompoundTag election(){return state.getCompound("election");}
    }
    private record Session(UUID nonce,PollingBlocks.Record record,long expires) {}
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static List<Scope> scopes(WorldRegistry w,UUID town) {
        var list=new ArrayList<Scope>(2);
        var t=w.getTownById(town).orElseThrow();
        w.getTownNation(town).ifPresent(n->list.add(new Scope(n.id(),false,n.name(),w.politics.office(n.id()))));
        if(PoliticsConfig.LOCAL.get()) list.add(new Scope(town,true,t.name(),w.politics.root.getCompound("municipal").getCompound(town.toString())));
        return list;
    }
    private static boolean eligible(WorldRegistry w,UUID who,Scope scope) {
        var e=scope.election();
        if(!PoliticsConfig.ENABLED.get() || !PoliticsConfig.ELECTIONS.get() || !e.getString("phase").equals("VOTING_OPEN") ||
                System.currentTimeMillis()>=e.getLong("end") || !e.getCompound("roll").contains(who.toString()) ||
                e.getCompound("voters").contains(who.toString()) || e.getCompound("disqualified").contains(who.toString())) return false;
        if(scope.local) return scope.id.equals(w.playerTowns.get(who));
        var lock=w.politics.root.getCompound("lastBallot").getCompound(who.toString());
        return w.isPlayerCitizenOfNation(who,scope.id) && (PoliticsConfig.WAR.get() || !w.wars.isNationInOngoingWar(scope.id))
                && (lock.getLong("until")<=e.getLong("started") || scope.id.toString().equals(lock.getString("nation")));
    }
    private static boolean candidate(WorldRegistry w,Scope scope,String id) {
        var c=scope.election().getCompound("choices").getCompound(id);
        return c.hasUUID("player") && !c.getBoolean("withdrawn") && (scope.local?scope.id.equals(w.playerTowns.get(c.getUUID("player"))):w.isPlayerCitizenOfNation(c.getUUID("player"),scope.id));
    }
    private static void proximity(ServerPlayer p,PollingBlocks.Record r) {
        check(r.getLevel()==p.serverLevel() && !r.isRemoved() && p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(r.getBlockPos()))<=36
                && r.valid(p.serverLevel()),"This polling station is unavailable.");
    }
    static void use(ServerPlayer p,PollingBlocks.Record r,boolean box,InteractionHand hand) {
        proximity(p,r);
        if(hand==InteractionHand.MAIN_HAND && box && p.getMainHandItem().isEmpty() && p.getOffhandItem().is(PollingBlocks.PAPER.get())) hand=InteractionHand.OFF_HAND;
        var w=WorldRegistry.get(p.server);
        if(box && p.isShiftKeyDown() && PollingBlocks.manager(p,r.town)) {
            var data=new CompoundTag(); data.putBoolean("information",true);
            data.putString("town",w.towns.get(r.town).name());
            data.putString("nation",w.getTownNation(r.town).map(n->n.name()).orElse("—"));
            var list=new ListTag();
            for(var scope:scopes(w,r.town)) {
                var e=scope.election(); var row=new CompoundTag(); row.putString("name",scope.name);
                row.putString("phase",e.contains("phase")?e.getString("phase"):"No active election");
                row.putLong("end",e.getLong("end"));row.putInt("count",e.getCompound("boxes").getInt(r.station.toString()));
                list.add(row);
            }
            data.put("elections",list);BallotNetwork.show(p,data);return;
        }
        if(box) {deposit(p,r,p.getItemInHand(hand));return;}
        var payload=new CompoundTag();var list=new ListTag();
        for(var scope:scopes(w,r.town)) if(eligible(w,p.getUUID(),scope)) list.add(sheet(p,w,scope));
        check(!list.isEmpty(),"No open election for which you can vote here.");
        UUID nonce=UUID.randomUUID();sessions.put(p,new Session(nonce,r,System.currentTimeMillis()+300000));
        payload.putUUID("session",nonce);payload.put("elections",list);BallotNetwork.show(p,payload);
    }
    private static CompoundTag sheet(ServerPlayer p,WorldRegistry w,Scope scope) {
        var e=scope.election();var out=new CompoundTag();out.putUUID("id",e.getUUID("id"));out.putString("name",scope.name);
        out.putString("kind",scope.local?"MUNICIPAL ELECTION":switch(scope.state.getString("government")){
            case "ONE_PARTY_STATE"->"PARTY LEADERSHIP ELECTION";
            case "PARLIAMENTARY_REPUBLIC","CONSTITUTIONAL_MONARCHY"->"PARLIAMENTARY ELECTION";
            default->"PRESIDENTIAL ELECTION";});
        out.putLong("date",e.getLong("started"));var pending=e.getCompound("pending").getCompound(p.getUUID().toString());
        out.putBoolean("pending",pending.hasUUID("token") && candidate(w,scope,pending.getString("choice")));
        var options=new ListTag();
        for(String key:e.getCompound("choices").getAllKeys().stream().sorted().toList()) {
            if(!candidate(w,scope,key)) continue;
            var choice=e.getCompound("choices").getCompound(key);
            var party=scope.state.getCompound("parties").getCompound(choice.getString("party"));
            var row=new CompoundTag();UUID player=choice.getUUID("player");row.putUUID("player",player);row.putUUID("key",UUID.fromString(key));
            row.putString("name",p.server.getProfileCache().get(player).map(com.mojang.authlib.GameProfile::getName).orElse(choice.getString("label")));
            row.putString("party",party.isEmpty()?"Independent":party.getString("name"));
            row.putString("abbr",party.getString("abbreviation"));row.putString("color",party.getString("color"));options.add(row);
        }
        out.put("options",options);return out;
    }
    public static void seal(ServerPlayer p,UUID nonce,UUID election,UUID choice,boolean reissue) {
        var session=sessions.remove(p);
        check(session!=null && session.nonce.equals(nonce) && System.currentTimeMillis()<session.expires,"Reopen the polling desk.");
        var r=session.record; proximity(p,r); check(r.getBlockState().is(PollingBlocks.BOOTH.get()),"Polling desk required.");
        var w=WorldRegistry.get(p.server);
        var scope=scopes(w,r.town).stream().filter(s->eligible(w,p.getUUID(),s) && election.equals(s.election().getUUID("id"))).findFirst()
                .orElseThrow(()->new IllegalArgumentException("The election is unavailable."));
        var e=scope.election();String voter=p.getUUID().toString();
        var all=e.getCompound("pending").copy();var prior=all.getCompound(voter);
        boolean valid=prior.hasUUID("token") && candidate(w,scope,prior.getString("choice"));
        check(reissue==valid,reissue?"No pending ballot.":"You have an uncast ballot.");
        String key=reissue?prior.getString("choice"):choice.toString();
        check(candidate(w,scope,key),"Candidate unavailable.");
        if(reissue) for(int i=0;i<p.getInventory().getContainerSize();i++) {
            var existing=p.getInventory().getItem(i);
            if(prior.getUUID("token").equals(token(existing))) throw new IllegalArgumentException("Your sealed ballot is already in your inventory.");
        }
        UUID token=UUID.randomUUID();
        var entry=new CompoundTag();entry.putUUID("token",token);entry.putString("choice",key);entry.putLong("issued",System.currentTimeMillis());
        all.put(voter,entry);
        BallotCheckpoint.record(p.server,w,scope.id,scope.local,e,null,null,all,e.getCompound("boxes"));
        e.put("pending",all); w.politicalDataChanged();
        var stack=new ItemStack(PollingBlocks.PAPER.get());stack.getOrCreateTag().putUUID("BallotToken",token);
        boolean delivered=p.getInventory().add(stack);
        var ack=new CompoundTag();ack.putUUID("sealed",nonce);ack.putBoolean("reissued",reissue);BallotNetwork.show(p,ack);
        p.sendSystemMessage(Component.translatable(delivered?"hn.poll.sealed":"hn.poll.full"));
    }
    private static UUID token(ItemStack stack) {
        var tag=stack.getTag();
        return stack.is(PollingBlocks.PAPER.get()) && tag!=null && tag.hasUUID("BallotToken")?tag.getUUID("BallotToken"):null;
    }
    static void deposit(ServerPlayer p,PollingBlocks.Record r,ItemStack stack) {
        proximity(p,r);check(r.getBlockState().is(PollingBlocks.BOX.get()),"Ballot box required.");
        UUID token=token(stack);check(token!=null,"Hold your sealed ballot.");
        var w=WorldRegistry.get(p.server);
        for(var scope:scopes(w,r.town)) {
            if(!eligible(w,p.getUUID(),scope)) continue;
            var e=scope.election();var pending=e.getCompound("pending").getCompound(p.getUUID().toString());
            if(!pending.hasUUID("token") || !pending.getUUID("token").equals(token)) continue;
            w.politics.cast(p.server,p.getUUID(),scope.id,scope.local,scope.state,e.getUUID("id"),pending.getString("choice"),System.currentTimeMillis(),r.station);
            stack.shrink(1); BlockPos pos=r.getBlockPos();
            p.serverLevel().sendParticles(new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM,new ItemStack(net.minecraft.world.item.Items.PAPER)),
                    pos.getX()+.5,pos.getY()+.83,pos.getZ()+.5,5,.04,.02,.04,.015);
            p.serverLevel().playSound(null,pos,SoundEvents.BOOK_PAGE_TURN,SoundSource.BLOCKS,.42f,.85f);
            p.sendSystemMessage(Component.translatable("hn.poll.cast"));return;
        }
        throw new IllegalArgumentException("This ballot cannot be deposited here.");
    }
}
