package dev.movingcastle.castlelib.combat.strike;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.movingcastle.castlelib.combat.hitstun.HitstunRules;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import dev.movingcastle.castlelib.combat.poise.PoiseData;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every weapon's computed strike spec (lq-344 S2), built once per data load on first use and dropped when the movesets, the
 * tags or the rules change ({@link #clear}): one walk over the item registry, the class movesets (those with a
 * {@code reference} item) computed once each, the others (catch-all) once per item. Also the source of the synced table
 * ({@link Rows}) and of {@code /castlelib strike table}. Server side; the client reads the synced rows only.
 */
public final class StrikeTable {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/strike");

    /** A moveset computed as a class (it names a reference item). */
    public record ClassRow(Moveset moveset, StrikeRules.Computed computed) {
    }

    /** A catch-all item computed from its own attributes. */
    public record ItemRow(Item item, Moveset moveset, StrikeRules.Computed computed) {
    }

    /** The synced rows: distinct (W, D, tracking, smash) rows, and every item with a moveset to its row, in item id order. */
    public record Rows(List<Row> rows, int[] items, int[] rowIndex) {
        /**
         * @param postures the weapon's posture block (combat slice 1b: the attacker's client predicts the blow's ticks from it), or
         *                 null for a weapon with none
         */
        public record Row(int windup, int delivery, float trackDeg, int smashWindup, boolean smashTier, int critWindup,
                          Moveset.Postures postures) {
            public Row(int windup, int delivery, float trackDeg, int smashWindup, boolean smashTier, int critWindup) {
                this(windup, delivery, trackDeg, smashWindup, smashTier, critWindup, null);
            }
        }
    }

    private final List<ClassRow> classes;
    private final List<ItemRow> perItem;
    private final Map<Item, StrikeRules.Computed> byItem;
    private final Rows rows;

    private StrikeTable(List<ClassRow> classes, List<ItemRow> perItem, Map<Item, StrikeRules.Computed> byItem, Rows rows) {
        this.classes = classes;
        this.perItem = perItem;
        this.byItem = byItem;
        this.rows = rows;
    }

    private static volatile StrikeTable current;

    /** The table for the loaded data, built on first use. */
    public static StrikeTable current() {
        StrikeTable t = current;
        if (t == null) {
            t = build(Movesets.all().values(), StrikeRules.params(), PoiseData.hitstunRules(), true);
            current = t;
        }
        return t;
    }

    /** Drops the table (data or tags changed); the next use builds it again. */
    public static void clear() {
        current = null;
    }

    /** The spec of the stack's item, or empty (no moveset covers it). Server side. */
    public static Optional<StrikeSpec> of(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        StrikeRules.Computed c = current().byItem.get(stack.getItem());
        return c == null ? Optional.empty() : Optional.of(c.spec());
    }

    /** The full computation of the stack's item (tests, the command), or empty. */
    public static Optional<StrikeRules.Computed> computedOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(current().byItem.get(stack.getItem()));
    }

    /** The computation for an item of this table, or empty (no moveset covered it). */
    public Optional<StrikeRules.Computed> computed(Item item) {
        return Optional.ofNullable(byItem.get(item));
    }

    public List<ClassRow> classes() {
        return classes;
    }

    public List<ItemRow> perItem() {
        return perItem;
    }

    public Rows rows() {
        return rows;
    }

    /** Builds a table over {@code candidates} (public for tests: a chosen set, chosen constants). {@code log}: INFO and WARN lines. */
    public static StrikeTable build(Collection<Moveset> candidates, StrikeRules.Params p, HitstunRules hit, boolean log) {
        Map<ResourceLocation, StrikeRules.Computed> classComputed = new LinkedHashMap<>();
        Map<ResourceLocation, Moveset> classMovesets = new LinkedHashMap<>();
        Map<Item, StrikeRules.Computed> byItem = new IdentityHashMap<>();
        List<ItemRow> perItem = new ArrayList<>();
        List<int[]> order = new ArrayList<>(); // rawId, row index
        List<Rows.Row> rowList = new ArrayList<>();
        Map<Rows.Row, Integer> rowIndex = new LinkedHashMap<>();
        Set<String> warned = new HashSet<>();

        for (Moveset m : candidates) {
            if (m.strike().reference().isPresent()) {
                Item ref = BuiltInRegistries.ITEM.get(m.strike().reference().get());
                StrikeRules.Computed c = StrikeRules.compute(m, ref, p, hit);
                classComputed.put(m.id(), c);
                classMovesets.put(m.id(), m);
                lint(m, c, p, warned, log);
            }
        }
        if (!candidates.isEmpty()) {
            for (Item item : BuiltInRegistries.ITEM) {
                Optional<Moveset> found = Movesets.resolve(item, candidates);
                if (found.isEmpty()) {
                    continue;
                }
                Moveset m = found.get();
                StrikeRules.Computed c = classComputed.get(m.id());
                if (c == null) {
                    c = StrikeRules.compute(m, item, p, hit);
                    perItem.add(new ItemRow(item, m, c));
                    lint(m, c, p, warned, log);
                }
                byItem.put(item, c);
                StrikeSpec s = c.spec();
                Rows.Row row = new Rows.Row(s.windup(), s.delivery(), (float) s.trackDeg(), s.smashWindup(), s.smashTier(), s.critWindup(),
                        m.postures().orElse(null));
                Integer idx = rowIndex.get(row);
                if (idx == null) {
                    idx = rowList.size();
                    rowList.add(row);
                    rowIndex.put(row, idx);
                }
                order.add(new int[] {BuiltInRegistries.ITEM.getId(item), idx});
            }
        }
        int[] items = new int[order.size()];
        int[] idxs = new int[order.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = order.get(i)[0];
            idxs[i] = order.get(i)[1];
        }
        List<ClassRow> classes = new ArrayList<>();
        classComputed.forEach((id, c) -> classes.add(new ClassRow(classMovesets.get(id), c)));
        StrikeTable t = new StrikeTable(List.copyOf(classes), List.copyOf(perItem), byItem, new Rows(List.copyOf(rowList), items, idxs));
        if (log) {
            LOG.info("Castle Lib: strike lengths {}{}", summary(t), perItem.isEmpty() ? "" : "; " + perItem.size() + " items computed one by one");
        }
        return t;
    }

    private static void lint(Moveset m, StrikeRules.Computed c, StrikeRules.Params p, Set<String> warned, boolean log) {
        String w = StrikeRules.lint(m.id().toString(), c, p);
        if (w != null && warned.add(m.id().toString()) && log) {
            LOG.warn("Castle Lib: {}", w);
        }
    }

    /** One line: each class and its W (for the reload INFO line). */
    public static String summary(StrikeTable t) {
        StringBuilder sb = new StringBuilder();
        for (ClassRow r : t.classes) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(r.moveset.kind()).append(" W").append(r.computed.spec().windup());
        }
        return sb.toString();
    }
}
