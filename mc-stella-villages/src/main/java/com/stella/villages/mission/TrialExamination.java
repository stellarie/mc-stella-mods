package com.stella.villages.mission;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageWorldData.MissionRecord;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/**
 * Distinct server-side examination cues for each job trial encounter: instruction text, sound, and particle pattern.
 */
public final class TrialExamination {
	/** Server-side cue profile for one job. */
	public record Cue(
		String job,
		String instruction,
		SoundEvent sound,
		float volume,
		float pitch,
		SimpleParticleType particle,
		int particleCount
	) {
	}

	/** Recorded emission of an examination cue scoped to a specific trial encounter. */
	public record EmittedCue(
		UUID missionId,
		UUID encounterEntityId,
		UUID ownerId,
		String job,
		String instruction,
		Identifier soundId,
		Identifier particleId
	) {
	}

	private static final Cue ARCHER = new Cue(
		"archer",
		"Archer Examination: keep your footing, read the draw, and strike the trial boss from range.",
		SoundEvents.ARROW_SHOOT,
		1.1F,
		0.95F,
		ParticleTypes.CRIT,
		14
	);
	private static final Cue FIGHTER = new Cue(
		"fighter",
		"Fighter Examination: hold the line, break the trial boss's guard, and finish it in close combat.",
		SoundEvents.ANVIL_LAND,
		0.9F,
		1.15F,
		ParticleTypes.SWEEP_ATTACK,
		6
	);
	private static final Cue MAGE = new Cue(
		"mage",
		"Mage Examination: channel your focus, outmaneuver the trial boss, and shatter it with arcane force.",
		SoundEvents.ENCHANTMENT_TABLE_USE,
		1.1F,
		1.05F,
		ParticleTypes.ENCHANT,
		20
	);
	private static final Cue PRIEST = new Cue(
		"priest",
		"Priest Examination: endure the trial boss's assault, stand steadfast, and purify the field.",
		SoundEvents.BELL_BLOCK,
		1.2F,
		1.1F,
		ParticleTypes.HAPPY_VILLAGER,
		14
	);
	private static final Cue DEFAULT = new Cue(
		RpgJobs.NONE,
		"Job Examination: defeat the trial boss to prove your mastery.",
		SoundEvents.EXPERIENCE_ORB_PICKUP,
		1.0F,
		0.9F,
		ParticleTypes.CLOUD,
		10
	);

	private static volatile @Nullable Consumer<EmittedCue> recorder;

	private TrialExamination() {
	}

	/** Test seam: observes server-generated examination cues without altering runtime behavior. */
	public static void setRecorder(final @Nullable Consumer<EmittedCue> listener) {
		recorder = listener;
	}

	/** Returns the distinct cue profile for the given job key. */
	public static Cue cueFor(final @Nullable String job) {
		if (job == null || job.isBlank()) {
			return DEFAULT;
		}
		return switch (job.toLowerCase(Locale.ROOT)) {
			case "archer" -> ARCHER;
			case "fighter" -> FIGHTER;
			case "mage" -> MAGE;
			case "priest" -> PRIEST;
			default -> DEFAULT;
		};
	}

	/** Emits the server-side instruction, sound, and particles scoped to this trial boss encounter. */
	public static EmittedCue emit(
		final ServerLevel level,
		final MissionRecord mission,
		final Mob boss,
		final @Nullable String job,
		final @Nullable ServerPlayer owner
	) {
		Cue cue = cueFor(job);
		level.playSound(
			null,
			boss.getX(),
			boss.getY(),
			boss.getZ(),
			cue.sound(),
			SoundSource.HOSTILE,
			cue.volume(),
			cue.pitch()
		);
		level.sendParticles(
			cue.particle(),
			boss.getX(),
			boss.getY() + boss.getBbHeight() * 0.6,
			boss.getZ(),
			cue.particleCount(),
			0.5,
			0.35,
			0.5,
			0.05
		);
		if (owner != null && owner.getUUID().equals(mission.ownerId()) && owner.level() == level) {
			JobTrainer.say(owner, cue.instruction());
		}
		Identifier soundId = BuiltInRegistries.SOUND_EVENT.getKey(cue.sound());
		Identifier particleId = BuiltInRegistries.PARTICLE_TYPE.getKey(cue.particle());
		EmittedCue emitted = new EmittedCue(
			mission.id(),
			boss.getUUID(),
			mission.ownerId(),
			cue.job(),
			cue.instruction(),
			soundId == null ? Identifier.parse("minecraft:empty") : soundId,
			particleId == null ? Identifier.parse("minecraft:empty") : particleId
		);
		Consumer<EmittedCue> listener = recorder;
		if (listener != null) {
			listener.accept(emitted);
		}
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=trial_examination_cue mission={} entity={} owner={} job={} sound={} particle={}",
			McStellaVillages.MOD_ID,
			emitted.missionId(),
			emitted.encounterEntityId(),
			emitted.ownerId(),
			emitted.job(),
			emitted.soundId(),
			emitted.particleId()
		);
		return emitted;
	}
}
