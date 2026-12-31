package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.agriculture.FarmEnterpriseType;
import dev.zeorez.historicalnations.industry.FactoryRegistry;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.Locale;

/**
 * Unified property ownership models, collective roles, and contract/collective permissions
 * shared across all 13 existing HNC plot types (including FARM enterprises and INDUSTRIAL factories).
 *
 * Legal ownership is strictly separated from tenancy, public occupancy, and temporary access permissions.
 */
public final class PropertyOwnership {
    private PropertyOwnership() {}

    public enum OwnershipModel {
        PRIVATE("hn.property.ownership.private", "hn.property.ownership.private.desc", 0xD8A74A),
        MUNICIPAL("hn.property.ownership.municipal", "hn.property.ownership.municipal.desc", 0x5B9BD5),
        STATE("hn.property.ownership.state", "hn.property.ownership.state.desc", 0xC85A5A),
        COLLECTIVE("hn.property.ownership.collective", "hn.property.ownership.collective.desc", 0x6AA84F);

        public final String titleKey;
        public final String descKey;
        public final int accentRgb;

        OwnershipModel(String titleKey, String descKey, int accentRgb) {
            this.titleKey = titleKey;
            this.descKey = descKey;
            this.accentRgb = accentRgb;
        }

        public boolean isPublicOrCollective() {
            return this == MUNICIPAL || this == STATE || this == COLLECTIVE;
        }

        public boolean isInstitutional() {
            return this == MUNICIPAL || this == STATE;
        }

        public FarmEnterpriseType toFarmEnterpriseType() {
            return switch (this) {
                case PRIVATE -> FarmEnterpriseType.PRIVATE_FARM;
                case MUNICIPAL -> FarmEnterpriseType.MUNICIPAL_FARM;
                case STATE -> FarmEnterpriseType.STATE_FARM;
                case COLLECTIVE -> FarmEnterpriseType.COLLECTIVE_FARM;
            };
        }

        public static OwnershipModel fromFarmEnterpriseType(@Nullable FarmEnterpriseType type) {
            if (type == null) return PRIVATE;
            return switch (type) {
                case PRIVATE_FARM -> PRIVATE;
                case MUNICIPAL_FARM -> MUNICIPAL;
                case STATE_FARM -> STATE;
                case COLLECTIVE_FARM -> COLLECTIVE;
            };
        }

        public FactoryRegistry.Ownership toFactoryOwnership() {
            return switch (this) {
                case PRIVATE -> FactoryRegistry.Ownership.PRIVATE;
                case MUNICIPAL, COLLECTIVE -> FactoryRegistry.Ownership.MUNICIPAL;
                case STATE -> FactoryRegistry.Ownership.STATE;
            };
        }

        public static OwnershipModel fromFactoryOwnership(@Nullable FactoryRegistry.Ownership ownership) {
            if (ownership == null) return PRIVATE;
            return switch (ownership) {
                case PRIVATE -> PRIVATE;
                case MUNICIPAL -> MUNICIPAL;
                case STATE -> STATE;
            };
        }

        @Nullable
        public static OwnershipModel parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return null;
            String n = raw.trim().toUpperCase(Locale.ROOT);
            if ("PRIVATE_FARM".equals(n) || "OZEL".equals(n) || "ÖZEL".equals(n)) return PRIVATE;
            if ("MUNICIPAL_FARM".equals(n) || "TOWN".equals(n) || "BELEDIYE".equals(n) || "BELEDİYE".equals(n)) return MUNICIPAL;
            if ("STATE_FARM".equals(n) || "NATION".equals(n) || "DEVLET".equals(n)) return STATE;
            if ("COLLECTIVE_FARM".equals(n) || "COOP".equals(n) || "COOPERATIVE".equals(n) || "KOLEKTIF".equals(n) || "KOLEKTİF".equals(n)) return COLLECTIVE;
            try {
                return valueOf(n);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    public enum CollectiveRole {
        DIRECTOR("hn.property.role.director"),
        MANAGER("hn.property.role.manager"),
        MEMBER("hn.property.role.member"),
        WORKER("hn.property.role.worker");

        public final String titleKey;

        CollectiveRole(String titleKey) {
            this.titleKey = titleKey;
        }

        public EnumSet<PropertyPerm> defaultPerms() {
            return switch (this) {
                case DIRECTOR -> EnumSet.allOf(PropertyPerm.class);
                case MANAGER -> EnumSet.of(
                        PropertyPerm.BUILD, PropertyPerm.DESTROY, PropertyPerm.INTERACT,
                        PropertyPerm.ITEM_USE, PropertyPerm.STORAGE, PropertyPerm.MANAGE_RENTALS,
                        PropertyPerm.MANAGE_FUNCTION
                );
                case MEMBER -> EnumSet.of(
                        PropertyPerm.BUILD, PropertyPerm.DESTROY, PropertyPerm.INTERACT,
                        PropertyPerm.ITEM_USE, PropertyPerm.STORAGE
                );
                case WORKER -> EnumSet.of(PropertyPerm.INTERACT, PropertyPerm.ITEM_USE, PropertyPerm.STORAGE);
            };
        }

        @Nullable
        public static CollectiveRole parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return null;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    public enum PropertyPerm {
        BUILD("hn.property.perm.build"),
        DESTROY("hn.property.perm.destroy"),
        INTERACT("hn.property.perm.interact"),
        ITEM_USE("hn.property.perm.item_use"),
        STORAGE("hn.property.perm.storage"),
        MANAGE_RENTALS("hn.property.perm.manage_rentals"),
        MANAGE_MEMBERS("hn.property.perm.manage_members"),
        MANAGE_FUNCTION("hn.property.perm.manage_function");

        public final String titleKey;

        PropertyPerm(String titleKey) {
            this.titleKey = titleKey;
        }

        public static EnumSet<PropertyPerm> defaultTenantPerms() {
            return EnumSet.of(INTERACT, ITEM_USE, STORAGE);
        }

        public static EnumSet<PropertyPerm> defaultPublicHousingPerms() {
            return EnumSet.of(INTERACT, ITEM_USE, STORAGE);
        }

        @Nullable
        public static PropertyPerm parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return null;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }
}
