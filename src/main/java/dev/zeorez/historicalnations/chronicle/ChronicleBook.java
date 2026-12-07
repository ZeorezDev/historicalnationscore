package dev.zeorez.historicalnations.chronicle;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/**
 * Persistent World Chronicle, Historical Calendar, Entity History Metadata,
 * and Incremental Historical Political Map Archive embedded in WorldRegistry.
 */
public final class ChronicleBook {
    private final WorldRegistry registry;
    private final HistoricalCalendar calendar = new HistoricalCalendar();
    private final List<ChronicleModels.HistoricalEvent> events = new ArrayList<>();
    private final Set<String> operationIds = new HashSet<>();
    private final Map<UUID, ChronicleModels.EntityHistoryMeta> townHistory = new LinkedHashMap<>();
    private final Map<UUID, ChronicleModels.EntityHistoryMeta> nationHistory = new LinkedHashMap<>();

    private boolean baselineCaptured = false;
    private long baselineEpochSeconds = 0L;
    private ChronicleModels.MapStateSnapshot initialBaseline = null;
    private final List<ChronicleModels.TerritorialChange> territorialChanges = new ArrayList<>();
    private final List<ChronicleModels.MapStateSnapshot> checkpoints = new ArrayList<>();
    private long nextChangeSequence = 1L;
    private long lastCheckpointEpochSeconds = 0L;

    private final Set<UUID> hiddenHudPlayers = new HashSet<>();

    public ChronicleBook(WorldRegistry registry) {
        this.registry = registry;
    }

    public HistoricalCalendar calendar() { return calendar; }
    public List<ChronicleModels.HistoricalEvent> events() { return Collections.unmodifiableList(events); }
    public boolean isBaselineCaptured() { return baselineCaptured; }
    public long baselineEpochSeconds() { return baselineEpochSeconds; }
    public List<ChronicleModels.TerritorialChange> territorialChanges() { return Collections.unmodifiableList(territorialChanges); }
    public List<ChronicleModels.MapStateSnapshot> checkpoints() { return Collections.unmodifiableList(checkpoints); }

    public boolean isHudHidden(UUID playerId) {
        return playerId != null && hiddenHudPlayers.contains(playerId);
    }

    public boolean toggleHudHidden(UUID playerId) {
        if (playerId == null) return false;
        boolean nowHidden;
        if (hiddenHudPlayers.contains(playerId)) {
            hiddenHudPlayers.remove(playerId);
            nowHidden = false;
        } else {
            hiddenHudPlayers.add(playerId);
            nowHidden = true;
        }
        registry.politicalDataChanged();
        return nowHidden;
    }

    public ChronicleModels.EntityHistoryMeta townMeta(UUID townId) {
        return townId == null ? null : townHistory.get(townId);
    }

    public ChronicleModels.EntityHistoryMeta nationMeta(UUID nationId) {
        return nationId == null ? null : nationHistory.get(nationId);
    }

    public Collection<ChronicleModels.EntityHistoryMeta> allTownHistories() {
        return Collections.unmodifiableCollection(townHistory.values());
    }

    public Collection<ChronicleModels.EntityHistoryMeta> allNationHistories() {
        return Collections.unmodifiableCollection(nationHistory.values());
    }

    public Optional<ChronicleModels.EntityHistoryMeta> findNationHistoryByName(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        String q = name.trim();
        for (var m : nationHistory.values()) {
            if (m.currentName.equalsIgnoreCase(q)) return Optional.of(m);
        }
        for (var m : nationHistory.values()) {
            if (m.currentName.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))) return Optional.of(m);
        }
        return Optional.empty();
    }

    public Optional<ChronicleModels.EntityHistoryMeta> findTownHistoryByName(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        String q = name.trim();
        for (var m : townHistory.values()) {
            if (m.currentName.equalsIgnoreCase(q)) return Optional.of(m);
        }
        for (var m : townHistory.values()) {
            if (m.currentName.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))) return Optional.of(m);
        }
        return Optional.empty();
    }

    /**
     * Captures the initial baseline political map and legacy entity metadata when a world
     * first initializes v13.1.0 (Phase 18 migration for existing worlds or fresh 1936 worlds).
     */
    public void captureInitialBaselineIfNeeded() {
        if (baselineCaptured) return;
        long nowSec = calendar.currentEpochSeconds();
        boolean hasExistingEntities = !registry.towns().isEmpty() || !registry.nations().isEmpty();

        for (Town t : registry.towns()) {
            townHistory.computeIfAbsent(t.id(), id -> {
                var meta = new ChronicleModels.EntityHistoryMeta(id, false, t.name(), nowSec, true);
                meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Mayor recorded at baseline"));
                return meta;
            });
        }
        for (Nation n : registry.nations()) {
            nationHistory.computeIfAbsent(n.id(), id -> {
                var meta = new ChronicleModels.EntityHistoryMeta(id, true, n.name(), nowSec, true);
                meta.lastColorRgb = registry.nationColor(n.id());
                registry.getTownById(n.capitalTown()).ifPresent(cap ->
                        meta.leadershipHistory.add(new ChronicleModels.HistoricalRecordLine(nowSec, "Capital: " + cap.name())));
                return meta;
            });
        }

        ChronicleModels.MapStateSnapshot snap = snapshotCurrentWorld(nowSec, 0L);
        this.initialBaseline = snap;
        this.baselineEpochSeconds = nowSec;
        this.lastCheckpointEpochSeconds = nowSec;
        this.baselineCaptured = true;

        String title = hasExistingEntities
                ? "Historical Chronicle Initialized"
                : "Dawn of 1936 — Historical Chronicle Opened";
        String desc = hasExistingEntities
                ? String.format("World chronicle baseline captured on %s with %d existing nations and %d towns.",
                HistoricalCalendar.formatFullDate(nowSec), registry.nations().size(), registry.towns().size())
                : String.format("The Historical Calendar begins on %s. All future political, diplomatic, military, legislative, and industrial history will be preserved here.",
                HistoricalCalendar.formatFullDate(nowSec));

        appendEvent(new ChronicleModels.HistoricalEvent(
                UUID.randomUUID(),
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                nowSec,
                System.currentTimeMillis(),
                title,
                desc,
                null,
                "",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "World Chronicle",
                "",
                "chronicle",
                "baseline:" + calendar.calendarId(),
                Map.of("nations", String.valueOf(registry.nations().size()),
                        "towns", String.valueOf(registry.towns().size()))
        ));
        registry.politicalDataChanged();
    }

    public ChronicleModels.MapStateSnapshot snapshotCurrentWorld(long epochSec, long seqId) {
        ChronicleModels.MapStateSnapshot snap = new ChronicleModels.MapStateSnapshot(epochSec, seqId);
        for (Nation n : registry.nations()) {
            snap.nations.put(n.id(), new ChronicleModels.HistoricalNationState(
                    n.id(), n.name(), registry.nationColor(n.id()), n.capitalTown()));
        }
        for (Town t : registry.towns()) {
            UUID nid = registry.getTownNation(t.id()).map(Nation::id).orElse(null);
            snap.towns.put(t.id(), new ChronicleModels.HistoricalTownState(t.id(), t.name(), nid));
        }
        for (Territory.Location loc : registry.territoryLocations()) {
            Territory terr = registry.territory(loc);
            if (terr == null) continue;
            ChronicleModels.ChunkKey key = new ChronicleModels.ChunkKey(loc.dimension().toString(), loc.x(), loc.z());
            snap.claims.put(key, terr.town());
            var occ = registry.wars.occupationAt(loc);
            if (occ != null && occ.occupyingNationId() != null) {
                snap.occupations.put(key, occ.occupyingNationId());
            }
        }
        return snap;
    }

    /** Appends an event idempotently (duplicate non-blank sourceOperationId is ignored). */
    public boolean appendEvent(ChronicleModels.HistoricalEvent event) {
        if (event == null) return false;
        if (event.sourceOperationId != null && !event.sourceOperationId.isBlank()) {
            if (!operationIds.add(event.sourceOperationId)) {
                return false;
            }
        }
        events.add(event);
        registry.politicalDataChanged();
        return true;
    }

    public ChronicleModels.EntityHistoryMeta ensureTownMeta(Town town, boolean preCalendarLegacy) {
        return townHistory.computeIfAbsent(town.id(), id -> {
            var meta = new ChronicleModels.EntityHistoryMeta(id, false, town.name(), calendar.currentEpochSeconds(), preCalendarLegacy);
            registry.politicalDataChanged();
            return meta;
        });
    }

    public ChronicleModels.EntityHistoryMeta ensureNationMeta(Nation nation, boolean preCalendarLegacy) {
        return nationHistory.computeIfAbsent(nation.id(), id -> {
            var meta = new ChronicleModels.EntityHistoryMeta(id, true, nation.name(), calendar.currentEpochSeconds(), preCalendarLegacy);
            meta.lastColorRgb = registry.nationColor(nation.id());
            registry.politicalDataChanged();
            return meta;
        });
    }

    public void recordTerritorialChange(
            ChronicleModels.ChangeKind kind,
            String dimension,
            int chunkX,
            int chunkZ,
            UUID townId,
            String townName,
            UUID nationId,
            String nationName,
            int colorRgb,
            UUID occupierNationId
    ) {
        if (!baselineCaptured) captureInitialBaselineIfNeeded();
        boolean enabled;
        try {
            enabled = TerritoryConfig.HIST_MAP_ENABLED.get() && TerritoryConfig.HIST_MAP_RECORD_CHANGES.get();
        } catch (IllegalStateException ignored) {
            enabled = true;
        }
        if (!enabled) return;

        long nowSec = calendar.currentEpochSeconds();
        long seq = nextChangeSequence++;
        territorialChanges.add(new ChronicleModels.TerritorialChange(
                seq, nowSec, kind, dimension, chunkX, chunkZ,
                townId, townName, nationId, nationName, colorRgb, occupierNationId
        ));
        maybeCreateCheckpoint(nowSec);
        registry.politicalDataChanged();
    }

    public void maybeCreateCheckpoint(long nowSec) {
        if (!baselineCaptured) return;
        int intervalDays;
        int maxCheckpoints;
        try {
            intervalDays = TerritoryConfig.HIST_MAP_CHECKPOINT_INTERVAL_DAYS.get();
            maxCheckpoints = TerritoryConfig.HIST_MAP_MAX_CHECKPOINTS.get();
        } catch (IllegalStateException ignored) {
            intervalDays = 30;
            maxCheckpoints = 500;
        }
        long intervalSec = Math.max(1L, intervalDays) * 86_400L;
        if (nowSec - lastCheckpointEpochSeconds < intervalSec) return;
        long currentSeq = nextChangeSequence - 1L;
        // Only checkpoint if changes occurred since last checkpoint
        long lastSeq = checkpoints.isEmpty() ? 0L : checkpoints.get(checkpoints.size() - 1).upToSequenceId;
        if (currentSeq <= lastSeq) {
            lastCheckpointEpochSeconds = nowSec;
            return;
        }
        ChronicleModels.MapStateSnapshot snap = snapshotCurrentWorld(nowSec, currentSeq);
        checkpoints.add(snap);
        lastCheckpointEpochSeconds = nowSec;
        while (checkpoints.size() > maxCheckpoints) {
            // Retain earliest checkpoints evenly by dropping oldest non-first checkpoint
            checkpoints.remove(0);
        }
        registry.politicalDataChanged();
    }

    /**
     * Reconstructs the read-only political map state at the exact requested historical epoch second.
     * Returns null if targetEpochSeconds is strictly earlier than the initialized historical baseline.
     */
    public ChronicleModels.MapStateSnapshot reconstructMapAt(long targetEpochSeconds) {
        if (!baselineCaptured || initialBaseline == null) return null;
        if (targetEpochSeconds < baselineEpochSeconds) return null;

        ChronicleModels.MapStateSnapshot base = initialBaseline;
        for (int i = checkpoints.size() - 1; i >= 0; i--) {
            ChronicleModels.MapStateSnapshot cp = checkpoints.get(i);
            if (cp.historicalEpochSeconds <= targetEpochSeconds) {
                base = cp;
                break;
            }
        }
        ChronicleModels.MapStateSnapshot working = base.copy();
        for (ChronicleModels.TerritorialChange change : territorialChanges) {
            if (change.sequenceId <= working.upToSequenceId) continue;
            if (change.historicalEpochSeconds > targetEpochSeconds) break;
            working.apply(change);
        }
        working.historicalEpochSeconds = targetEpochSeconds;
        return working;
    }

    /** Returns sorted distinct recorded milestone epoch-seconds (baseline + change dates + current). */
    public List<Long> recordedMapMilestones() {
        TreeSet<Long> days = new TreeSet<>();
        if (baselineCaptured) {
            days.add(baselineEpochSeconds);
        }
        for (ChronicleModels.TerritorialChange c : territorialChanges) {
            days.add(c.historicalEpochSeconds);
        }
        days.add(calendar.currentEpochSeconds());
        // Collapse to at most 1 entry per historical day to keep UI navigation clean, keeping latest sec of each day
        Map<Long, Long> byDay = new LinkedHashMap<>();
        for (Long sec : days) {
            long dayKey = Math.floorDiv(sec, 86_400L);
            byDay.put(dayKey, sec);
        }
        return new ArrayList<>(byDay.values());
    }

    public List<ChronicleModels.HistoricalEvent> queryEvents(
            ChronicleModels.EventCategory category,
            ChronicleModels.EventImportance minImportance,
            Integer yearFilter,
            UUID nationFilter,
            UUID townFilter,
            String searchText,
            boolean includeAdminOnly,
            UUID viewerNationId
    ) {
        String q = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        List<ChronicleModels.HistoricalEvent> out = new ArrayList<>();
        // Return newest first
        for (int i = events.size() - 1; i >= 0; i--) {
            ChronicleModels.HistoricalEvent ev = events.get(i);
            if (ev.visibility == ChronicleModels.EventVisibility.ADMIN_ONLY && !includeAdminOnly) continue;
            if (ev.visibility == ChronicleModels.EventVisibility.NATION_ONLY && !includeAdminOnly) {
                if (viewerNationId == null || !ev.involvesNation(viewerNationId)) continue;
            }
            if (category != null && ev.category != category) continue;
            if (minImportance != null && ev.importance.ordinal() < minImportance.ordinal()) continue;
            if (yearFilter != null && ev.historicalYear() != yearFilter) continue;
            if (nationFilter != null && !ev.involvesNation(nationFilter)) continue;
            if (townFilter != null && !ev.involvesTown(townFilter)) continue;
            if (!q.isEmpty()) {
                boolean matched = ev.title.toLowerCase(Locale.ROOT).contains(q)
                        || ev.description.toLowerCase(Locale.ROOT).contains(q)
                        || ev.primaryNationName.toLowerCase(Locale.ROOT).contains(q)
                        || ev.actorNames.toLowerCase(Locale.ROOT).contains(q)
                        || ev.townNames.stream().anyMatch(s -> s.toLowerCase(Locale.ROOT).contains(q))
                        || ev.secondaryNationNames.stream().anyMatch(s -> s.toLowerCase(Locale.ROOT).contains(q));
                if (!matched) continue;
            }
            out.add(ev);
        }
        return out;
    }

    public CompoundTag save(CompoundTag root) {
        CompoundTag tag = new CompoundTag();
        tag.put("Calendar", calendar.save());

        ListTag evList = new ListTag();
        for (ChronicleModels.HistoricalEvent ev : events) {
            evList.add(ev.save());
        }
        tag.put("Events", evList);

        ListTag townMetaList = new ListTag();
        for (ChronicleModels.EntityHistoryMeta m : townHistory.values()) {
            townMetaList.add(m.save());
        }
        tag.put("TownHistory", townMetaList);

        ListTag nationMetaList = new ListTag();
        for (ChronicleModels.EntityHistoryMeta m : nationHistory.values()) {
            nationMetaList.add(m.save());
        }
        tag.put("NationHistory", nationMetaList);

        tag.putBoolean("BaselineCaptured", baselineCaptured);
        tag.putLong("BaselineEpochSec", baselineEpochSeconds);
        tag.putLong("NextChangeSeq", nextChangeSequence);
        tag.putLong("LastCheckpointSec", lastCheckpointEpochSeconds);
        if (initialBaseline != null) {
            tag.put("InitialBaseline", initialBaseline.save());
        }

        ListTag changeList = new ListTag();
        for (ChronicleModels.TerritorialChange c : territorialChanges) {
            changeList.add(c.save());
        }
        tag.put("TerritorialChanges", changeList);

        ListTag cpList = new ListTag();
        for (ChronicleModels.MapStateSnapshot cp : checkpoints) {
            cpList.add(cp.save());
        }
        tag.put("MapCheckpoints", cpList);

        ListTag hiddenList = new ListTag();
        for (UUID uid : hiddenHudPlayers) {
            hiddenList.add(StringTag.valueOf(uid.toString()));
        }
        tag.put("HiddenHudPlayers", hiddenList);

        root.put("HistoricalChronicle", tag);
        return root;
    }

    public void load(CompoundTag root) {
        if (root == null || !root.contains("HistoricalChronicle", Tag.TAG_COMPOUND)) return;
        CompoundTag tag = root.getCompound("HistoricalChronicle");
        if (tag.contains("Calendar", Tag.TAG_COMPOUND)) {
            calendar.load(tag.getCompound("Calendar"));
        }

        events.clear();
        operationIds.clear();
        for (Tag raw : tag.getList("Events", Tag.TAG_COMPOUND)) {
            ChronicleModels.HistoricalEvent ev = ChronicleModels.HistoricalEvent.load((CompoundTag) raw);
            events.add(ev);
            if (!ev.sourceOperationId.isBlank()) operationIds.add(ev.sourceOperationId);
        }

        townHistory.clear();
        for (Tag raw : tag.getList("TownHistory", Tag.TAG_COMPOUND)) {
            ChronicleModels.EntityHistoryMeta m = ChronicleModels.EntityHistoryMeta.load((CompoundTag) raw);
            townHistory.put(m.id, m);
        }

        nationHistory.clear();
        for (Tag raw : tag.getList("NationHistory", Tag.TAG_COMPOUND)) {
            ChronicleModels.EntityHistoryMeta m = ChronicleModels.EntityHistoryMeta.load((CompoundTag) raw);
            nationHistory.put(m.id, m);
        }

        baselineCaptured = tag.getBoolean("BaselineCaptured");
        baselineEpochSeconds = tag.getLong("BaselineEpochSec");
        nextChangeSequence = Math.max(1L, tag.getLong("NextChangeSeq"));
        lastCheckpointEpochSeconds = tag.getLong("LastCheckpointSec");
        if (tag.contains("InitialBaseline", Tag.TAG_COMPOUND)) {
            initialBaseline = ChronicleModels.MapStateSnapshot.load(tag.getCompound("InitialBaseline"));
        } else {
            initialBaseline = null;
        }

        territorialChanges.clear();
        for (Tag raw : tag.getList("TerritorialChanges", Tag.TAG_COMPOUND)) {
            territorialChanges.add(ChronicleModels.TerritorialChange.load((CompoundTag) raw));
        }

        checkpoints.clear();
        for (Tag raw : tag.getList("MapCheckpoints", Tag.TAG_COMPOUND)) {
            checkpoints.add(ChronicleModels.MapStateSnapshot.load((CompoundTag) raw));
        }

        hiddenHudPlayers.clear();
        for (Tag raw : tag.getList("HiddenHudPlayers", Tag.TAG_STRING)) {
            try {
                hiddenHudPlayers.add(UUID.fromString(raw.getAsString()));
            } catch (IllegalArgumentException ignored) {}
        }
    }
}
