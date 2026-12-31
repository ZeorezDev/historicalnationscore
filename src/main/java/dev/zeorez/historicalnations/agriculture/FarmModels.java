package dev.zeorez.historicalnations.agriculture;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Pure server- and client-safe domain models for Multi-Plot Agricultural Enterprises,
 * standalone FARM parcel classifications, roles/permissions, physical storage & machinery links,
 * real production telemetry, agricultural trade records, and admin balancing overrides.
 */
public final class FarmModels {
    private FarmModels() {}

    public enum HarvestSource {
        PLAYER,
        NPC,
        CREATE,
        HNA
    }

    public enum FarmPermission {
        HARVEST_CROPS,
        PLANT_CROPS,
        TEND_LIVESTOCK,
        ACCESS_STORAGE,
        OPERATE_MACHINERY,
        ASSIGN_WORKERS,
        MANAGE_LAND,
        MANAGE_MEMBERS,
        MANAGE_SETTINGS;

        public String titleKey() {
            return "hn.agriculture.perm." + name().toLowerCase(Locale.ROOT);
        }

        public static FarmPermission parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return null; }
        }
    }

    public enum FarmRole {
        OWNER(EnumSet.allOf(FarmPermission.class)),
        DIRECTOR(EnumSet.allOf(FarmPermission.class)),
        MANAGER(EnumSet.of(
                FarmPermission.HARVEST_CROPS, FarmPermission.PLANT_CROPS, FarmPermission.TEND_LIVESTOCK,
                FarmPermission.ACCESS_STORAGE, FarmPermission.OPERATE_MACHINERY, FarmPermission.ASSIGN_WORKERS,
                FarmPermission.MANAGE_LAND, FarmPermission.MANAGE_MEMBERS)),
        MEMBER(EnumSet.of(
                FarmPermission.HARVEST_CROPS, FarmPermission.PLANT_CROPS, FarmPermission.TEND_LIVESTOCK,
                FarmPermission.ACCESS_STORAGE, FarmPermission.OPERATE_MACHINERY)),
        WORKER(EnumSet.of(
                FarmPermission.HARVEST_CROPS, FarmPermission.PLANT_CROPS, FarmPermission.TEND_LIVESTOCK,
                FarmPermission.ACCESS_STORAGE));

        public final Set<FarmPermission> defaults;

        FarmRole(Set<FarmPermission> defaults) {
            this.defaults = Collections.unmodifiableSet(defaults);
        }

        public String titleKey() {
            return "hn.agriculture.role." + name().toLowerCase(Locale.ROOT);
        }

        public static FarmRole parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return null; }
        }
    }

    public record StorageLink(
            ResourceLocation dimension,
            BlockPos pos,
            UUID parcelId,
            String label,
            boolean municipalDepotSupply,
            long registeredAtMs
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Dim", dimension.toString());
            t.putLong("Pos", pos.asLong());
            if (parcelId != null) t.putUUID("Parcel", parcelId);
            t.putString("Label", label == null ? "" : label);
            t.putBoolean("Depot", municipalDepotSupply);
            t.putLong("RegAt", registeredAtMs);
            return t;
        }

        public static StorageLink load(CompoundTag t) {
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("Dim"));
            if (dim == null) return null;
            return new StorageLink(
                    dim,
                    BlockPos.of(t.getLong("Pos")),
                    t.hasUUID("Parcel") ? t.getUUID("Parcel") : null,
                    t.getString("Label"),
                    t.getBoolean("Depot"),
                    t.getLong("RegAt")
            );
        }
    }

    public static final class RegisteredVehicle {
        public String id;
        public String kind; // "CREATE" or "HNA"
        public String displayName;
        public ResourceLocation dimension;
        public BlockPos lastPos;
        public long lastActiveMs;
        public long operationsCount;

        public RegisteredVehicle(String id, String kind, String displayName, ResourceLocation dim, BlockPos pos, long nowMs) {
            this.id = id;
            this.kind = kind;
            this.displayName = displayName;
            this.dimension = dim;
            this.lastPos = pos;
            this.lastActiveMs = nowMs;
            this.operationsCount = 1L;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Id", id == null ? "" : id);
            t.putString("Kind", kind == null ? "CREATE" : kind);
            t.putString("Name", displayName == null ? "" : displayName);
            if (dimension != null) t.putString("Dim", dimension.toString());
            if (lastPos != null) t.putLong("Pos", lastPos.asLong());
            t.putLong("LastAt", lastActiveMs);
            t.putLong("Ops", operationsCount);
            return t;
        }

        public static RegisteredVehicle load(CompoundTag t) {
            String id = t.getString("Id");
            if (id.isBlank()) return null;
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("Dim"));
            BlockPos pos = t.contains("Pos", Tag.TAG_LONG) ? BlockPos.of(t.getLong("Pos")) : BlockPos.ZERO;
            RegisteredVehicle v = new RegisteredVehicle(id, t.getString("Kind"), t.getString("Name"), dim, pos, t.getLong("LastAt"));
            v.operationsCount = Math.max(0L, t.getLong("Ops"));
            return v;
        }
    }

    public static final class ProductionBucket {
        public long histDay;
        public long cropsHarvested;
        public long bonusYieldItems;
        public long livestockOutputs;
        public long npcDeliveries;
        public long machineryOps;
        public long byPlayer;
        public long byNpc;
        public long byCreate;
        public long byHna;

        public ProductionBucket(long histDay) {
            this.histDay = histDay;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Day", histDay);
            t.putLong("Crops", cropsHarvested);
            t.putLong("Bonus", bonusYieldItems);
            t.putLong("Live", livestockOutputs);
            t.putLong("NpcDel", npcDeliveries);
            t.putLong("MachOps", machineryOps);
            t.putLong("P", byPlayer);
            t.putLong("N", byNpc);
            t.putLong("C", byCreate);
            t.putLong("H", byHna);
            return t;
        }

        public static ProductionBucket load(CompoundTag t) {
            ProductionBucket b = new ProductionBucket(t.getLong("Day"));
            b.cropsHarvested = Math.max(0L, t.getLong("Crops"));
            b.bonusYieldItems = Math.max(0L, t.getLong("Bonus"));
            b.livestockOutputs = Math.max(0L, t.getLong("Live"));
            b.npcDeliveries = Math.max(0L, t.getLong("NpcDel"));
            b.machineryOps = Math.max(0L, t.getLong("MachOps"));
            b.byPlayer = Math.max(0L, t.getLong("P"));
            b.byNpc = Math.max(0L, t.getLong("N"));
            b.byCreate = Math.max(0L, t.getLong("C"));
            b.byHna = Math.max(0L, t.getLong("H"));
            return b;
        }
    }

    /** Standalone FARM parcel classification metadata (for FARM plots/quarters not yet in a multi-plot enterprise). */
    public static final class ParcelFarmMeta {
        public UUID parcelId;
        public FarmEnterpriseType type = FarmEnterpriseType.PRIVATE_FARM;
        public long classifiedAtMs = 0L;
        public UUID classifiedBy = null;
        public boolean migratedDefault = false;

        public ParcelFarmMeta(UUID parcelId, FarmEnterpriseType type) {
            this.parcelId = parcelId;
            this.type = type == null ? FarmEnterpriseType.PRIVATE_FARM : type;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Parcel", parcelId);
            t.putString("Type", type.name());
            t.putLong("At", classifiedAtMs);
            if (classifiedBy != null) t.putUUID("By", classifiedBy);
            t.putBoolean("Migrated", migratedDefault);
            return t;
        }

        public static ParcelFarmMeta load(CompoundTag t) {
            if (!t.hasUUID("Parcel")) return null;
            FarmEnterpriseType type = FarmEnterpriseType.parse(t.getString("Type"));
            ParcelFarmMeta m = new ParcelFarmMeta(t.getUUID("Parcel"), type == null ? FarmEnterpriseType.PRIVATE_FARM : type);
            m.classifiedAtMs = t.getLong("At");
            if (t.hasUUID("By")) m.classifiedBy = t.getUUID("By");
            m.migratedDefault = t.getBoolean("Migrated");
            return m;
        }
    }

    /** Unified Multi-Plot Agricultural Enterprise linking 1..N existing FARM parcels without merging or replacing them. */
    public static final class FarmEnterprise {
        public UUID id = UUID.randomUUID();
        public String name = "Farm Enterprise";
        public FarmEnterpriseType type = FarmEnterpriseType.PRIVATE_FARM;
        public UUID townId;
        public UUID nationId; // cached/updated from town affiliation
        public UUID ownerId;  // player UUID (PRIVATE/COLLECTIVE chair), town UUID (MUNICIPAL), nation UUID (STATE)
        public long createdAtMs = System.currentTimeMillis();
        public long createdHistSec = Long.MIN_VALUE;

        public final LinkedHashSet<UUID> parcelIds = new LinkedHashSet<>();
        public final Map<UUID, FarmRole> memberRoles = new LinkedHashMap<>();
        public final Map<UUID, Set<FarmPermission>> customPermissions = new LinkedHashMap<>();
        public final LinkedHashSet<UUID> pendingInvites = new LinkedHashSet<>();
        public final LinkedHashSet<UUID> assignedWorkers = new LinkedHashSet<>(); // PopulationData.Citizen UUIDs
        public final List<StorageLink> storages = new ArrayList<>();
        public final Map<String, RegisteredVehicle> vehicles = new LinkedHashMap<>();

        public int infrastructureLevel = 0;
        public int irrigationLevel = 0;
        public boolean active = true;

        // Real production & financial counters (updated ONLY by real gameplay events!)
        public long totalCropsHarvested = 0L;
        public long totalBonusYieldItems = 0L;
        public long totalLivestockOutputs = 0L;
        public long totalNpcDeliveries = 0L;
        public long totalMachineryOps = 0L;
        public final Map<String, Long> cropBreakdown = new LinkedHashMap<>();
        public final Map<String, Long> livestockBreakdown = new LinkedHashMap<>();
        public final List<ProductionBucket> dailyHistory = new ArrayList<>();

        public long totalInfrastructureSpent = 0L;
        public long totalMaintenancePaid = 0L;
        public long totalSubsidiesReceived = 0L;

        public boolean hasPermission(UUID playerId, FarmPermission perm) {
            if (playerId == null || perm == null) return false;
            if ((type == FarmEnterpriseType.PRIVATE_FARM || type == FarmEnterpriseType.COLLECTIVE_FARM)
                    && playerId.equals(ownerId)) {
                return true;
            }
            Set<FarmPermission> custom = customPermissions.get(playerId);
            if (custom != null) return custom.contains(perm);
            FarmRole role = memberRoles.get(playerId);
            return role != null && role.defaults.contains(perm);
        }

        public ProductionBucket bucketForDay(long histDay) {
            for (int i = dailyHistory.size() - 1; i >= 0; i--) {
                if (dailyHistory.get(i).histDay == histDay) return dailyHistory.get(i);
            }
            ProductionBucket b = new ProductionBucket(histDay);
            dailyHistory.add(b);
            while (dailyHistory.size() > 14) {
                dailyHistory.remove(0);
            }
            return b;
        }

        public void recordCropHarvest(long histDay, String itemId, int totalItems, int bonusItems, HarvestSource src) {
            if (totalItems <= 0 && bonusItems <= 0) return;
            totalCropsHarvested += Math.max(0, totalItems);
            totalBonusYieldItems += Math.max(0, bonusItems);
            if (itemId != null && !itemId.isBlank()) {
                cropBreakdown.merge(itemId, (long) Math.max(0, totalItems), Long::sum);
                if (cropBreakdown.size() > 48) {
                    // Trim oldest/smallest entry only if extraordinarily diverse modded crop list
                    String smallest = cropBreakdown.entrySet().stream()
                            .min(Comparator.comparingLong(Map.Entry::getValue))
                            .map(Map.Entry::getKey).orElse(null);
                    if (smallest != null && !smallest.equals(itemId)) cropBreakdown.remove(smallest);
                }
            }
            ProductionBucket b = bucketForDay(histDay);
            b.cropsHarvested += Math.max(0, totalItems);
            b.bonusYieldItems += Math.max(0, bonusItems);
            if (src != null) {
                switch (src) {
                    case PLAYER -> b.byPlayer += Math.max(0, totalItems);
                    case NPC -> b.byNpc += Math.max(0, totalItems);
                    case CREATE -> { b.byCreate += Math.max(0, totalItems); b.machineryOps++; totalMachineryOps++; }
                    case HNA -> { b.byHna += Math.max(0, totalItems); b.machineryOps++; totalMachineryOps++; }
                }
            }
        }

        public void recordLivestockOutput(long histDay, String category, int count) {
            if (count <= 0) return;
            totalLivestockOutputs += count;
            if (category != null && !category.isBlank()) {
                livestockBreakdown.merge(category, (long) count, Long::sum);
            }
            bucketForDay(histDay).livestockOutputs += count;
        }

        public void recordNpcDelivery(long histDay, int itemsDelivered) {
            if (itemsDelivered <= 0) return;
            totalNpcDeliveries += itemsDelivered;
            bucketForDay(histDay).npcDeliveries += itemsDelivered;
        }

        public void touchVehicle(String id, String kind, String displayName, ResourceLocation dim, BlockPos pos, long nowMs) {
            if (id == null || id.isBlank()) return;
            RegisteredVehicle v = vehicles.get(id);
            if (v == null) {
                if (vehicles.size() >= 32) {
                    String oldest = vehicles.values().stream()
                            .min(Comparator.comparingLong(x -> x.lastActiveMs))
                            .map(x -> x.id).orElse(null);
                    if (oldest != null) vehicles.remove(oldest);
                }
                v = new RegisteredVehicle(id, kind, displayName, dim, pos, nowMs);
                vehicles.put(id, v);
            } else {
                v.displayName = displayName != null && !displayName.isBlank() ? displayName : v.displayName;
                v.dimension = dim;
                v.lastPos = pos;
                v.lastActiveMs = nowMs;
                v.operationsCount++;
            }
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putString("Name", name == null ? "Farm" : name);
            t.putString("Type", type.name());
            if (townId != null) t.putUUID("Town", townId);
            if (nationId != null) t.putUUID("Nation", nationId);
            if (ownerId != null) t.putUUID("Owner", ownerId);
            t.putLong("CreatedMs", createdAtMs);
            if (createdHistSec != Long.MIN_VALUE) t.putLong("CreatedHist", createdHistSec);
            t.putInt("InfraLv", infrastructureLevel);
            t.putInt("IrrigLv", irrigationLevel);
            t.putBoolean("Active", active);

            ListTag pList = new ListTag();
            for (UUID p : parcelIds) pList.add(NbtUtils.createUUID(p));
            t.put("Parcels", pList);

            CompoundTag roles = new CompoundTag();
            memberRoles.forEach((u, r) -> roles.putString(u.toString(), r.name()));
            t.put("Roles", roles);

            CompoundTag cperms = new CompoundTag();
            customPermissions.forEach((u, set) -> {
                ListTag pl = new ListTag();
                for (FarmPermission fp : set) pl.add(StringTag.valueOf(fp.name()));
                cperms.put(u.toString(), pl);
            });
            t.put("CustomPerms", cperms);

            ListTag invList = new ListTag();
            for (UUID u : pendingInvites) invList.add(NbtUtils.createUUID(u));
            t.put("Invites", invList);

            ListTag wList = new ListTag();
            for (UUID u : assignedWorkers) wList.add(NbtUtils.createUUID(u));
            t.put("Workers", wList);

            ListTag sList = new ListTag();
            for (StorageLink s : storages) sList.add(s.save());
            t.put("Storages", sList);

            ListTag vList = new ListTag();
            for (RegisteredVehicle v : vehicles.values()) vList.add(v.save());
            t.put("Vehicles", vList);

            t.putLong("TotCrops", totalCropsHarvested);
            t.putLong("TotBonus", totalBonusYieldItems);
            t.putLong("TotLive", totalLivestockOutputs);
            t.putLong("TotNpcDel", totalNpcDeliveries);
            t.putLong("TotMachOps", totalMachineryOps);
            CompoundTag cb = new CompoundTag();
            cropBreakdown.forEach(cb::putLong);
            t.put("CropBreak", cb);
            CompoundTag lb = new CompoundTag();
            livestockBreakdown.forEach(lb::putLong);
            t.put("LiveBreak", lb);
            ListTag hist = new ListTag();
            for (ProductionBucket b : dailyHistory) hist.add(b.save());
            t.put("History", hist);

            t.putLong("SpentInfra", totalInfrastructureSpent);
            t.putLong("PaidMaint", totalMaintenancePaid);
            t.putLong("RecSub", totalSubsidiesReceived);
            return t;
        }

        public static FarmEnterprise load(CompoundTag t) {
            if (!t.hasUUID("Id") || !t.hasUUID("Town")) return null;
            FarmEnterprise e = new FarmEnterprise();
            e.id = t.getUUID("Id");
            e.name = t.getString("Name");
            if (e.name.isBlank()) e.name = "Farm Enterprise";
            FarmEnterpriseType parsed = FarmEnterpriseType.parse(t.getString("Type"));
            e.type = parsed == null ? FarmEnterpriseType.PRIVATE_FARM : parsed;
            e.townId = t.getUUID("Town");
            if (t.hasUUID("Nation")) e.nationId = t.getUUID("Nation");
            if (t.hasUUID("Owner")) e.ownerId = t.getUUID("Owner");
            e.createdAtMs = t.getLong("CreatedMs");
            e.createdHistSec = t.contains("CreatedHist", Tag.TAG_LONG) ? t.getLong("CreatedHist") : Long.MIN_VALUE;
            e.infrastructureLevel = Math.max(0, Math.min(5, t.getInt("InfraLv")));
            e.irrigationLevel = Math.max(0, Math.min(5, t.getInt("IrrigLv")));
            e.active = !t.contains("Active") || t.getBoolean("Active");

            for (Tag raw : t.getList("Parcels", Tag.TAG_INT_ARRAY)) {
                e.parcelIds.add(NbtUtils.loadUUID(raw));
            }
            CompoundTag roles = t.getCompound("Roles");
            for (String k : roles.getAllKeys()) {
                try {
                    FarmRole r = FarmRole.parse(roles.getString(k));
                    if (r != null) e.memberRoles.put(UUID.fromString(k), r);
                } catch (Exception ignored) {}
            }
            CompoundTag cperms = t.getCompound("CustomPerms");
            for (String k : cperms.getAllKeys()) {
                try {
                    UUID u = UUID.fromString(k);
                    EnumSet<FarmPermission> set = EnumSet.noneOf(FarmPermission.class);
                    for (Tag pt : cperms.getList(k, Tag.TAG_STRING)) {
                        FarmPermission fp = FarmPermission.parse(pt.getAsString());
                        if (fp != null) set.add(fp);
                    }
                    e.customPermissions.put(u, set);
                } catch (Exception ignored) {}
            }
            for (Tag raw : t.getList("Invites", Tag.TAG_INT_ARRAY)) e.pendingInvites.add(NbtUtils.loadUUID(raw));
            for (Tag raw : t.getList("Workers", Tag.TAG_INT_ARRAY)) e.assignedWorkers.add(NbtUtils.loadUUID(raw));
            for (Tag raw : t.getList("Storages", Tag.TAG_COMPOUND)) {
                StorageLink s = StorageLink.load((CompoundTag) raw);
                if (s != null) e.storages.add(s);
            }
            for (Tag raw : t.getList("Vehicles", Tag.TAG_COMPOUND)) {
                RegisteredVehicle v = RegisteredVehicle.load((CompoundTag) raw);
                if (v != null) e.vehicles.put(v.id, v);
            }
            e.totalCropsHarvested = Math.max(0L, t.getLong("TotCrops"));
            e.totalBonusYieldItems = Math.max(0L, t.getLong("TotBonus"));
            e.totalLivestockOutputs = Math.max(0L, t.getLong("TotLive"));
            e.totalNpcDeliveries = Math.max(0L, t.getLong("TotNpcDel"));
            e.totalMachineryOps = Math.max(0L, t.getLong("TotMachOps"));
            CompoundTag cb = t.getCompound("CropBreak");
            for (String k : cb.getAllKeys()) e.cropBreakdown.put(k, Math.max(0L, cb.getLong(k)));
            CompoundTag lb = t.getCompound("LiveBreak");
            for (String k : lb.getAllKeys()) e.livestockBreakdown.put(k, Math.max(0L, lb.getLong(k)));
            for (Tag raw : t.getList("History", Tag.TAG_COMPOUND)) e.dailyHistory.add(ProductionBucket.load((CompoundTag) raw));

            e.totalInfrastructureSpent = Math.max(0L, t.getLong("SpentInfra"));
            e.totalMaintenancePaid = Math.max(0L, t.getLong("PaidMaint"));
            e.totalSubsidiesReceived = Math.max(0L, t.getLong("RecSub"));
            return e;
        }
    }

    /** Per-nation real agricultural import/export statistics (recorded only from real trade/shop transactions). */
    public static final class AgriculturalTradeStats {
        public long exportedItems = 0L;
        public long importedItems = 0L;
        public long exportValueMinor = 0L;
        public long importValueMinor = 0L;
        public long exportAdminSavingsMinor = 0L;

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("ExpItems", exportedItems);
            t.putLong("ImpItems", importedItems);
            t.putLong("ExpVal", exportValueMinor);
            t.putLong("ImpVal", importValueMinor);
            t.putLong("ExpSave", exportAdminSavingsMinor);
            return t;
        }

        public static AgriculturalTradeStats load(CompoundTag t) {
            AgriculturalTradeStats s = new AgriculturalTradeStats();
            s.exportedItems = Math.max(0L, t.getLong("ExpItems"));
            s.importedItems = Math.max(0L, t.getLong("ImpItems"));
            s.exportValueMinor = Math.max(0L, t.getLong("ExpVal"));
            s.importValueMinor = Math.max(0L, t.getLong("ImpVal"));
            s.exportAdminSavingsMinor = Math.max(0L, t.getLong("ExpSave"));
            return s;
        }
    }

    /** Persisted server-administrator agricultural balancing overrides & audit trail. */
    public static final class AgricultureAdminOverrides {
        /** Key format: "IDEOLOGY:ENTERPRISE_TYPE" -> final crop growth decimal (e.g. 0.35). */
        public final Map<String, Double> cropMatrixOverrides = new LinkedHashMap<>();
        public Double maxCropGrowthCapOverride = null;
        public Double maxHarvestYieldCapOverride = null;
        public Double maxLivestockCapOverride = null;
        public Double maxNpcFarmerCapOverride = null;
        public Double maxMachineryCapOverride = null;
        public Double maxFuelReductionCapOverride = null;
        public Double maxTotalMultiplierOverride = null;
        public Boolean climateRestrictionsOverride = null;
        public final List<CompoundTag> auditLog = new ArrayList<>();

        public static String matrixKey(String ideologyId, FarmEnterpriseType type) {
            return ideologyId.trim().toUpperCase(Locale.ROOT) + ":" + type.name();
        }

        public void recordAudit(UUID adminId, long histSec, String action, String detail) {
            CompoundTag row = new CompoundTag();
            row.putLong("Time", System.currentTimeMillis());
            row.putLong("HistSec", histSec);
            if (adminId != null) row.putUUID("Admin", adminId);
            row.putString("Action", action == null ? "" : action);
            row.putString("Detail", detail == null ? "" : detail);
            auditLog.add(row);
            while (auditLog.size() > 100) auditLog.remove(0);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            CompoundTag mat = new CompoundTag();
            cropMatrixOverrides.forEach(mat::putDouble);
            t.put("Matrix", mat);
            if (maxCropGrowthCapOverride != null) t.putDouble("CapCrop", maxCropGrowthCapOverride);
            if (maxHarvestYieldCapOverride != null) t.putDouble("CapYield", maxHarvestYieldCapOverride);
            if (maxLivestockCapOverride != null) t.putDouble("CapLive", maxLivestockCapOverride);
            if (maxNpcFarmerCapOverride != null) t.putDouble("CapNpc", maxNpcFarmerCapOverride);
            if (maxMachineryCapOverride != null) t.putDouble("CapMach", maxMachineryCapOverride);
            if (maxFuelReductionCapOverride != null) t.putDouble("CapFuel", maxFuelReductionCapOverride);
            if (maxTotalMultiplierOverride != null) t.putDouble("CapTotal", maxTotalMultiplierOverride);
            if (climateRestrictionsOverride != null) t.putBoolean("Climate", climateRestrictionsOverride);
            ListTag al = new ListTag();
            for (CompoundTag row : auditLog) al.add(row.copy());
            t.put("Audit", al);
            return t;
        }

        public static AgricultureAdminOverrides load(CompoundTag t) {
            AgricultureAdminOverrides o = new AgricultureAdminOverrides();
            CompoundTag mat = t.getCompound("Matrix");
            for (String k : mat.getAllKeys()) {
                double v = mat.getDouble(k);
                if (Double.isFinite(v)) o.cropMatrixOverrides.put(k, Math.max(-0.50, Math.min(1.50, v)));
            }
            if (t.contains("CapCrop", Tag.TAG_DOUBLE)) o.maxCropGrowthCapOverride = t.getDouble("CapCrop");
            if (t.contains("CapYield", Tag.TAG_DOUBLE)) o.maxHarvestYieldCapOverride = t.getDouble("CapYield");
            if (t.contains("CapLive", Tag.TAG_DOUBLE)) o.maxLivestockCapOverride = t.getDouble("CapLive");
            if (t.contains("CapNpc", Tag.TAG_DOUBLE)) o.maxNpcFarmerCapOverride = t.getDouble("CapNpc");
            if (t.contains("CapMach", Tag.TAG_DOUBLE)) o.maxMachineryCapOverride = t.getDouble("CapMach");
            if (t.contains("CapFuel", Tag.TAG_DOUBLE)) o.maxFuelReductionCapOverride = t.getDouble("CapFuel");
            if (t.contains("CapTotal", Tag.TAG_DOUBLE)) o.maxTotalMultiplierOverride = t.getDouble("CapTotal");
            if (t.contains("Climate")) o.climateRestrictionsOverride = t.getBoolean("Climate");
            for (Tag raw : t.getList("Audit", Tag.TAG_COMPOUND)) o.auditLog.add(((CompoundTag) raw).copy());
            return o;
        }
    }
}
