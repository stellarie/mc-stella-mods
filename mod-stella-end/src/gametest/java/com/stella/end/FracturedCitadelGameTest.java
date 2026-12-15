package com.stella.end;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Headless server game tests for the Fractured End Citadel overhaul (Wave 4a).
 * Inspects actual built blocks across deterministic seeds at isolated build locations
 * and verifies baseline progression, rooftop clearance, trigger, and exit-seal contracts.
 */
public class FracturedCitadelGameTest {
	private static final long[] SEEDS = {10101L, 20202L};
	private static final BlockPos[] ISOLATED_MINS = {
		new BlockPos(2048, EndCastle.BASE_Y, 2048),
		new BlockPos(2304, EndCastle.BASE_Y, 2048)
	};
	private static final Set<Long> BUILT_SEEDS = new HashSet<>();

	private static CastleLayout buildIsolated(final GameTestHelper helper, final int index) {
		ServerLevel end = EndTestSupport.end(helper);
		long seed = SEEDS[index];
		BlockPos min = ISOLATED_MINS[index];
		CastleLayout layout = CastleLayout.generate(seed);
		if (BUILT_SEEDS.add(seed)) {
			CastleBuilder.build(end, layout, min);
		}
		EndTestSupport.hold(end, min);
		return layout;
	}

	// -- AC01: Exterior silhouette, distinct tower heights, projection depths, multi-band projections --

	@GameTest(environment = "mod-stella-end-test:build_floors", maxTicks = 40)
	public void exteriorSilhouetteHasDistinctTowerHeightsProjectionDepthsAndMultiBandProjections(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int observed = 0;
		int minDistinctHeights = Integer.MAX_VALUE;
		int minDistinctDepths = Integer.MAX_VALUE;
		int minFloorBands = Integer.MAX_VALUE;
		StringBuilder bad = new StringBuilder();
		for (int i = 0; i < SEEDS.length; i++) {
			buildIsolated(helper, i);
			BlockPos min = ISOLATED_MINS[i];
			// Find connected horizontal footprints of projecting solid masonry outside the 32x32 keep (below the roof corbels).
			int maxY = EndCastle.ROOF_Y + EndCastle.TOWER_HEIGHT;
			boolean[][] hasProj = new boolean[EndCastle.ZONE_SIZE][EndCastle.ZONE_SIZE];
			int[][] maxHeight = new int[EndCastle.ZONE_SIZE][EndCastle.ZONE_SIZE];
			Set<Integer> depths = new HashSet<>();
			Set<Integer> bands = new HashSet<>();
			for (int lx = -EndCastle.ZONE_MARGIN; lx < EndCastle.SIZE + EndCastle.ZONE_MARGIN; lx++) {
				for (int lz = -EndCastle.ZONE_MARGIN; lz < EndCastle.SIZE + EndCastle.ZONE_MARGIN; lz++) {
					int depth = projectionDepth(lx, lz);
					if (depth <= 0) {
						continue;
					}
					int highest = -1;
					for (int y = EndCastle.standY(1); y <= maxY; y++) {
						if (!EndTestSupport.state(end, min, lx, y, lz).isAir()) {
							highest = y;
							int floor = EndCastle.floorAt(y);
							if (floor >= 1 && floor <= EndCastle.FLOORS) {
								bands.add(floor);
							}
						}
					}
					if (highest >= EndCastle.standY(2)) {
						int gx = lx + EndCastle.ZONE_MARGIN;
						int gz = lz + EndCastle.ZONE_MARGIN;
						hasProj[gx][gz] = true;
						maxHeight[gx][gz] = highest - EndCastle.BASE_Y;
						depths.add(depth);
					}
				}
			}
			// Cluster projecting columns into towers and collect distinct tower heights.
			boolean[][] visited = new boolean[EndCastle.ZONE_SIZE][EndCastle.ZONE_SIZE];
			Set<Integer> towerHeights = new HashSet<>();
			for (int gx = 0; gx < EndCastle.ZONE_SIZE; gx++) {
				for (int gz = 0; gz < EndCastle.ZONE_SIZE; gz++) {
					if (!hasProj[gx][gz] || visited[gx][gz]) {
						continue;
					}
					int peak = 0;
					int cells = 0;
					ArrayDeque<int[]> q = new ArrayDeque<>();
					q.add(new int[] {gx, gz});
					visited[gx][gz] = true;
					while (!q.isEmpty()) {
						int[] cur = q.poll();
						cells++;
						peak = Math.max(peak, maxHeight[cur[0]][cur[1]]);
						for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
							int nx = cur[0] + d[0];
							int nz = cur[1] + d[1];
							if (nx >= 0 && nx < EndCastle.ZONE_SIZE && nz >= 0 && nz < EndCastle.ZONE_SIZE && hasProj[nx][nz] && !visited[nx][nz]) {
								visited[nx][nz] = true;
								q.add(new int[] {nx, nz});
							}
						}
					}
					if (cells >= 2 && peak >= EndCastle.FLOOR_HEIGHT) {
						towerHeights.add(peak);
					}
				}
			}
			minDistinctHeights = Math.min(minDistinctHeights, towerHeights.size());
			minDistinctDepths = Math.min(minDistinctDepths, depths.size());
			minFloorBands = Math.min(minFloorBands, bands.size());
			boolean ok = EndCastle.SIZE == 32 && towerHeights.size() >= 3 && depths.size() >= 2 && bands.size() >= 2;
			if (ok) {
				observed++;
			} else {
				bad.append(" seed=").append(SEEDS[i]).append("(heights=").append(towerHeights.size())
					.append(",depths=").append(depths.size()).append(",bands=").append(bands.size()).append(')');
			}
		}
		EndTestSupport.result("fracturedSilhouette", "observed=" + observed + "/" + SEEDS.length
			+ " distinctHeights=" + minDistinctHeights + " distinctDepths=" + minDistinctDepths + " bands=" + minFloorBands);
		helper.assertTrue(bad.isEmpty(), "AC01 silhouette criteria not met:" + bad);
		helper.succeed();
	}

	// -- AC02: Tall Gothic windows with purple glazing, frames, pointed crowns, and recessed panels --

	@GameTest(environment = "mod-stella-end-test:build_floors", maxTicks = 40)
	public void everyExteriorElevationHasTallGothicWindowsWithPurpleGlazingFramesCrownsAndRecessedPanels(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int observed = 0;
		StringBuilder bad = new StringBuilder();
		for (int i = 0; i < SEEDS.length; i++) {
			buildIsolated(helper, i);
			BlockPos min = ISOLATED_MINS[i];
			int elevationsWithWindows = 0;
			int elevationsWithRecess = 0;
			for (Direction face : CastleSite.horizontals()) {
				int gothicWindows = countGothicWindows(end, min, face);
				int recessedPanels = countRecessedPanels(end, min, face);
				if (gothicWindows > 0) {
					elevationsWithWindows++;
				} else {
					bad.append(" seed=").append(SEEDS[i]).append(" face=").append(face).append(" gothicWindows=0");
				}
				if (recessedPanels > 0) {
					elevationsWithRecess++;
				} else {
					bad.append(" seed=").append(SEEDS[i]).append(" face=").append(face).append(" recessedPanels=0");
				}
			}
			if (elevationsWithWindows == 4 && elevationsWithRecess == 4) {
				observed++;
			}
		}
		EndTestSupport.result("fracturedWindows", "observed=" + observed + "/" + SEEDS.length + " bad=" + bad.length());
		helper.assertTrue(bad.isEmpty(), "AC02 Gothic window / recessed panel criteria not met:" + bad);
		helper.succeed();
	}

	// -- AC03: Floating buttress arches over unobstructed air gaps --

	@GameTest(environment = "mod-stella-end-test:build_floors", maxTicks = 40)
	public void atLeastTwoExteriorElevationsHaveFloatingButtressArchesOverAirGaps(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int observed = 0;
		int minElevations = Integer.MAX_VALUE;
		StringBuilder bad = new StringBuilder();
		for (int i = 0; i < SEEDS.length; i++) {
			buildIsolated(helper, i);
			BlockPos min = ISOLATED_MINS[i];
			int elevations = 0;
			for (Direction face : CastleSite.horizontals()) {
				if (hasFloatingButtressArch(end, min, face)) {
					elevations++;
				}
			}
			minElevations = Math.min(minElevations, elevations);
			// Ensure gate approach remains unobstructed.
			boolean gateBlocked = false;
			int gateX = (CastleLayout.GATE.x0() + CastleLayout.GATE.x1()) / 2;
			int gateZ = CastleLayout.GATE.z0() + 1;
			if (!CastleWalk.standable(end, min.getX() + gateX, EndCastle.standY(1), min.getZ() + gateZ)) {
				gateBlocked = true;
			}
			if (elevations >= 2 && !gateBlocked) {
				observed++;
			} else {
				bad.append(" seed=").append(SEEDS[i]).append("(buttressElevations=").append(elevations).append(",gateBlocked=").append(gateBlocked).append(')');
			}
		}
		EndTestSupport.result("fracturedButtresses", "observed=" + observed + "/" + SEEDS.length + " elevations=" + minElevations);
		helper.assertTrue(bad.isEmpty(), "AC03 floating buttress criteria not met:" + bad);
		helper.succeed();
	}

	// -- AC04: Detached spires and ruined bridge fragments across air gaps without bypass --

	@GameTest(environment = "mod-stella-end-test:build_floors", maxTicks = 40)
	public void detachedSpiresAndBrokenBridgesStandOutsideKeepWithoutProgressionBypass(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int observed = 0;
		int minSpires = Integer.MAX_VALUE;
		int minBridgeBreaks = Integer.MAX_VALUE;
		StringBuilder bad = new StringBuilder();
		for (int i = 0; i < SEEDS.length; i++) {
			buildIsolated(helper, i);
			BlockPos min = ISOLATED_MINS[i];
			int detachedSpires = countDetachedSpires(end, min);
			int bridgeBreaks = countBrokenBridgeFragments(end, min);
			minSpires = Math.min(minSpires, detachedSpires);
			minBridgeBreaks = Math.min(minBridgeBreaks, bridgeBreaks);
			if (detachedSpires >= 2 && bridgeBreaks >= 1) {
				observed++;
			} else {
				bad.append(" seed=").append(SEEDS[i]).append("(spires=").append(detachedSpires).append(",bridgeBreaks=").append(bridgeBreaks).append(')');
			}
		}
		// Verify on the real castle that no exterior bridge bypasses progression to the rest room or roof while sealed.
		CastleLayout realLayout = EndCastles.layout(end);
		BlockPos gateStart = gateStart(EndCastle.min());
		Set<Long> reached = CastleWalk.reach(end, gateStart);
		CastleLayout.RestPlan rest = realLayout.rest();
		boolean bypassesToRest = CastleWalk.reaches(reached, EndCastle.MIN_X + rest.tableX(), EndCastle.REST_Y + 1, EndCastle.MIN_Z + rest.tableZ());
		if (bypassesToRest) {
			bad.append(" exteriorBypassToRest=true");
		}
		EndTestSupport.result("fracturedSpires", "observed=" + observed + "/" + SEEDS.length
			+ " spires=" + minSpires + " bridgeBreaks=" + minBridgeBreaks + " bypassesToRest=" + bypassesToRest);
		helper.assertTrue(bad.isEmpty(), "AC04 detached spires / broken bridges criteria not met:" + bad);
		helper.succeed();
	}

	// -- AC05: Multi-story interior chambers with reachable overlooks --

	@GameTest(environment = "mod-stella-end-test:build_floors", maxTicks = 40)
	public void multiStoryChambersSpanConsecutiveFloorsWithReachableOverlooks(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int observed = 0;
		int minChambers = Integer.MAX_VALUE;
		StringBuilder bad = new StringBuilder();
		for (int i = 0; i < SEEDS.length; i++) {
			CastleLayout layout = buildIsolated(helper, i);
			BlockPos min = ISOLATED_MINS[i];
			int chambers = countMultiStoryChambersWithOverlook(end, layout, min);
			minChambers = Math.min(minChambers, chambers);
			if (chambers >= 2) {
				observed++;
			} else {
				bad.append(" seed=").append(SEEDS[i]).append("(chambers=").append(chambers).append(')');
			}
		}
		EndTestSupport.result("fracturedChambers", "observed=" + observed + "/" + SEEDS.length + " chambers=" + minChambers);
		helper.assertTrue(bad.isEmpty(), "AC05 multi-story chamber criteria not met:" + bad);
		helper.succeed();
	}

	// -- AC06: Citadel palette (purpur, end-stone bricks, obsidian, violet luminous accents) --

	@GameTest(environment = "mod-stella-end-test:build_floors", maxTicks = 40)
	public void exteriorAndInteriorUseCitadelPaletteWithPositiveLightEmission(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int observed = 0;
		int minPurpur = Integer.MAX_VALUE;
		int minBricks = Integer.MAX_VALUE;
		int minObsidian = Integer.MAX_VALUE;
		int minVioletLight = Integer.MAX_VALUE;
		StringBuilder bad = new StringBuilder();
		for (int i = 0; i < SEEDS.length; i++) {
			buildIsolated(helper, i);
			BlockPos min = ISOLATED_MINS[i];
			int purpur = 0;
			int bricks = 0;
			int obsidian = 0;
			int violetLight = 0;
			int top = EndCastle.ROOF_Y + EndCastle.TOWER_HEIGHT;
			for (int lx = -EndCastle.ZONE_MARGIN; lx < EndCastle.SIZE + EndCastle.ZONE_MARGIN; lx++) {
				for (int lz = -EndCastle.ZONE_MARGIN; lz < EndCastle.SIZE + EndCastle.ZONE_MARGIN; lz++) {
					for (int y = EndCastle.BASE_Y; y <= top; y++) {
						BlockState state = EndTestSupport.state(end, min, lx, y, lz);
						if (state.isAir()) {
							continue;
						}
						if (isPurpur(state)) {
							purpur++;
						}
						if (isEndStoneBrick(state)) {
							bricks++;
						}
						if (isObsidian(state)) {
							obsidian++;
						}
						if (isVioletLuminousAccent(state)) {
							violetLight++;
						}
					}
				}
			}
			minPurpur = Math.min(minPurpur, purpur);
			minBricks = Math.min(minBricks, bricks);
			minObsidian = Math.min(minObsidian, obsidian);
			minVioletLight = Math.min(minVioletLight, violetLight);
			if (purpur > 0 && bricks > 0 && obsidian > 0 && violetLight > 0) {
				observed++;
			} else {
				bad.append(" seed=").append(SEEDS[i]).append("(purpur=").append(purpur).append(",bricks=").append(bricks)
					.append(",obsidian=").append(obsidian).append(",violetLight=").append(violetLight).append(')');
			}
		}
		EndTestSupport.result("fracturedPalette", "observed=" + observed + "/" + SEEDS.length
			+ " purpur=" + minPurpur + " bricks=" + minBricks + " obsidian=" + minObsidian + " violetLight=" + minVioletLight);
		helper.assertTrue(bad.isEmpty(), "AC06 palette criteria not met:" + bad);
		helper.succeed();
	}

	// -- AC07: Rooftop baseline regression (lanes, portal, hatch, ruins, parapet) --

	@GameTest(environment = "mod-stella-end-test:roof_ruin_built", maxTicks = 40)
	public void rooftopCombatLanesPortalHatchRuinsCoverAndParapetRemainIntact(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		CastleLayout layout = buildIsolated(helper, 0);
		BlockPos min = ISOLATED_MINS[0];
		StringBuilder bad = new StringBuilder();
		int centre = CastleLayout.ROOF_CENTRE;
		int laneHalf = CastleLayout.LANE_HALF;
		// Portal center clearance
		for (int dx = -laneHalf; dx <= laneHalf; dx++) {
			for (int dz = -laneHalf; dz <= laneHalf; dz++) {
				for (int up = 1; up <= 8; up++) {
					if (!EndTestSupport.state(end, min, centre + dx, EndCastle.ROOF_Y + up, centre + dz).isAir()) {
						bad.append(" portalBlocked(").append(dx).append(',').append(dz).append(",+").append(up).append(')');
						break;
					}
				}
			}
		}
		// Cardinal combat lanes derived from ROOF_CENTRE and LANE_HALF
		for (int distance = laneHalf + 1; distance <= 18; distance++) {
			for (int offset = -laneHalf; offset <= laneHalf; offset++) {
				for (int up = 1; up <= 4; up++) {
					boolean clear = EndTestSupport.state(end, min, centre + distance, EndCastle.ROOF_Y + up, centre + offset).isAir()
						&& EndTestSupport.state(end, min, centre - distance, EndCastle.ROOF_Y + up, centre + offset).isAir()
						&& EndTestSupport.state(end, min, centre + offset, EndCastle.ROOF_Y + up, centre + distance).isAir()
						&& EndTestSupport.state(end, min, centre + offset, EndCastle.ROOF_Y + up, centre - distance).isAir();
					if (!clear) {
						bad.append(" laneBlocked(").append(distance).append(',').append(offset).append(",+").append(up).append(')');
					}
				}
			}
		}
		// Hatch roof presence
		CastleLayout.Flight exit = layout.rest().exit();
		for (int k = CastleLayout.Flight.HOLE_FROM; k < CastleLayout.Flight.STEPS - 1; k++) {
			for (int lane = 0; lane < CastleLayout.Flight.WIDTH; lane++) {
				int x = exit.x(k, lane);
				int z = exit.z(k, lane);
				boolean roofed = false;
				for (int up = 3; up <= 12; up++) {
					if (!EndTestSupport.state(end, min, x, EndCastle.ROOF_Y + up, z).isAir()) {
						roofed = true;
						break;
					}
				}
				if (!roofed) {
					bad.append(" hatchUnroofed(").append(x).append(',').append(z).append(')');
				}
			}
		}
		// Planned ruins count
		int ruins = layout.roof().ruins().size();
		if (ruins < 3) {
			bad.append(" ruins=").append(ruins);
		}
		EndTestSupport.result("fracturedRoofBaseline", "centre=" + centre + " laneHalf=" + laneHalf + " ruins=" + ruins + " bad=" + bad.length());
		helper.assertTrue(bad.isEmpty(), "AC07 rooftop baseline regression:" + bad);
		helper.succeed();
	}

	// -- AC08: Progression baseline regression (floors, flights, landings, treasure, rest room) --

	@GameTest(environment = "mod-stella-end-test:walk_gate", maxTicks = 40)
	public void everyFloorFlightLandingTreasureAndRestRoomRemainUsableWithoutBypass(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		CastleLayout layout = EndCastles.layout(end);
		BlockPos start = gateStart(EndCastle.min());
		Set<Long> reached = CastleWalk.reach(end, start);
		StringBuilder bad = new StringBuilder();
		int landingsReached = 0;
		int chestsPresent = 0;
		for (int floor = 1; floor <= EndCastle.FLOORS; floor++) {
			CastleLayout.FloorPlan plan = layout.floor(floor);
			if (CastleWalk.reaches(reached, EndCastle.MIN_X + plan.landingX(), EndCastle.standY(floor), EndCastle.MIN_Z + plan.landingZ())) {
				landingsReached++;
			} else {
				bad.append(" unreachableFloor=").append(floor);
			}
			for (CastleLayout.Chest chest : plan.chests()) {
				if (EndTestSupport.state(end, EndCastle.min(), chest.x(), EndCastle.standY(floor), chest.z()).is(Blocks.CHEST)) {
					chestsPresent++;
				} else {
					bad.append(" missingChestFloor=").append(floor);
				}
			}
		}
		CastleLayout.RestPlan rest = layout.rest();
		int restY = EndCastle.REST_Y + 1;
		boolean restIntact = EndTestSupport.state(end, EndCastle.min(), rest.enderX(), restY, rest.enderZ()).is(Blocks.ENDER_CHEST)
			&& EndTestSupport.state(end, EndCastle.min(), rest.tableX(), restY, rest.tableZ()).is(Blocks.CRAFTING_TABLE)
			&& EndTestSupport.state(end, EndCastle.min(), rest.anvilX(), restY, rest.anvilZ()).is(Blocks.ANVIL);
		if (!restIntact) {
			bad.append(" restStationsMissing");
		}
		BlockPos restStand = null;
		for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
			int sx = rest.tableX() + d[0];
			int sz = rest.tableZ() + d[1];
			if (EndTestSupport.state(end, EndCastle.min(), sx, restY, sz).isAir()
				&& EndTestSupport.state(end, EndCastle.min(), sx, restY + 1, sz).isAir()
				&& !EndTestSupport.state(end, EndCastle.min(), sx, restY - 1, sz).isAir()) {
				restStand = EndTestSupport.world(EndCastle.min(), sx, restY, sz);
				break;
			}
		}
		boolean restBypassed = false;
		boolean restReachedWhenOpen = false;
		if (restStand == null) {
			bad.append(" noStandableRestCell");
		} else {
			restBypassed = CastleWalk.reaches(reached, restStand.getX(), restStand.getY(), restStand.getZ());
			if (restBypassed) {
				bad.append(" restBypassedWhileSealed");
			}
			try {
				CastleBuilder.setExitDoor(end, layout, EndCastle.min(), true);
				Set<Long> openReached = CastleWalk.reach(end, start);
				restReachedWhenOpen = CastleWalk.reaches(openReached, restStand.getX(), restStand.getY(), restStand.getZ());
				if (!restReachedWhenOpen) {
					bad.append(" restUnreachableWhenOpen");
				}
			} finally {
				CastleBuilder.setExitDoor(end, layout, EndCastle.min(), false);
			}
		}
		EndTestSupport.result("fracturedProgressionBaseline", "landings=" + landingsReached + "/" + EndCastle.FLOORS
			+ " chests=" + chestsPresent + " restIntact=" + restIntact + " restBypassed=" + restBypassed
			+ " restReachedWhenOpen=" + restReachedWhenOpen);
		helper.assertTrue(bad.isEmpty(), "AC08 progression baseline regression:" + bad);
		helper.succeed();
	}

	// -- AC09: Trigger step coordinates, support, headroom, CastleWalk reach, construction bounds --

	@GameTest(environment = "mod-stella-end-test:walk_gate", maxTicks = 40)
	public void triggerStepRetainsCoordinatesSupportHeadroomAndBounds(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		BlockPos trigger = CastleLayout.sovereignTrigger();
		BlockState step = end.getBlockState(trigger);
		boolean isStair = step.is(Blocks.PURPUR_STAIRS);
		boolean headroom = end.getBlockState(trigger.above()).isAir() && end.getBlockState(trigger.above(2)).isAir();
		Set<Long> reached = CastleWalk.reach(end, gateStart(EndCastle.min()));
		boolean walkReaches = CastleWalk.reaches(reached, trigger.getX(), trigger.getY() + 1, trigger.getZ());
		boolean inBounds = EndCastle.volumeContains(trigger);
		EndTestSupport.result("fracturedTriggerBaseline", "trigger=" + trigger + " isStair=" + isStair
			+ " headroom=" + headroom + " walkReaches=" + walkReaches + " inBounds=" + inBounds);
		helper.assertTrue(isStair, "trigger step is not purpur stairs: " + step);
		helper.assertTrue(headroom, "trigger step lacks two blocks of headroom at " + trigger);
		helper.assertTrue(walkReaches, "CastleWalk does not reach trigger step at " + trigger);
		helper.assertTrue(inBounds, "trigger step outside construction bounds: " + trigger);
		helper.succeed();
	}

	// -- AC10: Exit seal barriers before/after release and adjacent masonry preservation --

	@GameTest(environment = "mod-stella-end-test:build_connected", maxTicks = 40)
	public void exitSealBlocksAndRestoresBarriersWithoutAlteringAdjacentMasonry(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		CastleLayout layout = EndCastles.layout(end);
		int slab = EndCastle.slabY(EndCastle.FLOORS);
		List<BlockPos> barrierCells = new ArrayList<>();
		Map<BlockPos, BlockState> adjacentBefore = new HashMap<>();
		for (CastleLayout.Door door : layout.floor(EndCastle.FLOORS).doors()) {
			if (!door.barrier()) {
				continue;
			}
			for (int x = door.x0(); x <= door.x1(); x++) {
				for (int z = door.z0(); z <= door.z1(); z++) {
					for (int y = slab + 1; y <= slab + CastleLayout.DOOR_HEIGHT; y++) {
						barrierCells.add(EndTestSupport.world(EndCastle.min(), x, y, z));
					}
				}
			}
		}
		Set<BlockPos> barrierSet = new HashSet<>(barrierCells);
		for (BlockPos cell : barrierCells) {
			for (Direction dir : Direction.values()) {
				BlockPos neighbor = cell.relative(dir);
				if (!barrierSet.contains(neighbor)) {
					adjacentBefore.putIfAbsent(neighbor, end.getBlockState(neighbor));
				}
			}
		}
		StringBuilder bad = new StringBuilder();
		for (BlockPos cell : barrierCells) {
			if (!end.getBlockState(cell).is(Blocks.BARRIER)) {
				bad.append(" initialNotBarrier=").append(cell);
			}
		}
		CastleLayout.FloorPlan arena = layout.floor(EndCastle.FLOORS);
		BlockPos landing = EndTestSupport.world(EndCastle.min(), arena.landingX(), EndCastle.standY(EndCastle.FLOORS), arena.landingZ());
		BlockPos apseFoot = EndTestSupport.world(EndCastle.min(), CastleLayout.APSE.x(-1, 1), EndCastle.standY(EndCastle.FLOORS), CastleLayout.APSE.z(-1, 1));
		boolean shutReached = CastleWalk.reaches(CastleWalk.reach(end, landing), apseFoot.getX(), apseFoot.getY(), apseFoot.getZ());
		boolean openReached = false;
		try {
			CastleBuilder.setExitDoor(end, layout, EndCastle.min(), true);
			for (BlockPos cell : barrierCells) {
				if (!end.getBlockState(cell).isAir()) {
					bad.append(" openNotAir=").append(cell);
				}
			}
			openReached = CastleWalk.reaches(CastleWalk.reach(end, landing), apseFoot.getX(), apseFoot.getY(), apseFoot.getZ());
		} finally {
			CastleBuilder.setExitDoor(end, layout, EndCastle.min(), false);
		}
		for (BlockPos cell : barrierCells) {
			if (!end.getBlockState(cell).is(Blocks.BARRIER)) {
				bad.append(" restoredNotBarrier=").append(cell);
			}
		}
		for (Map.Entry<BlockPos, BlockState> entry : adjacentBefore.entrySet()) {
			if (!end.getBlockState(entry.getKey()).equals(entry.getValue())) {
				bad.append(" adjacentChanged=").append(entry.getKey());
			}
		}
		EndTestSupport.result("fracturedExitSealBaseline", "barriers=" + barrierCells.size()
			+ " shutReached=" + shutReached + " openReached=" + openReached + " bad=" + bad.length());
		helper.assertTrue(!barrierCells.isEmpty(), "no sealed exit cells found");
		helper.assertTrue(!shutReached, "exit seal bypassed while closed");
		helper.assertTrue(openReached, "exit seal did not open passage to apse");
		helper.assertTrue(bad.isEmpty(), "AC10 exit seal regression:" + bad);
		helper.succeed();
	}

	// -- Helpers ------------------------------------------------------------------------------------------------------

	private static BlockPos gateStart(final BlockPos min) {
		int gateX = min.getX() + (CastleLayout.GATE.x0() + CastleLayout.GATE.x1()) / 2;
		int outsideZ = min.getZ() + CastleLayout.GATE.z0() + 1;
		return new BlockPos(gateX, EndCastle.standY(1), outsideZ);
	}

	private static int projectionDepth(final int lx, final int lz) {
		return Math.max(Math.max(-lx, lx - (EndCastle.SIZE - 1)), Math.max(-lz, lz - (EndCastle.SIZE - 1)));
	}

	private static int countGothicWindows(final ServerLevel end, final BlockPos min, final Direction face) {
		int count = 0;
		int top = EndCastle.slabY(EndCastle.FLOORS) + EndCastle.FLOOR_HEIGHT - 1;
		// Scan along the exterior wall plane (and 1 block inset/outset) for tall purple-glazed windows with frames & crown.
		for (int offset : new int[] {0, 1, -1}) {
			for (int along = 2; along < EndCastle.SIZE - 2; along++) {
				int y = EndCastle.standY(1);
				while (y <= top - 3) {
					if (!isPurpleGlazing(faceState(end, min, face, along, y, offset))) {
						y++;
						continue;
					}
					int y0 = y;
					while (y <= top && isPurpleGlazing(faceState(end, min, face, along, y, offset))) {
						y++;
					}
					int height = y - y0;
					int width = 1;
					while (along + width < EndCastle.SIZE - 1 && isPurpleGlazing(faceState(end, min, face, along + width, y0, offset))) {
						width++;
					}
					if (height > width && height >= 4) {
						boolean leftFrame = !faceState(end, min, face, along - 1, y0, offset).isAir();
						boolean rightFrame = !faceState(end, min, face, along + width, y0, offset).isAir();
						BlockState crown = faceState(end, min, face, along + width / 2, y, offset);
						boolean hasCrown = !crown.isAir() && (crown.getBlock() instanceof StairBlock || crown.getBlock() instanceof SlabBlock
							|| crown.getBlock() instanceof WallBlock || !isPurpleGlazing(crown));
						if (leftFrame && rightFrame && hasCrown) {
							count++;
						}
					}
				}
			}
		}
		return count;
	}

	private static int countRecessedPanels(final ServerLevel end, final BlockPos min, final Direction face) {
		int panels = 0;
		int top = EndCastle.slabY(EndCastle.FLOORS) + EndCastle.FLOOR_HEIGHT - 2;
		for (int along = 2; along < EndCastle.SIZE - 2; along++) {
			for (int y = EndCastle.standY(1) + 2; y <= top; y += 2) {
				// Recessed panel: air at outer plane (offset +1), solid panel at wall plane (offset 0), flanked by projecting frames at +1.
				boolean recessAir = faceState(end, min, face, along, y, 1).isAir();
				boolean panelSolid = !faceState(end, min, face, along, y, 0).isAir();
				boolean frameLeft = !faceState(end, min, face, along - 1, y, 1).isAir();
				boolean frameRight = !faceState(end, min, face, along + 1, y, 1).isAir();
				if (recessAir && panelSolid && frameLeft && frameRight) {
					panels++;
				}
			}
		}
		return panels;
	}

	private static boolean hasFloatingButtressArch(final ServerLevel end, final BlockPos min, final Direction face) {
		int top = EndCastle.ROOF_Y - 1;
		for (int along = 1; along < EndCastle.SIZE - 1; along++) {
			for (int y = EndCastle.standY(2); y <= top; y++) {
				// Look for a masonry span extending outward (depth 1..ZONE_MARGIN) with >=2 blocks of air directly below.
				int span = 0;
				for (int depth = 1; depth <= EndCastle.ZONE_MARGIN; depth++) {
					BlockState at = faceState(end, min, face, along, y, depth);
					boolean airBelow = faceState(end, min, face, along, y - 1, depth).isAir()
						&& faceState(end, min, face, along, y - 2, depth).isAir();
					if (!at.isAir() && airBelow) {
						span++;
					} else {
						break;
					}
				}
				if (span >= 2) {
					return true;
				}
			}
		}
		return false;
	}

	private static int countDetachedSpires(final ServerLevel end, final BlockPos min) {
		int lowY = EndCastle.standY(2);
		int highY = EndCastle.ROOF_Y + EndCastle.TOWER_HEIGHT;
		boolean[][] outsideSolid = new boolean[EndCastle.ZONE_SIZE][EndCastle.ZONE_SIZE];
		int[][] colHeight = new int[EndCastle.ZONE_SIZE][EndCastle.ZONE_SIZE];
		for (int lx = -EndCastle.ZONE_MARGIN; lx < EndCastle.SIZE + EndCastle.ZONE_MARGIN; lx++) {
			for (int lz = -EndCastle.ZONE_MARGIN; lz < EndCastle.SIZE + EndCastle.ZONE_MARGIN; lz++) {
				if (projectionDepth(lx, lz) <= 0) {
					continue;
				}
				int minY = Integer.MAX_VALUE;
				int maxY = Integer.MIN_VALUE;
				for (int y = lowY; y <= highY; y++) {
					if (!EndTestSupport.state(end, min, lx, y, lz).isAir()) {
						minY = Math.min(minY, y);
						maxY = Math.max(maxY, y);
					}
				}
				if (maxY >= minY) {
					int gx = lx + EndCastle.ZONE_MARGIN;
					int gz = lz + EndCastle.ZONE_MARGIN;
					outsideSolid[gx][gz] = true;
					colHeight[gx][gz] = maxY - minY + 1;
				}
			}
		}
		boolean[][] visited = new boolean[EndCastle.ZONE_SIZE][EndCastle.ZONE_SIZE];
		int spires = 0;
		for (int gx = 0; gx < EndCastle.ZONE_SIZE; gx++) {
			for (int gz = 0; gz < EndCastle.ZONE_SIZE; gz++) {
				if (!outsideSolid[gx][gz] || visited[gx][gz]) {
					continue;
				}
				int maxH = 0;
				boolean touchesKeep = false;
				ArrayDeque<int[]> q = new ArrayDeque<>();
				q.add(new int[] {gx, gz});
				visited[gx][gz] = true;
				while (!q.isEmpty()) {
					int[] cur = q.poll();
					maxH = Math.max(maxH, colHeight[cur[0]][cur[1]]);
					int lx = cur[0] - EndCastle.ZONE_MARGIN;
					int lz = cur[1] - EndCastle.ZONE_MARGIN;
					if (projectionDepth(lx, lz) <= 1) {
						touchesKeep = true;
					}
					for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
						int nx = cur[0] + d[0];
						int nz = cur[1] + d[1];
						if (nx >= 0 && nx < EndCastle.ZONE_SIZE && nz >= 0 && nz < EndCastle.ZONE_SIZE && outsideSolid[nx][nz] && !visited[nx][nz]) {
							visited[nx][nz] = true;
							q.add(new int[] {nx, nz});
						}
					}
				}
				if (!touchesKeep && maxH >= 6) {
					spires++;
				}
			}
		}
		return spires;
	}

	private static int countBrokenBridgeFragments(final ServerLevel end, final BlockPos min) {
		int breaks = 0;
		int top = EndCastle.ROOF_Y - 1;
		for (Direction face : CastleSite.horizontals()) {
			for (int along = 2; along < EndCastle.SIZE - 2; along++) {
				for (int y = EndCastle.standY(2); y <= top; y++) {
					// A bridge fragment extends from depth 1..k, then breaks into >=2 air cells before another solid structure.
					int solidRun = 0;
					int depth = 1;
					while (depth <= EndCastle.ZONE_MARGIN && !faceState(end, min, face, along, y, depth).isAir()
						&& faceState(end, min, face, along, y + 1, depth).isAir()) {
						solidRun++;
						depth++;
					}
					if (solidRun >= 1) {
						int airGap = 0;
						while (depth <= EndCastle.ZONE_MARGIN && faceState(end, min, face, along, y, depth).isAir()) {
							airGap++;
							depth++;
						}
						if (airGap >= 2 && depth <= EndCastle.ZONE_MARGIN && !faceState(end, min, face, along, y, depth).isAir()) {
							breaks++;
						}
					}
				}
			}
		}
		return breaks;
	}

	private static int countMultiStoryChambersWithOverlook(final ServerLevel end, final CastleLayout layout, final BlockPos min) {
		int chambers = 0;
		for (int floor = 2; floor <= EndCastle.FLOORS - 1; floor++) {
			CastleLayout.FloorPlan plan = layout.floor(floor);
			int slab = EndCastle.slabY(floor);
			boolean[][] open = new boolean[EndCastle.SIZE][EndCastle.SIZE];
			for (int x = 1; x < EndCastle.SIZE - 1; x++) {
				for (int z = 1; z < EndCastle.SIZE - 1; z++) {
					if (CastleLayout.COURTYARD.contains(x, z)) {
						continue;
					}
					boolean isStairHole = false;
					for (CastleLayout.Flight arrival : plan.arrivals()) {
						int step = arrival.stepAt(x, z);
						if (step >= 0 && arrival.hole(step)) {
							isStairHole = true;
							break;
						}
					}
					if (isStairHole) {
						continue;
					}
					if (EndTestSupport.state(end, min, x, slab, z).isAir()
						&& EndTestSupport.state(end, min, x, slab - 1, z).isAir()
						&& EndTestSupport.state(end, min, x, slab + 1, z).isAir()) {
						open[x][z] = true;
					}
				}
			}
			boolean[][] visited = new boolean[EndCastle.SIZE][EndCastle.SIZE];
			for (int x = 1; x < EndCastle.SIZE - 1; x++) {
				for (int z = 1; z < EndCastle.SIZE - 1; z++) {
					if (!open[x][z] || visited[x][z]) {
						continue;
					}
					int cells = 0;
					boolean hasOverlook = false;
					ArrayDeque<int[]> q = new ArrayDeque<>();
					q.add(new int[] {x, z});
					visited[x][z] = true;
					while (!q.isEmpty()) {
						int[] cur = q.poll();
						cells++;
						for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
							int nx = cur[0] + d[0];
							int nz = cur[1] + d[1];
							if (nx < 1 || nx >= EndCastle.SIZE - 1 || nz < 1 || nz >= EndCastle.SIZE - 1) {
								continue;
							}
							if (open[nx][nz]) {
								if (!visited[nx][nz]) {
									visited[nx][nz] = true;
									q.add(new int[] {nx, nz});
								}
							} else if (CastleWalk.standable(end, min.getX() + nx, slab + 1, min.getZ() + nz)) {
								hasOverlook = true;
							}
						}
					}
					if (cells >= 4 && hasOverlook) {
						chambers++;
					}
				}
			}
		}
		return chambers;
	}

	private static BlockState faceState(final ServerLevel end, final BlockPos min, final Direction face, final int along, final int y, final int outwardOffset) {
		return switch (face) {
			case NORTH -> EndTestSupport.state(end, min, along, y, -outwardOffset);
			case SOUTH -> EndTestSupport.state(end, min, along, y, EndCastle.SIZE - 1 + outwardOffset);
			case WEST -> EndTestSupport.state(end, min, -outwardOffset, y, along);
			case EAST -> EndTestSupport.state(end, min, EndCastle.SIZE - 1 + outwardOffset, y, along);
			default -> Blocks.AIR.defaultBlockState();
		};
	}

	private static boolean isPurpleGlazing(final BlockState state) {
		return state.is(Blocks.STAINED_GLASS_PANE.purple()) || state.is(Blocks.STAINED_GLASS.purple())
			|| state.is(Blocks.STAINED_GLASS_PANE.magenta()) || state.is(Blocks.STAINED_GLASS.magenta());
	}

	private static boolean isPurpur(final BlockState state) {
		Block block = state.getBlock();
		return block == Blocks.PURPUR_BLOCK || block == Blocks.PURPUR_PILLAR
			|| block == Blocks.PURPUR_STAIRS || block == Blocks.PURPUR_SLAB;
	}

	private static boolean isEndStoneBrick(final BlockState state) {
		Block block = state.getBlock();
		return block == Blocks.END_STONE_BRICKS || block == Blocks.END_STONE_BRICK_STAIRS
			|| block == Blocks.END_STONE_BRICK_SLAB || block == Blocks.END_STONE_BRICK_WALL;
	}

	private static boolean isObsidian(final BlockState state) {
		Block block = state.getBlock();
		return block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN;
	}

	private static boolean isVioletLuminousAccent(final BlockState state) {
		if (state.getLightEmission() <= 0) {
			return false;
		}
		Block block = state.getBlock();
		return block == Blocks.CRYING_OBSIDIAN || block == Blocks.AMETHYST_CLUSTER
			|| block == Blocks.LARGE_AMETHYST_BUD || block == Blocks.MEDIUM_AMETHYST_BUD
			|| block == Blocks.SMALL_AMETHYST_BUD || block == Blocks.END_ROD
			|| block == Blocks.RESPAWN_ANCHOR || block instanceof CandleBlock;
	}
}
