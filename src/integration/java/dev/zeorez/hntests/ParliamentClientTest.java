package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.ParliamentScreen;
import dev.zeorez.historicalnations.client.PoliticalMapScreen;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork.ActionKind;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork.ActionPacket;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork.RequestOpenPacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Drives TWO real Forge 1.20.1 clients (HnNetA & HnNetB) against a real dedicated server
 * to verify live 8-tab NATIONAL PARLIAMENT GUI, cached semicircular seat chart, concurrent
 * Live Legislative Voting GUI packets, and PoliticalMapScreen Parliament integration!
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class ParliamentClientTest {
    private static final String ACTOR = System.getProperty("hn.test.client", "");
    private static volatile int stage = 0;
    private static volatile int waitTicks = 0;
    private static volatile UUID targetNationId;
    private static volatile UUID targetBillId;

    @SubscribeEvent
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (!Boolean.getBoolean("hn.test.parliament") || ACTOR.isEmpty()) return;
        String msg = event.getMessage().getString();
        if (ACTOR.equals("HnNetA") && msg.startsWith("HN_PARL_A_START ")) {
            String[] p = msg.split(" ");
            targetNationId = UUID.fromString(p[1]);
            targetBillId = UUID.fromString(p[2]);
            stage = 1;
            waitTicks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.startsWith("HN_PARL_B_VOTE ")) {
            String[] p = msg.split(" ");
            targetNationId = UUID.fromString(p[1]);
            targetBillId = UUID.fromString(p[2]);
            stage = 10;
            waitTicks = 0;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.parliament") || ACTOR.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || mc.level == null) return;
        waitTicks++;

        if (ACTOR.equals("HnNetA")) {
            if (stage == 1 && waitTicks >= 10) {
                // Open 8-tab NATIONAL PARLIAMENT Overview GUI via real Forge network channel
                ParliamentNetwork.sendToServer(new RequestOpenPacket(targetNationId, 0, null));
                stage = 2;
                waitTicks = 0;
            } else if (stage == 2 && waitTicks >= 12) {
                if (mc.screen instanceof ParliamentScreen ps) {
                    if (ps.cachedSeatCount() < 5) {
                        throw new AssertionError("Expected semicircular seat chart to cache >= 5 seats, got " + ps.cachedSeatCount());
                    }
                    // Open Live Legislative Voting GUI for targetBillId and cast YES vote!
                    ParliamentNetwork.sendToServer(new RequestOpenPacket(targetNationId, 4, targetBillId));
                    stage = 3;
                    waitTicks = 0;
                } else if (waitTicks >= 60) {
                    throw new AssertionError("Client A did not open ParliamentScreen");
                }
            } else if (stage == 3 && waitTicks >= 12) {
                if (mc.screen instanceof ParliamentScreen ps && targetBillId.equals(ps.focusBillId())) {
                    ParliamentNetwork.sendToServer(new ActionPacket(targetNationId, ActionKind.VOTE_BILL, targetBillId, "YES", ""));
                    mc.getConnection().sendCommand("hnparlack a_voted");
                    stage = 4;
                    waitTicks = 0;
                } else if (waitTicks >= 60) {
                    throw new AssertionError("Client A did not open Live Legislative Voting view");
                }
            } else if (stage == 4 && waitTicks >= 15) {
                // Also verify PoliticalMapScreen opens cleanly with Parliament nation summary
                PoliticalMapScreen.openDefault();
                stage = 5;
                waitTicks = 0;
            } else if (stage == 5 && waitTicks >= 15) {
                if (mc.screen instanceof PoliticalMapScreen) {
                    mc.getConnection().sendCommand("hnparlack a_map_done");
                    stage = 6;
                }
            }
        }

        if (ACTOR.equals("HnNetB")) {
            if (stage == 10 && waitTicks >= 10) {
                // Open Live Legislative Voting GUI directly on Client B and cast YES vote!
                ParliamentNetwork.sendToServer(new RequestOpenPacket(targetNationId, 4, targetBillId));
                stage = 11;
                waitTicks = 0;
            } else if (stage == 11 && waitTicks >= 12) {
                if (mc.screen instanceof ParliamentScreen ps && targetBillId.equals(ps.focusBillId())) {
                    ParliamentNetwork.sendToServer(new ActionPacket(targetNationId, ActionKind.VOTE_BILL, targetBillId, "YES", ""));
                    mc.getConnection().sendCommand("hnparlack b_voted");
                    stage = 12;
                } else if (waitTicks >= 60) {
                    throw new AssertionError("Client B did not open Live Legislative Voting view");
                }
            }
        }
    }
}
