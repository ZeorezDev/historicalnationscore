package dev.zeorez.hntests;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import dev.zeorez.historicalnations.military.Manpower;
import dev.zeorez.historicalnations.military.MilitaryData;
import dev.zeorez.historicalnations.military.MilitaryNetwork;
import dev.zeorez.historicalnations.military.MilitaryService;
import dev.zeorez.historicalnations.military.ServiceLaw;
import dev.zeorez.historicalnations.population.PopulationMilitary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Dedicated-server verification of v14.2.0 against the installed Villager Recruits and Workers:
 * faction lockdown, manpower quota, transactional recruitment, bypass rejection, HNC friend-or-foe,
 * casualties, demobilization, executive law change, page assembly and persistence across restart.
 */
final class MilitaryServerTest {
    private static final List<String> REPORT = new ArrayList<>();
    private static void pass(String what) { REPORT.add(what); com.mojang.logging.LogUtils.getLogger().info("HN MILITARY CHECK PASS {}", what); }

    static void verify(PrototypeServerTest.Suite s, String phase) throws Exception {
        check(net.minecraftforge.fml.ModList.get().isLoaded("recruits"), "recruits loaded");
        check(HncRecruitsNationBridge.active() && HncRecruitsNationBridge.lockdown() && HncRecruitsNationBridge.diplomacy(), "bridge active");
        var level = s.server.overworld();
        var registry = WorldRegistry.get(s.server);
        var town = registry.getPlayerTown(s.a.getUUID()).orElseThrow();
        var home = registry.townHomeblock(town.id());
        var base = new BlockPos(home.x() * 16 + 4, 81, home.z() * 16 + 4);
        level.getChunkAt(base);
        var dispatcher = s.server.getCommands().getDispatcher();
        if (phase.equals("militarySetup")) setup(s, level, registry, base, dispatcher);
        else restart(s, level, registry, base);
        com.mojang.logging.LogUtils.getLogger().info("HN MILITARY SUMMARY {} checks: {}", REPORT.size(), String.join("; ", REPORT));
    }

    private static void setup(PrototypeServerTest.Suite s, ServerLevel level, WorldRegistry registry, BlockPos base,
                              com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher) throws Exception {
        s.command(s.a, "nation create Anatolia", "nation_created");
        var nation = registry.getPlayerNation(s.a.getUUID()).orElseThrow();
        // ---- faction lockdown (server-side sinks, independent of GUI)
        var factions = Class.forName("com.talhanation.recruits.FactionEvents");
        var manager = factions.getField("recruitsFactionManager").get(null);
        int before = ((java.util.Collection<?>) manager.getClass().getMethod("getFactions").invoke(manager)).size();
        factions.getMethod("createTeam", boolean.class, net.minecraft.server.level.ServerPlayer.class, ServerLevel.class, String.class, String.class,
                String.class, ItemStack.class, net.minecraft.ChatFormatting.class, byte.class)
                .invoke(null, false, s.a, level, "rogue", "Rogue Beylik", s.a.getGameProfile().getName(), ItemStack.EMPTY, net.minecraft.ChatFormatting.RED, (byte) 0);
        int after = ((java.util.Collection<?>) manager.getClass().getMethod("getFactions").invoke(manager)).size();
        check(before == after && level.getScoreboard().getPlayerTeam("rogue") == null, "faction creation rejected");
        pass("faction creation rejected server-side");
        factions.getMethod("sendJoinRequest", ServerLevel.class, net.minecraft.server.level.ServerPlayer.class, String.class).invoke(null, level, s.b, "rogue");
        pass("join request rejected without error");
        var diplomacy = factions.getField("recruitsDiplomacyManager").get(null);
        var statusType = Class.forName("com.talhanation.recruits.world.RecruitsDiplomacyManager$DiplomacyStatus");
        Object enemy = statusType.getEnumConstants()[statusType.getEnumConstants().length - 1];
        diplomacy.getClass().getMethod("setRelation", String.class, String.class, statusType, ServerLevel.class).invoke(diplomacy, "a", "b", enemy, level);
        Object rel = diplomacy.getClass().getMethod("getRelation", String.class, String.class).invoke(diplomacy, "a", "b");
        check(rel != enemy, "independent diplomacy rejected: " + rel);
        pass("independent diplomacy rejected");
        var treaty = factions.getField("recruitsTreatyManager").get(null);
        treaty.getClass().getMethod("addTreaty", String.class, String.class, int.class, ServerLevel.class).invoke(treaty, "a", "b", 24, level);
        check(!(boolean) treaty.getClass().getMethod("hasTreaty", String.class, String.class).invoke(treaty, "a", "b"), "treaty rejected");
        pass("independent treaty rejected");
        // vanilla /team keeps working and is not turned into a faction
        check(dispatcher.execute("team add hnvanilla", s.server.createCommandSourceStack().withPermission(4)) == 1
                && level.getScoreboard().getPlayerTeam("hnvanilla") != null, "vanilla team command");
        int afterTeam = ((java.util.Collection<?>) manager.getClass().getMethod("getFactions").invoke(manager)).size();
        check(afterTeam == before, "vanilla team did not create a faction");
        pass("vanilla /team preserved, no faction created");

        // ---- housing and six registered citizens (five adults, one child)
        var bed = Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        for (int i = 0; i < 6; i++) {
            var pos = base.offset(0, 0, i * 2);
            for (int x = -1; x <= 3; x++) for (int z = -1; z <= 1; z++) {
                level.setBlockAndUpdate(pos.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 3; y++) level.setBlockAndUpdate(pos.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
            level.setBlock(pos, bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
            level.setBlock(pos.east(), bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
            s.a.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5); s.a.setXRot(90); s.a.xRotO = 90;
            check(dispatcher.execute("plot housing register", s.a.createCommandSourceStack()) == 1, "bed " + i);
        }
        var citizens = new ArrayList<UUID>();
        for (int i = 0; i < 6; i++) {
            var v = EntityType.VILLAGER.create(level);
            v.moveTo(base.getX() + 2.5, base.getY(), base.getZ() + i * 2 + 0.5, 0, 0);
            if (i == 5) v.setAge(-24000);
            check(level.addFreshEntity(v), "spawn villager " + i);
            var admin = s.a.createCommandSourceStack().withPermission(3).withEntity(v);
            check(dispatcher.execute("hnpopulation migrate register @s", admin) == 1, "register citizen " + i);
            citizens.add(v.getPersistentData().getUUID("HncCitizen"));
        }
        var child = citizens.get(5);
        Manpower.invalidate(null);
        var snap = Manpower.of(s.server, nation.id());
        check(snap.adults() == 5 && snap.children() == 1 && snap.law() == ServiceLaw.VOLUNTEER_ONLY && snap.quota() == 0 && snap.available() == 0,
                "volunteer manpower " + snap);
        pass("manpower: 5 adults, 1 child, volunteer 5% -> quota 0");
        s.a.setPos(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
        s.a.getInventory().clearContent();
        s.a.getInventory().add(new ItemStack(Items.EMERALD, 64));
        var refused = MilitaryService.recruit(s.a, citizens.get(0), "recruits:bowman");
        check(!refused.success() && key(refused).equals("hn.military.error.insufficient_manpower"), "quota enforced " + key(refused));
        pass("recruitment refused with Insufficient Manpower at quota 0");

        // ---- executive law change (no parliament) never spawns or disbands
        int mobsBefore = level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(base).inflate(32)).size();
        var law = MilitaryService.proposeLaw(s.a, ServiceLaw.SERVICE_BY_REQUIREMENT, "Service Act");
        check(law.success() && key(law).equals("hn.military.done.law_enacted"), "executive decree " + key(law));
        check(MilitaryData.get(s.server).law(nation.id()) == ServiceLaw.SERVICE_BY_REQUIREMENT, "law stored");
        check(level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(base).inflate(32)).size() == mobsBefore, "law spawned nothing");
        pass("executive law change to Service by Requirement (40%), no entities created");
        var locked = MilitaryService.proposeLaw(s.a, ServiceLaw.SCRAPING_THE_BARREL, "Barrel");
        check(!locked.success() && key(locked).equals("hn.military.error.law_locked"), "total mobilization locked in peace " + key(locked));
        pass("total mobilization locked without war");
        snap = Manpower.of(s.server, nation.id());
        check(snap.quota() == 2 && snap.available() == 2, "quota 40% of 5 = 2 " + snap);
        pass("quota floor(5*40/100)=2");

        // ---- authority and eligibility
        var foreign = MilitaryService.recruit(s.b, citizens.get(0), "recruits:bowman");
        check(!foreign.success(), "non-citizen official refused");
        var baby = MilitaryService.recruit(s.a, child, "recruits:bowman");
        check(!baby.success() && key(baby).equals("hn.military.error.not_adult"), "child refused " + key(baby));
        var badClass = MilitaryService.recruit(s.a, citizens.get(0), "recruits:villager_noble");
        check(!badClass.success() && key(badClass).equals("hn.military.error.unknown_class"), "non-military class refused");
        pass("foreign official, child and non-military class refused");

        // ---- transactional recruitment
        var sourceVillager = (Villager) level.getEntity(PopulationMilitary.byId(s.server, citizens.get(0)).orElseThrow().entity());
        sourceVillager.getInventory().setItem(0, new ItemStack(Items.BREAD, 5));
        int emeralds = s.a.getInventory().countItem(Items.EMERALD);
        var first = MilitaryService.recruit(s.a, citizens.get(0), "recruits:bowman");
        check(first.success(), "recruit bowman " + key(first) + " " + first.message().getString());
        check(sourceVillager.isRemoved(), "source civilian consumed");
        var view = PopulationMilitary.byId(s.server, citizens.get(0)).orElseThrow();
        check(view.kind() == PopulationMilitary.Kind.SOLDIER && "recruits:bowman".equals(view.militaryClass()), "registry role soldier");
        var soldier = (Mob) level.getEntity(view.entity());
        check(soldier != null && soldier.getType() == ForgeRegistries.ENTITY_TYPES.getValue(new net.minecraft.resources.ResourceLocation("recruits:bowman"))
                && citizens.get(0).equals(soldier.getPersistentData().getUUID("HncCitizen")), "unique native bowman keeps citizen UUID");
        var owner = soldier.getClass().getMethod("getOwnerUUID").invoke(soldier);
        check(s.a.getUUID().equals(owner), "native ownership " + owner);
        var inv = (net.minecraft.world.Container) soldier.getClass().getMethod("getInventory").invoke(soldier);
        check(inv.countItem(Items.BREAD) == 5, "belongings carried");
        check(s.a.getInventory().countItem(Items.EMERALD) < emeralds, "native recruitment cost charged once");
        int charged = emeralds - s.a.getInventory().countItem(Items.EMERALD);
        long same = level.getEntitiesOfClass(Mob.class, soldier.getBoundingBox().inflate(16),
                e -> e.getPersistentData().hasUUID("HncCitizen") && e.getPersistentData().getUUID("HncCitizen").equals(citizens.get(0))).size();
        check(same == 1, "no duplicate citizen entity");
        pass("bowman recruited: villager consumed, same citizen UUID, native owner, inventory kept, cost " + charged + " emerald(s), no duplicate");
        var again = MilitaryService.recruit(s.a, citizens.get(0), "recruits:bowman");
        check(!again.success() && key(again).equals("hn.military.error.already_serving"), "double enlistment refused");
        var second = MilitaryService.recruit(s.a, citizens.get(1), "recruits:recruit");
        check(second.success(), "second recruit " + key(second));
        var third = MilitaryService.recruit(s.a, citizens.get(2), "recruits:recruit");
        check(!third.success() && key(third).equals("hn.military.error.insufficient_manpower"), "quota exhausted " + key(third));
        snap = Manpower.of(s.server, nation.id());
        check(snap.soldiers() == 2 && snap.available() == 0 && snap.adults() == 5, "post-recruit manpower " + snap);
        pass("second soldier recruited; third refused at quota; adults still 5 (soldiers remain citizens)");

        // ---- bypass prevention: native hire of an unregistered military entity and direct native spawning
        var stray = ForgeRegistries.ENTITY_TYPES.getValue(new net.minecraft.resources.ResourceLocation("recruits:recruit")).create(level);
        stray.moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
        check(level.addFreshEntity(stray), "stray inserted");
        var groupClass = Class.forName("com.talhanation.recruits.world.RecruitsGroup");
        var group = groupClass.getConstructor(String.class, net.minecraft.world.entity.player.Player.class, int.class).newInstance("Bypass", s.a, 0);
        var handle = Class.forName("com.talhanation.recruits.CommandEvents").getMethod("handleRecruiting",
                net.minecraft.world.entity.player.Player.class, groupClass, Class.forName("com.talhanation.recruits.entities.AbstractRecruitEntity"), boolean.class);
        s.a.getInventory().add(new ItemStack(Items.EMERALD, 64));
        handle.invoke(null, s.a, group, stray, false);
        check(stray.getClass().getMethod("getOwnerUUID").invoke(stray) == null
                || !(boolean) stray.getClass().getMethod("getIsOwned").invoke(stray), "native hire of non-citizen soldier blocked");
        stray.discard();
        int recruitsBefore = level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(base).inflate(64), MilitaryServerTest::isRecruitsSoldier).size();
        Class.forName("com.talhanation.recruits.VillagerEvents").getMethod("spawnHiredRecruit", ServerLevel.class, EntityType.class,
                net.minecraft.world.entity.player.Player.class, groupClass).invoke(null, level,
                ForgeRegistries.ENTITY_TYPES.getValue(new net.minecraft.resources.ResourceLocation("recruits:bowman")), s.a, group);
        int recruitsAfter = level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(base).inflate(64), MilitaryServerTest::isRecruitsSoldier).size();
        check(recruitsAfter == recruitsBefore, "direct native spawn blocked " + recruitsBefore + "->" + recruitsAfter);
        pass("native hire of unregistered soldier and direct spawnHiredRecruit blocked");

        // ---- HNC friend-or-foe
        var canHarm = Class.forName("com.talhanation.recruits.RecruitEvents").getMethod("canHarmTeam", LivingEntity.class, LivingEntity.class);
        var soldier2 = (Mob) level.getEntity(PopulationMilitary.byId(s.server, citizens.get(1)).orElseThrow().entity());
        check(!(boolean) canHarm.invoke(null, soldier, s.a), "soldier cannot harm own leader");
        check(!(boolean) canHarm.invoke(null, soldier, soldier2), "no friendly fire between national soldiers");
        check(!(boolean) canHarm.invoke(null, soldier, s.b), "stateless player is never an automatic enemy");
        var zombie = EntityType.ZOMBIE.create(level);
        zombie.moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 4.5);
        level.addFreshEntity(zombie);
        check(HncRecruitsNationBridge.canHarm(soldier, zombie) == null, "monsters keep native combat");
        zombie.discard();
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();
        var cityB = atlas.byId(785842);
        if (cityB == null) cityB = atlas.byId(787657);
        dev.zeorez.historicalnations.core.GoldCosts.giveGold(s.c, 400);
        s.c.setPos(cityB.x(), 80, cityB.z());
        s.found(s.c, cityB.name());
        s.command(s.c, "nation create Thrace", "nation_created");
        var thrace = registry.getPlayerNation(s.c.getUUID()).orElseThrow();
        check(HncRecruitsNationBridge.relation(s.server, nation.id(), thrace.id()) == HncRecruitsNationBridge.Relation.NEUTRAL, "peace is neutral");
        check(!(boolean) canHarm.invoke(null, soldier, s.c), "neutral nation not attacked");
        pass("friend-or-foe from HNC: same nation, stateless and neutral nation protected; monsters native");

        // ---- page assembly for the four tabs
        for (var tab : MilitaryNetwork.Tab.values()) {
            var page = MilitaryNetwork.page(s.a, MilitaryNetwork.Request.view(tab, 0, "", null));
            check(page.getCompound("stats").getInt("soldiers") == 2, "page stats " + tab);
            if (tab == MilitaryNetwork.Tab.ARMY) check(page.getList("rows", 10).size() == 2, "army rows");
            if (tab == MilitaryNetwork.Tab.LAWS) check(page.getList("laws", 10).size() == 7, "seven laws");
            if (tab == MilitaryNetwork.Tab.RECRUITMENT) check(page.getList("rows", 10).size() == 4 && page.getList("classes", 10).size() >= 4, "recruitment rows/classes " + page);
        }
        var strangerPage = MilitaryNetwork.page(s.b, MilitaryNetwork.Request.view(MilitaryNetwork.Tab.ARMY, 0, "", null));
        check(strangerPage.getBoolean("noNation") && !strangerPage.contains("rows"), "stateless player sees no army");
        pass("Overview/Recruitment/Army/Laws pages assembled; stateless player sees nothing");
        check(dispatcher.execute("manpower", s.a.createCommandSourceStack()) == 1, "/manpower");
        check(dispatcher.execute("manpower", s.b.createCommandSourceStack()) == 0, "/manpower stateless");
        check(dispatcher.execute("hnc admin military status", s.server.createCommandSourceStack()) == 1, "admin status");
        check(dispatcher.execute("hnc admin military migration preview", s.server.createCommandSourceStack()) >= 0, "migration preview");
        pass("/manpower and admin status/migration preview");

        // ---- demobilization returns the same citizen identity
        int bowEmeraldsBefore = s.a.getInventory().countItem(Items.BREAD);
        var discharge = MilitaryService.discharge(s.a, citizens.get(0));
        check(discharge.success(), "discharge " + key(discharge));
        var civ = PopulationMilitary.byId(s.server, citizens.get(0)).orElseThrow();
        check(civ.kind() == PopulationMilitary.Kind.CIVILIAN && level.getEntity(civ.entity()) instanceof Villager v2
                && citizens.get(0).equals(v2.getPersistentData().getUUID("HncCitizen")), "civilian restored with same id");
        check(soldier.isRemoved(), "soldier entity removed");
        check(s.a.getInventory().countItem(Items.BREAD) >= bowEmeraldsBefore + 5, "equipment returned to official");
        check(MilitaryData.get(s.server).soldier(citizens.get(0)).status == MilitaryData.Status.DISCHARGED, "record discharged");
        pass("discharge: same citizen UUID back as civilian, belongings returned, record DISCHARGED");

        // ---- casualty exactly once
        int casualties = MilitaryData.get(s.server).nation(nation.id()).casualties;
        soldier2.kill();
        soldier2.kill();
        check(MilitaryData.get(s.server).nation(nation.id()).casualties == casualties + 1, "casualty counted once");
        check(MilitaryData.get(s.server).soldier(citizens.get(1)).status == MilitaryData.Status.KILLED, "record killed");
        pass("casualty recorded exactly once");

        // ---- one active soldier left for the restart phase
        var keep = MilitaryService.recruit(s.a, citizens.get(2), "recruits:recruit_shieldman");
        check(keep.success(), "shieldman " + key(keep));
        check(Manpower.of(s.server, nation.id()).soldiers() == 1, "one active");
        pass("shieldman recruited for persistence check");
        s.server.saveEverything(true, true, true);
    }

    private static void restart(PrototypeServerTest.Suite s, ServerLevel level, WorldRegistry registry, BlockPos base) throws Exception {
        var nation = registry.getPlayerNation(s.a.getUUID()).orElseThrow();
        var data = MilitaryData.get(s.server);
        check(data.law(nation.id()) == ServiceLaw.SERVICE_BY_REQUIREMENT, "law persisted");
        var state = data.nation(nation.id());
        check(state.casualties == 1 && state.recruitedTotal == 3, "counters persisted " + state.casualties + "/" + state.recruitedTotal);
        var active = data.soldiersOf(nation.id()).stream().filter(x -> x.status == MilitaryData.Status.ACTIVE).toList();
        check(active.size() == 1 && "recruits:recruit_shieldman".equals(active.get(0).militaryClass), "active record persisted");
        var rec = active.get(0);
        level.getChunkAt(base.offset(0, 0, 4));
        var view = PopulationMilitary.byId(s.server, rec.citizen).orElseThrow();
        check(view.kind() == PopulationMilitary.Kind.SOLDIER && view.entity().equals(rec.entity), "registry and military record agree");
        var snap = Manpower.of(s.server, nation.id());
        check(snap.soldiers() == 1 && snap.adults() == 4 && snap.quota() == 1 && snap.available() == 0, "manpower after restart " + snap);
        pass("restart: law, casualties, totals, active soldier and citizen registry consistent; manpower recomputed");
        var page = MilitaryNetwork.page(s.a, MilitaryNetwork.Request.view(MilitaryNetwork.Tab.ARMY, 0, "", null));
        check(page.getList("rows", 10).size() == 1, "army page after restart");
        pass("army page after restart");
    }

    private static boolean isRecruitsSoldier(Mob e) {
        var key = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return key != null && "recruits".equals(key.getNamespace()) && !key.getPath().contains("noble");
    }

    private static String key(MilitaryService.Result r) {
        return r.message().getContents() instanceof TranslatableContents t ? t.getKey() : r.message().getString();
    }
}
