package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.api.EconomyApi;
import dev.zeorez.historicalnations.property.PropertyOwnership.CollectiveRole;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Pure NBT-serializable domain models for property ownership, collective governance,
 * rental offers/contracts, public housing & usage allocations, plot-type functions,
 * ideological policy overrides, and property audit history.
 */
public final class PropertyModels {
    private PropertyModels() {}

    public static final long UNSET_HIST_DAY = Long.MIN_VALUE;

    public enum RentalStatus {
        ACTIVE,
        GRACE,
        EXPIRED,
        TERMINATED;

        public static RentalStatus parse(String raw) {
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return EXPIRED; }
        }
    }

    public enum AllocationMode {
        FREE_HOUSING("hn.property.alloc.free_housing"),
        SUBSIDIZED_HOUSING("hn.property.alloc.subsidized_housing"),
        TEMPORARY_USAGE("hn.property.alloc.temporary_usage"),
        PERMANENT_REVOCABLE("hn.property.alloc.permanent_revocable"),
        AGRICULTURAL_USAGE("hn.property.alloc.agricultural_usage"),
        COLLECTIVE_MEMBERSHIP("hn.property.alloc.collective_membership");

        public final String titleKey;

        AllocationMode(String titleKey) {
            this.titleKey = titleKey;
        }

        public boolean isHousing() {
            return this == FREE_HOUSING || this == SUBSIDIZED_HOUSING;
        }

        @Nullable
        public static AllocationMode parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return null;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return null; }
        }
    }

    public enum PublicServiceType {
        CIVIC_HALL("hn.property.service.civic_hall"),
        CLINIC("hn.property.service.clinic"),
        SCHOOL("hn.property.service.school"),
        PARK("hn.property.service.park"),
        RATION_CENTER("hn.property.service.ration_center");

        public final String titleKey;

        PublicServiceType(String titleKey) {
            this.titleKey = titleKey;
        }

        public static PublicServiceType parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return CIVIC_HALL;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return CIVIC_HALL; }
        }
    }

    public enum StationMode {
        RAIL("hn.property.station.rail"),
        ROAD("hn.property.station.road"),
        PORT("hn.property.station.port"),
        AIR("hn.property.station.air"),
        MULTIMODAL("hn.property.station.multimodal");

        public final String titleKey;

        StationMode(String titleKey) {
            this.titleKey = titleKey;
        }

        public static StationMode parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return RAIL;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return RAIL; }
        }
    }

    public enum HistoryCategory {
        SALE,
        RENTAL,
        RENT_PAYMENT,
        OWNERSHIP,
        ALLOCATION,
        FUNCTION,
        ADMIN;

        public static HistoryCategory parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return ADMIN;
            try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return ADMIN; }
        }
    }

    /** Resolved national ideological property policy governing ownership, sales, rentals, taxes, and public housing. */
    public record IdeologicalPropertyPolicy(
            String ideologyId,
            Map<String, Set<OwnershipModel>> permittedByKind,
            boolean allowSales,
            boolean allowProductiveSales,
            boolean allowRentals,
            boolean allowForeignPurchase,
            boolean allowForeignRental,
            int saleTaxBps,
            int rentalTaxBps,
            long rentCap,
            boolean allowPublicHousing,
            boolean allowFreeHousing,
            boolean requireGovApprovalSales,
            boolean requireGovApprovalTransfers,
            int agriculturalSaleTaxBps,
            int agriculturalRentalTaxBps,
            String policyPresetKey
    ) {
        public boolean permitsOwnership(String kindName, OwnershipModel model) {
            if (model == null) return false;
            Set<OwnershipModel> set = permittedByKind.get(kindName == null ? "RESIDENTIAL" : kindName.toUpperCase(Locale.ROOT));
            if (set == null || set.isEmpty()) return true;
            return set.contains(model);
        }

        public int effectiveSaleTaxBps(String kindName) {
            return "FARM".equalsIgnoreCase(kindName) ? agriculturalSaleTaxBps : saleTaxBps;
        }

        public int effectiveRentalTaxBps(String kindName) {
            return "FARM".equalsIgnoreCase(kindName) ? agriculturalRentalTaxBps : rentalTaxBps;
        }

        public boolean permitsSaleForKind(String kindName) {
            if (!allowSales) return false;
            if (isProductiveKind(kindName)) return allowProductiveSales;
            return true;
        }

        public static boolean isProductiveKind(@Nullable String kindName) {
            if (kindName == null) return false;
            return "FARM".equalsIgnoreCase(kindName)
                    || "INDUSTRIAL".equalsIgnoreCase(kindName)
                    || "SHOP".equalsIgnoreCase(kindName);
        }

        public static boolean isResidentialKind(@Nullable String kindName) {
            if (kindName == null) return false;
            return "RESIDENTIAL".equalsIgnoreCase(kindName) || "APARTMENT".equalsIgnoreCase(kindName);
        }
    }

    /** Optional server administrator runtime overrides for an ideology's property policy. */
    public static final class AdminPolicyOverride {
        @Nullable public Boolean allowSales;
        @Nullable public Boolean allowProductiveSales;
        @Nullable public Boolean allowRentals;
        @Nullable public Boolean allowForeignPurchase;
        @Nullable public Boolean allowForeignRental;
        @Nullable public Integer saleTaxBps;
        @Nullable public Integer rentalTaxBps;
        @Nullable public Long rentCap;
        @Nullable public Boolean allowPublicHousing;
        @Nullable public Boolean allowFreeHousing;
        @Nullable public Boolean requireGovApprovalSales;
        @Nullable public Boolean allowPrivateProductive;

        public boolean isEmpty() {
            return allowSales == null && allowProductiveSales == null && allowRentals == null
                    && allowForeignPurchase == null && allowForeignRental == null
                    && saleTaxBps == null && rentalTaxBps == null && rentCap == null
                    && allowPublicHousing == null && allowFreeHousing == null
                    && requireGovApprovalSales == null && allowPrivateProductive == null;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (allowSales != null) t.putBoolean("AllowSales", allowSales);
            if (allowProductiveSales != null) t.putBoolean("AllowProdSales", allowProductiveSales);
            if (allowRentals != null) t.putBoolean("AllowRentals", allowRentals);
            if (allowForeignPurchase != null) t.putBoolean("AllowForeignBuy", allowForeignPurchase);
            if (allowForeignRental != null) t.putBoolean("AllowForeignRent", allowForeignRental);
            if (saleTaxBps != null) t.putInt("SaleTaxBps", saleTaxBps);
            if (rentalTaxBps != null) t.putInt("RentTaxBps", rentalTaxBps);
            if (rentCap != null) t.putLong("RentCap", rentCap);
            if (allowPublicHousing != null) t.putBoolean("AllowPubHousing", allowPublicHousing);
            if (allowFreeHousing != null) t.putBoolean("AllowFreeHousing", allowFreeHousing);
            if (requireGovApprovalSales != null) t.putBoolean("ReqGovSales", requireGovApprovalSales);
            if (allowPrivateProductive != null) t.putBoolean("AllowPrivProd", allowPrivateProductive);
            return t;
        }

        public static AdminPolicyOverride load(CompoundTag t) {
            AdminPolicyOverride o = new AdminPolicyOverride();
            if (t.contains("AllowSales")) o.allowSales = t.getBoolean("AllowSales");
            if (t.contains("AllowProdSales")) o.allowProductiveSales = t.getBoolean("AllowProdSales");
            if (t.contains("AllowRentals")) o.allowRentals = t.getBoolean("AllowRentals");
            if (t.contains("AllowForeignBuy")) o.allowForeignPurchase = t.getBoolean("AllowForeignBuy");
            if (t.contains("AllowForeignRent")) o.allowForeignRental = t.getBoolean("AllowForeignRent");
            if (t.contains("SaleTaxBps")) o.saleTaxBps = t.getInt("SaleTaxBps");
            if (t.contains("RentTaxBps")) o.rentalTaxBps = t.getInt("RentTaxBps");
            if (t.contains("RentCap")) o.rentCap = t.getLong("RentCap");
            if (t.contains("AllowPubHousing")) o.allowPublicHousing = t.getBoolean("AllowPubHousing");
            if (t.contains("AllowFreeHousing")) o.allowFreeHousing = t.getBoolean("AllowFreeHousing");
            if (t.contains("ReqGovSales")) o.requireGovApprovalSales = t.getBoolean("ReqGovSales");
            if (t.contains("AllowPrivProd")) o.allowPrivateProductive = t.getBoolean("AllowPrivProd");
            return o;
        }
    }

    /** Collective membership & configurable per-member permissions. */
    public static final class CollectiveState {
        public String collectiveName = "";
        public final Map<UUID, CollectiveRole> members = new LinkedHashMap<>();
        public final Map<UUID, EnumSet<PropertyPerm>> customPerms = new LinkedHashMap<>();
        public final Map<UUID, Long> pendingInvites = new LinkedHashMap<>();

        public boolean isMember(@Nullable UUID playerId) {
            return playerId != null && members.containsKey(playerId);
        }

        public boolean hasPerm(@Nullable UUID playerId, PropertyPerm perm) {
            if (playerId == null || perm == null) return false;
            CollectiveRole role = members.get(playerId);
            if (role == null) return false;
            if (role == CollectiveRole.DIRECTOR) return true;
            EnumSet<PropertyPerm> custom = customPerms.get(playerId);
            if (custom != null) return custom.contains(perm);
            return role.defaultPerms().contains(perm);
        }

        public boolean isManagerOrDirector(@Nullable UUID playerId) {
            CollectiveRole role = playerId == null ? null : members.get(playerId);
            return role == CollectiveRole.DIRECTOR || role == CollectiveRole.MANAGER;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Name", collectiveName == null ? "" : collectiveName);
            ListTag ml = new ListTag();
            for (var e : members.entrySet()) {
                CompoundTag row = new CompoundTag();
                row.putUUID("Id", e.getKey());
                row.putString("Role", e.getValue().name());
                EnumSet<PropertyPerm> custom = customPerms.get(e.getKey());
                if (custom != null) {
                    ListTag pl = new ListTag();
                    for (PropertyPerm p : custom) pl.add(StringTag.valueOf(p.name()));
                    row.put("Perms", pl);
                }
                ml.add(row);
            }
            t.put("Members", ml);
            ListTag il = new ListTag();
            for (var e : pendingInvites.entrySet()) {
                CompoundTag row = new CompoundTag();
                row.putUUID("Id", e.getKey());
                row.putLong("At", e.getValue());
                il.add(row);
            }
            t.put("Invites", il);
            return t;
        }

        public static CollectiveState load(CompoundTag t) {
            CollectiveState c = new CollectiveState();
            c.collectiveName = t.getString("Name");
            for (Tag raw : t.getList("Members", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) raw;
                if (!row.hasUUID("Id")) continue;
                UUID id = row.getUUID("Id");
                CollectiveRole role = CollectiveRole.parse(row.getString("Role"));
                if (role == null) role = CollectiveRole.MEMBER;
                c.members.put(id, role);
                if (row.contains("Perms", Tag.TAG_LIST)) {
                    EnumSet<PropertyPerm> set = EnumSet.noneOf(PropertyPerm.class);
                    for (Tag pt : row.getList("Perms", Tag.TAG_STRING)) {
                        PropertyPerm pp = PropertyPerm.parse(pt.getAsString());
                        if (pp != null) set.add(pp);
                    }
                    c.customPerms.put(id, set);
                }
            }
            for (Tag raw : t.getList("Invites", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) raw;
                if (row.hasUUID("Id")) c.pendingInvites.put(row.getUUID("Id"), row.getLong("At"));
            }
            return c;
        }
    }

    /** Landlord's configurable rental offer for a parcel. */
    public static final class RentalOffer {
        public boolean listed = false;
        public long rentAmount = 0L;
        public String currency = EconomyApi.REFERENCE;
        public int intervalDays = 7;
        public int durationIntervals = 4;
        public long securityDeposit = 0L;
        public boolean autoRenewAllowed = true;
        public boolean allowForeignTenant = false;
        public boolean useHistoricalCalendar = true;
        public EnumSet<PropertyPerm> tenantPerms = PropertyPerm.defaultTenantPerms();

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putBoolean("Listed", listed);
            t.putLong("Rent", rentAmount);
            t.putString("Currency", currency == null ? EconomyApi.REFERENCE : currency);
            t.putInt("IntervalDays", intervalDays);
            t.putInt("Duration", durationIntervals);
            t.putLong("Deposit", securityDeposit);
            t.putBoolean("AutoRenew", autoRenewAllowed);
            t.putBoolean("Foreign", allowForeignTenant);
            t.putBoolean("HistCal", useHistoricalCalendar);
            ListTag pl = new ListTag();
            for (PropertyPerm p : tenantPerms) pl.add(StringTag.valueOf(p.name()));
            t.put("Perms", pl);
            return t;
        }

        public static RentalOffer load(CompoundTag t) {
            RentalOffer o = new RentalOffer();
            o.listed = t.getBoolean("Listed");
            o.rentAmount = Math.max(0L, t.getLong("Rent"));
            o.currency = t.getString("Currency");
            if (o.currency.isBlank()) o.currency = EconomyApi.REFERENCE;
            o.intervalDays = Math.max(1, t.contains("IntervalDays") ? t.getInt("IntervalDays") : 7);
            o.durationIntervals = Math.max(1, t.contains("Duration") ? t.getInt("Duration") : 4);
            o.securityDeposit = Math.max(0L, t.getLong("Deposit"));
            o.autoRenewAllowed = !t.contains("AutoRenew") || t.getBoolean("AutoRenew");
            o.allowForeignTenant = t.getBoolean("Foreign");
            o.useHistoricalCalendar = !t.contains("HistCal") || t.getBoolean("HistCal");
            if (t.contains("Perms", Tag.TAG_LIST)) {
                EnumSet<PropertyPerm> set = EnumSet.noneOf(PropertyPerm.class);
                for (Tag pt : t.getList("Perms", Tag.TAG_STRING)) {
                    PropertyPerm pp = PropertyPerm.parse(pt.getAsString());
                    if (pp != null) set.add(pp);
                }
                if (!set.isEmpty()) o.tenantPerms = set;
            }
            return o;
        }
    }

    /** Persistent active, grace-period, or recently-expired rental contract (with belonging-retrieval safety). */
    public static final class RentalContract {
        public UUID contractId = UUID.randomUUID();
        public UUID parcelId;
        public OwnershipModel landlordModel = OwnershipModel.PRIVATE;
        public UUID landlordId;
        public UUID tenantId;
        public long rentAmount = 0L;
        public String currency = EconomyApi.REFERENCE;
        public int intervalDays = 7;
        public int totalIntervals = 4;
        public int intervalsPaid = 0;
        public long securityDepositHeld = 0L;
        public boolean autoRenewAuthorized = false;
        public boolean useHistoricalCalendar = true;
        public EnumSet<PropertyPerm> tenantPerms = PropertyPerm.defaultTenantPerms();
        public long startedAtMs = 0L;
        public long nextDueAtMs = 0L;
        public long nextDueHistDay = UNSET_HIST_DAY;
        public long graceEndsAtMs = 0L;
        public long graceEndsHistDay = UNSET_HIST_DAY;
        public long retrievalEndsAtMs = 0L;
        public long unpaidArrears = 0L;
        public long lastReminderKey = Long.MIN_VALUE;
        public RentalStatus status = RentalStatus.ACTIVE;
        public final List<String> paymentHistory = new ArrayList<>();

        public boolean isLiveLease() {
            return status == RentalStatus.ACTIVE || status == RentalStatus.GRACE;
        }

        public boolean inRetrievalWindow(long nowMs) {
            return (status == RentalStatus.EXPIRED || status == RentalStatus.TERMINATED)
                    && retrievalEndsAtMs > nowMs;
        }

        public void appendPaymentLog(String line) {
            if (line == null || line.isBlank()) return;
            paymentHistory.add(0, line);
            while (paymentHistory.size() > 24) {
                paymentHistory.remove(paymentHistory.size() - 1);
            }
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", contractId);
            if (parcelId != null) t.putUUID("Parcel", parcelId);
            t.putString("LandlordModel", landlordModel.name());
            if (landlordId != null) t.putUUID("Landlord", landlordId);
            if (tenantId != null) t.putUUID("Tenant", tenantId);
            t.putLong("Rent", rentAmount);
            t.putString("Currency", currency == null ? EconomyApi.REFERENCE : currency);
            t.putInt("IntervalDays", intervalDays);
            t.putInt("TotalIntervals", totalIntervals);
            t.putInt("PaidIntervals", intervalsPaid);
            t.putLong("DepositHeld", securityDepositHeld);
            t.putBoolean("AutoRenew", autoRenewAuthorized);
            t.putBoolean("HistCal", useHistoricalCalendar);
            ListTag pl = new ListTag();
            for (PropertyPerm p : tenantPerms) pl.add(StringTag.valueOf(p.name()));
            t.put("Perms", pl);
            t.putLong("Started", startedAtMs);
            t.putLong("NextDueMs", nextDueAtMs);
            if (nextDueHistDay != UNSET_HIST_DAY) t.putLong("NextDueHist", nextDueHistDay);
            t.putLong("GraceMs", graceEndsAtMs);
            if (graceEndsHistDay != UNSET_HIST_DAY) t.putLong("GraceHist", graceEndsHistDay);
            t.putLong("RetrieveMs", retrievalEndsAtMs);
            t.putLong("Arrears", unpaidArrears);
            if (lastReminderKey != Long.MIN_VALUE) t.putLong("LastRem", lastReminderKey);
            t.putString("Status", status.name());
            ListTag hl = new ListTag();
            for (String s : paymentHistory) hl.add(StringTag.valueOf(s));
            t.put("PayHist", hl);
            return t;
        }

        public static RentalContract load(CompoundTag t) {
            RentalContract c = new RentalContract();
            if (t.hasUUID("Id")) c.contractId = t.getUUID("Id");
            if (t.hasUUID("Parcel")) c.parcelId = t.getUUID("Parcel");
            OwnershipModel lm = OwnershipModel.parse(t.getString("LandlordModel"));
            if (lm != null) c.landlordModel = lm;
            if (t.hasUUID("Landlord")) c.landlordId = t.getUUID("Landlord");
            if (t.hasUUID("Tenant")) c.tenantId = t.getUUID("Tenant");
            c.rentAmount = Math.max(0L, t.getLong("Rent"));
            c.currency = t.getString("Currency");
            if (c.currency.isBlank()) c.currency = EconomyApi.REFERENCE;
            c.intervalDays = Math.max(1, t.getInt("IntervalDays"));
            c.totalIntervals = Math.max(1, t.getInt("TotalIntervals"));
            c.intervalsPaid = Math.max(0, t.getInt("PaidIntervals"));
            c.securityDepositHeld = Math.max(0L, t.getLong("DepositHeld"));
            c.autoRenewAuthorized = t.getBoolean("AutoRenew");
            c.useHistoricalCalendar = !t.contains("HistCal") || t.getBoolean("HistCal");
            if (t.contains("Perms", Tag.TAG_LIST)) {
                EnumSet<PropertyPerm> set = EnumSet.noneOf(PropertyPerm.class);
                for (Tag pt : t.getList("Perms", Tag.TAG_STRING)) {
                    PropertyPerm pp = PropertyPerm.parse(pt.getAsString());
                    if (pp != null) set.add(pp);
                }
                if (!set.isEmpty()) c.tenantPerms = set;
            }
            c.startedAtMs = t.getLong("Started");
            c.nextDueAtMs = t.getLong("NextDueMs");
            c.nextDueHistDay = t.contains("NextDueHist", Tag.TAG_LONG) ? t.getLong("NextDueHist") : UNSET_HIST_DAY;
            c.graceEndsAtMs = t.getLong("GraceMs");
            c.graceEndsHistDay = t.contains("GraceHist", Tag.TAG_LONG) ? t.getLong("GraceHist") : UNSET_HIST_DAY;
            c.retrievalEndsAtMs = t.getLong("RetrieveMs");
            c.unpaidArrears = Math.max(0L, t.getLong("Arrears"));
            c.lastReminderKey = t.contains("LastRem", Tag.TAG_LONG) ? t.getLong("LastRem") : Long.MIN_VALUE;
            c.status = RentalStatus.parse(t.getString("Status"));
            for (Tag raw : t.getList("PayHist", Tag.TAG_STRING)) {
                c.paymentHistory.add(raw.getAsString());
            }
            return c;
        }
    }

    /** Public housing or public/collective usage allocation preserving institutional legal ownership. */
    public static final class PublicAllocation {
        public UUID allocationId = UUID.randomUUID();
        public UUID recipientId;
        public AllocationMode mode = AllocationMode.FREE_HOUSING;
        public long dailySubsidy = 0L;
        public String currency = EconomyApi.REFERENCE;
        public boolean subsidyFunded = true;
        public long lastSubsidyDay = Long.MIN_VALUE;
        public UUID grantedBy;
        public long grantedAtMs = 0L;
        public long expiresAtMs = 0L; // 0 = revocable/permanent
        public boolean active = true;
        public EnumSet<PropertyPerm> perms = PropertyPerm.defaultPublicHousingPerms();
        public String notes = "";

        public boolean isCurrentlyActive(long nowMs) {
            return active && recipientId != null && (expiresAtMs <= 0L || nowMs < expiresAtMs);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", allocationId);
            if (recipientId != null) t.putUUID("Recipient", recipientId);
            t.putString("Mode", mode.name());
            t.putLong("Subsidy", dailySubsidy);
            t.putString("Currency", currency == null ? EconomyApi.REFERENCE : currency);
            t.putBoolean("Funded", subsidyFunded);
            if (lastSubsidyDay != Long.MIN_VALUE) t.putLong("LastSubDay", lastSubsidyDay);
            if (grantedBy != null) t.putUUID("GrantedBy", grantedBy);
            t.putLong("GrantedAt", grantedAtMs);
            t.putLong("ExpiresAt", expiresAtMs);
            t.putBoolean("Active", active);
            ListTag pl = new ListTag();
            for (PropertyPerm p : perms) pl.add(StringTag.valueOf(p.name()));
            t.put("Perms", pl);
            t.putString("Notes", notes == null ? "" : notes);
            return t;
        }

        public static PublicAllocation load(CompoundTag t) {
            PublicAllocation a = new PublicAllocation();
            if (t.hasUUID("Id")) a.allocationId = t.getUUID("Id");
            if (t.hasUUID("Recipient")) a.recipientId = t.getUUID("Recipient");
            AllocationMode m = AllocationMode.parse(t.getString("Mode"));
            if (m != null) a.mode = m;
            a.dailySubsidy = Math.max(0L, t.getLong("Subsidy"));
            a.currency = t.getString("Currency");
            if (a.currency.isBlank()) a.currency = EconomyApi.REFERENCE;
            a.subsidyFunded = !t.contains("Funded") || t.getBoolean("Funded");
            a.lastSubsidyDay = t.contains("LastSubDay", Tag.TAG_LONG) ? t.getLong("LastSubDay") : Long.MIN_VALUE;
            if (t.hasUUID("GrantedBy")) a.grantedBy = t.getUUID("GrantedBy");
            a.grantedAtMs = t.getLong("GrantedAt");
            a.expiresAtMs = t.getLong("ExpiresAt");
            a.active = t.getBoolean("Active");
            if (t.contains("Perms", Tag.TAG_LIST)) {
                EnumSet<PropertyPerm> set = EnumSet.noneOf(PropertyPerm.class);
                for (Tag pt : t.getList("Perms", Tag.TAG_STRING)) {
                    PropertyPerm pp = PropertyPerm.parse(pt.getAsString());
                    if (pp != null) set.add(pp);
                }
                if (!set.isEmpty()) a.perms = set;
            }
            a.notes = t.getString("Notes");
            return a;
        }
    }

    /** Optional government pre-approval token for sales under centralized oversight policies. */
    public static final class SaleApproval {
        public UUID approvedBuyerId; // null = approved for any eligible buyer
        public UUID approvedBy;
        public long approvedAtMs;
        public long expiresAtMs;

        public boolean matches(UUID buyerId, long nowMs) {
            return nowMs <= expiresAtMs && (approvedBuyerId == null || approvedBuyerId.equals(buyerId));
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (approvedBuyerId != null) t.putUUID("Buyer", approvedBuyerId);
            if (approvedBy != null) t.putUUID("By", approvedBy);
            t.putLong("At", approvedAtMs);
            t.putLong("Exp", expiresAtMs);
            return t;
        }

        public static SaleApproval load(CompoundTag t) {
            SaleApproval s = new SaleApproval();
            if (t.hasUUID("Buyer")) s.approvedBuyerId = t.getUUID("Buyer");
            if (t.hasUUID("By")) s.approvedBy = t.getUUID("By");
            s.approvedAtMs = t.getLong("At");
            s.expiresAtMs = t.getLong("Exp");
            return s;
        }
    }

    /** Functional configuration & operational state per existing Parcel.Kind. */
    public static final class PlotFunctionConfig {
        // EMBASSY
        @Nullable public UUID embassyNationId;
        @Nullable public UUID ambassadorId;
        public String missionTitle = "";
        public boolean diplomaticAccessOpen = true;

        // INN
        public long innLodgingFee = 15L;
        public String innCurrency = EconomyApi.REFERENCE;
        public int innStayHours = 24;
        public final Map<UUID, Long> innGuests = new LinkedHashMap<>();

        // PUBLIC
        public PublicServiceType publicServiceType = PublicServiceType.CIVIC_HALL;
        public long publicDailyUpkeep = 20L;
        public String publicUpkeepCurrency = EconomyApi.REFERENCE;
        public boolean publicServiceFunded = true;
        public long publicLastFundedDay = Long.MIN_VALUE;
        public boolean publicOpenAccess = true;

        // ARENA
        public boolean arenaPvpEnabled = true;
        public boolean arenaKeepInventory = true;
        public boolean arenaNonLethalDuel = true;
        public boolean arenaRequireOptIn = false;
        public final Set<UUID> arenaParticipants = new LinkedHashSet<>();

        // WILDS
        public boolean wildsHarvestTimber = true;
        public boolean wildsHarvestFlora = true;
        public boolean wildsHarvestStoneOre = false;
        public boolean wildsPermitRequired = false;
        public final Set<UUID> wildsPermits = new LinkedHashSet<>();

        // BANK
        public String bankBranchName = "";
        public boolean bankDepositWithdrawEnabled = true;
        public boolean bankExchangeEnabled = true;
        public int bankServiceFeeBps = 0;

        // STATION
        public StationMode stationMode = StationMode.RAIL;
        public String stationRouteTag = "";
        public long stationTicketFee = 0L;
        public String stationCurrency = EconomyApi.REFERENCE;
        public boolean stationCargoEnabled = true;
        @Nullable public ResourceLocation stationDepotDim;
        @Nullable public BlockPos stationDepotPos;

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (embassyNationId != null) t.putUUID("EmbNation", embassyNationId);
            if (ambassadorId != null) t.putUUID("EmbAmb", ambassadorId);
            if (!missionTitle.isEmpty()) t.putString("EmbTitle", missionTitle);
            t.putBoolean("EmbOpen", diplomaticAccessOpen);

            t.putLong("InnFee", innLodgingFee);
            t.putString("InnCur", innCurrency == null ? EconomyApi.REFERENCE : innCurrency);
            t.putInt("InnHours", innStayHours);
            if (!innGuests.isEmpty()) {
                ListTag gl = new ListTag();
                for (var e : innGuests.entrySet()) {
                    CompoundTag row = new CompoundTag();
                    row.putUUID("Id", e.getKey());
                    row.putLong("Exp", e.getValue());
                    gl.add(row);
                }
                t.put("InnGuests", gl);
            }

            t.putString("PubType", publicServiceType.name());
            t.putLong("PubUpkeep", publicDailyUpkeep);
            t.putString("PubCur", publicUpkeepCurrency == null ? EconomyApi.REFERENCE : publicUpkeepCurrency);
            t.putBoolean("PubFunded", publicServiceFunded);
            if (publicLastFundedDay != Long.MIN_VALUE) t.putLong("PubDay", publicLastFundedDay);
            t.putBoolean("PubOpen", publicOpenAccess);

            t.putBoolean("ArenaPvp", arenaPvpEnabled);
            t.putBoolean("ArenaKeepInv", arenaKeepInventory);
            t.putBoolean("ArenaNonLethal", arenaNonLethalDuel);
            t.putBoolean("ArenaOptIn", arenaRequireOptIn);
            if (!arenaParticipants.isEmpty()) {
                ListTag al = new ListTag();
                for (UUID u : arenaParticipants) al.add(NbtUtils.createUUID(u));
                t.put("ArenaParts", al);
            }

            t.putBoolean("WildsTimber", wildsHarvestTimber);
            t.putBoolean("WildsFlora", wildsHarvestFlora);
            t.putBoolean("WildsStone", wildsHarvestStoneOre);
            t.putBoolean("WildsPermitReq", wildsPermitRequired);
            if (!wildsPermits.isEmpty()) {
                ListTag wl = new ListTag();
                for (UUID u : wildsPermits) wl.add(NbtUtils.createUUID(u));
                t.put("WildsPermits", wl);
            }

            if (!bankBranchName.isEmpty()) t.putString("BankName", bankBranchName);
            t.putBoolean("BankDepWdr", bankDepositWithdrawEnabled);
            t.putBoolean("BankExch", bankExchangeEnabled);
            t.putInt("BankFeeBps", bankServiceFeeBps);

            t.putString("StaMode", stationMode.name());
            if (!stationRouteTag.isEmpty()) t.putString("StaRoute", stationRouteTag);
            t.putLong("StaFee", stationTicketFee);
            t.putString("StaCur", stationCurrency == null ? EconomyApi.REFERENCE : stationCurrency);
            t.putBoolean("StaCargo", stationCargoEnabled);
            if (stationDepotDim != null && stationDepotPos != null) {
                t.putString("StaDepotDim", stationDepotDim.toString());
                t.putLong("StaDepotPos", stationDepotPos.asLong());
            }
            return t;
        }

        public static PlotFunctionConfig load(CompoundTag t) {
            PlotFunctionConfig f = new PlotFunctionConfig();
            if (t.hasUUID("EmbNation")) f.embassyNationId = t.getUUID("EmbNation");
            if (t.hasUUID("EmbAmb")) f.ambassadorId = t.getUUID("EmbAmb");
            f.missionTitle = t.getString("EmbTitle");
            f.diplomaticAccessOpen = !t.contains("EmbOpen") || t.getBoolean("EmbOpen");

            f.innLodgingFee = t.contains("InnFee") ? Math.max(0L, t.getLong("InnFee")) : 15L;
            f.innCurrency = t.getString("InnCur");
            if (f.innCurrency.isBlank()) f.innCurrency = EconomyApi.REFERENCE;
            f.innStayHours = t.contains("InnHours") ? Math.max(1, t.getInt("InnHours")) : 24;
            for (Tag raw : t.getList("InnGuests", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) raw;
                if (row.hasUUID("Id")) f.innGuests.put(row.getUUID("Id"), row.getLong("Exp"));
            }

            f.publicServiceType = PublicServiceType.parse(t.getString("PubType"));
            f.publicDailyUpkeep = t.contains("PubUpkeep") ? Math.max(0L, t.getLong("PubUpkeep")) : PropertyConfig.publicServiceDailyUpkeep();
            f.publicUpkeepCurrency = t.getString("PubCur");
            if (f.publicUpkeepCurrency.isBlank()) f.publicUpkeepCurrency = EconomyApi.REFERENCE;
            f.publicServiceFunded = !t.contains("PubFunded") || t.getBoolean("PubFunded");
            f.publicLastFundedDay = t.contains("PubDay", Tag.TAG_LONG) ? t.getLong("PubDay") : Long.MIN_VALUE;
            f.publicOpenAccess = !t.contains("PubOpen") || t.getBoolean("PubOpen");

            f.arenaPvpEnabled = !t.contains("ArenaPvp") || t.getBoolean("ArenaPvp");
            f.arenaKeepInventory = !t.contains("ArenaKeepInv") || t.getBoolean("ArenaKeepInv");
            f.arenaNonLethalDuel = !t.contains("ArenaNonLethal") || t.getBoolean("ArenaNonLethal");
            f.arenaRequireOptIn = t.getBoolean("ArenaOptIn");
            for (Tag raw : t.getList("ArenaParts", Tag.TAG_INT_ARRAY)) f.arenaParticipants.add(NbtUtils.loadUUID(raw));

            f.wildsHarvestTimber = !t.contains("WildsTimber") || t.getBoolean("WildsTimber");
            f.wildsHarvestFlora = !t.contains("WildsFlora") || t.getBoolean("WildsFlora");
            f.wildsHarvestStoneOre = t.getBoolean("WildsStone");
            f.wildsPermitRequired = t.getBoolean("WildsPermitReq");
            for (Tag raw : t.getList("WildsPermits", Tag.TAG_INT_ARRAY)) f.wildsPermits.add(NbtUtils.loadUUID(raw));

            f.bankBranchName = t.getString("BankName");
            f.bankDepositWithdrawEnabled = !t.contains("BankDepWdr") || t.getBoolean("BankDepWdr");
            f.bankExchangeEnabled = !t.contains("BankExch") || t.getBoolean("BankExch");
            f.bankServiceFeeBps = Math.max(0, Math.min(2000, t.getInt("BankFeeBps")));

            f.stationMode = StationMode.parse(t.getString("StaMode"));
            f.stationRouteTag = t.getString("StaRoute");
            f.stationTicketFee = Math.max(0L, t.getLong("StaFee"));
            f.stationCurrency = t.getString("StaCur");
            if (f.stationCurrency.isBlank()) f.stationCurrency = EconomyApi.REFERENCE;
            f.stationCargoEnabled = !t.contains("StaCargo") || t.getBoolean("StaCargo");
            if (t.contains("StaDepotDim") && t.contains("StaDepotPos", Tag.TAG_LONG)) {
                f.stationDepotDim = ResourceLocation.tryParse(t.getString("StaDepotDim"));
                f.stationDepotPos = BlockPos.of(t.getLong("StaDepotPos"));
            }
            return f;
        }
    }

    /** Audit log entry for sales, rentals, ownership transitions, allocations, and admin actions. */
    public record PropertyHistoryEntry(
            long timestampMs,
            String histDate,
            HistoryCategory category,
            @Nullable UUID actorId,
            @Nullable UUID targetId,
            long amount,
            String currency,
            String summary
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Ts", timestampMs);
            t.putString("HistDate", histDate == null ? "" : histDate);
            t.putString("Cat", category.name());
            if (actorId != null) t.putUUID("Actor", actorId);
            if (targetId != null) t.putUUID("Target", targetId);
            t.putLong("Amt", amount);
            t.putString("Cur", currency == null ? "" : currency);
            t.putString("Sum", summary == null ? "" : summary);
            return t;
        }

        public static PropertyHistoryEntry load(CompoundTag t) {
            return new PropertyHistoryEntry(
                    t.getLong("Ts"),
                    t.getString("HistDate"),
                    HistoryCategory.parse(t.getString("Cat")),
                    t.hasUUID("Actor") ? t.getUUID("Actor") : null,
                    t.hasUUID("Target") ? t.getUUID("Target") : null,
                    t.getLong("Amt"),
                    t.getString("Cur"),
                    t.getString("Sum")
            );
        }
    }

    /** Authoritative governance, market, rental, allocation, and functional metadata for an existing Parcel UUID. */
    public static final class ParcelGovernance {
        public final UUID parcelId;
        public OwnershipModel ownershipModel = OwnershipModel.MUNICIPAL;
        @Nullable public UUID institutionId; // player UUID for PRIVATE, town UUID for MUNICIPAL, nation UUID for STATE, steward UUID for COLLECTIVE
        public CollectiveState collective = new CollectiveState();
        public RentalOffer rentalOffer = new RentalOffer();
        @Nullable public RentalContract activeRental;
        @Nullable public RentalContract retrievalRental; // retained during post-expiry belongings retrieval window
        @Nullable public PublicAllocation allocation;
        @Nullable public SaleApproval saleApproval;
        public PlotFunctionConfig functionConfig = new PlotFunctionConfig();
        public final List<PropertyHistoryEntry> history = new ArrayList<>();
        public boolean migratedFromLegacy = false;
        public long revision = 1L;

        public ParcelGovernance(UUID parcelId) {
            this.parcelId = Objects.requireNonNull(parcelId);
        }

        public void bumpRevision() {
            revision++;
        }

        public void addHistory(PropertyHistoryEntry entry) {
            if (entry == null) return;
            history.add(0, entry);
            int cap = PropertyConfig.maxHistoryEntries();
            while (history.size() > cap) {
                history.remove(history.size() - 1);
            }
        }

        public boolean hasLiveRental() {
            return activeRental != null && activeRental.isLiveLease();
        }

        public boolean hasActiveAllocation(long nowMs) {
            return allocation != null && allocation.isCurrentlyActive(nowMs);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", parcelId);
            t.putString("Model", ownershipModel.name());
            if (institutionId != null) t.putUUID("Inst", institutionId);
            t.put("Collective", collective.save());
            t.put("RentOffer", rentalOffer.save());
            if (activeRental != null) t.put("ActiveRental", activeRental.save());
            if (retrievalRental != null) t.put("RetrievalRental", retrievalRental.save());
            if (allocation != null) t.put("Allocation", allocation.save());
            if (saleApproval != null) t.put("SaleApproval", saleApproval.save());
            t.put("Func", functionConfig.save());
            ListTag hl = new ListTag();
            for (PropertyHistoryEntry e : history) hl.add(e.save());
            t.put("History", hl);
            t.putBoolean("Migrated", migratedFromLegacy);
            t.putLong("Rev", revision);
            return t;
        }

        public static ParcelGovernance load(CompoundTag t) {
            ParcelGovernance g = new ParcelGovernance(t.getUUID("Id"));
            OwnershipModel om = OwnershipModel.parse(t.getString("Model"));
            if (om != null) g.ownershipModel = om;
            if (t.hasUUID("Inst")) g.institutionId = t.getUUID("Inst");
            if (t.contains("Collective", Tag.TAG_COMPOUND)) g.collective = CollectiveState.load(t.getCompound("Collective"));
            if (t.contains("RentOffer", Tag.TAG_COMPOUND)) g.rentalOffer = RentalOffer.load(t.getCompound("RentOffer"));
            if (t.contains("ActiveRental", Tag.TAG_COMPOUND)) g.activeRental = RentalContract.load(t.getCompound("ActiveRental"));
            if (t.contains("RetrievalRental", Tag.TAG_COMPOUND)) g.retrievalRental = RentalContract.load(t.getCompound("RetrievalRental"));
            if (t.contains("Allocation", Tag.TAG_COMPOUND)) g.allocation = PublicAllocation.load(t.getCompound("Allocation"));
            if (t.contains("SaleApproval", Tag.TAG_COMPOUND)) g.saleApproval = SaleApproval.load(t.getCompound("SaleApproval"));
            if (t.contains("Func", Tag.TAG_COMPOUND)) g.functionConfig = PlotFunctionConfig.load(t.getCompound("Func"));
            for (Tag raw : t.getList("History", Tag.TAG_COMPOUND)) g.history.add(PropertyHistoryEntry.load((CompoundTag) raw));
            g.migratedFromLegacy = t.getBoolean("Migrated");
            g.revision = Math.max(1L, t.getLong("Rev"));
            return g;
        }
    }
}
