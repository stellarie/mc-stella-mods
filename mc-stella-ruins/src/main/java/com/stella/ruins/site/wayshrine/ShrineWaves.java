package com.stella.ruins.site.wayshrine;

import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.Roster;
import com.stella.ruins.world.SiteRun;
import com.stella.ruins.world.WavePlan;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Kills each wave in turn, like the library's wave objective, but every mob appears at a marker of its own kind.
 * A wave that needs more mobs of a kind than the kind has markers reuses the markers in order.
 * On the final wave (when there are at least two waves), the shrine lamp signals a one-shot final assault
 * launching pilgrims from both curved approaches.
 */
public final class ShrineWaves implements Objective {
	private static final double FALLBACK_RING = 3.0;
	public static final int PREP_WAVE_1_TICKS = 200;
	public static final int PREP_WAVE_2_TICKS = 300;
	public static final int PREP_WAVE_3_TICKS = 400;

	private final WavePlan plan;
	private int wave;
	private boolean waitingForWave;
	private long nextWaveAtTick;
	private boolean finalAssaultTriggered;

	public ShrineWaves(final WavePlan plan) {
		this.plan = plan;
	}

	public boolean finalAssaultTriggered() {
		return this.finalAssaultTriggered;
	}

	private static int prepTicksForWave(final int waveIndex) {
		return switch (waveIndex) {
			case 0 -> PREP_WAVE_1_TICKS;
			case 1 -> PREP_WAVE_2_TICKS;
			default -> PREP_WAVE_3_TICKS;
		};
	}

	@Override
	public void start(final SiteRun run) {
		this.wave = 0;
		this.finalAssaultTriggered = false;
		if (!this.plan.waves().isEmpty()) {
			int prepTicks = prepTicksForWave(0);
			this.waitingForWave = true;
			this.nextWaveAtTick = run.level().getGameTime() + prepTicks;
			notifyWaveIncoming(run, 1, prepTicks / 20, false);
		} else {
			this.waitingForWave = false;
			this.nextWaveAtTick = 0L;
		}
	}

	@Override
	public Progress tick(final SiteRun run) {
		if (this.plan.waves().isEmpty()) {
			return Progress.COMPLETE;
		}
		if (this.waitingForWave) {
			if (run.level().getGameTime() < this.nextWaveAtTick) {
				return Progress.RUNNING;
			}
			this.waitingForWave = false;
			this.nextWaveAtTick = 0L;
			boolean finalWave = this.wave + 1 == this.plan.waves().size() && this.plan.waves().size() >= 2;
			boolean twoApproaches = false;
			if (finalWave && !this.finalAssaultTriggered) {
				this.finalAssaultTriggered = true;
				signalLamp(run);
				twoApproaches = true;
			}
			spawn(run, this.plan.waves().get(this.wave), twoApproaches);
			return Progress.RUNNING;
		}
		if (run.alive() > 0) {
			return Progress.RUNNING;
		}
		if (this.wave + 1 >= this.plan.waves().size()) {
			return Progress.COMPLETE;
		}
		this.wave++;
		int prepTicks = prepTicksForWave(this.wave);
		this.waitingForWave = true;
		this.nextWaveAtTick = run.level().getGameTime() + prepTicks;
		notifyWaveIncoming(run, this.wave + 1, prepTicks / 20, true);
		return Progress.RUNNING;
	}

	private static void notifyWaveIncoming(final SiteRun run, final int nextWaveNumber, final int seconds, final boolean clearedPrevious) {
		run.level().playSound(null, run.core(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.2F, 1.0F);
		String message = clearedPrevious
			? "[*] Wave " + (nextWaveNumber - 1) + " cleared! Wave " + nextWaveNumber + " incoming in " + seconds + "s..."
			: "[*] Wayshrine awakened! Wave " + nextWaveNumber + " incoming in " + seconds + "s...";
		Component notice = Component.literal(message);
		for (ServerPlayer player : run.playersNear()) {
			player.sendSystemMessage(notice);
		}
	}

	@Override
	public Hud hud(final SiteRun run) {
		int totalWaves = Math.max(1, this.plan.waves().size());
		int currentWave = Math.min(this.wave + 1, totalWaves);
		if (this.waitingForWave) {
			long now = run.level().getGameTime();
			int seconds = Math.max(1, (int) ((this.nextWaveAtTick - now + 19) / 20));
			float progress = Math.clamp((float) this.wave / totalWaves, 0.0F, 1.0F);
			Component title = this.wave == 0
				? Component.literal("Wayshrine - Preparing Wave 1/" + totalWaves)
				: Component.literal("Wayshrine - Wave " + this.wave + "/" + totalWaves + " Cleared");
			return new Hud(
				title,
				Component.literal("Wave " + currentWave + " incoming in " + seconds + "s..."),
				progress,
				true
			);
		}
		int alive = run.alive();
		int waveSize = this.wave < this.plan.waves().size() ? this.plan.waves().get(this.wave).size() : 0;
		float waveFraction = waveSize > 0 ? Math.clamp(1.0F - (float) alive / waveSize, 0.0F, 1.0F) : 0.0F;
		float progress = Math.clamp((this.wave + waveFraction) / totalWaves, 0.0F, 1.0F);
		if (this.finalAssaultTriggered) {
			return new Hud(
				Component.literal("Wayshrine - Final Assault (Wave " + currentWave + "/" + totalWaves + ")"),
				Component.literal("The lamp flares - defend both approaches (" + alive + " remaining)"),
				progress,
				true
			);
		}
		return new Hud(
			Component.literal("Wayshrine - Wave " + currentWave + "/" + totalWaves),
			Component.literal(alive + " foes remaining"),
			progress,
			true
		);
	}

	private static void signalLamp(final SiteRun run) {
		List<BlockPos> lamps = run.markers(WayshrinePlan.LAMP);
		BlockPos signalAt = lamps.isEmpty() ? run.core().above(4) : lamps.get(0);
		run.level().playSound(null, signalAt, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 1.5F, 0.9F);
		run.level().sendParticles(
			ParticleTypes.SOUL_FIRE_FLAME,
			signalAt.getX() + 0.5,
			signalAt.getY() + 0.7,
			signalAt.getZ() + 0.5,
			16,
			0.4,
			0.4,
			0.4,
			0.03
		);
	}

	/** Spawns one wave at the markers of each kind, or from both approaches for pilgrims during the final assault. */
	static void spawn(final SiteRun run, final Roster roster, final boolean twoApproaches) {
		List<BlockPos> approaches = new ArrayList<>();
		if (twoApproaches) {
			approaches.addAll(run.markers(WayshrinePlan.APPROACH_WEST));
			approaches.addAll(run.markers(WayshrinePlan.APPROACH_EAST));
		}
		Map<String, Integer> used = new HashMap<>();
		for (Roster.Entry entry : roster.entries()) {
			String kind = entry.kind().id();
			List<BlockPos> spots;
			if (twoApproaches && WayshrineMobs.isOrdinaryMob(kind) && approaches.size() >= 2) {
				spots = approaches;
			} else {
				spots = run.markers(WayshrinePlan.spawnMarker(kind));
				if (spots.isEmpty()) {
					String fallbackKind = entry.kind().boss() ? WayshrineMobs.ACOLYTE : WayshrineMobs.PILGRIM;
					spots = run.markers(WayshrinePlan.spawnMarker(fallbackKind));
				}
			}
			for (int i = 0; i < entry.count(); i++) {
				int n = used.merge(kind, 1, Integer::sum) - 1;
				run.spawn(entry.kind(), spots.isEmpty() ? around(run, n) : atSpot(spots.get(n % spots.size())));
			}
		}
	}

	/** Spawns one wave at the markers of each kind. */
	static void spawn(final SiteRun run, final Roster roster) {
		spawn(run, roster, false);
	}

	private static Vec3 atSpot(final BlockPos spot) {
		return new Vec3(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
	}

	/** A spot beside the core, for a layout that names no marker of the kind. */
	private static Vec3 around(final SiteRun run, final int n) {
		double angle = n * Math.PI / 2.0;
		BlockPos core = run.core();
		return new Vec3(core.getX() + 0.5 + Math.cos(angle) * FALLBACK_RING, core.getY() + 1.0, core.getZ() + 0.5 + Math.sin(angle) * FALLBACK_RING);
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("wave", this.wave);
		tag.putBoolean("waitingForWave", this.waitingForWave);
		tag.putLong("nextWaveAtTick", this.nextWaveAtTick);
		tag.putBoolean("finalAssault", this.finalAssaultTriggered);
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.wave = tag.getIntOr("wave", 0);
		this.waitingForWave = tag.getBooleanOr("waitingForWave", false);
		this.nextWaveAtTick = tag.getLongOr("nextWaveAtTick", 0L);
		this.finalAssaultTriggered = tag.getBooleanOr("finalAssault", false);
	}
}
