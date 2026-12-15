package com.stella.mobs.behavior;

import com.stella.mobs.boss.BossTelegraphPayload;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The boss signature abilities. Every path that makes a boss calls install, so a rolled boss and a boss
 * promoted by hand end in the same state, and a second call adds nothing.
 */
public final class BossAbilities {
	/** The shared rank for a goal that claims no flag, so it can never tie with another goal. */
	public static final int FLAGLESS_PRIORITY = 5;

	private BossAbilities() {
	}

	public static void install(final Mob mob) {
		if (!Bosses.isBoss(mob)) {
			return;
		}

		// A boss skeleton's bow is the shared archer goal, which reads the boss flag for its eighteen-arrow volley.
		if (mob.getType() == EntityTypes.SKELETON && !alreadyInstalled(mob, SkeletonVolleyGoal.class)) {
			SkeletonVolleyGoal.install(mob);
		}

		if (mob instanceof PiglinBrute brute && !alreadyInstalled(mob, WarlordRoarGoal.class)) {
			mob.getGoalSelector().addGoal(FLAGLESS_PRIORITY, new WarlordRoarGoal(brute));
		}

		if (mob instanceof Blaze blaze && !alreadyInstalled(mob, RingOfFireGoal.class)) {
			mob.getGoalSelector().addGoal(RingOfFireGoal.PRIORITY, new RingOfFireGoal(blaze));
		}

		if (mob instanceof WitherSkeleton skeleton && !alreadyInstalled(mob, DecayAuraGoal.class)) {
			mob.getGoalSelector().addGoal(FLAGLESS_PRIORITY, new DecayAuraGoal(skeleton));
		}

		if (mob.getType() == EntityTypes.SPIDER && mob instanceof Spider spider
			&& !alreadyInstalled(mob, SpiderWebSlamGoal.class)) {
			mob.getGoalSelector().addGoal(FLAGLESS_PRIORITY, new SpiderWebSlamGoal(spider));
		}

		if (mob.getType() == EntityTypes.ENDERMAN && mob instanceof Enderman enderman
			&& !alreadyInstalled(mob, EndermanBlinkCleaveGoal.class)) {
			mob.getGoalSelector().addGoal(FLAGLESS_PRIORITY, new EndermanBlinkCleaveGoal(enderman));
		}
	}

	/** The ability goals this mob already carries, which is what makes a second install a no-op. */
	public static int copiesOf(final Mob mob, final Class<? extends Goal> type) {
		int copies = 0;

		for (WrappedGoal wrapped : mob.getGoalSelector().getAvailableGoals()) {
			if (type.isInstance(wrapped.getGoal())) {
				copies++;
			}
		}

		return copies;
	}

	private static boolean alreadyInstalled(final Mob mob, final Class<? extends Goal> type) {
		return copiesOf(mob, type) > 0;
	}

	private static boolean isValidTarget(final Mob attacker, final @Nullable LivingEntity target) {
		if (target == null || target == attacker || !target.isAlive() || target.isRemoved()) {
			return false;
		}
		if (target.level() != attacker.level() || !target.isAttackable()) {
			return false;
		}
		if (target instanceof ServerPlayer player && (player.isSpectator() || player.isCreative())) {
			return false;
		}
		return true;
	}

	private static Set<LivingEntity> collectAreaCandidates(
		final ServerLevel level,
		final Mob attacker,
		final Vec3 center,
		final double radius,
		final double verticalTolerance
	) {
		Set<LivingEntity> candidates = new LinkedHashSet<>();
		AABB box = new AABB(
			center.x - radius,
			center.y - verticalTolerance,
			center.z - radius,
			center.x + radius,
			center.y + verticalTolerance,
			center.z + radius
		);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box, entity -> isValidTarget(attacker, entity))) {
			candidates.add(entity);
		}
		// A box query never returns players, so the players are read from the level's own list.
		for (ServerPlayer player : level.players()) {
			if (isValidTarget(attacker, player) && box.intersects(player.getBoundingBox())) {
				candidates.add(player);
			}
		}
		return candidates;
	}

	private static @Nullable Vec3 findSafeStandingSpot(
		final ServerLevel level,
		final Mob mob,
		final double x,
		final int baseY,
		final double z,
		final int searchUp,
		final int searchDown
	) {
		for (int dy = searchUp; dy >= -searchDown; dy--) {
			BlockPos feet = BlockPos.containing(x, baseY + dy, z);
			Vec3 candidate = Vec3.atBottomCenterOf(feet);
			if (isSafeStandingSpot(level, mob, candidate)) {
				return candidate;
			}
		}
		return null;
	}

	private static boolean isSafeStandingSpot(final ServerLevel level, final Mob mob, final Vec3 spot) {
		BlockPos feet = BlockPos.containing(spot.x, spot.y, spot.z);
		BlockPos below = feet.below();
		if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
			return false;
		}
		AABB bounds = mob.getDimensions(mob.getPose()).makeBoundingBox(spot);
		return level.noCollision(mob, bounds) && !level.containsAnyLiquid(bounds);
	}

	/**
	 * The boss spider's web slam: locks the landing area during a 20-tick warning with web-like particles,
	 * leaps to the validated location, and resolves one bounded area slam with temporary slowness.
	 */
	public static final class SpiderWebSlamGoal extends Goal {
		public static final int WARNING_TICKS = 20;
		public static final int COOLDOWN_TICKS = 100;
		public static final double MIN_TRIGGER_RANGE = 2.0;
		public static final double MAX_TRIGGER_RANGE = 10.0;
		public static final double SLAM_RADIUS = 3.0;
		public static final double SLAM_VERTICAL_TOLERANCE = 2.5;
		public static final float SLAM_DAMAGE = 6.0F;
		public static final int SLOWNESS_TICKS = 80;
		public static final int SLOWNESS_AMPLIFIER = 1;
		public static final double LEAP_VERTICAL_VELOCITY = 0.55;
		public static final double MAX_LEAP_HORIZONTAL_SPEED = 1.1;
		public static final int MAX_LEAP_TICKS = 30;
		private static final int PARTICLE_INTERVAL_TICKS = 4;
		private static final int SEARCH_UP = 2;
		private static final int SEARCH_DOWN = 4;
		private static final int MIN_AIR_TICKS = 2;

		private enum Phase {
			IDLE,
			WARNING,
			LEAPING
		}

		private final Spider spider;
		private Phase phase = Phase.IDLE;
		private int nextReadyTick = Integer.MIN_VALUE;
		private int phaseStartTick = 0;
		private int phaseEndTick = 0;
		private @Nullable Vec3 lockedLanding;

		public SpiderWebSlamGoal(final Spider spider) {
			this.spider = spider;
		}

		@Override
		public boolean canUse() {
			if (!this.spider.isAlive() || this.spider.isRemoved() || !(this.spider.level() instanceof ServerLevel)) {
				return false;
			}
			LivingEntity target = this.spider.getTarget();
			if (!isValidTarget(this.spider, target)) {
				return false;
			}
			if (this.phase != Phase.IDLE) {
				return true;
			}
			double distanceSqr = this.spider.distanceToSqr(target);
			return distanceSqr >= MIN_TRIGGER_RANGE * MIN_TRIGGER_RANGE
				&& distanceSqr <= MAX_TRIGGER_RANGE * MAX_TRIGGER_RANGE;
		}

		@Override
		public boolean canContinueToUse() {
			return this.canUse();
		}

		@Override
		public void stop() {
			this.cancelAttack();
		}

		@Override
		public boolean requiresUpdateEveryTick() {
			return true;
		}

		@Override
		public void tick() {
			if (!this.canUse() || !(this.spider.level() instanceof ServerLevel level)) {
				this.cancelAttack();
				return;
			}

			int now = level.getServer().getTickCount();
			if (this.phase == Phase.IDLE) {
				if (now < this.nextReadyTick) {
					return;
				}
				LivingEntity target = this.spider.getTarget();
				if (!isValidTarget(this.spider, target)) {
					return;
				}
				Vec3 landing = findSafeStandingSpot(
					level,
					this.spider,
					target.getX(),
					target.getBlockY(),
					target.getZ(),
					SEARCH_UP,
					SEARCH_DOWN
				);
				if (landing == null) {
					return;
				}
				this.lockedLanding = landing;
				this.phase = Phase.WARNING;
				this.phaseStartTick = now;
				this.phaseEndTick = now + WARNING_TICKS;
				this.emitWarningParticles(level, landing);
				BossTelegraphPayload.sendToNearby(
					level,
					BossTelegraphPayload.SHAPE_CIRCLE,
					landing,
					0.0F,
					(float) SLAM_RADIUS,
					0.0F,
					0xD8E8F8,
					WARNING_TICKS,
					12,
					this.spider.getId()
				);
				level.playSound(
					null,
					this.spider.getX(),
					this.spider.getY(),
					this.spider.getZ(),
					SoundEvents.SPIDER_AMBIENT,
					this.spider.getSoundSource(),
					1.2F,
					0.8F
				);
				return;
			}

			Vec3 landing = this.lockedLanding;
			if (landing == null) {
				this.cancelAttack();
				return;
			}

			if (this.phase == Phase.WARNING) {
				this.spider.getLookControl().setLookAt(landing.x, landing.y, landing.z);
				if ((now - this.phaseStartTick) % PARTICLE_INTERVAL_TICKS == 0) {
					this.emitWarningParticles(level, landing);
				}
				if (now < this.phaseEndTick) {
					return;
				}
				if (!isSafeStandingSpot(level, this.spider, landing)) {
					this.cancelAttack();
					return;
				}
				this.launchLeap(landing);
				this.phase = Phase.LEAPING;
				this.phaseStartTick = now;
				this.phaseEndTick = now + MAX_LEAP_TICKS;
				return;
			}

			if ((now - this.phaseStartTick) % PARTICLE_INTERVAL_TICKS == 0) {
				this.emitWarningParticles(level, landing);
			}

			boolean landed = now >= this.phaseStartTick + MIN_AIR_TICKS && this.spider.onGround();
			boolean timedOut = now >= this.phaseEndTick;
			if (!landed && !timedOut) {
				return;
			}

			double dx = this.spider.getX() - landing.x;
			double dz = this.spider.getZ() - landing.z;
			boolean nearLanding = dx * dx + dz * dz <= SLAM_RADIUS * SLAM_RADIUS
				&& Math.abs(this.spider.getY() - landing.y) <= SLAM_VERTICAL_TOLERANCE;
			if (nearLanding) {
				BossTelegraphPayload.sendToNearby(
					level,
					BossTelegraphPayload.SHAPE_SHOCKWAVE,
					landing,
					0.0F,
					(float) SLAM_RADIUS,
					0.0F,
					0xF0EDE5,
					6,
					10,
					BossTelegraphPayload.NO_SOURCE
				);
				this.resolveSlam(level, landing);
				this.nextReadyTick = now + COOLDOWN_TICKS;
			}
			this.cancelAttack();
		}

		private void launchLeap(final Vec3 landing) {
			Vec3 delta = landing.subtract(this.spider.position());
			Vec3 horizontal = new Vec3(delta.x, 0.0, delta.z);
			double distance = horizontal.length();
			Vec3 velocity = distance > 1.0E-4
				? horizontal.scale(Math.min(MAX_LEAP_HORIZONTAL_SPEED, distance * 0.14) / distance)
				: Vec3.ZERO;
			this.spider.getNavigation().stop();
			this.spider.setDeltaMovement(velocity.x, LEAP_VERTICAL_VELOCITY, velocity.z);
			this.spider.setOnGround(false);
		}

		private void resolveSlam(final ServerLevel level, final Vec3 center) {
			this.emitSlamParticles(level, center);
			level.playSound(
				null,
				center.x,
				center.y,
				center.z,
				SoundEvents.SPIDER_STEP,
				this.spider.getSoundSource(),
				1.4F,
				0.7F
			);

			double radiusSqr = SLAM_RADIUS * SLAM_RADIUS;
			for (LivingEntity candidate : collectAreaCandidates(level, this.spider, center, SLAM_RADIUS, SLAM_VERTICAL_TOLERANCE)) {
				double dx = candidate.getX() - center.x;
				double dz = candidate.getZ() - center.z;
				if (dx * dx + dz * dz > radiusSqr) {
					continue;
				}
				if (Math.abs(candidate.getY() - center.y) > SLAM_VERTICAL_TOLERANCE) {
					continue;
				}
				candidate.hurtServer(level, this.spider.damageSources().mobAttack(this.spider), SLAM_DAMAGE);
				candidate.addEffect(
					new MobEffectInstance(MobEffects.SLOWNESS, SLOWNESS_TICKS, SLOWNESS_AMPLIFIER),
					this.spider
				);
			}
		}

		private void emitWarningParticles(final ServerLevel level, final Vec3 center) {
			int points = 12;
			for (int i = 0; i < points; i++) {
				double angle = (2.0 * Math.PI * i) / points;
				double px = center.x + Math.cos(angle) * SLAM_RADIUS;
				double pz = center.z + Math.sin(angle) * SLAM_RADIUS;
				level.sendParticles(ParticleTypes.CLOUD, px, center.y + 0.15, pz, 1, 0.08, 0.05, 0.08, 0.01);
			}
			level.sendParticles(ParticleTypes.CLOUD, center.x, center.y + 0.25, center.z, 3, 0.4, 0.1, 0.4, 0.01);
		}

		private void emitSlamParticles(final ServerLevel level, final Vec3 center) {
			level.sendParticles(
				ParticleTypes.CLOUD,
				center.x,
				center.y + 0.3,
				center.z,
				24,
				SLAM_RADIUS * 0.5,
				0.2,
				SLAM_RADIUS * 0.5,
				0.04
			);
		}

		private void cancelAttack() {
			this.phase = Phase.IDLE;
			this.lockedLanding = null;
		}
	}

	/**
	 * The boss enderman's blink cleave: marks a validated destination and cleave direction during a 20-tick
	 * warning, teleports safely, and resolves one directional cleave.
	 */
	public static final class EndermanBlinkCleaveGoal extends Goal {
		public static final int WARNING_TICKS = 20;
		public static final int COOLDOWN_TICKS = 100;
		public static final double MIN_TRIGGER_RANGE = 2.0;
		public static final double MAX_TRIGGER_RANGE = 12.0;
		public static final double BLINK_OFFSET = 2.5;
		public static final double CLEAVE_RANGE = 4.0;
		public static final double CLEAVE_VERTICAL_TOLERANCE = 2.5;
		public static final double CLEAVE_HALF_ANGLE_COS = 0.5;
		public static final float CLEAVE_DAMAGE = 7.0F;
		private static final int PARTICLE_INTERVAL_TICKS = 4;
		private static final int SEARCH_UP = 2;
		private static final int SEARCH_DOWN = 4;
		private static final int DESTINATION_SAMPLES = 8;

		private enum Phase {
			IDLE,
			WARNING
		}

		private final Enderman enderman;
		private Phase phase = Phase.IDLE;
		private int nextReadyTick = Integer.MIN_VALUE;
		private int phaseStartTick = 0;
		private int phaseEndTick = 0;
		private @Nullable Vec3 lockedDestination;
		private @Nullable Vec3 lockedDirection;

		public EndermanBlinkCleaveGoal(final Enderman enderman) {
			this.enderman = enderman;
		}

		@Override
		public boolean canUse() {
			if (!this.enderman.isAlive() || this.enderman.isRemoved() || !(this.enderman.level() instanceof ServerLevel)) {
				return false;
			}
			LivingEntity target = this.enderman.getTarget();
			if (!isValidTarget(this.enderman, target)) {
				return false;
			}
			if (this.phase != Phase.IDLE) {
				return true;
			}
			double distanceSqr = this.enderman.distanceToSqr(target);
			return distanceSqr >= MIN_TRIGGER_RANGE * MIN_TRIGGER_RANGE
				&& distanceSqr <= MAX_TRIGGER_RANGE * MAX_TRIGGER_RANGE;
		}

		@Override
		public boolean canContinueToUse() {
			return this.canUse();
		}

		@Override
		public void stop() {
			this.cancelAttack();
		}

		@Override
		public boolean requiresUpdateEveryTick() {
			return true;
		}

		@Override
		public void tick() {
			if (!this.canUse() || !(this.enderman.level() instanceof ServerLevel level)) {
				this.cancelAttack();
				return;
			}

			int now = level.getServer().getTickCount();
			if (this.phase == Phase.IDLE) {
				if (now < this.nextReadyTick) {
					return;
				}
				LivingEntity target = this.enderman.getTarget();
				if (!isValidTarget(this.enderman, target)) {
					return;
				}
				Vec3 destination = this.findBlinkDestination(level, target);
				if (destination == null) {
					return;
				}
				Vec3 direction = horizontalDirection(destination, target.position());
				if (direction == null) {
					return;
				}
				this.lockedDestination = destination;
				this.lockedDirection = direction;
				this.phase = Phase.WARNING;
				this.phaseStartTick = now;
				this.phaseEndTick = now + WARNING_TICKS;
				this.emitWarningParticles(level, destination, direction);
				BossTelegraphPayload.sendToNearby(
					level,
					BossTelegraphPayload.SHAPE_CIRCLE,
					destination,
					0.0F,
					1.5F,
					0.0F,
					0x9B4DFF,
					WARNING_TICKS,
					4,
					this.enderman.getId()
				);
				BossTelegraphPayload.sendToNearby(
					level,
					BossTelegraphPayload.SHAPE_CORRIDOR,
					destination,
					BossTelegraphPayload.yawFromDirection(direction),
					(float) CLEAVE_RANGE,
					3.2F,
					0x9B4DFF,
					WARNING_TICKS,
					4,
					this.enderman.getId()
				);
				level.playSound(
					null,
					destination.x,
					destination.y,
					destination.z,
					SoundEvents.ENDERMAN_STARE,
					this.enderman.getSoundSource(),
					1.0F,
					1.1F
				);
				return;
			}

			Vec3 destination = this.lockedDestination;
			Vec3 direction = this.lockedDirection;
			if (destination == null || direction == null) {
				this.cancelAttack();
				return;
			}

			if ((now - this.phaseStartTick) % PARTICLE_INTERVAL_TICKS == 0) {
				this.emitWarningParticles(level, destination, direction);
			}
			if (now < this.phaseEndTick) {
				return;
			}

			if (!isSafeStandingSpot(level, this.enderman, destination)) {
				this.cancelAttack();
				return;
			}

			Vec3 origin = this.enderman.position();
			this.enderman.teleportTo(destination.x, destination.y, destination.z);
			this.enderman.getNavigation().stop();
			this.enderman.getLookControl().setLookAt(
				destination.x + direction.x * CLEAVE_RANGE,
				destination.y + this.enderman.getEyeHeight(),
				destination.z + direction.z * CLEAVE_RANGE
			);
			level.sendParticles(ParticleTypes.PORTAL, origin.x, origin.y + 1.0, origin.z, 20, 0.4, 0.8, 0.4, 0.05);
			level.sendParticles(ParticleTypes.PORTAL, destination.x, destination.y + 1.0, destination.z, 20, 0.4, 0.8, 0.4, 0.05);
			level.playSound(
				null,
				destination.x,
				destination.y,
				destination.z,
				SoundEvents.ENDERMAN_TELEPORT,
				this.enderman.getSoundSource(),
				1.0F,
				1.0F
			);

			this.resolveCleave(level, destination, direction);
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_BURST,
				destination,
				0.0F,
				1.8F,
				0.0F,
				0xD946EF,
				4,
				6,
				BossTelegraphPayload.NO_SOURCE
			);
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_SLASH,
				destination,
				BossTelegraphPayload.yawFromDirection(direction),
				(float) CLEAVE_RANGE,
				110.0F,
				0xD946EF,
				5,
				8,
				BossTelegraphPayload.NO_SOURCE
			);
			this.nextReadyTick = now + COOLDOWN_TICKS;
			this.cancelAttack();
		}

		private @Nullable Vec3 findBlinkDestination(final ServerLevel level, final LivingEntity target) {
			Vec3 fromTarget = new Vec3(this.enderman.getX() - target.getX(), 0.0, this.enderman.getZ() - target.getZ());
			double baseAngle = fromTarget.lengthSqr() > 1.0E-4
				? Math.atan2(fromTarget.z, fromTarget.x) + Math.PI
				: 0.0;
			for (int i = 0; i < DESTINATION_SAMPLES; i++) {
				double angle = baseAngle + (2.0 * Math.PI * i) / DESTINATION_SAMPLES;
				double x = target.getX() + Math.cos(angle) * BLINK_OFFSET;
				double z = target.getZ() + Math.sin(angle) * BLINK_OFFSET;
				Vec3 spot = findSafeStandingSpot(level, this.enderman, x, target.getBlockY(), z, SEARCH_UP, SEARCH_DOWN);
				if (spot != null) {
					return spot;
				}
			}
			return null;
		}

		private void resolveCleave(final ServerLevel level, final Vec3 origin, final Vec3 direction) {
			this.emitCleaveParticles(level, origin, direction);
			double rangeSqr = CLEAVE_RANGE * CLEAVE_RANGE;
			for (LivingEntity candidate : collectAreaCandidates(level, this.enderman, origin, CLEAVE_RANGE, CLEAVE_VERTICAL_TOLERANCE)) {
				double dx = candidate.getX() - origin.x;
				double dz = candidate.getZ() - origin.z;
				double horizontalSqr = dx * dx + dz * dz;
				if (horizontalSqr > rangeSqr) {
					continue;
				}
				if (Math.abs(candidate.getY() - origin.y) > CLEAVE_VERTICAL_TOLERANCE) {
					continue;
				}
				if (horizontalSqr > 1.0E-4) {
					double dot = (dx * direction.x + dz * direction.z) / Math.sqrt(horizontalSqr);
					if (dot < CLEAVE_HALF_ANGLE_COS) {
						continue;
					}
				}
				candidate.hurtServer(level, this.enderman.damageSources().mobAttack(this.enderman), CLEAVE_DAMAGE);
			}
		}

		private void emitWarningParticles(final ServerLevel level, final Vec3 destination, final Vec3 direction) {
			level.sendParticles(
				ParticleTypes.PORTAL,
				destination.x,
				destination.y + 1.0,
				destination.z,
				12,
				0.35,
				0.7,
				0.35,
				0.02
			);
			double baseAngle = Math.atan2(direction.z, direction.x);
			double halfAngle = Math.acos(CLEAVE_HALF_ANGLE_COS);
			double leftAngle = baseAngle - halfAngle;
			double rightAngle = baseAngle + halfAngle;
			for (int step = 1; step <= 4; step++) {
				double distance = (CLEAVE_RANGE * step) / 4.0;
				level.sendParticles(
					ParticleTypes.REVERSE_PORTAL,
					destination.x + Math.cos(leftAngle) * distance,
					destination.y + 1.0,
					destination.z + Math.sin(leftAngle) * distance,
					2,
					0.1,
					0.1,
					0.1,
					0.01
				);
				level.sendParticles(
					ParticleTypes.REVERSE_PORTAL,
					destination.x + Math.cos(rightAngle) * distance,
					destination.y + 1.0,
					destination.z + Math.sin(rightAngle) * distance,
					2,
					0.1,
					0.1,
					0.1,
					0.01
				);
			}
			int arcSteps = 8;
			for (int i = 0; i <= arcSteps; i++) {
				double angle = leftAngle + (2.0 * halfAngle * i) / arcSteps;
				level.sendParticles(
					ParticleTypes.REVERSE_PORTAL,
					destination.x + Math.cos(angle) * CLEAVE_RANGE,
					destination.y + 1.0,
					destination.z + Math.sin(angle) * CLEAVE_RANGE,
					2,
					0.1,
					0.1,
					0.1,
					0.01
				);
			}
		}

		private void emitCleaveParticles(final ServerLevel level, final Vec3 origin, final Vec3 direction) {
			double px = origin.x + direction.x * (CLEAVE_RANGE * 0.5);
			double pz = origin.z + direction.z * (CLEAVE_RANGE * 0.5);
			level.sendParticles(ParticleTypes.SWEEP_ATTACK, px, origin.y + 1.1, pz, 4, 0.6, 0.2, 0.6, 0.0);
		}

		private static @Nullable Vec3 horizontalDirection(final Vec3 from, final Vec3 to) {
			Vec3 horizontal = new Vec3(to.x - from.x, 0.0, to.z - from.z);
			double lengthSqr = horizontal.lengthSqr();
			if (lengthSqr <= 1.0E-4) {
				return null;
			}
			return horizontal.scale(1.0 / Math.sqrt(lengthSqr));
		}

		private void cancelAttack() {
			this.phase = Phase.IDLE;
			this.lockedDestination = null;
			this.lockedDirection = null;
		}
	}
}
