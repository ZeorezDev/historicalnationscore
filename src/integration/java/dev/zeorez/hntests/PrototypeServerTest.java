package dev.zeorez.hntests;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.api.HistoricalNationsApi;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.Direction;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.config.ServerConfig;
import xaero.pac.common.server.player.config.api.v2.PlayerConfigOptions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/** Test-only Forge mod. Runs only when explicitly invoked in a disposable server. */
@Mod("hn_integration_tests")
public final class PrototypeServerTest {
    private boolean ran;
    private boolean panelStarted, panelObserved;
    private final java.util.Set<UUID> panelAcks = new java.util.HashSet<>();
    private int mapNetStage;
    private final java.util.Set<UUID> mapAcks = new java.util.HashSet<>();
    private int shopNetStage;
    private final java.util.Map<String, java.util.Set<UUID>> shopAcks = new java.util.HashMap<>();
    private int indNetStage;
    private final java.util.Map<String, java.util.Set<UUID>> indAcks = new java.util.HashMap<>();
    private UUID indNetFactoryId;
    private UUID indNetTownId;
    private int parlNetStage;
    private final java.util.Map<String, java.util.Set<UUID>> parlAcks = new java.util.HashMap<>();
    private UUID parlNetNationId;
    private UUID parlNetBillId;
    private int chronNetStage;
    private final java.util.Map<String, java.util.Set<UUID>> chronAcks = new java.util.HashMap<>();
    private int pvNetStage;
    private final java.util.Map<String, String> pvAckArgs = new java.util.HashMap<>();
    private UUID pvNetNationId;
    private String pvNetParty1Id = "";
    private String pvNetParty2Id = "";
    private String pvNetV1Hash = "";
    private int pvNetInitialNationColor;
    private net.minecraft.core.BlockPos pvBoothPos;
    private net.minecraft.core.BlockPos pvBoxPos;
    private net.minecraft.core.BlockPos shopNetChestPos;
    private UUID shopNetShopId;
    private UUID shopNetRaceShopId;
    private boolean saleOffered;
    private int saleTick;
    private String competingTrade;

    public PrototypeServerTest() {
        MinecraftForge.EVENT_BUS.addListener(this::tick);
        if ("panelNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerPanelAck);
        if ("mapNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerMapAck);
        if ("shopNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerShopAck);
        if ("industryNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerIndustryAck);
        if ("parliamentNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerParliamentAck);
        if ("chronicleNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerChronicleAck);
        if ("partyVisualNetwork".equals(System.getProperty("hn.test.phase")))
            MinecraftForge.EVENT_BUS.addListener(this::registerPartyVisualAck);
    }
    private void registerPartyVisualAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnpvack")
                .then(net.minecraft.commands.Commands.argument("step", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .then(net.minecraft.commands.Commands.argument("arg", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                .executes(c -> {
                                    String step = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "step");
                                    String arg = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "arg");
                                    pvAckArgs.put(step, arg);
                                    return 1;
                                }))));
    }
    private void registerChronicleAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnchronack")
                .then(net.minecraft.commands.Commands.argument("step", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .executes(c -> {
                            String step = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "step");
                            chronAcks.computeIfAbsent(step, k -> new java.util.HashSet<>())
                                    .add(c.getSource().getPlayerOrException().getUUID());
                            return 1;
                        })));
    }
    private void registerParliamentAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnparlack")
                .then(net.minecraft.commands.Commands.argument("step", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .executes(c -> {
                            String step = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "step");
                            parlAcks.computeIfAbsent(step, k -> new java.util.HashSet<>())
                                    .add(c.getSource().getPlayerOrException().getUUID());
                            return 1;
                        })));
    }
    private void registerIndustryAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnindustryack")
                .then(net.minecraft.commands.Commands.argument("step", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .executes(c -> {
                            String step = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "step");
                            indAcks.computeIfAbsent(step, k -> new java.util.HashSet<>())
                                    .add(c.getSource().getPlayerOrException().getUUID());
                            return 1;
                        })));
    }
    private void registerShopAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnshopack")
                .then(net.minecraft.commands.Commands.argument("step", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .executes(c -> {
                            String step = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "step");
                            shopAcks.computeIfAbsent(step, k -> new java.util.HashSet<>())
                                    .add(c.getSource().getPlayerOrException().getUUID());
                            return 1;
                        })));
    }
    private void registerMapAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnmapack").executes(c -> {
            mapAcks.add(c.getSource().getPlayerOrException().getUUID());
            return 1;
        }));
    }
    private void registerPanelAck(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("hnpanelack").executes(c -> {
            panelAcks.add(c.getSource().getPlayerOrException().getUUID());
            return 1;
        }));
    }
    private int fixtureReady;
    private void tick(TickEvent.ServerTickEvent event) {
        String phase = System.getProperty("hn.test.phase", "");
        MinecraftServer server = event.getServer();
        if (ran || phase.isEmpty() || event.phase != TickEvent.Phase.END || server.getTickCount() < 40) return;
        if(phase.startsWith("rtp") && server.getTickCount()<1200) {
            try { dev.zeorez.historicalnations.geography.Geography.get(server).atlas(); }
            catch(CommandSyntaxException loading) { return; }
        }
        if(phase.equals("rtpEarth")) {
            try {
                if(!EarthTerrainTest.tick(server)) return;
                LogUtils.getLogger().info("HN INTEGRATION PASS rtpEarth");
            } catch(Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL rtpEarth",error);
            }
            ran=true;
            server.halt(false);
            return;
        }
        if(phase.equals("bulkNetwork")) {
            if(BulkClaimTest.network(server)) { ran=true; server.halt(false); }
            return;
        }
        if(phase.equals("warSetup") && server.getTickCount()%20!=0) return;
        if(phase.equals("populationBenchmark")) {
            try {
                if(PopulationLoadTest.tick(server)) { ran=true; server.halt(false); }
            } catch(Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL populationBenchmark",error);
                ran=true; server.halt(false);
            }
            return;
        }
        if((phase.startsWith("bulk") || phase.startsWith("flag") || phase.startsWith("justice") || phase.startsWith("geo") || phase.startsWith("population") || phase.startsWith("military") || phase.startsWith("ideology") || phase.startsWith("agriculture") || phase.startsWith("property") || java.util.Set.of("shopSetup","travelSetup","warSetup","industrySetup","industryRestart","industryAbsent","industryNetwork","parliamentSetup","parliamentRestart","parliamentNetwork","notifySetup","notifyRestart","chronicleSetup","chronicleRestart","chronicleNetwork","partyVisualSetup","partyVisualRestart","partyVisualNetwork").contains(phase))
                && server.getTickCount()<1200) {
            try { dev.zeorez.historicalnations.geography.Geography.get(server).atlas(); }
            catch(CommandSyntaxException loading){return;}
        }
        if((phase.startsWith("population") || phase.startsWith("military")) && server.getTickCount()<1200) {
            if(fixtureReady==0) {
                try {
                    var city=dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                    server.overworld().setChunkForced(city.x()>>4,city.z()>>4,true);
                    fixtureReady=server.getTickCount()+40;
                } catch(CommandSyntaxException loading) { return; }
            }
            if(server.getTickCount()<fixtureReady) return;
        }
        if (phase.equals("industryNetwork")) {
            try {
                if (server.getTickCount() > 9600) throw new AssertionError("industryNetwork timeout at stage " + indNetStage);
                var a = server.getPlayerList().getPlayerByName("HnNetA");
                var b = server.getPlayerList().getPlayerByName("HnNetB");
                if (a == null || b == null) return;
                var suite = new Suite(server);
                var level = server.overworld();
                var data = WorldRegistry.get(server);
                var book = dev.zeorez.historicalnations.industry.FactoryRegistry.get(server);

                if (indNetStage == 0) {
                    var city = dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                    int gy = 80;
                    a.teleportTo(level, city.x() + 0.5, gy, city.z() + 0.5, 0f, 0f);
                    b.teleportTo(level, city.x() + 1.5, gy, city.z() + 0.5, 0f, 0f);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a, 200);
                    suite.found(a, city.name());
                    var t = suite.api.getPlayerTown(a.getUUID()).orElseThrow();
                    suite.command(a, "nation create Yugoslavia", "nation_created");
                    suite.command(a, "town invite HnNetB", "invited");
                    suite.command(b, "town accept " + city.name(), "town_joined");
                    var disp = server.getCommands().getDispatcher();
                    var srcA = a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
                    check(disp.execute("plot set industrial", srcA) == 1, "Net plot set industrial");
                    check(disp.execute("factory create municipal Belgrade Works", srcA) == 1, "Net factory created");
                    var fac = book.factories.values().iterator().next();
                    indNetFactoryId = fac.id;
                    indNetTownId = t.id();
                    a.sendSystemMessage(Component.literal("HN_IND_A_START " + indNetFactoryId + " " + indNetTownId));
                    indNetStage = 1;
                    return;
                }
                if (indNetStage == 1) {
                    if (!indAcks.getOrDefault("a_gui_done", java.util.Set.of()).contains(a.getUUID())) return;
                    var fac = book.factories.get(indNetFactoryId);
                    check(fac != null && fac.name.equals("Belgrade Heavy Works"), "Client A GUI rename applied on server");
                    b.sendSystemMessage(Component.literal("HN_IND_B_ACCEPT " + indNetFactoryId + " " + indNetTownId));
                    indNetStage = 2;
                    return;
                }
                if (indNetStage == 2) {
                    if (!indAcks.getOrDefault("a_map_done", java.util.Set.of()).contains(a.getUUID())
                            || !indAcks.getOrDefault("b_done", java.util.Set.of()).contains(b.getUUID())) return;
                    var fac = book.factories.get(indNetFactoryId);
                    check(fac != null && fac.staff.containsKey(b.getUUID()), "Client B accepted factory staff invite");
                    LogUtils.getLogger().info("HN INTEGRATION PASS industryNetwork");
                }
            } catch (Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL industryNetwork", error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("partyVisualNetwork")) {
            try {
                if (server.getTickCount() > 14400) throw new AssertionError("partyVisualNetwork timeout at stage " + pvNetStage);
                var a = server.getPlayerList().getPlayerByName("HnNetA");
                var b = server.getPlayerList().getPlayerByName("HnNetB");
                if (a == null || b == null) return;
                var suite = new Suite(server);
                var level = server.overworld();
                var data = WorldRegistry.get(server);
                var disp = server.getCommands().getDispatcher();

                if (pvNetStage == 0) {
                    dev.zeorez.historicalnations.core.PoliticsConfig.RESIDENCE.set(0);
                    dev.zeorez.historicalnations.core.PoliticsConfig.LOGO_UPLOAD_COOLDOWN_SECONDS.set(0);
                    dev.zeorez.historicalnations.party.PartyLogoStorage.clearCooldownsForTests();

                    var city = dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                    int chunkX = (city.x() >> 4) * 16;
                    int chunkZ = (city.z() >> 4) * 16;
                    int gy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, city.x(), city.z());
                    if (gy < -60) gy = -60;
                    // Build solid stone floor across Kumanovo's chunk so physical booth & box sit right in front of HnNetB
                    for (int dx = 0; dx < 16; dx++) {
                        for (int dz = 0; dz < 16; dz++) {
                            level.setBlockAndUpdate(new net.minecraft.core.BlockPos(chunkX + dx, gy, chunkZ + dz), Blocks.STONE.defaultBlockState());
                        }
                    }
                    a.teleportTo(level, city.x() + 0.5, gy + 1, city.z() + 0.5, 0f, 0f);
                    b.teleportTo(level, chunkX + 7.5, gy + 1, chunkZ + 5.5, 0f, 0f);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a, 300);
                    suite.found(a, city.name());
                    suite.command(a, "nation create Yugoslavia", "nation_created");
                    suite.command(a, "town invite HnNetB", "invited");
                    suite.command(b, "town accept " + city.name(), "town_joined");

                    var town = data.getPlayerTown(a.getUUID()).orElseThrow();
                    var nation = data.getPlayerNation(a.getUUID()).orElseThrow();
                    pvNetNationId = nation.id();
                    pvNetInitialNationColor = data.nationColor(pvNetNationId);
                    var claimedChunk = data.territoryLocations(town.id()).iterator().next();
                    int cX = claimedChunk.x() * 16;
                    int cZ = claimedChunk.z() * 16;
                    b.teleportTo(level, cX + 7.5, gy + 1, cZ + 5.5, 0f, 0f);

                    var leaderC = suite.c;
                    leaderC.setPos(chunkX + 9.5, gy + 1, chunkZ + 5.5);
                    data.invitePlayer(a.getUUID(), leaderC.getUUID());
                    data.answerTown(leaderC.getUUID(), town, true);

                    var srcA = a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
                    var srcB = b.createCommandSourceStack().withPermission(0).withSuppressedOutput();
                    var srcC = leaderC.createCommandSourceStack().withPermission(0).withSuppressedOutput();

                    check(disp.execute("parliament establish PARLIAMENTARY_REPUBLIC 5 National Assembly", srcA) == 1, "Parliament established");
                    check(disp.execute("party create League of Communists", srcA) == 1, "Party 1 created");
                    check(disp.execute("party ideology COMMUNISM", srcA) == 1, "Party 1 ideology COMMUNISM");
                    check(disp.execute("party abbreviation SKJ", srcA) == 1, "Party 1 abbr SKJ");
                    pvNetParty1Id = data.politics.partyOf(pvNetNationId, a.getUUID()).getString("id");
                    check(disp.execute("party join " + pvNetParty1Id, srcB) == 1, "Client B joined Party 1 as ordinary member");

                    check(disp.execute("party create Civic Liberal Union", srcC) == 1, "Party 2 created");
                    check(disp.execute("party ideology LIBERALISM", srcC) == 1, "Party 2 ideology LIBERALISM");
                    check(disp.execute("party abbreviation CLU", srcC) == 1, "Party 2 abbr CLU");
                    check(disp.execute("party color #CC0000", srcC) == 1, "Party 2 red liberal color #CC0000");
                    pvNetParty2Id = data.politics.partyOf(pvNetNationId, leaderC.getUUID()).getString("id");

                    byte[] p2Png = PartyVisualTest.createTransparentPng(320, 320, new java.awt.Color(0xC0, 0x39, 0x2B, 255), new java.awt.Color(0xFF, 0xE6, 0x6D, 255));
                    var p2Norm = dev.zeorez.historicalnations.party.PartyLogoImageProcessor.validateAndNormalize(p2Png,
                            dev.zeorez.historicalnations.party.PartyLogoImageProcessor.CropParams.DEFAULT_FIT);
                    int p2Bytes = dev.zeorez.historicalnations.party.PartyLogoStorage.storeNormalizedPng(server, p2Norm.sha256Hex(), p2Norm.pngBytes());
                    data.politics.applyPartyLogo(server, nation, leaderC.getUUID(), "HnCem", false, pvNetParty2Id, p2Norm.sha256Hex(), p2Bytes);

                    // Place physical Voting Booth & Ballot Box strictly inside Kumanovo's verified chunk right next to HnNetB!
                    pvBoothPos = new net.minecraft.core.BlockPos(chunkX + 7, gy + 1, chunkZ + 7);
                    pvBoxPos = new net.minecraft.core.BlockPos(chunkX + 9, gy + 1, chunkZ + 7);
                    net.minecraft.world.level.block.Block boothBlock = dev.zeorez.historicalnations.core.PollingBlocks.BOOTH.get();
                    net.minecraft.world.level.block.Block boxBlock = dev.zeorez.historicalnations.core.PollingBlocks.BOX.get();
                    level.setBlockAndUpdate(pvBoothPos, boothBlock.defaultBlockState());
                    boothBlock.setPlacedBy(level, pvBoothPos, level.getBlockState(pvBoothPos), a, ItemStack.EMPTY);
                    level.setBlockAndUpdate(pvBoxPos, boxBlock.defaultBlockState());
                    boxBlock.setPlacedBy(level, pvBoxPos, level.getBlockState(pvBoxPos), a, ItemStack.EMPTY);

                    a.sendSystemMessage(Component.literal("HN_PV_A_START " + pvNetNationId + " " + pvNetParty1Id));
                    pvNetStage = 1;
                    return;
                }
                if (pvNetStage == 1) {
                    if (!pvAckArgs.containsKey("a_uploaded_v1")) return;
                    pvNetV1Hash = pvAckArgs.get("a_uploaded_v1").trim();
                    check(pvNetV1Hash.equals(data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id)),
                            "Server stored Client A's uploaded transparent PNG V1 hash");
                    check("#003399".equals(data.politics.partyColor(pvNetNationId, pvNetParty1Id)),
                            "Server stored Client A's #003399 HEX color on COMMUNISM party");
                    check(data.nationColor(pvNetNationId) == pvNetInitialNationColor,
                            "Nation territorial map color remained 100% independent of party colors");

                    // Seat 5-seat Parliament (3 Party 1 #003399 + 2 Party 2 #CC0000) & form Coalition Government!
                    var nation = data.getNationById(pvNetNationId).orElseThrow();
                    var parl = data.parliaments.getByNation(pvNetNationId);
                    parl.seats.get(0).holderId = a.getUUID(); parl.seats.get(0).holderNameSnapshot = "HnNetA"; parl.seats.get(0).partyId = pvNetParty1Id;
                    parl.seats.get(1).holderId = b.getUUID(); parl.seats.get(1).holderNameSnapshot = "HnNetB"; parl.seats.get(1).partyId = pvNetParty1Id;
                    parl.seats.get(2).holderId = suite.d.getUUID(); parl.seats.get(2).holderNameSnapshot = "HnDeniz"; parl.seats.get(2).partyId = pvNetParty1Id;
                    parl.seats.get(3).holderId = suite.c.getUUID(); parl.seats.get(3).holderNameSnapshot = "HnCem"; parl.seats.get(3).partyId = pvNetParty2Id;
                    parl.seats.get(4).holderId = null; parl.seats.get(4).partyId = "";
                    var cp = dev.zeorez.historicalnations.parliament.ParliamentService.proposeCoalition(
                            data, nation, a.getUUID(), a.getUUID(), java.util.List.of(pvNetParty2Id), "1936 National Unity Coalition");
                    dev.zeorez.historicalnations.parliament.ParliamentService.respondCoalition(data, nation, suite.c.getUUID(), cp.id, true);
                    data.parliaments.markLeadershipChanged();

                    // Start & open Parliamentary Seat Election so Client B votes physically at Voting Booth & Ballot Box!
                    data.politics.startParliamentaryElection(nation, System.currentTimeMillis());
                    data.politics.submitPartyCandidateList(nation, a.getUUID(), java.util.List.of(a.getUUID(), b.getUUID()), "SKJ List", System.currentTimeMillis());
                    data.politics.submitPartyCandidateList(nation, suite.c.getUUID(), java.util.List.of(suite.c.getUUID()), "CLU List", System.currentTimeMillis());
                    data.politics.openParliamentaryVotingNow(server, pvNetNationId, System.currentTimeMillis());

                    b.sendSystemMessage(Component.literal("HN_PV_B_VERIFY " + pvNetNationId + " " + pvNetParty1Id + " " + pvNetV1Hash
                            + " " + pvBoothPos.getX() + " " + pvBoothPos.getY() + " " + pvBoothPos.getZ()
                            + " " + pvBoxPos.getX() + " " + pvBoxPos.getY() + " " + pvBoxPos.getZ()));
                    pvNetStage = 2;
                    return;
                }
                if (pvNetStage == 2) {
                    if (!pvAckArgs.containsKey("b_voted")) return;
                    // Verify ordinary member HnNetB's forged packets were rejected!
                    check("#003399".equals(data.politics.partyColor(pvNetNationId, pvNetParty1Id))
                                    && pvNetV1Hash.equals(data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id)),
                            "Ordinary member Client B's forged identity/upload packets were rejected by server");

                    // Verify Client B's physical ballot deposit recorded 1 official vote!
                    var pe = data.politics.officeTag(pvNetNationId).getCompound("parliamentElection");
                    check(pe.getCompound("voters").size() == 1, "Client B physical ballot deposited and recorded in voters roll");

                    // Conclude 1936 election, advance calendar to 1938, rename party (preserving logo!), and ask Client A to upload V2!
                    data.politics.closeParliamentaryElectionNow(server, pvNetNationId, System.currentTimeMillis());
                    data.chronicle.calendar().advanceDays(735, "TEST_1938", null);
                    var nation = data.getNationById(pvNetNationId).orElseThrow();
                    data.politics.updatePartyIdentity(nation, a.getUUID(), false, pvNetParty1Id,
                            "Yugoslav Popular Front", "YPF", "SOCIALISM", "#003399", "1938 Rebrand");
                    check(pvNetV1Hash.equals(data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id)),
                            "Party logo survived 1938 party rename");

                    a.sendSystemMessage(Component.literal("HN_PV_A_REPLACE " + pvNetNationId + " " + pvNetParty1Id));
                    pvNetStage = 3;
                    return;
                }
                if (pvNetStage == 3) {
                    if (!pvAckArgs.containsKey("a_uploaded_v2")) return;
                    String v2Hash = pvAckArgs.get("a_uploaded_v2").trim();
                    check(v2Hash.equals(data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id)),
                            "Server applied replacement V2 logo");
                    b.sendSystemMessage(Component.literal("HN_PV_B_CHECK_V2 " + v2Hash));
                    pvNetStage = 4;
                    return;
                }
                if (pvNetStage == 4) {
                    if (!pvAckArgs.containsKey("b_saw_v2")) return;
                    // Test 12 & 28: Party leader removes logo via /party logo remove, then re-applies & Admin removes via /hnc admin partylogo remove!
                    var srcA = a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
                    check(disp.execute("party logo remove", srcA) == 1, "/party logo remove succeeded");
                    check(data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id).isEmpty(), "Party logo cleared by /party logo remove");

                    var srcAdmin = server.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    check(disp.execute("hnc admin partylogo restore YPF", srcAdmin) == 1, "/hnc admin partylogo restore succeeded");
                    check(!data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id).isEmpty(), "Admin restored previous valid logo");
                    check(disp.execute("hnc admin partylogo remove YPF Rule violation moderation test", srcAdmin) == 1,
                            "/hnc admin partylogo remove succeeded");
                    check(data.politics.partyLogoHash(pvNetNationId, pvNetParty1Id).isEmpty(), "Admin removed rule-violating logo");

                    b.sendSystemMessage(Component.literal("HN_PV_B_CHECK_REMOVED"));
                    pvNetStage = 5;
                    return;
                }
                if (pvNetStage == 5) {
                    if (!pvAckArgs.containsKey("b_cleanup_done")) return;
                    LogUtils.getLogger().info("HN INTEGRATION PASS partyVisualNetwork");
                }
            } catch (Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL partyVisualNetwork", error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("chronicleNetwork")) {
            try {
                if (server.getTickCount() > 9600) throw new AssertionError("chronicleNetwork timeout at stage " + chronNetStage);
                var a = server.getPlayerList().getPlayerByName("HnNetA");
                var b = server.getPlayerList().getPlayerByName("HnNetB");
                if (a == null || b == null) return;
                var suite = new Suite(server);
                var level = server.overworld();
                var data = WorldRegistry.get(server);

                if (chronNetStage == 0) {
                    var city = dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                    int gy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, city.x(), city.z());
                    if (gy < -60) gy = -60;
                    a.teleportTo(level, city.x() + 0.5, gy + 1, city.z() + 0.5, 0f, 0f);
                    b.teleportTo(level, city.x() + 2.5, gy + 1, city.z() + 0.5, 0f, 0f);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a, 200);
                    suite.found(a, city.name());
                    suite.command(a, "nation create Yugoslavia", "nation_created");
                    // Promote HnNetA as OP for admin calendar HUD screenshot & controls; keep HnNetB non-admin!
                    server.getPlayerList().op(a.getGameProfile());
                    dev.zeorez.historicalnations.chronicle.ChronicleService.syncToAll(server);
                    a.sendSystemMessage(Component.literal("HN_CHRON_A_START"));
                    b.sendSystemMessage(Component.literal("HN_CHRON_B_START"));
                    chronNetStage = 1;
                    return;
                }
                if (chronNetStage == 1) {
                    if (!chronAcks.getOrDefault("a_running_shot", java.util.Set.of()).contains(a.getUUID())
                            || !chronAcks.getOrDefault("b_done", java.util.Set.of()).contains(b.getUUID())) return;
                    // Verify non-admin B's unauthorized PAUSE attempt was REJECTED!
                    check(!data.chronicle.calendar().isPaused(), "Non-admin Client B PAUSE packet was rejected by server");
                    check(data.chronicle.isHudHidden(b.getUUID()) && !data.chronicle.isHudHidden(a.getUUID()),
                            "Client B HUD hidden independently while Client A HUD remains visible");
                    // Now admin pauses calendar & advances to capture paused HOI4 HUD + opens Chronicle/Calendar/News/Historical Map
                    data.chronicle.calendar().setPaused(true, "HnNetA", a.getUUID());
                    dev.zeorez.historicalnations.chronicle.ChronicleService.syncToAll(server);
                    a.sendSystemMessage(Component.literal("HN_CHRON_A_PAUSED_SHOT"));
                    chronNetStage = 2;
                    return;
                }
                if (chronNetStage == 2) {
                    if (!chronAcks.getOrDefault("a_all_done", java.util.Set.of()).contains(a.getUUID())) return;
                    LogUtils.getLogger().info("HN INTEGRATION PASS chronicleNetwork");
                }
            } catch (Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL chronicleNetwork", error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("parliamentNetwork")) {
            try {
                if (server.getTickCount() > 9600) throw new AssertionError("parliamentNetwork timeout at stage " + parlNetStage);
                var a = server.getPlayerList().getPlayerByName("HnNetA");
                var b = server.getPlayerList().getPlayerByName("HnNetB");
                if (a == null || b == null) return;
                var suite = new Suite(server);
                var level = server.overworld();
                var data = WorldRegistry.get(server);

                if (parlNetStage == 0) {
                    var city = dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                    int gy = 80;
                    a.teleportTo(level, city.x() + 0.5, gy, city.z() + 0.5, 0f, 0f);
                    b.teleportTo(level, city.x() + 1.5, gy, city.z() + 0.5, 0f, 0f);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a, 200);
                    suite.found(a, city.name());
                    suite.command(a, "nation create Yugoslavia", "nation_created");
                    suite.command(a, "town invite HnNetB", "invited");
                    suite.command(b, "town accept " + city.name(), "town_joined");
                    var nat = suite.api.getPlayerNation(a.getUUID()).orElseThrow();
                    var disp = server.getCommands().getDispatcher();
                    var srcA = a.createCommandSourceStack().withPermission(0).withSuppressedOutput();
                    check(disp.execute("parliament establish PARLIAMENTARY_REPUBLIC 5 National Assembly", srcA) == 1, "Net parliament established");
                    var parl = data.parliaments.getByNation(nat.id());
                    parl.seats.get(0).holderId = a.getUUID();
                    parl.seats.get(0).holderNameSnapshot = "HnNetA";
                    parl.seats.get(1).holderId = b.getUUID();
                    parl.seats.get(1).holderNameSnapshot = "HnNetB";
                    data.parliaments.markLeadershipChanged();
                    check(disp.execute("bill submit tax 1400 Belgrade Customs Tariff", srcA) == 1, "Net bill submitted");
                    check(disp.execute("bill open 1", srcA) == 1, "Net bill vote opened");
                    parlNetNationId = nat.id();
                    parlNetBillId = parl.findBillByNumber(1).id;
                    a.sendSystemMessage(Component.literal("HN_PARL_A_START " + parlNetNationId + " " + parlNetBillId));
                    parlNetStage = 1;
                    return;
                }
                if (parlNetStage == 1) {
                    if (!parlAcks.getOrDefault("a_voted", java.util.Set.of()).contains(a.getUUID())) return;
                    b.sendSystemMessage(Component.literal("HN_PARL_B_VOTE " + parlNetNationId + " " + parlNetBillId));
                    parlNetStage = 2;
                    return;
                }
                if (parlNetStage == 2) {
                    if (!parlAcks.getOrDefault("a_map_done", java.util.Set.of()).contains(a.getUUID())
                            || !parlAcks.getOrDefault("b_voted", java.util.Set.of()).contains(b.getUUID())) return;
                    var parl = data.parliaments.getByNation(parlNetNationId);
                    var bill = parl.findBillByNumber(1);
                    check(bill.status == dev.zeorez.historicalnations.parliament.ParliamentModels.BillStatus.ENACTED,
                            "2-client live legislative vote ENACTED Bill #1 (got " + bill.status + ")");
                    check(data.getNationTariffBps(parlNetNationId) == 1400,
                            "Live enacted Taxation Law set TradeBook tariff to 1400 bps!");
                    LogUtils.getLogger().info("HN INTEGRATION PASS parliamentNetwork");
                }
            } catch (Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL parliamentNetwork", error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("shopNetwork")) {
            try {
                if (server.getTickCount() > 9600) throw new AssertionError("shopNetwork timeout at stage " + shopNetStage);
                var a = server.getPlayerList().getPlayerByName("HnNetA");
                var b = server.getPlayerList().getPlayerByName("HnNetB");
                if (a == null || b == null) return;
                var suite = new Suite(server);
                var level = server.overworld();
                var dim = level.dimension().location();
                var data = WorldRegistry.get(server);

                if (shopNetStage == 0) {
                    int gy = Math.max(72, (int) Math.floor(a.getY()));
                    // Clear flat platform in chunk (2, 0) for Belgrade and chunk (6, 0) for Sofia
                    for (int dx = -3; dx <= 6; dx++) {
                        for (int dz = -3; dz <= 6; dz++) {
                            level.setBlock(new net.minecraft.core.BlockPos(36 + dx, gy - 1, 6 + dz), Blocks.STONE.defaultBlockState(), 3);
                            level.setBlock(new net.minecraft.core.BlockPos(36 + dx, gy, 6 + dz), Blocks.AIR.defaultBlockState(), 3);
                            level.setBlock(new net.minecraft.core.BlockPos(36 + dx, gy + 1, 6 + dz), Blocks.AIR.defaultBlockState(), 3);
                            level.setBlock(new net.minecraft.core.BlockPos(100 + dx, gy - 1, 6 + dz), Blocks.STONE.defaultBlockState(), 3);
                            level.setBlock(new net.minecraft.core.BlockPos(100 + dx, gy, 6 + dz), Blocks.AIR.defaultBlockState(), 3);
                            level.setBlock(new net.minecraft.core.BlockPos(100 + dx, gy + 1, 6 + dz), Blocks.AIR.defaultBlockState(), 3);
                        }
                    }

                    a.teleportTo(level, 36.5, gy, 8.0, 180.0F, 0.0F);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a, 140);
                    suite.command(a, "town create Belgrade", "town_created");
                    suite.command(a, "nation create Yugoslavia", "nation_created");
                    suite.command(a, "plot set shop", "updated");

                    b.teleportTo(level, 100.5, gy, 8.0, 180.0F, 0.0F);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(b, 140);
                    suite.command(b, "town create Sofia", "town_created");
                    suite.command(b, "nation create Bulgaria", "nation_created");

                    shopNetChestPos = new net.minecraft.core.BlockPos(36, gy, 6);
                    level.setBlock(shopNetChestPos, Blocks.CHEST.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.SOUTH), 3);
                    a.getInventory().clearContent();
                    a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.BREAD, 8));
                    a.inventoryMenu.broadcastChanges();

                    a.sendSystemMessage(Component.literal("HN_SHOP_A_CREATE "
                            + shopNetChestPos.getX() + " " + shopNetChestPos.getY() + " " + shopNetChestPos.getZ()));
                    shopNetStage = 1;
                    return;
                }
                if (shopNetStage == 1) {
                    var acks = shopAcks.getOrDefault("created", java.util.Set.of());
                    if (!acks.contains(a.getUUID())) return;
                    var shop = data.shops.atChest(dim, shopNetChestPos);
                    check(shop != null && shop.price == 5L && shop.isGoldCurrency(), "Client A created Bread shop via left-click + chat");
                    shopNetShopId = shop.shopId;
                    var chestBe = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(shopNetChestPos);
                    chestBe.setItem(0, new ItemStack(net.minecraft.world.item.Items.BREAD, 64));
                    dev.zeorez.historicalnations.shop.ShopSignManager.refreshShop(level, data, shop);

                    a.sendSystemMessage(Component.literal("HN_SHOP_A_MANAGE "
                            + shopNetChestPos.getX() + " " + shopNetChestPos.getY() + " " + shopNetChestPos.getZ()
                            + " " + shop.shopId));
                    shopNetStage = 2;
                    return;
                }
                if (shopNetStage == 2) {
                    var acks = shopAcks.getOrDefault("managed", java.util.Set.of());
                    if (!acks.contains(a.getUUID())) return;
                    var shop = data.shops.byId(shopNetShopId).orElseThrow();
                    check(shop.bulkSize == 16 && shop.price == 6L, "Client A updated bulkSize=16 & price=6 via ShopManagementScreen");

                    // Prepare Client B (foreign citizen of Bulgaria!) to visit Belgrade shop with 20 Gold Ingots
                    b.getInventory().clearContent();
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(b, 20);
                    b.teleportTo(level, shopNetChestPos.getX() + 0.5, shopNetChestPos.getY(), shopNetChestPos.getZ() + 1.8, 180.0F, 15.0F);
                    dev.zeorez.historicalnations.shop.ShopNetwork.syncChunkVisualsToPlayer(
                            b, level, shopNetChestPos.getX() >> 4, shopNetChestPos.getZ() >> 4);

                    UUID belgradeId = data.namedTown("Belgrade").id();
                    b.sendSystemMessage(Component.literal("HN_SHOP_B_TRADE "
                            + shopNetChestPos.getX() + " " + shopNetChestPos.getY() + " " + shopNetChestPos.getZ()
                            + " " + shop.shopId + " " + belgradeId));
                    shopNetStage = 3;
                    return;
                }
                if (shopNetStage == 3) {
                    var acks = shopAcks.getOrDefault("traded", java.util.Set.of());
                    if (!acks.contains(b.getUUID())) return;
                    var shop = data.shops.byId(shopNetShopId).orElseThrow();
                    check(b.getInventory().countItem(net.minecraft.world.item.Items.BREAD) == 32
                            && dev.zeorez.historicalnations.core.GoldCosts.countGold(b) == 8
                            && shop.goldReserve == 12L, "Client B bought 2 packages (32 Bread) for 12 Gold via ShopTradeScreen");

                    // Set up simultaneous two-client last-item race in neutral/shared chunk (6, 0) owned by FakePlayer s.c!
                    suite.command(b, "town invite HnCem", "invited");
                    suite.command(suite.c, "town accept Sofia", "town_joined");
                    int gy = shopNetChestPos.getY();
                    b.teleportTo(level, 100.5, gy, 8.0, 180.0F, 0.0F);
                    suite.command(b, "plot set shop", "updated");
                    suite.command(b, "plot set owner HnCem", "updated");

                    var racePos = new net.minecraft.core.BlockPos(100, gy, 6);
                    level.setBlock(racePos, Blocks.CHEST.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.SOUTH), 3);
                    var raceShop = dev.zeorez.historicalnations.shop.ShopService.createShopCommit(
                            suite.c, level, racePos, new ItemStack(net.minecraft.world.item.Items.GOLDEN_CARROT, 1), 4L, "GOLD");
                    dev.zeorez.historicalnations.shop.ShopService.setShopBulkSize(suite.c, level, raceShop, 16);
                    var raceChest = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(racePos);
                    raceChest.setItem(0, new ItemStack(net.minecraft.world.item.Items.GOLDEN_CARROT, 16));
                    dev.zeorez.historicalnations.shop.ShopSignManager.refreshShop(level, data, raceShop);
                    shopNetRaceShopId = raceShop.shopId;

                    for (var contender : java.util.List.of(a, b)) {
                        contender.getInventory().clearContent();
                        dev.zeorez.historicalnations.core.GoldCosts.giveGold(contender, 10);
                        contender.teleportTo(level, 100.5, gy, 7.8, 180.0F, 0.0F);
                    }
                    String raceMsg = "HN_SHOP_RACE " + raceShop.shopId + " " + raceShop.configRevision + " 4";
                    a.sendSystemMessage(Component.literal(raceMsg));
                    b.sendSystemMessage(Component.literal(raceMsg));
                    shopNetStage = 4;
                    return;
                }
                if (shopNetStage == 4) {
                    var acks = shopAcks.getOrDefault("race", java.util.Set.of());
                    if (!acks.containsAll(java.util.List.of(a.getUUID(), b.getUUID()))) return;
                    var raceShop = data.shops.byId(shopNetRaceShopId).orElseThrow();
                    int aCarrots = a.getInventory().countItem(net.minecraft.world.item.Items.GOLDEN_CARROT);
                    int bCarrots = b.getInventory().countItem(net.minecraft.world.item.Items.GOLDEN_CARROT);
                    int aGold = dev.zeorez.historicalnations.core.GoldCosts.countGold(a);
                    int bGold = dev.zeorez.historicalnations.core.GoldCosts.countGold(b);
                    check((aCarrots == 16 && bCarrots == 0 && aGold == 6 && bGold == 10)
                            || (bCarrots == 16 && aCarrots == 0 && bGold == 6 && aGold == 10),
                            "Two-client network race awarded last 16 Golden Carrots & charged 4 Gold to exactly ONE client");
                    check(raceShop.goldReserve == 4L, "Race shop recorded exactly 4 Gold reserve");
                    LogUtils.getLogger().info("HN INTEGRATION PASS shopNetwork");
                }
            } catch (Throwable error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL shopNetwork", error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("mapNetwork")) {
            try {
                if (server.getTickCount() > 9600) throw new AssertionError("mapNetwork timeout");
                var a = server.getPlayerList().getPlayerByName("HnNetA");
                var b = server.getPlayerList().getPlayerByName("HnNetB");
                if (a == null || b == null) return;
                var suite = new Suite(server);
                if (mapNetStage == 0) {
                    double groundY = a.getY();
                    a.teleportTo(server.overworld(), 8, groundY, 8, 0, 0); // chunk (0, 0)
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a, 135);
                    suite.command(a, "town create Belgrade", "town_created");
                    suite.command(a, "nation create Kingdom of Yugoslavia", "nation_created");

                    b.teleportTo(server.overworld(), 4 * 16 + 8, groundY, 8, 0, 0); // chunk (4, 0)
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(b, 5);
                    suite.command(b, "town create Kumanovo", "town_created");

                    var c = suite.c;
                    c.setPos(8, groundY, -16 + 8); // chunk (0, -1), directly adjacent to Belgrade (0, 0)
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(c, 5);
                    suite.command(c, "town create Novi Sad", "town_created");

                    var d = suite.d;
                    d.setPos(-4 * 16 + 8, groundY, 8); // chunk (-4, 0)
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(d, 5);
                    suite.command(d, "town create Dubrovnik", "town_created");

                    suite.command(a, "nation invite Kumanovo", "invited");
                    suite.command(b, "nation accept Kingdom of Yugoslavia", "nation_joined");
                    suite.command(a, "nation invite Novi Sad", "invited");
                    suite.command(c, "nation accept Kingdom of Yugoslavia", "nation_joined");

                    a.sendSystemMessage(Component.literal("HN_MAP_CLIENT_A_START"));
                    b.sendSystemMessage(Component.literal("HN_MAP_CLIENT_B_VERIFY"));
                    mapNetStage = 1;
                    return;
                }
                if (mapNetStage == 1) {
                    if (!mapAcks.containsAll(java.util.List.of(a.getUUID(), b.getUUID()))) return;
                    mapAcks.clear();
                    // Trigger live claim + affiliation change while Client B's map is open!
                    a.teleportTo(server.overworld(), 16 + 8, a.getY(), 8, 0, 0); // chunk (1, 0)
                    suite.command(a, "town claim", "land_claimed");
                    suite.command(b, "nation leave", "nation_left");
                    b.sendSystemMessage(Component.literal("HN_MAP_DELTA_CHECK"));
                    mapNetStage = 2;
                    return;
                }
                if (mapNetStage == 2) {
                    if (!mapAcks.contains(b.getUUID())) return;
                    LogUtils.getLogger().info("HN INTEGRATION PASS mapNetwork");
                }
            } catch (Exception | AssertionError error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL mapNetwork", error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("panelNetwork")) {
            try {
                if (server.getTickCount()>7200) throw new AssertionError("GUI client timeout");
                var a=server.getPlayerList().getPlayerByName("HnNetA");
                var b=server.getPlayerList().getPlayerByName("HnNetB");
                if (a==null || b==null) return;
                var data=WorldRegistry.get(server);
                if (!panelStarted) {
                    var suite=new Suite(server);
                    dev.zeorez.historicalnations.core.GoldCosts.giveGold(a,130);
                    suite.command(a,"town create Bursa","town_created");
                    suite.command(a,"nation create Union","nation_created");
                    suite.command(a,"town invite HnNetB","invited");
                    suite.command(b,"town accept Bursa","town_joined");
                    String[][] fixtures={{"Alder Republic","Alderport"},{"Danubian League","Rivergate"},
                            {"Northland","Northhaven"},{"Coastal Federation","Port Azure"},{"Free Cities","Highbridge"},
                            {"Meridian","Southport"},{"Commonwealth of Vale","West Vale"},{"East March","Fairhill"}};
                    for(int i=0;i<fixtures.length;i++) {
                        var mayor=suite.player("Governor"+(i+1)).getUUID();
                        data.createTown(mayor,fixtures[i][1]);
                        data.createNation(mayor,fixtures[i][0]);
                    }
                    a.sendSystemMessage(Component.literal("HN_PANEL_START"));
                    panelStarted=true;
                }
                if (!panelObserved && data.description(data.home(a.getUUID()).id()).equals("Council verified")) {
                    b.sendSystemMessage(Component.literal("HN_PANEL_READ"));
                    panelObserved=true;
                }
                if (!panelObserved || !panelAcks.containsAll(java.util.List.of(a.getUUID(),b.getUUID()))) return;
                check(data.description(data.home(a.getUUID()).id()).equals("Council verified"),"unauthorized overwrite");
                LogUtils.getLogger().info("HN INTEGRATION PASS panelNetwork");
            } catch (Exception | AssertionError error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL panelNetwork",error);
            }
            ran=true; server.halt(false); return;
        }
        if (phase.equals("tradeNetwork")) {
            var a = server.getPlayerList().getPlayerByName("HnNetA");
            var b = server.getPlayerList().getPlayerByName("HnNetB");
            var api = HistoricalNationsApi.get(server);
            try {
                if (server.getTickCount() > 12000) throw new AssertionError("trade network timeout");
                if (a == null || b == null) return;
                var suite = new TradeTest(new Suite(server));
                if (competingTrade == null) {
                    if (!api.isTownMayor(a.getUUID()) || !api.getPlayerTown(a.getUUID()).equals(api.getPlayerTown(b.getUUID()))) return;
                    competingTrade = suite.setup(a,b);
                    return;
                }
                if (!suite.acknowledged(b)) return;
                suite.finish(a,b,competingTrade);
                LogUtils.getLogger().info("HN INTEGRATION PASS tradeNetwork");
            } catch (Exception | AssertionError error) {
                LogUtils.getLogger().error("HN INTEGRATION FAIL tradeNetwork",error);
            }
            ran = true;
            server.halt(false);
            return;
        }
        if (phase.equals("network")) {
            var a = server.getPlayerList().getPlayerByName("HnNetA");
            var b = server.getPlayerList().getPlayerByName("HnNetB");
            var api = HistoricalNationsApi.get(server);
            if (a != null && b != null && api.isTownMayor(a.getUUID())
                    && api.getPlayerTown(a.getUUID()).equals(api.getPlayerTown(b.getUUID()))) {
                try {
                    var suite = new Suite(server);
                    var apiMoney = dev.zeorez.historicalnations.api.EconomyApi.get(server);
                    var town = api.getPlayerTown(a.getUUID()).orElseThrow();
                    if (!saleOffered) {
                        suite.command(a,"town claim","land_claimed");
                        suite.command(a,"plot forsale 15","updated");
                        b.teleportTo(a.serverLevel(), a.getX(), a.getY(), a.getZ(), 0, 0);
                        EconomyTest.operator(server,"give player HnNetA 20 race");
                        EconomyTest.operator(server,"give player HnNetB 20 race");
                        saleOffered = true;
                        saleTick = server.getTickCount();
                        for (var bidder : java.util.List.of(a,b))
                            bidder.sendSystemMessage(Component.literal("HN_TEST_BID"));
                        return;
                    }
                    // Each client acknowledges its claim packet with a one-unit deposit on the same connection.
                    if (apiMoney.getTownBalance(town.id()) != 17 && server.getTickCount() - saleTick < 1200) return;
                    var title = dev.zeorez.historicalnations.api.Parcels.plot(server,a.level().dimension().location(),a.blockPosition()).orElseThrow();
                    check(title.price() == null && (a.getUUID().equals(title.owner()) || b.getUUID().equals(title.owner())), "race winner");
                    check(apiMoney.getTownBalance(town.id()) == 17 && apiMoney.getBalance(title.owner()) == 4
                            && apiMoney.getBalance(title.owner().equals(a.getUUID()) ? b.getUUID() : a.getUUID()) == 19, "race charged exactly once");
                    suite.command(a,"town unclaim","land_released");
                    suite.networkTerritory(a, b);
                    LogUtils.getLogger().info("HN INTEGRATION PASS network");
                } catch (Exception | AssertionError error) {
                    LogUtils.getLogger().error("HN INTEGRATION FAIL network", error);
                }
            } else if (server.getTickCount() < 12000) {
                return;
            } else {
                LogUtils.getLogger().error("HN INTEGRATION FAIL network: timeout");
            }
            ran = true;
            server.halt(false);
            return;
        }
        ran = true;
        try {
            var suite = new Suite(server);
            switch (phase) {
                case "rtpSetup","rtpRestart","rtpLive" -> {
                    ContinentalTest.run(suite,phase);
                    if(phase.equals("rtpLive")) return;
                }
                case "industrySetup","industryRestart","industryAbsent" -> IndustryTest.run(suite,phase);
                case "chronicleSetup","chronicleRestart" -> ChronicleTest.run(suite,phase);
                case "partyVisualSetup","partyVisualRestart" -> PartyVisualTest.run(suite,phase);
                case "justiceSetup","justiceRestart" -> JusticeTest.run(suite,phase);
                case "flagSetup","flagRestart" -> FlagServerTest.run(suite,phase);
                case "setup" -> suite.setup();
                case "verify" -> suite.verify();
                case "territorySetup" -> suite.territorySetup();
                case "territoryVerify" -> suite.territoryVerify();
                case "municipalSetup" -> new MunicipalTest(suite).setup();
                case "municipalVerify" -> new MunicipalTest(suite).verify();
                case "boundaries" -> new MunicipalTest(suite).boundaries();
                case "currencyLegacy" -> new CurrencyTest(suite).legacy();
                case "currencySetup" -> new CurrencyTest(suite).setup();
                case "currencyVerify" -> new CurrencyTest(suite).verify();
                case "tradeRestart" -> new TradeTest(suite).restart();
                case "economySetup" -> new EconomyTest(suite).setup();
                case "economyVerify" -> new EconomyTest(suite).verify();
                case "politics" -> PoliticalPanelTest.run(suite);
                case "populationSetup","populationRestart" -> {
                    if(phase.equals("populationSetup")) {
                        var city=dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                        dev.zeorez.historicalnations.core.GoldCosts.giveGold(suite.a,400);
                        suite.a.setPos(city.x(),80,city.z());
                        suite.found(suite.a,city.name());
                    }
                    PopulationServerTest.verify(suite,phase);
                }
                case "militarySetup","militaryRestart" -> {
                    if(phase.equals("militarySetup")) {
                        var city=dev.zeorez.historicalnations.geography.Geography.get(server).atlas().byId(788886);
                        dev.zeorez.historicalnations.core.GoldCosts.giveGold(suite.a,400);
                        suite.a.setPos(city.x(),80,city.z());
                        suite.found(suite.a,city.name());
                    }
                    MilitaryServerTest.verify(suite,phase);
                }
                case "bulkSetup" -> BulkClaimTest.run(suite);
                case "goldSetup" -> new GoldSettlementTest(suite).setup();
                case "goldVerify" -> new GoldSettlementTest(suite).verify();
                case "goldUpgrade" -> new GoldSettlementTest(suite).upgradeFromV6();
                case "geoSetup","geoRestart","geoEarthSetup","geoEarthRestart" -> GeographyFoundingTest.verify(suite,phase.endsWith("Restart"));
                case "travelSetup","travelVerify" -> TravelTest.verify(suite,phase.equals("travelVerify"));
                case "physicalSetup","physicalDeposit","physicalVerify" -> PhysicalElectionTest.run(suite,phase);
                case "electionSetup" -> ElectionTest.setup(suite);
                case "electionVerify" -> ElectionTest.verify(suite);
                case "electionWar" -> ElectionTest.war(suite);
                case "citySetup" -> CityEvaluationTest.setup(suite);
                case "cityVerify" -> CityEvaluationTest.verify(suite);
                case "mapSetup" -> new WorldMapTest(suite).setup();
                case "mapVerify" -> new WorldMapTest(suite).verify();
                case "warSetup" -> new WarIntegrationTest(suite).setup();
                case "warVerify" -> new WarIntegrationTest(suite).verify();
                case "shopSetup" -> new ShopIntegrationTest(suite).setup();
                case "shopVerify" -> new ShopIntegrationTest(suite).verifyRestart();
                case "shopCrash" -> new ShopIntegrationTest(suite).crashBeforeFlush();
                case "shopCrashVerify" -> new ShopIntegrationTest(suite).verifyCrashRecovery();
                case "parliamentSetup", "parliamentRestart" -> ParliamentTest.run(suite, phase);
                case "ideologySetup", "ideologyRestart" -> IdeologyServerTest.run(suite, phase);
                case "agricultureSetup", "agricultureRestart" -> AgricultureServerTest.run(suite, phase);
                case "propertySetup", "propertyRestart" -> PropertyServerTest.run(suite, phase);
                case "notifySetup", "notifyRestart" -> TerritoryNotificationTest.run(suite, phase);
                default -> throw new IllegalArgumentException("Unknown test phase " + phase);
            }
            LogUtils.getLogger().info("HN INTEGRATION PASS {}", phase);
        } catch (Throwable error) {
            LogUtils.getLogger().error("HN INTEGRATION FAIL " + phase, error);
            if(phase.equals("rtpLive")) server.halt(false);
        } finally {
            if(!phase.equals("rtpLive")) server.halt(false);
        }
    }

    private static final class Output implements CommandSource {
        Component last;
        public void sendSystemMessage(Component message) { last = message; }
        public boolean acceptsSuccess() { return true; }
        public boolean acceptsFailure() { return true; }
        public boolean shouldInformAdmins() { return false; }
    }

    static final class Suite {
        final MinecraftServer server;
        final HistoricalNationsApi api;
        final FakePlayer a, b, c, d;

        Suite(MinecraftServer server) {
            this.server = server;
            api = HistoricalNationsApi.get(server);
            a = player("HnAlice");
            b = player("HnBora");
            c = player("HnCem");
            d = player("HnDeniz");
        }
        FakePlayer player(String name) {
            var id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
            var profile = new GameProfile(id, name);
            server.getProfileCache().add(profile);
            return new FakePlayer(server.overworld(), profile);
        }

        void found(ServerPlayer player,String expected) throws CommandSyntaxException {
            var source=player.createCommandSourceStack().withSuppressedOutput().withPermission(0);
            check(server.getCommands().getDispatcher().execute("town create",source)==1,"Founding preview");
            command(player,"town create confirm","town_created");
            check(api.getPlayerTown(player.getUUID()).orElseThrow().name().equals(expected),"Expected settlement "+expected);
        }

        TranslatableContents command(ServerPlayer player, String command, String resultKey) throws CommandSyntaxException {
            var output = new Output();
            var source = player.createCommandSourceStack().withSource(output).withPermission(0);
            Component result;
            boolean error = resultKey.startsWith("!");
            try {
                int count = server.getCommands().getDispatcher().execute(command, source);
                check(count == 1 && !error, "Unexpected success: " + command);
                result = output.last;
            } catch (CommandSyntaxException rejected) {
                if (!error || !(rejected.getRawMessage() instanceof Component message)) throw rejected;
                result = message;
                resultKey = resultKey.substring(1);
            }
            check(result != null && result.getContents() instanceof TranslatableContents, "No translated result: " + command);
            var translated = (TranslatableContents) result.getContents();
            String expected = resultKey.startsWith("gui.") ? resultKey : "historical_nations." + resultKey;
            check(translated.getKey().equals(expected), command + " returned " + translated.getKey());
            return translated;
        }

        void networkTerritory(ServerPlayer mayor, ServerPlayer citizen) throws CommandSyntaxException {
            var opac = OpenPACServerAPI.get(server);
            var parties = opac.getPartyManager();
            command(citizen, "town leave", "town_left");
            var party = parties.createPartyForOwner(citizen);
            check(party != null, "Personal OPAC party setup");
            command(citizen, "town create Sinop", "town_created");
            command(mayor, "town claim", "land_claimed");
            checkBuild(mayor, citizen, true);
            command(citizen, "town disband", "town_disbanded");
            command(mayor, "town invite HnNetB", "invited");
            command(citizen, "town accept Bursa", "town_joined");
            checkBuild(mayor, citizen, false);
            new MunicipalTest(this).network(mayor,citizen);
            command(citizen, "town claim", "!mayor_only");
            command(citizen, "town unclaim", "!mayor_only");
            command(mayor, "town setmayor HnNetB", "!land_transfer");
            check(api.isTownMayor(mayor.getUUID()), "Mayor changed after rejected transfer");
            command(citizen, "town leave", "town_left");
            checkBuild(mayor, citizen, true);
            check(parties.getPartyByMember(citizen.getUUID()) == party, "Personal party changed");
            command(mayor, "town unclaim", "land_released");
            checkBuild(mayor, citizen, false);
        }

        void checkBuild(ServerPlayer mayor, ServerPlayer visitor, boolean blocked) {
            var world = mayor.serverLevel();
            var pos = mayor.blockPosition().below();
            world.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            var protection = OpenPACServerAPI.get(server).getChunkProtection();
            check(protection.onBlockInteraction(visitor, InteractionHand.MAIN_HAND, ItemStack.EMPTY, world,
                    pos, Direction.UP, true, false, true) == blocked, "OPAC breaking, expected blocked=" + blocked);
            check(protection.onEntityPlaceBlock(Blocks.STONE.defaultBlockState(), visitor, world, pos.above()) == blocked,
                    "OPAC placement, expected blocked=" + blocked);
        }

        void territorySetup() throws CommandSyntaxException {
            var dim = Level.OVERWORLD.location();
            var claims = OpenPACServerAPI.get(server).getServerClaimsManager();
            command(a, "town create Ankara", "town_created");
            command(b, "town create Izmir", "town_created");
            command(b, "nation create Ege", "nation_created");
            a.setPos(-17, 80, 33);
            command(a, "town claim", "land_claimed");
            var primary = claims.get(dim, -2, 2);
            check(primary != null && primary.getPlayerId().equals(a.getUUID()), "Missing physical claim");
            command(a, "town claim", "!land_occupied");
            b.setPos(-17, 80, 33);
            command(b, "town claim", "!land_occupied");
            command(b, "town unclaim", "!land_not_yours");
            command(b, "nation invite Ankara", "invited");
            command(a, "nation accept Ege", "nation_joined");
            command(a, "nation leave", "nation_left");
            command(b, "nation invite Ankara", "invited");
            command(a, "nation accept Ege", "nation_joined");
            command(b, "nation disband", "nation_disbanded");
            check(claims.get(dim, -2, 2) == primary, "Nation membership changed physical claim");
            var netherMayor = new FakePlayer(server.getLevel(Level.NETHER), a.getGameProfile());
            netherMayor.setPos(-17, 80, 33);
            command(netherMayor, "town claim", "land_claimed");
            checkCount(a, 2);
            a.setPos(-33, 80, 33);
            int townLimit = TerritoryConfig.CLAIM_LIMIT_LEVEL_1.get();
            check(townLimit == 16, "Unexpected default level 1 town limit");
            int nativeLimit = ServerConfig.CONFIG.maxPlayerClaims.get();
            boolean grantOpac = TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.get();
            try {
                TerritoryConfig.CLAIM_LIMIT_LEVEL_1.set(2);
                command(a, "town claim", "!land_limit");
                TerritoryConfig.CLAIM_LIMIT_LEVEL_1.set(townLimit);
                TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.set(false);
                ServerConfig.CONFIG.maxPlayerClaims.set(2);
                command(a, "town claim", "!gui.xaero_claims_claim_limit_reached");
                check(claims.get(dim, -3, 2) == null, "Limit rejection wrote a claim");
            } finally {
                TerritoryConfig.CLAIM_LIMIT_LEVEL_1.set(townLimit);
                TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.set(grantOpac);
                ServerConfig.CONFIG.maxPlayerClaims.set(nativeLimit);
            }
            var config = OpenPACServerAPI.get(server).getPlayerConfigManager().getLoadedConfig(a.getUUID());
            config.tryToSet(PlayerConfigOptions.ALLOWED_TO_CLAIM, false);
            try {
                command(a, "town claim", "!gui.xaero_claims_not_allowed_in_config");
                check(claims.get(dim, -3, 2) == null, "OPAC permission rejection wrote a claim");
            } finally {
                config.tryToSet(PlayerConfigOptions.ALLOWED_TO_CLAIM, true);
            }
            command(a, "town claim", "land_claimed");
            // Simulate a native unclaim and a personal reclaim at the same location.
            var removed = claims.tryToUnclaim(dim, a.getUUID(), dim, -3, 2, -3, 2, false);
            check(removed.getResultType() == xaero.pac.common.claims.result.api.ClaimResult.Type.SUCCESSFUL_UNCLAIM, "External unclaim");
            check(claims.claim(dim, a.getUUID(), primary.getSubConfigIndex(), -3, 2, false) != null, "Personal reclaim");
            checkCount(a, 2);
            check(claims.claim(dim, b.getUUID(), 0, -4, 2, false) != null, "Foreign fixture claim");
            a.setPos(-49, 80, 33);
            command(a, "town claim", "!land_occupied");
            // Persist a stale city relation over another player's real claim to exercise startup repair.
            var registry = WorldRegistry.get(server);
            registry.link(new Location(dim, -4, 2), registry.territory(new Location(dim, -2, 2)));
        }

        void territoryVerify() throws CommandSyntaxException {
            var dim = Level.OVERWORLD.location();
            var claims = OpenPACServerAPI.get(server).getServerClaimsManager();
            check(WorldRegistry.get(server).territory(new Location(dim, -4, 2)) == null, "Startup left stale link");
            checkCount(a, 2);
            a.setPos(-17, 80, 33);
            var info = command(a, "town claiminfo", "land_info");
            check(((Component) info.getArgs()[3]).getString().equals("Ankara"), "Restart lost town identity");
            checkClaim(a, "Ankara");
            var netherMayor = new FakePlayer(server.getLevel(Level.NETHER), a.getGameProfile());
            netherMayor.setPos(-17, 80, 33);
            // From the Nether, normal OPAC checks reject releasing the Overworld chunk.
            command(netherMayor, "town disband", "!gui.xaero_claims_claim_not_within_dimension");
            check(api.isTownMayor(a.getUUID()), "Partial cleanup deleted the town");
            if (claims.get(Level.NETHER.location(), -2, 2) != null)
                command(netherMayor, "town unclaim", "land_released");
            check(claims.get(Level.NETHER.location(), -2, 2) == null && claims.get(dim, -2, 2) != null, "Dimension mix-up");
            checkCount(a, 1);
            command(a, "town disband", "town_disbanded");
            check(claims.get(dim, -2, 2) == null && api.getPlayerTown(a.getUUID()).isEmpty(), "Town cleanup");
            check(claims.get(dim, -3, 2).getPlayerId().equals(a.getUUID()), "Removed former mayor's personal claim");
            check(claims.get(dim, -4, 2).getPlayerId().equals(b.getUUID()), "Removed foreign claim");
        }

        void checkCount(ServerPlayer player, int expected) throws CommandSyntaxException {
            check(command(player, "town claims", "land_count").getArgs()[1].equals(expected), "Expected " + expected + " town chunks");
        }

        void setup() throws CommandSyntaxException {
            check(api.getPlayerTown(a.getUUID()).isEmpty(), "Use a new test world");
            command(a, "town create Ankara", "town_created");
            command(b, "town create ANKARA", "!name_taken");
            command(b, "town create İzmir", "town_created");
            command(c, "town accept Ankara", "!no_invitation");
            command(a, "town invite HnCem", "invited");
            command(a, "town invite HnCem", "!already_invited");
            command(c, "town deny Ankara", "declined");
            command(a, "town invite HnCem", "invited");
            command(c, "town accept Ankara", "town_joined");
            command(c, "town create Çorum", "!already_citizen");
            command(c, "town disband", "!mayor_only");
            command(c, "town invite HnDeniz", "!mayor_only");
            command(c, "nation create Anadolu", "!mayor_only");
            command(a, "town leave", "!transfer_first");
            command(a, "town setmayor HnBora", "!invalid_successor");
            command(a, "nation create Anadolu", "nation_created");
            command(a, "town setmayor HnCem", "new_mayor");
            check(api.isNationLeader(c.getUUID()) && !api.isNationLeader(a.getUUID()), "Capital succession");
            command(a, "nation invite İzmir", "!leader_only");
            command(c, "nation invite İzmir", "invited");
            command(b, "nation deny Anadolu", "declined");
            command(c, "nation invite İzmir", "invited");
            command(c, "town invite HnDeniz", "invited");
            command(c, "nation leave", "!capital");
            command(c, "town disband", "!capital");

            a.setPos(-17, 80, 33);
            command(a, "town claimstatus", "unclaimed");
            var claims = OpenPACServerAPI.get(server).getServerClaimsManager();
            var dimension = server.overworld().dimension().location();
            var pos = a.chunkPosition();
            check(pos.x == -2 && pos.z == 2, "Chunk conversion");
            check(claims.claim(dimension, a.getUUID(), 0, pos.x, pos.z, false) != null, "OPAC test claim");
            checkClaim(a, "Ankara");

            var otherDimension = new FakePlayer(server.getLevel(Level.NETHER), a.getGameProfile());
            otherDimension.setPos(-17, 80, 33);
            var wilderness = command(otherDimension, "town claimstatus", "unclaimed");
            check(wilderness.getArgs()[0].equals("minecraft:the_nether"), "Claim queried in wrong dimension");
            command(otherDimension, "town info", "town_info");
        }

        void checkClaim(FakePlayer queryingPlayer, String affiliation) throws CommandSyntaxException {
            Object[] fields = command(queryingPlayer, "town claimstatus", "claimed").getArgs();
            check(fields[0].equals("minecraft:overworld") && fields[1].equals(-2) && fields[2].equals(2)
                    && fields[4].equals(a.getUUID().toString())
                    && ((Component) fields[5]).getString().equals(affiliation), "Claim fields: " + Arrays.toString(fields));
        }

        void verify() throws CommandSyntaxException {
            var capital = api.getPlayerTown(c.getUUID()).orElseThrow();
            var country = api.getPlayerNation(c.getUUID()).orElseThrow();
            check(capital.mayor().equals(c.getUUID()) && country.capitalTown().equals(capital.id()), "Persisted leadership");
            check(api.getPlayerTown(a.getUUID()).orElseThrow().id().equals(capital.id()), "Persisted citizenship");
            a.setPos(-17, 80, 33);
            checkClaim(a, "Ankara");
            command(d, "town accept Ankara", "town_joined");
            command(d, "nation accept Anadolu", "!mayor_only");
            command(b, "nation accept Anadolu", "nation_joined");
            check(api.getNationTowns(country.id()).size() == 2 && api.isPlayerCitizenOfNation(b.getUUID(), country.id()), "Nation join");
            command(b, "nation create Other", "!already_in_nation");
            command(b, "nation leave", "nation_left");
            check(api.getPlayerNation(b.getUUID()).isEmpty(), "Derived nationality after leave");
            command(c, "nation invite İzmir", "invited");
            command(b, "nation accept Anadolu", "nation_joined");
            command(b, "nation disband", "!leader_only");
            command(b, "nation towns", "towns");
            command(b, "nation list", "nations");
            command(b, "nation info Anadolu", "nation_info");
            command(b, "town list", "towns");
            command(b, "town members", "members");
            command(c, "nation disband", "nation_disbanded");
            check(api.getNationById(country.id()).isEmpty() && api.getPlayerNation(b.getUUID()).isEmpty()
                    && api.getPlayerTown(b.getUUID()).isPresent() && api.getPlayerTown(d.getUUID()).isPresent(), "Nation cleanup");
            command(a, "town leave", "town_left");
            Object relationship = command(a, "town claimstatus", "claimed").getArgs()[5];
            check(((Component) relationship).getContents() instanceof TranslatableContents t
                    && t.getKey().equals("historical_nations.none"), "Claim persisted after owner left town");
            command(c, "town disband", "town_disbanded");
            check(api.getTownById(capital.id()).isEmpty() && api.getPlayerTown(d.getUUID()).isEmpty(), "Town cleanup");
            command(c, "town create Ankara", "town_created");
            check(!api.getPlayerTown(c.getUUID()).orElseThrow().id().equals(capital.id()), "Recreated town reused identity");
        }
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
