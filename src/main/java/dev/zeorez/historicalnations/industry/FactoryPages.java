package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateCompat;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Factory;
import dev.zeorez.historicalnations.industry.FactoryRegistry.FactoryStatus;
import dev.zeorez.historicalnations.industry.FactoryRegistry.MachineRecord;
import dev.zeorez.historicalnations.industry.FactoryRegistry.MachineState;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

public final class FactoryPages {
    private FactoryPages() {}

    static CompoundTag row(String label, String value) {
        var row = new CompoundTag();
        var cells = new ListTag();
        cells.add(StringTag.valueOf(label));
        cells.add(StringTag.valueOf(value));
        row.put("cells", cells);
        return row;
    }

    private static CompoundTag action(String label, String cmd, String prompt) {
        var r = row(label, ">");
        r.putString("civic", cmd);
        r.putString("prompt", prompt);
        return r;
    }

    public static boolean build(ServerPlayer p, PanelQuery q, CompoundTag out, ListTag rows) {
        if (!EnumSet.of(View.FACTORIES, View.FACTORY, View.INDUSTRY_ADMIN, View.TOWN_INDUSTRY, View.NATION_INDUSTRY).contains(q.view())) {
            return false;
        }
        if (!FactoryCommands.enabled() || (q.view() == View.INDUSTRY_ADMIN && !p.hasPermissions(3))) {
            return true;
        }
        var book = FactoryRegistry.get(p.server);
        var data = WorldRegistry.get(p.server);
        var all = new ArrayList<CompoundTag>();

        boolean isAdmin = p.hasPermissions(3);
        var viewerNation = data.getPlayerNation(p.getUUID()).orElse(null);

        if (q.view() == View.FACTORY) {
            var f = book.factories.get(q.target());
            if (f == null) return true;
            CreateCompat.refreshFactoryMachines(p.server, f);
            out.putString("title", f.name);
            out.putUUID("subject", f.town);

            var manageBtn = row("@industry_open_gui", ">");
            manageBtn.putUUID("openFactoryGui", f.id);
            all.add(manageBtn);

            all.add(row("@town", data.getTownById(f.town).map(t -> t.name()).orElse("—")));
            all.add(row("@nation", data.getTownNation(f.town).map(n -> n.name()).orElse("—")));
            all.add(row("@ownership", f.ownership.name()));
            all.add(row("@sector", f.sector.name()));
            all.add(row("@status", status(f)));
            if (!f.reviewReason.isEmpty()) all.add(row("@industry_review", f.reviewReason));

            boolean owner = f.controls(data, p.getUUID());
            var ownerNation = data.getTownNation(f.town).orElse(null);
            boolean enemyRestricted = !isAdmin && viewerNation != null && ownerNation != null
                    && TerritoryConfig.INDUSTRY_WAR_RESTRICT_ENEMY_INFO.get()
                    && data.wars.findOngoingWarBetween(viewerNation.id(), ownerNation.id(), false).isPresent();
            boolean canSeeDetails = !enemyRestricted && (isAdmin || owner || f.staff.containsKey(p.getUUID())
                    || TerritoryConfig.INDUSTRY_MAP_SHOW_PRIVATE_PRODUCTION_DETAILS.get());

            if (canSeeDetails) {
                double[] stress = f.computeStressSummary();
                all.add(row("Factory ID", f.id.toString()));
                all.add(row("@industry_area", Integer.toString(f.land.size())));
                all.add(row("@industry_machines", Integer.toString(f.machines.size())));
                all.add(row("@industry_stress", String.format(Locale.ROOT, "%.0f / %.0f SU (%.0f RPM)", stress[1], stress[0], stress[2])));
                all.add(row("@industry_24h", Long.toString(f.recent(24))));
                all.add(row("@industry_7d", Long.toString(f.recent(168))));
                all.add(row("@industry_total", Long.toString(f.total())));
                f.staff.forEach((id, role) -> {
                    var r = row(p.server.getProfileCache().get(id).map(profile -> profile.getName()).orElse(id.toString()), role.name());
                    r.putUUID("head", id);
                    all.add(r);
                });
            }
            if (isAdmin) {
                all.add(action("@status", "hnc admin industry " + (f.suspended ? "resume " : "suspend ") + f.id, ""));
                all.add(action("@industry_repair", "hnc admin industry repair " + f.id, ""));
            }
        } else if (q.view() == View.TOWN_INDUSTRY) {
            UUID townId = q.target() != null ? q.target() : data.getPlayerTown(p.getUUID()).map(t -> t.id()).orElse(null);
            if (townId == null) return true;
            out.putUUID("subject", townId);
            out.putBoolean("office", data.getPlayerTown(p.getUUID()).map(t -> t.id().equals(townId)).orElse(false));
            out.putString("title", data.getTownById(townId).map(t -> t.name() + " — ").orElse("") + "INDUSTRY");

            var ownerNation = data.getTownNation(townId).orElse(null);
            boolean enemyRestricted = !isAdmin && viewerNation != null && ownerNation != null
                    && TerritoryConfig.INDUSTRY_WAR_RESTRICT_ENEMY_INFO.get()
                    && data.wars.findOngoingWarBetween(viewerNation.id(), ownerNation.id(), false).isPresent();

            IndustryStats.TownSummary s = IndustryStats.town(data, townId);
            all.add(row("@factories", s.registeredFactories() + " (Active: " + s.activeFactories() + ", Idle: " + s.idleFactories() + ", Susp: " + s.suspendedFactories() + ")"));
            all.add(row("@industry_plots", s.industrialPlots() + " plots · " + s.industrialQuarters() + " quarters · " + s.usedFactoryParcels() + " linked"));
            if (!enemyRestricted) {
                all.add(row("@industry_workers", Integer.toString(s.uniqueWorkforce())));
                all.add(row("@industry_machines", s.registeredMachines() + " (" + s.operationalMachines() + " operational)"));
                all.add(row("@industry_24h", Long.toString(s.production24h())));
                all.add(row("@industry_7d", Long.toString(s.production7d())));
                all.add(row("@industry_power", Long.toString(s.industrialPower())));
                out.put("charts", buildChartsTag(s.daily7d(), s.sectorCounts(), Map.of(), s.machineCategories()));
            }

            final UUID fTown = townId;
            var factories = book.factories.values().stream()
                    .filter(f -> f.town.equals(fTown))
                    .sorted(Comparator.comparing((Factory f) -> f.recent(168)).reversed()
                            .thenComparing(f -> f.name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            for (var f : factories) {
                var r = row(f.name, f.sector.name() + " · " + f.computeStatus().name() + (enemyRestricted ? "" : " · 7d: " + f.recent(168)));
                r.putUUID("openFactoryGui", f.id);
                r.putUUID("id", f.id);
                r.putString("view", "FACTORY");
                all.add(r);
            }
        } else if (q.view() == View.NATION_INDUSTRY) {
            UUID nationId = q.target() != null ? q.target() : (viewerNation != null ? viewerNation.id() : null);
            if (nationId == null) return true;
            out.putUUID("subject", nationId);
            out.putBoolean("office", viewerNation != null && viewerNation.id().equals(nationId));
            out.putString("title", data.getNationById(nationId).map(n -> n.name() + " — ").orElse("") + "NATIONAL INDUSTRY");

            boolean enemyRestricted = !isAdmin && viewerNation != null
                    && TerritoryConfig.INDUSTRY_WAR_RESTRICT_ENEMY_INFO.get()
                    && data.wars.findOngoingWarBetween(viewerNation.id(), nationId, false).isPresent();

            IndustryStats.NationSummary s = IndustryStats.nation(data, nationId);
            all.add(row("@factories", s.registeredFactories() + " (" + s.activeFactories() + " active)"));
            all.add(row("@industry_plots", s.industrialTerritoryChunks() + " chunks · " + s.industrialQuarters() + " quarters"));
            if (!enemyRestricted) {
                all.add(row("@industry_workers", Integer.toString(s.uniqueWorkforce())));
                all.add(row("@industry_machines", s.registeredMachines() + " (" + s.operationalMachines() + " operational)"));
                all.add(row("@industry_24h", Long.toString(s.production24h())));
                all.add(row("@industry_7d", Long.toString(s.production7d())));
                all.add(row("@industry_power", Long.toString(s.industrialPower())));
                out.put("charts", buildChartsTag(s.daily7d(), s.sectorCounts(), s.productionByTown7d(), s.machineCategories()));
            }

            final UUID fNation = nationId;
            var factories = book.factories.values().stream()
                    .filter(f -> data.getTownNation(f.town).map(n -> n.id().equals(fNation)).orElse(false))
                    .sorted(Comparator.comparing((Factory f) -> f.recent(168)).reversed()
                            .thenComparing(f -> f.name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            for (var f : factories) {
                String tName = data.getTownById(f.town).map(t -> t.name()).orElse("—");
                var r = row(f.name, tName + " · " + f.sector.name() + " · " + f.computeStatus().name());
                r.putUUID("openFactoryGui", f.id);
                r.putUUID("id", f.id);
                r.putString("view", "FACTORY");
                all.add(r);
            }
        } else if (q.view() == View.INDUSTRY_ADMIN) {
            out.putString("title", "@industry_admin");
            int totalFactories = book.factories.size();
            long activeFactories = book.factories.values().stream().filter(f -> f.computeStatus() == FactoryStatus.ACTIVE).count();
            long suspendedFactories = book.factories.values().stream().filter(f -> f.suspended).count();
            int totalMachines = 0, deniedOrBlocked = 0, invalidLinks = 0;
            Map<String, Integer> chunkDensity = new HashMap<>();
            for (Factory f : book.factories.values()) {
                for (UUID pid : f.land.keySet()) {
                    var pv = data.properties.parcelById(p.server, pid);
                    if (pv.isEmpty() || !f.valid(data, pv.get())) invalidLinks++;
                }
                for (MachineRecord m : f.machines.values()) {
                    totalMachines++;
                    if (m.state == MachineState.BLOCKED || m.state == MachineState.PERMISSION_DENIED) deniedOrBlocked++;
                    String ck = m.dimension + ":" + (m.x >> 4) + "," + (m.z >> 4);
                    chunkDensity.merge(ck, 1, Integer::sum);
                }
            }
            long highDensityChunks = chunkDensity.values().stream()
                    .filter(c -> c >= Math.max(8, TerritoryConfig.INDUSTRY_PERF_MAX_MACHINES_PER_PLOT.get() / 2)).count();

            all.add(row("@factories", totalFactories + " (Active: " + activeFactories + ", Suspended: " + suspendedFactories + ")"));
            all.add(row("@industry_machines", totalMachines + " (Blocked/Denied: " + deniedOrBlocked + ")"));
            all.add(row("@industry_invalid_links", Integer.toString(invalidLinks)));
            all.add(row("@industry_dense_chunks", Long.toString(highDensityChunks)));
            all.add(action("@industry_rescan", "hnc admin industry rescan", ""));

            // Recent audit entries
            int auditStart = Math.max(0, book.adminAuditLog.size() - 5);
            for (int i = book.adminAuditLog.size() - 1; i >= auditStart; i--) {
                all.add(row("Audit", book.adminAuditLog.get(i)));
            }

            // Factories list with quick manage/inspect links
            var factories = book.factories.values().stream()
                    .sorted(Comparator.comparing(f -> f.name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            for (var f : factories) {
                var r = row(f.name, f.sector.name() + " · " + f.computeStatus().name() + " · M:" + f.machines.size());
                r.putUUID("openFactoryGui", f.id);
                r.putUUID("id", f.id);
                r.putString("view", "FACTORY");
                all.add(r);
            }
        } else {
            out.putString("title", "@industry");
            var factories = book.factories.values().stream()
                    .sorted(Comparator.comparing(f -> f.name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            all.add(row("@factories", Integer.toString(factories.size())));
            all.add(row("@industry_active", Long.toString(factories.stream().filter(f -> f.computeStatus() == FactoryStatus.ACTIVE).count())));
            all.add(row("@industry_workers", Long.toString(factories.stream().flatMap(f -> f.staff.keySet().stream()).distinct().count())));
            for (var f : factories) {
                var r = row(f.name, f.sector.name() + " · " + f.computeStatus().name());
                r.putUUID("openFactoryGui", f.id);
                r.putUUID("id", f.id);
                r.putString("view", "FACTORY");
                all.add(r);
            }
        }

        int pages = Math.max(1, (all.size() + q.size() - 1) / q.size());
        int page = Math.min(q.page(), pages - 1);
        out.putInt("page", page);
        out.putInt("pages", pages);
        out.putInt("total", all.size());
        rows.addAll(all.subList(page * q.size(), Math.min(all.size(), (page + 1) * q.size())));
        return true;
    }

    private static CompoundTag buildChartsTag(
            long[] daily7d,
            Map<FactoryRegistry.Sector, Integer> sectors,
            Map<String, Long> towns,
            Map<String, Integer> machines
    ) {
        CompoundTag charts = new CompoundTag();
        charts.putLongArray("daily7d", daily7d == null ? new long[7] : daily7d);

        CompoundTag secTag = new CompoundTag();
        sectors.entrySet().stream()
                .sorted(Map.Entry.<FactoryRegistry.Sector, Integer>comparingByValue().reversed())
                .limit(6)
                .forEach(e -> secTag.putInt(e.getKey().name(), e.getValue()));
        charts.put("sectors", secTag);

        CompoundTag townTag = new CompoundTag();
        towns.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(6)
                .forEach(e -> townTag.putLong(e.getKey(), e.getValue()));
        charts.put("towns", townTag);

        CompoundTag machTag = new CompoundTag();
        machines.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(6)
                .forEach(e -> machTag.putInt(e.getKey(), e.getValue()));
        charts.put("machines", machTag);

        return charts;
    }

    public static String status(FactoryRegistry.Factory f) {
        return switch (f.computeStatus()) {
            case ACTIVE -> "@industry_active";
            case IDLE -> "@industry_idle";
            case INACTIVE -> "@industry_inactive";
            case SUSPENDED -> "@industry_suspended";
            case UNAPPROVED -> "@industry_unapproved";
            case PENDING_APPROVAL -> "@industry_pending";
            case REJECTED -> "@industry_rejected";
            case UNKNOWN -> "@industry_unknown";
        };
    }
}
