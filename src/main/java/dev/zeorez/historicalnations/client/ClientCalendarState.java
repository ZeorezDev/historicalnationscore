package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.chronicle.ChronicleNetwork;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

import java.time.LocalDateTime;

/**
 * Client-side synchronized cache for the Historical World Calendar, major World News toasts,
 * and Historical Map slice responses. Smoothly interpolates time between server heartbeats.
 */
public final class ClientCalendarState implements ChronicleNetwork.ClientHandler {
    public static final ClientCalendarState INSTANCE = new ClientCalendarState();

    private boolean synced = false;
    private long syncedEpochSeconds = HistoricalCalendar.toEpochSeconds(LocalDateTime.of(1936, 1, 1, 12, 0));
    private long syncMonoNanos = 0L;
    private int speed = 3;
    private boolean paused = false;
    private int daysPerRealDay = 7;
    private double[] speedMultipliers = {0.25D, 0.50D, 1.00D, 2.00D, 4.00D};
    private boolean hudEnabledServer = true;
    private boolean hudHiddenPlayer = false;
    private double hudScale = 1.0D;
    private int hudOffsetX = 0;
    private int hudOffsetY = 0;
    private boolean isAdmin = false;
    private long baselineEpochSeconds = syncedEpochSeconds;

    // Non-blocking World News toast state
    public record MajorNewsItem(String category, long historicalEpochSeconds, String title, String description, String nationName, long receivedMs) {}
    private MajorNewsItem pendingToast = null;
    private static final long TOAST_DURATION_MS = 12_000L;

    // Latest historical map slice for PoliticalMapScreen HISTORICAL mode
    private boolean historicalMapHasData = false;
    private long historicalMapRequestedSec = Long.MIN_VALUE;
    private long historicalMapCurrentSec = 0L;
    private long[] historicalMapMilestones = new long[0];
    private ChronicleModels.MapStateSnapshot historicalMapSnapshot = null;

    private ClientCalendarState() {}

    public void reset() {
        synced = false;
        syncMonoNanos = 0L;
        pendingToast = null;
        historicalMapHasData = false;
        historicalMapRequestedSec = Long.MIN_VALUE;
        historicalMapMilestones = new long[0];
        historicalMapSnapshot = null;
    }

    public boolean isSynced() { return synced; }
    public int speed() { return speed; }
    public boolean isPaused() { return paused; }
    public int daysPerRealDay() { return daysPerRealDay; }
    public double speedMultiplier(int lvl) {
        int idx = Math.max(0, Math.min(4, lvl - 1));
        return speedMultipliers[idx];
    }
    public boolean shouldRenderHud() { return synced && hudEnabledServer && !hudHiddenPlayer; }
    public boolean hudHiddenPlayer() { return hudHiddenPlayer; }
    public double hudScale() { return hudScale; }
    public int hudOffsetX() { return hudOffsetX; }
    public int hudOffsetY() { return hudOffsetY; }
    public boolean isAdmin() { return isAdmin; }
    public long baselineEpochSeconds() { return baselineEpochSeconds; }

    /** Smoothly interpolates server historical time client-side without per-tick network packets. */
    public long currentInterpolatedEpochSeconds() {
        if (!synced || paused || syncMonoNanos == 0L) {
            return syncedEpochSeconds;
        }
        long elapsedNanos = Math.max(0L, System.nanoTime() - syncMonoNanos);
        double elapsedRealSec = elapsedNanos / 1_000_000_000.0D;
        double histAdvanceSec = elapsedRealSec * daysPerRealDay * speedMultiplier(speed);
        return syncedEpochSeconds + (long) Math.floor(histAdvanceSec);
    }

    public LocalDateTime currentDateTime() {
        return HistoricalCalendar.fromEpochSeconds(currentInterpolatedEpochSeconds());
    }

    public String formattedHoi4Date() {
        return HistoricalCalendar.formatHoi4Date(currentDateTime());
    }

    public MajorNewsItem activeToast() {
        if (pendingToast == null) return null;
        if (System.currentTimeMillis() - pendingToast.receivedMs() > TOAST_DURATION_MS) {
            return null;
        }
        return pendingToast;
    }

    public MajorNewsItem latestMajorNews() {
        return pendingToast;
    }

    public void dismissToast() {
        pendingToast = null;
    }

    public boolean historicalMapHasData() { return historicalMapHasData; }
    public long historicalMapRequestedSec() { return historicalMapRequestedSec; }
    public long historicalMapCurrentSec() { return historicalMapCurrentSec; }
    public long[] historicalMapMilestones() { return historicalMapMilestones; }
    public ChronicleModels.MapStateSnapshot historicalMapSnapshot() { return historicalMapSnapshot; }

    @Override
    public void onCalendarSync(ChronicleNetwork.CalendarSyncPacket pkt) {
        this.syncedEpochSeconds = pkt.historicalEpochSeconds();
        this.syncMonoNanos = System.nanoTime();
        this.speed = Math.max(1, Math.min(5, pkt.speed()));
        this.paused = pkt.paused();
        this.daysPerRealDay = Math.max(1, pkt.daysPerRealDay());
        if (pkt.speedMultipliers() != null && pkt.speedMultipliers().length == 5) {
            this.speedMultipliers = pkt.speedMultipliers().clone();
        }
        this.hudEnabledServer = pkt.hudEnabledServer();
        this.hudHiddenPlayer = pkt.hudHiddenPlayer();
        this.hudScale = Math.max(0.5D, Math.min(2.0D, pkt.hudScale()));
        this.hudOffsetX = pkt.hudOffsetX();
        this.hudOffsetY = pkt.hudOffsetY();
        this.isAdmin = pkt.isAdmin();
        this.baselineEpochSeconds = pkt.baselineEpochSeconds();
        this.synced = true;
    }

    @Override
    public void onOpenGui(ChronicleNetwork.OpenChronicleGuiPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (pkt.kind() == ChronicleNetwork.ScreenKind.WORLD_CHRONICLE) {
                mc.setScreen(new WorldChronicleScreen(pkt.payload()));
            } else if (pkt.kind() == ChronicleNetwork.ScreenKind.CALENDAR_PANEL) {
                mc.setScreen(new Hoi4CalendarScreen(pkt.payload()));
            }
        });
    }

    @Override
    public void onChroniclePage(ChronicleNetwork.ChroniclePagePacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.screen instanceof WorldChronicleScreen screen) {
                screen.applyPage(pkt.payload());
            }
        });
    }

    @Override
    public void onMajorEvent(ChronicleNetwork.MajorEventPacket pkt) {
        CompoundTag t = pkt.payload();
        if (t == null) return;
        MajorNewsItem item = new MajorNewsItem(
                t.getString("Category"),
                t.getLong("HistSec"),
                t.getString("Title"),
                t.getString("Desc"),
                t.getString("Nation"),
                System.currentTimeMillis()
        );
        this.pendingToast = item;
        boolean toastOnly = !t.contains("ToastOnly") || t.getBoolean("ToastOnly");
        if (!toastOnly) {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.screen == null) {
                    mc.setScreen(new Hoi4EventScreen(item));
                }
            });
        }
    }

    @Override
    public void onHistoricalMapResponse(ChronicleNetwork.HistoricalMapResponsePacket pkt) {
        CompoundTag t = pkt.payload();
        if (t == null) return;
        this.historicalMapHasData = t.getBoolean("HasData");
        this.historicalMapRequestedSec = t.getLong("RequestedSec");
        this.baselineEpochSeconds = t.getLong("BaselineSec");
        this.historicalMapCurrentSec = t.getLong("CurrentSec");
        this.historicalMapMilestones = t.getLongArray("Milestones");
        this.historicalMapSnapshot = historicalMapHasData && t.contains("Snapshot")
                ? ChronicleModels.MapStateSnapshot.load(t.getCompound("Snapshot"))
                : null;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.screen instanceof PoliticalMapScreen mapScreen) {
                mapScreen.onHistoricalMapUpdated();
            }
        });
    }
}
