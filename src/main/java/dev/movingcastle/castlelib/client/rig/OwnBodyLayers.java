package dev.movingcastle.castlelib.client.rig;

import java.util.Set;

/**
 * The pack's body-attached player layers that the own body draws in the world pass, besides the vanilla allow-list ({@link OwnBodyDraw#layerShown}).
 * DECIDED(own-body-layers), USER 2026-12-11 ("Allowed list, plus the pack's known body layers (Recommended)"). Pure: names only, no Minecraft class
 * (the optional mods are not on the classpath at run time), so a test reaches it.
 *
 * <p>A layer is on the list only when its renderer, read in the bytecode of the pack's jars (2026-12-11), places itself on {@code body}, an arm or a leg
 * part (or the entity's feet frame), never on {@code head}: a head-following layer never goes on the list. Everything not named here stays hidden.
 */
public final class OwnBodyLayers {
    /** Layers (by class name) drawn on the own body. Each entry: where it attaches (checked in the jar) and which jar. */
    public static final Set<String> BODY_LAYERS = Set.of(
            "com.simibubi.create.content.equipment.armor.BacktankArmorLayer",           // Create 6.0.10: HumanoidModel.body.translateAndRotate: the backtank
            "dev.gigaherz.toolbelt.client.ToolBeltLayer",                                 // ToolBelt 2.2.10: body part: the belt and the tools on it
            "velrondevs.botania.client.render.entity.ManaTabletRenderHandler",            // Botania 2.0.4: PlayerModel.body: the mana tablet on the hip
            "com.leclowndu93150.thaumaturge.client.equipment.HoverRingLayer",             // Thaumaturge 1.1.1: body part: the hover ring
            "com.mistrberry.spiceoflifeberry.client.EnderArmsLayer",                      // Spice of Life Berry 1.2.2: body part: the ender arms
            "codechicken.enderstorage.client.render.entity.TankLayerRenderer",           // Ender Storage 2.13: a tank on the back, in the entity frame
            "dev.movingcastle.thaumicbases.client.BraceletArmLayer",                      // Thaumic Bases: the bracelet on the arm
            "dev.movingcastle.thaumicbases.client.ScytheBodyLayer",                       // Thaumic Bases: the scythe on the back (body part)
            "dev.movingcastle.thaumicbases.client.UkuleleBodyLayer",                      // Thaumic Bases: the ukulele on the body part (reads the head's pitch, never its frame)
            "dev.movingcastle.thaumicconcilium.client.GuardFx$Layer",                     // Thaumic Concilium: the guard effect on the arms and body
            "dev.sterner.witchery.client.layer.OwlOnShoulderLayer");                      // Witchery 0.5.42: the owl on the shoulder, as the parrot is

    /**
     * Curios 9.6.1's layer: NOT in {@link #BODY_LAYERS}. It is drawn only when {@code CuriosLayerOwnBodyMixin} applied to it (the mixin adds the marker
     * interface {@link CuriosSlotFilter} to the class), because only that mixin keeps the head slots out: a Curios version the mixin does not fit leaves the
     * layer hidden on the own body.
     */
    public static final String CURIOS_LAYER = "top.theillusivec4.curios.client.render.CuriosLayer";

    /** Marker added to Curios' layer by {@code CuriosLayerOwnBodyMixin}: its per-slot filter is in place. */
    public interface CuriosSlotFilter {
    }

    /**
     * Curios slot identifiers whose renderers draw on the torso or the arms. The layer is drawn, but a slot not in this set is skipped (head, hat, face,
     * charm and curio: the generic slots' renderers place themselves anywhere, the head among them). Cosmetic stacks go through the same slot.
     * The limit: a renderer in a listed slot that itself translates to the head is not detected.
     */
    public static final Set<String> CURIOS_SLOTS = Set.of("back", "belt", "body", "necklace", "bracelet", "hands", "ring");

    /** Never on the list, with the reason (read by the notes and by a test): head-following, or a mixed or unproven attachment. */
    public static final Set<String> LEFT_OUT = Set.of(
            "com.simibubi.create.content.equipment.hats.CreateHatArmorLayer",             // head
            "velrondevs.botania.client.render.entity.TerrasteelHelmetLayer",              // head
            "velrondevs.botania.client.render.entity.ContributorFancinessHandler",        // the flower on the head
            "blusunrize.immersiveengineering.client.render.IEBipedLayerRenderer",         // earmuffs on the head and the glider on the back in one layer
            "com.mistrberry.spiceoflifeberry.client.CopperCoatLayer",                     // a whole-model coat that reads the head part
            "dev.sterner.witchery.client.layer.DemonHeadFeatureRenderer",                 // head
            "com.kyanite.deeperdarker.client.render.WardenHelmetRenderer",                // head
            "com.ringoway.resonant_synthesis.client.render.OthersideHelmetRenderer",      // head
            "com.cloudmeow.delightoflight.client.render.AllayHatLayer",                   // head
            "traben.entity_texture_features.features.player.ETFPlayerFeatureRenderer");   // skin features of every part, the head's among them

    private static final ClassValue<Boolean> BY_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                if (BODY_LAYERS.contains(c.getName())) return Boolean.TRUE;
            }
            return Boolean.FALSE;
        }
    };

    private OwnBodyLayers() {
    }

    /** True when {@code layerClass} (or a superclass) is a listed body layer. Cached per class: one lookup per layer per drawn frame. */
    public static boolean isBodyLayer(Class<?> layerClass) {
        return BY_CLASS.get(layerClass);
    }

    /** True when a Curios slot's renderers are drawn on the own body ({@link #CURIOS_SLOTS}). */
    public static boolean curiosSlotShown(String identifier) {
        return identifier != null && CURIOS_SLOTS.contains(identifier);
    }
}
