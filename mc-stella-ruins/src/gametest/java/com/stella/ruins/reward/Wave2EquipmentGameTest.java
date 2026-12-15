package com.stella.ruins.reward;

import com.stella.ruins.StellaRuins;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/** AC04: Wave 2 equipment parity for gladius_of_the_crowd, widows_fang, starweave and hawkeye. */
public class Wave2EquipmentGameTest {
	static final double EPS = 1.0e-6;

	private static double attrSum(final ItemStack stack, final Holder<Attribute> attr) {
		double sum = 0.0;
		for (ItemAttributeModifiers.Entry entry : stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers()) {
			if (entry.attribute().equals(attr)) {
				sum += entry.modifier().amount();
			}
		}
		return sum;
	}

	@GameTest
	public void gladiusMatchesNetheriteSwordStatsAndKeepsUniqueEffect(final GameTestHelper helper) {
		Item item = BuiltInRegistries.ITEM.getValue(StellaRuins.id("gladius_of_the_crowd"));
		helper.assertTrue(item != Items.AIR, "gladius_of_the_crowd is not registered");
		ItemStack gladius = new ItemStack(item);
		ItemStack netherite = new ItemStack(Items.NETHERITE_SWORD);
		double dmg = attrSum(gladius, Attributes.ATTACK_DAMAGE);
		double refDmg = attrSum(netherite, Attributes.ATTACK_DAMAGE);
		double spd = attrSum(gladius, Attributes.ATTACK_SPEED);
		double refSpd = attrSum(netherite, Attributes.ATTACK_SPEED);
		int dur = gladius.getMaxDamage();
		int refDur = netherite.getMaxDamage();
		String effect = RuinUniques.effectOf(gladius);
		RewardTestSupport.result("wave2Gladius", "dmg=" + dmg + "/" + refDmg + " spd=" + spd + "/" + refSpd + " dur=" + dur + "/" + refDur + " effect=" + effect);
		helper.assertTrue(Math.abs(dmg - refDmg) < EPS, "gladius damage " + dmg + " != netherite " + refDmg);
		helper.assertTrue(Math.abs(spd - refSpd) < EPS, "gladius speed " + spd + " != netherite " + refSpd);
		helper.assertTrue(dur == refDur, "gladius durability " + dur + " != netherite " + refDur);
		helper.assertTrue(effect != null && !effect.isBlank(), "gladius lost its unique effect");
		helper.assertTrue(gladius.get(DataComponents.REPAIRABLE) != null, "gladius lost its repair ingredient");
		helper.succeed();
	}

	@GameTest
	public void widowsFangMatchesDiamondSwordStatsAndKeepsUniqueEffect(final GameTestHelper helper) {
		Item item = BuiltInRegistries.ITEM.getValue(StellaRuins.id("widows_fang"));
		helper.assertTrue(item != Items.AIR, "widows_fang is not registered");
		ItemStack fang = new ItemStack(item);
		ItemStack diamond = new ItemStack(Items.DIAMOND_SWORD);
		double dmg = attrSum(fang, Attributes.ATTACK_DAMAGE);
		double refDmg = attrSum(diamond, Attributes.ATTACK_DAMAGE);
		double spd = attrSum(fang, Attributes.ATTACK_SPEED);
		double refSpd = attrSum(diamond, Attributes.ATTACK_SPEED);
		int dur = fang.getMaxDamage();
		int refDur = diamond.getMaxDamage();
		String effect = RuinUniques.effectOf(fang);
		RewardTestSupport.result("wave2WidowsFang", "dmg=" + dmg + "/" + refDmg + " spd=" + spd + "/" + refSpd + " dur=" + dur + "/" + refDur + " effect=" + effect);
		helper.assertTrue(Math.abs(dmg - refDmg) < EPS, "widows_fang damage " + dmg + " != diamond " + refDmg);
		helper.assertTrue(Math.abs(spd - refSpd) < EPS, "widows_fang speed " + spd + " != diamond " + refSpd);
		helper.assertTrue(dur == refDur, "widows_fang durability " + dur + " != diamond " + refDur);
		helper.assertTrue(effect != null && !effect.isBlank(), "widows_fang lost its unique effect");
		helper.assertTrue(fang.get(DataComponents.REPAIRABLE) != null, "widows_fang lost its repair ingredient");
		helper.succeed();
	}

	@GameTest
	public void starweaveAndHawkeyeMeetOrExceedDiamondArmorPerSlot(final GameTestHelper helper) {
		Map<EquipmentSlot, Item> diamond = Map.of(
			EquipmentSlot.HEAD, Items.DIAMOND_HELMET,
			EquipmentSlot.CHEST, Items.DIAMOND_CHESTPLATE,
			EquipmentSlot.LEGS, Items.DIAMOND_LEGGINGS,
			EquipmentSlot.FEET, Items.DIAMOND_BOOTS
		);
		for (String setId : new String[] {"starweave", "hawkeye"}) {
			Optional<RuinSets.SetDefinition> opt = RuinSets.get(setId);
			helper.assertTrue(opt.isPresent(), "set not registered: " + setId);
			RuinSets.SetDefinition def = opt.get();
			helper.assertTrue(!def.spec().bonuses().isEmpty(), "set lost its bonuses: " + setId);
			for (Map.Entry<EquipmentSlot, Item> entry : diamond.entrySet()) {
				Item piece = def.pieces().get(entry.getKey());
				helper.assertTrue(piece != null, setId + " missing slot " + entry.getKey());
				ItemStack stack = new ItemStack(piece);
				ItemStack ref = new ItemStack(entry.getValue());
				double armor = attrSum(stack, Attributes.ARMOR);
				double refArmor = attrSum(ref, Attributes.ARMOR);
				double tough = attrSum(stack, Attributes.ARMOR_TOUGHNESS);
				double refTough = attrSum(ref, Attributes.ARMOR_TOUGHNESS);
				int dur = stack.getMaxDamage();
				int refDur = ref.getMaxDamage();
				helper.assertTrue(armor + EPS >= refArmor, setId + " " + entry.getKey() + " armor " + armor + " < diamond " + refArmor);
				helper.assertTrue(tough + EPS >= refTough, setId + " " + entry.getKey() + " toughness " + tough + " < diamond " + refTough);
				helper.assertTrue(dur >= refDur, setId + " " + entry.getKey() + " durability " + dur + " < diamond " + refDur);
				helper.assertTrue(stack.get(DataComponents.REPAIRABLE) != null, setId + " " + entry.getKey() + " lost repair ingredient");
			}
		}
		RewardTestSupport.result("wave2ArmorSets", "sets=starweave,hawkeye status=checked");
		helper.succeed();
	}
}
