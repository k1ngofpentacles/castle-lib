package dev.movingcastle.castlelib.combat.moveset;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.movingcastle.castlelib.combat.hitstun.HitTier;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * One weapon moveset, read from {@code data/<ns>/castlelib/movesets/<name>.json} (design: docs/design/castle-lib-combat.md
 * section 4). The {@link #id} is the file id ({@code <ns>:<name>}); it is not in the JSON. Every number in the shipped
 * files is a GUESS (design section 7 cards); the files are the one place they live.
 *
 * @param id           the file id
 * @param items        item ids and {@code #tag} references this moveset covers
 * @param priority     higher wins among matches of the same kind (id matches always beat tag matches)
 * @param damage       multiplier on a player's melee damage with the item (and on its sweep hits)
 * @param poiseDamage  poise damage of a hit; empty: {@code CombatHooks.defaultPoiseDamage}
 * @param sweep        the sweep arc that replaces vanilla's sweep for this item; empty: vanilla's sweep is left alone
 * @param windows      timing windows; empty: no perfect block window from the moveset
 * @param kind         a free label for later readers (the rig, look work): {@code sword}, {@code axe}, ...
 * @param tier         the hit tier of a normal hit (hitstun council); empty: the item tag, then the damage bands
 * @param tiers        optional tiers per attack kind (crit, sprint hit, mace smash)
 * @param reserveCost  physiology: reserve a swing spends (§3.5); empty: the tier's default ({@code PhysiologyEvents.tierCost})
 * @param strainShare  physiology: share of an uncovered cost that goes to strain (default 1)
 */
public record Moveset(ResourceLocation id, List<ItemRef> items, int priority, double damage, Optional<Double> poiseDamage,
                      Optional<Sweep> sweep, Optional<Windows> windows, String kind, Optional<HitTier> tier,
                      Optional<Tiers> tiers, Optional<Double> reserveCost, double strainShare) {

    /** Placeholder id while decoding; {@link Movesets} replaces it with the file id. */
    public static final ResourceLocation UNNAMED = ResourceLocation.fromNamespaceAndPath("castlelib", "unnamed");

    public static final Codec<Moveset> CODEC = RecordCodecBuilder.create(i -> i.group(
            ItemRef.CODEC.listOf().fieldOf("items").forGetter(Moveset::items),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(Moveset::priority),
            Codec.doubleRange(0.0, 100.0).optionalFieldOf("damage", 1.0).forGetter(Moveset::damage),
            Codec.doubleRange(0.0, 1000.0).optionalFieldOf("poise_damage").forGetter(Moveset::poiseDamage),
            Sweep.CODEC.optionalFieldOf("sweep").forGetter(Moveset::sweep),
            Windows.CODEC.optionalFieldOf("windows").forGetter(Moveset::windows),
            Codec.STRING.optionalFieldOf("kind", "melee").forGetter(Moveset::kind),
            HitTier.CODEC.optionalFieldOf("tier").forGetter(Moveset::tier),
            Tiers.CODEC.optionalFieldOf("tiers").forGetter(Moveset::tiers),
            // physiology fields are lenient: a bad value is ignored (the default applies), never the whole file
            Codec.doubleRange(0.0, 10.0).lenientOptionalFieldOf("reserve_cost").forGetter(Moveset::reserveCost),
            Codec.doubleRange(0.0, 10.0).lenientOptionalFieldOf("strain_share", 1.0).forGetter(Moveset::strainShare)
    ).apply(i, (items, priority, damage, poise, sweep, windows, kind, tier, tiers, reserveCost, strainShare)
            -> new Moveset(UNNAMED, List.copyOf(items), priority, damage, poise, sweep, windows, kind, tier, tiers,
                    reserveCost, strainShare)));

    public Moveset withId(ResourceLocation newId) {
        return new Moveset(newId, items, priority, damage, poiseDamage, sweep, windows, kind, tier, tiers, reserveCost,
                strainShare);
    }

    /**
     * Tiers per attack kind, each optional (an absent kind uses {@link #tier}). What vanilla tells apart inside
     * {@code Player.attack}: {@code charged} = a critical hit (NeoForge's {@code CriticalHitEvent} result), {@code sprint}
     * = a sprinting hit at full charge (the knockback hit), {@code smash} = {@code MaceItem.canSmashAttack}.
     */
    public record Tiers(Optional<HitTier> charged, Optional<HitTier> sprint, Optional<HitTier> smash) {
        public static final Codec<Tiers> CODEC = RecordCodecBuilder.create(i -> i.group(
                HitTier.CODEC.optionalFieldOf("charged").forGetter(Tiers::charged),
                HitTier.CODEC.optionalFieldOf("sprint").forGetter(Tiers::sprint),
                HitTier.CODEC.optionalFieldOf("smash").forGetter(Tiers::smash)
        ).apply(i, Tiers::new));
    }

    /** The perfect block window in ticks, or -1 when the moveset names none. */
    public int perfectBlockTicks() {
        return windows.map(Windows::perfectBlockTicks).orElse(-1);
    }

    /**
     * The sweep arc: up to {@code targets} other living entities within {@code reach} blocks of the attacker and within
     * {@code arcDeg / 2} degrees either side of where the attacker faces (horizontal).
     */
    public record Sweep(double arcDeg, double reach, int targets) {
        public static final Codec<Sweep> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.doubleRange(0.0, 360.0).fieldOf("arc_deg").forGetter(Sweep::arcDeg),
                Codec.doubleRange(0.0, 16.0).fieldOf("reach").forGetter(Sweep::reach),
                Codec.intRange(0, 64).fieldOf("targets").forGetter(Sweep::targets)
        ).apply(i, Sweep::new));
    }

    /** Timing windows; read by part 1 (combat/window) through {@link Movesets#perfectBlockTicks}. */
    public record Windows(int perfectBlockTicks) {
        public static final Codec<Windows> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(0, 200).fieldOf("perfect_block_ticks").forGetter(Windows::perfectBlockTicks)
        ).apply(i, Windows::new));
    }

    /** An entry of {@code items}: an item id, or a tag written {@code #ns:path}. */
    public record ItemRef(ResourceLocation id, boolean tag) {
        public static final Codec<ItemRef> CODEC = Codec.STRING.comapFlatMap(ItemRef::read, ItemRef::toString);

        static DataResult<ItemRef> read(String s) {
            boolean isTag = s.startsWith("#");
            return ResourceLocation.read(isTag ? s.substring(1) : s).map(rl -> new ItemRef(rl, isTag));
        }

        public TagKey<Item> tagKey() {
            return TagKey.create(Registries.ITEM, id);
        }

        @Override
        public String toString() {
            return tag ? "#" + id : id.toString();
        }
    }
}
