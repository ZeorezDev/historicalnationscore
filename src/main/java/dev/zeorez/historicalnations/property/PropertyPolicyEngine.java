package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.NationPoliticalState;
import dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain;
import dev.zeorez.historicalnations.property.PropertyModels.AdminPolicyOverride;
import dev.zeorez.historicalnations.property.PropertyModels.IdeologicalPropertyPolicy;
import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Authoritative Ideological Property Policy resolver for all 10 HNC ideologies.
 *
 * Combines:
 * 1. Configurable fictional gameplay presets per ideology (Section 3)
 * 2. Active national legislative policies ({@link PolicyDomain#PROPERTY_OWNERSHIP_POLICY} &
 *    {@link PolicyDomain#HOUSING_RENTAL_POLICY}) enacted via Parliament/Constitution
 * 3. Server administrator runtime overrides persisted in {@link PropertyMarketBook}
 *
 * Guarantees:
 * - Changing ideology NEVER confiscates, transfers, or deletes existing property.
 * - New restrictions apply cleanly to future transactions and ownership transitions.
 * - Strictly distinguishes personal residential property from productive agricultural/industrial property.
 */
public final class PropertyPolicyEngine {
    private static final Map<UUID, IdeologicalPropertyPolicy> NATION_CACHE = new ConcurrentHashMap<>();

    private static final List<String> ALL_KINDS = List.of(
            "RESIDENTIAL", "APARTMENT", "SHOP", "INDUSTRIAL", "EMBASSY",
            "INN", "PUBLIC", "ARENA", "WILDS", "BANK", "JAIL", "STATION", "FARM"
    );

    private PropertyPolicyEngine() {}

    public static void invalidate(@Nullable UUID nationId) {
        if (nationId == null) NATION_CACHE.clear();
        else NATION_CACHE.remove(nationId);
    }

    public static void invalidateAll() {
        NATION_CACHE.clear();
    }

    /** Resolves the effective property policy for a nation (or neutral town defaults when nationId == null). */
    public static IdeologicalPropertyPolicy resolve(@Nullable WorldRegistry data, @Nullable UUID nationId) {
        if (data == null || nationId == null || data.getNationById(nationId).isEmpty()) {
            return buildPreset("NON_ALIGNED", null, null, null);
        }
        return NATION_CACHE.computeIfAbsent(nationId, id -> computeForNation(data, id));
    }

    /** Pure deterministic computation for offline tests and server runtime. */
    public static IdeologicalPropertyPolicy computeForNation(WorldRegistry data, UUID nationId) {
        String ideo = data.politics.stateIdeology(nationId);
        if (ideo == null || ideo.isBlank()) ideo = "NON_ALIGNED";
        ideo = ideo.trim().toUpperCase(Locale.ROOT);
        NationPoliticalState pst = data.politics.politicalState(nationId);
        String ownershipLaw = pst.activePolicies.get(PolicyDomain.PROPERTY_OWNERSHIP_POLICY);
        String housingLaw = pst.activePolicies.get(PolicyDomain.HOUSING_RENTAL_POLICY);
        AdminPolicyOverride admin = data.propertyMarket.adminOverride(ideo);
        return buildPreset(ideo, ownershipLaw, housingLaw, admin);
    }

    /** Pure preset builder (also callable directly by unit tests without WorldRegistry). */
    public static IdeologicalPropertyPolicy buildPreset(
            String rawIdeologyId,
            @Nullable String ownershipPolicyId,
            @Nullable String housingPolicyId,
            @Nullable AdminPolicyOverride admin
    ) {
        String ideo = (rawIdeologyId == null || rawIdeologyId.isBlank())
                ? "NON_ALIGNED" : rawIdeologyId.trim().toUpperCase(Locale.ROOT);

        Map<String, EnumSet<OwnershipModel>> allowed = new LinkedHashMap<>();
        for (String k : ALL_KINDS) {
            allowed.put(k, defaultKindBaseSet(k));
        }

        boolean allowSales = true;
        boolean allowProdSales = true;
        boolean allowRentals = true;
        boolean allowForeignBuy = true;
        boolean allowForeignRent = true;
        int saleTaxBps = 300;
        int rentalTaxBps = 300;
        int agriSaleTaxBps = 300;
        int agriRentalTaxBps = 300;
        long rentCap = 0L;
        boolean allowPublicHousing = true;
        boolean allowFreeHousing = false;
        boolean reqGovSales = false;
        boolean reqGovTransfers = false;
        String presetKey = "hn.property.policy.preset." + ideo.toLowerCase(Locale.ROOT);

        switch (ideo) {
            case "LIBERALISM" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = true;
                allowForeignRent = true;
                saleTaxBps = 200;
                rentalTaxBps = 200;
                agriSaleTaxBps = 200;
                agriRentalTaxBps = 200;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = false;
            }
            case "CONSERVATISM" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = true;
                allowForeignRent = true;
                saleTaxBps = 400;
                rentalTaxBps = 400;
                agriSaleTaxBps = 300;
                agriRentalTaxBps = 300;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = false;
            }
            case "SOCIAL_DEMOCRACY" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = true;
                allowForeignRent = true;
                saleTaxBps = 600;
                rentalTaxBps = 500;
                agriSaleTaxBps = 400;
                agriRentalTaxBps = 400;
                rentCap = PropertyConfig.socialDemocracyRentCap();
                allowPublicHousing = true;
                allowFreeHousing = true;
            }
            case "SOCIALISM" -> {
                allowSales = true;
                allowProdSales = false; // Restricts private speculative sales of productive FARM/INDUSTRIAL/SHOP land
                allowRentals = true;
                allowForeignBuy = false;
                allowForeignRent = true;
                saleTaxBps = 800;
                rentalTaxBps = 600;
                agriSaleTaxBps = 500;
                agriRentalTaxBps = 400;
                rentCap = PropertyConfig.socialismRentCap();
                allowPublicHousing = true;
                allowFreeHousing = true;
                // Emphasize public/collective on productive land while preserving personal private housing
                allowed.put("INDUSTRIAL", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
            }
            case "COMMUNISM" -> {
                allowSales = PropertyConfig.allowCommunistPrivateResidential();
                allowProdSales = false; // Productive land belongs to State/Municipal/Collective sectors
                allowRentals = true;
                allowForeignBuy = false;
                allowForeignRent = false;
                saleTaxBps = 1000;
                rentalTaxBps = 500;
                agriSaleTaxBps = 800;
                agriRentalTaxBps = 400;
                rentCap = PropertyConfig.communismRentCap();
                allowPublicHousing = true;
                allowFreeHousing = true;
                allowed.put("FARM", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                allowed.put("INDUSTRIAL", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                allowed.put("SHOP", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                if (!PropertyConfig.allowCommunistPrivateResidential()) {
                    allowed.put("RESIDENTIAL", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                    allowed.put("APARTMENT", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                }
            }
            case "FASCISM" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = false;
                allowForeignRent = false;
                saleTaxBps = 600;
                rentalTaxBps = 600;
                agriSaleTaxBps = 600;
                agriRentalTaxBps = 600;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = false;
                reqGovSales = PropertyConfig.requireGovApprovalFascismSales();
                reqGovTransfers = false;
            }
            case "MONARCHISM" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = false;
                allowForeignRent = true;
                saleTaxBps = 500;
                rentalTaxBps = 500;
                agriSaleTaxBps = 400;
                agriRentalTaxBps = 400;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = true;
            }
            case "NATIONALISM" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = false; // Domestic citizenship-based property purchase rule
                allowForeignRent = false;
                saleTaxBps = 500;
                rentalTaxBps = 500;
                agriSaleTaxBps = 400;
                agriRentalTaxBps = 400;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = false;
            }
            case "AGRARIANISM" -> {
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = false;
                allowForeignRent = true;
                saleTaxBps = 500;
                rentalTaxBps = 400;
                agriSaleTaxBps = 200; // Preferential rural/agricultural land transfer & rental policy
                agriRentalTaxBps = 200;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = false;
                allowed.put("FARM", EnumSet.of(OwnershipModel.PRIVATE, OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
            }
            default -> {
                // NON_ALIGNED & custom ideologies: flexible market and mixed ownership
                allowSales = true;
                allowProdSales = true;
                allowRentals = true;
                allowForeignBuy = true;
                allowForeignRent = true;
                saleTaxBps = 300;
                rentalTaxBps = 300;
                agriSaleTaxBps = 300;
                agriRentalTaxBps = 300;
                rentCap = 0L;
                allowPublicHousing = true;
                allowFreeHousing = true;
            }
        }

        // Apply enacted national legislative Property Ownership Policy (Parliament / Constitution)
        if (ownershipPolicyId != null && !ownershipPolicyId.isBlank()) {
            switch (ownershipPolicyId.trim().toUpperCase(Locale.ROOT)) {
                case "FREE_PROPERTY_MARKET" -> {
                    allowSales = true;
                    allowProdSales = true;
                    allowForeignBuy = true;
                    allowForeignRent = true;
                    reqGovSales = false;
                    allowed.put("FARM", EnumSet.allOf(OwnershipModel.class));
                    allowed.put("INDUSTRIAL", EnumSet.allOf(OwnershipModel.class));
                    allowed.put("SHOP", EnumSet.allOf(OwnershipModel.class));
                }
                case "MIXED_PROPERTY_REGIME" -> {
                    allowSales = true;
                    allowProdSales = true;
                    reqGovSales = false;
                    allowed.put("FARM", EnumSet.allOf(OwnershipModel.class));
                    allowed.put("INDUSTRIAL", EnumSet.allOf(OwnershipModel.class));
                    allowed.put("SHOP", EnumSet.allOf(OwnershipModel.class));
                }
                case "COOPERATIVE_PUBLIC_PROPERTY" -> {
                    allowProdSales = true;
                    allowPublicHousing = true;
                    allowFreeHousing = true;
                    allowed.put("FARM", EnumSet.allOf(OwnershipModel.class));
                    allowed.put("INDUSTRIAL", EnumSet.allOf(OwnershipModel.class));
                }
                case "SOCIALIST_PRODUCTIVE_CONTROL" -> {
                    allowProdSales = false;
                    allowPublicHousing = true;
                    allowFreeHousing = true;
                    allowed.put("FARM", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                    allowed.put("INDUSTRIAL", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                    allowed.put("SHOP", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE));
                }
                case "STATE_OVERSIGHT_PROPERTY" -> {
                    reqGovSales = true;
                    allowForeignBuy = false;
                }
                case "DOMESTIC_CITIZEN_PROPERTY" -> {
                    allowForeignBuy = false;
                    allowForeignRent = false;
                }
                case "AGRARIAN_LAND_PROTECTION" -> {
                    allowProdSales = true;
                    agriSaleTaxBps = Math.min(agriSaleTaxBps, 200);
                    agriRentalTaxBps = Math.min(agriRentalTaxBps, 200);
                    allowed.put("FARM", EnumSet.allOf(OwnershipModel.class));
                }
                default -> {}
            }
        }

        // Apply enacted national legislative Housing & Rental Policy
        if (housingPolicyId != null && !housingPolicyId.isBlank()) {
            switch (housingPolicyId.trim().toUpperCase(Locale.ROOT)) {
                case "UNREGULATED_RENTAL_MARKET" -> {
                    allowRentals = true;
                    rentCap = 0L;
                }
                case "TENANT_PROTECTION_RENT_CAPS" -> {
                    allowRentals = true;
                    rentCap = rentCap > 0L ? rentCap : Math.max(100L, PropertyConfig.socialDemocracyRentCap());
                    allowPublicHousing = true;
                }
                case "PUBLIC_SUBSIDIZED_HOUSING" -> {
                    allowRentals = true;
                    allowPublicHousing = true;
                    allowFreeHousing = true;
                }
                case "UNIVERSAL_FREE_HOUSING" -> {
                    allowRentals = true;
                    allowPublicHousing = true;
                    allowFreeHousing = true;
                    rentCap = rentCap > 0L ? Math.min(rentCap, PropertyConfig.communismRentCap()) : PropertyConfig.communismRentCap();
                }
                default -> {}
            }
        }

        // Apply persisted Server Administrator overrides last
        if (admin != null) {
            if (admin.allowSales != null) allowSales = admin.allowSales;
            if (admin.allowProductiveSales != null) allowProdSales = admin.allowProductiveSales;
            if (admin.allowRentals != null) allowRentals = admin.allowRentals;
            if (admin.allowForeignPurchase != null) allowForeignBuy = admin.allowForeignPurchase;
            if (admin.allowForeignRental != null) allowForeignRent = admin.allowForeignRental;
            if (admin.saleTaxBps != null) {
                saleTaxBps = clampBps(admin.saleTaxBps, PropertyConfig.maxSaleTaxBps());
                agriSaleTaxBps = Math.min(agriSaleTaxBps, saleTaxBps);
            }
            if (admin.rentalTaxBps != null) {
                rentalTaxBps = clampBps(admin.rentalTaxBps, PropertyConfig.maxRentalTaxBps());
                agriRentalTaxBps = Math.min(agriRentalTaxBps, rentalTaxBps);
            }
            if (admin.rentCap != null) rentCap = Math.max(0L, admin.rentCap);
            if (admin.allowPublicHousing != null) allowPublicHousing = admin.allowPublicHousing;
            if (admin.allowFreeHousing != null) allowFreeHousing = admin.allowFreeHousing;
            if (admin.requireGovApprovalSales != null) reqGovSales = admin.requireGovApprovalSales;
            if (admin.allowPrivateProductive != null) {
                for (String k : List.of("FARM", "INDUSTRIAL", "SHOP")) {
                    if (admin.allowPrivateProductive) allowed.get(k).add(OwnershipModel.PRIVATE);
                    else allowed.get(k).remove(OwnershipModel.PRIVATE);
                }
            }
        }

        // Hard facility protection: JAIL is strictly Municipal or State (never ordinary private ownership)
        allowed.put("JAIL", EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE));
        // EMBASSY is always available to Private/State diplomatic missions
        allowed.put("EMBASSY", EnumSet.of(OwnershipModel.PRIVATE, OwnershipModel.MUNICIPAL, OwnershipModel.STATE));

        Map<String, Set<OwnershipModel>> immutableKinds = new LinkedHashMap<>();
        allowed.forEach((k, v) -> immutableKinds.put(k, Collections.unmodifiableSet(v)));

        return new IdeologicalPropertyPolicy(
                ideo,
                Collections.unmodifiableMap(immutableKinds),
                allowSales,
                allowProdSales,
                allowRentals,
                allowForeignBuy,
                allowForeignRent,
                clampBps(saleTaxBps, PropertyConfig.maxSaleTaxBps()),
                clampBps(rentalTaxBps, PropertyConfig.maxRentalTaxBps()),
                Math.max(0L, rentCap),
                allowPublicHousing,
                allowFreeHousing,
                reqGovSales,
                reqGovTransfers,
                clampBps(agriSaleTaxBps, PropertyConfig.maxSaleTaxBps()),
                clampBps(agriRentalTaxBps, PropertyConfig.maxRentalTaxBps()),
                presetKey
        );
    }

    private static EnumSet<OwnershipModel> defaultKindBaseSet(String kind) {
        return switch (kind) {
            case "JAIL" -> EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE);
            case "PUBLIC" -> EnumSet.of(OwnershipModel.MUNICIPAL, OwnershipModel.STATE, OwnershipModel.COLLECTIVE);
            case "EMBASSY" -> EnumSet.of(OwnershipModel.PRIVATE, OwnershipModel.MUNICIPAL, OwnershipModel.STATE);
            default -> EnumSet.allOf(OwnershipModel.class);
        };
    }

    private static int clampBps(int val, int max) {
        return Math.max(0, Math.min(max, val));
    }

    /** Computes tax in integer currency units (rounded down, never negative). */
    public static long computeTax(long baseAmount, int taxBps) {
        if (baseAmount <= 0L || taxBps <= 0) return 0L;
        return Math.floorDiv(Math.multiplyExact(baseAmount, (long) taxBps), 10_000L);
    }
}
