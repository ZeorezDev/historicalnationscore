package dev.zeorez.historicalnations.rtp;

import dev.zeorez.historicalnations.HistoricalNations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import static net.minecraftforge.network.NetworkDirection.*;

public final class RtpNetwork {
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID,"continental_rtp"),()->"1",
        NetworkRegistry.acceptMissingOr("1"),NetworkRegistry.acceptMissingOr("1"));

    public record Open(boolean first,int cooldown) {}
    private record Request(int selection) {}

    public static void register() {
        // Resolve the local geography resource at mod initialization, never during the first request.
        var continents=Continent.values();
        CHANNEL.messageBuilder(Request.class,0,PLAY_TO_SERVER)
            .encoder((m,b)->b.writeByte(m.selection)).decoder(b->new Request(b.readByte()))
            .consumerMainThread((m,c)->{
                ServerPlayer p=c.get().getSender();
                if(p!=null && m.selection>=-1 && m.selection<continents.length)
                    RtpServer.request(p,m.selection<0?null:continents[m.selection]);
            }).add();
        CHANNEL.messageBuilder(Open.class,1,PLAY_TO_CLIENT)
            .encoder((m,b)->{ b.writeBoolean(m.first); b.writeVarInt(m.cooldown); })
            .decoder(b->new Open(b.readBoolean(),b.readVarInt()))
            .consumerMainThread((m,c)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    ()->()->dev.zeorez.historicalnations.client.ContinentScreen.open(m))).add();
    }
    public static boolean available(net.minecraft.network.Connection connection) {
        return CHANNEL.isRemotePresent(connection);
    }
    public static void request(Continent choice) {
        CHANNEL.sendToServer(new Request(choice==null?-1:choice.ordinal()));
    }
    static void open(ServerPlayer p,boolean first,int seconds) {
        if(CHANNEL.isRemotePresent(p.connection.connection))
            CHANNEL.sendTo(new Open(first,seconds),p.connection.connection,PLAY_TO_CLIENT);
    }
}
