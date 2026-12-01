package dev.movingcastle.castlelib.mixin.fixes;

import com.leclowndu93150.thaumaturge.content.world.space.LevelSpaces;
import com.leclowndu93150.thaumaturge.content.world.space.SpaceFrame;
import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import dev.movingcastle.castlelib.fixes.Frames;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A hungry node on an airship no longer picks a block of its own ship (Thaumaturge 1.1.1 lets it eat the hull). */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.aura.node.NodeHunger", remap = false)
public abstract class NodeHungerOwnShipMixin {
    @Inject(method = "findTarget", at = @At("RETURN"), cancellable = true, require = 0)
    private static void castlelib$spareOwnShip(Level level, BlockPos pos, com.leclowndu93150.thaumaturge.api.nodes.NodeModifier modifier,
            net.minecraft.util.RandomSource random, CallbackInfoReturnable<BlockPos> cir) {
        if (!CastleLibFixes.on(CastleLibFixes.Fix.HUNGRY_NODE_SPARES_ITS_SHIP)) return;
        BlockPos struck = cir.getReturnValue();
        if (struck == null) return;
        SpaceFrame home = LevelSpaces.frameOf(level, pos);
        if (home.isWorld()) return;
        SpaceFrame hit = LevelSpaces.frameOf(level, struck);
        if (!hit.isWorld() && Frames.sameFrame(home, hit)) cir.setReturnValue(null);
    }
}
