package dev.movingcastle.castlelib.combat.strike;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalNet;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads;
import dev.movingcastle.castlelib.combat.dodge.DodgeEvent;
import dev.movingcastle.castlelib.combat.hitstun.HitstunEvent;
import dev.movingcastle.castlelib.combat.poise.StaggerEvent;
import dev.movingcastle.castlelib.combat.posture.PostureTracker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * lq-344 S3c: what ends a strike during its wind-up (design castle-lib-strike-windup sections 6, 7, 15.4). Every hook is an
 * event that already fires; each costs one map lookup ({@link Strikes#loading}) when it does, and nothing runs per tick.
 * <ul>
 *   <li>{@link LivingEntityUseItemEvent.Start} (shield raise, item use, a wand's cast: Thaumaturge's wands start a use,
 *       {@code LivingEntity.startUsingItem}): before the commit point the strike is cancelled (FEINT) and the use goes ahead;
 *       from the commit point the Start is cancelled (and the attacker is sent {@code StrikeUseHeldPayload}, whose handler drops the use its client predicted; a held
 *       use key starts it again after the landing), so shield, use and cast wait for the landing.</li>
 *   <li>{@link LivingEquipmentChangeEvent} on the main hand ({@code LivingEntity.detectEquipmentUpdates}, at the next entity tick
 *       after {@code ServerGamePacketListenerImpl.handleSetCarriedItem}): a different item cancels (ITEM_CHANGED) at any point;
 *       a changed count or damage of the same item does not. The landing's own check stays the backstop.</li>
 *   <li>{@link DodgeEvent}: DODGE, at any point.</li>
 *   <li>{@link HitstunEvent}: HIT (a stun of the hold or longer; a shorter one never gets here, {@code Poise.stun} poises it
 *       through); {@link StaggerEvent}: STAGGER; {@link LivingDeathEvent}: DIED_OR_LEFT.</li>
 * </ul>
 * Server side only. Hit, stagger and death also cancel a mob's strike (lq-344 S4: a mob has no feint, item use, dodge or
 * switch hook; the landing's item check is its backstop).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class StrikeCancels {
    private StrikeCancels() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        PendingStrike p = Strikes.loading(player);
        if (p == null) {
            // combat slice 1b follow-up (decisions.md:1067, slice page row 14): raising the shield or starting any item use in the recovery
            // is a feint of the stored blow: it is dropped and the client told (a loading blow's feint clears it in Strikes.cancel below)
            PostureTracker.clearBuffer(player);
            return;
        }
        if (player.level().getGameTime() >= p.commitPoint()) {
            event.setCanceled(true); // held off until the landing
            // the server's use flag never changed, so the client that predicted the use keeps it: tell it to drop it (a held use key
            // then starts the use again after the landing, the delivery being shorter than the key's retry delay)
            AnimSignalNet.sendToPlayer(player, new AnimSignalPayloads.StrikeUseHeldPayload());
        } else {
            Strikes.cancel(player, StrikeEvent.Reason.FEINT);
        }
    }

    /**
     * Combat slice 1d (decisions.md:1073): any right-click use with an item in the recovery drops the stored blow, instant uses too (an
     * ender pearl, a snowball), which start no use and so fire no {@code Start}. The client is told by the existing cleared payload.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide() && Strikes.loading(player) == null) {
            PostureTracker.clearBuffer(player);
        }
    }

    @SubscribeEvent
    public static void onEquipment(LivingEquipmentChangeEvent event) {
        if (event.getSlot() != EquipmentSlot.MAINHAND || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        PendingStrike p = Strikes.loading(player);
        if (p != null && !ItemStack.isSameItem(event.getTo(), p.stack())) {
            Strikes.cancel(player, StrikeEvent.Reason.ITEM_CHANGED);
        }
    }

    @SubscribeEvent
    public static void onDodge(DodgeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PostureTracker.clearBuffer(player); // combat slice 1b (design 3.4): a dodge drops the buffered blow, in recovery too
            Strikes.cancel(player, StrikeEvent.Reason.DODGE);
        }
    }

    @SubscribeEvent
    public static void onHitstun(HitstunEvent event) {
        PostureTracker.clearBuffer(event.getTarget()); // combat slice 1b: stunned
        Strikes.cancel(event.getTarget(), StrikeEvent.Reason.HIT); // a player or a mob (lq-344 S4)
    }

    @SubscribeEvent
    public static void onStagger(StaggerEvent event) {
        PostureTracker.clearBuffer(event.getTarget()); // combat slice 1b: staggered
        Strikes.cancel(event.getTarget(), StrikeEvent.Reason.STAGGER);
    }

    /** Combat slice 1b: a player knocked back loses the blow it had stored (the event fires inside {@code LivingEntity.knockback}). */
    @SubscribeEvent
    public static void onKnockback(LivingKnockBackEvent event) {
        PostureTracker.clearBuffer(event.getEntity());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        PostureTracker.clearBuffer(event.getEntity());
        Strikes.cancel(event.getEntity(), StrikeEvent.Reason.DIED_OR_LEFT);
    }
}
