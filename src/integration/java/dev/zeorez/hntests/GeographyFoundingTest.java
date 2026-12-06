package dev.zeorez.hntests;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.geography.Geography;
import net.minecraft.server.level.ServerPlayer;
import static dev.zeorez.hntests.PrototypeServerTest.check;

final class GeographyFoundingTest {
    static void verify(PrototypeServerTest.Suite s,boolean restart) throws Exception {
        var atlas=Geography.get(s.server).atlas();
        boolean full=System.getProperty("hn.test.phase","").startsWith("geoEarth");
        var city=full?atlas.byId(788886):atlas.search("Smyrna",1).get(0);
        if(full){
            check(atlas.size()>100000,"worldwide snapshot");
            check(city!=null && city.name().equals("Kumanovo"),"Kumanovo GeoNames ID");
            check(atlas.search(city.x()+" "+city.z(),1).get(0).id()==city.id(),"X/Z lookup");
        }
        var registry=WorldRegistry.get(s.server);
        if(restart){
            var town=registry.home(s.a.getUUID());
            check(town.id().equals(registry.linkedTown(city.id())) && town.name().equals(city.name()),"persistent town linkage");
            return;
        }
        s.a.setPos(city.x(),100,city.z());s.b.setPos(city.x(),100,city.z());
        GoldCosts.giveGold(s.a,8);GoldCosts.giveGold(s.b,8);
        reject(s,s.a,"town create Berlin");reject(s,s.a,"town create confirm");
        if(full) {
            var water=s.a.blockPosition();
            s.server.overworld().setBlockAndUpdate(water,net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
            execute(s,s.a,"t create");
            check(Geography.get(s.server).status(s.server,city).equals("Available"),"water marker should be available");
            check(GoldCosts.countGold(s.a)==8,"water preview charged gold");
        }
        execute(s,s.a,"town create");execute(s,s.b,"town create");
        s.a.setPos(0,100,0);reject(s,s.a,"town create confirm");reject(s,s.a,"town create");
        check(GoldCosts.countGold(s.a)==8,"movement rejection charged gold");
        s.a.setPos(city.x(),100,city.z());execute(s,s.a,"t create");execute(s,s.a,"t create confirm");
        reject(s,s.b,"town create confirm");reject(s,s.a,"town rename Berlin");
        var town=registry.home(s.a.getUUID());
        check(town.name().equals(city.name()) && town.id().equals(registry.linkedTown(city.id())),"canonical founding");
        s.checkCount(s.a,1);
        check(GoldCosts.countGold(s.a)==6 && GoldCosts.countGold(s.b)==8,"race or gold charge incorrect");
        reject(s,s.b,"geo admin edit 1 4 true");
        if(full) {
            var prague=atlas.byId(3067696);
            check(prague.x()==2953 && prague.z()==-10258 && prague.equals(atlas.locate(2953,-10258)),"Prague shared marker");
            check(Geography.get(s.server).status(s.server,prague).equals("Available"),"Prague marker status");
            s.b.setPos(prague.x(),100,prague.z());execute(s,s.b,"town create");execute(s,s.b,"town create confirm");
            check(registry.home(s.b.getUUID()).name().equals(prague.name()),"Prague founding");
            s.a.setPos(prague.x()+16,100,prague.z());
            reject(s,s.a,"town claim");
            s.a.setPos(city.x()+16,100,city.z()+16);
            reject(s,s.a,"town claim");
            s.a.setPos(city.x()+32,100,city.z());
            reject(s,s.a,"town claim");
            check(GoldCosts.countGold(s.a)==6,"rejected claim charged gold");
            GoldCosts.giveGold(s.a,130);
            s.a.setPos(city.x()+16,100,city.z());
            execute(s,s.a,"town claim");
            s.a.setPos(city.x()+32,100,city.z());
            execute(s,s.a,"town claim");
            s.checkCount(s.a,3);
            execute(s,s.a,"nation create Balkan Federation");
            execute(s,s.a,"nation rename Test Federation");
        }
    }
    private static void execute(PrototypeServerTest.Suite s,ServerPlayer p,String command) throws CommandSyntaxException {
        var source=p.createCommandSourceStack().withSuppressedOutput().withPermission(0);
        check(s.server.getCommands().getDispatcher().execute(command,source)==1,command);
    }
    private static void reject(PrototypeServerTest.Suite s,ServerPlayer p,String command){
        try {execute(s,p,command);}catch(CommandSyntaxException expected){return;}
        throw new AssertionError("Expected rejection: "+command);
    }
}
