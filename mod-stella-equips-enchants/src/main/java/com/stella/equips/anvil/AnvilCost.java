package com.stella.equips.anvil;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * The anvil price doubles with each enchantment the item holds up to 5 ({@code 2^n} emeralds), then grows linearly by
 * 16 emeralds per extra enchantment ({@code 32 + 16 * (n - 5)}). Spell enchantments do not count; runes are components
 * and never do.
 */
public final class AnvilCost {
	/** The spells mod's tag, read by name so this mod loads without it. */
	public static final TagKey<Enchantment> SPELL_ENCHANTMENTS =
		TagKey.create(Registries.ENCHANTMENT, Identifier.parse("mod-stella-spells:spell_enchantments"));
	/** Past this count the per-step cost switches from doubling to linear growth. */
	private static final int SOFT_CAP = 5;
	private static final long SOFT_CAP_BASE = 1L << SOFT_CAP;
	private static final long SOFT_CAP_STEP = 16L;

	private AnvilCost() {
	}

	/** Each applied step costs 2^n for n <= 5, and 32 + 16 * (n - 5) for n > 5, starting at n = held. */
	public static int price(final int held, final int applied) {
		long total = 0;
		for (int step = 0; step < applied; step++) {
			int n = held + step;
			total += n <= SOFT_CAP ? (1L << n) : SOFT_CAP_BASE + SOFT_CAP_STEP * (n - SOFT_CAP);
		}
		return (int) Math.min(Integer.MAX_VALUE, total);
	}

	/** The price of applying enchantments to this input. */
	public static int price(final ItemStack input, final int applied) {
		return price(held(input), applied);
	}

	/** The enchantments on the item that count toward the price. */
	public static int held(final ItemStack input) {
		int held = 0;
		for (var enchantment : EnchantmentHelper.getEnchantmentsForCrafting(input).keySet()) {
			if (!enchantment.is(SPELL_ENCHANTMENTS)) {
				held++;
			}
		}
		return held;
	}
}
