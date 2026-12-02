// Moved unchanged (package only) from Gadomancy port (LGPL-3.0-or-later, original Gadomancy by Makeo and the Gadomancy team).
package dev.movingcastle.castlelib.shared.claw;

import com.leclowndu93150.thaumaturge.api.casters.IInteractWithCaster;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What an Infusion Claw can click: the block directly under it. This is the format another mod uses to teach the claw a new target
 * (the original's {@code ClickBehavior}); register an instance with {@link ClawTargets#register(ClawTarget)} at common setup, on both
 * sides. The first registered target whose {@link #matches} is true wins; Gadomancy registers the host's infusion matrix before any other.
 *
 * <p>Only {@link #matches}, {@link #costsVis} and {@link #isWorking} must be implemented. A target that is a machine the wand can
 * already operate (it implements the host's {@code IInteractWithCaster} on its block or block entity) needs nothing else: the default
 * {@link #click} right-clicks it with the claw's wand in a fake player's hand, from above.
 */
public interface ClawTarget {
    /** True when this target handles the block at {@code pos} (the block under the claw). */
    boolean matches(Level level, BlockPos pos, BlockState state, @Nullable BlockEntity blockEntity);

    /** True when a click costs the wand vis: the claw then refuses to start (and to click) unless its wand holds enough. */
    boolean costsVis();

    /** True while the target is busy with the job a click started (an infusion matrix: crafting). */
    boolean isWorking(Level level, BlockPos pos);

    /** The comparator signal the claw gives: default 15 while working, else 0. */
    default int comparatorOutput(Level level, BlockPos pos) {
        return this.isWorking(level, pos) ? 15 : 0;
    }

    /**
     * The penalty for using a wand to start the job, called after a click that took the target from idle to working. {@code amount}
     * is the original formula's value for the claw's wand (about 3 to 30; a wooden-rod iron-cap wand gives 14). Default: nothing.
     */
    default void addInstability(ServerLevel level, BlockPos pos, int amount) {
    }

    /**
     * The click itself. {@code fake} holds {@code wand} in its main hand and knows the claw owner's research. Default: the host's
     * wand dispatch, {@code IInteractWithCaster.onCasterRightClick} on the block, else on its block entity, side UP.
     *
     * @return whether something took the click
     */
    default boolean click(ServerLevel level, BlockPos pos, ItemStack wand, Player fake) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof IInteractWithCaster target
                && target.onCasterRightClick(level, wand, fake, pos, Direction.UP, InteractionHand.MAIN_HAND)) {
            return true;
        }
        return level.getBlockEntity(pos) instanceof IInteractWithCaster target
                && target.onCasterRightClick(level, wand, fake, pos, Direction.UP, InteractionHand.MAIN_HAND);
    }
}
