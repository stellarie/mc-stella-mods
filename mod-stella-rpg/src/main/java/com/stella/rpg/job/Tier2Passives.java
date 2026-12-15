package com.stella.rpg.job;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Tier-2 class passives:
 * - WARLORD (Momentum): melee hits stack +6% ATK up to 5 stacks (+30% max), decaying after 100 ticks.
 * - ARCHMAGE (Arcane Surge): every 3rd spell cast is empowered for +35% damage.
 * - SERAPH (Aegis Grace): healing grants the healed target 15% of their Max HP as Absorption.
 * - DEADEYE (Locked On): consecutive projectile hits stack +10% crit damage up to 3 stacks (+30% max), decaying after 120 ticks.
 */
public final class Tier2Passives {
	public static final int WARLORD_MAX_STACKS = 5;
	public static final double WARLORD_ATK_PER_STACK = 0.06;
	public static final long WARLORD_DECAY_TICKS = 100L;

	public static final int ARCHMAGE_SURGE_INTERVAL = 3;
	public static final double ARCHMAGE_SURGE_MULTIPLIER = 1.35;

	public static final float SERAPH_ABSORPTION_FRACTION = 0.15F;

	public static final int DEADEYE_MAX_STACKS = 3;
	public static final double DEADEYE_CRIT_DMG_PER_STACK = 0.10;
	public static final long DEADEYE_DECAY_TICKS = 120L;

	private record StackState(int stacks, long lastTick) {
	}

	private static final Map<UUID, StackState> WARLORD_STACKS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> ARCHMAGE_CASTS = new ConcurrentHashMap<>();
	private static final Map<UUID, StackState> DEADEYE_STACKS = new ConcurrentHashMap<>();

	private Tier2Passives() {
	}

	/** Records a Warlord melee hit and returns the current Momentum ATK multiplier (1.0 .. 1.30). */
	public static double onWarlordMeleeHit(final ServerPlayer player) {
		if (Jobs.of(player) != Job.WARLORD) {
			return 1.0;
		}
		long now = player.level().getGameTime();
		StackState prev = WARLORD_STACKS.get(player.getUUID());
		int next = (prev != null && now - prev.lastTick() <= WARLORD_DECAY_TICKS)
			? Math.min(WARLORD_MAX_STACKS, prev.stacks() + 1)
			: 1;
		WARLORD_STACKS.put(player.getUUID(), new StackState(next, now));
		return 1.0 + next * WARLORD_ATK_PER_STACK;
	}

	/** Records an Archmage spell cast and returns the Arcane Surge damage multiplier (1.35 on every 3rd cast, else 1.0). */
	public static double onArchmageSpellCast(final ServerPlayer player) {
		if (Jobs.of(player) != Job.ARCHMAGE) {
			return 1.0;
		}
		int count = ARCHMAGE_CASTS.merge(player.getUUID(), 1, Integer::sum);
		if (count >= ARCHMAGE_SURGE_INTERVAL) {
			ARCHMAGE_CASTS.put(player.getUUID(), 0);
			if (player.level() instanceof ServerLevel serverLevel) {
				serverLevel.sendParticles(ParticleTypes.ENCHANT, player.getX(), player.getY(0.8), player.getZ(), 12, 0.4, 0.4, 0.4, 0.15);
				serverLevel.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.6F, 1.5F);
			}
			return ARCHMAGE_SURGE_MULTIPLIER;
		}
		return 1.0;
	}

	/** Grants 15% Max HP Absorption to a target healed by a Seraph. */
	public static void onSeraphHeal(final LivingEntity caster, final LivingEntity target) {
		if (!(caster instanceof ServerPlayer player) || Jobs.of(player) != Job.SERAPH || target == null || !target.isAlive()) {
			return;
		}
		float shield = target.getMaxHealth() * SERAPH_ABSORPTION_FRACTION;
		if (shield > target.getAbsorptionAmount()) {
			target.setAbsorptionAmount(shield);
		}
	}

	/** Records a Deadeye projectile hit and returns the bonus crit damage multiplier additive (+0.10 .. +0.30). */
	public static double onDeadeyeProjectileHit(final ServerPlayer player) {
		if (Jobs.of(player) != Job.DEADEYE) {
			return 0.0;
		}
		long now = player.level().getGameTime();
		StackState prev = DEADEYE_STACKS.get(player.getUUID());
		int next = (prev != null && now - prev.lastTick() <= DEADEYE_DECAY_TICKS)
			? Math.min(DEADEYE_MAX_STACKS, prev.stacks() + 1)
			: 1;
		DEADEYE_STACKS.put(player.getUUID(), new StackState(next, now));
		return next * DEADEYE_CRIT_DMG_PER_STACK;
	}

	public static void clear(final UUID playerId) {
		WARLORD_STACKS.remove(playerId);
		ARCHMAGE_CASTS.remove(playerId);
		DEADEYE_STACKS.remove(playerId);
	}
}
