package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.anim.AnimSignalPayloads;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/**
 * Animation batch 0 part C, client: the held item's moveset kind ({@code sword}, {@code axe}, ...), from the table the server
 * sends at login and after {@code /reload} ({@code castlelib:moveset_kinds}). Movesets themselves are not synced; this is the
 * only part a binding row's {@code kind} needs. Client thread only.
 */
public final class MovesetKinds {
    private static volatile String[] byRawId = new String[0];

    private MovesetKinds() {
    }

    /** The kind of the stack's item, or null (an empty stack, or an item no moveset covers). Does not allocate. */
    public static String kindOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        String[] t = byRawId;
        int id = BuiltInRegistries.ITEM.getId(stack.getItem());
        return id >= 0 && id < t.length ? t[id] : null;
    }

    /** Replaces the table (the payload handler). */
    static void set(AnimSignalPayloads.KindsPayload p) {
        byRawId = build(p);
    }

    /** The lookup array for a payload: index = item raw id, null where the item has no moveset (pure, tests). */
    public static String[] build(AnimSignalPayloads.KindsPayload p) {
        int max = -1;
        for (int id : p.items()) max = Math.max(max, id);
        String[] t = new String[max + 1];
        for (int i = 0; i < p.items().length; i++) t[p.items()[i]] = p.kinds().get(p.kindIndex()[i]);
        return t;
    }

    /** Items with a kind (tests). */
    public static int count() {
        int n = 0;
        for (String s : byRawId) if (s != null) n++;
        return n;
    }
}
