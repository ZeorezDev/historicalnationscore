package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;

/** Fresh socketless flat server. Fixture chunk tickets keep the measured AI active throughout sampling. */
final class PopulationLoadTest {
    private static final int[] COUNTS={0,25,100,250};
    private static int stage, elapsed;
    private static long start;
    private static boolean initialized;
    private static final List<Villager> villagers=new ArrayList<>();
    static boolean tick(MinecraftServer server) {
        var level=server.overworld();
        var pos=level.getSharedSpawnPos();
        if(!initialized) {
            for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++)
                level.setChunkForced((pos.getX()>>4)+x,(pos.getZ()>>4)+z,true);
            initialized=true;
        }
        if(elapsed==0) {
            for(int i=villagers.size();i<COUNTS[stage];i++) {
                var v=EntityType.VILLAGER.create(level);
                var spawn=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        pos.offset(i%16,0,i/16));
                level.setBlockAndUpdate(spawn.below(),Blocks.STONE.defaultBlockState());
                v.moveTo(spawn.getX()+0.5,spawn.getY(),spawn.getZ()+0.5,0,0);
                v.setPersistenceRequired(); v.setInvulnerable(true);
                if(!level.addFreshEntity(v)) throw new AssertionError("Benchmark spawn");
                villagers.add(v);
            }
        }
        if(++elapsed==41) start=System.nanoTime();
        if(elapsed<141) return false;
        int active=(int)villagers.stream().filter(v->v.isAlive() && v.tickCount>=100).count();
        if(active!=COUNTS[stage]) throw new AssertionError("Expected active villagers "+COUNTS[stage]+", got "+active);
        var runtime=Runtime.getRuntime();
        double mspt=java.util.Arrays.stream(server.tickTimes).average().orElse(0)/1e6;
        LogUtils.getLogger().info("POPULATION BENCH active={} tps={} mspt={} heapMiB={}",active,
                100e9/(System.nanoTime()-start),mspt,(runtime.totalMemory()-runtime.freeMemory())/1048576);
        elapsed=0;
        if(++stage<COUNTS.length) return false;
        LogUtils.getLogger().info("HN INTEGRATION PASS populationBenchmark");
        return true;
    }
}
