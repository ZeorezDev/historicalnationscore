package dev.zeorez.historicalnations.geography;

import com.google.gson.Gson;
import dev.zeorez.historicalnations.map.MapCalibration;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import java.util.zip.ZipFile;

/** Built off-thread, then published as a single immutable snapshot. */
public final class SettlementAtlas {
    public record Alias(String name, int from, int until, String source) {}
    public record Vertex(int x,int z) {}
    public record Override(int id, Integer x, Integer z, Integer radius, boolean disabled, List<Alias> history,
                           List<Vertex> boundary, String boundarySource) {}
    public record City(int id, String name, String ascii, String aliases, String country, String admin,
                       double latitude, double longitude, String feature, String region, int x, int z, int radius, long population,
                       boolean capital, boolean disabled, int priority, List<Alias> history, List<Vertex> boundary) {
        public String nameAt(int year) {
            return history.stream().filter(a -> a.from <= year && year <= a.until).map(Alias::name).findFirst().orElse(name);
        }
        long distance(int bx, int bz) {
            long dx = (long)x-bx, dz = (long)z-bz;
            return dx*dx+dz*dz;
        }
        public boolean contains(int bx, int bz) {
            return boundary.isEmpty()?distance(bx,bz)<=radius*radius:insideBoundary(boundary,bx,bz);
        }
    }
    public static boolean insideBoundary(List<Vertex> ring,double x,double z){
        boolean inside=false;
        for(int a=0,b=ring.size()-1;a<ring.size();b=a++){
            var v=ring.get(a);var u=ring.get(b);
            if((v.z>z)!=(u.z>z) && x<(u.x-v.x)*(z-v.z)/(u.z-v.z)+v.x) inside=!inside;
        }
        return inside;
    }

    public final MapCalibration calibration;
    private List<City> directory=List.of();
    private final Map<Integer,City> ids = new HashMap<>();
    private final NavigableMap<String,List<City>> names = new TreeMap<>();
    private final Map<Long,List<City>> grid = new HashMap<>();
    private final List<Map<Long,City>> levels = new ArrayList<>();
    private static final java.util.regex.Pattern MARKS=java.util.regex.Pattern.compile("\\p{M}+");
    private static final Set<String> EXCLUDED=Set.of("PPLH","PPLQ","PPLW","PPLX");
    private static final Comparator<City> PRIORITY = Comparator.comparing(City::capital).reversed()
            .thenComparing(Comparator.comparingLong(City::population).reversed()).thenComparingInt(City::id);
    private SettlementAtlas(MapCalibration calibration) {
        this.calibration=calibration;
        for (int i=0;i<16;i++) levels.add(new HashMap<>());
    }
    private static long cell(int x,int z) { return ((long)x<<32) | (z&0xffffffffL); }
    public static String fold(String s) {
        return MARKS.matcher(Normalizer.normalize(s,Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT).replace('ı','i').strip();
    }
    public static SettlementAtlas load(MapCalibration cal, Path zip, Path overrides) throws IOException {
        if (!cal.calibrated() || !Double.isFinite(cal.blocksPerDegree()) || cal.blocksPerDegree()<=0)
            throw new IOException("Verified map_tiles/calibration.json required");
        var atlas=new SettlementAtlas(cal);
        Map<String,String> regions=new HashMap<>();
        Path adminFile=zip.resolveSibling("admin1CodesASCII.txt");
        if(Files.isRegularFile(adminFile)) try(var reader=Files.newBufferedReader(adminFile)){
            String line;while((line=reader.readLine())!=null){
                String[] f=line.split("\\t",-1);
                if(f.length>=2)regions.put(f[0],f[1]);
            }
        }
        Map<Integer,List<Alias>> defaults=Map.of(
            472757,List.of(new Alias("Stalingrad",1926,1960,"https://www.getty.edu/vow/TGNFullDisplay?subjectid=7010322")),
            498817,List.of(new Alias("Leningrad",1925,1990,"https://www2.klett.de/sixcms/media.php/229/DO01443032_Loesungen.pdf")),
            554234,List.of(new Alias("Königsberg",1930,1945,"https://www.klgd.ru/city/tourism/progulki_po_kaliningradu.pdf#page=4")),
            3081368,List.of(new Alias("Breslau",1930,1944,"https://www.wroclaw.pl/dla-mieszkanca/kalendarium")),
            3099434,List.of(new Alias("Danzig",1930,1944,"https://muzeumgdansk.pl/edukacja/strefa-rodziny/szczegoly/news/danziggdansk-1945/")),
            3193044,List.of(new Alias("Titograd",1947,1991,"https://podgorica.me/istorija-podgorice/"))
        );
        Map<Integer,Override> changes=new HashMap<>();
        if(Files.exists(overrides)) try(var reader=Files.newBufferedReader(overrides)) {
            for(var o:new Gson().fromJson(reader,Override[].class)) {
                if(o.id<=0 || (o.x==null)!=(o.z==null) || (o.radius!=null && (o.radius<1 || o.radius>32))
                        || changes.put(o.id,o)!=null) throw new IOException("Invalid override "+o.id);
                if(o.boundary!=null && (o.boundary.size()<3 || o.boundary.size()>48
                        || o.boundarySource==null || o.boundarySource.isBlank()))
                    throw new IOException("Boundary needs 3–48 vertices and a source: "+o.id);
                if(o.history!=null) for(var a:o.history)
                    if(a.name==null || a.name.isBlank() || a.source==null || a.source.isBlank() || a.from>a.until)
                        throw new IOException("Invalid historical alias "+o.id);
            }
        }
        var extra=zip.resolveSibling("additional-settlements.txt");
        try(var file=new ZipFile(zip.toFile(),StandardCharsets.UTF_8)) {
            var entry=file.getEntry("cities500.txt");
            if(entry==null) throw new IOException("Missing cities500.txt");
            try(var rows=new BufferedReader(new InputStreamReader(file.getInputStream(entry),StandardCharsets.UTF_8));
                var extraRows=Files.isRegularFile(extra)?Files.newBufferedReader(extra):null) {
                importRows(atlas,cal,regions,defaults,changes,rows);
                if(extraRows!=null) importRows(atlas,cal,regions,defaults,changes,extraRows);
            }
        }
        if(atlas.ids.isEmpty()) throw new IOException("No usable populated places");
        atlas.directory=atlas.ids.values().stream().sorted(Comparator.comparing(City::name,String.CASE_INSENSITIVE_ORDER).thenComparingInt(City::id)).toList();
        atlas.names.values().forEach(group->group.sort(PRIORITY));
        return atlas;
    }

    private static void importRows(SettlementAtlas atlas,MapCalibration cal,Map<String,String> regions,
                                   Map<Integer,List<Alias>> defaults,Map<Integer,Override> changes,
                                   BufferedReader rows) throws IOException {
                String line;
                while((line=rows.readLine())!=null) {
                    String[] f=line.split("\\t",-1);
                    if(line.isBlank() || line.startsWith("#")) continue;
                    if(f.length!=19) throw new IOException("Invalid GeoNames row");
                    if(!f[6].equals("P") || EXCLUDED.contains(f[7])) continue;
                    int id=Integer.parseInt(f[0]);
                    var o=changes.get(id);
                    double latitude=Double.parseDouble(f[4]),longitude=Double.parseDouble(f[5]);
                    if(id<=0 || f[1].isBlank() || f[1].length()>200 || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                            || Math.abs(latitude)>90 || Math.abs(longitude)>180) throw new IOException("Invalid settlement "+id);
                    int x=cal.longitudeToBlockX(longitude), z=cal.latitudeToBlockZ(latitude);
                    if(o!=null && o.x!=null) { x=o.x; z=o.z; }
                    if(!cal.containsBlock(x,z)) continue;
                    long pop=f[14].isEmpty()?0:Long.parseLong(f[14]);
                    int radius=o!=null && o.radius!=null?o.radius:pop>=100000?12:pop>=10000?7:4;
                    var boundary=o==null || o.boundary==null?List.<Vertex>of():List.copyOf(o.boundary);
                    if(!boundary.isEmpty()) {
                        radius=1;
                        for(var vertex:boundary) {
                            long reach=Math.max(Math.abs((long)vertex.x-x),Math.abs((long)vertex.z-z));
                            if(reach>64 || !cal.containsBlock(vertex.x,vertex.z))
                                throw new IOException("Boundary vertex is outside the 64-block settlement envelope: "+id);
                            radius=Math.max(radius,(int)reach);
                        }
                    }
                    String country=new Locale("",f[8]).getDisplayCountry(Locale.ENGLISH);
                    String region=regions.getOrDefault(f[8]+"."+f[10],f[10]);
                    var city=new City(id,f[1],f[2],f[3],f[8],f[10],latitude,longitude,f[7],
                            country+(region.isBlank()?"":" / "+region),x,z,radius,pop,f[7].equals("PPLC"),
                            o!=null && o.disabled,o!=null && (o.x!=null || o.radius!=null)?2:boundary.isEmpty()?0:1,
                            o==null || o.history==null?defaults.getOrDefault(id,List.of()):List.copyOf(o.history),boundary);
                    if(atlas.ids.putIfAbsent(id,city)!=null) throw new IOException("Duplicate GeoNames ID "+id);
                    for(int gx=(x-radius)>>6;gx<=((x+radius)>>6);gx++)
                        for(int gz=(z-radius)>>6;gz<=((z+radius)>>6);gz++)
                            atlas.grid.computeIfAbsent(cell(gx,gz),k->new ArrayList<>()).add(city);
                    for(int i=0;i<atlas.levels.size();i++) {
                        var level=atlas.levels.get(i);
                        level.merge(cell(x>>(i+2),z>>(i+2)),city,(a,b)->PRIORITY.compare(a,b)<=0?a:b);
                    }
                    var keys=new HashSet<String>();
                    for(String n:(f[1]+","+f[2]+","+f[3]+","+city.region+","+country+","+region+","+f[8]).split(",")) keys.add(fold(n));
                    for(var a:city.history) keys.add(fold(a.name));
                    keys.remove("");
                    for(var key:keys) atlas.names.computeIfAbsent(key,k->new ArrayList<>()).add(city);
                }
    }
    /** Directory pages use a stable sort. Exact country/region keys have their own posting lists. */
    public List<City> directory(String query,int offset,int limit){
        if(offset<0 || offset>=directory.size())return List.of();
        String key=fold(query);
        var rows=key.isEmpty()?directory:names.get(key);
        if(rows!=null) return rows.subList(Math.min(offset,rows.size()),Math.min(offset+limit,rows.size()));
        var hits=search(query,Math.min(512,offset+limit));
        return hits.subList(Math.min(offset,hits.size()),hits.size());
    }
    public int size(){return ids.size();}
    public City byId(int id){return ids.get(id);}
    public List<City> search(String query,int limit) {
        String key=fold(query);
        if(key.isEmpty()) return List.of();
        if(key.matches("-?[0-9]{1,8}[ ,;]+-?[0-9]{1,8}")){
            String[] coord=key.split("[ ,;]+");
            int x=Integer.parseInt(coord[0]),z=Integer.parseInt(coord[1]);
            City city=calibration.containsBlock(x,z)?locate(x,z):null;
            return city==null?List.of():List.of(city);
        }
        var result=new LinkedHashSet<City>();
        for(var e:names.tailMap(key,true).entrySet()) {
            if(!e.getKey().startsWith(key)) break;
            for(var c:e.getValue()) {result.add(c); if(result.size()>=limit) return List.copyOf(result);}
        }
        return List.copyOf(result);
    }
    /** Equal-distance matches deliberately have no winner. Disabled places still reserve their zone. */
    public City locate(int x,int z) {
        City best=null; boolean tied=false;
        for(var c:grid.getOrDefault(cell(x>>6,z>>6),List.of())) {
            if(!c.contains(x,z)) continue;
            if(best==null || c.priority>best.priority || (c.priority==best.priority && c.distance(x,z)<best.distance(x,z))) {
                best=c; tied=false;
            } else if(c.priority==best.priority && c.distance(x,z)==best.distance(x,z)) {
                // Distinct GeoNames entries can project to the very same Minecraft block.
                if(c.x==best.x && c.z==best.z) {
                    if(PRIORITY.compare(c,best)<0) best=c;
                } else {
                    tied=true;
                }
            }
        }
        return tied?null:best;
    }
    public List<City> visible(int left,int top,int right,int bottom,int limit) {
        left=Math.max(left,calibration.westBlockX()); right=Math.min(right,calibration.eastBlockX());
        top=Math.max(top,calibration.northBlockZ()); bottom=Math.min(bottom,calibration.southBlockZ());
        if(right<left || bottom<top) return List.of();
        int i=0;
        while(i<levels.size()-1 && ((long)(right-left)/(4L<<i)+2)*((long)(bottom-top)/(4L<<i)+2)>limit*4L) i++;
        var result=new ArrayList<City>();
        for(int gx=left>>(i+2);gx<=(right>>(i+2));gx++) for(int gz=top>>(i+2);gz<=(bottom>>(i+2));gz++) {
            var c=levels.get(i).get(cell(gx,gz));
            if(c!=null && c.x>=left && c.x<=right && c.z>=top && c.z<=bottom) result.add(c);
        }
        result.sort(PRIORITY);
        return result.subList(0,Math.min(limit,result.size()));
    }
}
