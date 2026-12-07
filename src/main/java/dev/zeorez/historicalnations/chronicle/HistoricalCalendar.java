package dev.zeorez.historicalnations.chronicle;

import dev.zeorez.historicalnations.TerritoryConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Server-authoritative Historical World Clock.
 *
 * Uses monotonic elapsed real time (System.nanoTime()) while online and integer rational
 * accumulation so historical time progression is completely immune to TPS lag and floating-point drift.
 * Independent of Minecraft's daylight cycle and all existing gameplay deadlines.
 */
public final class HistoricalCalendar {
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final long BPS_DENOMINATOR = 10_000L;
    private static final BigInteger BIG_BPS_DENOM = BigInteger.valueOf(BPS_DENOMINATOR);
    private static final BigInteger BIG_NANOS_PER_SEC = BigInteger.valueOf(NANOS_PER_SECOND);
    private static final int MAX_AUDIT_ENTRIES = 500;

    private static final String[] EN_SHORT_MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    private static final String[] EN_FULL_MONTHS = {
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
    };

    public record AdminAuditEntry(
            long realTimestampMs,
            String actorName,
            UUID actorId,
            String action,
            String previousState,
            String newState
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("RealMs", realTimestampMs);
            t.putString("Actor", actorName == null ? "SERVER" : actorName);
            if (actorId != null) t.putUUID("ActorId", actorId);
            t.putString("Action", action == null ? "" : action);
            t.putString("Prev", previousState == null ? "" : previousState);
            t.putString("Next", newState == null ? "" : newState);
            return t;
        }

        public static AdminAuditEntry load(CompoundTag t) {
            return new AdminAuditEntry(
                    t.getLong("RealMs"),
                    t.getString("Actor"),
                    t.hasUUID("ActorId") ? t.getUUID("ActorId") : null,
                    t.getString("Action"),
                    t.getString("Prev"),
                    t.getString("Next")
            );
        }
    }

    private UUID calendarId = UUID.randomUUID();
    private boolean initialized = false;
    private long initialEpochSeconds = toEpochSeconds(LocalDateTime.of(1936, 1, 1, 12, 0));
    private long historicalEpochSeconds = initialEpochSeconds;
    private long subSecondNanos = 0L;
    private long fracBpsRemainder = 0L;
    private int speed = 3;
    private boolean paused = false;
    private long lastSavedWallMs = 0L;
    private transient long lastMonotonicNanos = 0L;
    private int configVersion = 1;
    private final List<AdminAuditEntry> auditLog = new ArrayList<>();

    public static long toEpochSeconds(LocalDateTime dt) {
        return dt.toEpochSecond(ZoneOffset.UTC);
    }

    public static LocalDateTime fromEpochSeconds(long epochSeconds) {
        return LocalDateTime.ofEpochSecond(epochSeconds, 0, ZoneOffset.UTC);
    }

    public static LocalDateTime configuredStartDateTime() {
        int year = safeInt(TerritoryConfig.CAL_START_YEAR, 1936);
        int month = Math.max(1, Math.min(12, safeInt(TerritoryConfig.CAL_START_MONTH, 1)));
        int maxDay = LocalDate.of(year, month, 1).lengthOfMonth();
        int day = Math.max(1, Math.min(maxDay, safeInt(TerritoryConfig.CAL_START_DAY, 1)));
        int hour = Math.max(0, Math.min(23, safeInt(TerritoryConfig.CAL_START_HOUR, 12)));
        int minute = Math.max(0, Math.min(59, safeInt(TerritoryConfig.CAL_START_MINUTE, 0)));
        return LocalDateTime.of(year, month, day, hour, minute);
    }

    public static int daysPerRealDay() {
        return Math.max(1, safeInt(TerritoryConfig.CAL_DAYS_PER_REAL_DAY, 7));
    }

    public static double speedMultiplier(int speedLevel) {
        return switch (Math.max(1, Math.min(5, speedLevel))) {
            case 1 -> safeDouble(TerritoryConfig.CAL_SPEED_1_MULT, 0.25D);
            case 2 -> safeDouble(TerritoryConfig.CAL_SPEED_2_MULT, 0.50D);
            case 3 -> safeDouble(TerritoryConfig.CAL_SPEED_3_MULT, 1.00D);
            case 4 -> safeDouble(TerritoryConfig.CAL_SPEED_4_MULT, 2.00D);
            case 5 -> safeDouble(TerritoryConfig.CAL_SPEED_5_MULT, 4.00D);
            default -> 1.0D;
        };
    }

    public static double[] allSpeedMultipliers() {
        return new double[]{
                speedMultiplier(1),
                speedMultiplier(2),
                speedMultiplier(3),
                speedMultiplier(4),
                speedMultiplier(5)
        };
    }

    private static int safeInt(net.minecraftforge.common.ForgeConfigSpec.IntValue val, int fallback) {
        try {
            return val.get();
        } catch (IllegalStateException ignored) {
            return fallback;
        }
    }

    private static double safeDouble(net.minecraftforge.common.ForgeConfigSpec.DoubleValue val, double fallback) {
        try {
            return val.get();
        } catch (IllegalStateException ignored) {
            return fallback;
        }
    }

    private static boolean safeBool(net.minecraftforge.common.ForgeConfigSpec.BooleanValue val, boolean fallback) {
        try {
            return val.get();
        } catch (IllegalStateException ignored) {
            return fallback;
        }
    }

    /**
     * Ensures the calendar is initialized on first startup and handles offline progression cleanly on restarts.
     * NEVER resets an already-initialized calendar.
     *
     * @return true if this call initialized the calendar for the very first time
     */
    public boolean onServerStarted() {
        long nowWall = System.currentTimeMillis();
        long nowMono = System.nanoTime();
        if (!initialized) {
            LocalDateTime start = configuredStartDateTime();
            this.initialEpochSeconds = toEpochSeconds(start);
            this.historicalEpochSeconds = this.initialEpochSeconds;
            this.subSecondNanos = 0L;
            this.fracBpsRemainder = 0L;
            this.speed = Math.max(1, Math.min(5, safeInt(TerritoryConfig.CAL_DEFAULT_SPEED, 3)));
            this.paused = false;
            this.initialized = true;
            this.lastSavedWallMs = nowWall;
            this.lastMonotonicNanos = nowMono;
            return true;
        }
        // Existing world: handle offline elapsed time strictly according to configuration.
        if (!paused && safeBool(TerritoryConfig.CAL_ADVANCE_WHILE_OFFLINE, false) && lastSavedWallMs > 0L) {
            long offlineMs = Math.max(0L, nowWall - lastSavedWallMs);
            if (offlineMs > 0L) {
                long before = this.historicalEpochSeconds;
                advanceByRealNanos(offlineMs * 1_000_000L);
                int maxOfflineDays = safeInt(TerritoryConfig.CAL_MAX_OFFLINE_ADVANCE_DAYS, 0);
                if (maxOfflineDays > 0) {
                    long cap = before + (long) maxOfflineDays * 86_400L;
                    if (this.historicalEpochSeconds > cap) {
                        this.historicalEpochSeconds = cap;
                        this.subSecondNanos = 0L;
                        this.fracBpsRemainder = 0L;
                    }
                }
            }
        }
        this.lastSavedWallMs = nowWall;
        this.lastMonotonicNanos = nowMono;
        return false;
    }

    /**
     * Advances historical time using monotonic System.nanoTime() delta.
     *
     * @return true if the visible historical minute changed
     */
    public boolean tick() {
        if (!initialized || !safeBool(TerritoryConfig.CAL_ENABLED, true)) {
            lastMonotonicNanos = System.nanoTime();
            return false;
        }
        long nowMono = System.nanoTime();
        if (lastMonotonicNanos == 0L) {
            lastMonotonicNanos = nowMono;
            return false;
        }
        long deltaNanos = nowMono - lastMonotonicNanos;
        lastMonotonicNanos = nowMono;
        if (paused || deltaNanos <= 0L) {
            return false;
        }
        long prevMinute = historicalEpochSeconds / 60L;
        advanceByRealNanos(deltaNanos);
        return (historicalEpochSeconds / 60L) != prevMinute;
    }

    /**
     * Advances historical time by an exact real-world nanosecond duration using the current speed
     * and configured historicalDaysPerRealDay, with exact rational remainder preservation.
     */
    public void advanceByRealNanos(long deltaRealNanos) {
        if (deltaRealNanos <= 0L) return;
        long dprd = daysPerRealDay();
        long multBps = Math.max(1L, Math.round(speedMultiplier(speed) * BPS_DENOMINATOR));
        // histNanos = (deltaRealNanos * dprd * multBps + fracBpsRemainder) / BPS_DENOMINATOR
        BigInteger totalNum = BigInteger.valueOf(deltaRealNanos)
                .multiply(BigInteger.valueOf(dprd))
                .multiply(BigInteger.valueOf(multBps))
                .add(BigInteger.valueOf(fracBpsRemainder));
        BigInteger[] div = totalNum.divideAndRemainder(BIG_BPS_DENOM);
        fracBpsRemainder = div[1].longValue();

        BigInteger totalSubNanos = div[0].add(BigInteger.valueOf(subSecondNanos));
        BigInteger[] secDiv = totalSubNanos.divideAndRemainder(BIG_NANOS_PER_SEC);
        historicalEpochSeconds += secDiv[0].longValue();
        subSecondNanos = secDiv[1].longValue();
    }

    /** Flushes elapsed time and updates wall-clock timestamp before save/shutdown. */
    public void prepareForSave() {
        if (initialized && !paused && lastMonotonicNanos != 0L) {
            tick();
        }
        lastSavedWallMs = System.currentTimeMillis();
    }

    public UUID calendarId() { return calendarId; }
    public boolean isInitialized() { return initialized; }
    public long initialEpochSeconds() { return initialEpochSeconds; }
    public long currentEpochSeconds() { return historicalEpochSeconds; }
    public LocalDateTime currentDateTime() { return fromEpochSeconds(historicalEpochSeconds); }
    public LocalDate currentDate() { return currentDateTime().toLocalDate(); }
    public int speed() { return speed; }
    public boolean isPaused() { return paused; }
    public long lastSavedWallMs() { return lastSavedWallMs; }
    public List<AdminAuditEntry> auditLog() { return Collections.unmodifiableList(auditLog); }

    public double effectiveHistoricalDaysPerRealDay() {
        return paused ? 0.0D : daysPerRealDay() * speedMultiplier(speed);
    }

    public void setPaused(boolean paused, String actorName, UUID actorId) {
        if (this.paused == paused) return;
        tick();
        String prev = describeState();
        this.paused = paused;
        this.lastMonotonicNanos = System.nanoTime();
        recordAudit(actorName, actorId, paused ? "PAUSE" : "RESUME", prev, describeState());
    }

    public void setSpeed(int newSpeed, String actorName, UUID actorId) {
        int clamped = Math.max(1, Math.min(5, newSpeed));
        if (this.speed == clamped) return;
        tick();
        String prev = describeState();
        this.speed = clamped;
        this.lastMonotonicNanos = System.nanoTime();
        recordAudit(actorName, actorId, "SET_SPEED_" + clamped, prev, describeState());
    }

    public void advanceDays(int days, String actorName, UUID actorId) {
        if (days <= 0) throw new IllegalArgumentException("Days must be positive");
        tick();
        String prev = describeState();
        this.historicalEpochSeconds += (long) days * 86_400L;
        this.lastMonotonicNanos = System.nanoTime();
        recordAudit(actorName, actorId, "ADVANCE_DAYS_" + days, prev, describeState());
    }

    public void setDate(LocalDate targetDate, boolean keepCurrentTimeOfDay, String actorName, UUID actorId) {
        tick();
        LocalDateTime now = currentDateTime();
        LocalDateTime target = keepCurrentTimeOfDay
                ? LocalDateTime.of(targetDate, now.toLocalTime())
                : LocalDateTime.of(targetDate.getYear(), targetDate.getMonthValue(), targetDate.getDayOfMonth(), 12, 0);
        long targetSec = toEpochSeconds(target);
        String prev = describeState();
        this.historicalEpochSeconds = targetSec;
        this.subSecondNanos = 0L;
        this.fracBpsRemainder = 0L;
        this.lastMonotonicNanos = System.nanoTime();
        recordAudit(actorName, actorId, "SET_DATE_" + targetDate, prev, describeState());
    }

    private void recordAudit(String actorName, UUID actorId, String action, String prev, String next) {
        if (!safeBool(TerritoryConfig.SEC_AUDIT_ADMIN_TIME_CHANGES, true)) return;
        auditLog.add(new AdminAuditEntry(System.currentTimeMillis(), actorName, actorId, action, prev, next));
        while (auditLog.size() > MAX_AUDIT_ENTRIES) {
            auditLog.remove(0);
        }
    }

    public String describeState() {
        return formatHoi4Date(currentDateTime()) + " [speed=" + speed + ", paused=" + paused + "]";
    }

    /** Formats date identically to HOI4's topbar DateText: "12:00, 1 Jan, 1936". */
    public static String formatHoi4Date(LocalDateTime dt) {
        int m = Math.max(1, Math.min(12, dt.getMonthValue()));
        return String.format("%02d:00, %d %s, %d", dt.getHour(), dt.getDayOfMonth(), EN_SHORT_MONTHS[m - 1], dt.getYear());
    }

    public static String formatHoi4DateWithMinutes(LocalDateTime dt) {
        int m = Math.max(1, Math.min(12, dt.getMonthValue()));
        return String.format("%02d:%02d, %d %s, %d", dt.getHour(), dt.getMinute(), dt.getDayOfMonth(), EN_SHORT_MONTHS[m - 1], dt.getYear());
    }

    public static String formatShortDate(long epochSeconds) {
        LocalDateTime dt = fromEpochSeconds(epochSeconds);
        int m = Math.max(1, Math.min(12, dt.getMonthValue()));
        return dt.getDayOfMonth() + " " + EN_SHORT_MONTHS[m - 1] + " " + dt.getYear();
    }

    public static String formatFullDate(long epochSeconds) {
        LocalDateTime dt = fromEpochSeconds(epochSeconds);
        int m = Math.max(1, Math.min(12, dt.getMonthValue()));
        return dt.getDayOfMonth() + " " + EN_FULL_MONTHS[m - 1] + " " + dt.getYear();
    }

    public static String formatIsoDate(long epochSeconds) {
        LocalDate d = fromEpochSeconds(epochSeconds).toLocalDate();
        return String.format("%04d-%02d-%02d", d.getYear(), d.getMonthValue(), d.getDayOfMonth());
    }

    public static String formatAge(long startEpochSeconds, long nowEpochSeconds) {
        long diffDays = Math.max(0L, (nowEpochSeconds - startEpochSeconds) / 86_400L);
        long years = diffDays / 365L;
        long rem = diffDays % 365L;
        long months = rem / 30L;
        long days = rem % 30L;
        if (years > 0) {
            return years + "y " + months + "m " + days + "d";
        }
        if (months > 0) {
            return months + "m " + days + "d";
        }
        return days + "d";
    }

    public CompoundTag save() {
        prepareForSave();
        CompoundTag tag = new CompoundTag();
        tag.putUUID("CalendarId", calendarId);
        tag.putBoolean("Initialized", initialized);
        tag.putLong("InitialEpochSec", initialEpochSeconds);
        tag.putLong("HistoricalEpochSec", historicalEpochSeconds);
        tag.putLong("SubSecondNanos", subSecondNanos);
        tag.putLong("FracBpsRemainder", fracBpsRemainder);
        tag.putInt("Speed", speed);
        tag.putBoolean("Paused", paused);
        tag.putLong("LastSavedWallMs", lastSavedWallMs);
        tag.putInt("ConfigVersion", configVersion);
        ListTag audits = new ListTag();
        for (AdminAuditEntry entry : auditLog) {
            audits.add(entry.save());
        }
        tag.put("AuditLog", audits);
        return tag;
    }

    public void load(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return;
        if (tag.hasUUID("CalendarId")) this.calendarId = tag.getUUID("CalendarId");
        this.initialized = tag.getBoolean("Initialized");
        if (tag.contains("InitialEpochSec", Tag.TAG_LONG)) {
            this.initialEpochSeconds = tag.getLong("InitialEpochSec");
        }
        if (tag.contains("HistoricalEpochSec", Tag.TAG_LONG)) {
            this.historicalEpochSeconds = tag.getLong("HistoricalEpochSec");
        }
        this.subSecondNanos = Math.max(0L, Math.min(NANOS_PER_SECOND - 1L, tag.getLong("SubSecondNanos")));
        this.fracBpsRemainder = Math.max(0L, Math.min(BPS_DENOMINATOR - 1L, tag.getLong("FracBpsRemainder")));
        this.speed = Math.max(1, Math.min(5, tag.contains("Speed", Tag.TAG_INT) ? tag.getInt("Speed") : 3));
        this.paused = tag.getBoolean("Paused");
        this.lastSavedWallMs = tag.getLong("LastSavedWallMs");
        this.configVersion = tag.contains("ConfigVersion", Tag.TAG_INT) ? tag.getInt("ConfigVersion") : 1;
        this.lastMonotonicNanos = 0L;
        auditLog.clear();
        for (Tag raw : tag.getList("AuditLog", Tag.TAG_COMPOUND)) {
            auditLog.add(AdminAuditEntry.load((CompoundTag) raw));
        }
    }
}
