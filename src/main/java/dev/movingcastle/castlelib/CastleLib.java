package dev.movingcastle.castlelib;

import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/**
 * Castle Lib: shared hooks for Thaumaturge add-ons. Nothing is registered on the server; the creature-cell parser
 * ({@code construct.EntityCellSpec}) is common code, everything that draws lives under {@code client}.
 */
@Mod(CastleLib.MODID)
public final class CastleLib {
    public static final String MODID = "castlelib";

    public CastleLib(IEventBus modBus, ModContainer container) {
        CastleLibFixes.init(modBus, container);
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, dev.movingcastle.castlelib.combat.dodge.client.DodgeClientConfig.SPEC);
        // Dynamic keybinds: the owner-synced flag attachment (common) and the client-only config file for the keys.
        dev.movingcastle.castlelib.keys.KeyFlags.init(modBus);
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, dev.movingcastle.castlelib.keys.KeysConfig.SPEC, dev.movingcastle.castlelib.keys.KeysConfig.FILE);
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, dev.movingcastle.castlelib.hud.HudConfig.SPEC, dev.movingcastle.castlelib.hud.HudConfig.FILE);
        // Animation batch 0 part D: castlelib-anim-client.toml, the config screen (Mods > Castle Lib > Config) and the clip group gate.
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) dev.movingcastle.castlelib.client.anim.AnimClientConfig.init(modBus, container);
        dev.movingcastle.castlelib.mobcast.CastRegistries.init(modBus);
        // Split S1b: electrum, silver ores and combat windows load only when a dependent calls CastleLibFeatures.require.
        dev.movingcastle.castlelib.feature.CastleLibFeatures.init(modBus);
        // Physic and Wine leave later (always on until then); they used to ride ElectrumContent.init.
        dev.movingcastle.castlelib.content.PhysicContent.init(modBus);
        dev.movingcastle.castlelib.content.WineContent.init(modBus);
        dev.movingcastle.castlelib.combat.window.PerfectBlockFx.init(modBus); // lq-406e3: the perfect block's sound
        dev.movingcastle.castlelib.physiology.Physiology.init(modBus);
        // World brain phase 1a: switch, tables, index, commands (SERVER config castlelib-server.toml).
        dev.movingcastle.castlelib.world.brain.WorldBrain.init(modBus, container);
        // Strike wind-up (lq-344 S3a): SERVER config combat.strikeWindup, default off.
        dev.movingcastle.castlelib.combat.strike.StrikeConfig.init(container);
        // Axe of the Stream shared core (compat/stream): tier data reload; Dynamic Trees and Sable Trees types stay behind gates.
        dev.movingcastle.castlelib.compat.stream.StreamBootstrap.init();
        var mods = net.neoforged.fml.ModList.get();
        if (mods.isLoaded("magicbees") && mods.isLoaded("forestry")) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(dev.movingcastle.castlelib.compat.MagicBeesOreSpecies.class);
        }
        // Ship portal crossing (portal/, adapted from AeroPortals): every class there may name Sable, so none is reached
        // without it. This class names no Sable type.
        if (mods.isLoaded("sable")) {
            dev.movingcastle.castlelib.portal.PortalBootstrap.init(modBus, container);
            // Sable chunk guard (USER :913): its placeholder chunks are dropped when the server stops.
            dev.movingcastle.castlelib.compat.sable.SablePlaceholders.init();
        }
    }
}
