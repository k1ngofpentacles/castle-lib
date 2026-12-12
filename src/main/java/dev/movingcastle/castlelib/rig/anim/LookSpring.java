package dev.movingcastle.castlelib.rig.anim;

/**
 * Canon motions 3.1: one critically damped spring, the smoother of a parameter that moves the pose (the look's yaw and pitch against the body for the
 * combat slice's head keys). Pure, common, allocation free. A parameter jump never jumps the pose: the pose follows the sprung value.
 *
 * <p>The exact solution of {@code x'' = -2 w x' - w^2 (x - goal)} over a step {@code dt}, so any step length (a render frame's partial ticks) gives the
 * same curve, with no overshoot from rest. The rate {@code w} is set so that the error from rest is exactly halved after {@code halfLife} ticks:
 * {@code (1 + w h) e^(-w h) = 1/2}, i.e. {@code w h = }{@link #U} (about 1.678). The half-life is DATA (the generated head-keys file's
 * {@code look_spring_half_life_ticks}, PROVISIONAL(look-spring-half-life) = 3 ticks).
 */
public final class LookSpring {
    /** The root of {@code (1 + u) e^(-u) = 1/2}, found by Newton's method once. */
    public static final double U = solveU();

    public double x, v;
    private boolean live;

    private static double solveU() {
        double u = 1.7;
        for (int i = 0; i < 60; i++) {
            double f = (1 + u) * Math.exp(-u) - 0.5, d = -u * Math.exp(-u);
            u -= f / d;
        }
        return u;
    }

    /** True once the spring holds a value. */
    public boolean live() {
        return live;
    }

    /** Puts the spring at {@code value} at rest. */
    public void reset(double value) {
        x = value;
        v = 0;
        live = true;
    }

    /** Forgets the value: the next {@link #step} starts at its goal. */
    public void clear() {
        live = false;
        v = 0;
    }

    /**
     * Moves the spring {@code dt} ticks toward {@code goal} and returns its value. A spring that holds no value starts at the goal; {@code dt <= 0}
     * changes nothing (several passes of one frame).
     */
    public double step(double goal, double dt, double halfLife) {
        if (!live) {
            reset(goal);
            return x;
        }
        if (!(dt > 0)) return x;
        double w = U / Math.max(1.0E-6, halfLife);
        double e = x - goal, c = v + w * e, d = Math.exp(-w * dt);
        x = goal + (e + c * dt) * d;
        v = (c - w * (e + c * dt)) * d;
        return x;
    }
}
