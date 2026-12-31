package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.api.*;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.gui.TravelNetwork;
import dev.zeorez.historicalnations.war.WarModels.WarSide;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.*;
import static dev.zeorez.historicalnations.core.WorldRegistry.require;

@Mod.EventBusSubscriber(modid="historical_nations")
public final class Travel {
    private static final ForgeConfigSpec.Builder CONFIG = new ForgeConfigSpec.Builder();
    public static final ForgeConfigSpec.BooleanValue ENABLED = CONFIG.define("internationalTravel",true);
    public static final ForgeConfigSpec.IntValue COOLDOWN = CONFIG.defineInRange("combatCooldownSeconds",15,0,600);
    private static final ForgeConfigSpec.BooleanValue NEW_TOWNS=CONFIG.define("defaultForeignTownAccess",false);
    private static final ForgeConfigSpec.BooleanValue NEW_NATIONS=CONFIG.define("defaultForeignNationAccess",false);
    private static final ForgeConfigSpec.LongValue NEW_PRICE=CONFIG.defineInRange("defaultTravelPrice",0L,0L,Long.MAX_VALUE);
    static Policy initial(boolean national){return new Policy((national?NEW_NATIONS:NEW_TOWNS).get(),NEW_PRICE.get(),"",0);}
    public static final ForgeConfigSpec SPEC = CONFIG.build();
    public record Policy(boolean open,long price,String currency,long revision) {
        void save(CompoundTag row) {
            row.putBoolean("SpawnPublic",open); row.putLong("SpawnPrice",price);
            row.putString("SpawnCurrency",currency); row.putLong("SpawnRevision",revision);
        }
        static Policy load(CompoundTag row) {
            return new Policy(row.getBoolean("SpawnPublic"),Math.max(0,row.getLong("SpawnPrice")),
                    row.getString("SpawnCurrency"),row.getLong("SpawnRevision"));
        }
    }
    public record Target(boolean national,UUID id) {}
    public record Offer(Target target, UUID nation, UUID home, UUID origin, SpawnPoint spawn, Policy policy, String status, long fee) {
        public boolean allowed() { return status.equals("PUBLIC") || status.equals("DOMESTIC"); }
        public String label() { return status + (allowed() ? fee==0 ? " · FREE" : " · "+fee+" "+policy.currency : ""); }
    }
    private record Quote(UUID nonce,Offer offer,long until) {}
    private static final Map<ServerPlayer,Quote> quotes=new WeakHashMap<>();
    public static UUID pending(ServerPlayer player) { var q=quotes.get(player);return q==null?null:q.nonce; }
    public static Policy policy(WorldRegistry d,Target t) {
        return d.travelPolicies.getOrDefault(t,new Policy(false,0,"",0));
    }
    public static Offer inspect(ServerPlayer p, Target t) {
        var d=WorldRegistry.get(p.server);
        UUID host=t.national ? d.getNationById(t.id).orElseThrow(()->new RuleViolation("unknown_nation")).id()
                : d.getTownNation(d.getTownById(t.id).orElseThrow(()->new RuleViolation("unknown_town")).id()).map(Nation::id).orElse(null);
        SpawnPoint sp=t.national?d.nationSpawn(t.id):d.townSpawn(t.id);
        if(sp==null && t.national) sp=d.townSpawn(d.getNationById(t.id).orElseThrow().capitalTown());
        UUID home=d.getPlayerTown(p.getUUID()).map(Town::id).orElse(null);
        UUID origin=d.getPlayerNation(p.getUUID()).map(Nation::id).orElse(null);
        Policy policy=policy(d,t);
        if(policy.currency.isEmpty()) policy=new Policy(policy.open,policy.price,d.ledger.market.official(host),policy.revision);
        boolean local=(!t.national && t.id.equals(home)) || (host!=null && host.equals(origin));
        String status=local?"DOMESTIC":policy.open && ENABLED.get() && home!=null?"PUBLIC":"PRIVATE";
        if(sp==null) status="NO SPAWN";
        else if(dev.zeorez.historicalnations.property.Justice.barred(p,d,sp.chunkLocation())) status="OUTLAWED";
        else {
            var occupation=d.wars.occupationAt(sp.chunkLocation());
            var claim=d.territory(sp.chunkLocation());
            for(var w:d.wars.ongoingWars()) {
                WarSide side=w.independentDefenderTown && w.primaryDefenderId.equals(home)?WarSide.DEFENDER:w.sideOfNation(origin);
                if(side==null) continue;
                if(w.sideOfNation(host)==side.opposite() ||
                    (w.independentDefenderTown && claim!=null && w.primaryDefenderId.equals(claim.town()) && side==WarSide.ATTACKER) ||
                    (occupation!=null && w.sideOfNation(occupation.occupyingNationId())==side.opposite())) {
                    status="BLOCKED — WAR"; break;
                }
            }
        }
        long effectiveFee = local ? 0L : policy.price;
        if (!local && effectiveFee > 0L) {
            double hostTrade = host == null ? 0.0 : dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(d, host)
                    .value(dev.zeorez.historicalnations.ideology.ModifierType.TRADE_EFFICIENCY);
            double origTrade = origin == null ? 0.0 : dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(d, origin)
                    .value(dev.zeorez.historicalnations.ideology.ModifierType.TRADE_EFFICIENCY);
            double avg = (hostTrade + origTrade) * 0.5;
            if (Math.abs(avg) >= 1e-6) {
                effectiveFee = Math.max(1L, Math.round(effectiveFee * Math.max(0.65, Math.min(1.40, 1.0 - avg))));
            }
        }
        return new Offer(t,host,home,origin,sp,policy,status,effectiveFee);
    }
    public static Policy settings(ServerPlayer p,boolean national,Boolean open,Long amount,String code,Long expected) {
        var d=WorldRegistry.get(p.server); var home=d.home(p.getUUID());
        boolean allowed = national
                ? dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageInterior(d, d.country(p.getUUID()), p.getUUID())
                : (home.mayor().equals(p.getUUID()) || p.getUUID().equals(d.deputy(home.id())));
        require(allowed, national?"leader_only":"mayor_only");
        Target t=new Target(national,national?d.country(p.getUUID()).id():home.id());
        var old=policy(d,t); require(expected==null || expected==old.revision,"travel_changed");
        long price=amount==null?old.price:amount; require(price>=0,"bad_amount");
        String currency=amount==null?old.currency:Banking.get(p.server).currency(code==null?
                d.ledger.market.official(d.getPlayerNation(p.getUUID()).map(Nation::id).orElse(null)):code);
        var result=new Policy(open==null?(amount==null?!old.open:old.open):open,price,currency,old.revision+1);
        d.travelPolicies.put(t,result); d.setDirty();return result;
    }
    /** Applies a validated legislative Foreign Travel Law without altering wartime travel blocks. */
    public static Policy setNationalPolicyByLaw(WorldRegistry d, UUID nationId, Boolean open, Long amount, String code) {
        Target t = new Target(true, nationId);
        var old = policy(d, t);
        long price = amount == null ? old.price : amount;
        require(price >= 0, "bad_amount");
        String resolvedCurrency = (code == null || code.isBlank())
                ? (old.currency.isBlank() ? d.officialNationCurrency(nationId) : old.currency)
                : d.resolveCurrencyCode(code);
        var result = new Policy(open == null ? old.open : open, price, resolvedCurrency, old.revision + 1);
        d.travelPolicies.put(t, result);
        d.setDirty();
        return result;
    }
    @SubscribeEvent public static void damage(LivingDamageEvent event) {
        if(event.getAmount()<=0 || !(event.getEntity() instanceof ServerPlayer victim)) return;
        tag(victim);
        if(event.getSource().getEntity() instanceof ServerPlayer attacker) tag(attacker);
    }
    public static void tag(ServerPlayer p) {
        p.getPersistentData().putLong("HncTravelAfter",System.currentTimeMillis()+1000L*COOLDOWN.get());
    }
    private static Offer validate(ServerPlayer p,Target t,TownTerritories land) throws CommandSyntaxException {
        Offer o=inspect(p,t); require(o.spawn!=null,"no_spawn");
        require(!o.status.startsWith("BLOCKED"),"travel_war");
        require(!o.status.equals("OUTLAWED"),"outlaw_travel");require(o.allowed(),"spawn_restricted");
        var d=WorldRegistry.get(p.server);
        require(p.getPersistentData().getLong("HncTravelAfter")<=System.currentTimeMillis() &&
            d.wars.activeFlags().stream().noneMatch(f->f.attackerPlayerId.equals(p.getUUID()) ||
                f.chunk.equals(TownTerritories.location(p))),"travel_combat");
        land.validateDestination(p,t,o.spawn); return o;
    }
    public static boolean request(ServerPlayer p,Target t)throws CommandSyntaxException {
        quotes.remove(p);var land=new TownTerritories(p.server);var o=validate(p,t,land);
        if(o.fee==0){land.finishTravel(p,o.spawn);return true;}
        UUID nonce=UUID.randomUUID();
        quotes.put(p,new Quote(nonce,o,System.currentTimeMillis()+60000L));
        TravelNetwork.prompt(p,nonce,t,o);return false;
    }
    public static void confirm(ServerPlayer p,UUID nonce)throws CommandSyntaxException {
        var q=quotes.get(p);
        require(q!=null && q.nonce.equals(nonce) && q.until>=System.currentTimeMillis(),"travel_changed");
        quotes.remove(p);var land=new TownTerritories(p.server);var o=validate(p,q.offer.target,land);
        require(o.equals(q.offer),"travel_changed");
        Banking.get(p.server).travelPayment(p,o.target,o.fee,o.policy.currency,()->land.finishTravel(p,o.spawn));
    }
}
