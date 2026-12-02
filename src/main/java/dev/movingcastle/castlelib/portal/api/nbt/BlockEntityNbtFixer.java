package dev.movingcastle.castlelib.portal.api.nbt;

import net.minecraft.nbt.CompoundTag;

@FunctionalInterface
public interface BlockEntityNbtFixer {
    void fix(CompoundTag tag, NbtFixContext context);
}
