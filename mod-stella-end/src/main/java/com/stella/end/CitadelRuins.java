package com.stella.end;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Detached floating spires and ruined exterior bridge fragments for the Fractured End Citadel.
 * Spires float in reserved exterior space with tapered obsidian roots, fractured purpur crowns,
 * and violet light sources. Ruined bridge fragments extend outward across measurable air gaps
 * without creating any continuous path around progression gates.
 */
final class CitadelRuins {
	private static final int SIZE = EndCastle.SIZE;
	private static final int BRIDGE_STUB_DEPTH = 2;
	private static final int BRIDGE_GAP = 3;
	private static final int BRIDGE_FRAGMENT_DEPTH = 2;

	private record BridgeFragment(Direction face, int alongStart, int width, int y) {
	}

	/**
	 * Ruined bridge fragments positioned near the detached spires, clear of the south entrance,
	 * projecting towers, facade windows, floating buttresses, and rooftop combat lanes.
	 */
	private static final BridgeFragment[] BRIDGE_FRAGMENTS = {
		new BridgeFragment(Direction.NORTH, 2, 2, EndCastle.slabY(3)),
		new BridgeFragment(Direction.NORTH, 28, 2, EndCastle.slabY(4)),
		new BridgeFragment(Direction.SOUTH, 2, 2, EndCastle.slabY(3))
	};

	private CitadelRuins() {
	}

	static void build(final CastleSite site) {
		for (int i = 0; i < CitadelGeometry.DETACHED_SPIRES.size(); i++) {
			detachedSpire(site, CitadelGeometry.DETACHED_SPIRES.get(i), i);
		}
		for (BridgeFragment fragment : BRIDGE_FRAGMENTS) {
			ruinedBridge(site, fragment);
		}
	}

	/**
	 * Builds a detached floating spire with a tapered obsidian root, banded purpur and end-stone-brick
	 * shaft, fractured purpur crown, and violet luminous accents.
	 */
	private static void detachedSpire(final CastleSite site, final CitadelGeometry.DetachedSpire spire, final int variant) {
		int x0 = spire.x0();
		int x1 = spire.x1();
		int z0 = spire.z0();
		int z1 = spire.z1();
		int cx = (x0 + x1) / 2;
		int cz = (z0 + z1) / 2;
		int baseY = spire.baseY();
		int topY = spire.topY();

		// Tapered obsidian root (baseY to baseY + 5).
		putSafe(site, cx, baseY, cz, CastleBlocks.OBSIDIAN);
		for (int y = baseY + 1; y <= baseY + 2; y++) {
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					if (x == cx || z == cz) {
						putSafe(site, x, y, z, CastleBlocks.OBSIDIAN);
					}
				}
			}
		}
		for (int y = baseY + 3; y <= baseY + 5; y++) {
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					putSafe(site, x, y, z, CastleBlocks.OBSIDIAN);
				}
			}
		}

		// Banded shaft (baseY + 6 to topY - 5).
		int shaftTop = topY - 5;
		for (int y = baseY + 6; y <= shaftTop; y++) {
			int relY = y - EndCastle.BASE_Y;
			boolean floorBand = relY % EndCastle.FLOOR_HEIGHT == 0;
			boolean midAccent = relY % EndCastle.FLOOR_HEIGHT == 8;
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
					boolean center = x == cx && z == cz;
					BlockState state;
					if (corner) {
						state = CastleBlocks.PILLAR;
					} else if (midAccent) {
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

		// Fractured purpur crown and violet light sources (topY - 4 to topY).
		int crownBase = topY - 4;
		for (int x = x0; x <= x1; x++) {
			for (int z = z0; z <= z1; z++) {
				boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
				boolean center = x == cx && z == cz;
				putSafe(site, x, crownBase, z, center && crownBase >= EndCastle.REST_Y ? CastleBlocks.CRYING_OBSIDIAN : CastleBlocks.PURPUR);

				if (corner) {
					boolean highTooth = ((x == x0) == (variant % 2 == 0)) || (z == z0 && variant < 2);
					putSafe(site, x, crownBase + 1, z, CastleBlocks.PILLAR);
					if (highTooth) {
						putSafe(site, x, crownBase + 2, z, CastleBlocks.PILLAR);
						putSafe(site, x, crownBase + 3, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					} else {
						putSafe(site, x, crownBase + 2, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					}
				} else if (!center) {
					if ((x + z + variant) % 2 == 0) {
						putSafe(site, x, crownBase + 1, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					} else {
						putSafe(site, x, crownBase + 1, z, CastleBlocks.slab(Blocks.PURPUR_SLAB, SlabType.BOTTOM));
					}
				}
			}
		}
		putSafe(site, cx, crownBase + 1, cz, CastleBlocks.OBSIDIAN);
		putSafe(site, cx, crownBase + 2, cz, crownBase + 2 >= EndCastle.REST_Y ? CastleBlocks.CRYING_OBSIDIAN : CastleBlocks.OBSIDIAN);
		putSafe(site, cx, crownBase + 3, cz, CastleBlocks.BARS);
	}

	/**
	 * Builds a ruined bridge stub extending from the keep wall, followed by a clear air gap,
	 * then a detached outer bridge fragment floating toward the nearby spire.
	 */
	private static void ruinedBridge(final CastleSite site, final BridgeFragment fragment) {
		Direction face = fragment.face();
		int y = fragment.y();
		int gapStart = BRIDGE_STUB_DEPTH + 1;
		int gapEnd = BRIDGE_STUB_DEPTH + BRIDGE_GAP;
		int outerStart = gapEnd + 1;
		int outerEnd = outerStart + BRIDGE_FRAGMENT_DEPTH - 1;

		for (int i = 0; i < fragment.width(); i++) {
			int along = fragment.alongStart() + i;

			// Keep-side stub (depth 1..BRIDGE_STUB_DEPTH) with clear headroom above.
			for (int depth = 1; depth <= BRIDGE_STUB_DEPTH; depth++) {
				int x = faceX(face, along, depth);
				int z = faceZ(face, along, depth);
				putSafe(site, x, y, z, depth == 1 ? CastleBlocks.PURPUR : CastleBlocks.BRICKS);
				putSafe(site, x, y + 1, z, CastleBlocks.AIR);
				putSafe(site, x, y + 2, z, CastleBlocks.AIR);
				if (depth == 1) {
					putSafe(site, x, y - 1, z, CastleBlocks.stair(Blocks.PURPUR_STAIRS, face.getOpposite(), Half.TOP));
				}
			}

			// Explicit air gap (depth gapStart..gapEnd) preventing any continuous walkable bridge.
			for (int depth = gapStart; depth <= gapEnd; depth++) {
				int x = faceX(face, along, depth);
				int z = faceZ(face, along, depth);
				putSafe(site, x, y - 1, z, CastleBlocks.AIR);
				putSafe(site, x, y, z, CastleBlocks.AIR);
				putSafe(site, x, y + 1, z, CastleBlocks.AIR);
				putSafe(site, x, y + 2, z, CastleBlocks.AIR);
			}

			// Detached outer bridge fragment (depth outerStart..outerEnd) with obsidian underside.
			for (int depth = outerStart; depth <= outerEnd; depth++) {
				int x = faceX(face, along, depth);
				int z = faceZ(face, along, depth);
				BlockState deck = (depth == outerStart && i == 0) ? CastleBlocks.OBSIDIAN : CastleBlocks.PURPUR;
				putSafe(site, x, y, z, deck);
				putSafe(site, x, y + 1, z, CastleBlocks.AIR);
				if (depth == outerStart) {
					putSafe(site, x, y - 1, z, CastleBlocks.OBSIDIAN);
				}
			}
		}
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
}
