package dev.zeorez.historicalnations.military;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.chronicle.ChronicleService;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.parliament.ParliamentService;
import dev.zeorez.historicalnations.population.PopulationMilitary;
import dev.zeorez.historicalnations.population.PopulationMilitary.CitizenView;
import dev.zeorez.historicalnations.population.PopulationMilitary.Kind;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/**
 * National military service: GUI-first recruitment from real citizens, discharge, service laws,
 * commander authority and casualties. Every public action re-validates on the server.
 */
public final class MilitaryService {
    private MilitaryService() {}

    public record Result(boolean success, Component message) {
        static Result fail(String key, Object... args) { return new Result(false, Component.translatable("hn.military.error." + key, args)); }
        static Result ok(String key, Object... args) { return new Result(true, Component.translatable("hn.military.done." + key, args)); }
    }

    /** True while HNC performs its own verified native hire or dismissal. */
    private static final ThreadLocal<Boolean> CONVERTING = ThreadLocal.withInitial(() -> false);

    // ------------------------------------------------------------------ lookup helpers

    static Nation nationOf(ServerPlayer p) {
        return WorldRegistry.get(p.server).getPlayerNation(p.getUUID()).orElse(null);
    }
    static Entity find(MinecraftServer server, UUID entity) {
        for (ServerLevel level : server.getAllLevels()) {
            var e = level.getEntity(entity);
            if (e != null) return e;
        }
        return null;
    }
    static UUID nationOfTown(MinecraftServer server, UUID town) {
        return WorldRegistry.get(server).getTownNation(town).map(Nation::id).orElse(null);
    }

    /** Reason key why this citizen cannot be recruited right now, or null when eligible. Manpower is checked separately. */
    public static String ineligibility(MinecraftServer server, UUID nation, CitizenView c) {
        if (c == null || !c.alive()) return "unknown_citizen";
        if (!nation.equals(nationOfTown(server, c.town()))) return "foreign_citizen";
        if (c.kind() == Kind.CHILD) return "not_adult";
        if (c.kind() == Kind.SOLDIER) return "already_serving";
        if (c.kind() == Kind.WORKER && c.employed()) return "employed";
        if (c.status() == PopulationMilitary.Status.QUARANTINED || c.status() == PopulationMilitary.Status.PENDING) return "quarantined";
        if (!PopulationMilitary.eligibleForService(c)) return "unavailable";
        if (c.status() != PopulationMilitary.Status.LOADED) return "not_loaded";
        return null;
    }

    public record ClassOption(String key, String descriptionId, int cost, String currencyId) {}
    public static List<ClassOption> classes(ServerLevel level) {
        return classes(level, null);
    }

    public static List<ClassOption> classes(ServerLevel level, UUID nationId) {
        var out = new ArrayList<ClassOption>();
        var currency = NativeRecruits.currency();
        boolean treasury = MilitaryConfig.HNC_FUNDING.get();
        double milMaint = (treasury && nationId != null && level != null)
                ? dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(level.getServer(), nationId)
                        .value(dev.zeorez.historicalnations.ideology.ModifierType.MILITARY_MAINTENANCE_EXPENDITURE)
                : 0.0;
        for (var key : NativeRecruits.militaryKeys()) {
            var type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(key));
            int cost = NativeRecruits.cost(level, type);
            if (cost < 0) continue;
            int displayCost = treasury ? cost * MilitaryConfig.FUNDING_PRICE.get() : cost;
            if (treasury && displayCost > 0 && Math.abs(milMaint) >= 1e-6) {
                displayCost = (int) Math.max(1L, Math.round(displayCost * Math.max(0.65, Math.min(1.60, 1.0 + milMaint))));
            }
            out.add(new ClassOption(key, type.getDescriptionId(), displayCost,
                    treasury ? "" : currency.getItem().getDescriptionId()));
        }
        return out;
    }

    // ------------------------------------------------------------------ recruitment

    public static Result recruit(ServerPlayer official, UUID citizenId, String classKey) {
        return recruit(official, citizenId, classKey, false);
    }

    /**
     * Noble-trade hiring of a registered citizen: the native trade has already been paid through Recruits'
     * own payment packet, so the HNC conversion runs without charging again (never double charge).
     */
    public static boolean nobleHire(ServerLevel level, Villager source, Player buyer, ResourceLocation key) {
        if (source == null || key == null || !"recruits".equals(key.getNamespace()) || !source.getPersistentData().hasUUID("HncCitizen")
                || !HncRecruitsNationBridge.active()) return false;
        var type = ForgeRegistries.ENTITY_TYPES.getValue(key);
        if (type == null || !NativeRecruits.isMilitaryType(type)) return false;
        if (!(buyer instanceof ServerPlayer player)) return true;
        var result = recruit(player, source.getPersistentData().getUUID("HncCitizen"), key.toString(), true);
        player.sendSystemMessage(result.message());
        return true;
    }

    public static Result recruit(ServerPlayer official, UUID citizenId, String classKey, boolean prepaid) {
        if (!HncRecruitsNationBridge.active()) return Result.fail("unavailable");
        var server = official.server;
        var world = WorldRegistry.get(server);
        var nation = nationOf(official);
        if (nation == null) return Result.fail("no_nation");
        if (!MilitaryAuthority.canCommand(world, nation, official.getUUID())) return Result.fail("no_authority");
        var citizen = PopulationMilitary.byId(server, citizenId).orElse(null);
        String reason = ineligibility(server, nation.id(), citizen);
        if (reason != null) return Result.fail(reason);
        if (classKey == null || !NativeRecruits.militaryKeys().contains(classKey)) return Result.fail("unknown_class");
        var type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(classKey));
        var snapshot = Manpower.of(server, nation.id());
        if (snapshot.available() <= 0) return Result.fail("insufficient_manpower");
        var found = find(server, citizen.entity());
        if (!(found instanceof Mob source) || !source.isAlive() || source.isBaby() || source.isPassenger() || source.isVehicle()
                || source.isSleeping() || source instanceof Villager v && v.isTrading()
                || !citizenId.equals(source.getPersistentData().hasUUID("HncCitizen") ? source.getPersistentData().getUUID("HncCitizen") : null))
            return Result.fail("not_loaded");
        if (!(source instanceof Villager) && !NativeRecruits.isWorker(source)) return Result.fail("unavailable");
        var level = (ServerLevel) source.level();
        int cost = NativeRecruits.cost(level, type);
        if (cost < 0) return Result.fail("unknown_class");
        boolean treasury = MilitaryConfig.HNC_FUNDING.get() && !prepaid;
        long baseTreasuryCost = (long) cost * MilitaryConfig.FUNDING_PRICE.get();
        double milMaint = dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(world, nation.id())
                .value(dev.zeorez.historicalnations.ideology.ModifierType.MILITARY_MAINTENANCE_EXPENDITURE);
        long treasuryCost = (baseTreasuryCost <= 0 || Math.abs(milMaint) < 1e-6)
                ? baseTreasuryCost
                : Math.max(1L, Math.round(baseTreasuryCost * Math.max(0.65, Math.min(1.60, 1.0 + milMaint))));
        if (prepaid) {
            // already paid to the noble through the native trade
        } else if (treasury) {
            if (cost > 0 && world.nationTreasuryBalance(nation.id(), null) < treasuryCost) return Result.fail("insufficient_treasury");
        } else if (!official.isCreative() && NativeRecruits.currencyCount(official) < cost) {
            return Result.fail("insufficient_funds", cost, NativeRecruits.currency().getHoverName());
        }
        var data = MilitaryData.get(server);
        try {
            if (!NativeRecruits.canPlayerRecruit(official)) return Result.fail("unit_limit");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return Result.fail("unavailable");
        }
        if (!data.reserve(nation.id(), snapshot.remaining())) return Result.fail("insufficient_manpower");
        Manpower.invalidate(nation.id());
        try (var tx = PopulationMilitary.Enlistment.reserve(server, citizenId, source.getUUID())) {
            return convert(official, nation, tx, source, level, type, classKey, treasury, prepaid, treasuryCost, data);
        } catch (IllegalStateException unavailable) {
            return Result.fail("unavailable");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("National recruitment of {} failed", citizenId, ex);
            return Result.fail("native_rejected");
        } finally {
            data.release(nation.id());
            Manpower.invalidate(nation.id());
        }
    }

    private static Result convert(ServerPlayer official, Nation nation, PopulationMilitary.Enlistment tx, Mob source,
                                  ServerLevel level, EntityType<?> type, String classKey, boolean treasury, boolean prepaid, long treasuryCost,
                                  MilitaryData data) throws ReflectiveOperationException {
        var server = official.server;
        if (!(type.create(level) instanceof Mob recruit) || !NativeRecruits.isMilitary(recruit)) return Result.fail("unknown_class");
        NativeRecruits.prepare(recruit, source instanceof Villager v ? v : null);
        recruit.moveTo(source.getX(), source.getY(), source.getZ(), source.getYRot(), source.getXRot());
        recruit.setCustomName(source.hasCustomName() ? source.getCustomName() : Component.literal(tx.name()));
        recruit.setPersistenceRequired();
        // Carry the citizen's own belongings; refuse rather than drop anything that does not fit.
        var carried = NativeRecruits.inventory(recruit);
        var belongings = source instanceof Villager v ? v.getInventory() : NativeRecruits.inventory(source);
        for (int i = 0; i < belongings.getContainerSize(); i++) {
            var stack = belongings.getItem(i);
            if (!stack.isEmpty() && !carried.addItem(stack.copy()).isEmpty()) { recruit.discard(); return Result.fail("inventory_full"); }
        }
        for (var slot : EquipmentSlot.values()) {
            var stack = source.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            if (!recruit.getItemBySlot(slot).isEmpty()) { if (!carried.addItem(stack.copy()).isEmpty()) { recruit.discard(); return Result.fail("inventory_full"); } }
            else recruit.setItemSlot(slot, stack.copy());
        }
        var payer = official.getInventory();
        var before = new ArrayList<ItemStack>();
        for (int i = 0; i < payer.getContainerSize(); i++) before.add(payer.getItem(i).copy());
        var record = data.begin(tx.citizen(), recruit.getUUID(), tx.town(), nation.id(), classKey, tx.name());
        boolean hired = false, committed = false;
        CONVERTING.set(true);
        try {
            if (PopulationMilitary.byEntity(server, recruit.getUUID()).isPresent() || !level.addFreshEntity(recruit)
                    || level.getEntity(recruit.getUUID()) != recruit || !recruit.isAlive()) return Result.fail("native_rejected");
            var group = NativeRecruits.groupFor(official, nation.name());
            hired = treasury || prepaid ? NativeRecruits.hire(official, group, recruit) : NativeRecruits.handleRecruiting(official, group, recruit);
            if (!hired || !official.getUUID().equals(NativeRecruits.ownerOf(recruit)) || !source.isAlive() || !recruit.isAlive())
                return Result.fail("native_rejected");
            if (treasury && treasuryCost > 0) {
                WorldRegistry.get(server).transferFunds(WorldRegistry.AccountKind.NATION, nation.id(), WorldRegistry.AccountKind.TOWN,
                        tx.town(), treasuryCost, null, official.getGameProfile().getName(), "military_enlistment");
            }
            NativeRecruits.followState(recruit, official.distanceToSqr(recruit) <= 32 * 32 ? 1 : 2);
            tx.commit(recruit.getUUID(), classKey);
            committed = true;
            recruit.getPersistentData().putUUID("HncCitizen", tx.citizen());
            recruit.getPersistentData().putUUID("HncNation", nation.id());
            belongings.clearContent();
            source.discard();
            record.status = MilitaryData.Status.ACTIVE;
            record.commander = official.getUUID();
            record.group = NativeRecruits.groupOf(recruit);
            record.recruitedAt = System.currentTimeMillis();
            record.recruitedHistorical = WorldRegistry.get(server).chronicle.calendar().currentEpochSeconds();
            var state = data.nation(nation.id());
            state.recruitedTotal++;
            data.setDirty();
            WorldRegistry.get(server).demographicsChanged();
            milestone(server, nation, state, true);
            return Result.ok("recruited", tx.name(), Component.translatable(type.getDescriptionId()));
        } finally {
            CONVERTING.set(false);
            if (!committed) {
                if (hired) {
                    try { CONVERTING.set(true); HncRecruitsNationBridge.runInternal(() -> {
                        try { NativeRecruits.disband(recruit, official); } catch (ReflectiveOperationException ignored) {}
                    }); } finally { CONVERTING.set(false); }
                }
                NativeRecruits.inventory(recruit).clearContent();
                for (var slot : EquipmentSlot.values()) recruit.setItemSlot(slot, ItemStack.EMPTY);
                recruit.discard();
                for (int i = 0; i < before.size(); i++) payer.setItem(i, before.get(i));
                payer.setChanged();
                data.forget(record);
            }
        }
    }

    // ------------------------------------------------------------------ demobilization

    public static Result discharge(ServerPlayer official, UUID citizenId) {
        if (!HncRecruitsNationBridge.active()) return Result.fail("unavailable");
        if (!MilitaryConfig.DEMOBILIZATION.get()) return Result.fail("demobilization_disabled");
        var server = official.server;
        var world = WorldRegistry.get(server);
        var nation = nationOf(official);
        if (nation == null) return Result.fail("no_nation");
        if (!MilitaryAuthority.canCommand(world, nation, official.getUUID())) return Result.fail("no_authority");
        var data = MilitaryData.get(server);
        var record = data.soldier(citizenId);
        if (record == null || record.status != MilitaryData.Status.ACTIVE || !nation.id().equals(record.nation)) return Result.fail("not_serving");
        var found = find(server, record.entity);
        if (!(found instanceof Mob soldier) || !soldier.isAlive() || !NativeRecruits.isMilitary(soldier)
                || !citizenId.equals(soldier.getPersistentData().hasUUID("HncCitizen") ? soldier.getPersistentData().getUUID("HncCitizen") : null))
            return Result.fail("not_loaded");
        var level = (ServerLevel) soldier.level();
        try (var tx = PopulationMilitary.Discharge.reserve(server, citizenId, soldier.getUUID())) {
            var villager = EntityType.VILLAGER.create(level);
            if (villager == null) return Result.fail("native_rejected");
            villager.moveTo(soldier.getX(), soldier.getY(), soldier.getZ(), soldier.getYRot(), 0);
            villager.setCustomName(soldier.getCustomName() == null ? Component.literal(record.name) : soldier.getCustomName());
            villager.setPersistenceRequired();
            if (!level.addFreshEntity(villager)) return Result.fail("native_rejected");
            boolean committed = false;
            try {
                CONVERTING.set(true);
                HncRecruitsNationBridge.runInternal(() -> {
                    try { NativeRecruits.disband(soldier, official); } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
                });
                tx.commit(villager.getUUID());
                committed = true;
            } finally {
                CONVERTING.set(false);
                if (!committed) villager.discard();
            }
            villager.getPersistentData().putUUID("HncCitizen", citizenId);
            var home = PopulationMilitary.homeOf(server, citizenId);
            if (home != null) villager.getBrain().setMemory(MemoryModuleType.HOME, home);
            // Service equipment returns to the authorizing official; nothing is duplicated or left on the ground.
            var items = new ArrayList<ItemStack>();
            try {
                var inv = NativeRecruits.inventory(soldier);
                for (int i = 0; i < inv.getContainerSize(); i++) { var s = inv.getItem(i); if (!s.isEmpty()) items.add(s.copy()); }
                inv.clearContent();
            } catch (ReflectiveOperationException ignored) {}
            for (var slot : EquipmentSlot.values()) {
                var s = soldier.getItemBySlot(slot);
                if (!s.isEmpty()) { items.add(s.copy()); soldier.setItemSlot(slot, ItemStack.EMPTY); }
            }
            for (var s : items) if (!official.getInventory().add(s)) official.drop(s, false);
            soldier.discard();
            record.status = MilitaryData.Status.DISCHARGED;
            record.endedAt = System.currentTimeMillis();
            record.endedHistorical = world.chronicle.calendar().currentEpochSeconds();
            data.nation(nation.id()).discharged++;
            data.audit("DISCHARGE", official.getUUID(), record.name + " " + citizenId);
            Manpower.invalidate(nation.id());
            world.demographicsChanged();
            return Result.ok("discharged", record.name);
        } catch (IllegalStateException ex) {
            return Result.fail("unavailable");
        }
    }

    /** Explicit, audited transfer of native command of a national soldier to the acting authorized official. */
    public static Result assumeCommand(ServerPlayer official, UUID citizenId) {
        var server = official.server;
        var world = WorldRegistry.get(server);
        var nation = nationOf(official);
        if (nation == null) return Result.fail("no_nation");
        if (!MilitaryAuthority.canCommand(world, nation, official.getUUID())) return Result.fail("no_authority");
        var data = MilitaryData.get(server);
        var record = data.soldier(citizenId);
        if (record == null || record.status != MilitaryData.Status.ACTIVE || !nation.id().equals(record.nation)) return Result.fail("not_serving");
        if (!(find(server, record.entity) instanceof Mob soldier) || !NativeRecruits.isMilitary(soldier)) return Result.fail("not_loaded");
        if (official.getUUID().equals(NativeRecruits.ownerOf(soldier))) return Result.fail("already_commander");
        try {
            CONVERTING.set(true);
            HncRecruitsNationBridge.runInternal(() -> {
                try { NativeRecruits.reassign(soldier, official); } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
            });
        } catch (IllegalStateException ex) {
            return Result.fail("native_rejected");
        } finally { CONVERTING.set(false); }
        UUID previous = record.commander;
        record.commander = official.getUUID();
        record.group = NativeRecruits.groupOf(soldier);
        data.audit("COMMAND", official.getUUID(), record.name + " from " + previous);
        return Result.ok("command", record.name);
    }

    // ------------------------------------------------------------------ commanders

    public static Result setCommander(ServerPlayer official, UUID target, boolean appoint) {
        var world = WorldRegistry.get(official.server);
        var nation = nationOf(official);
        if (nation == null) return Result.fail("no_nation");
        if (!MilitaryAuthority.isHighCommand(world, nation, official.getUUID())) return Result.fail("no_authority");
        if (appoint && !world.isPlayerCitizenOfNation(target, nation.id())) return Result.fail("foreign_citizen");
        var state = MilitaryData.get(official.server).nation(nation.id());
        boolean changed = appoint ? state.commanders.add(target) : state.commanders.remove(target);
        if (!changed) return Result.fail("unchanged");
        MilitaryData.get(official.server).audit(appoint ? "COMMANDER_APPOINTED" : "COMMANDER_REVOKED", official.getUUID(), target.toString());
        return Result.ok(appoint ? "commander_appointed" : "commander_revoked");
    }

    // ------------------------------------------------------------------ service laws

    public enum LawState { CURRENT, AVAILABLE, LOCKED, PENDING, VOTING }

    public static LawState lawState(MinecraftServer server, UUID nation, ServiceLaw law) {
        var data = MilitaryData.get(server);
        if (data.law(nation) == law) return LawState.CURRENT;
        var pending = pendingBill(server, nation);
        if (pending != null && law.name().equals(pending.effect.stringValue))
            return pending.status == ParliamentModels.BillStatus.VOTING ? LawState.VOTING : LawState.PENDING;
        if (locked(server, nation, law)) return LawState.LOCKED;
        return LawState.AVAILABLE;
    }
    static boolean locked(MinecraftServer server, UUID nation, ServiceLaw law) {
        return law.totalMobilization() && MilitaryConfig.REQUIRE_WAR_FOR_TOTAL.get()
                && !WorldRegistry.get(server).wars.isNationInOngoingWar(nation);
    }
    static ParliamentModels.LegislativeBill pendingBill(MinecraftServer server, UUID nation) {
        var parl = WorldRegistry.get(server).parliaments.getByNation(nation);
        if (parl == null) return null;
        for (var b : parl.bills) if (b.status.isActivePipeline() && b.effect != null
                && b.effect.kind == ParliamentModels.EffectKind.SET_MILITARY_SERVICE_LAW) return b;
        return null;
    }
    public static boolean parliamentary(MinecraftServer server, UUID nation) {
        return WorldRegistry.get(server).parliaments.getByNation(nation) != null;
    }

    /** Proposes (parliament) or decrees (executive authority, no parliament) a new service law. Never spawns or removes soldiers. */
    public static Result proposeLaw(ServerPlayer official, ServiceLaw law, String title) {
        var server = official.server;
        var world = WorldRegistry.get(server);
        var nation = nationOf(official);
        if (nation == null) return Result.fail("no_nation");
        if (!MilitaryAuthority.isHighCommand(world, nation, official.getUUID())) return Result.fail("no_authority");
        if (MilitaryData.get(server).law(nation.id()) == law) return Result.fail("law_current");
        if (locked(server, nation.id(), law)) return Result.fail("law_locked");
        var parl = world.parliaments.getByNation(nation.id());
        if (parl == null) {
            if (!dev.zeorez.historicalnations.parliament.GovernmentAuthority.isExecutiveLeader(world, nation, official.getUUID()))
                return Result.fail("executive_only");
            applyLaw(world, nation.id(), law, official.getUUID());
            return Result.ok("law_enacted", Component.translatable(law.key()));
        }
        if (pendingBill(server, nation.id()) != null) return Result.fail("law_pending");
        var effect = new ParliamentModels.LawEffect();
        effect.kind = ParliamentModels.EffectKind.SET_MILITARY_SERVICE_LAW;
        effect.stringValue = law.name();
        String clean = title == null ? "" : title.strip();
        if (clean.isEmpty() || clean.length() > 80) clean = law.name();
        try {
            var bill = ParliamentService.submitBill(world, nation, official.getUUID(), clean,
                    "Military service law " + law.name() + " (" + MilitaryConfig.percent(law) + "%)", "", ParliamentModels.BillType.MILITARY_SERVICE, effect, false);
            return Result.ok("law_submitted", bill.billNumber);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return new Result(false, Component.literal(ex.getMessage() == null ? "" : ex.getMessage()));
        }
    }

    /** Called by the existing LawEffectEngine on enactment or repeal, and by executive decree. */
    public static void applyLaw(WorldRegistry world, UUID nation, ServiceLaw law, UUID actor) {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var data = MilitaryData.get(server);
        var state = data.nation(nation);
        var old = data.law(nation);
        state.law = law;
        state.lawChangedAt = System.currentTimeMillis();
        data.setDirty();
        Manpower.invalidate(nation);
        if (old == law) return;
        var n = world.getNationById(nation).orElse(null);
        if (n == null) return;
        ChronicleService.recordEvent(world, ChronicleModels.EventCategory.LEGISLATION, ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC, "Conscription Law: " + n.name(),
                n.name() + " adopted the " + law.name().replace('_', ' ').toLowerCase(Locale.ROOT) + " service law ("
                        + MilitaryConfig.percent(law) + "% of adults).",
                nation, n.name(), List.of(), List.of(), List.of(), List.of(),
                actor == null ? List.of() : List.of(actor), "", "", "military",
                "conscription:" + nation + ":" + law.name() + ":" + state.lawChangedAt, Map.of("law", law.name()), false);
    }

    private static final int[] MILESTONES = {10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000};
    private static void milestone(MinecraftServer server, Nation nation, MilitaryData.NationMilitary state, boolean recruitment) {
        int value = recruitment ? state.recruitedTotal : state.casualties;
        int last = recruitment ? state.lastRecruitMilestone : state.lastCasualtyMilestone;
        int reached = 0;
        for (int m : MILESTONES) if (value >= m) reached = m;
        if (reached <= last) return;
        if (recruitment) state.lastRecruitMilestone = reached; else state.lastCasualtyMilestone = reached;
        var world = WorldRegistry.get(server);
        ChronicleService.recordEvent(world, ChronicleModels.EventCategory.WAR,
                recruitment ? ChronicleModels.EventImportance.MINOR : ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC,
                recruitment ? nation.name() + " Musters " + reached + " Soldiers" : nation.name() + " Mourns " + reached + " Fallen",
                recruitment ? nation.name() + " has enlisted " + reached + " citizens into national service."
                        : nation.name() + " has lost " + reached + " soldiers in military service.",
                nation.id(), nation.name(), List.of(), List.of(), List.of(), List.of(), List.of(), "", "", "military",
                (recruitment ? "muster:" : "fallen:") + nation.id() + ":" + reached, Map.of("milestone", String.valueOf(reached)), false);
    }

    /** Profession-block conversion of a registered citizen would bypass manpower and the citizen registry. */
    public static boolean denyProfessionConversion(Villager villager) {
        if (CONVERTING.get() || villager == null || villager.level().isClientSide() || !HncRecruitsNationBridge.active()
                || !MilitaryConfig.PREVENT_BYPASS.get()) return false;
        return villager.getPersistentData().hasUUID("HncCitizen");
    }

    /** Direct native creation of a hired soldier type outside an HNC conversion. Workers are never affected. */
    public static boolean denyNativeCreation(net.minecraft.world.entity.EntityType<?> type, Player player) {
        if (CONVERTING.get() || type == null || !HncRecruitsNationBridge.active() || !MilitaryConfig.PREVENT_BYPASS.get()) return false;
        if (!NativeRecruits.isMilitaryType(type)) return false;
        if (player instanceof ServerPlayer sp && sp.isCreative() && sp.hasPermissions(2)) return false;   // audited in hired()
        if (player != null) player.sendSystemMessage(Component.translatable("hn.military.error.bypass"));
        return true;
    }

    // ------------------------------------------------------------------ events

    public static void register() {
        var bus = net.minecraftforge.common.MinecraftForge.EVENT_BUS;
        bus.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, MilitaryService::death);
        bus.addListener(EventPriority.HIGH, false, PlayerInteractEvent.EntityInteract.class, MilitaryService::interact);
        bus.addListener(MilitaryService::started);
        if (!NativeRecruits.present()) return;
        listen(bus, "com.talhanation.recruits.RecruitEvent$Hired", MilitaryService::hired);
        listen(bus, "com.talhanation.recruits.RecruitEvent$Dismissed", MilitaryService::dismissed);
    }
    @SuppressWarnings("unchecked")
    private static void listen(net.minecraftforge.eventbus.api.IEventBus bus, String type, java.util.function.Consumer<Event> handler) {
        try {
            Class<Event> event = (Class<Event>) Class.forName(type);
            bus.addListener(EventPriority.HIGHEST, false, event, handler);
        } catch (ClassNotFoundException | LinkageError absent) {
            com.mojang.logging.LogUtils.getLogger().warn("Recruits event {} not found; hire gating unavailable", type);
        }
    }
    private static Mob eventRecruit(Event e) {
        try { return (Mob) e.getClass().getMethod("getRecruit").invoke(e); } catch (ReflectiveOperationException ex) { return null; }
    }
    private static Player eventPlayer(Event e) {
        try { return (Player) e.getClass().getMethod("getPlayer").invoke(e); } catch (ReflectiveOperationException ex) { return null; }
    }

    /** Every native hire of a soldier type must be an HNC conversion of a registered citizen. */
    static void hired(Event e) {
        if (CONVERTING.get() || !HncRecruitsNationBridge.active() || !MilitaryConfig.PREVENT_BYPASS.get()) return;
        var recruit = eventRecruit(e);
        if (recruit == null || recruit.level().isClientSide() || !NativeRecruits.isMilitary(recruit)) return;
        var player = eventPlayer(e);
        var server = ((ServerLevel) recruit.level()).getServer();
        if (player instanceof ServerPlayer sp && sp.isCreative() && sp.hasPermissions(2)) {
            MilitaryData.get(server).audit("ADMIN_HIRE", sp.getUUID(), ForgeRegistries.ENTITY_TYPES.getKey(recruit.getType()) + " " + recruit.getUUID());
            return;   // administrative, private, audited, never counted as national personnel
        }
        e.setCanceled(true);
        if (player != null) {
            player.sendSystemMessage(Component.translatable("hn.military.error.bypass"));
            MilitaryData.get(server).audit("BYPASS_DENIED", player.getUUID(), String.valueOf(ForgeRegistries.ENTITY_TYPES.getKey(recruit.getType())));
        }
    }

    /** National soldiers leave service only through the Army tab, never through the native disband button. */
    static void dismissed(Event e) {
        if (CONVERTING.get() || !HncRecruitsNationBridge.active()) return;
        var recruit = eventRecruit(e);
        if (recruit == null || recruit.level().isClientSide() || !recruit.getPersistentData().hasUUID("HncCitizen")) return;
        var record = MilitaryData.get(((ServerLevel) recruit.level()).getServer()).soldierByEntity(recruit.getUUID());
        if (record == null || record.status != MilitaryData.Status.ACTIVE) return;
        var player = eventPlayer(e);
        if (player == null) return;   // native system dismissal (e.g. upkeep): keep the record; command can be reassumed
        e.setCanceled(true);
        player.sendSystemMessage(Component.translatable("hn.military.error.use_army_tab"));
    }

    static void death(LivingDeathEvent e) {
        if (!(e.getEntity().level() instanceof ServerLevel level) || !e.getEntity().getPersistentData().hasUUID("HncCitizen")) return;
        if (!MilitaryConfig.CASUALTIES.get()) return;
        var server = level.getServer();
        var data = MilitaryData.get(server);
        var record = data.soldierByEntity(e.getEntity().getUUID());
        if (record == null || record.status != MilitaryData.Status.ACTIVE) return;     // exactly once
        record.status = MilitaryData.Status.KILLED;
        record.endedAt = System.currentTimeMillis();
        var world = WorldRegistry.get(server);
        record.endedHistorical = world.chronicle.calendar().currentEpochSeconds();
        var state = data.nation(record.nation);
        state.casualties++;
        data.setDirty();
        Manpower.invalidate(record.nation);
        world.getNationById(record.nation).ifPresent(n -> milestone(server, n, state, false));
    }

    /** Sneak + use with an empty hand on a registered civilian opens Recruitment focused on that citizen. */
    static void interact(PlayerInteractEvent.EntityInteract e) {
        if (!(e.getEntity() instanceof ServerPlayer player) || !player.isShiftKeyDown() || e.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || !player.getMainHandItem().isEmpty() || !(e.getTarget() instanceof Villager villager)
                || !villager.getPersistentData().hasUUID("HncCitizen") || !HncRecruitsNationBridge.active()) return;
        var world = WorldRegistry.get(player.server);
        var nation = nationOf(player);
        if (nation == null || !MilitaryAuthority.canCommand(world, nation, player.getUUID())) return;
        if (player.distanceTo(villager) > MilitaryConfig.RECRUIT_RANGE.get()) return;
        var citizen = PopulationMilitary.byEntity(player.server, villager.getUUID()).orElse(null);
        if (citizen == null || !nation.id().equals(nationOfTown(player.server, citizen.town()))) return;
        e.setCanceled(true);
        e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        MilitaryNetwork.open(player, MilitaryNetwork.Tab.RECRUITMENT, citizen.id());
    }

    /** Resolves conversions interrupted by a crash: a record survives only if the citizen registry committed it. */
    static void started(net.minecraftforge.event.server.ServerStartedEvent event) {
        var server = event.getServer();
        var data = MilitaryData.get(server);
        int recovered = 0, dropped = 0;
        for (var s : new ArrayList<>(data.all())) {
            var c = PopulationMilitary.byId(server, s.citizen).orElse(null);
            if (s.status == MilitaryData.Status.CONVERTING) {
                if (c != null && c.kind() == Kind.SOLDIER && s.entity.equals(c.entity())) { s.status = MilitaryData.Status.ACTIVE; recovered++; }
                else { data.forget(s); dropped++; }
            } else if (s.status == MilitaryData.Status.ACTIVE) {
                if (c == null) { data.forget(s); dropped++; }
                else if (!c.alive()) {
                    s.status = MilitaryData.Status.KILLED; s.endedAt = c.died();
                    data.nation(s.nation).casualties++; recovered++;
                } else if (c.kind() != Kind.SOLDIER) { data.forget(s); dropped++; }
            }
        }
        if (recovered + dropped > 0) {
            data.audit("RECOVERY", null, "recovered=" + recovered + " dropped=" + dropped);
            com.mojang.logging.LogUtils.getLogger().info("HNC military recovery: {} records resolved, {} interrupted conversions rolled back", recovered, dropped);
        }
        Manpower.invalidate(null);
    }
}
