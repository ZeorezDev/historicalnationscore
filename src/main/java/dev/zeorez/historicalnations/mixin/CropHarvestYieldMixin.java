package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Single authoritative harvest yield injection running at priority 1100 (strictly AFTER HNS YieldMixin).
 *
 * Applies ideological & enterprise harvest yield bonuses ONCE per legitimate mature crop harvest
 * inside eligible FARM plots/quarters across ALL harvesting paths (Player, NPC Farmer, Create, HNA),
 * eliminating double-stacking and item duplication.
 */
@Mixin(value = BlockBehaviour.class, priority = 1100)
abstract class CropHarvestYieldMixin {
    // Official MCP name (dev) and Forge 1.20.1 SRG name (production).
    @Inject(method = {"getDrops", "m_49635_"}, at = @At("RETURN"), cancellable = true, remap = false)
    private void hnc$applyAgriculturalHarvestYield(
            BlockState state,
            LootParams.Builder params,
            CallbackInfoReturnable<List<ItemStack>> cir
    ) {
        List<ItemStack> current = cir.getReturnValue();
        if (current == null || current.isEmpty()) return;
        List<ItemStack> updated = AgricultureGameplayHooks.applyAuthoritativeHarvestYield(state, params, current);
        if (updated != current) {
            cir.setReturnValue(updated);
        }
    }
}
