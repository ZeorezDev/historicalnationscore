package dev.zeorez.hntests;

import dev.zeorez.historicalnations.geography.SettlementAtlas;
import dev.zeorez.historicalnations.map.MapCalibration;
import java.nio.file.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;

public final class AtlasIndexTest {
    private static void check(boolean result,String message){if(!result)throw new AssertionError(message);}
    private static String row(int id,String name,String alias,double lon,String code){
        return String.join("\t",""+id,name,name,alias,"1",Double.toString(lon),"P",code,"ZZ","","01","","","","1200","","","UTC","2026-01-01")+"\n";
    }
    public static void main(String[] args) throws Exception {
        Path dir=Path.of(args[0]);Files.createDirectories(dir);
        var archive=dir.resolve("synthetic-index-test.zip");var edits=dir.resolve("test-overrides.json");
        try(var out=new ZipOutputStream(Files.newOutputStream(archive))){
            out.putNextEntry(new ZipEntry("cities500.txt"));
            out.write((row(1,"İzmir","Smyrna",1,"PPL")+row(2,"Twin","",1.02,"PPL")+row(3,"Twin","",2,"PPL")
                    +row(4,"Abandoned","",3,"PPLQ")).getBytes(StandardCharsets.UTF_8));
        }
        var cal=new MapCalibration(500,null,true,true,-36864,36863,-18432,18431,0,0,204.8);
        var atlas=SettlementAtlas.load(cal,archive,edits.resolveSibling("absent.json"));
        check(atlas.size()==3,"feature filter");check(atlas.search("izmir",5).size()==1,"Turkish lookup");
        check(atlas.search("smy",5).get(0).id()==1,"alias prefix");check(atlas.search("Twin",5).size()==2,"homonyms");
        check(atlas.locate(205,-205).id()==1,"nearest");check(atlas.locate(207,-205)==null,"ambiguous midpoint");
        check(atlas.locate(0,0)==null,"wilderness");check(atlas.visible(200,-210,212,-200,20).size()==2,"viewport");
        Files.writeString(edits,"[{\"id\":2,\"x\":205,\"z\":-205,\"radius\":2,\"disabled\":true,\"history\":[{\"name\":\"Old Twin\",\"from\":1930,\"until\":1940,\"source\":\"test fixture\"}]}]");
        atlas=SettlementAtlas.load(cal,archive,edits);
        check(atlas.locate(205,-205).id()==2 && atlas.byId(2).disabled(),"priority and disabled reservation");
        check(atlas.byId(2).nameAt(1936).equals("Old Twin") && atlas.byId(2).nameAt(1950).equals("Twin"),"dated alias");
        for(double angle:new double[]{-89.9,-45.55,-0.1,0,25.3,89.9}){
            check(Math.abs(cal.toLatitude(cal.latitudeToBlockZ(angle))-angle)<=0.5/204.8,"latitude roundtrip");
            check(Math.abs(cal.toLongitude(cal.longitudeToBlockX(angle))-angle)<=0.5/204.8,"longitude roundtrip");
        }
        Files.writeString(edits,"[{\"id\":3,\"boundarySource\":\"test fixture\",\"boundary\":[{\"x\":380,\"z\":-230},{\"x\":430,\"z\":-230},{\"x\":430,\"z\":-190},{\"x\":380,\"z\":-190}]}]");
        atlas=SettlementAtlas.load(cal,archive,edits);
        check(atlas.locate(384,-225).id()==3 && atlas.locate(379,-225)==null,"polygon indexing");
        System.out.println("ATLAS INDEX CHECKS PASSED (synthetic fixture)");
    }
}
