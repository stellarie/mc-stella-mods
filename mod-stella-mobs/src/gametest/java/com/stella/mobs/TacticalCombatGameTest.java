package com.stella.mobs;

import com.stella.mobs.behavior.CombatSituation;
import com.stella.mobs.behavior.TacticId;
import com.stella.mobs.behavior.TacticWeightProvider;
import com.stella.mobs.behavior.TacticalCombatGoal;
import java.util.EnumMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Headless server-side game tests for {@link TacticalCombatGoal} and {@link TacticWeightProvider}.
 */
public class TacticalCombatGameTest {
	private static final int MAX_TICKS = 200;
	private static final long NIGHT_TIME = 18000L;
	private static final int FLOOR_SIZE = 14;
	private static final int SPAWN_Y = 3;
	private static final double EPSILON = 1.0E-9;

	@GameTest(maxTicks = MAX_TICKS)
	public void tacticalFlankExecutesAndMovesLaterally(final GameTestHelper helper) {
		prepareArena(helper);

		Zombie subject = helper.spawnMob(EntityTypes.ZOMBIE, 3, SPAWN_Y, 7).spawn();
		clearEquipment(subject);
		TacticalCombatGoal<?> goal = isolateTacticalGoal(helper, subject);

		Zombie target = spawnDummyTarget(helper, 11, 7);
		double startZ = subject.getZ();
		subject.setTarget(target);
		helper.onEachTick(() -> {
			target.setInvulnerableTime(0);
			subject.setTarget(target);
		});

		helper.succeedWhen(() -> {
			TacticId active = goal.getActiveTactic();
			double lateralDelta = Math.abs(subject.getZ() - startZ);
			helper.assertTrue(
				active == TacticId.FLANK && lateralDelta > 0.5,
				"expected FLANK with lateral movement; active=" + active + " lateralDelta=" + lateralDelta
			);
			StellaMobs.LOGGER.info(
				"[BEHAVIOR] test=tacticalFlank RESULT activeTactic={} lateralDelta={}",
				active,
				String.format("%.2f", lateralDelta)
			);
		});
	}

	@GameTest(maxTicks = MAX_TICKS)
	public void tacticalShieldBlockRaisesAndReleasesShield(final GameTestHelper helper) {
		prepareArena(helper);

		Zombie subject = helper.spawnMob(EntityTypes.ZOMBIE, 3, SPAWN_Y, 7).spawn();
		clearEquipment(subject);
		subject.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
		subject.setHealth(subject.getMaxHealth() * 0.5F);
		TacticalCombatGoal<?> goal = isolateTacticalGoal(helper, subject);

		Zombie target = spawnDummyTarget(helper, 8, 7);
		subject.setTarget(target);
		helper.onEachTick(() -> {
			target.setInvulnerableTime(0);
			subject.setTarget(target);
		});

		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(
				goal.getActiveTactic() == TacticId.SHIELD_BLOCK && subject.isUsingItem(),
				"expected SHIELD_BLOCK to raise shield; active=" + goal.getActiveTactic() + " using=" + subject.isUsingItem()
			))
			.thenWaitUntil(() -> helper.assertTrue(
				!subject.isUsingItem() && goal.isTacticCoolingDown(TacticId.SHIELD_BLOCK),
				"expected SHIELD_BLOCK to release and enter cooldown; using=" + subject.isUsingItem()
					+ " coolingDown=" + goal.isTacticCoolingDown(TacticId.SHIELD_BLOCK)
			))
			.thenExecute(() -> StellaMobs.LOGGER.info(
				"[BEHAVIOR] test=tacticalShieldBlock RESULT raised=true released=true coolingDown={}",
				goal.isTacticCoolingDown(TacticId.SHIELD_BLOCK)
			))
			.thenSucceed();
	}

	@GameTest(maxTicks = MAX_TICKS)
	public void tacticalRetreatAndRallyMovesTowardAlly(final GameTestHelper helper) {
		prepareArena(helper);

		Zombie subject = helper.spawnMob(EntityTypes.ZOMBIE, 7, SPAWN_Y, 7).spawn();
		clearEquipment(subject);
		float lowHealth = (float) Math.max(1.0, subject.getMaxHealth() * (TacticalCombatGoal.LOW_HEALTH_THRESHOLD - 0.10));
		subject.setHealth(lowHealth);
		TacticalCombatGoal<?> goal = isolateTacticalGoal(helper, subject);

		Zombie target = spawnDummyTarget(helper, 12, 7);
		Zombie ally = spawnDummyTarget(helper, 2, 7);
		ally.setTarget(target);
		double startAllyDist = subject.distanceTo(ally);
		subject.setTarget(target);
		helper.onEachTick(() -> {
			target.setInvulnerableTime(0);
			subject.setTarget(target);
		});

		helper.succeedWhen(() -> {
			TacticId active = goal.getActiveTactic();
			double endAllyDist = subject.distanceTo(ally);
			helper.assertTrue(
				active == TacticId.RETREAT_AND_RALLY && endAllyDist < startAllyDist - 0.75,
				"expected RETREAT_AND_RALLY toward ally; active=" + active
					+ " startAllyDist=" + startAllyDist + " endAllyDist=" + endAllyDist
			);
			StellaMobs.LOGGER.info(
				"[BEHAVIOR] test=tacticalRetreatAndRally RESULT activeTactic={} startAllyDist={} endAllyDist={}",
				active,
				String.format("%.2f", startAllyDist),
				String.format("%.2f", endAllyDist)
			);
		});
	}

	@GameTest(maxTicks = MAX_TICKS)
	public void tacticalJigglePeekActivatesWithCover(final GameTestHelper helper) {
		prepareArena(helper);
		for (int x = 5; x <= 8; x++) {
			for (int y = 1; y <= 3; y++) {
				helper.setBlock(x, y, 8, Blocks.STONE);
			}
		}

		ServerPlayer player = addMockPlayer(helper, 6.5, 1.0, 12.5);
		Skeleton subject = helper.spawnMob(EntityTypes.SKELETON, 6, SPAWN_Y, 3).spawn();
		clearEquipment(subject);
		subject.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
		TacticalCombatGoal<?> goal = isolateTacticalGoal(helper, subject);
		subject.setTarget(player);
		helper.onEachTick(() -> {
			player.setInvulnerableTime(0);
			subject.setTarget(player);
		});

		helper.succeedWhen(() -> {
			TacticId active = goal.getActiveTactic();
			CombatSituation situation = goal.getLastSituation();
			helper.assertTrue(
				active == TacticId.JIGGLE_PEEK && situation != null && situation.hasCover(),
				"expected JIGGLE_PEEK with cover; active=" + active + " situation=" + situation
			);
			StellaMobs.LOGGER.info(
				"[BEHAVIOR] test=tacticalJigglePeek RESULT activeTactic={} hasCover={}",
				active,
				situation.hasCover()
			);
		});
	}

	@GameTest(maxTicks = MAX_TICKS)
	public void frozenCoreFallbackWhenObjectShareAbsent(final GameTestHelper helper) {
		ObjectShare share = FabricLoader.getInstance().getObjectShare();
		Object previous = share.remove(TacticWeightProvider.OBJECT_SHARE_KEY);
		try {
			helper.assertTrue(
				TacticWeightProvider.current() == null,
				"expected no TacticWeightProvider when ObjectShare key is absent"
			);

			CombatSituation situation = new CombatSituation(0.8, 1.0, 6.0, 1, true, true, true, false);
			EnumMap<TacticId, Double> scores = TacticalCombatGoal.evaluateScores(situation);
			for (TacticId tactic : TacticId.values()) {
				double delta = TacticWeightProvider.resolveDelta(tactic, situation);
				double baseline = TacticalCombatGoal.baselineScore(tactic, situation);
				double actual = scores.getOrDefault(tactic, Double.NaN);
				helper.assertTrue(
					Math.abs(delta) <= EPSILON,
					"expected zero delta for " + tactic + " when absent, got " + delta
				);
				helper.assertTrue(
					Math.abs(actual - baseline) <= EPSILON,
					"expected pure baseline " + baseline + " for " + tactic + ", got " + actual
				);
			}

			StellaMobs.LOGGER.info(
				"[BEHAVIOR] test=frozenCoreFallback RESULT providerAbsent=true allMatchBaseline=true"
			);
			helper.succeed();
		} finally {
			restoreObjectShare(share, previous);
		}
	}

	@GameTest(maxTicks = MAX_TICKS)
	public void boundedDeltaBiasingAndClampingViaObjectShare(final GameTestHelper helper) {
		ObjectShare share = FabricLoader.getInstance().getObjectShare();
		Object previous = share.remove(TacticWeightProvider.OBJECT_SHARE_KEY);
		try {
			CombatSituation situation = new CombatSituation(0.50, 1.0, 6.0, 0, false, false, false, false);
			TacticWeightProvider biasingProvider = (tactic, ignored) -> switch (tactic) {
				case RETREAT_AND_RALLY -> 99.0;
				case FLANK -> -99.0;
				case SHIELD_BLOCK -> Double.NaN;
				case JIGGLE_PEEK -> 0.25;
			};
			share.put(TacticWeightProvider.OBJECT_SHARE_KEY, biasingProvider);

			double clampedHigh = TacticWeightProvider.resolveDelta(TacticId.RETREAT_AND_RALLY, situation);
			double clampedLow = TacticWeightProvider.resolveDelta(TacticId.FLANK, situation);
			double nanFallback = TacticWeightProvider.resolveDelta(TacticId.SHIELD_BLOCK, situation);
			double inRange = TacticWeightProvider.resolveDelta(TacticId.JIGGLE_PEEK, situation);

			helper.assertTrue(
				Math.abs(clampedHigh - TacticWeightProvider.MAX_DELTA) <= EPSILON,
				"expected +99.0 to clamp to MAX_DELTA=" + TacticWeightProvider.MAX_DELTA + ", got " + clampedHigh
			);
			helper.assertTrue(
				Math.abs(clampedLow - TacticWeightProvider.MIN_DELTA) <= EPSILON,
				"expected -99.0 to clamp to MIN_DELTA=" + TacticWeightProvider.MIN_DELTA + ", got " + clampedLow
			);
			helper.assertTrue(
				Math.abs(nanFallback) <= EPSILON,
				"expected NaN delta to fall back to 0.0, got " + nanFallback
			);
			helper.assertTrue(
				Math.abs(inRange - 0.25) <= EPSILON,
				"expected in-range delta 0.25, got " + inRange
			);

			EnumMap<TacticId, Double> scores = TacticalCombatGoal.evaluateScores(situation);
			double retreatScore = scores.get(TacticId.RETREAT_AND_RALLY);
			double flankScore = scores.get(TacticId.FLANK);
			helper.assertTrue(
				retreatScore > flankScore,
				"expected bounded delta biasing to lift RETREAT_AND_RALLY (" + retreatScore
					+ ") above FLANK (" + flankScore + ")"
			);

			share.put(TacticWeightProvider.OBJECT_SHARE_KEY, (TacticWeightProvider) (tactic, ignored) -> {
				throw new IllegalStateException("simulated provider failure");
			});
			double throwFallback = TacticWeightProvider.resolveDelta(TacticId.FLANK, situation);
			helper.assertTrue(
				Math.abs(throwFallback) <= EPSILON,
				"expected throwing provider to fall back to 0.0, got " + throwFallback
			);

			StellaMobs.LOGGER.info(
				"[BEHAVIOR] test=boundedDeltaBiasing RESULT clampedHigh={} clampedLow={} nanFallback={} throwFallback={}",
				clampedHigh,
				clampedLow,
				nanFallback,
				throwFallback
			);
			helper.succeed();
		} finally {
			restoreObjectShare(share, previous);
		}
	}

	private static void prepareArena(final GameTestHelper helper) {
		helper.getLevel().getServer().setDifficulty(Difficulty.NORMAL, true);
		helper.setTime(NIGHT_TIME);
		for (int x = 0; x < FLOOR_SIZE; x++) {
			for (int z = 0; z < FLOOR_SIZE; z++) {
				helper.setBlock(x, 0, z, Blocks.STONE);
			}
		}
	}

	private static void clearEquipment(final Mob mob) {
		mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
		mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
	}

	private static Zombie spawnDummyTarget(final GameTestHelper helper, final int x, final int z) {
		Zombie target = helper.spawnMob(EntityTypes.ZOMBIE, x, SPAWN_Y, z).withNoFreeWill().spawn();
		target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0);
		target.setHealth(200.0F);
		target.setInvulnerableTime(0);
		target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
		return target;
	}

	private static TacticalCombatGoal<?> isolateTacticalGoal(final GameTestHelper helper, final Mob mob) {
		TacticalCombatGoal<?> found = null;
		for (WrappedGoal wrapped : mob.getGoalSelector().getAvailableGoals()) {
			if (wrapped.getGoal() instanceof TacticalCombatGoal<?> tactical) {
				found = tactical;
				break;
			}
		}
		helper.assertTrue(found != null, "BehaviorInstaller did not install TacticalCombatGoal on " + mob.getType());
		mob.getGoalSelector().removeAllGoals(goal -> !(goal instanceof TacticalCombatGoal<?>));
		return found;
	}

	private static ServerPlayer addMockPlayer(final GameTestHelper helper, final double x, final double y, final double z) {
		ServerPlayer player = Arena.addSurvivalPlayer(helper);
		player.setInvulnerableTime(0);
		Vec3 pos = helper.absoluteVec(new Vec3(x, y, z));
		player.setPos(pos.x, pos.y, pos.z);
		return player;
	}

	private static void restoreObjectShare(final ObjectShare share, final Object previous) {
		if (previous != null) {
			share.put(TacticWeightProvider.OBJECT_SHARE_KEY, previous);
		} else {
			share.remove(TacticWeightProvider.OBJECT_SHARE_KEY);
		}
	}
}
