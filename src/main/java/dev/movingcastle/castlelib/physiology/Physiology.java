package dev.movingcastle.castlelib.physiology;

import java.util.Objects;

import dev.movingcastle.castlelib.combat.CombatHookEvents;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import dev.movingcastle.castlelib.physiology.modifier.BodyModifiers;
import dev.movingcastle.castlelib.physiology.modifier.BodyStats;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Physiology wiring (build note "Step 2"): the switch, the environment, and the combat feed. Wired from {@code CastleLib}'s
 * constructor. Off ({@code physiology.enabled = false} in {@code castlelib-common.toml}) leaves every hook neutral and
 * writes nothing.
 */
public final class Physiology {
    private static volatile BodyEnvironment environment = BodyEnvironment.NEUTRAL;
    /**
     * Fake players (Create deployers, other machines) have no body: a machine's swing never tires or slows. The one exception
     * is this set of fake-player ids, filled by the pack tests by reflection to drive a NeoForge {@code FakePlayer}. Per id,
     * not a global switch, so tests running in parallel with other fake players (the combat tests) are not touched.
     */
    private static final java.util.Set<java.util.UUID> BODIED_FAKES = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private Physiology() {
    }

    public static void init(IEventBus modBus) {
        Body.ATTACHMENTS.register(modBus);
        BodyStats.init(modBus);
        modBus.addListener(BodyBandPayload::register);
        modBus.addListener(ConsumeBandPayload::register);
        modBus.addListener(Physiology::onCommonSetup);
    }

    /** Whether physiology is switched on (config; true before the config loads). */
    public static boolean enabled() {
        return CastleLibFixes.physiology();
    }

    /** Whether the body applies to this entity: physiology on, a server player, not a machine's fake player. */
    public static boolean applies(LivingEntity e) {
        return e instanceof ServerPlayer p && enabled() && (!(p instanceof FakePlayer) || BODIED_FAKES.contains(p.getUUID()));
    }

    /** Whether band packets go to this player (a fake player has no client). */
    static boolean syncs(ServerPlayer p) {
        return !(p instanceof FakePlayer) && p.connection != null;
    }

    /** The environment (Homeostatic's lane sets it; neutral by default). */
    public static BodyEnvironment environment() {
        return environment;
    }

    public static void setEnvironment(BodyEnvironment env) {
        environment = Objects.requireNonNull(env);
    }

    /** End of every write: band sync on change, the attack-speed modifier, the due clock. */
    static void afterWrite(ServerPlayer player) {
        if (!applies(player)) {
            return;
        }
        BodyView v = Body.sync(player);
        CombatHookEvents.refreshAttackSpeed(player);
        BodyClock.schedule(player, Body.nextDue(player, v));
    }

    private static BodyView view(LivingEntity e) {
        return applies(e) ? Body.read((ServerPlayer) e) : null;
    }

    /**
     * The combat feed (§3.3, §6.3), players only; mobs keep the defaults. Queued after the parallel setup so it runs after
     * the combat parts' own setters (poise's {@code setPoiseMax}).
     */
    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            CombatHooks.setWindowScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.windowScale(v.eff(), v.crash())
                        * BodyModifiers.value((ServerPlayer) e, BodyStats.BLOCK_WINDOW) * BodyAlcohol.windowScale(v.bac());
            });
            CombatHooks.setIframeScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.iframeScale(v.eff())
                        * BodyModifiers.value((ServerPlayer) e, BodyStats.DODGE_IFRAMES) * BodyAlcohol.iframeScale(v.bac());
            });
            CombatHooks.setCooldownScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.cooldownScale(v.eff());
            });
            CombatHooks.setPoiseMax(e -> {
                double base = PoiseData.maxFor(e);
                BodyView v = e instanceof Player ? view(e) : null;
                return v == null ? base : base * BodyMath.poiseMaxScale(v.glycogen(), v.coreSteps())
                        * BodyModifiers.value((ServerPlayer) e, BodyStats.POISE);
            });
            CombatHooks.setPoiseRegainScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.poiseRegainScale(v.eff());
            });
            CombatHooks.setAttackRechargeScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.attackRechargeScale(v.eff());
            });
            CombatHooks.setMeleeDamageScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.meleeDamageScale(v.eff(), v.coreSteps()) * BodyAlcohol.swingScale(v.bac());
            });
            CombatHooks.setDrawTimeScale(e -> {
                BodyView v = view(e);
                return v == null ? 1.0 : BodyMath.drawTimeScale(v.eff());
            });
        });
    }
}
