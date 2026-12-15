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
	private static final int INTERMISSION_TICKS = 60;

	private final WavePlan plan;
	private int wave;
	private int intermissionTicks;
	private boolean finalAssaultTriggered;

	public ShrineWaves(final WavePlan plan) {
		this.plan = plan;
	}

	public boolean finalAssaultTriggered() {
		return this.finalAssaultTriggered;
	}

	@Override
	public void start(final SiteRun run) {
		this.wave = 0;
		this.intermissionTicks = 0;
		this.finalAssaultTriggered = false;
		if (!this.plan.waves().isEmpty()) {
			spawn(run, this.plan.waves().get(0), false);
		}
	}

	@Override
	public Progress tick(final SiteRun run) {
		if (this.plan.waves().isEmpty()) {
			return Progress.COMPLETE;
		}
		if (run.alive() > 0) {
			return Progress.RUNNING;
		}
		if (this.wave + 1 >= this.plan.waves().size()) {
			return Progress.COMPLETE;
		}
		if (this.intermissionTicks == 0) {
			this.intermissionTicks = INTERMISSION_TICKS;
			notifyWaveCleared(run);
			return Progress.RUNNING;
		}
		this.intermissionTicks--;
		if (this.intermissionTicks > 0) {
			return Progress.RUNNING;
		}
		this.wave++;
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

	private static void notifyWaveCleared(final SiteRun run) {
		run.level().playSound(null, run.core(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.2F, 1.0F);
		Component notice = Component.literal("[*] Wave cleared! Next wave incoming in 3s...");
		for (ServerPlayer player : run.playersNear()) {
			player.sendSystemMessage(notice);
		}
	}

	@Override
	public Hud hud(final SiteRun run) {
		int totalWaves = Math.max(1, this.plan.waves().size());
		int currentWave = Math.min(this.wave + 1, totalWaves);
		int alive = run.alive();
		int waveSize = this.wave < this.plan.waves().size() ? this.plan.waves().get(this.wave).size() : 0;
		float waveFraction = waveSize > 0 ? Math.clamp(1.0F - (float) alive / waveSize, 0.0F, 1.0F) : 0.0F;
		float progress = Math.clamp((this.wave + waveFraction) / totalWaves, 0.0F, 1.0F);
		if (this.intermissionTicks > 0) {
			int seconds = (this.intermissionTicks + 19) / 20;
			return new Hud(
				Component.literal("Wayshrine — Wave " + currentWave + "/" + totalWaves + " Cleared"),
				Component.literal("Next wave incoming in " + seconds + "s..."),
				progress,
				true
			);
		}
		if (this.finalAssaultTriggered) {
			return new Hud(
				Component.literal("Wayshrine — Final Assault (Wave " + currentWave + "/" + totalWaves + ")"),
				Component.literal("The lamp flares — defend both approaches (" + alive + " remaining)"),
				progress,
				true
			);
		}
		return new Hud(
			Component.literal("Wayshrine — Wave " + currentWave + "/" + totalWaves),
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
			List<BlockPos> spots = twoApproaches && WayshrineMobs.PILGRIM.equals(kind) && approaches.size() >= 2
				? approaches
				: run.markers(WayshrinePlan.spawnMarker(kind));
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
		tag.putInt("intermissionTicks", this.intermissionTicks);
		tag.putBoolean("finalAssault", this.finalAssaultTriggered);
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.wave = tag.getIntOr("wave", 0);
		this.intermissionTicks = tag.getIntOr("intermissionTicks", 0);
		this.finalAssaultTriggered = tag.getBooleanOr("finalAssault", false);
	}
}
