package dev.zeorez.historicalnations.military;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.population.PopulationMilitary;
import dev.zeorez.historicalnations.population.PopulationMilitary.Kind;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;
import static net.minecraftforge.network.NetworkDirection.*;

/**
 * Military Command protocol. Clients send navigation and intent only; the server re-validates every
 * action and returns the complete page. Requests are rate limited and bounded in size.
 */
public final class MilitaryNetwork {
    private MilitaryNetwork() {}
    public static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "military"), () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

    public enum Tab { OVERVIEW, RECRUITMENT, ARMY, LAWS }
    public enum Op { NONE, RECRUIT, DISCHARGE, COMMAND, APPOINT, REVOKE, PROPOSE_LAW, OPEN_NATIVE }
    public static final int PAGE_SIZE = 7;

    /** size: rows per page the client can display (1..PAGE_SIZE), so small windows never overflow. */
    public record Request(Tab tab, int page, int size, String search, UUID focus, Op op, UUID subject, String value, int serial) {
        public Request {
            if (page < 0 || page > 10_000 || size < 1 || size > PAGE_SIZE || search.length() > 32 || value.length() > 96 || serial < 0
                    || search.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid military request");
        }
        public static Request view(Tab tab, int page, String search, UUID focus) { return new Request(tab, page, PAGE_SIZE, search, focus, Op.NONE, null, "", 0); }
        void write(FriendlyByteBuf b) {
            b.writeEnum(tab); b.writeVarInt(page); b.writeVarInt(size); b.writeUtf(search, 32); b.writeNullable(focus, FriendlyByteBuf::writeUUID);
            b.writeEnum(op); b.writeNullable(subject, FriendlyByteBuf::writeUUID); b.writeUtf(value, 96); b.writeVarInt(serial);
        }
        static Request read(FriendlyByteBuf b) {
            return new Request(b.readEnum(Tab.class), b.readVarInt(), b.readVarInt(), b.readUtf(32), b.readNullable(FriendlyByteBuf::readUUID),
                    b.readEnum(Op.class), b.readNullable(FriendlyByteBuf::readUUID), b.readUtf(96), b.readVarInt());
        }
    }
    public record Page(CompoundTag data, Component feedback, boolean success, boolean open) {
        void write(FriendlyByteBuf b) { b.writeNbt(data); b.writeComponent(feedback); b.writeBoolean(success); b.writeBoolean(open); }
        static Page read(FriendlyByteBuf b) { return new Page(Objects.requireNonNull(b.readNbt()), b.readComponent(), b.readBoolean(), b.readBoolean()); }
    }
    /** Compact HUD state. available &lt; 0 hides the indicator (no nation or HUD disabled). */
    public record Hud(int available, int adults, int quota, int soldiers, int reserved, String law, boolean enabled,
                      boolean toggle, boolean factionsDisabled, boolean originalIcons) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(available + 1); b.writeVarInt(adults); b.writeVarInt(quota); b.writeVarInt(soldiers); b.writeVarInt(reserved);
            b.writeUtf(law, 32); b.writeBoolean(enabled); b.writeBoolean(toggle); b.writeBoolean(factionsDisabled); b.writeBoolean(originalIcons);
        }
        static Hud read(FriendlyByteBuf b) {
            return new Hud(b.readVarInt() - 1, b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readUtf(32),
                    b.readBoolean(), b.readBoolean(), b.readBoolean(), b.readBoolean());
        }
    }

    private static final Map<ServerPlayer, int[]> BUDGET = new WeakHashMap<>();
    private static boolean permit(ServerPlayer p) {
        var b = BUDGET.computeIfAbsent(p, k -> new int[3]);
        int now = p.server.getTickCount();
        if (now - b[0] >= 20) { b[0] = now; b[1] = 0; }
        return ++b[1] <= 10;
    }

    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, PLAY_TO_SERVER).encoder(Request::write).decoder(Request::read)
                .consumerMainThread((r, ctx) -> handle(ctx.get().getSender(), r)).add();
        CHANNEL.messageBuilder(Page.class, 1, PLAY_TO_CLIENT).encoder(Page::write).decoder(Page::read)
                .consumerMainThread((p, ctx) -> net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> dev.zeorez.historicalnations.client.MilitaryScreen.receive(p.data(), p.feedback(), p.success(), p.open()))).add();
        CHANNEL.messageBuilder(Hud.class, 2, PLAY_TO_CLIENT).encoder(Hud::write).decoder(Hud::read)
                .consumerMainThread((h, ctx) -> net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> dev.zeorez.historicalnations.client.ClientMilitaryState.accept(h.available(), h.adults(), h.quota(),
                                h.soldiers(), h.reserved(), h.law(), h.enabled(), h.toggle(), h.factionsDisabled(), h.originalIcons()))).add();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(MilitaryNetwork::tick);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
                    if (e.getEntity() instanceof ServerPlayer p) sendHud(p);
                });
    }

    public static boolean open(ServerPlayer player, Tab tab, UUID focus) {
        if (!CHANNEL.isRemotePresent(player.connection.connection)) return false;
        var data = page(player, Request.view(tab, 0, "", focus));
        CHANNEL.sendTo(new Page(data, Component.empty(), true, true), player.connection.connection, PLAY_TO_CLIENT);
        return true;
    }

    private static void handle(ServerPlayer player, Request r) {
        if (player == null || player.hasDisconnected()) return;
        if (!permit(player)) { player.displayClientMessage(Component.translatable("hn.panel.slow"), true); return; }
        Component feedback = Component.empty();
        boolean success = true;
        if (r.op() != Op.NONE) {
            if (dev.zeorez.historicalnations.property.Justice.refuse(player)) return;
            var b = BUDGET.get(player);
            if (r.serial() <= b[2]) return;      // stale or replayed action
            b[2] = r.serial();
            MilitaryService.Result result = switch (r.op()) {
                case RECRUIT -> MilitaryService.recruit(player, r.subject(), r.value());
                case DISCHARGE -> MilitaryService.discharge(player, r.subject());
                case COMMAND -> MilitaryService.assumeCommand(player, r.subject());
                case APPOINT -> MilitaryService.setCommander(player, r.subject(), true);
                case REVOKE -> MilitaryService.setCommander(player, r.subject(), false);
                case PROPOSE_LAW -> {
                    var parts = r.value().split("\\|", 2);
                    var law = ServiceLaw.parse(parts[0]);
                    yield law == null ? new MilitaryService.Result(false, Component.translatable("hn.military.error.unknown_law"))
                            : MilitaryService.proposeLaw(player, law, parts.length > 1 ? parts[1] : "");
                }
                case OPEN_NATIVE -> openNative(player);
                case NONE -> null;
            };
            if (result != null) { feedback = result.message(); success = result.success(); }
            if (r.op() == Op.OPEN_NATIVE && success) return;
        }
        var data = page(player, r);
        CHANNEL.sendTo(new Page(data, feedback, success, false), player.connection.connection, PLAY_TO_CLIENT);
        if (r.op() != Op.NONE) sendHud(player);
    }

    private static MilitaryService.Result openNative(ServerPlayer player) {
        if (!HncRecruitsNationBridge.active()) return new MilitaryService.Result(false, Component.translatable("hn.military.error.unavailable"));
        try {
            Class.forName("com.talhanation.recruits.CommandEvents").getMethod("openCommandScreen", net.minecraft.world.entity.player.Player.class).invoke(null, player);
            return new MilitaryService.Result(true, Component.empty());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return new MilitaryService.Result(false, Component.translatable("hn.military.error.unavailable"));
        }
    }

    // --------------------------------------------------------------- page assembly

    public static CompoundTag page(ServerPlayer player, Request r) {
        var out = new CompoundTag();
        out.putString("tab", r.tab().name());
        out.putBoolean("available", HncRecruitsNationBridge.active());
        out.putBoolean("originalIcons", MilitaryConfig.ORIGINAL_ASSETS.get() && MilitaryConfig.ORIGINAL_ICONS.get());
        var server = player.server;
        var world = WorldRegistry.get(server);
        var nation = MilitaryService.nationOf(player);
        if (nation == null) { out.putBoolean("noNation", true); return out; }
        boolean command = MilitaryAuthority.canCommand(world, nation, player.getUUID());
        boolean high = MilitaryAuthority.isHighCommand(world, nation, player.getUUID());
        out.putUUID("nation", nation.id());
        out.putString("nationName", nation.name());
        out.putBoolean("command", command);
        out.putBoolean("high", high);
        out.putBoolean("parliament", MilitaryService.parliamentary(server, nation.id()));
        var s = Manpower.of(server, nation.id());
        var stats = new CompoundTag();
        stats.putString("law", s.law().name()); stats.putInt("percent", s.percent()); stats.putInt("humans", s.humans());
        stats.putInt("npcs", s.npcs()); stats.putInt("adults", s.adults()); stats.putInt("children", s.children());
        stats.putInt("civilians", s.civilians()); stats.putInt("employed", s.employed()); stats.putInt("soldiers", s.soldiers());
        stats.putInt("eligible", s.eligible()); stats.putInt("quota", s.quota()); stats.putInt("reserved", s.reserved());
        stats.putInt("remaining", s.remaining()); stats.putInt("manpower", s.available()); stats.putInt("casualties", s.casualties());
        out.put("stats", stats);
        var pending = MilitaryService.pendingBill(server, nation.id());
        if (pending != null) { out.putString("pendingLaw", pending.effect.stringValue); out.putString("pendingStatus", pending.status.name()); out.putInt("pendingBill", pending.billNumber); }
        switch (r.tab()) {
            case RECRUITMENT -> recruitment(player, r, nation, command, out);
            case ARMY -> army(player, r, nation, command, high, out);
            case LAWS -> laws(player, nation, s, out);
            default -> {}
        }
        return out;
    }

    private static void recruitment(ServerPlayer player, Request r, Nation nation, boolean command, CompoundTag out) {
        var server = player.server;
        var world = WorldRegistry.get(server);
        var classes = new ListTag();
        for (var c : MilitaryService.classes(player.serverLevel(), nation.id())) {
            var t = new CompoundTag(); t.putString("key", c.key()); t.putString("name", c.descriptionId()); t.putInt("cost", c.cost()); t.putString("currency", c.currencyId());
            classes.add(t);
        }
        out.put("classes", classes);
        out.putBoolean("treasury", MilitaryConfig.HNC_FUNDING.get());
        out.putInt("wallet", NativeRecruits.present() ? NativeRecruits.currencyCount(player) : 0);
        if (!command) return;   // personnel lists are restricted to authorized officials
        var towns = world.getNationTowns(nation.id());
        var names = new HashMap<UUID, String>();
        towns.forEach(t -> names.put(t.id(), t.name()));
        String q = r.search().toLowerCase(Locale.ROOT);
        var rows = new ArrayList<CompoundTag>();
        CompoundTag focusRow = null;
        for (var c : PopulationMilitary.citizensOf(server, names.keySet())) {
            if (!c.alive() || c.kind() == Kind.SOLDIER) continue;
            if (!q.isEmpty() && !(c.name() + " " + names.getOrDefault(c.town(), "")).toLowerCase(Locale.ROOT).contains(q)) continue;
            var t = new CompoundTag();
            t.putUUID("id", c.id()); t.putString("name", c.name()); t.putString("town", names.getOrDefault(c.town(), "?"));
            t.putString("job", c.kind() == Kind.CHILD ? "child" : c.kind() == Kind.WORKER ? (c.employed() ? c.occupation() : "dismissed_worker") : "civilian");
            String reason = MilitaryService.ineligibility(server, nation.id(), c);
            t.putString("reason", reason == null ? "" : reason);
            if (c.id().equals(r.focus())) focusRow = t;
            rows.add(t);
        }
        // Eligible citizens first, then the rest in registry order.
        rows.sort(Comparator.comparing(t -> t.getString("reason").isEmpty() ? 0 : 1));
        int size = r.size();
        int pages = Math.max(1, (rows.size() + size - 1) / size);
        int page = Math.min(r.page(), pages - 1);
        if (focusRow != null) page = rows.indexOf(focusRow) / size;
        var list = new ListTag();
        list.addAll(rows.subList(page * size, Math.min(rows.size(), (page + 1) * size)));
        out.put("rows", list); out.putInt("page", page); out.putInt("pages", pages); out.putInt("total", rows.size());
        if (r.focus() != null) out.putUUID("focus", r.focus());
    }

    private static void army(ServerPlayer player, Request r, Nation nation, boolean command, boolean high, CompoundTag out) {
        var server = player.server;
        var world = WorldRegistry.get(server);
        var data = MilitaryData.get(server);
        var rows = new ArrayList<CompoundTag>();
        String q = r.search().toLowerCase(Locale.ROOT);
        var groups = new LinkedHashMap<String, Integer>();
        for (var s : data.soldiersOf(nation.id())) {
            if (s.status != MilitaryData.Status.ACTIVE) continue;
            var type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(s.militaryClass));
            String commander = s.commander == null ? "" : name(server, s.commander);
            var live = MilitaryService.find(server, s.entity);
            UUID owner = live == null ? s.commander : NativeRecruits.ownerOf(live);
            groups.merge(commander.isEmpty() ? "-" : commander, 1, Integer::sum);
            if (!command) continue;
            if (!q.isEmpty() && !(s.name + " " + commander).toLowerCase(Locale.ROOT).contains(q)) continue;
            var t = new CompoundTag();
            t.putUUID("id", s.citizen); t.putString("name", s.name); t.putString("class", type == null ? s.militaryClass : type.getDescriptionId());
            t.putString("commander", owner == null ? "" : name(server, owner));
            t.putBoolean("mine", player.getUUID().equals(owner));
            t.putString("status", live == null ? "unloaded" : owner == null ? "no_commander"
                    : !MilitaryAuthority.canCommand(world, nation, owner) ? "suspended" : "active");
            t.putString("home", world.getTownById(s.homeTown).map(x -> x.name()).orElse("?"));
            rows.add(t);
        }
        var g = new ListTag();
        groups.forEach((k, v) -> { var t = new CompoundTag(); t.putString("commander", k); t.putInt("count", v); g.add(t); });
        out.put("groups", g);
        int size = r.size();
        int pages = Math.max(1, (rows.size() + size - 1) / size);
        int page = Math.min(r.page(), pages - 1);
        var list = new ListTag();
        list.addAll(rows.subList(page * size, Math.min(rows.size(), (page + 1) * size)));
        out.put("rows", list); out.putInt("page", page); out.putInt("pages", pages); out.putInt("total", rows.size());
        out.putBoolean("demobilization", MilitaryConfig.DEMOBILIZATION.get());
        if (!high) return;
        var commanders = new ListTag();
        var state = data.existing(nation.id()).orElse(null);
        if (state != null) for (var id : state.commanders) {
            var t = new CompoundTag(); t.putUUID("id", id); t.putString("name", name(server, id)); t.putBoolean("appointed", true); commanders.add(t);
        }
        for (var online : server.getPlayerList().getPlayers()) {
            if (online == player || !world.isPlayerCitizenOfNation(online.getUUID(), nation.id())) continue;
            if (state != null && state.commanders.contains(online.getUUID())) continue;
            if (MilitaryAuthority.isHighCommand(world, nation, online.getUUID())) continue;
            var t = new CompoundTag(); t.putUUID("id", online.getUUID()); t.putString("name", online.getGameProfile().getName()); t.putBoolean("appointed", false);
            commanders.add(t);
            if (commanders.size() >= 24) break;
        }
        out.put("commanders", commanders);
    }

    private static void laws(ServerPlayer player, Nation nation, Manpower.Snapshot s, CompoundTag out) {
        var list = new ListTag();
        for (var law : ServiceLaw.values()) {
            var t = new CompoundTag();
            int pct = MilitaryConfig.percent(law);
            t.putString("id", law.name()); t.putInt("percent", pct);
            t.putInt("quota", (int) Math.floor(s.adults() * (double) pct / 100.0));
            t.putString("state", MilitaryService.lawState(player.server, nation.id(), law).name());
            t.putBoolean("needsWar", law.totalMobilization() && MilitaryConfig.REQUIRE_WAR_FOR_TOTAL.get());
            list.add(t);
        }
        out.put("laws", list);
    }

    private static String name(net.minecraft.server.MinecraftServer server, UUID id) {
        var online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        var cached = server.getProfileCache() == null ? Optional.<com.mojang.authlib.GameProfile>empty() : server.getProfileCache().get(id);
        return cached.map(com.mojang.authlib.GameProfile::getName).orElse(id.toString().substring(0, 8));
    }

    // --------------------------------------------------------------- HUD synchronization

    private static int hudTick;
    private static void tick(net.minecraftforge.event.TickEvent.ServerTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.END || ++hudTick % 100 != 0) return;   // every 5 s, cached per nation
        for (var p : e.getServer().getPlayerList().getPlayers()) sendHud(p);
    }
    public static void sendHud(ServerPlayer p) {
        if (p.hasDisconnected() || !CHANNEL.isRemotePresent(p.connection.connection)) return;
        boolean enabled = MilitaryConfig.HUD_ENABLED.get() && MilitaryConfig.HUD_SHOW_AVAILABLE.get() && HncRecruitsNationBridge.active();
        var nation = MilitaryService.nationOf(p);
        Hud hud;
        if (nation == null || !enabled) {
            hud = new Hud(-1, 0, 0, 0, 0, "", enabled, MilitaryConfig.HUD_PLAYER_TOGGLE.get(), HncRecruitsNationBridge.lockdown(), MilitaryConfig.ORIGINAL_ICONS.get());
        } else {
            var s = Manpower.of(p.server, nation.id());
            hud = new Hud(s.available(), s.adults(), s.quota(), s.soldiers(), s.reserved(), s.law().name(), true,
                    MilitaryConfig.HUD_PLAYER_TOGGLE.get(), HncRecruitsNationBridge.lockdown(), MilitaryConfig.ORIGINAL_ICONS.get());
        }
        CHANNEL.sendTo(hud, p.connection.connection, PLAY_TO_CLIENT);
    }
}
