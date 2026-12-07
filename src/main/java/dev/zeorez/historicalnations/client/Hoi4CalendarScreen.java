package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.chronicle.ChronicleNetwork;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * Hearts of Iron IV-styled Historical Calendar & Admin Time Control panel (/calendar & /hnc admin calendar).
 * Embeds the live HOI4 Date & Speed widget using authentic converted HOI4 assets.
 */
public final class Hoi4CalendarScreen extends Screen {
    private final int eventCount;
    private final int changeCount;
    private final int checkpointCount;
    private final long baselineSec;
    private final boolean offlineAdvance;

    private int panelX, panelY, panelW, panelH;
    private int closeX, closeY, closeSize = 18;
    private int hudX, hudY;
    private float hudScale = 1.25F;

    private int btnHudX, btnHudY, btnHudW, btnHudH;
    private int btnChronX, btnChronY, btnChronW, btnChronH;
    private int btnMapX, btnMapY, btnMapW, btnMapH;
    private int btnPauseX, btnAdv1X, btnAdv7X, btnAdv30X, adminBtnY, adminBtnW, adminBtnH;

    public Hoi4CalendarScreen(CompoundTag payload) {
        super(Component.translatable("hn.calendar.screen_title"));
        this.eventCount = payload != null ? payload.getInt("EventCount") : 0;
        this.changeCount = payload != null ? payload.getInt("ChangeCount") : 0;
        this.checkpointCount = payload != null ? payload.getInt("CheckpointCount") : 0;
        this.baselineSec = payload != null ? payload.getLong("BaselineSec") : 0L;
        this.offlineAdvance = payload != null && payload.getBoolean("OfflineAdvance");
    }

    @Override
    protected void init() {
        panelW = Math.min(350, Math.max(270, this.width - 24));
        panelH = Math.min(246, Math.max(200, this.height - 24));
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        closeSize = 18;
        closeX = panelX + panelW - closeSize - 10;
        closeY = panelY + 9;

        hudScale = Math.min(1.25F, (panelW - 40) / (float) Hoi4Assets.DATE_HUD_W);
        int hw = Math.round(Hoi4Assets.DATE_HUD_W * hudScale);
        hudX = panelX + (panelW - hw) / 2;
        hudY = panelY + 42;

        int row1Y = panelY + panelH - 58;
        int colW = (panelW - 36) / 3;
        btnHudX = panelX + 14;
        btnHudY = row1Y;
        btnHudW = colW;
        btnHudH = 20;

        btnChronX = btnHudX + colW + 4;
        btnChronY = row1Y;
        btnChronW = colW;
        btnChronH = 20;

        btnMapX = btnChronX + colW + 4;
        btnMapY = row1Y;
        btnMapW = colW;
        btnMapH = 20;

        adminBtnY = panelY + panelH - 32;
        adminBtnW = (panelW - 40) / 4;
        adminBtnH = 20;
        btnPauseX = panelX + 14;
        btnAdv1X = btnPauseX + adminBtnW + 4;
        btnAdv7X = btnAdv1X + adminBtnW + 4;
        btnAdv30X = btnAdv7X + adminBtnW + 4;
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gg);
        ClientCalendarState st = ClientCalendarState.INSTANCE;

        Hoi4Assets.drawTiledPanel(gg, panelX, panelY, panelW, panelH);
        Hoi4Assets.drawHeaderBar(gg, panelX + 8, panelY + 6, panelW - 16, 24);
        gg.drawString(this.font, Component.translatable("hn.calendar.screen_title"), panelX + 18, panelY + 14, 0xFFEFE6D0, true);
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, closeSize, inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize));

        // Live HOI4 Date & Speed widget
        Hoi4Assets.drawDateControlWidget(
                gg, this.font, hudX, hudY, hudScale,
                st.formattedHoi4Date(), st.speed(), st.isPaused(), System.currentTimeMillis());

        int infoY = hudY + Math.round(Hoi4Assets.DATE_HUD_H * hudScale) + 12;
        int tx = panelX + 18;
        double rate = st.isPaused() ? 0.0D : (st.daysPerRealDay() * st.speedMultiplier(st.speed()));
        String statusLine = (st.isPaused() ? "Status: PAUSED" : ("Status: RUNNING · Speed " + st.speed() + " (" + String.format("%.2fx", st.speedMultiplier(st.speed())) + ")"));
        gg.drawString(this.font, statusLine, tx, infoY, st.isPaused() ? 0xFFF2ACA2 : 0xFFCDE5B2, true);
        gg.drawString(this.font, String.format("Rate: 1 real day = %.2f historical days (Base %d/day)", rate, st.daysPerRealDay()), tx, infoY + 13, 0xFFD8D3C2, false);
        gg.drawString(this.font, "Offline Progression: " + (offlineAdvance ? "Enabled" : "Paused While Offline"), tx, infoY + 25, 0xFFB5BDB6, false);
        gg.drawString(this.font, "Archive: " + eventCount + " events · " + changeCount + " border logs · " + checkpointCount + " checkpoints", tx, infoY + 37, 0xFFB5BDB6, false);
        if (baselineSec != 0L) {
            gg.drawString(this.font, "Chronicle Baseline: " + HistoricalCalendar.formatFullDate(baselineSec), tx, infoY + 49, 0xFFA2ACA4, false);
        }

        // Player action buttons
        Hoi4Assets.drawButton(gg, btnHudX, btnHudY, btnHudW, btnHudH, inRect(mouseX, mouseY, btnHudX, btnHudY, btnHudW, btnHudH), false);
        gg.drawCenteredString(this.font, st.hudHiddenPlayer() ? "Show HUD" : "Hide HUD", btnHudX + btnHudW / 2, btnHudY + 6, 0xFFEFE6D0);

        Hoi4Assets.drawButton(gg, btnChronX, btnChronY, btnChronW, btnChronH, inRect(mouseX, mouseY, btnChronX, btnChronY, btnChronW, btnChronH), false);
        gg.drawCenteredString(this.font, "Chronicle", btnChronX + btnChronW / 2, btnChronY + 6, 0xFFFFE599);

        Hoi4Assets.drawButton(gg, btnMapX, btnMapY, btnMapW, btnMapH, inRect(mouseX, mouseY, btnMapX, btnMapY, btnMapW, btnMapH), false);
        gg.drawCenteredString(this.font, "History Map", btnMapX + btnMapW / 2, btnMapY + 6, 0xFFFFE599);

        // Admin-only time controls (visible for admins; clear read-only notice for non-admins)
        if (st.isAdmin()) {
            Hoi4Assets.drawButton(gg, btnPauseX, adminBtnY, adminBtnW, adminBtnH, inRect(mouseX, mouseY, btnPauseX, adminBtnY, adminBtnW, adminBtnH), false);
            gg.drawCenteredString(this.font, st.isPaused() ? "Resume" : "Pause", btnPauseX + adminBtnW / 2, adminBtnY + 6, 0xFFEFE6D0);

            Hoi4Assets.drawButton(gg, btnAdv1X, adminBtnY, adminBtnW, adminBtnH, inRect(mouseX, mouseY, btnAdv1X, adminBtnY, adminBtnW, adminBtnH), false);
            gg.drawCenteredString(this.font, "+1 Day", btnAdv1X + adminBtnW / 2, adminBtnY + 6, 0xFFEFE6D0);

            Hoi4Assets.drawButton(gg, btnAdv7X, adminBtnY, adminBtnW, adminBtnH, inRect(mouseX, mouseY, btnAdv7X, adminBtnY, adminBtnW, adminBtnH), false);
            gg.drawCenteredString(this.font, "+7 Days", btnAdv7X + adminBtnW / 2, adminBtnY + 6, 0xFFEFE6D0);

            Hoi4Assets.drawButton(gg, btnAdv30X, adminBtnY, adminBtnW, adminBtnH, inRect(mouseX, mouseY, btnAdv30X, adminBtnY, adminBtnW, adminBtnH), false);
            gg.drawCenteredString(this.font, "+30 Days", btnAdv30X + adminBtnW / 2, adminBtnY + 6, 0xFFEFE6D0);
        } else {
            gg.drawCenteredString(this.font, Component.translatable("hn.calendar.read_only_hint"),
                    panelX + panelW / 2, adminBtnY + 6, 0xFF9EA69F);
        }

        super.render(gg, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize)) {
                this.onClose();
                return true;
            }
            if (inRect(mouseX, mouseY, btnHudX, btnHudY, btnHudW, btnHudH)) {
                ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.TOGGLE_HUD, 0));
                return true;
            }
            if (inRect(mouseX, mouseY, btnChronX, btnChronY, btnChronW, btnChronH)) {
                if (Minecraft.getInstance().player != null) {
                    Minecraft.getInstance().player.connection.sendCommand("chronicle");
                }
                return true;
            }
            if (inRect(mouseX, mouseY, btnMapX, btnMapY, btnMapW, btnMapH)) {
                PoliticalMapScreen.openHistoricalAt(ClientCalendarState.INSTANCE.currentInterpolatedEpochSeconds(), this);
                return true;
            }
            // Interactive HOI4 Date widget clicks for admins (-, +, date bar toggle pause, 5 speed bars)
            if (ClientCalendarState.INSTANCE.isAdmin()) {
                double lx = (mouseX - hudX) / hudScale;
                double ly = (mouseY - hudY) / hudScale;
                if (lx >= 0 && lx <= Hoi4Assets.DATE_HUD_W && ly >= 0 && ly <= Hoi4Assets.DATE_HUD_H) {
                    if (lx <= 29 && ly <= 28) {
                        ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.SPEED_DOWN, 0));
                        return true;
                    } else if (lx >= 176 && ly <= 28) {
                        ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.SPEED_UP, 0));
                        return true;
                    } else if (ly <= 26) {
                        ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.TOGGLE_PAUSE, 0));
                        return true;
                    } else if (ly >= 26 && lx >= 38 && lx <= 166) {
                        int spd = Math.max(1, Math.min(5, (int) ((lx - 38) / 25.0D) + 1));
                        ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.SET_SPEED, spd));
                        return true;
                    }
                }
                if (inRect(mouseX, mouseY, btnPauseX, adminBtnY, adminBtnW, adminBtnH)) {
                    ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.TOGGLE_PAUSE, 0));
                    return true;
                }
                if (inRect(mouseX, mouseY, btnAdv1X, adminBtnY, adminBtnW, adminBtnH)) {
                    ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.ADVANCE_DAYS, 1));
                    return true;
                }
                if (inRect(mouseX, mouseY, btnAdv7X, adminBtnY, adminBtnW, adminBtnH)) {
                    ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.ADVANCE_DAYS, 7));
                    return true;
                }
                if (inRect(mouseX, mouseY, btnAdv30X, adminBtnY, adminBtnW, adminBtnH)) {
                    ChronicleNetwork.sendToServer(new ChronicleNetwork.CalendarControlPacket(ChronicleNetwork.ControlAction.ADVANCE_DAYS, 30));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
