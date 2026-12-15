package com.stella.end;

import net.minecraft.world.item.ItemStack;

/**
 * Draconic Polish: restores up to {@link #RESTORE} missing durability on damaged Draconic equipment using one
 * dragon scale at the anvil, preserving all unrelated enchantments, names, and custom data.
 */
public final class DraconicPolish {
	public static final int RESTORE = 500;
	public static final int COST = 1;

	private DraconicPolish() {
	}

	public static boolean isScale(final ItemStack stack) {
		return DraconicGear.isDragonScale(stack);
	}

	public static boolean eligible(final ItemStack stack) {
		return DraconicGear.isDraconicEquipment(stack) && stack.isDamageableItem() && stack.getDamageValue() > 0;
	}

	/** The polished copy of damaged Draconic equipment, or empty when ineligible, undamaged, or the addition is no scale. */
	public static ItemStack result(final ItemStack equipment, final ItemStack scale) {
		if (!isScale(scale) || !eligible(equipment)) {
			return ItemStack.EMPTY;
		}
		ItemStack copy = equipment.copy();
		int repaired = Math.max(0, copy.getDamageValue() - RESTORE);
		copy.setDamageValue(repaired);
		return copy;
	}
}
