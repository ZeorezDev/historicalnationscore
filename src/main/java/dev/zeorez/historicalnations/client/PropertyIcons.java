package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.property.PropertyOwnership.OwnershipModel;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Locale;

/**
 * Crisp HOI4-inspired 14x14 heraldic/architectural property-type icons for all 13 existing HNC plot kinds
 * and ownership-model medallions rendered cleanly at any GUI scale.
 */
public final class PropertyIcons {
    private static final int BG = 0xFF151D24;
    private static final int GOLD = 0xFFE5C579;
    private static final int BORDER = 0xFF7C6942;

    private PropertyIcons() {}

    public static int accentColorForKind(String kind) {
        if (kind == null) return 0xFF9EB0BE;
        return switch (kind.toUpperCase(Locale.ROOT)) {
            case "RESIDENTIAL" -> 0xFF6FA8DC;
            case "APARTMENT" -> 0xFF5D92C6;
            case "SHOP" -> 0xFFE0B454;
            case "INDUSTRIAL" -> 0xFFB87846;
            case "EMBASSY" -> 0xFF8E7CC3;
            case "INN" -> 0xFFD99A5B;
            case "PUBLIC" -> 0xFF6AA84F;
            case "ARENA" -> 0xFFD96459;
            case "WILDS" -> 0xFF588A46;
            case "BANK" -> 0xFFE5C579;
            case "JAIL" -> 0xFF8B949E;
            case "STATION" -> 0xFF56B4C6;
            case "FARM" -> 0xFF7E9E3B;
            default -> 0xFF9EB0BE;
        };
    }

    /** Draws a crisp framed 14x14 icon representing one of the 13 existing Parcel.Kind types. */
    public static void drawKindIcon(GuiGraphics gg, String kind, int x, int y) {
        String k = kind == null ? "RESIDENTIAL" : kind.toUpperCase(Locale.ROOT);
        int accent = accentColorForKind(k);
        gg.fill(x, y, x + 14, y + 14, BG);
        gg.renderOutline(x, y, 14, 14, BORDER);

        switch (k) {
            case "RESIDENTIAL" -> {
                // House roof + walls + warm door
                gg.fill(x + 6, y + 2, x + 8, y + 3, GOLD);
                gg.fill(x + 4, y + 3, x + 10, y + 4, GOLD);
                gg.fill(x + 2, y + 4, x + 12, y + 6, accent);
                gg.fill(x + 3, y + 6, x + 11, y + 12, 0xFFC8BFA9);
                gg.fill(x + 6, y + 8, x + 8, y + 12, 0xFF4A3828);
            }
            case "APARTMENT" -> {
                // Multi-story residential tower with lit windows
                gg.fill(x + 3, y + 2, x + 11, y + 12, accent);
                for (int r = 0; r < 3; r++) {
                    gg.fill(x + 4, y + 3 + r * 3, x + 6, y + 5 + r * 3, GOLD);
                    gg.fill(x + 8, y + 3 + r * 3, x + 10, y + 5 + r * 3, GOLD);
                }
            }
            case "SHOP" -> {
                // Striped market awning + counter
                gg.fill(x + 2, y + 2, x + 12, y + 5, accent);
                gg.fill(x + 4, y + 2, x + 6, y + 5, 0xFFEDE6D5);
                gg.fill(x + 8, y + 2, x + 10, y + 5, 0xFFEDE6D5);
                gg.fill(x + 3, y + 6, x + 11, y + 12, 0xFF2C3842);
                gg.fill(x + 4, y + 8, x + 10, y + 11, GOLD);
            }
            case "INDUSTRIAL" -> {
                // Smokestacks + sawtooth factory roof
                gg.fill(x + 3, y + 2, x + 5, y + 7, 0xFF9EA7B0);
                gg.fill(x + 6, y + 3, x + 8, y + 7, 0xFF9EA7B0);
                gg.fill(x + 2, y + 7, x + 12, y + 12, accent);
                gg.fill(x + 4, y + 9, x + 6, y + 11, GOLD);
                gg.fill(x + 8, y + 9, x + 10, y + 11, GOLD);
            }
            case "EMBASSY" -> {
                // Diplomatic flagpole + pennant
                gg.fill(x + 3, y + 2, x + 4, y + 12, GOLD);
                gg.fill(x + 4, y + 2, x + 11, y + 7, accent);
                gg.fill(x + 6, y + 4, x + 9, y + 5, GOLD);
                gg.fill(x + 2, y + 11, x + 6, y + 12, GOLD);
            }
            case "INN" -> {
                // Cozy bed / lantern
                gg.fill(x + 2, y + 5, x + 3, y + 11, 0xFFC8A85A);
                gg.fill(x + 11, y + 7, x + 12, y + 11, 0xFFC8A85A);
                gg.fill(x + 3, y + 7, x + 11, y + 10, accent);
                gg.fill(x + 3, y + 6, x + 6, y + 7, 0xFFEDE6D5);
                gg.fill(x + 8, y + 2, x + 10, y + 4, GOLD);
            }
            case "PUBLIC" -> {
                // Classical civic pediment + 3 columns
                gg.fill(x + 2, y + 3, x + 12, y + 5, GOLD);
                gg.fill(x + 3, y + 5, x + 5, y + 10, 0xFFEDE6D5);
                gg.fill(x + 6, y + 5, x + 8, y + 10, 0xFFEDE6D5);
                gg.fill(x + 9, y + 5, x + 11, y + 10, 0xFFEDE6D5);
                gg.fill(x + 2, y + 10, x + 12, y + 12, accent);
            }
            case "ARENA" -> {
                // Crossed blades
                for (int i = 0; i < 8; i++) {
                    gg.fill(x + 3 + i, y + 3 + i, x + 4 + i, y + 4 + i, accent);
                    gg.fill(x + 10 - i, y + 3 + i, x + 11 - i, y + 4 + i, GOLD);
                }
            }
            case "WILDS" -> {
                // Evergreen conifer silhouette
                gg.fill(x + 6, y + 2, x + 8, y + 4, accent);
                gg.fill(x + 4, y + 4, x + 10, y + 7, accent);
                gg.fill(x + 3, y + 7, x + 11, y + 10, 0xFF426E34);
                gg.fill(x + 6, y + 10, x + 8, y + 12, 0xFF7B5734);
            }
            case "BANK" -> {
                // Gold bullion / vault emblem
                gg.fill(x + 2, y + 3, x + 12, y + 11, 0xFF28333D);
                gg.renderOutline(x + 3, y + 4, 8, 6, GOLD);
                gg.fill(x + 5, y + 6, x + 9, y + 8, GOLD);
            }
            case "JAIL" -> {
                // Iron bars
                gg.fill(x + 2, y + 2, x + 12, y + 4, accent);
                gg.fill(x + 2, y + 10, x + 12, y + 12, accent);
                gg.fill(x + 3, y + 4, x + 5, y + 10, 0xFFB0B8C0);
                gg.fill(x + 6, y + 4, x + 8, y + 10, 0xFFB0B8C0);
                gg.fill(x + 9, y + 4, x + 11, y + 10, 0xFFB0B8C0);
            }
            case "STATION" -> {
                // Rail track + locomotive front
                gg.fill(x + 3, y + 2, x + 11, y + 9, accent);
                gg.fill(x + 5, y + 4, x + 9, y + 6, GOLD);
                gg.fill(x + 4, y + 10, x + 6, y + 12, 0xFFC8BFA9);
                gg.fill(x + 8, y + 10, x + 10, y + 12, 0xFFC8BFA9);
            }
            case "FARM" -> {
                // Golden wheat sheaf on olive field
                gg.fill(x + 2, y + 9, x + 12, y + 12, 0xFF4D5E26);
                gg.fill(x + 6, y + 2, x + 8, y + 10, GOLD);
                gg.fill(x + 4, y + 4, x + 6, y + 8, 0xFFD2B05C);
                gg.fill(x + 8, y + 4, x + 10, y + 8, 0xFFD2B05C);
            }
            default -> gg.fill(x + 4, y + 4, x + 10, y + 10, accent);
        }
    }

    /** Draws a compact colored ownership-model indicator pill dot. */
    public static void drawOwnershipDot(GuiGraphics gg, String modelName, int x, int y) {
        OwnershipModel m = OwnershipModel.parse(modelName);
        int col = 0xFF000000 | (m == null ? 0x9EB0BE : m.accentRgb);
        gg.fill(x, y, x + 6, y + 6, col);
        gg.renderOutline(x, y, 6, 6, 0xAA000000);
    }
}
