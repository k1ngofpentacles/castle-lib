package dev.movingcastle.castlelib.world.brain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/** How a herd of this type flees (read by the flight cast in a later part; phase 1a only carries it). */
public enum FlightMode {
    SCATTER,
    RUN,
    BUNCH_DEFEND;

    public static final Codec<FlightMode> CODEC = Codec.STRING.comapFlatMap(s -> {
        try {
            return DataResult.success(valueOf(s));
        } catch (IllegalArgumentException e) {
            return DataResult.error(() -> "unknown flight_mode " + s);
        }
    }, FlightMode::name);
}
