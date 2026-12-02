package dev.zeorez.historicalnations.gui;

import dev.zeorez.historicalnations.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import java.util.UUID;
import static net.minecraftforge.network.NetworkDirection.*;

public final class TravelNetwork {
    public record Prompt(UUID token,String detail,boolean national) {}
    public record Lookup(UUID town) {}
    public record Status(UUID town,String townLabel,boolean allowTown,String nationLabel,boolean allowNation) {}
    public static void register() {
        var ch=PanelNetwork.CHANNEL;
        ch.messageBuilder(Prompt.class,22,PLAY_TO_CLIENT).encoder((m,b)->{b.writeUUID(m.token);b.writeUtf(m.detail,256);b.writeBoolean(m.national);})
            .decoder(b->new Prompt(b.readUUID(),b.readUtf(256),b.readBoolean())).consumerMainThread((m,c)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                ()->()->dev.zeorez.historicalnations.client.TravelScreens.confirm(m))).add();
        ch.messageBuilder(Lookup.class,23,PLAY_TO_SERVER).encoder((m,b)->b.writeUUID(m.town)).decoder(b->new Lookup(b.readUUID()))
            .consumerMainThread((m,c)->{
                var p=c.get().getSender(); if(p==null || !PanelNetwork.permit(p))return;
                var d=WorldRegistry.get(p.server);if(d.getTownById(m.town).isEmpty())return;
                var town=Travel.inspect(p,new Travel.Target(false,m.town));
                var nation=town.nation()==null?null:Travel.inspect(p,new Travel.Target(true,town.nation()));
                ch.sendTo(new Status(m.town,town.label(),town.allowed(),nation==null?"":nation.label(),nation!=null && nation.allowed()),p.connection.connection,PLAY_TO_CLIENT);
            }).add();
        ch.messageBuilder(Status.class,24,PLAY_TO_CLIENT).encoder((m,b)->{b.writeUUID(m.town);b.writeUtf(m.townLabel,100);b.writeBoolean(m.allowTown);b.writeUtf(m.nationLabel,100);b.writeBoolean(m.allowNation);})
            .decoder(b->new Status(b.readUUID(),b.readUtf(100),b.readBoolean(),b.readUtf(100),b.readBoolean())).consumerMainThread((m,c)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                ()->()->dev.zeorez.historicalnations.client.TravelScreens.status(m))).add();
    }
    public static void prompt(ServerPlayer p,UUID nonce,Travel.Target t,Travel.Offer o) {
        var d=WorldRegistry.get(p.server);
        String name=t.national()?d.getNationById(t.id()).orElseThrow().name():d.getTownById(t.id()).orElseThrow().name();
        String host=o.nation()==null?"Independent":d.getNationById(o.nation()).orElseThrow().name();
        String detail=name+" ("+host+") · "+o.fee()+" "+o.policy().currency();
        if(p.server.getPlayerList().getPlayer(p.getUUID())==p && p.connection!=null && p.connection.connection!=null && p.connection.connection.isConnected() && PanelNetwork.CHANNEL.isRemotePresent(p.connection.connection))
            PanelNetwork.CHANNEL.sendTo(new Prompt(nonce,detail,t.national()),p.connection.connection,PLAY_TO_CLIENT);
        else p.sendSystemMessage(Component.literal(detail+" — /"+(t.national()?"nation":"town")+" spawn confirm "+nonce));
    }
}
