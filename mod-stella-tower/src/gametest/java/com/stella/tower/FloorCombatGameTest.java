package com.stella.tower;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;

/**
 * Track 2 Floor Boss Combat headless GameTests.
 * Exercises floor boss encounters through {@link TowerMobs} and {@link OverhaulRig}.
 */
public class FloorCombatGameTest {
	private static final int TEST_FLOOR = 10;
	private static final String TELEGRAPH_TAG = "mod-stella-tower.floor_boss_telegraph";
	private static final String ESCALATED_AURA_TAG = "mod-stella-tower.floor_boss_escalated";

	@GameTest(maxTicks = 700)
	public void floorBossTelegraphsHeavyStrikeInCombat(final GameTestHelper helper) {
		String test = "floorBossTelegraph";
		OverhaulRig rig = OverhaulRig.build(helper, 2);
		Mob[] boss = new Mob[1];
		ServerPlayer[] target = new ServerPlayer[1];
		boolean[] sawTelegraph = new boolean[1];
		rig.ready(() -> {
			boss[0] = rig.spawnFloorMob(EntityTypes.ZOMBIE, TEST_FLOOR, TowerElement.FIRE, TowerRank.BOSS, -5, 0);
			target[0] = rig.sturdy(rig.player(3, 0, 90.0F));
			boss[0].setTarget(target[0]);
			OverhaulRig.logState(test, "ENGAGED", "boss=" + boss[0].getUUID() + " floor=" + TEST_FLOOR);
		});
		rig.each(() -> {
			if (boss[0] != null) {
				if (boss[0].entityTags().contains(TELEGRAPH_TAG)) {
					sawTelegraph[0] = true;
				}
				OverhaulRig.heartbeat(test, rig.elapsed(), "bossHp=" + boss[0].getHealth() + " sawTelegraph=" + sawTelegraph[0]);
			}
		});
		rig.after(60L, () -> {
			OverhaulRig.result(test, "boss=" + boss[0].getUUID() + " sawTelegraph=" + sawTelegraph[0]);
			helper.assertTrue(sawTelegraph[0], "Floor boss never entered a telegraphed heavy-strike state");
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 700)
	public void floorBossEscalatesElementalPressureBelowHalfHealth(final GameTestHelper helper) {
		String test = "floorBossEscalation";
		OverhaulRig rig = OverhaulRig.build(helper, 3);
		Mob[] boss = new Mob[1];
		rig.ready(() -> {
			boss[0] = rig.spawnFloorMob(EntityTypes.SKELETON, TEST_FLOOR, TowerElement.ICE, TowerRank.BOSS, -5, 0);
			ServerPlayer player = rig.sturdy(rig.player(4, 0, 90.0F));
			boss[0].setTarget(player);
			boss[0].setHealth(boss[0].getMaxHealth() * 0.45F);
			OverhaulRig.logState(test, "LOW_HP", "boss=" + boss[0].getUUID() + " hp=" + boss[0].getHealth());
		});
		rig.each(() -> {
			if (boss[0] != null) {
				OverhaulRig.heartbeat(test, rig.elapsed(), "bossHp=" + boss[0].getHealth());
			}
		});
		rig.after(40L, () -> {
			boolean escalated = boss[0].entityTags().contains(ESCALATED_AURA_TAG);
			OverhaulRig.result(test, "boss=" + boss[0].getUUID() + " escalated=" + escalated);
			helper.assertTrue(escalated, "Floor boss did not escalate elemental pressure below half health");
			helper.succeed();
		});
	}
}
