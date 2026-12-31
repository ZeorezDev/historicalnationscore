package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryApproval;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.UUID;

/**
 * Real gameplay hooks for territory-scoped national modifiers:
 * 1. Construction Efficiency (PlayerEvent.BreakSpeed inside citizen's own HNC nation territory only; never bypasses OPaC).
 * 2. Agricultural Productivity (BlockEvent.CropGrowEvent.Pre inside verified HNC nation territory only; bounded probabilistic speed).
 * 3. Ownership-isolated Approved Factory Efficiency helper (used by IndustryStats & optional Create KineticEfficiencyMixin).
 */
public final class NationalGameplayHooks {
    private NationalGameplayHooks() {}

    /**
     * Resolves the ownership-isolated efficiency multiplier for a verified, approved factory at {@code pos}.
     * Guarantees:
     * - Public factory bonuses apply ONLY to STATE and MUNICIPAL factories owned by that nation/member town.
     * - Private factory bonuses apply ONLY to PRIVATE factories owned by a citizen of that nation.
     * - Foreign, suspended, unapproved, or wilderness blocks ALWAYS receive 1.0 (no bonus).
     */
    public static double approvedFactoryEfficiencyAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !PoliticsConfig.ideologyModifiersEnabled()) return 1.0;
        MinecraftServer server = level.getServer();
        ParcelView parcel = PropertyBook.effectiveParcel(server, level.dimension().location(), pos).orElse(null);
        if (parcel == null) return 1.0;
        WorldRegistry data = WorldRegistry.get(server);
        FactoryRegistry.Factory f = data.industry.at(parcel);
        if (f == null || f.suspended || !f.valid(data, parcel)) return 1.0;
        if (FactoryApproval.required() && !f.approvedLand.contains(parcel.id())) return 1.0;
        return factoryEfficiencyMultiplier(data, f);
    }

    /** Ownership-isolated efficiency multiplier for a registered factory. Returns 1.0 if foreign, suspended, or not in a nation. */
    public static double factoryEfficiencyMultiplier(WorldRegistry data, FactoryRegistry.Factory f) {
        if (data == null || f == null || f.suspended || !PoliticsConfig.ideologyModifiersEnabled()) return 1.0;
        Nation nation = data.getTownNation(f.town).orElse(null);
        if (nation == null) return 1.0;
        // Strict ownership isolation: foreign factories NEVER receive domestic nation bonuses!
        boolean ownershipMatches = switch (f.ownership) {
            case STATE -> nation.id().equals(f.owner);
            case MUNICIPAL -> f.town.equals(f.owner);
            case PRIVATE -> data.isPlayerCitizenOfNation(f.owner, nation.id());
        };
        if (!ownershipMatches) return 1.0;
        return NationalModifierEngine.get(data, nation.id()).factoryEfficiencyMultiplier(f.ownership, f.sector);
    }

    /** Applies Construction Efficiency modestly to block-breaking speed ONLY inside the citizen's own nation territory. */
    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!PoliticsConfig.ideologyModifiersEnabled()) return;
        BlockPos pos = event.getPosition().orElse(null);
        if (pos == null) return;
        WorldRegistry data = WorldRegistry.get(player.server);
        Nation playerNation = data.getPlayerNation(player.getUUID()).orElse(null);
        if (playerNation == null) return;
        Territory.Location loc = new Territory.Location(
                player.serverLevel().dimension().location(), pos.getX() >> 4, pos.getZ() >> 4);
        Territory terr = data.territory(loc);
        if (terr == null) return;
        Nation landNation = data.getTownNation(terr.town()).orElse(null);
        if (landNation == null || !landNation.id().equals(playerNation.id())) return;

        double mod = NationalModifierEngine.get(data, playerNation.id()).value(ModifierType.CONSTRUCTION_EFFICIENCY);
        if (Math.abs(mod) < 1e-4) return;
        float scaled = (float) (event.getNewSpeed() * Math.max(0.65, Math.min(1.40, 1.0 + mod)));
        event.setNewSpeed(Math.max(0.05f, scaled));
    }
    // Crop growth & harvest yield modifiers are handled exclusively inside eligible FARM plots/quarters
    // by dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks (preventing wilderness/non-FARM bonuses
    // and preventing double-application).
}
