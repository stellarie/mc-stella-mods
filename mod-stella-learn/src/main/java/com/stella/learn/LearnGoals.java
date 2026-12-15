package com.stella.learn;

import net.minecraft.world.entity.Entity;

/**
 * Legacy learn goal installation hook.
 *
 * <p>All competing movement, tactic, and formation goals are unhooked so spawned monsters run
 * only the Frozen Core tactical arbiter from {@code mod-stella-mobs}. Entrypoints remain as
 * no-ops for caller compatibility.
 */
public final class LearnGoals {
	/** Flagless goals only ask to run, so any rank works; the mobs mod's own ranks are 0 to 8. */
	static final int PRIORITY = 9;
	/** Rank 0: a chosen tactic outranks the mobs mod's shield goal at rank 1, and yields to its retreat, which ties and so is never preempted. */
	static final int TACTIC_PRIORITY = 0;
	/** Above the vanilla melee goals at rank 2, and level with the mob's own shield, which a tie never preempts. */
	static final int MELEE_WAIT_PRIORITY = 1;
	/** Above the distance goal and the melee goals at rank 2. The retreat at rank 0 still preempts a walk. */
	static final int FORMATION_PRIORITY = 1;
	/** Below the mobs mod's distance goal at rank 2, so a retreat still wins, and above the bow goal at rank 4. */
	static final int RANGED_WAIT_PRIORITY = 3;

	private LearnGoals() {
	}

	public static void register() {
		// Intentional no-op: legacy learn goals are unhooked in favor of the Frozen Core arbiter.
	}

	static void install(final Entity entity) {
		// Intentional no-op: all 11 competing movement/tactic/formation goals are unhooked.
	}
}
