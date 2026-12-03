package dev.movingcastle.castlelib.client.cast;

import com.leclowndu93150.thaumaturge.api.spell.Spell;
import com.leclowndu93150.thaumaturge.api.spell.Spells;
import com.leclowndu93150.thaumaturge.content.spell.casting.SpellCasting;
import com.leclowndu93150.thaumaturge.content.wands.ItemWand;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.cast.CastKind;
import dev.movingcastle.castlelib.cast.CastPhase;
import dev.movingcastle.castlelib.cast.CastState;
import net.minecraft.world.entity.LivingEntity;
import dev.movingcastle.castlelib.client.rig.RigPoses;
import dev.movingcastle.castlelib.combat.dodge.client.DodgeClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Drives the cast poses (lq-197 step 1): each client tick, a player using an {@link ItemWand} whose socketed focus
 * channels (verified: {@code SpellCasting.channels}, host {@code SpellCasting.java:68}) gets wind-up, hold and release
 * poses from its cast kind. The kind comes from the first casts file naming a part id of the focus's spell or the
 * focus item id, else {@link CastKinds#DEFAULT_KIND} when {@code castPoses.thaumaturgeDefault} is on.
 *
 * <p>Cost: with nobody casting and no state, one {@code isUsingItem()} per player per tick. Client thread only.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class CastPoseDriver {
    private static final Map<Integer, State> STATES = new HashMap<>();

    private static final class State {
        final CastPhase phase = new CastPhase();
        CastKind kind;
        ResourceLocation kindId;
        String matched;
        CastState current;
        ResourceLocation windup, hold, release;
        InteractionHand handUsed = InteractionHand.MAIN_HAND;
        /** This use of the wand has no kind (no casts file and the default off, or bad pose ids): skip until it ends. */
        boolean rejected;

        InteractionHand hand(Player p) {
            if (p.isUsingItem()) handUsed = p.getUsedItemHand(); // the release phase keeps the last hand of the cast
            return handUsed;
        }
    }

    private CastPoseDriver() {
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            if (!STATES.isEmpty()) STATES.clear();
            return;
        }
        for (Player p : level.players()) {
            if (!p.isUsingItem() && STATES.isEmpty()) continue;
            tickPlayer(p);
        }
        if (!STATES.isEmpty()) {
            for (Iterator<Map.Entry<Integer, State>> it = STATES.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Integer, State> en = it.next();
                Entity e = level.getEntity(en.getKey());
                if (e == null || e.isRemoved() || (en.getValue().phase.idle() && !en.getValue().rejected)) it.remove();
            }
        }
    }

    /**
     * The cast state of an entity, or null when it is not casting (a read-only query for renderers, first person
     * included: the local player is tracked whatever the camera). The record is replaced only on a phase change.
     */
    public static CastState state(LivingEntity entity) {
        if (STATES.isEmpty()) return null;
        State s = STATES.get(entity.getId());
        return s == null || s.phase.idle() ? null : s.current;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        STATES.clear();
    }

    private static void tickPlayer(Player p) {
        State s = STATES.get(p.getId());
        ItemStack focus = channelledFocus(p);
        boolean casting = focus != null;
        if (s == null) {
            if (!casting) return;
            s = new State();
            STATES.put(p.getId(), s);
        }
        if (!casting) s.rejected = false; // the use ended: the next one is matched afresh
        if (casting && s.rejected) {
            casting = false; // matched once at the start of this use and found nothing: no per-tick re-match
        } else if (casting && (s.phase.idle() || s.phase.phase() == CastPhase.Phase.RELEASE)) {
            CastKinds.Pick pick = pickKind(focus);
            CastKind k = pick == null ? null : CastKinds.kind(pick.kind());
            // pose ids come from resource packs: a malformed one means no pose, never a throw in the client tick
            ResourceLocation w = k == null ? null : ResourceLocation.tryParse(k.windupPose());
            ResourceLocation h = k == null ? null : ResourceLocation.tryParse(k.holdPose());
            ResourceLocation r = k == null ? null : ResourceLocation.tryParse(k.releasePose());
            if (w == null || h == null || r == null) {
                casting = false;
                s.rejected = true;
            } else {
                s.kind = k;
                s.kindId = pick.kind();
                s.matched = pick.matched();
                s.windup = w;
                s.hold = h;
                s.release = r;
                s.phase.configure(k.windupTicks(), k.releaseTotal());
            }
        }
        CastPhase.Step step = s.phase.tick(casting, p.tickCount);
        if (step != CastPhase.Step.NONE) {
            // the state first; the poses below are driven from it
            s.current = new CastState(s.kindId.toString(), s.phase.phase(), s.phase.startTick(), s.phase.length(),
                    s.hand(p), s.matched);
        }
        switch (step) {
            case START_WINDUP -> {
                RigPoses.stop(p, s.release, 2);
                RigPoses.hold(p, s.windup, s.kind.windupTicks());
            }
            case START_HOLD -> {
                RigPoses.hold(p, s.hold, s.kind.holdBlend());
                RigPoses.stop(p, s.windup, s.kind.holdBlend());
            }
            case START_RELEASE -> {
                int t = s.kind.releaseTicks();
                RigPoses.stop(p, s.windup, t);
                RigPoses.stop(p, s.hold, t);
                RigPoses.play(p, s.release, t, s.kind.releaseHold(), t);
            }
            default -> {
            }
        }
    }

    /** The focus of the wand being used when it channels, else null. */
    private static ItemStack channelledFocus(Player p) {
        if (!p.isUsingItem()) return null;
        ItemStack used = p.getUseItem();
        if (!(used.getItem() instanceof ItemWand wand)) return null;
        ItemStack focus = wand.socketedFocus(used);
        return !focus.isEmpty() && SpellCasting.channels(focus) ? focus : null;
    }

    /** The kind id for a focus: casts files first, then the default when its switch is on, else null. */
    private static CastKinds.Pick pickKind(ItemStack focus) {
        List<String> ids = new ArrayList<>(8);
        String item = BuiltInRegistries.ITEM.getKey(focus.getItem()).toString();
        ids.add(item);
        Spell spell = Spells.spellOf(focus);
        if (spell != null) spell.root().forEach(n -> ids.add(n.part().location().toString()));
        CastKinds.Pick k = CastKinds.kindFor(ids);
        if (k != null) return k;
        return DodgeClientConfig.castPosesDefault() ? new CastKinds.Pick(CastKinds.DEFAULT_KIND, item) : null;
    }
}
