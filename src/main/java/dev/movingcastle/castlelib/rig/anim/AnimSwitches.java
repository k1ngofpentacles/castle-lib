package dev.movingcastle.castlelib.rig.anim;

import net.minecraft.resources.ResourceLocation;

/**
 * Animation batch 0 part D: the client settings as a bit set and the gate table over it (pure, loads on any side, so the tests run
 * it on the server). {@code AnimClientConfig} caches the bits from the config file; {@link #allows} is what the gate asks.
 */
public final class AnimSwitches {
    /** Switch bits, in the order of {@code castlelib-anim-client.toml}. */
    public static final int B_ENABLED = 1, B_LOCOMOTION = 2, B_TRAVEL = 4, B_HANDS = 8, B_COMBAT = 16, B_CASTS = 32, B_VIEW_CUE = 64;
    public static final int ALL_ON = 127;
    /** Castle Lib's five clip groups, with the bit that switches each (the id's path is the group name). */
    private static final String[] GROUPS = {"locomotion", "travel", "hands", "combat", "casts"};
    private static final int[] GROUP_BITS = {B_LOCOMOTION, B_TRAVEL, B_HANDS, B_COMBAT, B_CASTS};

    /**
     * The keys of {@code castlelib-anim-client.toml} (section {@link #SECTION}) and each one's comment, which is also its tooltip in
     * the config screen: NeoForge's {@code ConfigurationScreen} reads the name from {@code castlelib.configuration.<key>} and the
     * tooltip from {@code castlelib.configuration.<key>.tooltip} (the section the same, under its own key); "gen_anim_lang.py" writes the
     * lang entries from the same texts. Index = bit order above.
     */
    public static final String SECTION = "anim";
    public static final String[] KEYS = {"enabled", "locomotion", "travel", "hands", "combat", "casts", "view_cue"};
    public static final String[] COMMENTS = {
            "Master switch for Castle Lib's animation clips. Off = every clip fades out and vanilla poses show.",
            "Stand, walk, run, sneak, jump and fall clips. Off = the vanilla body motion.",
            "Climb, swim, ride, glide and rest clips. Off = the vanilla poses for those.",
            "Use, eat, tool and carry clips. Off = the vanilla arm poses.",
            "Tells, guard and strike clips. Off = vanilla (no tell, no guard or strike pose).",
            "Cast clips. Off = the vanilla pose while casting.",
            "The small first-person eye motion that clips can carry (a push, a dip, a roll). Off = no eye motion at all."};

    /**
     * lq-379 (PROVISIONAL(fp-body-fov)): the enum option {@code own_body_view}, outside the bit set above (it is not a switch). Its key,
     * display name and comment (also its tooltip) live here so "gen_anim_lang.py" writes its lang entries from them.
     */
    public static final String OWN_BODY_VIEW_KEY = "own_body_view";
    public static final String OWN_BODY_VIEW_NAME = "Own arms view";
    public static final String OWN_BODY_VIEW_COMMENT = "How your own arms are drawn on your own screen: today | c80 | squeeze. today = as now (the body at the game's 70). "
            + "c80 = a fixed body view of 80 at any FOV setting, the arms set forward, the casting hand placed for the screen "
            + "(cast-refresh sheet 0, \"C at 80\"). squeeze = the sheet's \"A\": the true pose from the true eye, drawn as today within 20 degrees of the line of sight "
            + "and squeezed in past it (shown = 20 + (angle - 20) / 2); only your arms and what they hold are squeezed, the world and the aim are not. "
            + "Until the user picks one (decisions.md:742), PROVISIONAL(fp-body-fov). /castlelib anim bodyview <value> switches it for the session.";

    /**
     * Canon motions M1: inertialization at clip handovers ({@link AnimInertia}). Outside the bit set and the config file (a session
     * switch, default ON since the look judge passed M1c (USER :959, judge 83460466); was OFF under USER :958; {@code /castlelib anim inertia on|off}). Off restores the weight-ramp output exactly.
     */
    private static volatile boolean inertia = true; // USER :959: on after the judge passed M1c

    public static boolean inertia() {
        return inertia;
    }

    public static void setInertia(boolean on) {
        inertia = on;
    }

    /** The lang key ConfigurationScreen reads for a config key's name; add {@code .tooltip} for its tooltip. */
    public static String langKey(String key) {
        return "castlelib.configuration." + key;
    }

    private AnimSwitches() {
    }

    /**
     * Off when {@code enabled} is off, or when the group is one of the five {@code castlelib:} groups and its switch is off; any
     * other group (another namespace, an unlisted path, null for an unparsable group) is allowed.
     */
    public static boolean allows(int switchBits, ResourceLocation group) {
        if ((switchBits & B_ENABLED) == 0) return false;
        if (group == null || !AnimStack.GROUP_NAMESPACE.equals(group.getNamespace())) return true;
        String path = group.getPath();
        for (int i = 0; i < GROUPS.length; i++) {
            if (GROUPS[i].equals(path)) return (switchBits & GROUP_BITS[i]) != 0;
        }
        return true;
    }
}
