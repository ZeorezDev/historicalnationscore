package dev.zeorez.historicalnations.rtp;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.geography.Geography;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.MapCalibration;
import dev.zeorez.historicalnations.property.Justice;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class RtpServer {
    private static final TicketType<UUID> TICKET=TicketType.create("hnc_rtp",UUID::compareTo,220);
    private static final Map<ServerPlayer,Session> sessions=new HashMap<>();
    private static final Random random=new Random();

    private static class Session {
        int nextPrompt,nextRequest,nextOpen;
        boolean finished;
        Search search;
        void cancel() {
            if(search!=null) search.release();
            search=null;
        }
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if(e.getEntity() instanceof ServerPlayer p) sessions.put(p,new Session());
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if(e.getEntity() instanceof ServerPlayer p) remove(p);
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if(e.getEntity() instanceof ServerPlayer p) sessions.put(p,new Session());
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e) {
        sessions.keySet().removeIf(p->p.server==e.getServer());
    }
    private static void remove(ServerPlayer p) {
        Session old=sessions.remove(p);
        if(old!=null) old.cancel();
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent e) {
        if(e.getEntity() instanceof ServerPlayer p && e.getLevel()==p.server.overworld()) {
            var data=RtpData.get(p.server);
            data.markBuilt(new ChunkPos(e.getPos()).toLong());
            if(e instanceof BlockEvent.EntityMultiPlaceEvent multi)
                for(var snapshot:multi.getReplacedBlockSnapshots()) data.markBuilt(new ChunkPos(snapshot.getPos()).toLong());
        }
    }

    private static void notice(ServerPlayer p,String key,Object... args) {
        p.displayClientMessage(Component.translatable("hn.rtp."+key,args),true);
    }

    private static MapCalibration calibration(MinecraftServer server) {
        try {
            var cal=Geography.get(server).atlas().calibration;
            return cal.calibrated() && cal.geographicReady() && cal.scale()==500
                    && cal.dimension().equals(server.overworld().dimension().location())?cal:null;
        } catch(com.mojang.brigadier.exceptions.CommandSyntaxException e) { return null; }
    }

    static void request(ServerPlayer p,Continent choice) {
        Session session=sessions.get(p);
        int tick=p.server.getTickCount();
        if(session==null || tick<session.nextRequest || session.search!=null) return;
        if(choice==null) {
            if(tick<session.nextOpen) return;
            session.nextOpen=tick+5;
        } else session.nextRequest=tick+5;
        UUID account=HnAuthSession.account(p);
        if(account==null) { notice(p,"auth"); return; }
        var data=RtpData.get(p.server);
        int seconds=data.remaining(account,System.currentTimeMillis());
        if(choice==null) {
            RtpNetwork.open(p,data.first(account),seconds);
            return;
        }
        session.nextRequest=tick+40;
        if(!data.first(account) && seconds>0) { notice(p,"cooldown",seconds); return; }
        if(blocked(p)) return;
        MapCalibration cal=calibration(p.server);
        if(cal==null) { notice(p,"map_error"); return; }
        session.search=new Search(p,account,choice,cal,tick);
    }

    private static boolean blocked(ServerPlayer p) {
        if(!p.isAlive() || p.isPassenger() || p.isVehicle() || p.isSleeping() || p.isFallFlying()
                || p.isSpectator() || p.serverLevel()!=p.server.overworld() || Justice.isPrisoner(p)) {
            notice(p,"blocked"); return true;
        }
        var registry=WorldRegistry.get(p.server);
        var loc=TownTerritories.location(p);
        if(p.getPersistentData().getLong("HncTravelAfter")>System.currentTimeMillis()
                || registry.wars.flagAtChunk(loc)!=null || registry.wars.countActiveFlagsByPlayer(p.getUUID())>0) {
            notice(p,"combat"); return true;
        }
        if(RtpConfig.WAR.get()) {
            var nation=registry.getPlayerNation(p.getUUID()).map(n->n.id()).orElse(null);
            var town=registry.getPlayerTown(p.getUUID()).map(t->t.id()).orElse(null);
            for(var war:registry.wars.ongoingWars()) {
                if(war.sideOfNation(nation)!=null || war.independentDefenderTown && war.primaryDefenderId.equals(town)) {
                    notice(p,"war"); return true;
                }
            }
        }
        return false;
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if(e.phase!=TickEvent.Phase.END || sessions.isEmpty()) return;
        var server=e.getServer();
        int tick=server.getTickCount();
        int active=0;
        for(Session s:sessions.values()) if(s.search!=null && s.search.pos!=null) active++;
        int starts=2;
        var it=sessions.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();
            var p=entry.getKey();
            if(p.server!=server) continue;
            var s=entry.getValue();
            if(server.getPlayerList().getPlayer(p.getUUID())!=p || p.hasDisconnected()) {
                s.cancel(); it.remove(); continue;
            }
            if(s.search!=null) {
                try {
                    boolean begin=s.search.pos==null && active<4 && starts>0;
                    if(!s.search.advance(p,tick,begin)) {
                        s.cancel();
                        s.nextPrompt=tick+40;
                    } else if(begin && s.search.pos!=null) {
                        active++; starts--;
                    }
                } catch(RuntimeException error) {
                    s.cancel();
                    notice(p,"failed");
                    LogUtils.getLogger().warn("Kıta yolculuğu iptal edildi",error);
                }
            } else if(!s.finished && tick>=s.nextPrompt && p.isAlive()) {
                s.nextPrompt=tick+40;
                UUID id=HnAuthSession.account(p);
                if(id==null) continue;
                s.finished=!RtpData.get(server).first(id);
                if(!s.finished && !Justice.isPrisoner(p)) RtpNetwork.open(p,true,0);
            }
        }
    }

    // ChunkStorage.read returns raw Anvil NBT before Minecraft's data fixer runs.
    // MOTFE v2860 ships populated block sections tagged "liquid_carvers". Only let
    // vanilla finish an existing terrain chunk. A saved status never authorizes landing.
    public static boolean hasSavedTerrain(CompoundTag tag,ChunkPos expected) {
        if(!tag.contains("xPos",Tag.TAG_INT) || !tag.contains("zPos",Tag.TAG_INT)
                || tag.getInt("xPos")!=expected.x || tag.getInt("zPos")!=expected.z) return false;
        String status=tag.getString("Status");
        if(status.startsWith("minecraft:")) status=status.substring("minecraft:".length());
        switch(status) {
            case "liquid_carvers","carvers","features","initialize_light","light","spawn","heightmaps","full" -> {}
            default -> { return false; }
        }
        for(Tag section:tag.getList("sections",Tag.TAG_COMPOUND)) {
            var states=((CompoundTag)section).getCompound("block_states");
            for(Tag entry:states.getList("palette",Tag.TAG_COMPOUND)) {
                String block=((CompoundTag)entry).getString("Name");
                if(!block.isEmpty() && !block.equals("minecraft:air") && !block.equals("minecraft:cave_air")
                        && !block.equals("minecraft:void_air")) return true;
            }
        }
        return false;
    }

    private static final class Search {
        final UUID account;
        final Continent choice;
        final ServerLevel level;
        final Vec3 origin;
        final MapCalibration cal;
        final int start,expiry;
        int attempts,deadline,skipped,unavailable,timedOut,unsafe;
        ChunkPos pos;
        CompletableFuture<Boolean> existing;
        boolean ticket;

        Search(ServerPlayer p,UUID account,Continent choice,MapCalibration cal,int tick) {
            this.account=account;
            this.choice=choice;
            this.cal=cal;
            level=p.serverLevel();
            origin=p.position();
            start=tick+20*RtpConfig.DELAY.get();
            expiry=start+20*RtpConfig.TIMEOUT.get();
            if(start>tick) notice(p,RtpConfig.MOVE.get()?"still":"delay",RtpConfig.DELAY.get());
        }

        void release() {
            if(ticket) level.getChunkSource().removeRegionTicket(TICKET,pos,0,account);
            ticket=false;
            pos=null;
            existing=null;
        }

        // Return false to finish. No joins, synchronous chunk lookups or access off the tick thread.
        boolean advance(ServerPlayer p,int tick,boolean canStart) {
            if(!account.equals(HnAuthSession.account(p)) || !p.isAlive() || p.serverLevel()!=level) return false;
            if(RtpConfig.MOVE.get() && p.position().distanceToSqr(origin)>.01) {
                notice(p,"moved"); return false;
            }
            if(tick<start) {
                if((start-tick)%20==0) notice(p,RtpConfig.MOVE.get()?"still":"delay",(start-tick)/20);
                return true;
            }
            if(tick>=expiry || pos==null && attempts>=RtpConfig.ATTEMPTS.get()) {
                LogUtils.getLogger().warn("RTP {}: deneme={}, sınır veya koruma={}, kayıt bulunamadı={}, yükleme zaman aşımı={}, uygun olmayan zemin={}, bekleyen={}",
                        choice,attempts,skipped,unavailable,timedOut,unsafe,pos!=null);
                notice(p,"failed"); return false;
            }
            if(tick==start || tick%40==0) notice(p,"searching");
            if(pos==null) {
                if(!canStart) return true;
                if(blocked(p)) return false;
                attempts++;
                pos=choice.sample(cal,random);
                if(pos==null || !Landing.wilderness(level,pos)
                        || !level.getWorldBorder().isWithinBounds(pos.getMiddleBlockPosition(0))) {
                    skipped++;
                    release(); return true;
                }
                deadline=tick+200;
                ChunkPos candidate=pos;
                existing=level.getChunkSource().chunkMap.read(candidate)
                    .thenApply(tag->tag.filter(n->hasSavedTerrain(n,candidate)).isPresent())
                    .exceptionally(error->false);
                return true;
            }
            if(tick>=deadline) { timedOut++; release(); return true; }
            if(!existing.isDone()) return true;
            if(!existing.getNow(false)) { unavailable++; release(); return true; }
            var cache=level.getChunkSource();
            LevelChunk chunk=cache.getChunkNow(pos.x,pos.z);
            if(chunk==null) {
                if(!ticket) {
                    cache.addRegionTicket(TICKET,pos,0,account);
                    ticket=true;
                }
                return true;
            }
            if(!cal.equals(calibration(p.server)) || blocked(p)) return false;
            BlockPos feet=Landing.find(level,chunk,cal,choice);
            if(feet==null) { unsafe++; release(); return true; }
            var data=RtpData.get(p.server);
            if(!account.equals(HnAuthSession.account(p)) || data.remaining(account,System.currentTimeMillis())>0) return false;
            cache.addRegionTicket(TicketType.POST_TELEPORT,pos,1,p.getId());
            p.teleportTo(level,feet.getX()+.5,feet.getY(),feet.getZ()+.5,p.getYRot(),p.getXRot());
            if(p.serverLevel()!=level || !p.blockPosition().equals(feet)) { notice(p,"failed"); return false; }
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance=0;
            p.connection.resetPosition();
            data.complete(account,System.currentTimeMillis()+1000L*RtpConfig.COOLDOWN.get());
            notice(p,"success",Component.translatable("hn.rtp.c"+choice.ordinal()));
            return false;
        }
    }
}
