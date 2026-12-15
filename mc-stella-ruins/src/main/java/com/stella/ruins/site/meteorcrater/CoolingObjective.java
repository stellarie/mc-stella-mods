package com.stella.ruins.site.meteorcrater;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.RuinClock;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinSite;
import com.stella.ruins.world.SiteRun;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * The cooling objective. The meteor is hot. A player who steps into the bowl, or who mines the first ore, starts a
 * timer of 2400 ticks. While it runs the golems strike and each mined ore wakes an Ember Slime. When it ends, the
 * ore that is left turns to cooled meteorite, the slimes die in smoke, and the objective is done.
 * <p>
 * A fight on the rim does not start the timer: only the bowl does, within 12 blocks of the core in all three
 * dimensions. The timer reads {@link RuinClock}, so a test moves it by replacing the clock.
 */
public final class CoolingObjective implements Objective {
	public static final int COOL_TICKS = 2400;
	public static final int SURGE_WARNING_TICKS = 1100;
	public static final int SURGE_TICKS = COOL_TICKS / 2;
	public static final int SURGE_SLIMES = 2;
	public static final double BOWL_RADIUS = 12.0;
	public static final int SLIME_CAP = 6;

	private boolean started;
	private long startTick;
	private boolean surgeWarned;
	private boolean surgeTriggered;

	@Override
	public void start(final SiteRun run) {
		this.started = false;
		this.startTick = 0L;
		this.surgeWarned = false;
		this.surgeTriggered = false;
		List<BlockPos> golemSpots = run.markers(CraterMarkers.GOLEM);
		for (int i = 0; i < golemSpots.size(); i++) {
			Mob golem = run.spawn(CraterMobs.STAR_GOLEM, Vec3.atBottomCenterOf(golemSpots.get(i)));
			if (golem != null) {
				golem.addTag(CraterMobs.SLOT_TAG_PREFIX + i);
			}
		}
		for (BlockPos spot : run.markers(CraterMarkers.SLIME)) {
			Mob slime = run.spawn(CraterMobs.EMBER_SLIME, Vec3.atBottomCenterOf(spot));
			if (slime != null) {
				CraterMobs.size(slime);
			}
		}
		StellaRuins.LOGGER.debug("[RUINS] meteor core={} woke golems={} slimes={}", run.core().toShortString(), golemSpots.size(), run.markers(CraterMarkers.SLIME).size());
	}

	@Override
	public Progress tick(final SiteRun run) {
		ServerLevel level = run.level();
		if (!this.started && playerInBowl(level, run.core())) {
			begin(level, run.core(), "bowl");
		}
		if (this.started) {
			long elapsed = Math.max(0L, RuinClock.now(level) - this.startTick);
			if (elapsed >= COOL_TICKS) {
				cool(run);
				return Progress.COMPLETE;
			}
			if (!this.surgeWarned && elapsed >= SURGE_WARNING_TICKS) {
				warnHeatSurge(run);
			}
			if (!this.surgeTriggered && elapsed >= SURGE_TICKS) {
				triggerHeatSurge(run);
			}
		}
		return Progress.RUNNING;
	}

	@Override
	public Hud hud(final SiteRun run) {
		return hud(run.level());
	}

	/** Live HUD snapshot for this objective against the given level clock. */
	public Hud hud(final ServerLevel level) {
		Component title = Component.translatableWithFallback("objective.mod-stella-ruins.meteor_crater.title", "Meteor Crater");
		if (!this.started) {
			return new Hud(
				title,
				Component.translatableWithFallback("objective.mod-stella-ruins.meteor_crater.hint.enter", "Enter the bowl or mine hot ore to start cooling"),
				0.0F,
				true
			);
		}
		long elapsed = Math.max(0L, RuinClock.now(level) - this.startTick);
		float progress = Math.clamp((float) elapsed / COOL_TICKS, 0.0F, 1.0F);
		int remainingSeconds = (int) Math.ceil(Math.max(0L, COOL_TICKS - elapsed) / 20.0);
		if (this.surgeWarned && !this.surgeTriggered) {
			return new Hud(
				title,
				Component.translatableWithFallback("objective.mod-stella-ruins.meteor_crater.hint.surge", "Heat surge incoming! Extract hot ore (%ds left)", remainingSeconds),
				progress,
				true
			);
		}
		return new Hud(
			title,
			Component.translatableWithFallback("objective.mod-stella-ruins.meteor_crater.hint.cooling", "Mine hot ore before it cools (%ds left)", remainingSeconds),
			progress,
			true
		);
	}

	private void warnHeatSurge(final SiteRun run) {
		this.surgeWarned = true;
		ServerLevel level = run.level();
		BlockPos core = run.core();
		level.sendParticles(ParticleTypes.LAVA, core.getX() + 0.5, core.getY() + 1.5, core.getZ() + 0.5, 16, 1.2, 0.6, 1.2, 0.05);
		level.playSound(null, core, SoundEvents.BLAZE_AMBIENT, SoundSource.HOSTILE, 2.0F, 0.7F);
		StellaRuins.LOGGER.debug("[RUINS] meteor core={} heat surge telegraphed", core.toShortString());
	}

	private void triggerHeatSurge(final SiteRun run) {
		this.surgeTriggered = true;
		ServerLevel level = run.level();
		BlockPos core = run.core();
		level.sendParticles(ParticleTypes.FLAME, core.getX() + 0.5, core.getY() + 1.2, core.getZ() + 0.5, 32, 1.8, 0.8, 1.8, 0.08);
		level.playSound(null, core, SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 2.5F, 0.8F);
		List<BlockPos> slimeSpots = run.markers(CraterMarkers.SLIME);
		int spawned = 0;
		for (int i = 0; i < SURGE_SLIMES; i++) {
			Vec3 at = slimeSpots.isEmpty()
				? Vec3.atBottomCenterOf(core.offset(i == 0 ? 2 : -2, 0, 0))
				: Vec3.atBottomCenterOf(slimeSpots.get(i % slimeSpots.size()));
			Mob slime = run.spawn(CraterMobs.EMBER_SLIME, at);
			if (slime != null) {
				CraterMobs.size(slime);
				spawned++;
			}
		}
		StellaRuins.LOGGER.debug("[RUINS] meteor core={} heat surge spawned slimes={}", core.toShortString(), spawned);
	}

	/** True when a player who counts stands within the bowl radius of the core, in 3D. */
	public static boolean playerInBowl(final ServerLevel level, final BlockPos core) {
		Vec3 centre = Vec3.atCenterOf(core);
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator() && player.isAlive() && player.position().distanceToSqr(centre) <= BOWL_RADIUS * BOWL_RADIUS) {
				return true;
			}
		}
		return false;
	}

	private void begin(final ServerLevel level, final BlockPos core, final String why) {
		this.started = true;
		this.startTick = RuinClock.now(level);
		StellaRuins.LOGGER.debug("[RUINS] meteor core={} timer started ({}) at tick {}", core.toShortString(), why, this.startTick);
	}

	/** A player mined a hot ore block. The first one starts the timer. Returns true when a slime woke. */
	public boolean oreMined(final ServerLevel level, final RuinData.Entry entry, final BlockPos ore) {
		if (!this.started) {
			begin(level, entry.pos(), "ore");
		}
		if (aliveSlimes(level, entry) >= SLIME_CAP) {
			return false;
		}
		Mob slime = CraterMobs.EMBER_SLIME.spawn(level, Vec3.atBottomCenterOf(ore));
		if (slime == null) {
			return false;
		}
		CraterMobs.size(slime);
		entry.addMob(slime.getUUID());
		return true;
	}

	/** How many Ember Slimes of this core's roster still live. */
	public static int aliveSlimes(final ServerLevel level, final RuinData.Entry entry) {
		int count = 0;
		for (UUID id : entry.roster()) {
			Entity mob = level.getEntity(id);
			if (mob != null && mob.isAlive() && mob.entityTags().contains(RuinMobKind.TAG_KIND_PREFIX + "ember_slime")) {
				count++;
			}
		}
		return count;
	}

	private void cool(final SiteRun run) {
		ServerLevel level = run.level();
		int cooled = 0;
		for (BlockPos ore : run.markers(CraterMarkers.ORE)) {
			if (level.getBlockState(ore).is(MeteorBlocks.STARMETAL_ORE)) {
				level.setBlock(ore, MeteorBlocks.COOLED_METEORITE.defaultBlockState(), 3);
				level.sendParticles(ParticleTypes.LARGE_SMOKE, ore.getX() + 0.5, ore.getY() + 1.0, ore.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.02);
				cooled++;
			}
		}
		level.playSound(null, run.core(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 3.0F, 0.6F);
		RuinData.Entry entry = RuinData.get(level).entry(run.core());
		int dead = 0;
		if (entry != null) {
			for (UUID id : entry.roster()) {
				Entity mob = level.getEntity(id);
				if (mob != null && mob.entityTags().contains(RuinMobKind.TAG_KIND_PREFIX + "ember_slime")) {
					level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.getX(), mob.getY() + 0.5, mob.getZ(), 12, 0.3, 0.3, 0.3, 0.03);
					mob.discard();
					dead++;
				}
			}
		}
		StellaRuins.LOGGER.debug("[RUINS] meteor core={} cooled ore={} slimesGone={}", run.core().toShortString(), cooled, dead);
	}

	public boolean started() {
		return this.started;
	}

	public long startTick() {
		return this.startTick;
	}

	public boolean surgeWarned() {
		return this.surgeWarned;
	}

	public boolean surgeTriggered() {
		return this.surgeTriggered;
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putBoolean("started", this.started);
		tag.putLong("start", this.startTick);
		tag.putBoolean("surgeWarned", this.surgeWarned);
		tag.putBoolean("surgeTriggered", this.surgeTriggered);
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.started = tag.getBooleanOr("started", false);
		this.startTick = tag.getLongOr("start", 0L);
		this.surgeWarned = tag.getBooleanOr("surgeWarned", false);
		this.surgeTriggered = tag.getBooleanOr("surgeTriggered", false);
	}

	/** The site of this objective, for events that look one up. */
	static boolean isCrater(final RuinSite site) {
		return site != null && MeteorCraterSite.ID.equals(site.id());
	}
}
