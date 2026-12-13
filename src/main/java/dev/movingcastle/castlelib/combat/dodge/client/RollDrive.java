package dev.movingcastle.castlelib.combat.dodge.client;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.client.anim.AnimClips;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.combat.dodge.BackstepYield;
import dev.movingcastle.castlelib.combat.dodge.Dodge;
import dev.movingcastle.castlelib.combat.dodge.DodgeYieldRequest;
import dev.movingcastle.castlelib.combat.dodge.DodgeData;
import dev.movingcastle.castlelib.combat.dodge.RollGate;
import dev.movingcastle.castlelib.combat.dodge.RollTravel;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.Reader;

/**
 * PROVISIONAL(dodge-roll-v1) (part 5b): moves the LOCAL player through the roll. The impulse at the press is gone; while a roll runs, each client tick
 * sets the horizontal velocity to that tick's step of the travel table ({@link RollTravel}): forward along the direction fixed at the press, sideways
 * perpendicular to it, the movement input ignored; the vertical velocity is vanilla's (gravity, no hop).
 *
 * <p><b>Where, and why it runs before vanilla's travel.</b> {@code MovementInputUpdateEvent} (NeoForge game bus, client, local player) is posted by
 * {@code LocalPlayer.aiStep} right after {@code Input.tick} and before {@code super.aiStep()}, which reads the input into {@code xxa/zza/jumping}
 * ({@code serverAiStep}) and then calls {@code travel}. So at this point the velocity set here is the one {@code travel} moves the player by this
 * tick ({@code Entity.move} on the velocity, then friction), and zeroing the input here removes the input's own acceleration ({@code moveRelative}) and the
 * jump. Nothing is registered with the bus per tick: one static boolean is read while no roll runs.
 *
 * <p><b>Rules.</b> Wall, PROVISIONAL(roll-wall-stop): the previous move ended in a horizontal collision: the push stops and the clip goes to its
 * recovery (a fresh playback at the clip's {@code castlelib:roll_recovery} marker, the engine's tell handover); {@link RollTravel#wallRecovery} off (the
 * {@code /castlelib anim rollwall inplace} switch) leaves the clip playing in place. Edge, PROVISIONAL(roll-edge-momentum): once the player is not on the
 * ground the table stops; the body keeps the horizontal velocity it had on leaving it (the last step), vanilla's air physics take it; the clip plays on.
 * Water: a roll that ends up in deep water stops being driven. Nothing here runs on the server; the server never moves the player.
 */
public final class RollDrive {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/dodge");
    private static final ResourceLocation TABLE_FILE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "rig/travel/dodge_roll.json");

    private static volatile RollTravel.Table table;
    private static boolean active;
    private static double dirX, dirZ;
    private static int code;
    /** PROVISIONAL(dodge-roll-armed-v1.1): the roll being driven is an armed forward roll; {@code sideSign} is -1 for a left-hander (the clip is mirrored for one). */
    private static boolean armed;
    private static int sideSign = 1;
    private static int k;
    private static int ticks;
    /**
     * PROVISIONAL(backstep-v2-window): the first driven tick from which movement input or a blow ends the drive and stops the clip: the backstep's feet-down marker rounded up (the gate's T),
     * {@link Integer#MAX_VALUE} for a roll (it never yields).
     */
    private static int yieldFrom = Integer.MAX_VALUE;
    /**
     * PROVISIONAL(backstep-v2-window): the yield WATCH. A backstep whose drive ended early (a wall, a ledge) keeps playing its clip; the watch then still counts ticks ({@code k}) and asks
     * {@link BackstepYield} each tick, so movement or a blow at or after the marker stops the clip as if the drive ran on, with no travel applied. Set by {@link #endKeepingWatch}.
     */
    private static boolean watching;
    /** The yield rule's state for the drive being run (keys held since the press); fed every tick by {@link Events#onInput}. */
    private static BackstepYield.Tracker tracker = new BackstepYield.Tracker(Integer.MAX_VALUE);
    /** {@link RollGate#clientFlinchSeq} when the drive began: a later number means a hit's flinch or stagger ended the roll (PROVISIONAL(roll-ends-on-flinch)). */
    private static int flinchSeq;
    private static double lastX, lastZ;
    @Nullable
    private static ResourceLocation clip;
    private static final double[] STEP = new double[2];

    private RollDrive() {
    }

    /** True while a roll is being driven. */
    public static boolean active() {
        return active;
    }

    /** Tests: the loaded table, or null before the first load. */
    @Nullable
    public static RollTravel.Table table() {
        return table;
    }

    /**
     * The local player pressed the dodge: drive {@code (dx, dz)} (the horizontal unit direction of the press) with the table row of direction {@code dirCode}
     * ({@code AnimSignalMath}: 0 front, 1 back, 2 left, 3 right). {@code rollClip} is the clip the press started (null when none plays: the push still runs).
     */
    public static void begin(double dx, double dz, int dirCode, @Nullable ResourceLocation rollClip) {
        RollTravel.Table t = table;
        if (t == null) {
            return;
        }
        double len = Math.sqrt(dx * dx + dz * dz);
        if (!(len > 1.0E-6)) {
            return;
        }
        dirX = dx / len;
        dirZ = dz / len;
        code = dirCode & 3;
        ticks = t.ticksFor(code);
        yieldFrom = RollGate.yields(code) ? RollGate.recoveryTicks(code) : Integer.MAX_VALUE;
        tracker = new BackstepYield.Tracker(yieldFrom);
        watching = false;
        k = 0;
        lastX = 0;
        lastZ = 0;
        clip = rollClip;
        // decided from what the player holds (RollArmed, the binding's rule), not from the clip (null when animations are off or the start failed)
        net.minecraft.client.player.LocalPlayer lp = Minecraft.getInstance().player;
        armed = RollArmed.armed(lp, dirCode);
        sideSign = RollTravel.sideSign(armed, lp != null && lp.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
        flinchSeq = RollGate.clientFlinchSeq();
        active = true;
    }

    /** The press was refused or the clip was cut: no more push. */
    public static void cancel() {
        active = false;
        watching = false;
        clip = null;
    }

    private static void end() {
        active = false;
        watching = false;
        clip = null;
    }

    /**
     * PROVISIONAL(backstep-v2-window): the drive ends (a wall, a ledge) but a backstep's clip plays on, so the yield rule keeps watching the clip: the drive stops, the watch starts. A roll,
     * or a drive with no clip, has nothing to watch.
     */
    private static void endKeepingWatch() {
        active = false;
        // the watch's input side needs no clip (animations off, a failed local start): the rule still asks and the server is still told; only the local stop needs the clip
        watching = yieldFrom != Integer.MAX_VALUE;
        if (!watching) {
            clip = null;
        }
    }

    /**
     * PROVISIONAL(backstep-v2-window): the backstep (the quick jump) yields: the drive (or the watch) ends and the clip stops (the engine's 4-tick blend on the legs and the root), and the server is told so
     * it stops the clip on the trackers' clients ({@link DodgeYieldRequest}). Called on the first tick at or after the feet-down marker that {@link BackstepYield} lets through, and
     * by {@code RollHandsClient} for a blow after the gate has opened.
     */
    private static void yieldNow(LocalPlayer p) {
        ResourceLocation id = clip;
        end();
        if (id != null) {
            AnimPlayer.stop(p, id);
        }
        // whatever the local clip: with animations off or a failed local start the trackers would still play all 12 ticks
        PacketDistributor.sendToServer(DodgeYieldRequest.INSTANCE);
    }

    /** PROVISIONAL(backstep-v2-window): the local player clicked an attack while a backstep is driven or watched (the gate is open): the blow stops the clip. A roll never yields. */
    public static void yieldToBlow(LocalPlayer p) {
        if (BackstepYield.blowYields(active || watching, k, yieldFrom)) {
            yieldNow(p);
        }
    }

    /** The clip tick where the recovery begins: the clip's {@code castlelib:roll_recovery} (or the backstep's {@code castlelib:dodge_feet_down}) marker, else the table's. */
    private static double recoveryTick(RollTravel.Table t, ResourceLocation id) {
        AnimClipDef def = AnimClips.get(id);
        if (def != null) {
            for (AnimClipDef.Marker m : def.markers()) {
                if (RollGate.isGateMarker(m.id())) {
                    return m.t();
                }
            }
        }
        return t.recoveryTick();
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onInput(MovementInputUpdateEvent event) {
            if (!active && !watching) {
                return; // two boolean reads per tick while no roll runs
            }
            LocalPlayer p = Minecraft.getInstance().player;
            // a flinch (hitstun/stagger payload) ended the roll: the velocity is vanilla's now; sneak is not an end condition
            if (p == null || event.getEntity() != p || RollTravel.endsDrive(p, RollGate.clientFlinchSeq() != flinchSeq)) {
                end();
                return;
            }
            // PROVISIONAL(backstep-v2-window): the raw input of this tick (read before the drive zeroes it), as the yield rule's bits
            int input = BackstepYield.mask(event.getInput().forwardImpulse, event.getInput().leftImpulse, event.getInput().jumping);
            if (watching) {
                // the drive ended (wall, ledge) and the backstep's clip plays on: no travel, no zeroing; the same yield rule as the drive's. Without a local clip the watch
                // lasts the backstep's length (the tracked ticks), then ends.
                k++;
                if (clip != null ? !AnimPlayer.isPlaying(p, clip) : k > ticks) {
                    end();
                } else if (tracker.step(k, input)) {
                    yieldNow(p);
                }
                return;
            }
            RollTravel.Table t = table;
            k++;
            if (t == null || k > ticks) { // steps 1..ticks: the move into each clip tick
                end();
                return;
            }
            // PROVISIONAL(backstep-v2-window): from the feet-down marker (the quick jump's touch-down) the backstep yields to the player: BackstepYield decides (DECIDED(backstep-yield-fresh-input): a jump, or a key not held since the press; PROVISIONAL(backstep-yield-controller): how this reads with a controller stick is not tested) and then the drive ends
            // and the clip stops (the input is then vanilla's); with none the drive's small tail runs on. Until the marker the input is zeroed below, as the roll's.
            if (tracker.step(k, input)) {
                yieldNow(p);
                return;
            }
            // PROVISIONAL(roll-wall-stop): a wall met at or after the recovery marker changes nothing (the get-up plays on, no rewind)
            switch (RollTravel.verdict(k, p.onGround(), p.horizontalCollision && !p.minorHorizontalCollision,
                    clip != null ? recoveryTick(t, clip) : t.recoveryTick())) {
                case AIRBORNE -> {
                    // PROVISIONAL(roll-edge-momentum): the body keeps the velocity it had on leaving the ground (the friction of the last grounded tick
                    // took the step down to 0.546 of it); the table stops, vanilla's air physics take it
                    Vec3 v = p.getDeltaMovement();
                    p.setDeltaMovement(lastX, v.y, lastZ);
                    endKeepingWatch(); // the clip plays on: a backstep stays yieldable (the watch)
                    return;
                }
                case WALL -> {
                    // PROVISIONAL(roll-wall-stop): the push stops; the clip goes to its recovery, or plays on in place (the switch)
                    ResourceLocation id = clip;
                    endKeepingWatch(); // the clip plays on (from the marker, or in place): a backstep stays yieldable (the watch)
                    if (RollTravel.wallRecovery() && id != null) {
                        AnimPlayer.restartAt(p, id, recoveryTick(t, id));
                    }
                    return;
                }
                default -> {
                }
            }
            // the input is ignored for the roll's length: no walking acceleration, no jump
            event.getInput().leftImpulse = 0F;
            event.getInput().forwardImpulse = 0F;
            event.getInput().jumping = false;
            RollTravel.step(t, code, k, dirX, dirZ, DodgeData.client().pushScale(), armed, sideSign, STEP);
            lastX = STEP[0];
            lastZ = STEP[1];
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(STEP[0], v.y, STEP[1]);
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            end();
        }
    }

    /** Reads {@code assets/castlelib/rig/travel/dodge_roll.json} on every client resource reload; a bad file keeps the table it had. */
    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Reloader extends SimplePreparableReloadListener<RollTravel.Table> {
        @SubscribeEvent
        public static void onRegister(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener(new Reloader());
        }

        @Override
        protected RollTravel.Table prepare(ResourceManager manager, ProfilerFiller profiler) {
            var res = manager.getResource(TABLE_FILE);
            if (res.isEmpty()) {
                return null;
            }
            try (Reader r = res.get().openAsReader()) {
                return RollTravel.parse(JsonParser.parseReader(r));
            } catch (Exception e) {
                LOG.warn("[castlelib] dodge roll travel table {} skipped ({}); keeping the previous one", TABLE_FILE, e.toString());
                return null;
            }
        }

        @Override
        protected void apply(RollTravel.Table t, ResourceManager manager, ProfilerFiller profiler) {
            if (t != null) {
                table = t;
            }
        }
    }
}
