package dev.zeorez.historicalnations.party;

import dev.zeorez.historicalnations.core.Politics;

import java.util.Locale;

/**
 * Server- and client-safe unrestricted RGB/HEX party color parsing, normalization (#RRGGBB),
 * HSV <-> RGB conversions, WCAG luminance contrast helpers, and visual metadata for all 10
 * existing {@link Politics.Ideology} categories.
 *
 * Party colors support all 16,777,216 RGB values (#000000 - #FFFFFF) independently of
 * ideology and nation territorial map colors.
 */
public final class PartyColorUtil {
    public static final String DEFAULT_PARTY_HEX = "#D4AF37";
    public static final int DEFAULT_PARTY_RGB = 0xD4AF37;

    /** Curated 1930-1950 historical political color swatches for quick one-click selection. */
    public static final String[] HISTORICAL_SWATCHES = {
            "#CC0000", "#003399", "#D4AF37", "#1F6F8B",
            "#B83227", "#7A4988", "#2E7D32", "#8D5524",
            "#2C3E50", "#9B59B6", "#FFFFFF", "#000000"
    };

    private PartyColorUtil() {}

    /**
     * Validates and normalizes an input HEX color string to canonical uppercase {@code #RRGGBB}.
     * Accepts {@code #RRGGBB} or {@code RRGGBB} (case-insensitive, surrounding whitespace trimmed).
     * Returns {@code null} if invalid.
     */
    public static String normalizeHex(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() != 6) return null;
        for (int i = 0; i < 6; i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) return null;
        }
        return "#" + s.toUpperCase(Locale.ROOT);
    }

    public static boolean isValidHex(String raw) {
        return normalizeHex(raw) != null;
    }

    /**
     * Parses either {@code #RRGGBB} or legacy {@code RRGGBB} into a 24-bit RGB integer ({@code 0x000000..0xFFFFFF}).
     * Returns {@code fallbackRgb & 0xFFFFFF} if empty or invalid.
     */
    public static int parseRgb(String raw, int fallbackRgb) {
        String norm = normalizeHex(raw);
        if (norm == null) return fallbackRgb & 0xFFFFFF;
        try {
            return Integer.parseInt(norm.substring(1), 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return fallbackRgb & 0xFFFFFF;
        }
    }

    public static int parseArgb(String raw, int fallbackRgb) {
        return 0xFF000000 | parseRgb(raw, fallbackRgb);
    }

    public static int withAlpha(int rgb, int alpha255) {
        return ((alpha255 & 0xFF) << 24) | (rgb & 0xFFFFFF);
    }

    public static String formatHex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    /** Returns normalized {@code #RRGGBB} or {@code fallbackHex} if {@code raw} is blank/invalid. */
    public static String normalizeOrDefault(String raw, String fallbackHex) {
        String norm = normalizeHex(raw);
        if (norm != null) return norm;
        String fb = normalizeHex(fallbackHex);
        return fb != null ? fb : DEFAULT_PARTY_HEX;
    }

    /** WCAG 2.1 relative luminance in [0.0, 1.0]. */
    public static double relativeLuminance(int rgb) {
        double r = linearize(((rgb >> 16) & 0xFF) / 255.0);
        double g = linearize(((rgb >> 8) & 0xFF) / 255.0);
        double b = linearize((rgb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /**
     * Returns readable foreground text ARGB when drawn directly ON TOP of {@code bgRgb}
     * without modifying the stored party color.
     */
    public static int readableTextOn(int bgRgb) {
        return relativeLuminance(bgRgb) > 0.42 ? 0xFF15171A : 0xFFF4EFE4;
    }

    /**
     * Returns a contrast-safe border outline ARGB for a swatch, badge, or parliament seat dot
     * rendered on a dark GUI panel ({@code onDarkSurface=true}) or light ballot paper ({@code false}).
     * Ensures #000000 on dark panels and #FFFFFF on light paper remain clearly visible.
     */
    public static int contrastOutlineArgb(int partyRgb, boolean onDarkSurface) {
        double lum = relativeLuminance(partyRgb);
        if (onDarkSurface) {
            return lum < 0.12 ? 0xFFB8B09C : 0xAA0D1012;
        } else {
            return lum > 0.72 ? 0xFF3A342A : 0x8825211B;
        }
    }

    /**
     * When rendering a party name or label directly over a dark background (~0x171C1E),
     * lifts near-black party colors slightly ONLY for text legibility (while the adjacent color
     * swatch & saved party record retain exact #000000).
     */
    public static int readableLabelOnDark(int partyRgb) {
        double lum = relativeLuminance(partyRgb);
        if (lum >= 0.14) return 0xFF000000 | (partyRgb & 0xFFFFFF);
        int r = (partyRgb >> 16) & 0xFF;
        int g = (partyRgb >> 8) & 0xFF;
        int b = partyRgb & 0xFF;
        int nr = Math.min(255, Math.max(150, r + 150));
        int ng = Math.min(255, Math.max(150, g + 150));
        int nb = Math.min(255, Math.max(150, b + 150));
        return 0xFF000000 | (nr << 16) | (ng << 8) | nb;
    }

    /** Converts 24-bit RGB to HSV floats: H in [0..360), S in [0..1], V in [0..1]. */
    public static float[] rgbToHsv(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float d = max - min;
        float h;
        if (d == 0.0F) {
            h = 0.0F;
        } else if (max == r) {
            h = 60.0F * (((g - b) / d) % 6.0F);
        } else if (max == g) {
            h = 60.0F * (((b - r) / d) + 2.0F);
        } else {
            h = 60.0F * (((r - g) / d) + 4.0F);
        }
        if (h < 0.0F) h += 360.0F;
        float s = max == 0.0F ? 0.0F : (d / max);
        return new float[]{h, s, max};
    }

    /** Converts HSV (H in [0..360], S in [0..1], V in [0..1]) to 24-bit RGB. */
    public static int hsvToRgb(float h, float s, float v) {
        float hh = ((h % 360.0F) + 360.0F) % 360.0F;
        float ss = Math.max(0.0F, Math.min(1.0F, s));
        float vv = Math.max(0.0F, Math.min(1.0F, v));
        float c = vv * ss;
        float x = c * (1.0F - Math.abs(((hh / 60.0F) % 2.0F) - 1.0F));
        float m = vv - c;
        float r1, g1, b1;
        if (hh < 60.0F) { r1 = c; g1 = x; b1 = 0; }
        else if (hh < 120.0F) { r1 = x; g1 = c; b1 = 0; }
        else if (hh < 180.0F) { r1 = 0; g1 = c; b1 = x; }
        else if (hh < 240.0F) { r1 = 0; g1 = x; b1 = c; }
        else if (hh < 300.0F) { r1 = x; g1 = 0; b1 = c; }
        else { r1 = c; g1 = 0; b1 = x; }
        int r = Math.round((r1 + m) * 255.0F);
        int g = Math.round((g1 + m) * 255.0F);
        int b = Math.round((b1 + m) * 255.0F);
        return ((Math.max(0, Math.min(255, r))) << 16)
                | ((Math.max(0, Math.min(255, g))) << 8)
                | (Math.max(0, Math.min(255, b)));
    }

    // ==================== IDEOLOGY VISUAL METADATA ====================

    public record IdeologyVisual(
            Politics.Ideology ideology,
            int atlasIndex,
            String defaultHex,
            int defaultRgb,
            String titleKey,
            String descKey
    ) {}

    public static IdeologyVisual visualFor(String ideologyName) {
        if (ideologyName == null || ideologyName.isBlank()) {
            return visualFor(Politics.Ideology.NON_ALIGNED);
        }
        try {
            return visualFor(Politics.Ideology.valueOf(ideologyName.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return visualFor(Politics.Ideology.NON_ALIGNED);
        }
    }

    public static IdeologyVisual visualFor(Politics.Ideology ideology) {
        Politics.Ideology id = ideology == null ? Politics.Ideology.NON_ALIGNED : ideology;
        return switch (id) {
            case LIBERALISM -> new IdeologyVisual(id, 0, "#2E74B5", 0x2E74B5,
                    "hn.party.ideology.liberalism.title", "hn.party.ideology.liberalism.desc");
            case CONSERVATISM -> new IdeologyVisual(id, 1, "#1F4E79", 0x1F4E79,
                    "hn.party.ideology.conservatism.title", "hn.party.ideology.conservatism.desc");
            case SOCIAL_DEMOCRACY -> new IdeologyVisual(id, 2, "#D94F5C", 0xD94F5C,
                    "hn.party.ideology.social_democracy.title", "hn.party.ideology.social_democracy.desc");
            case SOCIALISM -> new IdeologyVisual(id, 3, "#C0392B", 0xC0392B,
                    "hn.party.ideology.socialism.title", "hn.party.ideology.socialism.desc");
            case COMMUNISM -> new IdeologyVisual(id, 4, "#991B1B", 0x991B1B,
                    "hn.party.ideology.communism.title", "hn.party.ideology.communism.desc");
            case FASCISM -> new IdeologyVisual(id, 5, "#6E472B", 0x6E472B,
                    "hn.party.ideology.fascism.title", "hn.party.ideology.fascism.desc");
            case MONARCHISM -> new IdeologyVisual(id, 6, "#8E6B23", 0x8E6B23,
                    "hn.party.ideology.monarchism.title", "hn.party.ideology.monarchism.desc");
            case NATIONALISM -> new IdeologyVisual(id, 7, "#4D6B53", 0x4D6B53,
                    "hn.party.ideology.nationalism.title", "hn.party.ideology.nationalism.desc");
            case AGRARIANISM -> new IdeologyVisual(id, 9, "#5D7A32", 0x5D7A32,
                    "hn.party.ideology.agrarianism.title", "hn.party.ideology.agrarianism.desc");
            case NON_ALIGNED -> new IdeologyVisual(id, 8, "#7D848A", 0x7D848A,
                    "hn.party.ideology.non_aligned.title", "hn.party.ideology.non_aligned.desc");
        };
    }
}
