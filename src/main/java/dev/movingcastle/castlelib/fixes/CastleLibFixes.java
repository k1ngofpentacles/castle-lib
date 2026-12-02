package dev.movingcastle.castlelib.fixes;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * Player switches for the Thaumaturge 1.1.1 fixes ({@code config/castlelib-common.toml}, section {@code fixes}) and the
 * record of which fix mixins applied. Fix mixins call {@link #on(Fix)}; it reads static booleans refreshed when the config
 * loads or reloads, never the config itself.
 */
public final class CastleLibFixes {
    /** The fixes; the field order is the config order. */
    public enum Fix {
        GOLEM_PRESS_EXACT_ITEMS,
        AMULET_WHOLE_VIS_RECHARGE,
        STABILIZED_NODES_DO_NOT_DECAY,
        HUNGRY_NODE_SPARES_ITS_SHIP,
        RIFT_RESPECTS_WARDS
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final Fix[] ALL = Fix.values();
    private static final Set<String> APPLIED = Collections.synchronizedSet(new TreeSet<>());
    private static final ModConfigSpec.BooleanValue[] VALUES = new ModConfigSpec.BooleanValue[ALL.length];
    private static final ModConfigSpec.BooleanValue HOST_CANARY;
    private static final ModConfigSpec.BooleanValue MAGIC_BEES_ORE;
    private static final ModConfigSpec.BooleanValue PHYSIOLOGY_ENABLED;
    /** Physiology switch (section physiology); true until the config loads; tests flip it by reflection. */
    private static volatile boolean PHYSIOLOGY = true;
    public static final ModConfigSpec SPEC;
    /** Defaults to true until the config loads. */
    private static final boolean[] ENABLED = {true, true, true, true, true};

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("fixes");
        VALUES[Fix.GOLEM_PRESS_EXACT_ITEMS.ordinal()] = b
                .comment("The golem press takes only the exact items a golem needs (Thaumaturge 1.1.1 could take tools that share a tag).")
                .define("golemPressExactItems", true);
        VALUES[Fix.AMULET_WHOLE_VIS_RECHARGE.ordinal()] = b
                .comment("An amulet recharge no longer drains aura and gives nothing back.")
                .define("amuletWholeVisRecharge", true);
        VALUES[Fix.STABILIZED_NODES_DO_NOT_DECAY.ordinal()] = b
                .comment("Drained nodes on an advanced stabilizer no longer decay to nothing.")
                .define("stabilizedNodesDoNotDecay", true);
        VALUES[Fix.HUNGRY_NODE_SPARES_ITS_SHIP.ordinal()] = b
                .comment("A hungry node on an airship no longer eats its own ship or warded blocks.")
                .define("hungryNodeSparesItsShip", true);
        VALUES[Fix.RIFT_RESPECTS_WARDS.ordinal()] = b
                .comment("A flux rift no longer erases warded blocks.")
                .define("riftRespectsWards", true);
        b.pop();
        b.push("canary");
        HOST_CANARY = b
                .comment("Check at startup that mods built for Thaumaturge find every Thaumaturge class and member they use; logs a warning naming the mod if not.")
                .define("hostCanary", true);
        b.pop();
        b.push("compat");
        MAGIC_BEES_ORE = b
                .comment("Bring back Magic Bees' ore bee species (silver) that Magic Bees drops because tags are not bound yet when Forestry loads species.")
                .define("magicBeesOreSpecies", true);
        b.pop();
        b.push("physiology");
        PHYSIOLOGY_ENABLED = b
                .comment("The hidden player body (reserve, adrenaline, strain, glycogen, fatigue) and its effect on combat. Off: every combat hook is neutral and nothing is written.")
                .define("enabled", true);
        b.pop();
        SPEC = b.build();
    }

    /** Whether the Magic Bees ore species compat is on (true before the config loads). */
    public static boolean magicBeesOreSpecies() {
        try {
            return MAGIC_BEES_ORE.get();
        } catch (IllegalStateException e) {
            return true;
        }
    }

    /** Whether physiology is on (config {@code physiology.enabled}; true before the config loads). */
    public static boolean physiology() {
        return PHYSIOLOGY;
    }

    private CastleLibFixes() {
    }

    /** Whether the player has this fix switched on (true before the config loads). */
    public static boolean on(Fix fix) {
        return ENABLED[fix.ordinal()];
    }

    /** Simple class names of the fix mixins that applied; empty when Thaumaturge is not 1.1.1. */
    public static Set<String> applied() {
        synchronized (APPLIED) {
            return Collections.unmodifiableSet(new TreeSet<>(APPLIED));
        }
    }

    /** Called by the mixin plugin after a fix mixin applied. */
    public static void markApplied(String simpleName) {
        APPLIED.add(simpleName);
    }

    /** Registers the config and its listeners; call from the mod constructor. */
    public static void init(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, SPEC);
        modBus.addListener(CastleLibFixes::onConfig);
        modBus.addListener(CastleLibFixes::onSetup);
    }

    private static void onConfig(ModConfigEvent event) {
        if (event.getConfig().getSpec() != SPEC) return;
        if (!(event instanceof ModConfigEvent.Loading) && !(event instanceof ModConfigEvent.Reloading)) return;
        for (int i = 0; i < ALL.length; i++) ENABLED[i] = VALUES[i].get();
        PHYSIOLOGY = PHYSIOLOGY_ENABLED.get();
    }

    private static void onSetup(FMLCommonSetupEvent event) {
        try {
            if (HOST_CANARY.get()) dev.movingcastle.castlelib.canary.HostCanary.start();
        } catch (Throwable t) {
            LOGGER.debug("[castlelib] Host canary not started", t);
        }
        Set<String> applied = applied();
        if (!applied.isEmpty()) LOGGER.info("[castlelib] Thaumaturge fixes applied: {}", String.join(", ", applied));
    }
}
