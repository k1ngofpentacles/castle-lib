package dev.movingcastle.castlelib.combat.stagger;

import javax.annotation.Nullable;

import com.leclowndu93150.thaumaturge.api.spell.Spell;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus (server side) when a staggered entity's cast fizzles (card S-3: the cast has no effect, the vis
 * is spent) or a {@code castlelib:stagger/costly_items} use fizzles (the item is spent). Informational. The client hears
 * of it through the {@code castlelib:fizzle} payload and {@link FizzleClientEvent}; the look (particles, sound) is drawn
 * there by a later look round, not here.
 */
public class FizzleEvent extends Event {
    private final LivingEntity caster;
    @Nullable
    private final Spell spell;
    private final ItemStack focus;
    private final InteractionHand hand;

    public FizzleEvent(LivingEntity caster, @Nullable Spell spell, ItemStack focus, InteractionHand hand) {
        this.caster = caster;
        this.spell = spell;
        this.focus = focus;
        this.hand = hand;
    }

    public LivingEntity getCaster() {
        return caster;
    }

    /** The spell that fizzled, or null for a costly item. */
    @Nullable
    public Spell getSpell() {
        return spell;
    }

    /** The focus of the cast, or the costly item stack. */
    public ItemStack getFocus() {
        return focus;
    }

    /** The hand the cast came from (main hand when it is not known, for example mob casts). */
    public InteractionHand getHand() {
        return hand;
    }
}
