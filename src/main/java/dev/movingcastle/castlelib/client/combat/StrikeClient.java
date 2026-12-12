package dev.movingcastle.castlelib.client.combat;

import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.client.anim.AnimSignalClient;
import dev.movingcastle.castlelib.client.anim.ClientStrikes;
import dev.movingcastle.castlelib.client.anim.StrikeRefusedEvent;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.client.anim.SliceDraw;
import dev.movingcastle.castlelib.combat.posture.Posture;
import dev.movingcastle.castlelib.combat.posture.PostureBlows;
import dev.movingcastle.castlelib.combat.dodge.client.DodgeClientConfig;
import dev.movingcastle.castlelib.combat.posture.PostureLocal;
import dev.movingcastle.castlelib.combat.posture.StrikeMoveRequest;
import dev.movingcastle.castlelib.combat.posture.StrikeMovement;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.movingcastle.castlelib.combat.strike.StrikeClicks;
import dev.movingcastle.castlelib.combat.strike.StrikeLocal;
import dev.movingcastle.castlelib.combat.strike.StrikeSpec;
import dev.movingcastle.castlelib.combat.strike.StrikeVariant;
import dev.movingcastle.castlelib.combat.strike.Strikes;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * lq-344 S3b: the attacker's own client. The server never echoes {@code castlelib:strike} to the attacker (S3a), so this
 * starts the own clip at the click, the same frame, through the same binding path a received signal takes
 * ({@link AnimSignalClient#deliverLocal}); watchers get theirs from the server, so both views come from one clip.
 *
 * <ul>
 *   <li>A click on a living target ({@link AttackEntityEvent}, client, lowest priority, not cancelled): the same queue rule as
 *       the server ({@link StrikeClicks#instant}), the variant from {@link StrikeVariant}, the side from {@link StrikeLocal}.</li>
 *   <li>A click on nothing ({@link PlayerInteractEvent.LeftClickEmpty}, fired from {@code Minecraft.startAttack}'s MISS branch):
 *       the same start (side not advanced), then a local {@code strike_land} miss (variant 5) at W. Nothing is sent: the server
 *       cannot tell it from digging.</li>
 *   <li>A second attack press while the own strike is pending is dropped ({@link InputEvent.InteractionKeyMappingTriggered}
 *       cancelled with {@code setSwingHand(false)}: no swing, no packet, no ticker reset).</li>
 *   <li>The server's refusal ({@link StrikeRefusedEvent}) cuts the latest own strike clip and resyncs the side counter.</li>
 * </ul>
 * The own strike plays through to its end: no contact hold (lq-392, USER decisions.md:753).
 * Idle: nothing runs per tick; the one tick listener is registered only while a local miss landing waits.
 * Client thread only.
 */
public final class StrikeClient {
    private static final StrikeLocal LOCAL = new StrikeLocal();
    /** Combat slice 1b: the own posture blow, predicted from the server's table and the posture signal (a posture weapon only). */
    private static final PostureLocal POSTURE = new PostureLocal();
    /** The stored click's target (entity id) and the tick listener that throws it locally at its chain tick; null while nothing is stored. */
    private static int chainTarget = -1;
    private static ChainTicker chainTicker;
    /** The tick and argument of the own latest queued blow (combat slice 1c: the server's length correction re-times it from here). */
    private static long ownStart = Long.MIN_VALUE;
    private static int ownArg;
    /** The posture the own latest posture blow started from (combat slice part 2), for a re-timed redraw; null for any other blow. */
    private static Posture ownFrom;
    /** The clip the latest own strike started (the refusal cuts it); null when none. */
    private static ResourceLocation lastClip;
    /** A local miss landing waiting: due game time and argument. */
    private static long landAt = -1;
    private static int landArg;
    private static Lander lander;

    /** Entity id -> its tickCount at the last {@code strike} signal's arrival (the recharge of someone else). */
    private static final Int2LongOpenHashMap STRIKE_AT = new Int2LongOpenHashMap();
    /** Entity id -> the tickCount its latest vanilla swing began (read while it swings). */
    private static final Int2LongOpenHashMap SWING_AT = new Int2LongOpenHashMap();
    private static final int MAP_CAP = 512;
    /** Entity id -> the clip its latest {@code strike} signal started (a cancel stops exactly it; lq-344 S3c). */
    private static final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<ResourceLocation> STRIKE_CLIP = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();

    static {
        STRIKE_AT.defaultReturnValue(Long.MIN_VALUE / 2);
        SWING_AT.defaultReturnValue(Long.MIN_VALUE / 2);
    }

    private StrikeClient() {
    }

    /** Called once from {@link AnimSignalClient#init()}. */
    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, AttackEntityEvent.class, StrikeClient::onAttack);
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.LeftClickEmpty.class, StrikeClient::onClickEmpty);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, InputEvent.InteractionKeyMappingTriggered.class, StrikeClient::onInput);
        NeoForge.EVENT_BUS.addListener(StrikeRefusedEvent.class, StrikeClient::onRefused);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> clear());
        ReleaseClient.init(); // lq-344 S3r: the own release signal
    }

    static void clear() {
        LOCAL.reset();
        POSTURE.reset();
        stopChain();
        lastClip = null;
        ownStart = Long.MIN_VALUE;
        landAt = -1;
        stopLander();
        STRIKE_AT.clear();
        SWING_AT.clear();
        STRIKE_CLIP.clear();
    }

    /** The clip a {@code strike} signal started for the entity (null: none started); kept for {@link #cutWatched}. */
    public static void noteClip(LivingEntity entity, ResourceLocation clip) {
        if (STRIKE_CLIP.size() > MAP_CAP) STRIKE_CLIP.clear();
        if (clip == null) STRIKE_CLIP.remove(entity.getId());
        else STRIKE_CLIP.put(entity.getId(), clip);
    }

    /** A cancelled strike of someone seen: stops the clip its own strike signal started, without resolving a binding again. */
    public static ResourceLocation cutWatched(LivingEntity entity) {
        ResourceLocation clip = STRIKE_CLIP.remove(entity.getId());
        if (clip != null) AnimPlayer.stop(entity, clip);
        return clip;
    }

    /** The server held off an item use from the strike's commit point: drop the use this client predicted (the key starts it again later). */
    public static void useHeld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.isUsingItem()) mc.player.stopUsingItem();
    }

    // ---- the click on a target ----

    private static boolean own(Player p) {
        Minecraft mc = Minecraft.getInstance();
        return p.level().isClientSide() && p == mc.player && mc.level != null;
    }

    private static void onAttack(AttackEntityEvent event) {
        if (!ClientStrikes.on() || !own(event.getEntity()) || !(event.getTarget() instanceof LivingEntity target)) return;
        LocalPlayer player = (LocalPlayer) event.getEntity();
        ItemStack stack = player.getMainHandItem();
        if (StrikeClicks.fist(true, false, true, target.getType().is(Strikes.INSTANT_TARGETS), stack.isEmpty(), player.isFallFlying())) {
            // lq-344 S3f, DECIDED(bare-hand-strike-signal): a punch is an instant strike (vanilla attacks at once); the landing comes from the server
            if (LOCAL.pending(player.level().getGameTime())) return;
            int side = LOCAL.instant();
            lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(variantOf(player, target, false), side));
            return;
        }
        StrikeSpec spec = ClientStrikes.specOf(stack);
        if (StrikeClicks.instant(true, false, true, target.getType().is(Strikes.INSTANT_TARGETS), stack.isEmpty(),
                stack.is(Strikes.INSTANT_ITEMS), spec == null ? 0 : spec.windup(), player.isFallFlying())) {
            return;
        }
        boolean smash = smashClick(player, stack, spec);
        boolean crit = StrikeClicks.critClick(smash, StrikeVariant.charged(player), StrikeVariant.critConditions(player, target), player.isSprinting());
        int base = StrikeClicks.baseWindup(smash, crit, spec.windup(), spec.smashWindup(), spec.critWindup());
        if (!smash && stack.getItem() instanceof MaceItem && MaceItem.canSmashAttack(player)) return; // a smash no moveset names: vanilla at once
        long now = player.level().getGameTime();
        // combat slice 1b: a posture weapon reads the server's table (the posture the signal carries) for its ticks and stores a click made
        // during its own blow, as the server does; every other weapon drops a second click as before
        Moveset.Postures postures = smash || crit ? null : ClientStrikes.posturesOf(stack);
        PostureLocal.Step step = null;
        if (postures != null) {
            // combat slice 1c: the blow of the movement the client sends with this click (the server validates it; a different length is corrected)
            StrikeMovement.Move move = StrikeMovement.claimed(claimOf(player), player.input.forwardImpulse, player.input.leftImpulse);
            step = POSTURE.click(postures, now, move);
            switch (step.kind()) {
                case DROP -> {
                    return;
                }
                case BUFFER -> {
                    POSTURE.store(step.startAt(), move);
                    chainTarget = target.getId();
                    startChain();
                    return;
                }
                case START -> base = step.ticks();
                default -> step = null; // the table names no blow here: the length rule, as the server
            }
            if (step == null && LOCAL.pending(now)) return;
        } else if (LOCAL.pending(now)) {
            return; // the server ignores a second click; the input hook normally drops it before this
        }
        if (StrikeClicks.instantSmash(smash, base)) {
            int side = LOCAL.instant();
            lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(StrikeVariant.SMASH, side));
            return;
        }
        if (StrikeClicks.instantBlow(smash, crit, base)) { // lq-398: an instant crit, as the instant smash, with the click's variant
            int side = LOCAL.instant();
            lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(variantOf(player, target, false), side));
            return;
        }
        int windup = StrikeClicks.scaled(base, 1.0); // the server's windupScale is not synced: 1.0 here (a scaled server shows a longer wind-up to watchers)
        int variant = variantOf(player, target, smash);
        int side = LOCAL.queue(now, windup);
        int blowArg = StrikeVariant.arg(variant, side);
        if (step != null) { // combat slice part 2: the blow names itself, and the clip starts from the posture the table was read from
            blowArg = PostureBlows.encode(blowArg, step.blow());
            ownFrom = step.from();
            SliceDraw.hintFrom(player.getId(), step.from());
        } else {
            ownFrom = null;
        }
        lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, windup, blowArg);
        ownStart = now;
        ownArg = blowArg;
        if (step != null) POSTURE.begin(postures, step, now);
    }

    /** The movement input now: the five inputs a posture click sends (left and right only while the client setting allows side cuts). */
    private static StrikeMovement.Claim claimOf(LocalPlayer player) {
        boolean sides = DodgeClientConfig.sideCuts();
        float fwd = player.input.forwardImpulse;
        float left = player.input.leftImpulse;
        return new StrikeMovement.Claim(fwd > 0F, fwd < 0F, sides && left > 0F, sides && left < 0F, player.isSprinting());
    }

    /**
     * The server's real length of the own latest posture blow (combat slice 1c, decisions.md:1070), sent only when it differs from what
     * this client predicted: the pending window, the posture prediction and the local clip are re-timed from the blow's own start.
     * Nothing happens when no own blow is loading any more.
     */
    public static void retime(int ticks) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || ownStart == Long.MIN_VALUE || ticks <= 0) return;
        if (mc.level.getGameTime() >= ownStart + Math.max(ticks, 0) && !LOCAL.pending(mc.level.getGameTime())) return; // already over
        if (!POSTURE.retime(ticks)) return;
        LOCAL.retime(ownStart, ticks);
        if (ownFrom != null) SliceDraw.hintFrom(player.getId(), ownFrom);
        lastClip = AnimSignalClient.deliverLocalFrom(player, AnimSignalWiring.STRIKE, ownStart, ticks, ownArg);
    }

    // ---- the chained blow (combat slice 1b) ----

    private static void startChain() {
        if (chainTicker == null) {
            chainTicker = new ChainTicker();
            NeoForge.EVENT_BUS.register(chainTicker);
        }
    }

    private static void stopChain() {
        if (chainTicker != null) {
            NeoForge.EVENT_BUS.unregister(chainTicker);
            chainTicker = null;
        }
        chainTarget = -1;
    }

    /** The server dropped the stored click (stunned, staggered, knocked back, dodged, cancelled, switched): nothing is predicted. */
    public static void bufferCleared() {
        POSTURE.clearStored();
        stopChain();
    }

    /** The server's posture signal for the own player: the posture the next fresh blow starts from. */
    public static void notePosture(int arg, int duration) {
        Posture[] all = Posture.values();
        POSTURE.signal(duration == 0 || arg < 0 || arg >= all.length ? Posture.CARRY : all[arg]);
    }

    /** The tick listener of the stored click: throws the chained blow locally at its chain tick, as the server throws it. */
    public static final class ChainTicker {
        @SubscribeEvent
        public void onTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (mc.level == null || player == null || !POSTURE.stored()) {
                stopChain();
                return;
            }
            long now = mc.level.getGameTime();
            if (now < POSTURE.storedAt()) return;
            long at = POSTURE.storedAt();
            Entity e = mc.level.getEntity(chainTarget);
            LivingEntity target = e instanceof LivingEntity le ? le : null;
            Moveset.Postures postures = ClientStrikes.posturesOf(player.getMainHandItem());
            stopChain();
            if (postures == null) {
                POSTURE.clearStored();
                return;
            }
            PostureLocal.Step step = POSTURE.fire(postures, at);
            if (step.kind() != PostureLocal.Kind.START) return;
            int windup = StrikeClicks.scaled(step.ticks(), 1.0);
            int side = LOCAL.queue(at, windup);
            int arg = PostureBlows.encode(StrikeVariant.arg(variantOf(player, target, false), side), step.blow());
            ownFrom = step.from();
            SliceDraw.hintFrom(player.getId(), step.from());
            lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, windup, arg);
            ownStart = at;
            ownArg = arg;
            POSTURE.begin(postures, step, at);
        }
    }

    // ---- the click on nothing ----

    private static void onClickEmpty(PlayerInteractEvent.LeftClickEmpty event) {
        if (!ClientStrikes.on() || !own(event.getEntity())) return;
        LocalPlayer player = (LocalPlayer) event.getEntity();
        ItemStack stack = player.getMainHandItem();
        if (StrikeClicks.fist(true, false, true, false, stack.isEmpty(), player.isFallFlying())) {
            // lq-344 S3f, DECIDED(bare-hand-strike-signal): a punch at nothing, local only (the server sees a swing): strike now, its miss landing
            // on the next tick. The counter is not advanced (the server never sees it) and nothing is marked pending.
            long now = player.level().getGameTime();
            if (LOCAL.pending(now)) return;
            lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, AnimSignalWiring.ONE_SHOT_TICKS,
                    StrikeVariant.arg(variantOf(player, null, false), LOCAL.nextSide()));
            landAt = now + 1;
            landArg = StrikeVariant.arg(StrikeVariant.MISS, LOCAL.nextSide());
            if (lander == null) {
                lander = new Lander();
                NeoForge.EVENT_BUS.register(lander);
            }
            return;
        }
        StrikeSpec spec = ClientStrikes.specOf(stack);
        if (spec == null || spec.windup() <= 0 || stack.isEmpty() || stack.is(Strikes.INSTANT_ITEMS) || player.isFallFlying()) return;
        boolean smash = smashClick(player, stack, spec);
        // lq-398 (lane call, jump-crit-windup): vanilla has no crit at nothing, but a jumping swing at air starts at once too: the crit
        // test without its target decides the base
        boolean crit = StrikeClicks.critClick(smash, StrikeVariant.charged(player), StrikeVariant.airCritConditions(player), player.isSprinting());
        int base = StrikeClicks.baseWindup(smash, crit, spec.windup(), spec.smashWindup(), spec.critWindup());
        if (!smash && stack.getItem() instanceof MaceItem && MaceItem.canSmashAttack(player)) return;
        long now = player.level().getGameTime();
        if (crit && base == 0) {
            // a jumping swing at air: strike now with the crit variant, the miss landing on the next tick (the punch's pattern)
            if (LOCAL.pending(now)) return;
            lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, AnimSignalWiring.ONE_SHOT_TICKS,
                    StrikeVariant.arg(StrikeVariant.CRIT, LOCAL.nextSide()));
            landAt = now + 1;
            landArg = StrikeVariant.arg(StrikeVariant.MISS, LOCAL.nextSide());
            if (lander == null) {
                lander = new Lander();
                NeoForge.EVENT_BUS.register(lander);
            }
            return;
        }
        // combat slice 1b: a swing at nothing of a posture weapon takes the same table ticks (the server never sees it, so the posture
        // is not moved) and waits out its own blow
        Moveset.Postures postures = smash || crit ? null : ClientStrikes.posturesOf(stack);
        PostureLocal.Step swing = null;
        if (postures != null) {
            PostureLocal.Step s = POSTURE.click(postures, now);
            if (s.kind() == PostureLocal.Kind.START) {
                base = s.ticks();
                swing = s;
            }
            else if (s.kind() != PostureLocal.Kind.NONE) return;
        }
        if (base <= 0) return;
        if (LOCAL.pending(now)) return;
        int windup = StrikeClicks.scaled(base, 1.0);
        int side = LOCAL.miss(now, windup);
        int missArg = StrikeVariant.arg(variantOf(player, null, smash), side);
        if (swing != null) { // combat slice part 2: a swing at nothing draws the same blow
            missArg = PostureBlows.encode(missArg, swing.blow());
            SliceDraw.hintFrom(player.getId(), swing.from());
        }
        lastClip = AnimSignalClient.deliverLocal(player, AnimSignalWiring.STRIKE, windup, missArg);
        landAt = now + windup;
        landArg = StrikeVariant.arg(StrikeVariant.MISS, side);
        if (lander == null) {
            lander = new Lander();
            NeoForge.EVENT_BUS.register(lander);
        }
    }

    /**
     * A smash click exactly as the server reads it ({@code HitTiers.smashes}): the item's moveset names a smash tier (synced in the
     * strike table, S3b review) and vanilla's own {@code MaceItem.canSmashAttack} holds now. Any item, as on the server.
     */
    private static boolean smashClick(Player player, ItemStack stack, StrikeSpec spec) {
        return spec != null && spec.smashTier() && MaceItem.canSmashAttack(player);
    }

    private static int variantOf(Player player, LivingEntity target, boolean smash) {
        return StrikeVariant.of(StrikeVariant.charged(player), player.isSprinting(), StrikeVariant.critConditions(player, target),
                StrikeVariant.sweepConditions(player), StrikeVariant.guardBreak(player, target), smash);
    }

    // ---- the second click ----

    private static void onInput(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack() || !ClientStrikes.on()) return;
        Minecraft mc = Minecraft.getInstance();
        // PROVISIONAL(roll-hands-busy): a click during a roll is refused whole by RollHandsClient (cancelled, no swing): no strike state is touched
        if (mc.player != null && dev.movingcastle.castlelib.combat.dodge.RollGate.isRolling(mc.player)) return;
        ClientLevel level = mc.level;
        if (level == null) return;
        long now = level.getGameTime();
        Moveset.Postures postures = mc.player == null ? null : ClientStrikes.posturesOf(mc.player.getMainHandItem());
        if (postures != null) {
            // combat slice 1b: a posture weapon's click on a living target during its own blow is sent (the server stores it) and not
            // swung; a click at nothing, or one the server will refuse, waits the blow out as before
            PostureLocal.Step s = POSTURE.click(postures, now);
            boolean onTarget = mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity;
            if (s.kind() == PostureLocal.Kind.BUFFER && onTarget) {
                event.setSwingHand(false);
                sendMovement(mc.player); // combat slice 1c: the movement goes ahead of the interact packet, as the dodge's direction does
                return;
            }
            if (s.kind() == PostureLocal.Kind.DROP || s.kind() == PostureLocal.Kind.BUFFER
                    || (s.kind() == PostureLocal.Kind.NONE && LOCAL.pending(now))) {
                event.setSwingHand(false);
                event.setCanceled(true);
            } else if (onTarget) {
                sendMovement(mc.player);
            }
            return;
        }
        if (LOCAL.pending(now)) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    /** Sends the movement input of this attack click (a posture weapon, a living target): one small payload before the interact packet. */
    private static void sendMovement(LocalPlayer player) {
        PacketDistributor.sendToServer(new StrikeMoveRequest(claimOf(player)));
    }

    // ---- the refusal ----

    private static void onRefused(StrikeRefusedEvent event) {
        LOCAL.refused(event.getNextSide());
        POSTURE.forget(); // combat slice 1b: the server took no blow from that click
        stopChain();
        landAt = -1;
        stopLander();
        cutOwn();
    }

    /**
     * The own strike clip is cut (lq-344 S3c): the refusal's cut, and a server cancel (a feint, a dodge, an item switch, a hit, a
     * stagger) reaching this client as a duration-0 {@code castlelib:strike} for the own player ({@code AnimSignalClient.signals}).
     * The pending window is left as it is: the server keeps its own strike queued until it would have landed.
     */
    public static ResourceLocation cutOwn() {
        Minecraft mc = Minecraft.getInstance();
        POSTURE.cancelled(); // combat slice 1b: the cancelled blow holds its time and leaves no recovery; the server dropped the stored click
        ResourceLocation cut = lastClip;
        if (cut != null && mc.player != null) AnimPlayer.stop(mc.player, cut);
        lastClip = null;
        return cut;
    }

    // ---- the miss landing (a client tick queue, registered only while one waits) ----

    private static void stopLander() {
        if (lander != null) {
            NeoForge.EVENT_BUS.unregister(lander);
            lander = null;
        }
    }

    /** The tick listener of the local miss landing. */
    public static final class Lander {
        @SubscribeEvent
        public void onTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null || landAt < 0) {
                landAt = -1;
                stopLander();
                return;
            }
            if (mc.level.getGameTime() < landAt) return;
            landAt = -1;
            stopLander();
            AnimSignalClient.deliverLocal(mc.player, AnimSignalWiring.STRIKE_LAND, AnimSignalWiring.ONE_SHOT_TICKS, landArg);
        }
    }

    // ---- the recharge state (castlelib:recharge) ----

    /** A {@code strike} signal reached this client for the entity: its recharge restarts now. */
    public static void noteStrike(LivingEntity entity) {
        if (STRIKE_AT.size() > MAP_CAP) STRIKE_AT.clear();
        STRIKE_AT.put(entity.getId(), entity.tickCount);
    }

    /**
     * {@code castlelib:recharge}: 0 right after a click, 1 when charged. The local player: vanilla's own
     * {@code getAttackStrengthScale(partial)}. Anyone else (their ticker is not synced): ticks since the last restart (the
     * {@code strike} signal's arrival or the vanilla swing's start, whichever is later) over {@code 20 / attack speed}; the attack
     * speed attribute is syncable ({@code Attributes.ATTACK_SPEED.setSyncable(true)}), so it is the server's value. Non-players read 1.
     */
    public static float recharge(LivingEntity e, float partialTick) {
        if (!(e instanceof Player player)) return 1F;
        if (player == Minecraft.getInstance().player) return player.getAttackStrengthScale(partialTick);
        int id = e.getId();
        if (e.swinging) {
            long begun = e.tickCount - e.swingTime;
            if (begun > SWING_AT.get(id)) {
                if (SWING_AT.size() > MAP_CAP) SWING_AT.clear();
                SWING_AT.put(id, begun);
            }
        }
        long last = StrikeLocal.lastRestart(STRIKE_AT.get(id), SWING_AT.get(id));
        if (last < -1_000_000L) return 1F; // nothing seen: charged
        return StrikeLocal.remote(e.tickCount + partialTick - last, e.getAttributeValue(Attributes.ATTACK_SPEED));
    }
}
