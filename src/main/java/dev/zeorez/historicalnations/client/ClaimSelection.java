package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.map.BulkClaim;
import dev.zeorez.historicalnations.map.MapModels;
import dev.zeorez.historicalnations.map.MapNetwork;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.function.DoubleUnaryOperator;

/**
 * Right-button selection of free chunks on the world map, the purchase bar and the price confirmation.
 * It only works while the player has switched the multi-select mode on in the toolbar.
 * A click toggles one chunk; a drag adds a rectangle, or removes it when it starts on a selected chunk.
 */
final class ClaimSelection {
    private static final int GOLD = 0xFFE5C579, CREAM = 0xFFEDE6D5, MUTED = 0xFFA4B0B2, RED = 0xFFE0796B, GREEN = 0xFF8FF0CA;
    /** A larger rectangle means that the player is zoomed out too far to see what they select. */
    private static final int MAX_AREA = 4096;
    private static final int BAR_H = 24, BOX_W = 270, BOX_H = 112;

    private final LongLinkedOpenHashSet chosen = new LongLinkedOpenHashSet();
    private boolean active, pressed, dragging, removing;
    private int fromX, fromZ, toX, toZ;
    private double pressX, pressY;

    private BulkClaim.Result quote;
    private int serial, waiting;
    private Component status;
    private int statusTicks, statusColor;

    private int barX, barY, barW, buyX, buyW, clearX, clearW, boxX, boxY;

    boolean active() { return active; }

    /** Toolbar button. Leaving the mode drops the selection. */
    void toggle() {
        if (quote != null || waiting > 0) return;
        if (!active && !isMayor()) {
            say(Component.translatable("historical_nations.mayor_only"), RED);
            return;
        }
        active = !active;
        statusTicks = 0;
        clear();
    }
    boolean confirming() { return quote != null; }

    static boolean isMayor() {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        String name = player.getGameProfile().getName();
        return ClientMapState.INSTANCE.towns().stream().anyMatch(t -> t.mayorName().equals(name));
    }

    private static boolean free(int cx, int cz) {
        var state = ClientMapState.INSTANCE;
        if (state.townAtChunk(cx, cz) != null) return false;
        var cal = state.calibration();
        return !cal.enforceWorldBounds() || (cx << 4) + 15 >= cal.westBlockX() && cx << 4 <= cal.eastBlockX()
                && (cz << 4) + 15 >= cal.northBlockZ() && cz << 4 <= cal.southBlockZ();
    }

    // ---- selecting ----------------------------------------------------------------------------------------------

    void press(double mx, double my, int cx, int cz) {
        pressed = true;
        dragging = false;
        pressX = mx;
        pressY = my;
        fromX = toX = cx;
        fromZ = toZ = cz;
        removing = chosen.contains(MapModels.packChunk(cx, cz));
    }

    /** Returns true once the pointer has moved far enough to be a drag. */
    boolean drag(double mx, double my, int cx, int cz) {
        if (!pressed) return false;
        if (!dragging && Math.hypot(mx - pressX, my - pressY) <= 4) return false;
        dragging = true;
        toX = cx;
        toZ = cz;
        return true;
    }

    /** A click without a drag toggles the chunk under the pointer. Returns true if the selection changed. */
    boolean release() {
        if (!pressed) return false;
        pressed = false;
        boolean wasDrag = dragging;
        dragging = false;
        if (!wasDrag && !free(fromX, fromZ)) return false;
        if (!isMayor()) {
            say(Component.translatable("historical_nations.mayor_only"), RED);
            return false;
        }
        if (area() > MAX_AREA) {
            say(tr("claim_area"), RED);
            return false;
        }
        boolean full = false;
        for (int x = Math.min(fromX, toX); x <= Math.max(fromX, toX); x++) {
            for (int z = Math.min(fromZ, toZ); z <= Math.max(fromZ, toZ); z++) {
                long key = MapModels.packChunk(x, z);
                if (removing) chosen.remove(key);
                else if (free(x, z) && !chosen.contains(key)) {
                    if (chosen.size() < BulkClaim.MAX_CHUNKS) chosen.add(key);
                    else full = true;
                }
            }
        }
        if (full) say(tr("claim_max", BulkClaim.MAX_CHUNKS), RED);
        return true;
    }

    private long area() {
        return (Math.abs((long) toX - fromX) + 1) * (Math.abs((long) toZ - fromZ) + 1);
    }

    void clear() {
        chosen.clear();
        quote = null;
        pressed = dragging = false;
        waiting = 0;
    }

    /** Esc: closes the question first, then drops the selection, then leaves the mode. */
    boolean escape() {
        if (quote != null) { quote = null; return true; }
        if (!active) return false;
        if (chosen.isEmpty() && !pressed) active = false;
        clear();
        return true;
    }

    void tick() {
        if (statusTicks > 0) statusTicks--;
        if (waiting > 0 && --waiting == 0) say(tr("claim_no_answer"), RED);
        // Land that somebody took in the meantime leaves the selection.
        if (quote == null && waiting == 0) chosen.removeIf(c -> !free(MapModels.unpackChunkX(c), MapModels.unpackChunkZ(c)));
    }

    // ---- buying -------------------------------------------------------------------------------------------------

    private void send(boolean confirm, long price, long[] chunks) {
        waiting = 100;
        MapNetwork.CHANNEL.sendToServer(new BulkClaim.Request(++serial, confirm, price, chunks));
    }

    void result(BulkClaim.Result r) {
        if (r.serial() != serial || waiting == 0) return;
        waiting = 0;
        switch (r.stage()) {
            case QUOTE -> quote = r;
            case DONE -> {
                clear();
                say(r.message(), GREEN);
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.2F, .5F));
            }
            case ERROR -> say(r.message(), RED);
        }
    }

    private boolean affordable() { return quote.gold() >= quote.price(); }

    /** True if the click belonged to the question or the purchase bar. While the question is open it takes every click. */
    boolean click(double mx, double my, int button) {
        if (quote != null) {
            if (button != 0 || my < boxY + BOX_H - 26 || my >= boxY + BOX_H - 8) return true;
            if (mx >= boxX + 8 && mx < boxX + BOX_W / 2 - 3 && affordable()) {
                var agreed = quote;
                quote = null;
                clickSound();
                send(true, agreed.price(), agreed.chunks());
            } else if (mx >= boxX + BOX_W / 2 + 3 && mx < boxX + BOX_W - 8) {
                quote = null;
                clickSound();
            }
            return true;
        }
        if (chosen.isEmpty() || mx < barX || mx >= barX + barW || my < barY || my >= barY + BAR_H) return false;
        if (button == 0 && waiting == 0) {
            if (mx >= buyX && mx < buyX + buyW) {
                clickSound();
                send(false, 0, chosen.toLongArray());
            } else if (mx >= clearX && mx < clearX + clearW) {
                clickSound();
                clear();
            }
        }
        return true;
    }

    private static void clickSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1F));
    }

    private void say(Component text, int color) {
        status = text;
        statusColor = color;
        statusTicks = 120;
    }

    // ---- drawing ------------------------------------------------------------------------------------------------

    void renderWorld(GuiGraphics g, DoubleUnaryOperator screenX, DoubleUnaryOperator screenY) {
        for (var it = chosen.iterator(); it.hasNext(); ) {
            long c = it.nextLong();
            int cx = MapModels.unpackChunkX(c), cz = MapModels.unpackChunkZ(c);
            int x0 = at(screenX, cx), x1 = Math.max(x0 + 1, at(screenX, cx + 1)), y0 = at(screenY, cz), y1 = Math.max(y0 + 1, at(screenY, cz + 1));
            g.fill(x0, y0, x1, y1, 0x80FFD75E);
            // outline of the selected area only
            if (!chosen.contains(MapModels.packChunk(cx, cz - 1))) g.fill(x0, y0, x1, y0 + 1, 0xFFFFE9A6);
            if (!chosen.contains(MapModels.packChunk(cx, cz + 1))) g.fill(x0, y1 - 1, x1, y1, 0xFFFFE9A6);
            if (!chosen.contains(MapModels.packChunk(cx - 1, cz))) g.fill(x0, y0, x0 + 1, y1, 0xFFFFE9A6);
            if (!chosen.contains(MapModels.packChunk(cx + 1, cz))) g.fill(x1 - 1, y0, x1, y1, 0xFFFFE9A6);
        }
        if (dragging) {
            int x0 = at(screenX, Math.min(fromX, toX)), x1 = at(screenX, Math.max(fromX, toX) + 1);
            int y0 = at(screenY, Math.min(fromZ, toZ)), y1 = at(screenY, Math.max(fromZ, toZ) + 1);
            int color = removing || area() > MAX_AREA ? RED : GOLD;
            g.fill(x0, y0, x1, y1, color & 0xFFFFFF | 0x40000000);
            g.renderOutline(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0), color);
        }
    }

    private static int at(DoubleUnaryOperator axis, int chunk) {
        return (int) Math.round(axis.applyAsDouble(chunk * 16.0));
    }

    void renderChrome(GuiGraphics g, Font font, int mx, int my, int width, int height, int bottomBar) {
        int bottom = height - bottomBar - 6;
        if (!chosen.isEmpty()) {
            Component text = TerritoryConfig.SPEC.isLoaded()
                    ? tr("claim_selected", chosen.size(), (long) GoldCosts.claimCost() * chosen.size()) : tr("claim_selected_count", chosen.size());
            Component buy = waiting > 0 ? tr("claim_wait") : tr("claim_buy"), clear = tr("claim_clear");
            buyW = font.width(buy) + 14;
            clearW = font.width(clear) + 14;
            int textW = font.width(text);
            barW = textW + buyW + clearW + 26;
            barX = (width - barW) / 2;
            barY = bottom - BAR_H;
            buyX = barX + textW + 14;
            clearX = buyX + buyW + 4;
            g.fill(barX, barY, barX + barW, barY + BAR_H, 0xF51B2225);
            g.renderOutline(barX, barY, barW, BAR_H, GOLD);
            g.drawString(font, text, barX + 8, barY + 8, CREAM, false);
            boolean free = quote == null && waiting == 0;
            button(g, font, buy, buyX, barY + 4, buyW, free, free && inside(mx, my, buyX, barY + 4, buyW), GREEN);
            button(g, font, clear, clearX, barY + 4, clearW, free, free && inside(mx, my, clearX, barY + 4, clearW), CREAM);
            bottom = barY - 4;
        }
        boolean told = statusTicks > 0 && status != null;
        if (quote == null && (told || active && chosen.isEmpty())) {
            // Without other news, an empty selection explains how the mode works.
            int statusColor = told ? this.statusColor : GOLD;
            var lines = font.split(told ? status : tr("claim_hint"), Math.min(320, width - 30));
            int w = lines.stream().mapToInt(font::width).max().orElse(0) + 14, h = lines.size() * 10 + 8;
            int x = (width - w) / 2, y = bottom - h;
            g.fill(x, y, x + w, y + h, 0xF01B2225);
            g.renderOutline(x, y, w, h, statusColor);
            for (int i = 0; i < lines.size(); i++) g.drawCenteredString(font, lines.get(i), width / 2, y + 5 + i * 10, statusColor);
        }
        if (quote != null) question(g, font, mx, my, width, height);
    }

    private void question(GuiGraphics g, Font font, int mx, int my, int width, int height) {
        g.fill(0, 0, width, height, 0x90000000);
        boxX = (width - BOX_W) / 2;
        boxY = (height - BOX_H) / 2;
        g.fill(boxX, boxY, boxX + BOX_W, boxY + BOX_H, 0xFF1B2225);
        g.fill(boxX + 1, boxY + 1, boxX + BOX_W - 1, boxY + 18, 0xFF233036);
        g.fill(boxX + 1, boxY + 18, boxX + BOX_W - 1, boxY + 19, GOLD);
        g.renderOutline(boxX, boxY, BOX_W, BOX_H, GOLD);
        int cx = width / 2, y = boxY + 26;
        g.drawCenteredString(font, tr("claim_title", quote.chunks().length), cx, boxY + 6, GOLD);
        g.drawCenteredString(font, tr("claim_price", quote.price()), cx, y, CREAM);
        g.drawCenteredString(font, tr("claim_have", quote.gold()), cx, y + 12, affordable() ? MUTED : RED);
        if (quote.skipped() > 0) g.drawCenteredString(font, tr("claim_skipped", quote.skipped()), cx, y + 24, 0xFFE0B26B);
        g.drawCenteredString(font, tr(affordable() ? "claim_sure" : "claim_poor"), cx, y + 40, affordable() ? CREAM : RED);
        int by = boxY + BOX_H - 24, w = BOX_W / 2 - 11;
        button(g, font, tr("claim_yes"), boxX + 8, by, w, affordable(), inside(mx, my, boxX + 8, by, w), GREEN);
        button(g, font, tr("claim_no"), boxX + BOX_W / 2 + 3, by, w, true, inside(mx, my, boxX + BOX_W / 2 + 3, by, w), CREAM);
    }

    private static boolean inside(int mx, int my, int x, int y, int w) {
        return mx >= x && mx < x + w && my >= y && my < y + 16;
    }

    private static void button(GuiGraphics g, Font font, Component label, int x, int y, int w, boolean active, boolean hover, int color) {
        g.fill(x, y, x + w, y + 16, !active ? 0xFF20272A : hover ? 0xFF35514A : 0xFF263A38);
        g.renderOutline(x, y, w, 16, !active ? 0xFF4A4F50 : hover ? GREEN : GOLD);
        g.drawCenteredString(font, label, x + w / 2, y + 4, active ? color : 0xFF7A8385);
    }

    private static Component tr(String key, Object... args) { return Component.translatable("hn.map." + key, args); }
}
