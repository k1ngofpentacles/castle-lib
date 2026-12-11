package dev.movingcastle.castlelib.anim;

import net.minecraft.resources.ResourceLocation;

/**
 * PROVISIONAL(c80-draft-guards) (USER decisions.md:1059): under {@code own_body_view = c80} the first-draft guard clips
 * ({@code castlelib:combat/<kind>/guard}, the state rows that play while a weapon is held) do not pose the own first-person arm; it keeps the own-view carry pose (G5a).
 * Third person, other players and the {@code today} view are unchanged. Remove {@link #ACTIVE} (or this class) when new
 * guard poses are approved.
 */
public final class C80DraftGuard {
    /** PROVISIONAL(c80-draft-guards): the one switch. */
    public static final boolean ACTIVE = true;
    public static final String NAMESPACE = "castlelib";
    public static final String PATH_PREFIX = "combat/";
    /** The user ruled the guards only (decisions.md:1059); strikes and other combat clips are not filtered. */
    public static final String PATH_SUFFIX = "/guard";

    private C80DraftGuard() {
    }

    /** True when {@code clip} must not start for this draw: a draft guard clip, in the first person view, under c80. */
    public static boolean skips(ResourceLocation clip, boolean firstPerson, boolean c80) {
        return ACTIVE && firstPerson && c80 && clip != null
                && NAMESPACE.equals(clip.getNamespace()) && clip.getPath().startsWith(PATH_PREFIX)
                && clip.getPath().endsWith(PATH_SUFFIX);
    }
}
