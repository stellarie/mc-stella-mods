package com.stella.rpg;

import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class RpgRespecGameTest {
	@GameTest
	public void respecCostScalesAndClamps(final GameTestHelper helper) {
		helper.assertTrue(StatPoints.respecCost(-5) == StatPoints.RESPEC_MIN_EMERALDS, "neg=" + StatPoints.respecCost(-5));
		helper.assertTrue(StatPoints.respecCost(0) == StatPoints.RESPEC_MIN_EMERALDS, "lv0=" + StatPoints.respecCost(0));
		helper.assertTrue(StatPoints.respecCost(5) == StatPoints.RESPEC_MIN_EMERALDS, "lv5=" + StatPoints.respecCost(5));
		helper.assertTrue(StatPoints.respecCost(10) == 40, "lv10=" + StatPoints.respecCost(10));
		helper.assertTrue(StatPoints.respecCost(50) == 200, "lv50=" + StatPoints.respecCost(50));
		helper.assertTrue(StatPoints.respecCost(80) == StatPoints.RESPEC_EMERALDS, "lv80=" + StatPoints.respecCost(80));
		helper.assertTrue(StatPoints.respecCost(100) == StatPoints.RESPEC_EMERALDS, "lv100=" + StatPoints.respecCost(100));
		helper.assertTrue(StatPoints.respecCost(Integer.MAX_VALUE) == StatPoints.RESPEC_EMERALDS,
			"max=" + StatPoints.respecCost(Integer.MAX_VALUE));
		RpgTestSupport.result("respecCostScalesAndClamps",
			"min=" + StatPoints.respecCost(0) + " lv10=" + StatPoints.respecCost(10) + " max=" + StatPoints.respecCost(Integer.MAX_VALUE));
		helper.succeed();
	}

	@GameTest
	public void respecChargesScaledCost(final GameTestHelper helper) {
		ServerPlayer low = allocated(helper, 1);
		low.getInventory().setItem(0, new ItemStack(Items.EMERALD, 25));
		StatPoints.Result lowResult = StatPoints.respec(low);
		helper.assertTrue(lowResult == StatPoints.Result.OK, "lowResult=" + lowResult);
		helper.assertTrue(StatPoints.countEmeralds(low) == 5, "lowEmeralds=" + StatPoints.countEmeralds(low));

		ServerPlayer mid = allocated(helper, 10);
		mid.getInventory().setItem(0, new ItemStack(Items.EMERALD, 39));
		StatSheet before = StatPoints.sheet(mid);
		StatPoints.Result shortResult = StatPoints.respec(mid);
		helper.assertTrue(shortResult == StatPoints.Result.NOT_ENOUGH_EMERALDS, "shortResult=" + shortResult);
		helper.assertTrue(StatPoints.sheet(mid).equals(before), "sheet changed on short respec");
		helper.assertTrue(StatPoints.countEmeralds(mid) == 39, "shortEmeralds=" + StatPoints.countEmeralds(mid));

		mid.getInventory().setItem(0, new ItemStack(Items.EMERALD, 40));
		StatPoints.Result midResult = StatPoints.respec(mid);
		helper.assertTrue(midResult == StatPoints.Result.OK, "midResult=" + midResult);
		helper.assertTrue(StatPoints.countEmeralds(mid) == 0, "midEmeralds=" + StatPoints.countEmeralds(mid));
		RpgTestSupport.result("respecChargesScaledCost", "lowLeft=5 short=" + shortResult + " midLeft=0");
		helper.succeed();
	}

	@GameTest
	public void respecCharges320(final GameTestHelper helper) {
		ServerPlayer player = allocated(helper, 80);
		for (int slot = 0; slot < 5; slot++) {
			player.getInventory().setItem(slot, new ItemStack(Items.EMERALD, 64));
		}
		player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.EMERALD, 64));
		player.getInventory().setItem(8, new ItemStack(Items.EMERALD, 16));
		helper.assertTrue(StatPoints.countEmeralds(player) == 400, "setup emeralds=" + StatPoints.countEmeralds(player));
		StatPoints.Result result = StatPoints.respec(player);
		helper.assertTrue(result == StatPoints.Result.OK, "result=" + result);
		helper.assertTrue(StatPoints.countEmeralds(player) == 80, "emeralds=" + StatPoints.countEmeralds(player));
		StatSheet sheet = StatPoints.sheet(player);
		for (Stat stat : Stat.values()) {
			helper.assertTrue(sheet.get(stat) == 0, stat + " base=" + sheet.get(stat));
		}
		int unspent = StatPoints.unspent(player.experienceLevel, sheet);
		helper.assertTrue(unspent == StatPoints.total(player.experienceLevel), "unspent=" + unspent);
		RpgTestSupport.result("respecCharges320", "emeralds=80 unspent=" + unspent);
		helper.succeed();
	}

	@GameTest
	public void respecRefusedShort(final GameTestHelper helper) {
		ServerPlayer player = allocated(helper, 80);
		for (int slot = 0; slot < 4; slot++) {
			player.getInventory().setItem(slot, new ItemStack(Items.EMERALD, 64));
		}
		player.getInventory().setItem(4, new ItemStack(Items.EMERALD, 63));
		StatSheet before = StatPoints.sheet(player);
		StatPoints.Result result = StatPoints.respec(player);
		helper.assertTrue(result == StatPoints.Result.NOT_ENOUGH_EMERALDS, "result=" + result);
		helper.assertTrue(StatPoints.sheet(player).equals(before), "sheet changed: " + StatPoints.sheet(player));
		helper.assertTrue(StatPoints.countEmeralds(player) == 319, "emeralds=" + StatPoints.countEmeralds(player));
		RpgTestSupport.result("respecRefusedShort", "result=" + result);
		helper.succeed();
	}

	/** With the equips purse shares present, the respec counts and spends through them, bags included. */
	@GameTest
	public void respecUsesPurse(final GameTestHelper helper) {
		ServerPlayer player = allocated(helper, 80);
		int[] bag = {400};
		Function<Object, Integer> count = who -> who == player ? bag[0] : StatPoints.countLoose((ServerPlayer) who);
		BiFunction<Object, Integer, Boolean> spend = (who, price) -> {
			if (who != player || bag[0] < price) {
				return false;
			}
			bag[0] -= price;
			return true;
		};
		ObjectShare share = FabricLoader.getInstance().getObjectShare();
		share.put(StatPoints.COUNT_SHARE, count);
		share.put(StatPoints.SPEND_SHARE, spend);
		StatPoints.Result result;
		try {
			result = StatPoints.respec(player);
		} finally {
			share.remove(StatPoints.COUNT_SHARE);
			share.remove(StatPoints.SPEND_SHARE);
		}
		RpgTestSupport.result("respecUsesPurse", "result=" + result + " bagLeft=" + bag[0]);
		helper.assertTrue(result == StatPoints.Result.OK && bag[0] == 80, "the respec did not pay through the purse: " + result + " " + bag[0]);
		helper.succeed();
	}

	@GameTest
	public void respecRefusedEmpty(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		player.experienceLevel = 10;
		for (int slot = 0; slot < 7; slot++) {
			player.getInventory().setItem(slot, new ItemStack(Items.EMERALD, 64));
		}
		int held = StatPoints.countEmeralds(player);
		StatPoints.Result result = StatPoints.respec(player);
		helper.assertTrue(result == StatPoints.Result.NOTHING_TO_RESET, "result=" + result);
		helper.assertTrue(StatPoints.countEmeralds(player) == held, "emeralds " + held + " became " + StatPoints.countEmeralds(player));
		RpgTestSupport.result("respecRefusedEmpty", "result=" + result);
		helper.succeed();
	}

	private static ServerPlayer allocated(final GameTestHelper helper, final int level) {
		ServerPlayer player = RpgTestSupport.player(helper);
		player.experienceLevel = level;
		helper.assertTrue(StatPoints.allocate(player, Stat.STR, 6) == StatPoints.Result.OK, "allocation refused");
		helper.assertTrue(StatPoints.allocate(player, Stat.INT, 4) == StatPoints.Result.OK, "allocation refused");
		return player;
	}
}
