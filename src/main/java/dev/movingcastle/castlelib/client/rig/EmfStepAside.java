package dev.movingcastle.castlelib.client.rig;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Council rule P8 (EMF preview trial, castle-lib lane): while Entity Model Features animates a model, Castle Lib's hinge-layer posing steps aside,
 * so the two never pose one model twice. EMF is an optional, soft dependency: nothing here names an EMF or Minecraft class at compile time; the
 * one EMF call, {@code EMFAnimationApi.isModelAnimatedByEMF(EntityModel)} (EMF 3.3.15, a public static interface method), is reached through a
 * {@link MethodHandle} resolved once. EMF absent (or any failure to resolve or call it): {@link #animated} is a constant false.
 *
 * <p>Why a step-aside and not an order: EMF animates when a model part of the EMF root is drawn ({@code EMFModelPartWithState.render} calls
 * {@code root.animate()}), which is after {@code LivingEntityRenderer.render} has run {@code setupAnim} and Castle Lib's {@code RigPose.afterSetupAnim}.
 * EMF's absolute writes to a part's angles and positions then replace some of Castle Lib's and leave others, a double pose.
 *
 * <p>Pure on the test server: this class loads no client class, so a headless test can call it by reflection. Idle cost with EMF absent: one static
 * boolean read.
 */
public final class EmfStepAside {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    /** EMF's public API class (EMF 3.3.15, {@code traben.entity_model_features.EMFAnimationApi}). */
    public static final String API_CLASS = "traben.entity_model_features.EMFAnimationApi";
    /** The API method; one {@code EntityModel<?>} argument, returns true when the model has an EMF animation (the root's {@code hasAnimation}). */
    public static final String API_METHOD = "isModelAnimatedByEMF";

    private static final MethodHandle ANIMATED = resolve();
    private static boolean failed;

    private EmfStepAside() {
    }

    private static MethodHandle resolve() {
        Class<?> api;
        try {
            api = Class.forName(API_CLASS, false, EmfStepAside.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError absent) {
            return null; // EMF is not in this game: the normal case
        }
        try {
            Class<?> model = Class.forName("net.minecraft.client.model.EntityModel", false, EmfStepAside.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(api, API_METHOD, MethodType.methodType(boolean.class, model))
                    .asType(MethodType.methodType(boolean.class, Object.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.warn("[castlelib] EMF is present but {}.{} was not found ({}); Castle Lib will not step aside for it", API_CLASS, API_METHOD, e.toString());
            return null;
        }
    }

    /** True when EMF's API was found: the guard can ever return true. */
    public static boolean present() {
        return ANIMATED != null;
    }

    /** True when {@code model} (an {@code EntityModel<?>}) is animated by EMF right now. Always false with EMF absent, null, or after a failed call. */
    public static boolean animated(Object model) {
        if (ANIMATED == null || model == null || failed) return false;
        try {
            return (boolean) ANIMATED.invokeExact(model);
        } catch (Throwable t) { // a model that is not an EMF-aware model, or an API change: never let it reach the renderer
            failed = true;
            LOGGER.warn("[castlelib] EMF {} failed ({}); Castle Lib stops asking EMF and poses as usual", API_METHOD, t.toString());
            return false;
        }
    }
}
