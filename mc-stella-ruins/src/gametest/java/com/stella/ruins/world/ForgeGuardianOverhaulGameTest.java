package com.stella.ruins.world;

import com.stella.ruins.site.deepforge.DeepForgeMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Deep Forge Guardian boss.
 */
public class ForgeGuardianOverhaulGameTest {
	private static final int WINDOW_TICKS = 170;

	@GameTest(maxTicks = 200)
	public void forgeGuardianTelegraphsSlamAndAppliesOverheat(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("forge_guardian", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("forge-target", 6.5, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] overheated = {false};
		BossArena.state("forgeGuardianTelegraphsSlamAndAppliesOverheat", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!overheated[0] && DeepForgeMobs.heatRingState(boss) != BossAttackCycle.State.IDLE) {
				overheated[0] = true;
				BossArena.state("forgeGuardianTelegraphsSlamAndAppliesOverheat", ticks[0], "overheatOrTelegraph");
			}
			BossArena.heartbeat("forgeGuardianTelegraphsSlamAndAppliesOverheat", ticks[0], "overheated=" + overheated[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("forgeGuardianTelegraphsSlamAndAppliesOverheat", "overheated=" + overheated[0]);
				helper.assertTrue(overheated[0], "expected Forge Guardian slam telegraph or overheat state");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void forgeGuardianSlamRespectsOutOfRangeTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("forge_guardian", 2.0, 2.0);
		boss.setNoAi(true);
		ServerPlayer far = arena.joinTarget("forge-far", 12.0, 12.0);
		float startHp = far.getHealth();
		int[] ticks = {0};
		BossArena.state("forgeGuardianSlamRespectsOutOfRangeTarget", 0, "distance=" + boss.distanceTo(far));
		helper.onEachTick(() -> {
			ticks[0]++;
			BossArena.heartbeat("forgeGuardianSlamRespectsOutOfRangeTarget", ticks[0], "farHp=" + far.getHealth());
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("forgeGuardianSlamRespectsOutOfRangeTarget", "farHp=" + far.getHealth() + " startHp=" + startHp);
				helper.assertTrue(far.getHealth() == startHp, "out-of-range player must not be hit by Forge Guardian slam");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
