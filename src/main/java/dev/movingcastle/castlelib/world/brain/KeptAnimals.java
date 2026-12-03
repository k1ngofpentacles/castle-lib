package dev.movingcastle.castlelib.world.brain;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

/**
 * The kept-animal marks (phase 0 A4 section 6): an animal a player keeps is never cast in phase-1 events
 * {@code PROVISIONAL(wb-6)} (the hunt in phase 3 may revisit it). Kept = tamed, leashed, name-tagged, saddled, ridden, or
 * carrying a passenger. These fields are read, never cached: they change in play.
 */
public final class KeptAnimals {
    private KeptAnimals() {
    }

    public static boolean isKept(Mob mob) {
        return isTamed(mob) || mob.isLeashed() || mob.hasCustomName() || isSaddled(mob) || mob.isVehicle();
    }

    private static boolean isTamed(Mob mob) {
        if (mob instanceof TamableAnimal t) {
            return t.isTame();
        }
        return mob instanceof AbstractHorse h && h.isTamed();
    }

    private static boolean isSaddled(Mob mob) {
        return mob instanceof Saddleable s && s.isSaddled();
    }
}
