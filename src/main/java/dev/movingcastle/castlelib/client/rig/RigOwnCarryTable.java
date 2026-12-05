package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.math.RigChain;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PROVISIONAL(own-view-carry-pose) (lq-406 G5a): the run-time resolver of the own-view carry poses ({@link RigOwnCarry.Table}), keyed as the
 * {@code holds} are (item, then {@code kind:wand}, then the first {@code tag:} entry in file order, then {@code default}; {@link RigHoldTable}).
 * A pose is solved once per entry and arm ({@link RigOwnCarry#solve}, about 30 ms), on the first frame it is wanted, then it is a held clip
 * ({@link RigOwnCarry#toClip}) with its channels resolved ({@link RigOwnCarry#rows}); a frame after that is one map get. Replaced on a reload
 * or a tag update. Client thread only.
 */
@EventBusSubscriber(modid = dev.movingcastle.castlelib.CastleLib.MODID, value = Dist.CLIENT)
public final class RigOwnCarryTable {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    /** One class's pose with its per-arm solutions (null until solved; {@code NONE} when the solve or the clip failed). */
    public static final class Carry {
        public final RigOwnCarry.Entry entry;
        private Solved right, left;

        Carry(RigOwnCarry.Entry entry) {
            this.entry = entry;
        }

        /** The solved pose for an arm (solves on first use); null when it could not be built. */
        public Solved forArm(boolean leftArm) {
            Solved s = leftArm ? left : right;
            if (s == null) {
                s = build(entry, leftArm);
                if (leftArm) left = s;
                else right = s;
            }
            return s == Solved.NONE ? null : s;
        }
    }

    /** A solved pose: the solution, its clip, and the channels resolved for the arm. */
    public record Solved(RigOwnCarry.Solution solution, AnimClipDef clip, RigOwnCarry.Row[] rows) {
        static final Solved NONE = new Solved(null, null, new RigOwnCarry.Row[0]);
    }

    private record Rule(Item item, TagKey<Item> tag, Carry carry) {
    }

    private static volatile Rule[] rules = new Rule[0];
    private static volatile Carry dflt, wand;
    private static volatile Map<Item, Carry> cache = new HashMap<>();
    private static volatile boolean any;

    private RigOwnCarryTable() {
    }

    /** Publishes a parsed table (resource reload). */
    public static void publish(RigOwnCarry.Table table) {
        List<Rule> list = new ArrayList<>();
        wand = table.entries().containsKey(RigOwnCarry.WAND) ? new Carry(table.entries().get(RigOwnCarry.WAND)) : null;
        dflt = table.dflt() == null ? null : new Carry(table.dflt());
        for (Map.Entry<String, RigOwnCarry.Entry> e : table.entries().entrySet()) {
            String key = e.getKey();
            boolean item = key.startsWith("item:");
            if (!item && !key.startsWith("tag:")) continue;
            ResourceLocation id = ResourceLocation.tryParse(key.substring(item ? 5 : 4));
            if (id == null) {
                LOGGER.warn("[castlelib] own view carry: [{}] skipped: not a resource id", key);
                continue;
            }
            if (item) {
                var found = BuiltInRegistries.ITEM.getOptional(id);
                if (found.isPresent()) list.add(new Rule(found.get(), null, new Carry(e.getValue())));
            } else {
                list.add(new Rule(null, TagKey.create(Registries.ITEM, id), new Carry(e.getValue())));
            }
        }
        rules = list.toArray(new Rule[0]);
        any = !list.isEmpty() || wand != null || dflt != null;
        cache = new HashMap<>();
        CarryGroundPoints.clear(); // lq-440g: the cached butt and grip points belong to the old solved poses
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        cache = new HashMap<>();
    }

    private static final Carry NONE = new Carry(null);

    /** The carry pose of a held stack, or null when its class has none (the item then keeps its {@code c_grip} carry). */
    public static Carry carryFor(ItemStack stack) {
        if (!any) return null;
        Item item = stack.getItem();
        Map<Item, Carry> c = cache;
        Carry h = c.get(item);
        if (h != null) return h == NONE ? null : h;
        Rule[] rs = rules;
        for (Rule r : rs) if (r.item != null && r.item == item) { h = r.carry; break; }
        if (h == null && wand != null && item instanceof com.leclowndu93150.thaumaturge.content.wands.ItemWand) h = wand;
        if (h == null) for (Rule r : rs) if (r.tag != null && stack.is(r.tag)) { h = r.carry; break; }
        if (h == null) h = dflt;
        c.put(item, h == null ? NONE : h);
        return h;
    }

    /** The designer's slim arm chain a carry is solved on (shared with the ground probe's points, lq-440g). */
    static RigChain slimChain(RigJoints joints, boolean left) {
        return left ? RigChains.chainFor(joints, "left_arm", -1, -2, -2, 2, 10, 2) : RigChains.chainFor(joints, "right_arm", -2, -2, -2, 1, 10, 2);
    }

    private static Solved build(RigOwnCarry.Entry e, boolean left) {
        try {
            RigJoints joints = RigJointsReloader.current();
            // lq-406 G5a3: the designer's body arm is the SLIM arm (3 px wide, middle line 0.5 px out: frames.md); a wide arm differs by half a pixel
            RigChain chain = slimChain(joints, left);
            int f = left ? -1 : 1;
            RigOwnCarry.Solution s = e.body() != null ? RigOwnCarry.fromBody(e, joints, chain, f, AnimBodyView.armsForwardBlocks())
                    : RigOwnCarry.solve(e, joints, chain, f, AnimBodyView.armsForwardBlocks());
            String side = left ? "left" : "right";
            AnimClipDef clip = RigOwnCarry.toClip(s, joints, side, "own_view_carry[" + e.key() + "]");
            if (clip == null) return Solved.NONE;
            LOGGER.info("[castlelib] own view carry: {} ({}) solved ({}), wrist residual {} px, reachable {}{}", e.key(), side, e.body() != null ? "designer joints" : "reach solver", String.format("%.2f", s.residualPx()),
                    s.reachable(), e.target().isEmpty() ? "" : " (" + e.target() + ")");
            return new Solved(s, clip, RigOwnCarry.rows(clip, joints, side));
        } catch (RuntimeException ex) {
            LOGGER.warn("[castlelib] own view carry: {} could not be solved ({}); the item keeps its c_grip carry", e.key(), ex.toString());
            return Solved.NONE;
        }
    }
}
