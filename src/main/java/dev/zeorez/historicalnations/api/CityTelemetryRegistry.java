package dev.zeorez.historicalnations.api;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minimal read-only extension hook allowing companion mods (such as Historical Waterworks)
 * to append informational development telemetry to the City Evaluation panel without
 * modifying administrator-assigned city tiers or star ratings.
 */
public final class CityTelemetryRegistry {
    @FunctionalInterface
    public interface Provider {
        /**
         * Appends read-only fields onto a town's City Evaluation row NBT.
         * Append a short summary to {@code "addonTelemetry"} (or use {@link #appendLine(CompoundTag, String)})
         * so CityEvaluationScreen displays it cleanly alongside population, claims, and industry.
         */
        void contribute(MinecraftServer server, Town town, CompoundTag row);
    }

    private static final List<Provider> PROVIDERS = new CopyOnWriteArrayList<>();

    private CityTelemetryRegistry() {}

    public static void register(Provider provider) {
        if (provider != null && !PROVIDERS.contains(provider)) {
            PROVIDERS.add(provider);
        }
    }

    public static void appendLine(CompoundTag row, String segment) {
        if (segment == null || segment.isBlank()) return;
        String prev = row.getString("addonTelemetry");
        row.putString("addonTelemetry", prev.isEmpty() ? segment : (prev + "   ·   " + segment));
    }

    public static void collect(MinecraftServer server, Town town, CompoundTag row) {
        for (Provider p : PROVIDERS) {
            try {
                p.contribute(server, town, row);
            } catch (Exception ignored) {
            }
        }
    }
}
