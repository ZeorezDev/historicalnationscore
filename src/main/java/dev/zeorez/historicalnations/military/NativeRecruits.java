package dev.zeorez.historicalnations.military;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.*;

/**
 * Reflection adapter for Villager Recruits 1.15.x (verified against 1.15.2). No Recruits type appears in
 * any HNC signature, so HNC loads and runs without the mod. Every call is on the logical server thread.
 */
public final class NativeRecruits {
    private NativeRecruits() {}
    private static final String P = "com.talhanation.recruits.";
    private static Boolean present;
    private static Class<?> recruitClass, workerClass, groupClass;
    private static MethodHandle owner, groupOf;
    private static final Map<EntityType<?>, Integer> COSTS = new HashMap<>();

    public static boolean present() {
        if (present == null) {
            boolean ok = false;
            if (net.minecraftforge.fml.ModList.get() != null && net.minecraftforge.fml.ModList.get().isLoaded("recruits")) {
                try {
                    recruitClass = Class.forName(P + "entities.AbstractRecruitEntity");
                    groupClass = Class.forName(P + "world.RecruitsGroup");
                    var lookup = MethodHandles.publicLookup();
                    owner = lookup.findVirtual(recruitClass, "getOwnerUUID", MethodType.methodType(UUID.class));
                    groupOf = lookup.findVirtual(recruitClass, "getGroup", MethodType.methodType(UUID.class));
                    try { workerClass = Class.forName("com.talhanation.workers.entities.AbstractWorkerEntity"); }
                    catch (ClassNotFoundException absent) { workerClass = null; }
                    ok = true;
                } catch (ReflectiveOperationException | LinkageError ex) {
                    com.mojang.logging.LogUtils.getLogger().warn("Villager Recruits is installed but its API did not match; military integration disabled", ex);
                }
            }
            present = ok;
        }
        return present;
    }

    public static boolean isRecruit(Entity e) { return e != null && present() && recruitClass.isInstance(e); }
    /** Workers extend AbstractRecruitEntity in 2.x; they are never soldiers. */
    public static boolean isWorker(Entity e) { return e != null && workerClass != null && workerClass.isInstance(e); }

    /** A soldier type: configured, registered, a Recruits subclass, and not a Workers profession. */
    public static boolean isMilitaryType(EntityType<?> type) {
        if (type == null || !present()) return false;
        var key = ForgeRegistries.ENTITY_TYPES.getKey(type);
        return key != null && militaryKeys().contains(key.toString());
    }
    public static boolean isMilitary(Entity e) { return e != null && isRecruit(e) && !isWorker(e) && isMilitaryType(e.getType()); }

    private static List<String> cachedKeys;
    private static List<? extends String> cachedConfig;
    public static List<String> militaryKeys() {
        var config = MilitaryConfig.CLASSES.get();
        if (cachedKeys != null && config == cachedConfig) return cachedKeys;
        var out = new ArrayList<String>();
        if (present()) for (var raw : config) {
            var key = ResourceLocation.tryParse(raw);
            if (key == null || !ForgeRegistries.ENTITY_TYPES.containsKey(key)) continue;
            var type = ForgeRegistries.ENTITY_TYPES.getValue(key);
            if (type == null || out.contains(key.toString())) continue;
            out.add(key.toString());
        }
        cachedConfig = config; cachedKeys = List.copyOf(out);
        return cachedKeys;
    }

    public static UUID ownerOf(Entity recruit) {
        if (!isRecruit(recruit)) return null;
        try { return (UUID) owner.invoke(recruit); } catch (Throwable t) { return null; }
    }
    public static UUID groupOf(Entity recruit) {
        if (!isRecruit(recruit)) return null;
        try { return (UUID) groupOf.invoke(recruit); } catch (Throwable t) { return null; }
    }

    /** Native hire cost of a type, read from a temporary, never-added instance. */
    public static int cost(ServerLevel level, EntityType<?> type) {
        return COSTS.computeIfAbsent(type, t -> {
            try {
                var e = t.create(level);
                if (e == null || !recruitClass.isInstance(e)) return -1;
                int value = (int) recruitClass.getMethod("getCost").invoke(e);
                e.discard();
                return value;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) { return -1; }
        });
    }
    public static void clearCostCache() { COSTS.clear(); }

    /** The configured native hiring currency (default emerald). */
    public static ItemStack currency() {
        try { return ((ItemStack) Class.forName(P + "FactionEvents").getMethod("getCurrency").invoke(null)).copy(); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ex) { return new ItemStack(net.minecraft.world.item.Items.EMERALD); }
    }
    public static int currencyCount(Player player) {
        var item = currency().getItem();
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            var stack = player.getInventory().getItem(i);
            if (stack.is(item)) n += stack.getCount();
        }
        return n;
    }

    static SimpleContainer inventory(Mob recruit) throws ReflectiveOperationException {
        return (SimpleContainer) recruit.getClass().getMethod("getInventory").invoke(recruit);
    }

    /** Returns a group of the player usable for new soldiers, creating one named after the nation if none exists. */
    static Object groupFor(ServerPlayer player, String name) throws ReflectiveOperationException {
        var manager = Class.forName(P + "RecruitEvents").getField("recruitsGroupsManager").get(null);
        var groups = (List<?>) manager.getClass().getMethod("getPlayerGroups", Player.class).invoke(manager, player);
        if (groups != null) for (var g : groups) {
            boolean removed = groupClass.getField("removed").getBoolean(g);
            boolean disabled = (boolean) groupClass.getMethod("isDisabled").invoke(g);
            if (!removed && !disabled) return g;
        }
        var group = groupClass.getConstructor(String.class, Player.class, int.class).newInstance(name, player, 0);
        manager.getClass().getMethod("addOrUpdateGroup", ServerLevel.class, ServerPlayer.class, groupClass)
                .invoke(manager, player.serverLevel(), player, group);
        return group;
    }
    static UUID groupId(Object group) throws ReflectiveOperationException {
        return (UUID) groupClass.getMethod("getUUID").invoke(group);
    }
    static boolean canPlayerRecruit(ServerPlayer player) throws ReflectiveOperationException {
        var manager = Class.forName(P + "RecruitEvents").getField("recruitsPlayerUnitManager").get(null);
        String team = player.getTeam() == null ? "" : player.getTeam().getName();
        return (boolean) manager.getClass().getMethod("canPlayerRecruit", String.class, UUID.class).invoke(manager, team, player.getUUID());
    }

    static void prepare(Mob recruit, Villager source) throws ReflectiveOperationException {
        recruitClass.getMethod("initSpawn").invoke(recruit);
        if (source != null) recruitClass.getMethod("applyVariantFromVillager", recruitClass, Villager.class).invoke(null, recruit, source);
    }
    static void followState(Mob recruit, int state) throws ReflectiveOperationException {
        recruitClass.getMethod("setFollowState", int.class).invoke(recruit, state);
    }
    /** Native payment and ownership: CommandEvents.handleRecruiting (charges the native currency, then hire()). */
    static boolean handleRecruiting(ServerPlayer player, Object group, Mob recruit) throws ReflectiveOperationException {
        var hire = Class.forName(P + "CommandEvents").getMethod("handleRecruiting", Player.class, groupClass, recruitClass, boolean.class);
        return (boolean) hire.invoke(null, player, group, recruit, false);
    }
    /** Native ownership without native payment (used only when HNC treasury funding is enabled). */
    static boolean hire(ServerPlayer player, Object group, Mob recruit) throws ReflectiveOperationException {
        return (boolean) recruitClass.getMethod("hire", Player.class, groupClass, boolean.class).invoke(recruit, player, group, false);
    }
    static void disband(Mob recruit, Player player) throws ReflectiveOperationException {
        recruitClass.getMethod("disband", Player.class, boolean.class, boolean.class).invoke(recruit, player, false, true);
    }
    /** Explicit, audited reassignment through the native owner, unit count and group bookkeeping. */
    static void reassign(Mob recruit, ServerPlayer to) throws ReflectiveOperationException {
        UUID previous = ownerOf(recruit);
        var events = Class.forName(P + "RecruitEvents");
        var units = events.getField("recruitsPlayerUnitManager").get(null);
        var groups = events.getField("recruitsGroupsManager").get(null);
        UUID oldGroup = groupOf(recruit);
        if (oldGroup != null) groups.getClass().getMethod("removeMember", UUID.class, UUID.class, ServerLevel.class)
                .invoke(groups, oldGroup, recruit.getUUID(), (ServerLevel) recruit.level());
        if (previous != null) units.getClass().getMethod("removeRecruits", UUID.class, int.class).invoke(units, previous, 1);
        recruitClass.getMethod("setOwnerUUID", Optional.class).invoke(recruit, Optional.of(to.getUUID()));
        units.getClass().getMethod("addRecruits", UUID.class, int.class).invoke(units, to.getUUID(), 1);
        var group = groupFor(to, oldGroupName(to));
        recruitClass.getMethod("setGroupUUID", UUID.class).invoke(recruit, groupId(group));
        groups.getClass().getMethod("addMember", UUID.class, UUID.class, ServerLevel.class)
                .invoke(groups, groupId(group), recruit.getUUID(), (ServerLevel) recruit.level());
    }
    private static String oldGroupName(ServerPlayer to) {
        var nation = dev.zeorez.historicalnations.core.WorldRegistry.get(to.server).getPlayerNation(to.getUUID());
        return nation.map(dev.zeorez.historicalnations.api.Nation::name).orElse(to.getGameProfile().getName());
    }

    /** Live Recruits factions (legacy data). Empty when the manager is not loaded. */
    static List<Object> legacyFactions() {
        try {
            var manager = Class.forName(P + "FactionEvents").getField("recruitsFactionManager").get(null);
            if (manager == null) return List.of();
            return new ArrayList<>((Collection<?>) manager.getClass().getMethod("getFactions").invoke(manager));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) { return List.of(); }
    }
}
