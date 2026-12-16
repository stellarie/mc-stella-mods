package com.stella.tower.runesmith;

import net.minecraft.ChatFormatting;

/**
 * Equipment grade forged at the Runesmith's Table, determined by the average floor level
 * of the Tower Runes placed in the 3x3 grid.
 */
public enum RunecraftGrade {
	LOW("[1*] Runeforged", 1, 2500, 0.10, ChatFormatting.GREEN, 0xFF55FF55),
	MID("[2*] Runebound", 20, 4500, 0.20, ChatFormatting.AQUA, 0xFF55FFFF),
	HIGH("[3*] Runesworn", 50, 7500, 0.32, ChatFormatting.LIGHT_PURPLE, 0xFFFF55FF),
	MYTH("[4*] Mythic Runecraft", 90, 12000, 0.48, ChatFormatting.GOLD, 0xFFFFAA00);

	private final String label;
	private final int minFloor;
	private final int durability;
	private final double bonus;
	private final ChatFormatting color;
	private final int argb;

	RunecraftGrade(
		final String label,
		final int minFloor,
		final int durability,
		final double bonus,
		final ChatFormatting color,
		final int argb
	) {
		this.label = label;
		this.minFloor = minFloor;
		this.durability = durability;
		this.bonus = bonus;
		this.color = color;
		this.argb = argb;
	}

	public String label() {
		return this.label;
	}

	public int minFloor() {
		return this.minFloor;
	}

	public int durability() {
		return this.durability;
	}

	public double bonus() {
		return this.bonus;
	}

	public int bonusPercent() {
		return (int) Math.round(this.bonus * 100.0);
	}

	public ChatFormatting color() {
		return this.color;
	}

	public int argb() {
		return this.argb;
	}

	public static RunecraftGrade fromAverageFloor(final double averageFloor) {
		if (averageFloor >= MYTH.minFloor) {
			return MYTH;
		}
		if (averageFloor >= HIGH.minFloor) {
			return HIGH;
		}
		if (averageFloor >= MID.minFloor) {
			return MID;
		}
		return LOW;
	}

	public static RunecraftGrade byOrdinal(final int ordinal) {
		RunecraftGrade[] values = values();
		int clamped = Math.max(0, Math.min(ordinal, values.length - 1));
		return values[clamped];
	}

	/** Maps synced ContainerData code (0 = none, 1..4 = LOW..MYTH) back to a grade. */
	public static RunecraftGrade fromSyncedCode(final int code) {
		if (code <= 0 || code > values().length) {
			return null;
		}
		return values()[code - 1];
	}

	public int syncedCode() {
		return this.ordinal() + 1;
	}
}
