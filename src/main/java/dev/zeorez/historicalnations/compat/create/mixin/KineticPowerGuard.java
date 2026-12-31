package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.zeorez.historicalnations.compat.create.PowerHoldAccess;
import dev.zeorez.historicalnations.industry.FactoryApproval;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Stops every kinetic block of an unapproved factory by holding it in Create's own overstressed
 * state: getSpeed() is 0 while the network itself stays intact, so power returns by itself.
 */
@Mixin(targets = "com.simibubi.create.content.kinetics.base.KineticBlockEntity", remap = false)
abstract class KineticPowerGuard implements PowerHoldAccess {
    @Unique private static final String HNC_HELD = "HncPowerHeld";

    @Shadow protected float capacity;
    @Shadow protected float stress;
    @Shadow protected boolean overStressed;
    @Shadow private int networkSize;

    @Shadow public abstract void updateFromNetwork(float maxStress, float currentStress, int networkSize);

    @Unique private boolean hnc$held;
    @Unique private boolean hnc$checked;
    @Unique private int hnc$revision;

    @Unique
    private void hnc$check(ServerLevel level) {
        hnc$checked = true;
        hnc$revision = FactoryApproval.revision();
        hnc$held = FactoryApproval.holdsPower(level, ((BlockEntity) (Object) this).getBlockPos());
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void hnc$onTick(CallbackInfo ci) {
        hnc$recheckPower();
    }

    @Override
    public void hnc$recheckPower() {
        BlockEntity self = (BlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel level)) return;
        // Factory changes apply at once; plot, sale and claim changes within a second.
        if (hnc$checked && hnc$revision == FactoryApproval.revision()
                && Math.floorMod(level.getGameTime() + self.getBlockPos().hashCode(), 20L) != 0) return;
        boolean before = hnc$held;
        hnc$check(level);
        if (before != hnc$held) {
            updateFromNetwork(capacity, stress, networkSize);
            ((KineticBlockEntity) (Object) this).sendData();
        }
    }

    @ModifyVariable(method = "updateFromNetwork", at = @At("STORE"), index = 4)
    private boolean hnc$holdPower(boolean overstressed) {
        if (!hnc$checked && ((BlockEntity) (Object) this).getLevel() instanceof ServerLevel level) hnc$check(level);
        return overstressed || hnc$held;
    }

    @Inject(method = "write", at = @At("TAIL"))
    private void hnc$writeHeld(CompoundTag tag, boolean clientPacket, CallbackInfo ci) {
        if (hnc$held) tag.putBoolean(HNC_HELD, true);
    }

    /** Create recomputes overStressed from the synced numbers, so the hold is reapplied before it is used. */
    @Inject(method = "read", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lcom/simibubi/create/foundation/blockEntity/SmartBlockEntity;read(Lnet/minecraft/nbt/CompoundTag;Z)V"))
    private void hnc$readHeld(CompoundTag tag, boolean clientPacket, CallbackInfo ci) {
        hnc$held = tag.getBoolean(HNC_HELD);
        if (hnc$held) overStressed = true;
    }

    @Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true)
    private void hnc$explainHold(List<Component> tooltip, boolean sneaking, CallbackInfoReturnable<Boolean> cir) {
        if (!hnc$held) return;
        tooltip.add(Component.literal("    ").append(
                Component.translatable("hn.industry.approval.tooltip").withStyle(ChatFormatting.GOLD)));
        tooltip.add(Component.literal("    ").append(
                Component.translatable("hn.industry.approval.tooltip_hint").withStyle(ChatFormatting.GRAY)));
        cir.setReturnValue(true);
    }
}
