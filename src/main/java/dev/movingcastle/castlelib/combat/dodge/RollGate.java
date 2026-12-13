package dev.movingcastle.castlelib.combat.dodge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The roll's one gate (combat executive decisions 2026-12-11; each PROVISIONAL until filmed): "rolling until tick T" per player. T = the server's own accept
 * tick S + the playing roll clip's recovery marker ({@code castlelib:roll_recovery}, read from the clip file, fractional: rounded UP to the next whole
 * tick; a clip with no marker, the backward roll, counts its whole length). The server keeps it per player ({@link #begin}) and sends it to the owner with
 * the accept ({@link DodgeSync.AcceptPayload}); the owner's client predicts the same number at the press and takes the server's on the accept. Every
 * path below ASKS {@link #isRolling}; none keeps a copy.
 *
 * <p>PROVISIONAL(roll-no-cut-before-feet-down): a dodge while rolling is refused ({@link Dodge#handle}, {@code DodgeClient}) as a press inside the cooldown
 * is: no cooldown, window or effort spent, no buffer. From T on a new roll may start (PROVISIONAL(roll-next-at-feet-down), USER 2026-12-11: a roll with a
 * recovery marker has no cooldown at all, T alone decides; {@link #hasMarker}). T is fixed at the accept: nothing here shortens it (the wall rule's jump to the
 * get-up moves the picture, not T).
 *
 * <p>PROVISIONAL(roll-hands-busy): while rolling, attack, block, item use (eat, drink, bow, cast: the use-item path), and everything that goes through the
 * pick (breaking, placing, using blocks and entities) are refused, on both sides, with no buffer and nothing spent. The click paths are drained by
 * {@code RollHandsClient} (the keys, so the vanilla arm swing is not started either); the events here are the server's refusal and the second line on the
 * client. Hotbar switching, jump and sprint stay as they are. From T on everything is accepted as normal.
 *
 * <p>Nothing ticks: the server's map holds expiry ticks and is read lazily; a client with no roll reads one long.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class RollGate {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/dodge");
    private static final String CLIP_DIR = "/assets/castlelib/rig/clips/combat/dodge/";
    /** The clip names by direction code ({@code AnimSignalMath}: 0 front, 1 back, 2 left, 3 right) the shipped binding resolves the dodge signal to. */
    // PROVISIONAL(dodge-roll-armed-v1.1): the armed rolls (roll_{front,left,right}_armed_{sword,mace}) have the same length and the same castlelib:roll_recovery marker as
    // the bare roll of their direction (gen_dodge_roll.py raises if they differ; CastleLibCombatRollArmedTests pins it), so the gate, the cooldown rule and the drive read the bare clip of the direction for both.
    // The backward dodge is the backstep clip, the quick jump, DECIDED(backstep-quick-jump-basis) (NOT roll_back, and not named roll_*: RollHeadSwitch would carry the head); its feet-down marker is its own id
    private static final String[] CLIP = {"roll_front", "backstep", "roll_left", "roll_right"};
    private static final String MARKER = "castlelib:roll_recovery";
    /** PROVISIONAL(backstep-v2-window): the backstep's feet-down marker (the quick jump's touch-down, 6.6667): it ends the gate like {@link #MARKER}, and from it movement or a blow ends the drive and stops the clip ({@code RollDrive}). */
    public static final String FEET_DOWN = "castlelib:dodge_feet_down";

    /** The clip file name (no folder, no extension) the gate, the cooldown rule and the drive read for direction code {@code dirCode}: {@code roll_front}, {@code backstep}, ... (tests). */
    public static String clipName(int dirCode) {
        return CLIP[dirCode & 3];
    }

    /** Whether {@code id} ends the roll's gate: the recovery marker of a roll or the feet-down marker of the backstep. */
    public static boolean isGateMarker(String id) {
        return MARKER.equals(id) || FEET_DOWN.equals(id);
    }

    /** Server: player UUID -> the first game tick the player is no longer rolling. */
    private static final Map<UUID, Long> UNTIL = new HashMap<>();
    /** Client: the local player's entity id and the first tick it is no longer rolling. */
    private static volatile int clientId = -1;
    private static volatile long clientUntil = Long.MIN_VALUE;
    private static volatile int clientFlinchSeq;
    private static final Map<Integer, Integer> TICKS = new ConcurrentHashMap<>();
    private static final Map<Integer, Boolean> MARKED = new ConcurrentHashMap<>();

    private RollGate() {
    }

    /**
     * The whole ticks from the accept to the end of the roll for direction code {@code dirCode} (0..3): the clip's {@code castlelib:roll_recovery} marker
     * rounded up, else the clip's length rounded up. Read once from the shipped clip file and cached; 0 when the file is unreadable (no gate).
     */
    public static int recoveryTicks(int dirCode) {
        return TICKS.computeIfAbsent(dirCode & 3, RollGate::read);
    }

    private static int read(int code) {
        String path = CLIP_DIR + CLIP[code] + ".json";
        try (InputStream in = RollGate.class.getResourceAsStream(path)) {
            if (in == null) {
                LOG.warn("[castlelib] roll gate: {} not found, no roll gate for that direction", path);
                return 0;
            }
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            return ticksOf(o);
        } catch (Exception e) {
            LOG.warn("[castlelib] roll gate: {} unreadable ({}), no roll gate for that direction", path, e.toString());
            return 0;
        }
    }

    /** The marker (else the length) of a parsed clip file, rounded up to a whole tick. Pure; tests call it. */
    public static int ticksOf(JsonObject clip) {
        double t = clip.has("length") ? clip.get("length").getAsDouble() : 0.0;
        if (clip.has("markers") && clip.get("markers").isJsonArray()) {
            JsonArray ms = clip.getAsJsonArray("markers");
            for (JsonElement m : ms) {
                JsonObject mo = m.getAsJsonObject();
                if (mo.has("id") && isGateMarker(mo.get("id").getAsString())) {
                    t = mo.get("t").getAsDouble();
                    break;
                }
            }
        }
        return (int) Math.ceil(t - 1.0E-9);
    }

    /** Whether a parsed clip file carries the {@code castlelib:roll_recovery} marker. Pure; tests call it. */
    public static boolean hasMarkerIn(JsonObject clip) {
        if (clip.has("markers") && clip.get("markers").isJsonArray()) {
            for (JsonElement m : clip.getAsJsonArray("markers")) {
                JsonObject mo = m.getAsJsonObject();
                if (mo.has("id") && isGateMarker(mo.get("id").getAsString())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * PROVISIONAL(roll-next-at-feet-down) (USER card 2026-12-11 "When the feet are down"): whether the roll of direction {@code dirCode} carries the recovery
     * marker. Such a roll has no cooldown: the next dodge is accepted when the rolling gate opens (T). A clip without the marker (roll_back until it is
     * rebuilt) falls back to {@code dodge.json}'s {@code cooldown}. Read once from the shipped clip and cached; false when the file is unreadable.
     */
    public static boolean hasMarker(int dirCode) {
        return MARKED.computeIfAbsent(dirCode & 3, c -> {
            try (InputStream in = RollGate.class.getResourceAsStream(CLIP_DIR + CLIP[c] + ".json")) {
                return in != null && hasMarkerIn(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (Exception e) {
                return false;
            }
        });
    }

    private static final Map<Integer, Boolean> YIELDS = new ConcurrentHashMap<>();

    /** Whether a parsed clip file carries {@link #FEET_DOWN}. Pure; tests call it. */
    public static boolean yieldsIn(JsonObject clip) {
        if (clip.has("markers") && clip.get("markers").isJsonArray()) {
            for (JsonElement m : clip.getAsJsonArray("markers")) {
                JsonObject mo = m.getAsJsonObject();
                if (mo.has("id") && FEET_DOWN.equals(mo.get("id").getAsString())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * PROVISIONAL(backstep-v2-window): whether the dodge of direction {@code dirCode} YIELDS after its feet-down marker: from the marker's whole tick ({@link #recoveryTicks}) movement
     * input or a blow ends the drive and stops the clip ({@code RollDrive}). True for a clip that carries {@link #FEET_DOWN} (the backstep), false for the rolls.
     * Read once from the shipped clip and cached.
     */
    public static boolean yields(int dirCode) {
        return YIELDS.computeIfAbsent(dirCode & 3, c -> {
            try (InputStream in = RollGate.class.getResourceAsStream(CLIP_DIR + CLIP[c] + ".json")) {
                return in != null && yieldsIn(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (Exception e) {
                return false;
            }
        });
    }

    // ---- server ----

    /** Server: {@code entity} accepted a dodge of direction {@code dirCode} at game tick {@code now}; returns the tick the roll ends (sent to the owner). */
    public static long begin(LivingEntity entity, long now, int dirCode) {
        long until = now + recoveryTicks(dirCode);
        if (!entity.level().isClientSide) {
            UNTIL.put(entity.getUUID(), until);
            if (yields(dirCode)) {
                BACKSTEP.put(entity.getUUID(), now); // PROVISIONAL(backstep-v2-window): this player's backstep began at this tick (the yield request is checked against it)
            } else {
                BACKSTEP.remove(entity.getUUID());
            }
        }
        return until;
    }

    /** Server: player UUID -> the accept tick of the backstep that may still be yielded (removed by the yield, a later dodge, logout). */
    private static final Map<UUID, Long> BACKSTEP = new HashMap<>();
    /** PROVISIONAL(backstep-v2-window): the server takes a yield request this many ticks before the marker's tick (the owner's press precedes the accept by the latency, jitter is a tick). */
    public static final int YIELD_SLACK = 2;
    private static final Map<Integer, Integer> LENGTHS = new ConcurrentHashMap<>();

    /** The backstep clip's length in whole ticks (rounded up), read once from the shipped clip; 0 when unreadable. */
    public static int backstepTicks() {
        return LENGTHS.computeIfAbsent(1, c -> {
            try (InputStream in = RollGate.class.getResourceAsStream(CLIP_DIR + CLIP[c] + ".json")) {
                if (in == null) return 0;
                JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                return (int) Math.ceil(o.get("length").getAsDouble() - 1.0E-9);
            } catch (Exception e) {
                return 0;
            }
        });
    }

    /**
     * Server: whether {@code entity} may yield its backstep now: one began (a later dodge of another direction, a logout or an earlier yield clears it), the marker's whole tick
     * (less {@link #YIELD_SLACK}) has been reached and the clip has not ended. Consumes the entry when true: one yield per backstep. The caller then tells the trackers.
     */
    public static boolean takeYield(LivingEntity entity, long now) {
        if (entity.level().isClientSide || BACKSTEP.isEmpty()) {
            return false;
        }
        Long accepted = BACKSTEP.get(entity.getUUID());
        if (accepted == null) {
            return false;
        }
        long age = now - accepted;
        if (age >= backstepTicks()) {
            BACKSTEP.remove(entity.getUUID());
            return false;
        }
        if (age < recoveryTicks(1) - YIELD_SLACK) {
            return false;
        }
        BACKSTEP.remove(entity.getUUID());
        return true;
    }

    /** Tests: the accept tick of {@code entity}'s backstep that may still be yielded, or {@link Long#MIN_VALUE}. */
    public static long backstepAcceptedAt(LivingEntity entity) {
        Long t = BACKSTEP.get(entity.getUUID());
        return t == null ? Long.MIN_VALUE : t;
    }

    // ---- client ----

    /** Client: the local player rolls until {@code until} (the press's own estimate, then the server's number from the accept). */
    public static void setClient(LivingEntity player, long until) {
        clientId = player.getId();
        clientUntil = until;
    }

    /** Client: the roll was refused or the world was left. */
    public static void clearClient() {
        clientId = -1;
        clientUntil = Long.MIN_VALUE;
    }

    /**
     * PROVISIONAL(roll-ends-on-flinch), client: the server's hitstun or stagger payload for the local player arrived (the signal the client already gets).
     * The rolling gate ends with it and the counter moves, which {@code RollDrive} reads: the drive stops and leaves the velocity to vanilla.
     */
    public static void flinchClient() {
        clearClient();
        clientFlinchSeq++;
    }

    /** Client: how many flinches the local client has been told of (a drive that began at a smaller number is over). */
    public static int clientFlinchSeq() {
        return clientFlinchSeq;
    }

    /** Client: the tick the local player's roll ends, or {@link Long#MIN_VALUE} when none. */
    public static long clientUntil() {
        return clientUntil;
    }

    // ---- the one question ----

    /** Whether {@code entity} is rolling now. Server: the map; client: the local player only. A map or a long read; nothing else. */
    public static boolean isRolling(LivingEntity entity) {
        long now = entity.level().getGameTime();
        if (entity.level().isClientSide) {
            return entity.getId() == clientId && now < clientUntil;
        }
        if (UNTIL.isEmpty()) {
            return false;
        }
        Long until = UNTIL.get(entity.getUUID());
        if (until == null) {
            return false;
        }
        if (now >= until) {
            UNTIL.remove(entity.getUUID());
            return false;
        }
        return true;
    }

    /** The server's "rolling until" of {@code entity}, or {@link Long#MIN_VALUE} (tests). */
    public static long until(LivingEntity entity) {
        Long until = UNTIL.get(entity.getUUID());
        return until == null ? Long.MIN_VALUE : until;
    }

    /** Server: forget {@code entity}'s roll (logout, death; tests). */
    public static void forget(LivingEntity entity) {
        if (!UNTIL.isEmpty()) {
            UNTIL.remove(entity.getUUID());
        }
        if (!BACKSTEP.isEmpty()) {
            BACKSTEP.remove(entity.getUUID());
        }
    }

    public static void clearAll() {
        UNTIL.clear();
        BACKSTEP.clear();
    }

    // ---- the refusals (both sides: the client reads its own number) ----

    private static boolean rolls(Player player) {
        return isRolling(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (rolls(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player player && rolls(player)) {
            event.setCanceled(true); // eat, drink, bow, cast, shield: no use starts while rolling
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (rolls(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (rolls(event.getEntity())) {
            event.setUseBlock(TriState.FALSE);
            event.setUseItem(TriState.FALSE);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (rolls(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (rolls(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Starting or finishing to break a block is refused; an abort passes (letting go always works, and the server must be able to drop its state). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.ABORT && rolls(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (rolls(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof Player player && rolls(player)) {
            event.setCanceled(true);
        }
    }

    // ---- a flinch ends the roll ----

    /**
     * PROVISIONAL(roll-ends-on-flinch), server: a hit's hitstun (not a poised-through or braced hit: those post no event) or stagger took the tell layer from
     * the roll clip, so the roll is over. The rolling gate ends (the stun rules alone decide from then), a pending or open dodge window closes (no
     * invulnerability after the roll is gone), the cooldown stays spent. The owner's client follows from the hitstun/stagger payload it already gets
     * ({@link #flinchClient}). Only a player that is rolling is touched; nothing else runs.
     */
    public static void flinched(LivingEntity entity) {
        if (entity.level().isClientSide || UNTIL.isEmpty() || !isRolling(entity)) {
            return;
        }
        forget(entity);
        dev.movingcastle.castlelib.combat.window.CombatWindows.close(entity, dev.movingcastle.castlelib.combat.window.CombatWindows.DODGE);
    }

    @SubscribeEvent
    public static void onHitstun(dev.movingcastle.castlelib.combat.hitstun.HitstunEvent event) {
        flinched(event.getTarget());
    }

    @SubscribeEvent
    public static void onStagger(dev.movingcastle.castlelib.combat.poise.StaggerEvent event) {
        flinched(event.getTarget());
    }

    // ---- cleanup ----

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide) {
            forget(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        UNTIL.clear();
        BACKSTEP.clear();
    }
}
