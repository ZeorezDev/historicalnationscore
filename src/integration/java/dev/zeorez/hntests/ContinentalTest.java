package dev.zeorez.hntests;

import dev.zeorez.historicalnations.geography.Geography;
import dev.zeorez.historicalnations.rtp.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import static dev.zeorez.hntests.PrototypeServerTest.check;

/** Only in the isolated integration JAR. Use a disposable flat world with MOTFE calibration. */
final class ContinentalTest {
    private static final UUID ACCOUNT=new UUID(1936,1950);
    static void run(PrototypeServerTest.Suite suite,String phase) throws Exception {
        var level=suite.server.overworld();
        var cal=Geography.get(suite.server).atlas().calibration;
        var data=RtpData.get(suite.server);
        check(HnAuthSession.account(suite.a)==null,"no session for synthetic player");
        if(phase.equals("rtpRestart")) {
            check(!data.first(ACCOUNT) && data.remaining(ACCOUNT,System.currentTimeMillis())>0,"persistent completion and cooldown");
            check(data.first(suite.a.getUUID()),"different account remains new");
            return;
        }
        if(phase.equals("rtpLive")) {
            // Replay the already saved points after restart without preloading any target.
            var field=RtpServer.class.getDeclaredField("random");
            field.setAccessible(true);
            ((Random)field.get(null)).setSeed(1936);
            System.out.println("HNC RTP LIVE READY");
            return;
        }
        check(data.first(ACCOUNT) && data.remaining(ACCOUNT,1)==0,"first landing");
        var rng=new Random(1936);
        double[][] known={{13.4,52.5},{32.85,39.93},{31.23,30.04},{-100,40},{-60,-16},{133,-25},{0,-82}};
        check(Continent.at(-30,0)==null && Continent.at(-145,30)==null,"ocean mask");
        check(Continent.at(37.6,55.75)==Continent.EUROPE && Continent.at(82.92,55)==Continent.ASIA,"Eurasia");
        for(var c:Continent.values()) {
            var xy=known[c.ordinal()];
            check(Continent.at(xy[0],xy[1])==c,"reference point "+c);
            var pos=c.sample(cal,rng);
            check(pos!=null,"candidate "+c);
            var chunk=level.getChunk(pos.x,pos.z);
            var surface=pos.getMiddleBlockPosition(chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,8,8));
            System.out.println("RTP SURFACE "+surface+" "+chunk.getBlockState(surface)+" "+chunk.getBlockState(surface.below()));
            var feet=Landing.find(level,chunk,cal,c);
            check(feet!=null && c.contains(cal,feet.getX(),feet.getZ()),"flat landing "+c);
            check(Landing.find(level,chunk,cal,Continent.values()[(c.ordinal()+1)%7])==null,"wrong continent");
            var points=new Random(c.ordinal());
            for(int k=0;k<500;k++) {
                var point=c.sample(cal,points);
                check(point!=null && c.contains(cal,point.getMiddleBlockX(),point.getMiddleBlockZ()),"round trip "+c);
            }
            System.out.println("RTP LAND PASS "+c+" "+pos);
            if(c!=Continent.EUROPE) continue;
            BlockPos middle=pos.getMiddleBlockPosition(feet.getY());
            for(var hazard:List.of(Blocks.WATER,Blocks.LAVA,Blocks.OAK_PLANKS,Blocks.MAGMA_BLOCK,
                    Blocks.POWDER_SNOW,Blocks.CACTUS,Blocks.SWEET_BERRY_BUSH,Blocks.CAMPFIRE,Blocks.ICE)) {
                level.setBlock(middle,hazard.defaultBlockState(),2);
                check(Landing.find(level,chunk,cal,c)==null,"hazard "+hazard);
                level.setBlock(middle,Blocks.AIR.defaultBlockState(),2);
            }
            level.setBlock(middle.above(2),Blocks.STONE.defaultBlockState(),2);
            check(Landing.find(level,chunk,cal,c)==null,"overhang / standing room");
            level.setBlock(middle.above(2),Blocks.AIR.defaultBlockState(),2);
            level.setBlock(middle.below(),Blocks.AIR.defaultBlockState(),2);
            level.setBlock(middle.below(2),Blocks.AIR.defaultBlockState(),2);
            check(Landing.find(level,chunk,cal,c)==null,"cliff");
            level.setBlock(middle.below(2),Blocks.DIRT.defaultBlockState(),2);
            level.setBlock(middle.below(),Blocks.GRASS_BLOCK.defaultBlockState(),2);
            check(Landing.find(level,chunk,cal,c)!=null,"restored land");
            var border=level.getWorldBorder();
            double size=border.getSize();
            try {
                border.setSize(128);
                check(Landing.find(level,chunk,cal,c)==null,"outside vanilla border");
            } finally { border.setSize(size); }
            var claims=xaero.pac.common.server.api.OpenPACServerAPI.get(suite.server).getServerClaimsManager();
            var dim=level.dimension().location();
            claims.tryToClaim(dim,suite.a.getUUID(),0,pos.x,pos.z,pos.x,pos.z,true);
            check(claims.get(dim,pos.x,pos.z)!=null,"fixture personal OPAC claim");
            check(Landing.find(level,chunk,cal,c)==null,"claimed territory");
            claims.unclaim(dim,pos.x,pos.z);
            check(Landing.find(level,chunk,cal,c)!=null,"unclaimed land");
        }
        long now=System.currentTimeMillis();
        data.complete(ACCOUNT,now+3600000L);
        check(data.remaining(ACCOUNT,now)==3600 && data.remaining(ACCOUNT,now+3600001)==0
                && !data.first(ACCOUNT),"cooldown expiry");
    }
}
