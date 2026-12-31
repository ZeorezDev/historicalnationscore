package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Approval;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Factory;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.List;

/**
 * Manual admin approval of factories. Approval is held per parcel, so land added to an approved
 * factory stays without power until an admin has reviewed it too.
 * Contains no Create references; {@code KineticPowerGuard} applies the result to Create blocks.
 */
public final class FactoryApproval {
    public static final int ADMIN_LEVEL = 3;
    public static final String HELD_KEY = "hn.industry.err.awaiting_approval";

    private static volatile int revision;

    private FactoryApproval() {}

    /** Changes whenever factory data changes, so machines re-check their power right away. */
    public static int revision() { return revision; }

    static void invalidate() { revision++; }

    public static boolean required() {
        return TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                && TerritoryConfig.INDUSTRY_FACTORIES_ENABLED.get()
                && TerritoryConfig.INDUSTRY_REQUIRE_ADMIN_APPROVAL.get();
    }

    /** True when machines at this position must stay without power. */
    public static boolean holdsPower(ServerLevel level, BlockPos pos) {
        if (!required()) return false;
        ParcelView parcel = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos).orElse(null);
        if (parcel == null) return false;
        WorldRegistry data = WorldRegistry.get(level.getServer());
        Factory f = data.industry.at(parcel);
        boolean industrial = "INDUSTRIAL".equals(parcel.type());
        if (f == null) return industrial;
        // Other plot types are governed by CreateMachinePolicy's zone rules.
        if (!industrial && TerritoryConfig.INDUSTRY_REQUIRE_INDUSTRIAL_PLOT.get()) return false;
        return !f.approvedLand.contains(parcel.id()) || !f.valid(data, parcel);
    }

    private static MutableComponent button(String key, ChatFormatting color, ClickEvent.Action action, String command) {
        return Component.translatable("hn.industry.approval." + key)
                .withStyle(s -> s.withColor(color).withClickEvent(new ClickEvent(action, command)));
    }

    /** Request line with clickable teleport / approve / reject buttons. */
    public static Component adminLine(MinecraftServer server, Factory f) {
        String town = WorldRegistry.get(server).getTownById(f.town).map(t -> t.name()).orElse("—");
        String by = f.requestedBy == null ? "—" : server.getProfileCache().get(f.requestedBy)
                .map(com.mojang.authlib.GameProfile::getName).orElse(f.requestedBy.toString());
        String base = "/hnc admin industry ";
        return Component.translatable("hn.industry.approval.admin_line", f.name, town, by, f.machines.size())
                .withStyle(ChatFormatting.GOLD)
                .append(" ").append(button("visit", ChatFormatting.AQUA, ClickEvent.Action.RUN_COMMAND, base + "visit " + f.id))
                .append(" ").append(button("approve", ChatFormatting.GREEN, ClickEvent.Action.RUN_COMMAND, base + "approve " + f.id))
                .append(" ").append(button("reject", ChatFormatting.RED, ClickEvent.Action.SUGGEST_COMMAND, base + "reject " + f.id + " "));
    }

    public static void request(ServerPlayer player, Factory f) {
        f.approval = Approval.PENDING;
        f.requestedLand.clear();
        f.requestedLand.addAll(f.land.keySet());
        f.requestedBy = player.getUUID();
        f.reviewReason = "";
        f.reviewNotice = false;
        FactoryRegistry.get(player.server).changed();
        Component line = adminLine(player.server, f);
        for (ServerPlayer admin : player.server.getPlayerList().getPlayers()) {
            if (admin.hasPermissions(ADMIN_LEVEL)) admin.sendSystemMessage(line);
        }
        com.mojang.logging.LogUtils.getLogger().info("Factory approval requested: {} ({})", f.name, f.id);
    }

    /** Approves the land that was submitted, or all current land when there is no open request. */
    public static void approve(MinecraftServer server, Factory f, String adminName) {
        if (f.approval == Approval.PENDING) f.approvedLand.addAll(f.requestedLand);
        else f.approvedLand.addAll(f.land.keySet());
        f.approvedLand.retainAll(f.land.keySet());
        f.approval = Approval.APPROVED;
        finish(server, f, adminName, "APPROVE", "");
    }

    /**
     * Rejects the open request. Land approved earlier keeps running when only an extension was
     * submitted; rejecting without an open request withdraws the whole approval.
     */
    public static void reject(MinecraftServer server, Factory f, String adminName, String reason) {
        boolean extensionOnly = f.approval == Approval.PENDING && !f.approvedLand.isEmpty();
        if (extensionOnly) {
            f.approval = Approval.APPROVED;
        } else {
            f.approval = Approval.REJECTED;
            f.approvedLand.clear();
        }
        finish(server, f, adminName, extensionOnly ? "REJECT_EXTENSION" : "REJECT", reason);
    }

    private static void finish(MinecraftServer server, Factory f, String adminName, String action, String reason) {
        f.requestedLand.clear();
        f.reviewReason = reason;
        f.reviewApproved = action.equals("APPROVE");
        f.reviewNotice = f.requestedBy != null;
        FactoryRegistry book = FactoryRegistry.get(server);
        book.logAdminAction(adminName, action, f.name + " (" + f.id + ")" + (reason.isEmpty() ? "" : ": " + reason));
        book.changed();
        ServerPlayer requester = f.requestedBy == null ? null : server.getPlayerList().getPlayer(f.requestedBy);
        if (requester != null) deliver(requester, f);
    }

    private static void deliver(ServerPlayer player, Factory f) {
        player.sendSystemMessage(f.reviewApproved
                ? Component.translatable("hn.industry.approval.approved", f.name).withStyle(ChatFormatting.GREEN)
                : Component.translatable("hn.industry.approval.rejected", f.name,
                        f.reviewReason.isEmpty() ? "—" : f.reviewReason).withStyle(ChatFormatting.RED));
        f.reviewNotice = false;
        FactoryRegistry.get(player.server).setDirty();
    }

    public static List<Factory> pending(MinecraftServer server) {
        return FactoryRegistry.get(server).factories.values().stream()
                .filter(f -> f.approval == Approval.PENDING).toList();
    }

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !FactoryCommands.enabled() || !required()) return;
        for (Factory f : FactoryRegistry.get(player.server).factories.values()) {
            if (f.reviewNotice && player.getUUID().equals(f.requestedBy)) deliver(player, f);
        }
        if (player.hasPermissions(ADMIN_LEVEL)) {
            int count = pending(player.server).size();
            if (count > 0) {
                player.sendSystemMessage(Component.translatable("hn.industry.approval.waiting", count)
                        .withStyle(s -> s.withColor(ChatFormatting.GOLD).withClickEvent(
                                new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/hnc admin industry requests"))));
            }
        }
    }
}
