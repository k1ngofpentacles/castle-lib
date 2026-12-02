package dev.movingcastle.castlelib.client.rig;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Bone chain part 3 (lq-73): pose the bones of a skeleton layer ({@link RigLayers#register(net.minecraft.client.model.geom.ModelLayerLocation,
 * ResourceLocation)}) each frame. Fired on the client game bus after the model's {@code setupAnim}, from the same hook as
 * {@link RigPoseEvent}, for a model whose root part is a baked skeleton root, and ONLY while {@link RigPose#firing()}
 * ({@link RigPose#listen(Class, java.util.function.Consumer)} for a permanent listener, or {@link RigPose#activate}).
 * A humanoid model never fires this event and a skeleton model never fires {@link RigPoseEvent}. Not cancellable.
 *
 * <p>{@link #set(String, int, float, float, float)} takes a bone path ({@code body/tail}) and a hinge index (root-out), in
 * degrees; each channel is clamped by the skeleton's range for that hinge ({@link RigBones#set}). A bone path is
 * resolved once per (root, path); later calls are one hash lookup. A path that is not a bone is ignored (one DEBUG).
 * Values persist until set again or {@link RigBones#clear}. The event object is reused: do not keep it past the listener.
 */
public class RigBonePoseEvent extends Event {
    private LivingEntity entity;
    private float partialTick;
    private ModelPart root;
    private RigLayers.Binding binding;

    RigBonePoseEvent() {
    }

    void reset(LivingEntity entity, float partialTick, ModelPart root, RigLayers.Binding binding) {
        this.entity = entity;
        this.partialTick = partialTick;
        this.root = root;
        this.binding = binding;
    }

    void release() {
        entity = null;
        root = null;
        binding = null;
    }

    public LivingEntity entity() {
        return entity;
    }

    public float partialTick() {
        return partialTick;
    }

    /** The baked root part of the model being posed. */
    public ModelPart root() {
        return root;
    }

    /** The skeleton id ({@code <ns>:<path>}) the layer was registered with. */
    public ResourceLocation skeletonId() {
        return binding.id();
    }

    /** Sets hinge {@code hinge} of the bone at {@code bonePath}: degrees, clamped by the skeleton. Returns this. */
    public RigBonePoseEvent set(String bonePath, int hinge, float bendX, float bendZ, float twist) {
        ModelPart part = RigLayers.bonePart(root, binding, bonePath);
        if (part != null) RigBones.set(part, hinge, bendX, bendZ, twist);
        return this;
    }

    /** As {@link #set(String, int, float, float, float)} for a part you already hold. */
    public RigBonePoseEvent set(ModelPart part, int hinge, float bendX, float bendZ, float twist) {
        RigBones.set(part, hinge, bendX, bendZ, twist);
        return this;
    }
}
