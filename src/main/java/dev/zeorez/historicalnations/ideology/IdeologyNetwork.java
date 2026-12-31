package dev.zeorez.historicalnations.ideology;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.chronicle.HistoricalCalendar;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.RuleViolation;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.parliament.GovernmentAuthority;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.*;

import static net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT;
import static net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER;

/**
 * Authoritative server-client network protocol for the Ideology Selection Screen,
 * National Political Overview Dashboard, National Policies, and Server Admin Controls.
 *
 * Security:
 * - Clients send intent only; EVERY mutation re-validates permissions, constitutional rules,
 *   election policies, cooldowns, and whitelisted IDs strictly on the server.
 * - Rate-limited per player with monotonic serial replay protection.
 */
public final class IdeologyNetwork {
    private IdeologyNetwork() {}

    public static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "ideology"),
            () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION)
    );

    public enum ScreenMode { OVERVIEW, IDEOLOGY_SELECTOR, POLICIES, AGRICULTURE, HISTORY, ADMIN }

    public enum Op {
        NONE,
        INITIAL_CONFIGURE,
        INITIATE_REFORM,
        CANCEL_REFORM,
        APPROVE_PARTY_CONGRESS,
        SET_POLICY,
        SET_PREFERENCE,
        ADMIN_RELOAD_JSON,
        ADMIN_EXPORT_JSON,
        ADMIN_TOGGLE_IDEOLOGY,
        ADMIN_SET_MODIFIER,
        ADMIN_SET_ELECTION_OVERRIDE,
        ADMIN_SET_COMPAT_OVERRIDE,
        ADMIN_TOGGLE_NEUTRAL_ICONS,
        ADMIN_APPROVE_REFORM,
        ADMIN_AGRI_ADJUST_CAP,
        ADMIN_AGRI_TOGGLE_CLIMATE,
        ADMIN_AGRI_RESET
    }

    public record Request(
            ScreenMode mode,
            Op op,
            UUID targetNation,
            String arg1,
            String arg2,
            String arg3,
            String arg4,
            int serial
    ) {
        public Request {
            if (arg1 == null) arg1 = "";
            if (arg2 == null) arg2 = "";
            if (arg3 == null) arg3 = "";
            if (arg4 == null) arg4 = "";
            if (arg1.length() > 64 || arg2.length() > 64 || arg3.length() > 64 || arg4.length() > 160 || serial < 0) {
                throw new IllegalArgumentException("Invalid ideology request payload");
            }
            if (hasControl(arg1) || hasControl(arg2) || hasControl(arg3) || hasControl(arg4)) {
                throw new IllegalArgumentException("Control characters not permitted");
            }
        }

        private static boolean hasControl(String s) {
            return s.chars().anyMatch(Character::isISOControl);
        }

        public static Request open(ScreenMode mode, UUID nationId) {
            return new Request(mode, Op.NONE, nationId, "", "", "", "", 0);
        }

        void write(FriendlyByteBuf b) {
            b.writeEnum(mode);
            b.writeEnum(op);
            b.writeNullable(targetNation, FriendlyByteBuf::writeUUID);
            b.writeUtf(arg1, 64);
            b.writeUtf(arg2, 64);
            b.writeUtf(arg3, 64);
            b.writeUtf(arg4, 160);
            b.writeVarInt(serial);
        }

        static Request read(FriendlyByteBuf b) {
            return new Request(
                    b.readEnum(ScreenMode.class),
                    b.readEnum(Op.class),
                    b.readNullable(FriendlyByteBuf::readUUID),
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readUtf(160),
                    b.readVarInt()
            );
        }
    }

    public record Snapshot(ScreenMode mode, CompoundTag data, Component feedback, boolean success, boolean open) {
        void write(FriendlyByteBuf b) {
            b.writeEnum(mode);
            b.writeNbt(data);
            b.writeComponent(feedback);
            b.writeBoolean(success);
            b.writeBoolean(open);
        }

        static Snapshot read(FriendlyByteBuf b) {
            return new Snapshot(
                    b.readEnum(ScreenMode.class),
                    Objects.requireNonNull(b.readNbt()),
                    b.readComponent(),
                    b.readBoolean(),
                    b.readBoolean()
            );
        }
    }

    private static final Map<ServerPlayer, int[]> BUDGET = new WeakHashMap<>();

    private static boolean permit(ServerPlayer p) {
        int[] b = BUDGET.computeIfAbsent(p, k -> new int[3]);
        int now = p.server.getTickCount();
        if (now - b[0] >= 20) {
            b[0] = now;
            b[1] = 0;
        }
        return ++b[1] <= 12;
    }

    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, PLAY_TO_SERVER)
                .encoder(Request::write)
                .decoder(Request::read)
                .consumerMainThread((req, ctx) -> handle(ctx.get().getSender(), req))
                .add();
        CHANNEL.messageBuilder(Snapshot.class, 1, PLAY_TO_CLIENT)
                .encoder(Snapshot::write)
                .decoder(Snapshot::read)
                .consumerMainThread((snap, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.zeorez.historicalnations.client.IdeologyClientBridge.receive(
                                snap.mode(), snap.data(), snap.feedback(), snap.success(), snap.open())))
                .add();
    }

    public static void sendToServer(Request req) {
        CHANNEL.sendToServer(req);
    }

    public static boolean openOnClient(ServerPlayer player, ScreenMode mode, UUID targetNationId) {
        if (player == null || player.connection == null || !CHANNEL.isRemotePresent(player.connection.connection)) {
            return false;
        }
        WorldRegistry world = WorldRegistry.get(player.server);
        Nation nation = resolveNation(world, player, targetNationId);
        if (nation == null && mode != ScreenMode.ADMIN) {
            player.sendSystemMessage(Component.translatable("historical_nations.no_nation"));
            return true;
        }
        CompoundTag payload = buildSnapshot(player.server, world, player, nation);
        CHANNEL.sendTo(new Snapshot(mode, payload, Component.empty(), true, true),
                player.connection.connection, PLAY_TO_CLIENT);
        return true;
    }

    private static Nation resolveNation(WorldRegistry world, ServerPlayer player, UUID targetId) {
        if (targetId != null) {
            Nation byId = world.getNationById(targetId).orElse(null);
            if (byId != null) return byId;
        }
        return world.getPlayerNation(player.getUUID()).orElse(null);
    }

    private static void handle(ServerPlayer player, Request req) {
        if (player == null || player.hasDisconnected()) return;
        if (!permit(player)) {
            player.displayClientMessage(Component.translatable("hn.panel.slow"), true);
            return;
        }
        WorldRegistry world = WorldRegistry.get(player.server);
        Nation nation = resolveNation(world, player, req.targetNation());
        Component feedback = Component.empty();
        boolean success = true;
        ScreenMode replyMode = req.mode();

        if (req.op() != Op.NONE) {
            if (dev.zeorez.historicalnations.property.Justice.refuse(player)) return;
            int[] b = BUDGET.get(player);
            if (req.serial() > 0 && req.serial() <= b[2]) return;
            if (req.serial() > 0) b[2] = req.serial();

            try {
                boolean isAdmin = player.hasPermissions(3);
                switch (req.op()) {
                    case INITIAL_CONFIGURE -> {
                        if (nation == null) throw new IllegalArgumentException("You do not belong to a nation.");
                        Politics.Government gov = Politics.Government.valueOf(req.arg2().trim().toUpperCase(Locale.ROOT));
                        ElectionPolicyMode eMode = req.arg3().isBlank() ? null
                                : ElectionPolicyMode.valueOf(req.arg3().trim().toUpperCase(Locale.ROOT));
                        PoliticalReformService.initialConfigure(player.server, world, nation, player.getUUID(), req.arg1(), gov, eMode);
                        feedback = Component.translatable("hn.ideology.msg.configured", req.arg1(), gov.name());
                        replyMode = ScreenMode.OVERVIEW;
                    }
                    case INITIATE_REFORM -> {
                        if (nation == null) throw new IllegalArgumentException("You do not belong to a nation.");
                        Politics.Government gov = req.arg2().isBlank() ? world.politics.government(nation.id())
                                : Politics.Government.valueOf(req.arg2().trim().toUpperCase(Locale.ROOT));
                        ElectionPolicyMode eMode = req.arg3().isBlank() ? null
                                : ElectionPolicyMode.valueOf(req.arg3().trim().toUpperCase(Locale.ROOT));
                        PoliticalReform r = PoliticalReformService.initiateReform(
                                player.server, world, nation, player.getUUID(), false,
                                req.arg1(), gov, eMode, req.arg4());
                        feedback = Component.translatable("hn.ideology.msg.reform_started", r.targetIdeology, r.status.name());
                        replyMode = ScreenMode.OVERVIEW;
                    }
                    case CANCEL_REFORM -> {
                        if (nation == null) throw new IllegalArgumentException("You do not belong to a nation.");
                        PoliticalReformService.cancelReform(world, nation, player.getUUID(), isAdmin);
                        feedback = Component.translatable("hn.ideology.msg.reform_cancelled");
                    }
                    case APPROVE_PARTY_CONGRESS -> {
                        if (nation == null) throw new IllegalArgumentException("You do not belong to a nation.");
                        PoliticalReformService.approvePartyCongressReform(world, nation, player.getUUID());
                        feedback = Component.translatable("hn.ideology.msg.congress_approved");
                    }
                    case SET_POLICY -> {
                        if (nation == null) throw new IllegalArgumentException("You do not belong to a nation.");
                        PolicyDomain dom = PolicyDomain.parse(req.arg1());
                        String res = PoliticalReformService.enactOrProposePolicy(
                                player.server, world, nation, player.getUUID(), false, dom, req.arg2());
                        feedback = res.startsWith("PROPOSED_BILL:")
                                ? Component.translatable("hn.ideology.msg.policy_bill", res.substring("PROPOSED_BILL:".length()))
                                : Component.translatable("hn.ideology.msg.policy_enacted", req.arg2());
                    }
                    case SET_PREFERENCE -> {
                        if (nation == null) throw new IllegalArgumentException("You do not belong to a nation.");
                        PoliticalMetricsEngine.setPlayerPreference(world, nation.id(), player.getUUID(), req.arg1());
                        feedback = Component.translatable("hn.ideology.msg.preference_updated", req.arg1());
                    }
                    case ADMIN_RELOAD_JSON -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        var rep = IdeologyRegistry.reload(player.server);
                        world.politics.recordAdminPoliticalAudit(player.getUUID(), "RELOAD_JSON",
                                "loaded=" + rep.loadedCount() + " custom=" + rep.customCount() + " errors=" + rep.errors().size());
                        feedback = Component.translatable("hn.ideology.admin.reloaded", rep.loadedCount(), rep.errors().size());
                    }
                    case ADMIN_EXPORT_JSON -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        int written = IdeologyRegistry.exportDefaultTemplates(player.server);
                        world.politics.recordAdminPoliticalAudit(player.getUUID(), "EXPORT_TEMPLATES", "written=" + written);
                        feedback = Component.translatable("hn.ideology.admin.exported", written);
                    }
                    case ADMIN_TOGGLE_IDEOLOGY -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        boolean enable = Boolean.parseBoolean(req.arg2());
                        world.politics.setAdminIdeologyEnabled(req.arg1(), enable, player.getUUID(), req.arg4());
                        feedback = Component.translatable("hn.ideology.admin.updated", req.arg1());
                    }
                    case ADMIN_SET_MODIFIER -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        ModifierType mt = ModifierType.parse(req.arg2());
                        if (mt == null) throw new IllegalArgumentException("Unknown modifier: " + req.arg2());
                        Double val = req.arg3().isBlank() || "RESET".equalsIgnoreCase(req.arg3()) ? null : Double.parseDouble(req.arg3());
                        world.politics.setAdminModifierOverride(req.arg1(), mt, val, player.getUUID(), req.arg4());
                        feedback = Component.translatable("hn.ideology.admin.updated", req.arg1() + "." + mt.jsonKey);
                    }
                    case ADMIN_SET_ELECTION_OVERRIDE -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        Politics.Government gov = Politics.Government.valueOf(req.arg2().trim().toUpperCase(Locale.ROOT));
                        ElectionPolicyMode em = req.arg3().isBlank() || "DEFAULT".equalsIgnoreCase(req.arg3())
                                ? null : ElectionPolicyMode.valueOf(req.arg3().trim().toUpperCase(Locale.ROOT));
                        world.politics.setAdminElectionPolicyOverride(req.arg1(), gov, em, player.getUUID(), req.arg4());
                        feedback = Component.translatable("hn.ideology.admin.updated", req.arg1() + "/" + gov.name());
                    }
                    case ADMIN_SET_COMPAT_OVERRIDE -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        Politics.Government gov = Politics.Government.valueOf(req.arg2().trim().toUpperCase(Locale.ROOT));
                        Boolean allow = req.arg3().isBlank() || "DEFAULT".equalsIgnoreCase(req.arg3())
                                ? null : Boolean.parseBoolean(req.arg3());
                        world.politics.setAdminGovCompatibilityOverride(req.arg1(), gov, allow, player.getUUID(), req.arg4());
                        feedback = Component.translatable("hn.ideology.admin.updated", req.arg1() + "/" + gov.name());
                    }
                    case ADMIN_TOGGLE_NEUTRAL_ICONS -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        Boolean val = req.arg1().isBlank() || "DEFAULT".equalsIgnoreCase(req.arg1())
                                ? null : Boolean.parseBoolean(req.arg1());
                        world.politics.setAdminNeutralIconsOverride(val, player.getUUID(), req.arg4());
                        feedback = Component.translatable("hn.ideology.admin.updated", "neutralIcons");
                    }
                    case ADMIN_APPROVE_REFORM -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        if (nation == null) throw new IllegalArgumentException("Select a nation first.");
                        boolean instant = Boolean.parseBoolean(req.arg1());
                        PoliticalReformService.adminApproveReform(player.server, world, nation, player.getUUID(), instant);
                        feedback = Component.translatable("hn.ideology.admin.reform_approved");
                    }
                    case ADMIN_AGRI_ADJUST_CAP -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        var ov = world.agriculture.adminOverrides;
                        double delta = Double.parseDouble(req.arg2());
                        switch (req.arg1().trim().toLowerCase(Locale.ROOT)) {
                            case "crop" -> {
                                double cur = ov.maxCropGrowthCapOverride != null ? ov.maxCropGrowthCapOverride : dev.zeorez.historicalnations.agriculture.AgricultureConfig.maxCropGrowthCap();
                                ov.maxCropGrowthCapOverride = Math.max(0.05, Math.min(1.50, Math.round((cur + delta) * 100.0) / 100.0));
                            }
                            case "yield" -> {
                                double cur = ov.maxHarvestYieldCapOverride != null ? ov.maxHarvestYieldCapOverride : dev.zeorez.historicalnations.agriculture.AgricultureConfig.maxHarvestYieldCap();
                                ov.maxHarvestYieldCapOverride = Math.max(0.05, Math.min(1.50, Math.round((cur + delta) * 100.0) / 100.0));
                            }
                            case "livestock" -> {
                                double cur = ov.maxLivestockCapOverride != null ? ov.maxLivestockCapOverride : dev.zeorez.historicalnations.agriculture.AgricultureConfig.maxLivestockCap();
                                ov.maxLivestockCapOverride = Math.max(0.05, Math.min(1.50, Math.round((cur + delta) * 100.0) / 100.0));
                            }
                            case "total" -> {
                                double cur = ov.maxTotalMultiplierOverride != null ? ov.maxTotalMultiplierOverride : dev.zeorez.historicalnations.agriculture.AgricultureConfig.maxTotalEffectiveMultiplier();
                                ov.maxTotalMultiplierOverride = Math.max(1.0, Math.min(4.0, Math.round((cur + delta) * 100.0) / 100.0));
                            }
                        }
                        ov.recordAudit(player.getUUID(), world.chronicle.calendar().currentEpochSeconds(), "GUI_CAP", req.arg1() + " " + req.arg2());
                        dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.invalidateAll();
                        world.setDirty();
                        feedback = Component.translatable("hn.ideology.admin.updated", "agriculture." + req.arg1());
                    }
                    case ADMIN_AGRI_TOGGLE_CLIMATE -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        var ov = world.agriculture.adminOverrides;
                        boolean cur = ov.climateRestrictionsOverride != null ? ov.climateRestrictionsOverride : dev.zeorez.historicalnations.agriculture.AgricultureConfig.respectHnsClimate();
                        ov.climateRestrictionsOverride = !cur;
                        ov.recordAudit(player.getUUID(), world.chronicle.calendar().currentEpochSeconds(), "GUI_CLIMATE", String.valueOf(!cur));
                        dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.invalidateAll();
                        world.setDirty();
                        feedback = Component.translatable("hn.ideology.admin.updated", "agriculture.climate");
                    }
                    case ADMIN_AGRI_RESET -> {
                        if (!isAdmin) throw new IllegalArgumentException("Administrator permission level 3+ required.");
                        var ov = world.agriculture.adminOverrides;
                        ov.cropMatrixOverrides.clear();
                        ov.maxCropGrowthCapOverride = null;
                        ov.maxHarvestYieldCapOverride = null;
                        ov.maxLivestockCapOverride = null;
                        ov.maxNpcFarmerCapOverride = null;
                        ov.maxMachineryCapOverride = null;
                        ov.maxFuelReductionCapOverride = null;
                        ov.maxTotalMultiplierOverride = null;
                        ov.climateRestrictionsOverride = null;
                        ov.recordAudit(player.getUUID(), world.chronicle.calendar().currentEpochSeconds(), "GUI_RESET", "Reset defaults");
                        dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.invalidateAll();
                        world.setDirty();
                        feedback = Component.translatable("hn.ideology.admin.updated", "agriculture.reset");
                    }
                    case NONE -> {}
                }
            } catch (IllegalArgumentException | RuleViolation ex) {
                success = false;
                feedback = Component.literal(ex.getMessage() == null ? "Action rejected." : ex.getMessage());
            } catch (Exception ex) {
                success = false;
                feedback = Component.literal("Operation failed: " + ex.getMessage());
            }
        }

        CompoundTag payload = buildSnapshot(player.server, world, player, nation);
        CHANNEL.sendTo(new Snapshot(replyMode, payload, feedback, success, req.op() == Op.NONE),
                player.connection.connection, PLAY_TO_CLIENT);
    }

    /** Builds the complete, server-authoritative NBT snapshot rendered by both Political Overview & Ideology Selection GUIs. */
    public static CompoundTag buildSnapshot(MinecraftServer server, WorldRegistry world, ServerPlayer viewer, Nation nation) {
        CompoundTag out = new CompoundTag();
        boolean isAdmin = viewer != null && viewer.hasPermissions(3);
        UUID viewerId = viewer != null ? viewer.getUUID() : null;

        out.putBoolean("isAdmin", isAdmin);
        out.putBoolean("useNeutralIcons", world.politics.effectiveUseNeutralIcons());
        Boolean nOv = world.politics.adminNeutralIconsOverride();
        out.putString("neutralIconsOverride", nOv == null ? "DEFAULT" : (nOv ? "TRUE" : "FALSE"));
        out.putBoolean("modifiersEnabled", PoliticsConfig.ideologyModifiersEnabled());
        out.putBoolean("stabilityEnabled", PoliticsConfig.stabilitySystemEnabled());
        out.putBoolean("npcSimEnabled", PoliticsConfig.npcPopularitySimulationEnabled());
        out.putBoolean("enforceCompat", PoliticsConfig.enforceIdeologyGovernmentCompatibility());

        long nowHist = world.chronicle.calendar().currentEpochSeconds();
        out.putLong("currentHistSec", nowHist);
        out.putString("histDateStr", HistoricalCalendar.formatHoi4Date(world.chronicle.calendar().currentDateTime()));
        out.putBoolean("calendarPaused", world.chronicle.calendar().isPaused());

        UUID nationId = nation != null ? nation.id() : null;
        if (nation != null) {
            out.putUUID("nationId", nationId);
            out.putString("nationName", nation.name());
            out.putInt("nationColor", world.nationColor(nationId));
            out.putString("flagHash", world.nationFlags.getOrDefault(nationId, ""));

            CompoundTag office = world.politics.officeTag(nationId);
            boolean configured = office.contains("government");
            Politics.Government curGov = world.politics.government(nationId);
            String curIdeo = office.getString("ideology");
            if (curIdeo == null || curIdeo.isBlank()) curIdeo = "NON_ALIGNED";
            NationPoliticalState st = world.politics.politicalState(nationId);
            var parl = world.parliaments.getByNation(nationId);

            boolean isCitizen = viewerId != null && world.isPlayerCitizenOfNation(viewerId, nationId);
            boolean isLeader = viewerId != null && GovernmentAuthority.isExecutiveLeader(world, nation, viewerId);
            boolean isPm = viewerId != null && GovernmentAuthority.isPrimeMinister(world, nationId, viewerId);

            out.putBoolean("configured", configured);
            out.putBoolean("isCitizen", isCitizen);
            out.putBoolean("isLeader", isLeader);
            out.putBoolean("isPrimeMinister", isPm);
            out.putBoolean("canReform", isLeader || isPm || isAdmin);
            out.putString("currentIdeology", curIdeo);
            out.putString("currentGovernment", curGov == null ? "" : curGov.name());
            out.putString("economicModel", st.economicModel.name());
            out.putString("optionalElectionChoice", st.optionalElectionChoice.name());

            // Leadership
            UUID execId = world.leader(nation);
            UUID monarchId = world.politics.monarch(nationId);
            UUID heirId = office.hasUUID("heir") ? office.getUUID("heir") : null;
            UUID pmId = (parl != null && parl.cabinet.isActiveOrCaretaker()) ? parl.cabinet.primeMinisterId : null;

            UUID headOfState = monarchId != null ? monarchId : execId;
            UUID headOfGov = pmId != null ? pmId : execId;
            if (headOfState != null) {
                out.putUUID("headOfStateId", headOfState);
                out.putString("headOfStateName", resolveName(server, headOfState));
            }
            if (headOfGov != null) {
                out.putUUID("headOfGovId", headOfGov);
                out.putString("headOfGovName", resolveName(server, headOfGov));
            }
            if (monarchId != null) out.putString("monarchName", resolveName(server, monarchId));
            if (heirId != null) out.putString("heirName", resolveName(server, heirId));

            // Ruling Party (kept visually separate from Ideology emblem!)
            String rulingPid = (parl != null && !parl.cabinet.rulingPartyId.isBlank())
                    ? parl.cabinet.rulingPartyId : office.getString("ruling");
            if (rulingPid != null && !rulingPid.isBlank()) {
                CompoundTag pTag = world.politics.partyTag(nationId, rulingPid);
                if (!pTag.isEmpty()) {
                    out.putString("rulingPartyId", rulingPid);
                    out.putString("rulingPartyName", pTag.getString("name"));
                    out.putString("rulingPartyAbbr", pTag.getString("abbreviation"));
                    out.putString("rulingPartyColor", world.politics.partyColor(nationId, rulingPid));
                    out.putString("rulingPartyLogoHash", pTag.getString("logoHash"));
                    out.putString("rulingPartyIdeology", pTag.getString("ideology"));
                }
            }

            // Stability & Legitimacy with transparent factor breakdowns
            MetricSnapshot stab = PoliticalMetricsEngine.computeStability(server, world, nationId);
            MetricSnapshot legit = PoliticalMetricsEngine.computeLegitimacy(server, world, nationId);
            out.putInt("stability", stab.score());
            out.put("stabilityFactors", encodeFactors(stab.factors()));
            out.putInt("legitimacy", legit.score());
            out.put("legitimacyFactors", encodeFactors(legit.factors()));

            // Popularity Breakdown (exact 10,000 bps = 100.0%, separating Real Players vs Simulated NPCs)
            PopularityBreakdown pop = PoliticalMetricsEngine.computePopularity(server, world, nationId);
            CompoundTag popTag = new CompoundTag();
            popTag.put("totalBps", encodeBpsMap(pop.totalBps()));
            popTag.put("playerBps", encodeBpsMap(pop.playerBps()));
            popTag.put("npcBps", encodeBpsMap(pop.npcEstimateBps()));
            popTag.put("trendBps", encodeBpsMap(pop.trendDeltaBps()));
            popTag.putInt("realPlayers", pop.realPlayerCount());
            popTag.putInt("npcCount", pop.npcPopulationCount());
            popTag.putInt("rulingBps", pop.rulingPartyBps());
            popTag.putInt("oppBps", pop.oppositionBps());
            popTag.putInt("indBps", pop.independentUndecidedBps());
            if (viewerId != null) {
                popTag.putString("myPreference", st.playerPreferences.getOrDefault(viewerId, ""));
                long pCd = st.playerPreferenceCooldownUntilHistSec.getOrDefault(viewerId, NationPoliticalState.UNSET_HIST_SEC);
                popTag.putLong("prefCooldownDays", pCd != NationPoliticalState.UNSET_HIST_SEC && pCd > nowHist
                        ? (pCd - nowHist + 86_399L) / 86_400L : 0L);
            }
            out.put("popularity", popTag);

            // Active National Modifiers
            ComputedNationalModifiers mods = NationalModifierEngine.get(world, nationId);
            out.put("modifiers", mods.toNbt());

            // Election & Parliament Status
            CompoundTag elec = new CompoundTag();
            ElectionKind primaryKind = ElectionPolicyResolver.primaryKindFor(world, nationId, curGov);
            var eRes = ElectionPolicyResolver.resolve(world, curIdeo, curGov, primaryKind);
            elec.putString("policyMode", eRes.mode().name());
            elec.putBoolean("policyLocked", eRes.lockedByConstitutionOrServer());
            elec.putString("policyReasonKey", eRes.reasonKey());
            elec.putBoolean("active", world.politics.electionActive(nationId));
            elec.putBoolean("overdue", ElectionPolicyResolver.isMandatoryElectionOverdue(world, nationId, System.currentTimeMillis()));
            if (office.contains("parliamentElection")) {
                elec.putString("phase", office.getCompound("parliamentElection").getString("phase"));
                elec.putLong("activeEndMs", office.getCompound("parliamentElection").getLong("end"));
            } else if (office.contains("election")) {
                elec.putString("phase", office.getCompound("election").getString("phase"));
                elec.putLong("activeEndMs", office.getCompound("election").getLong("end"));
            }
            elec.putLong("nextMs", office.getLong("next"));
            if (parl != null) {
                elec.putBoolean("hasParliament", true);
                elec.putInt("totalSeats", parl.totalSeats);
                elec.putInt("filledSeats", parl.filledSeatCount());
                elec.putString("cabinetStatus", parl.cabinet.status.name());
                elec.putInt("constitutionVersion", parl.constitution != null ? parl.constitution.version : 1);
                elec.putString("constitutionTitle", parl.constitution != null ? parl.constitution.title : "");
                elec.putBoolean("advisoryOnly", parl.constitution != null && parl.constitution.rules.advisoryOnly);
                elec.putLong("parlTermEndMs", parl.termEnd);
            }
            ListTag partyList = new ListTag();
            CompoundTag parties = office.getCompound("parties");
            for (String pid : parties.getAllKeys()) {
                CompoundTag p = parties.getCompound(pid);
                CompoundTag row = new CompoundTag();
                row.putString("id", pid);
                row.putString("name", p.getString("name"));
                row.putString("abbr", p.getString("abbreviation"));
                row.putString("color", world.politics.partyColor(nationId, pid));
                row.putString("logoHash", p.getString("logoHash"));
                row.putString("ideology", p.getString("ideology"));
                row.putInt("members", p.getCompound("members").size());
                row.putInt("seats", parl != null ? parl.partySeats(pid) : 0);
                partyList.add(row);
            }
            elec.put("parties", partyList);
            out.put("election", elec);

            // Active Policies (all 15 domains)
            CompoundTag polTag = new CompoundTag();
            CompoundTag activePols = new CompoundTag();
            for (PolicyDomain dom : PolicyDomain.values()) {
                activePols.putString(dom.name(), st.activePolicies.getOrDefault(dom,
                        NationalPolicyCatalog.defaultOptionFor(dom, curGov, IdeologyRegistry.get(curIdeo))));
            }
            polTag.put("active", activePols);
            ListTag domainsList = new ListTag();
            for (PolicyDomain dom : PolicyDomain.values()) {
                CompoundTag dt = new CompoundTag();
                dt.putString("id", dom.name());
                dt.putString("titleKey", dom.titleKey());
                dt.putBoolean("constitutional", dom.constitutional);
                ListTag opts = new ListTag();
                for (PolicyOption opt : NationalPolicyCatalog.optionsFor(dom)) {
                    CompoundTag ot = new CompoundTag();
                    ot.putString("id", opt.id());
                    ot.putString("titleKey", opt.titleKey());
                    ot.putString("descKey", opt.descKey());
                    ot.putInt("stabCost", opt.stabilityImpactOnChange());
                    boolean compat = opt.isCompatible(curIdeo, curGov);
                    if (compat && ElectionPolicyResolver.isDemocratic(curGov)) {
                        if (dom == PolicyDomain.ELECTORAL_SYSTEM && ("APPOINTED_COUNCIL".equals(opt.id()) || "SINGLE_PARTY_LIST".equals(opt.id()))) {
                            compat = false;
                        }
                        if (dom == PolicyDomain.TERM_DURATION && PoliticalReformService.parseTermOptionDays(opt.id()) > PoliticsConfig.maxDemocraticTermDays()) {
                            compat = false;
                        }
                    }
                    ot.putBoolean("compatible", compat);
                    CompoundTag oMods = new CompoundTag();
                    opt.modifiers().forEach((k, v) -> oMods.putDouble(k.name(), v));
                    ot.put("modifiers", oMods);
                    opts.add(ot);
                }
                dt.put("options", opts);
                domainsList.add(dt);
            }
            polTag.put("domains", domainsList);
            out.put("policies", polTag);

            // Active Reform & Cooldown
            if (st.activeReform != null && st.activeReform.isActive()) {
                out.put("activeReform", st.activeReform.save());
            }
            long cdRem = st.reformCooldownUntilHistSec != NationPoliticalState.UNSET_HIST_SEC
                    && st.reformCooldownUntilHistSec > nowHist
                    ? (st.reformCooldownUntilHistSec - nowHist + 86_399L) / 86_400L : 0L;
            out.putLong("reformCooldownDays", cdRem);

            // Recent Nation Political Chronicle Events
            ListTag histList = new ListTag();
            List<ChronicleModels.HistoricalEvent> allEvents = world.chronicle.events();
            int added = 0;
            for (int i = allEvents.size() - 1; i >= 0 && added < 40; i--) {
                var ev = allEvents.get(i);
                boolean involves = nationId.equals(ev.primaryNationId) || ev.secondaryNationIds.contains(nationId);
                if (!involves) continue;
                if (ev.visibility == ChronicleModels.EventVisibility.ADMIN_ONLY && !isAdmin) continue;
                CompoundTag et = new CompoundTag();
                et.putString("date", HistoricalCalendar.formatIsoDate(ev.historicalEpochSeconds));
                et.putString("category", ev.category.name());
                et.putString("importance", ev.importance.name());
                et.putString("title", ev.title);
                et.putString("desc", ev.description);
                histList.add(et);
                added++;
            }
            out.put("chronicle", histList);

            // National Agricultural Economy Overview (Section 16)
            out.put("agriculture", dev.zeorez.historicalnations.agriculture.AgricultureNetwork
                    .buildNationalAgricultureSnapshot(server, world, nation));
        }

        // Complete Ideology Catalog (with per-government compatibility, election modes, and effective modifiers!)
        ListTag ideoList = new ListTag();
        for (IdeologyDefinition def : IdeologyRegistry.all()) {
            CompoundTag it = new CompoundTag();
            it.putString("id", def.id());
            it.putBoolean("enabled", IdeologyRegistry.isEnabledForServer(world, def.id()));
            it.putBoolean("adminDisabled", world.politics.isAdminIdeologyDisabled(def.id()));
            it.putInt("sortOrder", def.sortOrder());
            it.putString("colorHex", def.colorHex());
            it.putString("accentHex", def.accentHex());
            it.putString("iconId", def.iconId());
            it.putString("neutralIconId", def.neutralIconId());
            it.putString("titleKey", def.titleKey());
            it.putString("descKey", def.descKey());
            it.put("chars", stringList(def.characteristicsKeys()));
            it.put("advs", stringList(def.advantagesKeys()));
            it.put("disadvs", stringList(def.disadvantagesKeys()));
            it.putString("defaultGov", def.defaultGovernment().name());
            it.putString("economicModel", def.defaultEconomicModel().name());
            int effDays = nationId != null ? PoliticalReformService.effectiveReformDurationDays(world, nationId, def)
                    : def.baseReformDurationHistDays();
            it.putInt("reformDays", effDays);
            it.putInt("cooldownDays", PoliticalReformService.effectiveReformCooldownDays(def));
            it.putInt("stabCost", def.baseReformStabilityCost());
            it.putBoolean("reqParl", def.requiresParliamentApproval());
            it.putBoolean("reqRef", def.requiresReferendum());
            it.putBoolean("reqCong", def.requiresPartyCongress());
            it.putBoolean("restrictOneParty", def.restrictCompetitiveElectionsInOneParty());
            it.putString("diplomaticGroup", def.diplomaticGroup());
            it.put("hostileGroups", stringList(new ArrayList<>(def.hostileIdeologyGroups())));

            CompoundTag govCompat = new CompoundTag();
            CompoundTag govElec = new CompoundTag();
            CompoundTag govElecLocked = new CompoundTag();
            CompoundTag govElecReason = new CompoundTag();
            for (Politics.Government g : Politics.Government.values()) {
                govCompat.putBoolean(g.name(), ElectionPolicyResolver.isGovernmentCompatible(world, def.id(), g));
                ElectionKind k = g == Politics.Government.ONE_PARTY_STATE ? ElectionKind.INTERNAL_PARTY
                        : (g == Politics.Government.PARLIAMENTARY_REPUBLIC || g == Politics.Government.CONSTITUTIONAL_MONARCHY
                        ? ElectionKind.PARLIAMENTARY : ElectionKind.EXECUTIVE);
                var res = ElectionPolicyResolver.resolve(world, def.id(), g, k);
                govElec.putString(g.name(), res.mode().name());
                govElecLocked.putBoolean(g.name(), res.lockedByConstitutionOrServer());
                govElecReason.putString(g.name(), res.reasonKey());
            }
            it.put("govCompat", govCompat);
            it.put("govElecMode", govElec);
            it.put("govElecLocked", govElecLocked);
            it.put("govElecReason", govElecReason);

            // Effective modifiers (including admin overrides) + integration status
            Map<ModifierType, Double> adminOv = world.politics.adminIdeologyModifierOverrides(def.id());
            CompoundTag effMods = new CompoundTag();
            CompoundTag modStatuses = new CompoundTag();
            for (ModifierType mt : ModifierType.values()) {
                double val = adminOv.containsKey(mt) ? adminOv.get(mt) : def.modifier(mt);
                if (Math.abs(val) >= 1e-6) {
                    effMods.putDouble(mt.name(), val);
                    modStatuses.putString(mt.name(), NationalModifierEngine.resolveIntegrationStatus(mt).name());
                }
            }
            it.put("modifiers", effMods);
            it.put("modifierStatuses", modStatuses);

            CompoundTag defPols = new CompoundTag();
            def.defaultPolicies().forEach((d, o) -> defPols.putString(d.name(), o));
            it.put("defaultPolicies", defPols);

            ideoList.add(it);
        }
        out.put("ideologies", ideoList);

        if (isAdmin) {
            ListTag audit = new ListTag();
            var rawAudit = world.politics.adminPoliticalAuditLog();
            for (int i = Math.max(0, rawAudit.size() - 25); i < rawAudit.size(); i++) {
                audit.add(rawAudit.get(i));
            }
            out.put("adminAudit", audit);
            out.put("loadErrors", stringList(IdeologyRegistry.lastLoadErrors()));
        }

        return out;
    }

    private static ListTag encodeFactors(List<MetricFactor> factors) {
        ListTag list = new ListTag();
        for (MetricFactor f : factors) {
            CompoundTag t = new CompoundTag();
            t.putString("key", f.labelKey());
            t.putString("arg", f.detail() == null ? "" : f.detail());
            t.putDouble("delta", f.delta());
            list.add(t);
        }
        return list;
    }

    private static CompoundTag encodeBpsMap(Map<String, Integer> map) {
        CompoundTag t = new CompoundTag();
        map.forEach(t::putInt);
        return t;
    }

    private static ListTag stringList(List<String> items) {
        ListTag list = new ListTag();
        for (String s : items) list.add(StringTag.valueOf(s == null ? "" : s));
        return list;
    }

    private static String resolveName(MinecraftServer server, UUID id) {
        if (id == null) return "—";
        if (server != null) {
            ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null) return sp.getGameProfile().getName();
            if (server.getProfileCache() != null) {
                var opt = server.getProfileCache().get(id);
                if (opt.isPresent() && opt.get().getName() != null) return opt.get().getName();
            }
        }
        return id.toString().substring(0, 8);
    }
}
