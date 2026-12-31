package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.ClientMapState;
import dev.zeorez.historicalnations.client.PoliticalMapScreen;
import dev.zeorez.historicalnations.core.GoldCosts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/** Drives the map with real mouse events: select by drag and click, cancel, confirm. Server half: BulkClaimTest.network. */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class BulkClaimClientTest {
    private static int step, ticks, cx, cz;

    @SubscribeEvent public static void chat(ClientChatReceivedEvent.System e) {
        if (Boolean.getBoolean("hn.test.bulk") && e.getMessage().getString().equals("HN_BULK_START")) step = 1;
    }
    private static Object get(Object o, String name) {
        try { var f = o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o); }
        catch (ReflectiveOperationException x) { throw new AssertionError(x); }
    }
    private static void set(Object o, String name, Object v) {
        try { var f = o.getClass().getDeclaredField(name); f.setAccessible(true); f.set(o, v); }
        catch (ReflectiveOperationException x) { throw new AssertionError(x); }
    }
    private static double at(PoliticalMapScreen m, String axis, int chunk) {
        try { var f = m.getClass().getDeclaredMethod(axis, double.class); f.setAccessible(true); return (float) f.invoke(m, chunk * 16.0 + 8); }
        catch (ReflectiveOperationException x) { throw new AssertionError(x); }
    }
    private static void right(PoliticalMapScreen m, int x0, int z0, int x1, int z1) {
        double ax = at(m, "worldToScreenX", x0), ay = at(m, "worldToScreenY", z0), bx = at(m, "worldToScreenX", x1), by = at(m, "worldToScreenY", z1);
        m.mouseClicked(ax, ay, 1);
        if (x0 != x1 || z0 != z1) m.mouseDragged(bx, by, 1, bx - ax, by - ay);
        m.mouseReleased(bx, by, 1);
    }
    private static boolean on(Object claims) { return (boolean) get(claims, "active"); }
    /** Presses the toolbar button with the mouse. */
    private static void mode(PoliticalMapScreen map) {
        var label = net.minecraft.network.chat.Component.translatable("hn.map.claim_mode").getString();
        for (var c : map.children()) if (c instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals(label)) {
            check(map.mouseClicked(b.getX() + 3, b.getY() + 3, 0), "mode button click");
            return;
        }
        throw new AssertionError("no multi-select button");
    }
    private static int selected(Object claims) { return ((java.util.Collection<?>) get(claims, "chosen")).size(); }
    private static int gold() {
        return Minecraft.getInstance().player.getInventory().items.stream().filter(GoldCosts::isVanillaGoldIngot).mapToInt(i -> i.getCount()).sum();
    }
    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), c -> {});
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        if (step == 0 || e.phase != TickEvent.Phase.END || ++ticks % 10 != 0) return;
        var mc = Minecraft.getInstance();
        try { run(mc); }
        catch (Throwable x) {
            com.mojang.logging.LogUtils.getLogger().error("HN BULK CLIENT FAIL at step " + step, x);
            shot("bulk-fail");
            step = 0;
            mc.stop();
        }
    }
    private static void run(Minecraft mc) {
        if (step == 1) {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            PoliticalMapScreen.openDefault();
            step++;
            return;
        }
        if (!(mc.screen instanceof PoliticalMapScreen map)) return;
        var state = ClientMapState.INSTANCE;
        Object claims = get(map, "claims");
        switch (step) {
            case 2 -> {
                var town = state.towns().stream().filter(t -> t.mayorName().equals("HnNetA")).findFirst().orElse(null);
                if (town == null) return;
                cx = town.homeBlockX() >> 4;
                cz = town.homeBlockZ() >> 4;
                set(map, "centerX", cx * 16.0 + 8);
                set(map, "centerZ", cz * 16.0 + 8);
                set(map, "pixelsPerBlock", 2.0);
                step++;
            }
            case 3 -> {
                check(gold() == 20, "start with 20 gold, has " + gold());
                right(map, cx + 2, cz, cx + 2, cz);
                right(map, cx + 1, cz, cx + 3, cz + 1);
                check(selected(claims) == 0, "the right button selects nothing while the mode is off");
                map.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);   // the coordinate popup of an operator, if any
                if (mc.screen != map) mc.setScreen(map);
                mode(map);
                check(on(claims), "the button turns the mode on");
                right(map, cx + 2, cz, cx + 2, cz);
                check(selected(claims) == 1, "a click selects");
                map.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
                check(selected(claims) == 0 && on(claims), "first Esc clears");
                map.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
                check(!on(claims) && mc.screen == map, "second Esc leaves the mode, not the map");
                mode(map);
                right(map, cx + 2, cz, cx + 2, cz);
                mode(map);
                check(selected(claims) == 0 && !on(claims), "turning the mode off drops the selection");
                shot("bulk-0-off");
                mode(map);
                step = 20;
            }
            case 20 -> {
                shot("bulk-0-hint");
                step++;
            }
            case 21 -> {
                right(map, cx, cz, cx + 3, cz + 1);                     // from the town outwards: 4 x 2 without the town chunk
                check(selected(claims) == 7, "drag selects 7, not " + selected(claims));
                right(map, cx - 1, cz, cx - 1, cz);
                right(map, cx + 5, cz + 3, cx + 5, cz + 3);             // not connected
                check(selected(claims) == 9, "clicks add");
                right(map, cx - 1, cz, cx - 1, cz);
                check(selected(claims) == 8, "second click removes");
                right(map, cx - 1, cz, cx - 1, cz + 1);
                check(selected(claims) == 10, "second drag adds");
                step = 4;
            }
            case 4 -> {
                shot("bulk-1-selection");
                press(map, claims, "buyX", "barY");
                step++;
            }
            case 5 -> {
                if (get(claims, "quote") == null) return;
                step++;
            }
            case 6 -> {
                shot("bulk-2-question");
                check(gold() == 20 && state.town(state.townAtChunk(cx, cz).id()).claimCount() == 1, "a quote is free");
                question(map, claims, false);
                check(get(claims, "quote") == null && selected(claims) == 10, "cancel keeps the selection");
                press(map, claims, "buyX", "barY");
                step++;
            }
            case 7 -> {
                if (get(claims, "quote") == null) return;
                question(map, claims, true);
                step++;
            }
            case 8 -> {
                if (selected(claims) != 0 || gold() != 11 || state.townAtChunk(cx + 3, cz + 1) == null) return;
                step++;
            }
            case 9 -> {
                check(state.townAtChunk(cx + 5, cz + 3) == null, "unconnected chunk stays free");
                shot("bulk-3-done");
                step++;
            }
            case 10 -> {
                com.mojang.logging.LogUtils.getLogger().info("HN BULK CLIENT PASS");
                step = 0;
                mc.stop();
            }
        }
    }
    private static void press(PoliticalMapScreen map, Object claims, String x, String y) {
        check(map.mouseClicked((int) get(claims, x) + 4, (int) get(claims, y) + 10, 0), "bar click");
    }
    private static void question(PoliticalMapScreen map, Object claims, boolean yes) {
        int w = 270, h = 112;
        map.mouseClicked((int) get(claims, "boxX") + (yes ? w / 4 : w * 3 / 4), (int) get(claims, "boxY") + h - 16, 0);
    }
}
