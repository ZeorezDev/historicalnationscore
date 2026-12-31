package dev.zeorez.historicalnations.rtp;

import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.map.MapCalibration;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import xaero.pac.common.server.api.OpenPACServerAPI;

/** All block/biome reads stay in one already resident chunk. Never call Level.getChunk here. */
public final class Landing {
    static boolean wilderness(ServerLevel level,ChunkPos pos) {
        var server=level.getServer();
        var data=WorldRegistry.get(server);
        var loc=new Location(level.dimension().location(),pos.x,pos.z);
        return !RtpData.get(server).built(pos.toLong()) && data.territory(loc)==null
                && data.wars.occupationAt(loc)==null && data.wars.flagAtChunk(loc)==null
                && OpenPACServerAPI.get(server).getServerClaimsManager().get(loc.dimension(),loc.x(),loc.z())==null;
    }

    private static boolean natural(BlockState s) {
        return s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT)
            || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.ROOTED_DIRT)
            || s.is(Blocks.SAND) || s.is(Blocks.RED_SAND) || s.is(Blocks.GRAVEL)
            || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.STONE)
            || s.is(Blocks.ANDESITE) || s.is(Blocks.DIORITE) || s.is(Blocks.GRANITE)
            || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.CLAY) || s.is(Blocks.TERRACOTTA)
            || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.CALCITE) || s.is(Blocks.TUFF);
    }

    private static boolean clear(BlockState s) {
        return s.getFluidState().isEmpty() && (s.isAir() || s.is(Blocks.GRASS) ||
                s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.LARGE_FERN)
                || s.is(Blocks.DEAD_BUSH) || s.is(BlockTags.SMALL_FLOWERS)
                && !s.is(Blocks.WITHER_ROSE));
    }

    // Ignore a natural canopy, never a roof, a fluid or a solid overhang.
    private static int ground(LevelChunk chunk,int x,int z) {
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
        if(y<=chunk.getMinBuildHeight() || y+3>=chunk.getMaxBuildHeight()) return Integer.MIN_VALUE;
        BlockPos floor=new BlockPos(x,y,z);
        var cover=chunk.getBlockState(floor.above());
        if(cover.is(Blocks.SNOW) || cover.is(Blocks.MOSS_CARPET)) floor=floor.above();
        var state=chunk.getBlockState(floor);
        boolean snow=state.is(Blocks.SNOW) || state.is(Blocks.MOSS_CARPET);
        BlockPos base=snow?floor.below():floor;
        if(base.getY()<=chunk.getMinBuildHeight() || !natural(chunk.getBlockState(base)) || !natural(chunk.getBlockState(base.below()))
                || !clear(chunk.getBlockState(floor.above())) || !clear(chunk.getBlockState(floor.above(2))))
            return Integer.MIN_VALUE;
        var biome=chunk.getNoiseBiome(x>>2,base.getY()>>2,z>>2);
        return biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER) ? Integer.MIN_VALUE : floor.getY();
    }

    public static BlockPos find(ServerLevel level,LevelChunk chunk,MapCalibration cal,Continent continent) {
        ChunkPos pos=chunk.getPos();
        if(!wilderness(level,pos) || !chunk.getBlockEntities().isEmpty() || chunk.getInhabitedTime()>1200
                || !cal.dimension().equals(level.dimension().location())) return null;
        // Read each column once. Check the 64 possible centres of a 9x9 footprint.
        int[] heights=new int[256];
        for(int i=0;i<256;i++)
            heights[i]=ground(chunk,pos.getMinBlockX()+(i&15),pos.getMinBlockZ()+(i>>4));
        for(int i=0;i<64;i++) {
            int u=4+(i&7),v=4+(i>>3);
            int x=pos.getMinBlockX()+u, z=pos.getMinBlockZ()+v;
            if(!continent.contains(cal,x,z) || !cal.containsBlock(x-4,z-4) || !cal.containsBlock(x+4,z+4)) continue;
            int y=heights[v*16+u];
            if(y==Integer.MIN_VALUE || !gentle(heights,u,y,v)) continue;
            BlockPos feet=new BlockPos(x,y+1,z);
            if(!level.getWorldBorder().isWithinBounds(feet.offset(-4,0,-4))
                    || !level.getWorldBorder().isWithinBounds(feet.offset(4,0,4))) continue;
            if(!clear(chunk.getBlockState(feet.above(2)))) continue;
            AABB room=new AABB(x,y+1,z,x+1,y+3,z+1);
            if(level.getEntities(null,room).isEmpty()) return feet;
        }
        return null;
    }

    private static boolean gentle(int[] heights,int x,int y,int z) {
        for(int dx=-4;dx<=4;dx++) for(int dz=-4;dz<=4;dz++) {
            int i=(z+dz)*16+x+dx,h=heights[i];
            if(h<y-2 || h>y+2) return false;
            // A gradual slope is walkable, a two-block step is not.
            if(dx>-4 && Math.abs(h-heights[i-1])>1 || dz>-4 && Math.abs(h-heights[i-16])>1) return false;
        }
        return true;
    }
}
