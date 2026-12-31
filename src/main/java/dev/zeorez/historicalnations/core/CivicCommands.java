package dev.zeorez.historicalnations.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraftforge.event.entity.player.PlayerEvent;
import dev.zeorez.historicalnations.gui.PanelNetwork;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import dev.zeorez.historicalnations.api.Nation;
import net.minecraft.nbt.CompoundTag;
import java.util.*;
import static net.minecraft.commands.Commands.*;
import static dev.zeorez.historicalnations.core.Politics.*;

public final class CivicCommands {
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer p) {
            var w=WorldRegistry.get(p.server);
            child(w.politics.root,"lastSeen").putLong(p.getUUID().toString(),System.currentTimeMillis());
            child(w.politics.root,"playtime").putInt(p.getUUID().toString(),p.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)));
            w.setDirty();
        }
    }
    private static LiteralArgumentBuilder<CommandSourceStack> page(String name,View view) {
        return literal(name).executes(ctx->PanelNetwork.open(ctx.getSource().getPlayerOrException(),view,null)?1:0);
    }
    private static LiteralArgumentBuilder<CommandSourceStack> action(String name,String op,boolean value) {
        var branch=literal(name);
        if(value) branch.then(argument("value",StringArgumentType.greedyString()).executes(c->
                run(c.getSource().getPlayerOrException(),op,StringArgumentType.getString(c,"value"))));
        else branch.executes(c->run(c.getSource().getPlayerOrException(),op,""));
        return branch;
    }
    public static void register(CommandDispatcher<CommandSourceStack> d) {
        var p = literal("politics").executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            if (dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                    sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, null)) return 1;
            return PanelNetwork.open(sp, View.GOVERNMENT, null) ? 1 : 0;
        });
        p.then(literal("overview").executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            if (dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                    sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, null)) return 1;
            return PanelNetwork.open(sp, View.GOVERNMENT, null) ? 1 : 0;
        }));
        p.then(literal("ideology").executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            if (dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                    sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.IDEOLOGY_SELECTOR, null)) return 1;
            return PanelNetwork.open(sp, View.GOVERNMENT, null) ? 1 : 0;
        }));
        p.then(literal("policies").executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            if (dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                    sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.POLICIES, null)) return 1;
            return PanelNetwork.open(sp, View.GOVERNMENT, null) ? 1 : 0;
        }));
        p.then(action("preference", "preference", true));
        p.then(action("policy", "policy", true));
        for(String v:List.of("info","government")) p.then(literal(v).executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            if (dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                    sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.OVERVIEW, null)) return 1;
            return PanelNetwork.open(sp, View.GOVERNMENT, null) ? 1 : 0;
        }));
        p.then(literal("stations").executes(c->{
            var player=c.getSource().getPlayerOrException();var w=WorldRegistry.get(player.server);
            var town=w.getPlayerTown(player.getUUID()).orElse(null);
            if(town==null || !PollingBlocks.manager(player,town.id()))return 0;
            var list=PollingBlocks.stations(w,town.id());
            for(String k:list.getAllKeys()){
                var station=list.getCompound(k);var pos=net.minecraft.core.BlockPos.of(station.getLong("position"));
                player.sendSystemMessage(Component.literal((station.getBoolean("box")?"Ballot box":"Polling desk")+" / "+station.getString("dimension")+" / "+pos.toShortString()));
            }
            return 1;
        }));
        p.then(page("parties",View.PARTIES));
        var party=buildPartyBranch("party");
        p.then(party);
        d.register(buildPartyBranch("party"));
        for(String v:List.of("setup","reform","official","heir","appoint","abdicate","resign")) {
            var br = action(v,v,!v.equals("resign") && !v.equals("abdicate"));
            if (v.equals("setup") || v.equals("reform")) {
                br.executes(ctx -> {
                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                    return dev.zeorez.historicalnations.ideology.IdeologyNetwork.openOnClient(
                            sp, dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode.IDEOLOGY_SELECTOR, null) ? 1 : 0;
                });
            }
            p.then(br);
        }
        p.then(action("resign","resign",true));
        var admin=page("admin",View.POLITICS_ADMIN).requires(src->src.hasPermission(3));
        admin.then(page("election",View.POLITICS_ADMIN)).then(page("government",View.POLITICS_ADMIN));
        for(String v:List.of("approve","cancel","audit","start","inactive")) admin.then(action(v,"admin "+v,true));
        p.then(admin); d.register(p);
        var election=page("election",View.BALLOT);
        registerElection(election,false);
        var municipal=page("municipal",View.LOCAL_BALLOT);
        registerElection(municipal,true);
        municipal.then(action("enable","local enable",false)).then(action("transfer","local transfer",false));
        election.then(municipal); d.register(election);
    }
    private static void registerElection(LiteralArgumentBuilder<CommandSourceStack> base,boolean local) {
        String prefix=local?"local ":"";
        View ballot=local?View.LOCAL_BALLOT:View.BALLOT;
        for(String v:List.of("info","candidates","calendar")) base.then(page(v,ballot));
        for(String v:List.of("results","history")) base.then(page(v,local?View.LOCAL_RESULTS:View.RESULTS));
        base.then(action("run",prefix+"run",false).then(argument("statement",StringArgumentType.greedyString())
                .executes(c->run(c.getSource().getPlayerOrException(),prefix+"run",StringArgumentType.getString(c,"statement")))));
        base.then(literal("vote").executes(c->{c.getSource().sendSuccess(()->Component.translatable("hn.poll.visit"),false);return 1;}));
    }
    private static int run(ServerPlayer p,String op,String value) {
        try {
            check(PoliticsConfig.ENABLED.get(),"Politics disabled.");
            check(value.length()<=256 && value.chars().noneMatch(Character::isISOControl),"Invalid input.");
            var w=WorldRegistry.get(p.server);
            var book=w.politics;
            UUID actor=p.getUUID();
            long now=System.currentTimeMillis();
            if(op.startsWith("admin ")) {
                check(p.hasPermissions(3),"Administrator required.");
                admin(p,w,op.substring(6),value);
            } else if(op.startsWith("local ")) {
                check(PoliticsConfig.ELECTIONS.get() && PoliticsConfig.LOCAL.get(),"Municipal elections disabled.");
                var town=w.home(actor);
                var states=child(book.root,"municipal");
                var s=states.getCompound(town.id().toString());
                if(op.equals("local enable")) {
                    check(town.mayor().equals(actor) && !states.contains(town.id().toString()),"Only the mayor can enable a new municipal ballot.");
                    start(s,now); states.put(town.id().toString(),s);
                } else if(op.equals("local transfer")) {
                    check(town.mayor().equals(actor) && s.hasUUID("pendingMayor"),"No pending mayor transfer.");
                    w.transferMayor(actor,s.getUUID("pendingMayor")); s.remove("pendingMayor");
                } else election(p,w,town.id(),true,s,op.substring(6),value,now);
            } else {
                var n=w.country(actor);
                if(op.startsWith("party ")) {
                    book.party(n,actor,op.substring(6),value);
                    var myParty = book.partyOf(n.id(), actor);
                    if (myParty != null) {
                        dev.zeorez.historicalnations.party.PartyBrandingNetwork.broadcastPartyBrandingUpdate(p.server, n.id(), myParty);
                    }
                }
                else if(op.equals("run")) election(p,w,n.id(),false,book.requireOffice(n.id()),op,value,now);
                else if(op.equals("preference")) {
                    dev.zeorez.historicalnations.ideology.PoliticalMetricsEngine.setPlayerPreference(w, n.id(), actor, value.trim());
                }
                else if(op.equals("policy")) {
                    String[] parts = value.trim().split("\\s+", 2);
                    check(parts.length == 2, "Usage: /politics policy <DOMAIN> <OPTION>");
                    var dom = dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.parse(parts[0]);
                    String res = dev.zeorez.historicalnations.ideology.PoliticalReformService.enactOrProposePolicy(
                            p.server, w, n, actor, false, dom, parts[1]);
                    p.sendSystemMessage(Component.literal("Policy result: " + res));
                }
                else government(p,w,n,op,value,now);
            }
            w.setDirty();
            p.sendSystemMessage(Component.literal("Political register updated."));
            return 1;
        } catch(IllegalArgumentException | RuleViolation ex) {
            p.sendSystemMessage(Component.literal(ex.getMessage()==null?"Invalid selection.":ex.getMessage()));
            return 0;
        }
    }
    private static LiteralArgumentBuilder<CommandSourceStack> buildPartyBranch(String rootLiteral) {
        var branch = literal(rootLiteral).executes(c -> {
            ServerPlayer sp = c.getSource().getPlayerOrException();
            WorldRegistry w = WorldRegistry.get(sp.server);
            Nation nat = w.getPlayerNation(sp.getUUID()).orElse(null);
            if (nat != null) {
                CompoundTag myParty = w.politics.partyOf(nat.id(), sp.getUUID());
                if (myParty != null && !myParty.isEmpty()) {
                    return dev.zeorez.historicalnations.party.PartyBrandingNetwork.openPartyScreenOnClient(
                            sp, nat.id(), myParty.getString("id"), false, false) ? 1 : 0;
                }
            }
            return PanelNetwork.open(sp, View.PARTIES, null) ? 1 : 0;
        });
        branch.then(literal("customize").executes(c -> openPartyGuiCmd(c.getSource().getPlayerOrException(), true, false, "")));
        branch.then(literal("logo")
                .executes(c -> openPartyGuiCmd(c.getSource().getPlayerOrException(), true, true, ""))
                .then(literal("remove").executes(c -> removeOwnPartyLogoCmd(c.getSource().getPlayerOrException()))));
        branch.then(literal("info")
                .executes(c -> openPartyGuiCmd(c.getSource().getPlayerOrException(), false, false, ""))
                .then(argument("party", StringArgumentType.greedyString())
                        .executes(c -> openPartyGuiCmd(c.getSource().getPlayerOrException(), false, false,
                                StringArgumentType.getString(c, "party")))));
        for (String v : List.of("create","join","leader","name","description","abbreviation","color","symbol","ideology","leave","dissolve")) {
            branch.then(action(v, "party " + v, !v.equals("leave") && !v.equals("dissolve")));
        }
        return branch;
    }

    private static int openPartyGuiCmd(ServerPlayer sp, boolean editMode, boolean focusLogo, String query) {
        try {
            WorldRegistry w = WorldRegistry.get(sp.server);
            Nation nat = w.country(sp.getUUID());
            String partyId = "";
            if (query != null && !query.isBlank()) {
                String q = query.trim();
                CompoundTag parties = w.politics.officeTag(nat.id()).getCompound("parties");
                for (String pid : parties.getAllKeys()) {
                    CompoundTag pt = parties.getCompound(pid);
                    if (pid.equalsIgnoreCase(q)
                            || pt.getString("name").equalsIgnoreCase(q)
                            || pt.getString("abbreviation").equalsIgnoreCase(q)) {
                        partyId = pid;
                        break;
                    }
                }
                check(!partyId.isEmpty(), "Unknown political party: " + q);
            }
            return dev.zeorez.historicalnations.party.PartyBrandingNetwork.openPartyScreenOnClient(
                    sp, nat.id(), partyId, editMode, focusLogo) ? 1 : 0;
        } catch (IllegalArgumentException | RuleViolation ex) {
            sp.sendSystemMessage(Component.literal(ex.getMessage() == null ? "Unable to open party screen." : ex.getMessage()));
            return 0;
        }
    }

    private static int removeOwnPartyLogoCmd(ServerPlayer sp) {
        try {
            WorldRegistry w = WorldRegistry.get(sp.server);
            Nation nat = w.country(sp.getUUID());
            CompoundTag myParty = w.politics.partyOf(nat.id(), sp.getUUID());
            check(myParty != null && !myParty.isEmpty(), "You do not belong to a political party.");
            CompoundTag updated = w.politics.removePartyLogo(
                    sp.server, nat, sp.getUUID(), sp.getGameProfile().getName(),
                    sp.hasPermissions(2), false, myParty.getString("id"), "Removed via /party logo remove");
            dev.zeorez.historicalnations.party.PartyBrandingNetwork.broadcastPartyBrandingUpdate(sp.server, nat.id(), updated);
            sp.sendSystemMessage(Component.translatable("hn.party.logo.removed"));
            return 1;
        } catch (IllegalArgumentException | RuleViolation ex) {
            sp.sendSystemMessage(Component.literal(ex.getMessage() == null ? "Failed to remove party logo." : ex.getMessage()));
            return 0;
        }
    }

    private static void election(ServerPlayer p,WorldRegistry w,UUID id,boolean local,CompoundTag s,String op,String value,long now) {
        check(PoliticsConfig.ELECTIONS.get(),"Elections disabled.");
        check(local || PoliticsConfig.WAR.get() || !w.wars.isNationInOngoingWar(id),"Election paused during war.");
        if(op.equals("run")) w.politics.nominate(p.getUUID(),p.getGameProfile().getName(),s,value,now);
        else throw new IllegalArgumentException("Visit an official polling station.");
    }
    private static void government(ServerPlayer p,WorldRegistry w,Nation n,String op,String value,long now) {
        UUID actor=p.getUUID();
        var s=w.politics.office(n.id());
        boolean monarch=s.hasUUID("monarch") && actor.equals(s.getUUID("monarch"));
        check(w.isNationLeader(actor) || monarch && (op.equals("heir") || op.equals("abdicate")),"Only the responsible officeholder may do this.");
        if(op.equals("setup") || op.equals("reform")) {
            String[] args=value.toUpperCase(Locale.ROOT).split(" +");
            check(args.length==2,"Supply government type and ideology.");
            var gov=Government.valueOf(args[0]); var ideology=Ideology.valueOf(args[1]);
            if(op.equals("setup")) w.politics.configure(n,actor,gov,ideology,false);
            else {
                check(s.contains("government") && !s.contains("election"),"Reform requires a configured government outside an election.");
                check(PoliticsConfig.WAR_REFORM.get() || !w.wars.isNationInOngoingWar(n.id()),"Reform during war disabled.");
                check(PoliticsConfig.REFORMS.get(),"Government reforms disabled.");
                if(PoliticsConfig.APPROVAL.get()) s.putString("proposal",gov.name()+" "+ideology.name());
                else w.politics.configure(n,actor,gov,ideology,true);
            }
            return;
        }
        w.politics.requireOffice(n.id());
        Government g=Government.valueOf(s.getString("government"));
        if(op.equals("official")) {
            check(g==Government.ONE_PARTY_STATE && !s.contains("election") && s.getCompound("parties").contains(value),"Select an existing official party outside elections.");
            s.putString("ruling",value); return;
        }
        if(op.equals("abdicate")) {
            check(monarch && s.hasUUID("heir"),"The monarch must designate an heir.");
            UUID heir=s.getUUID("heir");
            check(w.isPlayerCitizenOfNation(heir,n.id()),"The heir must be a citizen.");
            s.putUUID("monarch",heir); s.remove("heir");
            if(g==Government.ABSOLUTE_MONARCHY) { s.putUUID("executive",heir); s.putLong("installed",now); }
            dev.zeorez.historicalnations.chronicle.ChronicleService.onRoyalSuccession(w, n, actor, heir, "Abdication");
            dev.zeorez.historicalnations.ideology.NationalModifierEngine.invalidate(n.id());
            return;
        }
        if(op.equals("resign")) {
            check(!s.contains("election"),"An election is active.");
            UUID next=g==Government.ABSOLUTE_MONARCHY && s.hasUUID("heir")?s.getUUID("heir"):w.getTownById(n.capitalTown()).orElseThrow().mayor();
            boolean holdsBallots = dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.isElectionAllowed(
                    w, n.id(), dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.primaryKindFor(w, n.id(), g));
            if(!value.isBlank()) {
                check(holdsBallots,"Use the designated succession procedure.");
                next=UUID.fromString(value);
                check(!next.equals(actor),"Choose another citizen as interim leader.");
            }
            check(w.isPlayerCitizenOfNation(next,n.id()),"Choose a citizen as successor.");
            if(holdsBallots) {
                check(PoliticsConfig.ELECTIONS.get(),"Elections disabled.");
                start(s,now);
            } else check(!next.equals(actor),"Appoint a successor first.");
            s.putUUID("executive",next);
            if(g==Government.ABSOLUTE_MONARCHY) s.putUUID("monarch",next);
            if(g==Government.ABSOLUTE_MONARCHY) s.remove("heir");
            s.putLong("installed",now);
            dev.zeorez.historicalnations.chronicle.ChronicleService.onGovernmentResigned(w, n, actor, next);
            dev.zeorez.historicalnations.ideology.NationalModifierEngine.invalidate(n.id());
            return;
        }
        UUID target=UUID.fromString(value);
        check(!target.equals(actor) && w.isPlayerCitizenOfNation(target,n.id()),"Select another citizen.");
        if(op.equals("heir")) {
            check(monarch,"Only the monarch can choose an heir."); s.putUUID("heir",target);
            dev.zeorez.historicalnations.ideology.NationalModifierEngine.invalidate(n.id());
        } else {
            check(g==Government.MILITARY_GOVERNMENT && !s.contains("election"),"Military appointment required.");
            s.putUUID("executive",target); s.putLong("installed",now);
            dev.zeorez.historicalnations.ideology.NationalModifierEngine.invalidate(n.id());
        }
    }
    private static void admin(ServerPlayer p,WorldRegistry w,String op,String value) {
        String[] args=value.split(" ",2);
        var n=w.getNationById(UUID.fromString(args[0])).orElseThrow(()->new IllegalArgumentException("Unknown nation UUID."));
        var s=w.politics.requireOffice(n.id());
        long now=System.currentTimeMillis();
        if(op.equals("audit")) {
            p.sendSystemMessage(Component.literal("Nation "+n.name()+" | "+s.getCompound("election").getString("phase")+" | "+s.getString("lastIntervention")));
            return;
        }
        check(args.length==2 && !args[1].isBlank(),"A reason is required.");
        switch(op) {
            case "approve" -> {
                var st = w.politics.politicalState(n.id());
                if (st.activeReform != null && st.activeReform.isActive()) {
                    check(PoliticsConfig.WAR_REFORM.get() || !w.wars.isNationInOngoingWar(n.id()), "Reform during war disabled.");
                    dev.zeorez.historicalnations.ideology.PoliticalReformService.adminApproveReform(p.server, w, n, p.getUUID(), true);
                } else {
                    check(s.contains("proposal") && (PoliticsConfig.WAR_REFORM.get() || !w.wars.isNationInOngoingWar(n.id())),"No eligible reform.");
                    String[] proposal=s.getString("proposal").split(" ");
                    w.politics.configure(n,p.getUUID(),Government.valueOf(proposal[0]),Ideology.valueOf(proposal[1]),true);
                }
            }
            case "cancel" -> {
                check(s.contains("election"),"No active election.");
                archive(s,s.getCompound("election"),"CANCELLED",now); s.remove("election");
                s.putLong("next",now+PoliticsConfig.TERM.get()*24L*HOUR);
            }
            case "inactive", "start" -> {
                if(op.equals("inactive")) {
                    UUID leader=w.leader(n);
                    long seen=Math.max(s.getLong("installed"),w.politics.root.getCompound("lastSeen").getLong(leader.toString()));
                    check(p.server.getPlayerList().getPlayer(leader)==null && now-seen>=PoliticsConfig.INACTIVE.get()*24L*HOUR,"Leader inactivity threshold not reached.");
                }
                Government govNow = Government.valueOf(s.getString("government"));
                var eKind = govNow == Government.ONE_PARTY_STATE
                        ? dev.zeorez.historicalnations.ideology.IdeologyModels.ElectionKind.INTERNAL_PARTY
                        : dev.zeorez.historicalnations.ideology.IdeologyModels.ElectionKind.EXECUTIVE;
                check(PoliticsConfig.ELECTIONS.get() && dev.zeorez.historicalnations.ideology.ElectionPolicyResolver.isElectionAllowed(w, n.id(), eKind),
                        "Government does not hold elections under current election policy.");
                check(PoliticsConfig.WAR.get() || !w.wars.isNationInOngoingWar(n.id()),"Elections deferred during war.");
                check(!"ONE_PARTY_STATE".equals(s.getString("government")) || !s.getString("ruling").isEmpty(),"Designate an official party first.");
                start(s,now);
            }
            default -> throw new IllegalArgumentException("Unknown intervention.");
        }
        String entry=java.time.Instant.ofEpochMilli(now)+" "+p.getUUID()+" "+op+" "+args[1];
        s.putString("lastIntervention",entry);
        com.mojang.logging.LogUtils.getLogger().info("Political intervention {} {}",n.id(),entry);
    }
}
