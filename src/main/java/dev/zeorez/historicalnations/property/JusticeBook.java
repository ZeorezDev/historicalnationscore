package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.core.SpawnPoint;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import java.util.function.Predicate;

/** Saved town outlaws, prison sentences and the arrival point of each JAIL plot. Rules live in {@link Justice}. */
public final class JusticeBook {
    /** Longest gap credited between two updates when only online time is served. */
    private static final long ONLINE_STEP = 2000;

    public static final class Sentence {
        public final UUID town, by;
        public final String reason;
        Location cell;
        long remaining, seen;
        Sentence(UUID town, UUID by, String reason, Location cell, long remaining, long seen) {
            this.town = town;
            this.by = by;
            this.reason = reason;
            this.cell = cell;
            this.remaining = remaining;
            this.seen = seen;
        }
        public long remainingMillis() { return Math.max(0, remaining); }
    }

    private final WorldRegistry registry;
    final Map<UUID, Sentence> prisoners = new LinkedHashMap<>();
    /** Outlawed player to the towns that banned them, so the movement check is a single lookup. */
    final Map<UUID, Set<UUID>> outlaws = new HashMap<>();
    final Map<Location, SpawnPoint> cells = new LinkedHashMap<>();

    public JusticeBook(WorldRegistry registry) { this.registry = registry; }

    public Sentence sentence(UUID player) { return prisoners.get(player); }
    public boolean isOutlaw(UUID town, UUID player) { return outlaws.getOrDefault(player, Set.of()).contains(town); }
    public List<UUID> outlawsOf(UUID town) {
        return outlaws.entrySet().stream().filter(e -> e.getValue().contains(town)).map(Map.Entry::getKey).sorted().toList();
    }
    public List<UUID> prisonersOf(UUID town) {
        return prisoners.entrySet().stream().filter(e -> town == null || e.getValue().town.equals(town)).map(Map.Entry::getKey).toList();
    }

    boolean addOutlaw(UUID town, UUID player) { return outlaws.computeIfAbsent(player, k -> new HashSet<>()).add(town); }
    boolean removeOutlaw(UUID town, UUID player) {
        var towns = outlaws.get(player);
        if (towns == null || !towns.remove(town)) return false;
        if (towns.isEmpty()) outlaws.remove(player);
        return true;
    }
    /** Remaining prisoners are released by the next check, because their town no longer has a jail. */
    public void disband(UUID town) {
        outlaws.values().forEach(t -> t.remove(town));
        outlaws.values().removeIf(Set::isEmpty);
    }

    boolean isJail(Location loc) {
        var plot = registry.properties.plots.get(loc);
        return plot != null && plot.unreadable == null && plot.land.kind == Parcel.Kind.JAIL;
    }
    /** The arrival point of a jail, or null once the plot is no longer a jail of that town. */
    SpawnPoint cell(UUID town, Location loc) {
        var point = loc == null ? null : cells.get(loc);
        var link = point == null ? null : registry.territory(loc);
        return link != null && link.town().equals(town) && isJail(loc) ? point : null;
    }
    /** The town's least crowded jail. */
    Location pickJail(UUID town) {
        return cells.keySet().stream().filter(loc -> cell(town, loc) != null)
                .min(Comparator.comparingLong(loc -> prisoners.values().stream().filter(s -> loc.equals(s.cell)).count())).orElse(null);
    }
    void putCell(SpawnPoint point) {
        cells.keySet().removeIf(loc -> !isJail(loc));
        cells.put(point.chunkLocation(), point);
    }

    void elapse(long now, boolean offlineCounts, Predicate<UUID> online) {
        prisoners.forEach((player, s) -> {
            long passed = Math.max(0, now - s.seen);
            if (offlineCounts) s.remaining -= passed;
            else if (online.test(player)) s.remaining -= Math.min(passed, ONLINE_STEP);
            s.seen = now;
        });
    }

    public void save(CompoundTag root) {
        var tag = new CompoundTag();
        var jailed = new ListTag();
        prisoners.forEach((player, s) -> {
            var row = new CompoundTag();
            row.putUUID("Player", player);
            row.putUUID("Town", s.town);
            row.putUUID("By", s.by);
            row.putString("Reason", s.reason);
            row.putLong("Remaining", s.remaining);
            row.putLong("Seen", s.seen);
            if (s.cell != null) writeLocation(row, s.cell);
            jailed.add(row);
        });
        tag.put("Prisoners", jailed);
        var banned = new ListTag();
        outlaws.forEach((player, towns) -> towns.forEach(town -> {
            var row = new CompoundTag();
            row.putUUID("Player", player);
            row.putUUID("Town", town);
            banned.add(row);
        }));
        tag.put("Outlaws", banned);
        var points = new ListTag();
        cells.values().forEach(point -> points.add(point.save()));
        tag.put("Cells", points);
        root.put("Justice", tag);
    }

    public void load(CompoundTag root) {
        var tag = root.getCompound("Justice");
        for (Tag entry : tag.getList("Prisoners", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            if (!row.hasUUID("Player") || !row.hasUUID("Town") || !row.hasUUID("By")) continue;
            prisoners.put(row.getUUID("Player"), new Sentence(row.getUUID("Town"), row.getUUID("By"), row.getString("Reason"),
                    readLocation(row), row.getLong("Remaining"), row.getLong("Seen")));
        }
        for (Tag entry : tag.getList("Outlaws", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            if (row.hasUUID("Player") && row.hasUUID("Town") && registry.getTownById(row.getUUID("Town")).isPresent())
                addOutlaw(row.getUUID("Town"), row.getUUID("Player"));
        }
        for (Tag entry : tag.getList("Cells", Tag.TAG_COMPOUND)) {
            var point = SpawnPoint.load((CompoundTag) entry);
            if (point != null) cells.put(point.chunkLocation(), point);
        }
    }

    private static void writeLocation(CompoundTag row, Location loc) {
        row.putString("Dimension", loc.dimension().toString());
        row.putInt("X", loc.x());
        row.putInt("Z", loc.z());
    }
    private static Location readLocation(CompoundTag row) {
        var dim = ResourceLocation.tryParse(row.getString("Dimension"));
        return dim == null || !row.contains("X", Tag.TAG_INT) || !row.contains("Z", Tag.TAG_INT) ? null
                : new Location(dim, row.getInt("X"), row.getInt("Z"));
    }
}
