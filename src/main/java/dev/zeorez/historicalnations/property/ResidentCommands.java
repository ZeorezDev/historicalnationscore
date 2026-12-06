package dev.zeorez.historicalnations.property;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.core.WorldRegistry.NotificationPrefs;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;

/**
 * Towny-compatible personal notification preference commands:
 *   /res toggle
 *   /res toggle townborder [on|off]
 *   /res toggle bordertitles [on|off]
 *   /res toggle ignoreplots [on|off]
 *   /res toggle ignorequarters [on|off]
 *   /res toggle quarters [on|off]
 *
 * Affects ONLY the invoking player's presentation. Never affects claims, protection, or warfare.
 */
public final class ResidentCommands {
    private ResidentCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> resident = buildRoot("resident");
        dispatcher.register(resident);
        dispatcher.register(Commands.literal("res").redirect(dispatcher.getRoot().getChild("resident")));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildRoot(String name) {
        var toggle = Commands.literal("toggle")
                .executes(ResidentCommands::showStatus);

        for (String key : List.of("townborder", "bordertitles", "ignoreplots", "ignorequarters", "quarters")) {
            toggle.then(Commands.literal(key)
                    .executes(ctx -> applyToggle(ctx, key, null))
                    .then(Commands.argument("state", StringArgumentType.word())
                            .executes(ctx -> applyToggle(ctx, key, StringArgumentType.getString(ctx, "state")))));
        }

        return Commands.literal(name).then(toggle);
    }

    private static int showStatus(CommandContext<CommandSourceStack> ctx) {
        try {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            NotificationPrefs p = WorldRegistry.get(player.server).notificationPrefs(player.getUUID());
            ctx.getSource().sendSuccess(() -> Component.translatable(
                    "hn.notify.prefs_status",
                    p.borderTitles() ? "ON" : "OFF",
                    p.ignorePlots() ? "ON" : "OFF",
                    p.ignoreQuarters() ? "ON" : "OFF"
            ).withStyle(ChatFormatting.GOLD), false);
            return 1;
        } catch (Exception ex) {
            ctx.getSource().sendFailure(Component.literal(ex.getMessage() == null ? "Failed" : ex.getMessage()));
            return 0;
        }
    }

    private static int applyToggle(CommandContext<CommandSourceStack> ctx, String key, String explicit) {
        try {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            WorldRegistry data = WorldRegistry.get(player.server);
            NotificationPrefs cur = data.notificationPrefs(player.getUUID());

            Boolean forced = null;
            if (explicit != null) {
                String low = explicit.toLowerCase(Locale.ROOT);
                if (low.equals("on") || low.equals("true")) forced = true;
                else if (low.equals("off") || low.equals("false")) forced = false;
                else {
                    ctx.getSource().sendFailure(Component.translatable("hn.notify.toggle_invalid"));
                    return 0;
                }
            }

            boolean bt = cur.borderTitles();
            boolean ip = cur.ignorePlots();
            boolean iq = cur.ignoreQuarters();
            String displayKey;
            boolean newVal;

            switch (key) {
                case "townborder", "bordertitles" -> {
                    bt = forced != null ? forced : !bt;
                    displayKey = "townborder";
                    newVal = bt;
                }
                case "ignoreplots" -> {
                    ip = forced != null ? forced : !ip;
                    displayKey = "ignoreplots";
                    newVal = ip;
                }
                case "ignorequarters" -> {
                    iq = forced != null ? forced : !iq;
                    displayKey = "ignorequarters";
                    newVal = iq;
                }
                case "quarters" -> {
                    // quarters ON = ignoreQuarters OFF
                    iq = forced != null ? !forced : !iq;
                    displayKey = "quarters";
                    newVal = !iq;
                }
                default -> {
                    return 0;
                }
            }

            data.setNotificationPrefs(player.getUUID(), new NotificationPrefs(bt, ip, iq));
            ctx.getSource().sendSuccess(() -> Component.translatable(
                    "hn.notify.toggle_updated", displayKey, newVal ? "ON" : "OFF"
            ).withStyle(ChatFormatting.GREEN), false);
            return 1;
        } catch (Exception ex) {
            ctx.getSource().sendFailure(Component.literal(ex.getMessage() == null ? "Failed" : ex.getMessage()));
            return 0;
        }
    }
}
