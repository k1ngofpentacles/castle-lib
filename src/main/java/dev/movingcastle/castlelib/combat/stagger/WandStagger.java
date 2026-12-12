package dev.movingcastle.castlelib.combat.stagger;

import java.util.Map;

import javax.annotation.Nullable;

import com.leclowndu93150.thaumaturge.api.aspect.IAspect;
import com.leclowndu93150.thaumaturge.api.casters.FocusCaster;
import com.leclowndu93150.thaumaturge.api.spell.CastStyle;
import com.leclowndu93150.thaumaturge.api.spell.Spell;
import com.leclowndu93150.thaumaturge.api.spell.SpellSummary;
import com.leclowndu93150.thaumaturge.api.spell.Spells;
import com.leclowndu93150.thaumaturge.content.spell.item.FocusItems;
import com.leclowndu93150.thaumaturge.content.wands.WandVisHelper;
import com.leclowndu93150.thaumaturge.network.effect.ClientboundStreamEffectPayload;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Thaumaturge half of the stagger rules (tier C host: compiled against, nothing copied). How a wand's spell and its
 * cost are read (host 1.1.1): {@code FocusCaster.socketedFocus(wand)} (api/casters/FocusCaster.java:9, the call
 * {@code ItemWand.use} makes at content/wands/ItemWand.java:125), {@code Spells.spellOf(focus)} and {@code spell.style()},
 * the cost from {@code Spells.analyze(spell, tier, registries, player).vis()} with the split
 * {@code FocusItems.visSplit} / {@code WandVisHelper.primalSplit(centivis, FocusItems.aspects(summary, ...))} that
 * {@code SpellCasting.cast} uses (content/spell/casting/SpellCasting.java:121-123) and paid with
 * {@code WandVisHelper.payCosts(wand, player, split, true, false)} (content/wands/WandVisHelper.java:121: checks every
 * aspect before taking any, so it never goes below zero).
 */
final class WandStagger {
    private WandStagger() {
    }

    /** The style of the spell socketed in a caster, or null with no spell. */
    @Nullable
    static CastStyle style(FocusCaster caster, ItemStack wand) {
        Spell spell = Spells.spellOf(caster.socketedFocus(wand));
        return spell == null ? null : spell.style();
    }

    /**
     * A use of the caster {@code wand} ended without its release (the dodge, {@link StaggerGates#dropUse}): a CHANNELED spell's beam is told to stop, as
     * the channel-ends branch of {@link #onStagger} does; a CHARGED spell needs nothing more than {@code stopUsingItem} (no cast).
     */
    static void beamStopIfChanneled(Player player, ItemStack wand, FocusCaster caster, InteractionHand hand) {
        CastStyle style = style(caster, wand);
        if (style == CastStyle.CHANNELED && player.level() instanceof ServerLevel level) {
            PacketDistributor.sendToPlayersNear(level, null, player.getX(), player.getY(), player.getZ(), 64.0,
                    ClientboundStreamEffectPayload.beamStop(player.getId(), hand));
        }
    }

    /**
     * Stagger start while {@code entity} uses the caster {@code wand}: a CHARGED spell loses its charge
     * ({@code stopUsingItem}, never {@code releaseUsingItem}, so no cast); a CHANNELED spell takes the burst
     * ({@code channel_burst} x the spell's vis cost) now, or the channel ends when the wand cannot pay. Creative players
     * pay nothing, as in the host.
     */
    static void onStagger(LivingEntity entity, ItemStack wand, FocusCaster caster, PoiseData.StaggerRules rules) {
        ItemStack focus = caster.socketedFocus(wand);
        Spell spell = Spells.spellOf(focus);
        if (spell == null) {
            return; // node drain or an empty wand: untouched
        }
        if (spell.style() == CastStyle.CHARGED) {
            if (rules.resetCharge()) {
                entity.stopUsingItem();
            }
        } else if (spell.style() == CastStyle.CHANNELED && rules.channelBurstEnabled()) {
            if (!(entity instanceof Player player) || player.getAbilities().instabuild) {
                return;
            }
            SpellSummary summary = Spells.analyze(spell, Spells.tierOf(focus).orElse(null), entity.level().registryAccess(), player);
            Map<ResourceKey<IAspect>, Integer> split =
                    FocusItems.visSplit(summary, (float) rules.channelBurst(), entity.level().registryAccess());
            if (split.isEmpty() || split.values().stream().allMatch(v -> v <= 0)) {
                return; // nothing to pay
            }
            if (!WandVisHelper.payCosts(wand, player, split, true, false)) {
                InteractionHand hand = player.getUsedItemHand();
                player.stopUsingItem();
                if (player.level() instanceof ServerLevel level) {
                    // what the host sends when a channel is released (content/wands/ItemWand.java:295-303)
                    PacketDistributor.sendToPlayersNear(level, null, player.getX(), player.getY(), player.getZ(), 64.0,
                            ClientboundStreamEffectPayload.beamStop(player.getId(), hand));
                }
            }
        }
    }

    /**
     * Pays a fizzled cast's vis from the caster in the player's hands that holds {@code focus} (the same split
     * {@code SpellCasting.cast} would have paid). Returns the hand found, or null (no held caster holds it: nothing paid).
     */
    @Nullable
    static InteractionHand payFizzle(Player player, ItemStack focus, Spell spell, float visCost) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack held = player.getItemInHand(hand);
            if (!(held.getItem() instanceof FocusCaster caster)) {
                continue;
            }
            ItemStack socketed = caster.socketedFocus(held);
            if (socketed != focus && !ItemStack.isSameItemSameComponents(socketed, focus)) {
                continue;
            }
            int centivis = Math.round(visCost * 100.0F);
            if (centivis > 0 && !player.getAbilities().instabuild) {
                SpellSummary summary = Spells.analyze(spell, Spells.tierOf(focus).orElse(null), player.level().registryAccess(), player);
                Map<ResourceKey<IAspect>, Integer> split =
                        WandVisHelper.primalSplit(centivis, FocusItems.aspects(summary, player.level().registryAccess()));
                if (!split.isEmpty()) {
                    WandVisHelper.payCosts(held, player, split, true, false);
                }
            }
            return hand;
        }
        return null;
    }
}
