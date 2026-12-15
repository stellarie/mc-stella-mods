package com.stella.tower;

import com.stella.tower.colosseum.BossTelegraphPayload;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Dedicated server-side encounter controller for the Ember Tyrant fallback boss.
 * <p>
 * Drives a strict three-move cycle: {@link Move#FIRE_RING}, {@link Move#MARKED_PILLARS},
 * and {@link Move#CHARGING_SLAM}. Each move telegraphs its footprint or direction before
 * resolving damage so players can avoid it. Encounter state is keyed by entity UUID and
 * cleared on death, removal, unload, or server shutdown.
 */
public final class EmberTyrantCombat {
	public static final String TELEGRAPH_TAG = "mod-stella-tower.ember_tyrant_telegraph";
	public static final String CHARGING_TAG = "mod-stella-tower.ember_tyrant_charging";

	public static final int INITIAL_DELAY_TICKS = 10;
	public static final int COOLDOWN_TICKS = 20;
	public static final int WARNING_INTERVAL_TICKS = 4;
	public static final double ENGAGE_RANGE = 20.0;
	public static final double ENCOUNTER_BOUNDARY_RADIUS = 16.0;
	public static final float MIN_ATTACK_DAMAGE = 6.0F;

	public static final int RING_TELEGRAPH_TICKS = 20;
	public static final double RING_INNER_RADIUS = 2.5;
	public static final double RING_OUTER_RADIUS = 6.0;
	public static final double RING_HEIGHT = 3.0;
	public static final float RING_DAMAGE_SCALE = 1.25F;

	public static final int PILLAR_TELEGRAPH_TICKS = 20;
	public static final double PILLAR_RADIUS = 1.75;
	public static final double PILLAR_HEIGHT = 4.0;
	public static final double PILLAR_SPREAD = 4.0;
	public static final float PILLAR_DAMAGE_SCALE = 1.30F;

	public static final int CHARGE_TELEGRAPH_TICKS = 20;
	public static final int CHARGE_MAX_TICKS = 10;
	public static final double CHARGE_STEP_DISTANCE = 1.0;
	public static final double CHARGE_MAX_DISTANCE = 10.0;
	public static final double CHARGE_COLLISION_RADIUS = 1.75;
	public static final double SLAM_RADIUS = 3.0;
	public static final double SLAM_HEIGHT = 3.0;
	public static final float SLAM_DAMAGE_SCALE = 1.40F;

	private static final Map<UUID, Encounter> ENCOUNTERS = new ConcurrentHashMap<>();

	private EmberTyrantCombat() {
	}

	/** The three moves of the Ember Tyrant in strict cycle order. */
	public enum Move {
		FIRE_RING,
		MARKED_PILLARS,
		CHARGING_SLAM;

		public Move next() {
			return switch (this) {
				case FIRE_RING -> MARKED_PILLARS;
				case MARKED_PILLARS -> CHARGING_SLAM;
				case CHARGING_SLAM -> FIRE_RING;
			};
		}
	}

	/** Read-only view of an active Ember Tyrant encounter's state. */
	public record EncounterSnapshot(
		Vec3 anchorPos,
		boolean telegraphing,
		int telegraphTicks,
		boolean charging,
		Move nextMove,
		@Nullable Move activeMove,
		@Nullable Vec3 lockedRingCenter,
		List<Vec3> lockedPillars,
		@Nullable Vec3 lockedChargeOrigin,
		@Nullable Vec3 lockedChargeDirection,
		List<Move> completedMoves
	) {
	}

	private static final class Encounter {
		final UUID id;
		final ResourceKey<Level> dimension;
		final Vec3 anchorPos;
		int cooldownTicks = INITIAL_DELAY_TICKS;
		int telegraphTicks;
		boolean charging;
		int chargeTicksRemaining;
		double chargeDistanceTraveled;
		boolean slamResolved;
		Move nextMove = Move.FIRE_RING;
		@Nullable Move activeMove;
		@Nullable Vec3 lockedRingCenter;
		List<Vec3> lockedPillars = List.of();
		@Nullable Vec3 lockedChargeOrigin;
		@Nullable Vec3 lockedChargeDirection;
		final List<Move> completedMoves = new ArrayList<>();

		Encounter(final UUID id, final ResourceKey<Level> dimension, final Vec3 anchorPos) {
			this.id = id;
			this.dimension = dimension;
			this.anchorPos = anchorPos;
		}

		EncounterSnapshot snapshot() {
			return new EncounterSnapshot(
				this.anchorPos,
				this.telegraphTicks > 0,
				this.telegraphTicks,
				this.charging,
				this.nextMove,
				this.activeMove,
				this.lockedRingCenter,
				List.copyOf(this.lockedPillars),
				this.lockedChargeOrigin,
				this.lockedChargeDirection,
				List.copyOf(this.completedMoves)
			);
		}

		void clearActiveMove() {
			this.telegraphTicks = 0;
			this.charging = false;
			this.chargeTicksRemaining = 0;
			this.chargeDistanceTraveled = 0.0;
			this.slamResolved = false;
			this.activeMove = null;
			this.lockedRingCenter = null;
			this.lockedPillars = List.of();
			this.lockedChargeOrigin = null;
			this.lockedChargeDirection = null;
		}
	}

	/** Whether an entity is an Ember Tyrant managed by this controller. */
	public static boolean isTyrant(final Entity entity) {
		return entity instanceof Mob && entity.entityTags().contains(TowerBosses.TYRANT_TAG);
	}

	/** Begins tracking an Ember Tyrant if it is alive and tagged. */
	public static boolean track(final Entity entity) {
		if (!(entity instanceof Mob mob) || !mob.isAlive() || mob.isRemoved()
				|| !(mob.level() instanceof ServerLevel level) || !isTyrant(mob)) {
			return false;
		}
		ENCOUNTERS.computeIfAbsent(mob.getUUID(), id -> new Encounter(id, level.dimension(), mob.position()));
		return true;
	}

	/** Removes encounter state for an entity and clears transient combat tags. */
	public static void untrack(final Entity entity) {
		ENCOUNTERS.remove(entity.getUUID());
		entity.removeTag(TELEGRAPH_TAG);
		entity.removeTag(CHARGING_TAG);
	}

	/** Clears all tracked Ember Tyrant encounters (e.g. on server shutdown). */
	public static void clearAll() {
		ENCOUNTERS.clear();
	}

	public static boolean isTracked(final Mob mob) {
		return ENCOUNTERS.containsKey(mob.getUUID());
	}

	public static boolean isTracked(final UUID id) {
		return ENCOUNTERS.containsKey(id);
	}

	public static int activeCount() {
		return ENCOUNTERS.size();
	}

	public static @Nullable EncounterSnapshot snapshotOf(final Mob mob) {
		Encounter encounter = ENCOUNTERS.get(mob.getUUID());
		return encounter == null ? null : encounter.snapshot();
	}

	/** Advances all tracked Ember Tyrant encounters by one server tick. */
	static void tick(final MinecraftServer server) {
		if (ENCOUNTERS.isEmpty()) {
			return;
		}
		for (Map.Entry<UUID, Encounter> entry : List.copyOf(ENCOUNTERS.entrySet())) {
			Encounter encounter = entry.getValue();
			ServerLevel level = server.getLevel(encounter.dimension);
			if (level == null) {
				ENCOUNTERS.remove(entry.getKey());
				continue;
			}
			Entity found = level.getEntity(encounter.id);
			if (!(found instanceof Mob mob) || !mob.isAlive() || mob.isRemoved() || !isTyrant(mob)) {
				ENCOUNTERS.remove(entry.getKey());
				if (found != null) {
					found.removeTag(TELEGRAPH_TAG);
					found.removeTag(CHARGING_TAG);
				}
				continue;
			}
			tickEncounter(level, mob, encounter);
		}
	}

	private static void tickEncounter(final ServerLevel level, final Mob mob, final Encounter encounter) {
		if (encounter.charging) {
			tickCharge(level, mob, encounter);
			return;
		}

		if (encounter.telegraphTicks > 0) {
			if (encounter.activeMove == Move.CHARGING_SLAM) {
				mob.getNavigation().stop();
				mob.setDeltaMovement(Vec3.ZERO);
				if (encounter.lockedChargeOrigin != null) {
					mob.setPos(encounter.lockedChargeOrigin.x, mob.getY(), encounter.lockedChargeOrigin.z);
				}
			}
			encounter.telegraphTicks--;
			if (encounter.telegraphTicks > 0 && encounter.telegraphTicks % WARNING_INTERVAL_TICKS == 0) {
				emitTelegraphWarning(level, encounter);
			}
			if (encounter.telegraphTicks == 0) {
				finishTelegraph(level, mob, encounter);
			}
			return;
		}

		if (encounter.cooldownTicks > 0) {
			encounter.cooldownTicks--;
			return;
		}

		LivingEntity target = mob.getTarget();
		if (target == null || !target.isAlive() || target.level() != level) {
			return;
		}
		if (mob.distanceToSqr(target) > ENGAGE_RANGE * ENGAGE_RANGE) {
			return;
		}

		startMove(level, mob, target, encounter);
	}

	private static void startMove(final ServerLevel level, final Mob mob, final LivingEntity target, final Encounter encounter) {
		Move move = encounter.nextMove;
		encounter.activeMove = move;
		mob.addTag(TELEGRAPH_TAG);

		switch (move) {
			case FIRE_RING -> {
				encounter.lockedRingCenter = mob.position();
				encounter.telegraphTicks = RING_TELEGRAPH_TICKS;
				BossTelegraphPayload.sendToNearby(
					level,
					BossTelegraphPayload.SHAPE_CIRCLE,
					encounter.lockedRingCenter,
					0.0F,
					(float) RING_OUTER_RADIUS,
					0.0F,
					0xFF7B1A,
					RING_TELEGRAPH_TICKS,
					6,
					mob.getId()
				);
			}
			case MARKED_PILLARS -> {
				encounter.lockedPillars = freezePillarPositions(target.position());
				encounter.telegraphTicks = PILLAR_TELEGRAPH_TICKS;
				for (Vec3 pillar : encounter.lockedPillars) {
					BossTelegraphPayload.sendToNearby(
						level,
						BossTelegraphPayload.SHAPE_CIRCLE,
						pillar,
						0.0F,
						(float) PILLAR_RADIUS,
						0.0F,
						0xFF7B1A,
						PILLAR_TELEGRAPH_TICKS,
						6,
						mob.getId()
					);
				}
			}
			case CHARGING_SLAM -> {
				Vec3 origin = mob.position();
				Vec3 delta = new Vec3(target.getX() - origin.x, 0.0, target.getZ() - origin.z);
				Vec3 dir = delta.lengthSqr() > 1.0E-4 ? delta.normalize() : horizontalLook(mob);
				encounter.lockedChargeOrigin = origin;
				encounter.lockedChargeDirection = dir;
				encounter.slamResolved = false;
				encounter.telegraphTicks = CHARGE_TELEGRAPH_TICKS;
				mob.getNavigation().stop();
				mob.setDeltaMovement(Vec3.ZERO);
				BossTelegraphPayload.sendToNearby(
					level,
					BossTelegraphPayload.SHAPE_CORRIDOR,
					origin,
					BossTelegraphPayload.yawFromDirection(dir),
					(float) CHARGE_MAX_DISTANCE,
					(float) (CHARGE_COLLISION_RADIUS * 2.0),
					0xE0B040,
					CHARGE_TELEGRAPH_TICKS,
					CHARGE_MAX_TICKS,
					mob.getId()
				);
			}
		}
		emitTelegraphWarning(level, encounter);
	}

	private static void emitTelegraphWarning(final ServerLevel level, final Encounter encounter) {
		Move move = encounter.activeMove;
		if (move == null) {
			return;
		}
		switch (move) {
			case FIRE_RING -> {
				Vec3 center = encounter.lockedRingCenter;
				if (center != null) {
					emitRingParticles(level, center, RING_INNER_RADIUS);
					emitRingParticles(level, center, RING_OUTER_RADIUS);
				}
			}
			case MARKED_PILLARS -> {
				for (Vec3 pillar : encounter.lockedPillars) {
					emitPillarWarning(level, pillar);
				}
			}
			case CHARGING_SLAM -> {
				Vec3 origin = encounter.lockedChargeOrigin;
				Vec3 dir = encounter.lockedChargeDirection;
				if (origin != null && dir != null) {
					emitChargeWarning(level, origin, dir);
				}
			}
		}
	}

	private static void finishTelegraph(final ServerLevel level, final Mob mob, final Encounter encounter) {
		mob.removeTag(TELEGRAPH_TAG);
		Move move = encounter.activeMove != null ? encounter.activeMove : encounter.nextMove;
		switch (move) {
			case FIRE_RING -> {
				Vec3 center = encounter.lockedRingCenter;
				if (center != null) {
					resolveFireRing(level, mob, center);
				}
				completeMove(encounter, Move.FIRE_RING);
			}
			case MARKED_PILLARS -> {
				List<Vec3> pillars = encounter.lockedPillars;
				if (!pillars.isEmpty()) {
					resolveMarkedPillars(level, mob, pillars);
				}
				completeMove(encounter, Move.MARKED_PILLARS);
			}
			case CHARGING_SLAM -> {
				encounter.charging = true;
				encounter.chargeTicksRemaining = CHARGE_MAX_TICKS;
				encounter.chargeDistanceTraveled = 0.0;
				encounter.slamResolved = false;
				mob.addTag(CHARGING_TAG);
			}
		}
	}

	private static void tickCharge(final ServerLevel level, final Mob mob, final Encounter encounter) {
		Vec3 dir = encounter.lockedChargeDirection;
		if (dir == null || encounter.chargeTicksRemaining <= 0) {
			finishChargeWithSlam(level, mob, encounter);
			return;
		}

		Vec3 current = mob.position();
		Vec3 step = dir.scale(CHARGE_STEP_DISTANCE);
		Vec3 next = current.add(step.x, 0.0, step.z);

		boolean exceedsChargeDistance = encounter.chargeDistanceTraveled + CHARGE_STEP_DISTANCE > CHARGE_MAX_DISTANCE;
		boolean exceedsBoundary = !insideBoundary(next, encounter.anchorPos, ENCOUNTER_BOUNDARY_RADIUS);
		boolean blockedBySolid = isPathBlocked(level, mob, step, next);

		if (exceedsChargeDistance || exceedsBoundary || blockedBySolid) {
			finishChargeWithSlam(level, mob, encounter);
			return;
		}

		mob.setPos(next.x, current.y, next.z);
		mob.setDeltaMovement(Vec3.ZERO);
		encounter.chargeDistanceTraveled += CHARGE_STEP_DISTANCE;
		encounter.chargeTicksRemaining--;
		level.sendParticles(ParticleTypes.FLAME, next.x, next.y + 0.5, next.z, 6, 0.35, 0.25, 0.35, 0.03);

		boolean hitTarget = !targetsInRadius(level, mob, next, CHARGE_COLLISION_RADIUS, SLAM_HEIGHT).isEmpty();
		if (hitTarget || encounter.chargeTicksRemaining <= 0 || encounter.chargeDistanceTraveled >= CHARGE_MAX_DISTANCE) {
			finishChargeWithSlam(level, mob, encounter);
		}
	}

	private static void finishChargeWithSlam(final ServerLevel level, final Mob mob, final Encounter encounter) {
		mob.removeTag(CHARGING_TAG);
		if (!encounter.slamResolved) {
			encounter.slamResolved = true;
			resolveSlam(level, mob, mob.position());
		}
		completeMove(encounter, Move.CHARGING_SLAM);
	}

	private static void completeMove(final Encounter encounter, final Move completed) {
		encounter.completedMoves.add(completed);
		encounter.nextMove = completed.next();
		encounter.clearActiveMove();
		encounter.cooldownTicks = COOLDOWN_TICKS;
	}

	/** Whether a horizontal position lies within the fire ring's damage annulus. */
	public static boolean insideAnnulus(final Vec3 point, final Vec3 center, final double innerRadius,
			final double outerRadius, final double height) {
		double dx = point.x - center.x;
		double dz = point.z - center.z;
		double distSq = dx * dx + dz * dz;
		double dy = Math.abs(point.y - center.y);
		return distSq >= (innerRadius * innerRadius) && distSq <= (outerRadius * outerRadius) && dy <= height;
	}

	/** Whether a horizontal position stays within the encounter's boundary radius. */
	public static boolean insideBoundary(final Vec3 point, final Vec3 anchor, final double boundaryRadius) {
		double dx = point.x - anchor.x;
		double dz = point.z - anchor.z;
		return (dx * dx + dz * dz) <= (boundaryRadius * boundaryRadius);
	}

	private static List<Vec3> freezePillarPositions(final Vec3 targetPos) {
		return List.of(
			targetPos,
			targetPos.add(PILLAR_SPREAD, 0.0, 0.0),
			targetPos.add(-PILLAR_SPREAD, 0.0, 0.0),
			targetPos.add(0.0, 0.0, PILLAR_SPREAD)
		);
	}

	private static void resolveFireRing(final ServerLevel level, final Mob tyrant, final Vec3 center) {
		emitRingParticles(level, center, (RING_INNER_RADIUS + RING_OUTER_RADIUS) * 0.5);
		level.sendParticles(ParticleTypes.LAVA, center.x, center.y + 0.5, center.z, 16, RING_OUTER_RADIUS * 0.4, 0.25, RING_OUTER_RADIUS * 0.4, 0.06);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			center,
			0.0F,
			(float) RING_OUTER_RADIUS,
			0.0F,
			0xFF7B1A,
			6,
			10,
			BossTelegraphPayload.NO_SOURCE
		);
		float damage = Math.max(MIN_ATTACK_DAMAGE, baseAttackDamage(tyrant) * RING_DAMAGE_SCALE);
		AABB box = new AABB(
			center.x - RING_OUTER_RADIUS, center.y - RING_HEIGHT, center.z - RING_OUTER_RADIUS,
			center.x + RING_OUTER_RADIUS, center.y + RING_HEIGHT, center.z + RING_OUTER_RADIUS
		);
		for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, box, candidate ->
				isDamageableTarget(tyrant, candidate)
					&& insideAnnulus(candidate.position(), center, RING_INNER_RADIUS, RING_OUTER_RADIUS, RING_HEIGHT))) {
			if (victim.hurtServer(level, level.damageSources().mobAttack(tyrant), damage)) {
				victim.igniteForSeconds(TowerBosses.TYRANT_BURN_SECONDS);
			}
		}
	}

	private static void resolveMarkedPillars(final ServerLevel level, final Mob tyrant, final List<Vec3> pillars) {
		float damage = Math.max(MIN_ATTACK_DAMAGE, baseAttackDamage(tyrant) * PILLAR_DAMAGE_SCALE);
		Set<UUID> alreadyHit = new HashSet<>();
		for (Vec3 pillar : pillars) {
			level.sendParticles(ParticleTypes.FLAME, pillar.x, pillar.y + 1.0, pillar.z, 18, 0.4, 1.2, 0.4, 0.08);
			level.sendParticles(ParticleTypes.LAVA, pillar.x, pillar.y + 0.6, pillar.z, 6, 0.3, 0.6, 0.3, 0.05);
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_PILLAR,
				pillar,
				0.0F,
				(float) PILLAR_RADIUS,
				(float) (PILLAR_HEIGHT * 1.4),
				0xFF7B1A,
				4,
				10,
				BossTelegraphPayload.NO_SOURCE
			);
			for (LivingEntity victim : targetsInRadius(level, tyrant, pillar, PILLAR_RADIUS, PILLAR_HEIGHT)) {
				if (alreadyHit.add(victim.getUUID())
						&& victim.hurtServer(level, level.damageSources().mobAttack(tyrant), damage)) {
					victim.igniteForSeconds(TowerBosses.TYRANT_BURN_SECONDS);
				}
			}
		}
	}

	private static void resolveSlam(final ServerLevel level, final Mob tyrant, final Vec3 center) {
		level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y + 0.6, center.z, 6, 0.6, 0.2, 0.6, 0.05);
		level.sendParticles(ParticleTypes.FLAME, center.x, center.y + 0.5, center.z, 20, SLAM_RADIUS * 0.4, 0.3, SLAM_RADIUS * 0.4, 0.08);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_BURST,
			center,
			0.0F,
			(float) SLAM_RADIUS,
			0.0F,
			0xE0B040,
			4,
			8,
			BossTelegraphPayload.NO_SOURCE
		);
		float damage = Math.max(MIN_ATTACK_DAMAGE, baseAttackDamage(tyrant) * SLAM_DAMAGE_SCALE);
		for (LivingEntity victim : targetsInRadius(level, tyrant, center, SLAM_RADIUS, SLAM_HEIGHT)) {
			if (victim.hurtServer(level, level.damageSources().mobAttack(tyrant), damage)) {
				victim.igniteForSeconds(TowerBosses.TYRANT_BURN_SECONDS);
			}
		}
	}

	private static boolean isPathBlocked(final ServerLevel level, final Mob mob, final Vec3 step, final Vec3 nextPos) {
		BlockPos feetPos = BlockPos.containing(nextPos.x, nextPos.y + 0.1, nextPos.z);
		BlockPos bodyPos = feetPos.above();
		if (!level.getBlockState(feetPos).getCollisionShape(level, feetPos).isEmpty()
				|| !level.getBlockState(bodyPos).getCollisionShape(level, bodyPos).isEmpty()) {
			return true;
		}
		return !level.noCollision(mob, mob.getBoundingBox().move(step.x, 0.0, step.z));
	}

	private static List<LivingEntity> targetsInRadius(final ServerLevel level, final Mob tyrant, final Vec3 center,
			final double radius, final double height) {
		AABB box = new AABB(
			center.x - radius, center.y - height, center.z - radius,
			center.x + radius, center.y + height, center.z + radius
		);
		return level.getEntitiesOfClass(LivingEntity.class, box, candidate ->
			isDamageableTarget(tyrant, candidate) && FloorAttacks.insideFootprint(candidate.position(), center, radius, height));
	}

	private static boolean isDamageableTarget(final Mob tyrant, final LivingEntity candidate) {
		if (candidate == tyrant || !candidate.isAlive() || candidate.isSpectator()) {
			return false;
		}
		if (candidate instanceof Player player && player.isCreative()) {
			return false;
		}
		if (TowerMobs.stateOf(candidate) != null && candidate != tyrant.getTarget()) {
			return false;
		}
		return true;
	}

	private static Vec3 horizontalLook(final Mob mob) {
		Vec3 look = mob.getLookAngle();
		Vec3 flat = new Vec3(look.x, 0.0, look.z);
		return flat.lengthSqr() > 1.0E-4 ? flat.normalize() : new Vec3(1.0, 0.0, 0.0);
	}

	private static float baseAttackDamage(final Mob mob) {
		if (mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)) {
			return (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
		}
		return MIN_ATTACK_DAMAGE;
	}

	private static void emitRingParticles(final ServerLevel level, final Vec3 center, final double radius) {
		int points = 16;
		for (int i = 0; i < points; i++) {
			double angle = (Math.PI * 2.0 * i) / points;
			double px = center.x + Math.cos(angle) * radius;
			double pz = center.z + Math.sin(angle) * radius;
			level.sendParticles(ParticleTypes.FLAME, px, center.y + 0.15, pz, 1, 0.04, 0.04, 0.04, 0.01);
		}
	}

	private static void emitPillarWarning(final ServerLevel level, final Vec3 center) {
		for (double y = 0.2; y <= 2.4; y += 0.6) {
			level.sendParticles(ParticleTypes.FLAME, center.x, center.y + y, center.z, 2, 0.2, 0.05, 0.2, 0.01);
		}
	}

	private static void emitChargeWarning(final ServerLevel level, final Vec3 origin, final Vec3 dir) {
		Vec3 side = new Vec3(-dir.z, 0.0, dir.x);
		for (double d = 1.0; d <= CHARGE_MAX_DISTANCE; d += 1.5) {
			Vec3 point = origin.add(dir.scale(d));
			level.sendParticles(ParticleTypes.FLAME, point.x, origin.y + 0.3, point.z, 2, 0.1, 0.05, 0.1, 0.01);
			Vec3 left = point.add(side.scale(CHARGE_COLLISION_RADIUS));
			Vec3 right = point.subtract(side.scale(CHARGE_COLLISION_RADIUS));
			level.sendParticles(ParticleTypes.SMALL_FLAME, left.x, origin.y + 0.2, left.z, 1, 0.04, 0.04, 0.04, 0.01);
			level.sendParticles(ParticleTypes.SMALL_FLAME, right.x, origin.y + 0.2, right.z, 1, 0.04, 0.04, 0.04, 0.01);
		}
		emitRingParticles(level, origin.add(dir.scale(CHARGE_MAX_DISTANCE)), SLAM_RADIUS);
	}
}
