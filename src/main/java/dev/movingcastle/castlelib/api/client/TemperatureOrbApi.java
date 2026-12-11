package dev.movingcastle.castlelib.api.client;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Client API of the temperature orb. Interstice sets the second-tenancy flag: while it is true the orb is drawn the violet
 * way (violet at rest, a second small light drifting in the glass). Default false (the quiet way).
 */
public final class TemperatureOrbApi {
    private static volatile BooleanSupplier secondTenancy = () -> false;

    private TemperatureOrbApi() {
    }

    /** Replaces the flag source; asked once per drawn frame, on the client thread. */
    public static void setSecondTenancy(BooleanSupplier flag) {
        secondTenancy = Objects.requireNonNull(flag);
    }

    /** The flag now. */
    public static boolean secondTenancy() {
        return secondTenancy.getAsBoolean();
    }
}
