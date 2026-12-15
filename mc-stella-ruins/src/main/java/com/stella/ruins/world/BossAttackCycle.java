package com.stella.ruins.world;

import com.stella.ruins.BossTelegraphPayload;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Shared attack timing state machine for ruin bosses.
 *
 * <p>Tracks each boss independently by {@link UUID} without retaining entity references or scanning
 * the level. Elapsed time is measured against {@link Mob#tickCount} on the existing
 * {@link RuinMobs#ABILITY_TICKS} cadence.
 */
public final class BossAttackCycle {
	/** Minimum allowed telegraph duration in ticks. */
	public static final int MIN_TELEGRAPH_TICKS = 18;

	/** Maximum allowed telegraph duration in ticks. */
	public static final int MAX_TELEGRAPH_TICKS = 25;

	/** Default telegraph duration in ticks before attack resolution. */
	public static final int DEFAULT_TELEGRAPH_TICKS = 20;

	/** Default recovery duration in ticks after attack resolution. */
	public static final int DEFAULT_RECOVERY_TICKS = 20;

	/** Default active duration in ticks for instant-resolution attacks. */
	public static final int DEFAULT_ACTIVE_TICKS = 0;

	/** Shared ability tick cadence inherited from {@link RuinMobs}. */
	public static final int ABILITY_CADENCE_TICKS = RuinMobs.ABILITY_TICKS;

	/** Lifecycle states of a boss special attack. */
	public enum State {
		IDLE,
		TELEGRAPH,
		ACTIVE,
		RECOVERY
	}

	/** Visual and audio warning emitted before an attack resolves. */
	public record TelegraphCue(
		ParticleOptions particle,
		SoundEvent sound,
		float volume,
		float pitch,
		double radius
	) {
		public static final TelegraphCue DEFAULT = new TelegraphCue(
			ParticleTypes.FLAME,
			SoundEvents.BLAZE_AMBIENT,
			1.4F,
			0.7F,
			1.2
		);

		public TelegraphCue {
			Objects.requireNonNull(particle, "particle");
			Objects.requireNonNull(sound, "sound");
			if (radius < 0.0) {
				throw new IllegalArgumentException("radius must be >= 0");
			}
		}
	}

	/** Timing and telegraph definition for a single boss special attack. */
	public record AttackSpec(
		String id,
		int telegraphTicks,
		int activeTicks,
		int recoveryTicks,
		TelegraphCue cue
	) {
		public AttackSpec {
			if (id == null || id.isBlank()) {
				throw new IllegalArgumentException("id must be non-blank");
			}
			if (telegraphTicks < MIN_TELEGRAPH_TICKS || telegraphTicks > MAX_TELEGRAPH_TICKS) {
				throw new IllegalArgumentException(
					"telegraphTicks must be in [" + MIN_TELEGRAPH_TICKS + ", " + MAX_TELEGRAPH_TICKS + "], got " + telegraphTicks
				);
			}
			if (activeTicks < 0) {
				throw new IllegalArgumentException("activeTicks must be >= 0, got " + activeTicks);
			}
			if (recoveryTicks < DEFAULT_RECOVERY_TICKS) {
				throw new IllegalArgumentException("recoveryTicks must be >= " + DEFAULT_RECOVERY_TICKS + ", got " + recoveryTicks);
			}
			Objects.requireNonNull(cue, "cue");
		}

		/** Creates an attack spec with default 20-tick telegraph and 20-tick recovery. */
		public static AttackSpec of(final String id) {
			return new AttackSpec(id, DEFAULT_TELEGRAPH_TICKS, DEFAULT_ACTIVE_TICKS, DEFAULT_RECOVERY_TICKS, TelegraphCue.DEFAULT);
		}

		/** Creates an attack spec with default 20-tick telegraph and a mechanic-specific recovery. */
		public static AttackSpec of(final String id, final int recoveryTicks) {
			return new AttackSpec(id, DEFAULT_TELEGRAPH_TICKS, DEFAULT_ACTIVE_TICKS, recoveryTicks, TelegraphCue.DEFAULT);
		}

		/** Creates an attack spec with custom telegraph, recovery, and warning cue. */
		public static AttackSpec of(
			final String id,
			final int telegraphTicks,
			final int recoveryTicks,
			final TelegraphCue cue
		) {
			return new AttackSpec(id, telegraphTicks, DEFAULT_ACTIVE_TICKS, recoveryTicks, cue);
		}
	}

	/** Callback invoked once when an attack transitions from {@link State#TELEGRAPH} to {@link State#ACTIVE}. */
	@FunctionalInterface
	public interface AttackResolver {
		void resolve(Mob mob, ServerLevel level, Vec3 anchor);
	}

	/** Optional predicate checked while telegraphing or active; returning false cancels the attack. */
	@FunctionalInterface
	public interface AttackValidator {
		boolean isValid(Mob mob, ServerLevel level);
	}

	private static final class Entry {
		final AttackSpec spec;
		final Vec3 anchor;
		final AttackResolver resolver;
		final @Nullable AttackValidator validator;
		State state;
		int stateStartTick;
		int phaseEndTick;

		Entry(
			final AttackSpec spec,
			final Vec3 anchor,
			final AttackResolver resolver,
			final @Nullable AttackValidator validator,
			final int nowTick
		) {
			this.spec = spec;
			this.anchor = anchor;
			this.resolver = resolver;
			this.validator = validator;
			this.state = State.TELEGRAPH;
			this.stateStartTick = nowTick;
			this.phaseEndTick = nowTick + spec.telegraphTicks();
		}
	}

	private static final List<BossAttackCycle> ALL_CYCLES = new CopyOnWriteArrayList<>();
	private static final List<Consumer<UUID>> CLEANUP_LISTENERS = new CopyOnWriteArrayList<>();

	private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

	public BossAttackCycle() {
		ALL_CYCLES.add(this);
	}

	/** Registers a cleanup callback invoked when a mob is unloaded, removed, or dies. */
	public static void registerCleanupListener(final Consumer<UUID> listener) {
		CLEANUP_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
	}

	/** Releases tracked state for {@code mobId} across every cycle and registered auxiliary map. */
	public static void releaseAllCycles(final UUID mobId) {
		for (BossAttackCycle cycle : ALL_CYCLES) {
			cycle.release(mobId);
		}
		for (Consumer<UUID> listener : CLEANUP_LISTENERS) {
			listener.accept(mobId);
		}
	}

	/** Current state of {@code mob}, or {@link State#IDLE} if no cycle is active. */
	public State stateOf(final Mob mob) {
		return stateOf(mob.getUUID());
	}

	/** Current state of {@code mobId}, or {@link State#IDLE} if no cycle is active. */
	public State stateOf(final UUID mobId) {
		Entry entry = entries.get(mobId);
		return entry == null ? State.IDLE : entry.state;
	}

	/** Identifier of the currently tracked attack for {@code mobId}, or {@code null} when idle. */
	public @Nullable String activeAttackId(final UUID mobId) {
		Entry entry = entries.get(mobId);
		return entry == null ? null : entry.spec.id();
	}

	/** True when {@code mob} is alive, not removed, and currently {@link State#IDLE}. */
	public boolean canStart(final Mob mob) {
		return isMobValid(mob) && stateOf(mob) == State.IDLE;
	}

	/** True when this cycle currently holds state for {@code mobId}. */
	public boolean isTracked(final UUID mobId) {
		return entries.containsKey(mobId);
	}

	/** Number of bosses currently tracked by this cycle. */
	public int trackedCount() {
		return entries.size();
	}

	/** Ticks elapsed in the current non-idle state according to {@link Mob#tickCount}. */
	public int elapsedTicks(final Mob mob) {
		Entry entry = entries.get(mob.getUUID());
		if (entry == null) {
			return 0;
		}
		return Math.max(0, mob.tickCount - entry.stateStartTick);
	}

	/** Ticks remaining in the current non-idle state according to {@link Mob#tickCount}. */
	public int remainingTicks(final Mob mob) {
		Entry entry = entries.get(mob.getUUID());
		if (entry == null) {
			return 0;
		}
		return Math.max(0, entry.phaseEndTick - mob.tickCount);
	}

	/** Begins a telegraphed attack if {@code mob} is idle and valid. */
	public boolean begin(
		final Mob mob,
		final ServerLevel level,
		final AttackSpec spec,
		final Vec3 anchor,
		final AttackResolver resolver
	) {
		return begin(mob, level, spec, anchor, resolver, null);
	}

	/** Begins a telegraphed attack if {@code mob} is idle, valid, and passes {@code validator}. */
	public boolean begin(
		final Mob mob,
		final ServerLevel level,
		final AttackSpec spec,
		final Vec3 anchor,
		final AttackResolver resolver,
		final @Nullable AttackValidator validator
	) {
		Objects.requireNonNull(mob, "mob");
		Objects.requireNonNull(level, "level");
		Objects.requireNonNull(spec, "spec");
		Objects.requireNonNull(anchor, "anchor");
		Objects.requireNonNull(resolver, "resolver");
		if (!canStart(mob)) {
			return false;
		}
		if (validator != null && !validator.isValid(mob, level)) {
			return false;
		}
		Entry entry = new Entry(spec, anchor, resolver, validator, mob.tickCount);
		if (entries.putIfAbsent(mob.getUUID(), entry) != null) {
			return false;
		}
		emitTelegraphWarning(level, mob, anchor, spec.cue(), true);
		emitTelegraphOverlay(level, mob, anchor, spec);
		return true;
	}

	/**
	 * Advances the attack state for {@code mob} using {@link Mob#tickCount}.
	 *
	 * <p>Attack resolution never runs during {@link State#TELEGRAPH}. Invalid, dead, or removed
	 * mobs have their attack cancelled and state released immediately.
	 */
	public State tick(final Mob mob, final ServerLevel level) {
		UUID id = mob.getUUID();
		Entry entry = entries.get(id);
		if (entry == null) {
			return State.IDLE;
		}
		if (!isMobValid(mob)) {
			entries.remove(id);
			return State.IDLE;
		}
		if ((entry.state == State.TELEGRAPH || entry.state == State.ACTIVE)
			&& entry.validator != null
			&& !entry.validator.isValid(mob, level)) {
			entries.remove(id);
			return State.IDLE;
		}
		int now = mob.tickCount;
		switch (entry.state) {
			case TELEGRAPH -> {
				if (now >= entry.phaseEndTick) {
					entry.state = State.ACTIVE;
					entry.stateStartTick = now;
					entry.phaseEndTick = now + entry.spec.activeTicks();
					emitAttackExecutionVfx(level, mob, entry.anchor, entry.spec);
					entry.resolver.resolve(mob, level, entry.anchor);
					if (!isMobValid(mob)) {
						entries.remove(id);
						return State.IDLE;
					}
					if (entry.spec.activeTicks() == 0) {
						entry.state = State.RECOVERY;
						entry.stateStartTick = now;
						entry.phaseEndTick = now + entry.spec.recoveryTicks();
						return State.RECOVERY;
					}
					return State.ACTIVE;
				}
				emitTelegraphWarning(level, mob, entry.anchor, entry.spec.cue(), false);
				return State.TELEGRAPH;
			}
			case ACTIVE -> {
				if (now >= entry.phaseEndTick) {
					entry.state = State.RECOVERY;
					entry.stateStartTick = now;
					entry.phaseEndTick = now + entry.spec.recoveryTicks();
					return State.RECOVERY;
				}
				return State.ACTIVE;
			}
			case RECOVERY -> {
				if (now >= entry.phaseEndTick) {
					entries.remove(id);
					return State.IDLE;
				}
				return State.RECOVERY;
			}
			case IDLE -> {
				entries.remove(id);
				return State.IDLE;
			}
		}
		return State.IDLE;
	}

	/** Cancels any in-progress attack for {@code mob} and releases its state. */
	public boolean cancel(final Mob mob) {
		return cancel(mob.getUUID());
	}

	/** Cancels any in-progress attack for {@code mobId} and releases its state. */
	public boolean cancel(final UUID mobId) {
		return entries.remove(mobId) != null;
	}

	/** Releases tracked state for {@code mob} after death, removal, or encounter termination. */
	public void release(final Mob mob) {
		release(mob.getUUID());
	}

	/** Releases tracked state for {@code mobId} after death, removal, or encounter termination. */
	public void release(final UUID mobId) {
		entries.remove(mobId);
	}

	/** Releases tracked state for all mobs in an ended encounter. */
	public void releaseAll(final Collection<UUID> mobIds) {
		for (UUID id : mobIds) {
			entries.remove(id);
		}
	}

	/** Releases all tracked boss states. */
	public void clear() {
		entries.clear();
	}

	private static boolean isMobValid(final Mob mob) {
		return mob.isAlive() && !mob.isRemoved();
	}

	private static void emitTelegraphWarning(
		final ServerLevel level,
		final Mob mob,
		final Vec3 anchor,
		final TelegraphCue cue,
		final boolean playSound
	) {
		double radius = cue.radius();
		if (radius > 0.0) {
			for (int i = 0; i < 8; i++) {
				double angle = i * (Math.PI / 4.0);
				level.sendParticles(
					cue.particle(),
					anchor.x + Math.cos(angle) * radius,
					anchor.y + 0.15,
					anchor.z + Math.sin(angle) * radius,
					1,
					0.0,
					0.0,
					0.0,
					0.0
				);
			}
		} else {
			level.sendParticles(cue.particle(), anchor.x, anchor.y + 0.5, anchor.z, 8, 0.3, 0.3, 0.3, 0.02);
		}
		if (playSound) {
			level.playSound(null, mob.blockPosition(), cue.sound(), SoundSource.HOSTILE, cue.volume(), cue.pitch());
		}
	}

	private static void emitTelegraphOverlay(
		final ServerLevel level,
		final Mob mob,
		final Vec3 anchor,
		final AttackSpec spec
	) {
		double radius = spec.cue().radius();
		if (radius <= 0.0) {
			return;
		}
		String id = spec.id().toLowerCase(java.util.Locale.ROOT);
		boolean isCorridor = id.contains("charge") || id.contains("dash") || id.contains("line");
		if (isCorridor) {
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_CORRIDOR,
				anchor,
				mob.getYRot(),
				(float) Math.max(4.0, radius * 3.0),
				(float) Math.max(1.5, radius),
				0xE8B454,
				spec.telegraphTicks(),
				mob.getId()
			);
		} else {
			BossTelegraphPayload.sendToNearby(
				level,
				BossTelegraphPayload.SHAPE_CIRCLE,
				anchor,
				0.0F,
				(float) radius,
				0.0F,
				0xE8B454,
				spec.telegraphTicks(),
				mob.getId()
			);
		}
	}

	private static void emitAttackExecutionVfx(
		final ServerLevel level,
		final Mob mob,
		final Vec3 anchor,
		final AttackSpec spec
	) {
		double radius = spec.cue().radius();
		if (radius <= 0.0) {
			return;
		}
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_PILLAR,
			anchor,
			0.0F,
			(float) Math.max(0.75, radius * 0.45),
			8.0F,
			0xFFD24C,
			16,
			BossTelegraphPayload.NO_SOURCE
		);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			anchor,
			0.0F,
			(float) (radius * 1.25),
			0.0F,
			0x82EBFF,
			14,
			BossTelegraphPayload.NO_SOURCE
		);
	}
}
