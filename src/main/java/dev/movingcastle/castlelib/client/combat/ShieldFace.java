package dev.movingcastle.castlelib.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.cast.CastTip;
import dev.movingcastle.castlelib.client.rig.RigHoldModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * lq-378: where the shield a blocking entity holds is drawn, for the perfect block's ward flash. The face is recorded from the frame
 * the held shield is drawn in, <b>only while that entity blocks</b> (one {@code isBlocking()} read per drawn held item otherwise):
 * third person from {@code CastItemAim.apply} (the item-in-hand layer's frame), first person from the hand pass
 * ({@link #firstPersonHandFrame}, {@link #recordFirstPerson}) carried to the world pass as {@link CastTip#firstPersonToWorld}
 * carries the wand tip. Any shield that can {@code SHIELD_BLOCK} counts, modded ones too. The face is the vanilla shield's outer plate
 * face ({@link WardFlashMath#face}); a modded shield with another model gets the same point, which is a presentation approximation.
 * With no frame newer than {@link #FRESH_TICKS} the face is a point in front of the body ({@link WardFlashMath#fallback}).
 * Render thread only.
 */
public final class ShieldFace {
    /** A recorded face older than this many game ticks is not used. */
    public static final long FRESH_TICKS = 2L;

    /** A face in world space. {@code fallback} is true when it came from no drawn frame. */
    public record Face(double x, double y, double z, float nx, float ny, float nz, long at, boolean fallback) {
    }

    private static final Map<LivingEntity, Face> FACES = new WeakHashMap<>();
    private static final PoseStack SCRATCH = new PoseStack();
    private static final Matrix4f FRAME = new Matrix4f(), FP_FRAME0 = new Matrix4f();
    private static final Vector3f CENTRE = new Vector3f(), NORMAL = new Vector3f(), TIP = new Vector3f();
    private static boolean fpFrame0Valid, broken;

    private ShieldFace() {
    }

    private static boolean holdsBlocking(LivingEntity e, InteractionHand hand, ItemStack stack) {
        return e.isBlocking() && e.getUsedItemHand() == hand && stack.canPerformAction(ItemAbilities.SHIELD_BLOCK);
    }

    /**
     * lq-406e2: the model the held shield is DRAWN with. A forearm hold draws the base model ({@link RigHoldModel}: no {@code shield_blocking}
     * display, which moves the plate off the forearm); the face is recorded through the same model, so the point is the drawn plate's middle.
     */
    private static BakedModel drawnModel(ItemStack stack, LivingEntity entity, ItemDisplayContext context) {
        RigHoldModel.begin(context, stack);
        try {
            return Minecraft.getInstance().getItemRenderer().getModel(stack, entity.level(), entity, 0);
        } finally {
            RigHoldModel.end();
        }
    }

    /** Third person: called from the item-in-hand layer just before the item is drawn; the pose is the hand frame. */
    public static void recordThirdPerson(LivingEntity entity, ItemStack stack, HumanoidArm arm, PoseStack pose) {
        if (broken || !entity.isBlocking()) return;
        InteractionHand hand = arm == entity.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (!holdsBlocking(entity, hand, stack)) return;
        try {
            boolean left = arm == HumanoidArm.LEFT;
            BakedModel model = drawnModel(stack, entity, left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
            SCRATCH.pushPose();
            SCRATCH.setIdentity();
            model.applyTransform(left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, SCRATCH, left);
            FRAME.set(pose.last().pose()).mul(SCRATCH.last().pose());
            SCRATCH.popPose();
            WardFlashMath.face(FRAME, CENTRE, NORMAL);
            store(entity, Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        } catch (LinkageError changed) {
            broken = true;
        }
    }

    /** First person, just after the hand pass's first push: keeps the hand's start frame while that hand holds the blocking shield. */
    public static void firstPersonHandFrame(LivingEntity player, InteractionHand hand, PoseStack pose) {
        if (broken || !player.isBlocking() || player.getUsedItemHand() != hand) return;
        FP_FRAME0.set(pose.last().pose());
        fpFrame0Valid = true;
    }

    /** First person, at the held item's draw: the shield's face on the world pass's screen position. */
    public static void recordFirstPerson(LocalPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, float partialTick) {
        recordFirstPerson(player, hand, stack, pose, partialTick, false);
    }

    /** PROVISIONAL(c80-hand-frame): {@code drawnThird}: the item is drawn from the hand's frame with the third person's display context (c80's own arm). */
    public static void recordFirstPerson(LocalPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, float partialTick, boolean drawnThird) {
        if (broken || !fpFrame0Valid) return;
        fpFrame0Valid = false;
        if (!holdsBlocking(player, hand, stack)) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            boolean left = (hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite()) == HumanoidArm.LEFT;
            BakedModel model = drawnModel(stack, player, drawnThird ? (left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
                    : (left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND));
            SCRATCH.pushPose();
            SCRATCH.setIdentity();
            model.applyTransform(drawnThird ? (left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
                    : (left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND), SCRATCH, left); // PROVISIONAL(c80-hand-frame)
            FRAME.set(pose.last().pose()).mul(SCRATCH.last().pose());
            SCRATCH.popPose();
            WardFlashMath.face(FRAME, CENTRE, NORMAL);
            TIP.set(CENTRE).fma(0.1F, NORMAL);
            if (!CastTip.firstPersonToWorld(player, FP_FRAME0, partialTick, CENTRE, TIP)) return;
            NORMAL.set(TIP).sub(CENTRE);
            if (NORMAL.lengthSquared() < 1e-12F) return;
            NORMAL.normalize();
            store(player, mc.gameRenderer.getMainCamera().getPosition());
        } catch (LinkageError changed) {
            broken = true;
        }
    }

    /** Stores {@link #CENTRE} (an offset from {@code cam}) as a world point, with {@link #NORMAL} turned to point away from the holder's body. */
    private static void store(LivingEntity entity, Vec3 cam) {
        Vec3 body = entity.getBoundingBox().getCenter();
        if (!CENTRE.isFinite() || !NORMAL.isFinite()) return;
        WardFlashMath.orientAway(CENTRE, NORMAL, body.x - cam.x, body.y - cam.y, body.z - cam.z);
        FACES.put(entity, new Face(cam.x + CENTRE.x, cam.y + CENTRE.y, cam.z + CENTRE.z, NORMAL.x, NORMAL.y, NORMAL.z,
                entity.level().getGameTime(), false));
    }

    /** The face to flash on for {@code entity}: the last drawn one when it is at most {@link #FRESH_TICKS} old, else the fallback in front of the body. */
    public static Face current(LivingEntity entity) {
        Face f = FACES.get(entity);
        long now = entity.level().getGameTime();
        if (f != null && now - f.at() <= FRESH_TICKS) return f;
        WardFlashMath.fallback(entity.getYRot(), entity.getBbHeight(), CENTRE, NORMAL);
        return new Face(entity.getX() + CENTRE.x, entity.getY() + CENTRE.y, entity.getZ() + CENTRE.z, NORMAL.x, NORMAL.y, NORMAL.z, now, true);
    }
}
