package dev.movingcastle.castlelib.portal;

import dev.movingcastle.castlelib.portal.commands.AeroPortalsCommands;
import dev.movingcastle.castlelib.portal.compat.AeronauticsBalloonFixup;
import dev.movingcastle.castlelib.portal.compat.BuiltinCarriers;
import dev.movingcastle.castlelib.portal.compat.BuiltinNbtFixups;
import dev.movingcastle.castlelib.portal.compat.SimulatedDockingFixup;
import dev.movingcastle.castlelib.portal.compat.SimulatedRopeFixup;
import dev.movingcastle.castlelib.portal.compat.SimulatedSwivelFixup;
import dev.movingcastle.castlelib.portal.config.AeroPortalsConfig;
import dev.movingcastle.castlelib.portal.core.BuiltinPortalTypes;
import dev.movingcastle.castlelib.portal.events.PlayerPortalSizeMatcher;
import dev.movingcastle.castlelib.portal.events.ServerTickHandler;
import dev.movingcastle.castlelib.portal.events.VanillaPortalCanceller;
import dev.movingcastle.castlelib.portal.events.WorldUnloadHandler;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Start-up for the ship portal crossing (adapted from AeroPortals' mod class, MIT, commit 11d05a3; see NOTICE). Reached only
 * from the {@code CastleLib} constructor only when Sable is loaded, so without Sable no class in {@code portal/} is
 * ever loaded. Registers the SERVER config, the log-level listeners, common setup and every game-bus listener (the source
 * mod used {@code @EventBusSubscriber}; here nothing in {@code portal/} is annotated, so nothing loads it at construction).
 */
public final class PortalBootstrap {
    public static final Logger LOGGER = LoggerFactory.getLogger("CastleLib portals");
    public static final String CONFIG_FILE = "castlelib-portals-server.toml";

    /** True once {@link #init} ran (only ever with Sable present). Kept as a flag so the source mod's checks compile as written. */
    public static boolean sableLoaded = false;

    private PortalBootstrap() {
    }

    public static void init(IEventBus modBus, ModContainer container) {
        sableLoaded = true;
        container.registerConfig(ModConfig.Type.SERVER, AeroPortalsConfig.SPEC, CONFIG_FILE);
        modBus.addListener(PortalBootstrap::onCommonSetup);
        modBus.addListener(PortalBootstrap::onConfigLoad);
        modBus.addListener(PortalBootstrap::onConfigReload);

        NeoForge.EVENT_BUS.register(AeroPortalsCommands.class);
        NeoForge.EVENT_BUS.register(PlayerPortalSizeMatcher.class);
        NeoForge.EVENT_BUS.register(ServerTickHandler.class);
        NeoForge.EVENT_BUS.register(VanillaPortalCanceller.class);
        NeoForge.EVENT_BUS.register(WorldUnloadHandler.class);
        NeoForge.EVENT_BUS.register(dev.movingcastle.castlelib.portal.events.PortalIndexEvents.class);
        NeoForge.EVENT_BUS.register(AeronauticsBalloonFixup.class);
        NeoForge.EVENT_BUS.register(SimulatedDockingFixup.class);
        NeoForge.EVENT_BUS.register(SimulatedRopeFixup.class);
        NeoForge.EVENT_BUS.register(SimulatedSwivelFixup.class);
    }

    private static void onConfigLoad(ModConfigEvent.Loading event) {
        applyLogLevel(event.getConfig());
    }

    private static void onConfigReload(ModConfigEvent.Reloading event) {
        applyLogLevel(event.getConfig());
    }

    private static void applyLogLevel(ModConfig config) {
        if (config.getSpec() != AeroPortalsConfig.SPEC) return;
        boolean verbose = AeroPortalsConfig.VERBOSE_LOGGING.get();
        Configurator.setLevel(LOGGER.getName(), verbose ? Level.DEBUG : Level.INFO);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            LOGGER.info("[CastleLib/portals] common setup: sable loaded={}", sableLoaded);
            dev.movingcastle.castlelib.portal.core.PortalIndex.setup();
            BuiltinPortalTypes.register();
            BuiltinCarriers.register();
            BuiltinNbtFixups.register();
        });
    }
}
