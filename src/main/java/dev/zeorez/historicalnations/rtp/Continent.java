package dev.zeorez.historicalnations.rtp;

import dev.zeorez.historicalnations.map.MapCalibration;
import net.minecraft.world.level.ChunkPos;
import java.io.IOException;
import java.util.random.RandomGenerator;
import java.util.zip.GZIPInputStream;

/** Shared click and destination mask. Index 0 is water. See tools/ContinentalAtlas.java. */
public enum Continent {
    EUROPE, ASIA, AFRICA, NORTH_AMERICA, SOUTH_AMERICA, OCEANIA, ANTARCTICA;

    private static final Continent[] IDS=values();
    private static final int W=4608,H=2304;
    private static final byte[] MASK=load();
    // Sparse index of inland cells. Sampling is independent of continent size.
    private static final int[][] INLAND=index();

    private static int[][] index() {
        int[][] points=new int[IDS.length][];
        for(var c:IDS) {
            var cells=java.util.stream.IntStream.builder();
            for(int y=4;y<H;y+=8) for(int x=4;x<W;x+=8) {
                if(MASK[y*W+x]==c.ordinal()+1 && c.interior(x,y)) cells.add(y*W+x);
            }
            points[c.ordinal()]=cells.build().toArray();
        }
        return points;
    }

    private static byte[] load() {
        try(var in=new GZIPInputStream(Continent.class.getResourceAsStream("/geography/continents.gz"))) {
            byte[] bytes=in.readNBytes(W*H);
            if(bytes.length!=W*H || in.read()!=-1) throw new IOException("Invalid continent mask");
            return bytes;
        } catch(IOException ex) { throw new ExceptionInInitializerError(ex); }
    }

    public static Continent at(double lon,double lat) {
        int x=(int)Math.floor((lon+180)*W/360), y=(int)Math.floor((90-lat)*H/180);
        if(x<0 || x>=W || y<0 || y>=H) return null;
        int id=MASK[y*W+x];
        return id==0?null:IDS[id-1];
    }

    public boolean contains(MapCalibration cal,int x,int z) {
        return cal.containsBlock(x,z) && at(cal.toLongitude(x),cal.toLatitude(z))==this;
    }

    /** Sample the whole calibrated projection, leaving a two-cell buffer on the coast and divides. */
    public ChunkPos sample(MapCalibration cal,RandomGenerator random) {
        int[] cells=INLAND[ordinal()];
        for(int n=0;n<32;n++) {
            int cell=cells[random.nextInt(cells.length)];
            int x=cell%W+random.nextInt(-4,4), y=cell/W+random.nextInt(-4,4);
            if(x<2 || x>=W-2 || y<2 || y>=H-2) continue;
            if(MASK[y*W+x]!=ordinal()+1 || !interior(x,y)) continue;
            int bx=cal.longitudeToBlockX((x+.5)*360/W-180);
            int bz=cal.latitudeToBlockZ(90-(y+.5)*180/H);
            if(contains(cal,bx,bz)) return new ChunkPos(bx>>4,bz>>4);
        }
        return null;
    }

    private boolean interior(int x,int y) {
        for(int i=-2;i<=2;i++) for(int j=-2;j<=2;j++)
            if(MASK[(y+j)*W+x+i]!=ordinal()+1) return false;
        return true;
    }
}
