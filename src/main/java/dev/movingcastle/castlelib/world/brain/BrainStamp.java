package dev.movingcastle.castlelib.world.brain;

import dev.movingcastle.castlelib.CastleLib;
import java.util.function.Supplier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * The member stamp (far-fauna council, point 2; card F1 answered, option 1: saved animals stay in the world and the brain's
 * record is a living copy matched to them by this stamp). The attachment type {@code castlelib:herd_stamp} is DECLARED ONLY:
 * phase 1 never sets it, never saves it (no {@code .serialize}) and never reads it. A later phase will save and read it.
 */
public final class BrainStamp {
    /** Which herd (id from {@link WorldBrainSaved}), which slot in its layout, which epoch of the record. */
    public record Stamp(long herdId, int slot, int epoch) {
    }

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, CastleLib.MODID);

    public static final Supplier<AttachmentType<Stamp>> HERD_STAMP = ATTACHMENTS.register("herd_stamp",
            () -> AttachmentType.builder(() -> new Stamp(0L, 0, 0)).build());

    private BrainStamp() {
    }

    static void init(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }
}
