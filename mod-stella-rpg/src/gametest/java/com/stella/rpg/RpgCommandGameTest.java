package com.stella.rpg;

import com.stella.rpg.job.Job;
import com.stella.rpg.job.Jobs;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class RpgCommandGameTest {
	@GameTest
	public void allocateCommandSpendsPoints(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		run(helper, player, "rpgstats allocate str 5");
		int base = StatPoints.sheet(player).get(Stat.STR);
		helper.assertTrue(base == 5, "STR=" + base);
		run(helper, player, "rpgstats allocate luk 0");
		helper.assertTrue(StatPoints.sheet(player).get(Stat.LUK) == 0, "an invalid amount changed LUK");
		RpgTestSupport.result("allocateCommandSpendsPoints", "STR=" + base);
		helper.succeed();
	}

	@GameTest
	public void statusListsSixLinesAndUnspent(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		run(helper, player, "rpgstats");
		List<String> lines = RpgCommand.statusLines(player);
		helper.assertTrue(lines.size() == 7, "lines=" + lines);
		helper.assertTrue(lines.get(0).equals("STR 0") && lines.get(6).equals("Unspent: 12"), "lines=" + lines);
		helper.succeed();
	}

	@GameTest
	public void diceLinesShowDice(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		RpgTestSupport.setStat(player, Stat.STR, 100);
		List<String> lines = RpgCommand.diceLines(player);
		helper.assertTrue(lines.equals(List.of("Atk dice 5d5", "Ranged dice 1d4")), "lines=" + lines);
		helper.succeed();
	}

	@GameTest
	public void respecCommandUsesScaledCost(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		player.experienceLevel = 10;
		helper.assertTrue(StatPoints.allocate(player, Stat.STR, 5) == StatPoints.Result.OK, "allocation refused");
		int expectedCost = StatPoints.respecCost(player);
		helper.assertTrue(expectedCost == 40, "expectedCost=" + expectedCost);
		helper.assertTrue(RpgCommand.message(StatPoints.Result.NOT_ENOUGH_EMERALDS, expectedCost).contains("40"),
			"message=" + RpgCommand.message(StatPoints.Result.NOT_ENOUGH_EMERALDS, expectedCost));

		player.getInventory().setItem(0, new ItemStack(Items.EMERALD, expectedCost - 1));
		run(helper, player, "rpgstats respec");
		helper.assertTrue(StatPoints.sheet(player).get(Stat.STR) == 5, "short respec reset stats");
		helper.assertTrue(StatPoints.countEmeralds(player) == expectedCost - 1, "short respec spent emeralds");

		player.getInventory().setItem(0, new ItemStack(Items.EMERALD, expectedCost));
		run(helper, player, "rpgstats respec");
		helper.assertTrue(StatPoints.sheet(player).get(Stat.STR) == 0, "respec did not reset stats");
		helper.assertTrue(StatPoints.countEmeralds(player) == 0, "emeralds=" + StatPoints.countEmeralds(player));
		RpgTestSupport.result("respecCommandUsesScaledCost", "cost=" + expectedCost + " remaining=0");
		helper.succeed();
	}

	@GameTest
	public void jobChangeCommandEnforcesGuards(final GameTestHelper helper) {
		ServerPlayer unassigned = RpgTestSupport.player(helper);
		unassigned.experienceLevel = Jobs.CHANGE_MIN_LEVEL;
		run(helper, unassigned, "rpg job change mage");
		helper.assertTrue(Jobs.of(unassigned) == Job.NONE, "unassigned player changed to " + Jobs.of(unassigned));

		ServerPlayer player = RpgTestSupport.player(helper);
		player.experienceLevel = Jobs.MIN_LEVEL;
		helper.assertTrue(Jobs.choose(player, Job.ARCHER), "choose refused");

		player.experienceLevel = Jobs.CHANGE_MIN_LEVEL - 1;
		run(helper, player, "rpg job change mage");
		helper.assertTrue(Jobs.of(player) == Job.ARCHER, "level 99 changed to " + Jobs.of(player));

		player.experienceLevel = Jobs.CHANGE_MIN_LEVEL;
		run(helper, player, "rpg job change archer");
		helper.assertTrue(Jobs.of(player) == Job.ARCHER, "same job mutated");
		run(helper, player, "rpg job change bard");
		helper.assertTrue(Jobs.of(player) == Job.ARCHER, "invalid job mutated");

		run(helper, player, "rpg job change mage");
		helper.assertTrue(Jobs.of(player) == Job.MAGE, "job after valid change=" + Jobs.of(player));
		RpgTestSupport.result("jobChangeCommandEnforcesGuards", "job=" + Jobs.of(player));
		helper.succeed();
	}

	private static void run(final GameTestHelper helper, final ServerPlayer player, final String command) {
		helper.getLevel().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
	}
}
