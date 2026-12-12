package dev.movingcastle.castlelib.combat.dodge.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.combat.dodge.Dodge;
import dev.movingcastle.castlelib.combat.dodge.DodgeData;
import dev.movingcastle.castlelib.combat.dodge.DodgeRefusal;
import dev.movingcastle.castlelib.combat.dodge.DodgeRequest;
import dev.movingcastle.castlelib.combat.dodge.PanicPressRequest;
import dev.movingcastle.castlelib.combat.stagger.StaggerGates;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.UseAnim;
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

    private static void cutRefused(LocalPlayer player) {
        ResourceLocation clip = predictedClip;
        predictedClip = null;
        RollDrive.cancel(); // the server refused: no clip and no push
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
            if (predictedClip != null) { // one field read per tick while idle
                if (confirmed) {
                    predictedClip = null;
                } else if (DodgeRefusal.refused(predictedAt, false, player.level().getGameTime(), DodgeClientConfig.predictionTimeoutTicks())) {
                    cutRefused(player);
                }
            }
            float[] tap = DodgeClientConfig.doubleTap() ? pollTaps(mc, player.tickCount) : null;
            int accept = DodgeData.acceptSeq();
            if (accept != seenAccept) { // the server accepted the last dodge: its scaled cooldown (physiology) is the client's too
                seenAccept = accept;
                readyAt = pressedAt + DodgeData.acceptedCooldown();
            }
            long cut = StaggerGates.takeClientDodgeReadyAt();
            if (cut != Long.MIN_VALUE && cut < readyAt) {
                readyAt = cut; // a perfect dodge cut the cooldown on the server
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
        if (player.isUsingItem() && player.getUseItem().getUseAnimation() == UseAnim.BLOCK) {
            return;   // shield up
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
        // PROVISIONAL(dodge-roll-v1): no impulse and no hop any more: RollDrive moves the player by the roll's travel table, tick by tick, from the next tick
        readyAt = now + Dodge.cooldownTicks(player);
        pressedAt = now;   // the server's accept (DodgeSync.AcceptPayload) re-stamps readyAt from here with the server's scaled cooldown
        // lq-375: a backstep sends (0, 0): the server reads zero as backwards from the facing and signals it as a backstep
        PacketDistributor.sendToServer(backstep ? new DodgeRequest(0F, 0F) : new DodgeRequest(dx, dz));
        // lq-344 S4 fix 3: the own screen starts at once (design API 16 row 5): the signal the server will send for this request, delivered locally
        // with the server's own duration and argument (Dodge.iframeTicks, Dodge.signalArg). The server's iframe scale hook is not on the client:
        // a pack that sets it shows a clip of the unscaled length until the server's entry (which does not restart it) arrives.
        int arg = backstep ? Dodge.signalArg(player, 0, 0) : Dodge.signalArg(player, dx, dz);
        ResourceLocation clip = dev.movingcastle.castlelib.client.anim.AnimSignalClient.deliverLocal(player,
                dev.movingcastle.castlelib.anim.AnimSignalWiring.DODGE, Dodge.iframeTicks(player), arg);
        if (clip != null) {
            predicted(clip, now);
        }
        // the roll's push: along (dx, dz), the table row of the direction code (arg & 3); it runs whether or not a clip plays (animation switched off)
        RollDrive.begin(dx, dz, arg & 3, clip);
    }
}
