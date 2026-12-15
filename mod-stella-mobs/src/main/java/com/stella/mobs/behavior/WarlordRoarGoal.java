package com.stella.mobs.behavior;

import com.stella.mobs.boss.BossTelegraphPayload;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.phys.AABB;

/**
 * The boss brute's warlord's roar: ten seconds of Strength to itself and to every piglin within twelve
 * blocks, and Weakness to every player there, renewed on a ten second cadence. It claims no flag, so it
 * can never tie with another goal, and a summoned brute stays silent so one warband has one warlord.
 */
public class WarlordRoarGoal extends Goal {
	public static final int INTERVAL_TICKS = 200;
	public static final int WINDUP_TICKS = 20;
	public static final int EFFECT_TICKS = 200;
	public static final int STRENGTH_AMPLIFIER = 1;
	/** The brute's own targeting range, which is 12.0 and private, so the number is written here. */
	public static final double RADIUS = 12.0;
	private static final int WEAKNESS_AMPLIFIER = 0;
	private static final int PARTICLE_INTERVAL_TICKS = 4;
	private static final int RING_POINTS = 24;
	private static final int NO_WINDUP = -1;

	private final Mob brute;
	private int nextRoarTick = Integer.MIN_VALUE;
	private int windupStartTick;
	private int windupReleaseTick = NO_WINDUP;

	public WarlordRoarGoal(final Mob brute) {
		this.brute = brute;
	}

	@Override
	public boolean canUse() {
		return this.brute.isAlive()
			&& !EliteState.isSummoned(this.brute)
			&& ReactiveState.get(this.brute).playerInRange(this.brute);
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
		if (!this.canUse() || !(this.brute.level() instanceof ServerLevel level)) {
			this.windupReleaseTick = NO_WINDUP;
			return;
		}

		int now = level.getServer().getTickCount();
		if (this.windupReleaseTick == NO_WINDUP) {
			if (now < this.nextRoarTick) {
				return;
			}
			this.windupStartTick = now;
			this.windupReleaseTick = now + WINDUP_TICKS;
			this.emitWindupParticles(level);
			this.playWindupSound(level);
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_CIRCLE,
				this.brute.position(),
				0.0F,
				(float) RADIUS,
				0.0F,
				0xE0B040,
				WINDUP_TICKS,
				6,
				this.brute.getId()
			);
			return;
		}

		if (now < this.windupReleaseTick) {
			if ((now - this.windupStartTick) % PARTICLE_INTERVAL_TICKS == 0) {
				this.emitWindupParticles(level);
			}
			return;
		}

		this.windupReleaseTick = NO_WINDUP;
		this.nextRoarTick = now + INTERVAL_TICKS - WINDUP_TICKS;
		this.roar(level);
	}

	private void emitWindupParticles(final ServerLevel level) {
		level.sendParticles(
			ParticleTypes.ANGRY_VILLAGER,
			this.brute.getX(),
			this.brute.getY(0.8),
			this.brute.getZ(),
			6,
			0.6,
			0.3,
			0.6,
			0.02
		);
		for (int i = 0; i < RING_POINTS; i++) {
			double angle = (2.0 * Math.PI * i) / RING_POINTS;
			double px = this.brute.getX() + Math.cos(angle) * RADIUS;
			double pz = this.brute.getZ() + Math.sin(angle) * RADIUS;
			level.sendParticles(ParticleTypes.CRIT, px, this.brute.getY() + 0.5, pz, 2, 0.15, 0.15, 0.15, 0.01);
		}
	}

	private void playWindupSound(final ServerLevel level) {
		level.playSound(
			null,
			this.brute.getX(),
			this.brute.getY(),
			this.brute.getZ(),
			SoundEvents.PIGLIN_BRUTE_ANGRY,
			this.brute.getSoundSource(),
			1.4F,
			0.8F
		);
	}

	private void emitReleaseFeedback(final ServerLevel level) {
		level.sendParticles(
			ParticleTypes.EXPLOSION,
			this.brute.getX(),
			this.brute.getY(0.8),
			this.brute.getZ(),
			4,
			0.8,
			0.4,
			0.8,
			0.02
		);
		for (int i = 0; i < RING_POINTS; i++) {
			double angle = (2.0 * Math.PI * i) / RING_POINTS;
			double px = this.brute.getX() + Math.cos(angle) * RADIUS;
			double pz = this.brute.getZ() + Math.sin(angle) * RADIUS;
			level.sendParticles(ParticleTypes.FLAME, px, this.brute.getY() + 0.6, pz, 3, 0.2, 0.2, 0.2, 0.04);
		}
		level.playSound(
			null,
			this.brute.getX(),
			this.brute.getY(),
			this.brute.getZ(),
			SoundEvents.RAVAGER_ROAR,
			this.brute.getSoundSource(),
			1.4F,
			1.0F
		);
	}

	private void roar(final ServerLevel level) {
		this.emitReleaseFeedback(level);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			this.brute.position(),
			0.0F,
			(float) RADIUS,
			0.0F,
			0xC88A3B,
			8,
			12,
			BossTelegraphPayload.NO_SOURCE
		);
		AABB box = this.brute.getBoundingBox().inflate(RADIUS);
		this.brute.addEffect(new MobEffectInstance(MobEffects.STRENGTH, EFFECT_TICKS, STRENGTH_AMPLIFIER), this.brute);

		for (AbstractPiglin piglin : level.getEntitiesOfClass(AbstractPiglin.class, box)) {
			piglin.addEffect(
				new MobEffectInstance(MobEffects.STRENGTH, EFFECT_TICKS, STRENGTH_AMPLIFIER), this.brute
			);
		}

		// A box query never returns players, so the players are read from the level's own list.
		for (ServerPlayer player : level.players()) {
			if (player.isAlive() && !player.isSpectator() && player.distanceToSqr(this.brute) <= RADIUS * RADIUS) {
				player.addEffect(
					new MobEffectInstance(MobEffects.WEAKNESS, EFFECT_TICKS, WEAKNESS_AMPLIFIER), this.brute
				);
			}
		}
	}
}
