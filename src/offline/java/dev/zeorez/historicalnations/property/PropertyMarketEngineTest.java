package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.agriculture.FarmEnterpriseType;
import dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain;
import dev.zeorez.historicalnations.ideology.NationalPolicyCatalog;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.property.PropertyModels.*;
import dev.zeorez.historicalnations.property.PropertyOwnership.CollectiveRole;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import dev.zeorez.historicalnations.property.PropertyOwnership.PropertyPerm;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Deterministic offline verification suite for Functional Plots, Ownership Models,
 * Ideological Property Policies (all 10 ideologies), Tax/Cap math, Collective/Rental/Allocation
 * NBT persistence, and shared FARM/INDUSTRIAL ownership mapping.
 */
public final class PropertyMarketEngineTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("PropertyMarketEngineTest failed: " + msg);
    }

    public static void main(String[] args) {
        // 1. Verify all 10 ideological property presets & their distinctive rules
        List<String> allIdeologies = List.of(
                "LIBERALISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "SOCIALISM", "COMMUNISM",
                "FASCISM", "MONARCHISM", "NATIONALISM", "AGRARIANISM", "NON_ALIGNED"
        );
        for (String ideo : allIdeologies) {
            IdeologicalPropertyPolicy p = PropertyPolicyEngine.buildPreset(ideo, null, null, null);
            check(ideo.equals(p.ideologyId()), "Ideology ID mismatch for " + ideo);
            check(!p.permitsOwnership("JAIL", OwnershipModel.PRIVATE), "JAIL must never allow PRIVATE under " + ideo);
            check(p.permitsOwnership("JAIL", OwnershipModel.MUNICIPAL), "JAIL must allow MUNICIPAL under " + ideo);
            check(p.permitsOwnership("JAIL", OwnershipModel.STATE), "JAIL must allow STATE under " + ideo);
            check(p.saleTaxBps() >= 0 && p.saleTaxBps() <= PropertyConfig.maxSaleTaxBps(), "Sale tax bounds for " + ideo);
            check(p.rentalTaxBps() >= 0 && p.rentalTaxBps() <= PropertyConfig.maxRentalTaxBps(), "Rental tax bounds for " + ideo);
        }

        IdeologicalPropertyPolicy lib = PropertyPolicyEngine.buildPreset("LIBERALISM", null, null, null);
        check(lib.allowSales() && lib.allowProductiveSales() && lib.allowForeignPurchase() && lib.rentCap() == 0L,
                "Liberalism must provide open sales, rentals, foreign buy, and no rent cap");
        check(lib.permitsOwnership("INDUSTRIAL", OwnershipModel.PRIVATE), "Liberalism allows private industrial");

        IdeologicalPropertyPolicy comm = PropertyPolicyEngine.buildPreset("COMMUNISM", null, null, null);
        check(!comm.allowProductiveSales(), "Communism must restrict productive property sales by default");
        check(!comm.permitsOwnership("FARM", OwnershipModel.PRIVATE), "Communism restricts private FARM classification");
        check(!comm.permitsOwnership("INDUSTRIAL", OwnershipModel.PRIVATE), "Communism restricts private INDUSTRIAL classification");
        check(comm.permitsOwnership("RESIDENTIAL", OwnershipModel.PRIVATE), "Communism distinguishes personal residential housing");
        check(comm.allowPublicHousing() && comm.allowFreeHousing() && comm.rentCap() > 0L,
                "Communism enables free public housing & low rent cap");

        IdeologicalPropertyPolicy soc = PropertyPolicyEngine.buildPreset("SOCIALISM", null, null, null);
        check(!soc.allowProductiveSales() && soc.allowFreeHousing() && soc.rentCap() > 0L,
                "Socialism restricts productive sales and enables public housing + rent cap");

        IdeologicalPropertyPolicy socDem = PropertyPolicyEngine.buildPreset("SOCIAL_DEMOCRACY", null, null, null);
        check(socDem.allowSales() && socDem.allowPublicHousing() && socDem.rentCap() > 0L,
                "Social Democracy combines mixed sales with public housing and rent cap");

        IdeologicalPropertyPolicy nat = PropertyPolicyEngine.buildPreset("NATIONALISM", null, null, null);
        check(!nat.allowForeignPurchase() && !nat.allowForeignRental(),
                "Nationalism enforces domestic citizenship purchase/rental rules");

        IdeologicalPropertyPolicy fas = PropertyPolicyEngine.buildPreset("FASCISM", null, null, null);
        check(fas.requireGovApprovalSales() && !fas.allowForeignPurchase(),
                "Fascism enforces centralized government approval & domestic restriction");

        IdeologicalPropertyPolicy agr = PropertyPolicyEngine.buildPreset("AGRARIANISM", null, null, null);
        check(agr.effectiveSaleTaxBps("FARM") < agr.effectiveSaleTaxBps("RESIDENTIAL"),
                "Agrarianism gives preferential agricultural land transfer taxes");
        check(agr.permitsOwnership("FARM", OwnershipModel.PRIVATE) && agr.permitsOwnership("FARM", OwnershipModel.COLLECTIVE),
                "Agrarianism supports private and collective farms");

        // 2. Verify legislative policy domain integration (Parliament/Constitution catalog)
        check(!NationalPolicyCatalog.optionsFor(PolicyDomain.PROPERTY_OWNERSHIP_POLICY).isEmpty(),
                "PROPERTY_OWNERSHIP_POLICY catalog must be populated");
        check(!NationalPolicyCatalog.optionsFor(PolicyDomain.HOUSING_RENTAL_POLICY).isEmpty(),
                "HOUSING_RENTAL_POLICY catalog must be populated");

        IdeologicalPropertyPolicy commReformed = PropertyPolicyEngine.buildPreset(
                "COMMUNISM", "COOPERATIVE_PUBLIC_PROPERTY", "UNREGULATED_RENTAL_MARKET", null);
        check(commReformed.allowProductiveSales() && commReformed.rentCap() == 0L,
                "Enacted national policies must cleanly override default ideological property presets");

        // 3. Verify Admin Policy Override precedence
        AdminPolicyOverride ov = new AdminPolicyOverride();
        ov.saleTaxBps = 750;
        ov.rentCap = 420L;
        ov.allowForeignPurchase = true;
        IdeologicalPropertyPolicy natAdmin = PropertyPolicyEngine.buildPreset("NATIONALISM", null, null, ov);
        check(natAdmin.saleTaxBps() == 750 && natAdmin.rentCap() == 420L && natAdmin.allowForeignPurchase(),
                "Admin policy override must apply accurately");

        // 4. Verify tax computation math
        check(PropertyPolicyEngine.computeTax(1000L, 500) == 50L, "5% of 1000 = 50");
        check(PropertyPolicyEngine.computeTax(0L, 500) == 0L, "0 base = 0 tax");
        check(PropertyPolicyEngine.computeTax(1000L, 0) == 0L, "0 bps = 0 tax");

        // 5. Verify shared ownership mapping (FARM & INDUSTRIAL zero contradiction)
        for (OwnershipModel m : OwnershipModel.values()) {
            FarmEnterpriseType ft = m.toFarmEnterpriseType();
            check(OwnershipModel.fromFarmEnterpriseType(ft) == m, "Bidirectional FARM ownership mapping failed for " + m);
            FactoryRegistry.Ownership fo = m.toFactoryOwnership();
            check(fo != null, "Factory ownership mapping non-null for " + m);
        }

        // 6. Verify full ParcelGovernance NBT save/load round-trip (collective, rental, allocation, all plot functions, history)
        UUID parcelId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID nationId = UUID.randomUUID();

        ParcelGovernance g = new ParcelGovernance(parcelId);
        g.ownershipModel = OwnershipModel.COLLECTIVE;
        g.institutionId = ownerId;
        g.collective.collectiveName = "Red Star Co-op";
        g.collective.members.put(ownerId, CollectiveRole.DIRECTOR);
        g.collective.members.put(memberId, CollectiveRole.MEMBER);
        g.collective.customPerms.put(memberId, EnumSet.of(PropertyPerm.INTERACT, PropertyPerm.STORAGE));

        g.rentalOffer.listed = true;
        g.rentalOffer.rentAmount = 120L;
        g.rentalOffer.currency = "TRL";
        g.rentalOffer.intervalDays = 14;
        g.rentalOffer.durationIntervals = 6;
        g.rentalOffer.securityDeposit = 240L;

        RentalContract rc = new RentalContract();
        rc.parcelId = parcelId;
        rc.landlordModel = OwnershipModel.COLLECTIVE;
        rc.landlordId = parcelId;
        rc.tenantId = tenantId;
        rc.rentAmount = 120L;
        rc.currency = "TRL";
        rc.securityDepositHeld = 240L;
        rc.nextDueHistDay = -12000L;
        rc.status = RentalStatus.GRACE;
        rc.unpaidArrears = 120L;
        rc.appendPaymentLog("1936-02-01 | Initial rent 120 TRL");
        g.activeRental = rc;

        PublicAllocation alloc = new PublicAllocation();
        alloc.recipientId = memberId;
        alloc.mode = AllocationMode.SUBSIDIZED_HOUSING;
        alloc.dailySubsidy = 25L;
        alloc.currency = "TRL";
        alloc.notes = "Workers Quarter #4";
        g.allocation = alloc;

        g.functionConfig.embassyNationId = nationId;
        g.functionConfig.ambassadorId = ownerId;
        g.functionConfig.innLodgingFee = 30L;
        g.functionConfig.publicServiceType = PublicServiceType.CLINIC;
        g.functionConfig.arenaNonLethalDuel = true;
        g.functionConfig.arenaParticipants.add(tenantId);
        g.functionConfig.wildsHarvestStoneOre = true;
        g.functionConfig.wildsPermitRequired = true;
        g.functionConfig.wildsPermits.add(memberId);
        g.functionConfig.bankBranchName = "Central Branch";
        g.functionConfig.stationMode = StationMode.RAIL;
        g.functionConfig.stationRouteTag = "Ankara-Istanbul";
        g.functionConfig.stationDepotDim = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
        g.functionConfig.stationDepotPos = new BlockPos(100, 64, -200);

        g.addHistory(new PropertyHistoryEntry(123456L, "1936-01-10", HistoryCategory.SALE, ownerId, tenantId, 500L, "TRL", "Test entry"));
        g.revision = 7L;

        CompoundTag saved = g.save();
        ParcelGovernance loaded = ParcelGovernance.load(saved);
        check(parcelId.equals(loaded.parcelId), "Parcel UUID preserved");
        check(loaded.ownershipModel == OwnershipModel.COLLECTIVE, "OwnershipModel preserved");
        check("Red Star Co-op".equals(loaded.collective.collectiveName), "Collective name preserved");
        check(loaded.collective.hasPerm(ownerId, PropertyPerm.MANAGE_MEMBERS), "Director perm preserved");
        check(loaded.collective.hasPerm(memberId, PropertyPerm.STORAGE) && !loaded.collective.hasPerm(memberId, PropertyPerm.BUILD),
                "Custom member perm override preserved");
        check(loaded.activeRental != null && loaded.activeRental.status == RentalStatus.GRACE
                && loaded.activeRental.nextDueHistDay == -12000L && loaded.activeRental.unpaidArrears == 120L,
                "Active rental negative historical epoch day & grace state preserved");
        check(loaded.allocation != null && loaded.allocation.mode == AllocationMode.SUBSIDIZED_HOUSING
                && loaded.allocation.dailySubsidy == 25L, "Public allocation preserved");
        check(nationId.equals(loaded.functionConfig.embassyNationId)
                && loaded.functionConfig.publicServiceType == PublicServiceType.CLINIC
                && loaded.functionConfig.wildsPermits.contains(memberId)
                && new BlockPos(100, 64, -200).equals(loaded.functionConfig.stationDepotPos),
                "All plot-type function configs preserved");
        check(loaded.history.size() == 1 && "Test entry".equals(loaded.history.get(0).summary()), "History preserved");
        check(loaded.revision == 7L, "Revision preserved");

        System.out.println("PropertyMarketEngineTest PASSED (all 10 ideological presets, legislative policies, admin overrides, ownership sync, and NBT round-trip verified).");
    }
}
