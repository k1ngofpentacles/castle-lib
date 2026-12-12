package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import dev.movingcastle.castlelib.rig.anim.AnimSwitches;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Animation batch 0 part D: the client settings {@code castlelib-anim-client.toml}, section {@code anim}. Each switch is on by
 * default; off, its clips do not start, playing ones fade out and vanilla shows. The values are cached in one volatile bit set
 * ({@link AnimSwitches}), refreshed when the file loads or reloads, so the gate reads no config per frame. Client only:
 * {@code CastleLib} calls {@link #init} behind its dist check.
 */
public final class AnimClientConfig {
    public static final String FILE = "castlelib-anim-client.toml";
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED, LOCOMOTION, TRAVEL, HANDS, COMBAT, CASTS, VIEW_CUE;
    /** lq-379, PROVISIONAL(fp-body-fov): how the own arms are drawn on the own screen. */
    public static final String OWN_BODY_VIEW_KEY = AnimSwitches.OWN_BODY_VIEW_KEY;
    public static final ModConfigSpec.EnumValue<AnimBodyView.OwnView> OWN_BODY_VIEW;
    /** lq-440 part A: the eye on the neck (cached in {@link #eyeOnNeck}). */
    public static final ModConfigSpec.BooleanValue EYE_ON_NECK;
    private static volatile boolean eyeOnNeck = true;
    /** lq-440 part D: the own body drawn in the first-person hand pass (cached in {@link #ownBody}). */
    public static final ModConfigSpec.BooleanValue OWN_BODY;
    private static volatile boolean ownBody = true;
    /**
     * PROVISIONAL(roll-view-level-option) (USER card 2026-12-11, "Yes, off by default"): keep the own camera's orientation on the look in whole-body tumbles
     * (the rolls). Client only; nothing is sent. Mods > Castle Lib > Config > Animation.
     */
    public static final ModConfigSpec.BooleanValue KEEP_VIEW_LEVEL;
    private static volatile boolean keepViewLevel;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push(AnimSwitches.SECTION);
        ENABLED = b.comment(AnimSwitches.COMMENTS[0]).define(AnimSwitches.KEYS[0], true);
        LOCOMOTION = b.comment(AnimSwitches.COMMENTS[1]).define(AnimSwitches.KEYS[1], true);
        TRAVEL = b.comment(AnimSwitches.COMMENTS[2]).define(AnimSwitches.KEYS[2], true);
        HANDS = b.comment(AnimSwitches.COMMENTS[3]).define(AnimSwitches.KEYS[3], true);
        COMBAT = b.comment(AnimSwitches.COMMENTS[4]).define(AnimSwitches.KEYS[4], true);
        CASTS = b.comment(AnimSwitches.COMMENTS[5]).define(AnimSwitches.KEYS[5], true);
        VIEW_CUE = b.comment(AnimSwitches.COMMENTS[6]).define(AnimSwitches.KEYS[6], true);
        OWN_BODY_VIEW = b.comment(AnimSwitches.OWN_BODY_VIEW_COMMENT)
                .defineEnum(OWN_BODY_VIEW_KEY, AnimBodyView.OwnView.TODAY);
        EYE_ON_NECK = b.comment("lq-440, PROVISIONAL(eye-on-the-neck): the first-person eye moves on arcs about the neck when you look up, down or turn the head, and the third-person head bows on the same curve. Off: vanilla's camera and head.")
                .define("eye_on_neck", true);
        OWN_BODY = b.comment("lq-440 part D, PROVISIONAL(own-body-look-down): with own_body_view = c80, your own body (chest, legs, feet, and a posed carry arm with its item) is drawn where the body really is, so a look down shows it and the carry arm stays with the body. Off: the posed arm is drawn in the view as before and no body is shown.")
                .define("own_body", true);
        KEEP_VIEW_LEVEL = b.comment("PROVISIONAL(roll-view-level-option): keep my view level in rolls. On: your camera keeps facing where you look while your body tumbles in a roll (the eye still moves with the head, the crosshair stays). Off (default): the view tumbles with the head. Client only.")
                .define("keep_view_level", false);
        b.pop();
        SPEC = b.build();
    }

    private static volatile int bits = AnimSwitches.ALL_ON;
    private static boolean initialised;

    private AnimClientConfig() {
    }

    /** Registers the file, the config screen (Mods > Castle Lib > Config) and the group gate. Call once, on the client. */
    public static synchronized void init(IEventBus modBus, ModContainer container) {
        if (initialised) return;
        initialised = true;
        container.registerConfig(ModConfig.Type.CLIENT, SPEC, FILE);
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new ConfigurationScreen(mod, parent));
        modBus.addListener(AnimClientConfig::onConfig);
        AnimStack.setGate(AnimClientConfig::allows);
    }

    private static void onConfig(ModConfigEvent event) {
        if (event.getConfig().getSpec() != SPEC) return;
        if (!(event instanceof ModConfigEvent.Loading) && !(event instanceof ModConfigEvent.Reloading)) return;
        bits = (ENABLED.get() ? AnimSwitches.B_ENABLED : 0) | (LOCOMOTION.get() ? AnimSwitches.B_LOCOMOTION : 0)
                | (TRAVEL.get() ? AnimSwitches.B_TRAVEL : 0) | (HANDS.get() ? AnimSwitches.B_HANDS : 0)
                | (COMBAT.get() ? AnimSwitches.B_COMBAT : 0) | (CASTS.get() ? AnimSwitches.B_CASTS : 0)
                | (VIEW_CUE.get() ? AnimSwitches.B_VIEW_CUE : 0);
        boolean was = eyeOnNeckEffective();
        dev.movingcastle.castlelib.client.rig.RigPose.setOwnBodyView(OWN_BODY_VIEW.get(), false); // no in-between push: the final value is sent once below
        eyeOnNeck = EYE_ON_NECK.get();
        ownBody = OWN_BODY.get();
        keepViewLevel = KEEP_VIEW_LEVEL.get();
        dev.movingcastle.castlelib.client.rig.RollView.keepLevel(keepViewLevel);
        if (was != eyeOnNeckEffective()) dev.movingcastle.castlelib.client.rig.RigEyeSwitchSync.push();
    }

    /**
     * The eye on the neck as the head, the camera, the pick and the server see it: the option, or on whatever the option says while the own body is drawn
     * from the face (c80, own_body on: the camera is then always the face eye of a head on the neck chain, so the crosshair pick and the server's reach
     * start from the same eye; one-pass own body part 2 review, C3). Two volatile reads.
     */
    public static boolean eyeOnNeckEffective() {
        return eyeOnNeck || (ownBody && AnimBodyView.ownView() == AnimBodyView.OwnView.C80);
    }

    /** True while the eye on the neck is on (one volatile read; lq-440 part A). */
    public static boolean eyeOnNeck() {
        return eyeOnNeck;
    }

    /** True while "keep my view level in rolls" is on (one volatile read; off until the config has loaded). */
    public static boolean keepViewLevel() {
        return keepViewLevel;
    }

    /** True while the own-body draw is on (one volatile read; lq-440 part D). */
    public static boolean ownBody() {
        return ownBody;
    }

    /** The gate {@link AnimStack#setGate} gets: reads the cached bits only. */
    public static boolean allows(ResourceLocation group) {
        return AnimSwitches.allows(bits, group);
    }

    /** True while the first-person eye motion is on (one volatile read). */
    public static boolean viewCue() {
        return (bits & AnimSwitches.B_VIEW_CUE) != 0;
    }

    /** The cached switch bits. */
    public static int bits() {
        return bits;
    }
}
