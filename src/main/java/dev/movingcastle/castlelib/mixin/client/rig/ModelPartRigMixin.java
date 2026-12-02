package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigHingeTable;
import dev.movingcastle.castlelib.client.rig.RigPart;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.Arrays;

/**
 * Rig P1: hinge state on every ModelPart ({@link RigPart}): one field, null until the first set, so idle parts cost a
 * reference. Only chained parts of humanoid models are ever set.
 */
@Mixin(value = ModelPart.class, remap = false)
public abstract class ModelPartRigMixin implements RigPart {
    @Unique
    private float[] castlelib$hinge;

    @Override
    public float[] castlelib$hinges() {
        return castlelib$hinge;
    }

    @Override
    public void castlelib$setHinge(int hinge, float bendX, float bendZ, float twist) {
        float[] h = castlelib$hinge;
        if (h == null) {
            if (bendX == 0F && bendZ == 0F && twist == 0F) return; // nothing to store yet
            // humanoid parts keep exactly 2 hinges (6 floats); a longer chain grows the array to the hinge it sets
            h = new float[Math.max(RigHingeTable.BASE_HINGES, hinge + 1) * 3];
            castlelib$hinge = h;
        } else if (h.length < (hinge + 1) * 3) {
            h = Arrays.copyOf(h, (hinge + 1) * 3);
            castlelib$hinge = h;
        }
        h[hinge * 3] = bendX;
        h[hinge * 3 + 1] = bendZ;
        h[hinge * 3 + 2] = twist;
    }

    @Override
    public void castlelib$clearHinges() {
        float[] h = castlelib$hinge;
        if (h != null) Arrays.fill(h, 0F);
    }

    @Override
    public void castlelib$copyHinges(RigPart from) {
        float[] src = from.castlelib$hinges();
        float[] h = castlelib$hinge;
        if (src == null) {
            if (h != null) Arrays.fill(h, 0F);
            return;
        }
        if (h == null) {
            h = new float[src.length];
            castlelib$hinge = h;
        }
        System.arraycopy(src, 0, h, 0, Math.min(src.length, h.length));
    }
}
