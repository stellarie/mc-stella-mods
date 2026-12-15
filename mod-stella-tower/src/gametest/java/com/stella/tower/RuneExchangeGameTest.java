package com.stella.tower;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Track 2 Rune Exchange headless GameTests.
 * Exercises {@code /tower exchange} and {@link RuneExchange}, verifying inventory mutations,
 * minimum-floor output, rejection feedback, and rollback.
 */
public class RuneExchangeGameTest {
	@GameTest(maxTicks = 700)
	public void runeExchangeCommandMutatesInventoryAndRollsBackOnRejection(final GameTestHelper helper) {
		String test = "runeExchangeCommand";
		OverhaulRig rig = OverhaulRig.build(helper, 7);
		ServerPlayer[] buyer = new ServerPlayer[1];
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		TowerChallengeCommands.registerCommands(dispatcher);

		rig.ready(() -> {
			buyer[0] = rig.player(0, 0, 0.0F);
			buyer[0].getInventory().clearContent();
			buyer[0].getInventory().setItem(0, TowerRunes.rune(TowerElement.FIRE, 12));
			buyer[0].getInventory().setItem(1, TowerRunes.rune(TowerElement.WATER, 8));
			buyer[0].getInventory().setItem(2, TowerRunes.rune(TowerElement.WIND, 15));
			OverhaulRig.InventorySnapshot before = OverhaulRig.InventorySnapshot.of(buyer[0].getInventory());
			OverhaulRig.logState(test, "PREPARED", "runes=" + before.count(TowerItems.RUNE));
		});
		rig.each(() -> OverhaulRig.heartbeat(test, rig.elapsed(), "stage=runningExchange"));
		rig.after(10L, () -> {
			ServerPlayer player = buyer[0];
			int cmdSuccess;
			try {
				cmdSuccess = dispatcher.execute("tower exchange 0 1 2 ice", player.createCommandSourceStack());
			} catch (CommandSyntaxException e) {
				throw new AssertionError("Failed to execute /tower exchange command", e);
			}
			OverhaulRig.InventorySnapshot afterSuccess = OverhaulRig.InventorySnapshot.of(player.getInventory());
			ItemStack outputStack = player.getInventory().getItem(0);
			RuneData outputData = RuneExchange.validRuneData(outputStack);

			// Prepare invalid selection (2 runes + 1 rune shard) and verify rejection feedback + rollback.
			player.getInventory().setItem(1, TowerRunes.rune(TowerElement.FIRE, 10));
			player.getInventory().setItem(2, RuneShards.shard(TowerElement.FIRE));
			OverhaulRig.InventorySnapshot beforeReject = OverhaulRig.InventorySnapshot.of(player.getInventory());
			int cmdReject;
			try {
				cmdReject = dispatcher.execute("tower exchange 0 1 2 void", player.createCommandSourceStack());
			} catch (CommandSyntaxException e) {
				throw new AssertionError("Failed to execute rejected /tower exchange command", e);
			}
			RuneExchange.Result rejectResult = RuneExchange.exchange(player, 0, 1, 2, "void");
			OverhaulRig.InventorySnapshot afterReject = OverhaulRig.InventorySnapshot.of(player.getInventory());

			OverhaulRig.result(test, "cmdSuccess=" + cmdSuccess
				+ " runesAfter=" + afterSuccess.count(TowerItems.RUNE)
				+ " outputElement=" + (outputData != null ? outputData.element() : "none")
				+ " outputFloor=" + (outputData != null ? outputData.floor() : -1)
				+ " cmdReject=" + cmdReject
				+ " rejectStatus=" + rejectResult.status());

			helper.assertTrue(cmdSuccess == 1, "/tower exchange should succeed for 3 valid runes");
			helper.assertTrue(afterSuccess.count(TowerItems.RUNE) == RuneExchange.OUTPUT_RUNE_COUNT,
				"Inventory should hold exactly 1 rune after consuming 3");
			helper.assertTrue(outputData != null && outputData.element() == TowerElement.ICE && outputData.floor() == 8,
				"Exchanged rune should be ICE at minimum input floor 8");
			helper.assertTrue(cmdReject == 0, "/tower exchange should return 0 on invalid rune slot");
			helper.assertTrue(!rejectResult.accepted()
				&& rejectResult.status() == RuneExchange.Status.INVALID_RUNE
				&& !rejectResult.message().isBlank(),
				"RuneExchange should reject invalid rune with status and feedback message");
			helper.assertTrue(afterReject.count(TowerItems.RUNE) == beforeReject.count(TowerItems.RUNE)
				&& afterReject.count(TowerItems.RUNE_SHARD) == beforeReject.count(TowerItems.RUNE_SHARD),
				"Rejected exchange must roll back and leave inventory unchanged");
			helper.succeed();
		});
	}
}
