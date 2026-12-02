package dev.movingcastle.castlelib.physiology.consume;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;

import net.neoforged.neoforge.common.conditions.ICondition;

/**
 * Per-file load conditions for the physiology tables ({@code consumables}, {@code magic_costs}, {@code restoratives}; part
 * 2c2). A file is either the plain form (one row object, or an array of rows) or an object carrying the standard NeoForge
 * {@code "neoforge:conditions"} beside its {@code "rows"}: {@code {"neoforge:conditions": [{"type": "neoforge:mod_loaded",
 * "modid": "forestry"}], "rows": [...]}}. A file whose conditions fail loads no rows and logs nothing (an absent optional mod
 * is not a fault). Plain {@code SimpleJsonResourceReloadListener}s do not test conditions themselves, so the readers call
 * this with their own {@code makeConditionalOps()}.
 */
public final class ConditionalRows {
    public static final String CONDITIONS = "neoforge:conditions";
    public static final String ROWS = "rows";

    private ConditionalRows() {
    }

    /** What a file holds once its conditions are tested. */
    public record Result(JsonElement rows, String problem) {
        /** The file's conditions failed: no rows, no warning. */
        static final Result SKIPPED = new Result(null, null);
    }

    /**
     * The rows of a file: the element itself in the plain form, the {@code rows} value of a conditioned object (an object
     * with conditions and no {@code rows} is one row), or {@link Result#SKIPPED} when the conditions fail. A condition that
     * cannot be read is a problem (the caller WARNs once and skips the file).
     */
    public static Result rows(JsonElement file, DynamicOps<JsonElement> ops) {
        if (!file.isJsonObject() || !file.getAsJsonObject().has(CONDITIONS)) {
            return new Result(file, null);
        }
        JsonObject o = file.getAsJsonObject();
        boolean ok;
        try {
            ok = ICondition.conditionsMatched(ops, o);
        } catch (RuntimeException e) {
            return new Result(null, "unreadable " + CONDITIONS + " (" + e.getMessage() + "), file skipped");
        }
        if (!ok) {
            return Result.SKIPPED;
        }
        if (o.has(ROWS)) {
            return new Result(o.get(ROWS), null);
        }
        JsonObject row = o.deepCopy();
        row.remove(CONDITIONS);
        return new Result(row, null);
    }
}
