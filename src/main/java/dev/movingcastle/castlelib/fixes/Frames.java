package dev.movingcastle.castlelib.fixes;

import com.leclowndu93150.thaumaturge.content.world.space.SpaceFrame;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;

/**
 * Frame identity for Thaumaturge's {@link SpaceFrame}. With Sable, {@code LevelSpaces.frameOf} returns a new wrapper per
 * call and the wrapper has no {@code equals}, so two frames of the same ship are compared by the wrapped sublevel (private
 * field {@code subLevel}, read reflectively, looked up once). No Sable class is on our compile path.
 */
public final class Frames {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final String SUB_LEVEL_FRAME = "com.leclowndu93150.thaumaturge.compat.sable.SubLevelFrame";
    private static final Vec3 P1 = new Vec3(0, 0, 0);
    private static final Vec3 P2 = new Vec3(1, 2, 3);

    private static Class<?> frameClass;
    private static Field field;
    private static boolean looked;
    private static boolean warned;

    private Frames() {
    }

    /** True when both frames are the same non-world frame (same ship). */
    public static boolean sameFrame(SpaceFrame a, SpaceFrame b) {
        if (a == b) return true;
        Field f = field();
        if (f != null && frameClass.isInstance(a) && frameClass.isInstance(b)) {
            try {
                Object x = f.get(a);
                return x != null && x == f.get(b);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // fall through to the geometric comparison
            }
        }
        warnOnce();
        return near(a.toWorld(P1), b.toWorld(P1)) && near(a.toWorld(P2), b.toWorld(P2));
    }

    private static synchronized Field field() {
        if (!looked) {
            looked = true;
            try {
                Class<?> c = Class.forName(SUB_LEVEL_FRAME, false, Frames.class.getClassLoader());
                Field f = c.getDeclaredField("subLevel");
                f.setAccessible(true);
                frameClass = c;
                field = f;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                field = null;
            }
        }
        return field;
    }

    private static synchronized void warnOnce() {
        if (!warned) {
            warned = true;
            LOGGER.warn("[castlelib] SubLevelFrame.subLevel not readable; comparing ship frames by geometry instead");
        }
    }

    private static boolean near(Vec3 a, Vec3 b) {
        return a.distanceToSqr(b) < 1.0e-12;
    }
}
