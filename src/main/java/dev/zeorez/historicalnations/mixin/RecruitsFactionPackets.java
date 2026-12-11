package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Server-side rejection of every independent faction, diplomacy, treaty, embargo and claim packet (Recruits 1.15.x). */
@Pseudo
@Mixin(targets = {
        "com.talhanation.recruits.network.MessageCreateTeam",
        "com.talhanation.recruits.network.MessageLeaveTeam",
        "com.talhanation.recruits.network.MessageAddPlayerToTeam",
        "com.talhanation.recruits.network.MessageRemoveFromTeam",
        "com.talhanation.recruits.network.MessageSaveTeamSettings",
        "com.talhanation.recruits.network.MessageSendJoinRequestTeam",
        "com.talhanation.recruits.network.MessageAddRecruitToTeam",
        "com.talhanation.recruits.network.MessageTeamMainScreen",
        "com.talhanation.recruits.network.MessageOpenTeamEditScreen",
        "com.talhanation.recruits.network.MessageOpenTeamAddPlayerScreen",
        "com.talhanation.recruits.network.MessageOpenTeamListScreen",
        "com.talhanation.recruits.network.MessageOpenTeamInspectionScreen",
        "com.talhanation.recruits.network.MessageChangeDiplomacyStatus",
        "com.talhanation.recruits.network.MessageAddEmbargoFaction",
        "com.talhanation.recruits.network.MessageAddEmbargo",
        "com.talhanation.recruits.network.MessageSendTreaty",
        "com.talhanation.recruits.network.MessageAnswerTreaty",
        "com.talhanation.recruits.network.MessageUpdateClaim",
        "com.talhanation.recruits.network.MessageDeleteClaim",
        "com.talhanation.recruits.network.MessageWriteSpawnEgg"
}, remap = false)
abstract class RecruitsFactionPackets {
    @Inject(method = "executeServerSide", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnRejectIndependentFaction(NetworkEvent.Context context, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectPacket(context.getSender(), this)) ci.cancel();
    }
}
