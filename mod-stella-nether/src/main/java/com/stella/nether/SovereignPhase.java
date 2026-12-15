package com.stella.nether;

import com.stella.nether.SovereignSpecials.Special;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

/**
 * Immutable phase policy and per-Sovereign monotonic phase progression contract for the Blaze Sovereign.
 *
 * <p>Thresholds are evaluated from {@code currentHealth / maxHealth}, excluding absorption:
 * <ul>
 *   <li>{@link #PHASE_I}: above 65% HP (burst and charge)</li>
 *   <li>{@link #PHASE_II}: at or below 65% and above 30% HP (adds {@link Special#BROOD} and offensive specials)</li>
 *   <li>{@link #PHASE_III}: at or below 30% HP (enables {@link Special#VORTEX} and the complete rotation)</li>
 * </ul>
 */
public enum SovereignPhase {
	PHASE_I(
		1,
		1.0,
		true,
		true,
		List.of(),
		SovereignBurst.BURST_EVERY_TICKS,
		SovereignCharge.COOLDOWN_TICKS,
		SovereignSpecials.FIRST_SPECIAL_TICKS,
		SovereignSpecials.SPECIAL_EVERY_TICKS
	),
	PHASE_II(
		2,
		0.65,
		true,
		true,
		List.of(
			Special.FLAME_SPIRAL,
			Special.BROOD,
			Special.DIVE,
			Special.CHARGED_WAVE,
			Special.SOUL_NOVA
		),
		80,
		180,
		SovereignSpecials.FIRST_SPECIAL_TICKS,
		SovereignSpecials.SPECIAL_EVERY_TICKS
	),
	PHASE_III(
		3,
		0.30,
		true,
		true,
		SovereignSpecials.ROTATION,
		60,
		140,
		40,
		120
	);

	/** Health ratio at or below which Phase II begins (65%). */
	public static final double PHASE_II_THRESHOLD = 0.65;
	/** Health ratio at or below which Phase III begins (30%). */
	public static final double PHASE_III_THRESHOLD = 0.30;

	private final int number;
	private final double enterThreshold;
	private final boolean burstEnabled;
	private final boolean chargeEnabled;
	private final List<Special> specialRotation;
	private final int burstEveryTicks;
	private final int chargeCooldownTicks;
	private final int firstSpecialTicks;
	private final int specialEveryTicks;

	SovereignPhase(
		final int number,
		final double enterThreshold,
		final boolean burstEnabled,
		final boolean chargeEnabled,
		final List<Special> specialRotation,
		final int burstEveryTicks,
		final int chargeCooldownTicks,
		final int firstSpecialTicks,
		final int specialEveryTicks
	) {
		this.number = number;
		this.enterThreshold = enterThreshold;
		this.burstEnabled = burstEnabled;
		this.chargeEnabled = chargeEnabled;
		this.specialRotation = List.copyOf(specialRotation);
		this.burstEveryTicks = burstEveryTicks;
		this.chargeCooldownTicks = chargeCooldownTicks;
		this.firstSpecialTicks = firstSpecialTicks;
		this.specialEveryTicks = specialEveryTicks;
	}

	public int number() {
		return this.number;
	}

	public double enterThreshold() {
		return this.enterThreshold;
	}

	public boolean burstEnabled() {
		return this.burstEnabled;
	}

	public boolean chargeEnabled() {
		return this.chargeEnabled;
	}

	public boolean specialsEnabled() {
		return !this.specialRotation.isEmpty();
	}

	public List<Special> specialRotation() {
		return this.specialRotation;
	}

	public boolean allowsSpecial(final Special special) {
		Objects.requireNonNull(special, "special");
		return this.specialRotation.contains(special);
	}

	public @Nullable Special nextSpecial(final int index) {
		if (this.specialRotation.isEmpty()) {
			return null;
		}
		return this.specialRotation.get(Math.floorMod(index, this.specialRotation.size()));
	}

	public int burstEveryTicks() {
		return this.burstEveryTicks;
	}

	public int chargeCooldownTicks() {
		return this.chargeCooldownTicks;
	}

	public int firstSpecialTicks() {
		return this.firstSpecialTicks;
	}

	public int specialEveryTicks() {
		return this.specialEveryTicks;
	}

	public boolean isAtLeast(final SovereignPhase other) {
		Objects.requireNonNull(other, "other");
		return this.ordinal() >= other.ordinal();
	}

	/**
	 * Monotonically advances this phase toward {@code candidate}. Healing or lower-phase candidates never reverse
	 * progression.
	 */
	public SovereignPhase advance(final SovereignPhase candidate) {
		Objects.requireNonNull(candidate, "candidate");
		return candidate.ordinal() > this.ordinal() ? candidate : this;
	}

	public SovereignPhase advanceForRatio(final double ratio) {
		return this.advance(forHealthRatio(ratio));
	}

	public SovereignPhase advanceForHealth(final float currentHealth, final float maxHealth) {
		return this.advance(forHealth(currentHealth, maxHealth));
	}

	public SovereignPhase advanceForEntity(final LivingEntity entity) {
		return this.advance(forEntity(entity));
	}

	/**
	 * Computes {@code currentHealth / maxHealth} clamped to {@code [0.0, 1.0]}, excluding absorption.
	 */
	public static double healthRatio(final float currentHealth, final float maxHealth) {
		if (Float.isNaN(currentHealth) || Float.isNaN(maxHealth) || maxHealth <= 0.0F) {
			return 0.0;
		}
		double ratio = (double) currentHealth / (double) maxHealth;
		if (ratio <= 0.0) {
			return 0.0;
		}
		return Math.min(1.0, ratio);
	}

	/**
	 * Computes {@code entity.getHealth() / entity.getMaxHealth()}, explicitly excluding absorption.
	 */
	public static double healthRatio(final LivingEntity entity) {
		Objects.requireNonNull(entity, "entity");
		return healthRatio(entity.getHealth(), entity.getMaxHealth());
	}

	/**
	 * Resolves the raw phase for a health ratio without encounter history.
	 */
	public static SovereignPhase forHealthRatio(final double ratio) {
		if (Double.isNaN(ratio) || ratio <= PHASE_III_THRESHOLD) {
			return PHASE_III;
		}
		if (ratio <= PHASE_II_THRESHOLD) {
			return PHASE_II;
		}
		return PHASE_I;
	}

	public static SovereignPhase forHealth(final float currentHealth, final float maxHealth) {
		return forHealthRatio(healthRatio(currentHealth, maxHealth));
	}

	public static SovereignPhase forEntity(final LivingEntity entity) {
		return forHealthRatio(healthRatio(entity));
	}

	/**
	 * Per-Sovereign monotonic phase progression tracker. Each encounter owns its own instance so healing never
	 * reverses progression and separate Sovereigns never share phase state.
	 */
	public static final class Progression {
		private SovereignPhase current = PHASE_I;
		private final List<SovereignPhase> transitions = new ArrayList<>();

		public SovereignPhase current() {
			return this.current;
		}

		public boolean hasEntered(final SovereignPhase phase) {
			return this.current.isAtLeast(phase);
		}

		public int transitionCount() {
			return this.transitions.size();
		}

		public List<SovereignPhase> transitions() {
			return List.copyOf(this.transitions);
		}

		/**
		 * Updates progression from a health ratio. Returns {@code true} only when the phase advances.
		 */
		public boolean update(final double ratio) {
			SovereignPhase next = this.current.advanceForRatio(ratio);
			if (next == this.current) {
				return false;
			}
			this.current = next;
			this.transitions.add(next);
			return true;
		}

		public boolean update(final float currentHealth, final float maxHealth) {
			return this.update(healthRatio(currentHealth, maxHealth));
		}

		public boolean update(final LivingEntity entity) {
			return this.update(healthRatio(entity));
		}
	}
}
