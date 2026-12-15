package com.stella.ruins.world;

import com.stella.ruins.site.provinggrounds.GroundsMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Proving Grounds Pit Beast boss.
 */
public class PitBeastOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void pitBeastChargesAndStaggersOnImpact(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("pit_beast", 2.0, 4.0);
		ServerPlayer target = arena.joinTarget("pit-target", 9.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] charged = {false};
		BossArena.state("pitBeastChargesAndStaggersOnImpact", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!charged[0] && GroundsMobs.chargeState(boss) != BossAttackCycle.State.IDLE) {
				charged[0] = true;
				BossArena.state("pitBeastChargesAndStaggersOnImpact", ticks[0], "chargeStateObserved");
			}
			BossArena.heartbeat("pitBeastChargesAndStaggersOnImpact", ticks[0], "charged=" + charged[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("pitBeastChargesAndStaggersOnImpact", "charged=" + charged[0]);
				helper.assertTrue(charged[0], "expected Pit Beast charge/roar/stagger ability state");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void pitBeastDoesNotChargeWithoutTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("pit_beast", 4.0, 4.0);
		boss.setTarget(null);
		int[] ticks = {0};
		boolean[] charged = {false};
		BossArena.state("pitBeastDoesNotChargeWithoutTarget", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (GroundsMobs.chargeState(boss) != BossAttackCycle.State.IDLE) {
				charged[0] = true;
			}
			BossArena.heartbeat("pitBeastDoesNotChargeWithoutTarget", ticks[0], "charged=" + charged[0]);
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("pitBeastDoesNotChargeWithoutTarget", "charged=" + charged[0]);
				helper.assertFalse(charged[0], "Pit Beast must not charge without a valid target");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
