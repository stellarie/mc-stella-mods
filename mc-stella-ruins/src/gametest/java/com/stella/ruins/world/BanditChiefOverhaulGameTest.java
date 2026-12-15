package com.stella.ruins.world;

import com.stella.ruins.site.ambushcamp.CampMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Ambush Camp Bandit Chief boss.
 */
public class BanditChiefOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void banditChiefTriggersSmokeOrFlankOverhaul(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("bandit_chief", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("chief-target", 7.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] maneuver = {false};
		BossArena.state("banditChiefTriggersSmokeOrFlankOverhaul", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!maneuver[0] && CampMobs.rallyState(boss) != BossAttackCycle.State.IDLE) {
				maneuver[0] = true;
				BossArena.state("banditChiefTriggersSmokeOrFlankOverhaul", ticks[0], "maneuverObserved");
			}
			BossArena.heartbeat("banditChiefTriggersSmokeOrFlankOverhaul", ticks[0], "maneuver=" + maneuver[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("banditChiefTriggersSmokeOrFlankOverhaul", "maneuver=" + maneuver[0]);
				helper.assertTrue(maneuver[0], "expected Bandit Chief overhaul smoke/flank ability state");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void banditChiefDoesNotManeuverWithoutTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("bandit_chief", 4.0, 4.0);
		boss.setTarget(null);
		int[] ticks = {0};
		boolean[] maneuver = {false};
		BossArena.state("banditChiefDoesNotManeuverWithoutTarget", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (CampMobs.rallyState(boss) != BossAttackCycle.State.IDLE) {
				maneuver[0] = true;
			}
			BossArena.heartbeat("banditChiefDoesNotManeuverWithoutTarget", ticks[0], "maneuver=" + maneuver[0]);
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("banditChiefDoesNotManeuverWithoutTarget", "maneuver=" + maneuver[0]);
				helper.assertFalse(maneuver[0], "Bandit Chief must not trigger smoke/flank without a target");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
