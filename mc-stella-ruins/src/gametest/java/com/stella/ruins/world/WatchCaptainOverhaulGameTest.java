package com.stella.ruins.world;

import com.stella.ruins.site.fallenwatchtower.WatchtowerMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Fallen Watchtower Watch Captain boss.
 */
public class WatchCaptainOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void watchCaptainTelegraphsFocusedVolley(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("watch_captain", 2.0, 4.0);
		ServerPlayer target = arena.joinTarget("captain-target", 10.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] telegraphed = {false};
		BossArena.state("watchCaptainTelegraphsFocusedVolley", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!telegraphed[0] && WatchtowerMobs.volleyState(boss) != BossAttackCycle.State.IDLE) {
				telegraphed[0] = true;
				BossArena.state("watchCaptainTelegraphsFocusedVolley", ticks[0], "telegraphObserved");
			}
			BossArena.heartbeat("watchCaptainTelegraphsFocusedVolley", ticks[0], "telegraphed=" + telegraphed[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("watchCaptainTelegraphsFocusedVolley", "telegraphed=" + telegraphed[0]);
				helper.assertTrue(telegraphed[0], "expected Watch Captain focused volley telegraph state");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void watchCaptainDoesNotTelegraphWithoutTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("watch_captain", 4.0, 4.0);
		boss.setTarget(null);
		int[] ticks = {0};
		boolean[] telegraphed = {false};
		BossArena.state("watchCaptainDoesNotTelegraphWithoutTarget", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (WatchtowerMobs.volleyState(boss) != BossAttackCycle.State.IDLE) {
				telegraphed[0] = true;
			}
			BossArena.heartbeat("watchCaptainDoesNotTelegraphWithoutTarget", ticks[0], "telegraphed=" + telegraphed[0]);
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("watchCaptainDoesNotTelegraphWithoutTarget", "telegraphed=" + telegraphed[0]);
				helper.assertFalse(telegraphed[0], "Watch Captain must not telegraph volley without a target");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
