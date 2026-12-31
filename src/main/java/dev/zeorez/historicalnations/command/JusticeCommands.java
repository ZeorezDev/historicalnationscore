package dev.zeorez.historicalnations.command;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.property.Justice;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;
import java.util.UUID;
import static dev.zeorez.historicalnations.command.NationCommands.*;
import static net.minecraft.commands.Commands.*;

/** /town jail, /town unjail, /town outlaw and the administrator's release command. */
final class JusticeCommands {
    private JusticeCommands() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, LiteralArgumentBuilder<CommandSourceStack> town) {
        town.then(literal("jail")
                .then(literal("list").executes(run(c -> prisoners(c.server(), c.data(), c.data().home(c.id()).id()))))
                .then(literal("setspawn").executes(run(c -> {
                    Justice.setCell(c.player());
                    return msg("jail_spawn_set");
                })))
                .then(player().then(argument("minutes", IntegerArgumentType.integer(1)).executes(run(c -> jail(c, "")))
                        .then(argument("reason", StringArgumentType.greedyString())
                                .executes(run(c -> jail(c, StringArgumentType.getString(c.command(), "reason"))))))));
        town.then(literal("unjail").then(player().executes(run(c -> {
            var target = profile(c.command());
            Justice.pardon(c.server(), c.id(), target.getId(), online(c.server(), target));
            return msg("jail_pardoned", target.getName());
        }))));
        town.then(literal("outlaw")
                .then(literal("list").executes(run(c -> list(c.server(), c.data().justice.outlawsOf(c.data().home(c.id()).id()), "outlaws"))))
                .then(literal("add").then(player().executes(run(c -> outlaw(c, true)))))
                .then(literal("remove").then(player().executes(run(c -> outlaw(c, false))))));

        dispatcher.register(literal("hnc").then(literal("admin").requires(s -> s.hasPermission(2)).then(literal("jail")
                .then(literal("list").executes(c -> {
                    var server = c.getSource().getServer();
                    c.getSource().sendSuccess(() -> prisoners(server, WorldRegistry.get(server), null), false);
                    return 1;
                }))
                .then(literal("release").then(player().executes(c -> {
                    var server = c.getSource().getServer();
                    var target = profile(c);
                    try {
                        Justice.pardon(server, null, target.getId(), online(server, target));
                    } catch (RuleViolation error) {
                        throw new SimpleCommandExceptionType(msg(error.getMessage())).create();
                    }
                    c.getSource().sendSuccess(() -> msg("jail_pardoned", target.getName()), true);
                    return 1;
                }))))));
    }

    private static Component jail(Context c, String reason) throws CommandSyntaxException {
        var target = profile(c.command());
        var sentence = Justice.jail(c.server(), c.id(), target, online(c.server(), target),
                IntegerArgumentType.getInteger(c.command(), "minutes"), reason);
        return msg("jailed", target.getName(), Justice.time(sentence.remainingMillis()));
    }
    private static Component outlaw(Context c, boolean add) throws CommandSyntaxException {
        var target = profile(c.command());
        var town = Justice.outlaw(c.server(), c.id(), target, online(c.server(), target), add);
        return msg(add ? "outlaw_added" : "outlaw_removed", target.getName(), town.name());
    }
    private static Component prisoners(MinecraftServer server, WorldRegistry data, UUID town) {
        var rows = data.justice.prisonersOf(town).stream()
                .map(id -> name(server, id) + " (" + Justice.time(data.justice.sentence(id).remainingMillis()) + ")").toList();
        return msg("prisoners", rows.isEmpty() ? msg("none") : Component.literal(String.join(", ", rows)));
    }
    private static Component list(MinecraftServer server, List<UUID> ids, String key) {
        return msg(key, ids.isEmpty() ? msg("none") : Component.literal(String.join(", ", ids.stream().map(id -> name(server, id)).toList())));
    }
    private static String name(MinecraftServer server, UUID id) {
        return server.getProfileCache().get(id).map(GameProfile::getName).orElse(id.toString());
    }
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, GameProfileArgument.Result> player() {
        return argument("player", GameProfileArgument.gameProfile());
    }
    private static GameProfile profile(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var profiles = GameProfileArgument.getGameProfiles(c, "player");
        if (profiles.size() != 1) throw new SimpleCommandExceptionType(msg("single_player")).create();
        return profiles.iterator().next();
    }
    private static ServerPlayer online(MinecraftServer server, GameProfile target) {
        return server.getPlayerList().getPlayer(target.getId());
    }
}
