package dev.movingcastle.castlelib.physiology;

import java.lang.reflect.Method;
import java.util.OptionalInt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

/**
 * Sleep Quality's night score, read once at waking (design §7.2b; scout note
 * {@code docs/scouting/castle-research/sleepquality-api.md}). Sleep Quality 2.0.1 stores no score, so this calls its public
 * {@code net.fudge.sleepquality.util.SleepQualityCalculator.calculateSleepQuality(Player, BlockPos)} and the result's
 * {@code getScore()} (int); both signatures checked with javap on the 2.0.1 jar. <b>Reflection only</b>: the mod is GPLv3,
 * so Castle Lib never compiles against it and copies nothing. The handles are looked up once; the mod absent or any
 * reflection failure gives no score (the caller uses 1.0) with one WARN.
 */
final class SleepQualityScore {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_physiology");
    static final String MOD_ID = "sleepquality";
    private static final String CALCULATOR = "net.fudge.sleepquality.util.SleepQualityCalculator";

    private static volatile boolean resolved;
    private static volatile boolean warned;
    private static Method calculate;
    private static Method getScore;

    private SleepQualityScore() {
    }

    /** The night score for a bed at {@code bed}, or empty (mod absent, no bed, reflection failure). */
    static OptionalInt score(Player player, BlockPos bed) {
        if (!resolve()) {
            return OptionalInt.empty();
        }
        if (bed == null) {
            return OptionalInt.empty();
        }
        try {
            Object result = calculate.invoke(null, player, bed);
            if (result == null) {
                warnOnce("calculateSleepQuality returned null");
                return OptionalInt.empty();
            }
            return OptionalInt.of(((Number) getScore.invoke(result)).intValue());
        } catch (ReflectiveOperationException | RuntimeException e) {
            warnOnce("reading the score failed: " + e);
            return OptionalInt.empty();
        }
    }

    /** Whether the handles are ready (looked up once). */
    private static synchronized boolean resolve() {
        if (resolved) {
            return calculate != null;
        }
        resolved = true;
        if (!ModList.get().isLoaded(MOD_ID)) {
            warnOnce("Sleep Quality (" + MOD_ID + ") is not loaded: sleep quality multiplier 1.0");
            return false;
        }
        try {
            Class<?> calc = Class.forName(CALCULATOR);
            Method c = calc.getMethod("calculateSleepQuality", Player.class, BlockPos.class);
            Method s = c.getReturnType().getMethod("getScore");
            if (s.getReturnType() != int.class) {
                throw new NoSuchMethodException("getScore does not return int: " + s.getReturnType());
            }
            calculate = c;
            getScore = s;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("Sleep Quality is loaded but its calculator was not found (" + e + "): multiplier 1.0");
            return false;
        }
    }

    private static void warnOnce(String what) {
        if (!warned) {
            warned = true;
            LOG.warn("sleep quality: {}", what);
        }
    }
}
