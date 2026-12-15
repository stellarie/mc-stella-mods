package com.stella.rpg.job;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * The Priest innate. Once per second, each player and ally within {@link #RADIUS} blocks heals {@link #SHARE} of its
 * max health, and each hostile mob within the radius loses {@link #SHARE} of its max health. Red and green sparkles
 * mark the radius at the feet of the priest.
 */
public final class Sanctuary {
	public static final double RADIUS = 3.0;
	public static final double SHARE = 0.015;
	public static final int PULSE_TICKS = 20;
	private static final int RING_TICKS = 10;
	private static final int RING_POINTS = 12;
	private static final int STARLIGHT_POINTS = 6;
	private static final int PRUNE_TICKS = 200;
	private static final DustParticleOptions ILLUMINATED_GOLD = new DustParticleOptions(0xC8A24A, 0.9F);
	private static final DustParticleOptions IVORY_MOTE = new DustParticleOptions(0xF2ECDF, 0.85F);

	private static final Map<UUID, int[]> AGES = new ConcurrentHashMap<>();

	private Sanctuary() {
	}

	static void register() {
		ServerTickEvents.END_SERVER_TICK.register(Sanctuary::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> AGES.clear());
	}

	private static void tick(final MinecraftServer server) {
		for (ServerPlayer priest : server.getPlayerList().getPlayers()) {
			if (priest.isAlive() && !priest.isSpectator() && JobInnates.has(priest, Innate.SANCTUARY)) {
				int[] age = AGES.computeIfAbsent(priest.getUUID(), id -> new int[1]);
				age[0]++;
				if (age[0] % RING_TICKS == 0) {
					double phase = age[0] * 0.05;
					JobInnates.ring(priest.level(), ILLUMINATED_GOLD, priest.position(), RADIUS, RING_POINTS, phase);
					JobInnates.ring(priest.level(), IVORY_MOTE, priest.position(), RADIUS, RING_POINTS, phase + Math.PI / RING_POINTS);
					JobInnates.ring(priest.level(), ParticleTypes.END_ROD, priest.position(), RADIUS, STARLIGHT_POINTS, -phase);
				}
				if (age[0] % PULSE_TICKS == 0) {
					pulse(priest);
				}
			}
		}
		if (server.getTickCount() % PRUNE_TICKS == 0) {
			AGES.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
		}
	}

	/** Effective pulse share for this priest, scaled by completed trials. */
	public static double share(final ServerPlayer priest) {
		return SHARE * JobInnates.effectivenessMultiplier(priest);
	}

	private static void pulse(final ServerPlayer priest) {
		double effectiveShare = share(priest);
		for (LivingEntity target : InnateTargets.around(priest, RADIUS)) {
			if (InnateTargets.ally(target)) {
				InnateTargets.heal(target, effectiveShare);
			} else if (InnateTargets.hostile(target)) {
				InnateTargets.hurt(priest, target, effectiveShare);
			}
		}
	}
}
