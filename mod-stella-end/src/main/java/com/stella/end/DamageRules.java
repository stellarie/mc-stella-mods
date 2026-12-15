package com.stella.end;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Every change this mod makes to a blow before it lands: the roost and the crystals ease the dragon's damage taken, the
 * draconic blade adds to the damage a mob of the End takes from it, a refined withering arm hits harder, and End raid
 * bosses enforce Sovereign-tier per-hit caps and rolling 1-second burst dampening.
 */
public final class DamageRules {
	/** Maximum share of Max HP a single damage instance may deal to an End raid boss. */
	public static final float BOSS_SINGLE_HIT_CAP_RATIO = 0.035F;
	/** Rolling 1-second (20-tick) damage ceiling as a share of Max HP before rapid multi-hit dampening kicks in. */
	public static final float BOSS_BURST_CEILING_RATIO = 0.08F;
	public static final long BOSS_BURST_WINDOW_TICKS = 20L;
	/** Damage above the rolling 1-second ceiling is dampened to this fraction. */
	public static final float BOSS_BURST_OVERFLOW_SCALE = 0.15F;
	/** Bonus damage multiplier applied by End boss AoE/nova attacks against summoned mobs targeting them. */
	public static final float ANTI_SUMMON_MULTIPLIER = 2.5F;

	private record HitRecord(long tick, float amount) {
	}

	private static final Map<UUID, Deque<HitRecord>> BOSS_BURST_HISTORY = new HashMap<>();

	private DamageRules() {
	}

	public static void reset() {
		BOSS_BURST_HISTORY.clear();
	}

	public static boolean isEndBoss(final LivingEntity entity) {
		return entity instanceof EnderDragon || UndeadSovereign.is(entity) || WitherKnights.is(entity);
	}

	public static float scale(final LivingEntity victim, final DamageSource source, final float amount) {
		float result = amount;
		if (victim instanceof EnderDragon dragon) {
			DragonState state = EndDragons.state(dragon);
			if (state != null) {
				if (state.mode() == DragonState.Mode.ROOST) {
					result *= DragonRules.ROOST_DAMAGE;
				}
				result *= DragonRules.damageTakenMultiplier(state.buffs());
			}
		}
		if (victim instanceof Mob && victim.level().dimension().equals(Level.END) && source.getEntity() instanceof LivingEntity attacker
			&& source.getDirectEntity() == attacker && attacker.getMainHandItem().is(DraconicGear.item(DraconicGear.BLADE))) {
			result *= 1.0F + (float) DraconicGear.END_BONUS;
		}
		result = WitheringArms.scale(victim, source, result);
		if (result > 0.0F && isEndBoss(victim) && !source.is(DamageTypes.GENERIC_KILL) && !source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
			result = applyBossDamageCap(victim, result);
		}
		return result;
	}

	private static float applyBossDamageCap(final LivingEntity boss, final float incoming) {
		float maxHp = boss.getMaxHealth();
		if (maxHp <= 0.0F) {
			return incoming;
		}
		float perHitCap = maxHp * BOSS_SINGLE_HIT_CAP_RATIO;
		float capped = Math.min(incoming, perHitCap);
		long now = boss.level() instanceof ServerLevel sl ? sl.getServer().getTickCount() : boss.level().getGameTime();
		Deque<HitRecord> history = BOSS_BURST_HISTORY.computeIfAbsent(boss.getUUID(), ignored -> new ArrayDeque<>());
		while (!history.isEmpty() && now - history.peekFirst().tick() >= BOSS_BURST_WINDOW_TICKS) {
			history.pollFirst();
		}
		float windowTotal = 0.0F;
		for (HitRecord record : history) {
			windowTotal += record.amount();
		}
		float ceiling = maxHp * BOSS_BURST_CEILING_RATIO;
		float allowed;
		if (windowTotal + capped <= ceiling) {
			allowed = capped;
		} else if (windowTotal < ceiling) {
			float remaining = ceiling - windowTotal;
			float overflow = capped - remaining;
			allowed = remaining + overflow * BOSS_BURST_OVERFLOW_SCALE;
		} else {
			allowed = capped * BOSS_BURST_OVERFLOW_SCALE;
		}
		history.addLast(new HitRecord(now, allowed));
		return allowed;
	}

	/**
	 * Applies 2.5x anti-summon AoE pressure (bonus damage and radial knockback) to nearby summoned mobs targeting the boss.
	 */
	public static void applyAntiSummonAoE(final ServerLevel level, final LivingEntity boss, final Vec3 center, final double radius,
			final float baseDamage, final double knockback) {
		AABB box = new AABB(center.x - radius, center.y - radius, center.z - radius,
			center.x + radius, center.y + radius, center.z + radius);
		float summonDamage = baseDamage * ANTI_SUMMON_MULTIPLIER;
		DamageSource source = level.damageSources().mobAttack(boss);
		for (Mob mob : level.getEntitiesOfClass(Mob.class, box, candidate -> candidate != boss && candidate.isAlive()
				&& !Factions.sameSide(boss, candidate) && !candidate.entityTags().contains(EndDragons.SIDE_TAG)
				&& candidate.getTarget() == boss)) {
			if (mob.position().distanceToSqr(center) > radius * radius) {
				continue;
			}
			mob.hurtServer(level, source, summonDamage);
			double dx = mob.getX() - center.x;
			double dz = mob.getZ() - center.z;
			double dist = Math.hypot(dx, dz);
			double ux = dist < 1.0E-3 ? 1.0 : dx / dist;
			double uz = dist < 1.0E-3 ? 0.0 : dz / dist;
			Vec3 vel = mob.getDeltaMovement();
			mob.setDeltaMovement(vel.x + ux * knockback, Math.min(vel.y + 0.35, 0.65), vel.z + uz * knockback);
			mob.needsSync = true;
		}
	}
}
