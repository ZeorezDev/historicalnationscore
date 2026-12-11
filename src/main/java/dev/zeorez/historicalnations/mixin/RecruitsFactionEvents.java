package dev.zeorez.historicalnations.mixin;

import dev.zeorez.historicalnations.military.HncRecruitsNationBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Team;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;

/**
 * Covers every route into Recruits faction membership (GUI packets, the vanilla /team hook, admin
 * commands, third-party callers). Payment and currency utilities in the same class are untouched.
 */
@Pseudo
@Mixin(targets = "com.talhanation.recruits.FactionEvents", remap = false)
abstract class RecruitsFactionEvents {
    @Inject(method = "createTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnCreate(boolean menu, ServerPlayer player, ServerLevel level, String name, String display, String leader,
                                 ItemStack banner, net.minecraft.ChatFormatting color, byte unit, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(player, "createTeam")) ci.cancel();
    }
    @Inject(method = "leaveTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnLeave(boolean menu, ServerPlayer player, String team, ServerLevel level, boolean fromLeader, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(player, "leaveTeam")) ci.cancel();
    }
    @Inject(method = "modifyTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnModify(ServerLevel level, String team, @Coerce Object faction, ServerPlayer player, int cost, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(player, "modifyTeam")) ci.cancel();
    }
    @Inject(method = "addPlayerToTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnAdd(ServerPlayer player, ServerLevel level, String team, String name, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(player, "addPlayerToTeam")) ci.cancel();
    }
    @Inject(method = "sendJoinRequest", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnJoin(ServerLevel level, ServerPlayer player, String team, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(player, "sendJoinRequest")) ci.cancel();
    }
    @Inject(method = "tryToRemoveFromTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnRemove(Team team, ServerPlayer actor, ServerPlayer target, ServerLevel level, String name, boolean menu, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(actor, "tryToRemoveFromTeam")) ci.cancel();
    }
    @Inject(method = "removeTeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnDisband(ServerLevel level, String team, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectSilently("removeTeam")) ci.cancel();
    }
    @Inject(method = "assignToTeamMate", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hnAssign(ServerPlayer player, UUID target, @Coerce Object recruit, CallbackInfo ci) {
        if (HncRecruitsNationBridge.rejectFaction(player, "assignToTeamMate")) ci.cancel();
    }
    /** Leaves the vanilla /team command entirely to vanilla instead of turning it into a faction operation. */
    @Inject(method = "onTypeCommandEvent", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hnTeamCommand(net.minecraftforge.event.CommandEvent event, CallbackInfo ci) {
        if (HncRecruitsNationBridge.lockdown()) ci.cancel();
    }
}
