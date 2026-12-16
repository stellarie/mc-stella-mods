package com.stella.nether;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Deterministic clustered palette and interior/exterior prop decorators for The Ashen Dominion.
 * Uses coarse spatial hashing so masonry surfaces weather in organic patches rather than flat fills.
 */
public final class NetherRoomDecorator {
	private static final int FLAGS = Block.UPDATE_CLIENTS;

	private NetherRoomDecorator() {
	}

	/** Deterministic 0..99 hash over coarse 2-block clusters for organic material variation. */
	public static int clusterHash(final int x, final int y, final int z) {
		int cx = Math.floorDiv(x, 2);
		int cy = Math.floorDiv(y, 2);
		int cz = Math.floorDiv(z, 2);
		int h = cx * 374761393 + cy * 668265263 + cz * 1274126177;
		h = (h ^ (h >>> 13)) * 1274126177;
		h = h ^ (h >>> 16);
		return Math.floorMod(h, 100);
	}

	/** Primary fortress wall palette: nether bricks, cracked nether bricks, polished blackstone bricks, red nether bricks. */
	public static BlockState wallBlock(final int x, final int y, final int z) {
		int fine = Math.floorMod(x * 31 + y * 17 + z * 13, 100);
		int cluster = clusterHash(x, y, z);
		if (cluster < 18) {
			return fine < 35 ? Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState()
				: Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
		}
		if (cluster < 30) {
			return Blocks.RED_NETHER_BRICKS.defaultBlockState();
		}
		if (cluster < 48 || fine < 18) {
			return Blocks.CRACKED_NETHER_BRICKS.defaultBlockState();
		}
		return Blocks.NETHER_BRICKS.defaultBlockState();
	}

	/** Primary floor palette: weathered blackstone and nether brick pavers with occasional red accents. */
	public static BlockState floorBlock(final int x, final int y, final int z) {
		int cluster = clusterHash(x, y, z);
		if (cluster < 42) {
			return Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
		}
		if (cluster < 58) {
			return Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
		}
		if (cluster < 82) {
			return Blocks.NETHER_BRICKS.defaultBlockState();
		}
		if (cluster < 92) {
			return Blocks.CRACKED_NETHER_BRICKS.defaultBlockState();
		}
		return Blocks.RED_NETHER_BRICKS.defaultBlockState();
	}

	/** Vertical basalt pillar block. */
	public static BlockState basaltPillar() {
		return Blocks.POLISHED_BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
	}

	/** Gilded blackstone trim with occasional chiseled blackstone accent. */
	public static BlockState gildedTrim(final int x, final int y, final int z) {
		return Math.floorMod(x + y + z, 3) == 0
			? Blocks.GILDED_BLACKSTONE.defaultBlockState()
			: Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
	}

	/** Places a soul or normal flame brazier on a 1x1 pedestal at (dx, dy, dz) relative to origin. */
	public static void placeBrazier(final ServerLevel level, final BlockPos origin, final int dx, final int dy, final int dz, final boolean soul) {
		set(level, origin, dx, dy, dz, Blocks.GILDED_BLACKSTONE.defaultBlockState());
		set(level, origin, dx, dy + 1, dz, soul ? Blocks.SOUL_SOIL.defaultBlockState() : Blocks.NETHERRACK.defaultBlockState());
		set(level, origin, dx, dy + 2, dz, soul ? Blocks.SOUL_FIRE.defaultBlockState() : Blocks.FIRE.defaultBlockState());
	}

	/** Places a hanging iron chain with a soul lantern at its bottom tip. */
	public static void placeHangingLantern(final ServerLevel level, final BlockPos origin, final int dx, final int topDy, final int dz, final int chainLen, final boolean soul) {
		BlockState chain = Blocks.IRON_CHAIN.defaultBlockState();
		for (int i = 0; i < chainLen; i++) {
			set(level, origin, dx, topDy - i, dz, chain);
		}
		BlockState lantern = (soul ? Blocks.SOUL_LANTERN : Blocks.LANTERN).defaultBlockState().setValue(LanternBlock.HANGING, true);
		set(level, origin, dx, topDy - chainLen, dz, lantern);
	}

	/** Decorates the 17x17 Arrival Plaza: braziers flanking the return portal, corner obelisks, and lanterns. */
	public static void decorateArrivalPlaza(final ServerLevel level, final BlockPos arrival) {
		// Twin soul braziers flanking the Return Portal (at z = -5) and flame braziers framing the bridge entry (at z = +7)
		placeBrazier(level, arrival, -3, 0, -5, true);
		placeBrazier(level, arrival, 4, 0, -5, true);
		placeBrazier(level, arrival, -5, 0, 7, false);
		placeBrazier(level, arrival, 5, 0, 7, false);

		// Four corner obelisks with gilded caps and hanging soul lanterns
		int[][] corners = { {-7, -7}, {7, -7}, {-7, 7}, {7, 7} };
		for (int[] c : corners) {
			int cx = c[0];
			int cz = c[1];
			for (int dy = 0; dy <= 4; dy++) {
				BlockState state = (dy == 0 || dy == 4) ? Blocks.GILDED_BLACKSTONE.defaultBlockState() : basaltPillar();
				set(level, arrival, cx, dy, cz, state);
			}
			set(level, arrival, cx, 5, cz, Blocks.SOUL_LANTERN.defaultBlockState());
		}

		// Perimeter crenellated walls along north, west, east, and south flanks (leaving bridge opening x = -4..+4 at z = +8)
		for (int x = -8; x <= 8; x++) {
			set(level, arrival, x, 0, -8, wallBlock(x, 0, -8));
			if (Math.abs(x) % 2 == 0) {
				set(level, arrival, x, 1, -8, Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState());
			}
			if (Math.abs(x) > 4) {
				set(level, arrival, x, 0, 8, wallBlock(x, 0, 8));
				if (Math.abs(x) % 2 == 1) {
					set(level, arrival, x, 1, 8, Blocks.NETHER_BRICK_WALL.defaultBlockState());
				}
			}
		}
		for (int z = -7; z <= 7; z++) {
			set(level, arrival, -8, 0, z, wallBlock(-8, 0, z));
			set(level, arrival, 8, 0, z, wallBlock(8, 0, z));
			if (Math.floorMod(z, 2) == 0) {
				set(level, arrival, -8, 1, z, Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState());
				set(level, arrival, 8, 1, z, Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState());
			}
		}
	}

	/** Decorates the Courtyard Broken Central Monument around (0, 0, +73) relative to arrival. */
	public static void decorateBrokenMonument(final ServerLevel level, final BlockPos arrival, final int centerZ) {
		// Stepped blackstone & gilded dais (7x7 base, 5x5 second tier)
		for (int dx = -3; dx <= 3; dx++) {
			for (int dz = -3; dz <= 3; dz++) {
				boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3;
				set(level, arrival, dx, 0, centerZ + dz, edge ? Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState()
					: Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
			}
		}
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
				set(level, arrival, dx, 1, centerZ + dz, corner ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
					: floorBlock(dx, 1, centerZ + dz));
			}
		}
		// Shattered central obelisk (asymmetric broken top)
		for (int dy = 2; dy <= 7; dy++) {
			set(level, arrival, 0, dy, centerZ, dy == 2 ? Blocks.GILDED_BLACKSTONE.defaultBlockState() : basaltPillar());
		}
		set(level, arrival, -1, 2, centerZ, Blocks.RED_NETHER_BRICKS.defaultBlockState());
		set(level, arrival, -1, 3, centerZ, Blocks.CRACKED_NETHER_BRICKS.defaultBlockState());
		set(level, arrival, -1, 4, centerZ, Blocks.NETHER_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
		set(level, arrival, 1, 2, centerZ, Blocks.RED_NETHER_BRICKS.defaultBlockState());
		set(level, arrival, 1, 3, centerZ, Blocks.NETHER_BRICK_SLAB.defaultBlockState());
		set(level, arrival, 0, 2, centerZ - 1, Blocks.SOUL_SOIL.defaultBlockState());
		set(level, arrival, 0, 3, centerZ - 1, Blocks.SOUL_FIRE.defaultBlockState());

		// Fallen rubble around the dais
		set(level, arrival, 2, 0, centerZ + 4, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
		set(level, arrival, 3, 0, centerZ + 4, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState());
		set(level, arrival, -3, 0, centerZ - 4, Blocks.NETHER_BRICK_SLAB.defaultBlockState());
		set(level, arrival, -4, 0, centerZ - 3, Blocks.CRACKED_NETHER_BRICKS.defaultBlockState());
	}

	/**
	 * Decorates the Guard Quarters side room (west side of Courtyard: x = -21..-12, z = +62..+76).
	 * Includes bunks, central table, supply barrels, and hanging lanterns.
	 */
	public static void decorateGuardQuarters(final ServerLevel level, final BlockPos arrival) {
		// Enclosure walls (east wall at x = -12 with doorway at z = 68..70)
		buildRoomShell(level, arrival, -21, -12, 62, 76, 6, -12, 68, 70);

		// Bunks along the west wall (x = -20..-19)
		int[] bunkZ = { 64, 67, 71, 74 };
		BlockState bunkSlab = Blocks.CRIMSON_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
		BlockState upperBunk = Blocks.CRIMSON_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
		for (int bz : bunkZ) {
			set(level, arrival, -20, 0, bz, Blocks.CRIMSON_PLANKS.defaultBlockState());
			set(level, arrival, -19, 0, bz, bunkSlab);
			set(level, arrival, -20, 1, bz, Blocks.CRIMSON_FENCE.defaultBlockState());
			set(level, arrival, -20, 2, bz, upperBunk);
			set(level, arrival, -19, 2, bz, upperBunk);
		}

		// Central guard table (x = -16..-15, z = 68..70)
		for (int tz = 68; tz <= 70; tz++) {
			set(level, arrival, -16, 0, tz, Blocks.DARK_OAK_FENCE.defaultBlockState());
			set(level, arrival, -16, 1, tz, Blocks.CRIMSON_PRESSURE_PLATE.defaultBlockState());
		}
		set(level, arrival, -15, 0, 69, Blocks.NETHER_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST));

		// Supply barrels along north & south interior walls
		BlockState barrelUp = Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP);
		set(level, arrival, -18, 0, 63, barrelUp);
		set(level, arrival, -17, 0, 63, barrelUp);
		set(level, arrival, -18, 1, 63, barrelUp);
		set(level, arrival, -15, 0, 75, barrelUp);
		set(level, arrival, -14, 0, 75, barrelUp);

		// Hanging lanterns
		placeHangingLantern(level, arrival, -16, 5, 65, 1, false);
		placeHangingLantern(level, arrival, -16, 5, 73, 1, false);
	}

	/**
	 * Decorates the Armory side room (east side of Courtyard: x = +12..+21, z = +62..+76).
	 * Includes weapon/armor racks, smithing table, anvil, blast furnace, wall banners, and barrels.
	 */
	public static void decorateArmory(final ServerLevel level, final BlockPos arrival) {
		// Enclosure walls (west wall at x = +12 with doorway at z = 68..70)
		buildRoomShell(level, arrival, 12, 21, 62, 76, 6, 12, 68, 70);

		// Weapon/armor racks along east wall (x = +20)
		for (int z = 64; z <= 74; z += 2) {
			set(level, arrival, 20, 0, z, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
			set(level, arrival, 20, 1, z, Blocks.IRON_BARS.defaultBlockState());
			set(level, arrival, 20, 2, z, Blocks.IRON_BARS.defaultBlockState());
		}

		// Smithing & repair bench along north wall (z = 63)
		set(level, arrival, 15, 0, 63, Blocks.ANVIL.defaultBlockState());
		set(level, arrival, 16, 0, 63, Blocks.SMITHING_TABLE.defaultBlockState());
		set(level, arrival, 17, 0, 63, Blocks.GRINDSTONE.defaultBlockState());
		set(level, arrival, 18, 0, 63, Blocks.BLAST_FURNACE.defaultBlockState());

		// Banners on interior east wall
		BlockState redBanner = Blocks.RED_NETHER_BRICK_WALL.defaultBlockState();
		BlockState blackBanner = Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState();
		set(level, arrival, 19, 3, 66, redBanner);
		set(level, arrival, 19, 3, 69, blackBanner);
		set(level, arrival, 19, 3, 72, redBanner);

		// Munitions barrels along south wall
		BlockState barrelUp = Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP);
		set(level, arrival, 15, 0, 75, barrelUp);
		set(level, arrival, 16, 0, 75, barrelUp);
		set(level, arrival, 17, 0, 75, barrelUp);

		// Hanging soul lanterns
		placeHangingLantern(level, arrival, 16, 5, 66, 1, true);
		placeHangingLantern(level, arrival, 16, 5, 72, 1, true);
	}

	/**
	 * Decorates the Ruined Study alcove inside the Ruined Throne Castle (west alcove: x = -21..-13, z = +106..+118).
	 */
	public static void decorateRuinedStudy(final ServerLevel level, final BlockPos arrival) {
		// Low broken partition walls with wide arched opening to the nave
		for (int z = 106; z <= 118; z++) {
			if (z == 106 || z == 118) {
				for (int x = -21; x <= -13; x++) {
					for (int dy = 0; dy <= 5; dy++) {
						if (dy < 4 || Math.floorMod(x + z, 2) == 0) {
							set(level, arrival, x, dy, z, wallBlock(x, dy, z));
						}
					}
				}
			}
		}
		// Bookshelves & chiseled bookshelves along west wall (x = -21)
		for (int z = 108; z <= 116; z++) {
			if (z == 112) {
				continue; // shattered gap
			}
			set(level, arrival, -20, 0, z, Blocks.BOOKSHELF.defaultBlockState());
			set(level, arrival, -20, 1, z, z % 2 == 0 ? Blocks.CHISELED_BOOKSHELF.defaultBlockState() : Blocks.BOOKSHELF.defaultBlockState());
			if (z % 3 != 0) {
				set(level, arrival, -20, 2, z, Blocks.BOOKSHELF.defaultBlockState());
			}
		}
		// Lectern & study desk
		set(level, arrival, -16, 0, 112, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.EAST));
		set(level, arrival, -17, 0, 110, Blocks.DARK_OAK_FENCE.defaultBlockState());
		set(level, arrival, -17, 1, 110, Blocks.SOUL_LANTERN.defaultBlockState());
		// Cobwebs and fallen masonry
		set(level, arrival, -20, 3, 108, Blocks.COBWEB.defaultBlockState());
		set(level, arrival, -19, 0, 112, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState());
		set(level, arrival, -18, 0, 115, Blocks.CRACKED_NETHER_BRICKS.defaultBlockState());
	}

	/**
	 * Decorates the Ruined Throne Dais at the south end of the Ruined Throne Castle (z = +122..+128).
	 */
	public static void decorateThroneDais(final ServerLevel level, final BlockPos arrival) {
		// Red nether brick ceremonial runner leading to the dais
		for (int z = 96; z <= 121; z++) {
			for (int x = -2; x <= 2; x++) {
				BlockState runner = Math.abs(x) == 2 ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
					: Blocks.RED_NETHER_BRICKS.defaultBlockState();
				set(level, arrival, x, -1, z, runner);
			}
		}
		// Raised 2-tier dais (x = -6..+6, z = 122..128)
		for (int x = -6; x <= 6; x++) {
			for (int z = 122; z <= 128; z++) {
				set(level, arrival, x, 0, z, Math.abs(x) == 6 || z == 122
					? Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH)
					: Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
			}
		}
		for (int x = -4; x <= 4; x++) {
			for (int z = 124; z <= 128; z++) {
				set(level, arrival, x, 1, z, Math.abs(x) == 4 ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
					: Blocks.RED_NETHER_BRICKS.defaultBlockState());
			}
		}
		// Shattered high-backed throne at (0, 2, 127)
		set(level, arrival, 0, 2, 126, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
		set(level, arrival, -1, 2, 126, Blocks.GILDED_BLACKSTONE.defaultBlockState());
		set(level, arrival, 1, 2, 126, Blocks.GILDED_BLACKSTONE.defaultBlockState());
		for (int dy = 2; dy <= 7; dy++) {
			set(level, arrival, 0, dy, 127, dy % 2 == 0 ? Blocks.GILDED_BLACKSTONE.defaultBlockState() : basaltPillar());
			if (dy <= 5) {
				set(level, arrival, -1, dy, 127, wallBlock(-1, dy, 127));
				set(level, arrival, 1, dy, 127, wallBlock(1, dy, 127));
			}
		}
		// Soul braziers flanking the throne
		placeBrazier(level, arrival, -5, 1, 124, true);
		placeBrazier(level, arrival, 5, 1, 124, true);
	}

	private static void buildRoomShell(
		final ServerLevel level,
		final BlockPos arrival,
		final int minX,
		final int maxX,
		final int minZ,
		final int maxZ,
		final int height,
		final int doorX,
		final int doorMinZ,
		final int doorMaxZ
	) {
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				boolean wall = x == minX || x == maxX || z == minZ || z == maxZ;
				boolean doorway = x == doorX && z >= doorMinZ && z <= doorMaxZ;
				for (int dy = 0; dy <= height; dy++) {
					if (dy == height) {
						set(level, arrival, x, dy, z, wallBlock(x, dy, z));
					} else if (wall && !(doorway && dy < 4)) {
						set(level, arrival, x, dy, z, wallBlock(x, dy, z));
					} else {
						set(level, arrival, x, dy, z, Blocks.AIR.defaultBlockState());
					}
				}
			}
		}
	}

	static void set(final ServerLevel level, final BlockPos origin, final int dx, final int dy, final int dz, final BlockState state) {
		level.setBlock(origin.offset(dx, dy, dz), state, FLAGS);
	}
}
