package com.stella.nether;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.zombie.Zombie;

/**
 * Sovereign three-phase progression (AC1, AC2): Phase I at 100% HP (burst + charge only),
 * Phase II at 65% HP (unlocks BROOD and offensive specials), Phase III at 30% HP (enables VORTEX),
 * with non-reversing thresholds on healing and independent tracking per Sovereign.
 */
public class SovereignPhaseGameTest {
	static final double PHASE_TWO_THRESHOLD = 0.65;
	static final double PHASE_THREE_THRESHOLD = 0.30;

	private static void setHealthFraction(final Blaze sovereign, final double fraction) {
		sovereign.setHealth((float) Math.max(1.0, sovereign.getMaxHealth() * fraction));
	}

	private static Zombie durableTarget(final GameTestHelper helper, final SovereignSpecialsGameTest.Scene scene, final double offsetX) {
		Zombie target = SovereignSpecialsGameTest.standIn(helper, scene, scene.floor().add(offsetX, 0.0, 0.0));
		target.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4));
		target.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0));
		return target;
	}

	@GameTest(environment = "mod-stella-nether-test:phase_one", maxTicks = 400)
	public void phaseOneAtFullHealthUsesNoSpecialsThroughNormalScheduler(final GameTestHelper helper) {
		SovereignSpecialsGameTest.Scene scene = SovereignSpecialsGameTest.scene(helper, 12);
		Zombie target = durableTarget(helper, scene, 6.0);
		int[] ticks = new int[1];
		int window = SovereignSpecials.FIRST_SPECIAL_TICKS + 40;
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(SovereignSpecialsGameTest.ready(scene, target), "the arena's entities are not loaded"))
			.thenExecute(() -> {
				scene.sovereign().setTarget(target);
				SovereignSpecials.resume(scene.sovereign(), SovereignSpecials.FIRST_SPECIAL_TICKS);
				StellaNether.LOGGER.info("[BEHAVIOR] test=phaseOneRotation state=started hpFraction=1.00");
			})
			.thenWaitUntil(() -> {
				ticks[0]++;
				if (ticks[0] % 5 == 0) {
					StellaNether.LOGGER.info("[BEHAVIOR] test=phaseOneRotation tick={} specials={}", ticks[0], SovereignSpecials.history(scene.sovereign()).size());
				}
				helper.assertTrue(ticks[0] >= window, "waiting for phase I scheduler window");
			})
			.thenExecute(() -> {
				List<SovereignSpecials.Special> cast = SovereignSpecials.history(scene.sovereign());
				NetherTestSupport.result("phaseOneRotation", "hpFraction=1.00 window=" + window + " specials=" + cast);
				SovereignSpecials.Cast last = SovereignSpecials.lastCast(scene.sovereign());
				if (last != null) {
					last.spawned().forEach(Entity::discard);
				}
				SovereignSpecialsGameTest.end(helper, scene, target);
				helper.assertTrue(cast.isEmpty(), "Phase I Sovereign should not cast specials through the scheduler, but cast " + cast);
			})
			.thenSucceed();
	}

	@GameTest(environment = "mod-stella-nether-test:phase_two", maxTicks = 600)
	public void phaseTwoAtSixtyFivePercentUnlocksSpecialsWithoutVortexAndNeverReversesOnHeal(final GameTestHelper helper) {
		SovereignSpecialsGameTest.Scene scene = SovereignSpecialsGameTest.scene(helper, 12);
		Zombie target = durableTarget(helper, scene, 6.0);
		int[] ticks = new int[1];
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(SovereignSpecialsGameTest.ready(scene, target), "the arena's entities are not loaded"))
			.thenExecute(() -> {
				// Adjacent value above 65% stays Phase I; dropping to exact 65% enters Phase II; healing to 100% keeps Phase II.
				setHealthFraction(scene.sovereign(), PHASE_TWO_THRESHOLD + 0.02);
			})
			.thenIdle(1)
			.thenExecute(() -> setHealthFraction(scene.sovereign(), PHASE_TWO_THRESHOLD))
			.thenIdle(1)
			.thenExecute(() -> {
				setHealthFraction(scene.sovereign(), 1.0);
				scene.sovereign().setTarget(target);
				SovereignSpecials.resume(scene.sovereign(), SovereignSpecials.FIRST_SPECIAL_TICKS);
				StellaNether.LOGGER.info("[BEHAVIOR] test=phaseTwoNoReverse state=healedAfterThreshold hpFraction=1.00");
			})
			.thenWaitUntil(() -> {
				ticks[0]++;
				if (ticks[0] % 5 == 0) {
					StellaNether.LOGGER.info("[BEHAVIOR] test=phaseTwoNoReverse tick={} specials={}", ticks[0], SovereignSpecials.history(scene.sovereign()));
				}
				helper.assertTrue(SovereignSpecials.history(scene.sovereign()).size() >= 1, "Phase II Sovereign has not cast a special yet");
			})
			.thenExecute(() -> {
				List<SovereignSpecials.Special> cast = SovereignSpecials.history(scene.sovereign());
				boolean noVortex = !cast.contains(SovereignSpecials.Special.VORTEX);
				NetherTestSupport.result("phaseTwoNoReverse", "cast=" + cast + " noVortex=" + noVortex);
				SovereignSpecials.Cast last = SovereignSpecials.lastCast(scene.sovereign());
				if (last != null) {
					last.spawned().forEach(Entity::discard);
				}
				SovereignSpecialsGameTest.end(helper, scene, target);
				helper.assertTrue(!cast.isEmpty() && noVortex, "Phase II after heal cast " + cast);
			})
			.thenSucceed();
	}

	@GameTest(environment = "mod-stella-nether-test:phase_three", maxTicks = 600)
	public void skippedThresholdToThirtyPercentReachesPhaseThreeAndNeverOverlapsCharge(final GameTestHelper helper) {
		SovereignSpecialsGameTest.Scene scene = SovereignSpecialsGameTest.scene(helper, 12);
		Zombie target = durableTarget(helper, scene, 6.0);
		boolean[] overlapped = new boolean[1];
		int[] ticks = new int[1];
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(SovereignSpecialsGameTest.ready(scene, target), "the arena's entities are not loaded"))
			.thenExecute(() -> {
				// Skip Phase II directly from 100% to 30% (Phase III), then heal to 90% to confirm non-reversal.
				setHealthFraction(scene.sovereign(), PHASE_THREE_THRESHOLD);
			})
			.thenIdle(1)
			.thenExecute(() -> {
				setHealthFraction(scene.sovereign(), 0.90);
				scene.sovereign().setTarget(target);
				SovereignSpecials.resume(scene.sovereign(), SovereignSpecials.FIRST_SPECIAL_TICKS);
				StellaNether.LOGGER.info("[BEHAVIOR] test=phaseThreeSkipped state=enteredPhaseThree hpFraction=0.90");
			})
			.thenWaitUntil(() -> {
				ticks[0]++;
				if (SovereignCharge.running(scene.sovereign()) && SovereignSpecials.casting(scene.sovereign())) {
					overlapped[0] = true;
				}
				if (ticks[0] % 5 == 0) {
					StellaNether.LOGGER.info("[BEHAVIOR] test=phaseThreeSkipped tick={} specials={}", ticks[0], SovereignSpecials.history(scene.sovereign()));
				}
				helper.assertTrue(SovereignSpecials.history(scene.sovereign()).size() >= 1, "Phase III Sovereign has not cast a special yet");
			})
			.thenExecute(() -> {
				List<SovereignSpecials.Special> cast = SovereignSpecials.history(scene.sovereign());
				NetherTestSupport.result("phaseThreeSkipped", "cast=" + cast + " overlapped=" + overlapped[0]);
				SovereignSpecials.Cast last = SovereignSpecials.lastCast(scene.sovereign());
				if (last != null) {
					last.spawned().forEach(Entity::discard);
				}
				SovereignSpecialsGameTest.end(helper, scene, target);
				helper.assertTrue(!cast.isEmpty() && !overlapped[0], "Phase III cast=" + cast + " overlapped=" + overlapped[0]);
			})
			.thenSucceed();
	}

	@GameTest(environment = "mod-stella-nether-test:phase_independent", maxTicks = 400)
	public void independentSovereignsTrackTheirPhasesSeparately(final GameTestHelper helper) {
		SovereignSpecialsGameTest.Scene scene = SovereignSpecialsGameTest.scene(helper, 12);
		Blaze second = BlazeSovereign.rise(scene.raid(), scene.floor().add(0.0, 0.0, 8.0));
		SovereignSpecials.pause(second);
		second.setNoAi(true);
		Zombie target = durableTarget(helper, scene, 6.0);
		int[] ticks = new int[1];
		int window = SovereignSpecials.FIRST_SPECIAL_TICKS + 40;
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(SovereignSpecialsGameTest.ready(scene, second, target), "the arena's entities are not loaded"))
			.thenExecute(() -> {
				// First Sovereign stays at 100% (Phase I); second drops to 25% (Phase III).
				setHealthFraction(second, 0.25);
				scene.sovereign().setTarget(target);
				second.setTarget(target);
				SovereignCharge.setCooldown(second, window * 2);
				SovereignSpecials.resume(scene.sovereign(), SovereignSpecials.FIRST_SPECIAL_TICKS);
				SovereignSpecials.resume(second, SovereignSpecials.FIRST_SPECIAL_TICKS);
				StellaNether.LOGGER.info("[BEHAVIOR] test=phaseIndependent state=started firstHp=1.00 secondHp=0.25");
			})
			.thenWaitUntil(() -> {
				ticks[0]++;
				if (ticks[0] % 5 == 0) {
					StellaNether.LOGGER.info("[BEHAVIOR] test=phaseIndependent tick={} first={} second={}", ticks[0],
						SovereignSpecials.history(scene.sovereign()).size(), SovereignSpecials.history(second).size());
				}
				helper.assertTrue(ticks[0] >= window, "waiting for independent phase window");
			})
			.thenExecute(() -> {
				List<SovereignSpecials.Special> firstCast = SovereignSpecials.history(scene.sovereign());
				List<SovereignSpecials.Special> secondCast = SovereignSpecials.history(second);
				NetherTestSupport.result("phaseIndependent", "firstCast=" + firstCast + " secondCast=" + secondCast);
				SovereignSpecialsGameTest.end(helper, scene, second, target);
				helper.assertTrue(firstCast.isEmpty() && !secondCast.isEmpty(),
					"independent phases leaked: first=" + firstCast + " second=" + secondCast);
			})
			.thenSucceed();
	}
}
