package com.stella.tower;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Wave 1 arrival forecourt, sight screen, shelter, ejection, and chamber connectivity tests (AC-01..AC-04). */
public class TowerWaveArrivalGameTest {
	private static final int BASE_AREA = TowerLayout.SIZE * TowerLayout.SIZE;

	@GameTest(maxTicks = 400)
	public void forecourtIsDrySupportedLitAndScreenedOnSampledFloors(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		long seed = tower.getSeed();
		int openFloor = TowerTestSupport.freshBiomeFloorWhere(f -> f % TowerElites.BOSS_EVERY != 0
			&& FloorBiomes.of(seed, f).openRoof() && TowerSizes.of(seed, f).area() == BASE_AREA);
		int enclosedFloor = TowerTestSupport.freshBiomeFloorWhere(f -> f % TowerElites.BOSS_EVERY != 0
			&& !FloorBiomes.of(seed, f).openRoof());
		int largeFloor = TowerTestSupport.freshBiomeFloorWhere(f -> f % TowerElites.BOSS_EVERY != 0
			&& FloorBiomes.of(seed, f).openRoof() && TowerSizes.of(seed, f).area() > BASE_AREA);
		int greatHallFloor = TowerTestSupport.freshBiomeFloorWhere(f -> f % TowerElites.BOSS_EVERY == 0);

		int[] hubbed = {openFloor, enclosedFloor, largeFloor};
		List<String> faults = new ArrayList<>();
		for (int floor : hubbed) {
			TowerFloors.ensure(tower, floor);
			TowerPlan plan = TowerPlan.at(tower, floor);
			BiomeGen.Forecourt fc = BiomeGen.forecourt(plan);
			if (fc == null) {
				faults.add("floor " + floor + " has no forecourt");
				continue;
			}
			if (plan.safeZones().size() != 1) {
				faults.add("floor " + floor + " safeZones=" + plan.safeZones().size());
			}
			BlockPos origin = plan.origin();
			BiomeDraft draft = plan.biome();
			int passageOpen = 0;
			int screenSolid = 0;
			for (int x = fc.x0(); x <= fc.x1(); x++) {
				for (int z = fc.z0(); z <= fc.z1(); z++) {
					if (draft.water()[x][z] || draft.lava()[x][z]) {
						faults.add("floor " + floor + " wet forecourt at " + x + "," + z);
					}
					int y = draft.feet()[x][z];
					BlockPos below = origin.offset(x, y - 1, z);
					if (!tower.getBlockState(below).isFaceSturdy(tower, below, Direction.UP)) {
						faults.add("floor " + floor + " unsupported forecourt at " + x + "," + z);
					}
					if (x == fc.screenX()) {
						BlockPos feetPos = origin.offset(x, y, z);
						BlockState feetState = tower.getBlockState(feetPos);
						BlockState headState = tower.getBlockState(feetPos.above());
						if (fc.inPassage(z)) {
							if (feetState.getCollisionShape(tower, feetPos).isEmpty() && headState.getCollisionShape(tower, feetPos.above()).isEmpty()) {
								passageOpen++;
							}
						} else if (!feetState.getCollisionShape(tower, feetPos).isEmpty() || !headState.getCollisionShape(tower, feetPos.above()).isEmpty()) {
							screenSolid++;
						}
					}
				}
			}
			if (passageOpen < BiomeGen.PASSAGE_WIDTH) {
				faults.add("floor " + floor + " passageOpen=" + passageOpen);
			}
			if (screenSolid == 0) {
				faults.add("floor " + floor + " screen has no solid blocks");
			}
			// Eye-level sight ray from arrival toward the encounter area across the screen must be blocked.
			int eyeY = origin.getY() + plan.standY(plan.arrivalX(), plan.arrivalZ());
			Vec3 from = new Vec3(origin.getX() + plan.arrivalX() + 0.5, eyeY + 1.62, origin.getZ() + plan.arrivalZ() + 0.5);
			Vec3 to = new Vec3(origin.getX() + fc.screenX() + fc.toward() * 4 + 0.5, eyeY + 1.62, origin.getZ() + plan.arrivalZ() + 0.5);
			HitResult hit = tower.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
			if (hit.getType() == HitResult.Type.MISS) {
				faults.add("floor " + floor + " eye-level sight ray was not blocked by screen");
			}
			// Walkability from arrival to portal over built blocks.
			int[] dist = TowerWalk.distances(TowerWalk.world(tower, floor), plan.arrivalX(), 0, plan.arrivalZ());
			boolean reaches = false;
			for (int[] goal : TowerVolume.portalGoals(plan)) {
				reaches |= dist[TowerWalk.index(goal[0], goal[1], goal[2])] >= 0;
			}
			if (!reaches) {
				faults.add("floor " + floor + " cannot walk from arrival to portal");
			}
		}

		TowerPlan hallPlan = TowerPlan.of(seed, greatHallFloor);
		boolean hallHasNoForecourt = BiomeGen.forecourt(hallPlan) == null;
		TowerTestSupport.result("waveArrivalForecourt", "checked=" + hubbed.length + " hallHasNoForecourt=" + hallHasNoForecourt + " faults=" + faults.size());
		helper.assertTrue(hallHasNoForecourt, "Great Hall floor " + greatHallFloor + " should not have a forecourt");
		helper.assertTrue(faults.isEmpty(), "forecourt faults: " + faults.subList(0, Math.min(8, faults.size())));
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void forecourtSheltersPlayersEjectsHostilesAndExemptsGhosts(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		long seed = tower.getSeed();
		int floor = TowerTestSupport.freshBiomeFloorWhere(f -> f % TowerElites.BOSS_EVERY != 0 && FloorBiomes.of(seed, f).openRoof());
		TowerFloors.ensure(tower, floor);
		TowerPlan plan = TowerPlan.at(tower, floor);
		BiomeGen.Forecourt fc = BiomeGen.forecourt(plan);
		helper.assertTrue(fc != null, "hubbed biome floor " + floor + " has no forecourt");

		int fx = (fc.x0() + fc.x1()) / 2;
		int fz = fc.passageZ();
		BlockPos origin = plan.origin();
		int fy = origin.getY() + plan.standY(fx, fz);
		Vec3 fcSpot = new Vec3(origin.getX() + fx + 0.5, fy, origin.getZ() + fz + 0.5);

		ServerPlayer player = TowerTestSupport.join(helper, 1.5, 1.5);
		Zombie hostile = null;
		TowerGhost ghost = null;
		try {
			player.setGameMode(GameType.SURVIVAL);
			player.teleportTo(tower, fcSpot.x, fcSpot.y, fcSpot.z, java.util.Set.of(), 0.0F, 0.0F, true);
			TowerTestSupport.vulnerable(player);
			boolean playerSheltered = TowerSafety.sheltered(player);
			boolean spawnBlocked = TowerSafety.inForecourt(plan, fx, plan.standY(fx, fz), fz);

			hostile = TowerTestSupport.unrolled(EntityTypes.ZOMBIE.create(tower, EntitySpawnReason.EVENT));
			helper.assertTrue(hostile != null, "failed to create zombie");
			TowerMobs.makeTowerMob(hostile, floor, TowerElement.FIRE, TowerRank.MOB);
			hostile.setPos(fcSpot.x, fcSpot.y, fcSpot.z);
			hostile.setTarget(player);
			tower.addFreshEntity(hostile);

			ghost = TowerGhosts.summon(tower, floor, fcSpot);
			TowerSafety.sweep(tower, floor);

			boolean hostileEjected = !TowerSafety.touchesForecourt(plan, hostile.getBoundingBox());
			boolean targetCleared = hostile.getTarget() == null;
			boolean ghostKept = ghost == null || TowerSafety.touchesForecourt(plan, ghost.getBoundingBox());

			TowerTestSupport.result("waveArrivalSafety", "floor=" + floor + " sheltered=" + playerSheltered
				+ " spawnBlocked=" + spawnBlocked + " hostileEjected=" + hostileEjected
				+ " targetCleared=" + targetCleared + " ghostExempt=" + ghostKept);
			helper.assertTrue(playerSheltered, "player in forecourt is not sheltered");
			helper.assertTrue(spawnBlocked, "forecourt coordinates not recognized by TowerSafety.inForecourt");
			helper.assertTrue(hostileEjected, "tower hostile was not ejected from forecourt");
			helper.assertTrue(targetCleared, "tower hostile kept sheltered player as target");
			helper.assertTrue(ghostKept, "allied ghost was ejected from forecourt");
			helper.succeed();
		} finally {
			if (hostile != null) {
				hostile.discard();
			}
			if (ghost != null) {
				ghost.discard();
			}
			TowerTestSupport.leave(helper, player);
		}
	}

	@GameTest(maxTicks = 400)
	public void seededOpenFloorsContainConnectedChambers(final GameTestHelper helper) {
		ServerLevel tower = TowerTestSupport.tower(helper);
		long seed = tower.getSeed();
		int checked = 0;
		int stuck = 0;
		for (int floor = TowerTestSupport.BIOME_FLOORS_FROM + 910_000; checked < 20 && floor < TowerTestSupport.BIOME_FLOORS_FROM + 920_000; floor++) {
			if (floor % TowerElites.BOSS_EVERY == 0 || !FloorBiomes.of(seed, floor).openRoof()) {
				continue;
			}
			TowerPlan plan = TowerPlan.of(seed, floor);
			TowerVolume volume = TowerVolume.of(plan);
			checked++;
			if (!volume.reaches(plan)) {
				stuck++;
			}
		}
		TowerTestSupport.result("waveArrivalChambers", "checked=" + checked + " stuck=" + stuck);
		helper.assertTrue(checked >= 10, "too few open floors sampled: " + checked);
		helper.assertTrue(stuck == 0, stuck + " open floors failed connectivity");
		helper.succeed();
	}
}
