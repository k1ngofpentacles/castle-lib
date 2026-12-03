package dev.movingcastle.castlelib.compat.stream;

import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The only Sable-naming class of the stream chop. Reached only when {@code isLoaded("sable")}. */
final class SableBodyLink {
    private SableBodyLink() {
    }

    /** True when {@code pos} is inside a Sable body (a felled tree or a ship): the chop stands aside. As RootGate asks (RootGate.java:30). */
    static boolean inBody(ServerLevel level, BlockPos pos) {
        return Sable.HELPER.getContaining(level, pos) != null;
    }
}
