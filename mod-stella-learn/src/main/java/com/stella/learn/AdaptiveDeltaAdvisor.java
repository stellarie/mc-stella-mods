package com.stella.learn;

import com.stella.mobs.behavior.CombatSituation;
import com.stella.mobs.behavior.TacticId;
import com.stella.mobs.behavior.TacticWeightProvider;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/**
 * Adaptive tactical weight advisor backed by {@link PlayerProfile} habits and lightweight outcome reinforcement.
 *
 * <p>Starts at zero (bit-identical to the frozen core), activates only when a habit clears its threshold or
 * reinforcement is non-zero, keeps at most {@link #MAX_ACTIVE_TACTICS} active tactics (top-K), and clamps every
 * delta to [{@link TacticWeightProvider#MIN_DELTA}, {@link TacticWeightProvider#MAX_DELTA}].
 */
public final class AdaptiveDeltaAdvisor implements TacticWeightProvider {
	public static final int MAX_ACTIVE_TACTICS = 2;
	public static final double RUSH_SHIELD_WEIGHT = 0.45;
	public static final double RUSH_FLANK_WEIGHT = 0.35;
	public static final double RANGED_PEEK_WEIGHT = 0.45;
	public static final double BLOCK_FLANK_WEIGHT = 0.45;
	private static final double EPSILON = 1.0E-9;
	private static final AdaptiveDeltaAdvisor SHARED = new AdaptiveDeltaAdvisor();

	private record ObservedProfile(PlayerProfile profile, long observedAt) {
		private static final ObservedProfile EMPTY = new ObservedProfile(PlayerProfile.EMPTY, 0L);
	}

	private final EnumMap<TacticId, Double> reinforced = new EnumMap<>(TacticId.class);
	private final ConcurrentHashMap<UUID, ObservedProfile> profilesByPlayer = new ConcurrentHashMap<>();
	private volatile ObservedProfile fallbackProfile = ObservedProfile.EMPTY;

	public AdaptiveDeltaAdvisor() {
		for (TacticId tactic : TacticId.values()) {
			this.reinforced.put(tactic, 0.0);
		}
	}

	public static AdaptiveDeltaAdvisor shared() {
		return SHARED;
	}

	public static void register() {
		FabricLoader.getInstance().getObjectShare().put(TacticWeightProvider.OBJECT_SHARE_KEY, SHARED);
		StellaLearn.LOGGER.debug("Registered AdaptiveDeltaAdvisor under {}", TacticWeightProvider.OBJECT_SHARE_KEY);
	}

	@Override
	public double delta(final TacticId tactic, final CombatSituation situation) {
		Objects.requireNonNull(tactic, "tactic");
		Objects.requireNonNull(situation, "situation");
		ObservedProfile snapshot = this.fallbackProfile;
		return delta(tactic, situation, snapshot.profile(), snapshot.observedAt(), LearnConfigStore.get());
	}

	public double delta(final TacticId tactic, final CombatSituation situation, final UUID playerId) {
		Objects.requireNonNull(tactic, "tactic");
		Objects.requireNonNull(situation, "situation");
		Objects.requireNonNull(playerId, "playerId");
		ObservedProfile snapshot = this.profilesByPlayer.getOrDefault(playerId, ObservedProfile.EMPTY);
		return delta(tactic, situation, snapshot.profile(), snapshot.observedAt(), LearnConfigStore.get());
	}

	public double delta(final TacticId tactic, final CombatSituation situation, final ServerPlayer player) {
		Objects.requireNonNull(player, "player");
		ObservedProfile snapshot = this.profilesByPlayer.get(player.getUUID());
		if (snapshot != null) {
			return delta(tactic, situation, snapshot.profile(), snapshot.observedAt(), LearnConfigStore.get());
		}
		return delta(tactic, situation, Profiles.get(player), LearnClock.now(), LearnConfigStore.get());
	}

	public double delta(
		final TacticId tactic,
		final CombatSituation situation,
		final PlayerProfile profile,
		final long now,
		final LearnConfig config
	) {
		Objects.requireNonNull(tactic, "tactic");
		Objects.requireNonNull(situation, "situation");
		return evaluate(situation, profile, now, config).getOrDefault(tactic, 0.0);
	}

	/** Evaluates all tactics for {@code profile}, applying thresholds, reinforcement, clamping, and top-K pruning. */
	public Map<TacticId, Double> evaluate(
		final CombatSituation situation,
		final PlayerProfile profile,
		final long now,
		final LearnConfig config
	) {
		Objects.requireNonNull(situation, "situation");
		PlayerProfile safeProfile = profile == null ? PlayerProfile.EMPTY : profile;
		LearnConfig safeConfig = config == null ? LearnConfig.defaults() : config;

		EnumMap<TacticId, Double> raw = new EnumMap<>(TacticId.class);
		for (TacticId tactic : TacticId.values()) {
			raw.put(tactic, 0.0);
		}

		long halfLife = Math.max(1L, safeConfig.profileHalfLifeTicks());
		double rushShare = Math.max(
			normalizedHabit(safeProfile, Habit.MELEE, now, halfLife, safeConfig.rushSaturation()),
			normalizedHabit(safeProfile, Habit.CHARGE, now, halfLife, safeConfig.moveSaturation())
		);
		double rangedShare = Math.max(
			normalizedHabit(safeProfile, Habit.RANGED, now, halfLife, safeConfig.rangedSaturation()),
			normalizedHabit(safeProfile, Habit.KITE, now, halfLife, safeConfig.moveSaturation())
		);
		double blockShare = normalizedHabit(safeProfile, Habit.BLOCK, now, halfLife, safeConfig.shieldSaturation());

		if (rushShare >= safeConfig.moveThreshold()) {
			addDelta(raw, TacticId.SHIELD_BLOCK, rushShare * RUSH_SHIELD_WEIGHT);
			addDelta(raw, TacticId.FLANK, rushShare * RUSH_FLANK_WEIGHT);
		}
		if (rangedShare >= safeConfig.coverThreshold()) {
			addDelta(raw, TacticId.JIGGLE_PEEK, rangedShare * RANGED_PEEK_WEIGHT);
		}
		if (blockShare >= safeConfig.shieldThreshold()) {
			addDelta(raw, TacticId.FLANK, blockShare * BLOCK_FLANK_WEIGHT);
		}

		synchronized (this) {
			for (TacticId tactic : TacticId.values()) {
				double combined = TacticWeightProvider.clampDelta(
					raw.getOrDefault(tactic, 0.0) + this.reinforced.getOrDefault(tactic, 0.0)
				);
				raw.put(tactic, Math.abs(combined) < EPSILON ? 0.0 : combined);
			}
		}

		return pruneTopK(raw);
	}

	public void observe(final ServerPlayer player) {
		Objects.requireNonNull(player, "player");
		setProfile(player.getUUID(), Profiles.get(player), LearnClock.now());
	}

	public void setProfile(final UUID playerId, final PlayerProfile profile, final long now) {
		Objects.requireNonNull(playerId, "playerId");
		PlayerProfile safeProfile = profile == null ? PlayerProfile.EMPTY : profile;
		this.profilesByPlayer.put(playerId, new ObservedProfile(safeProfile, now));
	}

	public void forgetPlayer(final UUID playerId) {
		Objects.requireNonNull(playerId, "playerId");
		this.profilesByPlayer.remove(playerId);
	}

	public void setProfile(final PlayerProfile profile, final long now) {
		PlayerProfile safeProfile = profile == null ? PlayerProfile.EMPTY : profile;
		this.fallbackProfile = new ObservedProfile(safeProfile, now);
	}

	/** Moves {@code tactic}'s learned reinforcement delta toward {@code outcome} using the configured learning rate. */
	public synchronized void reinforce(final TacticId tactic, final double outcome) {
		Objects.requireNonNull(tactic, "tactic");
		if (!Double.isFinite(outcome)) {
			return;
		}
		double alpha = clamp01(LearnConfigStore.get().rlAlpha());
		double current = this.reinforced.getOrDefault(tactic, 0.0);
		double target = TacticWeightProvider.clampDelta(outcome);
		double next = TacticWeightProvider.clampDelta(current + alpha * (target - current));
		this.reinforced.put(tactic, Math.abs(next) < EPSILON ? 0.0 : next);
	}

	/** Scales all reinforced deltas by {@code factor} in [0, 1]. */
	public synchronized void decay(final double factor) {
		if (!Double.isFinite(factor)) {
			return;
		}
		double clampedFactor = clamp01(factor);
		for (TacticId tactic : TacticId.values()) {
			double next = this.reinforced.getOrDefault(tactic, 0.0) * clampedFactor;
			this.reinforced.put(tactic, Math.abs(next) < EPSILON ? 0.0 : TacticWeightProvider.clampDelta(next));
		}
	}

	public synchronized double reinforcedDelta(final TacticId tactic) {
		Objects.requireNonNull(tactic, "tactic");
		return this.reinforced.getOrDefault(tactic, 0.0);
	}

	public synchronized void reset() {
		for (TacticId tactic : TacticId.values()) {
			this.reinforced.put(tactic, 0.0);
		}
		this.profilesByPlayer.clear();
		this.fallbackProfile = ObservedProfile.EMPTY;
	}

	private static EnumMap<TacticId, Double> pruneTopK(final EnumMap<TacticId, Double> raw) {
		TacticId[] ranked = TacticId.values();
		Arrays.sort(ranked, Comparator
			.comparingDouble((TacticId id) -> Math.abs(raw.getOrDefault(id, 0.0)))
			.reversed()
			.thenComparingInt(Enum::ordinal));

		EnumMap<TacticId, Double> pruned = new EnumMap<>(TacticId.class);
		for (TacticId tactic : TacticId.values()) {
			pruned.put(tactic, 0.0);
		}

		int kept = 0;
		for (TacticId tactic : ranked) {
			if (kept >= MAX_ACTIVE_TACTICS) {
				break;
			}
			double value = raw.getOrDefault(tactic, 0.0);
			if (Math.abs(value) < EPSILON) {
				break;
			}
			pruned.put(tactic, TacticWeightProvider.clampDelta(value));
			kept++;
		}
		return pruned;
	}

	private static double normalizedHabit(
		final PlayerProfile profile,
		final Habit habit,
		final long now,
		final long halfLifeTicks,
		final double saturation
	) {
		if (saturation <= 0.0 || !Double.isFinite(saturation)) {
			return 0.0;
		}
		return clamp01(profile.value(habit, now, halfLifeTicks) / saturation);
	}

	private static void addDelta(final EnumMap<TacticId, Double> deltas, final TacticId tactic, final double amount) {
		deltas.put(tactic, deltas.getOrDefault(tactic, 0.0) + amount);
	}

	private static double clamp01(final double value) {
		if (!Double.isFinite(value)) {
			return 0.0;
		}
		return Math.max(0.0, Math.min(1.0, value));
	}
}
