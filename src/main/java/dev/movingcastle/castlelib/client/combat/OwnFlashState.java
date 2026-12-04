package dev.movingcastle.castlelib.client.combat;

/**
 * lq-378b: the state of the ward flash in the blocker's own view (pure, no Minecraft types, so a headless test can call it). Start tick,
 * life, roll and size are drawn once at the start, as {@link WardFlashParticle} draws them at its construction. The hand pass asks
 * {@link #ageAt} once per drawn frame; with nothing live that is one boolean read. The flash ends only when its life is up (or
 * {@link #end}). While the hand pass does not draw it (third-person camera, shield lowered) nothing is drawn, and if the shield view
 * returns within its life the rest plays; the age is game time minus the start, so a corrected game time shifts it but never ends it
 * early. Render thread only.
 */
public final class OwnFlashState {
    private boolean live;
    private long start;
    private int life;
    private float roll, halfExtentBlocks;

    /** Starts a flash at game tick {@code now}; {@code halfExtentBlocks} is the world quad's half-extent in blocks (third-person size). */
    public void start(long now, int life, float rollRad, float halfExtentBlocks) {
        this.live = true;
        this.start = now;
        this.life = life;
        this.roll = rollRad;
        this.halfExtentBlocks = halfExtentBlocks;
    }

    public boolean live() {
        return live;
    }

    public void end() {
        live = false;
    }

    /** The flash's age in ticks at game tick {@code now}, or -1 when nothing is to be drawn (not live, or past its life: ended). */
    public int ageAt(long now) {
        if (!live) return -1;
        long age = now - start;
        if (age < 0L || age >= life) {
            live = false;
            return -1;
        }
        return (int) age;
    }

    public int life() {
        return life;
    }

    public float roll() {
        return roll;
    }

    public float halfExtentBlocks() {
        return halfExtentBlocks;
    }
}
