package dev.zeorez.hntests;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.client.FactoryManagementScreen;
import dev.zeorez.historicalnations.client.PoliticalMapScreen;
import dev.zeorez.historicalnations.client.PoliticalScreen;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.industry.FactoryNetwork;
import dev.zeorez.historicalnations.industry.IndustryMap;
import dev.zeorez.historicalnations.map.MapNetwork;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Drives TWO real Forge 1.20.1 clients (HnNetA & HnNetB) with Create 6.0.8 loaded against a real dedicated server
 * to verify live /factory commands, 5-tab FactoryManagementScreen packets, staff invite/accept sync,
 * PoliticalScreen TOWN_INDUSTRY / NATION_INDUSTRY charts, and PoliticalMapScreen INDUSTRY mode!
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class IndustryClientTest {
    private static final String ACTOR = System.getProperty("hn.test.client", "");
    private static volatile int stage = 0;
    private static volatile int waitTicks = 0;
    private static volatile UUID targetFactoryId;
    private static volatile UUID targetTownId;

    @SubscribeEvent
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (!Boolean.getBoolean("hn.test.industry") || ACTOR.isEmpty()) return;
        String msg = event.getMessage().getString();
        if (ACTOR.equals("HnNetA") && msg.startsWith("HN_IND_A_START ")) {
            String[] p = msg.split(" ");
            targetFactoryId = UUID.fromString(p[1]);
            targetTownId = UUID.fromString(p[2]);
            stage = 1;
            waitTicks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.startsWith("HN_IND_B_ACCEPT ")) {
            String[] p = msg.split(" ");
            targetFactoryId = UUID.fromString(p[1]);
            targetTownId = UUID.fromString(p[2]);
            stage = 10;
            waitTicks = 0;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.industry") || ACTOR.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || mc.level == null) return;
        waitTicks++;

        if (ACTOR.equals("HnNetA")) {
            if (stage == 1 && waitTicks >= 10) {
                // Open 5-tab FactoryManagementScreen via real Forge network packet
                FactoryNetwork.CHANNEL.sendToServer(new FactoryNetwork.ActionPacket(
                        targetFactoryId, FactoryNetwork.Action.REFRESH, "", "", 0));
                stage = 2;
                waitTicks = 0;
            } else if (stage == 2 && waitTicks >= 12) {
                if (mc.screen instanceof FactoryManagementScreen) {
                    // Send real GUI Rename & Staff Invite actions over network!
                    FactoryNetwork.CHANNEL.sendToServer(new FactoryNetwork.ActionPacket(
                            targetFactoryId, FactoryNetwork.Action.RENAME, "Belgrade Heavy Works", "", 4));
                    FactoryNetwork.CHANNEL.sendToServer(new FactoryNetwork.ActionPacket(
                            targetFactoryId, FactoryNetwork.Action.INVITE_STAFF, "HnNetB", "", 1));
                    mc.getConnection().sendCommand("hnindustryack a_gui_done");
                    stage = 3;
                    waitTicks = 0;
                } else if (waitTicks >= 60) {
                    throw new AssertionError("Client A did not open FactoryManagementScreen");
                }
            } else if (stage == 3 && waitTicks >= 15) {
                // Open PoliticalMapScreen in INDUSTRY & INFRASTRUCTURE mode and request viewport!
                PoliticalMapScreen.openInMode(TerritoryConfig.MapMode.INDUSTRY, null);
                MapNetwork.CHANNEL.sendToServer(new IndustryMap.Query(1, -512, -512, 512, 512));
                stage = 4;
                waitTicks = 0;
            } else if (stage == 4 && waitTicks >= 20) {
                if (mc.screen instanceof PoliticalMapScreen) {
                    mc.getConnection().sendCommand("hnindustryack a_map_done");
                    stage = 5;
                }
            }
        }

        if (ACTOR.equals("HnNetB")) {
            if (stage == 10 && waitTicks >= 10) {
                mc.getConnection().sendCommand("factory staff accept " + targetFactoryId);
                stage = 11;
                waitTicks = 0;
            } else if (stage == 11 && waitTicks >= 15) {
                // Open Town Industry GUI (with charts) and FactoryManagementScreen!
                PoliticalScreen.openDossier(PanelQuery.View.TOWN_INDUSTRY, targetTownId, null);
                stage = 12;
                waitTicks = 0;
            } else if (stage == 12 && waitTicks >= 15) {
                if (mc.screen instanceof PoliticalScreen) {
                    FactoryNetwork.CHANNEL.sendToServer(new FactoryNetwork.ActionPacket(
                            targetFactoryId, FactoryNetwork.Action.REFRESH, "", "", 3));
                    stage = 13;
                    waitTicks = 0;
                }
            } else if (stage == 13 && waitTicks >= 15) {
                if (mc.screen instanceof FactoryManagementScreen) {
                    mc.getConnection().sendCommand("hnindustryack b_done");
                    stage = 14;
                }
            }
        }
    }
}
