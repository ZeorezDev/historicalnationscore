package dev.zeorez.historicalnations.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.*;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.geography.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import java.util.*;
import static net.minecraft.commands.Commands.*;
import static dev.zeorez.historicalnations.command.NationCommands.*;

final class GeographyCommands {
    static void register(CommandDispatcher<CommandSourceStack> dispatcher,LiteralArgumentBuilder<CommandSourceStack> town){
        town.then(literal("create").executes(run(c->geo(c).preview(c.player())))
                .then(literal("confirm").executes(run(c->msg("town_created",c.land().createTown(c.player()).name()))))
                .then(literal("cancel").executes(run(c->{geo(c).cancel(c.player());return Component.literal("Founding cancelled.");})))
                .then(argument("custom",StringArgumentType.greedyString()).executes(run(c->{throw error("Town names are determined by your real-world location. Use /town create.");}))));
        for(String verb:List.of("location","foundingzone")) town.then(literal(verb).executes(run(c->describe(c,geo(c).here(c.player())))));
        town.then(literal("search").then(argument("query",StringArgumentType.greedyString()).executes(run(c->{
            var out=Component.literal("Real world settlements");
            for(var city:geo(c).atlas().search(query(c),12)) out.append("\n").append(describe(c,city));
            return out;
        }))));
        town.then(literal("waypoint").then(literal("clear").executes(run(c->{
            AtlasNetwork.send(c.player(),AtlasNetwork.View.CLEAR,List.of());return Component.literal("Waypoint cleared.");
        }))).then(argument("query",StringArgumentType.greedyString()).executes(run(c->{
            var a=geo(c).atlas();var q=query(c);
            var city=q.matches("[0-9]{1,9}")?a.byId(Integer.parseInt(q)):null;
            if(city==null){var hits=a.search(q,2);if(hits.size()!=1) throw error("Use /t search, then /t waypoint <GeoNames ID>.");city=hits.get(0);}
            AtlasNetwork.send(c.player(),AtlasNetwork.View.WAYPOINT,List.of(AtlasNetwork.marker(c.player(),city)));
            return describe(c,city);
        }))));
        var admin=literal("admin").requires(s->s.hasPermission(4));
        admin.then(literal("reload").executes(run(c->{geo(c).reload(c.server());return Component.literal("Reload requested.");})));
        admin.then(literal("inspect").executes(run(c->describe(c,geo(c).here(c.player())))));
        admin.then(literal("edit").then(argument("id",IntegerArgumentType.integer(1)).then(argument("radius",IntegerArgumentType.integer(1,32))
                .then(argument("disabled",BoolArgumentType.bool()).executes(run(c->{
                    var id=IntegerArgumentType.getInteger(c.command(),"id");
                    if(geo(c).atlas().byId(id)==null) throw error("Unknown settlement");
                    if(!c.player().level().dimension().location().equals(geo(c).atlas().calibration.dimension())) throw error("Use the Earth dimension.");
                    var pos=c.player().blockPosition();
                    if(!geo(c).atlas().calibration.containsBlock(pos.getX(),pos.getZ())) throw error("Outside Earth bounds.");
                    try {geo(c).editCentre(c.server(),id,pos.getX(),pos.getZ(),IntegerArgumentType.getInteger(c.command(),"radius"),BoolArgumentType.getBool(c.command(),"disabled"));}
                    catch(java.io.IOException ex){throw error(ex.getMessage());}
                    LogUtils.getLogger().info("Geography edit by {}: {}",c.id(),c.command().getInput());
                    return Component.literal("Saved founding zone at "+pos.getX()+", "+pos.getZ());
                }))))));
        admin.then(literal("migration").executes(run(c->{
            var out=Component.literal("Migration preview | /geo admin link <town UUID> <GeoNames ID>");
            for(var t:c.data().towns().stream().limit(40).toList()){
                var sp=c.data().townSpawn(t.id());var a=geo(c).atlas();
                var city=sp==null || !sp.dimension().equals(a.calibration.dimension())?null:a.locate(sp.blockPos().getX(),sp.blockPos().getZ());
                out.append("\n"+t.name()+" "+t.id()+" — "+(city==null?"REVIEW REQUIRED":city.name()+" #"+city.id()+(city.name().equalsIgnoreCase(t.name())?" VALID":" REVIEW REQUIRED")));
            }return out;
        })));
        admin.then(literal("link").then(argument("town",net.minecraft.commands.arguments.UuidArgument.uuid()).then(argument("id",IntegerArgumentType.integer(1)).executes(run(c->{
            var id=IntegerArgumentType.getInteger(c.command(),"id");if(geo(c).atlas().byId(id)==null) throw error("Unknown settlement");
            var uuid=net.minecraft.commands.arguments.UuidArgument.getUuid(c.command(),"town");c.data().linkSettlement(c.player(),uuid,id);
            LogUtils.getLogger().info("Geography migration by {}: {} -> {}",c.id(),uuid,id);return Component.literal("Town linked.");
        })))));
        admin.then(literal("correct").then(argument("town",net.minecraft.commands.arguments.UuidArgument.uuid()).then(argument("id",IntegerArgumentType.integer(1)).executes(run(c->{
            var id=IntegerArgumentType.getInteger(c.command(),"id");
            if(geo(c).atlas().byId(id)==null) throw error("Unknown settlement");
            var townId=net.minecraft.commands.arguments.UuidArgument.getUuid(c.command(),"town");
            int old=c.data().settlementOf(townId);
            c.data().correctSettlement(c.player(),townId,id);
            LogUtils.getLogger().info("Geography correction by {}: town {} settlement {} -> {}",c.id(),townId,old,id);
            return Component.literal("Geographical link corrected.");
        })))));
        admin.then(literal("applyname").then(argument("id",IntegerArgumentType.integer(1)).executes(run(c->{
            c.data().applySettlementName(c.player(),IntegerArgumentType.getInteger(c.command(),"id"));
            LogUtils.getLogger().info("Geography name approval by {}: {}",c.id(),c.command().getInput());
            return Component.literal("Configured settlement name applied.");
        }))));
        admin.then(literal("alias").then(argument("id",IntegerArgumentType.integer(1)).then(argument("from",IntegerArgumentType.integer(1,9999))
                .then(argument("until",IntegerArgumentType.integer(1,9999)).then(argument("source",StringArgumentType.string())
                .then(argument("name",StringArgumentType.greedyString()).executes(run(c->{
                    int id=IntegerArgumentType.getInteger(c.command(),"id"),from=IntegerArgumentType.getInteger(c.command(),"from"),until=IntegerArgumentType.getInteger(c.command(),"until");
                    String name=StringArgumentType.getString(c.command(),"name").strip(),source=StringArgumentType.getString(c.command(),"source");
                    if(geo(c).atlas().byId(id)==null || until<from || name.isBlank() || name.length()>200 || source.isBlank()) throw error("Invalid historical alias.");
                    try {geo(c).addAlias(c.server(),id,new SettlementAtlas.Alias(name,from,until,source));}
                    catch(java.io.IOException | IllegalArgumentException ex){throw error(ex.getMessage());}
                    LogUtils.getLogger().info("Historical alias by {}: {}",c.id(),c.command().getInput());
                    return Component.literal("Historical alias saved.");
                }))))))));
        dispatcher.register(literal("geo").then(admin));
        dispatcher.register(literal("hnc").then(literal("admin").requires(s->s.hasPermission(4)).then(literal("geography")
                .executes(run(c->{AtlasNetwork.send(c.player(),AtlasNetwork.View.ADMIN,List.of());return null;}))
                .then(argument("id",IntegerArgumentType.integer(1)).executes(run(c->{var city=geo(c).atlas().byId(IntegerArgumentType.getInteger(c.command(),"id"));
                    if(city==null) throw error("Unknown settlement");AtlasNetwork.send(c.player(),AtlasNetwork.View.ADMIN,List.of(AtlasNetwork.marker(c.player(),city)));return null;}))))));
    }
    private static String query(Context c){return StringArgumentType.getString(c.command(),"query");}
    private static Geography geo(Context c){return Geography.get(c.server());}
    private static CommandSyntaxException error(String text){return new SimpleCommandExceptionType(Component.literal(text)).create();}
    private static Component describe(Context c,SettlementAtlas.City s){return Component.literal(Geography.display(s)+" — "+s.region()+" #"+s.id()+" | X "+s.x()+" Z "+s.z()+" ±"+s.radius()+" | "+geo(c).status(c.server(),s));}
}
