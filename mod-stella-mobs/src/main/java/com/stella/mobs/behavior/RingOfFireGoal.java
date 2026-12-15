package com.stella.mobs.behavior;

import com.stella.mobs.boss.BossTelegraphPayload;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The boss blaze's ring of fire: twelve small fireballs on the twelve compass points, and five seconds
 * of fire on everything within four blocks. It claims no flag, so it can never tie with the blaze's own
 * attack goal at rank 4, and a small fireball never explodes, so the ring breaks no block.
 */
public class RingOfFireGoal extends Goal {
	public static final int PRIORITY = 6;
	public static final int FIREBALLS = 12;
	public static final int INTERVAL_TICKS = 100;
	public static final int WINDUP_TICKS = 20;
	public static final double BURN_RADIUS = 4.0;
	public static final float BURN_SECONDS = 5.0F;
	private static final int PARTICLE_INTERVAL_TICKS = 4;
	private static final int NO_WINDUP = -1;

	private final Blaze blaze;
	private int nextRingTick = Integer.MIN_VALUE;
	private int windupStartTick;
	private int windupReleaseTick = NO_WINDUP;

	public RingOfFireGoal(final Blaze blaze) {
		this.blaze = blaze;
	}

	@Override
	public boolean canUse() {
		return this.blaze.isAlive() && ReactiveState.get(this.blaze).playerInRange(this.blaze);
	}

	@Override
	public boolean canContinueToUse() {
		return this.canUse();
	}

	@Override
	public void stop() {
		this.windupReleaseTick = NO_WINDUP;
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		if (!this.canUse() || !(this.blaze.level() instanceof ServerLevel level)) {
			this.windupReleaseTick = NO_WINDUP;
			return;
		}

		int now = level.getServer().getTickCount();
		if (this.windupReleaseTick == NO_WINDUP) {
			if (now < this.nextRingTick) {
				return;
			}
			this.windupStartTick = now;
			this.windupReleaseTick = now + WINDUP_TICKS;
			this.emitWarningRing(level);
			this.playWarnSound(level);
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_CIRCLE,
				this.blaze.position(),
				0.0F,
				(float) BURN_RADIUS,
				0.0F,
				0xFF7B1A,
				WINDUP_TICKS,
				6,
				this.blaze.getId()
			);
			return;
		}

		if (now < this.windupReleaseTick) {
			if ((now - this.windupStartTick) % PARTICLE_INTERVAL_TICKS == 0) {
				this.emitWarningRing(level);
			}
			return;
		}

		this.windupReleaseTick = NO_WINDUP;
		this.nextRingTick = now + INTERVAL_TICKS - WINDUP_TICKS;
		this.fireRing(level);
	}

	private void emitWarningRing(final ServerLevel level) {
		for (int i = 0; i < FIREBALLS; i++) {
			double angle = 2.0 * Math.PI * i / FIREBALLS;
			double px = this.blaze.getX() + Math.cos(angle) * BURN_RADIUS;
			double pz = this.blaze.getZ() + Math.sin(angle) * BURN_RADIUS;
			level.sendParticles(ParticleTypes.FLAME, px, this.blaze.getY(0.5), pz, 3, 0.15, 0.15, 0.15, 0.02);
		}
	}

	private void playWarnSound(final ServerLevel level) {
		level.playSound(
			null,
			this.blaze.getX(),
			this.blaze.getY(),
			this.blaze.getZ(),
			SoundEvents.BLAZE_BURN,
			this.blaze.getSoundSource(),
			1.4F,
			0.9F
		);
	}

	private void fireRing(final ServerLevel level) {
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			this.blaze.position(),
			0.0F,
			(float) BURN_RADIUS,
			0.0F,
			0xFF7B1A,
			6,
			10,
			BossTelegraphPayload.NO_SOURCE
		);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_PILLAR,
			this.blaze.position(),
			0.0F,
			1.4F,
			5.5F,
			0xFF7B1A,
			4,
			8,
			BossTelegraphPayload.NO_SOURCE
		);

		for (int i = 0; i < FIREBALLS; i++) {
			double angle = 2.0 * Math.PI * i / FIREBALLS;
			Vec3 direction = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
			SmallFireball ball = new SmallFireball(level, this.blaze, direction);
			ball.setPos(ball.getX(), this.blaze.getY(0.5) + 0.5, ball.getZ());
			level.addFreshEntity(ball);
		}

		AABB box = this.blaze.getBoundingBox().inflate(BURN_RADIUS);

		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box, entity -> entity != this.blaze)) {
			entity.igniteForSeconds(BURN_SECONDS);
		}

		// A box query never returns players, so the players are read from the level's own list.
		for (ServerPlayer player : level.players()) {
			if (player.isAlive() && player.distanceToSqr(this.blaze) <= BURN_RADIUS * BURN_RADIUS) {
				player.igniteForSeconds(BURN_SECONDS);
			}
		}
	}
}
