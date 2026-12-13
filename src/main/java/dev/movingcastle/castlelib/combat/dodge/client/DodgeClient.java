package dev.movingcastle.castlelib.combat.dodge.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.combat.dodge.Dodge;
import dev.movingcastle.castlelib.combat.dodge.DodgeData;
import dev.movingcastle.castlelib.combat.dodge.DodgeRefusal;
import dev.movingcastle.castlelib.combat.dodge.DodgeRequest;
import dev.movingcastle.castlelib.combat.dodge.PanicPressRequest;
import dev.movingcastle.castlelib.combat.dodge.RollGate;
import dev.movingcastle.castlelib.combat.stagger.StaggerGates;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Dodge, client half (docs/design/castle-lib-combat.md section 5, card C-3): the key (default Left Alt) and, when the client
 * config says so, a double tap of a movement key. On a dodge the local player gets a horizontal impulse along the input
 * direction (backwards when there is none) plus a small hop, then {@link DodgeRequest} goes to the server. No roll look, no
 * camera change, no particles (USER via the chief). The tick handler only polls input and returns at once when nothing was
 * pressed.
 */
public final class DodgeClient {
    public static final KeyMapping DODGE_KEY = new KeyMapping("key.castlelib.dodge", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, "key.categories.castlelib");

    /** Local input directions of the movement keys: x = left impulse, z = forward impulse (forward, back, left, right). */
    private static final float[][] TAP_DIRS = {{0F, 1F}, {0F, -1F}, {1F, 0F}, {-1F, 0F}};
    private static final boolean[] WAS_DOWN = new boolean[4];
    private static final long[] LAST_PRESS = {Long.MIN_VALUE / 2, Long.MIN_VALUE / 2, Long.MIN_VALUE / 2, Long.MIN_VALUE / 2};

    /** Client copy of the cooldown: the first client game tick the next dodge may start. */
    private static long readyAt = Long.MIN_VALUE;
    /** PROVISIONAL(dodge-roll-v1): the game tick of the last press, and the last accept counter seen ({@link DodgeData#acceptSeq}). */
    private static long pressedAt = Long.MIN_VALUE;
    private static int seenAccept = DodgeData.acceptSeq();
    /** True from a press until the server's accept arrives or the refusal timeout cuts it (independent of a predicted clip). */
    private static boolean awaitingAccept;
    /**
     * A dodge pressed during hitstun (the panic roll, USER H-3): local (left, forward) input, fired on the tick the synced
     * stun ends; null when none is buffered. No tech out of hitstun: it never fires early.
     */
    private static float[] buffered;

    /** The local player's predicted tell clip waiting for the server's {@code dodge} signal (lq-344 S4); null when none. */
    private static ResourceLocation predictedClip;
    private static long predictedAt;
    private static boolean confirmed;

    private DodgeClient() {
    }

    /**
     * lq-344 S4: the local player started a predicted tell clip ({@code Anim.predictTell}). It is cut if no {@code castlelib:dodge}
     * signal for the player arrives within the timeout ({@link DodgeRefusal}, PROVISIONAL(dodge-refusal-timeout)): the server sends
     * nothing back on a refusal.
     */
    public static void predicted(ResourceLocation clip, long now) {
        predictedClip = clip;
        predictedAt = now;
        confirmed = false;
    }

    /**
     * The server's {@code dodge} signal for the local player arrived: true when a prediction was pending (it stands, and the caller
     * does not deliver the signal again: no restart); false when none was (deliver as usual).
     */
    public static boolean confirm() {
        if (predictedClip != null && !confirmed) {
            confirmed = true;
            return true;
        }
        return false;
    }

    /** The local roll is over (death): no clip, no push, no gate, no pending refusal timeout. */
    private static void endRoll(LocalPlayer player) {
        awaitingAccept = false;
        cutRefused(player);
    }

    private static void cutRefused(LocalPlayer player) {
        ResourceLocation clip = predictedClip;
        predictedClip = null;
        RollDrive.cancel(); // the server refused: no clip and no push
        RollGate.clearClient(); // and no roll gate
        if (clip != null) {
            AnimPlayer.stop(player, clip);
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {
        }

        @SubscribeEvent
        public static void onKeys(RegisterKeyMappingsEvent event) {
            // Dodge is leaving Castle Lib; its real availability rule moves with it. Until then: always available.
            dev.movingcastle.castlelib.keys.client.CastleKeys.register(event, DODGE_KEY,
                    dev.movingcastle.castlelib.keys.KeyRule.always());
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        private GameBus() {
        }

        @SubscribeEvent
        public static void onTick(ClientTickEvent.Post event) {
            boolean pressed = false;
            while (DODGE_KEY.consumeClick()) {
                pressed = true;
            }
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null) {
                return;
            }
            if (player.isDeadOrDying()) { // a dead player rolls no more (respawn clears too: onClone)
                if (awaitingAccept || RollGate.clientUntil() != Long.MIN_VALUE || RollDrive.active()) {
                    endRoll(player);
                }
            }
            if (predictedClip != null) { // one field read per tick while idle
                if (confirmed) {
                    predictedClip = null;
                } else if (DodgeRefusal.refused(predictedAt, false, player.level().getGameTime(), DodgeClientConfig.predictionTimeoutTicks())) {
                    cutRefused(player);
                }
            }
            // a press the server never answered (no clip was predicted, so the branch above never runs): the same refusal timeout, from the press itself;
            // the gate comes down and the push is cancelled
            if (awaitingAccept && DodgeRefusal.refused(pressedAt, false, player.level().getGameTime(), DodgeClientConfig.predictionTimeoutTicks())) {
                awaitingAccept = false;
                cutRefused(player);
            }
            float[] tap = DodgeClientConfig.doubleTap() ? pollTaps(mc, player.tickCount) : null;
            int accept = DodgeData.acceptSeq();
            if (accept != seenAccept) { // the server accepted the last dodge: its scaled cooldown (physiology) is the client's too
                seenAccept = accept;
                awaitingAccept = false;
                readyAt = pressedAt + DodgeData.acceptedCooldown();
                // PROVISIONAL(roll-hands-busy): a block being mined stops being mined (as letting go would: the ABORT goes to the server), now that the
                // server took the dodge (a refused press keeps its mining progress). The client's gate stays on the PRESS estimate (set at the press): the
                // server's end tick is later by the press's travel time, and the server alone is authoritative, so the client unlocks a little earlier at most.
                if (mc.gameMode != null) {
                    mc.gameMode.stopDestroyBlock();
                }
            }
            boolean stunned = StaggerGates.isStunned(player);
            if (buffered != null && !stunned) {
                // the panic roll (H-3): fires on the first tick the stun is over, with the normal i-frames
                float[] b = buffered;
                buffered = null;
                if (!StaggerGates.isStaggered(player)) {
                    tryDodge(player, b[0], b[1]);
                }
                return;
            }
            if (!pressed && tap == null) {
                return;
            }
            float left;
            float forward;
            if (tap != null) {
                left = tap[0];
                forward = tap[1];
            } else {
                left = player.input.leftImpulse;
                forward = player.input.forwardImpulse;
            }
            if (stunned) {
                if (buffered == null) {
                    // lq-375 (C15): the first press of this stun: the own screen at once, the server tells the trackers
                    dev.movingcastle.castlelib.client.anim.AnimSignalClient.deliverLocal(player,
                            dev.movingcastle.castlelib.anim.AnimSignalWiring.PANIC_PRESS,
                            dev.movingcastle.castlelib.anim.AnimSignalWiring.ONE_SHOT_TICKS, 0);
                    PacketDistributor.sendToServer(PanicPressRequest.INSTANCE);
                }
                buffered = new float[]{left, forward}; // the latest press wins
                return;
            }
            tryDodge(player, left, forward);
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            readyAt = Long.MIN_VALUE;
            buffered = null;
            predictedClip = null;
            awaitingAccept = false;
            RollGate.clearClient();
        }

        /** Respawn (and dimension change): a new local player; the old one's roll is not carried over. */
        @SubscribeEvent
        public static void onClone(ClientPlayerNetworkEvent.Clone event) {
            predictedClip = null;
            awaitingAccept = false;
            RollDrive.cancel();
            RollGate.clearClient();
        }
    }

    /** Rising edges of the four movement keys; returns the local direction of a second press within the window. */
    private static float[] pollTaps(Minecraft mc, long now) {
        KeyMapping[] keys = {mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft, mc.options.keyRight};
        int window = DodgeClientConfig.doubleTapTicks();
        float[] hit = null;
        for (int i = 0; i < 4; i++) {
            boolean down = keys[i].isDown();
            if (down && !WAS_DOWN[i]) {
                if (now - LAST_PRESS[i] <= window) {
                    hit = TAP_DIRS[i];
                    LAST_PRESS[i] = Long.MIN_VALUE / 2;   // a third tap starts a new pair
                } else {
                    LAST_PRESS[i] = now;
                }
            }
            WAS_DOWN[i] = down;
        }
        return hit;
    }

    private static void tryDodge(LocalPlayer player, float left, float forward) {
        // PROVISIONAL(roll-water-depth) (USER "No roll in water", 2026-12-11): a swimmer, or one in water above the leg, does nothing: no cooldown, no request
        if (player.isSpectator() || player.isPassenger() || !player.onGround() || Dodge.waterRefuses(player)) {
            return;
        }
        // USER card 2026-12-11: a raised shield no longer refuses the roll; the use (shield, bow, food, cast) is dropped below once the press is accepted
        // PROVISIONAL(roll-no-cut-before-feet-down): no roll while rolling, as a press inside the cooldown: nothing spent, nothing buffered
        if (RollGate.isRolling(player)) {
            return;
        }
        long now = player.level().getGameTime();
        if (now < readyAt) {
            return;
        }
        float len = Mth.sqrt(left * left + forward * forward);
        boolean backstep = len < 1.0E-4F;   // lq-375: no direction held; the request says so with (0, 0)
        if (backstep) {
            left = 0F;
            forward = -1F;   // no input: backwards
            len = 1F;
        }
        left /= len;
        forward /= len;
        // local (left, forward) to world, as vanilla Entity.getInputVector
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;
        float sin = Mth.sin(yaw);
        float cos = Mth.cos(yaw);
        float dx = left * cos - forward * sin;
        float dz = forward * cos + left * sin;
        // The backstep (the quick jump, DECIDED(backstep-quick-jump-basis)): the backward dodge (code 1) goes straight back against the facing at the press, even for a back-left or back-right press
        // (the direction code is the nearer of the four, AnimSignalMath.direction): the drive and the request carry the straight-back vector
        if ((Dodge.signalArg(player, dx, dz) & 3) == 1) {
            dx = sin;
            dz = -cos;
        }
        // PROVISIONAL(dodge-roll-v1): no impulse and no hop any more: RollDrive moves the player by the roll's travel table, tick by tick, from the next tick
        // PROVISIONAL(roll-next-at-feet-down): a roll with a recovery marker has no cooldown (0): the rolling gate below decides; roll_back keeps it
        readyAt = now + Dodge.cooldownFor(player, Dodge.signalArg(player, dx, dz) & 3);
        // USER card 2026-12-11 "Dodge interrupts it": this press passed every client check, so the use in progress ends now (stopUsingItem: no
        // releaseUsing, no finish). The server does the same at its accept. (A press only the server refuses, e.g. a stun the client has not heard of,
        // leaves the server's use running; the next use packet or key release of the owner settles it. Rare, and no effect is lost or fired.)
        StaggerGates.dropUse(player);
        // PROVISIONAL(roll-hands-busy): the press's own estimate of the roll's end, which the client keeps (the server's number is later by the travel time of the
        // press and the server stays authoritative); the block being mined stops being mined at the accept (see onTick), not here
        RollGate.setClient(player, now + RollGate.recoveryTicks(Dodge.signalArg(player, dx, dz) & 3));
        awaitingAccept = true;
        pressedAt = now;  // the server's accept (DodgeSync.AcceptPayload) re-stamps readyAt from here with the server's scaled cooldown
        // lq-375: a backstep sends (0, 0): the server reads zero as backwards from the facing and signals it as a backstep
        PacketDistributor.sendToServer(backstep ? new DodgeRequest(0F, 0F) : new DodgeRequest(dx, dz));
        // lq-344 S4 fix 3: the own screen starts at once (design API 16 row 5): the signal the server will send for this request, delivered locally
        // with the server's own duration and argument (Dodge.iframeTicks, Dodge.signalArg). The server's iframe scale hook is not on the client:
        // a pack that sets it shows a clip of the unscaled length until the server's entry (which does not restart it) arrives.
        int arg = backstep ? Dodge.signalArg(player, 0, 0) : Dodge.signalArg(player, dx, dz);
        ResourceLocation clip = dev.movingcastle.castlelib.client.anim.AnimSignalClient.deliverLocal(player,
                dev.movingcastle.castlelib.anim.AnimSignalWiring.DODGE, Dodge.iframeTicks(player, arg & 3), arg);   // PROVISIONAL(backstep-v2-window): the backstep's own window length
        if (clip != null) {
            predicted(clip, now);
        }
        // the roll's push: along (dx, dz), the table row of the direction code (arg & 3); it runs whether or not a clip plays (animation switched off)
        RollDrive.begin(dx, dz, arg & 3, clip);
    }
}
