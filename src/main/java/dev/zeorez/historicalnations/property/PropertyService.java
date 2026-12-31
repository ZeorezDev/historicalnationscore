package dev.zeorez.historicalnations.property;

import com.mojang.authlib.GameProfile;
import dev.zeorez.historicalnations.agriculture.AgricultureBridge;
import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine;
import dev.zeorez.historicalnations.agriculture.FarmEnterpriseType;
import dev.zeorez.historicalnations.agriculture.FarmModels;
import dev.zeorez.historicalnations.api.EconomyApi;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.Banking;
import dev.zeorez.historicalnations.core.EconomyCommands;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.core.WorldRegistry.AccountKind;
import dev.zeorez.historicalnations.industry.IndustryBridge;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.property.PropertyModels.*;
import dev.zeorez.historicalnations.property.PropertyOwnership.CollectiveRole;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import dev.zeorez.historicalnations.shop.ShopService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Single server-authoritative property governance, sale, rental, and public allocation service.
 * Both {@code /plot} / {@code /quarter} commands and {@link PropertyNetwork} GUI actions route here
 * so no command or network packet can bypass national ideological policies, atomic settlement,
 * non-confiscation guarantees, or quarter isolation rules.
 */
public final class PropertyService {
    private static final long REAL_DAY_MS = 86_400_000L;
    private static final long REAL_HOUR_MS = 3_600_000L;
    private static final long APPROVAL_TTL_MS = 24L * REAL_HOUR_MS;

    private PropertyService() {}

    public static final class ResolvedParcel {
        public final Location location;
        public final PropertyBook.Plot plot;
        public final Parcel parcel;
        public final boolean isQuarter;
        public final UUID townId;
        @Nullable public final UUID nationId;
        public final ParcelView view;
        public final ParcelGovernance gov;

        public ResolvedParcel(Location location, PropertyBook.Plot plot, Parcel parcel, boolean isQuarter,
                              UUID townId, @Nullable UUID nationId, ParcelView view, ParcelGovernance gov) {
            this.location = location;
            this.plot = plot;
            this.parcel = parcel;
            this.isQuarter = isQuarter;
            this.townId = townId;
            this.nationId = nationId;
            this.view = view;
            this.gov = gov;
        }

        public Location location() { return location; }
        public PropertyBook.Plot plot() { return plot; }
        public Parcel parcel() { return parcel; }
        public boolean isQuarter() { return isQuarter; }
        public UUID townId() { return townId; }
        @Nullable public UUID nationId() { return nationId; }
        public ParcelView view() { return view; }
        public ParcelGovernance gov() { return gov; }
    }

    public record SalePreview(
            UUID parcelId,
            String parcelName,
            String kindName,
            OwnershipModel ownershipModel,
            String currentOwnerLabel,
            boolean listed,
            long basePrice,
            String currency,
            int saleTaxBps,
            long saleTax,
            long totalCost,
            boolean hasActiveRental,
            boolean requiresGovApproval,
            boolean govApproved,
            boolean policyAllowsSale,
            boolean eligible,
            String denialKey,
            long revision
    ) {}

    public static void check(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    // =========================================================================
    // 1. PARCEL RESOLUTION (QUARTER-FIRST, PLOT-SECOND)
    // =========================================================================

    @Nullable
    public static ResolvedParcel resolveEffective(MinecraftServer server, ResourceLocation dim, BlockPos pos) {
        return resolveAt(server, dim, pos, false);
    }

    @Nullable
    public static ResolvedParcel resolveAt(MinecraftServer server, ResourceLocation dim, BlockPos pos, boolean requireQuarter) {
        if (server == null || dim == null || pos == null) return null;
        WorldRegistry data = WorldRegistry.get(server);
        Location loc = PropertyBook.location(dim, pos);
        var link = new TownTerritories(server).verified(loc);
        if (link == null) return null;
        PropertyBook.Plot plot = data.properties.plots.get(loc);
        if (plot == null || plot.unreadable != null) return null;
        Parcel q = plot.quarter(pos);
        if (requireQuarter && q == null) return null;
        Parcel p = q != null ? q : plot.land;
        boolean isQuarter = q != null;
        UUID nationId = data.getTownNation(link.town()).map(Nation::id).orElse(null);
        ParcelView view = p.view(link.town(), loc, data.properties.shared(link.town(), p));
        ParcelGovernance gov = data.propertyMarket.getOrCreate(p.id, p.owner, link.town(), p.kind.name());
        syncOwnershipConsistency(data, p, link.town(), nationId, gov);
        return new ResolvedParcel(loc, plot, p, isQuarter, link.town(), nationId, view, gov);
    }

    @Nullable
    public static ResolvedParcel resolvePlotOnly(MinecraftServer server, ResourceLocation dim, BlockPos pos) {
        if (server == null || dim == null || pos == null) return null;
        WorldRegistry data = WorldRegistry.get(server);
        Location loc = PropertyBook.location(dim, pos);
        var link = new TownTerritories(server).verified(loc);
        if (link == null) return null;
        PropertyBook.Plot plot = data.properties.plots.get(loc);
        if (plot == null || plot.unreadable != null) return null;
        Parcel p = plot.land;
        UUID nationId = data.getTownNation(link.town()).map(Nation::id).orElse(null);
        ParcelView view = p.view(link.town(), loc, data.properties.shared(link.town(), p));
        ParcelGovernance gov = data.propertyMarket.getOrCreate(p.id, p.owner, link.town(), p.kind.name());
        syncOwnershipConsistency(data, p, link.town(), nationId, gov);
        return new ResolvedParcel(loc, plot, p, false, link.town(), nationId, view, gov);
    }

    @Nullable
    public static ResolvedParcel resolveById(MinecraftServer server, WorldRegistry data, UUID parcelId) {
        if (data == null || parcelId == null) return null;
        TownTerritories territories = server != null ? new TownTerritories(server) : null;
        for (var entry : data.properties.plots.entrySet()) {
            Location loc = entry.getKey();
            PropertyBook.Plot plot = entry.getValue();
            if (plot == null || plot.unreadable != null) continue;
            var link = territories != null ? territories.verified(loc) : data.territory(loc);
            if (link == null) continue;
            if (parcelId.equals(plot.land.id)) {
                UUID nationId = data.getTownNation(link.town()).map(Nation::id).orElse(null);
                ParcelView view = plot.land.view(link.town(), loc, data.properties.shared(link.town(), plot.land));
                ParcelGovernance gov = data.propertyMarket.getOrCreate(plot.land.id, plot.land.owner, link.town(), plot.land.kind.name());
                syncOwnershipConsistency(data, plot.land, link.town(), nationId, gov);
                return new ResolvedParcel(loc, plot, plot.land, false, link.town(), nationId, view, gov);
            }
            for (Parcel q : plot.quarters) {
                if (parcelId.equals(q.id)) {
                    UUID nationId = data.getTownNation(link.town()).map(Nation::id).orElse(null);
                    ParcelView view = q.view(link.town(), loc, data.properties.shared(link.town(), q));
                    ParcelGovernance gov = data.propertyMarket.getOrCreate(q.id, q.owner, link.town(), q.kind.name());
                    syncOwnershipConsistency(data, q, link.town(), nationId, gov);
                    return new ResolvedParcel(loc, plot, q, true, link.town(), nationId, view, gov);
                }
            }
        }
        return null;
    }

    /** Shared ownership consistency check keeping Parcel.owner, FARM enterprises, and INDUSTRIAL factories aligned. */
    static void syncOwnershipConsistency(WorldRegistry data, Parcel parcel, UUID townId, @Nullable UUID nationId, ParcelGovernance gov) {
        if (parcel.kind == Parcel.Kind.FARM) {
            FarmModels.FarmEnterprise ent = data.agriculture.enterpriseForParcel(parcel.id);
            if (ent != null && ent.active) {
                OwnershipModel fromFarm = OwnershipModel.fromFarmEnterpriseType(ent.type);
                if (gov.ownershipModel != fromFarm) {
                    gov.ownershipModel = fromFarm;
                    gov.institutionId = ent.ownerId != null ? ent.ownerId : townId;
                }
                return;
            }
        }
        if (gov.ownershipModel == OwnershipModel.PRIVATE && parcel.owner == null) {
            gov.ownershipModel = OwnershipModel.MUNICIPAL;
            gov.institutionId = townId;
        } else if (gov.ownershipModel == OwnershipModel.MUNICIPAL && parcel.owner != null) {
            gov.ownershipModel = OwnershipModel.PRIVATE;
            gov.institutionId = parcel.owner;
        } else if (gov.ownershipModel == OwnershipModel.STATE) {
            gov.institutionId = nationId != null ? nationId : townId;
        } else if (gov.ownershipModel == OwnershipModel.MUNICIPAL) {
            gov.institutionId = townId;
        } else if (gov.ownershipModel == OwnershipModel.PRIVATE) {
            gov.institutionId = parcel.owner;
        }
    }

    // =========================================================================
    // 2. AUTHORITY & PERMISSION CHECKS
    // =========================================================================

    public static boolean isTownOfficial(WorldRegistry data, UUID townId, @Nullable UUID actor) {
        if (data == null || townId == null || actor == null) return false;
        Town t = data.getTownById(townId).orElse(null);
        return t != null && (actor.equals(t.mayor()) || actor.equals(data.deputy(townId)));
    }

    public static boolean isNationOfficial(WorldRegistry data, @Nullable UUID nationId, @Nullable UUID actor) {
        if (data == null || nationId == null || actor == null) return false;
        Nation n = data.getNationById(nationId).orElse(null);
        return n != null && actor.equals(data.leader(n));
    }

    /** True if actor has legal management authority over the parcel (NEVER grants tenant or allocatee ownership control!). */
    public static boolean canManageParcel(WorldRegistry data, ResolvedParcel rp, @Nullable UUID actor, boolean isAdmin) {
        if (isAdmin) return true;
        if (data == null || rp == null || actor == null) return false;
        return switch (rp.gov.ownershipModel) {
            case PRIVATE -> actor.equals(rp.parcel.owner) || isTownOfficial(data, rp.townId, actor);
            case MUNICIPAL -> isTownOfficial(data, rp.townId, actor);
            case STATE -> isNationOfficial(data, rp.nationId, actor) || isTownOfficial(data, rp.townId, actor);
            case COLLECTIVE -> rp.gov.collective.isManagerOrDirector(actor)
                    || (rp.parcel.owner != null && actor.equals(rp.parcel.owner))
                    || isTownOfficial(data, rp.townId, actor);
        };
    }

    /** Strictly true if actor may sell or change legal ownership (narrower than general management: prevents mayor confiscating private land). */
    public static boolean canSellOrTransfer(WorldRegistry data, ResolvedParcel rp, @Nullable UUID actor, boolean isAdmin) {
        if (isAdmin) return true;
        if (data == null || rp == null || actor == null) return false;
        return switch (rp.gov.ownershipModel) {
            case PRIVATE -> actor.equals(rp.parcel.owner);
            case MUNICIPAL -> isTownOfficial(data, rp.townId, actor);
            case STATE -> isNationOfficial(data, rp.nationId, actor);
            case COLLECTIVE -> rp.gov.collective.members.get(actor) == CollectiveRole.DIRECTOR
                    || (rp.parcel.owner != null && actor.equals(rp.parcel.owner))
                    || (rp.parcel.owner == null && isTownOfficial(data, rp.townId, actor));
        };
    }

    public static boolean canManageRentals(WorldRegistry data, ResolvedParcel rp, @Nullable UUID actor, boolean isAdmin) {
        if (canManageParcel(data, rp, actor, isAdmin)) return true;
        return rp.gov.ownershipModel == OwnershipModel.COLLECTIVE
                && rp.gov.collective.hasPerm(actor, PropertyPerm.MANAGE_RENTALS);
    }

    public static boolean canManageFunction(WorldRegistry data, ResolvedParcel rp, @Nullable UUID actor, boolean isAdmin) {
        if (canManageParcel(data, rp, actor, isAdmin)) return true;
        if (rp.gov.ownershipModel == OwnershipModel.COLLECTIVE
                && rp.gov.collective.hasPerm(actor, PropertyPerm.MANAGE_FUNCTION)) return true;
        if (rp.parcel.kind == Parcel.Kind.EMBASSY && actor != null && actor.equals(rp.gov.functionConfig.ambassadorId)) {
            return true;
        }
        return false;
    }

    // =========================================================================
    // 3. OWNERSHIP MODEL TRANSITIONS (SHARED WITH FARM & INDUSTRIAL)
    // =========================================================================

    public static void changeOwnershipModel(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            OwnershipModel targetModel,
            @Nullable String collectiveName
    ) {
        check(PropertyConfig.enabled(), "Property governance system is disabled.");
        check(rp != null && targetModel != null, "Invalid parcel or ownership model.");
        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);

        if (!isAdmin) {
            check(policy.permitsOwnership(rp.parcel.kind.name(), targetModel),
                    "National ideology policy (" + policy.ideologyId() + ") does not permit " + targetModel.name()
                            + " ownership for " + rp.parcel.kind.name() + " plots.");
        }
        if (rp.parcel.kind == Parcel.Kind.JAIL && (targetModel == OwnershipModel.PRIVATE || targetModel == OwnershipModel.COLLECTIVE) && !isAdmin) {
            throw new IllegalArgumentException("Protected JAIL facilities must remain Municipal or State property.");
        }

        // Strict non-confiscation check: never confiscate private player land without owner action!
        UUID curOwner = rp.parcel.owner;
        boolean isOwner = curOwner != null && curOwner.equals(actor);
        boolean isTownOff = isTownOfficial(data, rp.townId, actor);
        boolean isNatOff = isNationOfficial(data, rp.nationId, actor);

        if (!isAdmin) {
            if (curOwner != null && !isOwner) {
                throw new IllegalArgumentException("Cannot alter legal ownership of privately owned property without owner consent.");
            }
            switch (targetModel) {
                case PRIVATE -> {
                    if (curOwner == null) {
                        check(isTownOff, "Only town leadership may transfer unowned municipal land to private ownership.");
                    } else {
                        check(isOwner, "Only the legal owner may maintain private ownership.");
                    }
                }
                case MUNICIPAL -> check(isTownOff || isOwner, "Only town leadership or a voluntarily releasing owner may designate Municipal property.");
                case STATE -> {
                    check(rp.nationId != null, "State ownership requires the town to belong to a nation.");
                    check(isNatOff || isTownOff || isOwner, "Only national/town leadership or a voluntarily releasing owner may designate State property.");
                }
                case COLLECTIVE -> check(isOwner || isTownOff || isNatOff,
                        "Only the legal owner or authorized officials may establish Collective property.");
            }
        }

        OwnershipModel prev = rp.gov.ownershipModel;
        rp.gov.ownershipModel = targetModel;

        switch (targetModel) {
            case PRIVATE -> {
                if (rp.parcel.owner == null) rp.parcel.owner = actor;
                rp.gov.institutionId = rp.parcel.owner;
                // Private property cannot hold a public housing allocation
                if (rp.gov.allocation != null) rp.gov.allocation.active = false;
            }
            case MUNICIPAL -> {
                rp.parcel.owner = null;
                rp.gov.institutionId = rp.townId;
            }
            case STATE -> {
                check(rp.nationId != null || isAdmin, "State ownership requires a parent nation.");
                rp.parcel.owner = null;
                rp.gov.institutionId = rp.nationId != null ? rp.nationId : rp.townId;
            }
            case COLLECTIVE -> {
                rp.gov.institutionId = rp.parcel.owner != null ? rp.parcel.owner : actor;
                if (collectiveName != null && !collectiveName.isBlank()) {
                    rp.gov.collective.collectiveName = cleanText(collectiveName, 48);
                } else if (rp.gov.collective.collectiveName.isBlank()) {
                    rp.gov.collective.collectiveName = rp.parcel.name + " Collective";
                }
                rp.gov.collective.members.put(actor, CollectiveRole.DIRECTOR);
                if (rp.parcel.owner != null && !rp.parcel.owner.equals(actor)) {
                    rp.gov.collective.members.putIfAbsent(rp.parcel.owner, CollectiveRole.DIRECTOR);
                }
            }
        }

        // Synchronize FARM enterprise / standalone farm classification seamlessly
        syncFarmOwnershipAfterChange(data, rp, targetModel, actor);

        // Update active rental landlord routing if leased
        if (rp.gov.activeRental != null && rp.gov.activeRental.isLiveLease()) {
            rp.gov.activeRental.landlordModel = targetModel;
            rp.gov.activeRental.landlordId = landlordAccountId(rp);
        }

        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.OWNERSHIP, actor, rp.gov.institutionId, 0L, "",
                prev.name() + " -> " + targetModel.name());
        markParcelMutated(server, data, rp.location);
    }

    private static void syncFarmOwnershipAfterChange(WorldRegistry data, ResolvedParcel rp, OwnershipModel model, UUID actor) {
        if (rp.parcel.kind != Parcel.Kind.FARM) return;
        FarmEnterpriseType targetFarmType = model.toFarmEnterpriseType();
        FarmModels.FarmEnterprise ent = data.agriculture.enterpriseForParcel(rp.parcel.id);
        if (ent != null && ent.active) {
            // Only update enterprise type automatically when this is a single-parcel enterprise to avoid mutating other parcels unexpectedly
            if (ent.parcelIds.size() <= 1) {
                ent.type = targetFarmType;
                ent.ownerId = switch (targetFarmType) {
                    case PRIVATE_FARM -> rp.parcel.owner != null ? rp.parcel.owner : actor;
                    case MUNICIPAL_FARM -> rp.townId;
                    case STATE_FARM -> rp.nationId != null ? rp.nationId : rp.townId;
                    case COLLECTIVE_FARM -> actor;
                };
                data.agriculture.rebuildIndexes();
            }
        } else {
            FarmModels.ParcelFarmMeta meta = new FarmModels.ParcelFarmMeta(rp.parcel.id, targetFarmType);
            meta.classifiedAtMs = System.currentTimeMillis();
            meta.classifiedBy = actor;
            meta.migratedDefault = false;
            data.agriculture.parcelMeta.put(rp.parcel.id, meta);
        }
        AgricultureModifierEngine.invalidateAll();
    }

    public static void transferDirectOwnership(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            UUID recipientId
    ) {
        check(rp != null && recipientId != null, "Invalid transfer target.");
        check(canSellOrTransfer(data, rp, actor, isAdmin), "You do not have authority to transfer legal ownership.");
        check(rp.parcel.kind != Parcel.Kind.JAIL || isAdmin, "Protected JAIL facilities cannot be transferred to private players.");
        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        if (!isAdmin) {
            check(policy.permitsOwnership(rp.parcel.kind.name(), OwnershipModel.PRIVATE),
                    "National property policy restricts private ownership for " + rp.parcel.kind.name() + " plots.");
            check(isBuyerCitizenEligible(data, rp, recipientId, policy),
                    "Recipient is not eligible under town/national property citizenship policy.");
        }
        // Only mutates THIS parcel — never touches child quarters, chests, or unrelated enterprises!
        rp.parcel.assign(recipientId);
        rp.gov.ownershipModel = OwnershipModel.PRIVATE;
        rp.gov.institutionId = recipientId;
        rp.gov.saleApproval = null;
        if (rp.gov.allocation != null) rp.gov.allocation.active = false;
        if (rp.gov.activeRental != null && rp.gov.activeRental.isLiveLease()) {
            rp.gov.activeRental.landlordModel = OwnershipModel.PRIVATE;
            rp.gov.activeRental.landlordId = recipientId;
        }
        syncFarmOwnershipAfterChange(data, rp, OwnershipModel.PRIVATE, recipientId);
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.OWNERSHIP, actor, recipientId, 0L, "",
                "Direct ownership transfer to " + playerName(server, recipientId));
        markParcelMutated(server, data, rp.location);
    }

    // =========================================================================
    // 4. PROPERTY SALE SYSTEM REWORK (ATOMIC, TAXED, IDEMPOTENT, POLICY-ENFORCED)
    // =========================================================================

    public static SalePreview previewSale(MinecraftServer server, WorldRegistry data, @Nullable UUID buyerId, ResolvedParcel rp) {
        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        boolean listed = rp.parcel.price != null;
        long basePrice = listed ? rp.parcel.price : 0L;
        String currency = (rp.parcel.currency == null || rp.parcel.currency.isBlank())
                ? data.officialTownCurrency(rp.townId) : rp.parcel.currency;
        int taxBps = policy.effectiveSaleTaxBps(rp.parcel.kind.name());
        long saleTax = listed ? PropertyPolicyEngine.computeTax(basePrice, taxBps) : 0L;
        long total = basePrice + saleTax;
        boolean hasRental = rp.gov.hasLiveRental();
        boolean reqGov = policy.requireGovApprovalSales() && IdeologicalPropertyPolicy.isProductiveKind(rp.parcel.kind.name());
        boolean govApproved = !reqGov || (rp.gov.saleApproval != null && buyerId != null
                && rp.gov.saleApproval.matches(buyerId, System.currentTimeMillis()));
        boolean policyAllowsSale = policy.permitsSaleForKind(rp.parcel.kind.name())
                && policy.permitsOwnership(rp.parcel.kind.name(), OwnershipModel.PRIVATE);

        boolean eligible = true;
        String denialKey = "";
        if (!listed) {
            eligible = false;
            denialKey = "no_offer";
        } else if (rp.parcel.kind == Parcel.Kind.JAIL) {
            eligible = false;
            denialKey = "municipal_facility";
        } else if (!policyAllowsSale) {
            eligible = false;
            denialKey = "property_policy_sale_restricted";
        } else if (buyerId != null && buyerId.equals(rp.parcel.owner)) {
            eligible = false;
            denialKey = "property_already_owner";
        } else if (buyerId != null && !isBuyerCitizenEligible(data, rp, buyerId, policy)) {
            eligible = false;
            denialKey = "property_foreign_purchase_denied";
        } else if (reqGov && !govApproved) {
            eligible = false;
            denialKey = "property_gov_approval_required";
        } else if (buyerId != null && total > 0L) {
            long bal = data.accountBalance(AccountKind.PLAYER, buyerId, currency);
            if (bal < total) {
                eligible = false;
                denialKey = "insufficient_funds";
            }
        }

        return new SalePreview(
                rp.parcel.id,
                rp.parcel.name,
                rp.parcel.kind.name(),
                rp.gov.ownershipModel,
                ownerDisplayName(server, data, rp),
                listed,
                basePrice,
                currency,
                taxBps,
                saleTax,
                total,
                hasRental,
                reqGov,
                govApproved,
                policyAllowsSale,
                eligible,
                denialKey,
                rp.gov.revision
        );
    }

    public static void listForSale(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            long price,
            @Nullable String currencyCode
    ) {
        check(PropertyConfig.enabled(), "Property market is disabled.");
        check(rp != null, "Parcel not found.");
        check(canSellOrTransfer(data, rp, actor, isAdmin), "Only the legal owner or authorized institution may list this property for sale.");
        check(rp.parcel.kind != Parcel.Kind.JAIL, "Protected JAIL facilities cannot be listed for sale.");
        check(price >= 0L, "Sale price cannot be negative.");

        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        if (!isAdmin) {
            check(policy.permitsSaleForKind(rp.parcel.kind.name()),
                    "National property policy (" + policy.ideologyId() + ") restricts sales of " + rp.parcel.kind.name() + " plots.");
            check(policy.permitsOwnership(rp.parcel.kind.name(), OwnershipModel.PRIVATE),
                    "National property policy does not permit private purchase of " + rp.parcel.kind.name() + " plots.");
        }

        String resolvedCurrency = Banking.get(server).currency(
                (currencyCode == null || currencyCode.isBlank()) ? data.officialTownCurrency(rp.townId) : currencyCode);
        rp.parcel.currency = resolvedCurrency;
        rp.parcel.price = price;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.SALE, actor, null, price, resolvedCurrency,
                "Listed for sale at " + EconomyCommands.format(price, resolvedCurrency));
        markParcelMutated(server, data, rp.location);
    }

    public static void cancelSaleListing(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin) {
        check(rp != null, "Parcel not found.");
        check(canSellOrTransfer(data, rp, actor, isAdmin) || canManageParcel(data, rp, actor, isAdmin),
                "You do not have permission to cancel this listing.");
        rp.parcel.price = null;
        rp.gov.saleApproval = null;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.SALE, actor, null, 0L, "", "Sale listing cancelled");
        markParcelMutated(server, data, rp.location);
    }

    public static void approveSaleByGovernment(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            @Nullable UUID specificBuyerId
    ) {
        check(rp != null, "Parcel not found.");
        check(isAdmin || isNationOfficial(data, rp.nationId, actor) || isTownOfficial(data, rp.townId, actor),
                "Only authorized government officials may approve regulated property sales.");
        SaleApproval app = new SaleApproval();
        app.approvedBuyerId = specificBuyerId;
        app.approvedBy = actor;
        app.approvedAtMs = System.currentTimeMillis();
        app.expiresAtMs = app.approvedAtMs + APPROVAL_TTL_MS;
        rp.gov.saleApproval = app;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.ADMIN, actor, specificBuyerId, 0L, "", "Government sale approval granted");
        markParcelMutated(server, data, rp.location);
    }

    /**
     * Atomically executes a property purchase using idempotency key + optimistic revision lock.
     * Prevents simultaneous double-purchase, duplicate charges, currency minting, and silent child-quarter transfer.
     */
    public static SalePreview purchaseParcel(
            MinecraftServer server,
            WorldRegistry data,
            UUID buyerId,
            ResolvedParcel rp,
            long expectedRevision,
            @Nullable String txRequestId
    ) {
        check(PropertyConfig.enabled(), "Property market is disabled.");
        check(rp != null && buyerId != null, "Invalid purchase request.");
        if (txRequestId != null && !txRequestId.isBlank()) {
            check(!data.propertyMarket.isTransactionProcessed(txRequestId), "Duplicate transaction already processed.");
        }
        if (expectedRevision > 0L && expectedRevision != rp.gov.revision) {
            throw new RuleViolation("property_concurrent_conflict");
        }

        SalePreview preview = previewSale(server, data, buyerId, rp);
        if (!preview.eligible) {
            throw new RuleViolation(preview.denialKey.isEmpty() ? "parcel_manage" : preview.denialKey);
        }

        AccountKind sellerKind = landlordAccountKind(rp);
        UUID sellerAccountId = landlordAccountId(rp);
        AccountKind taxKind = rp.nationId != null ? AccountKind.NATION : AccountKind.TOWN;
        UUID taxRecipientId = rp.nationId != null ? rp.nationId : rp.townId;

        // Atomic multi-leg transfer (pre-validates total = basePrice + saleTax before moving a single unit!)
        Banking.get(server).settlePropertySale(
                buyerId,
                sellerKind,
                sellerAccountId,
                preview.basePrice,
                preview.saleTax,
                preview.saleTax > 0L ? taxKind : null,
                preview.saleTax > 0L ? taxRecipientId : null,
                rp.parcel.id,
                preview.currency
        );

        // Transfer legal ownership ONLY of this parcel (child quarters in rp.plot.quarters are untouched!)
        UUID previousOwner = rp.parcel.owner;
        rp.parcel.assign(buyerId);
        rp.gov.ownershipModel = OwnershipModel.PRIVATE;
        rp.gov.institutionId = buyerId;
        rp.gov.saleApproval = null;
        if (rp.gov.allocation != null) rp.gov.allocation.active = false;
        // Preserve active lease while rebinding landlord to the new owner
        if (rp.gov.activeRental != null && rp.gov.activeRental.isLiveLease()) {
            rp.gov.activeRental.landlordModel = OwnershipModel.PRIVATE;
            rp.gov.activeRental.landlordId = buyerId;
        }
        syncFarmOwnershipAfterChange(data, rp, OwnershipModel.PRIVATE, buyerId);
        rp.gov.bumpRevision();
        if (txRequestId != null && !txRequestId.isBlank()) {
            data.propertyMarket.recordTransactionProcessed(txRequestId);
        }
        addHistory(data, rp, HistoryCategory.SALE, buyerId, previousOwner, preview.totalCost, preview.currency,
                "Purchased by " + playerName(server, buyerId) + " (base " + preview.basePrice + " + tax " + preview.saleTax + " " + preview.currency + ")");
        markParcelMutated(server, data, rp.location);
        return preview;
    }

    // =========================================================================
    // 5. FUNCTIONAL PROPERTY RENTAL SYSTEM (PERSISTENT, ESCROW, GRACE, RETRIEVAL)
    // =========================================================================

    public static void configureRentalOffer(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            boolean listed,
            long rentAmount,
            @Nullable String currencyCode,
            int intervalDays,
            int durationIntervals,
            long securityDeposit,
            boolean autoRenewAllowed,
            boolean allowForeignTenant,
            boolean useHistoricalCalendar,
            @Nullable EnumSet<PropertyPerm> tenantPerms
    ) {
        check(PropertyConfig.enabled(), "Property market is disabled.");
        check(rp != null, "Parcel not found.");
        check(canManageRentals(data, rp, actor, isAdmin), "You do not have permission to configure rentals on this parcel.");
        check(rp.parcel.kind != Parcel.Kind.JAIL, "Protected JAIL facilities cannot be rented.");
        check(rentAmount >= 0L, "Rent price cannot be negative.");
        check(intervalDays >= 1 && intervalDays <= PropertyConfig.maxRentalIntervalDays(),
                "Rental payment interval must be 1–" + PropertyConfig.maxRentalIntervalDays() + " days.");
        check(durationIntervals >= 1 && durationIntervals <= PropertyConfig.maxRentalDurationIntervals(),
                "Rental duration must be 1–" + PropertyConfig.maxRentalDurationIntervals() + " intervals.");
        check(securityDeposit >= 0L, "Security deposit cannot be negative.");

        long maxDep = rentAmount * (long) PropertyConfig.maxDepositMultiplier();
        check(securityDeposit <= maxDep || (rentAmount == 0L && securityDeposit == 0L),
                "Security deposit exceeds server limit (" + PropertyConfig.maxDepositMultiplier() + "x rent).");

        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        if (listed && !isAdmin) {
            check(policy.allowRentals(), "National property policy does not permit property rentals.");
            if (policy.rentCap() > 0L) {
                check(rentAmount <= policy.rentCap(),
                        "Rent exceeds the national rent limit (" + policy.rentCap() + ").");
            }
        }

        String resolvedCurrency = Banking.get(server).currency(
                (currencyCode == null || currencyCode.isBlank()) ? data.officialTownCurrency(rp.townId) : currencyCode);
        RentalOffer offer = rp.gov.rentalOffer;
        offer.listed = listed;
        offer.rentAmount = rentAmount;
        offer.currency = resolvedCurrency;
        offer.intervalDays = intervalDays;
        offer.durationIntervals = durationIntervals;
        offer.securityDeposit = securityDeposit;
        offer.autoRenewAllowed = autoRenewAllowed;
        offer.allowForeignTenant = allowForeignTenant;
        offer.useHistoricalCalendar = useHistoricalCalendar;
        if (tenantPerms != null && !tenantPerms.isEmpty()) {
            // Never allow a tenant offer to grant ownership-level management flags
            EnumSet<PropertyPerm> clean = EnumSet.copyOf(tenantPerms);
            clean.remove(PropertyPerm.MANAGE_RENTALS);
            clean.remove(PropertyPerm.MANAGE_MEMBERS);
            clean.remove(PropertyPerm.MANAGE_FUNCTION);
            if (!clean.isEmpty()) offer.tenantPerms = clean;
        }
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.RENTAL, actor, null, rentAmount, resolvedCurrency,
                listed ? ("Listed for rent: " + EconomyCommands.format(rentAmount, resolvedCurrency) + " / " + intervalDays + "d")
                        : "Rental listing disabled");
        markParcelMutated(server, data, rp.location);
    }

    public static RentalContract acceptRentalOffer(
            MinecraftServer server,
            WorldRegistry data,
            UUID tenantId,
            ResolvedParcel rp,
            boolean autoRenewAuthorized,
            long expectedRevision
    ) {
        check(PropertyConfig.enabled(), "Property market is disabled.");
        check(rp != null && tenantId != null, "Invalid rental request.");
        if (expectedRevision > 0L && expectedRevision != rp.gov.revision) {
            throw new RuleViolation("property_concurrent_conflict");
        }
        RentalOffer offer = rp.gov.rentalOffer;
        check(offer.listed, "This property is not currently offered for rent.");
        check(!rp.gov.hasLiveRental(), "This property already has an active rental agreement.");
        long nowMs = System.currentTimeMillis();
        check(!rp.gov.hasActiveAllocation(nowMs), "This property currently has an active public allocation.");
        check(rp.parcel.kind != Parcel.Kind.JAIL, "Protected JAIL facilities cannot be rented.");
        check(!tenantId.equals(rp.parcel.owner), "You already own this property.");

        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        check(policy.allowRentals(), "National property policy does not permit rentals.");
        if (policy.rentCap() > 0L) {
            check(offer.rentAmount <= policy.rentCap(), "Offer rent exceeds the current national rent limit.");
        }
        check(isTenantCitizenEligible(data, rp, tenantId, offer, policy),
                "You are not eligible to rent this property under national citizenship/foreign rental policy.");

        int taxBps = policy.effectiveRentalTaxBps(rp.parcel.kind.name());
        long rentTax = PropertyPolicyEngine.computeTax(offer.rentAmount, taxBps);
        UUID contractId = UUID.randomUUID();
        AccountKind landlordKind = landlordAccountKind(rp);
        UUID landlordId = landlordAccountId(rp);
        AccountKind taxKind = rp.nationId != null ? AccountKind.NATION : AccountKind.TOWN;
        UUID taxId = rp.nationId != null ? rp.nationId : rp.townId;

        Banking.get(server).settleRentalPayment(
                tenantId,
                landlordKind,
                landlordId,
                offer.rentAmount,
                rentTax,
                rentTax > 0L ? taxKind : null,
                rentTax > 0L ? taxId : null,
                offer.securityDeposit,
                contractId,
                rp.parcel.id,
                offer.currency,
                tenantId.toString()
        );

        long curHistDay = currentHistoricalDay(data);
        RentalContract c = new RentalContract();
        c.contractId = contractId;
        c.parcelId = rp.parcel.id;
        c.landlordModel = rp.gov.ownershipModel;
        c.landlordId = landlordId;
        c.tenantId = tenantId;
        c.rentAmount = offer.rentAmount;
        c.currency = offer.currency;
        c.intervalDays = offer.intervalDays;
        c.totalIntervals = offer.durationIntervals;
        c.intervalsPaid = 1;
        c.securityDepositHeld = offer.securityDeposit;
        c.autoRenewAuthorized = autoRenewAuthorized && offer.autoRenewAllowed;
        c.useHistoricalCalendar = offer.useHistoricalCalendar && PropertyConfig.useHistoricalCalendarRentals();
        c.tenantPerms = EnumSet.copyOf(offer.tenantPerms);
        c.startedAtMs = nowMs;
        c.nextDueAtMs = nowMs + (long) offer.intervalDays * REAL_DAY_MS;
        c.nextDueHistDay = curHistDay + offer.intervalDays;
        c.status = RentalStatus.ACTIVE;
        c.appendPaymentLog(histDateStr(data) + " | Initial rent " + offer.rentAmount + " + tax " + rentTax + " + deposit " + offer.securityDeposit + " " + offer.currency);

        rp.gov.activeRental = c;
        rp.gov.rentalOffer.listed = false;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.RENTAL, tenantId, rp.parcel.owner, offer.rentAmount + rentTax + offer.securityDeposit, offer.currency,
                "Lease signed by " + playerName(server, tenantId) + " (" + offer.durationIntervals + "x" + offer.intervalDays + "d)");
        markParcelMutated(server, data, rp.location);
        return c;
    }

    public static void payRentPeriod(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isSystemAuto) {
        check(rp != null && rp.gov.activeRental != null && rp.gov.activeRental.isLiveLease(), "No active rental contract.");
        RentalContract c = rp.gov.activeRental;
        if (!isSystemAuto) {
            check(actor.equals(c.tenantId), "Only the tenant may pay rent for this contract.");
        }
        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        int taxBps = policy.effectiveRentalTaxBps(rp.parcel.kind.name());
        long dueAmount = c.unpaidArrears > 0L ? c.unpaidArrears : c.rentAmount;
        long rentTax = PropertyPolicyEngine.computeTax(dueAmount, taxBps);
        AccountKind landlordKind = landlordAccountKind(rp);
        UUID landlordId = landlordAccountId(rp);
        AccountKind taxKind = rp.nationId != null ? AccountKind.NATION : AccountKind.TOWN;
        UUID taxId = rp.nationId != null ? rp.nationId : rp.townId;

        Banking.get(server).settleRentalPayment(
                c.tenantId,
                landlordKind,
                landlordId,
                dueAmount,
                rentTax,
                rentTax > 0L ? taxKind : null,
                rentTax > 0L ? taxId : null,
                0L,
                c.contractId,
                rp.parcel.id,
                c.currency,
                isSystemAuto ? "server-auto-rent" : actor.toString()
        );

        long nowMs = System.currentTimeMillis();
        long curHistDay = currentHistoricalDay(data);
        c.intervalsPaid++;
        if (c.intervalsPaid > c.totalIntervals) c.totalIntervals = c.intervalsPaid;
        c.unpaidArrears = 0L;
        c.status = RentalStatus.ACTIVE;
        c.graceEndsAtMs = 0L;
        c.graceEndsHistDay = PropertyModels.UNSET_HIST_DAY;
        c.nextDueAtMs = Math.max(nowMs, c.nextDueAtMs) + (long) c.intervalDays * REAL_DAY_MS;
        c.nextDueHistDay = (c.nextDueHistDay == PropertyModels.UNSET_HIST_DAY ? curHistDay : Math.max(curHistDay, c.nextDueHistDay)) + c.intervalDays;
        c.appendPaymentLog(histDateStr(data) + " | Rent paid " + dueAmount + " + tax " + rentTax + " " + c.currency
                + (isSystemAuto ? " (auto)" : ""));

        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.RENT_PAYMENT, c.tenantId, landlordId, dueAmount + rentTax, c.currency,
                "Rent payment #" + c.intervalsPaid + " (" + EconomyCommands.format(dueAmount, c.currency) + ")");
        markParcelMutated(server, data, rp.location);
    }

    public static void renewRentalLease(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, int extraIntervals) {
        check(rp != null && rp.gov.activeRental != null && rp.gov.activeRental.isLiveLease(), "No active lease to renew.");
        RentalContract c = rp.gov.activeRental;
        check(actor.equals(c.tenantId) || canManageRentals(data, rp, actor, false), "Only tenant or landlord may extend the lease.");
        check(extraIntervals >= 1 && c.totalIntervals + extraIntervals <= PropertyConfig.maxRentalDurationIntervals(),
                "Extension exceeds maximum lease duration.");
        c.totalIntervals += extraIntervals;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.RENTAL, actor, c.tenantId, 0L, c.currency,
                "Lease extended by +" + extraIntervals + " interval(s)");
        markParcelMutated(server, data, rp.location);
    }

    public static void setTenantAutoRenew(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean enabled) {
        check(rp != null && rp.gov.activeRental != null && rp.gov.activeRental.isLiveLease(), "No active lease.");
        RentalContract c = rp.gov.activeRental;
        check(actor.equals(c.tenantId), "Only the tenant may authorize or revoke automatic rent payments.");
        c.autoRenewAuthorized = enabled;
        rp.gov.bumpRevision();
        markParcelMutated(server, data, rp.location);
    }

    /**
     * Cleanly terminates or expires a rental contract:
     * - Settles verified unpaid arrears strictly from held escrow deposit (never negative balances).
     * - Refunds remaining escrow deposit to tenant.
     * - Revokes regular tenant permissions while opening a safe belonging-retrieval window
     *   so tenant chests/items are NEVER deleted or confiscated.
     */
    public static void endRentalContract(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            @Nullable UUID actor,
            boolean isAdmin,
            boolean expiredNaturally,
            String reason
    ) {
        check(rp != null && rp.gov.activeRental != null, "No active rental contract.");
        RentalContract c = rp.gov.activeRental;
        if (!expiredNaturally && !isAdmin && actor != null) {
            boolean isTenant = actor.equals(c.tenantId);
            boolean isLandlord = canManageRentals(data, rp, actor, false);
            check(isTenant || isLandlord, "Only the tenant or authorized landlord may terminate this lease.");
        }

        AccountKind landlordKind = landlordAccountKind(rp);
        UUID landlordId = landlordAccountId(rp);
        long heldBefore = data.accountBalance(AccountKind.ESCROW, c.contractId, c.currency);
        long arrearsForfeit = Math.min(heldBefore, Math.max(0L, c.unpaidArrears));
        long refunded = Math.max(0L, heldBefore - arrearsForfeit);
        if (heldBefore > 0L) {
            Banking.get(server).releaseRentalEscrow(
                    c.contractId, c.tenantId, landlordKind, landlordId,
                    arrearsForfeit, c.currency, actor == null ? "server" : actor.toString());
        }
        c.securityDepositHeld = 0L;
        c.status = expiredNaturally ? RentalStatus.EXPIRED : RentalStatus.TERMINATED;
        c.retrievalEndsAtMs = System.currentTimeMillis() + (long) PropertyConfig.belongingsRetrievalHours() * REAL_HOUR_MS;
        c.appendPaymentLog(histDateStr(data) + " | Lease ended (" + reason + "), deposit refunded: " + refunded + " " + c.currency);

        rp.gov.retrievalRental = c;
        rp.gov.activeRental = null;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.RENTAL, actor, c.tenantId, refunded, c.currency,
                "Lease ended (" + reason + "); belonging retrieval open for " + PropertyConfig.belongingsRetrievalHours() + "h");
        notifyPlayer(server, c.tenantId, Component.translatable("hn.property.msg.lease_ended_retrieval",
                rp.parcel.name, PropertyConfig.belongingsRetrievalHours()));
        markParcelMutated(server, data, rp.location);
    }

    /** Bounded rental scheduler — iterates ONLY active rental contracts (never scans all plots, never loads chunks). */
    public static void tickRentals(MinecraftServer server) {
        if (server == null || !PropertyConfig.enabled()) return;
        WorldRegistry data = WorldRegistry.get(server);
        if (data.isLedgerLocked()) return;
        long nowMs = System.currentTimeMillis();
        long curHistDay = currentHistoricalDay(data);

        // Expire old retrieval windows cleanly
        for (UUID pid : List.copyOf(data.propertyMarket.retrievalRentalParcelIds())) {
            ParcelGovernance g = data.propertyMarket.peek(pid);
            if (g != null && g.retrievalRental != null && !g.retrievalRental.inRetrievalWindow(nowMs)) {
                g.retrievalRental = null;
                data.propertyMarket.markIndexDirty();
                data.setDirty();
            }
        }

        // Process active & grace leases
        for (UUID pid : List.copyOf(data.propertyMarket.activeRentalParcelIds())) {
            ResolvedParcel rp = resolveById(server, data, pid);
            if (rp == null || rp.gov.activeRental == null) continue;
            RentalContract c = rp.gov.activeRental;
            if (!c.isLiveLease()) continue;

            boolean dueNow = isDue(c, nowMs, curHistDay);
            boolean remindSoon = !dueNow && isReminderWindow(c, nowMs, curHistDay);
            long dueKey = c.useHistoricalCalendar ? c.nextDueHistDay : (c.nextDueAtMs / REAL_DAY_MS);

            if (remindSoon && c.lastReminderKey != dueKey) {
                c.lastReminderKey = dueKey;
                notifyPlayer(server, c.tenantId, Component.translatable("hn.property.msg.rent_due_soon",
                        rp.parcel.name, EconomyCommands.format(c.rentAmount, c.currency)));
                data.setDirty();
                continue;
            }

            if (c.status == RentalStatus.ACTIVE && dueNow) {
                // Reached end of lease intervals without auto-renew?
                if (c.intervalsPaid >= c.totalIntervals && !c.autoRenewAuthorized) {
                    endRentalContract(server, data, rp, null, true, true, "term completed");
                    continue;
                }
                if (c.autoRenewAuthorized) {
                    try {
                        payRentPeriod(server, data, rp, c.tenantId, true);
                        notifyPlayer(server, c.tenantId, Component.translatable("hn.property.msg.rent_auto_paid",
                                rp.parcel.name, EconomyCommands.format(c.rentAmount, c.currency)));
                        continue;
                    } catch (RuleViolation | IllegalArgumentException unpaid) {
                        // Enter grace period cleanly — NEVER create negative balances!
                        enterGracePeriod(server, data, rp, c, nowMs, curHistDay, unpaid.getMessage());
                        continue;
                    }
                } else {
                    enterGracePeriod(server, data, rp, c, nowMs, curHistDay, "awaiting manual rent payment");
                    continue;
                }
            }

            if (c.status == RentalStatus.GRACE && isGraceExpired(c, nowMs, curHistDay)) {
                endRentalContract(server, data, rp, null, true, true, "unpaid rent grace expired");
            }
        }
    }

    private static void enterGracePeriod(MinecraftServer server, WorldRegistry data, ResolvedParcel rp,
                                         RentalContract c, long nowMs, long curHistDay, String note) {
        int graceDays = PropertyConfig.defaultRentGraceDays();
        c.status = RentalStatus.GRACE;
        c.unpaidArrears = Math.max(c.unpaidArrears, c.rentAmount);
        c.graceEndsAtMs = nowMs + (long) graceDays * REAL_DAY_MS;
        c.graceEndsHistDay = curHistDay + graceDays;
        c.appendPaymentLog(histDateStr(data) + " | Grace period started (" + graceDays + "d): " + note);
        rp.gov.bumpRevision();
        notifyPlayer(server, c.tenantId, Component.translatable("hn.property.msg.rent_grace_started",
                rp.parcel.name, EconomyCommands.format(c.unpaidArrears, c.currency), graceDays));
        data.propertyMarket.markIndexDirty();
        data.setDirty();
    }

    private static boolean isDue(RentalContract c, long nowMs, long curHistDay) {
        if (c.useHistoricalCalendar && c.nextDueHistDay != PropertyModels.UNSET_HIST_DAY) {
            return curHistDay >= c.nextDueHistDay;
        }
        return c.nextDueAtMs > 0L && nowMs >= c.nextDueAtMs;
    }

    private static boolean isReminderWindow(RentalContract c, long nowMs, long curHistDay) {
        if (c.useHistoricalCalendar && c.nextDueHistDay != PropertyModels.UNSET_HIST_DAY) {
            return curHistDay >= c.nextDueHistDay - 1L && curHistDay < c.nextDueHistDay;
        }
        return c.nextDueAtMs > nowMs && (c.nextDueAtMs - nowMs) <= REAL_DAY_MS;
    }

    private static boolean isGraceExpired(RentalContract c, long nowMs, long curHistDay) {
        if (c.useHistoricalCalendar && c.graceEndsHistDay != PropertyModels.UNSET_HIST_DAY) {
            return curHistDay >= c.graceEndsHistDay;
        }
        return c.graceEndsAtMs > 0L && nowMs >= c.graceEndsAtMs;
    }

    // =========================================================================
    // 6. PUBLIC HOUSING & PROPERTY ALLOCATION
    // =========================================================================

    public static PublicAllocation allocateProperty(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            UUID recipientId,
            AllocationMode mode,
            long dailySubsidy,
            int durationDays,
            @Nullable String notes
    ) {
        check(PropertyConfig.enabled(), "Property allocation system is disabled.");
        check(rp != null && recipientId != null && mode != null, "Invalid allocation parameters.");
        check(canManageParcel(data, rp, actor, isAdmin), "Only authorized public or collective managers may allocate this property.");
        check(rp.gov.ownershipModel.isPublicOrCollective(),
                "Public allocation is only available on MUNICIPAL, STATE, or COLLECTIVE properties.");
        check(rp.parcel.kind != Parcel.Kind.JAIL, "JAIL facilities cannot be allocated.");
        check(!rp.gov.hasLiveRental(), "Cannot allocate a property that currently has an active rental lease.");

        IdeologicalPropertyPolicy policy = PropertyPolicyEngine.resolve(data, rp.nationId);
        if (!isAdmin) {
            if (mode.isHousing()) {
                check(policy.allowPublicHousing(), "National property policy does not enable public housing allocation.");
                if (mode == AllocationMode.FREE_HOUSING) {
                    check(policy.allowFreeHousing(), "National property policy does not permit free housing allocation.");
                }
            }
        }

        if (mode == AllocationMode.AGRICULTURAL_USAGE) {
            check(rp.parcel.kind == Parcel.Kind.FARM, "Agricultural land usage allocation requires a FARM plot or quarter.");
        }

        String subsidyCurrency = rp.gov.ownershipModel == OwnershipModel.STATE && rp.nationId != null
                ? data.officialNationCurrency(rp.nationId) : data.officialTownCurrency(rp.townId);
        long effSubsidy = mode == AllocationMode.SUBSIDIZED_HOUSING
                ? Math.max(1L, dailySubsidy > 0L ? dailySubsidy : PropertyConfig.publicHousingDailySubsidy())
                : 0L;
        if (effSubsidy > 0L) {
            AccountKind fundKind = (rp.gov.ownershipModel == OwnershipModel.STATE && rp.nationId != null)
                    ? AccountKind.NATION : AccountKind.TOWN;
            UUID fundId = fundKind == AccountKind.NATION ? rp.nationId : rp.townId;
            check(data.accountBalance(fundKind, fundId, subsidyCurrency) >= effSubsidy,
                    "Insufficient municipal/national treasury funds to back subsidized public housing.");
        }

        long nowMs = System.currentTimeMillis();
        PublicAllocation alloc = new PublicAllocation();
        alloc.recipientId = recipientId;
        alloc.mode = mode;
        alloc.dailySubsidy = effSubsidy;
        alloc.currency = subsidyCurrency;
        alloc.subsidyFunded = true;
        alloc.grantedBy = actor;
        alloc.grantedAtMs = nowMs;
        alloc.expiresAtMs = durationDays > 0 ? nowMs + (long) durationDays * REAL_DAY_MS : 0L;
        alloc.active = true;
        alloc.perms = mode == AllocationMode.AGRICULTURAL_USAGE
                ? EnumSet.of(PropertyPerm.BUILD, PropertyPerm.DESTROY, PropertyPerm.INTERACT, PropertyPerm.ITEM_USE, PropertyPerm.STORAGE)
                : PropertyPerm.defaultPublicHousingPerms();
        alloc.notes = notes == null ? "" : cleanText(notes, 128);

        rp.gov.allocation = alloc;
        if (mode == AllocationMode.COLLECTIVE_MEMBERSHIP && rp.gov.ownershipModel == OwnershipModel.COLLECTIVE) {
            rp.gov.collective.members.putIfAbsent(recipientId, CollectiveRole.MEMBER);
        }
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.ALLOCATION, actor, recipientId, effSubsidy, subsidyCurrency,
                "Allocated (" + mode.name() + ") to " + playerName(server, recipientId));
        notifyPlayer(server, recipientId, Component.translatable("hn.property.msg.allocated", rp.parcel.name,
                Component.translatable(mode.titleKey)));
        markParcelMutated(server, data, rp.location);
        return alloc;
    }

    public static void revokeAllocation(MinecraftServer server, WorldRegistry data, ResolvedParcel rp, UUID actor, boolean isAdmin) {
        check(rp != null && rp.gov.allocation != null && rp.gov.allocation.active, "No active allocation to revoke.");
        check(canManageParcel(data, rp, actor, isAdmin) || actor.equals(rp.gov.allocation.recipientId),
                "Only property leadership or the occupant may end this allocation.");
        UUID prevRecipient = rp.gov.allocation.recipientId;
        rp.gov.allocation.active = false;
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.ALLOCATION, actor, prevRecipient, 0L, "",
                "Allocation revoked for " + playerName(server, prevRecipient));
        markParcelMutated(server, data, rp.location);
    }

    // =========================================================================
    // 7. COLLECTIVE MEMBERSHIP & SHARED TREASURY
    // =========================================================================

    public static void addOrUpdateCollectiveMember(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            UUID targetId,
            CollectiveRole role
    ) {
        check(rp != null && targetId != null && role != null, "Invalid collective member action.");
        check(rp.gov.ownershipModel == OwnershipModel.COLLECTIVE, "Parcel is not a Collective property.");
        check(isAdmin || rp.gov.collective.hasPerm(actor, PropertyPerm.MANAGE_MEMBERS) || canManageParcel(data, rp, actor, false),
                "You do not have permission to manage collective members.");
        if (!rp.gov.collective.members.containsKey(targetId)) {
            check(rp.gov.collective.members.size() < PropertyConfig.maxCollectiveMembers(),
                    "Collective member limit reached.");
        }
        rp.gov.collective.members.put(targetId, role);
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.OWNERSHIP, actor, targetId, 0L, "",
                "Collective member " + playerName(server, targetId) + " -> " + role.name());
        markParcelMutated(server, data, rp.location);
    }

    public static void removeCollectiveMember(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            UUID targetId
    ) {
        check(rp != null && targetId != null, "Invalid collective member.");
        check(rp.gov.ownershipModel == OwnershipModel.COLLECTIVE, "Parcel is not a Collective property.");
        check(isAdmin || actor.equals(targetId) || rp.gov.collective.hasPerm(actor, PropertyPerm.MANAGE_MEMBERS)
                || canManageParcel(data, rp, actor, false), "You do not have permission to remove collective members.");
        rp.gov.collective.members.remove(targetId);
        rp.gov.collective.customPerms.remove(targetId);
        rp.gov.bumpRevision();
        addHistory(data, rp, HistoryCategory.OWNERSHIP, actor, targetId, 0L, "",
                "Removed collective member " + playerName(server, targetId));
        markParcelMutated(server, data, rp.location);
    }

    public static void withdrawCollectiveFunds(
            MinecraftServer server,
            WorldRegistry data,
            ResolvedParcel rp,
            UUID actor,
            boolean isAdmin,
            long amount,
            String currency
    ) {
        check(rp != null && amount > 0L, "Withdrawal amount must be positive.");
        check(rp.gov.ownershipModel == OwnershipModel.COLLECTIVE, "Only Collective properties have a collective ledger account.");
        check(isAdmin || rp.gov.collective.members.get(actor) == CollectiveRole.DIRECTOR
                || rp.gov.collective.members.get(actor) == CollectiveRole.MANAGER,
                "Only Collective Directors or Managers may withdraw collective revenue.");
        String code = Banking.get(server).currency(currency);
        data.transferFunds(AccountKind.COLLECTIVE, rp.parcel.id, AccountKind.PLAYER, actor,
                amount, code, actor.toString(), "collective distribution " + rp.parcel.id);
        addHistory(data, rp, HistoryCategory.OWNERSHIP, actor, actor, amount, code,
                "Collective funds distributed: " + EconomyCommands.format(amount, code));
        data.setDirty();
    }

    // =========================================================================
    // 8. DAILY TREASURY SETTLEMENT FOR PUBLIC SERVICES & SUBSIDIZED HOUSING
    // =========================================================================

    /** Called once per UTC day from {@code DailyFinance.settle}; consumes ONLY real treasuries, never mints funds. */
    public static void settleDailyPropertyEconomy(MinecraftServer server, WorldRegistry data, long day) {
        if (!PropertyConfig.enabled() || data.isLedgerLocked()) return;
        boolean changed = false;
        long nowMs = System.currentTimeMillis();

        for (var entry : data.properties.plots.entrySet()) {
            Location loc = entry.getKey();
            PropertyBook.Plot plot = entry.getValue();
            if (plot == null || plot.unreadable != null) continue;
            var terr = data.territory(loc);
            if (terr == null) continue;
            UUID townId = terr.town();
            UUID nationId = data.getTownNation(townId).map(Nation::id).orElse(null);

            if (settleParcelDaily(data, plot.land, townId, nationId, day, nowMs)) changed = true;
            for (Parcel q : plot.quarters) {
                if (settleParcelDaily(data, q, townId, nationId, day, nowMs)) changed = true;
            }
        }
        if (changed) {
            data.propertyMarket.markIndexDirty();
            data.setDirty();
        }
    }

    private static boolean settleParcelDaily(WorldRegistry data, Parcel parcel, UUID townId, @Nullable UUID nationId, long day, long nowMs) {
        ParcelGovernance g = data.propertyMarket.peek(parcel.id);
        if (g == null) return false;
        boolean changed = false;

        // 1. Operational PUBLIC service upkeep (real municipal/national treasury deduction!)
        if (parcel.kind == Parcel.Kind.PUBLIC && g.functionConfig.publicLastFundedDay < day) {
            g.functionConfig.publicLastFundedDay = day;
            long upkeep = Math.max(0L, g.functionConfig.publicDailyUpkeep);
            if (upkeep == 0L) {
                g.functionConfig.publicServiceFunded = true;
            } else {
                AccountKind srcKind = (g.ownershipModel == OwnershipModel.STATE && nationId != null)
                        ? AccountKind.NATION : AccountKind.TOWN;
                UUID srcId = srcKind == AccountKind.NATION ? nationId : townId;
                String cur = g.functionConfig.publicUpkeepCurrency;
                if (cur == null || cur.isBlank()) {
                    cur = srcKind == AccountKind.NATION ? data.officialNationCurrency(nationId) : data.officialTownCurrency(townId);
                }
                if (data.accountBalance(srcKind, srcId, cur) >= upkeep) {
                    try {
                        data.chargeTreasurySink(srcKind, srcId, upkeep, cur, "server", "public service upkeep " + parcel.id);
                        g.functionConfig.publicServiceFunded = true;
                    } catch (RuleViolation ex) {
                        g.functionConfig.publicServiceFunded = false;
                    }
                } else {
                    g.functionConfig.publicServiceFunded = false;
                }
            }
            changed = true;
        }

        // 2. Subsidized public housing expenditure (real treasury transfer; marks unfunded if insolvent!)
        if (g.hasActiveAllocation(nowMs) && g.allocation != null
                && g.allocation.mode == AllocationMode.SUBSIDIZED_HOUSING
                && g.allocation.dailySubsidy > 0L && g.allocation.lastSubsidyDay < day) {
            g.allocation.lastSubsidyDay = day;
            AccountKind srcKind = (g.ownershipModel == OwnershipModel.STATE && nationId != null)
                    ? AccountKind.NATION : AccountKind.TOWN;
            UUID srcId = srcKind == AccountKind.NATION ? nationId : townId;
            String cur = g.allocation.currency;
            if (data.accountBalance(srcKind, srcId, cur) >= g.allocation.dailySubsidy) {
                try {
                    data.chargeTreasurySink(srcKind, srcId, g.allocation.dailySubsidy, cur,
                            "server", "public housing subsidy " + parcel.id);
                    g.allocation.subsidyFunded = true;
                } catch (RuleViolation ex) {
                    g.allocation.subsidyFunded = false;
                }
            } else {
                g.allocation.subsidyFunded = false;
            }
            changed = true;
        }

        return changed;
    }

    // =========================================================================
    // 9. HELPERS
    // =========================================================================

    public static boolean isBuyerCitizenEligible(WorldRegistry data, ResolvedParcel rp, UUID buyerId, IdeologicalPropertyPolicy policy) {
        if (rp.parcel.kind == Parcel.Kind.EMBASSY) {
            // Foreign diplomatic missions are always open to citizens of any registered town/nation
            return data.getPlayerTown(buyerId).isPresent();
        }
        var buyerTown = data.getPlayerTown(buyerId).orElse(null);
        if (buyerTown != null && buyerTown.id().equals(rp.townId)) return true;
        if (rp.nationId != null) {
            var buyerNat = data.getPlayerNation(buyerId).orElse(null);
            if (buyerNat != null && buyerNat.id().equals(rp.nationId)) return true;
        }
        return policy.allowForeignPurchase() && buyerTown != null;
    }

    public static boolean isTenantCitizenEligible(
            WorldRegistry data, ResolvedParcel rp, UUID tenantId, RentalOffer offer, IdeologicalPropertyPolicy policy) {
        if (rp.parcel.kind == Parcel.Kind.EMBASSY) {
            return data.getPlayerTown(tenantId).isPresent();
        }
        var tenantTown = data.getPlayerTown(tenantId).orElse(null);
        if (tenantTown != null && tenantTown.id().equals(rp.townId)) return true;
        if (rp.nationId != null) {
            var tenantNat = data.getPlayerNation(tenantId).orElse(null);
            if (tenantNat != null && tenantNat.id().equals(rp.nationId)) return true;
        }
        return policy.allowForeignRental() && offer.allowForeignTenant;
    }

    public static AccountKind landlordAccountKind(ResolvedParcel rp) {
        return switch (rp.gov.ownershipModel) {
            case PRIVATE -> rp.parcel.owner != null ? AccountKind.PLAYER : AccountKind.TOWN;
            case MUNICIPAL -> AccountKind.TOWN;
            case STATE -> rp.nationId != null ? AccountKind.NATION : AccountKind.TOWN;
            case COLLECTIVE -> AccountKind.COLLECTIVE;
        };
    }

    public static UUID landlordAccountId(ResolvedParcel rp) {
        return switch (rp.gov.ownershipModel) {
            case PRIVATE -> rp.parcel.owner != null ? rp.parcel.owner : rp.townId;
            case MUNICIPAL -> rp.townId;
            case STATE -> rp.nationId != null ? rp.nationId : rp.townId;
            case COLLECTIVE -> rp.parcel.id;
        };
    }

    public static String ownerDisplayName(@Nullable MinecraftServer server, WorldRegistry data, ResolvedParcel rp) {
        return switch (rp.gov.ownershipModel) {
            case PRIVATE -> rp.parcel.owner == null ? "-" : playerName(server, rp.parcel.owner);
            case MUNICIPAL -> data.getTownById(rp.townId).map(Town::name).orElse("Town");
            case STATE -> rp.nationId == null
                    ? data.getTownById(rp.townId).map(Town::name).orElse("State")
                    : data.getNationById(rp.nationId).map(Nation::name).orElse("State");
            case COLLECTIVE -> !rp.gov.collective.collectiveName.isBlank()
                    ? rp.gov.collective.collectiveName
                    : (rp.parcel.name + " Collective");
        };
    }

    public static String playerName(@Nullable MinecraftServer server, @Nullable UUID playerId) {
        if (playerId == null) return "-";
        if (server != null && server.getProfileCache() != null) {
            return server.getProfileCache().get(playerId).map(GameProfile::getName).orElse(playerId.toString().substring(0, 8));
        }
        return playerId.toString().substring(0, 8);
    }

    public static long currentHistoricalDay(WorldRegistry data) {
        if (data == null || data.chronicle == null) return System.currentTimeMillis() / REAL_DAY_MS;
        return Math.floorDiv(data.chronicle.calendar().currentEpochSeconds(), 86_400L);
    }

    public static String histDateStr(WorldRegistry data) {
        if (data == null || data.chronicle == null) return "";
        try {
            return dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatShortDate(
                    data.chronicle.calendar().currentEpochSeconds());
        } catch (Exception ignored) {
            return "";
        }
    }

    public static void addHistory(WorldRegistry data, ResolvedParcel rp, HistoryCategory cat,
                                  @Nullable UUID actor, @Nullable UUID target, long amount, String currency, String summary) {
        rp.gov.addHistory(new PropertyHistoryEntry(
                System.currentTimeMillis(), histDateStr(data), cat, actor, target, amount,
                currency == null ? "" : currency, summary == null ? "" : summary));
    }

    public static String cleanText(String raw, int limit) {
        String s = raw == null ? "" : raw.strip();
        check(!s.isEmpty() && s.length() <= limit && s.chars().noneMatch(Character::isISOControl), "Invalid text input.");
        return s;
    }

    public static void markParcelMutated(@Nullable MinecraftServer server, WorldRegistry data, Location loc) {
        data.propertyMarket.markIndexDirty();
        ServerLevel level = null;
        if (server != null && loc != null) {
            level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, loc.dimension()));
        }
        if (level != null) {
            ShopService.revalidateChunkShops(level, data, loc);
        }
        IndustryBridge.onChunkPropertyChanged(level, data, loc);
        AgricultureBridge.onChunkPropertyChanged(level, data, loc);
        data.setDirty();
    }

    private static void notifyPlayer(@Nullable MinecraftServer server, @Nullable UUID playerId, Component msg) {
        if (server == null || playerId == null) return;
        ServerPlayer sp = server.getPlayerList().getPlayer(playerId);
        if (sp != null) sp.sendSystemMessage(msg);
    }
}
