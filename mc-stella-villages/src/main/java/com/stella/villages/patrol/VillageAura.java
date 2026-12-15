package com.stella.villages.patrol;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/**
 * Bounded, rank-scaled specialty auras applied to eligible players when a village bell is rung.
 */
public final class VillageAura {
	public static final double BASE_RADIUS = 16.0;
	public static final double RADIUS_PER_TIER = 4.0;
	public static final double MAX_RADIUS = 32.0;

	public static final int BASE_DURATION_TICKS = 120;
	public static final int DURATION_PER_TIER_TICKS = 60;
	public static final int MAX_DURATION_TICKS = 360;

	public static final int MAX_AMPLIFIER = 2;

	private VillageAura() {
	}

	/** Resolved aura parameters for a village's specialty and rank. */
	public record AuraSpec(
		VillageProgression.Specialty specialty,
		VillageProgression.Rank rank,
		Holder<MobEffect> effect,
		int durationTicks,
		int amplifier,
		double radius
	) {
	}

	public static Holder<MobEffect> effectFor(final VillageProgression.Specialty specialty) {
		return switch (specialty) {
			case FRONTIER_GARRISON -> MobEffects.RESISTANCE;
			case ARCANE_ENCLAVE -> MobEffects.REGENERATION;
			case MASTER_FORGE -> MobEffects.HASTE;
			case HUNTERS_LODGE -> MobEffects.SPEED;
		};
	}

	public static double radiusFor(final VillageProgression.Rank rank) {
		int extraTiers = Math.max(0, rank.tier() - 1);
		return Math.min(MAX_RADIUS, BASE_RADIUS + extraTiers * RADIUS_PER_TIER);
	}

	public static int durationFor(final VillageProgression.Rank rank) {
		int extraTiers = Math.max(0, rank.tier() - 1);
		return Math.min(MAX_DURATION_TICKS, BASE_DURATION_TICKS + extraTiers * DURATION_PER_TIER_TICKS);
	}

	public static int amplifierFor(final VillageProgression.Rank rank) {
		return switch (rank) {
			case OUTPOST, SETTLEMENT -> 0;
			case STRONGHOLD, BASTION -> 1;
			case CITADEL -> MAX_AMPLIFIER;
		};
	}

	public static AuraSpec specFor(final VillageProgression.Specialty specialty, final VillageProgression.Rank rank) {
		return new AuraSpec(
			specialty,
			rank,
			effectFor(specialty),
			durationFor(rank),
			amplifierFor(rank),
			radiusFor(rank)
		);
	}

	public static boolean isEligible(
		final ServerLevel level,
		final BlockPos bell,
		final VillageWorldData.VillageRecord village,
		final ServerPlayer player,
		final double radius
	) {
		if (!player.isAlive() || player.isSpectator()) {
			return false;
		}
		if (PatrolService.hasThreat(level, village.id(), player.getUUID())) {
			return false;
		}
		return player.distanceToSqr(Vec3.atCenterOf(bell)) <= radius * radius;
	}

	public static List<UUID> apply(
		final ServerLevel level,
		final BlockPos bell,
		final VillageWorldData.VillageRecord village
	) {
		AuraSpec spec = specFor(village.specialty(), village.rank());
		List<UUID> recipients = new ArrayList<>();
		for (ServerPlayer player : level.players()) {
			if (!isEligible(level, bell, village, player, spec.radius())) {
				continue;
			}
			player.addEffect(new MobEffectInstance(spec.effect(), spec.durationTicks(), spec.amplifier(), true, true, true));
			level.sendParticles(
				ParticleTypes.HAPPY_VILLAGER,
				player.getX(),
				player.getY() + player.getBbHeight() + 0.3,
				player.getZ(),
				3,
				0.25,
				0.2,
				0.25,
				0.0
			);
			recipients.add(player.getUUID());
		}

		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=village_aura_applied village={} bell={} specialty={} rank={} tier={} radius={} duration={} amplifier={} recipients={}",
			McStellaVillages.MOD_ID,
			village.id(),
			bell,
			spec.specialty().key(),
			spec.rank().displayName(),
			spec.rank().tier(),
			spec.radius(),
			spec.durationTicks(),
			spec.amplifier(),
			recipients.size()
		);
		return List.copyOf(recipients);
	}
}
