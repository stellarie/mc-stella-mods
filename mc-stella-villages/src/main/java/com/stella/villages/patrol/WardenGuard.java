package com.stella.villages.patrol;

import com.stella.villages.McStellaVillages;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

/**
 * Wardens of the Bell: combat resilience and formation passives for Village Guards.
 * - Golden Bastion: restores 5% max HP on taking or blocking a hit (80t cooldown per guard).
 * - Hold the Line: 10% damage reduction while another friendly guard is within 8 blocks (non-stacking).
 * - Veteran's Resolve: regenerates 2% max HP/sec after 5s (100t) out of combat.
 */
public final class WardenGuard {
	public static final float GOLDEN_BASTION_HEAL_FRACTION = 0.05F;
	public static final long GOLDEN_BASTION_COOLDOWN_TICKS = 80L;
	public static final float HOLD_THE_LINE_REDUCTION = 0.10F;
	public static final double HOLD_THE_LINE_RANGE = 8.0;
	public static final long OUT_OF_COMBAT_DELAY_TICKS = 100L;
	public static final long RESOLVE_INTERVAL_TICKS = 20L;
	public static final float RESOLVE_HEAL_FRACTION = 0.02F;

	private static final DustParticleOptions ANTIQUE_GOLD_DUST = new DustParticleOptions(0xD4AF37, 1.0F);
	private static final Map<UUID, Long> BASTION_COOLDOWN_UNTIL = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_COMBAT_TICK = new ConcurrentHashMap<>();

	private WardenGuard() {
	}

	public static boolean isGuard(final Mob mob) {
		PatrolState.Role role = PatrolState.role(mob);
		return role == PatrolState.Role.PILLAGER || role == PatrolState.Role.RANGED_GUARD;
	}

	public static void clear() {
		BASTION_COOLDOWN_UNTIL.clear();
		LAST_COMBAT_TICK.clear();
	}

	public static void remove(final UUID id) {
		BASTION_COOLDOWN_UNTIL.remove(id);
		LAST_COMBAT_TICK.remove(id);
	}

	/** Returns 0.10F when the entity is a Village Guard with another friendly guard within 8 blocks. */
	public static float holdTheLineReduction(final LivingEntity victim) {
		if (!(victim instanceof Mob guard) || !isGuard(guard) || !(guard.level() instanceof ServerLevel level)) {
			return 0.0F;
		}
		double rangeSqr = HOLD_THE_LINE_RANGE * HOLD_THE_LINE_RANGE;
		AABB box = guard.getBoundingBox().inflate(HOLD_THE_LINE_RANGE);
		for (Mob other : level.getEntitiesOfClass(Mob.class, box, candidate -> candidate != guard && candidate.isAlive() && isGuard(candidate))) {
			if (guard.distanceToSqr(other) <= rangeSqr) {
				return HOLD_THE_LINE_REDUCTION;
			}
		}
		return 0.0F;
	}

	/** Handles Golden Bastion and combat-timer tracking when any entity takes or blocks damage. */
	public static void onAfterDamage(
		final LivingEntity victim,
		final DamageSource source,
		final float damage,
		final boolean blocked
	) {
		if (!(victim.level() instanceof ServerLevel level)) {
			return;
		}
		long now = PatrolService.levelTick(level);
		if (source.getEntity() instanceof Mob attacker && isGuard(attacker)) {
			LAST_COMBAT_TICK.put(attacker.getUUID(), now);
		}
		if (!(victim instanceof Mob guard) || !isGuard(guard) || !guard.isAlive()) {
			return;
		}
		if (damage <= 0.0F && !blocked) {
			return;
		}
		LAST_COMBAT_TICK.put(guard.getUUID(), now);

		long readyAt = BASTION_COOLDOWN_UNTIL.getOrDefault(guard.getUUID(), 0L);
		if (now < readyAt) {
			return;
		}
		BASTION_COOLDOWN_UNTIL.put(guard.getUUID(), now + GOLDEN_BASTION_COOLDOWN_TICKS);
		float heal = guard.getMaxHealth() * GOLDEN_BASTION_HEAL_FRACTION;
		if (heal > 0.0F) {
			guard.heal(heal);
			level.sendParticles(
				ANTIQUE_GOLD_DUST,
				guard.getX(), guard.getY() + guard.getBbHeight() * 0.6, guard.getZ(),
				6, 0.35, 0.35, 0.35, 0.0
			);
			McStellaVillages.LOGGER.info(
				"[BEHAVIOR] mod={} event=golden_bastion guard={} heal={} blocked={}",
				McStellaVillages.MOD_ID, guard.getUUID(), heal, blocked
			);
		}
	}

	/** Applies Veteran's Resolve out-of-combat regeneration to live Village Guards. */
	public static void tick(final ServerLevel level, final long tick, final Collection<Mob> members) {
		if (tick % RESOLVE_INTERVAL_TICKS != 0L) {
			return;
		}
		for (Mob member : members) {
			if (member.level() != level || !member.isAlive() || !isGuard(member)) {
				continue;
			}
			if (member.getTarget() != null) {
				LAST_COMBAT_TICK.put(member.getUUID(), tick);
				continue;
			}
			long lastCombat = LAST_COMBAT_TICK.getOrDefault(member.getUUID(), 0L);
			if (tick - lastCombat < OUT_OF_COMBAT_DELAY_TICKS) {
				continue;
			}
			if (member.getHealth() < member.getMaxHealth()) {
				member.heal(member.getMaxHealth() * RESOLVE_HEAL_FRACTION);
			}
		}
	}
}
