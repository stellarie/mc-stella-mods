package com.stella.end;

import java.util.ArrayDeque;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Carves multi-story interior chambers across consecutive floor bands outside the central courtyard.
 * Each chamber opens a continuous 2x2 void through the intermediate slab with guarded balcony railings,
 * a reachable upper overlook, ribbed ceiling arches, and suspended violet luminous accents.
 */
final class CitadelChambers {
	private static final int SIZE = EndCastle.SIZE;
	private static final int TOP = EndCastle.FLOOR_HEIGHT - 1;
	private static final int MAX_CHAMBERS = 4;

	private CitadelChambers() {
	}

	static void planChambers(final CastleLayout layout) {
		int built = 0;
		for (int floor = 2; floor <= EndCastle.FLOORS - 1 && built < MAX_CHAMBERS; floor++) {
			int[] origin = findChamberOrigin(layout, floor);
			if (origin != null) {
				CastleLayout.FloorPlan upper = layout.floor(floor);
				for (int dx = 0; dx <= 1; dx++) {
					for (int dz = 0; dz <= 1; dz++) {
						upper.openChamberVoid(origin[0] + dx, origin[1] + dz);
					}
				}
				layout.addChamber(floor, origin[0], origin[1]);
				built++;
			}
		}
	}

	static void build(final CastleSite site) {
		for (int[] chamber : site.layout.chambers()) {
			carveChamber(site, chamber[0], chamber[1], chamber[2]);
		}
	}

	private static int[] findChamberOrigin(final CastleLayout layout, final int floor) {
		CastleLayout.FloorPlan upper = layout.floor(floor);
		CastleLayout.FloorPlan lower = layout.floor(floor - 1);
		int slab = EndCastle.slabY(floor);
		for (int x0 = 2; x0 <= SIZE - 4; x0++) {
			for (int z0 = 2; z0 <= SIZE - 4; z0++) {
				if (canCarve(layout, upper, lower, slab, x0, z0)) {
					return new int[] {x0, z0};
				}
			}
		}
		return null;
	}

	private static boolean canCarve(
		final CastleLayout layout, final CastleLayout.FloorPlan upper,
		final CastleLayout.FloorPlan lower, final int slab, final int x0, final int z0
	) {
		if (upper.spawnCells().size() <= 16) {
			return false;
		}
		for (int dx = 0; dx <= 1; dx++) {
			for (int dz = 0; dz <= 1; dz++) {
				int x = x0 + dx;
				int z = z0 + dz;
				if (CastleLayout.COURTYARD.contains(x, z)) {
					return false;
				}
				if (upper.kind(x, z) != CastleLayout.OPEN || upper.stairAt(x, z)
					|| lower.kind(x, z) != CastleLayout.OPEN || lower.stairAt(x, z)) {
					return false;
				}
				if (isChamberCellBlocked(upper, x, z) || isChamberCellBlocked(lower, x, z)) {
					return false;
				}
				if (isStructuralProtected(layout, x, slab, z)
					|| isStructuralProtected(layout, x, slab - 1, z)
					|| isStructuralProtected(layout, x, slab + 1, z)) {
					return false;
				}
			}
		}
		// Verify that carving the 2x2 leaves all adjacent open cells on the upper floor mutually connected
		// around the 1-cell border ring, and provides at least two standable overlook cells.
		int standableOverlooks = 0;
		int borderOpenCount = 0;
		int startBx = -1;
		int startBz = -1;
		boolean[][] passable = new boolean[4][4];
		for (int bx = x0 - 1; bx <= x0 + 2; bx++) {
			for (int bz = z0 - 1; bz <= z0 + 2; bz++) {
				boolean inside = bx >= x0 && bx <= x0 + 1 && bz >= z0 && bz <= z0 + 1;
				if (inside) {
					continue;
				}
				if (bx <= 0 || bx >= SIZE - 1 || bz <= 0 || bz >= SIZE - 1) {
					continue;
				}
				boolean open = upper.kind(bx, bz) == CastleLayout.OPEN && !upper.stairAt(bx, bz);
				if (open) {
					passable[bx - (x0 - 1)][bz - (z0 - 1)] = true;
					borderOpenCount++;
					if (startBx < 0) {
						startBx = bx - (x0 - 1);
						startBz = bz - (z0 - 1);
					}
				}
				boolean edgeAdjacent = (bx >= x0 && bx <= x0 + 1) || (bz >= z0 && bz <= z0 + 1);
				if (open && edgeAdjacent && !isChamberCellBlocked(upper, bx, bz)) {
					standableOverlooks++;
				}
			}
		}
		if (standableOverlooks < 2 || startBx < 0) {
			return false;
		}
		boolean[][] seen = new boolean[4][4];
		ArrayDeque<int[]> q = new ArrayDeque<>();
		q.add(new int[] {startBx, startBz});
		seen[startBx][startBz] = true;
		int reached = 0;
		while (!q.isEmpty()) {
			int[] cur = q.poll();
			reached++;
			for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
				int nx = cur[0] + d[0];
				int nz = cur[1] + d[1];
				if (nx >= 0 && nx < 4 && nz >= 0 && nz < 4 && passable[nx][nz] && !seen[nx][nz]) {
					seen[nx][nz] = true;
					q.add(new int[] {nx, nz});
				}
			}
		}
		return reached == borderOpenCount;
	}

	private static void carveChamber(final CastleSite site, final int floor, final int x0, final int z0) {
		CastleLayout layout = site.layout;
		CastleLayout.FloorPlan upper = layout.floor(floor);
		int slab = EndCastle.slabY(floor);
		int ceiling = slab + TOP;

		// 1. Open the continuous 2x2 vertical volume across the intermediate slab.
		for (int dx = 0; dx <= 1; dx++) {
			for (int dz = 0; dz <= 1; dz++) {
				int x = x0 + dx;
				int z = z0 + dz;
				for (int y = slab - 1; y <= slab + 2; y++) {
					site.put(x, y, z, CastleBlocks.AIR);
				}
			}
		}

		// 2. Guarded balcony balustrades on sides where an outer walking ring exists, leaving at least one open overlook.
		Direction overlookSide = pickOverlookSide(site, slab, x0, z0);
		for (Direction side : CastleSite.horizontals()) {
			if (side == overlookSide) {
				continue;
			}
			for (int i = 0; i <= 1; i++) {
				int sx = sideX(x0, side, i);
				int sz = sideZ(z0, side, i);
				int ox = sx + side.getStepX();
				int oz = sz + side.getStepZ();
				if (ox > 0 && ox < SIZE - 1 && oz > 0 && oz < SIZE - 1
					&& upper.kind(ox, oz) == CastleLayout.OPEN
					&& CitadelGeometry.canPlace(layout, sx, slab + 1, sz)
					&& site.get(sx, slab + 1, sz).isAir()) {
					site.putShaped(sx, slab + 1, sz, CastleBlocks.BRICK_WALL);
				}
			}
		}

		// 3. Ribbed ceiling arches framing the chamber high overhead.
		BlockState archSlab = CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.TOP);
		placeIfClear(site, layout, x0, ceiling, z0 - 1, archSlab);
		placeIfClear(site, layout, x0 + 1, ceiling, z0 - 1, archSlab);
		placeIfClear(site, layout, x0, ceiling, z0 + 2, archSlab);
		placeIfClear(site, layout, x0 + 1, ceiling, z0 + 2, archSlab);
		placeIfClear(site, layout, x0 - 1, ceiling, z0, archSlab);
		placeIfClear(site, layout, x0 - 1, ceiling, z0 + 1, archSlab);
		placeIfClear(site, layout, x0 + 2, ceiling, z0, archSlab);
		placeIfClear(site, layout, x0 + 2, ceiling, z0 + 1, archSlab);

		// 4. Suspended dark-obsidian pendant hanging from the upper ceiling into the chamber void.
		if (CitadelGeometry.canPlace(layout, x0, ceiling, z0)
			&& CitadelGeometry.canPlace(layout, x0, ceiling - 1, z0)
			&& CitadelGeometry.canPlace(layout, x0, ceiling - 2, z0)
			&& CitadelGeometry.canPlace(layout, x0, ceiling - 3, z0)) {
			site.putShaped(x0, ceiling, z0, CastleBlocks.CHAIN);
			site.putShaped(x0, ceiling - 1, z0, CastleBlocks.CHAIN);
			site.put(x0, ceiling - 2, z0, CastleBlocks.OBSIDIAN);
			site.put(x0, ceiling - 3, z0, CastleBlocks.BARS);
		}
	}

	private static boolean isChamberCellBlocked(final CastleLayout.FloorPlan plan, final int x, final int z) {
		if (!CitadelGeometry.inKeep(x, z)) {
			return true;
		}
		if (plan.stairAt(x, z) || plan.kind(x, z) == CastleLayout.DOOR) {
			return true;
		}
		if (Math.abs(x - plan.landingX()) <= 1 && Math.abs(z - plan.landingZ()) <= 1) {
			return true;
		}
		for (CastleLayout.Flight flight : plan.ups()) {
			if (isFlightFootOrLanding(flight, x, z)) {
				return true;
			}
		}
		for (CastleLayout.Flight flight : plan.arrivals()) {
			if (isFlightFootOrLanding(flight, x, z)) {
				return true;
			}
		}
		for (CastleLayout.Chest chest : plan.chests()) {
			if ((chest.x() == x && chest.z() == z) || (chest.partnerX() == x && chest.partnerZ() == z)) {
				return true;
			}
			int fx = chest.facing().getStepX();
			int fz = chest.facing().getStepZ();
			if ((chest.x() + fx == x && chest.z() + fz == z) || (chest.partnerX() + fx == x && chest.partnerZ() + fz == z)) {
				return true;
			}
		}
		for (CastleLayout.Candle candle : plan.candles()) {
			if (candle.x() == x && candle.z() == z) {
				return true;
			}
		}
		for (CastleLayout.Ledge ledge : plan.ledges()) {
			for (int i = 0; i <= ledge.length(); i++) {
				if ((ledge.x(i) == x && ledge.z(i) == z) || (ledge.openX(i) == x && ledge.openZ(i) == z)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean isFlightFootOrLanding(final CastleLayout.Flight flight, final int x, final int z) {
		for (int k : new int[] {-1, CastleLayout.Flight.STEPS}) {
			for (int lane = 0; lane < CastleLayout.Flight.WIDTH; lane++) {
				if (flight.x(k, lane) == x && flight.z(k, lane) == z) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean isStructuralProtected(final CastleLayout layout, final int x, final int y, final int z) {
		return !CitadelGeometry.inBounds(x, y, z)
			|| CitadelGeometry.isEntranceProtected(x, y, z)
			|| CitadelGeometry.isTriggerProtected(x, y, z)
			|| CitadelGeometry.isExitDoorProtected(layout, x, y, z)
			|| CitadelGeometry.isRoofLaneOrPortalProtected(x, y, z)
			|| CitadelGeometry.isHatchProtected(layout, x, y, z);
	}

	private static Direction pickOverlookSide(final CastleSite site, final int slab, final int x0, final int z0) {
		Direction best = Direction.SOUTH;
		int bestCount = -1;
		for (Direction side : CastleSite.horizontals()) {
			int standable = 0;
			for (int i = 0; i <= 1; i++) {
				int sx = sideX(x0, side, i);
				int sz = sideZ(z0, side, i);
				if (site.get(sx, slab + 1, sz).isAir()
					&& site.get(sx, slab + 2, sz).isAir()
					&& !site.get(sx, slab, sz).isAir()) {
					standable++;
				}
			}
			if (standable > bestCount) {
				bestCount = standable;
				best = side;
			}
		}
		return best;
	}

	private static int sideX(final int x0, final Direction side, final int i) {
		return switch (side) {
			case WEST -> x0 - 1;
			case EAST -> x0 + 2;
			default -> x0 + i;
		};
	}

	private static int sideZ(final int z0, final Direction side, final int i) {
		return switch (side) {
			case NORTH -> z0 - 1;
			case SOUTH -> z0 + 2;
			default -> z0 + i;
		};
	}

	private static void placeIfClear(final CastleSite site, final CastleLayout layout, final int x, final int y, final int z, final BlockState state) {
		if (CitadelGeometry.canPlace(layout, x, y, z) && site.get(x, y, z).isAir()) {
			site.put(x, y, z, state);
		}
	}
}
