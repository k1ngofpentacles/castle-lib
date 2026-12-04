package dev.movingcastle.castlelib.combat.poise;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.hitstun.HitstunRules;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mob poise maxima from data (docs/design/castle-lib-combat.md section 3a): reload listener {@code castlelib:poise} reads
 * {@code data/<ns>/castlelib/poise/*.json}, each {@code {"entity": "<id>" | "#<tag>", "max": n}} or a list of such.
 * An exact id wins over a tag; among tags the first match in load order wins (later files of the same id replace earlier
 * ones). Results are cached per entity type until the next reload or tag update (tags are bound after reload listeners,
 * so they are resolved at lookup, never at apply). Unnamed mobs get the size default.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class PoiseData {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_poise");

    /** Size default: bounding box volume x this, clamped (GUESS, card C-1). */
    public static final double SIZE_FACTOR = 20.0;
    public static final double SIZE_MIN = 10.0;
    public static final double SIZE_MAX = 200.0;

    private record TagEntry(TagKey<EntityType<?>> tag, double max) {
    }

    /**
     * What a staggered entity may not do, from a {@code "stagger"} block in any poise data file (shipped in
     * {@code castlelib:castlelib/poise/rules.json}; later files in id order override single keys). The default is the
     * built behaviour: melee blocked only. PROVISIONAL(C-4): the council's rule replaces the data, not the code.
     */
    public record StaggerRules(boolean blockMelee, boolean blockUse, boolean blockProjectileLaunch,
                               // council C-4 (docs/scouting/castle-research/council/st-result.md), one switch per rule
                               boolean closePerfectBlock, boolean dropDraw, boolean resetCharge,
                               boolean channelBurstEnabled, double channelBurst,
                               boolean fizzleEnabled, double fizzleChance, boolean cancelCharged,
                               boolean strayEnabled, double strayDegrees,
                               boolean throwSpreadEnabled, double throwSpreadDegrees,
                               boolean blockedItemsEnabled, boolean costlyItemsEnabled,
                               boolean blockNewDraw,
                               boolean eatDrinkEnabled, int eatDrinkExtraTicks,
                               // S-8 (USER 2026-12-01): a loaded crossbow fires while staggered, inaccurate
                               boolean staggeredRangedSpreadEnabled, double staggeredRangedSpread) {
        /** Share of the spell's vis cost paid to hold a channel at stagger start (GUESS, council). */
        public static final double CHANNEL_BURST = 0.15;
        /** PROVISIONAL(S-3): fizzle chance of an instant cast while staggered (user kept 25 %, 2026-12-01). */
        public static final double FIZZLE_CHANCE = 0.25;
        /** Beam stray at fire while staggered, degrees (GUESS, council). */
        public static final double STRAY_DEGREES = 12.0;
        /** Throwable spread while staggered, degrees (GUESS, council; S-1: ender pearls too). */
        public static final double THROW_SPREAD_DEGREES = 10.0;
        /** PROVISIONAL(S-4): extra use ticks for eating and drinking started while staggered. */
        public static final int EAT_DRINK_EXTRA_TICKS = 20;
        /** Crossbow shot spread while staggered, degrees (USER S-8: +10); a skill lowers it through CombatHooks. */
        public static final double STAGGERED_RANGED_SPREAD = 10.0;
        // The S-2 grace (no new stagger for 40 ticks) is gone: H-4 replaced it with the flinch-only immunity
        // (hitstun block, stagger_immunity; StaggerGrace).

        public static final StaggerRules DEFAULT = new StaggerRules(true, false, false,
                true, true, true, true, CHANNEL_BURST, true, FIZZLE_CHANCE, true, true, STRAY_DEGREES,
                true, THROW_SPREAD_DEGREES, true, true, true, true, EAT_DRINK_EXTRA_TICKS,
                true, STAGGERED_RANGED_SPREAD);

        StaggerRules merge(JsonObject o) {
            return new StaggerRules(flag(o, "block_melee", blockMelee), flag(o, "block_use", blockUse),
                    flag(o, "block_projectile_launch", blockProjectileLaunch),
                    flag(o, "close_perfect_block", closePerfectBlock), flag(o, "drop_draw", dropDraw),
                    flag(o, "reset_charge", resetCharge),
                    flag(o, "channel_burst_enabled", channelBurstEnabled), num(o, "channel_burst", channelBurst),
                    flag(o, "fizzle_enabled", fizzleEnabled), num(o, "fizzle_chance", fizzleChance),
                    flag(o, "cancel_charged", cancelCharged),
                    flag(o, "stray_enabled", strayEnabled), num(o, "stray_degrees", strayDegrees),
                    flag(o, "throw_spread_enabled", throwSpreadEnabled), num(o, "throw_spread_degrees", throwSpreadDegrees),
                    flag(o, "blocked_items_enabled", blockedItemsEnabled), flag(o, "costly_items_enabled", costlyItemsEnabled),
                    flag(o, "block_new_draw", blockNewDraw),
                    flag(o, "eat_drink_enabled", eatDrinkEnabled), (int) num(o, "eat_drink_extra_ticks", eatDrinkExtraTicks),
                    flag(o, "staggered_ranged_spread_enabled", staggeredRangedSpreadEnabled),
                    num(o, "staggered_ranged_spread", staggeredRangedSpread));
        }

        private static boolean flag(JsonObject o, String key, boolean fallback) {
            return o.has(key) ? o.get(key).getAsBoolean() : fallback;
        }

        private static double num(JsonObject o, String key, double fallback) {
            return o.has(key) ? o.get(key).getAsDouble() : fallback;
        }
    }

    /**
     * Optional per-entry {@code "stagger_resist": {"poise_mult": 2.0, "grace_mult": 2.5}} (card S-6, first option) and
     * {@code "stun_resist": 0.5} (hitstun council: multiplies the base hitstun). {@code graceMult} now scales the
     * post-stagger immunity (H-4), which replaced the grace.
     */
    public record StaggerResist(double poiseMult, double graceMult, double stunMult, boolean chain) {
        public static final StaggerResist NONE = new StaggerResist(1.0, 1.0, 1.0, false);

        /** The three-number form: a monster without {@code "chain": true} keeps the full stagger every time. */
        public StaggerResist(double poiseMult, double graceMult, double stunMult) {
            this(poiseMult, graceMult, stunMult, false);
        }
    }

    private record Resolved(double max, StaggerResist resist) {
    }

    private static volatile StaggerRules rules = StaggerRules.DEFAULT;
    private static volatile HitstunRules hitstun = HitstunRules.DEFAULT;
    private static volatile HitstunRules.ChainRules chainRules = HitstunRules.ChainRules.DEFAULT;
    private static volatile dev.movingcastle.castlelib.combat.hitstun.StunRules stunRules =
            dev.movingcastle.castlelib.combat.hitstun.StunRules.DEFAULT;
    private static volatile Map<ResourceLocation, Double> byId = Map.of();
    private static volatile List<TagEntry> byTag = List.of();
    private static volatile Map<ResourceLocation, StaggerResist> resistById = Map.of();
    private static volatile List<ResistTag> resistByTag = List.of();
    /** Server thread only. */
    private static final Map<EntityType<?>, Resolved> CACHE = new IdentityHashMap<>();

    private record ResistTag(TagKey<EntityType<?>> tag, StaggerResist resist) {
    }

    private PoiseData() {
    }

    /** The {@link CombatHooks#setPoiseMax} function: players {@link CombatHooks#PLAYER_POISE}, mobs by data or size. */
    public static double maxFor(LivingEntity e) {
        if (e instanceof Player) {
            return CombatHooks.PLAYER_POISE;
        }
        return maxFor(e.getType());
    }

    /** Data or size max, times the entry's {@code stagger_resist.poise_mult} (S-6). */
    public static double maxFor(EntityType<?> type) {
        return resolved(type).max();
    }

    /** The {@code stagger_resist} of an entity ({@link StaggerResist#NONE} for players and unnamed mobs). */
    public static StaggerResist resistFor(LivingEntity e) {
        return e instanceof Player ? StaggerResist.NONE : resolved(e.getType()).resist();
    }

    private static Resolved resolved(EntityType<?> type) {
        synchronized (CACHE) {
            Resolved cached = CACHE.get(type);
            if (cached != null) {
                return cached;
            }
            StaggerResist resist = resistLookup(type);
            Resolved v = new Resolved(resolve(type) * resist.poiseMult(), resist);
            CACHE.put(type, v);
            return v;
        }
    }

    /** An exact id wins over a tag; among tags the first in load order. */
    private static StaggerResist resistLookup(EntityType<?> type) {
        StaggerResist r = resistById.get(EntityType.getKey(type));
        if (r != null) {
            return r;
        }
        for (ResistTag t : resistByTag) {
            if (type.is(t.tag())) {
                return t.resist();
            }
        }
        return StaggerResist.NONE;
    }

    /** The stagger rules from data (the default until the first reload). */
    public static StaggerRules staggerRules() {
        return rules;
    }

    /** The stagger chain rules from data (the {@code chain_*} keys of the {@code stagger} block; default until a reload). */
    public static HitstunRules.ChainRules chainRules() {
        return chainRules;
    }

    /** The weapon-balance stun constants from data (the {@code stun} block; the default until the first reload). */
    public static dev.movingcastle.castlelib.combat.hitstun.StunRules stunRules() {
        return stunRules;
    }

    /** The hitstun rules from data (the {@code hitstun} block; the default until the first reload). */
    public static HitstunRules hitstunRules() {
        return hitstun;
    }

    /** True when a data file names this type (by id or tag). */
    public static boolean named(EntityType<?> type) {
        return lookup(type) != null;
    }

    private static Double lookup(EntityType<?> type) {
        Double v = byId.get(EntityType.getKey(type));
        if (v != null) {
            return v;
        }
        for (TagEntry t : byTag) {
            if (type.is(t.tag())) {
                return t.max();
            }
        }
        return null;
    }

    private static double resolve(EntityType<?> type) {
        Double v = lookup(type);
        return v != null ? v : sizeDefault(type);
    }

    /** Bounding box volume x {@link #SIZE_FACTOR}, clamped to {@link #SIZE_MIN}..{@link #SIZE_MAX} (GUESS). */
    public static double sizeDefault(EntityType<?> type) {
        EntityDimensions d = type.getDimensions();
        double volume = (double) d.width() * d.width() * d.height();
        return Math.max(SIZE_MIN, Math.min(SIZE_MAX, volume * SIZE_FACTOR));
    }

    private static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Listener());
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        clearCache();
    }

    /** What one reload collects. */
    static final class Collected {
        final Map<ResourceLocation, Double> ids = new HashMap<>();
        final List<TagEntry> tags = new ArrayList<>();
        final Map<ResourceLocation, StaggerResist> resistIds = new HashMap<>();
        final List<ResistTag> resistTags = new ArrayList<>();
        StaggerRules rules = StaggerRules.DEFAULT;
        HitstunRules hitstun = HitstunRules.DEFAULT;
        HitstunRules.ChainRules chain = HitstunRules.ChainRules.DEFAULT;
        dev.movingcastle.castlelib.combat.hitstun.StunRules stun = dev.movingcastle.castlelib.combat.hitstun.StunRules.DEFAULT;
    }

    /**
     * Parses one file's JSON; bad entries are skipped with one WARN each. An entry is {@code {"entity": id | "#tag"}} with
     * {@code "max"}, {@code "stagger_resist"} or both (an entry without {@code max} keeps the data or size max).
     */
    static void parse(JsonElement json, ResourceLocation source, Collected out) {
        if (json.isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray()) {
                parse(e, source, out);
            }
            return;
        }
        if (!json.isJsonObject()) {
            LOG.warn("poise {}: expected an object or a list, got {}", source, json);
            return;
        }
        JsonObject o = json.getAsJsonObject();
        if (o.has("stagger") || o.has("hitstun") || o.has("stun")) {
            if (o.has("stun")) {
                try {
                    out.stun = out.stun.merge(o.getAsJsonObject("stun"));
                } catch (RuntimeException ex) {
                    LOG.warn("poise {}: bad stun block {} ({})", source, o, ex.toString());
                }
            }
            if (o.has("stagger")) {
                try {
                    out.rules = out.rules.merge(o.getAsJsonObject("stagger"));
                    out.chain = out.chain.merge(o.getAsJsonObject("stagger"));
                } catch (RuntimeException ex) {
                    LOG.warn("poise {}: bad stagger block {} ({})", source, o, ex.toString());
                }
            }
            if (o.has("hitstun")) {
                try {
                    out.hitstun = out.hitstun.merge(o.getAsJsonObject("hitstun"));
                } catch (RuntimeException ex) {
                    LOG.warn("poise {}: bad hitstun block {} ({})", source, o, ex.toString());
                }
            }
            if (!o.has("entity")) {
                return;
            }
        }
        try {
            String entity = o.get("entity").getAsString();
            if (!o.has("max") && !o.has("stagger_resist") && !o.has("stun_resist")) {
                LOG.warn("poise {}: entry has neither max nor stagger_resist nor stun_resist: {}", source, o);
                return;
            }
            StaggerResist resist = null;
            if (o.has("stagger_resist") || o.has("stun_resist")) {
                JsonObject r = o.has("stagger_resist") ? o.getAsJsonObject("stagger_resist") : new JsonObject();
                double pm = r.has("poise_mult") ? r.get("poise_mult").getAsDouble() : 1.0;
                double gm = r.has("grace_mult") ? r.get("grace_mult").getAsDouble() : 1.0;
                double sm = o.has("stun_resist") ? o.get("stun_resist").getAsDouble() : 1.0;
                if (!(pm > 0.0) || !(gm >= 0.0) || !(sm >= 0.0)) {
                    LOG.warn("poise {}: needs poise_mult > 0, grace_mult >= 0, stun_resist >= 0 in {}", source, o);
                    return;
                }
                boolean chain = r.has("chain") && r.get("chain").getAsBoolean();
                resist = new StaggerResist(pm, gm, sm, chain);
            }
            Double max = null;
            if (o.has("max")) {
                max = o.get("max").getAsDouble();
                if (!(max > 0.0)) {
                    LOG.warn("poise {}: max must be positive in {}", source, o);
                    return;
                }
            }
            if (entity.startsWith("#")) {
                TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(entity.substring(1)));
                if (max != null) {
                    double m = max;
                    out.tags.removeIf(t -> t.tag().equals(tag));
                    out.tags.add(new TagEntry(tag, m));
                }
                if (resist != null) {
                    out.resistTags.removeIf(t -> t.tag().equals(tag));
                    out.resistTags.add(new ResistTag(tag, resist));
                }
            } else {
                ResourceLocation id = ResourceLocation.parse(entity);
                if (max != null) {
                    out.ids.put(id, max);
                }
                if (resist != null) {
                    out.resistIds.put(id, resist);
                }
            }
        } catch (RuntimeException ex) {
            LOG.warn("poise {}: bad entry {} ({})", source, o, ex.toString());
        }
    }

    private static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), "castlelib/poise");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager rm, ProfilerFiller profiler) {
            Collected c = new Collected();
            map.keySet().stream().sorted().forEach(file -> parse(map.get(file), file, c));
            byId = Map.copyOf(c.ids);
            byTag = List.copyOf(c.tags);
            resistById = Map.copyOf(c.resistIds);
            resistByTag = List.copyOf(c.resistTags);
            rules = c.rules;
            hitstun = c.hitstun;
            chainRules = c.chain;
            stunRules = c.stun;
            dev.movingcastle.castlelib.combat.hitstun.StunProfile.clear();
            clearCache();
            LOG.debug("poise data: {} ids, {} tags, {} resist entries from {} files", c.ids.size(), c.tags.size(),
                    c.resistIds.size() + c.resistTags.size(), map.size());
        }
    }
}
