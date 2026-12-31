package dev.zeorez.historicalnations.party;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.*;
import java.util.UUID;
import static dev.zeorez.historicalnations.party.PartyBrandingNetwork.*;

@Mod.EventBusSubscriber(modid = HistoricalNations.ID)
public final class FlagPackets {
    private FlagPackets() {}
    public record Change(boolean national, boolean remove, PartyBrandingNetwork.LogoUploadBeginPacket begin,
                         PartyLogoImageProcessor.CropParams crop) {
        void encode(FriendlyByteBuf b) {
            b.writeBoolean(national); b.writeBoolean(remove);
            LogoUploadBeginPacket.encode(begin,b);
            b.writeFloat(crop.zoom()); b.writeFloat(crop.panX()); b.writeFloat(crop.panY());
        }
        static Change decode(FriendlyByteBuf b) {
            return new Change(b.readBoolean(), b.readBoolean(), LogoUploadBeginPacket.decode(b),
                    new PartyLogoImageProcessor.CropParams(b.readFloat(),b.readFloat(),b.readFloat(),true).clamped());
        }
    }
    public record Meta(boolean national, UUID id, String hash) {
        void encode(FriendlyByteBuf b) { b.writeBoolean(national); b.writeUUID(id); b.writeUtf(hash,64); }
        static Meta decode(FriendlyByteBuf b) { return new Meta(b.readBoolean(), b.readUUID(), b.readUtf(64)); }
    }
    public record Entry(UUID town, UUID nation, int fadeIn, int stay, int fadeOut) {
        void encode(FriendlyByteBuf b) {
            b.writeNullable(town,FriendlyByteBuf::writeUUID); b.writeNullable(nation,FriendlyByteBuf::writeUUID);
            b.writeVarInt(fadeIn); b.writeVarInt(stay); b.writeVarInt(fadeOut);
        }
        static Entry decode(FriendlyByteBuf b) {
            return new Entry(b.readNullable(FriendlyByteBuf::readUUID),b.readNullable(FriendlyByteBuf::readUUID),
                    b.readVarInt(),b.readVarInt(),b.readVarInt());
        }
    }
    static void register(int id) {
        CHANNEL.messageBuilder(Change.class,id++,NetworkDirection.PLAY_TO_SERVER).encoder(Change::encode)
                .decoder(Change::decode).consumerMainThread((p,ctx)-> {
                    ServerPlayer sp = ctx.get().getSender();
                    if (sp == null || dev.zeorez.historicalnations.property.Justice.refuse(sp)) return;
                    if (!p.remove()) LogoUploadBeginPacket.begin(sp,p.begin(),p);
                    else if (WorldRegistry.get(sp.server).canEditFlag(sp.getUUID(),p.begin().nationId(),p.national()))
                        update(sp,p,"");
                    else sendUploadError(sp,p.begin().sessionId(),"hn.flag.denied","");
                }).add();
        CHANNEL.messageBuilder(Meta.class,id++,NetworkDirection.PLAY_TO_CLIENT).encoder(Meta::encode)
                .decoder(Meta::decode).consumerMainThread((p,ctx)-> {
                    if (clientHandler != null) clientHandler.flagChanged(p.national(),p.id(),p.hash());
                }).add();
        CHANNEL.messageBuilder(Entry.class,id,NetworkDirection.PLAY_TO_CLIENT).encoder(Entry::encode)
                .decoder(Entry::decode).consumerMainThread((p,ctx)-> {
                    if (clientHandler != null) clientHandler.entryFlags(p);
                }).add();
    }
    public static void send(ServerPlayer player,Object packet) {
        if (player.connection != null && player.connection.connection.channel() != null && CHANNEL.isRemotePresent(player.connection.connection))
            CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);
    }
    static void update(ServerPlayer player, Change change, String hash) {
        var registry = WorldRegistry.get(player.server);
        UUID id = change.begin().nationId();
        var flags = change.national() ? registry.nationFlags : registry.townFlags;
        if (hash.isEmpty()) flags.remove(id); else flags.put(id,hash);
        registry.politicalDataChanged();
        var meta = new Meta(change.national(),id,hash);
        for (var viewer : player.server.getPlayerList().getPlayers()) send(viewer,meta);
        send(player,new LogoUploadResultPacket(change.begin().sessionId(),true,"","",hash,0,new net.minecraft.nbt.CompoundTag()));
    }
    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        var w = WorldRegistry.get(sp.server);
        w.townFlags.forEach((id,hash)->send(sp,new Meta(false,id,hash)));
        w.nationFlags.forEach((id,hash)->send(sp,new Meta(true,id,hash)));
    }
}