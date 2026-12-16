package com.stella.end;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/** The shell of the keep: the slabs, the walls with their doorways, and the flights between the floors. */
final class CastleKeep {
	private static final int SIZE = EndCastle.SIZE;
	private static final int TOP = EndCastle.FLOOR_HEIGHT - 1;

	private CastleKeep() {
	}

	static void build(final CastleSite site) {
		slabs(site);
		for (int floor = 1; floor <= EndCastle.FLOORS; floor++) {
			walls(site, site.layout.floor(floor));
		}
		for (int floor = 1; floor <= EndCastle.FLOORS; floor++) {
			for (CastleLayout.Flight flight : site.layout.floor(floor).ups()) {
				flight(site, flight, EndCastle.slabY(floor));
			}
		}
		steppedSilhouette(site);
	}

	static boolean onEdge(final int x, final int z) {
		return x == 0 || z == 0 || x == SIZE - 1 || z == SIZE - 1;
	}

	static boolean onCorner(final int x, final int z) {
		return (x == 0 || x == SIZE - 1) && (z == 0 || z == SIZE - 1);
	}

	/** A cell of one of the four corner pillars that run from the floor 5 slab to the top of the towers. */
	static boolean towerCell(final int x, final int z) {
		return (x <= 2 || x >= SIZE - 3) && (z <= 2 || z >= SIZE - 3);
	}

	/** Every slab, the rest level's too: whole, then opened where a courtyard or a stair head passes through. */
	private static void slabs(final CastleSite site) {
		for (int floor = 1; floor <= EndCastle.FLOORS; floor++) {
			site.fill(0, EndCastle.slabY(floor), 0, SIZE - 1, EndCastle.slabY(floor), SIZE - 1, CastleBlocks.BRICKS);
		}
		site.fill(0, EndCastle.REST_Y, 0, SIZE - 1, EndCastle.REST_Y, SIZE - 1, CastleBlocks.BRICKS);
		for (int floor = 1; floor <= EndCastle.FLOORS; floor++) {
			CastleLayout.FloorPlan plan = site.layout.floor(floor);
			int slab = EndCastle.slabY(floor);
			for (int x = 0; x < SIZE; x++) {
				for (int z = 0; z < SIZE; z++) {
					if (plan.kind(x, z) == CastleLayout.VOID) {
						site.put(x, slab, z, CastleBlocks.AIR);
					}
				}
			}
			for (CastleLayout.Flight arrival : plan.arrivals()) {
				opening(site, arrival, slab);
			}
		}
		opening(site, CastleLayout.APSE, EndCastle.REST_Y);
	}

	/** Opens the slab over the high steps of a flight. */
	static void opening(final CastleSite site, final CastleLayout.Flight flight, final int slab) {
		for (int k = 0; k < CastleLayout.Flight.STEPS; k++) {
			if (flight.hole(k)) {
				for (int lane = 0; lane < CastleLayout.Flight.WIDTH; lane++) {
					site.put(flight.x(k, lane), slab, flight.z(k, lane), CastleBlocks.AIR);
				}
			}
		}
	}

	private static BlockState wallState(final int floor, final int x, final int y, final int z) {
		int relY = Math.floorMod(y - EndCastle.BASE_Y, EndCastle.FLOOR_HEIGHT);
		if (floor == EndCastle.FLOORS) {
			boolean hall = x == CastleLayout.HALL.x0() || x == CastleLayout.HALL.x1() || z == CastleLayout.HALL.z0() || z == CastleLayout.HALL.z1();
			if (relY == 1 || relY == TOP) {
				return CastleBlocks.trim(x, z);
			}
			return hall ? CastleBlocks.masonry(x, y, z) : CastleBlocks.DEEPSLATE_BRICKS;
		}
		if (onCorner(x, z) && floor <= 4) {
			return CastleBlocks.BASALT_PILLAR;
		}
		if (onEdge(x, z)) {
			if (relY == 1 || relY == TOP) {
				return CastleBlocks.trim(x, z);
			}
			return CastleBlocks.masonry(x, y, z);
		}
		return relY == 1 ? CastleBlocks.POLISHED_BLACKSTONE : CastleBlocks.masonry(x, y, z);
	}

	/** Every wall and doorway of a floor, a lintel over each doorway and a barrier in the sealed one. */
	private static void walls(final CastleSite site, final CastleLayout.FloorPlan plan) {
		int slab = EndCastle.slabY(plan.number());
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				byte kind = plan.kind(x, z);
				if ((kind != CastleLayout.WALL && kind != CastleLayout.DOOR) || (plan.number() >= 5 && towerCell(x, z))) {
					continue;
				}
				int from = kind == CastleLayout.DOOR ? slab + CastleLayout.DOOR_HEIGHT + 1 : slab + 1;
				boolean obsidianCornerBase = plan.number() == 1 && onCorner(x, z);
				for (int y = from; y <= slab + TOP; y++) {
					BlockState wall = wallState(plan.number(), x, y, z);
					BlockState state = obsidianCornerBase && y <= slab + 3 ? CastleBlocks.OBSIDIAN : wall;
					site.put(x, y, z, state);
				}
				if (kind == CastleLayout.DOOR && isBarrier(plan, x, z)) {
					for (int y = slab + 1; y <= slab + CastleLayout.DOOR_HEIGHT; y++) {
						site.put(x, y, z, CastleBlocks.BARRIER);
					}
				}
			}
		}
	}

	private static boolean isBarrier(final CastleLayout.FloorPlan plan, final int x, final int z) {
		return plan.doors().stream().anyMatch(door -> door.barrier() && door.contains(x, z));
	}

	/** A straight flight of polished blackstone stairs from a slab to the next: the last step takes the cell of the slab above. */
	static void flight(final CastleSite site, final CastleLayout.Flight flight, final int slab) {
		BlockState step = CastleBlocks.stair(Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, flight.direction(), Half.BOTTOM);
		for (int k = 0; k < CastleLayout.Flight.STEPS; k++) {
			for (int lane = 0; lane < CastleLayout.Flight.WIDTH; lane++) {
				site.put(flight.x(k, lane), slab + 1 + k, flight.z(k, lane), step);
			}
		}
	}

	/**
	 * Builds the stepped, tapered Obsidian Crown silhouette around the keep:
	 * - Ground Tier (Floors 1-2): widest stepped outer plinth (+2 out) with obsidian base and basalt buttresses.
	 * - Mid Tier (Floors 3-4): stepped inward (+1 out) with crenellated tuff/blackstone terrace ledges.
	 * - Upper Tier (Floors 5-6): stepped inward to the keep face with gilded blackstone crown trim leading to the roof.
	 */
	private static void steppedSilhouette(final CastleSite site) {
		int base = EndCastle.slabY(1);
		int midStepY = EndCastle.slabY(3);
		int upperStepY = EndCastle.slabY(5);
		// Ground Tier outer plinth (ring at offset +2, floors 1-2)
		buildPlinthRing(site, -2, SIZE + 1, base, midStepY - 1, true);
		// Mid Tier stepped ledge (ring at offset +1, floors 1-4)
		buildPlinthRing(site, -1, SIZE, base, upperStepY - 1, false);
	}

	private static void buildPlinthRing(
		final CastleSite site, final int lo, final int hi, final int yFrom, final int yTo, final boolean outerTier
	) {
		for (int x = lo; x <= hi; x++) {
			for (int z = lo; z <= hi; z++) {
				boolean onRing = x == lo || x == hi || z == lo || z == hi;
				if (!onRing) {
					continue;
				}
				// Leave the south gate approach completely open.
				if (z >= SIZE - 1 && x >= CastleLayout.GATE.x0() - 2 && x <= CastleLayout.GATE.x1() + 2) {
					continue;
				}
				boolean corner = (x == lo || x == hi) && (z == lo || z == hi);
				boolean buttress = (Math.floorMod(x, 6) == 0 || Math.floorMod(z, 6) == 0);
				if (outerTier && !corner && !buttress) {
					// Step the outer plinth lower between buttresses so the facade has strong vertical rhythm.
					int lowTop = yFrom + 6;
					for (int y = yFrom; y <= lowTop; y++) {
						BlockState state = y <= yFrom + 2 ? CastleBlocks.OBSIDIAN : CastleBlocks.masonry(x, y, z);
						site.put(x, y, z, state);
					}
					site.put(x, lowTop + 1, z, CastleBlocks.slab(Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, SlabType.BOTTOM));
					continue;
				}
				for (int y = yFrom; y <= yTo; y++) {
					BlockState state;
					if (y <= yFrom + 2) {
						state = CastleBlocks.OBSIDIAN;
					} else if (corner) {
						state = CastleBlocks.BASALT_PILLAR;
					} else if (y == yTo) {
						state = CastleBlocks.trim(x, z);
					} else {
						state = CastleBlocks.masonry(x, y, z);
					}
					site.put(x, y, z, state);
				}
				// Crenellated parapet cap + soul lantern finials on corners.
				if (corner) {
					site.put(x, yTo + 1, z, CastleBlocks.GILDED_BLACKSTONE);
					site.put(x, yTo + 2, z, CastleBlocks.SOUL_LANTERN);
				} else if ((x + z) % 2 == 0) {
					site.put(x, yTo + 1, z, CastleBlocks.slab(Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, SlabType.BOTTOM));
				}
			}
		}
	}
}
