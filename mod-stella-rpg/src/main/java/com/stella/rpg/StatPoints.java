package com.stella.rpg;

import com.mojang.serialization.Codec;
import com.stella.rpg.job.Jobs;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class StatPoints {
	public static final int STARTING_POINTS = 12;
	public static final int TIER2_START_LEVEL = 45;
	public static final int TIER2_EXTRA_POINTS_PER_LEVEL = 2;
	public static final int RESPEC_MIN_EMERALDS = 20;
	public static final int RESPEC_EMERALDS_PER_LEVEL = 4;
	public static final int RESPEC_EMERALDS = 320;
	public static final String COUNT_SHARE = "mod-stella-equips-enchants:emerald-count";
	public static final String SPEND_SHARE = "mod-stella-equips-enchants:emerald-spend";

	public static final AttachmentType<Integer> BONUS_POINTS = AttachmentRegistry.create(
		StellaRpg.id("bonus_stat_points"),
		builder -> builder.persistent(Codec.INT).copyOnDeath()
	);

	public enum Result {
		OK, NOT_ENOUGH_POINTS, ABOVE_CEILING, NOT_ENOUGH_EMERALDS, NOTHING_TO_RESET, INVALID_AMOUNT, INVALID_STAT
	}

	private StatPoints() {
	}

	public static int bonusPoints(final ServerPlayer player) {
		return Math.max(0, player.getAttachedOrElse(BONUS_POINTS, 0));
	}

	public static void addBonusPoints(final ServerPlayer player, final int amount) {
		if (amount <= 0) {
			return;
		}
		player.setAttached(BONUS_POINTS, bonusPoints(player) + amount);
	}

	public static int total(final int experienceLevel) {
		return STARTING_POINTS + Math.max(0, experienceLevel);
	}

	public static int total(final int experienceLevel, final boolean tier2, final int bonusPoints) {
		int base = total(experienceLevel);
		int tier2Extra = tier2 && experienceLevel >= TIER2_START_LEVEL
			? (experienceLevel - TIER2_START_LEVEL + 1) * TIER2_EXTRA_POINTS_PER_LEVEL
			: 0;
		return base + tier2Extra + Math.max(0, bonusPoints);
	}

	public static int total(final ServerPlayer player) {
		return total(player.experienceLevel, Jobs.of(player).isTier2(), bonusPoints(player));
	}

	public static int unspent(final int experienceLevel, final StatSheet sheet) {
		return Math.max(0, total(experienceLevel) - sheet.allocated());
	}

	public static int unspent(final ServerPlayer player) {
		return Math.max(0, total(player) - sheet(player).allocated());
	}

	public static Result check(final int experienceLevel, final StatSheet sheet, final Stat stat, final int amount) {
		return checkWithUnspent(unspent(experienceLevel, sheet), sheet, stat, amount);
	}

	private static Result checkWithUnspent(final int available, final StatSheet sheet, final Stat stat, final int amount) {
		if (amount < 1) {
			return Result.INVALID_AMOUNT;
		}
		if ((long) amount > available) {
			return Result.NOT_ENOUGH_POINTS;
		}
		if ((long) sheet.get(stat) + amount > StatSheet.CEILING) {
			return Result.ABOVE_CEILING;
		}
		return Result.OK;
	}

	public static Result checkAll(final int experienceLevel, final StatSheet sheet, final int[] amounts) {
		return checkAllWithUnspent(unspent(experienceLevel, sheet), sheet, amounts);
	}

	private static Result checkAllWithUnspent(final int available, final StatSheet sheet, final int[] amounts) {
		if (amounts == null || amounts.length != Stat.values().length) {
			return Result.INVALID_AMOUNT;
		}
		long sum = 0;
		for (int amount : amounts) {
			if (amount < 0) {
				return Result.INVALID_AMOUNT;
			}
			sum += amount;
		}
		if (sum < 1) {
			return Result.INVALID_AMOUNT;
		}
		if (sum > available) {
			return Result.NOT_ENOUGH_POINTS;
		}
		for (Stat stat : Stat.values()) {
			if ((long) sheet.get(stat) + amounts[stat.ordinal()] > StatSheet.CEILING) {
				return Result.ABOVE_CEILING;
			}
		}
		return Result.OK;
	}

	public static StatSheet sheet(final ServerPlayer player) {
		return player.getAttachedOrElse(StatSheet.ATTACHMENT, StatSheet.EMPTY);
	}

	public static void setSheet(final ServerPlayer player, final StatSheet sheet) {
		player.setAttached(StatSheet.ATTACHMENT, sheet);
		RpgAttributes.refresh(player);
	}

	public static Result allocate(final ServerPlayer player, final Stat stat, final int amount) {
		StatSheet sheet = sheet(player);
		Result result = checkWithUnspent(unspent(player), sheet, stat, amount);
		if (result == Result.OK) {
			setSheet(player, sheet.with(stat, sheet.get(stat) + amount));
		}
		return result;
	}

	public static Result allocateAll(final ServerPlayer player, final int[] amounts) {
		StatSheet sheet = sheet(player);
		Result result = checkAllWithUnspent(unspent(player), sheet, amounts);
		if (result == Result.OK) {
			StatSheet updated = sheet;
			for (Stat stat : Stat.values()) {
				updated = updated.with(stat, updated.get(stat) + amounts[stat.ordinal()]);
			}
			setSheet(player, updated);
		}
		return result;
	}

	public static int respecCost(final int level) {
		long scaled = Math.max(0L, (long) level) * RESPEC_EMERALDS_PER_LEVEL;
		return (int) Math.max(RESPEC_MIN_EMERALDS, Math.min(RESPEC_EMERALDS, scaled));
	}

	public static int respecCost(final ServerPlayer player) {
		return respecCost(player.experienceLevel);
	}

	public static Result respec(final ServerPlayer player) {
		StatSheet sheet = sheet(player);
		if (sheet.allocated() == 0) {
			return Result.NOTHING_TO_RESET;
		}
		int cost = respecCost(player);
		if (countEmeralds(player) < cost || !spendEmeralds(player, cost)) {
			return Result.NOT_ENOUGH_EMERALDS;
		}
		setSheet(player, StatSheet.EMPTY);
		return Result.OK;
	}

	/** Through the equips purse when it is loaded, so emerald bags count; else the loose emeralds. */
	@SuppressWarnings("unchecked")
	public static int countEmeralds(final ServerPlayer player) {
		Object shared = FabricLoader.getInstance().getObjectShare().get(COUNT_SHARE);
		if (shared instanceof Function<?, ?> function) {
			Integer value = ((Function<Object, Integer>) function).apply(player);
			if (value != null) {
				return value;
			}
		}
		return countLoose(player);
	}

	@SuppressWarnings("unchecked")
	private static boolean spendEmeralds(final ServerPlayer player, final int amount) {
		Object shared = FabricLoader.getInstance().getObjectShare().get(SPEND_SHARE);
		if (shared instanceof BiFunction<?, ?, ?> function) {
			return Boolean.TRUE.equals(((BiFunction<Object, Integer, Boolean>) function).apply(player, amount));
		}
		removeEmeralds(player, amount);
		return true;
	}

	static int countLoose(final ServerPlayer player) {
		int count = 0;
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			if (stack.is(Items.EMERALD)) {
				count += stack.getCount();
			}
		}
		ItemStack offhand = player.getOffhandItem();
		return offhand.is(Items.EMERALD) ? count + offhand.getCount() : count;
	}

	private static void removeEmeralds(final ServerPlayer player, final int amount) {
		int remaining = amount;
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			remaining -= take(stack, remaining);
		}
		take(player.getOffhandItem(), remaining);
		player.getInventory().setChanged();
	}

	private static int take(final ItemStack stack, final int wanted) {
		if (wanted <= 0 || !stack.is(Items.EMERALD)) {
			return 0;
		}
		int taken = Math.min(wanted, stack.getCount());
		stack.shrink(taken);
		return taken;
	}
}
