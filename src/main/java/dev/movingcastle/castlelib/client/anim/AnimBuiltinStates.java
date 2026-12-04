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

    /**
     * lq-344 S3b: the attack recharge, 0 right after a click and 1 when fully charged (players; others read 1). The local player reads
     * vanilla's {@code getAttackStrengthScale}; anyone else is worked out from the last restart over the attack delay
     * ({@code StrikeClient.recharge}). Read only for drawn bodies with a state row on it.
     */
    public static final ResourceLocation RECHARGE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "recharge");

    /**
     * lq-344 S3c (design 15.4, the flinch of a poised-through hit): 1 at the moment of a hit, falling to 0 as vanilla's hurt time runs
     * out ({@code hurtTime / hurtDuration}, both synced to every client by the hurt entity event); 0 when not hurt. A clip lane row
     * on it can bind the 2-tick flinch; a poised-through hit sends no stun signal, but vanilla's hurt animation still runs.
     */
    public static final ResourceLocation HURT = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "hurt");

    private AnimBuiltinStates() {
    }

    /** The {@link #HURT} value: hurt time over hurt duration, eased by the partial tick, 0..1. */
    static float hurt(net.minecraft.world.entity.LivingEntity e, float partialTick) {
        if (e.hurtTime <= 0 || e.hurtDuration <= 0) return 0F;
        float v = (e.hurtTime - partialTick) / e.hurtDuration;
        return v <= 0F ? 0F : v >= 1F ? 1F : v;
    }

    /** Registers the five states and the state watcher's listeners. Idempotent. */
    public static void init() {
        PoseStates.register(ALWAYS, (e, pt) -> 1F);
        PoseStates.register(USING_ITEM, (e, pt) -> e.isUsingItem() ? 1F : 0F);
        PoseStates.register(SWING, (e, pt) -> e.getAttackAnim(pt));
        PoseStates.register(PASSENGER, (e, pt) -> e.isPassenger() ? 1F : 0F);
        PoseStates.register(RECHARGE, dev.movingcastle.castlelib.client.combat.StrikeClient::recharge);
        PoseStates.register(HURT, AnimBuiltinStates::hurt);
        AnimStateRows.init();
    }
}
