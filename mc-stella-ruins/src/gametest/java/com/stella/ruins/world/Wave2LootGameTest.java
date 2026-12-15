package com.stella.ruins.world;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.reward.RuinGear;
import com.stella.ruins.reward.RuinUniques;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/** AC05: all 14 objective vault loot tables produce fitting enchanted gear, preserve materials and respect tiering. */
public class Wave2LootGameTest {
	static final int ROLLS = 64;
	static final List<String> VAULT_TABLES = List.of(
		"chests/ambush_camp",
		"chests/crystal_grotto",
		"chests/deep_forge",
		"chests/fallen_watchtower",
		"chests/lost_miners_camp",
		"chests/meteor_crater",
		"chests/proving_grounds_1",
		"chests/proving_grounds_2",
		"chests/proving_grounds_3",
		"chests/ruined_keep",
		"chests/sealed_vault",
		"chests/spider_nest",
		"chests/spider_nest_hatched",
		"chests/wayshrine"
	);

	private static boolean isEquippableGear(final ItemStack stack) {
		return stack.get(DataComponents.EQUIPPABLE) != null || RuinGear.isMeleeWeapon(stack) || RuinGear.isPickaxeOrAxe(stack);
	}

	private static List<ItemStack> roll(final ServerLevel level, final LootTable table, final long seed) {
		LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.ZERO).create(LootContextParamSets.CHEST);
		return table.getRandomItems(params, seed);
	}

	@GameTest
	public void allFourteenVaultTablesLoadAndProduceFittingEnchantedGearAndMaterials(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		int totalEnchantedGear = 0;
		for (String path : VAULT_TABLES) {
			ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id(path));
			LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
			helper.assertTrue(table != LootTable.EMPTY, path + " did not load");
			helper.assertTrue(Exclusives.ownsTable(key.identifier()), path + " is not owned by this mod");
			int enchantedGear = 0;
			int materials = 0;
			for (int i = 0; i < ROLLS; i++) {
				for (ItemStack stack : roll(level, table, 70_000L + i)) {
					helper.assertTrue(RuinUniques.effectOf(stack) == null, path + " directly dropped a site unique: " + stack);
					ItemEnchantments ench = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
					for (Holder<Enchantment> holder : ench.keySet()) {
						helper.assertTrue(holder.value().canEnchant(stack), path + " applied unfitting enchantment " + holder.getRegisteredName() + " to " + stack.getItem());
					}
					if (isEquippableGear(stack)) {
						if (!ench.isEmpty()) {
							enchantedGear++;
						}
					} else {
						materials++;
					}
				}
			}
			totalEnchantedGear += enchantedGear;
			helper.assertTrue(enchantedGear > 0, path + " produced 0 enchanted equippable gear items in " + ROLLS + " rolls");
			helper.assertTrue(materials > 0, path + " produced 0 non-gear material items in " + ROLLS + " rolls");
		}
		WorldTestSupport.result("wave2VaultLoot", "tables=" + VAULT_TABLES.size() + " rollsPerTable=" + ROLLS + " totalEnchantedGear=" + totalEnchantedGear);
		helper.succeed();
	}

	private static int enchantLevelScore(final ServerLevel level, final String path) {
		ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id(path));
		LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
		int score = 0;
		for (int i = 0; i < ROLLS; i++) {
			for (ItemStack stack : roll(level, table, 80_000L + i)) {
				if (isEquippableGear(stack)) {
					ItemEnchantments ench = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
					for (Holder<Enchantment> holder : ench.keySet()) {
						score += ench.getLevel(holder);
					}
				}
			}
		}
		return score;
	}

	@GameTest
	public void provingGroundsTiersScaleUpAndHatchedNestStaysWeaker(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		int t1 = enchantLevelScore(level, "chests/proving_grounds_1");
		int t2 = enchantLevelScore(level, "chests/proving_grounds_2");
		int t3 = enchantLevelScore(level, "chests/proving_grounds_3");
		int nest = enchantLevelScore(level, "chests/spider_nest");
		int hatched = enchantLevelScore(level, "chests/spider_nest_hatched");
		WorldTestSupport.result("wave2LootScaling", "pg1=" + t1 + " pg2=" + t2 + " pg3=" + t3 + " nest=" + nest + " hatched=" + hatched);
		helper.assertTrue(t1 < t2 && t2 < t3, "proving grounds tiers did not increase: " + t1 + ", " + t2 + ", " + t3);
		helper.assertTrue(hatched < nest, "hatched spider nest (" + hatched + ") was not weaker than unhatched (" + nest + ")");
		helper.succeed();
	}
}
