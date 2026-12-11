package dev.zeorez.historicalnations.military;

import java.util.Locale;

/**
 * The seven Hearts of Iron IV conscription laws. Persistent identifiers are the enum names and
 * must never be renamed. Icons are the original HOI4 sprites GFX_idea_&lt;id&gt; (interface/ideas.gfx).
 */
public enum ServiceLaw {
    DISARMED_NATION, VOLUNTEER_ONLY, LIMITED_CONSCRIPTION, EXTENSIVE_CONSCRIPTION,
    SERVICE_BY_REQUIREMENT, ALL_ADULTS_SERVE, SCRAPING_THE_BARREL;

    public String id() { return name().toLowerCase(Locale.ROOT); }
    public String key() { return "hn.military.law." + id(); }
    /** Converted from gfx/interface/ideas/idea_&lt;id&gt;.dds into textures/gui/hoi4/law_&lt;id&gt;.png. */
    public String texture() { return "textures/gui/hoi4/law_" + id() + ".png"; }
    public boolean totalMobilization() { return this == ALL_ADULTS_SERVE || this == SCRAPING_THE_BARREL; }

    public static ServiceLaw parse(String raw) {
        if (raw == null) return null;
        try { return valueOf(raw.trim().toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { return null; }
    }
}
