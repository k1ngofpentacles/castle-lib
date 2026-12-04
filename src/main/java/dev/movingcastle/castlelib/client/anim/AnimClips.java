package dev.movingcastle.castlelib.client.anim;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.client.rig.RigJointsReloader;
import dev.movingcastle.castlelib.client.rig.RigPoses;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigPoseDef;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Animation batch 0 part B: the clip registry. Clip files ({@code assets/<ns>/rig/clips/<path>.json}, id
 * {@code <ns>:<path>}) come from a reload listener registered after the joint table and the pose files; code clips from
 * {@link #register}. Every pose id also resolves as a one-key clip ({@link AnimClipDef#fromPose}), built on first use and
 * cached until the next reload; a clip file wins over a pose of the same id (one INFO). A playing clip keeps the
 * definition it started with. Client thread (the caches are not shared with other threads).
 *
 * <p>Unfrozen before Castle Lib animation 1.0: names may change.
 */
public final class AnimClips {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final Map<ResourceLocation, AnimClipDef> CODE = new ConcurrentHashMap<>();
    private static volatile Map<ResourceLocation, AnimClipDef> data = Map.of();
    private static final Map<ResourceLocation, AnimClipDef> FROM_POSE = new HashMap<>();
    private static final Map<ResourceLocation, Boolean> NO_POSE = new HashMap<>();
    private static final IdentityHashMap<AnimClipDef, ResolvedClip> RESOLVED = new IdentityHashMap<>();

    private AnimClips() {
    }

    /** Registers a code clip. Throws IllegalStateException when a code clip with this id exists. Data may replace it. */
    public static void register(ResourceLocation id, AnimClipDef def) {
        if (CODE.putIfAbsent(id, def) != null) throw new IllegalStateException("anim clip " + id + " is already registered");
    }

    /** Every clip id (data, code and pose files), sorted by text: a snapshot for commands. */
    public static java.util.List<ResourceLocation> ids() {
        java.util.Set<ResourceLocation> all = new java.util.HashSet<>(data.keySet());
        all.addAll(CODE.keySet());
        all.addAll(RigPoses.ids());
        java.util.List<ResourceLocation> out = new java.util.ArrayList<>(all);
        out.sort(java.util.Comparator.comparing(ResourceLocation::toString));
        return out;
    }

    /** The clip for an id (data, then code, then the pose file of that id as a one-key clip), or null. */
    public static AnimClipDef get(ResourceLocation id) {
        AnimClipDef d = data.get(id);
        if (d != null) return d;
        d = CODE.get(id);
        if (d != null) return d;
        d = FROM_POSE.get(id);
        if (d != null) return d;
        if (NO_POSE.containsKey(id)) return null;
        RigPoseDef pose = RigPoses.get(id);
        if (pose == null) {
            NO_POSE.put(id, Boolean.TRUE);
            return null;
        }
        try {
            d = AnimClipDef.fromPose(pose, RigJointsReloader.current());
            FROM_POSE.put(id, d);
        } catch (RuntimeException e) {
            LOGGER.warn("[castlelib] anim clip {}: the pose file cannot be a clip ({})", id, e.getMessage());
            NO_POSE.put(id, Boolean.TRUE);
        }
        return d;
    }

    /** The clip resolved against the current joint table (cached; the cache is dropped on every reload). */
    public static ResolvedClip resolved(AnimClipDef def) {
        RigJoints joints = RigJointsReloader.current();
        ResolvedClip r = RESOLVED.get(def);
        if (r == null || r.joints != joints) {
            r = ResolvedClip.resolve(def, joints);
            RESOLVED.put(def, r);
        }
        return r;
    }

    /** Reload listener for {@code assets/*}{@code /rig/clips/**.json}; registered after {@code RigJointsReloader} and {@code RigPoses.Reloader}. */
    public static final class Reloader extends SimplePreparableReloadListener<Map<ResourceLocation, AnimClipDef>> {
        private static final FileToIdConverter FILES = FileToIdConverter.json("rig/clips");

        @Override
        protected Map<ResourceLocation, AnimClipDef> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<ResourceLocation, AnimClipDef> out = new HashMap<>();
            RigJoints joints = RigJointsReloader.current();
            for (Map.Entry<ResourceLocation, Resource> en : FILES.listMatchingResources(manager).entrySet()) {
                ResourceLocation id = FILES.fileToId(en.getKey());
                String source = en.getKey() + " (" + en.getValue().sourcePackId() + ")";
                try (Reader reader = en.getValue().openAsReader()) {
                    AnimClipDef def = AnimClipDef.parse(JsonParser.parseReader(reader), joints, source);
                    if (def != null) out.put(id, def);
                } catch (Exception ex) {
                    LOGGER.warn("[castlelib] anim clip {} skipped ({})", source, ex.toString());
                }
            }
            return out;
        }

        @Override
        protected void apply(Map<ResourceLocation, AnimClipDef> clips, ResourceManager manager, ProfilerFiller profiler) {
            for (ResourceLocation id : clips.keySet()) {
                if (RigPoses.get(id) != null) LOGGER.info("[castlelib] anim clip {}: the clip file wins over the pose file of the same id", id);
                else if (CODE.containsKey(id)) LOGGER.info("[castlelib] anim clip {}: data replaces the code clip", id);
            }
            data = Map.copyOf(clips);
            FROM_POSE.clear();
            NO_POSE.clear();
            RESOLVED.clear();
            LOGGER.info("[castlelib] anim clips: {} from data, {} from code", clips.size(), CODE.size());
        }
    }
}
