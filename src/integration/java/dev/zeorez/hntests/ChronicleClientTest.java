package dev.zeorez.hntests;

import dev.zeorez.historicalnations.chronicle.ChronicleNetwork;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.client.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.File;

/**
 * Drives TWO real Forge 1.20.1 clients (HnNetA = admin, HnNetB = non-admin) on chronicleNetwork:
 * 1. Verifies synchronized HOI4 Date HUD across both clients (same date, speed, paused state).
 * 2. Captures actual rendered Minecraft screenshots of the live HOI4 Date HUD (running + paused)
 *    for side-by-side visual comparison against the original Hearts of Iron IV reference!
 * 3. Verifies non-admin Client B cannot pause/change speed, while per-player /calendar togglehud
 *    hides HUD on Client B without affecting Client A.
 * 4. Opens WorldChronicleScreen, Hoi4CalendarScreen, Hoi4EventScreen, and PoliticalMapScreen in HISTORICAL mode!
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class ChronicleClientTest {
    private static final String ACTOR = System.getProperty("hn.test.client", "");
    private static volatile int stage = 0;
    private static volatile int waitTicks = 0;

    @SubscribeEvent
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (!Boolean.getBoolean("hn.test.chronicle") || ACTOR.isEmpty()) return;
        String msg = event.getMessage().getString();
        if (ACTOR.equals("HnNetA") && msg.equals("HN_CHRON_A_START")) {
            stage = 1;
            waitTicks = 0;
        } else if (ACTOR.equals("HnNetA") && msg.equals("HN_CHRON_A_PAUSED_SHOT")) {
            stage = 5;
            waitTicks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.equals("HN_CHRON_B_START")) {
            stage = 10;
            waitTicks = 0;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.chronicle") || ACTOR.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || mc.level == null) return;
        waitTicks++;

        if (ACTOR.equals("HnNetA")) {
            if ((stage == 1 || stage == 5) && waitTicks >= 10) {
                mc.getToasts().clear();
            }
            if (stage == 1 && waitTicks >= 20) {
                // Verify synced calendar state & HUD enabled
                ClientCalendarState st = ClientCalendarState.INSTANCE;
                if (!st.isSynced() || !st.shouldRenderHud()) {
                    if (waitTicks > 80) throw new AssertionError("Client A did not receive CalendarSyncPacket");
                    return;
                }
                // Clear vanilla recipe-unlock toasts so the upper-right HOI4 Date HUD is 100% unobstructed
                mc.getToasts().clear();
                ClientCalendarState.INSTANCE.dismissToast();
                // Capture actual live gameplay screenshot with running HOI4 Date HUD!
                File shotDir = new File("D:/HeartsOfSteel/HOI4Reference");
                shotDir.mkdirs();
                Screenshot.grab(shotDir, "ingame_hud_running.png", mc.getMainRenderTarget(), msg -> {});
                mc.getConnection().sendCommand("hnchronack a_running_shot");
                stage = 2;
                waitTicks = 0;
            } else if (stage == 5 && waitTicks >= 15) {
                ClientCalendarState st = ClientCalendarState.INSTANCE;
                if (!st.isPaused()) {
                    if (waitTicks > 80) throw new AssertionError("Client A did not receive paused CalendarSyncPacket");
                    return;
                }
                mc.getToasts().clear();
                // Capture paused state screenshot (red border + crimson speed bars)
                File shotDir = new File("D:/HeartsOfSteel/HOI4Reference");
                Screenshot.grab(shotDir, "ingame_hud_paused.png", mc.getMainRenderTarget(), msg -> {});
                // Open WorldChronicleScreen via /chronicle
                mc.getConnection().sendCommand("chronicle");
                stage = 6;
                waitTicks = 0;
            } else if (stage == 6 && waitTicks >= 15) {
                if (mc.screen instanceof WorldChronicleScreen) {
                    File shotDir = new File("D:/HeartsOfSteel/HOI4Reference");
                    Screenshot.grab(shotDir, "ingame_chronicle_gui.png", mc.getMainRenderTarget(), msg -> {});
                    // Open Hoi4CalendarScreen via /calendar
                    mc.getConnection().sendCommand("calendar");
                    stage = 7;
                    waitTicks = 0;
                } else if (waitTicks > 80) {
                    throw new AssertionError("Client A did not open WorldChronicleScreen");
                }
            } else if (stage == 7 && waitTicks >= 15) {
                if (mc.screen instanceof Hoi4CalendarScreen) {
                    // Open Hoi4EventScreen for the latest broadcast World News!
                    var latest = ClientCalendarState.INSTANCE.latestMajorNews();
                    if (latest != null) {
                        mc.setScreen(new Hoi4EventScreen(latest));
                    }
                    stage = 8;
                    waitTicks = 0;
                } else if (waitTicks > 80) {
                    throw new AssertionError("Client A did not open Hoi4CalendarScreen");
                }
            } else if (stage == 8 && waitTicks >= 15) {
                if (mc.screen instanceof Hoi4EventScreen) {
                    File shotDir = new File("D:/HeartsOfSteel/HOI4Reference");
                    Screenshot.grab(shotDir, "ingame_world_news.png", mc.getMainRenderTarget(), msg -> {});
                }
                // Open PoliticalMapScreen directly in HISTORICAL mode!
                PoliticalMapScreen.openHistoricalAt(ClientCalendarState.INSTANCE.currentInterpolatedEpochSeconds(), null);
                stage = 9;
                waitTicks = 0;
            } else if (stage == 9 && waitTicks >= 20) {
                if (mc.screen instanceof PoliticalMapScreen && ClientCalendarState.INSTANCE.historicalMapHasData()) {
                    File shotDir = new File("D:/HeartsOfSteel/HOI4Reference");
                    Screenshot.grab(shotDir, "ingame_historical_map.png", mc.getMainRenderTarget(), msg -> {});
                    mc.getConnection().sendCommand("hnchronack a_all_done");
                    stage = 99;
                } else if (waitTicks > 100) {
                    throw new AssertionError("Client A did not load HISTORICAL map mode");
                }
            }
        }

        if (ACTOR.equals("HnNetB")) {
            if (stage == 10 && waitTicks >= 15) {
                ClientCalendarState st = ClientCalendarState.INSTANCE;
                if (!st.isSynced()) {
                    if (waitTicks > 80) throw new AssertionError("Client B did not sync calendar");
                    return;
                }
                // Non-admin attempts unauthorized PAUSE via network packet (must be rejected by server!)
                ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.PAUSE, 0));
                stage = 105;
                waitTicks = 0;
            } else if (stage == 105 && waitTicks >= 10) {
                // Non-admin toggles own HUD off (after 500ms so server rate-limiter allows it cleanly)
                ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.TOGGLE_HUD, 0));
                stage = 11;
                waitTicks = 0;
            } else if (stage == 11 && waitTicks >= 20) {
                ClientCalendarState st = ClientCalendarState.INSTANCE;
                if (st.hudHiddenPlayer() && !st.shouldRenderHud()) {
                    mc.getConnection().sendCommand("hnchronack b_done");
                    stage = 99;
                } else if (waitTicks > 80) {
                    throw new AssertionError("Client B HUD toggle did not update client state");
                }
            }
        }
    }
}
