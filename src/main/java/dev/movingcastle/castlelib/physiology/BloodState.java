package dev.movingcastle.castlelib.physiology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Swallowed blood (§9.4, part 2c2; body codec key {@code blood}, BODY scope: a new body after a death starts empty). The
 * gut load is closed form: {@code gutMl} mL at {@code gutStamp}, halving every game hour (gastric emptying). Never a
 * transfusion: nothing here refills a blood-loss cap. Game clock.
 */
public final class BloodState {
    /** mL of blood in the stomach as of {@link #gutStamp}. */
    double gutMl;
    /** Overworld game tick {@link #gutMl} is as of; {@link BodyData#UNSET} = empty. */
    long gutStamp = BodyData.UNSET;
    /** Food points owed below one whole point (the rate is per mL; vanilla food is whole points). */
    double foodCarry;

    /** The gut load at game tick {@code game} (0 when empty). */
    double gutAt(long game) {
        if (gutStamp == BodyData.UNSET || !(gutMl > 0)) {
            return 0.0;
        }
        return gutMl * Math.pow(0.5, Math.max(0, game - gutStamp) / PhysiologyTuning.BLOOD_GUT_HALF_GAME_TICKS);
    }

    /** Empties the gut (a vomit). */
    void empty() {
        gutMl = 0.0;
        gutStamp = BodyData.UNSET;
    }

    void copyFrom(BloodState o) {
        gutMl = o.gutMl;
        gutStamp = o.gutStamp;
        foodCarry = o.foodCarry;
    }

    static final Codec<BloodState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.DOUBLE.optionalFieldOf("gut_ml", 0.0).forGetter(b -> b.gutMl),
            Codec.LONG.optionalFieldOf("gut_stamp", BodyData.UNSET).forGetter(b -> b.gutStamp),
            Codec.DOUBLE.optionalFieldOf("food_carry", 0.0).forGetter(b -> b.foodCarry)
    ).apply(i, (ml, stamp, carry) -> {
        BloodState b = new BloodState();
        b.gutMl = ml;
        b.gutStamp = stamp;
        b.foodCarry = carry;
        return b;
    }));
}
