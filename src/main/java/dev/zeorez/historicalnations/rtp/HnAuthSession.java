package dev.zeorez.historicalnations.rtp;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;

/** Optional HNAUTH 0.1.1 public API. Admission happens before Minecraft's login event.
 * Never substitute a profile UUID, scoreboard tag or client assertion for a live session. */
public final class HnAuthSession {
    private record Api(Method authenticated,Method account) {}
    private static final Api API=resolve();
    private static Api resolve() {
        if(!ModList.get().isLoaded("hnauth")) return null;
        try {
            var type=Class.forName("tr.hos.auth.Authentication");
            return new Api(type.getMethod("authenticated",ServerPlayer.class),type.getMethod("account",Connection.class));
        } catch(ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().error("HNAUTH oturum API'si bulunamadı. Kıta yolculuğu kapalı.",error);
            return null;
        }
    }
    public static UUID account(ServerPlayer p) {
        if(API==null || p==null || p.connection==null || p.hasDisconnected()) return null;
        try {
            if(!Boolean.TRUE.equals(API.authenticated.invoke(null,p))) return null;
            Object result=API.account.invoke(null,p.connection.connection);
            return result instanceof Optional<?> o && o.orElse(null) instanceof UUID id ? id : null;
        } catch(ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
