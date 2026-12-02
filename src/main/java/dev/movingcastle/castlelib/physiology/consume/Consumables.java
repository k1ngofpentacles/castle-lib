package dev.movingcastle.castlelib.physiology.consume;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.BodyAlcohol;
import dev.movingcastle.castlelib.physiology.BodyBlood;
import dev.movingcastle.castlelib.physiology.BodyStimulant;
import dev.movingcastle.castlelib.physiology.Physiology;
import dev.movingcastle.castlelib.physiology.PhysiologyTuning;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidUtil;

/**
 * The consumables table (part 2c1; design §9, build note "Step 2c"): rows from {@code data/<ns>/castlelib/consumables/*.json},
 * each keyed by exactly one of {@code item} or {@code tag}, with an optional {@code fluid}: a fluid row matches only when the
 * item holds that fluid (Forestry's cans and capsules hold their drink as a fluid; {@code FluidContainerItem}). Read once at
 * reload into one item map (tag rows expanded at {@code TagsUpdatedEvent}; an item row beats a tag row), so an unlisted item
 * costs one identity-map miss. Lenient: a bad row or an absent item or fluid is one WARN and the row is skipped.
 * The drink hook is {@link LivingEntityUseItemEvent.Finish} (once per completed use; its item is the pre-use copy).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class Consumables {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_consumables");
    public static final String FOLDER = "castlelib/consumables";

    /** What one item resolves to: a plain row, and rows by contained fluid. */
    public record Entry(Consumable plain, Map<Fluid, Consumable> byFluid) {
        /** The row for this stack (a fluid row when the item holds a listed fluid, else the plain row), or null. */
        public Consumable resolve(ItemStack stack) {
            if (!byFluid.isEmpty()) {
                Optional<FluidStack> fluid = FluidUtil.getFluidContained(stack);
                if (fluid.isPresent()) {
                    Consumable c = byFluid.get(fluid.get().getFluid());
                    if (c != null) {
                        return c;
                    }
                }
            }
            return plain;
        }
    }

    /** What the last reload read: rows kept, item entries built, one line per skipped row. */
    public record Report(int rows, int items, List<String> warnings) {
    }

    private record Parsed(ResourceLocation item, TagKey<Item> tag, Fluid fluid, Consumable row) {
    }

    private static volatile Map<Item, Entry> byItem = Map.of();
    private static volatile List<Parsed> parsed = List.of();
    private static volatile Report report = new Report(0, 0, List.of());
    private static volatile List<ResourceLocation> skipped = List.of();
    /** Part 2c3: mob effects that make a drink a stimulant (§9.5; {@code stimulant_effects} rows), identity set. */
    private static volatile Set<MobEffect> stimulantEffects = Set.of();
    /** The set being filled by the reload in progress (reload thread only). */
    private static Set<MobEffect> readingEffects = Set.of();

    /*
     * Part 2c3, the drink scope: MobEffectEvent.Added fires inside finishUsingItem, before the Finish event of the same use.
     * An effect added to a player whose use is completing (using, 0 ticks left) a drink (UseAnim.DRINK) is noted here; the
     * Finish event of that use reads and clears it. Server thread only; one slot (completion is synchronous). Thrown brews
     * never use the item, so they never land here.
     */
    private static LivingEntity drinkFor;
    private static long drinkTick;
    /** Longest timed effect the completing drink applied, ticks. */
    private static int drinkAnyTicks;
    /** Longest stimulant-listed effect the completing drink applied, ticks. */
    private static int drinkStimTicks;

    /**
     * Part 2c2: items of this tag are cooked blood (a later black pudding): their blood rolls no infection (§9.4.1). The tag
     * ships empty ({@code tools/gen_consumables.py}).
     */
    public static final TagKey<Item> COOKED_BLOOD =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "cooked_blood"));

    private Consumables() {
    }

    /** The entry of an item (null when unlisted). */
    public static Entry forItem(Item item) {
        return byItem.get(item);
    }

    /** The row for a stack (fluid rows by the contained fluid), or null. */
    public static Consumable forStack(ItemStack stack) {
        Entry e = byItem.get(stack.getItem());
        return e == null ? null : e.resolve(stack);
    }

    public static Report lastReport() {
        return report;
    }

    /** The files the last reload skipped because their {@code neoforge:conditions} failed (part 2c2; no WARN for them). */
    public static List<ResourceLocation> skippedFiles() {
        return skipped;
    }

    // ---- the drink hook ----

    /**
     * A completed use: one map lookup; for a listed drink with ethanol, the body takes it ({@link BodyAlcohol#drink}). A
     * drink the body refuses (its peak would pass 0.25) is not consumed: the result is the pre-use copy of the stack. A row
     * with blood (part 2c2) feeds {@link BodyBlood#drink} (an item tagged {@link #COOKED_BLOOD} rolls no infection).
     */
    @SubscribeEvent
    public static void onItemFinish(LivingEntityUseItemEvent.Finish event) {
        LivingEntity who = event.getEntity();
        // part 2c3: the effects this use's completion applied (noted by onEffectAdded), read and cleared here
        int anyTicks = 0;
        int stimTicks = 0;
        if (drinkFor == who) {
            if (drinkTick == who.level().getGameTime()) {
                anyTicks = drinkAnyTicks;
                stimTicks = drinkStimTicks;
            }
            clearDrink();
        }
        Entry e = byItem.get(event.getItem().getItem());
        Consumable c = e == null ? null : e.resolve(event.getItem());
        if (c == null && stimTicks == 0) {
            return;
        }
        if (!(who instanceof ServerPlayer player) || !Physiology.applies(player)) {
            return;
        }
        if (c != null) {
            if (c.ethanolG() > 0 && !BodyAlcohol.drink(player, c.ethanolG())) {
                event.setResultStack(event.getItem().copy());
                return;
            }
            if (c.bloodMl() > 0) {
                BodyBlood.drink(player, c.bloodMl(), event.getItem().is(COOKED_BLOOD) ? 0.0 : c.infectionChance());
            }
        }
        drinkMagic(player, event.getItem(), c, anyTicks, stimTicks);
    }

    /**
     * Part 2c3 (§9.5, §9.5.1), after the alcohol and blood of a completed use: the stimulant mask (a {@code stimulant} row
     * masks for the longest timed effect the drink applied, or {@link PhysiologyTuning#STIMULANT_FALLBACK_TICKS} when it
     * applied none; a stimulant-listed effect masks for its own length), then the kind cost once (so a stimulant's own
     * witchcraft fatigue is masked with the rest), then Mana in a Bottle's jolt. The Purge Draught charges its own price
     * (only when it took effect) and is skipped here. Public for tests and other mods' drink paths.
     *
     * @param anyTicks the longest timed effect the drink applied, ticks (0 = none seen)
     * @param stimTicks the longest stimulant-listed effect it applied, ticks (0 = none)
     */
    public static void drinkMagic(ServerPlayer player, ItemStack drunk, Consumable c, int anyTicks, int stimTicks) {
        if (drunk.getItem() instanceof PurgeDraughtItem) {
            return;
        }
        int mask = stimTicks;
        if (c != null && c.stimulant() > 0) {
            mask = Math.max(mask, anyTicks > 0 ? anyTicks : PhysiologyTuning.STIMULANT_FALLBACK_TICKS);
        }
        if (mask > 0) {
            BodyStimulant.mask(player, mask);
        }
        if (c == null) {
            return;
        }
        MagicCosts.MagicCost cost = MagicCosts.forKind(c.magicKind());
        if (cost != null) {
            BodyStimulant.charge(player, cost.fatigue(), cost.reserve());
        }
        if (c.manaJolt()) {
            BodyStimulant.jolt(player, BodyStimulant.joltOutcome(manaSeed(drunk, player)));
        }
    }

    /**
     * The seed Botania's Mana in a Bottle drew this swig's effect from: {@code randomSeed} (a long in the custom data) of the
     * pre-use copy. A bottle never drunk from has none (Botania seeds it inside the use, then reseeds the stack for the next
     * swig), so the first swig of a fresh bottle draws from the player's random.
     */
    static long manaSeed(ItemStack drunk, ServerPlayer player) {
        CustomData data = drunk.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            var tag = data.getUnsafe();
            if (tag.contains("randomSeed") && tag.getLong("randomSeed") != -1L) {
                return tag.getLong("randomSeed");
            }
        }
        return player.getRandom().nextLong();
    }

    /** Whether the mob effect is listed as a stimulant (§9.5, {@code stimulant_effects} rows). */
    public static boolean isStimulantEffect(MobEffect effect) {
        return stimulantEffects.contains(effect);
    }

    /**
     * Part 2c3, the drink scope: an effect added while a player's drink completes (using it, 0 ticks left, a DRINK item)
     * is noted for that use's Finish event. Infinite effects count as no length.
     */
    @SubscribeEvent
    public static void onEffectAdded(MobEffectEvent.Added event) {
        LivingEntity who = event.getEntity();
        if (!(who instanceof ServerPlayer) || !who.isUsingItem() || who.getUseItemRemainingTicks() > 0
                || who.getUseItem().getUseAnimation() != UseAnim.DRINK) {
            return;
        }
        MobEffectInstance inst = event.getEffectInstance();
        long tick = who.level().getGameTime();
        if (drinkFor != who || drinkTick != tick) {
            clearDrink();
            drinkFor = who;
            drinkTick = tick;
        }
        int ticks = inst.isInfiniteDuration() ? 0 : Math.max(0, inst.getDuration());
        drinkAnyTicks = Math.max(drinkAnyTicks, ticks);
        if (stimulantEffects.contains(inst.getEffect().value())) {
            drinkStimTicks = Math.max(drinkStimTicks, ticks);
        }
    }

    private static void clearDrink() {
        drinkFor = null;
        drinkTick = 0;
        drinkAnyTicks = 0;
        drinkStimTicks = 0;
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Listener());
    }

    /** Tag rows are expanded once the server's tags are bound. */
    @SubscribeEvent
    public static void onTags(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            rebuild(true);
        }
    }

    // ---- reading ----

    static String defaultKind(String namespace) {
        return switch (namespace) {
            case "witchery" -> "witchcraft";
            case "botania" -> "mana";
            default -> null;
        };
    }

    private static void parseFile(JsonElement el, ResourceLocation file, List<Parsed> into, List<String> warnings) {
        if (el.isJsonArray()) {
            for (JsonElement e : el.getAsJsonArray()) {
                parseRow(e, file, into, warnings);
            }
        } else {
            parseRow(el, file, into, warnings);
        }
    }

    private static void warn(List<String> warnings, ResourceLocation file, String what) {
        String line = file + ": " + what;
        warnings.add(line);
        LOG.warn("consumables {}", line);
    }

    private static void parseRow(JsonElement el, ResourceLocation file, List<Parsed> into, List<String> warnings) {
        if (!el.isJsonObject()) {
            warn(warnings, file, "a row is not an object, skipped");
            return;
        }
        JsonObject o = el.getAsJsonObject();
        if (o.has("stimulant_effects")) {
            parseStimulantEffects(o, file, warnings);
            return;
        }
        int keys = (o.has("item") ? 1 : 0) + (o.has("tag") ? 1 : 0);
        if (keys != 1) {
            warn(warnings, file, "a row needs exactly one of item, tag (has " + keys + "), skipped");
            return;
        }
        String kind = o.has("item") ? "item" : "tag";
        ResourceLocation key = rl(o, kind);
        if (key == null) {
            warn(warnings, file, kind + " is not a resource location, skipped");
            return;
        }
        String name = kind + " " + key;
        Fluid fluid = null;
        if (o.has("fluid")) {
            ResourceLocation f = rl(o, "fluid");
            if (f == null || !BuiltInRegistries.FLUID.containsKey(f)) {
                warn(warnings, file, name + ": no such fluid " + (f == null ? o.get("fluid") : f) + " (mod absent?), skipped");
                return;
            }
            fluid = BuiltInRegistries.FLUID.get(f);
            name += " fluid " + f;
        }
        Consumable row;
        try {
            // part 2c2: "none" overrides the namespace default (Witchery's blood is a drink, not a brew)
            String magic = o.has("magic_kind") ? o.get("magic_kind").getAsString() : defaultKind(key.getNamespace());
            if ("none".equals(magic)) {
                magic = null;
            }
            row = new Consumable(name, nonNegative(o, "ethanol_g"), nonNegative(o, "blood_ml"),
                    chance(o, "infection_chance"), stimulant(o), magic,
                    o.has("food") ? o.get("food").getAsInt() : 0, nonNegative(o, "saturation"),
                    o.has("slow_onset") && o.get("slow_onset").getAsBoolean(),
                    o.has("mana_jolt") && o.get("mana_jolt").getAsBoolean());
        } catch (RuntimeException ex) {
            warn(warnings, file, name + ": bad value (" + ex.getMessage() + "), skipped");
            return;
        }
        if (kind.equals("item")) {
            if (!BuiltInRegistries.ITEM.containsKey(key)) {
                warn(warnings, file, name + ": no such item (mod absent?), skipped");
                return;
            }
            into.add(new Parsed(key, null, fluid, row));
        } else {
            into.add(new Parsed(null, TagKey.create(Registries.ITEM, key), fluid, row));
        }
    }

    /**
     * Part 2c3: a row {@code {"stimulant_effects": ["ns:effect", ...]}} lists mob effects that make a drink a stimulant
     * (§9.5); an absent effect is one WARN (an optional mod's effects go in a conditioned file).
     */
    private static void parseStimulantEffects(JsonObject o, ResourceLocation file, List<String> warnings) {
        if (o.has("item") || o.has("tag") || !o.get("stimulant_effects").isJsonArray()) {
            warn(warnings, file, "a stimulant_effects row is a list and has no item or tag, skipped");
            return;
        }
        for (JsonElement e : o.getAsJsonArray("stimulant_effects")) {
            ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;
            if (id == null || !BuiltInRegistries.MOB_EFFECT.containsKey(id)) {
                warn(warnings, file, "stimulant effect " + e + ": no such effect (mod absent?), skipped");
                continue;
            }
            readingEffects.add(BuiltInRegistries.MOB_EFFECT.get(id));
        }
    }

    private static ResourceLocation rl(JsonObject o, String field) {
        try {
            return ResourceLocation.tryParse(o.get(field).getAsString());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double nonNegative(JsonObject o, String field) {
        if (!o.has(field)) {
            return 0.0;
        }
        double v = o.get(field).getAsDouble();
        if (v < 0 || Double.isNaN(v)) {
            throw new IllegalArgumentException(field + " must not be negative");
        }
        return v;
    }

    /** Part 2c3: {@code stimulant} is {@code true}/{@code false} (read as 1/0) or a non-negative number (above 0 counts). */
    private static double stimulant(JsonObject o) {
        if (o.has("stimulant") && o.get("stimulant").isJsonPrimitive() && o.get("stimulant").getAsJsonPrimitive().isBoolean()) {
            return o.get("stimulant").getAsBoolean() ? 1.0 : 0.0;
        }
        return nonNegative(o, "stimulant");
    }

    private static double chance(JsonObject o, String field) {
        double v = nonNegative(o, field);
        if (v > 1) {
            throw new IllegalArgumentException(field + " must be in 0..1");
        }
        return v;
    }

    /** Builds the item map from the parsed rows: item rows first, then tag rows (when bound) for items still unlisted. */
    private static void rebuild(boolean tags) {
        List<Parsed> rows = parsed;
        Map<Item, Consumable> plain = new IdentityHashMap<>();
        Map<Item, Map<Fluid, Consumable>> fluids = new IdentityHashMap<>();
        List<String> warnings = new ArrayList<>(report.warnings());
        for (Parsed p : rows) {
            if (p.item() != null) {
                put(BuiltInRegistries.ITEM.get(p.item()), p, plain, fluids, warnings);
            }
        }
        if (tags) {
            for (Parsed p : rows) {
                if (p.tag() == null) {
                    continue;
                }
                for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(p.tag())) {
                    Item item = h.value();
                    boolean taken = p.fluid() == null ? plain.containsKey(item)
                            : fluids.getOrDefault(item, Map.of()).containsKey(p.fluid());
                    if (!taken) {
                        put(item, p, plain, fluids, null);
                    }
                }
            }
        }
        Map<Item, Entry> map = new IdentityHashMap<>();
        for (Item item : plain.keySet()) {
            map.put(item, new Entry(plain.get(item), Map.of()));
        }
        for (Map.Entry<Item, Map<Fluid, Consumable>> f : fluids.entrySet()) {
            Entry old = map.get(f.getKey());
            map.put(f.getKey(), new Entry(old == null ? null : old.plain(), Map.copyOf(f.getValue())));
        }
        byItem = map;
        report = new Report(report.rows(), map.size(), report.warnings());
    }

    private static void put(Item item, Parsed p, Map<Item, Consumable> plain, Map<Item, Map<Fluid, Consumable>> fluids,
                            List<String> warnings) {
        if (p.fluid() == null) {
            if (plain.put(item, p.row()) != null && warnings != null) {
                LOG.warn("consumables: {} is listed twice, the later row wins", p.row().key());
            }
        } else {
            fluids.computeIfAbsent(item, i -> new IdentityHashMap<>()).put(p.fluid(), p.row());
        }
    }

    private static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), FOLDER);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager rm, ProfilerFiller profiler) {
            List<Parsed> rows = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            List<ResourceLocation> skippedNow = new ArrayList<>();
            readingEffects = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            var ops = makeConditionalOps();
            map.keySet().stream().sorted().forEach(file -> {
                // part 2c2: a file conditioned on an absent mod loads no rows and warns nothing
                ConditionalRows.Result r = ConditionalRows.rows(map.get(file), ops);
                if (r.problem() != null) {
                    warn(warnings, file, r.problem());
                } else if (r.rows() == null) {
                    skippedNow.add(file);
                } else {
                    parseFile(r.rows(), file, rows, warnings);
                }
            });
            skipped = List.copyOf(skippedNow);
            parsed = List.copyOf(rows);
            stimulantEffects = java.util.Collections.unmodifiableSet(readingEffects);
            report = new Report(rows.size(), 0, List.copyOf(warnings));
            // item rows now; tag rows when the tags are bound (TagsUpdatedEvent, SERVER_DATA_LOAD)
            rebuild(false);
            LOG.debug("consumables: {} rows from {} files, {} skipped", rows.size(), map.size(), warnings.size());
        }
    }
}
