package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.client.rig.PoseStates;
import net.minecraft.resources.ResourceLocation;

/**
 * Castle Lib's own pose states (lq-214 P1), each a one-line {@link PoseStates.StateSource}: they let a binding file say "while
 * holding X" ({@code always} with an {@code item} condition), "while using X" ({@code using_item}), "during the swing"
 * ({@code swing}) and "while riding" ({@code passenger}). Registered once at client setup. Idle cost: nothing runs until a state
 * row names one (the state watcher polls only ids that have rows).
 */
public final class AnimBuiltinStates {
    /** Always 1: a row on it plays whenever its other conditions hold. */
    public static final ResourceLocation ALWAYS = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "always");
    /** 1 while the body is using an item (eating, drawing a bow, blocking). */
    public static final ResourceLocation USING_ITEM = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "using_item");
    /** The attack swing, 0..1 ({@code getAttackAnim(partial)}). */
    public static final ResourceLocation SWING = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "swing");
    /** 1 while the body rides something. */
    public static final ResourceLocation PASSENGER = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "passenger");

    private AnimBuiltinStates() {
    }

    /** Registers the four states and the state watcher's listeners. Idempotent. */
    public static void init() {
        PoseStates.register(ALWAYS, (e, pt) -> 1F);
        PoseStates.register(USING_ITEM, (e, pt) -> e.isUsingItem() ? 1F : 0F);
        PoseStates.register(SWING, (e, pt) -> e.getAttackAnim(pt));
        PoseStates.register(PASSENGER, (e, pt) -> e.isPassenger() ? 1F : 0F);
        AnimStateRows.init();
    }
}
