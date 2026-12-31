package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain;
import dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyOption;

import java.util.*;

/**
 * Authoritative, whitelisted catalog of all 15 National Policy domains and their validated gameplay options.
 *
 * Security guarantees:
 * - Strictly enum/record-based whitelisted numeric modifiers only.
 * - NEVER allows arbitrary scripts, Java code, or server commands.
 * - NEVER grants operator privileges, bypasses OPaC protections, or confiscates private property.
 */
public final class NationalPolicyCatalog {
    private static final Map<String, PolicyOption> BY_ID = new LinkedHashMap<>();
    private static final Map<PolicyDomain, List<PolicyOption>> BY_DOMAIN = new EnumMap<>(PolicyDomain.class);

    static {
        for (PolicyDomain d : PolicyDomain.values()) {
            BY_DOMAIN.put(d, new ArrayList<>());
        }
        // 1. Electoral System
        reg("PROPORTIONAL_DHONDT", PolicyDomain.ELECTORAL_SYSTEM,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 4.0, ModifierType.CITIZEN_SATISFACTION, 0.03),
                Set.of(), Set.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY), 4);
        reg("SINGLE_PARTY_LIST", PolicyDomain.ELECTORAL_SYSTEM,
                Map.of(ModifierType.ADMINISTRATIVE_COSTS, -0.04, ModifierType.POLITICAL_LEGITIMACY, -3.0),
                Set.of("COMMUNISM", "SOCIALISM", "FASCISM", "NATIONALISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE), 6);
        reg("PARTY_CONGRESS", PolicyDomain.ELECTORAL_SYSTEM,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 3.0, ModifierType.POLITICAL_REFORM_DURATION, 0.08),
                Set.of("COMMUNISM", "SOCIALISM", "NATIONALISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.PARLIAMENTARY_REPUBLIC), 5);
        reg("APPOINTED_COUNCIL", PolicyDomain.ELECTORAL_SYSTEM,
                Map.of(ModifierType.POLITICAL_REFORM_DURATION, -0.08, ModifierType.POLITICAL_LEGITIMACY, -5.0, ModifierType.CITIZEN_SATISFACTION, -0.05),
                Set.of("MONARCHISM", "FASCISM", "NATIONALISM", "CONSERVATISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ABSOLUTE_MONARCHY, Politics.Government.MILITARY_GOVERNMENT, Politics.Government.ONE_PARTY_STATE), 8);

        // 2. Government Term Duration
        reg("TERM_7_DAYS", PolicyDomain.TERM_DURATION,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 3.0, ModifierType.ADMINISTRATIVE_COSTS, 0.03),
                Set.of(), Set.of(), 2);
        reg("TERM_14_DAYS", PolicyDomain.TERM_DURATION,
                Map.of(), Set.of(), Set.of(), 2);
        reg("TERM_21_DAYS", PolicyDomain.TERM_DURATION,
                Map.of(ModifierType.NATIONAL_STABILITY, 2.0, ModifierType.POLITICAL_REFORM_DURATION, 0.05),
                Set.of(), Set.of(), 3);
        reg("TERM_30_DAYS", PolicyDomain.TERM_DURATION,
                Map.of(ModifierType.NATIONAL_STABILITY, 3.0, ModifierType.POLITICAL_LEGITIMACY, -2.0),
                Set.of(), Set.of(), 4);

        // 3. Political Party Rules
        reg("MULTIPARTY_FREE", PolicyDomain.POLITICAL_PARTY_RULES,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.04, ModifierType.IMMIGRATION_ATTRACTIVENESS, 0.04, ModifierType.POLITICAL_LEGITIMACY, 4.0),
                Set.of("LIBERALISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "SOCIALISM", "MONARCHISM", "NATIONALISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY), 5);
        reg("THRESHOLD_RESTRICTED", PolicyDomain.POLITICAL_PARTY_RULES,
                Map.of(ModifierType.NATIONAL_STABILITY, 4.0, ModifierType.POLITICAL_REFORM_DURATION, 0.05),
                Set.of(), Set.of(), 4);
        reg("RULING_PARTY_DOMINANT", PolicyDomain.POLITICAL_PARTY_RULES,
                Map.of(ModifierType.ADMINISTRATIVE_COSTS, -0.04, ModifierType.CITIZEN_SATISFACTION, -0.04, ModifierType.DIPLOMATIC_FLEXIBILITY, -0.04),
                Set.of("SOCIALISM", "COMMUNISM", "NATIONALISM", "FASCISM", "CONSERVATISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.MILITARY_GOVERNMENT), 6);
        reg("SINGLE_PARTY_ONLY", PolicyDomain.POLITICAL_PARTY_RULES,
                Map.of(ModifierType.POLITICAL_REFORM_DURATION, -0.06, ModifierType.CITIZEN_SATISFACTION, -0.06, ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.06),
                Set.of("COMMUNISM", "SOCIALISM", "FASCISM", "NATIONALISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.MILITARY_GOVERNMENT), 8);
        reg("PARTIES_SUSPENDED", PolicyDomain.POLITICAL_PARTY_RULES,
                Map.of(ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.05, ModifierType.CITIZEN_SATISFACTION, -0.08, ModifierType.POLITICAL_LEGITIMACY, -6.0),
                Set.of("FASCISM", "MONARCHISM", "NATIONALISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ABSOLUTE_MONARCHY, Politics.Government.MILITARY_GOVERNMENT), 10);

        // 4. Executive Authority
        reg("PARLIAMENTARY_SUPREMACY", PolicyDomain.EXECUTIVE_AUTHORITY,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 4.0, ModifierType.POLITICAL_REFORM_DURATION, 0.08),
                Set.of(), Set.of(Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY), 4);
        reg("BALANCED_SEPARATION", PolicyDomain.EXECUTIVE_AUTHORITY,
                Map.of(ModifierType.NATIONAL_STABILITY, 3.0),
                Set.of(), Set.of(), 3);
        reg("STRONG_PRESIDENCY", PolicyDomain.EXECUTIVE_AUTHORITY,
                Map.of(ModifierType.POLITICAL_REFORM_DURATION, -0.06, ModifierType.ADMINISTRATIVE_COSTS, -0.03, ModifierType.POLITICAL_LEGITIMACY, -2.0),
                Set.of(), Set.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.ONE_PARTY_STATE), 5);
        reg("CENTRALIZED_DECREE", PolicyDomain.EXECUTIVE_AUTHORITY,
                Map.of(ModifierType.CONSTRUCTION_EFFICIENCY, 0.05, ModifierType.POLITICAL_REFORM_DURATION, -0.10, ModifierType.CITIZEN_SATISFACTION, -0.06, ModifierType.NATIONAL_STABILITY, -4.0),
                Set.of("FASCISM", "COMMUNISM", "NATIONALISM", "MONARCHISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.MILITARY_GOVERNMENT, Politics.Government.ABSOLUTE_MONARCHY), 8);
        reg("ROYAL_PREROGATIVE", PolicyDomain.EXECUTIVE_AUTHORITY,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 6.0, ModifierType.NATIONAL_STABILITY, 3.0, ModifierType.POLITICAL_REFORM_DURATION, 0.10),
                Set.of("MONARCHISM", "CONSERVATISM", "NON_ALIGNED"),
                Set.of(Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ABSOLUTE_MONARCHY), 5);

        // 5. Parliamentary Authority
        reg("FULL_LEGISLATIVE", PolicyDomain.PARLIAMENTARY_AUTHORITY,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 4.0, ModifierType.TAX_COLLECTION_EFFICIENCY, 0.03),
                Set.of(), Set.of(Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.PRESIDENTIAL_REPUBLIC), 4);
        reg("SHARED_VETO", PolicyDomain.PARLIAMENTARY_AUTHORITY,
                Map.of(ModifierType.NATIONAL_STABILITY, 2.0),
                Set.of(), Set.of(), 3);
        reg("CONSENSUS_COUNCIL", PolicyDomain.PARLIAMENTARY_AUTHORITY,
                Map.of(ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.04, ModifierType.ADMINISTRATIVE_COSTS, 0.04),
                Set.of("COMMUNISM", "SOCIALISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.PARLIAMENTARY_REPUBLIC), 4);
        reg("ADVISORY_CHAMBER", PolicyDomain.PARLIAMENTARY_AUTHORITY,
                Map.of(ModifierType.ADMINISTRATIVE_COSTS, -0.05, ModifierType.POLITICAL_LEGITIMACY, -5.0),
                Set.of("MONARCHISM", "FASCISM", "NATIONALISM", "CONSERVATISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ABSOLUTE_MONARCHY, Politics.Government.MILITARY_GOVERNMENT, Politics.Government.ONE_PARTY_STATE), 6);

        // 6. Constitutional Amendment Procedures
        reg("SUPERMAJORITY_2_3", PolicyDomain.CONSTITUTIONAL_AMENDMENT,
                Map.of(ModifierType.NATIONAL_STABILITY, 3.0),
                Set.of(), Set.of(), 3);
        reg("SUPERMAJORITY_AND_REFERENDUM", PolicyDomain.CONSTITUTIONAL_AMENDMENT,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 6.0, ModifierType.NATIONAL_STABILITY, 4.0, ModifierType.POLITICAL_REFORM_DURATION, 0.15),
                Set.of(), Set.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY), 4);
        reg("PARTY_CONGRESS_2_3", PolicyDomain.CONSTITUTIONAL_AMENDMENT,
                Map.of(ModifierType.NATIONAL_STABILITY, 2.0, ModifierType.POLITICAL_REFORM_DURATION, -0.05),
                Set.of("COMMUNISM", "SOCIALISM", "NATIONALISM", "FASCISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ONE_PARTY_STATE), 4);
        reg("EXECUTIVE_CHARTER", PolicyDomain.CONSTITUTIONAL_AMENDMENT,
                Map.of(ModifierType.POLITICAL_REFORM_DURATION, -0.10, ModifierType.POLITICAL_LEGITIMACY, -4.0),
                Set.of("MONARCHISM", "FASCISM", "NATIONALISM", "NON_ALIGNED"),
                Set.of(Politics.Government.ABSOLUTE_MONARCHY, Politics.Government.MILITARY_GOVERNMENT), 6);

        // 7. Citizenship Policy (synced with Parliament.citizenshipPolicy!)
        reg("OPEN", PolicyDomain.CITIZENSHIP_POLICY,
                Map.of(ModifierType.IMMIGRATION_ATTRACTIVENESS, 0.08, ModifierType.ADMINISTRATIVE_COSTS, 0.03),
                Set.of(), Set.of(), 2);
        reg("INVITE_ONLY", PolicyDomain.CITIZENSHIP_POLICY,
                Map.of(ModifierType.NATIONAL_STABILITY, 2.0, ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.05),
                Set.of(), Set.of(), 2);
        reg("CLOSED", PolicyDomain.CITIZENSHIP_POLICY,
                Map.of(ModifierType.NATIONAL_STABILITY, 4.0, ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.25, ModifierType.TRADE_EFFICIENCY, -0.04),
                Set.of(), Set.of(), 4);

        // 8. Economic Ownership Model
        reg("FREE_MARKET", PolicyDomain.ECONOMIC_OWNERSHIP,
                Map.of(ModifierType.PRIVATE_FACTORY_EFFICIENCY, 0.08, ModifierType.TRADE_EFFICIENCY, 0.06, ModifierType.PUBLIC_FACTORY_EFFICIENCY, -0.06, ModifierType.GOVERNMENT_EXPENDITURE, 0.04),
                Set.of("LIBERALISM", "CONSERVATISM", "MONARCHISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 5);
        reg("MIXED_ECONOMY", PolicyDomain.ECONOMIC_OWNERSHIP,
                Map.of(ModifierType.PRIVATE_FACTORY_EFFICIENCY, 0.03, ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.03, ModifierType.ADMINISTRATIVE_COSTS, 0.03),
                Set.of(), Set.of(), 3);
        reg("COOPERATIVE_PUBLIC", PolicyDomain.ECONOMIC_OWNERSHIP,
                Map.of(ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.08, ModifierType.CITIZEN_SATISFACTION, 0.04, ModifierType.PRIVATE_FACTORY_EFFICIENCY, -0.06, ModifierType.ADMINISTRATIVE_COSTS, 0.05),
                Set.of("SOCIAL_DEMOCRACY", "SOCIALISM", "COMMUNISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 5);
        reg("STATE_PLANNED", PolicyDomain.ECONOMIC_OWNERSHIP,
                Map.of(ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.10, ModifierType.CONSTRUCTION_EFFICIENCY, 0.06, ModifierType.PRIVATE_FACTORY_EFFICIENCY, -0.12, ModifierType.ADMINISTRATIVE_COSTS, 0.10, ModifierType.TRADE_EFFICIENCY, -0.05),
                Set.of("COMMUNISM", "SOCIALISM", "FASCISM", "NATIONALISM"),
                Set.of(), 7);
        reg("NATIONAL_PROTECTIONIST", PolicyDomain.ECONOMIC_OWNERSHIP,
                Map.of(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.05, ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.05, ModifierType.TRADE_EFFICIENCY, -0.10),
                Set.of("NATIONALISM", "CONSERVATISM", "FASCISM", "MONARCHISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 5);
        reg("AGRARIAN_RURAL", PolicyDomain.ECONOMIC_OWNERSHIP,
                Map.of(ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.06, ModifierType.TRADE_EFFICIENCY, 0.04, ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, -0.04),
                Set.of("AGRARIANISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "MONARCHISM", "NON_ALIGNED"),
                Set.of(), 4);

        // 9. Public Welfare Expenditure
        reg("MINIMAL_WELFARE", PolicyDomain.PUBLIC_WELFARE,
                Map.of(ModifierType.GOVERNMENT_EXPENDITURE, -0.08, ModifierType.CITIZEN_SATISFACTION, -0.05, ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.04),
                Set.of(), Set.of(), 3);
        reg("STANDARD_SERVICES", PolicyDomain.PUBLIC_WELFARE,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.03, ModifierType.GOVERNMENT_EXPENDITURE, 0.03),
                Set.of(), Set.of(), 2);
        reg("COMPREHENSIVE_WELFARE", PolicyDomain.PUBLIC_WELFARE,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.10, ModifierType.IMMIGRATION_ATTRACTIVENESS, 0.08, ModifierType.NATIONAL_STABILITY, 4.0, ModifierType.GOVERNMENT_EXPENDITURE, 0.12, ModifierType.ADMINISTRATIVE_COSTS, 0.05),
                Set.of("SOCIAL_DEMOCRACY", "SOCIALISM", "COMMUNISM", "LIBERALISM", "NON_ALIGNED"),
                Set.of(), 4);
        reg("STATE_RATIONING", PolicyDomain.PUBLIC_WELFARE,
                Map.of(ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.04, ModifierType.MILITARY_MAINTENANCE_EXPENDITURE, -0.06, ModifierType.CITIZEN_SATISFACTION, -0.08, ModifierType.ADMINISTRATIVE_COSTS, 0.08),
                Set.of("COMMUNISM", "FASCISM", "NATIONALISM", "SOCIALISM", "NON_ALIGNED"),
                Set.of(), 5);

        // 10. Taxation Policy
        reg("LOW_TAX_INCENTIVE", PolicyDomain.TAXATION_POLICY,
                Map.of(ModifierType.PRIVATE_FACTORY_EFFICIENCY, 0.05, ModifierType.CITIZEN_SATISFACTION, 0.04, ModifierType.TAX_COLLECTION_EFFICIENCY, -0.08),
                Set.of(), Set.of(), 3);
        reg("BALANCED_TAXATION", PolicyDomain.TAXATION_POLICY,
                Map.of(), Set.of(), Set.of(), 2);
        reg("PROGRESSIVE_TAXATION", PolicyDomain.TAXATION_POLICY,
                Map.of(ModifierType.TAX_COLLECTION_EFFICIENCY, 0.06, ModifierType.CITIZEN_SATISFACTION, 0.03, ModifierType.ADMINISTRATIVE_COSTS, 0.04, ModifierType.PRIVATE_FACTORY_EFFICIENCY, -0.03),
                Set.of(), Set.of(), 3);
        reg("STATE_EXTRACTION", PolicyDomain.TAXATION_POLICY,
                Map.of(ModifierType.TAX_COLLECTION_EFFICIENCY, 0.10, ModifierType.CITIZEN_SATISFACTION, -0.08, ModifierType.NATIONAL_STABILITY, -4.0),
                Set.of(), Set.of(), 5);

        // 11. Trade Policy
        reg("FREE_TRADE", PolicyDomain.TRADE_POLICY,
                Map.of(ModifierType.TRADE_EFFICIENCY, 0.10, ModifierType.DIPLOMATIC_FLEXIBILITY, 0.05, ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, -0.03),
                Set.of("LIBERALISM", "SOCIAL_DEMOCRACY", "CONSERVATISM", "MONARCHISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("BALANCED_TARIFFS", PolicyDomain.TRADE_POLICY,
                Map.of(), Set.of(), Set.of(), 2);
        reg("PROTECTIONIST", PolicyDomain.TRADE_POLICY,
                Map.of(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.05, ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.04, ModifierType.TRADE_EFFICIENCY, -0.10),
                Set.of(), Set.of(), 4);
        reg("AUTARKY_CONTROLS", PolicyDomain.TRADE_POLICY,
                Map.of(ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.06, ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.06, ModifierType.TRADE_EFFICIENCY, -0.18, ModifierType.DIPLOMATIC_FLEXIBILITY, -0.08),
                Set.of("COMMUNISM", "FASCISM", "NATIONALISM", "SOCIALISM"),
                Set.of(), 6);

        // 12. Industrial Policy
        reg("PRIVATE_ENTERPRISE", PolicyDomain.INDUSTRIAL_POLICY,
                Map.of(ModifierType.PRIVATE_FACTORY_EFFICIENCY, 0.08, ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT, 0.04, ModifierType.PUBLIC_FACTORY_EFFICIENCY, -0.05),
                Set.of("LIBERALISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "MONARCHISM", "NON_ALIGNED"),
                Set.of(), 4);
        reg("MIXED_INDUSTRIAL", PolicyDomain.INDUSTRIAL_POLICY,
                Map.of(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.03, ModifierType.INFRASTRUCTURE_MAINTENANCE, 0.02),
                Set.of(), Set.of(), 2);
        reg("PUBLIC_WORKS_PRIORITY", PolicyDomain.INDUSTRIAL_POLICY,
                Map.of(ModifierType.CONSTRUCTION_EFFICIENCY, 0.08, ModifierType.INFRASTRUCTURE_MAINTENANCE, -0.06, ModifierType.GOVERNMENT_EXPENDITURE, 0.08),
                Set.of(), Set.of(), 4);
        reg("FIVE_YEAR_PLAN", PolicyDomain.INDUSTRIAL_POLICY,
                Map.of(ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.10, ModifierType.CONSTRUCTION_EFFICIENCY, 0.08, ModifierType.ADMINISTRATIVE_COSTS, 0.10, ModifierType.PRIVATE_FACTORY_EFFICIENCY, -0.08),
                Set.of("COMMUNISM", "SOCIALISM"),
                Set.of(), 6);
        reg("WAR_INDUSTRY_FOCUS", PolicyDomain.INDUSTRIAL_POLICY,
                Map.of(ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.08, ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.05, ModifierType.CITIZEN_SATISFACTION, -0.06, ModifierType.MILITARY_MAINTENANCE_EXPENDITURE, 0.08),
                Set.of("FASCISM", "NATIONALISM", "COMMUNISM", "MONARCHISM", "NON_ALIGNED"),
                Set.of(), 5);

        // 12b. Agricultural Policy (10 ideology-aligned presets; never confiscates authorized property)
        reg("COLLECTIVE_STATE_AGRICULTURE", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST, -0.05, ModifierType.IRRIGATION_INFRASTRUCTURE_COST, -0.05, ModifierType.ADMINISTRATIVE_COSTS, 0.04),
                Set.of("COMMUNISM", "SOCIALISM", "NON_ALIGNED"),
                Set.of(), 5);
        reg("COOPERATIVE_PUBLIC_INVESTMENT", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.IRRIGATION_INFRASTRUCTURE_COST, -0.06, ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST, -0.04, ModifierType.GOVERNMENT_EXPENDITURE, 0.04),
                Set.of("SOCIALISM", "SOCIAL_DEMOCRACY", "COMMUNISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 4);
        reg("AGRICULTURAL_SUBSIDIES_RURAL_SERVICES", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.03, ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST, -0.05, ModifierType.GOVERNMENT_EXPENDITURE, 0.05),
                Set.of("SOCIAL_DEMOCRACY", "SOCIALISM", "LIBERALISM", "CONSERVATISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("PRIVATE_AGRIBUSINESS_FOOD_TRADE", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST, -0.08, ModifierType.TRADE_EFFICIENCY, 0.03, ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST, 0.04),
                Set.of("LIBERALISM", "CONSERVATISM", "MONARCHISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("FAMILY_FARMS_SMALL_PRODUCERS", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.NATIONAL_STABILITY, 2.0, ModifierType.ANIMAL_BREEDING_COOLDOWN, -0.05, ModifierType.AGRICULTURAL_MACHINERY_EFFICIENCY, -0.03),
                Set.of("CONSERVATISM", "AGRARIANISM", "MONARCHISM", "SOCIAL_DEMOCRACY", "LIBERALISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("DOMESTIC_FOOD_SELF_SUFFICIENCY", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.05, ModifierType.IRRIGATION_INFRASTRUCTURE_COST, -0.04, ModifierType.TRADE_EFFICIENCY, -0.04),
                Set.of("NATIONALISM", "CONSERVATISM", "FASCISM", "AGRARIANISM", "COMMUNISM", "NON_ALIGNED"),
                Set.of(), 4);
        reg("AGRICULTURAL_ESTATES_RURAL_DEV", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 2.0, ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST, -0.05, ModifierType.POLITICAL_REFORM_DURATION, 0.04),
                Set.of("MONARCHISM", "CONSERVATISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 4);
        reg("CENTRALIZED_AGRICULTURAL_ADMIN", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.AGRICULTURAL_FUEL_CONSUMPTION, -0.05, ModifierType.CITIZEN_SATISFACTION, -0.04, ModifierType.ADMINISTRATIVE_COSTS, 0.05),
                Set.of("FASCISM", "NATIONALISM", "COMMUNISM", "NON_ALIGNED"),
                Set.of(), 5);
        reg("AGRARIAN_SPECIALIZATION_RURAL_DEV", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST, -0.05, ModifierType.IRRIGATION_INFRASTRUCTURE_COST, -0.05, ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST, 0.04),
                Set.of("AGRARIANISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "NON_ALIGNED"),
                Set.of(), 3);
        reg("FLEXIBLE_AGRICULTURAL_POLICIES", PolicyDomain.AGRICULTURAL_POLICY,
                Map.of(),
                Set.of(), Set.of(), 2);

        // 12c. Property Ownership Policy (controls plot ownership models, sales, foreign ownership & oversight)
        reg("FREE_PROPERTY_MARKET", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(ModifierType.TRADE_EFFICIENCY, 0.03),
                Set.of("LIBERALISM", "CONSERVATISM", "MONARCHISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("MIXED_PROPERTY_REGIME", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(),
                Set.of(), Set.of(), 2);
        reg("COOPERATIVE_PUBLIC_PROPERTY", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.02, ModifierType.ADMINISTRATIVE_COSTS, 0.02),
                Set.of("SOCIAL_DEMOCRACY", "SOCIALISM", "COMMUNISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("SOCIALIST_PRODUCTIVE_CONTROL", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(ModifierType.ADMINISTRATIVE_COSTS, 0.04, ModifierType.NATIONAL_STABILITY, 2.0),
                Set.of("COMMUNISM", "SOCIALISM"),
                Set.of(), 5);
        reg("STATE_OVERSIGHT_PROPERTY", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(ModifierType.ADMINISTRATIVE_COSTS, 0.03, ModifierType.NATIONAL_STABILITY, 1.0),
                Set.of("FASCISM", "NATIONALISM", "MONARCHISM", "COMMUNISM", "NON_ALIGNED"),
                Set.of(), 4);
        reg("DOMESTIC_CITIZEN_PROPERTY", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(ModifierType.NATIONAL_STABILITY, 2.0, ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.04),
                Set.of("NATIONALISM", "CONSERVATISM", "FASCISM", "MONARCHISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("AGRARIAN_LAND_PROTECTION", PolicyDomain.PROPERTY_OWNERSHIP_POLICY,
                Map.of(ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.03),
                Set.of("AGRARIANISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "NON_ALIGNED"),
                Set.of(), 3);

        // 12d. Housing & Rental Market Policy (controls rent caps, tenant protection & public/free housing)
        reg("UNREGULATED_RENTAL_MARKET", PolicyDomain.HOUSING_RENTAL_POLICY,
                Map.of(),
                Set.of("LIBERALISM", "CONSERVATISM", "MONARCHISM", "NATIONALISM", "AGRARIANISM", "NON_ALIGNED"),
                Set.of(), 2);
        reg("TENANT_PROTECTION_RENT_CAPS", PolicyDomain.HOUSING_RENTAL_POLICY,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.02, ModifierType.ADMINISTRATIVE_COSTS, 0.02),
                Set.of(), Set.of(), 3);
        reg("PUBLIC_SUBSIDIZED_HOUSING", PolicyDomain.HOUSING_RENTAL_POLICY,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.04, ModifierType.GOVERNMENT_EXPENDITURE, 0.04),
                Set.of("SOCIAL_DEMOCRACY", "SOCIALISM", "COMMUNISM", "MONARCHISM", "CONSERVATISM", "NON_ALIGNED"),
                Set.of(), 3);
        reg("UNIVERSAL_FREE_HOUSING", PolicyDomain.HOUSING_RENTAL_POLICY,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.05, ModifierType.IMMIGRATION_ATTRACTIVENESS, 0.04, ModifierType.GOVERNMENT_EXPENDITURE, 0.06),
                Set.of("COMMUNISM", "SOCIALISM", "SOCIAL_DEMOCRACY", "NON_ALIGNED"),
                Set.of(), 4);

        // 13. Military Service Policy (mirrors ServiceLaw ids; actual law change routes through MilitaryService!)
        reg("VOLUNTEER_ONLY", PolicyDomain.MILITARY_SERVICE_POLICY,
                Map.of(ModifierType.CITIZEN_SATISFACTION, 0.03, ModifierType.MILITARY_MAINTENANCE_EXPENDITURE, -0.05),
                Set.of(), Set.of(), 1);
        reg("LIMITED_CONSCRIPTION", PolicyDomain.MILITARY_SERVICE_POLICY,
                Map.of(ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.04, ModifierType.MILITARY_MAINTENANCE_EXPENDITURE, 0.04),
                Set.of(), Set.of(), 2);
        reg("EXTENSIVE_CONSCRIPTION", PolicyDomain.MILITARY_SERVICE_POLICY,
                Map.of(ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.08, ModifierType.MILITARY_MAINTENANCE_EXPENDITURE, 0.10, ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, -0.04),
                Set.of(), Set.of(), 4);

        // 14. Emergency Government Procedures
        reg("CONSTITUTIONAL_SAFEGUARDS", PolicyDomain.EMERGENCY_PROCEDURES,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 4.0, ModifierType.NATIONAL_STABILITY, 2.0),
                Set.of(), Set.of(), 3);
        reg("PARLIAMENTARY_EMERGENCY", PolicyDomain.EMERGENCY_PROCEDURES,
                Map.of(ModifierType.NATIONAL_STABILITY, 3.0, ModifierType.ADMINISTRATIVE_COSTS, 0.04),
                Set.of(), Set.of(), 3);
        reg("EXECUTIVE_MARTIAL_LAW", PolicyDomain.EMERGENCY_PROCEDURES,
                Map.of(ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.06, ModifierType.POLITICAL_LEGITIMACY, -6.0, ModifierType.CITIZEN_SATISFACTION, -0.06, ModifierType.DIPLOMATIC_FLEXIBILITY, -0.06),
                Set.of("FASCISM", "NATIONALISM", "COMMUNISM", "MONARCHISM", "NON_ALIGNED"),
                Set.of(), 6);

        // 15. Royal Succession Rules
        reg("NONE_REPUBLICAN", PolicyDomain.ROYAL_SUCCESSION,
                Map.of(),
                Set.of(), Set.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.ONE_PARTY_STATE, Politics.Government.MILITARY_GOVERNMENT), 1);
        reg("HEREDITARY_DESIGNATED_HEIR", PolicyDomain.ROYAL_SUCCESSION,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 6.0, ModifierType.NATIONAL_STABILITY, 3.0),
                Set.of(), Set.of(Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ABSOLUTE_MONARCHY), 3);
        reg("CONSTITUTIONAL_PARLIAMENTARY_CONSENT", PolicyDomain.ROYAL_SUCCESSION,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 8.0, ModifierType.CITIZEN_SATISFACTION, 0.03, ModifierType.POLITICAL_REFORM_DURATION, 0.08),
                Set.of(), Set.of(Politics.Government.CONSTITUTIONAL_MONARCHY), 4);
        reg("ELECTIVE_COUNCIL", PolicyDomain.ROYAL_SUCCESSION,
                Map.of(ModifierType.POLITICAL_LEGITIMACY, 4.0, ModifierType.ADMINISTRATIVE_COSTS, 0.03),
                Set.of(), Set.of(Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ABSOLUTE_MONARCHY), 4);
    }

    private static void reg(
            String id,
            PolicyDomain domain,
            Map<ModifierType, Double> mods,
            Set<String> allowedIdeologies,
            Set<Politics.Government> allowedGovernments,
            int stabCost
    ) {
        String keyBase = "hn.policy.opt." + id.toLowerCase(Locale.ROOT);
        Map<ModifierType, Double> clamped = new EnumMap<>(ModifierType.class);
        mods.forEach((k, v) -> clamped.put(k, k.clamp(v)));
        PolicyOption opt = new PolicyOption(
                id,
                domain,
                keyBase + ".title",
                keyBase + ".desc",
                Collections.unmodifiableMap(clamped),
                Set.copyOf(allowedIdeologies),
                Set.copyOf(allowedGovernments),
                stabCost
        );
        BY_ID.put(id, opt);
        BY_DOMAIN.get(domain).add(opt);
    }

    private NationalPolicyCatalog() {}

    public static PolicyOption byId(String id) {
        if (id == null || id.isBlank()) return null;
        return BY_ID.get(id.trim().toUpperCase(Locale.ROOT));
    }

    public static List<PolicyOption> optionsFor(PolicyDomain domain) {
        return Collections.unmodifiableList(BY_DOMAIN.getOrDefault(domain, List.of()));
    }

    public static Collection<PolicyOption> all() {
        return Collections.unmodifiableCollection(BY_ID.values());
    }

    public static String defaultOptionFor(PolicyDomain domain, Politics.Government gov, IdeologyModels.IdeologyDefinition def) {
        if (def != null && def.defaultPolicies().containsKey(domain)) {
            String candidate = def.defaultPolicies().get(domain);
            PolicyOption opt = byId(candidate);
            if (opt != null && opt.domain() == domain && opt.isCompatible(def.id(), gov)) {
                return opt.id();
            }
        }
        return switch (domain) {
            case ELECTORAL_SYSTEM -> gov == Politics.Government.ABSOLUTE_MONARCHY || gov == Politics.Government.MILITARY_GOVERNMENT
                    ? "APPOINTED_COUNCIL"
                    : (gov == Politics.Government.ONE_PARTY_STATE ? "SINGLE_PARTY_LIST" : "PROPORTIONAL_DHONDT");
            case TERM_DURATION -> "TERM_14_DAYS";
            case POLITICAL_PARTY_RULES -> gov == Politics.Government.ONE_PARTY_STATE
                    ? "SINGLE_PARTY_ONLY"
                    : (gov == Politics.Government.ABSOLUTE_MONARCHY || gov == Politics.Government.MILITARY_GOVERNMENT
                    ? "PARTIES_SUSPENDED" : "MULTIPARTY_FREE");
            case EXECUTIVE_AUTHORITY -> switch (gov == null ? Politics.Government.PRESIDENTIAL_REPUBLIC : gov) {
                case PARLIAMENTARY_REPUBLIC -> "PARLIAMENTARY_SUPREMACY";
                case CONSTITUTIONAL_MONARCHY, ABSOLUTE_MONARCHY -> "ROYAL_PREROGATIVE";
                case ONE_PARTY_STATE, MILITARY_GOVERNMENT -> "CENTRALIZED_DECREE";
                default -> "BALANCED_SEPARATION";
            };
            case PARLIAMENTARY_AUTHORITY -> gov == Politics.Government.ABSOLUTE_MONARCHY || gov == Politics.Government.MILITARY_GOVERNMENT
                    ? "ADVISORY_CHAMBER"
                    : (gov == Politics.Government.ONE_PARTY_STATE ? "CONSENSUS_COUNCIL" : "FULL_LEGISLATIVE");
            case CONSTITUTIONAL_AMENDMENT -> gov == Politics.Government.ABSOLUTE_MONARCHY || gov == Politics.Government.MILITARY_GOVERNMENT
                    ? "EXECUTIVE_CHARTER"
                    : (gov == Politics.Government.ONE_PARTY_STATE ? "PARTY_CONGRESS_2_3" : "SUPERMAJORITY_2_3");
            case CITIZENSHIP_POLICY -> "OPEN";
            case ECONOMIC_OWNERSHIP -> "MIXED_ECONOMY";
            case PUBLIC_WELFARE -> "STANDARD_SERVICES";
            case TAXATION_POLICY -> "BALANCED_TAXATION";
            case TRADE_POLICY -> "BALANCED_TARIFFS";
            case INDUSTRIAL_POLICY -> "MIXED_INDUSTRIAL";
            case AGRICULTURAL_POLICY -> "FLEXIBLE_AGRICULTURAL_POLICIES";
            case PROPERTY_OWNERSHIP_POLICY -> {
                String id = def == null ? "NON_ALIGNED" : def.id();
                yield switch (id) {
                    case "LIBERALISM" -> "FREE_PROPERTY_MARKET";
                    case "SOCIAL_DEMOCRACY" -> "COOPERATIVE_PUBLIC_PROPERTY";
                    case "SOCIALISM", "COMMUNISM" -> "SOCIALIST_PRODUCTIVE_CONTROL";
                    case "FASCISM" -> "STATE_OVERSIGHT_PROPERTY";
                    case "NATIONALISM" -> "DOMESTIC_CITIZEN_PROPERTY";
                    case "AGRARIANISM" -> "AGRARIAN_LAND_PROTECTION";
                    default -> "MIXED_PROPERTY_REGIME";
                };
            }
            case HOUSING_RENTAL_POLICY -> {
                String id = def == null ? "NON_ALIGNED" : def.id();
                yield switch (id) {
                    case "LIBERALISM", "CONSERVATISM", "FASCISM", "NATIONALISM", "AGRARIANISM" -> "UNREGULATED_RENTAL_MARKET";
                    case "SOCIAL_DEMOCRACY" -> "PUBLIC_SUBSIDIZED_HOUSING";
                    case "SOCIALISM", "COMMUNISM" -> "UNIVERSAL_FREE_HOUSING";
                    case "MONARCHISM" -> "PUBLIC_SUBSIDIZED_HOUSING";
                    default -> "TENANT_PROTECTION_RENT_CAPS";
                };
            }
            case MILITARY_SERVICE_POLICY -> "VOLUNTEER_ONLY";
            case EMERGENCY_PROCEDURES -> "CONSTITUTIONAL_SAFEGUARDS";
            case ROYAL_SUCCESSION -> (gov == Politics.Government.CONSTITUTIONAL_MONARCHY || gov == Politics.Government.ABSOLUTE_MONARCHY)
                    ? "HEREDITARY_DESIGNATED_HEIR" : "NONE_REPUBLICAN";
        };
    }
}
