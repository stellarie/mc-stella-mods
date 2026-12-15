package com.stella.mobs.behavior;

import com.stella.mobs.config.CombatRole;
import java.util.Objects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Immutable server-side combat perception vector sampled for a mob and its current target.
 */
public record CombatSituation(
	double mobHealthShare,
	double targetHealthShare,
	double distance,
	int allyCount,
	boolean hasShield,
	boolean ranged,
	boolean hasCover,
	boolean targetChasing
) {
	public static final double ALLY_RADIUS = StanceRules.MORALE_RADIUS;
	private static final double FULL_SHARE = 1.0;

	public CombatSituation {
		mobHealthShare = sanitizeShare(mobHealthShare);
		targetHealthShare = sanitizeShare(targetHealthShare);
		distance = Double.isFinite(distance) && distance >= 0.0 ? distance : 0.0;
		allyCount = Math.max(0, allyCount);
	}

	/**
	 * Samples the current combat situation for {@code mob} fighting {@code target} on the server.
	 */
	public static CombatSituation sample(final Mob mob, final LivingEntity target) {
		Objects.requireNonNull(mob, "mob");
		Objects.requireNonNull(target, "target");

		double mobHealthShare = healthShare(mob);
		double targetHealthShare = target instanceof Player player
			? PlayerReadout.effectiveShare(player, mob)
			: healthShare(target);
		double distance = mob.distanceTo(target);
		int allyCount = countAllies(mob, target);
		boolean hasShield = mob.getMainHandItem().is(Items.SHIELD) || mob.getOffhandItem().is(Items.SHIELD);
		boolean ranged = ReactiveState.get(mob).getRole() == CombatRole.RANGED || mob instanceof RangedAttackMob;
		boolean hasCover = target instanceof Player player && CoverSearch.hidden(mob, player).isPresent();
		boolean targetChasing = isTargetChasing(mob, target, distance);

		return new CombatSituation(
			mobHealthShare,
			targetHealthShare,
			distance,
			allyCount,
			hasShield,
			ranged,
			hasCover,
			targetChasing
		);
	}

	private static double healthShare(final LivingEntity entity) {
		double max = entity.getMaxHealth();
		if (max <= 0.0) {
			return FULL_SHARE;
		}
		return ((double) entity.getHealth() + entity.getAbsorptionAmount()) / max;
	}

	private static double sanitizeShare(final double value) {
		if (!Double.isFinite(value)) {
			return FULL_SHARE;
		}
		return Math.max(0.0, value);
	}

	private static int countAllies(final Mob mob, final LivingEntity target) {
		double radiusSqr = ALLY_RADIUS * ALLY_RADIUS;
		return mob.level().getEntitiesOfClass(
			Monster.class,
			mob.getBoundingBox().inflate(ALLY_RADIUS),
			other -> other != mob && other.isAlive() && other.getTarget() == target && mob.distanceToSqr(other) <= radiusSqr
		).size();
	}

	private static boolean isTargetChasing(final Mob mob, final LivingEntity target, final double distance) {
		if (target instanceof Player player) {
			return PlayerReadout.chasing(player, mob);
		}
		Vec3 toMob = mob.position().subtract(target.position());
		double flat = Math.hypot(toMob.x, toMob.z);
		Vec3 movement = target.getDeltaMovement();
		double toward = flat < 1.0E-6 ? 0.0 : (movement.x * toMob.x + movement.z * toMob.z) / flat;
		return PlayerReadout.chasing(toward, distance);
	}
}
