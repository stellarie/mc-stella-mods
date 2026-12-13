package com.stella.rpg.job;

import java.util.Map;
import java.util.function.Function;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The innate skill of a player. A job grants one innate, read from the job of the player each time, so a job change
 * switches it at once and death never removes it. The Archer innate lives in the spells mod, which reads
 * {@link Innate#FALCON_GUARD} through the job object share. Each distinct completed trial increases the active
 * innate's effectiveness by {@link #TRIAL_BONUS_STEP}, up to {@link #MAX_TRIAL_BONUSES} trials.
 */
public final class JobInnates {
	public static final String SHARE_KEY = "mod-stella-rpg:job_innates";
	public static final double TRIAL_BONUS_STEP = 0.05;
	public static final int MAX_TRIAL_BONUSES = 5;

	private JobInnates() {
	}

	public static void register() {
		DoubleStrike.register();
		ArcaneWard.register();
		Sanctuary.register();
		FabricLoader.getInstance().getObjectShare().put(SHARE_KEY, share());
	}

	public static Innate of(final ServerPlayer player) {
		return Jobs.of(player).innate();
	}

	public static boolean has(final ServerPlayer player, final Innate innate) {
		return of(player) == innate;
	}

	/**
	 * Effectiveness multiplier for the player's active innate from distinct completed trials:
	 * {@code 1.0 + 0.05 * min(completedTrials, 5)}.
	 */
	public static double effectivenessMultiplier(final ServerPlayer player) {
		return effectivenessMultiplier(Jobs.trialsDone(player).size());
	}

	/**
	 * Effectiveness multiplier for a given count of distinct completed trials:
	 * {@code 1.0 + 0.05 * min(completedTrials, 5)}.
	 */
	public static double effectivenessMultiplier(final int completedTrials) {
		int capped = Math.max(0, Math.min(completedTrials, MAX_TRIAL_BONUSES));
		return 1.0 + TRIAL_BONUS_STEP * capped;
	}

	private static Map<String, Object> share() {
		Function<ServerPlayer, String> innate = player -> of(player).key();
		Function<ServerPlayer, Double> multiplier = JobInnates::effectivenessMultiplier;
		return Map.of("innate", innate, "multiplier", multiplier);
	}

	/** One particle at each point of a circle around the feet. */
	static void ring(
		final ServerLevel level, final ParticleOptions particle, final Vec3 feet, final double radius, final int points,
		final double phase
	) {
		for (int point = 0; point < points; point++) {
			double angle = phase + point * 2.0 * Math.PI / points;
			level.sendParticles(particle, feet.x + Math.cos(angle) * radius, feet.y + 0.1, feet.z + Math.sin(angle) * radius,
				1, 0.0, 0.0, 0.0, 0.0);
		}
	}
}
