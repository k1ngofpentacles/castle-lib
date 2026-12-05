package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.CarryGroundMath;
import dev.movingcastle.castlelib.rig.CarryGroundMath.Request;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.WeakHashMap;

/**
 * PROVISIONAL(ground-probe) (lq-440g, USER decisions.md:934, :935): the client state of the ground probe for a carried pole. Lazy: no event
 * subscriber and no loop over entities; the first call in a game tick for a carrier computes that tick's target ({@link CarryGroundMath#target}) and
 * eases toward it ({@link CarryGroundMath#ease}, tau from the hold's {@code ground} key); {@link #request} returns the value for this frame. Only a stack in
 * the item tag {@code castlelib:grounded_poles}, in a hand whose carry pose is active, on a hold that names a {@code ground} key, costs anything;
 * anything else is {@link Request#NONE} with no state. Client thread only.
 */
public final class CarryGroundProbe {
    public static final TagKey<Item> GROUNDED_POLES = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(dev.movingcastle.castlelib.CastleLib.MODID, "grounded_poles"));
    /** At most this many ticks of easing are caught up at once (a long pause snaps near the target). */
    private static final int MAX_CATCH_UP = 40;

    private static final class State {
        Request prev = Request.NONE, cur = Request.NONE;
        int tick = Integer.MIN_VALUE;
    }

    private static final WeakHashMap<LivingEntity, State[]> STATES = new WeakHashMap<>();

    private CarryGroundProbe() {
    }

    /** The request for this carrier's {@code stack} in {@code hand} this frame; {@link Request#NONE} when the gate is off. */
    public static Request request(LivingEntity carrier, ItemStack stack, InteractionHand hand, float partialTick) {
        int slot = hand == InteractionHand.MAIN_HAND ? 0 : 1;
        if (stack.isEmpty() || !stack.is(GROUNDED_POLES) || !gate(carrier, stack, hand)) {
            drop(carrier, slot);
            return Request.NONE;
        }
        RigHolds.Hold hold = RigHoldTable.holdFor(stack);
        if (hold.ground() == null) {
            drop(carrier, slot);
            return Request.NONE;
        }
        State[] pair = STATES.computeIfAbsent(carrier, k -> new State[2]);
        State st = pair[slot];
        if (st == null) st = pair[slot] = new State();
        if (st.tick != carrier.tickCount) {
            int elapsed = st.tick == Integer.MIN_VALUE ? 1 : Math.max(1, Math.min(MAX_CATCH_UP, carrier.tickCount - st.tick));
            st.tick = carrier.tickCount;
            Request target = target(carrier, stack, hold, hand);
            st.prev = st.cur;
            st.cur = CarryGroundMath.ease(st.cur, target, elapsed, hold.ground().tauS());
        }
        Request r = CarryGroundMath.lerp(st.prev, st.cur, partialTick);
        if (r.isNone() && st.cur.isNone() && st.prev.isNone() && !carrier.onGround()) drop(carrier, slot); // eased out in the air
        return r;
    }

    private static void drop(LivingEntity carrier, int slot) {
        State[] pair = STATES.get(carrier);
        if (pair == null) return;
        pair[slot] = null;
        if (pair[0] == null && pair[1] == null) STATES.remove(carrier);
    }

    /** The carry gate: the same as the pose's ({@link RigOwnCarryPose#carryingThird}) with the rig's hinged arm on and a carry pose for the stack. */
    private static boolean gate(LivingEntity carrier, ItemStack stack, InteractionHand hand) {
        RigOwnCarryTable.Carry carry = RigOwnCarryTable.carryFor(stack);
        return carry != null && RigLayers.active()
                && RigOwnCarryPose.carryingThird(hand == InteractionHand.MAIN_HAND && carrier.swinging, carrier.isUsingItem() && carrier.getUsedItemHand() == hand);
    }

    private static Request target(LivingEntity carrier, ItemStack stack, RigHolds.Hold hold, InteractionHand hand) {
        if (!carrier.onGround()) return Request.NONE;
        boolean right = (hand == InteractionHand.MAIN_HAND ? carrier.getMainArm() : carrier.getMainArm().getOpposite()) == HumanoidArm.RIGHT;
        RigOwnCarryTable.Carry carry = RigOwnCarryTable.carryFor(stack);
        RigOwnCarryTable.Solved solved = carry == null ? null : carry.forArm(!right);
        if (solved == null) return Request.NONE;
        CarryGroundPoints.Points pts = CarryGroundPoints.of(solved, stack, hold, !right);
        return CarryGroundMath.target(carrier.level(), carrier.getX(), carrier.getY(), carrier.getZ(), carrier.yBodyRot, pts.butt(), pts.grip(), hold.ground());
    }
}
