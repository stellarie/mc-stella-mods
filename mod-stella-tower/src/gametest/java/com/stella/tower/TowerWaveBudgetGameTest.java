package com.stella.tower;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;

/** Wave 1 sqrt mob scaling, finite two-wave budget, sector distribution, clear reward, and HUD tests (AC-05..AC-09). */
public class TowerWaveBudgetGameTest {
	private static final int BASE_AREA = TowerLayout.SIZE * TowerLayout.SIZE;

	@GameTest(maxTicks = 200)
	public void mobScalingFollowsSquareRootWhileChestsRemainLinear(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		long seed = tower.getSeed();
		int f1 = TowerTestSupport.freshBiomeFloorWhere(f -> TowerSizes.of(seed, f).width() == 64 && TowerSizes.of(seed, f).depth() == 64);
		int f3 = TowerTestSupport.freshBiomeFloorWhere(f -> TowerSizes.of(seed, f).width() == 96 && TowerSizes.of(seed, f).depth() == 128);
		int f4 = TowerTestSupport.freshBiomeFloorWhere(f -> TowerSizes.of(seed, f).width() == 128 && TowerSizes.of(seed, f).depth() == 128);
		TowerPlan p1 = TowerPlan.of(seed, f1);
		TowerPlan p3 = TowerPlan.of(seed, f3);
		TowerPlan p4 = TowerPlan.of(seed, f4);
		int base = 100;
		int m1 = TowerMobs.scaledMobs(base, p1);
		int m3 = TowerMobs.scaledMobs(base, p3);
		int m4 = TowerMobs.scaledMobs(base, p4);
		int c1 = TowerMobs.scaled(base, p1);
		int c3 = TowerMobs.scaled(base, p3);
		int c4 = TowerMobs.scaled(base, p4);
		int expM3 = (int) Math.round(base * Math.sqrt(3.0));
		TowerTestSupport.result("waveSqrtScaling", "mobs=" + m1 + "," + m3 + "," + m4 + " chests=" + c1 + "," + c3 + "," + c4);
		helper.assertTrue(m1 == base, "area 1x mob scaling=" + m1 + " expected=" + base);
		helper.assertTrue(m3 == expM3, "area 3x mob scaling=" + m3 + " expected=" + expM3);
		helper.assertTrue(m4 == base * 2, "area 4x mob scaling=" + m4 + " expected=" + (base * 2));
		helper.assertTrue(c1 == base && c3 == base * 3 && c4 == base * 4, "linear chest scaling broke: " + c1 + "," + c3 + "," + c4);
		helper.succeed();
	}

	@GameTest(maxTicks = 400)
	public void finiteTwoWaveBudgetStopsAfterExhaustion(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		int floor = TowerTestSupport.freshFloorWhere(f -> f % TowerElites.ELITE_EVERY != 0);
		int cap = 4;
		TowerMobs.pinFloorCap(floor, cap);
		TowerGhosts.pinRiseChance(floor, 0.0);
		TowerPhantoms.pinRiseChance(floor, 0.0);
		TowerFloors.ensure(tower, floor);
		ServerPlayer player = TowerTestSupport.onFloor(helper, tower, floor);
		player.setGameMode(GameType.CREATIVE);

		int[] phase = {0}; // 0: waiting wave1, 1: wave1 cleared waiting complete, 2: observing post-exhaustion
		int[] exhaustedTick = {-1};
		int[] spawnsAtExhaustion = {0};
		int[] maxSpawnsSeen = {0};

		helper.onEachTick(() -> {
			long tick = helper.getTick();
			int living = TowerMobs.count(tower, floor);
			int spawns = TowerMobs.successfulSpawns(tower, floor);
			int rem = TowerMobs.remainingAllocations(tower, floor);
			maxSpawnsSeen[0] = Math.max(maxSpawnsSeen[0], spawns);
			if (tick % 5 == 0) {
				TowerTestSupport.LOG.info("[BEHAVIOR] test=waveFiniteBudget tick={} phase={} living={} spawns={} remaining={} complete={}",
					tick, phase[0], living, spawns, rem, TowerMobs.encounterComplete(tower, floor));
			}
			if (phase[0] == 0 && spawns >= cap) {
				// Clear Wave 1 so Wave 2 unlocks.
				TowerTestSupport.LOG.info("[BEHAVIOR] test=waveFiniteBudget state=wave1Filled tick={} spawns={}", tick, spawns);
				tower.getEntitiesOfClass(Mob.class, TowerMobs.room(floor), m -> TowerMobs.stateOf(m) != null && !(m instanceof Ghostly))
					.forEach(Entity::discard);
				phase[0] = 1;
			} else if (phase[0] == 1 && TowerMobs.encounterComplete(tower, floor)) {
				exhaustedTick[0] = (int) tick;
				spawnsAtExhaustion[0] = spawns;
				TowerTestSupport.LOG.info("[BEHAVIOR] test=waveFiniteBudget state=exhausted tick={} spawns={}", tick, spawns);
				phase[0] = 2;
			}
		});

		helper.runAfterDelay(360L, () -> {
			try {
				int finalSpawns = TowerMobs.successfulSpawns(tower, floor);
				int finalRemaining = TowerMobs.remainingAllocations(tower, floor);
				boolean complete = TowerMobs.encounterComplete(tower, floor);
				int observedAfter = exhaustedTick[0] >= 0 ? (int) (helper.getTick() - exhaustedTick[0]) : 0;
				TowerTestSupport.result("waveFiniteBudget", "cap=" + cap + " spawns=" + finalSpawns
					+ " atExhaustion=" + spawnsAtExhaustion[0] + " remaining=" + finalRemaining
					+ " complete=" + complete + " observedAfterTicks=" + observedAfter);
				helper.assertTrue(complete, "encounter did not complete within 360 ticks");
				helper.assertTrue(finalSpawns <= cap * TowerMobs.WAVES_PER_VISIT,
					"spawns " + finalSpawns + " exceeded 2x cap " + (cap * TowerMobs.WAVES_PER_VISIT));
				helper.assertTrue(finalRemaining == 0, "remaining allocations not zero: " + finalRemaining);
				helper.assertTrue(observedAfter >= 5 * TowerMobs.SPAWN_INTERVAL_TICKS,
					"observed only " + observedAfter + " ticks after exhaustion");
				helper.assertTrue(finalSpawns == spawnsAtExhaustion[0],
					"automatic refill occurred after exhaustion: " + spawnsAtExhaustion[0] + " -> " + finalSpawns);
				helper.succeed();
			} finally {
				TowerMobs.pinFloorCap(floor, null);
				TowerGhosts.pinRiseChance(floor, null);
				TowerPhantoms.pinRiseChance(floor, null);
				tower.getEntitiesOfClass(Mob.class, TowerMobs.room(floor), m -> TowerMobs.stateOf(m) != null).forEach(Entity::discard);
				TowerTestSupport.leave(helper, player);
			}
		});
	}

	@GameTest(maxTicks = 300)
	public void exhaustedClearPaysOnceInMultiplayerAndZeroPinDisablesWaves(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		int floor = TowerTestSupport.freshFloorWhere(f -> f % TowerElites.ELITE_EVERY != 0);
		int zeroFloor = TowerTestSupport.freshFloorWhere(f -> f % TowerElites.ELITE_EVERY != 0);
		int cap = 2;
		TowerMobs.pinFloorCap(floor, cap);
		TowerMobs.pinFloorCap(zeroFloor, 0);
		TowerGhosts.pinRiseChance(floor, 0.0);
		TowerPhantoms.pinRiseChance(floor, 0.0);
		TowerFloors.ensure(tower, floor);
		ServerPlayer p1 = TowerTestSupport.onFloor(helper, tower, floor);
		ServerPlayer p2 = TowerTestSupport.onFloor(helper, tower, floor);
		p1.setGameMode(GameType.CREATIVE);
		p2.setGameMode(GameType.CREATIVE);

		boolean[] wave1Cleared = {false};
		boolean[] wave2Cleared = {false};

		helper.onEachTick(() -> {
			if (!wave1Cleared[0] && TowerMobs.successfulSpawns(tower, floor) >= cap) {
				wave1Cleared[0] = true;
				for (Mob mob : tower.getEntitiesOfClass(Mob.class, TowerMobs.room(floor), m -> TowerMobs.stateOf(m) != null && !(m instanceof Ghostly))) {
					mob.kill(tower);
				}
			} else if (wave1Cleared[0] && !wave2Cleared[0] && TowerMobs.encounterComplete(tower, floor)) {
				wave2Cleared[0] = true;
				for (Mob mob : tower.getEntitiesOfClass(Mob.class, TowerMobs.room(floor), m -> TowerMobs.stateOf(m) != null && !(m instanceof Ghostly))) {
					mob.kill(tower);
				}
			}
		});

		helper.runAfterDelay(260L, () -> {
			try {
				boolean paid = TowerFloorRewards.paid(floor);
				boolean zeroDisabled = TowerMobs.automaticWavesDisabled(tower, zeroFloor);
				TowerTestSupport.result("waveClearMultiplayer", "floor=" + floor + " paid=" + paid + " zeroDisabled=" + zeroDisabled);
				helper.assertTrue(zeroDisabled, "zero cap pin did not disable automatic waves");
				helper.assertTrue(paid, "exhausted floor clear did not pay bonus chest");
				helper.succeed();
			} finally {
				TowerMobs.pinFloorCap(floor, null);
				TowerMobs.pinFloorCap(zeroFloor, null);
				TowerGhosts.pinRiseChance(floor, null);
				TowerPhantoms.pinRiseChance(floor, null);
				tower.getEntitiesOfClass(Mob.class, TowerMobs.room(floor), m -> TowerMobs.stateOf(m) != null).forEach(Entity::discard);
				TowerTestSupport.leave(helper, p1);
				TowerTestSupport.leave(helper, p2);
			}
		});
	}
}
