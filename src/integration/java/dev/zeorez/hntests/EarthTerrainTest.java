package dev.zeorez.hntests;

import dev.zeorez.historicalnations.geography.Geography;
import dev.zeorez.historicalnations.rtp.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static dev.zeorez.hntests.PrototypeServerTest.check;

/** Dedicated test only. Supply a disposable copy of MOTFE regions and a points.txt list
 * containing SITE <continent ordinal> <sample number> <chunk x> <chunk z>. */
final class EarthTerrainTest {
    private static final TicketType<ChunkPos> TEST=TicketType.create("rtp_test",Comparator.comparingLong(ChunkPos::toLong),220);
    private static final EnumSet<Continent> passed=EnumSet.noneOf(Continent.class);
    private static Iterator<String> points;
    private static ChunkPos pos;
    private static Continent continent;
    private static CompletableFuture<Optional<CompoundTag>> read;
    private static int started;
    private static boolean ticket;

    static boolean tick(MinecraftServer server) throws Exception {
        var level=server.overworld();
        var source=level.getChunkSource();
        if(points==null) points=Files.readAllLines(Path.of("points.txt")).stream().filter(s->s.startsWith("SITE ")).iterator();
        if(pos==null) {
            if(!points.hasNext()) {
                check(passed.size()==7,"Expected safe MOTFE land on all continents, got "+passed);
                return true;
            }
            var fields=points.next().split(" ");
            continent=Continent.values()[Integer.parseInt(fields[1])];
            pos=new ChunkPos(Integer.parseInt(fields[3]),Integer.parseInt(fields[4]));
            started=server.getTickCount();
            read=source.chunkMap.read(pos);
        }
        check(server.getTickCount()-started<200,"load timed out "+pos);
        if(!read.isDone()) return false;
        if(!ticket) {
            var tag=read.getNow(Optional.empty()).orElseThrow();
            check(RtpServer.hasSavedTerrain(tag,pos),"missing terrain "+pos);
            check(!RtpServer.hasSavedTerrain(tag,new ChunkPos(pos.x+1,pos.z)),"mismatched coordinates");
            CompoundTag empty=tag.copy();
            empty.remove("sections");
            check(!RtpServer.hasSavedTerrain(empty,pos),"missing sections");
            empty=tag.copy();
            empty.putString("Status","minecraft:empty");
            check(!RtpServer.hasSavedTerrain(empty,pos),"empty chunk");
            source.addRegionTicket(TEST,pos,0,pos);
            ticket=true;
        }
        var chunk=source.getChunkNow(pos.x,pos.z);
        if(chunk==null) return false;
        var cal=Geography.get(server).atlas().calibration;
        var feet=Landing.find(level,chunk,cal,continent);
        var top=pos.getMiddleBlockPosition(chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,8,8));
        System.out.println("RTP EARTH "+continent+" "+pos+" "+read.getNow(Optional.empty()).orElseThrow().getString("Status")
                +" top="+top.getY()+" "+chunk.getBlockState(top)+" below="+chunk.getBlockState(top.below())
                +" entities="+chunk.getBlockEntities().size()+" ticks="+(server.getTickCount()-started)+" landing="+feet);
        if(feet!=null) {
            check(cal.containsBlock(feet.getX(),feet.getZ()) && continent.contains(cal,feet.getX(),feet.getZ()),"calibration");
            check(chunk.getFluidState(feet).isEmpty() && chunk.getFluidState(feet.below()).isEmpty(),"dry");
            passed.add(continent);
        }
        source.removeRegionTicket(TEST,pos,0,pos);
        ticket=false;
        pos=null;
        return false;
    }
}
