package com.stella.ruins.reward;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossArena;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Regression tests for unique item salvage outputs and non-unique rejection.
 */
public class UniqueSalvageGameTest {
	private static final Identifier SALVAGE_ITEM_ID = StellaRuins.id(RuinItems.UNIQUE_SALVAGE_ID);

	@GameTest(maxTicks = 40)
	public void uniqueSalvageItemIsRegistered(final GameTestHelper helper) {
		BossArena.state("uniqueSalvageItemIsRegistered", 0, "checking=" + SALVAGE_ITEM_ID);
		boolean registered = BuiltInRegistries.ITEM.containsKey(SALVAGE_ITEM_ID);
		boolean serializerRegistered = BuiltInRegistries.RECIPE_SERIALIZER.containsKey(UniqueSalvageRecipe.ID);
		BossArena.result("uniqueSalvageItemIsRegistered", "registered=" + registered + " serializer=" + serializerRegistered);
		helper.assertTrue(registered, "expected unique salvage output item to be registered: " + SALVAGE_ITEM_ID);
		helper.assertTrue(serializerRegistered, "expected unique salvage recipe serializer to be registered: " + UniqueSalvageRecipe.ID);
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void matchingUniquePairCraftsUniqueSalvage(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		Identifier uniqueId = RuinUniques.all().keySet().iterator().next();
		Item uniqueItem = BuiltInRegistries.ITEM.getValue(uniqueId);
		CraftingInput input = CraftingInput.of(2, 1, List.of(new ItemStack(uniqueItem), new ItemStack(uniqueItem)));
		var recipe = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level);
		ItemStack output = recipe.map(holder -> holder.value().assemble(input)).orElse(ItemStack.EMPTY);
		BossArena.result("matchingUniquePairCraftsUniqueSalvage", "unique=" + uniqueId + " output=" + output.getItem());
		helper.assertTrue(recipe.isPresent(), "expected UniqueSalvageRecipe to match two identical registered uniques");
		helper.assertTrue(output.is(RuinItems.uniqueSalvage()) && output.getCount() == 1, "expected 1 unique_salvage output");
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void nonUniquePairDoesNotCraftUniqueSalvage(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		CraftingInput input = CraftingInput.of(2, 1, List.of(new ItemStack(Items.IRON_SWORD), new ItemStack(Items.IRON_SWORD)));
		var recipe = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level);
		boolean craftsSalvage = recipe.isPresent() && recipe.get().value().assemble(input).is(RuinItems.uniqueSalvage());
		String effect = RuinUniques.effectOf(new ItemStack(Items.IRON_SWORD));
		BossArena.result("nonUniquePairDoesNotCraftUniqueSalvage", "effect=" + effect + " craftsSalvage=" + craftsSalvage);
		helper.assertTrue(effect == null, "plain iron sword must not carry a unique effect");
		helper.assertFalse(craftsSalvage, "non-unique items must not craft unique_salvage");
		helper.succeed();
	}
}
