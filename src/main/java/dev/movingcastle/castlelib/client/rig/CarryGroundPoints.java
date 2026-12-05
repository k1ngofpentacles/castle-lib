package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * PROVISIONAL(ground-probe) (lq-440g): the butt and grip points of a carried pole in the body frame (model px from the feet: x right, y up, z forward),
 * from the rig's own forward kinematics ({@link RigOwnCarry.Fk}) on a solved carry ({@link RigOwnCarryTable.Solved}), the item's hold and its
 * third-person display transform (the draw's own chain: arm part, {@link RigHold#local}, display, model flip). Computed once per solved pose and hold,
 * cached by identity, cleared with the table's reload. Client thread only.
 *
 * <p>The pole is the trident's: model y 27 is the butt ({@link RigOwnViewScreen#TRIDENT_BUTT_Y}), the grip is the balance point 17.75 px from it
 * (joints.json {@code _trident_g5a2}). The arm hangs from the body with no c80 forward push (the entity's own arm, as other players see it), pitch 0.
 */
public final class CarryGroundPoints {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final float PX = 1F / 16F;
    /** The grip's place on the pole: model y of the balance point (butt 27, 17.75 px from it). */
    public static final float GRIP_MODEL_Y = RigOwnViewScreen.TRIDENT_BUTT_Y - 17.75F;
    /**
     * Eye above the feet in model px: the renderer's {@code translate(0, -1.501, 0)} puts the model's y 0 (the neck pivot) 1.501 * 16 px above the feet,
     * and the eye is {@link RigOwnArm#NECK_BELOW_EYE_PX} above the neck pivot (the eye space of {@link RigOwnCarry.Fk} has the eye at the origin).
     */
    public static final float EYE_ABOVE_FEET_PX = 1.501F * 16F + RigOwnArm.NECK_BELOW_EYE_PX;

    /** {@code butt} and {@code grip} in the body frame, model px. */
    public record Points(Vector3f butt, Vector3f grip, RigHolds.Hold hold) {
    }

    private static final Map<RigOwnCarryTable.Solved, Points> CACHE = new IdentityHashMap<>();

    private CarryGroundPoints() {
    }

    /** Forgets every cached point (the carry table was republished). */
    public static void clear() {
        CACHE.clear();
    }

    /** The points of a solved carry for this stack's hold, cached; null when the display cannot be read. */
    public static Points of(RigOwnCarryTable.Solved solved, ItemStack stack, RigHolds.Hold hold, boolean left) {
        Points p = CACHE.get(solved);
        if (p != null && p.hold() == hold) return p;
        RigJoints joints = RigJointsReloader.current();
        RigOwnViewScreen.Display disp = display(stack, left);
        p = compute(joints, solved.solution().joints(), hold, disp, left);
        CACHE.put(solved, p);
        LOGGER.info("[castlelib] ground probe: {} arm butt {} px grip {} px (body frame: x right, y up from the feet, z forward)", left ? "left" : "right", fmt(p.butt()), fmt(p.grip()));
        return p;
    }

    private static String fmt(Vector3f v) {
        return String.format("(%.2f, %.2f, %.2f)", v.x, v.y, v.z);
    }

    /** Pure: the points for the solution's joint values, a hold and a display (the item model's {@code thirdperson_*hand} entry). */
    public static Points compute(RigJoints joints, double[] jointValues, RigHolds.Hold hold, RigOwnViewScreen.Display disp, boolean left) {
        RigChain chain = RigOwnCarryTable.slimChain(joints, left);
        int f = left ? -1 : 1;
        RigOwnCarry.Fk fk = new RigOwnCarry.Fk(joints, chain, f, 0.0);
        fk.pose(jointValues);
        Matrix4f hand = new Matrix4f();
        boolean bent = fk.handFrame(hand);
        Matrix4f m = new Matrix4f(fk.partToView(new Matrix4f())).mul(RigHold.local(new Matrix4f(), bent ? hand : null, left, hold.matrix()));
        float s = left ? -1F : 1F;
        m.translate(s * disp.tr()[0] * PX, disp.tr()[1] * PX, disp.tr()[2] * PX)
                .rotate(new Quaternionf().rotationXYZ((float) Math.toRadians(disp.rot()[0]), (float) Math.toRadians(disp.rot()[1] * s), (float) Math.toRadians(disp.rot()[2] * s)))
                .scale(disp.scale()[0], disp.scale()[1], disp.scale()[2])
                .translate(-0.5F, -0.5F, -0.5F).scale(1F, -1F, -1F);
        // LEAN-HOOK(ground-probe): butt point goes through RigEye's lean transform once handed back
        return new Points(body(m.transformPosition(new Vector3f(0F, RigOwnViewScreen.TRIDENT_BUTT_Y * PX, 0F))),
                body(m.transformPosition(new Vector3f(0F, GRIP_MODEL_Y * PX, 0F))), hold);
    }

    /** Eye space (blocks, x right, y up, -z ahead) to the body frame (model px from the feet, z forward). */
    private static Vector3f body(Vector3f eyeBlocks) {
        return new Vector3f(eyeBlocks.x * 16F, eyeBlocks.y * 16F + EYE_ABOVE_FEET_PX, -eyeBlocks.z * 16F);
    }

    /** The item model's third-person display for the hand: {@code <id>_in_hand} first, then the plain model; the identity when none names one. */
    static RigOwnViewScreen.Display display(ItemStack stack, boolean left) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        for (String name : new String[] {id.getPath() + "_in_hand", id.getPath()}) {
            ResourceLocation file = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "models/item/" + name + ".json");
            var res = Minecraft.getInstance().getResourceManager().getResource(file);
            if (res.isEmpty()) continue;
            try (Reader r = res.get().openAsReader()) {
                JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
                if (!root.has("display")) continue;
                JsonObject d = root.getAsJsonObject("display");
                JsonObject t = d.has(left ? "thirdperson_lefthand" : "thirdperson_righthand") ? d.getAsJsonObject(left ? "thirdperson_lefthand" : "thirdperson_righthand") : null;
                if (t == null) continue;
                return new RigOwnViewScreen.Display(vec(t, "rotation", 0F), vec(t, "translation", 0F), vec(t, "scale", 1F));
            } catch (Exception ex) {
                LOGGER.warn("[castlelib] ground probe: {} could not be read ({})", file, ex.toString());
            }
        }
        return new RigOwnViewScreen.Display(new float[3], new float[3], new float[] {1F, 1F, 1F});
    }

    private static float[] vec(JsonObject o, String key, float dflt) {
        float[] r = {dflt, dflt, dflt};
        if (o.has(key)) for (int i = 0; i < 3; i++) r[i] = o.getAsJsonArray(key).get(i).getAsFloat();
        return r;
    }
}
