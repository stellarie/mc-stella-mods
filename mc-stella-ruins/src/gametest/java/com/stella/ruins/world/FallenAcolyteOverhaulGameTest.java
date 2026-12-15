package com.stella.ruins.world;

import com.stella.ruins.site.wayshrine.WayshrineMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Wayshrine Fallen Acolyte boss.
 */
public class FallenAcolyteOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void fallenAcolyteChannelsSigilOrCurseOverhaul(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("fallen_acolyte", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("acolyte-target", 8.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] channeled = {false};
		BossArena.state("fallenAcolyteChannelsSigilOrCurseOverhaul", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!channeled[0] && WayshrineMobs.ritualCycleState(boss) != BossAttackCycle.State.IDLE) {
				channeled[0] = true;
				BossArena.state("fallenAcolyteChannelsSigilOrCurseOverhaul", ticks[0], "channelObserved");
			}
			BossArena.heartbeat("fallenAcolyteChannelsSigilOrCurseOverhaul", ticks[0], "channeled=" + channeled[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("fallenAcolyteChannelsSigilOrCurseOverhaul", "channeled=" + channeled[0]);
				helper.assertTrue(channeled[0], "expected Fallen Acolyte overhaul sigil/channel state");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void fallenAcolyteDoesNotChannelWithoutTarget(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("fallen_acolyte", 4.0, 4.0);
		boss.setTarget(null);
		int[] ticks = {0};
		boolean[] channeled = {false};
		BossArena.state("fallenAcolyteDoesNotChannelWithoutTarget", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (WayshrineMobs.ritualCycleState(boss) != BossAttackCycle.State.IDLE) {
				channeled[0] = true;
			}
			BossArena.heartbeat("fallenAcolyteDoesNotChannelWithoutTarget", ticks[0], "channeled=" + channeled[0]);
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("fallenAcolyteDoesNotChannelWithoutTarget", "channeled=" + channeled[0]);
				helper.assertFalse(channeled[0], "Fallen Acolyte must not channel sigils without a target");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
