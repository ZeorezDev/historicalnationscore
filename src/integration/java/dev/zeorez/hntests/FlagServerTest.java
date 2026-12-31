package dev.zeorez.hntests;

import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.geography.Geography;
import dev.zeorez.historicalnations.party.PartyLogoStorage;
import java.nio.file.*;
import static dev.zeorez.hntests.PrototypeServerTest.check;

final class FlagServerTest {
    static void run(PrototypeServerTest.Suite suite,String phase) throws Exception {
        var w=WorldRegistry.get(suite.server);
        var a=suite.player("HnNetA");
        var actor=a.getUUID();
        if (phase.equals("flagSetup")) {
            var city=Geography.get(suite.server).atlas().byId(788886);
            GoldCosts.giveGold(a,400);
            a.setPos(city.x(),80,city.z()); suite.found(a,city.name());
            var nation=w.createNation(actor,"Flag Republic");
            var town=w.getPlayerTown(actor).orElseThrow();
            check(w.canEditFlag(actor,town.id(),false) && w.canEditFlag(actor,nation.id(),true),"edit rights");
            check(!w.canEditFlag(suite.b.getUUID(),town.id(),false) && !w.canEditFlag(actor,nation.id(),false),"owner scope");
            Files.writeString(Path.of("owners.txt"),town.id()+" "+nation.id());
            PoliticsConfig.LOGO_UPLOAD_COOLDOWN_SECONDS.set(0); PoliticsConfig.SPEC.save();
        } else {
            var town=w.getPlayerTown(actor).orElseThrow();
            var nation=w.renameNation(actor,"Renamed Republic");
            check(!w.townFlags.containsKey(town.id()),"town removal persisted");
            String hash=w.nationFlags.get(nation.id());
            check(hash!=null && PartyLogoStorage.logoExists(suite.server,hash),"nation flag survived restart and rename");
            PartyLogoStorage.garbageCollectUnreferenced(suite.server,w);
            check(PartyLogoStorage.logoExists(suite.server,hash),"active flag survived image cleanup");
        }
    }
}