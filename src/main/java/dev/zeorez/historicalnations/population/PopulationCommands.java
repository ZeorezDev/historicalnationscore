package dev.zeorez.historicalnations.population;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static net.minecraft.commands.Commands.literal;
import static dev.zeorez.historicalnations.population.PopulationData.*;

public final class PopulationCommands {
    public static void init() {
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.SERVER,
                PopulationConfig.SPEC,"historical_nations-population.toml");
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(PopulationService.class);
    }
    public static void register(CommandDispatcher<CommandSourceStack> commands) {
        commands.register(literal("town").then(literal("workforce").executes(c->workforce(c.getSource()))
                .then(literal("gui").executes(c->{
                    var player=c.getSource().getPlayerOrException();
                    var town=WorldRegistry.get(player.server).getPlayerTown(player.getUUID()).orElse(null);
                    return town!=null && dev.zeorez.historicalnations.gui.PanelNetwork.open(player,
                            dev.zeorez.historicalnations.gui.PanelQuery.View.TOWN_WORKFORCE,town.id())?1:0;
                }))));
        for(boolean apply:new boolean[]{false,true}) {
            commands.register(literal("hnpopulation").requires(s->s.hasPermission(3)).then(literal("migrate")
                    .then(literal(apply?"register":"preview").then(net.minecraft.commands.Commands.argument("villager",
                            net.minecraft.commands.arguments.EntityArgument.entity()).executes(c->migrate(c.getSource(),
                                    net.minecraft.commands.arguments.EntityArgument.getEntity(c,"villager"),apply))))));
        }
        for(String root:new String[]{"plot","quarter"}) {
            commands.register(literal(root).then(literal("housing")
                    .then(literal("register").executes(c->site(c.getSource(),Use.BED,false,root.equals("quarter"))))
                    .then(literal("revoke").executes(c->site(c.getSource(),Use.BED,true,root.equals("quarter"))))));
        }
        commands.register(literal("town")
                .then(literal("population").executes(c->overview(c.getSource(),false)))
                .then(literal("housing").executes(c->overview(c.getSource(),false)))
                .then(literal("immigration").then(literal("setspawn").executes(c->site(c.getSource(),Use.ARRIVAL,false,false))))
                .then(literal("gathering").then(literal("set").executes(c->site(c.getSource(),Use.MEETING,false,false))))
                .then(literal("food").executes(c->overview(c.getSource(),false))
                        .then(literal("register").executes(c->site(c.getSource(),Use.FOOD,false,false)))
                        .then(literal("revoke").executes(c->site(c.getSource(),Use.FOOD,true,false)))));
        commands.register(literal("nation").then(literal("population").executes(c->overview(c.getSource(),true))));
    }
    private static int workforce(CommandSourceStack source) throws CommandSyntaxException {
        var player=source.getPlayerOrException();
        var town=WorldRegistry.get(player.server).getPlayerTown(player.getUUID()).orElse(null);
        if(town==null) { source.sendFailure(Component.translatable("hn.population.membership")); return 0; }
        var summary=new Workforce.Summary();
        PopulationData.get(player.server).byTown.getOrDefault(town.id(),java.util.List.of()).forEach(summary::count);
        var site=Workforce.workplace(player,town.id());
        var access=Component.translatable("hn.workforce."+(site==null?"denied":site.municipal()?"municipal":"private"));
        var types=Workforce.professions();
        var jobs=types.isEmpty()?Component.translatable("hn.workforce.none"):Component.literal(String.join(", ",types));
        source.sendSuccess(()->Component.translatable("hn.workforce.summary",town.name(),summary.adult,
                summary.available,summary.unemployed,summary.employed,access,jobs),false);
        return 1;
    }
    private static int migrate(CommandSourceStack source,net.minecraft.world.entity.Entity entity,boolean apply) {
        if(!(entity instanceof net.minecraft.world.entity.npc.Villager villager) || !villager.isAlive()
                || !(villager.level() instanceof net.minecraft.server.level.ServerLevel level)) return 0;
        var data=PopulationData.get(level.getServer());
        var land=dev.zeorez.historicalnations.property.PropertyBook.effectiveParcel(level.getServer(),
                level.dimension().location(),villager.blockPosition()).orElse(null);
        if(land==null || data.byEntity.containsKey(villager.getUUID()) || villager.getPersistentData().hasUUID("HncCitizen")
                || !PopulationService.room(data,land.town())) { source.sendFailure(Component.translatable("hn.population.invalid")); return 0; }
        var bed=PopulationService.available(level.getServer(),data,land.town(),Use.BED).stream()
                .filter(s->s.dimension().equals(level.dimension().location().toString())).findFirst();
        if(bed.isEmpty()) { source.sendFailure(Component.translatable("hn.population.invalid")); return 0; }
        if(apply) PopulationService.register(level,villager,land.town(),bed.get(),java.util.UUID.randomUUID());
        source.sendSuccess(()->Component.translatable(apply?"hn.population.registered":"hn.population.eligible"),false);
        return 1;
    }
    private static int site(CommandSourceStack source,Use use,boolean remove,boolean quarter) throws CommandSyntaxException {
        var p=source.getPlayerOrException(); var pos=p.blockPosition();
        if(use==Use.BED || use==Use.FOOD) {
            var hit=p.pick(5,1,false);
            if(!(hit instanceof BlockHitResult block) || hit.getType()!=HitResult.Type.BLOCK) {
                source.sendFailure(Component.translatable("hn.population.target")); return 0;
            }
            pos=block.getBlockPos();
        }
        if(!PopulationSites.designate(p.serverLevel(),pos,p.getUUID(),use,remove,quarter)) {
            source.sendFailure(Component.translatable("hn.population.invalid")); return 0;
        }
        source.sendSuccess(()->Component.translatable(remove?"hn.population.revoked":"hn.population.registered"),false);
        return 1;
    }
    private static int overview(CommandSourceStack source,boolean national) throws CommandSyntaxException {
        var p=source.getPlayerOrException(); var r=WorldRegistry.get(p.server); var data=PopulationData.get(p.server);
        var town=r.getPlayerTown(p.getUUID()).orElse(null);
        if(town==null) { source.sendFailure(Component.translatable("hn.population.membership")); return 0; }
        var nation=r.getTownNation(town.id()).orElse(null);
        if(national && nation==null) { source.sendFailure(Component.translatable("hn.population.membership")); return 0; }
        var towns=national?r.getNationTowns(nation.id()):java.util.List.of(town);
        int players=0; long npcs=0,beds=0,food=0;
        for(var t:towns) {
            players+=r.members(t.id()).size(); npcs+=PopulationService.living(data,t.id());
            beds+=PopulationService.available(p.server,data,t.id(),Use.BED).size();
            food+=PopulationService.food(p.server,data,t.id(),false);
        }
        var message=Component.translatable("hn.population.summary",national?nation.name():town.name(),players,npcs,players+npcs,beds,food);
        source.sendSuccess(()->message,false); return 1;
    }
}
