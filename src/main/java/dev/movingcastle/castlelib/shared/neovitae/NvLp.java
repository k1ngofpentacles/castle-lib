// Moved unchanged (package only) from Forbidden Magic: Reforged port (forbidden-magic-thaumaturge, MIT port code; original Forbidden Magic content WTFPL).
package dev.movingcastle.castlelib.shared.neovitae;

import com.breakinblocks.neovitae.api.NeoVitaeAPI;
import com.breakinblocks.neovitae.api.soul.AnimaTicket;
import com.breakinblocks.neovitae.api.soul.IAnima;
import com.breakinblocks.neovitae.common.datacomponent.Binding;
import com.breakinblocks.neovitae.common.datacomponent.NVDataComponents;
import com.breakinblocks.neovitae.common.event.ItemBindEvent;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Forbidden Magic's view of Neo Vitae's soul network ("Life Points" in Blood Magic 1.7.10, Essentia Vitae, EV, in Neo
 * Vitae; the scale is the same). Everything here is server-only: {@link IAnima} is null on the client. The network
 * itself is reached through Neo Vitae's public API ({@code NeoVitaeAPI}); the item owner is the {@code neovitae:binding}
 * data component, which Neo Vitae's own items use, so a bound Forbidden Magic item and a bound sigil name the same player.
 * <p>
 * Only loaded when Neo Vitae is installed.
 */
public final class NvLp {
    /** Forbidden Magic's {@code Config.bloodvis} default: LP for 0.01 vis. */
    public static final int LP_PER_CENTIVIS = 5;

    private NvLp() {
    }

    /** The owner's network, or null: no owner, client side, or the server isn't up. */
    @Nullable
    public static IAnima network(@Nullable UUID owner) {
        if (owner == null) {
            return null;
        }
        try {
            return NeoVitaeAPI.getInstance().getAnima(owner);
        } catch (IllegalStateException notReady) {
            return null;
        }
    }

    @Nullable
    public static Binding binding(ItemStack stack) {
        Binding binding = stack.get(NVDataComponents.BINDING.get());
        return binding == null || binding.isEmpty() ? null : binding;
    }

    @Nullable
    public static UUID owner(ItemStack stack) {
        Binding binding = binding(stack);
        return binding == null ? null : binding.uuid();
    }

    public static int current(@Nullable UUID owner) {
        IAnima network = network(owner);
        return network == null ? 0 : network.getCurrentEV();
    }

    /**
     * All or nothing, as Blood Magic's {@code syphonFromNetwork}: takes {@code amount} only when the network holds that
     * much. Returns whether it did.
     */
    public static boolean trySyphon(@Nullable UUID owner, int amount) {
        IAnima network = network(owner);
        if (network == null || amount <= 0 || network.getCurrentEV() < amount) {
            return false;
        }
        return network.syphon(AnimaTicket.create(amount)) > 0;
    }

    /** Sets the network's content exactly (Blood Magic's {@code setCurrentEssence}); false when there is no network. */
    public static boolean set(@Nullable UUID owner, int value) {
        IAnima network = network(owner);
        if (network == null) {
            return false;
        }
        network.set(AnimaTicket.create(Math.max(0, value)), Integer.MAX_VALUE);
        return true;
    }

    /**
     * Blood Magic's {@code checkAndSetItemOwner}: binds an unbound stack to {@code player}, as Neo Vitae does for its own
     * items (it posts {@link ItemBindEvent} first, and a cancelled bind leaves the stack unbound). Fake players never bind.
     */
    public static boolean bindIfFree(Player player, ItemStack stack) {
        if (binding(stack) != null) {
            return true;
        }
        if (player instanceof FakePlayer || player.level().isClientSide()) {
            return false;
        }
        if (NeoForge.EVENT_BUS.post(new ItemBindEvent(player, stack)).isCanceled()) {
            return false;
        }
        stack.set(NVDataComponents.BINDING.get(), new Binding(player.getUUID(), player.getName().getString()));
        return true;
    }
}
