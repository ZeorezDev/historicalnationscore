package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.military.MilitaryData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import static dev.zeorez.historicalnations.core.Ledger.Account;

public final class DailyFinance {
    private DailyFinance() {}
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var ledger = WorldRegistry.get(player.server).ledger;
            if (!ledger.locked()) ledger.firstLogin(player.getUUID());
        }
    }
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.getServer().getTickCount() % 20 == 0)
            settle(event.getServer(), LocalDate.now(ZoneOffset.UTC).toEpochDay());
    }
    static void settle(MinecraftServer server, long day) {
        var data = WorldRegistry.get(server);
        var ledger = data.ledger;
        if (ledger.locked() || day <= ledger.lastDay) return;
        boolean first = ledger.lastDay == Long.MIN_VALUE;
        ledger.lastDay = day;
        data.setDirty();
        if (first) return;
        ledger.market.settle(day);

        for (var town : data.towns()) {
            var bank = Account.town(town.id());
            long tax = ledger.rate(bank, true);
            if (tax > 0) {
                UUID nationId = data.getTownNation(town.id()).map(n -> n.id()).orElse(null);
                double taxEff = nationId == null ? 0.0
                        : NationalModifierEngine.get(data, nationId).value(ModifierType.TAX_COLLECTION_EFFICIENCY);
                for (UUID citizen : data.members(town.id())) {
                    collectTax(server, ledger, Account.player(citizen).in(ledger.feeCurrency(bank, true)),
                            bank.in(ledger.feeCurrency(bank, true)), tax, taxEff, "town tax", citizen, town.mayor());
                }
            }
        }
        for (var nation : data.nations()) {
            var bank = Account.nation(nation.id());
            long tax = ledger.rate(bank, true);
            if (tax > 0) {
                double taxEff = NationalModifierEngine.get(data, nation.id()).value(ModifierType.TAX_COLLECTION_EFFICIENCY);
                for (var town : data.getNationTowns(nation.id())) {
                    collectTax(server, ledger, Account.town(town.id()).in(ledger.feeCurrency(bank, true)),
                            bank.in(ledger.feeCurrency(bank, true)), tax, taxEff, "nation tax", town.mayor(), data.leader(nation));
                }
            }
        }
        for (var town : data.towns()) {
            UUID nationId = data.getTownNation(town.id()).map(n -> n.id()).orElse(null);
            double mult = townUpkeepMultiplier(data, town.id(), nationId);
            upkeep(server, ledger, Account.town(town.id()), town.mayor(), mult);
        }
        for (var nation : data.nations()) {
            double mult = nationUpkeepMultiplier(data, nation.id());
            upkeep(server, ledger, Account.nation(nation.id()), data.leader(nation), mult);
            // Optional daily soldier treasury upkeep (disabled when config == 0, preserving legacy economy)
            int perSoldier = PoliticsConfig.dailySoldierTreasuryUpkeep();
            if (perSoldier > 0) {
                int activeSoldiers = MilitaryData.get(server).activeSoldiers(nation.id());
                if (activeSoldiers > 0) {
                    double milMult = Math.max(0.5, Math.min(2.0,
                            NationalModifierEngine.get(data, nation.id()).multiplier(ModifierType.MILITARY_MAINTENANCE_EXPENDITURE)));
                    long milUpkeep = Math.max(1L, Math.round(activeSoldiers * (double) perSoldier * milMult));
                    String cur = data.officialNationCurrency(nation.id());
                    collect(server, ledger, Account.nation(nation.id()).in(cur), null, milUpkeep,
                            "military upkeep", data.leader(nation), data.leader(nation));
                }
            }
        }
        settleAgricultureEconomy(server, data, ledger);
        dev.zeorez.historicalnations.property.PropertyService.settleDailyPropertyEconomy(server, data, day);
    }

    /**
     * Real treasury-backed daily agricultural settlements (zero currency minting):
     * 1. Public/collective farm infrastructure maintenance deducted from municipal/national treasury.
     * 2. Agricultural subsidies transferred strictly from Nation Treasury when AGRICULTURAL_SUBSIDIES_RURAL_SERVICES is enacted.
     */
    private static void settleAgricultureEconomy(MinecraftServer server, WorldRegistry data, Ledger ledger) {
        if (!dev.zeorez.historicalnations.agriculture.AgricultureConfig.enabled()) return;
        boolean payMaint = dev.zeorez.historicalnations.agriculture.AgricultureConfig.publicMaintenanceEnabled();
        long maintPerLevel = dev.zeorez.historicalnations.agriculture.AgricultureConfig.dailyPublicMaintenancePerLevel();
        boolean paySubsidies = dev.zeorez.historicalnations.agriculture.AgricultureConfig.subsidiesEnabled();
        long subsidyAmt = dev.zeorez.historicalnations.agriculture.AgricultureConfig.dailySubsidyPerEnterprise();

        for (var ent : data.agriculture.allEnterprises()) {
            if (!ent.active) continue;
            var town = data.getTownById(ent.townId).orElse(null);
            if (town == null) continue;
            UUID nationId = data.getTownNation(ent.townId).map(n -> n.id()).orElse(null);

            // 1. Public/Collective upgraded infrastructure maintenance (real public expenditure balancing Section 6)
            int totalLv = ent.infrastructureLevel + ent.irrigationLevel;
            if (payMaint && maintPerLevel > 0 && totalLv > 0 && ent.type.isPublicOrCollective()) {
                double infraMod = nationId == null ? 0.0
                        : NationalModifierEngine.get(data, nationId).value(ModifierType.INFRASTRUCTURE_MAINTENANCE);
                long due = Math.max(1L, Math.round(totalLv * (double) maintPerLevel * Math.max(0.5, Math.min(1.8, 1.0 + infraMod))));
                boolean statePay = ent.type == dev.zeorez.historicalnations.agriculture.FarmEnterpriseType.STATE_FARM && nationId != null;
                String cur = statePay ? data.officialNationCurrency(nationId) : data.officialTownCurrency(ent.townId);
                Account payerAcc = (statePay ? Account.nation(nationId) : Account.town(ent.townId)).in(cur);
                if (ledger.balance(payerAcc) >= due) {
                    try {
                        ledger.post(payerAcc, null, due, "server", "agricultural infrastructure maintenance");
                        ent.totalMaintenancePaid += due;
                    } catch (RuleViolation ignored) {}
                }
            }

            // 2. Agricultural Subsidies (strictly requires real Nation Treasury balance; skips if insolvent!)
            if (paySubsidies && subsidyAmt > 0 && nationId != null) {
                var pst = data.politics.politicalState(nationId);
                String agriPol = pst.activePolicies.get(dev.zeorez.historicalnations.ideology.IdeologyModels.PolicyDomain.AGRICULTURAL_POLICY);
                if ("AGRICULTURAL_SUBSIDIES_RURAL_SERVICES".equals(agriPol)) {
                    String cur = data.officialNationCurrency(nationId);
                    Account fromNat = Account.nation(nationId).in(cur);
                    if (ledger.balance(fromNat) >= subsidyAmt) {
                        Account toRecipient = (ent.type == dev.zeorez.historicalnations.agriculture.FarmEnterpriseType.PRIVATE_FARM
                                || ent.type == dev.zeorez.historicalnations.agriculture.FarmEnterpriseType.COLLECTIVE_FARM)
                                && ent.ownerId != null
                                ? Account.player(ent.ownerId).in(cur)
                                : Account.town(ent.townId).in(cur);
                        try {
                            ledger.post(fromNat, toRecipient, subsidyAmt, "server", "agricultural subsidy");
                            ent.totalSubsidiesReceived += subsidyAmt;
                        } catch (RuleViolation ignored) {}
                    }
                }
            }
        }
    }

    public static double nationUpkeepMultiplier(WorldRegistry data, UUID nationId) {
        if (data == null || nationId == null) return 1.0;
        var mods = NationalModifierEngine.get(data, nationId);
        double delta = mods.value(ModifierType.GOVERNMENT_EXPENDITURE)
                + mods.value(ModifierType.ADMINISTRATIVE_COSTS)
                + mods.value(ModifierType.INFRASTRUCTURE_MAINTENANCE);
        if (Math.abs(delta) < 1e-6) return 1.0;
        return Math.max(0.50, Math.min(2.00, 1.0 + delta));
    }

    public static double townUpkeepMultiplier(WorldRegistry data, UUID nationId) {
        return townUpkeepMultiplier(data, null, nationId);
    }

    public static double townUpkeepMultiplier(WorldRegistry data, UUID townId, UUID nationId) {
        if (data == null || nationId == null) return 1.0;
        var mods = NationalModifierEngine.get(data, nationId);
        double delta = mods.value(ModifierType.ADMINISTRATIVE_COSTS) * 0.5
                + mods.value(ModifierType.INFRASTRUCTURE_MAINTENANCE);
        // Apply Heavy Industrial Construction/Infrastructure Cost modifier (e.g. Agrarianism +10%) when town holds industrial zones
        if (townId != null && (data.properties.countIndustrialPlots(townId) > 0 || data.properties.countIndustrialQuarters(townId) > 0)) {
            delta += mods.value(ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST);
        }
        if (Math.abs(delta) < 1e-6) return 1.0;
        return Math.max(0.50, Math.min(2.00, 1.0 + delta));
    }

    /**
     * Collects tax strictly without currency minting:
     * - When taxEff == 0.0 -> exact base amount transferred.
     * - When taxEff > 0.0 -> higher effective collection rate paid strictly from payer to treasury.
     * - When taxEff < 0.0 -> payer pays base tax, treasury receives reduced share, remainder sinks to admin leakage (null).
     */
    private static void collectTax(MinecraftServer server, Ledger ledger, Account from, Account to,
                                   long baseAmount, double taxEff, String reason, UUID payer, UUID recipient) {
        if (Math.abs(taxEff) < 1e-6) {
            collect(server, ledger, from, to, baseAmount, reason, payer, recipient);
            return;
        }
        if (taxEff > 0.0) {
            long effective = Math.max(1L, Math.round(baseAmount * Math.min(1.50, 1.0 + taxEff)));
            collect(server, ledger, from, to, effective, reason, payer, recipient);
        } else {
            long delivered = Math.max(1L, Math.round(baseAmount * Math.max(0.50, 1.0 + taxEff)));
            long leakage = Math.max(0L, baseAmount - delivered);
            collect(server, ledger, from, to, delivered, reason, payer, recipient);
            if (leakage > 0L) {
                try {
                    ledger.post(from, null, leakage, "server", reason + " leakage");
                } catch (RuleViolation ignored) {}
            }
        }
    }

    private static void upkeep(MinecraftServer server, Ledger ledger, Account bank, UUID leader, double mult) {
        long base = ledger.rate(bank, false);
        if (base <= 0) return;
        long amount = Math.abs(mult - 1.0) < 1e-6 ? base : Math.max(1L, Math.round(base * mult));
        collect(server, ledger, bank.in(ledger.feeCurrency(bank, false)), null, amount, "upkeep", leader, leader);
    }
    private static void collect(MinecraftServer server, Ledger ledger, Account from, Account to,
                                long amount, String reason, UUID payer, UUID recipient) {
        try {
            ledger.post(from, to, amount, "server", reason);
        } catch (RuleViolation rejected) {
            ledger.record(from, to, amount, "server", "UNPAID " + reason + " (" + rejected.getMessage() + ")");
            var message = Component.translatable("historical_nations.unpaid", from.toString(), EconomyCommands.format(amount,from.currency()),
                    Component.translatable("historical_nations." + rejected.getMessage()));
            for (UUID id : new LinkedHashSet<>(List.of(payer, recipient))) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null) player.sendSystemMessage(message);
            }
        }
    }
}
