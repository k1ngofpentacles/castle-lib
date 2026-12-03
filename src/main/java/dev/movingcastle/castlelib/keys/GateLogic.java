package dev.movingcastle.castlelib.keys;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * The decisions the client gate makes, as pure functions so GameTests can call them headless (the classes that apply them
 * touch {@code KeyMapping} and the Controls screen, which only exist on a client).
 */
public final class GateLogic {
    private GateLogic() {
    }

    /** A gate is open when its rule passes, and, for a legacy per-menu key, the pack config line shows legacy keys. */
    public static boolean open(boolean rulePasses, boolean legacy, boolean showLegacy) {
        return rulePasses && (!legacy || showLegacy);
    }

    /** {@code GatedContext.isActive}: the gate is open and the wrapped context is active. */
    public static boolean active(boolean open, boolean innerActive) {
        return open && innerActive;
    }

    /**
     * {@code GatedContext.conflicts}: both gates open (an unavailable key takes no part in conflicts, on either side) and
     * the wrapped contexts conflict. An ungated {@code other} is open.
     */
    public static boolean conflicts(boolean selfOpen, boolean otherOpen, boolean innerConflicts) {
        return selfOpen && otherOpen && innerConflicts;
    }

    /** Whether the Controls list shows an entry: ungated, or gate open, or the K3 button is on. */
    public static boolean listed(boolean gated, boolean open, boolean showUnavailable) {
        return !gated || open || showUnavailable;
    }

    /**
     * Gate check (K6): the names of mappings that belong to one of our mods ({@code key.<modid>.}) and are not gated.
     * {@code gatedByName} maps a mapping name to whether its context is a gate.
     */
    public static List<String> ungated(Map<String, Boolean> gatedByName, Collection<String> modIds) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Boolean> e : gatedByName.entrySet()) {
            if (e.getValue()) {
                continue;
            }
            for (String id : modIds) {
                if (e.getKey().startsWith("key." + id + ".")) {
                    out.add(e.getKey());
                    break;
                }
            }
        }
        out.sort(null);
        return out;
    }
}
