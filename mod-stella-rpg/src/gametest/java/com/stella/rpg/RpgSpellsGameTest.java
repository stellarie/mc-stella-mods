package com.stella.rpg;

import com.stella.rpg.job.JobItems;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

public final class RpgSpellsGameTest {
	@GameTest
	public void multipliers(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		double zeroPower = RpgSpells.power(player);
		double zeroCooldown = RpgSpells.cooldown(player);
		RpgTestSupport.setStat(player, Stat.INT, 100);
		double power = RpgSpells.power(player);
		double cooldown = RpgSpells.cooldown(player);
		RpgTestSupport.result("multipliers", "int0=" + zeroPower + "/" + zeroCooldown + " int100=" + power + "/" + cooldown);
		helper.assertTrue(near(zeroPower, 1.0), "power at INT 0 = " + zeroPower);
		helper.assertTrue(near(zeroCooldown, 1.0), "cooldown at INT 0 = " + zeroCooldown);
		helper.assertTrue(near(power, 1.0), "the retired power curve still applies at INT 100 = " + power);
		helper.assertTrue(near(cooldown, 0.7333), "cooldown at INT 100 = " + cooldown);
		helper.succeed();
	}

	@GameTest
	public void spellHealAppliesPerksToTargetOnly(final GameTestHelper helper) {
		ServerPlayer priest = RpgTestSupport.player(helper);
		priest.experienceLevel = 20;
		ItemStack garbs = new ItemStack(JobItems.PRIEST_GARBS);
		CustomData.update(DataComponents.CUSTOM_DATA, garbs, tag -> tag.putInt("stella_refine", 15));
		priest.setItemSlot(EquipmentSlot.CHEST, garbs);

		ServerPlayer plain = RpgTestSupport.player(helper);
		plain.experienceLevel = 20;

		ServerPlayer ally = RpgTestSupport.player(helper);
		ServerPlayer bystander = RpgTestSupport.player(helper);
		ally.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400));
		bystander.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400));

		// Pure calculation does not attribute perks to an unrelated vanilla heal.
		RpgSpells.spellHeal(priest, 10.0);
		bystander.heal(1.0F);
		helper.assertTrue(bystander.hasEffect(MobEffects.WEAKNESS), "vanilla heal after spellHeal calculation cleansed bystander");
		helper.assertTrue(!bystander.hasEffect(MobEffects.REGENERATION), "vanilla heal after spellHeal calculation granted regeneration");

		double healed = RpgSpells.spellHeal(priest, ally, 10.0);
		RpgSpells.spellHeal(plain, bystander, 10.0);

		RpgTestSupport.result("RpgSpellsGameTest.spellHealAppliesPerksToTargetOnly",
			"healed=" + healed + " allyWeakness=" + ally.hasEffect(MobEffects.WEAKNESS)
				+ " allyRegen=" + ally.hasEffect(MobEffects.REGENERATION)
				+ " bystanderWeakness=" + bystander.hasEffect(MobEffects.WEAKNESS)
				+ " bystanderRegen=" + bystander.hasEffect(MobEffects.REGENERATION));
		helper.assertTrue(healed > 0.0, "spellHeal returned " + healed);
		helper.assertTrue(!ally.hasEffect(MobEffects.WEAKNESS), "spellHeal did not cleanse ally");
		helper.assertTrue(ally.hasEffect(MobEffects.REGENERATION), "spellHeal did not grant regeneration to ally");
		helper.assertTrue(bystander.hasEffect(MobEffects.WEAKNESS), "concurrent plain spellHeal cleansed bystander");
		helper.assertTrue(!bystander.hasEffect(MobEffects.REGENERATION), "concurrent plain spellHeal granted regeneration to bystander");
		helper.succeed();
	}

	private static boolean near(final double actual, final double expected) {
		return Math.abs(Math.round(actual * 10_000.0) / 10_000.0 - expected) < 1e-9;
	}
}
