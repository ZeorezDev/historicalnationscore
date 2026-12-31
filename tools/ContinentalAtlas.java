import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.zip.GZIPOutputStream;
import javax.imageio.ImageIO;

/**
 * Offline cartography, Java 17. Run from project root with the existing MOTFE
 * MapTiles/minecraft_overworld/z4 directory. No world saves or network access.
 * Shorelines come from zoom 4 (16 blocks/pixel). The polygons divide land only.
 */
public class ContinentalAtlas {
    static final int W=4608, H=2304;
    static final byte[] cells=new byte[W*H];
    static final int[] relief=new int[W*H];
    static Path2D polygon(double... xy) {
        Path2D p=new Path2D.Double();
        p.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2) p.lineTo(xy[i],xy[i+1]);
        p.closePath();
        return p;
    }
    // Atlantic, Greenland/Iceland, Bering Strait, Aleutians and Darién watershed.
    static final Path2D AMERICA=polygon(-180,90,-8,90,-10,74,-25,66,-35,58,-41,32,-29,7,-25,-20,
        -30,-60,-120,-60,-125,6,-129,30,-155,47,-180,49,-180,63,-168.9,65.8,-168,69,-180,73);
    static final Path2D SOUTH=polygon(-125,6,-79,6.9,-77.9,7.2,-77.75,7.7,-77.35,8.12,-77.48,8.5,
        -77.36,8.72,-75,10.7,-71,12.7,-64,11.4,-59,10,-28,8,-24,-60,-125,-60);
    // Atlas / Mediterranean, Suez Canal, Red Sea, Gulf of Aden, Indian Ocean.
    static final Path2D AFRICA=polygon(-35,34,-9,35.9,-5.6,35.97,-2,36,6,38,11,37.55,15,35,24,34,32.32,31.27,
        32.31,30.8,32.35,30.58,32.54,30.31,32.57,29.93,33.9,27.7,38.6,21.5,43.35,12.5,51.7,12,65,-8,
        68,-56,-15,-56,-24,0);
    // Aegean, Dardanelles, Bosporus, Greater Caucasus, Caspian, Ural river and mountains.
    static final Path2D EUROPE=polygon(-30,90,-34,51,-12,36,-5.6,35.97,0,36,6,38,11,37.55,15,35,
        26,34.5,26.9,37,26.1,39.8,26.18,40.03,26.41,40.2,26.72,40.41,28.95,40.96,29.06,41.1,
        29.12,41.23,33,43,37.5,44.7,40,43.55,42.7,43.2,44.6,42.7,46.4,42.54,47.8,41.7,50.2,40.35,
        51.5,44.9,51.9,47.1,51.55,47.47,51.8,48.7,51.1,49.6,51.4,51.22,53.1,51.55,55.1,51.76,
        56.6,51.15,58.5,51.2,59.05,52.3,59,53.4,59.5,54.7,59.35,55.4,60.16,56.8,59.62,58.6,
        59.2,60,59.1,61.6,59.8,63.4,60.4,64.5,62.2,65.2,65.7,66.5,66.3,67.2,64,68,60,69,
        61,70.4,70,75,72,79,55,81,66,90);
    // Lydekker's line separates the Sahul shelf, including New Guinea, from Asian islands.
    static final Path2D OCEANIA=polygon(95,-55,110,-12,125,-11.2,130,-10,133,-7.6,133.4,-5.8,
        131,-3,129.3,-0.3,130,2,127,6,130,13,140,26,160,29,180,34,180,-59);
    static int continent(double lon,double lat) {
        if(lat < -60) return 7;
        if(lat>49 && lat<56 && lon>170) return 4;
        if(AMERICA.contains(lon,lat)) return SOUTH.contains(lon,lat)?5:4;
        if(lon < -125 && lat<48 || OCEANIA.contains(lon,lat)) return 6;
        if(AFRICA.contains(lon,lat)) return 3;
        if(EUROPE.contains(lon,lat)) return 1;
        return 2;
    }
    public static void main(String[] args) throws Exception {
        ImageIO.setUseCache(false);
        for(int tz=-5;tz<5;tz++) for(int tx=-9;tx<9;tx++) {
            BufferedImage tile=ImageIO.read(new File(args[0],tx+"_"+tz+".png"));
            for(int y=0;y<256;y++) for(int x=0;x<256;x++) {
                int i=tx*256+x+W/2,j=tz*256+y+H/2;
                if(j<0||j>=H) continue;
                int c=tile.getRGB(x,y),r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                if(c>>>24<200 || b>r+9 && b>g || r+g+b<60) continue;
                cells[j*W+i]=(byte)continent((i+0.5)/12.8-180,90-(j+0.5)/12.8);
                relief[j*W+i]=(r+g+b)/3;
            }
        }
        try(var out=new GZIPOutputStream(new FileOutputStream("src/main/resources/geography/continents.gz"))){out.write(cells);}
        File dir=new File("src/main/resources/assets/historical_nations/textures/gui/rtp");
        dir.mkdirs();
        int[] palette={0x193041,0x8eaa85,0xb78c63,0xd1af6e,0x779ca4,0x80a17c,0xb47b68,0xa8bdc5};
        var layers=new BufferedImage[8];
        for(int i=0;i<8;i++) layers[i]=new BufferedImage(W/4,H/4,BufferedImage.TYPE_INT_ARGB);
        var noise=new java.util.Random(1936);
        for(int y=0;y<H/4;y++) for(int x=0;x<W/4;x++) {
            int pos=(4*y+2)*W+4*x+2, id=cells[pos];
            boolean edge=false;
            for(int off:new int[]{-4,4,-4*W,4*W}) {
                if(pos+off>=0 && pos+off<cells.length && cells[pos+off]!=id) edge=true;
            }
            int light=noise.nextInt(7)-3;
            if(id!=0) light+=edge?36:(relief[pos]-140)/4;
            else if(edge) light+=22;
            if(x%96==0 || y%96==0) light+=id==0?11:6;
            int rgb=0xff000000;
            for(int shift:new int[]{0,8,16}) rgb|=Math.min(255,Math.max(0,((palette[id]>>shift)&255)+light))<<shift;
            layers[0].setRGB(x,y,rgb);
            if(id!=0) layers[id].setRGB(x,y,edge?0xffffe9a1:0x6affdf83);
        }
        for(int i=0;i<8;i++) ImageIO.write(layers[i],"png",new File(dir,"atlas_"+i+".png"));
    }
}
