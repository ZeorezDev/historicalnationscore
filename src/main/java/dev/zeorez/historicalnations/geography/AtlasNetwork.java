package dev.zeorez.historicalnations.geography;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.map.MapNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import java.util.*;

public final class AtlasNetwork {
    public enum View { MAP, ADMIN, DIRECTORY, WAYPOINT, CLEAR }
    public enum Filter { ALL, AVAILABLE, FOUNDED, BLOCKED, HISTORICAL }
    public record Marker(int id,String name,String region,int x,int z,int radius,String status,UUID town,List<SettlementAtlas.Vertex> boundary) {
        void write(FriendlyByteBuf b){b.writeVarInt(id);b.writeUtf(name,240);b.writeUtf(region,128);b.writeInt(x);b.writeInt(z);b.writeVarInt(radius);b.writeUtf(status,32);b.writeNullable(town,FriendlyByteBuf::writeUUID);b.writeCollection(boundary,(buf,v)->{buf.writeInt(v.x());buf.writeInt(v.z());});}
        static Marker read(FriendlyByteBuf b){int id=b.readVarInt();String name=b.readUtf(240),region=b.readUtf(128);
            int x=b.readInt(),z=b.readInt(),radius=b.readVarInt();
            String status=b.readUtf(32);UUID town=b.readNullable(FriendlyByteBuf::readUUID);
            int count=b.readVarInt();if(count<0 || count>48)throw new IllegalArgumentException("Invalid boundary");
            var points=new ArrayList<SettlementAtlas.Vertex>(count);
            for(int i=0;i<count;i++) points.add(new SettlementAtlas.Vertex(b.readInt(),b.readInt()));
            return new Marker(id,name,region,x,z,radius,status,town,List.copyOf(points));}
    }
    public record Query(int serial,int left,int top,int right,int bottom,String query,int offset,Filter filter) {
        void write(FriendlyByteBuf b){b.writeInt(serial);b.writeInt(left);b.writeInt(top);b.writeInt(right);b.writeInt(bottom);b.writeUtf(query,128);b.writeInt(offset);b.writeEnum(filter);}
        static Query read(FriendlyByteBuf b){return new Query(b.readInt(),b.readInt(),b.readInt(),b.readInt(),b.readInt(),b.readUtf(128),b.readInt(),b.readEnum(Filter.class));}
    }
    public record Result(View view,int serial,int cost,List<Marker> visible,List<Marker> matches) {
        void write(FriendlyByteBuf b){b.writeEnum(view);b.writeInt(serial);b.writeVarInt(cost);b.writeCollection(visible,(buf,m)->m.write(buf));b.writeCollection(matches,(buf,m)->m.write(buf));}
        static Result read(FriendlyByteBuf b){return new Result(b.readEnum(View.class),b.readInt(),b.readVarInt(),rows(b,150),rows(b,40));}
        private static List<Marker> rows(FriendlyByteBuf b,int max){
            int n=b.readVarInt();if(n<0 || n>max) throw new IllegalArgumentException("Invalid marker count");
            var result=new ArrayList<Marker>(n);for(int i=0;i<n;i++) result.add(Marker.read(b));return result;
        }
    }
    public static Marker marker(ServerPlayer p,SettlementAtlas.City c){
        return new Marker(c.id(),Geography.display(c),c.region(),c.x(),c.z(),c.radius(),Geography.get(p.server).status(p.server,c),WorldRegistry.get(p.server).linkedTown(c.id()),c.boundary());
    }
    public static void send(ServerPlayer p,View view,List<Marker> rows){
        MapNetwork.sendToPlayer(p,new Result(view,0,GoldCosts.townCreationCost(),rows,List.of()));
    }
    private static final Map<ServerPlayer,Integer> lastQuery=new WeakHashMap<>();
    private static void query(ServerPlayer p,Query q){
        int now=p.server.getTickCount();
        if(now-lastQuery.getOrDefault(p,-100)<5 || !TerritoryConfig.MAP_ENABLED.get()) return;
        lastQuery.put(p,now);
        if(q.offset>=0 && !p.hasPermissions(4)) return;
        try {
            var atlas=Geography.get(p.server).atlas();
            if(q.offset>=0) {
                var page=atlas.directory(q.query,q.offset,32).stream().map(c->marker(p,c)).toList();
                MapNetwork.sendToPlayer(p,new Result(View.DIRECTORY,q.serial,GoldCosts.townCreationCost(),page,List.of()));
                return;
            }
            var visible=atlas.visible(q.left,q.top,q.right,q.bottom,TerritoryConfig.GEO_LABELS.get()).stream().map(c->marker(p,c)).toList();
            var matches=atlas.search(q.query,64).stream()
                    .filter(c->q.filter!=Filter.HISTORICAL || !c.history().isEmpty()).map(c->marker(p,c))
                    .filter(m->switch(q.filter){case AVAILABLE->m.status.equals("Available");case FOUNDED->m.town!=null;
                        case BLOCKED->m.status.equals("Blocked") || m.status.equals("Disabled");default->true;})
                    .limit(16).toList();
            MapNetwork.sendToPlayer(p,new Result(View.MAP,q.serial,GoldCosts.townCreationCost(),visible,matches));
        } catch(com.mojang.brigadier.exceptions.CommandSyntaxException ignored) {
            MapNetwork.sendToPlayer(p,new Result(q.offset>=0?View.DIRECTORY:View.MAP,q.serial,GoldCosts.townCreationCost(),List.of(),List.of()));
        }
    }
    public static void register(int id,java.util.function.Consumer<Result> client){
        var channel=MapNetwork.CHANNEL;
        channel.messageBuilder(Query.class,id,NetworkDirection.PLAY_TO_SERVER).encoder(Query::write).decoder(Query::read)
                .consumerMainThread((q,ctx)->{var p=ctx.get().getSender();if(p!=null) query(p,q);}).add();
        channel.messageBuilder(Result.class,id+1,NetworkDirection.PLAY_TO_CLIENT).encoder(Result::write).decoder(Result::read)
                .consumerMainThread((r,ctx)->client.accept(r)).add();
    }
}
