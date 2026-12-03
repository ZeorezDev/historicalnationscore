package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.shop.ShopProtection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts right-clicks on registered Player Shop chests and signs before OPAC's generic block
 * protection runs, allowing foreign visitors to open the Shop Trade GUI cleanly without granting
 * any OPAC chunk build/interact permission and without triggering spurious OPAC warning spam.
 */
@Mixin(ServerPlayerGameMode.class)
abstract class ShopInteractionMixin {
    // Official development name and Forge 1.20.1 production SRG name.
    @Inject(method = {"useItemOn", "m_7179_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void historicalNationsUseShopBlock(
            ServerPlayer player,
            Level level,
            ItemStack stack,
            InteractionHand hand,
            BlockHitResult hitResult,
            CallbackInfoReturnable<InteractionResult> cir
    ) {
        if (!(level instanceof ServerLevel sl)) return;
        InteractionResult result = ShopProtection.handleDirectUseOnShop(player, sl, stack, hand, hitResult);
        if (result != null) {
            cir.setReturnValue(result);
        }
    }
}
