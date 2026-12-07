package dev.zeorez.historicalnations.chronicle;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/**
 * Persistent data models for the World Chronicle archive, entity historical metadata,
 * and incremental historical territorial map snapshots.
 */
public final class ChronicleModels {
    private ChronicleModels() {}

    public enum EventCategory {
        POLITICAL,
        WAR,
        DIPLOMACY,
        ELECTION,
        LEGISLATION,
        INDUSTRY,
        ADMIN;

        public static EventCategory parse(String raw) {
            if (raw == null || raw.isBlank()) return POLITICAL;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return POLITICAL;
            }
        }
    }

    public enum EventImportance {
        MINOR,
        NORMAL,
        MAJOR;

        public static EventImportance parse(String raw) {
            if (raw == null || raw.isBlank()) return NORMAL;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return NORMAL;
            }
        }
    }

    public enum EventVisibility {
        PUBLIC,
        NATION_ONLY,
        ADMIN_ONLY;

        public static EventVisibility parse(String raw) {
            if (raw == null || raw.isBlank()) return PUBLIC;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return PUBLIC;
            }
        }
    }

    public static final class HistoricalEvent {
        public final UUID id;
        public final EventCategory category;
        public final EventImportance importance;
        public final EventVisibility visibility;
        public final long historicalEpochSeconds;
        public final long realTimestampMs;
        public final String title;
        public final String description;
        public final UUID primaryNationId;
        public final String primaryNationName;
        public final List<UUID> secondaryNationIds;
        public final List<String> secondaryNationNames;
        public final List<UUID> townIds;
        public final List<String> townNames;
        public final List<UUID> actorIds;
        public final String actorNames;
        public final String locationLabel;
        public final String sourceSystem;
        public final String sourceOperationId;
        public final Map<String, String> metadata;

        public HistoricalEvent(
                UUID id,
                EventCategory category,
                EventImportance importance,
                EventVisibility visibility,
                long historicalEpochSeconds,
                long realTimestampMs,
                String title,
                String description,
                UUID primaryNationId,
                String primaryNationName,
                List<UUID> secondaryNationIds,
                List<String> secondaryNationNames,
                List<UUID> townIds,
                List<String> townNames,
                List<UUID> actorIds,
                String actorNames,
                String locationLabel,
                String sourceSystem,
                String sourceOperationId,
                Map<String, String> metadata
        ) {
            this.id = id == null ? UUID.randomUUID() : id;
            this.category = category == null ? EventCategory.POLITICAL : category;
            this.importance = importance == null ? EventImportance.NORMAL : importance;
            this.visibility = visibility == null ? EventVisibility.PUBLIC : visibility;
            this.historicalEpochSeconds = historicalEpochSeconds;
            this.realTimestampMs = realTimestampMs;
            this.title = title == null ? "" : title;
            this.description = description == null ? "" : description;
            this.primaryNationId = primaryNationId;
            this.primaryNationName = primaryNationName == null ? "" : primaryNationName;
            this.secondaryNationIds = secondaryNationIds == null ? List.of() : List.copyOf(secondaryNationIds);
            this.secondaryNationNames = secondaryNationNames == null ? List.of() : List.copyOf(secondaryNationNames);
            this.townIds = townIds == null ? List.of() : List.copyOf(townIds);
            this.townNames = townNames == null ? List.of() : List.copyOf(townNames);
            this.actorIds = actorIds == null ? List.of() : List.copyOf(actorIds);
            this.actorNames = actorNames == null ? "" : actorNames;
            this.locationLabel = locationLabel == null ? "" : locationLabel;
            this.sourceSystem = sourceSystem == null ? "hnc" : sourceSystem;
            this.sourceOperationId = sourceOperationId == null ? "" : sourceOperationId;
            this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }

        public int historicalYear() {
            return HistoricalCalendar.fromEpochSeconds(historicalEpochSeconds).getYear();
        }

        public boolean involvesNation(UUID nationId) {
            if (nationId == null) return false;
            return nationId.equals(primaryNationId) || secondaryNationIds.contains(nationId);
        }

        public boolean involvesTown(UUID townId) {
            return townId != null && townIds.contains(townId);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putString("Category", category.name());
            t.putString("Importance", importance.name());
            t.putString("Visibility", visibility.name());
            t.putLong("HistSec", historicalEpochSeconds);
            t.putLong("RealMs", realTimestampMs);
            t.putString("Title", title);
            t.putString("Desc", description);
            if (primaryNationId != null) t.putUUID("PrimNation", primaryNationId);
            if (!primaryNationName.isEmpty()) t.putString("PrimNationName", primaryNationName);
            writeUuidList(t, "SecNations", secondaryNationIds);
            writeStringList(t, "SecNationNames", secondaryNationNames);
            writeUuidList(t, "Towns", townIds);
            writeStringList(t, "TownNames", townNames);
            writeUuidList(t, "Actors", actorIds);
            if (!actorNames.isEmpty()) t.putString("ActorNames", actorNames);
            if (!locationLabel.isEmpty()) t.putString("Loc", locationLabel);
            t.putString("Source", sourceSystem);
            if (!sourceOperationId.isEmpty()) t.putString("OpId", sourceOperationId);
            if (!metadata.isEmpty()) {
                CompoundTag meta = new CompoundTag();
                metadata.forEach(meta::putString);
                t.put("Meta", meta);
            }
            return t;
        }

        public static HistoricalEvent load(CompoundTag t) {
            Map<String, String> meta = new LinkedHashMap<>();
            if (t.contains("Meta", Tag.TAG_COMPOUND)) {
                CompoundTag m = t.getCompound("Meta");
                for (String k : m.getAllKeys()) {
                    meta.put(k, m.getString(k));
                }
            }
            return new HistoricalEvent(
                    t.hasUUID("Id") ? t.getUUID("Id") : UUID.randomUUID(),
                    EventCategory.parse(t.getString("Category")),
                    EventImportance.parse(t.getString("Importance")),
                    EventVisibility.parse(t.getString("Visibility")),
                    t.getLong("HistSec"),
                    t.getLong("RealMs"),
                    t.getString("Title"),
                    t.getString("Desc"),
                    t.hasUUID("PrimNation") ? t.getUUID("PrimNation") : null,
                    t.getString("PrimNationName"),
                    readUuidList(t, "SecNations"),
                    readStringList(t, "SecNationNames"),
                    readUuidList(t, "Towns"),
                    readStringList(t, "TownNames"),
                    readUuidList(t, "Actors"),
                    t.getString("ActorNames"),
                    t.getString("Loc"),
                    t.getString("Source"),
                    t.getString("OpId"),
                    meta
            );
        }
    }

    public record HistoricalRecordLine(long historicalEpochSeconds, String summary) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("HistSec", historicalEpochSeconds);
            t.putString("Text", summary == null ? "" : summary);
            return t;
        }

        public static HistoricalRecordLine load(CompoundTag t) {
            return new HistoricalRecordLine(t.getLong("HistSec"), t.getString("Text"));
        }
    }

    public static final class EntityHistoryMeta {
        public final UUID id;
        public final boolean nation;
        public String currentName;
        public long foundedEpochSeconds;
        public boolean preCalendarLegacy;
        public boolean dissolved;
        public long dissolvedEpochSeconds;
        public int lastColorRgb;
        public final List<HistoricalRecordLine> nameHistory = new ArrayList<>();
        public final List<HistoricalRecordLine> leadershipHistory = new ArrayList<>();

        public EntityHistoryMeta(UUID id, boolean nation, String currentName, long foundedEpochSeconds, boolean preCalendarLegacy) {
            this.id = id;
            this.nation = nation;
            this.currentName = currentName == null ? "" : currentName;
            this.foundedEpochSeconds = foundedEpochSeconds;
            this.preCalendarLegacy = preCalendarLegacy;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putBoolean("Nation", nation);
            t.putString("Name", currentName);
            t.putLong("FoundedSec", foundedEpochSeconds);
            t.putBoolean("Legacy", preCalendarLegacy);
            t.putBoolean("Dissolved", dissolved);
            if (dissolved) t.putLong("DissolvedSec", dissolvedEpochSeconds);
            if (nation) t.putInt("Color", lastColorRgb);
            ListTag names = new ListTag();
            for (HistoricalRecordLine l : nameHistory) names.add(l.save());
            t.put("NameHist", names);
            ListTag leaders = new ListTag();
            for (HistoricalRecordLine l : leadershipHistory) leaders.add(l.save());
            t.put("LeadHist", leaders);
            return t;
        }

        public static EntityHistoryMeta load(CompoundTag t) {
            EntityHistoryMeta m = new EntityHistoryMeta(
                    t.getUUID("Id"),
                    t.getBoolean("Nation"),
                    t.getString("Name"),
                    t.getLong("FoundedSec"),
                    t.getBoolean("Legacy")
            );
            m.dissolved = t.getBoolean("Dissolved");
            m.dissolvedEpochSeconds = t.getLong("DissolvedSec");
            m.lastColorRgb = t.getInt("Color");
            for (Tag raw : t.getList("NameHist", Tag.TAG_COMPOUND)) {
                m.nameHistory.add(HistoricalRecordLine.load((CompoundTag) raw));
            }
            for (Tag raw : t.getList("LeadHist", Tag.TAG_COMPOUND)) {
                m.leadershipHistory.add(HistoricalRecordLine.load((CompoundTag) raw));
            }
            return m;
        }
    }

    public enum ChangeKind {
        CLAIM_ADD,
        CLAIM_REMOVE,
        CLAIM_ANNEX,
        TOWN_FOUND,
        TOWN_DISBAND,
        TOWN_JOIN_NATION,
        TOWN_LEAVE_NATION,
        NATION_FOUND,
        NATION_DISBAND,
        NATION_RENAME,
        NATION_COLOR,
        NATION_CAPITAL,
        OCCUPATION_START,
        OCCUPATION_END;

        public static ChangeKind parse(String raw) {
            try {
                return valueOf(raw);
            } catch (Exception ignored) {
                return CLAIM_ADD;
            }
        }
    }

    public record ChunkKey(String dimension, int x, int z) {
        public long packedXZ() {
            return (((long) x) << 32) | (z & 0xFFFFFFFFL);
        }

        public static ChunkKey fromPacked(String dim, long packed) {
            return new ChunkKey(dim, (int) (packed >> 32), (int) packed);
        }
    }

    public static final class TerritorialChange {
        public final long sequenceId;
        public final long historicalEpochSeconds;
        public final ChangeKind kind;
        public final String dimension;
        public final int chunkX;
        public final int chunkZ;
        public final UUID townId;
        public final String townName;
        public final UUID nationId;
        public final String nationName;
        public final int colorRgb;
        public final UUID occupierNationId;

        public TerritorialChange(
                long sequenceId,
                long historicalEpochSeconds,
                ChangeKind kind,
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
            this.sequenceId = sequenceId;
            this.historicalEpochSeconds = historicalEpochSeconds;
            this.kind = kind;
            this.dimension = dimension == null ? "minecraft:overworld" : dimension;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.townId = townId;
            this.townName = townName == null ? "" : townName;
            this.nationId = nationId;
            this.nationName = nationName == null ? "" : nationName;
            this.colorRgb = colorRgb & 0xFFFFFF;
            this.occupierNationId = occupierNationId;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Seq", sequenceId);
            t.putLong("HistSec", historicalEpochSeconds);
            t.putString("Kind", kind.name());
            if (!"minecraft:overworld".equals(dimension)) t.putString("Dim", dimension);
            if (chunkX != 0 || chunkZ != 0) {
                t.putInt("X", chunkX);
                t.putInt("Z", chunkZ);
            }
            if (townId != null) t.putUUID("Town", townId);
            if (!townName.isEmpty()) t.putString("TownName", townName);
            if (nationId != null) t.putUUID("Nation", nationId);
            if (!nationName.isEmpty()) t.putString("NationName", nationName);
            if (colorRgb != 0) t.putInt("Color", colorRgb);
            if (occupierNationId != null) t.putUUID("Occ", occupierNationId);
            return t;
        }

        public static TerritorialChange load(CompoundTag t) {
            return new TerritorialChange(
                    t.getLong("Seq"),
                    t.getLong("HistSec"),
                    ChangeKind.parse(t.getString("Kind")),
                    t.contains("Dim", Tag.TAG_STRING) ? t.getString("Dim") : "minecraft:overworld",
                    t.getInt("X"),
                    t.getInt("Z"),
                    t.hasUUID("Town") ? t.getUUID("Town") : null,
                    t.getString("TownName"),
                    t.hasUUID("Nation") ? t.getUUID("Nation") : null,
                    t.getString("NationName"),
                    t.getInt("Color"),
                    t.hasUUID("Occ") ? t.getUUID("Occ") : null
            );
        }
    }

    public static final class HistoricalTownState {
        public final UUID id;
        public String name;
        public UUID nationId;

        public HistoricalTownState(UUID id, String name, UUID nationId) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.nationId = nationId;
        }

        public HistoricalTownState copy() {
            return new HistoricalTownState(id, name, nationId);
        }
    }

    public static final class HistoricalNationState {
        public final UUID id;
        public String name;
        public int colorRgb;
        public UUID capitalTownId;

        public HistoricalNationState(UUID id, String name, int colorRgb, UUID capitalTownId) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.colorRgb = colorRgb & 0xFFFFFF;
            this.capitalTownId = capitalTownId;
        }

        public HistoricalNationState copy() {
            return new HistoricalNationState(id, name, colorRgb, capitalTownId);
        }
    }

    /** Compact, read-only political map snapshot (used for baseline, periodic checkpoints, and query results). */
    public static final class MapStateSnapshot {
        public long historicalEpochSeconds;
        public long upToSequenceId;
        public final Map<UUID, HistoricalTownState> towns = new LinkedHashMap<>();
        public final Map<UUID, HistoricalNationState> nations = new LinkedHashMap<>();
        public final Map<ChunkKey, UUID> claims = new LinkedHashMap<>();
        public final Map<ChunkKey, UUID> occupations = new LinkedHashMap<>();

        public MapStateSnapshot(long historicalEpochSeconds, long upToSequenceId) {
            this.historicalEpochSeconds = historicalEpochSeconds;
            this.upToSequenceId = upToSequenceId;
        }

        public MapStateSnapshot copy() {
            MapStateSnapshot out = new MapStateSnapshot(historicalEpochSeconds, upToSequenceId);
            towns.forEach((id, st) -> out.towns.put(id, st.copy()));
            nations.forEach((id, st) -> out.nations.put(id, st.copy()));
            out.claims.putAll(claims);
            out.occupations.putAll(occupations);
            return out;
        }

        public void apply(TerritorialChange c) {
            if (c.sequenceId <= upToSequenceId) return;
            upToSequenceId = c.sequenceId;
            historicalEpochSeconds = Math.max(historicalEpochSeconds, c.historicalEpochSeconds);
            ChunkKey key = new ChunkKey(c.dimension, c.chunkX, c.chunkZ);
            switch (c.kind) {
                case TOWN_FOUND -> {
                    if (c.townId != null) {
                        towns.put(c.townId, new HistoricalTownState(c.townId, c.townName, c.nationId));
                    }
                }
                case TOWN_DISBAND -> {
                    if (c.townId != null) {
                        towns.remove(c.townId);
                        claims.values().removeIf(c.townId::equals);
                    }
                }
                case TOWN_JOIN_NATION -> {
                    if (c.townId != null) {
                        HistoricalTownState st = towns.get(c.townId);
                        if (st != null) st.nationId = c.nationId;
                    }
                }
                case TOWN_LEAVE_NATION -> {
                    if (c.townId != null) {
                        HistoricalTownState st = towns.get(c.townId);
                        if (st != null) st.nationId = null;
                    }
                }
                case NATION_FOUND -> {
                    if (c.nationId != null) {
                        nations.put(c.nationId, new HistoricalNationState(c.nationId, c.nationName, c.colorRgb, c.townId));
                        if (c.townId != null && towns.containsKey(c.townId)) {
                            towns.get(c.townId).nationId = c.nationId;
                        }
                    }
                }
                case NATION_DISBAND -> {
                    if (c.nationId != null) {
                        nations.remove(c.nationId);
                        for (HistoricalTownState st : towns.values()) {
                            if (c.nationId.equals(st.nationId)) st.nationId = null;
                        }
                        occupations.values().removeIf(c.nationId::equals);
                    }
                }
                case NATION_RENAME -> {
                    if (c.nationId != null && nations.containsKey(c.nationId)) {
                        nations.get(c.nationId).name = c.nationName;
                    }
                }
                case NATION_COLOR -> {
                    if (c.nationId != null && nations.containsKey(c.nationId)) {
                        nations.get(c.nationId).colorRgb = c.colorRgb;
                    }
                }
                case NATION_CAPITAL -> {
                    if (c.nationId != null && nations.containsKey(c.nationId)) {
                        nations.get(c.nationId).capitalTownId = c.townId;
                    }
                }
                case CLAIM_ADD, CLAIM_ANNEX -> {
                    if (c.townId != null) {
                        claims.put(key, c.townId);
                        if (c.kind == ChangeKind.CLAIM_ANNEX) {
                            occupations.remove(key);
                        }
                    }
                }
                case CLAIM_REMOVE -> {
                    claims.remove(key);
                    occupations.remove(key);
                }
                case OCCUPATION_START -> {
                    if (c.occupierNationId != null) {
                        occupations.put(key, c.occupierNationId);
                    }
                }
                case OCCUPATION_END -> occupations.remove(key);
            }
        }

        /** Compact palette-indexed NBT serialization. */
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("HistSec", historicalEpochSeconds);
            t.putLong("Seq", upToSequenceId);

            ListTag nationList = new ListTag();
            Map<UUID, Integer> nationIdx = new HashMap<>();
            int ni = 0;
            for (HistoricalNationState n : nations.values()) {
                nationIdx.put(n.id, ni++);
                CompoundTag row = new CompoundTag();
                row.putUUID("Id", n.id);
                row.putString("Name", n.name);
                row.putInt("Color", n.colorRgb);
                if (n.capitalTownId != null) row.putUUID("Cap", n.capitalTownId);
                nationList.add(row);
            }
            t.put("Nations", nationList);

            ListTag townList = new ListTag();
            Map<UUID, Integer> townIdx = new HashMap<>();
            int ti = 0;
            for (HistoricalTownState ts : towns.values()) {
                townIdx.put(ts.id, ti++);
                CompoundTag row = new CompoundTag();
                row.putUUID("Id", ts.id);
                row.putString("Name", ts.name);
                if (ts.nationId != null) row.putUUID("Nation", ts.nationId);
                townList.add(row);
            }
            t.put("Towns", townList);

            List<String> dims = new ArrayList<>();
            Map<String, Integer> dimIdx = new HashMap<>();
            long[] claimPos = new long[claims.size()];
            int[] claimTown = new int[claims.size()];
            int[] claimDim = new int[claims.size()];
            int ci = 0;
            for (var e : claims.entrySet()) {
                Integer tid = townIdx.get(e.getValue());
                if (tid == null) continue;
                int di = dimIdx.computeIfAbsent(e.getKey().dimension(), d -> {
                    dims.add(d);
                    return dims.size() - 1;
                });
                claimPos[ci] = e.getKey().packedXZ();
                claimTown[ci] = tid;
                claimDim[ci] = di;
                ci++;
            }
            if (ci < claimPos.length) {
                claimPos = Arrays.copyOf(claimPos, ci);
                claimTown = Arrays.copyOf(claimTown, ci);
                claimDim = Arrays.copyOf(claimDim, ci);
            }

            long[] occPos = new long[occupations.size()];
            int[] occNat = new int[occupations.size()];
            int[] occDim = new int[occupations.size()];
            int oi = 0;
            for (var e : occupations.entrySet()) {
                Integer nid = nationIdx.get(e.getValue());
                if (nid == null) continue;
                int di = dimIdx.computeIfAbsent(e.getKey().dimension(), d -> {
                    dims.add(d);
                    return dims.size() - 1;
                });
                occPos[oi] = e.getKey().packedXZ();
                occNat[oi] = nid;
                occDim[oi] = di;
                oi++;
            }
            if (oi < occPos.length) {
                occPos = Arrays.copyOf(occPos, oi);
                occNat = Arrays.copyOf(occNat, oi);
                occDim = Arrays.copyOf(occDim, oi);
            }

            writeStringList(t, "Dims", dims);
            t.putLongArray("ClaimPos", claimPos);
            t.putIntArray("ClaimTown", claimTown);
            t.putIntArray("ClaimDim", claimDim);
            if (oi > 0) {
                t.putLongArray("OccPos", occPos);
                t.putIntArray("OccNat", occNat);
                t.putIntArray("OccDim", occDim);
            }
            return t;
        }

        public static MapStateSnapshot load(CompoundTag t) {
            MapStateSnapshot snap = new MapStateSnapshot(t.getLong("HistSec"), t.getLong("Seq"));
            List<UUID> nationIds = new ArrayList<>();
            for (Tag raw : t.getList("Nations", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) raw;
                UUID id = row.getUUID("Id");
                nationIds.add(id);
                snap.nations.put(id, new HistoricalNationState(
                        id,
                        row.getString("Name"),
                        row.getInt("Color"),
                        row.hasUUID("Cap") ? row.getUUID("Cap") : null
                ));
            }
            List<UUID> townIds = new ArrayList<>();
            for (Tag raw : t.getList("Towns", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) raw;
                UUID id = row.getUUID("Id");
                townIds.add(id);
                snap.towns.put(id, new HistoricalTownState(
                        id,
                        row.getString("Name"),
                        row.hasUUID("Nation") ? row.getUUID("Nation") : null
                ));
            }
            List<String> dims = readStringList(t, "Dims");
            long[] claimPos = t.getLongArray("ClaimPos");
            int[] claimTown = t.getIntArray("ClaimTown");
            int[] claimDim = t.getIntArray("ClaimDim");
            int cn = Math.min(claimPos.length, Math.min(claimTown.length, claimDim.length));
            for (int i = 0; i < cn; i++) {
                int ti = claimTown[i];
                int di = claimDim[i];
                if (ti >= 0 && ti < townIds.size() && di >= 0 && di < dims.size()) {
                    snap.claims.put(ChunkKey.fromPacked(dims.get(di), claimPos[i]), townIds.get(ti));
                }
            }
            long[] occPos = t.getLongArray("OccPos");
            int[] occNat = t.getIntArray("OccNat");
            int[] occDim = t.getIntArray("OccDim");
            int on = Math.min(occPos.length, Math.min(occNat.length, occDim.length));
            for (int i = 0; i < on; i++) {
                int ni = occNat[i];
                int di = occDim[i];
                if (ni >= 0 && ni < nationIds.size() && di >= 0 && di < dims.size()) {
                    snap.occupations.put(ChunkKey.fromPacked(dims.get(di), occPos[i]), nationIds.get(ni));
                }
            }
            return snap;
        }
    }

    private static void writeUuidList(CompoundTag parent, String key, List<UUID> list) {
        if (list == null || list.isEmpty()) return;
        ListTag out = new ListTag();
        for (UUID id : list) {
            if (id != null) out.add(StringTag.valueOf(id.toString()));
        }
        parent.put(key, out);
    }

    private static List<UUID> readUuidList(CompoundTag parent, String key) {
        List<UUID> out = new ArrayList<>();
        for (Tag raw : parent.getList(key, Tag.TAG_STRING)) {
            try {
                out.add(UUID.fromString(raw.getAsString()));
            } catch (IllegalArgumentException ignored) {}
        }
        return out;
    }

    private static void writeStringList(CompoundTag parent, String key, List<String> list) {
        if (list == null || list.isEmpty()) return;
        ListTag out = new ListTag();
        for (String s : list) {
            out.add(StringTag.valueOf(s == null ? "" : s));
        }
        parent.put(key, out);
    }

    private static List<String> readStringList(CompoundTag parent, String key) {
        List<String> out = new ArrayList<>();
        for (Tag raw : parent.getList(key, Tag.TAG_STRING)) {
            out.add(raw.getAsString());
        }
        return out;
    }
}
