package dev.movingcastle.castlelib.combat.dodge.client;

import dev.movingcastle.castlelib.client.anim.MovesetKinds;
import dev.movingcastle.castlelib.client.anim.SliceDraw;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;

/**
 * PROVISIONAL(dodge-roll-armed-v1.1): the one rule for "this dodge is the armed roll", shared by the clip choice ({@code AnimBindings.resolve}) and the travel
 * ({@code RollDrive.begin}). It is decided from what the player holds, never from the clip a press started: the main-hand item's moveset kind is sword or mace
 * AND the slice set for that kind is present on this client ({@code SliceDraw.set(kind) != null}, the test the slice guards use), and the direction is forward, left
 * or right (never backward or the backstep).
 */
public final class RollArmed {
    private RollArmed() {
    }

    /** Pure: {@code dirCode} is {@code arg & 3} (0 front, 1 back, 2 left, 3 right); a kind other than sword or mace, a missing set, or the back code is not armed. */
    public static boolean armed(@Nullable String kind, boolean sliceSetPresent, int dirCode) {
        return sliceSetPresent && ("sword".equals(kind) || "mace".equals(kind)) && (dirCode & 3) != 1;
    }

    /** The rule for an entity, reading its main hand and this client's slice sets. Client only. */
    public static boolean armed(@Nullable LivingEntity e, int dirCode) {
        if (e == null) return false;
        String kind = MovesetKinds.kindOf(e.getMainHandItem());
        return armed(kind, SliceDraw.set(kind) != null, dirCode);
    }

    /** True when the slice set for {@code kind} is present: a binding row keyed on a kind string applies only then (see {@code RollTravel.resolveHanded}). */
    public static boolean setPresent(@Nullable String kind) {
        return SliceDraw.set(kind) != null;
    }
}
