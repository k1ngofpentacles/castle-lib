package dev.movingcastle.castlelib.client.anim;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.anim.AnimSignalDef;
import dev.movingcastle.castlelib.anim.BindingTable;
import dev.movingcastle.castlelib.anim.TellBindingCheck;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Animation batch 0 part C, client: the bindings ({@code assets/<ns>/rig/bindings/**.json}, rows of "when this, play that";
 * the matching rules are {@link BindingTable}). The rows are parsed at each resource reload and compiled against the
 * signal index table whenever either changes, so {@link #resolve} is a short array walk. Batch 0 ships no binding file.
 * Client thread only.
 */
public final class AnimBindings {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static volatile List<BindingTable.Row> rows = List.of();
    private static volatile List<ResourceLocation> ids = List.of();
    private static volatile BindingTable table = BindingTable.EMPTY;
    private static volatile Set<ResourceLocation> tellIds = Set.of();
    private static final TellBindingCheck TELL_CHECK = new TellBindingCheck();

    private AnimBindings() {
    }

    /** The table of the server's signals (index order): recompiles the rows against it. */
    static void setSignals(List<AnimSignalDef> defs) {
        List<ResourceLocation> l = new ArrayList<>(defs.size());
        for (AnimSignalDef d : defs) l.add(d.id());
        ids = List.copyOf(l);
        Set<ResourceLocation> tells = new HashSet<>();
        for (AnimSignalDef d : defs) if (d.tell()) tells.add(d.id());
        tellIds = Set.copyOf(tells);
        table = BindingTable.compile(rows, ids);
        TELL_CHECK.reset(); // a new table: each row may warn once more
        warnTells();
    }

    /** Item 4: one WARN per row (once per table) that binds a tell signal to a clip not on the tell layer. A warning, never a refusal. */
    private static void warnTells() {
        if (ids.isEmpty() || rows.isEmpty()) return; // the table or the rows are not here yet; the other one's arrival checks again
        for (String w : TELL_CHECK.newFindings(rows, tellIds::contains, AnimBindings::layerOf)) LOGGER.warn("[castlelib] {}", w);
    }

    /** What /castlelib anim lint lists: the same findings, for every row now. */
    public static List<String> tellFindings() {
        return TellBindingCheck.findings(rows, tellIds::contains, AnimBindings::layerOf);
    }

    private static AnimClipDef.Layer layerOf(ResourceLocation clip) {
        AnimClipDef def = AnimClips.get(clip);
        return def == null ? null : def.layer();
    }

    static void setRows(List<BindingTable.Row> parsed) {
        rows = List.copyOf(parsed);
        table = BindingTable.compile(rows, ids);
        warnTells();
    }

    public static BindingTable table() {
        return table;
    }

    /**
     * The row that binds signal {@code signalIndex} with argument {@code arg} on {@code entity} now, or null. The entity's pose
     * and held item's moveset kind are read here; no allocation.
     */
    public static BindingTable.Row resolve(int signalIndex, int arg, LivingEntity entity, boolean firstPerson) {
        return table.resolve(signalIndex, arg, poseOf(entity), firstPerson ? BindingTable.VIEW_FIRST : BindingTable.VIEW_THIRD,
                MovesetKinds.kindOf(entity.getMainHandItem()));
    }

    /** riding, swimming, crouching, airborne, else standing. */
    public static int poseOf(LivingEntity e) {
        if (e.isPassenger()) return BindingTable.POSE_RIDING;
        if (e.isSwimming()) return BindingTable.POSE_SWIMMING;
        if (e.isCrouching()) return BindingTable.POSE_CROUCHING;
        if (!e.onGround() && !e.isInWater()) return BindingTable.POSE_AIRBORNE;
        return BindingTable.POSE_STANDING;
    }

    /** Reload listener for {@code assets/*}{@code /rig/bindings/**.json}; registered after the clips. */
    public static final class Reloader extends SimplePreparableReloadListener<List<BindingTable.Row>> {
        private static final FileToIdConverter FILES = FileToIdConverter.json("rig/bindings");

        @Override
        protected List<BindingTable.Row> prepare(ResourceManager manager, ProfilerFiller profiler) {
            List<BindingTable.Row> out = new ArrayList<>();
            int order = 0;
            // resource stacks list the lowest pack first, so a later entry is a later pack and wins a tie
            for (Map.Entry<ResourceLocation, List<Resource>> en : FILES.listMatchingResourceStacks(manager).entrySet()) {
                for (Resource res : en.getValue()) {
                    String source = en.getKey() + " (" + res.sourcePackId() + ")";
                    try (Reader reader = res.openAsReader()) {
                        List<BindingTable.Row> file = BindingTable.parseFile(JsonParser.parseReader(reader), source, order,
                                msg -> LOGGER.warn("[castlelib] binding {}", msg));
                        out.addAll(file);
                        order += 1 + file.size() + 1000;
                    } catch (Exception ex) {
                        LOGGER.warn("[castlelib] binding file {} skipped ({})", source, ex.toString());
                    }
                }
            }
            return out;
        }

        @Override
        protected void apply(List<BindingTable.Row> parsed, ResourceManager manager, ProfilerFiller profiler) {
            setRows(parsed);
            LOGGER.info("[castlelib] anim bindings: {} rows ({} state rows kept for batch 1)", parsed.size(), table.stateRows());
        }
    }
}
