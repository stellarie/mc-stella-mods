package com.stella.mobs.behavior;

import com.stella.mobs.config.CombatRole;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Unified server-side tactical combat goal with single {@link Goal.Flag#MOVE} ownership.
 *
 * <p>Samples {@link CombatSituation}, evaluates frozen-core baseline scores plus bounded
 * {@link TacticWeightProvider} deltas for {@link TacticId#FLANK}, {@link TacticId#JIGGLE_PEEK},
 * {@link TacticId#SHIELD_BLOCK}, and {@link TacticId#RETREAT_AND_RALLY}, and executes the winning
 * maneuver. All dwell, phase, repath, and cooldown timers use {@code mob.tickCount}.
 */
public class TacticalCombatGoal<T extends PathfinderMob> extends Goal {
	public static final double MIN_ACTIVATION_SCORE = 0.25;
	public static final double LOW_HEALTH_THRESHOLD = 0.35;
	public static final double SHIELD_ENGAGE_RANGE = 8.0;
	public static final double FLANK_MIN_DISTANCE = 2.5;
	public static final double FLANK_MAX_DISTANCE = 18.0;
	public static final double FLANK_LATERAL_OFFSET = 4.5;
	public static final double PEEK_LATERAL_OFFSET = 2.5;
	public static final double FLANK_SPEED = 1.15;
	public static final double PEEK_SPEED = 1.1;
	public static final double RETREAT_SPEED = 1.2;

	public static final int DWELL_TICKS = 60;
	public static final int REEVAL_INTERVAL_TICKS = 40;
	public static final int REPATH_INTERVAL_TICKS = 10;
	public static final int SHIELD_HOLD_TICKS = 20;
	public static final int SHIELD_COOLDOWN_TICKS = 40;
	public static final int RETREAT_COOLDOWN_TICKS = 60;
	public static final int PEEK_HIDE_TICKS = 15;
	public static final int PEEK_EXPOSE_TICKS = 45;

	private static final float LOOK_TURN_SPEED = 30.0F;
	private static final double COVER_ARRIVAL_SQR = 2.25;
	private static final double MELEE_STRIKE_REACH = 3.0;
	private static final double MELEE_STRIKE_REACH_SQR = MELEE_STRIKE_REACH * MELEE_STRIKE_REACH;
	private static final double RETREAT_FALLBACK_DISTANCE = 6.0;

	private final T mob;
	private final EnumMap<TacticId, Double> lastEvaluatedScores = new EnumMap<>(TacticId.class);
	private final EnumMap<TacticId, Integer> cooldownUntilTicks = new EnumMap<>(TacticId.class);

	private @Nullable LivingEntity target;
	private @Nullable LivingEntity pendingTarget;
	private @Nullable CombatSituation lastSituation;
	private @Nullable TacticId activeTactic;
	private @Nullable TacticId pendingTactic;
	private int activeTacticStartedTick;
	private int dwellUntilTick;
	private int nextReevalTick;
	private int nextRepathTick;

	private boolean shieldRaisedByGoal;
	private int shieldReleaseTick;
	private int flankDirection = 1;
	private @Nullable Vec3 claimedCoverSpot;
	private boolean peekingOut;
	private int nextPeekPhaseTick;

	public TacticalCombatGoal(final T mob) {
		this.mob = Objects.requireNonNull(mob, "mob");
		this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
	}

	/**
	 * Frozen-core baseline utility score for {@code tactic} in {@code situation}.
	 */
	public static double baselineScore(final TacticId tactic, final CombatSituation situation) {
		Objects.requireNonNull(tactic, "tactic");
		Objects.requireNonNull(situation, "situation");

		return switch (tactic) {
			case SHIELD_BLOCK -> {
				if (!situation.hasShield()) {
					yield 0.0;
				}
				double score = situation.distance() <= SHIELD_ENGAGE_RANGE ? 0.55 : 0.20;
				if (situation.targetChasing()) {
					score += 0.25;
				}
				if (situation.mobHealthShare() <= 0.6) {
					score += 0.15;
				}
				yield score;
			}
			case RETREAT_AND_RALLY -> {
				if (situation.mobHealthShare() > 0.55) {
					yield 0.10;
				}
				double score = situation.mobHealthShare() <= LOW_HEALTH_THRESHOLD ? 0.70 : 0.35;
				if (situation.targetChasing()) {
					score += 0.15;
				}
				if (situation.allyCount() > 0) {
					score += 0.15;
				}
				yield score;
			}
			case JIGGLE_PEEK -> {
				if (!situation.hasCover()) {
					yield 0.0;
				}
				double score = situation.ranged() ? 0.65 : 0.30;
				if (situation.distance() >= 4.0) {
					score += 0.15;
				}
				yield score;
			}
			case FLANK -> {
				if (situation.distance() < FLANK_MIN_DISTANCE
					|| situation.distance() > FLANK_MAX_DISTANCE
					|| situation.allyCount() < 1) {
					yield 0.10;
				}
				double score = 0.25;
				if (situation.allyCount() >= 2) {
					score += 0.10;
				}
				if (situation.mobHealthShare() > LOW_HEALTH_THRESHOLD) {
					score += 0.05;
				}
				yield score;
			}
		};
	}

	/**
	 * Evaluates all tactics using frozen-core baselines plus bounded {@link TacticWeightProvider} deltas.
	 */
	public static EnumMap<TacticId, Double> evaluateScores(final CombatSituation situation) {
		Objects.requireNonNull(situation, "situation");
		EnumMap<TacticId, Double> scores = new EnumMap<>(TacticId.class);
		for (TacticId tactic : TacticId.values()) {
			double baseline = baselineScore(tactic, situation);
			scores.put(tactic, TacticWeightProvider.resolveWeight(tactic, situation, baseline));
		}
		return scores;
	}

	/**
	 * Read-only accessor for the currently executing tactic, or {@code null} when inactive.
	 */
	public @Nullable TacticId getActiveTactic() {
		return this.activeTactic;
	}

	/**
	 * Read-only snapshot of the most recently evaluated tactic scores.
	 */
	public Map<TacticId, Double> getLastEvaluatedScores() {
		return Collections.unmodifiableMap(new EnumMap<>(this.lastEvaluatedScores));
	}

	/**
	 * Read-only accessor for the most recently sampled {@link CombatSituation}.
	 */
	public @Nullable CombatSituation getLastSituation() {
		return this.lastSituation;
	}

	/**
	 * Returns the {@code mob.tickCount} when the current tactic started.
	 */
	public int getActiveTacticStartedTick() {
		return this.activeTacticStartedTick;
	}

	/**
	 * Returns {@code true} if {@code tactic} is currently on cooldown according to {@code mob.tickCount}.
	 */
	public boolean isTacticCoolingDown(final TacticId tactic) {
		Integer until = this.cooldownUntilTicks.get(tactic);
		return until != null && this.mob.tickCount < until;
	}

	@Override
	public boolean canUse() {
		if (!this.mob.isAlive()) {
			return false;
		}
		LivingEntity currentTarget = this.mob.getTarget();
		if (currentTarget == null || !currentTarget.isAlive()) {
			return false;
		}

		TacticId winner = this.sampleAndSelect(currentTarget);
		if (winner == null) {
			return false;
		}

		this.pendingTarget = currentTarget;
		this.pendingTactic = winner;
		return true;
	}

	@Override
	public boolean canContinueToUse() {
		if (!this.mob.isAlive() || this.target == null || !this.target.isAlive() || this.mob.getTarget() != this.target) {
			return false;
		}
		return this.activeTactic != null;
	}

	@Override
	public void start() {
		this.flankDirection = (this.mob.getId() & 1) == 0 ? 1 : -1;
		this.target = this.pendingTarget;
		TacticId tactic = this.pendingTactic;
		this.pendingTarget = null;
		this.pendingTactic = null;
		if (tactic != null) {
			this.enterTactic(tactic);
		}
	}

	@Override
	public void stop() {
		this.cleanupActiveTactic();
		this.mob.getNavigation().stop();
		this.activeTactic = null;
		this.target = null;
		this.pendingTactic = null;
		this.pendingTarget = null;
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		if (this.target == null || !this.target.isAlive() || this.activeTactic == null) {
			return;
		}

		int now = this.mob.tickCount;
		this.mob.getLookControl().setLookAt(this.target, LOOK_TURN_SPEED, LOOK_TURN_SPEED);

		if (this.activeTactic == TacticId.SHIELD_BLOCK && now >= this.shieldReleaseTick) {
			this.lowerShield();
			this.cooldownUntilTicks.put(TacticId.SHIELD_BLOCK, now + SHIELD_COOLDOWN_TICKS);
			this.reevaluateNow();
			if (this.activeTactic == null) {
				return;
			}
		} else if (now >= this.dwellUntilTick && now >= this.nextReevalTick) {
			this.reevaluateNow();
			if (this.activeTactic == null) {
				return;
			}
		}

		switch (this.activeTactic) {
			case FLANK -> this.tickFlank(now);
			case JIGGLE_PEEK -> this.tickJigglePeek(now);
			case SHIELD_BLOCK -> this.tickShieldBlock();
			case RETREAT_AND_RALLY -> this.tickRetreatAndRally(now);
		}
	}

	private void reevaluateNow() {
		if (this.target == null) {
			this.activeTactic = null;
			return;
		}

		TacticId next = this.sampleAndSelect(this.target);
		this.nextReevalTick = this.mob.tickCount + REEVAL_INTERVAL_TICKS;
		if (next == null) {
			this.cleanupActiveTactic();
			this.activeTactic = null;
			return;
		}

		if (next != this.activeTactic) {
			this.cleanupActiveTactic();
			this.enterTactic(next);
		}
	}

	private @Nullable TacticId sampleAndSelect(final LivingEntity currentTarget) {
		CombatSituation situation = CombatSituation.sample(this.mob, currentTarget);
		this.lastSituation = situation;

		EnumMap<TacticId, Double> scores = evaluateScores(situation);
		this.lastEvaluatedScores.clear();
		this.lastEvaluatedScores.putAll(scores);

		TacticId best = null;
		double bestScore = MIN_ACTIVATION_SCORE;
		for (TacticId candidate : TacticId.values()) {
			if (!this.isEligible(candidate, situation, currentTarget)) {
				continue;
			}
			double score = scores.getOrDefault(candidate, 0.0);
			if (score >= bestScore && (best == null || score > bestScore)) {
				best = candidate;
				bestScore = score;
			}
		}
		return best;
	}

	private boolean isEligible(final TacticId tactic, final CombatSituation situation, final LivingEntity currentTarget) {
		if (this.isTacticCoolingDown(tactic)) {
			return false;
		}
		boolean holdingFightStance = this.isHoldingFightStance();
		return switch (tactic) {
			case SHIELD_BLOCK -> !this.hasShieldUseGoal()
				&& situation.hasShield()
				&& this.findShieldHand() != null
				&& situation.distance() <= SHIELD_ENGAGE_RANGE;
			case JIGGLE_PEEK -> situation.hasCover() && situation.distance() > MELEE_STRIKE_REACH;
			case FLANK -> !situation.ranged()
				&& !(this.mob instanceof Guardian)
				&& situation.allyCount() >= 1
				&& situation.distance() > MELEE_STRIKE_REACH
				&& situation.distance() <= FLANK_MAX_DISTANCE
				&& (!holdingFightStance || situation.distance() > 4.0)
				&& this.hasStraightChargingMeleeAlly(currentTarget);
			case RETREAT_AND_RALLY -> !holdingFightStance && situation.mobHealthShare() <= LOW_HEALTH_THRESHOLD;
		};
	}

	private boolean hasStraightChargingMeleeAlly(final LivingEntity currentTarget) {
		double radius = CombatSituation.ALLY_RADIUS;
		double radiusSqr = radius * radius;
		List<Monster> allies = this.mob.level().getEntitiesOfClass(
			Monster.class,
			this.mob.getBoundingBox().inflate(radius),
			other -> other != this.mob
				&& other.isAlive()
				&& other.getTarget() == currentTarget
				&& this.mob.distanceToSqr(other) <= radiusSqr
		);
		for (Monster ally : allies) {
			if (isStraightChargingMeleeAlly(ally)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isStraightChargingMeleeAlly(final Monster ally) {
		if (ReactiveState.get(ally).getRole() == CombatRole.RANGED
			|| ally instanceof RangedAttackMob
			|| ally instanceof Guardian) {
			return false;
		}
		for (WrappedGoal wrapped : ally.getGoalSelector().getAvailableGoals()) {
			if (wrapped.getGoal() instanceof TacticalCombatGoal<?> tacticalGoal
				&& (tacticalGoal.getActiveTactic() != null || tacticalGoal.pendingTactic != null)) {
				return false;
			}
		}
		return true;
	}

	private boolean hasShieldUseGoal() {
		for (WrappedGoal wrapped : this.mob.getGoalSelector().getAvailableGoals()) {
			if (wrapped.getGoal() instanceof ShieldUseGoal<?>) {
				return true;
			}
		}
		return false;
	}

	private boolean isHoldingFightStance() {
		boolean hasStanceGoal = false;
		for (WrappedGoal wrapped : this.mob.getGoalSelector().getAvailableGoals()) {
			if (wrapped.getGoal() instanceof StanceGoal<?>) {
				hasStanceGoal = true;
				break;
			}
		}
		if (!hasStanceGoal) {
			return false;
		}
		return Stance.of(this.mob) == Stance.FIGHT;
	}

	private void enterTactic(final TacticId tactic) {
		int now = this.mob.tickCount;
		this.activeTactic = tactic;
		this.activeTacticStartedTick = now;
		this.dwellUntilTick = now + DWELL_TICKS;
		this.nextReevalTick = now + REEVAL_INTERVAL_TICKS;
		this.nextRepathTick = now;

		switch (tactic) {
			case FLANK -> this.flankDirection = -this.flankDirection;
			case JIGGLE_PEEK -> {
				this.peekingOut = false;
				this.nextPeekPhaseTick = now + PEEK_HIDE_TICKS;
				this.acquireCoverSpot();
			}
			case SHIELD_BLOCK -> {
				this.raiseShield();
				this.shieldReleaseTick = now + SHIELD_HOLD_TICKS;
			}
			case RETREAT_AND_RALLY -> {
				// Cooldown is armed when leaving retreat so it cannot thrash back-to-back.
			}
		}
	}

	private void cleanupActiveTactic() {
		if (this.activeTactic == TacticId.SHIELD_BLOCK) {
			this.lowerShield();
		}
		if (this.activeTactic == TacticId.RETREAT_AND_RALLY) {
			this.cooldownUntilTicks.put(TacticId.RETREAT_AND_RALLY, this.mob.tickCount + RETREAT_COOLDOWN_TICKS);
		}
		if (this.claimedCoverSpot != null) {
			CoverSearch.release(this.mob);
			this.claimedCoverSpot = null;
		}
		this.peekingOut = false;
	}

	private void tickFlank(final int now) {
		if (this.target == null) {
			return;
		}
		if (this.mob.distanceToSqr(this.target) <= MELEE_STRIKE_REACH_SQR) {
			this.cleanupActiveTactic();
			this.activeTactic = null;
			return;
		}
		if (now < this.nextRepathTick) {
			return;
		}
		this.nextRepathTick = now + REPATH_INTERVAL_TICKS;

		Vec3 toTarget = this.target.position().subtract(this.mob.position());
		double flat = Math.hypot(toTarget.x, toTarget.z);
		if (flat < 1.0E-4) {
			return;
		}

		double perpX = (-toTarget.z / flat) * this.flankDirection;
		double perpZ = (toTarget.x / flat) * this.flankDirection;
		double forwardStep = Math.max(0.0, flat - FLANK_MIN_DISTANCE) * 0.5;
		double destX = this.mob.getX() + (toTarget.x / flat) * forwardStep + perpX * FLANK_LATERAL_OFFSET;
		double destZ = this.mob.getZ() + (toTarget.z / flat) * forwardStep + perpZ * FLANK_LATERAL_OFFSET;

		boolean moved = this.mob.getNavigation().moveTo(destX, this.target.getY(), destZ, FLANK_SPEED);
		if (!moved) {
			this.flankDirection = -this.flankDirection;
		}
	}

	private void tickJigglePeek(final int now) {
		if (this.target == null) {
			return;
		}
		if (this.claimedCoverSpot == null) {
			this.acquireCoverSpot();
		}
		if (this.claimedCoverSpot == null) {
			this.cleanupActiveTactic();
			this.activeTactic = null;
			return;
		}

		// Yield during the expose/fire window so ranged/kit attack goals can fire uninterrupted.
		if (now >= this.nextPeekPhaseTick) {
			this.cooldownUntilTicks.put(TacticId.JIGGLE_PEEK, now + PEEK_EXPOSE_TICKS);
			this.cleanupActiveTactic();
			this.activeTactic = null;
			return;
		}

		if (now < this.nextRepathTick) {
			return;
		}
		this.nextRepathTick = now + REPATH_INTERVAL_TICKS;

		if (this.mob.position().distanceToSqr(this.claimedCoverSpot) > COVER_ARRIVAL_SQR) {
			this.mob.getNavigation().moveTo(
				this.claimedCoverSpot.x,
				this.claimedCoverSpot.y,
				this.claimedCoverSpot.z,
				PEEK_SPEED
			);
		}
	}

	private void tickShieldBlock() {
		this.mob.getNavigation().stop();
		if (!this.mob.isUsingItem()) {
			this.raiseShield();
		}
	}

	private void tickRetreatAndRally(final int now) {
		if (this.target == null || now < this.nextRepathTick) {
			return;
		}
		this.nextRepathTick = now + REPATH_INTERVAL_TICKS;

		Monster ally = this.findNearestRallyAlly(this.target);
		if (ally != null) {
			this.mob.getNavigation().moveTo(ally, RETREAT_SPEED);
			return;
		}

		Vec3 fleePos = FleePositions.away(this.mob, this.target.position());
		if (fleePos != null) {
			this.mob.getNavigation().moveTo(fleePos.x, fleePos.y, fleePos.z, RETREAT_SPEED);
			return;
		}

		Vec3 away = this.mob.position().subtract(this.target.position());
		double flat = Math.hypot(away.x, away.z);
		if (flat > 1.0E-4) {
			double destX = this.mob.getX() + (away.x / flat) * RETREAT_FALLBACK_DISTANCE;
			double destZ = this.mob.getZ() + (away.z / flat) * RETREAT_FALLBACK_DISTANCE;
			this.mob.getNavigation().moveTo(destX, this.mob.getY(), destZ, RETREAT_SPEED);
		}
	}

	private void acquireCoverSpot() {
		if (!(this.target instanceof Player player)) {
			return;
		}
		Optional<Vec3> spot = CoverSearch.hidden(this.mob, player);
		if (spot.isPresent()) {
			this.claimedCoverSpot = spot.get();
			CoverSearch.claim(this.mob, this.claimedCoverSpot);
		}
	}

	private @Nullable Monster findNearestRallyAlly(final LivingEntity currentTarget) {
		double radius = CombatSituation.ALLY_RADIUS;
		double radiusSqr = radius * radius;
		List<Monster> allies = this.mob.level().getEntitiesOfClass(
			Monster.class,
			this.mob.getBoundingBox().inflate(radius),
			other -> other != this.mob && other.isAlive() && this.mob.distanceToSqr(other) <= radiusSqr
		);

		Monster best = null;
		double bestDistSqr = Double.POSITIVE_INFINITY;
		double mobToTargetSqr = this.mob.distanceToSqr(currentTarget);
		for (Monster candidate : allies) {
			double distSqr = this.mob.distanceToSqr(candidate);
			boolean safer = candidate.distanceToSqr(currentTarget) >= mobToTargetSqr;
			double weightedDist = safer ? distSqr : distSqr * 1.5;
			if (weightedDist < bestDistSqr) {
				bestDistSqr = weightedDist;
				best = candidate;
			}
		}
		return best;
	}

	private @Nullable InteractionHand findShieldHand() {
		if (this.mob.getOffhandItem().is(Items.SHIELD)) {
			return InteractionHand.OFF_HAND;
		}
		if (this.mob.getMainHandItem().is(Items.SHIELD)) {
			return InteractionHand.MAIN_HAND;
		}
		return null;
	}

	private void raiseShield() {
		InteractionHand hand = this.findShieldHand();
		if (hand == null) {
			return;
		}
		this.mob.startUsingItem(hand);
		this.shieldRaisedByGoal = true;
	}

	private void lowerShield() {
		if (this.shieldRaisedByGoal && this.mob.isUsingItem()) {
			this.mob.stopUsingItem();
		}
		this.shieldRaisedByGoal = false;
	}
}
