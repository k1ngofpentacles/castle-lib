package dev.movingcastle.castlelib.combat.strike;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The monsters that wind up (lq-344 S4; design castle-lib-strike-windup section 8, user card 5 "humanoids from the start"):
 * {@code data/<ns>/castlelib/mob_strikes/<entity>.json}, the file's path naming the entity type, with the optional fields
 * {@code windup_ticks} (1..31) and {@code windup_hold} (0 or more). Nothing changes for a type no file names. Without
 * {@code windup_ticks} the held weapon's W from its moveset is used; with no weapon (or none with a moveset)
 * {@link #UNARMED_WINDUP}. The hold is the weapon's, or 0 for a bare-handed monster (design 15.4: "an unarmed zombie has none",
 * so any stun interrupts it); a file's {@code windup_hold} overrides either.
 */
public final class MobStrikes {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/strike");

    public static final String DIRECTORY = "castlelib/mob_strikes";

    /**
     * The wind-up of a bare-handed monster, in ticks: the shortest weapon class's length (the reaction floor is 6, design 4).
     * PROVISIONAL(mob-windup-unarmed): assumed, no card.
     */
    public static final int UNARMED_WINDUP = 8;
    /**
     * The steer limit of a bare-handed monster, degrees: the sword's, the widest vanilla class (a bare hand has no class value).
     * PROVISIONAL(mob-windup-unarmed): assumed, no card.
     */
    public static final double UNARMED_TRACK_DEG = 90.0;

    /** A file's fields; {@code -1}: absent. */
    public record Entry(int windup, int hold) {
        public static final int ABSENT = -1;
    }

    /** What one monster's strike needs now: W, the delivery D (the commit point is {@code W - D}), the hold, the steer limit. */
    public record Spec(int windup, int delivery, int hold, double trackDeg) {
    }

    private static volatile Map<EntityType<?>, Entry> entries = Map.of();

    private MobStrikes() {
    }

    /** True when the type has a file (one map lookup; the gate of the mixin). */
    public static boolean listed(EntityType<?> type) {
        Map<EntityType<?>, Entry> m = entries;
        return !m.isEmpty() && m.containsKey(type);
    }

    public static Entry entry(EntityType<?> type) {
        return entries.get(type);
    }

    /** Number of listed types (tests). */
    public static int size() {
        return entries.size();
    }

    /** Replaces the listed types (the reload listener, tests). */
    public static void publish(Map<EntityType<?>, Entry> loaded) {
        entries = Map.copyOf(loaded);
    }

    /** The strike spec of {@code mob} now: its file (may be null: a caller of {@link CastleStrikes#windUp} for an unlisted mob) and its main hand. */
    public static Spec specFor(Mob mob, Entry file) {
        Optional<StrikeSpec> weapon = mob.getMainHandItem().isEmpty() ? Optional.empty()
                : dev.movingcastle.castlelib.combat.moveset.Movesets.strike(mob.getMainHandItem());
        return resolve(file, weapon);
    }

    /** Pure: the file's fields over the weapon's spec (or the unarmed values). */
    public static Spec resolve(Entry file, Optional<StrikeSpec> weapon) {
        int fileWindup = file == null ? Entry.ABSENT : file.windup();
        int fileHold = file == null ? Entry.ABSENT : file.hold();
        int w;
        int d;
        int hold;
        double track;
        if (weapon.isPresent()) {
            StrikeSpec s = weapon.get();
            w = fileWindup > 0 ? fileWindup : s.windup();
            d = s.delivery();
            hold = fileHold >= 0 ? fileHold : s.hold();
            track = s.trackDeg();
        } else {
            w = fileWindup > 0 ? fileWindup : UNARMED_WINDUP;
            d = 0;
            hold = fileHold >= 0 ? fileHold : 0;
            track = UNARMED_TRACK_DEG;
        }
        w = Math.max(1, Math.min(StrikeClicks.MAX_WINDUP, w));
        return new Spec(w, Math.max(0, Math.min(d, w)), Math.max(0, hold), track);
    }

    /** Parses one file; throws {@link IllegalArgumentException} with the reason when it is refused. */
    public static Entry parse(JsonElement json) {
        if (!json.isJsonObject()) {
            throw new IllegalArgumentException("not an object");
        }
        JsonObject o = json.getAsJsonObject();
        int windup = Entry.ABSENT;
        int hold = Entry.ABSENT;
        if (o.has("windup_ticks")) {
            windup = intField(o, "windup_ticks");
            if (windup < 1 || windup > StrikeClicks.MAX_WINDUP) {
                throw new IllegalArgumentException("windup_ticks " + windup + " is outside 1.." + StrikeClicks.MAX_WINDUP);
            }
        }
        if (o.has("windup_hold")) {
            hold = intField(o, "windup_hold");
            if (hold < 0) {
                throw new IllegalArgumentException("windup_hold " + hold + " is below 0");
            }
        }
        return new Entry(windup, hold);
    }

    private static int intField(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() || e.getAsDouble() != Math.rint(e.getAsDouble())) {
            throw new IllegalArgumentException(name + " is not an integer");
        }
        return e.getAsInt();
    }

    static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), DIRECTORY);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller profiler) {
            Map<EntityType<?>, Entry> loaded = new LinkedHashMap<>();
            int refused = 0;
            for (Map.Entry<ResourceLocation, JsonElement> f : files.entrySet()) {
                Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(f.getKey()).map(t -> (EntityType<?>) t);
                if (type.isEmpty()) {
                    LOG.warn("Castle Lib: mob strike file {} names no entity type; ignored", f.getKey());
                    refused++;
                    continue;
                }
                try {
                    loaded.put(type.get(), parse(f.getValue()));
                } catch (RuntimeException e) {
                    LOG.warn("Castle Lib: mob strike file {} ignored: {}", f.getKey(), e.getMessage());
                    refused++;
                }
            }
            publish(loaded);
            LOG.info("Castle Lib: {} mob strike types loaded ({} refused)", loaded.size(), refused);
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onAddListeners(AddReloadListenerEvent event) {
            event.addListener(new Listener());
        }
    }
}
