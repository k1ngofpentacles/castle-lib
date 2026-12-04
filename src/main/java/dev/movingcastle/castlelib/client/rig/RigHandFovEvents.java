package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Rig lq-47: the hand-FOV policy at run time ({@link RigHandFov}). One listener of NeoForge's
 * {@code ViewportEvent.ComputeFov} (posted by {@code ClientHooks.getFieldOfView}, sources :362-366, from
 * {@code GameRenderer.getFov} for the world pass, {@code usedConfiguredFov} true, and for the hand pass, false; both with
 * the same camera and partial tick in one frame, world first).
 *
 * <p>World pass: remembers the event's FOV. Hand pass: the remembered world FOV holds the same death and fluid factor as
 * the hand pass's value ({@code eventFov / 70}), so the camera FOV without them is {@code world * 70 / eventFov}; the
 * hand FOV is {@link RigHandFov#handFov} of that (clamped, then times the factor again). Unclamped this is exactly the
 * world FOV. The remembered value is dropped after the hand pass, so a frame without a world pass changes nothing.
 *
 * <p>Priority (lq-47 fix): the listener runs at {@link EventPriority#LOWEST}. World pass: every NORMAL and higher
 * listener (the render harness's scene {@code fov}, a zoom mod) has changed the value already, so the remembered world FOV
 * is the final one (at NORMAL the harness's listener ran after ours: the harness's FOV 50 and 110 both left a remembered
 * 77 = 70 x 1.1, the option times the speed modifier, and the same hand FOV). Hand pass: being among the last listeners,
 * our write wins over every NORMAL and higher listener; only a LOWEST listener registered after ours (bus order within
 * one priority = registration order) could change it again. A higher-priority hand-pass change by another mod is kept
 * as part of the ratio {@code eventFov / 70}. The event is not cancellable; {@code receiveCanceled} stays false.
 *
 * <p>Idle cost (policy VANILLA, no override): one volatile int read per event.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigHandFovEvents {
    /** 0 = VANILLA and not recording; 1 = CAMERA; 2 = VANILLA, recording the hand FOV (an explicit override is set); 3 = BODY (lq-214 P2c, records both). */
    private static volatile int mode;
    private static volatile RigHandFov.Settings data = RigHandFov.Settings.DEFAULT;
    private static volatile RigHandFov.Policy override;
    private static volatile double[] bodyOverride;
    /** lq-379: {@code c_place} entries for casts, by kind id (the {@code cast:} prefix stripped). */
    private static volatile Map<String, RigHandFov.Placement> castPlace = Map.of();
    private static double world = Double.NaN;
    private static volatile double lastHand = Double.NaN;
    private static volatile double lastWorld = Double.NaN;

    private RigHandFovEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        int m = mode;
        if (m == 0) return;
        if (event.usedConfiguredFov()) {
            double w = event.getFOV();
            if (m == 1) world = w;
            lastWorld = w;
            return;
        }
        double fov = event.getFOV();
        if (m == 3) {
            // lq-214 P2c, PROVISIONAL(fp-body-fov): the body's own FOV from the FOV option (not the sprint or effect modifier)
            RigHandFov.Settings s = data;
            double[] o = bodyOverride;
            // lq-379, order of sources: a mod's override, else the own_body_view option (c80: 80, share 1), else first_person.json
            AnimBodyView.OwnView view = AnimBodyView.ownView();
            double natural = AnimBodyView.natural(o, view, s.body().natural());
            double share = AnimBodyView.share(o, view, s.body().share());
            fov = RigHandFov.bodyFov(Minecraft.getInstance().options.fov().get(), fov, natural, share, s.min(), s.max());
            event.setFOV(fov);
        } else if (m == 1) {
            RigHandFov.Settings s = data;
            double w = world;
            world = Double.NaN;
            double base = fov > 0.0 ? w * RigHandFov.VANILLA_HAND_BASE / fov : Double.NaN;
            fov = RigHandFov.handFov(base, fov, RigHandFov.Policy.CAMERA, s.min(), s.max());
            event.setFOV(fov);
        }
        lastHand = fov;
    }

    /** Publishes the data file's values (resource reload). */
    static void data(RigHandFov.Settings settings) {
        data = settings;
        Map<String, RigHandFov.Placement> byKind = new HashMap<>();
        for (Map.Entry<String, RigHandFov.Placement> e : settings.placements().entrySet()) {
            if (e.getKey().startsWith("cast:")) byKind.put(e.getKey().substring(5), e.getValue());
        }
        castPlace = Map.copyOf(byKind);
        buildGrips(settings);
        publish();
        refresh();
    }

    /** lq-406b: one {@code c_grip} rule with an item or tag; kind {@code 0} item, {@code 1} tag. */
    private record GripRule(int kind, net.minecraft.world.item.Item item, net.minecraft.tags.TagKey<net.minecraft.world.item.Item> tag, RigHandFov.Grip grip) {
    }

    private static volatile GripRule[] gripRules = new GripRule[0];
    private static volatile RigHandFov.Grip gripDefault = RigHandFov.Grip.ZERO;
    private static volatile RigHandFov.Grip gripWand, gripBlock;
    /** Item to its resolved grip; filled lazily on the client thread, replaced on a reload or a tag update. */
    private static volatile Map<net.minecraft.world.item.Item, RigHandFov.Grip> gripCache = new HashMap<>();

    private static void buildGrips(RigHandFov.Settings s) {
        java.util.List<GripRule> rules = new java.util.ArrayList<>();
        gripWand = s.grips().get(RigHandFov.GRIP_WAND);
        gripBlock = s.grips().get(RigHandFov.GRIP_USE_BLOCK); // PROVISIONAL(c80-hand-frame) lq-406 G3
        gripDefault = s.defaultGrip();
        for (Map.Entry<String, RigHandFov.Grip> e : s.grips().entrySet()) {
            String key = e.getKey();
            boolean item = key.startsWith("item:");
            if (!item && !key.startsWith("tag:")) continue;
            net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(key.substring(item ? 5 : 4));
            if (id == null) {
                org.slf4j.LoggerFactory.getLogger("castlelib").warn("[castlelib] rig first person: c_grip[{}] skipped: not a resource id", key);
                continue;
            }
            if (item) {
                var found = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id);
                if (found.isPresent()) rules.add(new GripRule(0, found.get(), null, e.getValue()));
            } else {
                rules.add(new GripRule(1, null, net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, id), e.getValue()));
            }
        }
        gripRules = rules.toArray(new GripRule[0]);
        gripCache = new HashMap<>();
    }

    @SubscribeEvent
    public static void onTagsUpdated(net.neoforged.neoforge.event.TagsUpdatedEvent event) {
        gripCache = new HashMap<>(); // tag members changed: resolve again lazily
    }

    /**
     * lq-406b, PROVISIONAL(c80-grip): the grip for a held stack: an {@code item:} entry, else {@code kind:wand} for a Thaumaturge wand,
     * else the first {@code tag:} entry (file order) the stack is in, else {@code default}. Cached per item; one map lookup a frame.
     */
    public static RigHandFov.Grip gripFor(net.minecraft.world.item.ItemStack stack, boolean blocking) {
        // PROVISIONAL(c80-hand-frame) (lq-406 G3): a hand that holds a blocking shield takes c_grip use:block when the file has it
        RigHandFov.Grip b = gripBlock;
        return blocking && b != null ? b : gripFor(stack);
    }

    public static RigHandFov.Grip gripFor(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.item.Item item = stack.getItem();
        Map<net.minecraft.world.item.Item, RigHandFov.Grip> cache = gripCache;
        RigHandFov.Grip g = cache.get(item);
        if (g != null) return g;
        g = null;
        GripRule[] rules = gripRules;
        for (GripRule r : rules) if (r.kind == 0 && r.item == item) { g = r.grip; break; }
        if (g == null && gripWand != null && item instanceof com.leclowndu93150.thaumaturge.content.wands.ItemWand) g = gripWand;
        if (g == null) for (GripRule r : rules) if (r.kind == 1 && stack.is(r.tag)) { g = r.grip; break; }
        if (g == null) g = gripDefault;
        cache.put(item, g);
        return g;
    }

    /** The parsed {@code c_grip} entries (tests, the notes). */
    static Map<String, RigHandFov.Grip> grips() {
        return data.grips();
    }

    /** lq-379: the own_body_view changed (the option or the command); the FOV listener and the published numbers follow. */
    static void ownViewChanged() {
        publish();
        refresh();
    }

    /** lq-379, c80: the casting hand's screen placement for a cast kind id ({@code castlelib:point}), or null. One map lookup, no allocation. */
    static RigHandFov.Placement castPlacement(String kind) {
        return castPlace.get(kind);
    }

    /** The parsed {@code c_place} entries as the data file keys them (tests, the notes). */
    static Map<String, RigHandFov.Placement> placements() {
        return data.placements();
    }

    static void override(RigHandFov.Policy policy) {
        override = policy;
        refresh();
    }

    /** PROVISIONAL(fp-body-fov): an override of the body-FOV numbers for every mod; NaN in either clears it. */
    static void bodyOverride(double natural, double share) {
        bodyOverride = Double.isNaN(natural) || Double.isNaN(share) ? null : new double[] {natural, share};
        publish();
    }

    /** The lint and the tip conversion read the numbers in force from {@link AnimBodyView}. */
    private static void publish() {
        RigHandFov.Settings s = data;
        double[] o = bodyOverride;
        AnimBodyView.OwnView view = AnimBodyView.ownView();
        AnimBodyView.configure(o != null ? new AnimBodyView.Config(o[0], o[1], s.min(), s.max(), s.human())
                : view == AnimBodyView.OwnView.C80 ? new AnimBodyView.Config(AnimBodyView.C80_NATURAL, AnimBodyView.C80_SHARE, s.min(), s.max(), s.human())
                : s.config());
    }

    /** The body FOV in force for the current FOV option, degrees, before the death and fluid factor (override, else the option's view, else data). */
    static double bodyFov() {
        RigHandFov.Settings s = data;
        double[] o = bodyOverride;
        AnimBodyView.OwnView view = AnimBodyView.ownView();
        RigHandFov.BodyFov b = o != null ? new RigHandFov.BodyFov(o[0], o[1], "OVERRIDE", "RigPose.setBodyFov")
                : view == AnimBodyView.OwnView.C80 ? new RigHandFov.BodyFov(AnimBodyView.C80_NATURAL, AnimBodyView.C80_SHARE, "GUESS", "own_body_view c80 (PROVISIONAL(fp-body-fov))")
                : s.body();
        return RigHandFov.bodyFov(Minecraft.getInstance().options.fov().get(), b, s.min(), s.max());
    }

    static RigHandFov.Policy policy() {
        RigHandFov.Policy o = override;
        if (o != null) return o;
        return AnimBodyView.ownView() == AnimBodyView.OwnView.C80 ? RigHandFov.Policy.BODY : data.handFov(); // c80 is a body view
    }

    static double lastHandFov() {
        return lastHand;
    }

    static double lastWorldFov() {
        return lastWorld;
    }

    private static void refresh() {
        RigHandFov.Policy p = policy();
        world = Double.NaN;
        mode = p == RigHandFov.Policy.CAMERA ? 1 : p == RigHandFov.Policy.BODY ? 3 : override != null ? 2 : 0;
    }
}
