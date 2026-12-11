package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.anim.AnimSignalPayloads;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.strike.StrikeSpec;
import dev.movingcastle.castlelib.combat.strike.StrikeTable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/**
 * lq-344 S2, client: the held item's strike spec (W, D, steer limit, smash wind-up) from the table the server sends at login
 * and after {@code /reload} ({@code castlelib:strike_table}). The hold is not synced ({@link StrikeSpec#NO_HOLD}). It answers
 * what {@code Movesets.strike} answers on the server, for the attacker's own game at the click. Client thread only.
 */
public final class ClientStrikes {
    private static volatile StrikeSpec[] byRawId = new StrikeSpec[0];

    private ClientStrikes() {
    }

    /** The spec of the stack's item, or null (an empty stack, or an item no moveset covers). Does not allocate. */
    public static StrikeSpec specOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        StrikeSpec[] t = byRawId;
        int id = BuiltInRegistries.ITEM.getId(stack.getItem());
        return id >= 0 && id < t.length ? t[id] : null;
    }

    private static volatile Moveset.Postures[] posturesByRawId = new Moveset.Postures[0];

    /**
     * The posture block of the stack's item (combat slice 1b: the table the server sent), or null for a weapon with none and for an
     * empty stack. Does not allocate.
     */
    public static Moveset.Postures posturesOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        Moveset.Postures[] t = posturesByRawId;
        int id = BuiltInRegistries.ITEM.getId(stack.getItem());
        return id >= 0 && id < t.length ? t[id] : null;
    }

    /** Replaces the table (the payload handler). */
    static void set(AnimSignalPayloads.StrikePayload p) {
        byRawId = build(p);
        posturesByRawId = buildPostures(p);
        on = p.on();
    }

    /** The posture lookup array for a payload: index = item raw id, null where the weapon has none (pure, tests). */
    public static Moveset.Postures[] buildPostures(AnimSignalPayloads.StrikePayload p) {
        StrikeTable.Rows t = p.table();
        int max = -1;
        for (int id : t.items()) max = Math.max(max, id);
        Moveset.Postures[] out = new Moveset.Postures[max + 1];
        for (int i = 0; i < t.items().length; i++) {
            out[t.items()[i]] = t.rows().get(t.rowIndex()[i]).postures();
        }
        return out;
    }

    private static volatile boolean on;

    /** lq-344 S3b: the server's {@code combat.strikeWindup} is not off (synced with the table). False until a table arrives. */
    public static boolean on() {
        return on;
    }

    /** Logout: back to off, no table. */
    static void clear() {
        on = false;
        byRawId = new StrikeSpec[0];
        posturesByRawId = new Moveset.Postures[0];
    }

    /** The lookup array for a payload: index = item raw id, null where the item has no moveset (pure, tests). */
    public static StrikeSpec[] build(AnimSignalPayloads.StrikePayload p) {
        StrikeTable.Rows t = p.table();
        int max = -1;
        for (int id : t.items()) max = Math.max(max, id);
        StrikeSpec[] out = new StrikeSpec[max + 1];
        for (int i = 0; i < t.items().length; i++) {
            StrikeTable.Rows.Row r = t.rows().get(t.rowIndex()[i]);
            out[t.items()[i]] = new StrikeSpec(r.windup(), r.delivery(), StrikeSpec.NO_HOLD, r.trackDeg(), r.smashWindup(), false, r.smashTier(), r.critWindup());
        }
        return out;
    }

    /** Items with a spec (tests). */
    public static int count() {
        int n = 0;
        for (StrikeSpec s : byRawId) if (s != null) n++;
        return n;
    }
}
