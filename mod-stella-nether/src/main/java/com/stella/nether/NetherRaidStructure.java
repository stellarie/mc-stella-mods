package com.stella.nether;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Deterministic generator for The Ashen Dominion fortress in the Nether Raid dimension.
 * Oriented along the +Z forward axis from the player's arrival point (player spawns facing south, yaw 0,
 * with the Return Portal directly behind them at z = -5).
 *
 * Layout (relative to arrival):
 *   1. Arrival Plaza (17x17): x = -8..+8, z = -8..+8
 *   2. Fortress Approach Bridge (9x36): x = -4..+4, z = +9..+44
 *   3. Castle Walls & Twin Gatehouse: x = -22..+22, z = +45..+53
 *   4. Courtyard (45x39): x = -22..+22, z = +54..+92
 *   5. Ruined Throne Castle (45x39): x = -22..+22, z = +93..+131
 */
public final class NetherRaidStructure {
	private static final int FLAGS = Block.UPDATE_CLIENTS;

	public static final int PLAZA_HALF = 8;
	public static final int BRIDGE_HALF = 4;
	public static final int BRIDGE_START_Z = 9;
	public static final int BRIDGE_END_Z = 44;
	public static final int GATE_START_Z = 45;
	public static final int GATE_END_Z = 53;
	public static final int COURTYARD_HALF = 22;
	public static final int COURTYARD_START_Z = 54;
	public static final int COURTYARD_END_Z = 92;
	public static final int CASTLE_HALF = 22;
	public static final int CASTLE_START_Z = 93;
	public static final int CASTLE_END_Z = 131;
	public static final int CASTLE_HEIGHT = 24;
	public static final int SOVEREIGN_SPAWN_Z = 116;

	private NetherRaidStructure() {
	}

	/** 3D encounter volume of the Ruined Throne Castle; the Blaze Sovereign only engages players inside this AABB. */
	public static AABB ruinedCastleBounds(final BlockPos arrival) {
		return new AABB(
			arrival.getX() - CASTLE_HALF,
			arrival.getY() - 2,
			arrival.getZ() + CASTLE_START_Z,
			arrival.getX() + CASTLE_HALF + 1,
			arrival.getY() + CASTLE_HEIGHT + 4,
			arrival.getZ() + CASTLE_END_Z + 1
		);
	}

	/** Staging position for the Blaze Sovereign inside the Ruined Throne Castle. */
	public static BlockPos sovereignSpawnPos(final BlockPos arrival) {
		return arrival.offset(0, 1, SOVEREIGN_SPAWN_Z);
	}

	/** Active garrison zone covering the Approach Bridge, Gatehouse, Courtyard, and Ruined Throne Castle. */
	public static AABB garrisonBounds(final BlockPos arrival) {
		return new AABB(
			arrival.getX() - COURTYARD_HALF,
			arrival.getY() - 4,
			arrival.getZ() + BRIDGE_START_Z,
			arrival.getX() + COURTYARD_HALF + 1,
			arrival.getY() + CASTLE_HEIGHT + 4,
			arrival.getZ() + CASTLE_END_Z + 1
		);
	}

	/** Generates the entire Ashen Dominion fortress around {@code arrival} with the Return Portal at {@code exit}. */
	public static void build(final ServerLevel raid, final BlockPos arrival, final BlockPos exit) {
		buildArrivalPlaza(raid, arrival, exit);
		buildApproachBridge(raid, arrival);
		buildGatehouseAndWalls(raid, arrival);
		buildCourtyard(raid, arrival);
		buildRuinedThroneCastle(raid, arrival);
		BehaviorLog.info("[NETHER] ashen_dominion built arrival={} exit={} castle_z={}..{}",
			arrival, exit, arrival.getZ() + CASTLE_START_Z, arrival.getZ() + CASTLE_END_Z);
	}

	private static void buildArrivalPlaza(final ServerLevel raid, final BlockPos arrival, final BlockPos exit) {
		int floorY = arrival.getY() - 1;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int x = -PLAZA_HALF; x <= PLAZA_HALF; x++) {
			for (int z = -PLAZA_HALF; z <= PLAZA_HALF; z++) {
				// Solid foundation + varied plaza floor
				for (int dy = -3; dy <= -1; dy++) {
					at.set(arrival.getX() + x, arrival.getY() + dy, arrival.getZ() + z);
					raid.setBlock(at, dy == -1 ? NetherRoomDecorator.floorBlock(x, dy, z)
						: Blocks.BLACKSTONE.defaultBlockState(), FLAGS);
				}
				// Clear open sky vista above the plaza
				for (int dy = 0; dy <= 14; dy++) {
					at.set(arrival.getX() + x, arrival.getY() + dy, arrival.getZ() + z);
					raid.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
				}
			}
		}
		// Seal any lava directly bordering the plaza rim
		for (int x = -PLAZA_HALF - 1; x <= PLAZA_HALF + 1; x++) {
			for (int z = -PLAZA_HALF - 1; z <= PLAZA_HALF + 1; z++) {
				if (Math.abs(x) <= PLAZA_HALF && Math.abs(z) <= PLAZA_HALF) {
					continue;
				}
				for (int y = floorY; y <= floorY + 10; y++) {
					at.set(arrival.getX() + x, y, arrival.getZ() + z);
					if (!raid.getFluidState(at).isEmpty()) {
						raid.setBlock(at, Blocks.BLACKSTONE.defaultBlockState(), FLAGS);
					}
				}
			}
		}
		NetherRoomDecorator.decorateArrivalPlaza(raid, arrival);

		// Lit Return Portal directly behind player spawn at exit (z = -5)
		BlockState portalBlock = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.X);
		for (boolean inside : new boolean[] {false, true}) {
			for (int x = -1; x <= 2; x++) {
				for (int y = 0; y <= 4; y++) {
					boolean edge = x == -1 || x == 2 || y == 0 || y == 4;
					if (edge != inside) {
						at.set(exit.getX() + x, exit.getY() - 1 + y, exit.getZ());
						raid.setBlock(at, edge ? Blocks.OBSIDIAN.defaultBlockState() : portalBlock,
							FLAGS | Block.UPDATE_KNOWN_SHAPE);
					}
				}
			}
		}
	}

	private static void buildApproachBridge(final ServerLevel raid, final BlockPos arrival) {
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		// Lava moat basin underneath the 9x36 bridge
		for (int z = BRIDGE_START_Z; z <= BRIDGE_END_Z; z++) {
			for (int x = -BRIDGE_HALF - 3; x <= BRIDGE_HALF + 3; x++) {
				boolean rim = Math.abs(x) == BRIDGE_HALF + 3 || z == BRIDGE_START_Z || z == BRIDGE_END_Z;
				at.set(arrival.getX() + x, arrival.getY() - 9, arrival.getZ() + z);
				raid.setBlock(at, Blocks.BLACKSTONE.defaultBlockState(), FLAGS);
				at.set(arrival.getX() + x, arrival.getY() - 8, arrival.getZ() + z);
				raid.setBlock(at, rim ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.LAVA.defaultBlockState(), FLAGS);
				for (int dy = -7; dy <= 12; dy++) {
					at.set(arrival.getX() + x, arrival.getY() + dy, arrival.getZ() + z);
					raid.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
				}
			}
		}

		// Bridge deck, reinforced underside arches, alternating parapets & iron bars, and overhead arch ribs
		for (int z = BRIDGE_START_Z; z <= BRIDGE_END_Z; z++) {
			int span = Math.floorMod(z - BRIDGE_START_Z, 9);
			for (int x = -BRIDGE_HALF; x <= BRIDGE_HALF; x++) {
				boolean edge = Math.abs(x) == BRIDGE_HALF;
				BlockState deck = edge ? NetherRoomDecorator.gildedTrim(x, -1, z)
					: NetherRoomDecorator.floorBlock(x, -1, z);
				set(raid, arrival, x, -1, z, deck);

				// Reinforced underside arch ribs every 9 blocks
				if (edge) {
					int archDepth = span == 0 ? 7 : (span == 1 || span == 8 ? 4 : (span == 2 || span == 7 ? 2 : 1));
					for (int dy = -2; dy >= -archDepth; dy--) {
						set(raid, arrival, x, dy, z, NetherRoomDecorator.wallBlock(x, dy, z));
					}
					// Alternating parapets and iron bars along bridge sides
					if (span == 0) {
						for (int dy = 0; dy <= 6; dy++) {
							set(raid, arrival, x, dy, z, dy == 6 ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
								: NetherRoomDecorator.basaltPillar());
						}
					} else if (span % 2 == 1) {
						set(raid, arrival, x, 0, z, Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState());
					} else {
						set(raid, arrival, x, 0, z, Blocks.IRON_BARS.defaultBlockState());
					}
				}
			}
			// Overhead arch ribs & hanging chains + lanterns every 9 blocks
			if (span == 0) {
				for (int x = -BRIDGE_HALF + 1; x <= BRIDGE_HALF - 1; x++) {
					int archY = Math.abs(x) == BRIDGE_HALF - 1 ? 6 : 7;
					set(raid, arrival, x, archY, z, NetherRoomDecorator.wallBlock(x, archY, z));
				}
				NetherRoomDecorator.placeHangingLantern(raid, arrival, 0, 6, z, 2, true);
			}
		}
	}

	private static void buildGatehouseAndWalls(final ServerLevel raid, final BlockPos arrival) {
		// Clear interior & build curtain wall spanning x = -22..+22, z = +45..+53
		for (int x = -COURTYARD_HALF; x <= COURTYARD_HALF; x++) {
			for (int z = GATE_START_Z; z <= GATE_END_Z; z++) {
				// Foundation
				for (int dy = -3; dy <= -1; dy++) {
					set(raid, arrival, x, dy, z, dy == -1 ? NetherRoomDecorator.floorBlock(x, dy, z)
						: Blocks.BLACKSTONE.defaultBlockState());
				}
				boolean inTower = (x >= -11 && x <= -5) || (x >= 5 && x <= 11);
				boolean inVault = Math.abs(x) <= 4;
				int maxH = inTower ? 18 : 14;

				for (int dy = 0; dy <= 20; dy++) {
					if (dy > maxH) {
						set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
						continue;
					}
					if (inVault) {
						// Vaulted central entrance passage (open dy = 0..8, arch ceiling above)
						int vaultClear = Math.abs(x) <= 2 ? 8 : (Math.abs(x) == 3 ? 7 : 6);
						if (dy <= vaultClear) {
							set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
						} else if (dy == maxH && Math.floorMod(x + z, 2) == 0) {
							set(raid, arrival, x, dy, z, Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState());
						} else {
							set(raid, arrival, x, dy, z, NetherRoomDecorator.wallBlock(x, dy, z));
						}
					} else if (inTower) {
						boolean towerWall = x == -11 || x == -5 || x == 5 || x == 11 || z == GATE_START_Z || z == GATE_END_Z;
						if (dy == maxH) {
							boolean crenel = towerWall && Math.floorMod(x + z, 2) == 0;
							set(raid, arrival, x, dy, z, crenel ? Blocks.GILDED_BLACKSTONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
						} else if (towerWall) {
							boolean arrowSlit = (dy == 6 || dy == 7 || dy == 12 || dy == 13) && (x == -8 || x == 8) && (z == GATE_START_Z || z == GATE_END_Z);
							set(raid, arrival, x, dy, z, arrowSlit ? Blocks.IRON_BARS.defaultBlockState()
								: (dy == 17 ? NetherRoomDecorator.gildedTrim(x, dy, z) : NetherRoomDecorator.wallBlock(x, dy, z)));
						} else {
							set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
						}
					} else {
						// Flanking curtain wall with exterior buttresses at z = GATE_START_Z
						boolean curtain = z >= GATE_START_Z + 2 && z <= GATE_END_Z - 2;
						boolean buttress = z < GATE_START_Z + 2 && Math.floorMod(x, 6) == 0 && dy <= 10;
						if (curtain || buttress) {
							if (dy == maxH) {
								set(raid, arrival, x, dy, z, Math.floorMod(x, 2) == 0
									? Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState());
							} else {
								set(raid, arrival, x, dy, z, NetherRoomDecorator.wallBlock(x, dy, z));
							}
						} else {
							set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
						}
					}
				}
			}
		}
		// Hanging soul lanterns inside the vaulted gatehouse
		NetherRoomDecorator.placeHangingLantern(raid, arrival, 0, 8, GATE_START_Z + 2, 1, true);
		NetherRoomDecorator.placeHangingLantern(raid, arrival, 0, 8, GATE_END_Z - 2, 1, true);
	}

	private static void buildCourtyard(final ServerLevel raid, final BlockPos arrival) {
		for (int x = -COURTYARD_HALF; x <= COURTYARD_HALF; x++) {
			for (int z = COURTYARD_START_Z; z <= COURTYARD_END_Z; z++) {
				// Floor & sub-floor
				for (int dy = -2; dy <= -1; dy++) {
					set(raid, arrival, x, dy, z, dy == -1 ? NetherRoomDecorator.floorBlock(x, dy, z)
						: Blocks.BLACKSTONE.defaultBlockState());
				}
				boolean sideWall = Math.abs(x) == COURTYARD_HALF;
				for (int dy = 0; dy <= 15; dy++) {
					if (sideWall && dy <= 12) {
						if (dy == 12) {
							set(raid, arrival, x, dy, z, Math.floorMod(z, 2) == 0
								? Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState());
						} else {
							set(raid, arrival, x, dy, z, NetherRoomDecorator.wallBlock(x, dy, z));
						}
					} else {
						set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
					}
				}
			}
		}
		// Courtyard structures: Broken Central Monument, Guard Quarters (west), Armory (east)
		NetherRoomDecorator.decorateBrokenMonument(raid, arrival, (COURTYARD_START_Z + COURTYARD_END_Z) / 2);
		NetherRoomDecorator.decorateGuardQuarters(raid, arrival);
		NetherRoomDecorator.decorateArmory(raid, arrival);
	}

	private static void buildRuinedThroneCastle(final ServerLevel raid, final BlockPos arrival) {
		for (int x = -CASTLE_HALF; x <= CASTLE_HALF; x++) {
			for (int z = CASTLE_START_Z; z <= CASTLE_END_Z; z++) {
				// Solid floor & sub-floor
				for (int dy = -2; dy <= -1; dy++) {
					set(raid, arrival, x, dy, z, dy == -1 ? NetherRoomDecorator.floorBlock(x, dy, z)
						: Blocks.BLACKSTONE.defaultBlockState());
				}
				boolean perimeter = Math.abs(x) == CASTLE_HALF || z == CASTLE_END_Z;
				boolean northFacade = z == CASTLE_START_Z && Math.abs(x) > 8;
				for (int dy = 0; dy <= CASTLE_HEIGHT; dy++) {
					if (perimeter || northFacade) {
						// Ruined jagged roofline near top
						int wallTop = CASTLE_HEIGHT - 4 - Math.floorMod(Math.abs(x * 7 + z * 11), 5);
						if (dy <= wallTop) {
							set(raid, arrival, x, dy, z, NetherRoomDecorator.wallBlock(x, dy, z));
						} else {
							set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
						}
					} else {
						set(raid, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
					}
				}
			}
		}

		// Monumental Broken Gold-Inlay Arch at z = CASTLE_START_Z (x = -8..+8) marking the boss boundary
		buildBossBoundaryArch(raid, arrival);

		// Collapsed Nave colonnades (x = -12 and x = +12, every 6 blocks along z)
		for (int z = CASTLE_START_Z + 5; z <= CASTLE_END_Z - 6; z += 6) {
			for (int side : new int[] {-12, 12}) {
				boolean snapped = (z == CASTLE_START_Z + 17 && side == -12) || (z == CASTLE_START_Z + 23 && side == 12);
				int pillarH = snapped ? 5 : 15;
				for (int dy = 0; dy <= pillarH; dy++) {
					BlockState state = (dy == 0 || dy == pillarH) ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
						: (dy % 4 == 0 ? Blocks.RED_NETHER_BRICKS.defaultBlockState() : NetherRoomDecorator.basaltPillar());
					set(raid, arrival, side, dy, z, state);
				}
				if (!snapped) {
					// Partial broken vaulted roof rib arching inward
					for (int step = 1; step <= 4; step++) {
						int rx = side > 0 ? side - step : side + step;
						set(raid, arrival, rx, 15 + (step / 2), z, NetherRoomDecorator.wallBlock(rx, 15, z));
					}
					NetherRoomDecorator.placeHangingLantern(raid, arrival, side > 0 ? side - 3 : side + 3, 15, z, 3, true);
				}
			}
		}

		// Ruined Study alcove (west) & Throne Dais (south)
		NetherRoomDecorator.decorateRuinedStudy(raid, arrival);
		NetherRoomDecorator.decorateThroneDais(raid, arrival);
	}

	/** Monumental broken gold-inlay arch at z = CASTLE_START_Z, x = -8..+8 marking the Blaze Sovereign encounter boundary. */
	private static void buildBossBoundaryArch(final ServerLevel raid, final BlockPos arrival) {
		int z = CASTLE_START_Z;
		for (int x = -8; x <= 8; x++) {
			int ax = Math.abs(x);
			if (ax >= 6) {
				// Heavy basalt & gilded piers
				for (int dy = 0; dy <= 14; dy++) {
					BlockState state = (ax == 6 && dy % 3 == 0) ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
						: (ax == 7 ? NetherRoomDecorator.basaltPillar() : NetherRoomDecorator.wallBlock(x, dy, z));
					set(raid, arrival, x, dy, z, state);
				}
			} else {
				// Broken crown arch overhead (jagged gap in center x = 0..1)
				int archBase = 10 + (6 - ax) / 2;
				if (x == 0 || x == 1) {
					continue; // shattered center keystone
				}
				for (int dy = archBase; dy <= archBase + 2; dy++) {
					BlockState state = dy == archBase ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
						: NetherRoomDecorator.wallBlock(x, dy, z);
					set(raid, arrival, x, dy, z, state);
				}
			}
		}
		NetherRoomDecorator.placeBrazier(raid, arrival, -6, 0, z - 1, true);
		NetherRoomDecorator.placeBrazier(raid, arrival, 6, 0, z - 1, true);
	}

	private static void set(final ServerLevel level, final BlockPos origin, final int dx, final int dy, final int dz, final BlockState state) {
		level.setBlock(origin.offset(dx, dy, dz), state, FLAGS);
	}
}
