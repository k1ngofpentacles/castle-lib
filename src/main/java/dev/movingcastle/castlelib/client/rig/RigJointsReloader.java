package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.RigJoints;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.Optional;

/**
 * Reads {@code castlelib:rig/joints.json} (the top-most pack's copy) on every client resource reload, F3+T included:
 * parsed in {@code prepare} off the render thread, published in {@code apply}. A broken pack copy keeps the previous
 * table and logs one WARN. Until the first reload, {@link #current()} is the jar's own copy. Rig lq-47: the same path
 * reads {@code castlelib:rig/first_person.json} ({@link RigHandFov}) and publishes it to {@link RigHandFovEvents}.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigJointsReloader extends SimplePreparableReloadListener<RigJointsReloader.Prepared> {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    public static final ResourceLocation FILE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "rig/joints.json");
    public static final ResourceLocation FIRST_PERSON = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "rig/first_person.json");
    private static volatile RigJoints current;

    /** What {@code prepare} read; a null half keeps the previous value. */
    record Prepared(RigJoints joints, RigHandFov.Settings firstPerson, RigHolds.Table holds, RigOwnCarry.Table carry) {
    }

    /** lq-406 G5a, PROVISIONAL(own-view-carry-pose): the own-view carry poses, keyed like the holds. */
    public static final ResourceLocation OWN_VIEW_CARRY = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "rig/own_view_carry.json");

    /** One read of joints.json: the table and (lq-406 G1b) its holds; a null half keeps the previous value. */
    private record JointsRead(RigJoints joints, RigHolds.Table holds) {
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new RigJointsReloader());
        event.registerReloadListener(new RigPoses.Reloader()); // rig P4a: assets/*/rig/poses
        event.registerReloadListener(new dev.movingcastle.castlelib.client.anim.AnimClips.Reloader()); // animation batch 0: assets/*/rig/clips, after joints and poses
        event.registerReloadListener(new dev.movingcastle.castlelib.client.anim.AnimBindings.Reloader()); // animation batch 0 part C: assets/*/rig/bindings
        event.registerReloadListener(new dev.movingcastle.castlelib.client.anim.SliceDraw.Reloader()); // combat slice part 2: assets/*/rig/slice
        event.registerReloadListener(new dev.movingcastle.castlelib.client.anim.SliceLive.Reloader()); // the held poses' head keys: assets/castlelib/rig/slice_keys (PROVISIONAL(head-keys-v3))
    }

    /** The published table (never null). */
    public static RigJoints current() {
        RigJoints j = current;
        if (j == null) {
            j = RigJoints.loadBundled();
            current = j;
        }
        return j;
    }

    @Override
    protected Prepared prepare(ResourceManager manager, ProfilerFiller profiler) {
        JointsRead read = prepareJoints(manager);
        return new Prepared(read == null ? null : read.joints(), prepareFirstPerson(manager), read == null ? null : read.holds(),
                prepareCarry(manager, read == null ? current() : read.joints()));
    }

    private static RigOwnCarry.Table prepareCarry(ResourceManager manager, RigJoints joints) {
        Optional<Resource> res = manager.getResource(OWN_VIEW_CARRY);
        if (res.isEmpty()) return null; // no file: no carry poses (c_grip carries, as before G5a)
        String source = OWN_VIEW_CARRY + " (" + res.get().sourcePackId() + ")";
        try (Reader reader = res.get().openAsReader()) {
            return RigOwnCarry.parse(JsonParser.parseReader(reader), joints);
        } catch (Exception e) {
            LOGGER.warn("[castlelib] own view carry: {} skipped ({}); keeping the previous poses", source, e.toString());
            return null;
        }
    }

    private static JointsRead prepareJoints(ResourceManager manager) {
        Optional<Resource> res = manager.getResource(FILE);
        if (res.isEmpty()) {
            LOGGER.warn("[castlelib] rig joints: {} not found; keeping the previous table", FILE);
            return null;
        }
        String source = FILE + " (" + res.get().sourcePackId() + ")";
        try (Reader reader = res.get().openAsReader()) {
            com.google.gson.JsonElement json = JsonParser.parseReader(reader);
            RigJoints joints = RigJoints.parse(json, source);
            return new JointsRead(joints, RigHolds.parse(json.isJsonObject() ? json.getAsJsonObject().get("holds") : null));
        } catch (Exception e) {
            LOGGER.warn("[castlelib] rig joints: {} skipped ({}); keeping the previous table", source, e.toString());
            return null;
        }
    }

    private static RigHandFov.Settings prepareFirstPerson(ResourceManager manager) {
        Optional<Resource> res = manager.getResource(FIRST_PERSON);
        if (res.isEmpty()) {
            LOGGER.warn("[castlelib] rig first person: {} not found; keeping the previous values", FIRST_PERSON);
            return null;
        }
        String source = FIRST_PERSON + " (" + res.get().sourcePackId() + ")";
        try (Reader reader = res.get().openAsReader()) {
            return RigHandFov.parse(JsonParser.parseReader(reader), source);
        } catch (Exception e) {
            LOGGER.warn("[castlelib] rig first person: {} skipped ({}); keeping the previous values", source, e.toString());
            return null;
        }
    }

    @Override
    protected void apply(Prepared prepared, ResourceManager manager, ProfilerFiller profiler) {
        RigJoints joints = prepared.joints();
        if (joints != null) {
            current = joints;
            LOGGER.info("[castlelib] rig joints: {} joint(s), table version {}", joints.joints().size(), joints.version());
        }
        if (prepared.holds() != null) {
            RigHoldTable.publish(prepared.holds());
            for (String s : prepared.holds().skipped()) LOGGER.warn("[castlelib] rig holds: {}", s);
        }
        if (prepared.carry() != null) {
            RigOwnCarryTable.publish(prepared.carry());
            for (String s : prepared.carry().skipped()) LOGGER.warn("[castlelib] own view carry: {}", s);
        }
        RigHandFov.Settings fp = prepared.firstPerson();
        if (fp != null) {
            RigHandFovEvents.data(fp);
            for (String s : fp.skipped()) LOGGER.warn("[castlelib] rig first person: {}", s);
        }
    }
}
