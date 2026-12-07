package dev.zeorez.historicalnations.chronicle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * Player & Admin commands for Historical Calendar, World Chronicle, and Historical Archive.
 * Commands:
 * - /date
 * - /calendar, /calendar togglehud, /calendar admin <pause|resume|speed|advance|set|status|announce>
 * - /chronicle, /chronicle admin export
 * - /history, /history nation <nation>, /history town <town>
 * - /hnc admin calendar [...]
 */
public final class ChronicleCommands {
    private ChronicleCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("date").executes(ctx -> showDate(ctx.getSource())));

        var calCmd = literal("calendar")
                .executes(ctx -> {
                    if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                        if (ChronicleNetwork.openCalendarScreen(sp)) return 1;
                    }
                    return showDate(ctx.getSource());
                })
                .then(literal("togglehud").executes(ctx -> toggleHud(ctx.getSource())))
                .then(buildAdminCalendarBranch("admin"));
        dispatcher.register(calCmd);

        // Also mount under /hnc admin calendar
        dispatcher.register(literal("hnc")
                .then(literal("admin").requires(src -> src.hasPermission(2))
                        .then(buildAdminCalendarBranch("calendar"))));

        dispatcher.register(literal("chronicle")
                .executes(ctx -> openChronicle(ctx.getSource(), "", null, null))
                .then(literal("admin").requires(src -> src.hasPermission(2))
                        .then(literal("export").executes(ctx -> exportChronicle(ctx.getSource())))));

        dispatcher.register(literal("history")
                .executes(ctx -> openChronicle(ctx.getSource(), "", null, null))
                .then(literal("nation").then(argument("nation", StringArgumentType.greedyString())
                        .executes(ctx -> openEntityHistory(ctx.getSource(), true, StringArgumentType.getString(ctx, "nation")))))
                .then(literal("town").then(argument("town", StringArgumentType.greedyString())
                        .executes(ctx -> openEntityHistory(ctx.getSource(), false, StringArgumentType.getString(ctx, "town"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildAdminCalendarBranch(String rootLiteral) {
        return literal(rootLiteral).requires(src -> src.hasPermission(2))
                .executes(ctx -> {
                    if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                        if (ChronicleNetwork.openCalendarScreen(sp)) return 1;
                    }
                    return showAdminStatus(ctx.getSource());
                })
                .then(literal("status").executes(ctx -> showAdminStatus(ctx.getSource())))
                .then(literal("pause").executes(ctx -> setPaused(ctx.getSource(), true)))
                .then(literal("resume").executes(ctx -> setPaused(ctx.getSource(), false)))
                .then(literal("speed").then(argument("level", IntegerArgumentType.integer(1, 5))
                        .executes(ctx -> setSpeed(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "level")))))
                .then(literal("advance").then(argument("days", IntegerArgumentType.integer(1, 36500))
                        .executes(ctx -> advanceDays(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "days")))))
                .then(literal("set").then(argument("date", StringArgumentType.word())
                        .executes(ctx -> setDate(ctx.getSource(), StringArgumentType.getString(ctx, "date"), false))
                        .then(literal("confirm")
                                .executes(ctx -> setDate(ctx.getSource(), StringArgumentType.getString(ctx, "date"), true)))))
                .then(literal("announce").then(argument("message", StringArgumentType.greedyString())
                        .executes(ctx -> recordAdminAnnouncement(ctx.getSource(), StringArgumentType.getString(ctx, "message")))));
    }

    private static int showDate(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        WorldRegistry reg = WorldRegistry.get(server);
        HistoricalCalendar cal = reg.chronicle.calendar();
        if (!cal.isInitialized()) {
            cal.onServerStarted();
            reg.chronicle.captureInitialBaselineIfNeeded();
        }
        LocalDateTime dt = cal.currentDateTime();
        String formatted = HistoricalCalendar.formatHoi4Date(dt);
        String state = cal.isPaused() ? "PAUSED" : ("Speed " + cal.speed() + " (" + String.format("%.2fx", HistoricalCalendar.speedMultiplier(cal.speed())) + ")");
        double rate = cal.effectiveHistoricalDaysPerRealDay();
        src.sendSuccess(() -> Component.translatable("hn.calendar.date_line",
                formatted, state, String.format("%.2f", rate)), false);
        return 1;
    }

    private static int toggleHud(CommandSourceStack src) {
        if (!(src.getEntity() instanceof ServerPlayer sp)) {
            src.sendFailure(Component.literal("Players only."));
            return 0;
        }
        if (!TerritoryConfig.CAL_HUD_ALLOW_PLAYER_TOGGLE.get()) {
            src.sendFailure(Component.translatable("hn.calendar.hud_toggle_disabled"));
            return 0;
        }
        WorldRegistry reg = WorldRegistry.get(sp.server);
        boolean hidden = reg.chronicle.toggleHudHidden(sp.getUUID());
        ChronicleService.syncToPlayer(sp);
        src.sendSuccess(() -> Component.translatable(hidden ? "hn.calendar.hud_hidden" : "hn.calendar.hud_shown"), false);
        return 1;
    }

    private static int showAdminStatus(CommandSourceStack src) {
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        HistoricalCalendar cal = reg.chronicle.calendar();
        src.sendSuccess(() -> Component.literal(
                "Historical Calendar: " + HistoricalCalendar.formatHoi4DateWithMinutes(cal.currentDateTime())
                        + " | Speed=" + cal.speed() + " (" + HistoricalCalendar.speedMultiplier(cal.speed()) + "x)"
                        + " | Paused=" + cal.isPaused()
                        + " | Days/RealDay=" + HistoricalCalendar.daysPerRealDay()
                        + " | OfflineAdvance=" + TerritoryConfig.CAL_ADVANCE_WHILE_OFFLINE.get()
                        + " | Events=" + reg.chronicle.events().size()
                        + " | BorderChanges=" + reg.chronicle.territorialChanges().size()
                        + " | Checkpoints=" + reg.chronicle.checkpoints().size()), false);
        return 1;
    }

    private static int setPaused(CommandSourceStack src, boolean paused) {
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        UUID actorId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        reg.chronicle.calendar().setPaused(paused, src.getTextName(), actorId);
        reg.politicalDataChanged();
        ChronicleService.syncToAll(src.getServer());
        src.sendSuccess(() -> Component.translatable(
                paused ? "hn.calendar.admin_paused" : "hn.calendar.admin_resumed",
                HistoricalCalendar.formatHoi4Date(reg.chronicle.calendar().currentDateTime())), true);
        return 1;
    }

    private static int setSpeed(CommandSourceStack src, int level) {
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        UUID actorId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        reg.chronicle.calendar().setSpeed(level, src.getTextName(), actorId);
        reg.politicalDataChanged();
        ChronicleService.syncToAll(src.getServer());
        src.sendSuccess(() -> Component.translatable("hn.calendar.admin_speed",
                level, String.format("%.2fx", HistoricalCalendar.speedMultiplier(level))), true);
        return 1;
    }

    private static int advanceDays(CommandSourceStack src, int days) {
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        UUID actorId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        HistoricalCalendar cal = reg.chronicle.calendar();
        cal.advanceDays(days, src.getTextName(), actorId);
        reg.chronicle.maybeCreateCheckpoint(cal.currentEpochSeconds());
        ChronicleService.recordAdminTimeEvent(reg, src.getTextName(), actorId,
                "Calendar Advanced +" + days + " Days",
                src.getTextName() + " advanced the calendar by " + days + " days to "
                        + HistoricalCalendar.formatFullDate(cal.currentEpochSeconds()) + ".",
                "adm_adv:" + System.currentTimeMillis());
        reg.politicalDataChanged();
        ChronicleService.syncToAll(src.getServer());
        src.sendSuccess(() -> Component.translatable("hn.calendar.admin_advanced",
                days, HistoricalCalendar.formatHoi4Date(cal.currentDateTime())), true);
        return 1;
    }

    private static int setDate(CommandSourceStack src, String isoDate, boolean confirmed) {
        if (TerritoryConfig.SEC_REQUIRE_ADMIN_DATE_SET.get() && !src.hasPermission(2)) {
            src.sendFailure(Component.translatable("hn.calendar.admin_only"));
            return 0;
        }
        LocalDate target;
        try {
            target = LocalDate.parse(isoDate.trim());
        } catch (DateTimeParseException ex) {
            src.sendFailure(Component.translatable("hn.calendar.invalid_date"));
            return 0;
        }
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        HistoricalCalendar cal = reg.chronicle.calendar();
        LocalDate current = cal.currentDate();
        if (target.isBefore(current)) {
            if (!TerritoryConfig.CAL_ALLOW_BACKWARD_TIME_CHANGES.get()) {
                src.sendFailure(Component.translatable("hn.calendar.backward_blocked"));
                return 0;
            }
            if (TerritoryConfig.SEC_REQUIRE_CONFIRM_BACKWARD_DATE.get() && !confirmed) {
                src.sendFailure(Component.translatable("hn.calendar.backward_confirm_required", isoDate));
                return 0;
            }
        }
        UUID actorId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        cal.setDate(target, true, src.getTextName(), actorId);
        reg.chronicle.maybeCreateCheckpoint(cal.currentEpochSeconds());
        ChronicleService.recordAdminTimeEvent(reg, src.getTextName(), actorId,
                "Calendar Date Set: " + target,
                src.getTextName() + " set the historical calendar date to " + target + ".",
                "adm_set:" + target + ":" + System.currentTimeMillis());
        reg.politicalDataChanged();
        ChronicleService.syncToAll(src.getServer());
        src.sendSuccess(() -> Component.translatable("hn.calendar.admin_date_set",
                HistoricalCalendar.formatHoi4Date(cal.currentDateTime())), true);
        return 1;
    }

    private static int recordAdminAnnouncement(CommandSourceStack src, String raw) {
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        UUID actorId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        String[] parts = raw.split("\\|", 2);
        String title = parts[0].trim();
        String desc = parts.length > 1 ? parts[1].trim() : title;
        ChronicleService.recordEvent(reg,
                ChronicleModels.EventCategory.POLITICAL,
                ChronicleModels.EventImportance.MAJOR,
                ChronicleModels.EventVisibility.PUBLIC,
                title, desc,
                null, "", List.of(), List.of(), List.of(), List.of(),
                actorId == null ? List.of() : List.of(actorId), src.getTextName(),
                "", "admin_chronicle",
                "adm_news:" + System.currentTimeMillis(),
                Map.of(), true);
        src.sendSuccess(() -> Component.translatable("hn.chronicle.announced", title), true);
        return 1;
    }

    private static int openChronicle(CommandSourceStack src, String category, UUID nationId, UUID townId) {
        if (src.getEntity() instanceof ServerPlayer sp) {
            if (ChronicleNetwork.openChronicleScreen(sp, category, nationId, townId)) return 1;
        }
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        var list = reg.chronicle.queryEvents(null, null, null, nationId, townId, "", src.hasPermission(2), null);
        src.sendSuccess(() -> Component.literal("World Chronicle (" + list.size() + " events):"), false);
        int limit = Math.min(10, list.size());
        for (int i = 0; i < limit; i++) {
            var ev = list.get(i);
            src.sendSuccess(() -> Component.literal("[" + HistoricalCalendar.formatShortDate(ev.historicalEpochSeconds)
                    + "] [" + ev.category.name() + "] " + ev.title + " — " + ev.description), false);
        }
        return 1;
    }

    private static int openEntityHistory(CommandSourceStack src, boolean isNation, String nameQuery) {
        WorldRegistry reg = WorldRegistry.get(src.getServer());
        var opt = isNation
                ? reg.chronicle.findNationHistoryByName(nameQuery)
                : reg.chronicle.findTownHistoryByName(nameQuery);
        if (opt.isEmpty()) {
            // Also check active registry in case meta wasn't created yet
            if (isNation) {
                var nat = reg.nations().stream().filter(n -> n.name().equalsIgnoreCase(nameQuery.trim())).findFirst();
                if (nat.isPresent()) {
                    var meta = reg.chronicle.ensureNationMeta(nat.get(), false);
                    return openChronicle(src, "", meta.id, null);
                }
            } else {
                var town = reg.findTown(nameQuery.trim());
                if (town.isPresent()) {
                    var meta = reg.chronicle.ensureTownMeta(town.get(), false);
                    return openChronicle(src, "", null, meta.id);
                }
            }
            src.sendFailure(Component.translatable(isNation ? "hn.chronicle.unknown_nation" : "hn.chronicle.unknown_town", nameQuery));
            return 0;
        }
        var meta = opt.get();
        return openChronicle(src, "", isNation ? meta.id : null, isNation ? null : meta.id);
    }

    private static int exportChronicle(CommandSourceStack src) {
        try {
            Path path = ChronicleService.exportChronicle(src.getServer());
            src.sendSuccess(() -> Component.translatable("hn.chronicle.exported", path.toString()), true);
            return 1;
        } catch (Exception ex) {
            src.sendFailure(Component.literal("Chronicle export failed: " + ex.getMessage()));
            return 0;
        }
    }
}
