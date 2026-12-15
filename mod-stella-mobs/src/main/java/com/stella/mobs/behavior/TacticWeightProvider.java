package com.stella.mobs.behavior;

import com.stella.mobs.StellaMobs;
import java.util.Objects;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import org.jspecify.annotations.Nullable;

/**
 * Optional adaptive delta provider for tactical weights, resolved via Fabric {@link ObjectShare}.
 *
 * <p>When no provider is registered under {@link #OBJECT_SHARE_KEY}, or when a provider throws or returns
 * a non-finite value, resolution falls back to pure frozen-core baseline weights (delta {@code 0.0}).
 * Valid deltas are clamped to [{@link #MIN_DELTA}, {@link #MAX_DELTA}].
 */
@FunctionalInterface
public interface TacticWeightProvider {
	String OBJECT_SHARE_KEY = "mod-stella-mobs:tactic-weights";
	double MIN_DELTA = -0.5;
	double MAX_DELTA = 0.5;

	/**
	 * Computes an adaptive weight delta for {@code tactic} in {@code situation}.
	 */
	double delta(TacticId tactic, CombatSituation situation);

	/**
	 * Clamps a raw delta to [{@link #MIN_DELTA}, {@link #MAX_DELTA}], returning {@code 0.0} for NaN or infinite values.
	 */
	static double clampDelta(final double rawDelta) {
		if (!Double.isFinite(rawDelta)) {
			return 0.0;
		}
		return Math.max(MIN_DELTA, Math.min(MAX_DELTA, rawDelta));
	}

	/**
	 * Returns the registered {@link TacticWeightProvider} from Fabric {@link ObjectShare}, or {@code null} if absent
	 * or of an incompatible type.
	 */
	static @Nullable TacticWeightProvider current() {
		try {
			ObjectShare share = FabricLoader.getInstance().getObjectShare();
			Object value = share.get(OBJECT_SHARE_KEY);
			if (value instanceof TacticWeightProvider provider) {
				return provider;
			}
		} catch (RuntimeException exception) {
			StellaMobs.LOGGER.warn("Failed to read tactic weight provider from ObjectShare", exception);
		}
		return null;
	}

	/**
	 * Resolves a bounded adaptive delta from the registered provider, or {@code 0.0} when absent or invalid.
	 */
	static double resolveDelta(final TacticId tactic, final CombatSituation situation) {
		Objects.requireNonNull(tactic, "tactic");
		Objects.requireNonNull(situation, "situation");

		TacticWeightProvider provider = current();
		if (provider == null) {
			return 0.0;
		}
		try {
			return clampDelta(provider.delta(tactic, situation));
		} catch (RuntimeException exception) {
			StellaMobs.LOGGER.warn("TacticWeightProvider threw for {}; falling back to frozen core", tactic, exception);
			return 0.0;
		}
	}

	/**
	 * Combines a frozen-core baseline weight with the bounded adaptive delta from {@link #resolveDelta}.
	 */
	static double resolveWeight(final TacticId tactic, final CombatSituation situation, final double baselineWeight) {
		double safeBaseline = Double.isFinite(baselineWeight) ? baselineWeight : 0.0;
		return safeBaseline + resolveDelta(tactic, situation);
	}
}
