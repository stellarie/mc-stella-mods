package com.stella.learn;

import com.stella.mobs.behavior.CombatSituation;
import com.stella.mobs.behavior.TacticId;
import com.stella.mobs.behavior.TacticWeightProvider;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;

/**
 * Verifies {@link AdaptiveDeltaAdvisor} ObjectShare registration, zero-init fallback,
 * bounded habit biasing with top-K pruning and reinforcement/decay, and that spawned
 * monsters carry zero competing legacy {@code com.stella.learn} goals.
 */
public class AdaptiveDeltaGameTest {
	private static final double EPSILON = 1.0E-9;
	private static final long NOW = 1000L;
	private static final CombatSituation NEUTRAL_SITUATION = new CombatSituation(
		1.0,
		1.0,
		6.0,
		0,
		true,
		false,
		false,
		false
	);

	@GameTest
	public void objectShareResolvesToAdaptiveDeltaAdvisor(final GameTestHelper helper) {
		TacticWeightProvider provider = TacticWeightProvider.current();
		boolean resolved = provider instanceof AdaptiveDeltaAdvisor && provider == AdaptiveDeltaAdvisor.shared();
		StellaLearn.LOGGER.info(
			"[BEHAVIOR] test=objectShareResolvesToAdaptiveDeltaAdvisor RESULT resolved={} provider={}",
			resolved,
			provider == null ? "null" : provider.getClass().getSimpleName()
		);
		helper.assertTrue(resolved, "TacticWeightProvider.current() did not resolve to AdaptiveDeltaAdvisor.shared()");
		helper.succeed();
	}

	@GameTest
	public void zeroInitFallbackReturnsZeroWhenNoHabitClearsThreshold(final GameTestHelper helper) {
		AdaptiveDeltaAdvisor advisor = AdaptiveDeltaAdvisor.shared();
		LearnConfig config = LearnConfig.defaults();
		long halfLife = config.profileHalfLifeTicks();
		try {
			advisor.reset();
			for (TacticId tactic : TacticId.values()) {
				double delta = TacticWeightProvider.resolveDelta(tactic, NEUTRAL_SITUATION);
				helper.assertTrue(Math.abs(delta) < EPSILON, "expected 0.0 for empty profile on " + tactic + ", got " + delta);
			}

			// Sub-threshold habits must still yield 0.0 for every tactic.
			PlayerProfile subThreshold = PlayerProfile.EMPTY
				.record(Habit.MELEE, config.rushSaturation() * config.moveThreshold() * 0.5, NOW, halfLife)
				.record(Habit.RANGED, config.rangedSaturation() * config.coverThreshold() * 0.5, NOW, halfLife)
				.record(Habit.BLOCK, config.shieldSaturation() * config.shieldThreshold() * 0.5, NOW, halfLife);
			advisor.setProfile(subThreshold, NOW);

			int nonZeroCount = 0;
			for (TacticId tactic : TacticId.values()) {
				double delta = TacticWeightProvider.resolveDelta(tactic, NEUTRAL_SITUATION);
				if (Math.abs(delta) >= EPSILON) {
					nonZeroCount++;
				}
			}
			StellaLearn.LOGGER.info(
				"[BEHAVIOR] test=zeroInitFallbackReturnsZeroWhenNoHabitClearsThreshold RESULT nonZeroCount={}",
				nonZeroCount
			);
			helper.assertTrue(nonZeroCount == 0, "expected 0 non-zero deltas below threshold, got " + nonZeroCount);
		} finally {
			advisor.reset();
		}
		helper.succeed();
	}

	@GameTest
	public void boundedHabitBiasingTopKAndReinforcementDecay(final GameTestHelper helper) {
		AdaptiveDeltaAdvisor advisor = new AdaptiveDeltaAdvisor();
		LearnConfig config = LearnConfig.defaults();
		long halfLife = config.profileHalfLifeTicks();

		// 1. Rush habit -> SHIELD_BLOCK and FLANK
		PlayerProfile rushProfile = PlayerProfile.EMPTY.record(Habit.MELEE, config.rushSaturation(), NOW, halfLife);
		Map<TacticId, Double> rushDeltas = advisor.evaluate(NEUTRAL_SITUATION, rushProfile, NOW, config);
		helper.assertTrue(rushDeltas.get(TacticId.SHIELD_BLOCK) > 0.0, "rush should bias SHIELD_BLOCK positively");
		helper.assertTrue(rushDeltas.get(TacticId.FLANK) > 0.0, "rush should bias FLANK positively");
		helper.assertTrue(Math.abs(rushDeltas.get(TacticId.JIGGLE_PEEK)) < EPSILON, "rush should not bias JIGGLE_PEEK");

		// 2. Ranged / kite habit -> JIGGLE_PEEK
		PlayerProfile kiteProfile = PlayerProfile.EMPTY.record(Habit.KITE, config.moveSaturation(), NOW, halfLife);
		Map<TacticId, Double> kiteDeltas = advisor.evaluate(NEUTRAL_SITUATION, kiteProfile, NOW, config);
		helper.assertTrue(kiteDeltas.get(TacticId.JIGGLE_PEEK) > 0.0, "kite should bias JIGGLE_PEEK positively");

		// 3. Shield / turtle habit -> FLANK
		PlayerProfile blockProfile = PlayerProfile.EMPTY.record(Habit.BLOCK, config.shieldSaturation(), NOW, halfLife);
		Map<TacticId, Double> blockDeltas = advisor.evaluate(NEUTRAL_SITUATION, blockProfile, NOW, config);
		helper.assertTrue(blockDeltas.get(TacticId.FLANK) > 0.0, "block should bias FLANK positively");

		// 4. Top-K pruning (at most MAX_ACTIVE_TACTICS = 2 non-zero tactics even when all 3 habits fire) and clamping
		PlayerProfile allHabits = PlayerProfile.EMPTY
			.record(Habit.MELEE, config.rushSaturation(), NOW, halfLife)
			.record(Habit.RANGED, config.rangedSaturation(), NOW, halfLife)
			.record(Habit.BLOCK, config.shieldSaturation(), NOW, halfLife);
		Map<TacticId, Double> combinedDeltas = advisor.evaluate(NEUTRAL_SITUATION, allHabits, NOW, config);
		int activeCount = 0;
		for (TacticId tactic : TacticId.values()) {
			double value = combinedDeltas.getOrDefault(tactic, 0.0);
			helper.assertTrue(
				value >= TacticWeightProvider.MIN_DELTA - EPSILON && value <= TacticWeightProvider.MAX_DELTA + EPSILON,
				"delta out of bounds for " + tactic + ": " + value
			);
			if (Math.abs(value) >= EPSILON) {
				activeCount++;
			}
		}
		helper.assertTrue(
			activeCount <= AdaptiveDeltaAdvisor.MAX_ACTIVE_TACTICS,
			"expected at most " + AdaptiveDeltaAdvisor.MAX_ACTIVE_TACTICS + " active tactics, got " + activeCount
		);

		// 5. Outcome reinforcement and decay
		advisor.reinforce(TacticId.RETREAT_AND_RALLY, 5.0);
		double afterPositive = advisor.reinforcedDelta(TacticId.RETREAT_AND_RALLY);
		helper.assertTrue(afterPositive > 0.0 && afterPositive <= TacticWeightProvider.MAX_DELTA, "positive reinforcement out of range: " + afterPositive);

		advisor.decay(0.5);
		double afterDecay = advisor.reinforcedDelta(TacticId.RETREAT_AND_RALLY);
		helper.assertTrue(afterDecay > 0.0 && afterDecay < afterPositive, "decay should shrink reinforced delta: " + afterDecay);

		advisor.reinforce(TacticId.RETREAT_AND_RALLY, -5.0);
		advisor.reinforce(TacticId.RETREAT_AND_RALLY, -5.0);
		advisor.reinforce(TacticId.RETREAT_AND_RALLY, -5.0);
		double afterNegative = advisor.reinforcedDelta(TacticId.RETREAT_AND_RALLY);
		helper.assertTrue(
			afterNegative < afterDecay && afterNegative >= TacticWeightProvider.MIN_DELTA,
			"negative reinforcement should move delta down within bounds: " + afterNegative
		);

		StellaLearn.LOGGER.info(
			"[BEHAVIOR] test=boundedHabitBiasingTopKAndReinforcementDecay RESULT rushShield={} kitePeek={} blockFlank={} activeCount={} reinforced={} decayed={} negative={}",
			rushDeltas.get(TacticId.SHIELD_BLOCK),
			kiteDeltas.get(TacticId.JIGGLE_PEEK),
			blockDeltas.get(TacticId.FLANK),
			activeCount,
			afterPositive,
			afterDecay,
			afterNegative
		);
		helper.succeed();
	}

	@GameTest
	public void perPlayerProfilesDoNotClobberEachOtherInMultiplayer(final GameTestHelper helper) {
		AdaptiveDeltaAdvisor advisor = new AdaptiveDeltaAdvisor();
		LearnConfig config = LearnConfig.defaults();
		long now = LearnClock.now();
		long halfLife = config.profileHalfLifeTicks();

		ServerPlayer rushPlayer = helper.makeMockServerPlayerInLevel();
		ServerPlayer kitePlayer = helper.makeMockServerPlayerInLevel();
		helper.assertTrue(
			!rushPlayer.getUUID().equals(kitePlayer.getUUID()),
			"mock players must have distinct UUIDs"
		);

		PlayerProfile rushProfile = PlayerProfile.EMPTY.record(Habit.MELEE, config.rushSaturation(), now, halfLife);
		PlayerProfile kiteProfile = PlayerProfile.EMPTY.record(Habit.KITE, config.moveSaturation(), now, halfLife);
		Profiles.set(rushPlayer, rushProfile);
		Profiles.set(kitePlayer, kiteProfile);

		advisor.observe(rushPlayer);
		advisor.observe(kitePlayer);

		double rushShield = advisor.delta(TacticId.SHIELD_BLOCK, NEUTRAL_SITUATION, rushPlayer.getUUID());
		double rushPeek = advisor.delta(TacticId.JIGGLE_PEEK, NEUTRAL_SITUATION, rushPlayer.getUUID());
		double kitePeek = advisor.delta(TacticId.JIGGLE_PEEK, NEUTRAL_SITUATION, kitePlayer.getUUID());
		double kiteShield = advisor.delta(TacticId.SHIELD_BLOCK, NEUTRAL_SITUATION, kitePlayer.getUUID());
		double fallbackShield = advisor.delta(TacticId.SHIELD_BLOCK, NEUTRAL_SITUATION);
		double unknownPeek = advisor.delta(TacticId.JIGGLE_PEEK, NEUTRAL_SITUATION, UUID.randomUUID());

		StellaLearn.LOGGER.info(
			"[BEHAVIOR] test=perPlayerProfilesDoNotClobberEachOtherInMultiplayer RESULT rushShield={} rushPeek={} kitePeek={} kiteShield={} fallbackShield={} unknownPeek={}",
			rushShield,
			rushPeek,
			kitePeek,
			kiteShield,
			fallbackShield,
			unknownPeek
		);

		helper.assertTrue(rushShield > 0.0, "rushPlayer SHIELD_BLOCK delta was clobbered: " + rushShield);
		helper.assertTrue(Math.abs(rushPeek) < EPSILON, "rushPlayer leaked JIGGLE_PEEK delta: " + rushPeek);
		helper.assertTrue(kitePeek > 0.0, "kitePlayer JIGGLE_PEEK delta was clobbered: " + kitePeek);
		helper.assertTrue(Math.abs(kiteShield) < EPSILON, "kitePlayer leaked SHIELD_BLOCK delta: " + kiteShield);
		helper.assertTrue(Math.abs(fallbackShield) < EPSILON, "observe() polluted global fallback profile: " + fallbackShield);
		helper.assertTrue(Math.abs(unknownPeek) < EPSILON, "unobserved player leaked delta: " + unknownPeek);
		helper.succeed();
	}

	@GameTest
	public void spawnedMonstersHaveZeroLegacyLearnGoals(final GameTestHelper helper) {
		helper.setTime(LearnArena.NIGHT_TIME);
		Mob zombie = StanceFixtures.unscaled(helper, EntityTypes.ZOMBIE, 2, 2);
		Mob skeleton = StanceFixtures.unscaled(helper, EntityTypes.SKELETON, 4, 2);

		int zombieLegacyGoals = countLegacyLearnGoals(zombie);
		int skeletonLegacyGoals = countLegacyLearnGoals(skeleton);

		StellaLearn.LOGGER.info(
			"[BEHAVIOR] test=spawnedMonstersHaveZeroLegacyLearnGoals RESULT zombieLegacyGoals={} skeletonLegacyGoals={}",
			zombieLegacyGoals,
			skeletonLegacyGoals
		);
		helper.assertTrue(zombieLegacyGoals == 0, "zombie had " + zombieLegacyGoals + " legacy com.stella.learn goals");
		helper.assertTrue(skeletonLegacyGoals == 0, "skeleton had " + skeletonLegacyGoals + " legacy com.stella.learn goals");
		helper.succeed();
	}

	private static int countLegacyLearnGoals(final Mob mob) {
		int count = 0;
		for (WrappedGoal wrapped : mob.getGoalSelector().getAvailableGoals()) {
			if (wrapped.getGoal().getClass().getName().startsWith("com.stella.learn.")) {
				count++;
			}
		}
		return count;
	}
}
