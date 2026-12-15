package com.stella.end;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Persistent Soul and Drain tempering charge storage on item stacks.
 * Each tempering type holds an independent pool of up to {@link #MAX_CHARGES} charges in vanilla custom data.
 */
public final class TemperingCharges {
	public static final int MAX_CHARGES = 500;
	public static final String SOUL_CHARGES_KEY = "stella_end_soul_charges";
	public static final String DRAIN_CHARGES_KEY = "stella_end_drain_charges";

	private TemperingCharges() {
	}

	public static int clamp(final int charges) {
		return Math.max(0, Math.min(MAX_CHARGES, charges));
	}

	public static int soulCharges(final ItemStack stack) {
		if (stack.isEmpty()) {
			return 0;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data == null ? 0 : clamp(data.copyTag().getIntOr(SOUL_CHARGES_KEY, 0));
	}

	public static int drainCharges(final ItemStack stack) {
		if (stack.isEmpty()) {
			return 0;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data == null ? 0 : clamp(data.copyTag().getIntOr(DRAIN_CHARGES_KEY, 0));
	}

	public static boolean hasSoulCharges(final ItemStack stack) {
		return soulCharges(stack) > 0;
	}

	public static boolean hasDrainCharges(final ItemStack stack) {
		return drainCharges(stack) > 0;
	}

	public static boolean isSoulFull(final ItemStack stack) {
		return soulCharges(stack) >= MAX_CHARGES;
	}

	public static boolean isDrainFull(final ItemStack stack) {
		return drainCharges(stack) >= MAX_CHARGES;
	}

	public static void setSoulCharges(final ItemStack stack, final int charges) {
		if (stack.isEmpty()) {
			return;
		}
		int clamped = clamp(charges);
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(SOUL_CHARGES_KEY, clamped));
	}

	public static void setDrainCharges(final ItemStack stack, final int charges) {
		if (stack.isEmpty()) {
			return;
		}
		int clamped = clamp(charges);
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(DRAIN_CHARGES_KEY, clamped));
	}

	public static boolean consumeSoulCharge(final ItemStack stack) {
		int current = soulCharges(stack);
		if (current <= 0) {
			return false;
		}
		setSoulCharges(stack, current - 1);
		return true;
	}

	public static boolean consumeDrainCharge(final ItemStack stack) {
		int current = drainCharges(stack);
		if (current <= 0) {
			return false;
		}
		setDrainCharges(stack, current - 1);
		return true;
	}

	public static ItemStack withSoulCharges(final ItemStack stack, final int charges) {
		ItemStack copy = stack.copy();
		setSoulCharges(copy, charges);
		return copy;
	}

	public static ItemStack withDrainCharges(final ItemStack stack, final int charges) {
		ItemStack copy = stack.copy();
		setDrainCharges(copy, charges);
		return copy;
	}
}
