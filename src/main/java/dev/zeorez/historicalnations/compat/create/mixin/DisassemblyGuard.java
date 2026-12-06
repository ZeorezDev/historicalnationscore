package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.compat.create.CreateEventHooks;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Mixin(targets = {"com.simibubi.create.content.contraptions.AbstractContraptionEntity"}, remap = false)
abstract class DisassemblyGuard {
    @Shadow protected abstract StructureTransform makeStructureTransform();

    @Unique private UUID hnc$disassembleActor;
    @Unique private List<BlockPos> hnc$disassembledTargets;

    @Inject(method = "disassemble", at = @At("HEAD"), cancellable = true)
    private void hnc$verify(CallbackInfo ci) {
        hnc$disassembleActor = null;
        hnc$disassembledTargets = null;
        AbstractContraptionEntity entity = (AbstractContraptionEntity) (Object) this;
        Contraption c = entity.getContraption();
        if (!(entity.level() instanceof ServerLevel level) || c == null
                || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                || !TerritoryConfig.CREATE_PROTECT_MOVING_CONTRAPTIONS.get()) {
            return;
        }
        UUID actor = CreateProtectionLogic.resolveContraptionOwner(level, c);
        StructureTransform transform = makeStructureTransform();
        List<BlockPos> targets = new ArrayList<>(c.getBlocks().size());
        for (var entry : c.getBlocks().entrySet()) {
            BlockPos target = transform.apply(entry.getKey());
            if (!level.isLoaded(target)
                    || !CreateProtectionLogic.canActorPerformAt(level, target, actor, "BUILD", entry.getValue().state())
                    || (!level.getBlockState(target).isAir()
                        && !CreateProtectionLogic.canActorPerformAt(level, target, actor, "DESTROY", level.getBlockState(target)))) {
                ci.cancel();
                return;
            }
            targets.add(target);
        }
        hnc$disassembleActor = actor;
        hnc$disassembledTargets = targets;
    }

    @Inject(method = "disassemble", at = @At("RETURN"))
    private void hnc$restampOwnership(CallbackInfo ci) {
        UUID actor = hnc$disassembleActor;
        List<BlockPos> targets = hnc$disassembledTargets;
        hnc$disassembleActor = null;
        hnc$disassembledTargets = null;
        if (targets == null) return;
        AbstractContraptionEntity entity = (AbstractContraptionEntity) (Object) this;
        if (!(entity.level() instanceof ServerLevel level)) return;
        for (BlockPos pos : targets) {
            if (level.isLoaded(pos)) {
                CreateEventHooks.stampAndIndex(level, pos, level.getBlockState(pos), actor);
            }
        }
    }
}
