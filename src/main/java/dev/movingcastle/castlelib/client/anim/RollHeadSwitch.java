package dev.movingcastle.castlelib.client.anim;

import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * PROVISIONAL(rollhead-switch) (brief castle-lib-one-pass part 3 item 6): a debug switch for the dodge-roll family only
 * ({@code castlelib:combat/dodge/roll_front|back|left|right}, and their {@code _fp} twins), for a film comparison; the user decides the default later.
 * {@code /castlelib anim rollhead look|body}, session only, default {@code look}.
 *
 * <ul>
 *   <li>{@code look}: the head is held on the look (head-follows-look: the clip's neck rows are an offset on the look, the root's turn is given back).</li>
 *   <li>{@code body}: the head is carried by the body through the roll, the clip's neck as it was drawn before head-follows-look: the neck rows are the
 *       chest-relative angles they were authored as (no chest conversion), they write the head part, and the face rule does not solve the head against
 *       the look for that frame.</li>
 * </ul>
 * Client thread only. No cost for any other clip: one static boolean and a prefix test on a playback's id.
 */
public final class RollHeadSwitch {
    private static final String PREFIX = "combat/dodge/roll_";
    // DECIDED(roll-head-recorded, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): the default is the recorded head, carried by the body (combat executive 2026-12-11, on the USER's "Tumble with the head")
    private static boolean body = true;

    private RollHeadSwitch() {
    }

    /** Sets the mode: {@code true} = {@code body} (the default), {@code false} = {@code look}. */
    public static void body(boolean on) {
        body = on;
    }

    /** True in {@code body} mode. */
    public static boolean body() {
        return body;
    }

    /** True when {@code id} is a dodge-roll clip ({@code castlelib:combat/dodge/roll_*}). */
    public static boolean isRoll(@Nullable ResourceLocation id) {
        return id != null && "castlelib".equals(id.getNamespace()) && id.getPath().startsWith(PREFIX);
    }

    /** True when this playback's head is carried by the body: {@code body} mode and a roll clip. */
    public static boolean carried(@Nullable ResourceLocation id) {
        return body && isRoll(id);
    }
}
