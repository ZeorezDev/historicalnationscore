package dev.zeorez.historicalnations.core;

import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.*;
import dev.zeorez.historicalnations.industry.FactoryCommands;
import dev.zeorez.historicalnations.industry.FactoryRegistry.Factory;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.TickEvent;
import java.util.*;
import static net.minecraft.commands.Commands.*;
import static dev.zeorez.historicalnations.TerritoryConfig.*;

public final class FactoryPayroll {
    private FactoryPayroll() {}
    private static CommandSyntaxException denied() {
        return new SimpleCommandExceptionType(Component.translatable("hn.industry.permission")).create();
    }
    public static void commands(LiteralArgumentBuilder<CommandSourceStack> root) {
        var salary=literal("salary").requires(s->INDUSTRY_EMPLOYMENT_ENABLED.get() && INDUSTRY_ENABLE_AUTOMATIC_SALARIES.get());
        salary.then(literal("offer").then(argument("player",StringArgumentType.word())
            .then(argument("amount",LongArgumentType.longArg(1))
            .then(argument("currency",StringArgumentType.word())
            .then(argument("hours",IntegerArgumentType.integer(1,8760)).executes(c->{
                var p=c.getSource().getPlayerOrException();
                var f=FactoryCommands.here(p);
                UUID workerId=FactoryCommands.resolvePlayerUuid(p.server, StringArgumentType.getString(c,"player"));
                if(!f.controls(WorldRegistry.get(p.server),p.getUUID()) || !f.staff.containsKey(workerId)) throw denied();
                var term=new CompoundTag();
                String code;
                try { code=Banking.get(p.server).currency(StringArgumentType.getString(c,"currency")); }
                catch(RuleViolation e) { throw denied(); }
                term.putString("currency",code);
                term.putLong("amount",LongArgumentType.getLong(c,"amount"));
                term.putInt("hours",IntegerArgumentType.getInteger(c,"hours"));
                term.putUUID("authorizedBy",p.getUUID());
                f.contracts.put(workerId.toString(),term);
                WorldRegistry.get(p.server).industryChanged();
                var onlineWorker = p.server.getPlayerList().getPlayer(workerId);
                if (onlineWorker != null) {
                    onlineWorker.sendSystemMessage(Component.translatable("hn.industry.salary_offer", f.name,term.getLong("amount"),code,term.getInt("hours")));
                }
                return 1;
            }))))));
        salary.then(literal("accept").executes(c->{
            var p=c.getSource().getPlayerOrException(); var f=FactoryCommands.here(p);
            var key=p.getUUID().toString();
            var term=f.contracts.getCompound(key);
            if(term.isEmpty() || term.getBoolean("accepted") || !f.staff.containsKey(p.getUUID())) throw denied();
            term.putBoolean("accepted",true);
            term.putLong("due",System.currentTimeMillis()+3600000L*term.getInt("hours"));
            WorldRegistry.get(p.server).industryChanged();
            return 1;
        }));
        salary.then(literal("cancel").then(argument("player",StringArgumentType.word()).executes(c->{
            var p=c.getSource().getPlayerOrException(); var f=FactoryCommands.here(p);
            UUID workerId=FactoryCommands.resolvePlayerUuid(p.server, StringArgumentType.getString(c,"player"));
            if(!f.controls(WorldRegistry.get(p.server),p.getUUID())) throw denied();
            f.contracts.remove(workerId.toString());
            WorldRegistry.get(p.server).industryChanged();
            return 1;
        })));
        root.then(salary);
    }
    public static void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || event.getServer().getTickCount()%1200!=0 || !FactoryCommands.enabled()
            || !INDUSTRY_EMPLOYMENT_ENABLED.get() || !INDUSTRY_ENABLE_AUTOMATIC_SALARIES.get()) return;
        runDuePayouts(event.getServer(), System.currentTimeMillis());
    }

    public static void runDuePayouts(net.minecraft.server.MinecraftServer server, long now) {
        if (!FactoryCommands.enabled() || !INDUSTRY_EMPLOYMENT_ENABLED.get() || !INDUSTRY_ENABLE_AUTOMATIC_SALARIES.get()) return;
        var data=WorldRegistry.get(server);
        for(Factory f:data.industry.factories.values()) {
            if(f.suspended || f.contracts.isEmpty()) continue;
            for(String key:f.contracts.getAllKeys()) {
                UUID worker=UUID.fromString(key); var term=f.contracts.getCompound(key);
                if(!term.getBoolean("accepted") || term.getLong("due")>now || !f.staff.containsKey(worker)) continue;
                if(!f.controls(data,term.getUUID("authorizedBy"))) continue;
                if(f.land.keySet().stream().noneMatch(id->data.properties.parcelById(server,id).map(p->f.valid(data,p)).orElse(false))) continue;
                var account=switch(f.ownership) {
                    case PRIVATE -> Ledger.Account.player(f.owner);
                    case MUNICIPAL -> Ledger.Account.town(f.owner);
                    case STATE -> Ledger.Account.nation(f.owner);
                };
                long paidPeriod = term.getLong("due");
                if (term.getLong("lastPaidPeriod") == paidPeriod) continue;
                try {
                    String code=data.ledger.currency(term.getString("currency"));
                    data.ledger.post(account.in(code),Ledger.Account.player(worker).in(code),term.getLong("amount"),f.id.toString(),"factory salary");
                    term.putString("result","paid");
                    term.putLong("lastPaidPeriod",paidPeriod);
                } catch(RuleViolation e) {
                    term.putString("result",e.getMessage());
                }
                term.putLong("last",now);
                term.putLong("due",now+term.getInt("hours")*3600000L);
                var hist = term.getList("history", net.minecraft.nbt.Tag.TAG_STRING);
                hist.add(net.minecraft.nbt.StringTag.valueOf(now + "|" + term.getLong("amount") + " " + term.getString("currency") + "|" + term.getString("result")));
                while (hist.size() > 20) hist.remove(0);
                term.put("history", hist);
                data.industryChanged();
            }
        }
    }
}
