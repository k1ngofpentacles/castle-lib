package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.registries.DeferredHolder;

/** The five built-in conditions, registered by {@link CastRegistries}. */
public final class CastConditions {
    private CastConditions() {}

    public static final DeferredHolder<CastConditionType<?>, CastConditionType<TargetWithin>> TARGET_WITHIN =
            CastRegistries.CONDITION_REGISTER.register("target_within", () -> new CastConditionType<>(TargetWithin.CODEC));
    public static final DeferredHolder<CastConditionType<?>, CastConditionType<TargetBeyond>> TARGET_BEYOND =
            CastRegistries.CONDITION_REGISTER.register("target_beyond", () -> new CastConditionType<>(TargetBeyond.CODEC));
    public static final DeferredHolder<CastConditionType<?>, CastConditionType<SelfHealthBelow>> SELF_HEALTH_BELOW =
            CastRegistries.CONDITION_REGISTER.register("self_health_below", () -> new CastConditionType<>(SelfHealthBelow.CODEC));
    public static final DeferredHolder<CastConditionType<?>, CastConditionType<AllyHurtWithin>> ALLY_HURT_WITHIN =
            CastRegistries.CONDITION_REGISTER.register("ally_hurt_within", () -> new CastConditionType<>(AllyHurtWithin.CODEC));
    public static final DeferredHolder<CastConditionType<?>, CastConditionType<Flag>> FLAG =
            CastRegistries.CONDITION_REGISTER.register("flag", () -> new CastConditionType<>(Flag.CODEC));

    /** {distance}: the target is within distance blocks. */
    public record TargetWithin(double distance) implements CastCondition {
        public static final MapCodec<TargetWithin> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.fieldOf("distance").forGetter(TargetWithin::distance)).apply(i, TargetWithin::new));

        @Override public CastConditionType<?> type() { return TARGET_WITHIN.get(); }

        @Override public boolean test(Mob mob, LivingEntity target) {
            return mob.distanceToSqr(target) <= distance * distance;
        }
    }

    /** {distance}: the target is farther than distance blocks. */
    public record TargetBeyond(double distance) implements CastCondition {
        public static final MapCodec<TargetBeyond> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.fieldOf("distance").forGetter(TargetBeyond::distance)).apply(i, TargetBeyond::new));

        @Override public CastConditionType<?> type() { return TARGET_BEYOND.get(); }

        @Override public boolean test(Mob mob, LivingEntity target) {
            return mob.distanceToSqr(target) > distance * distance;
        }
    }

    /** {fraction}: the caster's health is below fraction of its maximum. */
    public record SelfHealthBelow(float fraction) implements CastCondition {
        public static final MapCodec<SelfHealthBelow> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.FLOAT.fieldOf("fraction").forGetter(SelfHealthBelow::fraction)).apply(i, SelfHealthBelow::new));

        @Override public CastConditionType<?> type() { return SELF_HEALTH_BELOW.get(); }

        @Override public boolean test(Mob mob, LivingEntity target) {
            return mob.getHealth() < mob.getMaxHealth() * fraction;
        }
    }

    /** {distance, fraction}: another mob of the same entity type (so the same kit) within distance is below fraction of its health. */
    public record AllyHurtWithin(double distance, float fraction) implements CastCondition {
        public static final MapCodec<AllyHurtWithin> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.fieldOf("distance").forGetter(AllyHurtWithin::distance),
                Codec.FLOAT.fieldOf("fraction").forGetter(AllyHurtWithin::fraction)).apply(i, AllyHurtWithin::new));

        @Override public CastConditionType<?> type() { return ALLY_HURT_WITHIN.get(); }

        @Override public boolean test(Mob mob, LivingEntity target) {
            AABB box = mob.getBoundingBox().inflate(distance);
            return !mob.level().getEntitiesOfClass(Mob.class, box,
                    o -> o != mob && o.isAlive() && o.getType() == mob.getType()
                            && o.getHealth() < o.getMaxHealth() * fraction
                            && o.distanceToSqr(mob) <= distance * distance).isEmpty();
        }
    }

    /** {flag}: {@link CastKits#hasFlag}. Other mods set flags, e.g. "concilium:blocking". */
    public record Flag(String flag) implements CastCondition {
        public static final MapCodec<Flag> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("flag").forGetter(Flag::flag)).apply(i, Flag::new));

        @Override public CastConditionType<?> type() { return FLAG.get(); }

        @Override public boolean test(Mob mob, LivingEntity target) {
            return CastKits.hasFlag(mob, flag);
        }
    }
}
