package com.stella.ruins.world;

import com.stella.ruins.site.ruinedkeep.KeepMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Ruined Keep Castellan boss.
 */
public class CastellanOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void castellanEntersPhaseTwoBelowHalfHealth(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("castellan", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("castellan-p2", 7.0, 4.0);
		boss.setTarget(target);
		boss.setHealth(boss.getMaxHealth() * 0.45F);
		int[] ticks = {0};
		boolean[] phaseTwo = {false};
		BossArena.state("castellanEntersPhaseTwoBelowHalfHealth", 0, "hp=" + boss.getHealth());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!phaseTwo[0]
				&& boss.getHealth() <= boss.getMaxHealth() * KeepMobs.CASTELLAN_PHASE_TWO_HEALTH_RATIO
				&& KeepMobs.castellanCleaveState(boss) != BossAttackCycle.State.IDLE) {
				phaseTwo[0] = true;
				BossArena.state("castellanEntersPhaseTwoBelowHalfHealth", ticks[0], "phaseTwoEntered");
			}
			BossArena.heartbeat("castellanEntersPhaseTwoBelowHalfHealth", ticks[0], "phaseTwo=" + phaseTwo[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("castellanEntersPhaseTwoBelowHalfHealth", "phaseTwo=" + phaseTwo[0]);
				helper.assertTrue(phaseTwo[0], "expected Castellan to enter phase 2 below 50% health");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void castellanDoesNotTriggerPhaseTwoAtFullHealth(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("castellan", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("castellan-p1", 7.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] phaseTwo = {false};
		BossArena.state("castellanDoesNotTriggerPhaseTwoAtFullHealth", 0, "hp=" + boss.getHealth());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (boss.getHealth() <= boss.getMaxHealth() * KeepMobs.CASTELLAN_PHASE_TWO_HEALTH_RATIO) {
				phaseTwo[0] = true;
			}
			BossArena.heartbeat("castellanDoesNotTriggerPhaseTwoAtFullHealth", ticks[0], "phaseTwo=" + phaseTwo[0]);
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("castellanDoesNotTriggerPhaseTwoAtFullHealth", "phaseTwo=" + phaseTwo[0]);
				helper.assertFalse(phaseTwo[0], "Castellan must not enter phase 2 at full health");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
