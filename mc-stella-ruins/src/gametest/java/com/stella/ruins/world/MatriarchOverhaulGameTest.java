package com.stella.ruins.world;

import com.stella.ruins.site.spidernest.MatriarchBrood;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Spider Nest Matriarch boss.
 */
public class MatriarchOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void matriarchLaunchesWebBarrageAtTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("nest_matriarch", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("matriarch-target", 9.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] webBarrage = {false};
		BossArena.state("matriarchLaunchesWebBarrageAtTarget", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!webBarrage[0] && MatriarchBrood.stateOf(boss) != BossAttackCycle.State.IDLE) {
				webBarrage[0] = true;
				BossArena.state("matriarchLaunchesWebBarrageAtTarget", ticks[0], "webBarrageObserved");
			}
			BossArena.heartbeat("matriarchLaunchesWebBarrageAtTarget", ticks[0], "webBarrage=" + webBarrage[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("matriarchLaunchesWebBarrageAtTarget", "webBarrage=" + webBarrage[0]);
				helper.assertTrue(webBarrage[0], "expected Matriarch overhaul web barrage/venom state");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void matriarchDoesNotTriggerOverhaulWithoutTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("nest_matriarch", 4.0, 4.0);
		boss.setTarget(null);
		int[] ticks = {0};
		boolean[] triggered = {false};
		BossArena.state("matriarchDoesNotTriggerOverhaulWithoutTarget", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (MatriarchBrood.stateOf(boss) != BossAttackCycle.State.IDLE) {
				triggered[0] = true;
			}
			BossArena.heartbeat("matriarchDoesNotTriggerOverhaulWithoutTarget", ticks[0], "triggered=" + triggered[0]);
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("matriarchDoesNotTriggerOverhaulWithoutTarget", "triggered=" + triggered[0]);
				helper.assertFalse(triggered[0], "Matriarch must not launch web barrage without a target");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
