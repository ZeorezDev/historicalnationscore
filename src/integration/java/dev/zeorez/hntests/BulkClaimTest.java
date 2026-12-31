package dev.zeorez.hntests;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.Territory.Location;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.geography.Geography;
import dev.zeorez.historicalnations.map.BulkClaim;
import dev.zeorez.historicalnations.map.MapModels;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI;
import xaero.pac.common.claims.tracker.api.IClaimsManagerListenerAPI;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.config.ServerConfig;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/** Multi-chunk purchases from the world map: quote, agreed price, limits, races and complete rollback. */
final class BulkClaimTest {
    private static long[] box(int x0, int z0, int x1, int z1) {
        long[] out = new long[(x1 - x0 + 1) * (z1 - z0 + 1)];
        int i = 0;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) out[i++] = MapModels.packChunk(x, z);
        return out;
    }
    private static BulkClaim.Result ask(ServerPlayer p, boolean confirm, long price, long... chunks) {
        return BulkClaim.handle(p, new BulkClaim.Request(1, confirm, price, chunks));
    }
    private static void refused(BulkClaim.Result r, String key) {
        String actual = r.message().getContents() instanceof TranslatableContents t ? t.getKey() : r.message().getString();
        check(r.stage() == BulkClaim.Stage.ERROR && actual.equals("historical_nations." + key), "expected " + key + ", got " + r.stage() + " " + actual);
    }

    static void run(PrototypeServerTest.Suite s) throws CommandSyntaxException {
        var a = s.a;
        var dim = Level.OVERWORLD.location();
        var claims = OpenPACServerAPI.get(s.server).getServerClaimsManager();
        var data = WorldRegistry.get(s.server);
        var city = Geography.get(s.server).atlas().byId(788886);
        GoldCosts.giveGold(a, 2);
        a.setPos(city.x(), 80, city.z());
        s.found(a, city.name());
        check(GoldCosts.countGold(a) == 0, "only the founding price is spent");
        var town = data.getPlayerTown(a.getUUID()).orElseThrow();
        int x = city.x() >> 4, z = city.z() >> 4;
        s.checkCount(a, 1);
        a.setPos(city.x() + 4000, 80, city.z());                              // the map works from anywhere

        // Somebody without a town.
        check(ask(s.b, false, 0, box(x + 1, z, x + 1, z)).stage() == BulkClaim.Stage.ERROR, "no town, no quote");

        // A quote of 3 x 2 free chunks, the town's own chunk and one far away. Nothing changes.
        var wanted = new java.util.ArrayList<Long>();
        for (long c : box(x, z, x + 3, z + 1)) wanted.add(c);
        wanted.add(MapModels.packChunk(x + 20, z));
        var quote = ask(a, false, 0, wanted.stream().mapToLong(Long::longValue).toArray());
        check(quote.stage() == BulkClaim.Stage.QUOTE && quote.chunks().length == 7 && quote.skipped() == 2 && quote.price() == 7 && quote.gold() == 0,
                "quote " + quote);
        s.checkCount(a, 1);

        // Not enough gold, then a price the player did not agree to.
        GoldCosts.giveGold(a, 6);
        refused(ask(a, true, 7, quote.chunks()), "insufficient_gold");
        GoldCosts.giveGold(a, 4);
        refused(ask(a, true, 5, quote.chunks()), "bulk_changed");
        refused(ask(a, true, 7, wanted.stream().mapToLong(Long::longValue).toArray()), "bulk_changed");
        check(GoldCosts.countGold(a) == 10, "refusals are free");
        s.checkCount(a, 1);

        // Another player takes one of the quoted chunks before the answer.
        claims.claim(dim, s.b.getUUID(), -1, x + 2, z, false);
        refused(ask(a, true, 7, quote.chunks()), "bulk_changed");
        check(GoldCosts.countGold(a) == 10, "lost race is free");
        claims.unclaim(dim, x + 2, z);

        // A failure in the middle of the purchase undoes all of it, whether OPAC loses a chunk or throws.
        for (boolean thrown : new boolean[]{false, true}) {
            var last = quote.chunks()[4];
            int fx = MapModels.unpackChunkX(last), fz = MapModels.unpackChunkZ(last);
            boolean[] armed = {true};
            claims.getTracker().register(new IClaimsManagerListenerAPI() {
                @Override public void onWholeRegionChange(ResourceLocation d, int rx, int rz) {}
                @Override public void onDimensionChange(ResourceLocation d) {}
                @Override public void onChunkChange(ResourceLocation d, int cx, int cz, IPlayerChunkClaimAPI claim) {
                    if (!armed[0] || claim == null || cx != fx || cz != fz) return;
                    armed[0] = false;
                    if (thrown) throw new IllegalStateException("simulated claim failure");
                    claims.unclaim(d, cx, cz);
                }
            });
            refused(ask(a, true, 7, quote.chunks()), thrown ? "bulk_changed" : "land_changed");
            check(!armed[0], "failure was reached");
            check(GoldCosts.countGold(a) == 10, "failed purchase costs nothing");
            for (long c : quote.chunks()) {
                var pos = new Location(dim, MapModels.unpackChunkX(c), MapModels.unpackChunkZ(c));
                check(claims.get(dim, pos.x(), pos.z()) == null && data.territory(pos) == null, "left over claim " + pos);
            }
            s.checkCount(a, 1);
        }

        // The purchase.
        var done = ask(a, true, 7, quote.chunks());
        check(done.stage() == BulkClaim.Stage.DONE && done.gold() == 3 && GoldCosts.countGold(a) == 3, "exactly the quoted price");
        s.checkCount(a, 8);
        for (long c : quote.chunks()) {
            var link = data.territory(new Location(dim, MapModels.unpackChunkX(c), MapModels.unpackChunkZ(c)));
            check(link != null && link.town().equals(town.id()) && link.paidGold() == 1, "linked chunk");
        }
        refused(ask(a, true, 7, quote.chunks()), "bulk_none");                // a repeated packet buys nothing
        refused(ask(a, false, 0, box(x + 30, z, x + 31, z)), "bulk_none");
        check(GoldCosts.countGold(a) == 3, "repeat is free");

        // Town level limit (Settlement=16 vs Metropolis=5000), >500 claims under default OPAC limit,
        // personal OPAC cap protection, explicit OPAC cap when auto-capacity is disabled, and downgrade protection.
        GoldCosts.giveGold(a, 530);
        int level1Limit0 = TerritoryConfig.CLAIM_LIMIT_LEVEL_1.get(), opac0 = ServerConfig.CONFIG.maxPlayerClaims.get();
        boolean grantOpac0 = TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.get();
        check(level1Limit0 == 16 && TerritoryConfig.CLAIM_LIMIT_LEVEL_5.get() == 5000 && grantOpac0,
                "default level 1, metropolis limits, and auto OPAC town capacity");
        var reviewer = s.player("HnBulkJudge");
        s.server.getPlayerList().op(reviewer.getGameProfile());
        try {
            // Level 1 Settlement has 8 chunks and limit 16 -> requesting 9 more is refused.
            refused(ask(a, false, 0, box(x, z + 2, x + 8, z + 2)), "bulk_town_limit");

            // Promoting to Level 5 Metropolis unlocks massive claim limit (5000) EVEN with default OPAC maxPlayerClaims=500!
            data.evaluate(reviewer, town.id(), 0,
                    new dev.zeorez.historicalnations.core.CityEvaluation.Draft(30, 20, 20, 20, 10, 5, 5, "", "", "Metropolis"));
            check(data.townClaimLimit(town.id()) == 5000, "metropolis claim limit");
            check(opac0 == 500 && claims.getPlayerFullClaimLimit(a) >= 5500, "OPAC full claim limit expanded for metropolis");

            // Claim 520 more chunks via bulk claim (total 528 > OPAC default 500!) + 1 single /town claim (total 529)!
            for (long[] batch : new long[][]{
                    box(x, z + 2, x + 19, z + 11),   // 200 -> 208
                    box(x, z + 12, x + 19, z + 21),  // 200 -> 408
                    box(x, z + 22, x + 19, z + 27)   // 120 -> 528 (> 500 OPAC default!)
            }) {
                var q = ask(a, false, 0, batch);
                check(q.stage() == BulkClaim.Stage.QUOTE && q.chunks().length == batch.length, "batch quote " + q);
                var d = ask(a, true, q.price(), q.chunks());
                check(d.stage() == BulkClaim.Stage.DONE, "batch done " + d);
            }
            s.checkCount(a, 528);
            a.setPos(x * 16 + 8, 80, (z + 28) * 16 + 8);
            s.command(a, "town claim", "land_claimed");
            s.checkCount(a, 529);
            var mayorCfg = xaero.pac.common.server.ServerData.from(s.server).getPlayerConfigManager().getLoadedConfig(a.getUUID());
            check(!xaero.pac.common.server.player.config.util.ServerPlayerConfigUtils.isOverClaimLimit(mayorCfg),
                    "metropolis mayor with 529 claims is NOT over OPAC claim limit");

            // Personal (non-town) OPAC claims still respect OPAC's base maxPlayerClaims (cannot exploit town bonus).
            ServerConfig.CONFIG.maxPlayerClaims.set(1);
            var p1 = claims.tryToClaim(dim, a.getUUID(), -1, dim, x + 40, z, x + 40, z, false);
            check(p1.getResultType() == xaero.pac.common.claims.result.api.ClaimResult.Type.SUCCESSFUL_CLAIM, "1st personal claim allowed");
            var p2 = claims.tryToClaim(dim, a.getUUID(), -1, dim, x + 41, z, x + 41, z, false);
            check(p2.getResultType() != xaero.pac.common.claims.result.api.ClaimResult.Type.SUCCESSFUL_CLAIM, "2nd personal claim blocked by base OPAC cap");
            claims.unclaim(dim, x + 40, z);
            ServerConfig.CONFIG.maxPlayerClaims.set(opac0);

            // When auto-capacity is disabled, OPAC maxPlayerClaims caps town claims again (529 >= 500 -> CLAIM_LIMIT_REACHED).
            TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.set(false);
            var blockedByOpac = ask(a, false, 0, box(x + 1, z + 28, x + 1, z + 28));
            check(blockedByOpac.stage() == BulkClaim.Stage.ERROR, "disabled auto-capacity restores OPAC cap");
            TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.set(true);

            // Downgrading keeps all 529 existing chunks intact and protected, while blocking any further town claiming.
            data.evaluate(reviewer, town.id(), 1,
                    new dev.zeorez.historicalnations.core.CityEvaluation.Draft(10, 10, 10, 10, 10, 1, 3, "", "", "Downgraded"));
            s.checkCount(a, 529);
            check(!xaero.pac.common.server.player.config.util.ServerPlayerConfigUtils.isOverClaimLimit(mayorCfg),
                    "downgraded mayor keeps OPAC protection on existing 529 chunks");
            refused(ask(a, false, 0, box(x + 1, z + 28, x + 1, z + 28)), "bulk_town_limit");
        } finally {
            TerritoryConfig.CLAIM_LIMIT_LEVEL_1.set(level1Limit0);
            TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.set(grantOpac0);
            ServerConfig.CONFIG.maxPlayerClaims.set(opac0);
        }
        LogUtils.getLogger().info("HN BULK CLAIM VERIFIED");
    }

    // ---- one real client, see BulkClaimClientTest ------------------------------------------------------------------
    private static int stage;
    static boolean network(MinecraftServer server) {
        var a = server.getPlayerList().getPlayerByName("HnNetA");
        if (stage == 2 && a == null) {
            var id = net.minecraft.core.UUIDUtil.createOfflinePlayerUUID("HnNetA");
            var town = WorldRegistry.get(server).getPlayerTown(id).orElseThrow();
            int n = WorldRegistry.get(server).territoryLocations(town.id()).size();
            LogUtils.getLogger().info(n == 10 ? "HN INTEGRATION PASS bulkNetwork" : "HN INTEGRATION FAIL bulkNetwork: " + n + " chunks");
            return true;
        }
        if (a == null) return false;
        try {
            if (stage == 0) {
                var suite = new PrototypeServerTest.Suite(server);
                var city = Geography.get(server).atlas().byId(788886);
                a.teleportTo(server.overworld(), city.x() + .5, 120, city.z() + .5, 0, 0);
                a.setNoGravity(true);
                GoldCosts.giveGold(a, 22);
                suite.found(a, city.name());
                stage = 1;
            } else if (stage == 1 && server.getTickCount() % 60 == 0) {
                a.sendSystemMessage(net.minecraft.network.chat.Component.literal("HN_BULK_START"));
                stage = 2;
            }
        } catch (CommandSyntaxException loading) {
            if (server.getTickCount() > 6000) throw new IllegalStateException(loading);
        }
        return false;
    }
}
