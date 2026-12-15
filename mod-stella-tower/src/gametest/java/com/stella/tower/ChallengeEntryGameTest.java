package com.stella.tower;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Track 2 Challenge Entry headless GameTests.
 * Exercises {@code /tower challenge} and {@link ChallengeEntry}, verifying duplicate-key reservation,
 * rejection feedback, and inventory rollback on failure.
 */
public class ChallengeEntryGameTest {
	private static final int CHALLENGE_FLOOR = 10;

	@GameTest(maxTicks = 700)
	public void challengeCommandEnforcesDuplicateKeyAndRollsBackOnFailure(final GameTestHelper helper) {
		String test = "challengeEntryCommand";
		OverhaulRig rig = OverhaulRig.build(helper, 6);
		ServerPlayer[] challenger = new ServerPlayer[1];
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		TowerChallengeCommands.registerCommands(dispatcher);

		rig.ready(() -> {
			challenger[0] = rig.player(0, 0, 0.0F);
			challenger[0].getInventory().clearContent();
			challenger[0].getInventory().add(FloorKeyItem.forFloor(CHALLENGE_FLOOR));
			OverhaulRig.InventorySnapshot before = OverhaulRig.InventorySnapshot.of(challenger[0].getInventory());
			OverhaulRig.logState(test, "PREPARED", "keys=" + before.count(TowerItems.FLOOR_KEY));
		});
		rig.each(() -> OverhaulRig.heartbeat(test, rig.elapsed(), "stage=checkingChallengeCommand"));
		rig.after(10L, () -> {
			ServerPlayer player = challenger[0];
			// 1 key only -> /tower challenge must reject and keep the reserved access key intact.
			int singleKeyCmd;
			try {
				singleKeyCmd = dispatcher.execute("tower challenge " + CHALLENGE_FLOOR, player.createCommandSourceStack());
			} catch (CommandSyntaxException e) {
				throw new AssertionError("Failed to execute /tower challenge command", e);
			}
			ChallengeEntry.Result missingDup = ChallengeEntry.enter(player, CHALLENGE_FLOOR);
			int keysAfterSingleReject = ChallengeEntry.keyCounts(player).getOrDefault(CHALLENGE_FLOOR, 0);

			// Add a duplicate key and exercise failing creator -> must reject and roll back without consuming any key.
			player.getInventory().add(FloorKeyItem.forFloor(CHALLENGE_FLOOR));
			int keysBeforeFail = ChallengeEntry.keyCounts(player).getOrDefault(CHALLENGE_FLOOR, 0);
			ChallengeEntry.Result failedCreate = ChallengeEntry.enter(player, CHALLENGE_FLOOR, (tower, floor, rank) -> null);
			int keysAfterFail = ChallengeEntry.keyCounts(player).getOrDefault(CHALLENGE_FLOOR, 0);

			OverhaulRig.result(test, "singleKeyCmd=" + singleKeyCmd
				+ " missingDupStatus=" + missingDup.status()
				+ " keysAfterSingleReject=" + keysAfterSingleReject
				+ " failedCreateStatus=" + failedCreate.status()
				+ " keysBeforeFail=" + keysBeforeFail
				+ " keysAfterFail=" + keysAfterFail);

			helper.assertTrue(singleKeyCmd == 0, "/tower challenge should reject when player holds only 1 key");
			helper.assertTrue(!missingDup.accepted()
				&& missingDup.status() == ChallengeEntry.Status.MISSING_DUPLICATE_KEY
				&& !missingDup.message().isBlank(),
				"ChallengeEntry should report MISSING_DUPLICATE_KEY with feedback");
			helper.assertTrue(keysAfterSingleReject == ChallengeEntry.RESERVED_ACCESS_KEYS,
				"Single access key must remain untouched after rejection");
			helper.assertTrue(keysBeforeFail == ChallengeEntry.REQUIRED_KEYS_FOR_ENTRY,
				"Player should hold 2 floor keys before creation-failure rollback check");
			helper.assertTrue(!failedCreate.accepted() && !failedCreate.message().isBlank(),
				"ChallengeEntry should reject when encounter creation fails or floor is unavailable");
			helper.assertTrue(keysAfterFail == keysBeforeFail,
				"Failed challenge entry must roll back and leave all floor keys untouched");
			helper.succeed();
		});
	}
}
