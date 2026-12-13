package com.stella.tower;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Track 2 Ember Tyrant Overhaul headless GameTests.
 * Exercises the Ember Tyrant through {@link TowerBosses} and {@link OverhaulRig}.
 */
public class EmberTyrantGameTest {
	private static final String HEAT_WAVE_TAG = "mod-stella-tower.tyrant_heat_wave";

	@GameTest(maxTicks = 700)
	public void emberTyrantEntersHeatWavePhaseBelowHalfHealth(final GameTestHelper helper) {
		String test = "emberTyrantHeatWave";
		OverhaulRig rig = OverhaulRig.build(helper, 4);
		Mob[] tyrant = new Mob[1];
		rig.ready(() -> {
			tyrant[0] = rig.spawnEmberTyrant(TowerBosses.EVERY, TowerElement.FIRE, -5, 2, 0);
			ServerPlayer player = rig.sturdy(rig.player(4, 0, 90.0F));
			tyrant[0].setTarget(player);
			tyrant[0].setHealth(tyrant[0].getMaxHealth() * 0.45F);
			OverhaulRig.logState(test, "SPAWNED", "tyrant=" + tyrant[0].getUUID()
				+ " hasTyrantTag=" + tyrant[0].entityTags().contains(TowerBosses.TYRANT_TAG));
		});
		rig.each(() -> {
			if (tyrant[0] != null) {
				OverhaulRig.heartbeat(test, rig.elapsed(), "hp=" + tyrant[0].getHealth()
					+ " yOffset=" + (tyrant[0].getY() - rig.center.getY()));
			}
		});
		rig.after(50L, () -> {
			boolean tagged = tyrant[0].entityTags().contains(TowerBosses.TYRANT_TAG);
			boolean heatWave = tyrant[0].entityTags().contains(HEAT_WAVE_TAG);
			OverhaulRig.result(test, "tyrant=" + tyrant[0].getUUID() + " tagged=" + tagged + " heatWave=" + heatWave);
			helper.assertTrue(tagged, "Ember Tyrant lost its production TYRANT_TAG");
			helper.assertTrue(heatWave, "Ember Tyrant did not trigger Track 2 heat-wave phase below half health");
			helper.succeed();
		});
	}
}
