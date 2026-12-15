package com.stella.end;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Draconic Polish: dragon_scale restores up to 500 missing durability on damaged Draconic gear at the anvil. */
public class DraconicPolishGameTest {
	private static final int PURSE = 100;

	private static ItemStack scales(final int count) {
		return new ItemStack(DraconicGear.item(DraconicGear.DRAGON_SCALE), count);
	}

	@GameTest(environment = "mod-stella-end-test:polish_restore", maxTicks = 20)
	public void dragonScaleRestoresUpToFiveHundredDurabilityClampedAtMaxAndPreservesMetadata(final GameTestHelper helper) {
		Player player = CoreImbueGameTest.survival(helper, PURSE);
		var access = helper.getLevel().registryAccess();
		Holder<Enchantment> unbreaking = access.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);

		ItemStack blade = new ItemStack(DraconicGear.item(DraconicGear.BLADE));
		blade.enchant(unbreaking, 3);
		blade.set(DataComponents.CUSTOM_NAME, Component.literal("Wyrmfang"));
		blade = CoreImbue.result(access, blade, CoreImbueGameTest.dark(1));
		TemperingCharges.setSoulCharges(blade, 250);
		blade.setDamageValue(800);

		AnvilMenu firstMenu = CoreImbueGameTest.anvil(player, blade, scales(3));
		// Repeated preview calls must not mutate input or consume scales.
		firstMenu.createResult();
		firstMenu.createResult();
		helper.assertTrue(blade.getDamageValue() == 800, "preview mutated input durability");
		helper.assertTrue(firstMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 3, "preview consumed scales");

		ItemStack afterFirst = CoreImbueGameTest.take(firstMenu, player);
		int scalesAfterFirst = firstMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount();

		// Second polish on 300 missing durability must clamp at 0 (full durability), never exceeding max.
		AnvilMenu secondMenu = CoreImbueGameTest.anvil(player, afterFirst, scales(2));
		ItemStack afterSecond = CoreImbueGameTest.take(secondMenu, player);
		int scalesAfterSecond = secondMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount();

		ItemEnchantments enchants = afterSecond.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
		Component name = afterSecond.get(DataComponents.CUSTOM_NAME);

		EndTestSupport.result("polishRestore", "firstDmg=" + afterFirst.getDamageValue() + " secondDmg=" + afterSecond.getDamageValue()
			+ " scales=" + scalesAfterFirst + "/" + scalesAfterSecond + " soul=" + TemperingCharges.soulCharges(afterSecond));
		helper.assertTrue(afterFirst.getDamageValue() == 800 - DraconicPolish.RESTORE, "first polish left damage " + afterFirst.getDamageValue());
		helper.assertTrue(afterSecond.getDamageValue() == 0, "second polish left damage " + afterSecond.getDamageValue());
		helper.assertTrue(scalesAfterFirst == 2 && scalesAfterSecond == 1, "scale consumption off spec: " + scalesAfterFirst + "/" + scalesAfterSecond);
		helper.assertTrue(enchants.getLevel(unbreaking) == 3 && name != null && "Wyrmfang".equals(name.getString())
			&& TemperingCharges.soulCharges(afterSecond) == 250, "polish lost metadata or charges");
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-end-test:polish_reject", maxTicks = 20)
	public void polishRejectsUndamagedOrIneligibleItemsWithoutConsumingScale(final GameTestHelper helper) {
		Player player = CoreImbueGameTest.survival(helper, PURSE);

		ItemStack fullBlade = new ItemStack(DraconicGear.item(DraconicGear.BLADE));
		ItemStack damagedNetherite = new ItemStack(Items.NETHERITE_SWORD);
		damagedNetherite.setDamageValue(200);
		ItemStack stick = new ItemStack(Items.STICK);

		AnvilMenu fullMenu = CoreImbueGameTest.anvil(player, fullBlade, scales(2));
		AnvilMenu netheriteMenu = CoreImbueGameTest.anvil(player, damagedNetherite, scales(2));
		AnvilMenu stickMenu = CoreImbueGameTest.anvil(player, stick, scales(2));

		boolean fullRejected = CoreImbueGameTest.result(fullMenu).isEmpty() && fullMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 2;
		boolean netheriteRejected = CoreImbueGameTest.result(netheriteMenu).isEmpty() && netheriteMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 2;
		boolean stickRejected = CoreImbueGameTest.result(stickMenu).isEmpty() && stickMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 2;

		EndTestSupport.result("polishReject", "full=" + fullRejected + " netherite=" + netheriteRejected + " stick=" + stickRejected);
		helper.assertTrue(fullRejected && netheriteRejected && stickRejected, "polish rejection off spec: full=" + fullRejected
			+ " netherite=" + netheriteRejected + " stick=" + stickRejected);
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-end-test:polish_repeat_vanilla", maxTicks = 20)
	public void repeatedPolishWorksOnDraconicArmorWhileVanillaAnvilRemainsFunctional(final GameTestHelper helper) {
		Player player = CoreImbueGameTest.survival(helper, PURSE);

		ItemStack chestplate = new ItemStack(DraconicGear.item(DraconicGear.CHESTPLATE));
		int startDamage = Math.min(chestplate.getMaxDamage() - 1, DraconicPolish.RESTORE + 100);
		chestplate.setDamageValue(startDamage);

		AnvilMenu step1 = CoreImbueGameTest.anvil(player, chestplate, scales(1));
		ItemStack after1 = CoreImbueGameTest.take(step1, player);
		AnvilMenu step2 = CoreImbueGameTest.anvil(player, after1, scales(1));
		ItemStack after2 = CoreImbueGameTest.take(step2, player);
		AnvilMenu step3 = CoreImbueGameTest.anvil(player, after2, scales(1));

		// Vanilla anvil combine on non-core, non-scale inputs remains functional.
		ItemStack swordA = new ItemStack(Items.IRON_SWORD);
		swordA.setDamageValue(100);
		ItemStack swordB = new ItemStack(Items.IRON_SWORD);
		swordB.setDamageValue(100);
		AnvilMenu vanilla = CoreImbueGameTest.anvil(player, swordA, swordB);
		boolean vanillaWorks = !CoreImbueGameTest.result(vanilla).isEmpty();

		EndTestSupport.result("polishRepeatVanilla", "after1=" + after1.getDamageValue() + " after2=" + after2.getDamageValue()
			+ " step3Empty=" + CoreImbueGameTest.result(step3).isEmpty() + " vanillaWorks=" + vanillaWorks);
		helper.assertTrue(after1.getDamageValue() == startDamage - DraconicPolish.RESTORE, "step 1 damage off spec: " + after1.getDamageValue());
		helper.assertTrue(after2.getDamageValue() == 0, "step 2 damage off spec: " + after2.getDamageValue());
		helper.assertTrue(CoreImbueGameTest.result(step3).isEmpty(), "step 3 should reject fully repaired armor");
		helper.assertTrue(vanillaWorks, "vanilla anvil combine broke");
		helper.succeed();
	}
}
