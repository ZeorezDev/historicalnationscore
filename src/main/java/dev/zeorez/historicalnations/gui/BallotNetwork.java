package dev.zeorez.historicalnations.gui;

import dev.zeorez.historicalnations.core.PhysicalBallots;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import java.util.UUID;
import static net.minecraftforge.network.NetworkDirection.*;

public final class BallotNetwork {
    public record Sheet(CompoundTag data) {}
    public record Seal(UUID session,UUID election,UUID choice,boolean reissue) {}
    public static void register() {
        var ch=PanelNetwork.CHANNEL;
        ch.messageBuilder(Sheet.class,20,PLAY_TO_CLIENT).encoder((p,b)->b.writeNbt(p.data))
            .decoder(b->new Sheet(b.readNbt())).consumerMainThread((p,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    ()->()->dev.zeorez.historicalnations.client.BallotPaperScreen.receive(p.data))).add();
        ch.messageBuilder(Seal.class,21,PLAY_TO_SERVER).encoder((p,b)->{b.writeUUID(p.session);b.writeUUID(p.election);b.writeUUID(p.choice);b.writeBoolean(p.reissue);})
            .decoder(b->new Seal(b.readUUID(),b.readUUID(),b.readUUID(),b.readBoolean())).consumerMainThread((msg,ctx)->{
                var p=ctx.get().getSender();if(p==null || !PanelNetwork.permit(p) || dev.zeorez.historicalnations.property.Justice.refuse(p)) return;
                try{ PhysicalBallots.seal(p,msg.session,msg.election,msg.choice,msg.reissue); }
                catch(IllegalArgumentException failure){p.sendSystemMessage(Component.literal(failure.getMessage())); var denied=new CompoundTag();denied.putUUID("denied",msg.session);show(p,denied);}
            }).add();
    }
    public static void show(ServerPlayer p,CompoundTag data) {
        if(p.connection!=null && p.connection.connection!=null && p.connection.connection.isConnected()
                && PanelNetwork.CHANNEL.isRemotePresent(p.connection.connection))
            PanelNetwork.CHANNEL.sendTo(new Sheet(data),p.connection.connection,PLAY_TO_CLIENT);
    }
}
