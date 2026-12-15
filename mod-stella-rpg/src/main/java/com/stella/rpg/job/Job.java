package com.stella.rpg.job;

import com.stella.rpg.Stat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** A job grows its main stat by 2 and its second stat by 1 for each level, and grants one innate skill. */
public enum Job {
	NONE(null, null, 1.0, Innate.NONE, 0),
	ARCHER(Stat.DEX, Stat.AGI, 1.0, Innate.FALCON_GUARD, 1, Stat.DEX, Stat.AGI, Stat.LUK),
	FIGHTER(Stat.STR, Stat.VIT, 1.3, Innate.DOUBLE_STRIKE, 1, Stat.STR, Stat.VIT, Stat.LUK),
	MAGE(Stat.INT, Stat.DEX, 0.85, Innate.ARCANE_WARD, 1, Stat.INT, Stat.DEX, Stat.VIT),
	PRIEST(Stat.VIT, Stat.INT, 1.1, Innate.SANCTUARY, 1, Stat.VIT, Stat.INT, Stat.DEX),
	DEADEYE(Stat.DEX, Stat.AGI, 1.0 * 1.15, Innate.FALCON_GUARD, 2, Stat.DEX, Stat.AGI, Stat.LUK),
	WARLORD(Stat.STR, Stat.VIT, 1.3 * 1.15, Innate.DOUBLE_STRIKE, 2, Stat.STR, Stat.VIT, Stat.LUK),
	ARCHMAGE(Stat.INT, Stat.DEX, 0.85 * 1.15, Innate.ARCANE_WARD, 2, Stat.INT, Stat.DEX, Stat.VIT),
	SERAPH(Stat.VIT, Stat.INT, 1.1 * 1.15, Innate.SANCTUARY, 2, Stat.VIT, Stat.INT, Stat.DEX);

	public static final int MAIN_PER_LEVEL = 2;
	public static final int SECOND_PER_LEVEL = 1;
	public static final double TIER2_GROWTH_MULTIPLIER = 1.15;

	private final Stat main;
	private final Stat second;
	private final double hpFactor;
	private final Innate innate;
	private final int tier;
	private final List<Stat> bonusStats;

	Job(
		final Stat main, final Stat second, final double hpFactor, final Innate innate, final int tier,
		final Stat... bonusStats
	) {
		this.bonusStats = List.of(bonusStats);
		this.main = main;
		this.second = second;
		this.hpFactor = hpFactor;
		this.innate = innate;
		this.tier = tier;
	}

	/** 0 for NONE, 1 for base classes, 2 for Tier-2 ascended classes. */
	public int tier() {
		return this.tier;
	}

	/** True when this job is a Tier-2 ascended class. */
	public boolean isTier2() {
		return this.tier >= 2;
	}

	/** Returns the Tier-1 base job for both Tier-1 and Tier-2 jobs, or NONE for NONE. */
	public Job baseJob() {
		return switch (this) {
			case ARCHER, DEADEYE -> ARCHER;
			case FIGHTER, WARLORD -> FIGHTER;
			case MAGE, ARCHMAGE -> MAGE;
			case PRIEST, SERAPH -> PRIEST;
			case NONE -> NONE;
		};
	}

	/** Returns the Tier-2 promotion target for Tier-1 jobs, or null for NONE and Tier-2 jobs. */
	public Job promotionTarget() {
		return switch (this) {
			case FIGHTER -> WARLORD;
			case MAGE -> ARCHMAGE;
			case PRIEST -> SERAPH;
			case ARCHER -> DEADEYE;
			default -> null;
		};
	}

	/** ATK and MATK growth multiplier: 1.15 for Tier-2 classes, 1.0 otherwise. */
	public double atkMatkGrowthMultiplier() {
		return this.tier >= 2 ? TIER2_GROWTH_MULTIPLIER : 1.0;
	}

	/** The innate skill this job grants. */
	public Innate innate() {
		return this.innate;
	}

	/** The three stats that the one-time job change bonus raises. Empty for {@link #NONE}. */
	public List<Stat> bonusStats() {
		return this.bonusStats;
	}

	/** The default max health factor. The config key hp.job_factors overrides it. */
	public double hpFactor() {
		return this.hpFactor;
	}

	/** Null for {@link #NONE}. */
	public Stat mainStat() {
		return this.main;
	}

	/** Null for {@link #NONE}. */
	public Stat secondStat() {
		return this.second;
	}

	public String key() {
		return name().toLowerCase(Locale.ROOT);
	}

	public int perLevel(final Stat stat) {
		if (stat == this.main) {
			return MAIN_PER_LEVEL;
		}
		return stat == this.second ? SECOND_PER_LEVEL : 0;
	}

	public static Optional<Job> byKey(final String key) {
		for (Job job : values()) {
			if (job.key().equalsIgnoreCase(key)) {
				return Optional.of(job);
			}
		}
		return Optional.empty();
	}
}
