package com.stella.villages.mission;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.network.BossTelegraphPayload;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;

/**
 * Manages the Nemesis 50%-health delayed enrage state machine:
 * crossing 50% health starts a single 20-tick visible and audible warning persisted on {@link NemesisState};
 * after 20 server ticks, Strength and Speed are applied with the existing duration and strength.
 * Death, mission end, reload, and repeated threshold crossings cannot duplicate or prematurely trigger enrage.
 */
public final class NemesisEnrage {
	public static final int WARNING_TICKS = 20;
	public static final float THRESHOLD_RATIO = 0.5F;

	private NemesisEnrage() {
	}

	/** Starts the 20-tick enrage warning when a living Nemesis crosses <= 50% health for the first time. */
	public static boolean onDamage(final ServerLevel level, final Mob nemesis, final float damage) {
		if (damage <= 0.0F || !nemesis.isAlive()) {
			return false;
		}
		NemesisState state = NemesisState.get(nemesis);
		if (state == null || state.enraged() || state.enragePending()) {
			return false;
		}
		if (nemesis.getHealth() > nemesis.getMaxHealth() * THRESHOLD_RATIO) {
			return false;
		}
		if (!NemesisState.startEnrageWarning(nemesis, WARNING_TICKS)) {
			return false;
		}
		BossTelegraphPayload.sendToNearby(
			level, nemesis.position(), 3.2F, 0xFF3322, WARNING_TICKS, nemesis.getId()
		);
		level.playSound(null, nemesis.getX(), nemesis.getY(), nemesis.getZ(),
			SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.2F, 0.85F);
		level.sendParticles(ParticleTypes.ANGRY_VILLAGER,
			nemesis.getX(), nemesis.getY() + nemesis.getBbHeight() * 0.75, nemesis.getZ(),
			12, 0.45, 0.35, 0.45, 0.05);
		level.sendParticles(ParticleTypes.FLAME,
			nemesis.getX(), nemesis.getY() + 0.5, nemesis.getZ(),
			16, 0.5, 0.4, 0.5, 0.04);
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=nemesis_enrage_warning mission={} entity={} countdown={}",
			McStellaVillages.MOD_ID, state.missionId(), nemesis.getUUID(), WARNING_TICKS
		);
		return true;
	}

	/** Advances a pending enrage countdown by one server tick, applying effects when it reaches zero. */
	public static boolean tick(final ServerLevel level, final Mob nemesis) {
		NemesisState state = NemesisState.get(nemesis);
		if (state == null || !state.enragePending()) {
			return false;
		}
		if (!nemesis.isAlive()) {
			cancel(nemesis, "dead");
			return false;
		}
		if (VillageWorldData.get(level).mission(state.missionId()).isEmpty()) {
			cancel(nemesis, "mission_ended");
			return false;
		}
		int remaining = NemesisState.tickEnrageCountdown(nemesis);
		if (remaining > 0) {
			if (remaining % 5 == 0) {
				level.sendParticles(ParticleTypes.FLAME,
					nemesis.getX(), nemesis.getY() + 0.5, nemesis.getZ(),
					8, 0.35, 0.3, 0.35, 0.03);
			}
			return false;
		}
		if (remaining < 0 || !NemesisState.completeEnrage(nemesis)) {
			return false;
		}
		nemesis.addEffect(new MobEffectInstance(MobEffects.STRENGTH, MissionService.NEMESIS_ENRAGE_DURATION, 0));
		nemesis.addEffect(new MobEffectInstance(MobEffects.SPEED, MissionService.NEMESIS_ENRAGE_DURATION, 0));
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_PILLAR,
			nemesis.position(),
			2.4F,
			0xC81414,
			20,
			nemesis.getId()
		);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			nemesis.position(),
			4.2F,
			0xE01B1B,
			16,
			BossTelegraphPayload.NO_ANCHOR
		);
		level.playSound(null, nemesis.getX(), nemesis.getY(), nemesis.getZ(),
			SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.85F, 1.3F);
		level.sendParticles(ParticleTypes.LAVA,
			nemesis.getX(), nemesis.getY() + 0.5, nemesis.getZ(),
			16, 0.5, 0.5, 0.5, 0.05);
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=nemesis_enraged mission={} entity={} duration={}",
			McStellaVillages.MOD_ID, state.missionId(), nemesis.getUUID(), MissionService.NEMESIS_ENRAGE_DURATION
		);
		return true;
	}

	/** Cancels any pending enrage warning without applying enrage effects. */
	public static boolean cancel(final Mob nemesis, final String reason) {
		NemesisState state = NemesisState.get(nemesis);
		if (state == null || !NemesisState.cancelEnragePending(nemesis)) {
			return false;
		}
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=nemesis_enrage_cancelled mission={} entity={} reason={}",
			McStellaVillages.MOD_ID, state.missionId(), nemesis.getUUID(), reason
		);
		return true;
	}
}
