package com.stella.end;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Exterior facade architecture for the Fractured End Citadel: tall pointed Gothic windows with purple glazing,
 * vertical mullions, projecting purpur frames, recessed end-stone-brick panels, floating buttress arches over
 * unobstructed air gaps, and violet luminous accents on the upper buttress crowns.
 */
final class CitadelFacade {
	private static final int SIZE = EndCastle.SIZE;
	private static final int WINDOW_HEIGHT = 5;
	private static final int BUTTRESS_DEPTH = 4;

	private static final int[] NORTH_BUTTRESSES = {10, 21};
	private static final int[] SOUTH_BUTTRESSES = {8, 23};
	private static final int[] SIDE_BUTTRESSES = {13, 18};

	private CitadelFacade() {
	}

	static void build(final CastleSite site) {
		for (int floor = 1; floor <= 5; floor++) {
			CastleLayout.FloorPlan plan = site.layout.floor(floor);
			int slab = EndCastle.slabY(floor);
			for (Direction face : CastleSite.horizontals()) {
				if (floor == 5 && (face == Direction.WEST || face == Direction.EAST)) {
					continue;
				}
				facadeBand(site, plan, face, slab);
			}
		}
		for (Direction face : CastleSite.horizontals()) {
			int[] positions = switch (face) {
				case NORTH -> NORTH_BUTTRESSES;
				case SOUTH -> SOUTH_BUTTRESSES;
				default -> SIDE_BUTTRESSES;
			};
			for (int along : positions) {
				floatingButtress(site, face, along);
			}
		}
	}

	/** Places alternating tall Gothic windows and recessed end-stone-brick panels along one exterior elevation. */
	private static void facadeBand(final CastleSite site, final CastleLayout.FloorPlan plan, final Direction face, final int slab) {
		int lo = plan.number() == 5 ? 9 : 4;
		int hi = plan.number() == 5 ? SIZE - 10 : SIZE - 5;
		int bay = 0;
		for (int center = lo + 2; center <= hi - 2; center += 5) {
			if (bay % 2 == 0) {
				if (!gothicWindow(site, plan, face, center, slab)) {
					recessedPanel(site, plan, face, center, slab);
				}
			} else {
				recessedPanel(site, plan, face, center, slab);
			}
			bay++;
		}
	}

	/**
	 * Builds a 3-wide tall pointed Gothic window on the exterior wall plane (offset 0) with a central vertical
	 * mullion, purple/magenta glazing, stepped purpur arch crown, and projecting purpur frame at offset +1.
	 */
	private static boolean gothicWindow(
		final CastleSite site, final CastleLayout.FloorPlan plan, final Direction face, final int center, final int slab
	) {
		int y0 = slab + 3;
		int yTop = y0 + WINDOW_HEIGHT;
		for (int d = -2; d <= 2; d++) {
			int along = center + d;
			int wx = faceX(face, along, 0);
			int wz = faceZ(face, along, 0);
			if (!CitadelGeometry.inKeep(wx, wz) || plan.kind(wx, wz) != CastleLayout.WALL) {
				return false;
			}
			if (plan.number() >= 5 && CastleKeep.towerCell(wx, wz)) {
				return false;
			}
			int ox = faceX(face, along, 1);
			int oz = faceZ(face, along, 1);
			if (inTowerOrSpire(ox, oz) || !CitadelGeometry.canPlace(site.layout, ox, y0, oz)) {
				return false;
			}
		}

		// Projecting purpur sill below the opening.
		BlockState sill = CastleBlocks.stair(Blocks.PURPUR_STAIRS, face.getOpposite(), Half.TOP);
		for (int d = -1; d <= 1; d++) {
			putSafe(site, faceX(face, center + d, 1), y0 - 1, faceZ(face, center + d, 1), sill);
		}

		// Left and right purple-glazed lancets (width 1, height 5 > width) and central iron-bar mullion.
		for (int y = y0; y < yTop; y++) {
			putShapedSafe(site, faceX(face, center - 1, 0), y, faceZ(face, center - 1, 0), CastleBlocks.STAINED_PANE);
			putShapedSafe(site, faceX(face, center + 1, 0), y, faceZ(face, center + 1, 0), CastleBlocks.STAINED_PANE);
			BlockState mid = y < yTop - 1 ? CastleBlocks.BARS : CastleBlocks.STAINED_PANE;
			putShapedSafe(site, faceX(face, center, 0), y, faceZ(face, center, 0), mid);
			for (int d = -1; d <= 1; d++) {
				putSafe(site, faceX(face, center + d, 1), y, faceZ(face, center + d, 1), CastleBlocks.AIR);
			}
		}

		// Pointed Gothic arch crown on the wall plane.
		Direction leftDir = face.getCounterClockWise();
		Direction rightDir = face.getClockWise();
		BlockState archSlab = CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.TOP);
		putSafe(site, faceX(face, center - 1, 0), yTop, faceZ(face, center - 1, 0), archSlab);
		putShapedSafe(site, faceX(face, center, 0), yTop, faceZ(face, center, 0), CastleBlocks.STAINED_PANE);
		putSafe(site, faceX(face, center + 1, 0), yTop, faceZ(face, center + 1, 0), archSlab);
		putSafe(site, faceX(face, center, 0), yTop + 1, faceZ(face, center, 0), CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.TOP));

		// Projecting vertical purpur frames at offset +1 flanking the window, with a stepped hood molding.
		for (int y = y0 - 1; y <= yTop; y++) {
			putSafe(site, faceX(face, center - 2, 1), y, faceZ(face, center - 2, 1), CastleBlocks.PILLAR);
			putSafe(site, faceX(face, center + 2, 1), y, faceZ(face, center + 2, 1), CastleBlocks.PILLAR);
		}
		putSafe(site, faceX(face, center - 1, 1), yTop + 1, faceZ(face, center - 1, 1), CastleBlocks.stair(Blocks.PURPUR_STAIRS, rightDir, Half.BOTTOM));
		putSafe(site, faceX(face, center + 1, 1), yTop + 1, faceZ(face, center + 1, 1), CastleBlocks.stair(Blocks.PURPUR_STAIRS, leftDir, Half.BOTTOM));
		putSafe(site, faceX(face, center, 1), yTop + 2, faceZ(face, center, 1), CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
		return true;
	}

	/**
	 * Builds a recessed end-stone-brick panel at offset 0 flanked by projecting purpur pillars at offset +1,
	 * leaving air at offset +1 directly in front of the panel for clear architectural relief.
	 */
	private static void recessedPanel(
		final CastleSite site, final CastleLayout.FloorPlan plan, final Direction face, final int center, final int slab
	) {
		for (int d = -1; d <= 1; d++) {
			int along = center + d;
			int wx = faceX(face, along, 0);
			int wz = faceZ(face, along, 0);
			if (!CitadelGeometry.inKeep(wx, wz) || plan.kind(wx, wz) != CastleLayout.WALL) {
				return;
			}
			if (plan.number() >= 5 && CastleKeep.towerCell(wx, wz)) {
				return;
			}
			int ox = faceX(face, along, 1);
			int oz = faceZ(face, along, 1);
			if (inTowerOrSpire(ox, oz)) {
				return;
			}
		}
		int y0 = slab + 2;
		int y1 = slab + 9;
		for (int y = y0; y <= y1; y++) {
			putSafe(site, faceX(face, center, 0), y, faceZ(face, center, 0), CastleBlocks.BRICKS);
			putSafe(site, faceX(face, center, 1), y, faceZ(face, center, 1), CastleBlocks.AIR);
			putSafe(site, faceX(face, center - 1, 1), y, faceZ(face, center - 1, 1), CastleBlocks.PILLAR);
			putSafe(site, faceX(face, center + 1, 1), y, faceZ(face, center + 1, 1), CastleBlocks.PILLAR);
		}
		putSafe(site, faceX(face, center, 1), y1 + 1, faceZ(face, center, 1), CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.TOP));
		putSafe(site, faceX(face, center - 1, 1), y1 + 1, faceZ(face, center - 1, 1), CastleBlocks.PURPUR);
		putSafe(site, faceX(face, center + 1, 1), y1 + 1, faceZ(face, center + 1, 1), CastleBlocks.PURPUR);
	}

	/**
	 * Builds a grounded outer buttress pier at depth 4 with two flying masonry arches spanning depths 1..3
	 * over unobstructed air gaps, crowned with crying obsidian above the six-floor light-scan ceiling.
	 */
	private static void floatingButtress(final CastleSite site, final Direction face, final int along) {
		int pierX = faceX(face, along, BUTTRESS_DEPTH);
		int pierZ = faceZ(face, along, BUTTRESS_DEPTH);
		if (inTowerOrSpire(pierX, pierZ) || !CitadelGeometry.inZone(pierX, pierZ)) {
			return;
		}

		// Grounded outer pier: obsidian plinth, end-stone-brick / purpur shaft, and luminous crying-obsidian crown at REST_Y + 1.
		for (int y = EndCastle.BASE_Y; y <= EndCastle.REST_Y; y++) {
			BlockState state;
			if (y <= EndCastle.BASE_Y + 3) {
				state = CastleBlocks.OBSIDIAN;
			} else if ((y - EndCastle.BASE_Y) % EndCastle.FLOOR_HEIGHT == 0) {
				state = CastleBlocks.PURPUR;
			} else if (y % 2 == 0) {
				state = CastleBlocks.PILLAR;
			} else {
				state = CastleBlocks.BRICKS;
			}
			putSafe(site, pierX, y, pierZ, state);
		}
		putSafe(site, pierX, EndCastle.REST_Y + 1, pierZ, CastleBlocks.CRYING_OBSIDIAN);
		putSafe(site, pierX, EndCastle.REST_Y + 2, pierZ, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));

		// Two flying buttress arches with continuous masonry across depth 1..3 and >=2 blocks of air directly below.
		int[] archYs = {EndCastle.slabY(3) + 6, EndCastle.slabY(5) + 6};
		for (int archY : archYs) {
			for (int depth = 1; depth < BUTTRESS_DEPTH; depth++) {
				int x = faceX(face, along, depth);
				int z = faceZ(face, along, depth);
				if (inTowerOrSpire(x, z)) {
					continue;
				}
				putSafe(site, x, archY - 2, z, CastleBlocks.AIR);
				putSafe(site, x, archY - 1, z, CastleBlocks.AIR);
				BlockState span = depth == 2 ? CastleBlocks.BRICKS : CastleBlocks.PURPUR;
				putSafe(site, x, archY, z, span);
				BlockState coping = depth == 1
					? CastleBlocks.stair(Blocks.PURPUR_STAIRS, face.getOpposite(), Half.BOTTOM)
					: depth == 2
						? CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM)
						: CastleBlocks.stair(Blocks.PURPUR_STAIRS, face, Half.BOTTOM);
				putSafe(site, x, archY + 1, z, coping);
			}
		}
	}

	private static boolean inTowerOrSpire(final int x, final int z) {
		for (CitadelGeometry.ProjectingTower tower : CitadelGeometry.PROJECTING_TOWERS) {
			if (x >= tower.x0() && x <= tower.x1() && z >= tower.z0() && z <= tower.z1()) {
				return true;
			}
		}
		for (CitadelGeometry.DetachedSpire spire : CitadelGeometry.DETACHED_SPIRES) {
			if (x >= spire.x0() && x <= spire.x1() && z >= spire.z0() && z <= spire.z1()) {
				return true;
			}
		}
		return false;
	}

	private static int faceX(final Direction face, final int along, final int outwardOffset) {
		return switch (face) {
			case NORTH, SOUTH -> along;
			case WEST -> -outwardOffset;
			case EAST -> SIZE - 1 + outwardOffset;
			default -> along;
		};
	}

	private static int faceZ(final Direction face, final int along, final int outwardOffset) {
		return switch (face) {
			case NORTH -> -outwardOffset;
			case SOUTH -> SIZE - 1 + outwardOffset;
			case WEST, EAST -> along;
			default -> along;
		};
	}

	private static void putSafe(final CastleSite site, final int x, final int y, final int z, final BlockState state) {
		if (CitadelGeometry.canPlace(site.layout, x, y, z)) {
			site.put(x, y, z, state);
		}
	}

	private static void putShapedSafe(final CastleSite site, final int x, final int y, final int z, final BlockState state) {
		if (CitadelGeometry.canPlace(site.layout, x, y, z)) {
			site.putShaped(x, y, z, state);
		}
	}
}
