package dev.movingcastle.castlelib.combat.hitstun;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.annotation.Nullable;

import com.leclowndu93150.thaumaturge.api.casters.FocusCaster;
import com.leclowndu93150.thaumaturge.api.spell.CastStyle;
import com.leclowndu93150.thaumaturge.api.spell.Spell;
import com.leclowndu93150.thaumaturge.api.spell.Spells;
import com.leclowndu93150.thaumaturge.api.spell.event.SpellCastEvent;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Which tier a landed hit is (hitstun council, brief castle-lib-combat-p6 rule 1). Order:
 * <ol>
 * <li>a spell: the attacker is between the host's {@code SpellCastEvent.Pre} and {@code Post} this tick and the damage is
 * not a plain melee type: by cast style (instant medium, charged heavy, channeled tick); a hit while the attacker holds a
 * channel on a caster is a tick too;</li>
 * <li>a projectile: by raw damage (the bands);</li>
 * <li>the main hand item's moveset {@code tier}, with the attack kind's tier from {@code tiers} for players (smash, then
 * crit, then sprint);</li>
 * <li>the item tags {@code castlelib:tier/<name>} (break, heavy, medium, light, tick: first match);</li>
 * <li>the raw damage bands (mobs with no item land here).</li>
 * </ol>
 * Nothing ticks: crits and casts are stamped with the game tick in their own events and read at the hit.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class HitTiers {
    /** The resolved tier and, for a moveset that names its own poise damage, its normal tier (for the poise share). */
    public record Hit(HitTier tier, @Nullable HitTier movesetNormal, @Nullable StunProfile profile) {
        public Hit(HitTier tier, @Nullable HitTier movesetNormal) {
            this(tier, movesetNormal, null);
        }
    }

    private record Cast(long time, CastStyle style) {
    }

    private static final Map<HitTier, TagKey<Item>> TAGS = new java.util.EnumMap<>(HitTier.class);
    /** Tag lookup order: the strongest tier wins. */
    private static final HitTier[] TAG_ORDER = {HitTier.BREAK, HitTier.HEAVY, HitTier.MEDIUM, HitTier.LIGHT, HitTier.TICK};

    static {
        for (HitTier t : HitTier.values()) {
            TAGS.put(t, TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "tier/" + t.id())));
        }
    }

    /** Player UUID -> game tick of its last critical hit (server thread). */
    private static final Map<UUID, Long> CRITS = new HashMap<>();
    /** Caster UUID -> the cast in progress (Pre seen, Post not yet). */
    private static final Map<UUID, Cast> CASTS = new HashMap<>();

    private HitTiers() {
    }

    /** The item tag of {@code tier}: {@code castlelib:tier/<id>}. */
    public static TagKey<Item> tag(HitTier tier) {
        return TAGS.get(tier);
    }

    /** The tier of an item by its tags alone, or null. */
    @Nullable
    public static HitTier tagTier(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        for (HitTier t : TAG_ORDER) {
            if (stack.is(TAGS.get(t))) {
                return t;
            }
        }
        return null;
    }

    /** The tier of a hit on the server: {@code raw} is the damage before invulnerability, armour and absorption. */
    public static Hit resolve(LivingEntity attacker, DamageSource source, double raw, boolean projectile, HitstunRules rules) {
        boolean plainMelee = source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK);
        if (!plainMelee) {
            HitTier spell = spellTier(attacker, rules);
            if (spell != null) {
                return new Hit(spell, null);
            }
        }
        if (projectile) {
            return new Hit(rules.byDamage(raw), null);
        }
        ItemStack item = attacker.getMainHandItem();
        Optional<Moveset> moveset = Movesets.forItem(item);
        HitTier normal = moveset.flatMap(Moveset::tier).orElse(null);
        if (normal == null) {
            normal = tagTier(item);
        }
        if (normal == null) {
            normal = rules.byDamage(raw);
        }
        HitTier movesetNormal = moveset.isPresent() && moveset.get().poiseDamage().isPresent() ? normal : null;
        // lq-393a: the weapon that lands the hit decides its stun (one profile per moveset); a player's bare-hand punch has the
        // bare-hand balance; any other hit with no moveset (a mob's blow, a tag-tier item) keeps the tier path (no profile)
        StunProfile profile = moveset.isPresent() ? StunProfile.of(moveset.get())
                : attacker instanceof Player && item.isEmpty() && source.is(DamageTypes.PLAYER_ATTACK) ? StunProfile.bareHand() : null;
        if (moveset.isPresent() && moveset.get().tiers().isPresent() && attacker instanceof Player player
                && source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() == player) {
            HitTier kind = kindTier(player, moveset.get().tiers().get());
            if (kind != null) {
                return new Hit(kind, movesetNormal, profile);
            }
        }
        return new Hit(normal, movesetNormal, profile);
    }

    /** True when {@code source} is a spell hit by {@code attacker}: a cast in progress or a held channel, not plain melee. */
    public static boolean isSpellHit(LivingEntity attacker, DamageSource source) {
        return !source.is(DamageTypes.PLAYER_ATTACK) && !source.is(DamageTypes.MOB_ATTACK)
                && spellTier(attacker, PoiseData.hitstunRules()) != null;
    }

    /** The smash predicate: the moveset names a smash tier and vanilla's own mace test holds. Shared with the strike wind-up (lq-344 S3a). */
    public static boolean smashes(Player player, Moveset.Tiers tiers) {
        return tiers.smash().isPresent() && MaceItem.canSmashAttack(player);
    }

    /** {@link #smashes} for the player's main-hand moveset (false when it has none or names no tiers). */
    public static boolean smashClick(Player player) {
        Optional<Moveset> m = Movesets.forItem(player.getMainHandItem());
        return m.isPresent() && m.get().tiers().isPresent() && smashes(player, m.get().tiers().get());
    }

    /** smash (mace rule), then crit (this tick), then sprint hit at full charge; null when none applies or none is named. */
    @Nullable
    private static HitTier kindTier(Player player, Moveset.Tiers tiers) {
        if (smashes(player, tiers)) {
            return tiers.smash().get();
        }
        if (tiers.charged().isPresent() && critThisTick(player)) {
            return tiers.charged().get();
        }
        // Player.attack resets the attack strength only after the hit and the sprint after the knockback, so both
        // still read as they were when the swing was decided (Player.java attack, NeoForge 21.1.265)
        if (tiers.sprint().isPresent() && player.isSprinting() && player.getAttackStrengthScale(0.5F) > 0.9F) {
            return tiers.sprint().get();
        }
        return null;
    }

    private static boolean critThisTick(Player player) {
        Long t = CRITS.get(player.getUUID());
        return t != null && t == player.level().getGameTime();
    }

    /** The spell tier when {@code caster} is casting now or holding a channel, else null. */
    @Nullable
    private static HitTier spellTier(LivingEntity caster, HitstunRules rules) {
        Cast c = CASTS.get(caster.getUUID());
        if (c != null && c.time() == caster.level().getGameTime()) {
            return rules.spell(c.style());
        }
        if (caster.isUsingItem() && caster.getUseItem().getItem() instanceof FocusCaster focusCaster) {
            Spell spell = Spells.spellOf(focusCaster.socketedFocus(caster.getUseItem()));
            if (spell != null && spell.style() == CastStyle.CHANNELED) {
                return rules.spell(CastStyle.CHANNELED);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ events

    /** The final crit decision (lowest priority, so other mods' changes count). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCrit(CriticalHitEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        if (event.isCriticalHit()) {
            CRITS.put(player.getUUID(), player.level().getGameTime());
        } else if (!CRITS.isEmpty()) {
            CRITS.remove(player.getUUID());
        }
    }

    /** A cast that will run (lowest priority: a cast refused by another listener is not seen). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCastPre(SpellCastEvent.Pre event) {
        LivingEntity caster = event.caster();
        if (caster.level().isClientSide()) {
            return;
        }
        long now = caster.level().getGameTime();
        if (CASTS.size() > 64) {
            CASTS.values().removeIf(c -> c.time() != now);
        }
        CASTS.put(caster.getUUID(), new Cast(now, event.style()));
    }

    @SubscribeEvent
    public static void onCastPost(SpellCastEvent.Post event) {
        if (!CASTS.isEmpty()) {
            CASTS.remove(event.caster().getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CRITS.remove(event.getEntity().getUUID());
        CASTS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        CRITS.clear();
        CASTS.clear();
    }
}
