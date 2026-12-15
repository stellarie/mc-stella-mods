package com.stella.ruins.reward;

import com.mojang.serialization.MapCodec;
import com.stella.ruins.StellaRuins;
import java.util.Map;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Salvages a pair of matching registered unique items in separate crafting slots into one
 * {@link RuinItems#uniqueSalvage()}.
 */
public final class UniqueSalvageRecipe extends CustomRecipe {
	public static final Identifier ID = StellaRuins.id("unique_salvage");
	public static final RecipeSerializer<UniqueSalvageRecipe> SERIALIZER = new RecipeSerializer<>(
		MapCodec.unit(UniqueSalvageRecipe::new),
		StreamCodec.<RegistryFriendlyByteBuf, UniqueSalvageRecipe>unit(new UniqueSalvageRecipe())
	);

	public static void register() {
		if (!BuiltInRegistries.RECIPE_SERIALIZER.containsKey(ID)) {
			Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, ID, SERIALIZER);
		}
	}

	/**
	 * Returns the shared registered unique item id when the crafting grid holds exactly two
	 * matching registered unique items in separate slots, or {@code null} otherwise.
	 */
	public static @Nullable Identifier matchUniquePair(final CraftingInput input) {
		if (input.ingredientCount() != 2) {
			return null;
		}
		Identifier first = null;
		Identifier second = null;
		for (int slot = 0; slot < input.size(); slot++) {
			ItemStack stack = input.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			Identifier uniqueId = registeredUniqueId(stack);
			if (uniqueId == null) {
				return null;
			}
			if (first == null) {
				first = uniqueId;
			} else if (second == null) {
				second = uniqueId;
			} else {
				return null;
			}
		}
		return first != null && first.equals(second) ? first : null;
	}

	/**
	 * Validates that {@code stack} is a registered unique item in {@link RuinUniques} whose
	 * {@link RuinUniques#UNIQUE} component matches its registered effect id.
	 */
	public static @Nullable Identifier registeredUniqueId(final ItemStack stack) {
		if (stack.isEmpty()) {
			return null;
		}
		Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
		Map<Identifier, String> registered = RuinUniques.all();
		String expectedEffect = registered.get(itemId);
		if (expectedEffect == null) {
			return null;
		}
		String actualEffect = RuinUniques.effectOf(stack);
		return expectedEffect.equals(actualEffect) ? itemId : null;
	}

	@Override
	public boolean matches(final CraftingInput input, final Level level) {
		return matchUniquePair(input) != null;
	}

	@Override
	public ItemStack assemble(final CraftingInput input) {
		if (matchUniquePair(input) == null) {
			return ItemStack.EMPTY;
		}
		return new ItemStack(RuinItems.uniqueSalvage(), 1);
	}

	@Override
	public NonNullList<ItemStack> getRemainingItems(final CraftingInput input) {
		return NonNullList.withSize(input.size(), ItemStack.EMPTY);
	}

	@Override
	public RecipeSerializer<UniqueSalvageRecipe> getSerializer() {
		return SERIALIZER;
	}
}
