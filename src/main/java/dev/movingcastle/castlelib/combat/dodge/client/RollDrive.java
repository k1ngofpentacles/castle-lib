package dev.movingcastle.castlelib.combat.dodge.client;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.client.anim.AnimClips;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.combat.dodge.Dodge;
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
        clip = null;
    }

    private static void end() {
        active = false;
        clip = null;
    }

    /** The clip tick where the recovery begins: the clip's {@code castlelib:roll_recovery} marker, else the table's. */
    private static double recoveryTick(RollTravel.Table t, ResourceLocation id) {
        AnimClipDef def = AnimClips.get(id);
        if (def != null) {
            for (AnimClipDef.Marker m : def.markers()) {
                if ("castlelib:roll_recovery".equals(m.id())) {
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
            if (!active) {
                return; // one boolean read per tick while no roll runs
            }
            LocalPlayer p = Minecraft.getInstance().player;
            // a flinch (hitstun/stagger payload) ended the roll: the velocity is vanilla's now; sneak is not an end condition
            if (p == null || event.getEntity() != p || RollTravel.endsDrive(p, RollGate.clientFlinchSeq() != flinchSeq)) {
                end();
                return;
            }
            RollTravel.Table t = table;
            k++;
            if (t == null || k > ticks) { // steps 1..ticks: the move into each clip tick
                end();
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
                    end();
                    return;
                }
                case WALL -> {
                    // PROVISIONAL(roll-wall-stop): the push stops; the clip goes to its recovery, or plays on in place (the switch)
                    ResourceLocation id = clip;
                    end();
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
            RollTravel.step(t, k, dirX, dirZ, DodgeData.client().pushScale(), armed, sideSign, STEP);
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
