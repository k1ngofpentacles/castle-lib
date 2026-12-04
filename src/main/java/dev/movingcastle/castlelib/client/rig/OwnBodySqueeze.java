package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.movingcastle.castlelib.rig.anim.AnimBodySqueeze;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix3f;
import org.joml.Quaternionf;

/**
 * lq-379 part b, PROVISIONAL(fp-body-fov): the own-body squeeze of sheet 0's "A" ({@link AnimBodySqueeze}), applied to every vertex the
 * first-person hand pass draws (arm, sleeve, held item, ward flash). The hand pass's pose stack starts at {@code R^-1} (GameRenderer
 * :933-935) and the model-view matrix is {@code R} (:937), so a vertex that reaches the consumer is in pose-stack space, not view
 * space: this wrapper takes {@code v = R p}, squeezes it, and hands {@code R^-1 v'} on, so the GPU's {@code R} puts it on the squeezed
 * screen spot at the same view depth. Normals, colours, uvs and light pass through untouched. Only built while the option is squeeze.
 * Only corners move (the game's triangles stay straight between them); the measurement is in the lq-379b notes.
 */
public final class OwnBodySqueeze {
    private static final Quaternionf Q = new Quaternionf();
    private static final Matrix3f R = new Matrix3f(), RINV = new Matrix3f();

    private OwnBodySqueeze() {
    }

    /** {@code real} wrapped so every vertex is squeezed. Reads the main camera's rotation once. */
    public static MultiBufferSource wrap(MultiBufferSource real) {
        Camera cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        R.set(cam.rotation().conjugate(Q));
        R.invert(RINV);
        return new Source(real);
    }

    private record Source(MultiBufferSource real) implements MultiBufferSource {
        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return new Squeezed(real.getBuffer(type));
        }
    }

    private static final class Squeezed implements VertexConsumer {
        private final VertexConsumer out;
        private final float[] v = new float[3];

        Squeezed(VertexConsumer out) {
            this.out = out;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            v[0] = x;
            v[1] = y;
            v[2] = z;
            R.transform(v[0], v[1], v[2], tmp);
            v[0] = tmp.x;
            v[1] = tmp.y;
            v[2] = tmp.z;
            AnimBodySqueeze.applyF(v);
            RINV.transform(v[0], v[1], v[2], tmp);
            out.addVertex(tmp.x, tmp.y, tmp.z);
            return this;
        }

        private final org.joml.Vector3f tmp = new org.joml.Vector3f();

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            out.setColor(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float vv) {
            out.setUv(u, vv);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int vv) {
            out.setUv1(u, vv);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int vv) {
            out.setUv2(u, vv);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            out.setNormal(x, y, z);
            return this;
        }
    }
}
