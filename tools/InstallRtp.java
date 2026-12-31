import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

/** Local offline update for the HOS 14.3.0 server. Never starts or stops Minecraft. */
public class InstallRtp {
    static String digest(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
    public static void main(String[] args) {
        try {
            Path server=Path.of("D:\\D \u0130ND\u0130R\u0130LENLER\\Hos New\\Hos server files NEW");
            install(server,Path.of("build/libs/historical_nations-14.3.1.jar"),args[0]);
        } catch(Exception e) {
            System.err.println("Kurulum tamamlanamadi: "+e.getMessage());
            System.exit(1);
        }
    }

    static void install(Path server,Path source,String hash) throws Exception {
        Path mods=server.resolve("mods");
        Path old=mods.resolve("historical_nations-14.3.0.jar"), next=mods.resolve(source.getFileName());
        Path backup=server.resolve("historical_nations-14.3.0.jar.rtp-backup");
        if(!digest(source).equalsIgnoreCase(hash)) throw new IOException("Yeni JAR dogrulanamadi.");
        if(Files.isRegularFile(next) && !Files.exists(old) && digest(next).equalsIgnoreCase(hash)) {
            System.out.println("HNC 14.3.1 zaten kurulu."); return;
        }
        if(Files.exists(next) || Files.exists(backup) || !digest(old).equalsIgnoreCase(
                "a3a6b8d71e6728f43df85bd3b4d9349bc3612967a6e4aa5544e9751e802a8e1f"))
            throw new IOException("Beklenen HNC 14.3.0 dosyasi degismis veya yedek mevcut. Dosyalara dokunulmadi.");
        System.out.println("Sunucu: "+server);
        System.out.println("Sunucu aciksa konsolda stop yazin, kapandiktan sonra kurulumu tekrar calistirin.");
        try(var lockFile=FileChannel.open(server.resolve("world/session.lock"),StandardOpenOption.WRITE);
            var lock=lockFile.tryLock()) {
            if(lock==null) throw new IOException("Sunucu halen acik.");
            Path temp=Files.createTempFile(server,"hnc-rtp-",".pending");
            try {
                Files.copy(source,temp,StandardCopyOption.REPLACE_EXISTING);
                if(!digest(temp).equalsIgnoreCase(hash)) throw new IOException("Kopya dogrulanamadi.");
                Files.move(old,backup,ATOMIC_MOVE);
                try {
                    Files.move(temp,next,ATOMIC_MOVE);
                    if(!digest(next).equalsIgnoreCase(hash)) throw new IOException("Kurulum dogrulanamadi.");
                } catch(Exception ex) {
                    if(Files.exists(next)) Files.move(next,temp,ATOMIC_MOVE);
                    Files.move(backup,old,ATOMIC_MOVE);
                    throw ex;
                }
            } finally { Files.deleteIfExists(temp); }
        }
        System.out.println("HNC 14.3.1 kuruldu. Eski surum yedeklendi. Sunucuyu normal sekilde baslatabilirsiniz.");
    }
}
