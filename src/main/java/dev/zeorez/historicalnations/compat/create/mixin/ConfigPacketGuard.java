package dev.zeorez.historicalnations.compat.create.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.blockEntity.SyncedBlockEntity;
import com.simibubi.create.foundation.networking.BlockEntityConfigurationPacket;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.simibubi.create.foundation.networking.BlockEntityConfigurationPacket", remap = false)
abstract class ConfigPacketGuard {
    @WrapOperation(
            method = "lambda$handle$0",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/foundation/networking/BlockEntityConfigurationPacket;applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/foundation/blockEntity/SyncedBlockEntity;)V")
    )
    private void hnc$guardConfigPacket(
            BlockEntityConfigurationPacket<?> instance,
            ServerPlayer player,
            SyncedBlockEntity be,
            Operation<Void> original
    ) {
        if (!CreateProtectionLogic.canPlayerConfigureMachine(player, be.getBlockPos(), be)) {
            return;
        }
        original.call(instance, player, be);
    }
}
