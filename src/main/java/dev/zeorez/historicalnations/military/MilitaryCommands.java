package dev.zeorez.historicalnations.military;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Two public entry points; everything else is GUI-first. Administrative tools live under /hnc admin military. */
public final class MilitaryCommands {
    private MilitaryCommands() {}

    public static void init() {
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.SERVER,
                MilitaryConfig.SPEC, "historical_nations-military.toml");
        MilitaryNetwork.register();
        MilitaryService.register();
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(literal("military").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!HncRecruitsNationBridge.active()) { c.getSource().sendFailure(Component.translatable("hn.military.error.unavailable")); return 0; }
            if (MilitaryService.nationOf(p) == null) { c.getSource().sendFailure(Component.translatable("hn.military.error.no_nation")); return 0; }
            if (!MilitaryNetwork.open(p, MilitaryNetwork.Tab.OVERVIEW, null)) { c.getSource().sendFailure(Component.translatable("hn.military.error.client")); return 0; }
            return 1;
        }));
        d.register(literal("manpower").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            var nation = MilitaryService.nationOf(p);
            if (nation == null) { c.getSource().sendFailure(Component.translatable("hn.military.error.no_nation")); return 0; }
            var s = Manpower.of(p.server, nation.id());
            c.getSource().sendSuccess(() -> Component.translatable("hn.military.manpower_summary", nation.name(),
                    s.available(), s.adults(), Component.translatable(s.law().key()), s.percent(), s.quota(), s.soldiers(), s.reserved(), s.casualties())
                    .withStyle(st -> st.withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/military"))), false);
            return 1;
        }));
        var admin = literal("military")
                .then(literal("status").executes(c -> {
                    var server = c.getSource().getServer();
                    var data = MilitaryData.get(server);
                    long active = data.all().stream().filter(s -> s.status == MilitaryData.Status.ACTIVE).count();
                    c.getSource().sendSuccess(() -> Component.translatable("hn.military.admin.status", NativeRecruits.present(),
                            HncRecruitsNationBridge.lockdown(), HncRecruitsNationBridge.diplomacy(), active, data.all().size(),
                            String.join(", ", NativeRecruits.militaryKeys())), false);
                    return 1;
                }))
                .then(literal("migration").then(literal("preview").executes(c -> {
                    var rows = HncRecruitsNationBridge.migrationPreview(c.getSource().getServer());
                    if (rows.isEmpty()) c.getSource().sendSuccess(() -> Component.translatable("hn.military.admin.no_legacy"), false);
                    for (var r : rows) c.getSource().sendSuccess(() -> Component.translatable(r.conflict().isEmpty()
                            ? "hn.military.admin.legacy_ok" : "hn.military.admin.legacy_conflict", r.faction(), r.display(), r.members(),
                            r.conflict().isEmpty() ? r.nationName() : Component.translatable("hn.military.admin.conflict." + r.conflict())), false);
                    return rows.size();
                })).then(literal("apply").requires(s -> s.hasPermission(3)).executes(c -> {
                    try {
                        int mapped = HncRecruitsNationBridge.applyMigration(c.getSource().getServer(),
                                c.getSource().getEntity() == null ? null : c.getSource().getEntity().getUUID());
                        c.getSource().sendSuccess(() -> Component.translatable("hn.military.admin.migrated", mapped), true);
                        return mapped;
                    } catch (java.io.IOException ex) {
                        c.getSource().sendFailure(Component.translatable("hn.military.admin.backup_failed", ex.getMessage()));
                        return 0;
                    }
                })))
                .then(literal("audit").executes(c -> {
                    var log = MilitaryData.get(c.getSource().getServer()).audit();
                    int from = Math.max(0, log.size() - 12);
                    for (var a : log.subList(from, log.size())) c.getSource().sendSuccess(() -> Component.literal(
                            java.time.Instant.ofEpochMilli(a.at()) + " " + a.kind() + " " + (a.actor() == null ? "-" : a.actor()) + " " + a.detail()), false);
                    return log.size();
                }))
                .then(literal("setlaw").requires(s -> s.hasPermission(3)).then(argument("nation", StringArgumentType.string())
                        .then(argument("law", StringArgumentType.word()).executes(c -> {
                            var world = WorldRegistry.get(c.getSource().getServer());
                            var n = world.nations().stream().filter(x -> x.name().equalsIgnoreCase(StringArgumentType.getString(c, "nation"))).findFirst().orElse(null);
                            var law = ServiceLaw.parse(StringArgumentType.getString(c, "law"));
                            if (n == null || law == null) { c.getSource().sendFailure(Component.translatable("hn.military.error.unknown_law")); return 0; }
                            MilitaryService.applyLaw(world, n.id(), law, c.getSource().getEntity() == null ? null : c.getSource().getEntity().getUUID());
                            MilitaryData.get(c.getSource().getServer()).audit("ADMIN_SET_LAW", null, n.name() + " " + law);
                            c.getSource().sendSuccess(() -> Component.translatable("hn.military.done.law_enacted", Component.translatable(law.key())), true);
                            return 1;
                        }))));
        d.register(literal("hnc").then(literal("admin").requires(s -> s.hasPermission(2)).then(admin)));
    }
}
