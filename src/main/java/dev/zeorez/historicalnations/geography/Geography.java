package dev.zeorez.historicalnations.geography;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.MapCalibration;
import net.minecraft.network.chat.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import xaero.pac.common.server.api.OpenPACServerAPI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static dev.zeorez.historicalnations.geography.SettlementAtlas.City;

public final class Geography {
    private static final Map<MinecraftServer,Geography> servers=new WeakHashMap<>();
    private final Map<ServerPlayer,Pending> pending=new WeakHashMap<>();
    private record Pending(int id,int chunkX,int chunkZ,String name,int cost,int expires) {}
    public static final class Founding {
        private final int id;
        private final String name;
        private Founding(int id,String name){this.id=id;this.name=name;}
        public int id(){return id;}
        public String name(){return name;}
    }
    private SettlementAtlas atlas;
    private boolean loading;
    private String error="Atlas is loading";
    public static Geography get(MinecraftServer server){return servers.computeIfAbsent(server,k->new Geography());}
    public static Path dataset(MinecraftServer s){return s.getServerDirectory().toPath().resolve(TerritoryConfig.GEO_DATA.get()).normalize();}
    public void reload(MinecraftServer s) {
        if(loading) return;
        loading=true;
        pending.clear();
        atlas=null;
        error="Atlas is loading";
        var path=dataset(s);
        var cal=MapCalibration.fromServer(s);
        boolean bundledDefault=TerritoryConfig.GEO_DATA.get().equals("config/geography/cities500.zip");
        CompletableFuture.supplyAsync(()->{
            try {
                if(!Files.exists(path) && bundledDefault) installBundled(path);
                return SettlementAtlas.load(cal,path,path.resolveSibling("overrides.json"));
            }
            catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}
        }).whenComplete((result,failure)->s.execute(()->{
            loading=false;
            if(failure==null){atlas=result;LogUtils.getLogger().info("Indexed {} GeoNames settlements",atlas.size());}
            else {error="Geography unavailable: "+failure.getCause().getMessage();LogUtils.getLogger().error("Could not load geography from {}",path,failure);}
        }));
    }
    private static void installBundled(Path path) throws java.io.IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temp=Files.createTempFile(path.toAbsolutePath().getParent(),"cities500-",".tmp");
        try(var input=Geography.class.getResourceAsStream("/geography/cities500.zip")){
            if(input==null) throw new java.io.IOException("Bundled GeoNames archive missing");
            Files.copy(input,temp,StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp,path);
        } finally {Files.deleteIfExists(temp);}
    }
    public void editCentre(MinecraftServer s,int id,int x,int z,int radius,boolean disabled) throws java.io.IOException {
        editOverride(s,id,row->{row.addProperty("x",x);row.addProperty("z",z);row.addProperty("radius",radius);row.addProperty("disabled",disabled);row.remove("boundary");row.remove("boundarySource");});
    }
    public void addAlias(MinecraftServer s,int id,SettlementAtlas.Alias alias) throws java.io.IOException {
        editOverride(s,id,row->{
            var aliases=row.has("history")?row.getAsJsonArray("history"):new com.google.gson.JsonArray();
            for(var previous:aliases){
                var a=previous.getAsJsonObject();
                if(alias.from()<=a.get("until").getAsInt() && alias.until()>=a.get("from").getAsInt())
                    throw new IllegalArgumentException("Historical date range overlaps another alias.");
            }
            aliases.add(new com.google.gson.Gson().toJsonTree(alias));row.add("history",aliases);
        });
    }
    private void editOverride(MinecraftServer s,int id,java.util.function.Consumer<com.google.gson.JsonObject> edit) throws java.io.IOException {
        if(loading) throw new java.io.IOException("Wait for the atlas reload.");
        var path=dataset(s).resolveSibling("overrides.json");
        var gson=new com.google.gson.GsonBuilder().setPrettyPrinting().create();
        var rows=Files.exists(path)?com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonArray():new com.google.gson.JsonArray();
        com.google.gson.JsonObject row=null;
        for(var item:rows) if(item.getAsJsonObject().get("id").getAsInt()==id) row=item.getAsJsonObject();
        if(row==null){row=new com.google.gson.JsonObject();row.addProperty("id",id);rows.add(row);}
        edit.accept(row);
        var tmp=Files.createTempFile(path.toAbsolutePath().getParent(),"atlas-",".tmp");
        try {Files.writeString(tmp,gson.toJson(rows));Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        finally {Files.deleteIfExists(tmp);}
        reload(s);
    }
    public City settlement(int id) { return atlas==null?null:atlas.byId(id); }

    public SettlementAtlas atlas() throws CommandSyntaxException {
        if(atlas==null) throw fail(error);
        return atlas;
    }
    static CommandSyntaxException fail(String message){return new SimpleCommandExceptionType(Component.literal(message)).create();}
    public City here(ServerPlayer p) throws CommandSyntaxException {
        var a=atlas();
        var pos=p.blockPosition();
        if(!a.calibration.dimension().equals(p.level().dimension().location()) || !a.calibration.containsBlock(pos.getX(),pos.getZ()))
            throw fail("Outside the calibrated Earth map.");
        var city=a.locate(pos.getX(),pos.getZ());
        if(city==null) throw fail("No unambiguous founding zone here. Move closer to a settlement centre.");
        return city;
    }
    public static String display(City c){return TerritoryConfig.GEO_NAMING.get()==TerritoryConfig.GeoNaming.HISTORICAL?c.nameAt(TerritoryConfig.GEO_YEAR.get()):c.name();}
    public String status(MinecraftServer server,City c){
        if(WorldRegistry.get(server).linkedTown(c.id())!=null) return "Founded";
        if(c.disabled()) return "Disabled";
        if(!xaero.pac.common.server.config.ServerConfig.CONFIG.claimsEnabled.get() || TerritoryConfig.claimLimitForLevel(1)<1) return "Blocked";
        var dim=atlas.calibration.dimension();
        var claims=OpenPACServerAPI.get(server).getServerClaimsManager();
        var key=net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,dim);
        var level=server.getLevel(key);
        if(level==null) return "Blocked";
        for(int gx=(c.x()-c.radius())>>4;gx<=((c.x()+c.radius())>>4);gx++)
            for(int gz=(c.z()-c.radius())>>4;gz<=((c.z()+c.radius())>>4);gz++) {
                int x=Math.max(gx*16,Math.min(gx*16+15,c.x()));
                int z=Math.max(gz*16,Math.min(gz*16+15,c.z()));
                if(claims.get(dim,gx,gz)!=null) continue;
                if(insideFoundingBounds(level,x,z) && c.equals(atlas.locate(x,z))) return "Available";
                for(int px=Math.max(gx<<4,c.x()-c.radius());px<=Math.min((gx<<4)+15,c.x()+c.radius());px++)
                    for(int pz=Math.max(gz<<4,c.z()-c.radius());pz<=Math.min((gz<<4)+15,c.z()+c.radius());pz++)
                        if(c.contains(px,pz) && insideFoundingBounds(level,px,pz) && c.equals(atlas.locate(px,pz))) return "Available";
            }
        return "Blocked";
    }
    private boolean insideFoundingBounds(net.minecraft.server.level.ServerLevel level,int x,int z){
        if(!atlas.calibration.containsBlock(x,z)) return false;
        var pos=new net.minecraft.core.BlockPos(x,level.getSeaLevel(),z);
        return level.getWorldBorder().isWithinBounds(pos);
    }

    private Pending eligible(ServerPlayer p) throws CommandSyntaxException {
        var c=here(p);
        if(c.disabled() || WorldRegistry.get(p.server).linkedTown(c.id())!=null) throw fail("This settlement is disabled or founded.");
        var pos=p.blockPosition();
        if(!p.level().getWorldBorder().isWithinBounds(pos)) throw fail("Choose a founding point inside the world border.");
        var data=WorldRegistry.get(p.server);
        String name=display(c);
        if(data.findTown(name).isPresent()) name+=" ("+c.country()+" "+c.id()+")";
        new TownTerritories(p.server).checkFounding(p,name);
        return new Pending(c.id(),pos.getX()>>4,pos.getZ()>>4,name,GoldCosts.townCreationCost(),p.server.getTickCount()+600);
    }
    public Component preview(ServerPlayer p) throws CommandSyntaxException {
        pending.remove(p);
        var result=eligible(p);
        pending.put(p,result);
        return Component.literal(result.name+" — "+atlas.byId(result.id).region()+" | Available | "+result.cost+" gold ingots  ")
                .append(action("[FOUND TOWN]","/town create confirm")).append("  ").append(action("[CANCEL]","/town create cancel"));
    }
    public static Component action(String label,String command){
        return Component.literal(label).withStyle(s->s.withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,command)));
    }
    public void cancel(ServerPlayer p){pending.remove(p);}
    public static Founding confirm(ServerPlayer p) throws CommandSyntaxException {
        var g=get(p.server);
        var expected=g.pending.remove(p);
        if(expected==null || p.server.getTickCount()>expected.expires) throw fail("Use /town create for a new preview.");
        var actual=g.eligible(p);
        if(expected.id!=actual.id || expected.chunkX!=actual.chunkX || expected.chunkZ!=actual.chunkZ
                || expected.cost!=actual.cost || !expected.name.equals(actual.name)) throw fail("Founding conditions changed. Request another preview.");
        return new Founding(actual.id,actual.name);
    }
}
