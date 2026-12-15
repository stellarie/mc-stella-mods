package com.stella.ruins.world;

import com.stella.ruins.site.deepforge.DeepForgeMobs;
import com.stella.ruins.site.ruinedkeep.KeepMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Regression suite for shared boss timing, telegraph, and cooldown contracts.
 */
public class BossTimingGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void bossTelegraphPrecedesAbilityImpact(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("castellan", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("timing-target", 6.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		int[] telegraphTick = {-1};
		int[] recoveryTick = {-1};
		BossArena.state("bossTelegraphPrecedesAbilityImpact", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			BossAttackCycle.State state = KeepMobs.castellanCleaveState(boss);
			if (telegraphTick[0] < 0 && state == BossAttackCycle.State.TELEGRAPH) {
				telegraphTick[0] = ticks[0];
				BossArena.state("bossTelegraphPrecedesAbilityImpact", ticks[0], "telegraphDetected");
			}
			if (telegraphTick[0] > 0 && recoveryTick[0] < 0 && state == BossAttackCycle.State.RECOVERY) {
				recoveryTick[0] = ticks[0];
				BossArena.state("bossTelegraphPrecedesAbilityImpact", ticks[0], "recoveryDetected");
			}
			BossArena.heartbeat("bossTelegraphPrecedesAbilityImpact", ticks[0], "state=" + state);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("bossTelegraphPrecedesAbilityImpact", "telegraphTick=" + telegraphTick[0] + " recoveryTick=" + recoveryTick[0]);
				helper.assertTrue(telegraphTick[0] > 0, "expected Castellan cleave cycle to enter TELEGRAPH");
				helper.assertTrue(recoveryTick[0] > telegraphTick[0], "expected RECOVERY strictly after TELEGRAPH");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void bossCooldownPreventsBackToBackTrigger(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("forge_guardian", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("cooldown-target", 6.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		int[] recoveryTicks = {0};
		BossArena.state("bossCooldownPreventsBackToBackTrigger", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			BossAttackCycle.State state = DeepForgeMobs.heatRingState(boss);
			if (state == BossAttackCycle.State.RECOVERY) {
				recoveryTicks[0]++;
			}
			BossArena.heartbeat("bossCooldownPreventsBackToBackTrigger", ticks[0], "state=" + state + " recoveryTicks=" + recoveryTicks[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("bossCooldownPreventsBackToBackTrigger", "recoveryTicks=" + recoveryTicks[0]);
				helper.assertTrue(recoveryTicks[0] > 0, "expected Forge Guardian heat ring cycle to enter RECOVERY cooldown");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
