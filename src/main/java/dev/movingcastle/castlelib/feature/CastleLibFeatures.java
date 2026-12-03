package dev.movingcastle.castlelib.feature;

import com.mojang.serialization.MapCodec;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.window.CombatWindows;
import dev.movingcastle.castlelib.combat.window.PerfectBlock;
import dev.movingcastle.castlelib.content.ElectrumContent;
import dev.movingcastle.castlelib.content.SilverOreContent;
import java.util.Set;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Opt-in switches for Castle Lib's kept systems (split S1b). A dependent calls {@link #require} from its mod constructor;
 * Castle Lib constructs first, so it cannot decide then. The set freezes at the first {@link RegisterEvent} on Castle Lib's
 * mod bus (HIGHEST priority): every mod constructor has finished by the registry phase, and nothing is registered yet.
 * Entries are then registered straight from that event (no DeferredRegister, whose entry list is read by its own listener),
 * and game-bus handlers are registered only for enabled systems, so a disabled system costs nothing.
 *
 * <pre>CastleLibFeatures.require(Feature.ELECTRUM, Feature.SILVER_ORES);</pre>
 */
public final class CastleLibFeatures {
    private static final FeatureSet SET = new FeatureSet();

    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, CastleLib.MODID);

    private CastleLibFeatures() {
    }

    /** Asks for features; call during mod construction. A later call logs a warning and does nothing. */
    public static void require(Feature... features) {
        SET.require(features);
    }

    public static boolean enabled(Feature feature) {
        return SET.enabled(feature);
    }

    public static boolean frozen() {
        return SET.frozen();
    }

    public static Set<Feature> requested() {
        return SET.requested();
    }

    /** The global set (tests read it). */
    public static FeatureSet set() {
        return SET;
    }

    /** From {@code CastleLib}'s constructor: the data condition and the freeze and registration listener. */
    public static void init(IEventBus modBus) {
        CONDITIONS.register("feature", () -> FeatureCondition.CODEC);
        CONDITIONS.register(modBus);
        modBus.addListener(EventPriority.HIGHEST, CastleLibFeatures::onRegister);
        ElectrumContent.initTabs(modBus);
        SilverOreContent.initTabs(modBus);
        bridge();
    }

    /**
     * SPLIT BRIDGE: remove when the Concilium and Horizons ports declare {@code require(COMBAT_WINDOWS)} themselves
     * (their own split steps). Until then Castle Lib asks on their behalf.
     */
    private static void bridge() {
        var mods = net.neoforged.fml.ModList.get();
        if (mods.isLoaded("thaumicconcilium") || mods.isLoaded("thaumichorizons")) {
            SET.require(Feature.COMBAT_WINDOWS);
        }
    }

    private static void onRegister(RegisterEvent event) {
        if (SET.freeze()) {
            if (SET.enabled(Feature.COMBAT_WINDOWS)) {
                NeoForge.EVENT_BUS.register(CombatWindows.class);
                NeoForge.EVENT_BUS.register(PerfectBlock.class);
            }
            if (SET.enabled(Feature.STRUCTURE_PALETTES)) {
                dev.movingcastle.castlelib.structure.PaletteSwap.registerTables();
            }
        }
        if (SET.enabled(Feature.ELECTRUM)) {
            ElectrumContent.register(event);
        }
        if (SET.enabled(Feature.SILVER_ORES)) {
            SilverOreContent.register(event);
        }
        if (SET.enabled(Feature.STRUCTURE_PALETTES)) {
            dev.movingcastle.castlelib.structure.PaletteSwap.register(event);
        }
    }
}
