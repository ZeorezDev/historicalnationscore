package dev.zeorez.historicalnations;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import dev.zeorez.historicalnations.command.NationCommands;
import dev.zeorez.historicalnations.integration.TerritoryHooks;
import dev.zeorez.historicalnations.integration.TownTerritories;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

@Mod(HistoricalNations.ID)
public final class HistoricalNations {
    public static final String ID = "historical_nations";

    public HistoricalNations() {
        // First, so a prisoner's action is refused before any other handler acts on it.
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.property.Justice.class);
        dev.zeorez.historicalnations.population.PopulationCommands.init();
        dev.zeorez.historicalnations.military.MilitaryCommands.init();
        dev.zeorez.historicalnations.core.PollingBlocks.register(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus());
        dev.zeorez.historicalnations.gui.TravelNetwork.register();
        dev.zeorez.historicalnations.rtp.RtpNetwork.register();
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.rtp.RtpServer.class);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER,
                dev.zeorez.historicalnations.rtp.RtpConfig.SPEC, "historical_nations-rtp.toml");
        dev.zeorez.historicalnations.gui.BallotNetwork.register();
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.PollingBlocks::protect);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.PollingBlocks::tossed);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST,dev.zeorez.historicalnations.core.PollingBlocks::interact);
        dev.zeorez.historicalnations.gui.PanelNetwork.register();
        dev.zeorez.historicalnations.map.MapNetwork.register();
        dev.zeorez.historicalnations.war.WarNetwork.register();
        dev.zeorez.historicalnations.shop.ShopNetwork.register();
        dev.zeorez.historicalnations.industry.FactoryNetwork.register();
        dev.zeorez.historicalnations.parliament.ParliamentNetwork.register();
        dev.zeorez.historicalnations.chronicle.ChronicleNetwork.register();
        dev.zeorez.historicalnations.party.PartyBrandingNetwork.register();
        dev.zeorez.historicalnations.ideology.IdeologyNetwork.register();
        dev.zeorez.historicalnations.agriculture.AgricultureNetwork.register();
        dev.zeorez.historicalnations.property.PropertyNetwork.register();
        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                net.minecraftforge.api.distmarker.Dist.CLIENT,
                () -> dev.zeorez.historicalnations.client.MapClientInit::initClientNetwork);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, dev.zeorez.historicalnations.core.Travel.SPEC,"historical_nations-travel.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, TerritoryConfig.SPEC);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.property.QuarterCommands.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.property.ParcelProtection.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.property.PropertyBridge.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.property.TerritoryNotifier.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.war.WarProtection.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.shop.ShopProtection.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.ideology.NationalGameplayHooks.class);
        MinecraftForge.EVENT_BUS.register(dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks.class);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.DailyFinance::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.FactoryPayroll::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.TradeCommands::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.DailyFinance::login);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.industry.FactoryApproval::login);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.war.WarService::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.war.WarService::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.PoliticalMapServer::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.PoliticalMapServer::onPlayerLogout);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.PoliticalMapServer::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onPlayerTick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onPlayerLogin);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onPlayerRespawn);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onPlayerChangedDimension);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onPlayerLogout);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.map.WorldBoundsEnforcer::onEntityTeleport);
        MinecraftForge.EVENT_BUS.addListener(TerritoryHooks::register);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, dev.zeorez.historicalnations.core.PoliticsConfig.SPEC, "historical_nations-politics.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, dev.zeorez.historicalnations.agriculture.AgricultureConfig.SPEC, "historical_nations-agriculture.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, dev.zeorez.historicalnations.property.PropertyConfig.SPEC, "historical_nations-property.toml");
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.Politics::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.ideology.PoliticalReformService::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.parliament.ParliamentService::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.chronicle.ChronicleService::tick);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.chronicle.ChronicleService::onPlayerLogin);
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.chronicle.ChronicleService::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> {
            dev.zeorez.historicalnations.party.PartyBrandingNetwork.clearServerSessions();
            dev.zeorez.historicalnations.agriculture.AgricultureGameplayHooks.clearRuntimeCaches();
            dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.invalidateAll();
            dev.zeorez.historicalnations.property.PropertyPolicyEngine.invalidateAll();
        });
        MinecraftForge.EVENT_BUS.addListener(dev.zeorez.historicalnations.core.CivicCommands::logout);
        dev.zeorez.historicalnations.compat.create.CreateCompat.init();
        MinecraftForge.EVENT_BUS.addListener(this::serverStarted);
        MinecraftForge.EVENT_BUS.addListener(this::registerCommands);
    }

    private void serverStarted(ServerStartedEvent event) {
        if (!TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.get()) {
            int maxTownLimit = TerritoryConfig.maxTownClaimLimit();
            int opacLimit = xaero.pac.common.server.config.ServerConfig.CONFIG.maxPlayerClaims.get();
            if (opacLimit < maxTownLimit) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "OPAC maxPlayerClaims ({}) is lower than the highest HNC town level claim limit ({}) and grantTownClaimCapacityInOpac is false. "
                                + "Mayors of high-level towns will be capped by OPAC until maxPlayerClaims is raised in openpartiesandclaims-server.toml.",
                        opacLimit, maxTownLimit);
            }
        }
        dev.zeorez.historicalnations.geography.Geography.get(event.getServer()).reload(event.getServer());
        dev.zeorez.historicalnations.ideology.IdeologyRegistry.reload(event.getServer());
        new TownTerritories(event.getServer()).reconcile();
        dev.zeorez.historicalnations.core.Politics.recover(event.getServer());
        dev.zeorez.historicalnations.shop.ShopRecoveryJournal.get(event.getServer()).recoverSavedDataOnStartup();
        dev.zeorez.historicalnations.chronicle.ChronicleService.onServerStarted(event.getServer());
    }

    private void registerCommands(RegisterCommandsEvent event) {
        NationCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.industry.FactoryCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.core.CivicCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.parliament.ParliamentCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.command.WarCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.command.ShopCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.core.TradeCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.core.EconomyCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.property.PropertyCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.property.ResidentCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.chronicle.ChronicleCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.population.PopulationCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.military.MilitaryCommands.register(event.getDispatcher());
        dev.zeorez.historicalnations.agriculture.FarmCommands.register(event.getDispatcher());
        var dispatcher = event.getDispatcher();
        dispatcher.register(net.minecraft.commands.Commands.literal("t").redirect(dispatcher.getRoot().getChild("town")));
        dispatcher.register(net.minecraft.commands.Commands.literal("n").redirect(dispatcher.getRoot().getChild("nation")));
    }
}
