package dev.zeorez.historicalnations.command;

import com.mojang.authlib.GameProfile;
import dev.zeorez.historicalnations.gui.PanelNetwork;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.integration.OpenPacClaims;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.AnvilTileGenerator;
import dev.zeorez.historicalnations.map.MapCalibration;
import dev.zeorez.historicalnations.map.MapModels.FocusKind;
import dev.zeorez.historicalnations.map.MapNetwork;
import dev.zeorez.historicalnations.map.NationPalette;
import dev.zeorez.historicalnations.core.Travel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class NationCommands {
    private NationCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("hnc").executes(run(c ->
                PanelNetwork.open(c.player, View.HOME, null) ? null : msg("panel_help"))));

        dispatcher.register(literal("hnc").then(literal("admin").requires(s -> s.hasPermission(2))
                .then(literal("cities").requires(s -> s.hasPermission(4))
                        .executes(run(c -> dev.zeorez.historicalnations.gui.CityNetwork.open(c.player)
                                ? null : msg("panel_help"))))
                .then(buildPartyLogoAdminBranch())
                .then(buildIdeologyAdminBranch())));
        var mapCmd = literal("map").executes(run(c -> {
            if (!TerritoryConfig.MAP_ENABLED.get()) return msg("map_disabled");
            return MapNetwork.requestClientOpen(c.player, FocusKind.PLAYER, null, 0, 0) ? null : msg("map_client_required");
        }));
        var mapAdmin = literal("admin").requires(src -> src.hasPermission(2));
        mapAdmin.then(literal("status").executes(ctx -> {
            var server = ctx.getSource().getServer();
            var cal = MapCalibration.fromServer(server);
            var st = AnvilTileGenerator.status();
            var root = MapCalibration.resolveTileRoot(server);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "MapTiles=" + root + " | scale=1:" + cal.scale() + " | calibrated=" + cal.calibrated()
                            + " | renderRunning=" + st.running() + " (" + st.processedRegions() + "/" + st.totalRegions() + ") " + st.message()), false);
            return 1;
        }));
        mapAdmin.then(literal("render").executes(ctx -> startRenderCmd(ctx.getSource(), 0))
                .then(argument("radiusRegions", IntegerArgumentType.integer(0, 500))
                        .executes(ctx -> startRenderCmd(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radiusRegions")))));
        mapCmd.then(mapAdmin);
        dispatcher.register(mapCmd);

        var town = literal("town");
        GeographyCommands.register(dispatcher,town);
        JusticeCommands.register(dispatcher, town);
        town.then(literal("invite").then(argument("player", GameProfileArgument.gameProfile()).executes(run(c -> {
            GameProfile target = c.target();
            Town home = c.data.invitePlayer(c.id(), target.getId());
            c.notifyPlayer(target.getId(), msg("town_invitation", home.name()));
            return msg("invited", target.getName());
        }))));
        town.then(named("accept", (c, name) -> c.answerTown(name, true)));
        town.then(named("deny", (c, name) -> c.answerTown(name, false)));
        town.then(literal("leave").executes(run(c -> {
            c.data.leaveTown(c.id());
            return msg("town_left");
        })));
        town.then(named("info", (c, name) -> c.townInfo(c.data.namedTown(name)))
                .executes(run(c -> PanelNetwork.open(c.player, View.TOWN, null) ? null : c.townInfo(c.data.home(c.id())))));
        town.then(literal("list").executes(run(c -> PanelNetwork.open(c.player, View.TOWNS, null) ? null : msg("towns", names(c.data.towns().stream().map(Town::name).toList())))));
        town.then(literal("members").executes(run(c -> msg("members", names(c.data.members(c.data.home(c.id()).id())
                .stream().map(c::playerName).toList())))));
        town.then(literal("setmayor").then(argument("player", GameProfileArgument.gameProfile()).executes(run(c -> {
            GameProfile target = c.target();
            c.land().transferMayor(c.player, target.getId());
            return msg("new_mayor", target.getName());
        }))));
        town.then(literal("disband").executes(run(c -> {
            c.land().disband(c.player);
            return msg("town_disbanded");
        })));
        town.then(literal("claimstatus").executes(run(Context::claimStatus)));
        town.then(literal("claim").executes(run(c -> {
            c.land().claim(c.player);
            return msg("land_claimed", c.data.home(c.id()).name());
        })));
        town.then(literal("unclaim").executes(run(c -> {
            c.land().unclaim(c.player);
            return msg("land_released");
        })));
        town.then(literal("claims").executes(run(c -> {
            Town home = c.data.home(c.id());
            int level = c.data.townLevel(home.id());
            return msg("land_count", home.name(), c.land().count(home.id()),
                    c.data.townClaimLimit(home.id()), Component.translatable("hn.panel.level_" + level));
        })));
        town.then(literal("claiminfo").executes(run(c -> {
            var pos = TownTerritories.location(c.player);
            var link = c.land().verified(pos);
            Component townName = link == null ? msg("none") : Component.literal(c.data.getTownById(link.town()).orElseThrow().name());
            return msg("land_info", pos.dimension().toString(), pos.x(), pos.z(), townName);
        })));
        town.then(literal("deputy").then(literal("set").then(argument("player", GameProfileArgument.gameProfile()).executes(run(c -> {
            c.data.appoint(c.id(), c.target().getId());
            return msg("updated");
        })))).then(literal("remove").executes(run(c -> {
            c.data.appoint(c.id(), null);
            return msg("updated");
        }))));
        town.then(literal("kick").then(argument("player", GameProfileArgument.gameProfile()).executes(run(c -> {
            c.data.kick(c.id(), c.target().getId());
            return msg("updated");
        }))));
        town.then(literal("description").then(named("set", (c, value) -> {
            c.data.describe(c.id(), value);
            return msg("updated");
        })).then(literal("clear").executes(run(c -> {
            c.data.describe(c.id(), "");
            return msg("updated");
        }))));
        town.then(named("rename", (c, value) -> {
            c.data.renameTown(c.id(), value);
            return msg("updated");
        }));
        town.then(named("spawn", (c, name) -> {
            Town target = c.data.namedTown(name);
            return Travel.request(c.player,new Travel.Target(false,target.id())) ? msg("town_spawned", target.name()) : null;
        }).executes(run(c -> {
            Town home = c.data.home(c.id());
            return Travel.request(c.player,new Travel.Target(false,home.id())) ? msg("town_spawned", home.name()) : null;
        })));
        Action setTownSpawnAction = c -> {
            var sp = c.land().setTownSpawn(c.player);
            var pos = sp.blockPos();
            return msg("town_spawn_set", c.data.home(c.id()).name(), pos.getX(), pos.getY(), pos.getZ());
        };
        town.then(literal("setspawn").executes(run(setTownSpawnAction)));
        town.then(literal("set").then(literal("spawn").executes(run(setTownSpawnAction))));
        town.then(travelControls(false));
        var townShop = literal("shop").then(literal("tax")
                .executes(run(c -> {
                    Town home = c.data.home(c.id());
                    int pct = c.data.shops.townSalesTax(home.id());
                    return msg("town_shop_tax_info", home.name(), pct);
                }))
                .then(argument("percent", IntegerArgumentType.integer(0, 50)).executes(run(c -> {
                    Town home = c.data.home(c.id());
                    if (!home.mayor().equals(c.id())) throw new RuleViolation("mayor_only");
                    if (!TerritoryConfig.SHOPS_ENABLE_TOWN_SALES_TAX.get()) throw new RuleViolation("shop_tax_disabled");
                    int pct = IntegerArgumentType.getInteger(c.command, "percent");
                    int maxPct = TerritoryConfig.SHOPS_MAX_TOWN_SALES_TAX.get();
                    if (pct < 0 || pct > maxPct) throw new RuleViolation("shop_tax_range");
                    c.data.shops.setTownSalesTax(home.id(), pct);
                    return msg("town_shop_tax_set", home.name(), pct);
                }))));
        town.then(townShop);
        dispatcher.register(town);

        var nation = literal("nation");
        nation.then(named("create", (c, name) -> {
            Nation created = c.createNation(name);
            c.player.sendSystemMessage(Component.translatable("hn.ideology.msg.founding_hint", created.name()));
            return msg("nation_created", created.name());
        }));
        nation.then(literal("createwith")
                .then(argument("ideology", StringArgumentType.word())
                .then(argument("government", StringArgumentType.word())
                .then(argument("name", StringArgumentType.greedyString()).executes(run(c -> {
                    String ideoArg = StringArgumentType.getString(c.command, "ideology").toUpperCase(java.util.Locale.ROOT);
                    String govArg = StringArgumentType.getString(c.command, "government").toUpperCase(java.util.Locale.ROOT);
                    String name = StringArgumentType.getString(c.command, "name");
                    dev.zeorez.historicalnations.core.Politics.Government gov;
                    try {
                        gov = dev.zeorez.historicalnations.core.Politics.Government.valueOf(govArg);
                    } catch (IllegalArgumentException ex) {
                        throw new RuleViolation("invalid_government");
                    }
                    if (!dev.zeorez.historicalnations.ideology.IdeologyRegistry.isEnabledForServer(c.data, ideoArg)) {
                        throw new RuleViolation("invalid_ideology");
                    }
                    if (!dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.isGovernmentCompatible(c.data, ideoArg, gov)) {
                        throw new RuleViolation("incompatible_government");
                    }
                    Nation created = c.createNation(name);
                    dev.zeorez.historicalnations.ideology.PoliticalReformService.initialConfigure(
                            c.server(), c.data, created, c.id(), ideoArg, gov, null);
                    return msg("nation_created", created.name());
                }))))));
        nation.then(named("invite", (c, name) -> {
            Town target = c.data.namedTown(name);
            Nation country = c.data.inviteTown(c.id(), target);
            c.notifyPlayer(target.mayor(), msg("nation_invitation", country.name()));
            return msg("invited", target.name());
        }));
        nation.then(named("accept", (c, name) -> c.answerNation(name, true)));
        nation.then(named("deny", (c, name) -> c.answerNation(name, false)));
        nation.then(literal("leave").executes(run(c -> {
            c.data.leaveNation(c.id());
            return msg("nation_left");
        })));
        nation.then(named("info", (c, name) -> c.nationInfo(c.data.namedNation(name)))
                .executes(run(c -> PanelNetwork.open(c.player, View.NATION, null) ? null : c.nationInfo(c.data.country(c.id())))));
        nation.then(literal("list").executes(run(c -> PanelNetwork.open(c.player, View.NATIONS, null) ? null : msg("nations", names(c.data.nations().stream().map(Nation::name).toList())))));
        nation.then(literal("towns").executes(run(c -> msg("towns", names(c.data.getNationTowns(c.data.country(c.id()).id())
                .stream().map(Town::name).toList())))));
        nation.then(literal("disband").executes(run(c -> {
            c.data.disbandNation(c.id());
            return msg("nation_disbanded");
        })));
        nation.then(named("rename", (c, value) -> {
            c.data.renameNation(c.id(), value);
            return msg("updated");
        }));
        nation.then(named("setcapital", (c, value) -> {
            c.data.setCapital(c.id(), value);
            return msg("updated");
        }));
        nation.then(named("color", (c, value) -> {
            c.data.setNationColor(c.id(), NationPalette.parseHex(value));
            return msg("updated");
        }));
        nation.then(named("spawn", (c, name) -> {
            Nation target = c.data.namedNation(name);
            return Travel.request(c.player,new Travel.Target(true,target.id())) ? msg("nation_spawned", target.name()) : null;
        }).executes(run(c -> {
            Nation country = c.data.country(c.id());
            return Travel.request(c.player,new Travel.Target(true,country.id())) ? msg("nation_spawned", country.name()) : null;
        })));
        Action setNationSpawnAction = c -> {
            var sp = c.land().setNationSpawn(c.player);
            var pos = sp.blockPos();
            return msg("nation_spawn_set", c.data.country(c.id()).name(), pos.getX(), pos.getY(), pos.getZ());
        };
        nation.then(literal("setspawn").executes(run(setNationSpawnAction)));
        nation.then(literal("set").then(literal("spawn").executes(run(setNationSpawnAction))));
        nation.then(named("ally", (c, name) -> {
            Nation target = c.data.namedNation(name);
            boolean formed = c.data.allyNation(c.id(), target);
            UUID targetLeader = c.data.leader(target);
            Nation own = c.data.country(c.id());
            if (formed) {
                if (targetLeader != null) c.notifyPlayer(targetLeader, msg("alliance_formed", own.name()));
                return msg("alliance_formed", target.name());
            } else {
                if (targetLeader != null) c.notifyPlayer(targetLeader, msg("alliance_invite_received", own.name()));
                return msg("alliance_invite_sent", target.name());
            }
        }));
        nation.then(named("unally", (c, name) -> {
            Nation target = c.data.namedNation(name);
            Nation own = c.data.country(c.id());
            c.data.unallyNation(c.id(), target);
            UUID targetLeader = c.data.leader(target);
            if (targetLeader != null) c.notifyPlayer(targetLeader, msg("alliance_broken", own.name()));
            return msg("alliance_broken", target.name());
        }));
        nation.then(travelControls(true));
        dispatcher.register(nation);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> travelControls(boolean national) {
        var price=argument("amount",com.mojang.brigadier.arguments.LongArgumentType.longArg(0))
                .executes(run(c->travelSetting(c,national,false,null)))
                .then(argument("currency",StringArgumentType.word()).executes(run(c->travelSetting(c,national,false,StringArgumentType.getString(c.command,"currency")))));
        var configure=literal("configure").then(argument("subject",net.minecraft.commands.arguments.UuidArgument.uuid())
            .then(argument("revision",com.mojang.brigadier.arguments.LongArgumentType.longArg(0))
            .then(argument("public",com.mojang.brigadier.arguments.BoolArgumentType.bool())
            .then(argument("fee",com.mojang.brigadier.arguments.LongArgumentType.longArg(0))
            .then(argument("code",StringArgumentType.word()).executes(run(c->{
                UUID target=national?c.data.country(c.id()).id():c.data.home(c.id()).id();
                if(!target.equals(net.minecraft.commands.arguments.UuidArgument.getUuid(c.command,"subject")))throw new RuleViolation("travel_changed");
                dev.zeorez.historicalnations.core.Travel.settings(c.player,national,com.mojang.brigadier.arguments.BoolArgumentType.getBool(c.command,"public"),
                    com.mojang.brigadier.arguments.LongArgumentType.getLong(c.command,"fee"),StringArgumentType.getString(c.command,"code"),
                    com.mojang.brigadier.arguments.LongArgumentType.getLong(c.command,"revision"));
                return msg("updated");
            })))))));
        var visit=literal("visit").then(argument("destination",net.minecraft.commands.arguments.UuidArgument.uuid()).executes(run(c->{
            UUID id=net.minecraft.commands.arguments.UuidArgument.getUuid(c.command,"destination");
            return Travel.request(c.player,new Travel.Target(national,id))?msg("travel_arrived"):null;
        })));
        return literal("spawn").then(visit).then(configure).then(literal("price").then(price))
                .then(literal("toggle").executes(run(c->travelSetting(c,national,true,null))))
                .then(literal("confirm").then(argument("ticket",net.minecraft.commands.arguments.UuidArgument.uuid()).executes(run(c->{
                    dev.zeorez.historicalnations.core.Travel.confirm(c.player,net.minecraft.commands.arguments.UuidArgument.getUuid(c.command,"ticket"));
                    return msg("travel_arrived");
                }))));
    }
    private static Component travelSetting(Context c,boolean national,boolean toggle,String currency) {
        var p=dev.zeorez.historicalnations.core.Travel.settings(c.player,national,null,toggle?null:
                com.mojang.brigadier.arguments.LongArgumentType.getLong(c.command,"amount"),currency,null);
        return Component.literal((national?"National":"Town")+" spawn: "+(p.open()?"PUBLIC":"PRIVATE")+" · "+p.price()+" "+p.currency());
    }

    private static int startRenderCmd(CommandSourceStack source, int radius) {
        var server = source.getServer();
        var root = MapCalibration.resolveTileRoot(server);
        boolean started = AnvilTileGenerator.startBackgroundRender(server, root, radius);
        source.sendSuccess(() -> msg(started ? "map_render_started" : "map_render_busy", root.toString()), true);
        return started ? 1 : 0;
    }

    interface Action {
        Component execute(Context context) throws CommandSyntaxException;
    }
    private interface NamedAction {
        Component execute(Context context, String name) throws CommandSyntaxException;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> named(String verb, NamedAction action) {
        return literal(verb).then(argument("name", StringArgumentType.greedyString()).executes(
                run(c -> action.execute(c, StringArgumentType.getString(c.command, "name")))));
    }
    static Command<CommandSourceStack> run(Action action) {
        return command -> {
            var player = command.getSource().getPlayerOrException();
            var context = new Context(command, player, WorldRegistry.get(command.getSource().getServer()));
            try {
                Component result = action.execute(context);
                if (result != null) command.getSource().sendSuccess(() -> result, false);
                return Command.SINGLE_SUCCESS;
            } catch (RuleViolation error) {
                throw new SimpleCommandExceptionType(msg(error.getMessage())).create();
            }
        };
    }
    static Component msg(String key, Object... args) {
        return Component.translatable("historical_nations." + key, args);
    }
    private static Component names(List<String> names) {
        return names.isEmpty() ? msg("none") : Component.literal(String.join(", ", names));
    }

    record Context(CommandContext<CommandSourceStack> command, ServerPlayer player, WorldRegistry data) {
        UUID id() { return player.getUUID(); }
        MinecraftServer server() { return command.getSource().getServer(); }
        TownTerritories land() { return new TownTerritories(server()); }

        Nation createNation(String name) throws CommandSyntaxException {
            data.checkCreateNation(id(), name);
            int cost = GoldCosts.nationCreationCost();
            if (cost > 0 && !GoldCosts.hasGold(player, cost)) {
                throw GoldCosts.insufficientGold(cost, GoldCosts.countGold(player));
            }
            if (cost > 0 && !GoldCosts.takeGold(player, cost)) {
                throw GoldCosts.insufficientGold(cost, GoldCosts.countGold(player));
            }
            try {
                Nation created = data.createNation(id(), name);
                land().initDefaultNationSpawn(player, created);
                return created;
            } catch (RuntimeException ex) {
                if (cost > 0) GoldCosts.giveGold(player, cost);
                throw ex;
            }
        }

        GameProfile target() throws CommandSyntaxException {
            // The residents screen identifies an offline member by the UUID stored in the town registry.
            var nodes = command.getNodes();
            String input = nodes.get(nodes.size() - 1).getRange().get(command.getInput());
            if (input.length() == 36) {
                try {
                    UUID id = UUID.fromString(input);
                    var cached = server().getProfileCache().get(id);
                    if (cached.isPresent()) return cached.get();
                    if (data.getPlayerTown(id).isPresent()) return new GameProfile(id, id.toString());
                } catch (IllegalArgumentException ignored) {
                    // Let Brigadier handle names and selectors as usual.
                }
            }
            Collection<GameProfile> profiles = GameProfileArgument.getGameProfiles(command, "player");
            if (profiles.size() != 1) throw new SimpleCommandExceptionType(msg("single_player")).create();
            return profiles.iterator().next();
        }
        void notifyPlayer(UUID id, Component message) {
            var online = server().getPlayerList().getPlayer(id);
            if (online != null) online.sendSystemMessage(message);
        }
        String playerName(UUID id) {
            return server().getProfileCache().get(id).map(GameProfile::getName).orElse(id.toString());
        }
        Component answerTown(String name, boolean accept) {
            Town town = data.namedTown(name);
            data.answerTown(id(), town, accept);
            return msg(accept ? "town_joined" : "declined", town.name());
        }
        Component answerNation(String name, boolean accept) {
            Nation nation = data.namedNation(name);
            data.answerNation(id(), nation, accept);
            return msg(accept ? "nation_joined" : "declined", nation.name());
        }
        Component townInfo(Town town) {
            if (PanelNetwork.open(player, View.TOWN, town.id())) return null;
            Component nation = data.getTownNation(town.id()).map(n -> Component.literal(n.name()))
                    .orElseGet(() -> Component.translatable("historical_nations.independent"));
            UUID deputy = data.deputy(town.id());
            return msg("town_info", town.name(), playerName(town.mayor()), data.members(town.id()).size(), nation,
                    deputy == null ? msg("none") : Component.literal(playerName(deputy)), data.description(town.id()));
        }
        Component nationInfo(Nation nation) {
            if (PanelNetwork.open(player, View.NATION, nation.id())) return null;
            Town capital = data.getTownById(nation.capitalTown()).orElseThrow();
            Component info = msg("nation_info", nation.name(), capital.name(), playerName(data.leader(nation)), data.getNationTowns(nation.id()).size());
            // rows added by companion mods (e.g. the navy from Historical Nations Arsenal)
            for (var extra : dev.zeorez.historicalnations.api.NationInfoRegistry.collect(server(), nation)) {
                String v = extra.value();
                info = info.copy().append(Component.literal("\n").append(Component.translatable("hn.panel." + extra.key())).append(": ")
                        .append(v.startsWith("@@") ? Component.literal(v.substring(1)) : v.startsWith("@") ? Component.translatable("hn.panel." + v.substring(1)) : Component.literal(v)));
            }
            if (!data.isPlayerCitizenOfNation(player.getUUID(), nation.id())) return info;
            // Chat fallback for clients without the panel: clickable Military Command entry.
            return info.copy().append(Component.literal(" ")).append(Component.translatable("hn.military.button_chat").withStyle(s -> s
                    .withColor(net.minecraft.ChatFormatting.GOLD).withUnderlined(true)
                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/military"))));
        }
        Component claimStatus() {
            var dimension = player.serverLevel().dimension().location();
            var position = player.chunkPosition();
            var owner = OpenPacClaims.owner(server(), dimension, position);
            if (owner.isEmpty()) return msg("unclaimed", dimension.toString(), position.x, position.z);
            var identity = owner.get();
            Component affiliation = data.getPlayerTown(identity.id()).<Component>map(t -> Component.literal(t.name()))
                    .orElseGet(() -> msg("none"));
            return msg("claimed", dimension.toString(), position.x, position.z, identity.displayName(), identity.id().toString(), affiliation);
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildPartyLogoAdminBranch() {
        var root = literal("partylogo").requires(s -> s.hasPermission(2));

        root.then(literal("status").executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            WorldRegistry w = WorldRegistry.get(server);
            var rep = dev.zeorez.historicalnations.party.PartyLogoStorage.inspectStorage(server, w);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[PartyLogos] files=" + rep.fileCount()
                            + " | size=" + (rep.totalBytes() / 1024) + " KB"
                            + " | referenced=" + rep.referencedHashes()
                            + " | unreferenced=" + rep.unreferencedFiles()
                            + " | dir=" + rep.directory()), false);
            return 1;
        }));

        root.then(literal("list").executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            WorldRegistry w = WorldRegistry.get(server);
            var matches = w.politics.findPartiesMatching("");
            int shown = 0;
            for (var entry : matches) {
                var nat = w.getNationById(entry.getKey()).orElse(null);
                var p = entry.getValue();
                String lh = p.getString("logoHash");
                String col = dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(p.getString("color"), "#D6B870");
                ctx.getSource().sendSuccess(() -> Component.literal(
                        "[" + (nat == null ? "?" : nat.name()) + "] " + p.getString("name")
                                + " (" + p.getString("abbreviation") + ") | color=" + col
                                + " | logo=" + (lh.isEmpty() ? "NONE" : (lh.substring(0, 12) + "... rev=" + p.getInt("logoRevision")
                                + " " + p.getInt("logoBytes") + "B"))), false);
                shown++;
            }
            if (shown == 0) {
                ctx.getSource().sendSuccess(() -> Component.literal("No political parties registered."), false);
            }
            return 1;
        }));

        root.then(literal("inspect").then(argument("party", StringArgumentType.greedyString()).executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            WorldRegistry w = WorldRegistry.get(server);
            String q = StringArgumentType.getString(ctx, "party");
            var target = resolveSinglePartyAdmin(w, q);
            if (target == null) {
                ctx.getSource().sendFailure(Component.literal("No unique political party matched '" + q + "'."));
                return 0;
            }
            Nation nat = w.getNationById(target.getKey()).orElse(null);
            var p = target.getValue();
            String lh = p.getString("logoHash");
            String uploader = p.hasUUID("logoUploadedBy")
                    ? dev.zeorez.historicalnations.chronicle.ChronicleService.resolvePlayerName(server, p.getUUID("logoUploadedBy"))
                    + " (" + p.getUUID("logoUploadedBy") + ")"
                    : "-";
            String ts = p.getLong("logoUpdatedAt") > 0L ? java.time.Instant.ofEpochMilli(p.getLong("logoUpdatedAt")).toString() : "-";
            String col = dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(p.getString("color"), "#D6B870");
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "Party: " + p.getString("name") + " [" + p.getString("abbreviation") + "] (" + p.getString("id") + ")\n"
                            + "Nation: " + (nat == null ? "?" : nat.name()) + " | Color: " + col + " | Ideology: " + p.getString("ideology") + "\n"
                            + "LogoHash: " + (lh.isEmpty() ? "NONE" : lh) + " | Revision: " + p.getInt("logoRevision")
                            + " | Size: " + p.getInt("logoBytes") + " bytes\n"
                            + "UpdatedAt: " + ts + " | UploadedBy: " + uploader
                            + " | PrevVersionAvailable: " + (!p.getString("prevLogoHash").isEmpty())), false);
            return 1;
        })));

        root.then(literal("remove").then(argument("party", StringArgumentType.greedyString()).executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            WorldRegistry w = WorldRegistry.get(server);
            String raw = StringArgumentType.getString(ctx, "party").trim();
            String partyQuery = raw;
            String reason = "Administrative moderation";
            var target = resolveSinglePartyAdmin(w, partyQuery);
            if (target == null && raw.contains(" ")) {
                int sp = raw.indexOf(' ');
                partyQuery = raw.substring(0, sp).trim();
                reason = raw.substring(sp + 1).trim();
                target = resolveSinglePartyAdmin(w, partyQuery);
            }
            if (target == null) {
                ctx.getSource().sendFailure(Component.literal("No unique political party matched '" + raw + "'."));
                return 0;
            }
            Nation nat = w.getNationById(target.getKey()).orElse(null);
            if (nat == null) return 0;
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : new UUID(0L, 0L);
            String actorName = ctx.getSource().getTextName();
            var updated = w.politics.removePartyLogo(server, nat, actorId, actorName, true, true,
                    target.getValue().getString("id"), reason);
            dev.zeorez.historicalnations.party.PartyBrandingNetwork.broadcastPartyBrandingUpdate(server, nat.id(), updated);
            ctx.getSource().sendSuccess(() -> Component.translatable("hn.party.admin.removed_named", updated.getString("name")), true);
            return 1;
        })));

        root.then(literal("restore").then(argument("party", StringArgumentType.greedyString()).executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            WorldRegistry w = WorldRegistry.get(server);
            String q = StringArgumentType.getString(ctx, "party").trim();
            var target = resolveSinglePartyAdmin(w, q);
            if (target == null) {
                ctx.getSource().sendFailure(Component.literal("No unique political party matched '" + q + "'."));
                return 0;
            }
            Nation nat = w.getNationById(target.getKey()).orElse(null);
            if (nat == null) return 0;
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : new UUID(0L, 0L);
            String actorName = ctx.getSource().getTextName();
            try {
                var updated = w.politics.adminRestorePartyLogo(server, nat, actorId, actorName, target.getValue().getString("id"));
                dev.zeorez.historicalnations.party.PartyBrandingNetwork.broadcastPartyBrandingUpdate(server, nat.id(), updated);
                ctx.getSource().sendSuccess(() -> Component.translatable("hn.party.admin.restored_named", updated.getString("name")), true);
                return 1;
            } catch (Exception ex) {
                ctx.getSource().sendFailure(Component.literal(ex.getMessage() == null ? "Restore failed." : ex.getMessage()));
                return 0;
            }
        })));

        root.then(literal("purge").executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            WorldRegistry w = WorldRegistry.get(server);
            var res = dev.zeorez.historicalnations.party.PartyLogoStorage.garbageCollectUnreferenced(server, w);
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : new UUID(0L, 0L);
            dev.zeorez.historicalnations.party.PartyLogoStorage.recordAudit(server, "ADMIN_PURGE", actorId,
                    ctx.getSource().getTextName(), null, "", "", "", "", (int) res.freedBytes(),
                    "Purged " + res.deletedFiles() + " unreferenced logo files");
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "Purged " + res.deletedFiles() + " unreferenced party logo file(s) (" + (res.freedBytes() / 1024) + " KB freed)."), true);
            return 1;
        }));

        root.then(literal("audit").executes(ctx -> {
            var lines = dev.zeorez.historicalnations.party.PartyLogoStorage.readRecentAuditLines(ctx.getSource().getServer(), 10);
            if (lines.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal("No party logo audit entries recorded yet."), false);
            } else {
                for (String ln : lines) {
                    ctx.getSource().sendSuccess(() -> Component.literal(ln), false);
                }
            }
            return 1;
        }));

        return root;
    }

    private static java.util.Map.Entry<UUID, net.minecraft.nbt.CompoundTag> resolveSinglePartyAdmin(WorldRegistry w, String query) {
        var list = w.politics.findPartiesMatching(query);
        return list.size() == 1 ? list.get(0) : null;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildIdeologyAdminBranch() {
        var root = literal("ideology").requires(s -> s.hasPermission(3));

        root.executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            return dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                    sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.ADMIN, null) ? 1 : 0;
        });

        root.then(literal("reload").executes(ctx -> {
            MinecraftServer server = ctx.getSource().getServer();
            var rep = dev.zeorez.historicalnations.ideology.IdeologyRegistry.reload(server);
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
            WorldRegistry.get(server).politics.recordAdminPoliticalAudit(actorId, "CLI_RELOAD_JSON",
                    "loaded=" + rep.loadedCount() + " custom=" + rep.customCount() + " errors=" + rep.errors().size());
            ctx.getSource().sendSuccess(() -> Component.translatable(
                    "hn.ideology.admin.reloaded", rep.loadedCount(), rep.errors().size()), true);
            for (String err : rep.errors()) {
                ctx.getSource().sendFailure(Component.literal(err));
            }
            return 1;
        }));

        root.then(literal("export").executes(ctx -> {
            try {
                int written = dev.zeorez.historicalnations.ideology.IdeologyRegistry.exportDefaultTemplates(ctx.getSource().getServer());
                ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.exported", written), true);
                return 1;
            } catch (Exception ex) {
                ctx.getSource().sendFailure(Component.literal("Export failed: " + ex.getMessage()));
                return 0;
            }
        }));

        root.then(literal("enable").then(argument("ideology", StringArgumentType.word()).executes(ctx -> {
            String id = StringArgumentType.getString(ctx, "ideology").toUpperCase(java.util.Locale.ROOT);
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
            WorldRegistry.get(ctx.getSource().getServer()).politics.setAdminIdeologyEnabled(id, true, actorId, "CLI");
            ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.updated", id), true);
            return 1;
        })));

        root.then(literal("disable").then(argument("ideology", StringArgumentType.word()).executes(ctx -> {
            String id = StringArgumentType.getString(ctx, "ideology").toUpperCase(java.util.Locale.ROOT);
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
            WorldRegistry.get(ctx.getSource().getServer()).politics.setAdminIdeologyEnabled(id, false, actorId, "CLI");
            ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.updated", id), true);
            return 1;
        })));

        root.then(literal("neutralicons").then(argument("mode", StringArgumentType.word()).executes(ctx -> {
            String mode = StringArgumentType.getString(ctx, "mode").toUpperCase(java.util.Locale.ROOT);
            Boolean val = "DEFAULT".equals(mode) ? null : Boolean.parseBoolean(mode);
            UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
            WorldRegistry.get(ctx.getSource().getServer()).politics.setAdminNeutralIconsOverride(val, actorId, "CLI");
            ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.updated", "neutralIcons=" + mode), true);
            return 1;
        })));

        root.then(literal("modifier")
                .then(argument("ideology", StringArgumentType.word())
                .then(argument("modifierKey", StringArgumentType.word())
                .then(argument("value", StringArgumentType.word()).executes(ctx -> {
                    String ideo = StringArgumentType.getString(ctx, "ideology").toUpperCase(java.util.Locale.ROOT);
                    var mt = dev.zeorez.historicalnations.ideology.ModifierType.parse(StringArgumentType.getString(ctx, "modifierKey"));
                    if (mt == null) {
                        ctx.getSource().sendFailure(Component.literal("Unknown modifier key."));
                        return 0;
                    }
                    String rawVal = StringArgumentType.getString(ctx, "value");
                    Double parsed = "RESET".equalsIgnoreCase(rawVal) ? null : Double.parseDouble(rawVal);
                    UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
                    WorldRegistry.get(ctx.getSource().getServer()).politics.setAdminModifierOverride(ideo, mt, parsed, actorId, "CLI");
                    ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.updated", ideo + "." + mt.jsonKey), true);
                    return 1;
                })))));

        root.then(literal("election")
                .then(argument("ideology", StringArgumentType.word())
                .then(argument("government", StringArgumentType.word())
                .then(argument("mode", StringArgumentType.word()).executes(ctx -> {
                    String ideo = StringArgumentType.getString(ctx, "ideology").toUpperCase(java.util.Locale.ROOT);
                    var gov = dev.zeorez.historicalnations.core.Politics.Government.valueOf(
                            StringArgumentType.getString(ctx, "government").toUpperCase(java.util.Locale.ROOT));
                    String raw = StringArgumentType.getString(ctx, "mode").toUpperCase(java.util.Locale.ROOT);
                    var mode = "DEFAULT".equals(raw) ? null : dev.zeorez.historicalnations.ideology.IdeologyModels.ElectionPolicyMode.valueOf(raw);
                    UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
                    WorldRegistry.get(ctx.getSource().getServer()).politics.setAdminElectionPolicyOverride(ideo, gov, mode, actorId, "CLI");
                    ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.updated", ideo + "/" + gov.name()), true);
                    return 1;
                })))));

        root.then(literal("compat")
                .then(argument("ideology", StringArgumentType.word())
                .then(argument("government", StringArgumentType.word())
                .then(argument("allow", StringArgumentType.word()).executes(ctx -> {
                    String ideo = StringArgumentType.getString(ctx, "ideology").toUpperCase(java.util.Locale.ROOT);
                    var gov = dev.zeorez.historicalnations.core.Politics.Government.valueOf(
                            StringArgumentType.getString(ctx, "government").toUpperCase(java.util.Locale.ROOT));
                    String raw = StringArgumentType.getString(ctx, "allow").toUpperCase(java.util.Locale.ROOT);
                    Boolean allow = "DEFAULT".equals(raw) ? null : Boolean.parseBoolean(raw);
                    UUID actorId = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
                    WorldRegistry.get(ctx.getSource().getServer()).politics.setAdminGovCompatibilityOverride(ideo, gov, allow, actorId, "CLI");
                    ctx.getSource().sendSuccess(() -> Component.translatable("hn.ideology.admin.updated", ideo + "/" + gov.name()), true);
                    return 1;
                })))));

        root.then(literal("audit").executes(ctx -> {
            var log = WorldRegistry.get(ctx.getSource().getServer()).politics.adminPoliticalAuditLog();
            if (log.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal("No ideology admin audit entries recorded."), false);
            } else {
                int start = Math.max(0, log.size() - 12);
                for (int i = start; i < log.size(); i++) {
                    var row = log.get(i);
                    String line = "[" + row.getString("Action") + "] " + row.getString("Detail");
                    ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                }
            }
            return 1;
        }));

        return root;
    }
}
