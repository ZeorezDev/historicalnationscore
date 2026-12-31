package dev.zeorez.historicalnations.agriculture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.zeorez.historicalnations.agriculture.FarmModels.*;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork;
import dev.zeorez.historicalnations.population.PopulationData;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * Authoritative `/farm` player & official commands and `/hnc admin agriculture` balancing commands.
 */
public final class FarmCommands {
    private FarmCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("farm")
                .executes(ctx -> openGui(ctx.getSource().getPlayerOrException(), null))
                .then(literal("gui").executes(ctx -> openGui(ctx.getSource().getPlayerOrException(), null)))
                .then(literal("nation").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    if (!IdeologyNetwork.openOnClient(p, IdeologyNetwork.ScreenMode.AGRICULTURE, null)) {
                        p.sendSystemMessage(Component.translatable("hn.agriculture.cmd.client_required"));
                    }
                    return 1;
                }))
                .then(literal("info").executes(ctx -> showInfo(ctx.getSource().getPlayerOrException())))
                .then(literal("list").executes(ctx -> listEnterprises(ctx.getSource().getPlayerOrException())))
                .then(literal("create")
                        .then(argument("type", StringArgumentType.word())
                                .then(argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            ParcelView pv = requireHere(p);
                                            FarmEnterpriseType type = FarmEnterpriseType.parse(StringArgumentType.getString(ctx, "type"));
                                            FarmEnterprise ent = AgricultureService.createEnterprise(
                                                    p.server, data, p.getUUID(), p.hasPermissions(3),
                                                    StringArgumentType.getString(ctx, "name"), type, pv);
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.created", ent.name));
                                        })))))
                .then(literal("classify")
                        .then(argument("type", StringArgumentType.word())
                                .executes(ctx -> run(ctx.getSource(), () -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    WorldRegistry data = WorldRegistry.get(p.server);
                                    ParcelView pv = requireHere(p);
                                    FarmEnterpriseType type = FarmEnterpriseType.parse(StringArgumentType.getString(ctx, "type"));
                                    AgricultureService.classifyStandaloneParcel(p.server, data, p.getUUID(), p.hasPermissions(3), pv, type);
                                    p.sendSystemMessage(Component.translatable("hn.agriculture.msg.classified",
                                            Component.translatable(type.titleKey())));
                                }))))
                .then(literal("land")
                        .then(literal("add")
                                .then(argument("enterpriseId", UuidArgument.uuid())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            ParcelView pv = requireHere(p);
                                            UUID eid = UuidArgument.getUuid(ctx, "enterpriseId");
                                            AgricultureService.addParcelToEnterprise(p.server, data, p.getUUID(), p.hasPermissions(3), eid, pv);
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.parcel_added"));
                                        }))))
                        .then(literal("remove").executes(ctx -> run(ctx.getSource(), () -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            WorldRegistry data = WorldRegistry.get(p.server);
                            ParcelView pv = requireHere(p);
                            FarmEnterprise ent = requireEnterpriseHere(data, pv);
                            AgricultureService.removeParcelFromEnterprise(data, p.getUUID(), p.hasPermissions(3), ent.id, pv.id());
                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.parcel_removed"));
                        }))))
                .then(literal("member")
                        .then(literal("invite")
                                .then(argument("player", GameProfileArgument.gameProfile())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                                            UUID target = GameProfileArgument.getGameProfiles(ctx, "player").iterator().next().getId();
                                            AgricultureService.inviteMember(data, p.getUUID(), p.hasPermissions(3), ent.id, target);
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.member_invited", target.toString().substring(0, 8)));
                                        }))))
                        .then(literal("accept")
                                .then(argument("enterpriseId", UuidArgument.uuid())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            AgricultureService.acceptInvite(data, p.getUUID(), UuidArgument.getUuid(ctx, "enterpriseId"));
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.invite_accepted"));
                                        }))))
                        .then(literal("kick")
                                .then(argument("player", GameProfileArgument.gameProfile())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                                            UUID target = GameProfileArgument.getGameProfiles(ctx, "player").iterator().next().getId();
                                            AgricultureService.removeMember(data, p.getUUID(), p.hasPermissions(3), ent.id, target);
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.member_removed"));
                                        }))))
                        .then(literal("role")
                                .then(argument("player", GameProfileArgument.gameProfile())
                                        .then(argument("role", StringArgumentType.word())
                                                .executes(ctx -> run(ctx.getSource(), () -> {
                                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                                    WorldRegistry data = WorldRegistry.get(p.server);
                                                    FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                                                    UUID target = GameProfileArgument.getGameProfiles(ctx, "player").iterator().next().getId();
                                                    FarmRole role = FarmRole.parse(StringArgumentType.getString(ctx, "role"));
                                                    AgricultureService.setMemberRole(data, p.getUUID(), p.hasPermissions(3), ent.id, target, role);
                                                    p.sendSystemMessage(Component.translatable("hn.agriculture.msg.role_updated", role.name()));
                                                }))))))
                .then(literal("worker")
                        .then(literal("list").executes(ctx -> run(ctx.getSource(), () -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            WorldRegistry data = WorldRegistry.get(p.server);
                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                            PopulationData pop = PopulationData.get(p.server);
                            p.sendSystemMessage(Component.literal("=== " + ent.name + " NPC Workers (" + ent.assignedWorkers.size() + ") ==="));
                            for (UUID cid : ent.assignedWorkers) {
                                var c = pop.workerSnapshot(cid);
                                p.sendSystemMessage(Component.literal(" - " + (c != null ? c.name() : cid) + " [" + cid + "]"));
                            }
                        })))
                        .then(literal("assign")
                                .then(argument("citizenId", UuidArgument.uuid())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                                            AgricultureService.assignNpcWorker(p.server, data, p.getUUID(), p.hasPermissions(3),
                                                    ent.id, UuidArgument.getUuid(ctx, "citizenId"));
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.worker_assigned"));
                                        }))))
                        .then(literal("unassign")
                                .then(argument("citizenId", UuidArgument.uuid())
                                        .executes(ctx -> run(ctx.getSource(), () -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            WorldRegistry data = WorldRegistry.get(p.server);
                                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                                            AgricultureService.unassignNpcWorker(data, p.getUUID(), p.hasPermissions(3),
                                                    ent.id, UuidArgument.getUuid(ctx, "citizenId"));
                                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.worker_unassigned"));
                                        })))))
                .then(literal("storage")
                        .then(literal("add")
                                .executes(ctx -> registerLookedStorage(ctx.getSource(), "", false))
                                .then(argument("label", StringArgumentType.greedyString())
                                        .executes(ctx -> registerLookedStorage(ctx.getSource(), StringArgumentType.getString(ctx, "label"), false))))
                        .then(literal("remove").executes(ctx -> run(ctx.getSource(), () -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            BlockPos targetPos = lookedBlockPos(p);
                            WorldRegistry data = WorldRegistry.get(p.server);
                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                            AgricultureService.removeStorage(data, p.getUUID(), p.hasPermissions(3), ent.id, targetPos);
                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.storage_removed"));
                        }))))
                .then(literal("upgrade")
                        .then(literal("infrastructure").executes(ctx -> run(ctx.getSource(), () -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            WorldRegistry data = WorldRegistry.get(p.server);
                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                            long cost = AgricultureService.upgradeEnterprise(p.server, data, p.getUUID(), p.hasPermissions(3), ent.id, false);
                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.upgraded_infra", cost));
                        })))
                        .then(literal("irrigation").executes(ctx -> run(ctx.getSource(), () -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            WorldRegistry data = WorldRegistry.get(p.server);
                            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                            long cost = AgricultureService.upgradeEnterprise(p.server, data, p.getUUID(), p.hasPermissions(3), ent.id, true);
                            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.upgraded_irrigation", cost));
                        }))))
                .then(literal("delete").executes(ctx -> run(ctx.getSource(), () -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    WorldRegistry data = WorldRegistry.get(p.server);
                    FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
                    AgricultureService.deleteEnterprise(data, p.getUUID(), p.hasPermissions(3), ent.id);
                    p.sendSystemMessage(Component.translatable("hn.agriculture.msg.deleted"));
                })));

        dispatcher.register(root);

        // /hnc admin agriculture ... (OP level 3+)
        dispatcher.register(literal("hnc")
                .then(literal("admin").requires(src -> src.hasPermission(3))
                        .then(literal("agriculture")
                                .then(literal("status").executes(ctx -> adminStatus(ctx.getSource())))
                                .then(literal("matrix")
                                        .then(argument("ideology", StringArgumentType.word())
                                                .then(argument("enterpriseType", StringArgumentType.word())
                                                        .then(argument("percent", StringArgumentType.word())
                                                                .executes(ctx -> adminSetMatrix(ctx.getSource(),
                                                                        StringArgumentType.getString(ctx, "ideology"),
                                                                        StringArgumentType.getString(ctx, "enterpriseType"),
                                                                        StringArgumentType.getString(ctx, "percent")))))))
                                .then(literal("cap")
                                        .then(argument("key", StringArgumentType.word())
                                                .then(argument("value", DoubleArgumentType.doubleArg(0.0, 400.0))
                                                        .executes(ctx -> adminSetCap(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "key"),
                                                                DoubleArgumentType.getDouble(ctx, "value"))))))
                                .then(literal("climate")
                                        .then(argument("enforced", BoolArgumentType.bool())
                                                .executes(ctx -> adminSetClimate(ctx.getSource(), BoolArgumentType.getBool(ctx, "enforced")))))
                                .then(literal("reset").executes(ctx -> adminReset(ctx.getSource()))))));
    }

    private static int openGui(ServerPlayer p, UUID enterpriseId) {
        if (!AgricultureNetwork.openFarmGui(p, enterpriseId)) {
            showInfo(p);
        }
        return 1;
    }

    private static int showInfo(ServerPlayer p) {
        var resolved = AgricultureModifierEngine.resolve(p.serverLevel(), p.blockPosition(), Blocks.WHEAT);
        var prof = resolved.profile();
        var cli = resolved.climate();
        if (!prof.eligible()) {
            p.sendSystemMessage(Component.translatable("hn.agriculture.info.ineligible",
                    prof.parcelKind(), String.format(Locale.ROOT, "%.2f", cli.cropSuitability())));
            return 1;
        }
        p.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                "[HNC Agriculture] %s (%s) | Nation: %s (%s) | Crop: %+.0f%% (Ideo %+.0f%%, Ent %+.0f%%) | Yield: %+.0f%% | Livestock: %+.0f%% | NPC: %+.0f%% | Mach: %+.0f%% | Fuel: %+.0f%% | Climate: %.2f (%s, %.1f°C) | Effective: %.2fx",
                prof.enterpriseName() != null ? prof.enterpriseName() : ("Parcel " + prof.parcelId().toString().substring(0, 8)),
                prof.enterpriseType(),
                prof.nationName() != null ? prof.nationName() : "Independent",
                prof.ideologyId(),
                prof.finalNationalCropGrowth() * 100.0,
                prof.ideologyCropGrowth() * 100.0,
                prof.enterpriseCropGrowthDelta() * 100.0,
                prof.finalHarvestYield() * 100.0,
                prof.finalLivestock() * 100.0,
                prof.finalNpcFarmer() * 100.0,
                prof.machineryEfficiency() * 100.0,
                prof.fuelConsumptionDelta() * 100.0,
                cli.cropSuitability(), cli.seasonName(), cli.temperatureC(),
                resolved.effectiveCropGrowthMultiplier())));
        return 1;
    }

    private static int listEnterprises(ServerPlayer p) {
        WorldRegistry data = WorldRegistry.get(p.server);
        var nat = data.getPlayerNation(p.getUUID()).orElse(null);
        var list = nat != null ? data.agriculture.enterprisesInNation(nat.id()) : List.copyOf(data.agriculture.allEnterprises());
        p.sendSystemMessage(Component.literal("=== Registered Agricultural Enterprises (" + list.size() + ") ==="));
        for (FarmEnterprise e : list) {
            if (!e.active) continue;
            p.sendSystemMessage(Component.literal(" • " + e.name + " [" + e.type.name() + "] parcels=" + e.parcelIds.size()
                    + " workers=" + e.assignedWorkers.size() + " id=" + e.id));
        }
        return 1;
    }

    private static int registerLookedStorage(CommandSourceStack src, String label, boolean depot) throws CommandSyntaxException {
        return run(src, () -> {
            ServerPlayer p = src.getPlayerOrException();
            BlockPos pos = lookedBlockPos(p);
            WorldRegistry data = WorldRegistry.get(p.server);
            FarmEnterprise ent = requireEnterpriseHere(data, requireHere(p));
            AgricultureService.registerStorage(p.serverLevel(), data, p.getUUID(), p.hasPermissions(3), ent.id, pos, label, depot);
            p.sendSystemMessage(Component.translatable("hn.agriculture.msg.storage_registered"));
        });
    }

    private static BlockPos lookedBlockPos(ServerPlayer p) {
        HitResult hit = p.pick(5.0, 0.0F, false);
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            return bhr.getBlockPos();
        }
        return p.blockPosition();
    }

    private static ParcelView requireHere(ServerPlayer p) {
        return PropertyBook.effectiveParcel(p.server, p.serverLevel().dimension().location(), p.blockPosition())
                .orElseThrow(() -> new IllegalArgumentException("Stand inside a registered FARM plot or FARM quarter."));
    }

    private static FarmEnterprise requireEnterpriseHere(WorldRegistry data, ParcelView pv) {
        FarmEnterprise ent = data.agriculture.enterpriseForParcel(pv.id());
        if (ent == null || !ent.active) {
            throw new IllegalArgumentException("This FARM parcel does not belong to an agricultural enterprise. Create one with /farm create.");
        }
        return ent;
    }

    private static int adminStatus(CommandSourceStack src) {
        WorldRegistry data = WorldRegistry.get(src.getServer());
        var ov = data.agriculture.adminOverrides;
        src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[HNC Admin Agriculture] Enterprises=%d | StandaloneMeta=%d | MatrixOverrides=%d | Caps(crop=%.0f%%, yield=%.0f%%, live=%.0f%%, npc=%.0f%%, total=%.2fx) | HNS=%s",
                data.agriculture.enterprises.size(),
                data.agriculture.parcelMeta.size(),
                ov.cropMatrixOverrides.size(),
                (ov.maxCropGrowthCapOverride != null ? ov.maxCropGrowthCapOverride : AgricultureConfig.maxCropGrowthCap()) * 100.0,
                (ov.maxHarvestYieldCapOverride != null ? ov.maxHarvestYieldCapOverride : AgricultureConfig.maxHarvestYieldCap()) * 100.0,
                (ov.maxLivestockCapOverride != null ? ov.maxLivestockCapOverride : AgricultureConfig.maxLivestockCap()) * 100.0,
                (ov.maxNpcFarmerCapOverride != null ? ov.maxNpcFarmerCapOverride : AgricultureConfig.maxNpcFarmerCap()) * 100.0,
                ov.maxTotalMultiplierOverride != null ? ov.maxTotalMultiplierOverride : AgricultureConfig.maxTotalEffectiveMultiplier(),
                HnsClimateBridge.isHnsLoaded() ? "CONNECTED" : "ABSENT"
        )), false);
        return 1;
    }

    private static int adminSetMatrix(CommandSourceStack src, String ideo, String typeStr, String rawPct) throws CommandSyntaxException {
        return run(src, () -> {
            WorldRegistry data = WorldRegistry.get(src.getServer());
            FarmEnterpriseType type = FarmEnterpriseType.parse(typeStr);
            AgricultureService.check(type != null, "Unknown enterprise type: " + typeStr);
            String key = AgricultureAdminOverrides.matrixKey(ideo, type);
            UUID adminId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
            if ("reset".equalsIgnoreCase(rawPct) || "default".equalsIgnoreCase(rawPct)) {
                data.agriculture.adminOverrides.cropMatrixOverrides.remove(key);
            } else {
                double pct = Double.parseDouble(rawPct);
                AgricultureService.check(pct >= -50.0 && pct <= 150.0, "Percent must be in [-50, 150].");
                data.agriculture.adminOverrides.cropMatrixOverrides.put(key, pct / 100.0);
            }
            data.agriculture.adminOverrides.recordAudit(adminId, data.chronicle.calendar().currentEpochSeconds(),
                    "MATRIX_OVERRIDE", key + " -> " + rawPct);
            AgricultureModifierEngine.invalidateAll();
            data.setDirty();
            src.sendSuccess(() -> Component.literal("[HNC Admin Agriculture] Updated " + key + " -> " + rawPct), true);
        });
    }

    private static int adminSetCap(CommandSourceStack src, String key, double val) throws CommandSyntaxException {
        return run(src, () -> {
            WorldRegistry data = WorldRegistry.get(src.getServer());
            var ov = data.agriculture.adminOverrides;
            switch (key.trim().toLowerCase(Locale.ROOT)) {
                case "crop" -> ov.maxCropGrowthCapOverride = Math.max(0.0, Math.min(1.5, val / 100.0));
                case "yield" -> ov.maxHarvestYieldCapOverride = Math.max(0.0, Math.min(1.5, val / 100.0));
                case "livestock" -> ov.maxLivestockCapOverride = Math.max(0.0, Math.min(1.5, val / 100.0));
                case "npc" -> ov.maxNpcFarmerCapOverride = Math.max(0.0, Math.min(1.5, val / 100.0));
                case "machinery" -> ov.maxMachineryCapOverride = Math.max(0.0, Math.min(1.0, val / 100.0));
                case "fuel" -> ov.maxFuelReductionCapOverride = Math.max(0.0, Math.min(0.6, val / 100.0));
                case "total" -> ov.maxTotalMultiplierOverride = Math.max(1.0, Math.min(4.0, val));
                default -> throw new IllegalArgumentException("Unknown cap key (use crop/yield/livestock/npc/machinery/fuel/total).");
            }
            UUID adminId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
            ov.recordAudit(adminId, data.chronicle.calendar().currentEpochSeconds(), "CAP_OVERRIDE", key + "=" + val);
            AgricultureModifierEngine.invalidateAll();
            data.setDirty();
            src.sendSuccess(() -> Component.literal("[HNC Admin Agriculture] Set cap " + key + " = " + val), true);
        });
    }

    private static int adminSetClimate(CommandSourceStack src, boolean enforced) {
        WorldRegistry data = WorldRegistry.get(src.getServer());
        data.agriculture.adminOverrides.climateRestrictionsOverride = enforced;
        UUID adminId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        data.agriculture.adminOverrides.recordAudit(adminId, data.chronicle.calendar().currentEpochSeconds(),
                "CLIMATE_ENFORCEMENT", String.valueOf(enforced));
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
        src.sendSuccess(() -> Component.literal("[HNC Admin Agriculture] Climate enforcement = " + enforced), true);
        return 1;
    }

    private static int adminReset(CommandSourceStack src) {
        WorldRegistry data = WorldRegistry.get(src.getServer());
        UUID adminId = src.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
        data.agriculture.adminOverrides.cropMatrixOverrides.clear();
        data.agriculture.adminOverrides.maxCropGrowthCapOverride = null;
        data.agriculture.adminOverrides.maxHarvestYieldCapOverride = null;
        data.agriculture.adminOverrides.maxLivestockCapOverride = null;
        data.agriculture.adminOverrides.maxNpcFarmerCapOverride = null;
        data.agriculture.adminOverrides.maxMachineryCapOverride = null;
        data.agriculture.adminOverrides.maxFuelReductionCapOverride = null;
        data.agriculture.adminOverrides.maxTotalMultiplierOverride = null;
        data.agriculture.adminOverrides.climateRestrictionsOverride = null;
        data.agriculture.adminOverrides.recordAudit(adminId, data.chronicle.calendar().currentEpochSeconds(), "RESET_ALL", "Reset to config defaults");
        AgricultureModifierEngine.invalidateAll();
        data.setDirty();
        src.sendSuccess(() -> Component.literal("[HNC Admin Agriculture] Reset all live overrides to config defaults."), true);
        return 1;
    }

    @FunctionalInterface
    private interface Action {
        void run() throws Exception;
    }

    private static int run(CommandSourceStack src, Action action) throws CommandSyntaxException {
        try {
            action.run();
            return 1;
        } catch (CommandSyntaxException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new SimpleCommandExceptionType(Component.literal(ex.getMessage() == null ? "Action failed." : ex.getMessage())).create();
        }
    }
}
