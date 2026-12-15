package com.stella.mobs.behavior;

import com.stella.mobs.StellaMobs;
import com.stella.mobs.boss.BossTelegraphPayload;
import com.stella.mobs.config.WitherConfig;
import com.stella.mobs.config.WitherConfigStore;
import com.stella.mobs.projectile.WitherSkullShot;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.phys.Vec3;

/**
 * An encounter Wither widens its attack twice. While it stands under half health it looses a sphere of skulls on a
 * fixed beat, on top of its volleys. Under a quarter health it summons its small withers, once. A small wither does
 * neither. Both phases read the health fraction each tick, so a hit and a heal act the same way.
 */
public final class WitherRage {
	private static final int HEADS = 3;
	private static final int TELEGRAPH_TICKS = 20;
	private static final int TELEGRAPH_COLOR = 0xAA44FF;
	private static final int RING_POINTS = 16;
	private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));

	private WitherRage() {
	}

	/** One tick of an active parent Wither: the sphere beat, then the summon check. */
	public static void tick(final ServerLevel level, final WitherBoss wither) {
		WitherState state = WitherState.find(wither);
		if (state == null || state.small()) {
			return;
		}
		WitherConfig config = WitherConfigStore.get();
		double fraction = wither.getHealth() / wither.getMaxHealth();
		if (fraction <= config.get(WitherConfig.SPHERE_THRESHOLD)) {
			sphere(level, wither, state, config, fraction);
		}
		if (fraction <= config.get(WitherConfig.SMALL_THRESHOLD) && !WitherState.find(wither).rageBUsed()) {
			WitherSpawnlings.summon(level, wither);
		}
	}

	/** Ticks every active Wither of the level: a parent runs its phases, a small wither checks that its parent stands. */
	public static void tickAll(final ServerLevel level) {
		for (WitherBoss wither : WitherMinions.watched(level)) {
			if (!wither.isAlive() || !WitherEncounter.isActive(wither)) {
				continue;
			}
			if (WitherSpawnlings.isSmall(wither)) {
				WitherSpawnlings.tick(level, wither);
			} else {
				tick(level, wither);
			}
		}
	}

	/** The skulls of one burst leave the Wither's head in every direction, as far as the sphere range. */
	public static WitherSkullShot.Spec sphereSpec(final WitherConfig config) {
		return new WitherSkullShot.Spec(
			config.get(WitherConfig.SPHERE_SHARE), config.getInt(WitherConfig.SPHERE_WITHER_TICKS), config.getInt(WitherConfig.SPHERE_WITHER_AMP),
			config.get(WitherConfig.SPHERE_RANGE), config.getInt(WitherConfig.SKULL_LIFE_TICKS), false
		);
	}

	/** The `index`th of `count` directions spread evenly over the sphere, turned by `phase` around the vertical. */
	public static Vec3 sphereDirection(final int index, final int count, final double phase) {
		double height = 1.0 - 2.0 * (index + 0.5) / count;
		double ring = Math.sqrt(1.0 - height * height);
		double angle = phase + index * GOLDEN_ANGLE;
		return new Vec3(Math.cos(angle) * ring, height, Math.sin(angle) * ring);
	}

	private static void sphere(final ServerLevel level, final WitherBoss wither, final WitherState state, final WitherConfig config, final double fraction) {
		int ticksLeft = state.sphereTicks();
		if (!state.rageAUsed() && ticksLeft == 0) {
			startTelegraph(level, wither, config);
			emitTelegraphRing(level, wither, TELEGRAPH_TICKS);
			WitherState.set(wither, state.withSphere(true, TELEGRAPH_TICKS - 1));
			return;
		}
		if (ticksLeft > 0) {
			if (ticksLeft == TELEGRAPH_TICKS) {
				startTelegraph(level, wither, config);
			}
			if (ticksLeft <= TELEGRAPH_TICKS) {
				emitTelegraphRing(level, wither, ticksLeft);
			}
			WitherState.set(wither, state.withSphere(state.rageAUsed(), ticksLeft - 1));
			return;
		}
		RandomSource random = wither.getRandom();
		WitherSkullShot.Spec spec = sphereSpec(config);
		int count = Math.max(1, config.getInt(WitherConfig.SPHERE_COUNT));
		double phase = random.nextDouble() * Math.PI * 2.0;
		int fired = 0;
		for (int i = 0; i < count; i++) {
			if (WitherShots.fireAlong(wither, i % HEADS, sphereDirection(i, count, phase), spec) != null) {
				fired++;
			}
		}
		float burstRadius = (float) Math.min(10.0, Math.max(4.0, config.get(WitherConfig.SPHERE_RANGE)));
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_BURST,
			wither.position(),
			0.0F,
			2.6F,
			0.0F,
			TELEGRAPH_COLOR,
			4,
			8,
			BossTelegraphPayload.NO_SOURCE
		);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			wither.position(),
			0.0F,
			burstRadius,
			0.0F,
			TELEGRAPH_COLOR,
			6,
			10,
			BossTelegraphPayload.NO_SOURCE
		);
		// The beat counts this tick, so the next burst comes `interval` ticks after this one.
		WitherState.set(wither, state.withSphere(true, Math.max(0, config.getInt(WitherConfig.SPHERE_INTERVAL) - 1)));
		StellaMobs.LOGGER.info("[BEHAVIOR] test=witherSphere BURST uuid={} fraction={} fired={} of={} live={}",
			wither.getUUID(), fraction, fired, count, WitherShots.live(wither));
	}

	private static void startTelegraph(final ServerLevel level, final WitherBoss wither, final WitherConfig config) {
		float radius = (float) Math.min(10.0, Math.max(4.0, config.get(WitherConfig.SPHERE_RANGE)));
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_CIRCLE,
			wither.position(),
			0.0F,
			radius,
			0.0F,
			TELEGRAPH_COLOR,
			TELEGRAPH_TICKS,
			5,
			wither.getId()
		);
		level.playSound(null, wither.getX(), wither.getY(), wither.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.6F, 1.4F);
		level.playSound(null, wither.getX(), wither.getY(), wither.getZ(), SoundEvents.WITHER_AMBIENT, SoundSource.HOSTILE, 1.4F, 1.4F);
	}

	private static void emitTelegraphRing(final ServerLevel level, final WitherBoss wither, final int ticksLeft) {
		double progress = (double) ticksLeft / TELEGRAPH_TICKS;
		double radius = 1.2 + progress * 3.3;
		double y = wither.getY() + wither.getBbHeight() * 0.5;
		for (int i = 0; i < RING_POINTS; i++) {
			double angle = (Math.PI * 2.0 * i) / RING_POINTS;
			double px = wither.getX() + Math.cos(angle) * radius;
			double pz = wither.getZ() + Math.sin(angle) * radius;
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, y, pz, 1, 0.0, 0.0, 0.0, 0.0);
		}
	}
}
