package com.stella.mobs;

import com.stella.mobs.behavior.BossAbilities;
import com.stella.mobs.behavior.BossCompanion;
import com.stella.mobs.behavior.BossLook;
import com.stella.mobs.behavior.Bosses;
import com.stella.mobs.behavior.Elite;
import com.stella.mobs.behavior.EliteState;
import com.stella.mobs.behavior.SkeletonVolleyGoal;
import com.stella.mobs.config.GearConfigParser;
import com.stella.mobs.config.GearConfigStore;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.skeleton.Skeleton;

/**
 * Boss Overhaul regression suite (AC09): deterministic server arenas, subject-specific observations,
 * tick sampling registered from each test body, state transitions, five-tick heartbeats, and named
 * RESULT summaries.
 */
public class BossOverhaulGameTest {
	private static final String TEST = "bossOverhaul";
	private static final double EPSILON = 1.0e-6;
	private static final int HEARTBEAT_TICKS = 5;

	private static final String BOSS_MARK_CONFIG = """
		{
			"entities": {},
			"rolls": {
				"roll_chance": 0.0,
				"elite_chance": 0.0,
				"boss_chance": 0.0,
				"boss_health_multiplier": 3.0,
				"boss_level_bonus": 1.0
			}
		}""";

	@GameTest(maxTicks = 200)
	public void bossDropRateExceedsLegacyFivePercentBaseline(final GameTestHelper helper) {
		var previous = GearConfigStore.get();
		try {
			prepareArena(helper);
			Skeleton boss = blessedSkeleton(helper, 3, 3);
			float observedDrop = boss.getDropChances().byEquipment(EquipmentSlot.HEAD);
			logState("bossDropRate", 0, "INSPECT", "dropConst=" + Bosses.DROP_CHANCE + " headDrop=" + observedDrop);
			result("bossDropRate", "dropConst=" + Bosses.DROP_CHANCE + " headDrop=" + observedDrop);

			helper.assertTrue(
				Math.abs(observedDrop - Bosses.DROP_CHANCE) < EPSILON,
				"equipped head drop chance " + observedDrop + " did not match Bosses.DROP_CHANCE " + Bosses.DROP_CHANCE
			);
			helper.assertTrue(
				Bosses.DROP_CHANCE > 0.05F,
				"boss drop chance is still at legacy 0.05F baseline: " + Bosses.DROP_CHANCE
			);
			helper.succeed();
		} finally {
			GearConfigStore.set(previous);
		}
	}

	@GameTest(maxTicks = 200)
	public void bossAuraCueEmitsAndStopsAfterDeath(final GameTestHelper helper) {
		var previous = GearConfigStore.get();
		prepareArena(helper);
		Skeleton boss = blessedSkeleton(helper, 3, 3);
		UUID bossId = boss.getUUID();
		BossBehaviourGameTest.clearAuraCount(bossId);

		int[] ticks = new int[1];
		int[] deathTick = { -1 };
		int[] cuesAtDeath = new int[1];
		boolean[] sawCue = new boolean[1];
		boolean[] done = new boolean[1];

		logState("bossAuraCue", 0, "SPAWNED", "boss=" + Bosses.isBoss(boss) + " look=" + BossLook.has(boss));

		helper.onEachTick(() -> {
			if (done[0]) {
				return;
			}
			ticks[0]++;
			int cues = BossBehaviourGameTest.auraCount(bossId);
			if (!sawCue[0] && cues >= 1) {
				sawCue[0] = true;
				logState("bossAuraCue", ticks[0], "CUE_OBSERVED", "cues=" + cues);
				boss.setInvulnerableTime(0);
				boss.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), Float.MAX_VALUE);
				deathTick[0] = ticks[0];
				cuesAtDeath[0] = BossBehaviourGameTest.auraCount(bossId);
				logState("bossAuraCue", ticks[0], "KILLED", "cuesAtDeath=" + cuesAtDeath[0] + " alive=" + boss.isAlive());
			}
			if (ticks[0] % HEARTBEAT_TICKS == 0) {
				logHeartbeat("bossAuraCue", ticks[0], "cues=" + cues + " alive=" + boss.isAlive());
			}
		});

		helper.succeedWhen(() -> {
			helper.assertTrue(deathTick[0] >= 0, "boss never emitted an aura cue before kill");
			int elapsedSinceDeath = ticks[0] - deathTick[0];
			helper.assertTrue(
				elapsedSinceDeath >= Bosses.AURA_INTERVAL * 3,
				"waiting post-death window: elapsed=" + elapsedSinceDeath
			);
			int cuesAfter = BossBehaviourGameTest.auraCount(bossId);
			done[0] = true;
			GearConfigStore.set(previous);
			result(
				"bossAuraCue",
				"cuesAtDeath=" + cuesAtDeath[0] + " cuesAfter=" + cuesAfter + " alive=" + boss.isAlive()
			);
			helper.assertFalse(boss.isAlive(), "boss remained alive after kill");
			helper.assertValueEqual(
				Integer.valueOf(cuesAfter),
				Integer.valueOf(cuesAtDeath[0]),
				"aura cues emitted after boss death"
			);
		});
	}

	@GameTest(maxTicks = 200)
	public void bossCarriesAbilityCompanionAndLookMark(final GameTestHelper helper) {
		var previous = GearConfigStore.get();
		prepareArena(helper);
		Skeleton boss = blessedSkeleton(helper, 3, 3);
		BossCompanion.queue(boss);

		int[] ticks = new int[1];
		boolean[] companionLogged = new boolean[1];
		boolean[] done = new boolean[1];

		logState(
			"bossIdentity",
			0,
			"BLESSED",
			"boss=" + EliteState.isBoss(boss) + " elite=" + Elite.isElite(boss) + " look=" + BossLook.has(boss)
		);

		helper.onEachTick(() -> {
			if (done[0]) {
				return;
			}
			ticks[0]++;
			int companionCount = BossCompanion.companionsOf(helper.getLevel(), boss).size();
			if (!companionLogged[0] && companionCount > 0) {
				companionLogged[0] = true;
				logState("bossIdentity", ticks[0], "COMPANION_SPAWNED", "companions=" + companionCount);
			}
			if (ticks[0] % HEARTBEAT_TICKS == 0) {
				logHeartbeat("bossIdentity", ticks[0], "companions=" + companionCount);
			}
		});

		helper.succeedWhen(() -> {
			List<Mob> companions = BossCompanion.companionsOf(helper.getLevel(), boss);
			helper.assertValueEqual(
				Integer.valueOf(companions.size()),
				Integer.valueOf(BossCompanion.COUNT),
				"boss companion count"
			);
			int volleyGoals = BossAbilities.copiesOf(boss, SkeletonVolleyGoal.class);
			Mob companion = companions.getFirst();
			done[0] = true;
			GearConfigStore.set(previous);
			result(
				"bossIdentity",
				"boss=" + EliteState.isBoss(boss) + " look=" + BossLook.has(boss)
					+ " volleyGoals=" + volleyGoals + " companionElite=" + Elite.isElite(companion)
					+ " companionBoss=" + EliteState.isBoss(companion)
			);
			helper.assertTrue(EliteState.isBoss(boss), "subject is not marked boss");
			helper.assertTrue(BossLook.has(boss), "subject lacks boss look mark");
			helper.assertValueEqual(Integer.valueOf(volleyGoals), Integer.valueOf(1), "skeleton volley goal count");
			helper.assertTrue(Elite.isElite(companion), "companion is not elite");
			helper.assertFalse(EliteState.isBoss(companion), "companion should not be a boss");
		});
	}

	private static void prepareArena(final GameTestHelper helper) {
		GearConfigStore.set(GearConfigParser.parse(BOSS_MARK_CONFIG));
		helper.setTime(Arena.NIGHT_TIME);
		Arena.buildFloor(helper);
	}

	private static Skeleton blessedSkeleton(final GameTestHelper helper, final int x, final int z) {
		Skeleton skeleton = (Skeleton) helper.spawnMob(EntityTypes.SKELETON, x, 3, z)
			.spawnReason(EntitySpawnReason.NATURAL)
			.spawn();
		skeleton.setPersistenceRequired();
		Bosses.blessAsBoss(skeleton, helper.getLevel(), 1.0);
		return skeleton;
	}

	private static void logState(final String test, final int tick, final String state, final String detail) {
		StellaMobs.LOGGER.info("[BEHAVIOR] test={}.{} t={} STATE={} {}", TEST, test, tick, state, detail);
	}

	private static void logHeartbeat(final String test, final int tick, final String detail) {
		StellaMobs.LOGGER.info("[BEHAVIOR] test={}.{} t={} HEARTBEAT {}", TEST, test, tick, detail);
	}

	private static void result(final String test, final String detail) {
		StellaMobs.LOGGER.info("[BEHAVIOR] test={}.{} RESULT {}", TEST, test, detail);
	}
}
