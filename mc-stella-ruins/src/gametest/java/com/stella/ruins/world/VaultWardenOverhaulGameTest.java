package com.stella.ruins.world;

import com.stella.ruins.site.sealedvault.VaultMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;

/**
 * Overhaul regression tests for the Sealed Vault Warden boss.
 */
public class VaultWardenOverhaulGameTest {
	private static final int WINDOW_TICKS = 140;

	@GameTest(maxTicks = 200)
	public void vaultWardenActivatesSonicOrDarknessPulse(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("vault_warden", 4.0, 4.0);
		ServerPlayer target = arena.joinTarget("vault-target", 8.0, 4.0);
		boss.setTarget(target);
		int[] ticks = {0};
		boolean[] telegraphed = {false};
		boolean[] darknessApplied = {false};
		BossArena.state("vaultWardenActivatesSonicOrDarknessPulse", 0, "spawned=" + boss.getUUID());
		helper.onEachTick(() -> {
			ticks[0]++;
			if (!telegraphed[0] && VaultMobs.attackState(boss) == BossAttackCycle.State.TELEGRAPH) {
				telegraphed[0] = true;
				BossArena.state("vaultWardenActivatesSonicOrDarknessPulse", ticks[0], "telegraphObserved");
			}
			if (!darknessApplied[0] && target.hasEffect(MobEffects.DARKNESS)) {
				darknessApplied[0] = true;
				BossArena.state("vaultWardenActivatesSonicOrDarknessPulse", ticks[0], "darknessObserved");
			}
			BossArena.heartbeat("vaultWardenActivatesSonicOrDarknessPulse", ticks[0], "telegraphed=" + telegraphed[0] + " darkness=" + darknessApplied[0]);
		});
		helper.runAfterDelay(WINDOW_TICKS, () -> {
			try {
				BossArena.result("vaultWardenActivatesSonicOrDarknessPulse", "telegraphed=" + telegraphed[0] + " darkness=" + darknessApplied[0]);
				helper.assertTrue(telegraphed[0], "expected Vault Warden darkness pulse to enter TELEGRAPH");
				helper.assertTrue(darknessApplied[0], "expected Vault Warden darkness pulse to apply Darkness to visible target");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}

	@GameTest(maxTicks = 200)
	public void vaultWardenDoesNotRegenWhenTargetIsAdjacent(final GameTestHelper helper) {
		BossArena arena = BossArena.open(helper);
		Mob boss = arena.spawnBoss("vault_warden", 4.0, 4.0);
		boss.setNoAi(true);
		boss.setHealth(boss.getMaxHealth() * 0.5F);
		float startHp = boss.getHealth();
		arena.joinTarget("vault-close", 5.0, 4.0);
		int[] ticks = {0};
		BossArena.state("vaultWardenDoesNotRegenWhenTargetIsAdjacent", 0, "startHp=" + startHp);
		helper.onEachTick(() -> {
			ticks[0]++;
			BossArena.heartbeat("vaultWardenDoesNotRegenWhenTargetIsAdjacent", ticks[0], "hp=" + boss.getHealth());
		});
		helper.runAfterDelay(60, () -> {
			try {
				BossArena.result("vaultWardenDoesNotRegenWhenTargetIsAdjacent", "hp=" + boss.getHealth() + " startHp=" + startHp);
				helper.assertTrue(boss.getHealth() <= startHp, "Vault Warden must not regenerate while a player is adjacent");
				helper.succeed();
			} finally {
				arena.cleanup();
			}
		});
	}
}
