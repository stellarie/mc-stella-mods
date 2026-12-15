package com.stella.tower;

import com.stella.tower.colosseum.GuardianKind;
import com.stella.tower.colosseum.Guardians;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Track 2 Guardian Overhaul headless GameTests.
 * Exercises Guardian encounters through {@link Guardians} and {@link OverhaulRig}.
 */
public class GuardianOverhaulGameTest {
	private static final String PHASE_TWO_TAG = "mod-stella-tower.guardian_phase_two";
	private static final String PARTNER_ENRAGE_TAG = "mod-stella-tower.guardian_enraged";

	@GameTest(maxTicks = 700)
	public void guardianPhaseTransitionActivatesBelowHalfHealth(final GameTestHelper helper) {
		String test = "guardianPhaseTransition";
		OverhaulRig rig = OverhaulRig.build(helper, 0);
		Guardians.Spawned[] subject = new Guardians.Spawned[1];
		ServerPlayer[] target = new ServerPlayer[1];
		rig.ready(() -> {
			subject[0] = rig.spawnGuardian(GuardianKind.MELEE, -6, 0);
			target[0] = rig.sturdy(rig.player(4, 0, 90.0F));
			float half = subject[0].rider().getMaxHealth() * 0.45F;
			subject[0].rider().setHealth(half);
			OverhaulRig.logState(test, "SPAWNED", "rider=" + subject[0].rider().getUUID() + " hp=" + half);
		});
		rig.each(() -> {
			if (subject[0] != null) {
				OverhaulRig.heartbeat(test, rig.elapsed(), "hp=" + subject[0].rider().getHealth()
					+ " tags=" + subject[0].rider().entityTags().size());
			}
		});
		rig.after(40L, () -> {
			boolean phaseTwo = subject[0].rider().entityTags().contains(PHASE_TWO_TAG);
			OverhaulRig.result(test, "rider=" + subject[0].rider().getUUID() + " phaseTwo=" + phaseTwo);
			helper.assertTrue(phaseTwo, "Guardian did not enter phase two below half health");
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 700)
	public void survivingGuardianEnragesWhenPartnerFalls(final GameTestHelper helper) {
		String test = "guardianPartnerEnrage";
		OverhaulRig rig = OverhaulRig.build(helper, 1);
		Guardians.Spawned[] pair = new Guardians.Spawned[2];
		rig.ready(() -> {
			pair[0] = rig.spawnGuardian(GuardianKind.MELEE, -6, 0);
			pair[1] = rig.spawnGuardian(GuardianKind.RANGED, 6, 0);
			rig.sturdy(rig.player(0, 6, 180.0F));
			pair[0].rider().kill(rig.level);
			OverhaulRig.logState(test, "PARTNER_DEFEATED", "fallen=" + pair[0].rider().getUUID()
				+ " survivor=" + pair[1].rider().getUUID());
		});
		rig.each(() -> {
			if (pair[1] != null) {
				OverhaulRig.heartbeat(test, rig.elapsed(), "survivorAlive=" + pair[1].rider().isAlive());
			}
		});
		rig.after(40L, () -> {
			boolean enraged = pair[1].rider().entityTags().contains(PARTNER_ENRAGE_TAG);
			OverhaulRig.result(test, "survivor=" + pair[1].rider().getUUID() + " enraged=" + enraged);
			helper.assertTrue(enraged, "Surviving guardian did not enrage after partner defeat");
			helper.succeed();
		});
	}
}
