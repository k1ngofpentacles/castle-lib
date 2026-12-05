package dev.movingcastle.castlelib.world.brain;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * lq-333 p2c: the world brain's tell sounds. Each is a variable-range sound event of Castle Lib, named in the event instances'
 * {@code calls} and mapped in {@code assets/castlelib/sounds.json} to a vanilla sound by reference (own pitch, no audio copied), so
 * the pack can retune them. A range of R blocks is play volume R / 16 (vanilla: server range 16 x volume when volume is over 1).
 */
public final class WorldBrainSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, CastleLib.MODID);

    /** The event names, without the namespace: the herd's alarm per species, then the gathering's two calls per species. */
    public static final String[] NAMES = {
            "world_brain.alarm.chicken", "world_brain.alarm.pig", "world_brain.alarm.horse", "world_brain.alarm.donkey",
            "world_brain.alarm.mule", "world_brain.alarm.cow", "world_brain.alarm.rabbit", "world_brain.alarm.llama",
            "world_brain.set_out.wolf", "world_brain.set_out.fox", "world_brain.at_kill.wolf", "world_brain.at_kill.fox"
    };

    private WorldBrainSounds() {
    }

    static void init(IEventBus modBus) {
        for (String name : NAMES) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, name);
            SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(id));
        }
        SOUNDS.register(modBus);
    }
}
