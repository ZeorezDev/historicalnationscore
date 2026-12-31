package dev.zeorez.hntests;

import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.geography.Geography;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.map.BulkClaim;
import dev.zeorez.historicalnations.property.Justice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.level.BlockEvent;
import static dev.zeorez.hntests.PrototypeServerTest.check;

/** Town jails and outlaws through the real command tree, Forge events and a server restart. */
final class JusticeTest {
    private static final int CITY = 788886;

    /** Whether a command typed by the player really ran. Forge also returns 1 for a cancelled command, so look for its output. */
    private static boolean dispatch(ServerPlayer p, String command) {
        boolean[] answered = {false};
        var output = new net.minecraft.commands.CommandSource() {
            public void sendSystemMessage(net.minecraft.network.chat.Component message) { answered[0] = true; }
            public boolean acceptsSuccess() { return true; }
            public boolean acceptsFailure() { return false; }
            public boolean shouldInformAdmins() { return false; }
        };
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withSource(output).withPermission(0), command);
        return answered[0];
    }
    private static boolean cancelled(net.minecraftforge.eventbus.api.Event event) { return MinecraftForge.EVENT_BUS.post(event); }
    private static Territory.Location at(ServerPlayer p) { return TownTerritories.location(p); }
    private static void restricted(PrototypeServerTest.Suite s, ServerPlayer p, boolean expected) {
        var level = s.server.overworld();
        // Far from any claim, so only the sentence can refuse.
        var pos = new BlockPos(p.getBlockX() + 4000, 100, p.getBlockZ());
        var stone = Blocks.STONE.defaultBlockState();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var cow = EntityType.COW.create(level);
        check(cancelled(new BlockEvent.BreakEvent(level, pos, stone, p)) == expected, "break " + expected);
        check(cancelled(new BlockEvent.EntityPlaceEvent(net.minecraftforge.common.util.BlockSnapshot.create(level.dimension(), level, pos), stone, p)) == expected, "place " + expected);
        check(cancelled(new PlayerInteractEvent.LeftClickBlock(p, pos, Direction.UP, PlayerInteractEvent.LeftClickBlock.Action.START)) == expected, "hit " + expected);
        check(cancelled(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit)) == expected, "use block " + expected);
        check(cancelled(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND)) == expected, "use item " + expected);
        check(cancelled(new AttackEntityEvent(p, cow)) == expected, "attack " + expected);
        check(cancelled(new LivingAttackEvent(p, level.damageSources().starve(), 1)) == expected, "starvation " + expected);
        check(dispatch(p, "town list") != expected, "command " + expected);
        check(!cancelled(new net.minecraftforge.event.ServerChatEvent(p, "hello", net.minecraft.network.chat.Component.literal("hello"))), "chat stays open");
    }

    static void run(PrototypeServerTest.Suite s, String phase) throws Exception {
        var data = WorldRegistry.get(s.server);
        var book = data.justice;
        var a = s.a; var b = s.b; var c = s.c; var d = s.d;
        var level = s.server.overworld();
        var city = Geography.get(s.server).atlas().byId(CITY);
        int cx = city.x() >> 4, cz = city.z() >> 4, y = 80;
        double jx = (cx << 4) + 20.5, z = (cz << 4) + 8.5;

        if (phase.equals("justiceRestart")) {
            Town town = data.home(a.getUUID());
            var kept = book.sentence(c.getUUID());
            check(kept != null && kept.town.equals(town.id()) && kept.reason.equals("theft of bread")
                    && kept.remainingMillis() > 25 * 60_000L && kept.remainingMillis() < 30 * 60_000L - 2_000L,
                    "sentence survived the restart and ran while the prisoner was offline");
            check(book.isOutlaw(town.id(), b.getUUID()), "outlaw survived the restart");
            c.setPos(jx + 500, y, z);
            Justice.enforce(c);
            check(at(c).x() == cx + 1 && at(c).z() == cz, "rejoining returns the prisoner to the cell");
            restricted(s, c, true);
            // Logged in inside the forbidden town: no known position outside it.
            b.setPos((cx << 4) + 8.5, y, z);
            Justice.enforce(b);
            check(data.territory(at(b)) == null, "outlaw inside at login is moved out");
            // A jail that disappears frees its prisoners.
            a.setPos(jx, y, z);
            s.command(a, "plot set type public", "updated");
            Justice.enforce(c);
            check(book.sentence(c.getUUID()) == null, "closed jail releases");
            restricted(s, c, false);
            s.command(a, "town disband", "town_disbanded");
            check(!book.isOutlaw(town.id(), b.getUUID()), "disbanded town forgets its outlaws");
            return;
        }

        GoldCosts.giveGold(a, 400);
        a.setPos((cx << 4) + 8.5, y, z);
        s.found(a, city.name());
        Town town = data.home(a.getUUID());
        s.command(a, "town setspawn", "town_spawn_set");
        s.command(a, "town invite HnCem", "invited");
        s.command(c, "town accept " + town.name(), "town_joined");
        s.command(c, "town jail HnBora 5", "!mayor_only");
        s.command(c, "town outlaw add HnBora", "!mayor_only");
        s.command(a, "town jail HnCem 5", "!jail_missing");
        a.setPos(jx, y, z);
        s.command(a, "town claim", "land_claimed");
        s.command(a, "town jail setspawn", "!jail_plot");
        s.command(a, "plot set type jail", "updated");
        s.command(a, "town jail setspawn", "jail_spawn_set");

        // Who can be jailed.
        s.command(a, "town jail HnAlice 5", "!jail_official");
        s.command(a, "town jail HnCem 999999", "!jail_time");
        s.command(a, "town jail HnBora 5", "!jail_absent");
        b.setPos(jx + 500, y, z);
        try {
            Justice.jail(s.server, a.getUUID(), b.getGameProfile(), b, 5, "");
            throw new AssertionError("jailed a foreigner outside the town");
        } catch (RuleViolation expected) { check(expected.getMessage().equals("jail_absent"), expected.getMessage()); }
        s.server.getPlayerList().op(d.getGameProfile());
        s.command(a, "town jail HnDeniz 5", "!justice_operator");
        s.command(a, "town outlaw add HnDeniz", "!justice_operator");
        s.server.getPlayerList().deop(d.getGameProfile());

        // A foreigner caught on town land, and early release.
        b.setPos((cx << 4) + 3.5, y, z);
        Justice.jail(s.server, a.getUUID(), b.getGameProfile(), b, 5, "");
        check(at(b).x() == cx + 1, "moved to the cell");
        s.command(a, "town unjail HnCem", "!not_jailed");
        s.command(a, "town unjail HnBora", "jail_pardoned");
        Justice.enforce(b);
        check(book.sentence(b.getUUID()) == null && at(b).x() == cx, "released at the town spawn");

        // A citizen, jailed while offline.
        c.setPos(jx + 900, y, z);
        restricted(s, c, false);
        s.command(a, "town jail HnCem 30 theft of bread", "jailed");
        s.command(a, "town jail HnCem 5", "!already_jailed");
        Justice.enforce(c);
        check(at(c).x() == cx + 1 && at(c).z() == cz, "citizen in the cell");
        c.setPos(jx + 3, y, z + 2);
        Justice.enforce(c);
        check(c.getX() == jx + 3, "free to walk inside the plot");
        c.setPos(jx + 16, y, z);
        Justice.enforce(c);
        check(at(c).x() == cx + 1, "leaving the plot is undone");
        restricted(s, c, true);
        restricted(s, a, false);
        dispatch(c, "town leave");
        check(data.getPlayerTown(c.getUUID()).isPresent(), "typed command had no effect");
        check(!OfficeActions.LEAVE.perform(c, town.id(), false, "").success(), "town panel refuses prisoners");
        check(BulkClaim.handle(c, new BulkClaim.Request(1, false, 0, new long[]{0})).message().toString().contains("jail_denied"), "map refuses prisoners");
        check(data.getPlayerTown(c.getUUID()).isPresent(), "prisoner is still a citizen");

        // Outlaws.
        s.command(a, "town outlaw add HnCem", "!outlaw_citizen");
        s.command(a, "town invite HnBora", "invited");
        s.command(a, "town outlaw add HnBora", "outlaw_added");
        s.command(a, "town outlaw add HnBora", "!already_outlaw");
        s.command(b, "town accept " + town.name(), "!no_invitation");
        s.command(a, "town invite HnBora", "!outlaw_invite");
        b.setPos((cx << 4) - 2.5, y, z);
        Justice.enforce(b);
        check(b.getX() == (cx << 4) - 2.5, "free outside the border");
        b.setPos((cx << 4) + 2.5, y, z);
        Justice.enforce(b);
        check(b.getX() == (cx << 4) - 2.5, "sent back to the last position outside");
        data.putTownSpawn(town.id(), new SpawnPoint(level.dimension().location(), (cx << 4) + 8.5, y, z, 0, 0));
        check(dispatch(a, "town spawn toggle"), "public spawn");
        s.command(b, "town spawn " + town.name(), "!outlaw_travel");
        s.command(a, "town outlaw remove HnBora", "outlaw_removed");
        s.command(a, "town outlaw remove HnBora", "!not_outlaw");
        b.setPos((cx << 4) + 2.5, y, z);
        Justice.enforce(b);
        check(b.getX() == (cx << 4) + 2.5, "pardoned outlaw may enter");
        s.command(a, "town outlaw add HnBora", "outlaw_added");
        s.server.saveEverything(false, true, false);
    }
}
