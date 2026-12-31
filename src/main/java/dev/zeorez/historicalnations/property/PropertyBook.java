package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.ParcelView.Box;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.integration.TownTerritories;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import java.util.*;

public final class PropertyBook {
    static final class Plot {
        final Parcel land;
        final List<Parcel> quarters = new ArrayList<>();
        CompoundTag unreadable;
        Plot(Parcel land) { this.land = land; }
        Parcel quarter(BlockPos pos) {
            for (var parcel : quarters)
                for (var box : parcel.boxes) if (box.contains(pos)) return parcel;
            return null;
        }
        boolean intersects(Box box, Parcel except) {
            return quarters.stream().filter(p -> p != except).flatMap(p -> p.boxes.stream()).anyMatch(box::intersects);
        }
    }
    record GroupKey(UUID town, String name) {}
    final Map<GroupKey, Map<String,Boolean>> groups = new HashMap<>();
    final Map<Location, Plot> plots = new HashMap<>();
    private final WorldRegistry registry;
    public PropertyBook(WorldRegistry registry) { this.registry = registry; }

    public void add(Location loc) {
        plots.computeIfAbsent(loc, key -> new Plot(new Parcel(UUID.randomUUID(),
                "Plot " + key.x() + ", " + key.z(), Parcel.Kind.RESIDENTIAL)));
    }
    public void remove(Location loc) {
        Plot removed = plots.remove(loc);
        dev.zeorez.historicalnations.industry.IndustryBridge.onChunkPropertyRemoved(registry, loc);
        dev.zeorez.historicalnations.agriculture.AgricultureBridge.onChunkPropertyRemoved(registry, loc);
        PropertyBridge.onChunkPropertyRemoved(registry, loc, removed);
    }

    /** Verifies whether a chunk's plot/quarter records are healthy and safe to annex to another town. */
    public boolean canTransferPlot(Location loc) {
        Plot plot = plots.get(loc);
        return plot == null || plot.unreadable == null;
    }

    /** Counts commercial SHOP plots and SHOP quarters inside a town for public market telemetry. */
    public int countShoppingDistricts(UUID townId) {
        int total = 0;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            if (plot.land.kind == Parcel.Kind.SHOP) total++;
            for (Parcel q : plot.quarters) {
                if (q.kind == Parcel.Kind.SHOP) total++;
            }
        }
        return total;
    }

    /** Counts INDUSTRIAL chunk plots inside a town. */
    public int countIndustrialPlots(UUID townId) {
        int total = 0;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            if (plot.land.kind == Parcel.Kind.INDUSTRIAL) total++;
        }
        return total;
    }

    /** Counts 3D INDUSTRIAL quarters inside a town. */
    public int countIndustrialQuarters(UUID townId) {
        int total = 0;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            for (Parcel q : plot.quarters) {
                if (q.kind == Parcel.Kind.INDUSTRIAL) total++;
            }
        }
        return total;
    }

    /** Counts chunk-level FARM plots inside a town. */
    public int countFarmPlots(UUID townId) {
        int total = 0;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            if (plot.land.kind == Parcel.Kind.FARM) total++;
        }
        return total;
    }

    /** Counts 3D FARM quarters inside a town. */
    public int countFarmQuarters(UUID townId) {
        int total = 0;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            for (Parcel q : plot.quarters) {
                if (q.kind == Parcel.Kind.FARM) total++;
            }
        }
        return total;
    }

    /** Lists all valid FARM plots and FARM quarters inside a town. */
    public List<ParcelView> farmParcelsInTown(MinecraftServer server, UUID townId) {
        List<ParcelView> out = new ArrayList<>();
        TownTerritories territories = server != null ? new TownTerritories(server) : null;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            var link = territories != null ? territories.verified(loc) : registry.territory(loc);
            if (link == null || !townId.equals(link.town())) continue;
            if (plot.land.kind == Parcel.Kind.FARM) {
                out.add(plot.land.view(townId, loc, shared(townId, plot.land)));
            }
            for (Parcel q : plot.quarters) {
                if (q.kind == Parcel.Kind.FARM) {
                    out.add(q.view(townId, loc, shared(townId, q)));
                }
            }
        }
        return out;
    }

    /** Returns surface agricultural footprint in square blocks (256 for a full chunk plot, sum of XZ box footprints for 3D quarters). */
    public static int parcelAreaBlocks(ParcelView pv) {
        if (pv == null) return 0;
        if (!pv.isQuarter() || pv.boxes().isEmpty()) return 256;
        int area = 0;
        for (Box b : pv.boxes()) {
            area += (b.x2() - b.x1() + 1) * (b.z2() - b.z1() + 1);
        }
        return Math.max(1, area);
    }

    /** Returns packed chunk coordinates (ChunkPos.asLong) of INDUSTRIAL plots/quarters within viewport bounds. */
    public List<Long> industrialChunksInBounds(ResourceLocation dim, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int maxCount) {
        List<Long> out = new ArrayList<>();
        for (var entry : plots.entrySet()) {
            if (out.size() >= maxCount) break;
            Location loc = entry.getKey();
            if (!loc.dimension().equals(dim)) continue;
            if (loc.x() < minChunkX || loc.x() > maxChunkX || loc.z() < minChunkZ || loc.z() > maxChunkZ) continue;
            Plot plot = entry.getValue();
            if (plot == null || plot.unreadable != null) continue;
            boolean ind = plot.land.kind == Parcel.Kind.INDUSTRIAL;
            if (!ind) {
                for (Parcel q : plot.quarters) {
                    if (q.kind == Parcel.Kind.INDUSTRIAL) { ind = true; break; }
                }
            }
            if (ind) {
                out.add(net.minecraft.world.level.ChunkPos.asLong(loc.x(), loc.z()));
            }
        }
        return out;
    }

    /** Resolves an existing plot or quarter view by its persistent Parcel UUID. */
    public Optional<ParcelView> parcelById(MinecraftServer server, UUID parcelId) {
        if (parcelId == null) return Optional.empty();
        TownTerritories territories = server != null ? new TownTerritories(server) : null;
        for (Map.Entry<Location, Plot> entry : plots.entrySet()) {
            Location loc = entry.getKey();
            Plot plot = entry.getValue();
            if (plot == null || plot.unreadable != null) continue;
            var link = territories != null ? territories.verified(loc) : registry.territory(loc);
            if (link == null) continue;
            if (parcelId.equals(plot.land.id)) {
                return Optional.of(plot.land.view(link.town(), loc, shared(link.town(), plot.land)));
            }
            for (Parcel q : plot.quarters) {
                if (parcelId.equals(q.id)) {
                    return Optional.of(q.view(link.town(), loc, shared(link.town(), q)));
                }
            }
        }
        return Optional.empty();
    }

    /** Lists all valid plots belonging to a town. */
    public List<ParcelView> townPlots(MinecraftServer server, UUID townId) {
        List<ParcelView> out = new ArrayList<>();
        TownTerritories territories = server != null ? new TownTerritories(server) : null;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            var link = territories != null ? territories.verified(loc) : registry.territory(loc);
            if (link == null || !townId.equals(link.town())) continue;
            out.add(plot.land.view(townId, loc, shared(townId, plot.land)));
        }
        return out;
    }

    /** Lists all valid 3D quarters belonging to a town. */
    public List<ParcelView> townQuarters(MinecraftServer server, UUID townId) {
        List<ParcelView> out = new ArrayList<>();
        TownTerritories territories = server != null ? new TownTerritories(server) : null;
        for (Location loc : registry.territoryLocations(townId)) {
            Plot plot = plots.get(loc);
            if (plot == null || plot.unreadable != null) continue;
            var link = territories != null ? territories.verified(loc) : registry.territory(loc);
            if (link == null || !townId.equals(link.town())) continue;
            for (Parcel q : plot.quarters) {
                out.add(q.view(townId, loc, shared(townId, q)));
            }
        }
        return out;
    }

    /** Resolves the effective parcel at exact 3D position (quarter first, falling back to chunk plot). */
    public static Optional<ParcelView> effectiveParcel(MinecraftServer server, ResourceLocation dim, BlockPos pos) {
        Optional<ParcelView> q = lookup(server, dim, pos, true);
        return q.isPresent() ? q : lookup(server, dim, pos, false);
    }

    /** Copies any referenced plot-group rules from oldTown to newTown when a chunk is annexed via peace treaty. */
    public void copyReferencedPlotGroups(Location loc, UUID oldTown, UUID newTown) {
        if (oldTown == null || newTown == null || oldTown.equals(newTown)) return;
        Plot plot = plots.get(loc);
        if (plot == null || plot.unreadable != null) return;
        copyGroupIfPresent(oldTown, newTown, plot.land.group);
        for (Parcel q : plot.quarters) {
            copyGroupIfPresent(oldTown, newTown, q.group);
        }
    }

    private void copyGroupIfPresent(UUID oldTown, UUID newTown, String groupName) {
        if (groupName == null || groupName.isEmpty()) return;
        Map<String, Boolean> src = groups.get(new GroupKey(oldTown, groupName));
        if (src != null) {
            groups.computeIfAbsent(new GroupKey(newTown, groupName), k -> new HashMap<>(src));
        }
    }
    public void disband(UUID town) { groups.keySet().removeIf(g -> g.town.equals(town)); }
    public void depart(UUID player) {
        // Embassy ownership can be held in a different city.
        for (Plot plot : plots.values()) {
            revoke(plot.land, player);
            plot.quarters.forEach(p -> revoke(p, player));
        }
        dev.zeorez.historicalnations.industry.IndustryBridge.onPlayerDepartedProperty(registry, player);
        dev.zeorez.historicalnations.agriculture.AgricultureBridge.onPlayerDepartedProperty(registry, player);
        PropertyBridge.onPlayerDeparted(registry, player);
    }
    private void revoke(Parcel p, UUID player) {
        if (player.equals(p.owner)) p.assign(null);
        p.trusted.remove(player);
    }
    static Location location(ResourceLocation dim, BlockPos pos) {
        return new Location(dim, pos.getX() >> 4, pos.getZ() >> 4);
    }

    Map<String,Boolean> shared(UUID town, Parcel parcel) {
        return groups.getOrDefault(new GroupKey(town, parcel.group), Map.of());
    }

    public static Optional<ParcelView> lookup(MinecraftServer server, ResourceLocation dim, BlockPos pos, boolean quarter) {
        Location loc = location(dim, pos);
        var link = new TownTerritories(server).verified(loc);
        if (link == null) return Optional.empty();
        var book = WorldRegistry.get(server).properties;
        Plot plot = book.plots.get(loc);
        if (plot == null || plot.unreadable != null) return Optional.empty();
        Parcel parcel = quarter ? plot.quarter(pos) : plot.land;
        return Optional.ofNullable(parcel).map(p -> p.view(link.town(), loc, book.shared(link.town(), p)));
    }

    public void save(CompoundTag root) {
        var rows = new ListTag();
        plots.forEach((loc, plot) -> {
            if (plot.unreadable != null) {
                rows.add(plot.unreadable.copy());
                return;
            }
            var row = plot.land.save();
            row.putUUID("Town", registry.territory(loc).town());
            row.putString("Dimension", loc.dimension().toString());
            row.putInt("X", loc.x());
            row.putInt("Z", loc.z());
            var quarters = new ListTag();
            plot.quarters.forEach(p -> quarters.add(p.save()));
            row.put("Quarters", quarters);
            rows.add(row);
        });
        root.put("Plots", rows);
        var settings = new ListTag();
        groups.forEach((key, rules) -> {
            var row = new CompoundTag();
            row.putUUID("Town", key.town);
            row.putString("Name", key.name);
            var values = new CompoundTag();
            rules.forEach(values::putBoolean);
            row.put("Rules", values);
            settings.add(row);
        });
        root.put("PlotGroups", settings);
    }

    public void load(CompoundTag root) {
        registry.territoryLocations().forEach(this::add);
        for (Tag entry : root.getList("PlotGroups", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            if (!row.hasUUID("Town") || registry.getTownById(row.getUUID("Town")).isEmpty() || row.getString("Name").isBlank()) continue;
            var rules = new HashMap<String,Boolean>();
            var values = row.getCompound("Rules");
            values.getAllKeys().forEach(k -> rules.put(k, values.getBoolean(k)));
            groups.put(new GroupKey(row.getUUID("Town"), row.getString("Name")), rules);
        }
        Set<Location> loaded = new HashSet<>();
        Set<UUID> identities = new HashSet<>();
        for (Tag entry : root.getList("Plots", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            var dim = ResourceLocation.tryParse(row.getString("Dimension"));
            if (dim == null || !row.contains("X", Tag.TAG_INT) || !row.contains("Z", Tag.TAG_INT)) continue;
            Location loc = new Location(dim, row.getInt("X"), row.getInt("Z"));
            var link = registry.territory(loc);
            if (link == null || !row.hasUUID("Town") || !link.town().equals(row.getUUID("Town"))) continue;
            try {
                if (!loaded.add(loc) || row.getBoolean("ConflictingRows")) throw new IllegalArgumentException("Duplicate plot");
                Plot plot = new Plot(Parcel.read(row));
                if (!plot.land.boxes.isEmpty() || !identities.add(plot.land.id)) throw new IllegalArgumentException("Invalid plot");
                for (Tag child : row.getList("Quarters", Tag.TAG_COMPOUND)) {
                    Parcel q = Parcel.read((CompoundTag)child);
                    if (!identities.add(q.id) || q.boxes.isEmpty() || q.boxes.stream().anyMatch(b ->
                            !b.inChunk(loc.x(), loc.z()) || plot.intersects(b, null))) throw new IllegalArgumentException("Invalid quarter");
                    plot.quarters.add(q);
                }
                plots.put(loc, plot);
            } catch (RuntimeException invalid) {
                var locked = plots.get(loc);
                locked.unreadable = row.copy();
                locked.unreadable.putBoolean("ConflictingRows", true);
                com.mojang.logging.LogUtils.getLogger().error("Locked damaged municipal parcel at {}", loc, invalid);
            }
        }
    }
}
