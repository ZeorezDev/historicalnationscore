package dev.zeorez.historicalnations.compat.create.mixin;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

@Mixin(targets = "com.simibubi.create.foundation.utility.AbstractBlockBreakQueue", remap = false)
abstract class BlockBreakQueueGuard {
    @Inject(method = "makeCallbackFor", at = @At("RETURN"), cancellable = true)
    private void hnc$guardTreeCut(
            Level world,
            float effectChance,
            ItemStack toDamage,
            Player playerEntity,
            BiConsumer<BlockPos, ItemStack> drop,
            CallbackInfoReturnable<Consumer<BlockPos>> cir
    ) {
        if (!(world instanceof ServerLevel level)
                || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                || !TerritoryConfig.CREATE_PROTECT_MECHANICAL_SAWS.get()) {
            return;
        }
        CreateProtectionLogic.TreeCutContext ctx = CreateProtectionLogic.currentTreeCutContext();
        Consumer<BlockPos> delegate = cir.getReturnValue();
        if (delegate == null) return;
        cir.setReturnValue(pos -> {
            var actor = playerEntity != null ? playerEntity.getUUID() : (ctx != null ? ctx.actorId() : null);
            if (!CreateProtectionLogic.canActorPerformAt(level, pos, actor, "DESTROY", level.getBlockState(pos))) {
                return;
            }
            delegate.accept(pos);
        });
    }
}
