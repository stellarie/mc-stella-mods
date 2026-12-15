package com.stella.end;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Unequal corner towers and projecting exterior towers for the Fractured End Citadel.
 * Varies footprints, projection depths, crown elevations, and fractured tips across multiple floor bands
 * while preserving the 32x32 playable keep and all rooftop combat lanes.
 */
final class CitadelTowers {
	private static final int SIZE = EndCastle.SIZE;
	private static final int DECK = EndCastle.ROOF_Y;

	/** Corner tower top offsets above the rooftop deck: NW, NE, SW, SE (all <= EndCastle.TOWER_HEIGHT). */
	private static final int[][] CORNER_SPECS = {
		{0, 0, 13},
		{SIZE - 3, 0, 11},
		{0, SIZE - 3, 9},
		{SIZE - 3, SIZE - 3, 8}
	};

	private CitadelTowers() {
	}

	static void build(final CastleSite site) {
		cornerTowers(site);
		for (int i = 0; i < CitadelGeometry.PROJECTING_TOWERS.size(); i++) {
			projectingTower(site, CitadelGeometry.PROJECTING_TOWERS.get(i), i);
		}
	}

	/** Replaces the uniform corner pillars with unequal, stepped, fractured corner towers on the 3x3 corner cells. */
	private static void cornerTowers(final CastleSite site) {
		int base = EndCastle.slabY(5) + 1;
		for (int i = 0; i < CORNER_SPECS.length; i++) {
			int ox = CORNER_SPECS[i][0];
			int oz = CORNER_SPECS[i][1];
			int top = DECK + CORNER_SPECS[i][2];
			int outerX = ox == 0 ? ox : ox + 2;
			int outerZ = oz == 0 ? oz : oz + 2;
			for (int y = base; y <= top - 2; y++) {
				boolean band = (y - base) % 5 == 0;
				boolean obsidianBase = y <= base + 2;
				for (int x = ox; x <= ox + 2; x++) {
					for (int z = oz; z <= oz + 2; z++) {
						boolean corner = (x == ox || x == ox + 2) && (z == oz || z == oz + 2);
						BlockState state;
						if (obsidianBase) {
							state = CastleBlocks.OBSIDIAN;
						} else if (corner) {
							state = CastleBlocks.PILLAR;
						} else if (band) {
							state = CastleBlocks.PURPUR;
						} else {
							state = CastleBlocks.BRICKS;
						}
						putSafe(site, x, y, z, state);
					}
				}
			}
			// Fractured crown: stepped slabs and asymmetric spirelets at the top two layers.
			for (int x = ox; x <= ox + 2; x++) {
				for (int z = oz; z <= oz + 2; z++) {
					boolean outer = x == outerX || z == outerZ;
					boolean outerCorner = x == outerX && z == outerZ;
					if (outerCorner) {
						putSafe(site, x, top - 1, z, CastleBlocks.PILLAR);
						putSafe(site, x, top, z, CastleBlocks.PURPUR);
					} else if (outer && ((x + z + i) % 2 == 0)) {
						putSafe(site, x, top - 1, z, CastleBlocks.PURPUR);
						putSafe(site, x, top, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					} else {
						putSafe(site, x, top - 1, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					}
				}
			}
			putSafe(site, ox + 1, top - 1, oz + 1, CastleBlocks.CRYING_OBSIDIAN);
			putSafe(site, ox + 1, top, oz + 1, CastleBlocks.PILLAR);
		}
	}

	/**
	 * Builds a projecting exterior tower with an obsidian base, end-stone-brick core, stepped purpur ribs,
	 * violet luminous accents, and a fractured tip across multiple floor bands.
	 */
	private static void projectingTower(final CastleSite site, final CitadelGeometry.ProjectingTower tower, final int variant) {
		int x0 = tower.x0();
		int x1 = tower.x1();
		int z0 = tower.z0();
		int z1 = tower.z1();
		boolean westSide = x1 < 0;
		int outerX = westSide ? x0 : x1;
		Direction outward = westSide ? Direction.WEST : Direction.EAST;
		int taperStart = Math.max(EndCastle.REST_Y, tower.topY() - 10);

		// Obsidian base plinth (4 blocks tall from baseY).
		int plinthTop = Math.min(tower.baseY() + 3, tower.topY() - 3);
		for (int y = tower.baseY(); y <= plinthTop; y++) {
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					putSafe(site, x, y, z, CastleBlocks.OBSIDIAN);
				}
			}
		}

		// Multi-band shaft: end-stone-brick core, stepped purpur corner ribs, floor-band stringcourses, violet accents.
		int shaftTop = tower.topY() - 3;
		for (int y = plinthTop + 1; y <= shaftTop; y++) {
			int relY = y - EndCastle.BASE_Y;
			boolean floorBand = relY % EndCastle.FLOOR_HEIGHT == 0;
			boolean midAccent = relY % EndCastle.FLOOR_HEIGHT == 8;
			boolean tapered = y >= taperStart && (x1 - x0) >= 3;
			int curX0 = (tapered && westSide) ? x0 + 1 : x0;
			int curX1 = (tapered && !westSide) ? x1 - 1 : x1;
			int curOuterX = westSide ? curX0 : curX1;

			if (y == taperStart && tapered) {
				// Stepped purpur stair shoulder where the upper shaft narrows.
				BlockState shoulder = CastleBlocks.stair(Blocks.PURPUR_STAIRS, outward.getOpposite(), Half.BOTTOM);
				for (int z = z0; z <= z1; z++) {
					putSafe(site, outerX, y, z, shoulder);
				}
			}

			for (int x = curX0; x <= curX1; x++) {
				for (int z = z0; z <= z1; z++) {
					boolean corner = (x == curX0 || x == curX1) && (z == z0 || z == z1);
					boolean outerMid = x == curOuterX && z == (z0 + z1) / 2;
					BlockState state;
					if (corner) {
						state = CastleBlocks.PILLAR;
					} else if (midAccent && outerMid) {
						state = y >= EndCastle.REST_Y ? CastleBlocks.CRYING_OBSIDIAN : CastleBlocks.OBSIDIAN;
					} else if (floorBand) {
						state = CastleBlocks.PURPUR;
					} else {
						state = CastleBlocks.BRICKS;
					}
					putSafe(site, x, y, z, state);
				}
			}
		}

		// Fractured crown and tip (top 3 layers), varied by tower variant.
		boolean tapered = shaftTop + 1 >= taperStart && (x1 - x0) >= 3;
		int cx0 = (tapered && westSide) ? x0 + 1 : x0;
		int cx1 = (tapered && !westSide) ? x1 - 1 : x1;
		int cOuterX = westSide ? cx0 : cx1;
		int crownBase = tower.topY() - 2;
		for (int x = cx0; x <= cx1; x++) {
			for (int z = z0; z <= z1; z++) {
				boolean edge = x == cx0 || x == cx1 || z == z0 || z == z1;
				boolean corner = (x == cx0 || x == cx1) && (z == z0 || z == z1);
				if (edge) {
					putSafe(site, x, crownBase, z, corner ? CastleBlocks.PILLAR : CastleBlocks.PURPUR);
					boolean highTooth = corner && ((x == cOuterX) == (variant % 2 == 0) || (z == z0 && variant < 2));
					if (highTooth) {
						putSafe(site, x, crownBase + 1, z, CastleBlocks.PILLAR);
						putSafe(site, x, crownBase + 2, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					} else if ((x + z + variant) % 2 == 0) {
						putSafe(site, x, crownBase + 1, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					}
				} else {
					putSafe(site, x, crownBase, z, CastleBlocks.BRICKS);
				}
			}
		}
		int midX = (cx0 + cx1) / 2;
		int midZ = (z0 + z1) / 2;
		putSafe(site, midX, crownBase, midZ, crownBase >= EndCastle.REST_Y ? CastleBlocks.CRYING_OBSIDIAN : CastleBlocks.OBSIDIAN);
		putSafe(site, midX, crownBase + 1, midZ, CastleBlocks.BARS);
	}

	private static void putSafe(final CastleSite site, final int x, final int y, final int z, final BlockState state) {
		if (CitadelGeometry.canPlace(site.layout, x, y, z)) {
			site.put(x, y, z, state);
		}
	}
}
