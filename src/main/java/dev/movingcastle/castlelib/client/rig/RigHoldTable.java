package dev.movingcastle.castlelib.client.rig;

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
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PROVISIONAL(c80-hand-frame) (lq-406 G1b): the run-time resolver of the {@code holds} table ({@link RigHolds}), one place for both views and
 * for mobs (no player gate, USER decisions.md:818). Precedence as {@code RigHandFovEvents.gripFor}: an {@code item:} entry, else
 * {@code kind:wand} for a Thaumaturge wand, else the first {@code tag:} entry (file order) the stack is in, else {@code default}. Cached per
 * item (one map get a frame), replaced on a reload or a tag update. Client thread only.
 */
@EventBusSubscriber(modid = dev.movingcastle.castlelib.CastleLib.MODID, value = Dist.CLIENT)
public final class RigHoldTable {
    private record Rule(Item item, TagKey<Item> tag, RigHolds.Hold hold) {
    }

    private static volatile Rule[] rules = new Rule[0];
    private static volatile RigHolds.Hold dflt = RigHolds.IDENTITY, wand;
    private static volatile Map<Item, RigHolds.Hold> cache = new HashMap<>();

    private RigHoldTable() {
    }

    /** Publishes a parsed table (resource reload). */
    public static void publish(RigHolds.Table table) {
        List<Rule> list = new ArrayList<>();
        wand = table.entries().get(RigHolds.WAND);
        dflt = table.dflt();
        for (Map.Entry<String, RigHolds.Hold> e : table.entries().entrySet()) {
            String key = e.getKey();
            boolean item = key.startsWith("item:");
            if (!item && !key.startsWith("tag:")) continue;
            ResourceLocation id = ResourceLocation.tryParse(key.substring(item ? 5 : 4));
            if (id == null) {
                LoggerFactory.getLogger("castlelib").warn("[castlelib] rig holds: holds[{}] skipped: not a resource id", key);
                continue;
            }
            if (item) {
                var found = BuiltInRegistries.ITEM.getOptional(id);
                if (found.isPresent()) list.add(new Rule(found.get(), null, e.getValue()));
            } else {
                list.add(new Rule(null, TagKey.create(Registries.ITEM, id), e.getValue()));
            }
        }
        rules = list.toArray(new Rule[0]);
        cache = new HashMap<>();
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        cache = new HashMap<>();
    }

    /** The hold for a held stack (never null); the identity when the table gives none. */
    public static RigHolds.Hold holdFor(ItemStack stack) {
        Item item = stack.getItem();
        Map<Item, RigHolds.Hold> c = cache;
        RigHolds.Hold h = c.get(item);
        if (h != null) return h;
        Rule[] rs = rules;
        for (Rule r : rs) if (r.item != null && r.item == item) { h = r.hold; break; }
        if (h == null && wand != null && item instanceof com.leclowndu93150.thaumaturge.content.wands.ItemWand) h = wand;
        if (h == null) for (Rule r : rs) if (r.tag != null && stack.is(r.tag)) { h = r.hold; break; }
        if (h == null) h = dflt;
        c.put(item, h);
        return h;
    }
}
