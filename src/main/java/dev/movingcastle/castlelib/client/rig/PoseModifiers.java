package dev.movingcastle.castlelib.client.rig;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;

/**
 * Rig P4b: the registry of {@link PoseModifier}s, sorted by priority (lower first, ties in registration order). While any
 * is registered a private pose source is active, so the rig event fires; the last {@link #unregister} deactivates it and the
 * rig costs what it did before. Run from {@code RigPose.post}, right after the {@link RigPoseEvent} listeners.
 */
public final class PoseModifiers {
    private static final Object SOURCE = new Object();
    private static final PoseChain<PoseModifier> CHAIN = new PoseChain<>("pose modifier");
    private static final PoseView[] VIEWS = {new PoseView(), new PoseView(), new PoseView(), new PoseView()};
    private static int depth;

    private PoseModifiers() {
    }

    public static synchronized void register(int priority, PoseModifier m) {
        if (CHAIN.add(priority, m)) RigPose.activate(SOURCE);
    }

    public static synchronized void unregister(PoseModifier m) {
        if (CHAIN.remove(m)) RigPose.deactivate(SOURCE);
    }

    static boolean isEmpty() {
        return CHAIN.isEmpty();
    }

    /** Called by {@code RigPose.post} when the registry is not empty. Each modifier runs in its own guard. */
    static void run(HumanoidModel<?> model, LivingEntity entity, RigPoseEvent e) {
        PoseView v = depth < VIEWS.length ? VIEWS[depth] : new PoseView();
        depth++;
        try {
            v.bind(e);
            CHAIN.<Object>run((m, ignored) -> m.apply(model, entity, v), null);
        } finally {
            depth--;
            v.bind(null);
            // a dropped (third failure) modifier may have emptied the chain: release the source
            if (CHAIN.isEmpty()) RigPose.deactivate(SOURCE);
        }
    }
}
