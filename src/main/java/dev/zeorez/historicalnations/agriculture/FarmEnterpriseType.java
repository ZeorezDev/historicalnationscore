package dev.zeorez.historicalnations.agriculture;

import java.util.Locale;

/**
 * Agricultural enterprise classifications attached as management and ownership metadata
 * to existing {@code FARM} plots and 3D {@code FARM} quarters.
 *
 * These are NEVER separate claim types and NEVER merge, delete, or replace underlying parcels.
 */
public enum FarmEnterpriseType {
    PRIVATE_FARM("private_farm", 0xFFD4AF55, false),
    MUNICIPAL_FARM("municipal_farm", 0xFF4A98B8, true),
    STATE_FARM("state_farm", 0xFFB8473D, true),
    COLLECTIVE_FARM("collective_farm", 0xFF6B8E3A, true);

    public final String id;
    public final int badgeArgb;
    public final boolean publicOrCollective;

    FarmEnterpriseType(String id, int badgeArgb, boolean publicOrCollective) {
        this.id = id;
        this.badgeArgb = badgeArgb;
        this.publicOrCollective = publicOrCollective;
    }

    public String titleKey() {
        return "hn.agriculture.type." + id + ".title";
    }

    public String descKey() {
        return "hn.agriculture.type." + id + ".desc";
    }

    public boolean isPublicOrCollective() {
        return publicOrCollective;
    }

    public static FarmEnterpriseType parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim().toUpperCase(Locale.ROOT);
        for (FarmEnterpriseType t : values()) {
            if (t.name().equals(clean) || t.id.equalsIgnoreCase(clean)) {
                return t;
            }
        }
        return switch (clean) {
            case "PRIVATE", "OZEL", "ÖZEL" -> PRIVATE_FARM;
            case "MUNICIPAL", "TOWN", "BELEDIYE" -> MUNICIPAL_FARM;
            case "STATE", "NATIONAL", "DEVLET" -> STATE_FARM;
            case "COLLECTIVE", "COOP", "COOPERATIVE", "KOLEKTIF" -> COLLECTIVE_FARM;
            default -> null;
        };
    }
}
