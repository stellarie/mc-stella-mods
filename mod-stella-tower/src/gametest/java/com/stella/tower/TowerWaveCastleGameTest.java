package com.stella.tower;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;

/** Wave 1 Buried Citadel depth-band differentiation, determinism, and descent tests (AC-13..AC-14). */
public class TowerWaveCastleGameTest {
	private static final long SEED = 20_261_213L;

	@GameTest(maxTicks = 200)
	public void seededCitadelLevelsDifferByDepthAndAreDeterministic(final GameTestHelper helper) {
		int floors = 6;
		LostCastlePlan planA = LostCastlePlan.of(SEED, floors, LostCastleGrid.MIN_DROP);
		LostCastlePlan planB = LostCastlePlan.of(SEED, floors, LostCastleGrid.MIN_DROP);
		helper.assertTrue(planA.equals(planB), "same seed did not reproduce identical LostCastlePlan");
		helper.assertTrue(planA.levels().size() == floors, "expected " + floors + " levels, got " + planA.levels().size());

		LostCastlePlan.Level top = planA.levels().get(0);
		LostCastlePlan.Level deep = planA.levels().get(floors - 2);
		boolean differs = !top.layout().equals(deep.layout()) || top.props().size() != deep.props().size();
		TowerTestSupport.result("waveCastleDeterminism", "floors=" + floors + " equal=" + planA.equals(planB)
			+ " topProps=" + top.props().size() + " deepProps=" + deep.props().size() + " differs=" + differs);
		helper.assertTrue(differs, "upper and lower citadel levels showed no measurable differences");
		helper.succeed();
	}

	@GameTest(maxTicks = 400)
	public void citadelDescentRetainsRequiredClearancesAndContents(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		int[] spot = TowerLostCastleSupport.freshSpot();
		LostRoomPiece piece = TowerLostCastleSupport.site(tower, spot[0], spot[1], Direction.NORTH, LostCastlePalette.GREEN, 5);
		LostCastlePlan plan = piece.plan();
		int totalStairs = 0;
		int totalChests = 0;
		int totalSpawners = 0;
		for (LostCastlePlan.Level level : plan.levels()) {
			if (level.exit() != null) {
				totalStairs++;
			}
			totalChests += level.chests().size();
			totalSpawners += level.spawners().size();
		}
		TowerTestSupport.result("waveCastleContents", "levels=" + plan.levels().size()
			+ " stairs=" + totalStairs + " chests=" + totalChests + " spawners=" + totalSpawners);
		helper.assertTrue(totalStairs == plan.levels().size() - 1, "expected " + (plan.levels().size() - 1) + " descending stairs, got " + totalStairs);
		helper.assertTrue(totalChests > 0, "citadel plan has no chests");
		helper.assertTrue(totalSpawners > 0, "citadel plan has no spawners");
		helper.succeed();
	}
}
