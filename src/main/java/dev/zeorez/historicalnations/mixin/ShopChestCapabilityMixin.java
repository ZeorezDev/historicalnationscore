package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.shop.ShopModels.PlayerShop;
import dev.zeorez.historicalnations.shop.ShopModels.ShopStatus;
import dev.zeorez.historicalnations.shop.ShopSignManager;
import dev.zeorez.historicalnations.shop.ShopStockHelper;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Protects registered Player Shop chests from modded item pipes / ducts / automation capabilities.
 *
 * - When allowUnverifiedAutomation == false (default), ForgeCapabilities.ITEM_HANDLER returns empty.
 * - Even when allowUnverifiedAutomation == true, extraction (extractItem) is ALWAYS blocked and only
 *   matching product items can be inserted so modded pipes can restock but never steal items!
 */
@Mixin(ChestBlockEntity.class)
abstract class ShopChestCapabilityMixin {
    @Inject(method = "getCapability", at = @At("HEAD"), cancellable = true, remap = false)
    private <T> void historicalNationsShopCapability(
            Capability<T> cap,
            Direction side,
            CallbackInfoReturnable<LazyOptional<T>> cir
    ) {
        if (cap != ForgeCapabilities.ITEM_HANDLER) return;
        ChestBlockEntity self = (ChestBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel sl) || !sl.getServer().isSameThread() || sl.getServer().overworld() == null) {
            return;
        }
        WorldRegistry data = WorldRegistry.get(sl.getServer());
        PlayerShop shop = data.shops.atChest(sl.dimension().location(), self.getBlockPos());
        if (shop == null) return;

        UUID verifiedActor = dev.zeorez.historicalnations.industry.IndustryBridge.currentAutomationActor();
        if (!dev.zeorez.historicalnations.industry.IndustryBridge.canAutomationRestockShop(sl, data, shop, verifiedActor)) {
            cir.setReturnValue(LazyOptional.empty());
            return;
        }

        // Safe insert-only capability wrapper for verified owner/staff/linked-factory restocking (or explicit allowUnverifiedAutomation)
        
        ShopStockHelper.ResolvedShopChest resolved = ShopStockHelper.resolveLoadedChest(sl, shop);
        if (resolved == null) {
            cir.setReturnValue(LazyOptional.empty());
            return;
        }
        IItemHandler safeHandler = new IItemHandler() {
            @Override
            public int getSlots() {
                return resolved.container().getContainerSize();
            }

            @Override
            public ItemStack getStackInSlot(int slot) {
                if (slot < 0 || slot >= getSlots()) return ItemStack.EMPTY;
                return resolved.container().getItem(slot).copy();
            }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (stack.isEmpty() || slot < 0 || slot >= getSlots()) return stack;
                UUID activeActor = dev.zeorez.historicalnations.industry.IndustryBridge.currentAutomationActor();
                if (!sl.getServer().isSameThread() || data.shops.atChest(sl.dimension().location(), self.getBlockPos()) != shop) return stack;
                if (!dev.zeorez.historicalnations.industry.IndustryBridge.canAutomationRestockShop(sl, data, shop, activeActor)) {
                    return stack;
                }
                if (!ShopStockHelper.matchesProduct(shop.productRef(), stack)) return stack;
                ItemStack existing = resolved.container().getItem(slot);
                int limit = Math.min(resolved.container().getMaxStackSize(), stack.getMaxStackSize());
                if (!existing.isEmpty()) {
                    if (!ShopStockHelper.matchesProduct(shop.productRef(), existing) || existing.getCount() >= limit) {
                        return stack;
                    }
                    int add = Math.min(stack.getCount(), limit - existing.getCount());
                    if (!simulate && add > 0) {
                        resolved.container().setItem(slot, existing.copyWithCount(existing.getCount() + add));
                        resolved.container().setChanged();
                        ShopSignManager.refreshShop(sl, data, shop);
                    }
                    return add == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - add);
                } else {
                    int add = Math.min(stack.getCount(), limit);
                    if (!simulate && add > 0) {
                        resolved.container().setItem(slot, stack.copyWithCount(add));
                        resolved.container().setChanged();
                        ShopSignManager.refreshShop(sl, data, shop);
                    }
                    return add == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - add);
                }
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                // NEVER allow any modded automation to extract/steal items from a shop chest!
                return ItemStack.EMPTY;
            }

            @Override
            public int getSlotLimit(int slot) {
                return resolved.container().getMaxStackSize();
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return ShopStockHelper.matchesProduct(shop.productRef(), stack);
            }
        };
        cir.setReturnValue(LazyOptional.of(() -> safeHandler).cast());
    }
}
