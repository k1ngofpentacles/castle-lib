package dev.movingcastle.castlelib.api.anim;

/**
 * Unfrozen before Castle Lib animation 1.0: names may change (the nine names are the frozen list of design castle-lib-animation-api
 * section 8, written here as enum constants: {@code hand.main} is {@link #HAND_MAIN}).
 *
 * <p>A socket is a frame a prop or an effect follows, so an author never reads rig internals. {@code Anim.socket} answers it.
 * {@code *_MAIN} and {@code *_OFF} go through the entity's main arm: main is its main-arm side, off the other.
 */
public enum AnimSocket {
    /** The hand segment, relative to the frame {@code HumanoidModel.translateToHand} leaves (the contract of {@code RigPose.handFrame}). */
    HAND_MAIN("hand.main"),
    HAND_OFF("hand.off"),
    /** The forearm segment, in the same space as the hand ({@code RigPose.forearmFrame}). */
    FOREARM_MAIN("forearm.main"),
    FOREARM_OFF("forearm.off"),
    /** The head part's frame in model space (its pivot and rotations as the model has them now). */
    HEAD("head"),
    /** Not available yet: {@code Anim.socket} returns false. */
    CHEST("chest"),
    /** Not available yet: {@code Anim.socket} returns false. */
    BACK("back"),
    /** Not available yet: {@code Anim.socket} returns false. */
    HIP_MAIN("hip.main"),
    /** Not available yet: {@code Anim.socket} returns false. */
    HIP_OFF("hip.off");

    private final String id;

    AnimSocket(String id) {
        this.id = id;
    }

    /** The frozen dotted name of the design ({@code hand.main}). */
    public String id() {
        return id;
    }

    /** The socket named {@code id} (dotted, as {@link #id}), or null. */
    public static AnimSocket of(String id) {
        for (AnimSocket s : values()) if (s.id.equals(id)) return s;
        return null;
    }
}
