package dev.zeorez.historicalnations.parliament;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.context.CommandContext;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * Registers /parliament, /bill, /law, /government, /constitution, /referendum, and /hnc admin politics.
 * Uses StringArgumentType.word() + profileCache resolution so offline players & test FakePlayers work reliably.
 */
public final class ParliamentCommands {
    private ParliamentCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        registerParliament(d);
        registerBill(d);
        registerLaw(d);
        registerGovernment(d);
        registerConstitution(d);
        registerReferendum(d);
        registerAdminPolitics(d);
    }

    private static int run(CommandContext<CommandSourceStack> ctx, ThrowingAction action) {
        try {
            action.run();
            return 1;
        } catch (Exception ex) {
            String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            ctx.getSource().sendFailure(Component.literal(msg));
            return 0;
        }
    }

    @FunctionalInterface
    private interface ThrowingAction { void run() throws Exception; }

    public static UUID resolvePlayerUuid(MinecraftServer server, String nameOrUuid) {
        if (nameOrUuid == null || nameOrUuid.isBlank()) throw new IllegalArgumentException("Player name required.");
        try { return UUID.fromString(nameOrUuid); } catch (IllegalArgumentException ignored) {}
        ServerPlayer online = server.getPlayerList().getPlayerByName(nameOrUuid);
        if (online != null) return online.getUUID();
        if (server.getProfileCache() != null) {
            var opt = server.getProfileCache().get(nameOrUuid);
            if (opt.isPresent() && opt.get().getId() != null) return opt.get().getId();
        }
        throw new IllegalArgumentException("Unknown player: " + nameOrUuid);
    }

    private static Nation resolveNation(WorldRegistry w, String name) {
        return w.nations().stream()
                .filter(n -> n.name().equalsIgnoreCase(name.strip()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown nation: " + name));
    }

    private static String resolvePartyIdByNameOrId(WorldRegistry w, UUID nationId, String query) {
        var parties = w.politics.officeTag(nationId).getCompound("parties");
        if (parties.contains(query)) return query;
        for (String key : parties.getAllKeys()) {
            var p = parties.getCompound(key);
            if (p.getString("name").equalsIgnoreCase(query) || p.getString("abbreviation").equalsIgnoreCase(query)) {
                return key;
            }
        }
        throw new IllegalArgumentException("Unknown party: " + query);
    }

    private static void registerParliament(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("parliament")
                .executes(ctx -> run(ctx, () -> {
                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                    WorldRegistry w = WorldRegistry.get(sp.server);
                    Nation n = w.country(sp.getUUID());
                    ParliamentNetwork.sendSnapshot(sp, n.id(), 0, null, "");
                }))
                .then(Commands.literal("info")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            printParliamentInfo(ctx.getSource(), w, w.country(sp.getUUID()));
                        }))
                        .then(Commands.argument("nation", StringArgumentType.greedyString())
                                .executes(ctx -> run(ctx, () -> {
                                    WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                    printParliamentInfo(ctx.getSource(), w, resolveNation(w, StringArgumentType.getString(ctx, "nation")));
                                }))))
                .then(Commands.literal("establish")
                        .then(Commands.argument("government", StringArgumentType.word())
                                .then(Commands.argument("seats", IntegerArgumentType.integer(3, 100))
                                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                                .executes(ctx -> run(ctx, () -> {
                                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                                    Nation n = w.country(sp.getUUID());
                                                    Politics.Government g = Politics.Government.valueOf(StringArgumentType.getString(ctx, "government").toUpperCase(Locale.ROOT));
                                                    int seats = IntegerArgumentType.getInteger(ctx, "seats");
                                                    String name = StringArgumentType.getString(ctx, "name");
                                                    Parliament p = ParliamentService.establishParliament(w, n, sp.getUUID(), name, g, seats);
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Established " + p.name + " (" + g.name() + ", " + seats + " seats)."), false);
                                                }))))))
                .then(Commands.literal("rename")
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    ParliamentService.renameParliament(w, w.country(sp.getUUID()), sp.getUUID(), StringArgumentType.getString(ctx, "name"));
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliament renamed."), false);
                                }))))
                .then(Commands.literal("setlocation")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            ParliamentService.setParliamentLocation(sp, "");
                            ctx.getSource().sendSuccess(() -> Component.literal("Parliament chamber location set."), false);
                        }))
                        .then(Commands.argument("label", StringArgumentType.greedyString())
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    ParliamentService.setParliamentLocation(sp, StringArgumentType.getString(ctx, "label"));
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliament chamber location set."), false);
                                }))))
                .then(Commands.literal("speaker")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    UUID target = resolvePlayerUuid(sp.server, StringArgumentType.getString(ctx, "player"));
                                    ParliamentService.setSpeaker(w, w.country(sp.getUUID()), sp.getUUID(), target);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Speaker of Parliament updated."), false);
                                }))))
                .then(Commands.literal("council")
                        .then(Commands.literal("appoint")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            String targetName = StringArgumentType.getString(ctx, "player");
                                            UUID target = resolvePlayerUuid(sp.server, targetName);
                                            ParliamentService.appointCouncilSeat(w, w.country(sp.getUUID()), sp.getUUID(), target, targetName);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Appointed " + targetName + " to advisory council."), false);
                                        })))))
                .then(Commands.literal("session")
                        .then(Commands.literal("open")
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    ParliamentService.openSession(w, w.country(sp.getUUID()), sp.getUUID(), "");
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliamentary session opened."), false);
                                }))
                                .then(Commands.argument("agenda", StringArgumentType.greedyString())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            ParliamentService.openSession(w, w.country(sp.getUUID()), sp.getUUID(), StringArgumentType.getString(ctx, "agenda"));
                                            ctx.getSource().sendSuccess(() -> Component.literal("Parliamentary session opened."), false);
                                        }))))
                        .then(Commands.literal("close")
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    ParliamentService.closeSession(w, w.country(sp.getUUID()), sp.getUUID());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliamentary session adjourned."), false);
                                }))))
                .then(Commands.literal("election")
                        .then(Commands.literal("start")
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    if (!GovernmentAuthority.isExecutiveLeader(w, n, sp.getUUID())
                                            && !GovernmentAuthority.isPrimeMinister(w, n.id(), sp.getUUID())
                                            && !GovernmentAuthority.isSpeaker(w, n.id(), sp.getUUID())) {
                                        throw new IllegalArgumentException("Only Leader, Prime Minister, or Speaker may call a parliamentary election.");
                                    }
                                    w.politics.startParliamentaryElection(n, System.currentTimeMillis());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliamentary seat election started (Nominations Open)."), false);
                                })))
                        .then(Commands.literal("nominate")
                                .then(Commands.argument("candidates", StringArgumentType.greedyString())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            Nation n = w.country(sp.getUUID());
                                            String raw = StringArgumentType.getString(ctx, "candidates");
                                            List<UUID> list = new ArrayList<>();
                                            for (String tok : raw.split("[,\\s]+")) {
                                                if (!tok.isBlank()) list.add(resolvePlayerUuid(sp.server, tok.strip()));
                                            }
                                            String warn = w.politics.submitPartyCandidateList(n, sp.getUUID(), list, "", System.currentTimeMillis());
                                            ctx.getSource().sendSuccess(() -> Component.literal("Submitted party list (" + list.size() + " candidates)."
                                                    + (warn == null ? "" : " " + warn)), false);
                                        }))))
                        .then(Commands.literal("independent")
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    w.politics.nominateIndependentParliament(w.country(sp.getUUID()), sp.getUUID(), sp.getGameProfile().getName(), "", System.currentTimeMillis());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Registered as an independent parliamentary candidate."), false);
                                })))
                        .then(Commands.literal("open")
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    if (!GovernmentAuthority.isExecutiveLeader(w, n, sp.getUUID()) && !sp.hasPermissions(3)) {
                                        throw new IllegalArgumentException("Only the Leader or Admin may open parliamentary voting early.");
                                    }
                                    w.politics.openParliamentaryVotingNow(sp.server, n.id(), System.currentTimeMillis());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliamentary election voting is now OPEN at Voting Booths!"), false);
                                })))
                        .then(Commands.literal("close")
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    if (!GovernmentAuthority.isExecutiveLeader(w, n, sp.getUUID()) && !sp.hasPermissions(3)) {
                                        throw new IllegalArgumentException("Only the Leader or Admin may close parliamentary voting early.");
                                    }
                                    var res = w.politics.closeParliamentaryElectionNow(sp.server, n.id(), System.currentTimeMillis());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Parliamentary election closed. Total votes: " + res.breakdown().totalVotes), false);
                                }))))
        );
    }

    private static void printParliamentInfo(CommandSourceStack src, WorldRegistry w, Nation n) {
        Parliament p = ParliamentService.requireParliament(w, n.id());
        src.sendSuccess(() -> Component.literal("=== " + p.name + " (" + n.name() + ") ==="), false);
        src.sendSuccess(() -> Component.literal("Term #" + p.termId + " | Seats: " + p.filledSeatCount() + "/" + p.totalSeats
                + " | Gov: " + (p.constitution != null ? p.constitution.rules.governmentType : "N/A")
                + " | Cabinet: " + p.cabinet.status), false);
        src.sendSuccess(() -> Component.literal("Active Laws: " + p.laws.stream().filter(l -> !l.repealed).count()
                + " | Bills: " + p.bills.size() + " | Citizenship: " + p.citizenshipPolicy), false);
    }

    private static void registerBill(CommandDispatcher<CommandSourceStack> d) {
        var submit = Commands.literal("submit")
                .then(Commands.literal("tax")
                        .then(Commands.argument("bps", IntegerArgumentType.integer(0, 5000))
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.TAXATION, false, e -> {
                                            e.kind = EffectKind.SET_IMPORT_TAX;
                                            e.intValue = IntegerArgumentType.getInteger(ctx, "bps");
                                        })))))
                .then(Commands.literal("secret_tax")
                        .then(Commands.argument("bps", IntegerArgumentType.integer(0, 5000))
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.TAXATION, true, e -> {
                                            e.kind = EffectKind.SET_IMPORT_TAX;
                                            e.intValue = IntegerArgumentType.getInteger(ctx, "bps");
                                        })))))
                .then(Commands.literal("embargo")
                        .then(Commands.argument("nation", StringArgumentType.word())
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.TRADE_POLICY, false, e -> {
                                            WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                            Nation target = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                            e.kind = EffectKind.ADD_EMBARGO;
                                            e.targetId = target.id();
                                            e.stringValue = target.name();
                                        })))))
                .then(Commands.literal("lift_embargo")
                        .then(Commands.argument("nation", StringArgumentType.word())
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.TRADE_POLICY, false, e -> {
                                            WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                            Nation target = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                            e.kind = EffectKind.REMOVE_EMBARGO;
                                            e.targetId = target.id();
                                            e.stringValue = target.name();
                                        })))))
                .then(Commands.literal("budget")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .then(Commands.argument("currency", StringArgumentType.word())
                                        .then(Commands.argument("ministry", StringArgumentType.word())
                                                .then(Commands.argument("category", StringArgumentType.word())
                                                        .then(Commands.argument("title", StringArgumentType.greedyString())
                                                                .executes(ctx -> submitBillCmd(ctx, BillType.PUBLIC_BUDGET, false, e -> {
                                                                    e.kind = EffectKind.AUTHORIZE_PUBLIC_EXPENDITURE;
                                                                    e.longValue = LongArgumentType.getLong(ctx, "amount");
                                                                    e.currency = StringArgumentType.getString(ctx, "currency");
                                                                    e.ruleKey = StringArgumentType.getString(ctx, "ministry").toUpperCase(Locale.ROOT);
                                                                    e.stringValue = StringArgumentType.getString(ctx, "category");
                                                                }))))))))
                .then(Commands.literal("subsidy")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .then(Commands.argument("currency", StringArgumentType.word())
                                        .then(Commands.argument("recipient", StringArgumentType.word())
                                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                                        .executes(ctx -> submitBillCmd(ctx, BillType.INDUSTRIAL_DEVELOPMENT, false, e -> {
                                                            e.kind = EffectKind.INDUSTRIAL_SUBSIDY;
                                                            e.longValue = LongArgumentType.getLong(ctx, "amount");
                                                            e.currency = StringArgumentType.getString(ctx, "currency");
                                                            String rec = StringArgumentType.getString(ctx, "recipient");
                                                            if (!"STATE".equalsIgnoreCase(rec)) {
                                                                e.targetId = resolvePlayerUuid(ctx.getSource().getServer(), rec);
                                                            }
                                                            e.stringValue = rec;
                                                        })))))))
                .then(Commands.literal("citizenship")
                        .then(Commands.argument("policy", StringArgumentType.word())
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.IMMIGRATION_CITIZENSHIP, false, e -> {
                                            e.kind = EffectKind.SET_CITIZENSHIP_POLICY;
                                            e.stringValue = StringArgumentType.getString(ctx, "policy").toUpperCase(Locale.ROOT);
                                        })))))
                .then(Commands.literal("spawn_price")
                        .then(Commands.argument("amount", LongArgumentType.longArg(0))
                                .then(Commands.argument("currency", StringArgumentType.word())
                                        .then(Commands.argument("title", StringArgumentType.greedyString())
                                                .executes(ctx -> submitBillCmd(ctx, BillType.FOREIGN_TRAVEL, false, e -> {
                                                    e.kind = EffectKind.SET_NATION_SPAWN_PRICE;
                                                    e.longValue = LongArgumentType.getLong(ctx, "amount");
                                                    e.currency = StringArgumentType.getString(ctx, "currency");
                                                }))))))
                .then(Commands.literal("spawn_access")
                        .then(Commands.argument("open", BoolArgumentType.bool())
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.FOREIGN_TRAVEL, false, e -> {
                                            e.kind = EffectKind.SET_NATION_SPAWN_ACCESS;
                                            e.boolValue = BoolArgumentType.getBool(ctx, "open");
                                        })))))
                .then(Commands.literal("electoral")
                        .then(Commands.argument("ruleKey", StringArgumentType.word())
                                .then(Commands.argument("ruleValue", StringArgumentType.word())
                                        .then(Commands.argument("title", StringArgumentType.greedyString())
                                                .executes(ctx -> submitBillCmd(ctx, BillType.ELECTORAL_REFORM, false, e -> {
                                                    e.kind = EffectKind.UPDATE_ELECTION_RULES;
                                                    e.ruleKey = StringArgumentType.getString(ctx, "ruleKey");
                                                    e.ruleValue = StringArgumentType.getString(ctx, "ruleValue");
                                                }))))))
                .then(Commands.literal("war_auth")
                        .then(Commands.argument("nation", StringArgumentType.word())
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> submitBillCmd(ctx, BillType.DIPLOMATIC_RESOLUTION, false, e -> {
                                            WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                            Nation target = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                            e.kind = EffectKind.APPROVE_WAR_DECLARATION;
                                            e.targetId = target.id();
                                            e.stringValue = target.name();
                                        })))))
                .then(Commands.literal("roleplay")
                        .then(Commands.argument("title", StringArgumentType.greedyString())
                                .executes(ctx -> submitBillCmd(ctx, BillType.DECLARATIVE_ROLEPLAY, false, e -> {
                                    e.kind = EffectKind.NONE_ROLEPLAY;
                                }))));

        d.register(Commands.literal("bill")
                .then(submit)
                .then(Commands.literal("list")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            Parliament p = ParliamentService.requireParliament(w, w.country(sp.getUUID()).id());
                            ctx.getSource().sendSuccess(() -> Component.literal("Bills (" + p.bills.size() + "):"), false);
                            for (LegislativeBill b : p.bills) {
                                ctx.getSource().sendSuccess(() -> Component.literal("  #" + b.billNumber + " [" + b.status + "] " + b.title + " — " + b.effect.describe()), false);
                            }
                        })))
                .then(Commands.literal("open")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                    LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                    if (b == null) throw new IllegalArgumentException("Bill not found.");
                                    ParliamentService.openBillVoting(w, n, sp.getUUID(), b.id, null);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Voting opened on Bill #" + b.billNumber + "."), false);
                                }))))
                .then(Commands.literal("vote")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                .then(Commands.argument("choice", StringArgumentType.word())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            Nation n = w.country(sp.getUUID());
                                            Parliament p = ParliamentService.requireParliament(w, n.id());
                                            LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                            if (b == null) throw new IllegalArgumentException("Bill not found.");
                                            VoteChoice ch = VoteChoice.valueOf(StringArgumentType.getString(ctx, "choice").toUpperCase(Locale.ROOT));
                                            ParliamentService.castBillVote(sp, b.id, ch);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Recorded vote " + ch + " on Bill #" + b.billNumber + "."), false);
                                        })))))
                .then(Commands.literal("ballot")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                    LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                    if (b == null) throw new IllegalArgumentException("Bill not found.");
                                    ParliamentNetwork.sendSnapshot(sp, n.id(), 4, b.id, "");
                                }))))
                .then(Commands.literal("sign")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                    LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                    if (b == null) throw new IllegalArgumentException("Bill not found.");
                                    ParliamentService.signBill(w, n, sp.getUUID(), b.id);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Bill #" + b.billNumber + " signed (" + b.status + ")."), false);
                                }))))
                .then(Commands.literal("veto")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            Nation n = w.country(sp.getUUID());
                                            Parliament p = ParliamentService.requireParliament(w, n.id());
                                            LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                            if (b == null) throw new IllegalArgumentException("Bill not found.");
                                            ParliamentService.vetoBill(w, n, sp.getUUID(), b.id, StringArgumentType.getString(ctx, "reason"));
                                            ctx.getSource().sendSuccess(() -> Component.literal("Bill #" + b.billNumber + " VETOED."), false);
                                        })))))
                .then(Commands.literal("override")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Nation n = w.country(sp.getUUID());
                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                    LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                    if (b == null) throw new IllegalArgumentException("Bill not found.");
                                    ParliamentService.openVetoOverride(w, n, sp.getUUID(), b.id);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Veto override vote opened on Bill #" + b.billNumber + "."), false);
                                }))))
        );
    }

    private static int submitBillCmd(CommandContext<CommandSourceStack> ctx, BillType type, boolean secret, java.util.function.Consumer<LawEffect> populator) {
        return run(ctx, () -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            WorldRegistry w = WorldRegistry.get(sp.server);
            Nation n = w.country(sp.getUUID());
            String title = StringArgumentType.getString(ctx, "title");
            LawEffect ef = new LawEffect();
            populator.accept(ef);
            LegislativeBill b = ParliamentService.submitBill(w, n, sp.getUUID(), title, ef.describe(), title, type, ef, secret);
            ctx.getSource().sendSuccess(() -> Component.literal("Submitted Bill #" + b.billNumber + ": " + b.title + " (" + ef.describe() + ")"), false);
        });
    }

    private static void registerLaw(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("law")
                .then(Commands.literal("list")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            Parliament p = ParliamentService.requireParliament(w, w.country(sp.getUUID()).id());
                            ctx.getSource().sendSuccess(() -> Component.literal("Enacted Laws (" + p.laws.size() + "):"), false);
                            for (EnactedLaw l : p.laws) {
                                ctx.getSource().sendSuccess(() -> Component.literal("  #" + l.lawNumber + (l.repealed ? " [REPEALED] " : " [ACTIVE] ") + l.title + " — " + l.effect.describe()), false);
                            }
                        })))
                .then(Commands.literal("repeal")
                        .then(Commands.argument("lawNumber", IntegerArgumentType.integer(1))
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            Nation n = w.country(sp.getUUID());
                                            Parliament p = ParliamentService.requireParliament(w, n.id());
                                            int num = IntegerArgumentType.getInteger(ctx, "lawNumber");
                                            EnactedLaw target = p.findLawByNumber(num);
                                            if (target == null || target.repealed) throw new IllegalArgumentException("Active law #" + num + " not found.");
                                            LawEffect ef = new LawEffect();
                                            ef.kind = EffectKind.REPEAL_LAW;
                                            ef.intValue = num;
                                            ef.targetId = target.id;
                                            ef.stringValue = target.title;
                                            String title = StringArgumentType.getString(ctx, "title");
                                            LegislativeBill b = ParliamentService.submitBill(w, n, sp.getUUID(), title, ef.describe(), title, target.type, ef, false);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Submitted Repeal Bill #" + b.billNumber + " for Law #" + num + "."), false);
                                        })))))
        );
    }

    private static void registerGovernment(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("government")
                .then(Commands.literal("info")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            Nation n = w.country(sp.getUUID());
                            Parliament p = ParliamentService.requireParliament(w, n.id());
                            ctx.getSource().sendSuccess(() -> Component.literal("Cabinet: " + p.cabinet.status
                                    + " | PM: " + ParliamentService.resolvePlayerName(sp.server, p.cabinet.primeMinisterId)
                                    + " | Coalition parties: " + p.cabinet.coalitionPartyIds.size()), false);
                        })))
                .then(Commands.literal("form")
                        .then(Commands.argument("primeMinister", StringArgumentType.word())
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    UUID pm = resolvePlayerUuid(sp.server, StringArgumentType.getString(ctx, "primeMinister"));
                                    Cabinet c = ParliamentService.formSinglePartyGovernment(sp.server, w, w.country(sp.getUUID()), sp.getUUID(), pm, "");
                                    ctx.getSource().sendSuccess(() -> Component.literal("Government status: " + c.status), false);
                                }))))
                .then(Commands.literal("coalition")
                        .then(Commands.literal("propose")
                                .then(Commands.argument("primeMinister", StringArgumentType.word())
                                        .then(Commands.argument("partnerParty", StringArgumentType.word())
                                                .then(Commands.argument("program", StringArgumentType.greedyString())
                                                        .executes(ctx -> run(ctx, () -> {
                                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                                            Nation n = w.country(sp.getUUID());
                                                            UUID pm = resolvePlayerUuid(sp.server, StringArgumentType.getString(ctx, "primeMinister"));
                                                            String partnerId = resolvePartyIdByNameOrId(w, n.id(), StringArgumentType.getString(ctx, "partnerParty"));
                                                            CoalitionProposal cp = ParliamentService.proposeCoalition(w, n, sp.getUUID(), pm, List.of(partnerId), StringArgumentType.getString(ctx, "program"));
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Coalition proposed (ID: " + cp.id + "). Partner leader must accept."), false);
                                                        }))))))
                        .then(Commands.literal("accept")
                                .then(Commands.argument("proposalId", StringArgumentType.word())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            ParliamentService.respondCoalition(w, w.country(sp.getUUID()), sp.getUUID(), UUID.fromString(StringArgumentType.getString(ctx, "proposalId")), true);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Coalition proposal accepted."), false);
                                        }))))
                        .then(Commands.literal("decline")
                                .then(Commands.argument("proposalId", StringArgumentType.word())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            ParliamentService.respondCoalition(w, w.country(sp.getUUID()), sp.getUUID(), UUID.fromString(StringArgumentType.getString(ctx, "proposalId")), false);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Coalition proposal declined."), false);
                                        })))))
                .then(Commands.literal("confidence")
                        .then(Commands.argument("choice", StringArgumentType.word())
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    VoteChoice ch = VoteChoice.valueOf(StringArgumentType.getString(ctx, "choice").toUpperCase(Locale.ROOT));
                                    ParliamentService.castConfidenceBallot(w, w.country(sp.getUUID()), sp.getUUID(), false, ch);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Confidence vote cast: " + ch), false);
                                }))))
                .then(Commands.literal("noconfidence")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            boolean opened = ParliamentService.sponsorNoConfidence(w, w.country(sp.getUUID()), sp.getUUID());
                            ctx.getSource().sendSuccess(() -> Component.literal(opened ? "No-confidence vote opened!" : "Sponsored no-confidence motion."), false);
                        }))
                        .then(Commands.literal("vote")
                                .then(Commands.argument("choice", StringArgumentType.word())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            VoteChoice ch = VoteChoice.valueOf(StringArgumentType.getString(ctx, "choice").toUpperCase(Locale.ROOT));
                                            ParliamentService.castConfidenceBallot(w, w.country(sp.getUUID()), sp.getUUID(), true, ch);
                                            ctx.getSource().sendSuccess(() -> Component.literal("No-confidence vote cast: " + ch), false);
                                        })))))
                .then(Commands.literal("appoint")
                        .then(Commands.argument("ministry", StringArgumentType.word())
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .executes(ctx -> run(ctx, () -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                            Ministry m = Ministry.valueOf(StringArgumentType.getString(ctx, "ministry").toUpperCase(Locale.ROOT));
                                            UUID target = resolvePlayerUuid(sp.server, StringArgumentType.getString(ctx, "player"));
                                            ParliamentService.appointMinister(w, w.country(sp.getUUID()), sp.getUUID(), m, target);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Appointed minister of " + m.name() + "."), false);
                                        })))))
                .then(Commands.literal("dismiss")
                        .then(Commands.argument("ministry", StringArgumentType.word())
                                .executes(ctx -> run(ctx, () -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                    Ministry m = Ministry.valueOf(StringArgumentType.getString(ctx, "ministry").toUpperCase(Locale.ROOT));
                                    ParliamentService.dismissMinister(w, w.country(sp.getUUID()), sp.getUUID(), m);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Dismissed minister of " + m.name() + "."), false);
                                }))))
                .then(Commands.literal("budget")
                        .then(Commands.literal("disburse")
                                .then(Commands.argument("budgetId", StringArgumentType.word())
                                        .then(Commands.argument("player", StringArgumentType.word())
                                                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                                        .executes(ctx -> run(ctx, () -> {
                                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                                            WorldRegistry w = WorldRegistry.get(sp.server);
                                                            UUID bid = UUID.fromString(StringArgumentType.getString(ctx, "budgetId"));
                                                            UUID rec = resolvePlayerUuid(sp.server, StringArgumentType.getString(ctx, "player"));
                                                            long amt = LongArgumentType.getLong(ctx, "amount");
                                                            ParliamentService.disburseBudget(w, w.country(sp.getUUID()), sp.getUUID(), bid, rec, false, amt, "Ministry disbursement");
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Disbursed " + amt + " from authorized budget."), false);
                                                        })))))))
        );
    }

    private static void registerConstitution(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("constitution")
                .then(Commands.literal("info")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            Parliament p = ParliamentService.requireParliament(w, w.country(sp.getUUID()).id());
                            var c = p.constitution;
                            ctx.getSource().sendSuccess(() -> Component.literal(c.title + " (v" + c.version + ") | Gov: "
                                    + c.rules.governmentType + " | Seats: " + c.rules.parliamentSeats
                                    + " | Threshold: " + c.rules.electoralThresholdPercent + "% | War: " + c.rules.warAuthority), false);
                        })))
                .then(Commands.literal("amend")
                        .then(Commands.argument("ruleKey", StringArgumentType.word())
                                .then(Commands.argument("ruleValue", StringArgumentType.word())
                                        .then(Commands.argument("title", StringArgumentType.greedyString())
                                                .executes(ctx -> submitBillCmd(ctx, BillType.CONSTITUTIONAL_AMENDMENT, false, e -> {
                                                    e.kind = EffectKind.AMEND_CONSTITUTION;
                                                    e.ruleKey = StringArgumentType.getString(ctx, "ruleKey");
                                                    e.ruleValue = StringArgumentType.getString(ctx, "ruleValue");
                                                }))))))
        );
    }

    private static void registerReferendum(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("referendum")
                .then(Commands.literal("list")
                        .executes(ctx -> run(ctx, () -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            WorldRegistry w = WorldRegistry.get(sp.server);
                            Parliament p = ParliamentService.requireParliament(w, w.country(sp.getUUID()).id());
                            ctx.getSource().sendSuccess(() -> Component.literal("Referendums (" + p.referendums.size() + "):"), false);
                            for (Referendum r : p.referendums) {
                                ctx.getSource().sendSuccess(() -> Component.literal("  [" + r.status + "] " + r.title + " (EVET=" + r.yesVotes + ", HAYIR=" + r.noVotes + ")"), false);
                            }
                        })))
                .then(Commands.literal("create")
                        .then(Commands.argument("binding", BoolArgumentType.bool())
                                .then(Commands.argument("hours", IntegerArgumentType.integer(1, 720))
                                        .then(Commands.argument("titleAndQuestion", StringArgumentType.greedyString())
                                                .executes(ctx -> run(ctx, () -> {
                                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                                    WorldRegistry w = WorldRegistry.get(sp.server);
                                                    String raw = StringArgumentType.getString(ctx, "titleAndQuestion");
                                                    String[] parts = raw.split("\\|", 2);
                                                    String title = parts[0].strip();
                                                    String q = parts.length > 1 ? parts[1].strip() : title;
                                                    Referendum r = ParliamentService.createReferendum(w, w.country(sp.getUUID()), sp.getUUID(),
                                                            title, q, BoolArgumentType.getBool(ctx, "binding"), null, IntegerArgumentType.getInteger(ctx, "hours"));
                                                    ctx.getSource().sendSuccess(() -> Component.literal("National Referendum opened: " + r.title + ". Citizens must vote at a Voting Booth & Ballot Box."), false);
                                                }))))))
                .then(Commands.literal("vote")
                        .then(Commands.argument("choice", StringArgumentType.word())
                                .executes(ctx -> run(ctx, () -> {
                                    if (PoliticsConfig.REQUIRE_PHYSICAL_BALLOT_FOR_REFERENDUMS.get()) {
                                        throw new IllegalArgumentException("Referendum votes cannot be cast by command. Visit a Voting Booth, stamp your paper ballot, and deposit it in a Ballot Box.");
                                    }
                                    throw new IllegalArgumentException("Use a physical Voting Booth & Ballot Box.");
                                }))))
        );
    }

    private static void registerAdminPolitics(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("hnc")
                .then(Commands.literal("admin")
                        .requires(src -> src.hasPermission(3))
                        .then(Commands.literal("politics")
                                .then(Commands.argument("nation", StringArgumentType.word())
                                        .then(Commands.literal("resolve_bill")
                                                .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                                                .executes(ctx -> run(ctx, () -> {
                                                                    WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                                                    Nation n = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                                                    LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                                                    if (b == null) throw new IllegalArgumentException("Bill not found.");
                                                                    UUID adminId = ctx.getSource().getEntity() != null ? ctx.getSource().getEntity().getUUID() : new UUID(0, 0);
                                                                    ParliamentService.adminForceResolveBill(w, n, adminId, b.id, StringArgumentType.getString(ctx, "reason"));
                                                                    ctx.getSource().sendSuccess(() -> Component.literal("Admin resolved Bill #" + b.billNumber + " -> " + b.status), true);
                                                                })))))
                                        .then(Commands.literal("cancel_bill")
                                                .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                                                .executes(ctx -> run(ctx, () -> {
                                                                    WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                                                    Nation n = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                                                    LegislativeBill b = p.findBillByNumber(IntegerArgumentType.getInteger(ctx, "number"));
                                                                    if (b == null) throw new IllegalArgumentException("Bill not found.");
                                                                    UUID adminId = ctx.getSource().getEntity() != null ? ctx.getSource().getEntity().getUUID() : new UUID(0, 0);
                                                                    ParliamentService.adminCancelBill(w, n, adminId, b.id, StringArgumentType.getString(ctx, "reason"));
                                                                    ctx.getSource().sendSuccess(() -> Component.literal("Admin cancelled Bill #" + b.billNumber), true);
                                                                })))))
                                        .then(Commands.literal("dissolve")
                                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                                        .executes(ctx -> run(ctx, () -> {
                                                            WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                                            Nation n = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                                            UUID adminId = ctx.getSource().getEntity() != null ? ctx.getSource().getEntity().getUUID() : new UUID(0, 0);
                                                            ParliamentService.adminDissolveParliament(w, n, adminId, StringArgumentType.getString(ctx, "reason"));
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Admin dissolved Parliament of " + n.name()), true);
                                                        }))))
                                        .then(Commands.literal("seats")
                                                .then(Commands.argument("count", IntegerArgumentType.integer(3, 100))
                                                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                                                .executes(ctx -> run(ctx, () -> {
                                                                    WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                                                    Nation n = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                                                    UUID adminId = ctx.getSource().getEntity() != null ? ctx.getSource().getEntity().getUUID() : new UUID(0, 0);
                                                                    ParliamentService.adminSetSeatCount(w, n, adminId, IntegerArgumentType.getInteger(ctx, "count"), StringArgumentType.getString(ctx, "reason"));
                                                                    ctx.getSource().sendSuccess(() -> Component.literal("Admin updated seat count."), true);
                                                                })))))
                                        .then(Commands.literal("close_referendum")
                                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                                        .executes(ctx -> run(ctx, () -> {
                                                            WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                                            Nation n = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                                            UUID adminId = ctx.getSource().getEntity() != null ? ctx.getSource().getEntity().getUUID() : new UUID(0, 0);
                                                            ParliamentService.adminCloseReferendum(w, n, adminId, StringArgumentType.getString(ctx, "reason"));
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Admin closed active referendum."), true);
                                                        }))))
                                        .then(Commands.literal("audit")
                                                .executes(ctx -> run(ctx, () -> {
                                                    WorldRegistry w = WorldRegistry.get(ctx.getSource().getServer());
                                                    Nation n = resolveNation(w, StringArgumentType.getString(ctx, "nation"));
                                                    Parliament p = ParliamentService.requireParliament(w, n.id());
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Admin audit entries: " + p.adminAudit.size()), false);
                                                    for (AdminAuditEntry a : p.adminAudit) {
                                                        ctx.getSource().sendSuccess(() -> Component.literal("  [" + a.action + "] " + a.beforeState + " -> " + a.afterState + " (" + a.reason + ")"), false);
                                                    }
                                                })))))));
    }
}
