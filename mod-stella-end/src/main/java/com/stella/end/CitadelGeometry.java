package com.stella.end;

import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * Deterministic architectural dimensions and protected placement predicates for the Fractured End Citadel.
 * Every coordinate derives from {@link EndCastle} and {@link CastleLayout} without touching the 32x32 floor grid
 * or any layout random stream.
 */
final class CitadelGeometry {
	static final int SIZE = EndCastle.SIZE;
	static final int ZONE_FROM = CastleGround.ZONE_FROM;
	static final int ZONE_TO = CastleGround.ZONE_TO;
	static final int MIN_Y = EndCastle.BASE_Y;
	static final int MAX_Y = EndCastle.ROOF_Y + EndCastle.TOWER_HEIGHT;

	static final int WINDOW_MIN_HEIGHT = 4;
	static final int WINDOW_INSET_MARGIN = 2;
	static final int CHAMBER_MIN_CELLS = 4;

	/** A projecting exterior tower outside the 32x32 keep, in local coordinates. */
	record ProjectingTower(String name, int x0, int z0, int x1, int z1, int baseY, int topY, int depth) {
	}

	/** A detached spire standing across an air gap outside the keep, in local coordinates. */
	record DetachedSpire(String name, int x0, int z0, int x1, int z1, int baseY, int topY) {
	}

	/**
	 * Four asymmetric projecting towers with distinct heights and distinct projection depths (3, 4, 5),
	 * all inside the loaded outer zone and clear of the south gate and rooftop combat lanes.
	 */
	static final List<ProjectingTower> PROJECTING_TOWERS = List.of(
		new ProjectingTower("nw_belfry", -4, 3, -1, 7, EndCastle.BASE_Y, EndCastle.ROOF_Y + 13, 4),
		new ProjectingTower("ne_spire", SIZE, 4, SIZE + 2, 8, EndCastle.BASE_Y, EndCastle.ROOF_Y + 9, 3),
		new ProjectingTower("sw_bastion", -5, 22, -1, 26, EndCastle.BASE_Y, EndCastle.ROOF_Y + 5, 5),
		new ProjectingTower("se_watch", SIZE, 23, SIZE + 3, 27, EndCastle.BASE_Y, EndCastle.REST_Y + 12, 4)
	);

	/**
	 * Detached spires standing across an air gap (projectionDepth >= 2) outside the keep,
	 * inside the loaded outer zone and clear of rooftop combat lanes.
	 */
	static final List<DetachedSpire> DETACHED_SPIRES = List.of(
		new DetachedSpire("north_west_spire", -6, -6, -4, -4, EndCastle.standY(2), EndCastle.ROOF_Y + 11),
		new DetachedSpire("north_east_spire", SIZE + 3, -6, SIZE + 5, -4, EndCastle.standY(2), EndCastle.ROOF_Y + 8),
		new DetachedSpire("south_west_spire", -6, SIZE + 3, -4, SIZE + 5, EndCastle.standY(2), EndCastle.REST_Y + 10)
	);

	private CitadelGeometry() {
	}

	static boolean inZone(final int x, final int z) {
		return x >= ZONE_FROM && x <= ZONE_TO && z >= ZONE_FROM && z <= ZONE_TO;
	}

	static boolean inKeep(final int x, final int z) {
		return CastleGround.inKeep(x, z);
	}

	static boolean inBounds(final int x, final int y, final int z) {
		return inZone(x, z) && y >= MIN_Y && y <= MAX_Y;
	}

	/** Distance in blocks outside the 32x32 keep (0 or negative inside the keep). */
	static int projectionDepth(final int x, final int z) {
		return Math.max(Math.max(-x, x - (SIZE - 1)), Math.max(-z, z - (SIZE - 1)));
	}

	/** Reserves the floor 1 south gate, its exterior approach, and the End portal landing. */
	static boolean isEntranceProtected(final int x, final int y, final int z) {
		int floor1Stand = EndCastle.standY(1);
		if (y >= floor1Stand && y <= floor1Stand + CastleLayout.DOOR_HEIGHT + 1) {
			if (x >= CastleLayout.GATE.x0() - 1 && x <= CastleLayout.GATE.x1() + 1
				&& z >= CastleLayout.GATE.z0() - 1 && z <= ZONE_TO) {
				return true;
			}
			if (Math.abs(x - CastleLayout.PORTAL_LANDING_X) <= 1 && Math.abs(z - CastleLayout.PORTAL_LANDING_Z) <= 1) {
				return true;
			}
		}
		return false;
	}

	/** Reserves the Sovereign wake trigger step, its support, and two blocks of headroom. */
	static boolean isTriggerProtected(final int x, final int y, final int z) {
		BlockPos trigger = CastleLayout.sovereignTrigger();
		int tx = trigger.getX() - EndCastle.MIN_X;
		int ty = trigger.getY();
		int tz = trigger.getZ() - EndCastle.MIN_Z;
		return x == tx && z == tz && y >= ty - 1 && y <= ty + 2;
	}

	/** Reserves the sealed floor 6 exit doors and their immediate adjacent masonry. */
	static boolean isExitDoorProtected(final CastleLayout layout, final int x, final int y, final int z) {
		int slab = EndCastle.slabY(EndCastle.FLOORS);
		if (y < slab || y > slab + CastleLayout.DOOR_HEIGHT + 1) {
			return false;
		}
		for (CastleLayout.Door door : layout.floor(EndCastle.FLOORS).doors()) {
			if (!door.barrier()) {
				continue;
			}
			if (x >= door.x0() - 1 && x <= door.x1() + 1 && z >= door.z0() - 1 && z <= door.z1() + 1) {
				return true;
			}
		}
		return false;
	}

	/** Reserves the rooftop portal centre and both cardinal combat lanes above the deck. */
	static boolean isRoofLaneOrPortalProtected(final int x, final int y, final int z) {
		if (y <= EndCastle.ROOF_Y) {
			return false;
		}
		int dx = Math.abs(x - CastleLayout.ROOF_CENTRE);
		int dz = Math.abs(z - CastleLayout.ROOF_CENTRE);
		if (dx <= CastleLayout.LANE_HALF && dz <= CastleLayout.LANE_HALF) {
			return true;
		}
		return CastleGround.inDisc(x, z) && (dx <= CastleLayout.LANE_HALF || dz <= CastleLayout.LANE_HALF);
	}

	/** Reserves the rest room, the stair from the rest room to the roof, and the hatch house. */
	static boolean isHatchProtected(final CastleLayout layout, final int x, final int y, final int z) {
		if (y < EndCastle.REST_Y) {
			return false;
		}
		CastleLayout.RestPlan rest = layout.rest();
		if (y <= EndCastle.ROOF_Y && rest.room().contains(x, z)) {
			return true;
		}
		if (y <= EndCastle.ROOF_Y + 2 && rest.exit().contains(x, z)) {
			return true;
		}
		CastleLayout.Rect house = layout.roof().hatchHouse();
		return y >= EndCastle.ROOF_Y && x >= house.x0() - 1 && x <= house.x1() + 1 && z >= house.z0() - 1 && z <= house.z1() + 1;
	}

	/** Reserves flights, landings, doors, spawns, treasure chests, ledges, and candles on a floor. */
	static boolean isFloorCellProtected(final CastleLayout.FloorPlan plan, final int x, final int z) {
		if (!inKeep(x, z)) {
			return false;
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
		for (int[] spawn : plan.spawnCells()) {
			if (spawn[0] == x && spawn[1] == z) {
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

	/** Whether a local coordinate is protected from new architectural overwrites. */
	static boolean isProtected(final CastleLayout layout, final int x, final int y, final int z) {
		if (!inBounds(x, y, z)) {
			return true;
		}
		if (isEntranceProtected(x, y, z)
			|| isTriggerProtected(x, y, z)
			|| isExitDoorProtected(layout, x, y, z)
			|| isRoofLaneOrPortalProtected(x, y, z)
			|| isHatchProtected(layout, x, y, z)) {
			return true;
		}
		if (inKeep(x, z)) {
			int floor = EndCastle.floorAt(y);
			if (floor >= 1 && floor <= EndCastle.FLOORS && isFloorCellProtected(layout.floor(floor), x, z)) {
				return true;
			}
		}
		return false;
	}

	/** Whether new architectural geometry may be placed at a local coordinate. */
	static boolean canPlace(final CastleLayout layout, final int x, final int y, final int z) {
		return inBounds(x, y, z) && !isProtected(layout, x, y, z);
	}
}
