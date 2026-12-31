package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;
import java.util.*;

public final class FactoryRegistry {
    private final WorldRegistry world;

    public FactoryRegistry(WorldRegistry world) {
        this.world = world;
    }

    public void setDirty() {
        world.industryChanged();
    }

    public enum Ownership { PRIVATE, MUNICIPAL, STATE }

    public enum Role {
        MANAGER,
        ENGINEER,
        WORKER,
        WAREHOUSE_WORKER,
        ACCOUNTANT;

        public EnumSet<Permission> defaultPermissions() {
            return switch (this) {
                case MANAGER -> EnumSet.allOf(Permission.class);
                case ENGINEER -> EnumSet.of(
                        Permission.OPERATE_MACHINES,
                        Permission.CONFIGURE_MACHINES,
                        Permission.MODIFY_PRODUCTION_LINES,
                        Permission.VIEW_PRODUCTION_REPORTS
                );
                case WORKER -> EnumSet.of(
                        Permission.OPERATE_MACHINES,
                        Permission.ADD_STOCK
                );
                case WAREHOUSE_WORKER -> EnumSet.of(
                        Permission.OPERATE_MACHINES,
                        Permission.ADD_STOCK,
                        Permission.REMOVE_STOCK
                );
                case ACCOUNTANT -> EnumSet.of(
                        Permission.VIEW_PRODUCTION_REPORTS
                );
            };
        }
    }

    public enum Permission {
        OPERATE_MACHINES,
        CONFIGURE_MACHINES,
        ADD_STOCK,
        REMOVE_STOCK,
        MODIFY_PRODUCTION_LINES,
        MANAGE_EMPLOYEES,
        VIEW_PRODUCTION_REPORTS,
        MANAGE_FACTORY_SETTINGS
    }

    public enum Sector {
        METALLURGY,
        MINING,
        CONSTRUCTION,
        FOOD,
        TEXTILE,
        MACHINERY,
        CHEMICAL,
        WOOD,
        ENERGY,
        TRANSPORT,
        MILITARY,
        GENERAL
    }

    public enum FactoryStatus {
        ACTIVE,
        IDLE,
        INACTIVE,
        SUSPENDED,
        UNAPPROVED,
        PENDING_APPROVAL,
        REJECTED,
        UNKNOWN
    }

    public enum Approval { DRAFT, PENDING, APPROVED, REJECTED }

    public enum MachineState {
        OPERATIONAL,
        IDLE,
        NO_POWER,
        OVERSTRESSED,
        BLOCKED,
        PERMISSION_DENIED,
        UNLOADED,
        UNKNOWN
    }

    public static final class MachineRecord {
        public final String dimension;
        public final int x, y, z;
        public String blockId;
        public String category; // HEAVY_INDUSTRIAL / AGRICULTURAL
        @Nullable public UUID ownerId;
        public MachineState state = MachineState.UNKNOWN;
        public float rpm;
        public float stressUsage;
        public float stressCapacity;
        public boolean overstressed;
        public long networkId;
        public long lastSeenMs;
        public long lastOperatedMs;
        public String statusReason = "";

        public MachineRecord(String dimension, int x, int y, int z, String blockId, String category) {
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.blockId = blockId;
            this.category = category;
            this.lastSeenMs = System.currentTimeMillis();
        }

        public String key() {
            return machineKey(dimension, x, y, z);
        }

        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    public static String machineKey(String dim, int x, int y, int z) {
        return dim + "|" + x + "|" + y + "|" + z;
    }

    public static String machineKey(ResourceLocation dim, BlockPos pos) {
        return machineKey(dim.toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    public static final class Factory {
        public final UUID id, town;
        public UUID owner;
        public Ownership ownership;
        public final long founded;
        public String name;
        public String description = "";
        @Nullable public UUID manager;
        public Sector sector = Sector.GENERAL;
        public boolean suspended;
        public String suspendedReason = "";
        public String dimension = "";
        public int anchorX, anchorZ;
        public final Map<UUID, String> land = new LinkedHashMap<>();
        public Approval approval = Approval.DRAFT;
        /** Parcels an admin has reviewed; only these receive power. */
        public final Set<UUID> approvedLand = new LinkedHashSet<>();
        /** Parcels covered by the open request. */
        public final Set<UUID> requestedLand = new LinkedHashSet<>();
        @Nullable public UUID requestedBy;
        public String reviewReason = "";
        public boolean reviewApproved;
        /** The requester has not been told the latest decision yet. */
        public boolean reviewNotice;
        public final Map<UUID, Role> staff = new LinkedHashMap<>();
        public final Map<UUID, Map<Permission, Boolean>> permissionOverrides = new LinkedHashMap<>();
        public final CompoundTag contracts = new CompoundTag();
        public final Map<UUID, Long> invitations = new LinkedHashMap<>();
        public final Set<UUID> linkedShops = new LinkedHashSet<>();
        public final Map<String, MachineRecord> machines = new LinkedHashMap<>();
        public final CompoundTag hours;
        private long total, lastProduction;

        public Factory(UUID id, UUID town, UUID owner, Ownership ownership, String name, long founded, CompoundTag hours) {
            this.id = id;
            this.town = town;
            this.owner = owner;
            this.ownership = ownership;
            this.name = name;
            this.founded = founded;
            this.hours = hours;
        }

        public boolean controls(WorldRegistry data, UUID actor) {
            if (actor == null) return false;
            return switch (ownership) {
                case PRIVATE -> owner.equals(actor);
                case MUNICIPAL -> data.getTownById(owner).map(t -> actor.equals(t.mayor())).orElse(false);
                case STATE -> data.getNationById(owner)
                        .map(n -> dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageStateIndustry(data, n, actor))
                        .orElse(false);
            };
        }

        public boolean hasPermission(WorldRegistry data, UUID actor, Permission perm) {
            if (actor == null) return false;
            if (controls(data, actor)) return true;
            if (manager != null && manager.equals(actor)) {
                return true;
            }
            Role role = staff.get(actor);
            if (role == null) return false;
            Map<Permission, Boolean> overrides = permissionOverrides.get(actor);
            if (overrides != null && overrides.containsKey(perm)) {
                return Boolean.TRUE.equals(overrides.get(perm));
            }
            return role.defaultPermissions().contains(perm);
        }

        public EnumSet<Permission> effectivePermissions(WorldRegistry data, UUID actor) {
            if (controls(data, actor) || (manager != null && manager.equals(actor))) {
                return EnumSet.allOf(Permission.class);
            }
            Role role = staff.get(actor);
            if (role == null) return EnumSet.noneOf(Permission.class);
            EnumSet<Permission> perms = role.defaultPermissions();
            Map<Permission, Boolean> overrides = permissionOverrides.get(actor);
            if (overrides != null) {
                for (var entry : overrides.entrySet()) {
                    if (Boolean.TRUE.equals(entry.getValue())) perms.add(entry.getKey());
                    else perms.remove(entry.getKey());
                }
            }
            return perms;
        }

        public boolean valid(WorldRegistry data, ParcelView parcel) {
            return !suspended && landValid(data, parcel);
        }

        public boolean landValid(WorldRegistry data, ParcelView parcel) {
            if (parcel == null) return false;
            String title = parcel.owner() == null ? "municipal" : parcel.owner().toString();
            if (!parcel.town().equals(town)) return false;
            if (TerritoryConfig.INDUSTRY_REQUIRE_INDUSTRIAL_PLOT.get() && !"INDUSTRIAL".equals(parcel.type())) return false;
            if (!title.equals(land.get(parcel.id()))) return false;
            return ownership != Ownership.STATE
                    || data.getTownNation(town).map(n -> n.id().equals(owner)).orElse(false);
        }

        public long recent(int windowHours) {
            long currentHour = System.currentTimeMillis() / 3600000L;
            long count = 0;
            for (String key : hours.getAllKeys()) {
                long age = currentHour - Long.parseLong(key);
                if (age >= 0 && age < windowHours) count += hours.getCompound(key).getLong("items");
            }
            return count;
        }

        public long[] dailyProductionLast7Days() {
            long[] days = new long[7]; // index 0 = 6 days ago, index 6 = today (last 24h)
            long currentHour = System.currentTimeMillis() / 3600000L;
            for (String key : hours.getAllKeys()) {
                long age = currentHour - Long.parseLong(key);
                if (age >= 0 && age < 168) {
                    int dayBucket = 6 - (int) (age / 24);
                    if (dayBucket >= 0 && dayBucket < 7) {
                        days[dayBucket] += hours.getCompound(key).getLong("items");
                    }
                }
            }
            return days;
        }

        public Map<String, Long> recentOutputsByItem(int windowHours) {
            Map<String, Long> map = new LinkedHashMap<>();
            long currentHour = System.currentTimeMillis() / 3600000L;
            for (String key : hours.getAllKeys()) {
                long age = currentHour - Long.parseLong(key);
                if (age < 0 || age >= windowHours) continue;
                CompoundTag products = hours.getCompound(key).getCompound("products");
                for (String pKey : products.getAllKeys()) {
                    String[] parts = pKey.split("\\|", -1);
                    String itemId = parts.length >= 3 ? parts[2] : pKey;
                    map.merge(itemId, products.getLong(pKey), Long::sum);
                }
            }
            return map;
        }

        public Map<String, Long> recentOperationsByMachine(int windowHours) {
            Map<String, Long> map = new LinkedHashMap<>();
            long currentHour = System.currentTimeMillis() / 3600000L;
            for (String key : hours.getAllKeys()) {
                long age = currentHour - Long.parseLong(key);
                if (age < 0 || age >= windowHours) continue;
                CompoundTag products = hours.getCompound(key).getCompound("products");
                for (String pKey : products.getAllKeys()) {
                    String[] parts = pKey.split("\\|", -1);
                    String machineId = parts.length >= 1 ? parts[0] : "unknown";
                    map.merge(machineId, products.getLong(pKey), Long::sum);
                }
            }
            return map;
        }

        public Map<String, Long> recentOutputsByRecipe(int windowHours) {
            Map<String, Long> map = new LinkedHashMap<>();
            long currentHour = System.currentTimeMillis() / 3600000L;
            for (String key : hours.getAllKeys()) {
                long age = currentHour - Long.parseLong(key);
                if (age < 0 || age >= windowHours) continue;
                CompoundTag products = hours.getCompound(key).getCompound("products");
                for (String pKey : products.getAllKeys()) {
                    String[] parts = pKey.split("\\|", -1);
                    String recipeId = parts.length >= 2 ? parts[1] : pKey;
                    map.merge(recipeId, products.getLong(pKey), Long::sum);
                }
            }
            return map;
        }

        public long total() { return total; }
        public long lastProduction() { return lastProduction; }

        public FactoryStatus computeStatus() {
            if (suspended) return FactoryStatus.SUSPENDED;
            if (approvedLand.isEmpty() && FactoryApproval.required()) {
                return switch (approval) {
                    case PENDING -> FactoryStatus.PENDING_APPROVAL;
                    case REJECTED -> FactoryStatus.REJECTED;
                    default -> FactoryStatus.UNAPPROVED;
                };
            }
            long now = System.currentTimeMillis();
            long windowMs = 3600000L * TerritoryConfig.INDUSTRY_ACTIVE_FACTORY_WINDOW_HOURS.get();
            if (lastProduction > 0 && now - lastProduction >= 0 && now - lastProduction < windowMs) {
                return FactoryStatus.ACTIVE;
            }
            if (machines.isEmpty()) {
                return FactoryStatus.INACTIVE;
            }
            boolean anyLoaded = false;
            boolean anyOperationalOrIdle = false;
            for (MachineRecord m : machines.values()) {
                if (m.state != MachineState.UNLOADED && m.state != MachineState.UNKNOWN) {
                    anyLoaded = true;
                }
                if (m.state == MachineState.OPERATIONAL || m.state == MachineState.IDLE) {
                    anyOperationalOrIdle = true;
                }
            }
            if (!anyLoaded) {
                return FactoryStatus.UNKNOWN;
            }
            return anyOperationalOrIdle ? FactoryStatus.IDLE : FactoryStatus.INACTIVE;
        }

        /** Deduplicated kinetic network totals across all loaded machines of this factory. */
        public double[] computeStressSummary() {
            // [0] = capacity, [1] = usage, [2] = maxRpm, [3] = overstressedCount
            Set<Long> seenNetworks = new HashSet<>();
            double cap = 0, usage = 0, maxRpm = 0;
            int overstressed = 0;
            for (MachineRecord m : machines.values()) {
                if (m.state == MachineState.UNLOADED || m.state == MachineState.UNKNOWN) continue;
                if (Math.abs(m.rpm) > maxRpm) maxRpm = Math.abs(m.rpm);
                if (m.overstressed) overstressed++;
                if (m.networkId != 0L) {
                    if (seenNetworks.add(m.networkId)) {
                        cap += m.stressCapacity;
                        usage += m.stressUsage;
                    }
                } else {
                    cap += m.stressCapacity;
                    usage += m.stressUsage;
                }
            }
            return new double[]{cap, usage, maxRpm, overstressed};
        }
    }

    public final Map<UUID, Factory> factories = new LinkedHashMap<>();
    private final Map<UUID, Factory> parcels = new HashMap<>();
    private final Map<String, UUID> machineOwners = new HashMap<>();
    public final List<String> adminAuditLog = new ArrayList<>();

    public static FactoryRegistry get(MinecraftServer server) {
        return WorldRegistry.get(server).industry;
    }

    @Nullable
    public Factory at(ParcelView parcel) {
        return parcel == null ? null : parcels.get(parcel.id());
    }

    @Nullable
    public Factory atParcelId(@Nullable UUID parcelId) {
        return parcelId == null ? null : parcels.get(parcelId);
    }

    @Nullable
    public Factory findByNameOrId(String query) {
        if (query == null || query.isBlank()) return null;
        try {
            UUID id = UUID.fromString(query.trim());
            Factory byId = factories.get(id);
            if (byId != null) return byId;
        } catch (IllegalArgumentException ignored) {}
        for (Factory f : factories.values()) {
            if (f.name.equalsIgnoreCase(query.trim())) return f;
        }
        return null;
    }

    public void link(Factory f, ParcelView parcel) {
        if (parcels.putIfAbsent(parcel.id(), f) != null) throw new IllegalStateException("Parcel already registered");
        boolean isNew = f.land.isEmpty();
        if (isNew) {
            f.dimension = parcel.dimension().toString();
            f.anchorX = parcel.chunkX();
            f.anchorZ = parcel.chunkZ();
        }
        f.land.put(parcel.id(), parcel.owner() == null ? "municipal" : parcel.owner().toString());
        factories.put(f.id, f);
        if (isNew) {
            var town = world.getTownById(f.town).orElse(null);
            var nation = world.getTownNation(f.town).orElse(null);
            dev.zeorez.historicalnations.chronicle.ChronicleService.onFactoryMilestone(
                    world, f.id, f.name, f.ownership.name(), town, nation, f.owner);
        }
        changed();
    }

    public boolean unlink(Factory f, UUID parcelId) {
        if (f.land.size() <= 1) return false; // Must retain at least one land parcel (use /factory delete instead)
        if (f.land.remove(parcelId) == null) return false;
        f.approvedLand.remove(parcelId);
        f.requestedLand.remove(parcelId);
        parcels.remove(parcelId);
        changed();
        return true;
    }

    public void remove(Factory f) {
        factories.remove(f.id);
        f.land.keySet().forEach(parcels::remove);
        f.machines.keySet().forEach(machineOwners::remove);
        changed();
    }

    public void registerMachine(Factory f, MachineRecord record) {
        String key = record.key();
        UUID prevFactoryId = machineOwners.get(key);
        if (prevFactoryId != null && !prevFactoryId.equals(f.id)) {
            Factory prev = factories.get(prevFactoryId);
            if (prev != null) {
                prev.machines.remove(key);
            }
        }
        machineOwners.put(key, f.id);
        f.machines.put(key, record);
        setDirty();
    }

    public void unregisterMachine(String key) {
        UUID prevFactoryId = machineOwners.remove(key);
        if (prevFactoryId != null) {
            Factory prev = factories.get(prevFactoryId);
            if (prev != null && prev.machines.remove(key) != null) {
                setDirty();
            }
        }
    }

    @Nullable
    public Factory factoryOwningMachine(String key) {
        UUID id = machineOwners.get(key);
        return id == null ? null : factories.get(id);
    }

    public void logAdminAction(String actorName, String action, String detail) {
        String entry = "[" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date()) + "] "
                + actorName + ": " + action + " — " + detail;
        adminAuditLog.add(entry);
        while (adminAuditLog.size() > 100) {
            adminAuditLog.remove(0);
        }
        com.mojang.logging.LogUtils.getLogger().info("IndustryAdmin {}", entry);
        setDirty();
    }

    public void changed() {
        setDirty();
        IndustryBridge.invalidatePermissions();
        FactoryApproval.invalidate();
    }

    public void record(Factory f, String recipe, Map<String, Long> outputs, @Nullable UUID nation, String machine) {
        long now = System.currentTimeMillis();
        long hour = now / 3600000L;
        String key = Long.toString(hour);
        CompoundTag bucket = f.hours.getCompound(key);
        CompoundTag products = bucket.getCompound("products");
        long count = 0;
        for (var e : outputs.entrySet()) {
            String product = machine + "|" + recipe + "|" + e.getKey() + "|" + (nation == null ? "" : nation);
            products.putLong(product, products.getLong(product) + e.getValue());
            count += e.getValue();
        }
        if (count <= 0) return;
        bucket.put("products", products);
        bucket.putLong("items", bucket.getLong("items") + count);
        bucket.putLong("operations", bucket.getLong("operations") + 1);
        if (!f.hours.contains(key)) {
            long cutoff = hour - 24L * TerritoryConfig.INDUSTRY_PRODUCTION_HISTORY_DAYS.get();
            for (String old : Set.copyOf(f.hours.getAllKeys())) {
                if (Long.parseLong(old) <= cutoff) f.hours.remove(old);
            }
        }
        f.hours.put(key, bucket);
        f.lastProduction = now;
        f.total += count;
        setDirty();
    }

    private static ListTag uuidList(Collection<UUID> ids) {
        ListTag out = new ListTag();
        for (UUID id : ids) out.add(NbtUtils.createUUID(id));
        return out;
    }

    public CompoundTag save(CompoundTag root) {
        ListTag entries = new ListTag();
        for (Factory f : factories.values()) {
            CompoundTag n = new CompoundTag();
            n.putString("dim", f.dimension);
            n.putInt("x", f.anchorX);
            n.putInt("z", f.anchorZ);
            n.putUUID("id", f.id);
            n.putUUID("town", f.town);
            n.putUUID("owner", f.owner);
            n.putString("ownership", f.ownership.name());
            n.putString("name", f.name);
            n.putString("desc", f.description);
            if (f.manager != null) n.putUUID("manager", f.manager);
            n.putString("sector", f.sector.name());
            n.putBoolean("suspended", f.suspended);
            n.putString("suspendedReason", f.suspendedReason);
            n.putLong("founded", f.founded);
            n.putLong("total", f.total);
            n.putLong("last", f.lastProduction);
            n.put("hours", f.hours.copy());
            n.put("contracts", f.contracts.copy());

            CompoundTag land = new CompoundTag(), staff = new CompoundTag(), invites = new CompoundTag(), permTag = new CompoundTag();
            f.land.forEach((id, title) -> land.putString(id.toString(), title));
            f.staff.forEach((id, role) -> staff.putString(id.toString(), role.name()));
            f.invitations.forEach((id, expiry) -> invites.putLong(id.toString(), expiry));
            f.permissionOverrides.forEach((uid, map) -> {
                CompoundTag pMap = new CompoundTag();
                map.forEach((perm, val) -> pMap.putBoolean(perm.name(), val));
                permTag.put(uid.toString(), pMap);
            });
            n.put("land", land);
            n.putString("approval", f.approval.name());
            n.put("approvedLand", uuidList(f.approvedLand));
            n.put("requestedLand", uuidList(f.requestedLand));
            if (f.requestedBy != null) n.putUUID("requestedBy", f.requestedBy);
            n.putString("reviewReason", f.reviewReason);
            n.putBoolean("reviewApproved", f.reviewApproved);
            n.putBoolean("reviewNotice", f.reviewNotice);
            n.put("staff", staff);
            n.put("invitations", invites);
            n.put("permOverrides", permTag);

            ListTag shopList = new ListTag();
            for (UUID sid : f.linkedShops) shopList.add(NbtUtils.createUUID(sid));
            n.put("linkedShops", shopList);

            ListTag machineList = new ListTag();
            for (MachineRecord m : f.machines.values()) {
                CompoundTag mt = new CompoundTag();
                mt.putString("d", m.dimension);
                mt.putInt("x", m.x);
                mt.putInt("y", m.y);
                mt.putInt("z", m.z);
                mt.putString("b", m.blockId);
                mt.putString("c", m.category);
                if (m.ownerId != null) mt.putUUID("o", m.ownerId);
                mt.putLong("seen", m.lastSeenMs);
                mt.putLong("op", m.lastOperatedMs);
                machineList.add(mt);
            }
            n.put("machines", machineList);
            entries.add(n);
        }
        root.put("factories", entries);

        ListTag audit = new ListTag();
        for (String line : adminAuditLog) audit.add(StringTag.valueOf(line));
        root.put("auditLog", audit);
        return root;
    }

    public void load(CompoundTag root) {
        factories.clear();
        parcels.clear();
        machineOwners.clear();
        adminAuditLog.clear();

        for (Tag entry : root.getList("factories", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) entry;
            Factory f = new Factory(
                    n.getUUID("id"),
                    n.getUUID("town"),
                    n.getUUID("owner"),
                    Ownership.valueOf(n.getString("ownership")),
                    n.getString("name"),
                    n.getLong("founded"),
                    n.getCompound("hours").copy()
            );
            f.dimension = n.getString("dim");
            f.anchorX = n.getInt("x");
            f.anchorZ = n.getInt("z");
            f.description = n.getString("desc");
            if (n.hasUUID("manager")) f.manager = n.getUUID("manager");
            try { f.sector = Sector.valueOf(n.getString("sector")); } catch (IllegalArgumentException ignored) { f.sector = Sector.GENERAL; }
            f.suspended = n.getBoolean("suspended");
            f.suspendedReason = n.getString("suspendedReason");
            f.total = n.getLong("total");
            f.contracts.merge(n.getCompound("contracts"));
            f.lastProduction = n.getLong("last");

            CompoundTag land = n.getCompound("land"), staff = n.getCompound("staff"), invites = n.getCompound("invitations");
            for (String key : land.getAllKeys()) {
                UUID parcel = UUID.fromString(key);
                f.land.put(parcel, land.getString(key));
                parcels.put(parcel, f);
            }
            // Factories saved before approvals existed load as DRAFT and need a request like any other.
            try { f.approval = Approval.valueOf(n.getString("approval")); } catch (IllegalArgumentException ignored) {}
            for (Tag id : n.getList("approvedLand", Tag.TAG_INT_ARRAY)) f.approvedLand.add(NbtUtils.loadUUID(id));
            for (Tag id : n.getList("requestedLand", Tag.TAG_INT_ARRAY)) f.requestedLand.add(NbtUtils.loadUUID(id));
            if (n.hasUUID("requestedBy")) f.requestedBy = n.getUUID("requestedBy");
            f.reviewReason = n.getString("reviewReason");
            f.reviewApproved = n.getBoolean("reviewApproved");
            f.reviewNotice = n.getBoolean("reviewNotice");
            for (String key : staff.getAllKeys()) {
                try { f.staff.put(UUID.fromString(key), Role.valueOf(staff.getString(key))); } catch (IllegalArgumentException ignored) {}
            }
            for (String key : invites.getAllKeys()) {
                f.invitations.put(UUID.fromString(key), invites.getLong(key));
            }
            CompoundTag permTag = n.getCompound("permOverrides");
            for (String uidStr : permTag.getAllKeys()) {
                UUID uid = UUID.fromString(uidStr);
                CompoundTag pMap = permTag.getCompound(uidStr);
                Map<Permission, Boolean> map = new EnumMap<>(Permission.class);
                for (String pName : pMap.getAllKeys()) {
                    try { map.put(Permission.valueOf(pName), pMap.getBoolean(pName)); } catch (IllegalArgumentException ignored) {}
                }
                if (!map.isEmpty()) f.permissionOverrides.put(uid, map);
            }
            for (Tag sidTag : n.getList("linkedShops", Tag.TAG_INT_ARRAY)) {
                f.linkedShops.add(NbtUtils.loadUUID(sidTag));
            }
            for (Tag mtTag : n.getList("machines", Tag.TAG_COMPOUND)) {
                CompoundTag mt = (CompoundTag) mtTag;
                MachineRecord m = new MachineRecord(mt.getString("d"), mt.getInt("x"), mt.getInt("y"), mt.getInt("z"),
                        mt.getString("b"), mt.getString("c"));
                if (mt.hasUUID("o")) m.ownerId = mt.getUUID("o");
                m.lastSeenMs = mt.getLong("seen");
                m.lastOperatedMs = mt.getLong("op");
                m.state = MachineState.UNLOADED; // Will be sampled when chunk loads
                String key = m.key();
                if (!machineOwners.containsKey(key)) {
                    machineOwners.put(key, f.id);
                    f.machines.put(key, m);
                }
            }
            factories.put(f.id, f);
        }
        for (Tag t : root.getList("auditLog", Tag.TAG_STRING)) {
            adminAuditLog.add(t.getAsString());
        }
    }
}
