package dev.movingcastle.castlelib.client.anim;

import com.mojang.authlib.GameProfile;
import dev.movingcastle.castlelib.rig.math.RigTaper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.SubscribeEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Animation batch 0 part E: the crowd bench ({@code /castlelib anim crowd <n> [still|walk|walk_swing] [<seconds>]}, {@code crowd clear}).
 * Spawns n client-side {@link RemotePlayer}s as the render harness's dummy is made, in a grid in front of the local player, and times the
 * rig for a window (2 s warm-up, then the seconds asked) through {@link AnimBench}; one JSON line per run goes to
 * {@code <game dir>/logs/castlelib-anim-bench.jsonl} and the means to chat. The crowd stays until {@code clear} (or a second {@code crowd}).
 *
 * <p>Idle cost: nothing is registered until a crowd exists. The tick listener (walking and swinging) lives while the crowd does; the frame
 * listener only while a run is on. The members are client-only entities with negative ids (never sent anywhere), removed on clear, on
 * a new crowd and on leaving the world. Render/client thread only.
 */
public final class AnimCrowd {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("castlelib");
    static final String FILE = "castlelib-anim-bench.jsonl";

    private static final List<RemotePlayer> MEMBERS = new ArrayList<>();
    private static double[] centreX = new double[0], centreZ = new double[0];
    private static String mode = AnimBenchMath.WALK;
    private static int seconds = AnimBenchMath.DEFAULT_SECONDS;
    private static long tick;
    private static final Ticker TICKER = new Ticker();
    private static final Frames FRAMES = new Frames();
    private static boolean tickerOn, framesOn, leaveOn;
    private static final Leave LEAVE = new Leave();

    // run state: 0 none, 1 warm-up, 2 timed window
    private static int phase;
    private static long phaseStartNs;

    private AnimCrowd() {
    }

    public static int size() {
        return MEMBERS.size();
    }

    /** Replaces any crowd with {@code n} players and starts a run. Returns the number spawned (0 with no world). */
    public static int start(int n, String modeWord, int secs) {
        clear();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        ClientLevel level = mc.level;
        if (me == null || level == null) return 0;
        mode = modeWord;
        seconds = Math.max(1, Math.min(AnimBenchMath.MAX_SECONDS, secs));
        tick = 0;
        centreX = new double[n];
        centreZ = new double[n];
        double[] g = new double[2], w = new double[2];
        float yaw = me.getYRot();
        for (int i = 0; i < n; i++) {
            AnimBenchMath.grid(i, n, g);
            AnimBenchMath.world(me.getX(), me.getZ(), yaw, g[0], g[1], w);
            centreX[i] = w[0];
            centreZ[i] = w[1];
            RemotePlayer p = new RemotePlayer(level, new GameProfile(AnimBenchMath.uuid(i), "Crowd" + i));
            p.setId(AnimBenchMath.entityId(i));
            float face = yaw + 180F;
            p.moveTo(w[0], me.getY(), w[1], face, 0F);
            p.yHeadRot = face;
            p.yBodyRot = face;
            p.yBodyRotO = face;
            p.yHeadRotO = face;
            dress(p, i);
            level.addEntity(p);
            MEMBERS.add(p);
        }
        if (!AnimBenchMath.STILL.equals(mode)) {
            NeoForge.EVENT_BUS.register(TICKER);
            tickerOn = true;
        }
        NeoForge.EVENT_BUS.register(LEAVE);
        leaveOn = true;
        phase = 1;
        phaseStartNs = System.nanoTime();
        NeoForge.EVENT_BUS.register(FRAMES);
        framesOn = true;
        return n;
    }

    /** Removes the crowd and stops any run (nothing is written for an unfinished one). */
    public static void clear() {
        AnimBench.end();
        phase = 0;
        if (framesOn) {
            NeoForge.EVENT_BUS.unregister(FRAMES);
            framesOn = false;
        }
        if (tickerOn) {
            NeoForge.EVENT_BUS.unregister(TICKER);
            tickerOn = false;
        }
        if (leaveOn) {
            NeoForge.EVENT_BUS.unregister(LEAVE);
            leaveOn = false;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) for (RemotePlayer p : MEMBERS) level.removeEntity(p.getId(), Entity.RemovalReason.DISCARDED);
        MEMBERS.clear();
    }

    private static void dress(RemotePlayer p, int i) {
        p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(AnimBenchMath.sword(i) ? Items.IRON_SWORD : Items.IRON_PICKAXE));
        if (AnimBenchMath.armoured(i)) {
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        }
    }

    // ---- listeners ----

    /** Walking and swinging, one step a client tick; registered only for walking modes while a crowd exists. */
    public static final class Ticker {
        @SubscribeEvent
        public void onTick(ClientTickEvent.Post event) {
            if (MEMBERS.isEmpty()) return;
            tick++;
            double[] o = new double[3];
            boolean swing = AnimBenchMath.WALK_SWING.equals(mode);
            for (int i = 0; i < MEMBERS.size(); i++) {
                RemotePlayer p = MEMBERS.get(i);
                AnimBenchMath.walk(i, tick, centreX[i], centreZ[i], o);
                // the entity's own interpolation, as a network update (3 steps) feeds it: the game's limb swing follows the movement
                p.lerpTo(o[0], p.getY(), o[1], (float) o[2], 0F, 3);
                p.setYHeadRot((float) o[2]);
                if (swing && AnimBenchMath.swingNow(i, tick)) p.swing(InteractionHand.MAIN_HAND);
            }
        }
    }

    /** The run's clock: warm-up, window, end. Registered only while a run is on. */
    public static final class Frames {
        @SubscribeEvent
        public void onFrame(RenderFrameEvent.Pre event) {
            long now = System.nanoTime();
            double elapsed = (now - phaseStartNs) / 1.0e9;
            if (phase == 1 && elapsed >= AnimBenchMath.WARMUP_SECONDS) {
                phase = 2;
                phaseStartNs = now;
                AnimBench.begin();
                return;
            }
            if (phase != 2) return;
            AnimBench.frame(now);
            if (elapsed >= seconds) finish();
        }
    }

    private static void finish() {
        AnimBench.end();
        phase = 0;
        if (framesOn) {
            NeoForge.EVENT_BUS.unregister(FRAMES);
            framesOn = false;
        }
        AnimBenchMath.Result r = AnimBench.result();
        String line = AnimBenchMath.jsonLine(meta(), r);
        Minecraft mc = Minecraft.getInstance();
        Path file = mc.gameDirectory.toPath().resolve("logs").resolve(FILE);
        String where;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            where = "written to logs/" + FILE;
        } catch (IOException e) {
            where = "NOT written (" + e.getMessage() + ")";
            LOGGER.warn("Animation bench: cannot write {}: {}", file, e.toString());
        }
        LOGGER.info("Animation bench: {}", line);
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                    "crowd %d %s: %d frames, rig %.3f ms (p95 %.3f), mesh %.3f ms, %.1f rebuilds, frame %.2f ms (p95 %.2f), %.1f posed%s; %s",
                    MEMBERS.size(), mode, r.frames(), r.rigMean(), r.rigP95(), r.meshMean(), r.rebuildsMean(), r.frameMean(), r.frameP95(),
                    r.postedMean(), AnimBench.capped() ? " (capped at " + AnimBench.CAP + " frames)" : "", where)));
        }
    }

    private static AnimBenchMath.Meta meta() {
        Minecraft mc = Minecraft.getInstance();
        return new AnimBenchMath.Meta(OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(), version("castlelib"), version("sodium"),
                version("iris"), shaderPack(), mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.options.framerateLimit().get(),
                MEMBERS.size(), mode, RigTaper.TAPER_SLIGHT_OVERRIDE[0]);
    }

    private static String version(String modId) {
        return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getVersion().toString()).orElse(null);
    }

    /** Iris API by reflection: the pack's name when Iris says it, else whether a pack is in use; null when Iris is not loaded. */
    private static Object shaderPack() {
        if (!ModList.get().isLoaded("iris")) return null;
        try {
            Object api = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
            boolean on = (Boolean) api.getClass().getMethod("isShaderPackInUse").invoke(api);
            if (!on) return Boolean.FALSE;
            try {
                Object name = Class.forName("net.irisshaders.iris.Iris").getMethod("getCurrentPackName").invoke(null);
                if (name instanceof String s && !s.isBlank()) return s;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // the API gives no name: report that one is in use
            }
            return Boolean.TRUE;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Leaving the world drops the crowd (the level goes with it) and any run. */
    public static final class Leave {
        @SubscribeEvent
        public void onLeave(ClientPlayerNetworkEvent.LoggingOut event) {
            AnimBench.end();
            phase = 0;
            if (framesOn) {
                NeoForge.EVENT_BUS.unregister(FRAMES);
                framesOn = false;
            }
            if (tickerOn) {
                NeoForge.EVENT_BUS.unregister(TICKER);
                tickerOn = false;
            }
            MEMBERS.clear();
            if (leaveOn) {
                NeoForge.EVENT_BUS.unregister(LEAVE);
                leaveOn = false;
            }
        }
    }
}
