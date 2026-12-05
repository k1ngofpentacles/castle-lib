package dev.movingcastle.castlelib.rig;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * lq-440 part B, PROVISIONAL(eye-on-the-neck): whose eye is on the neck. The setting {@code eye_on_neck} is per player; the server learns it from
 * {@link EyeSwitchPayload} (sent at login and on change) and keeps the players who turned it off (default on until told). Common code. On a
 * LAN host the client and the integrated server share this set, which is right: the host's own entry is written by the host's config.
 */
public final class RigEyeSwitch {
    private static final Set<UUID> OFF = ConcurrentHashMap.newKeySet();

    private RigEyeSwitch() {
    }

    public static boolean isOn(UUID player) {
        return !OFF.contains(player);
    }

    public static void set(UUID player, boolean on) {
        if (on) OFF.remove(player);
        else OFF.add(player);
    }

    public static void forget(UUID player) {
        OFF.remove(player);
    }
}
