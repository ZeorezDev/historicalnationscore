package dev.zeorez.historicalnations.compat.create;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Classifies Create 6.0.8 blocks and enforces Industrial / Agricultural / Domestic zone policies
 * during both placement and runtime operation across 2D plots and 3D quarters.
 */
public final class CreateMachinePolicy {
    public enum Category {
        NON_CREATE,
        DOMESTIC,
        AGRICULTURAL,
        HEAVY_INDUSTRIAL
    }

    public static final TagKey<Block> TAG_INDUSTRIAL = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "industrial_machines")
    );
    public static final TagKey<Block> TAG_AGRICULTURAL = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "agricultural_machines")
    );
    public static final TagKey<Block> TAG_DOMESTIC = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "domestic_mechanisms")
    );

    private static final Map<UUID, Long> LAST_WARNING_MS = new HashMap<>();

    private CreateMachinePolicy() {}

    public static Category classify(BlockState state) {
        if (state == null || state.isAir()) return Category.NON_CREATE;
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (id == null) return Category.NON_CREATE;
        String key = id.toString();

        // Explicit server config lists take precedence so server admins can override tags cleanly.
        if (TerritoryConfig.CREATE_DOMESTIC_MECHANISMS.get().contains(key)) {
            return Category.DOMESTIC;
        }
        if (TerritoryConfig.CREATE_AGRICULTURAL_MACHINES.get().contains(key)) {
            return Category.AGRICULTURAL;
        }
        if (TerritoryConfig.CREATE_HEAVY_INDUSTRIAL_MACHINES.get().contains(key)) {
            return Category.HEAVY_INDUSTRIAL;
        }

        // Datapack block tags
        if (state.is(TAG_INDUSTRIAL)) return Category.HEAVY_INDUSTRIAL;
        if (state.is(TAG_AGRICULTURAL)) return Category.AGRICULTURAL;
        if (state.is(TAG_DOMESTIC)) return Category.DOMESTIC;

        if ("create".equals(id.getNamespace())) {
            return Category.DOMESTIC;
        }
        return Category.NON_CREATE;
    }

    public static boolean isAllowedOnFarmParcel(BlockState state) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                || !TerritoryConfig.CREATE_ALLOW_AGRICULTURAL_ON_FARM_PLOTS.get()) {
            return false;
        }
        Category cat = classify(state);
        return cat == Category.AGRICULTURAL || (cat == Category.DOMESTIC && TerritoryConfig.CREATE_ALLOW_DOMESTIC_MECHANISMS.get());
    }

    /**
     * Checks whether a block of the given state is permitted by HNC's machine zone policy
     * at the exact 3D position (quarter takes precedence over plot).
     *
     * @param forBeltIndustrialRecipe true when an AGRICULTURAL-classified Deployer is attempting
     *                                industrial belt/recipe processing rather than farm crop work.
     * @return null if allowed, or the translation key explaining why the machine is restricted here.
     */
    @Nullable
    public static String checkZoneViolation(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            boolean forBeltIndustrialRecipe
    ) {
        if (!TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()) {
            return null;
        }
        Category category = classify(state);
        if (category == Category.NON_CREATE) {
            return null;
        }
        if (category == Category.DOMESTIC) {
            if (!TerritoryConfig.CREATE_ALLOW_DOMESTIC_MECHANISMS.get()) {
                return checkRequiresIndustrialParcel(level, pos) ? null : "hn.industry.err.domestic_disabled";
            }
            return null;
        }

        Optional<ParcelView> effective = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos);
        if (category == Category.HEAVY_INDUSTRIAL || forBeltIndustrialRecipe) {
            if (!TerritoryConfig.CREATE_REQUIRE_INDUSTRIAL_PLOT_FOR_HEAVY_MACHINES.get()) {
                return null;
            }
            if (effective.isEmpty()) {
                return "hn.industry.err.requires_industrial_plot";
            }
            String kind = effective.get().type();
            if ("INDUSTRIAL".equals(kind)) {
                return null;
            }
            return "hn.industry.err.requires_industrial_plot";
        }

        if (category == Category.AGRICULTURAL) {
            if (!TerritoryConfig.CREATE_REQUIRE_INDUSTRIAL_PLOT_FOR_HEAVY_MACHINES.get()) {
                return null;
            }
            if (effective.isEmpty()) {
                return "hn.industry.err.requires_industrial_or_farm";
            }
            String kind = effective.get().type();
            if ("INDUSTRIAL".equals(kind)) {
                return null;
            }
            if ("FARM".equals(kind) && TerritoryConfig.CREATE_ALLOW_AGRICULTURAL_ON_FARM_PLOTS.get()) {
                return null;
            }
            return "hn.industry.err.requires_industrial_or_farm";
        }

        return null;
    }

    private static boolean checkRequiresIndustrialParcel(ServerLevel level, BlockPos pos) {
        return PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos)
                .map(p -> "INDUSTRIAL".equals(p.type()))
                .orElse(false);
    }

    public static void notifyRestricted(ServerLevel level, @Nullable UUID actorId, String translationKey) {
        if (actorId == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(actorId);
        if (player == null) return;
        long now = System.currentTimeMillis();
        Long prev = LAST_WARNING_MS.get(actorId);
        if (prev != null && now - prev < 1500L) {
            return;
        }
        LAST_WARNING_MS.put(actorId, now);
        player.displayClientMessage(Component.translatable(translationKey), true);
    }
}
