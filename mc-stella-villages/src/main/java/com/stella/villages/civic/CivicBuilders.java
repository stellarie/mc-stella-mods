package com.stella.villages.civic;

import com.stella.villages.patrol.OutdoorSpot;
import com.stella.villages.patrol.PatrolService;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Procedural builders for village civic landmarks: Notice Board, Bell Pavilion, Duke's Hall, and Training Yard.
 * Every builder validates its footprint with {@link OutdoorSpot} and respects {@link PatrolService#HEAD_BELL_RADIUS}.
 */
public final class CivicBuilders {
	public static final String NOTICE_BOARD_KEY = "notice_board";
	public static final String BELL_PAVILION_KEY = "bell_pavilion";
	public static final String DUKES_HALL_KEY = "dukes_hall";
	public static final String TRAINING_YARD_KEY = "training_yard";

	/** Minimum Chebyshev clearance around the village bell so bell access is never obstructed. */
	public static final int BELL_CLEARANCE_RADIUS = 1;
	/** Maximum search radius around the bell, derived from the head's bell guard radius. */
	public static final int SEARCH_RADIUS = PatrolService.HEAD_BELL_RADIUS;

	private static final List<LandmarkBuilder> ALL = List.of(
		new LandmarkBuilder(NOTICE_BOARD_KEY, 1, 1, 2, CivicBuilders::buildNoticeBoard),
		new LandmarkBuilder(BELL_PAVILION_KEY, 3, 3, 3, CivicBuilders::buildBellPavilion),
		new LandmarkBuilder(DUKES_HALL_KEY, 3, 3, 3, CivicBuilders::buildDukesHall),
		new LandmarkBuilder(TRAINING_YARD_KEY, 3, 3, 3, CivicBuilders::buildTrainingYard)
	);

	private CivicBuilders() {
	}

	public static List<LandmarkBuilder> all() {
		return ALL;
	}

	public static Optional<LandmarkBuilder> byKey(final String key) {
		return ALL.stream().filter(builder -> builder.key().equals(key)).findFirst();
	}

	/**
	 * Validates that a rectangular footprint anchored at {@code origin} is safe to build on:
	 * loaded, within {@link #SEARCH_RADIUS} of the bell, clear of the bell's access ring,
	 * outdoors at street level per {@link OutdoorSpot#isOutdoor(ServerLevel, BlockPos, int)},
	 * supported by sturdy non-fluid non-path ground, and completely air inside the build volume.
	 */
	public static boolean isFootprintSafe(
		final ServerLevel level,
		final BlockPos origin,
		final int width,
		final int depth,
		final int height,
		final BlockPos bell
	) {
		for (int dx = 0; dx < width; dx++) {
			for (int dz = 0; dz < depth; dz++) {
				BlockPos col = origin.offset(dx, 0, dz);
				if (!level.hasChunkAt(col)) {
					return false;
				}
				int bellDist = Math.max(Math.abs(col.getX() - bell.getX()), Math.abs(col.getZ() - bell.getZ()));
				if (bellDist <= BELL_CLEARANCE_RADIUS || bellDist > SEARCH_RADIUS) {
					return false;
				}
				if (!OutdoorSpot.isOutdoor(level, col, bell.getY())) {
					return false;
				}
				BlockPos support = col.below();
				BlockState supportState = level.getBlockState(support);
				if (!level.getFluidState(support).isEmpty()
					|| !supportState.isFaceSturdy(level, support, Direction.UP)
					|| isPreservedGround(supportState)) {
					return false;
				}
				for (int dy = 0; dy < height; dy++) {
					BlockPos cell = col.above(dy);
					if (!level.getBlockState(cell).isAir() || !level.getFluidState(cell).isEmpty()) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/** Searches outward ring by ring from the bell for the nearest safe outdoor footprint. */
	public static Optional<BlockPos> findSafeSite(
		final ServerLevel level,
		final BlockPos bell,
		final int width,
		final int depth,
		final int height
	) {
		for (int radius = BELL_CLEARANCE_RADIUS + 1; radius <= SEARCH_RADIUS; radius++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
						continue;
					}
					int x = bell.getX() + dx;
					int z = bell.getZ() + dz;
					if (!level.hasChunkAt(new BlockPos(x, bell.getY(), z))) {
						continue;
					}
					int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
					BlockPos origin = new BlockPos(x, y, z);
					if (isFootprintSafe(level, origin, width, depth, height, bell)) {
						return Optional.of(origin);
					}
				}
			}
		}
		return Optional.empty();
	}

	private static boolean isPreservedGround(final BlockState state) {
		Block block = state.getBlock();
		return block == Blocks.DIRT_PATH
			|| block == Blocks.GRAVEL
			|| block == Blocks.COBBLESTONE
			|| block == Blocks.MOSSY_COBBLESTONE
			|| block == Blocks.OAK_PLANKS
			|| block == Blocks.SPRUCE_PLANKS
			|| block == Blocks.BIRCH_PLANKS
			|| block == Blocks.DARK_OAK_PLANKS
			|| block == Blocks.STONE_BRICKS
			|| block == Blocks.BRICKS
			|| block == Blocks.BELL
			|| block == Blocks.LECTERN;
	}

	private static void buildNoticeBoard(final ServerLevel level, final BlockPos origin) {
		level.setBlockAndUpdate(origin, Blocks.LECTERN.defaultBlockState());
	}

	private static void buildBellPavilion(final ServerLevel level, final BlockPos origin) {
		// Four open corner posts with an overhead slab canopy so patrols can walk freely underneath.
		int[][] corners = {{0, 0}, {2, 0}, {0, 2}, {2, 2}};
		for (int[] corner : corners) {
			level.setBlockAndUpdate(origin.offset(corner[0], 0, corner[1]), Blocks.OAK_FENCE.defaultBlockState());
			level.setBlockAndUpdate(origin.offset(corner[0], 1, corner[1]), Blocks.OAK_FENCE.defaultBlockState());
		}
		for (int dx = 0; dx < 3; dx++) {
			for (int dz = 0; dz < 3; dz++) {
				level.setBlockAndUpdate(origin.offset(dx, 2, dz), Blocks.OAK_SLAB.defaultBlockState());
			}
		}
	}

	private static void buildDukesHall(final ServerLevel level, final BlockPos origin) {
		// Open-air stone-and-timber dais with a central seat and clear front access.
		int[][] corners = {{0, 0}, {2, 0}, {0, 2}, {2, 2}};
		for (int[] corner : corners) {
			level.setBlockAndUpdate(origin.offset(corner[0], 0, corner[1]), Blocks.STRIPPED_OAK_LOG.defaultBlockState());
			level.setBlockAndUpdate(origin.offset(corner[0], 1, corner[1]), Blocks.OAK_FENCE.defaultBlockState());
		}
		level.setBlockAndUpdate(origin.offset(1, 0, 2), Blocks.OAK_STAIRS.defaultBlockState());
		for (int dx = 0; dx < 3; dx++) {
			for (int dz = 0; dz < 3; dz++) {
				level.setBlockAndUpdate(origin.offset(dx, 2, dz), Blocks.STONE_BRICK_SLAB.defaultBlockState());
			}
		}
	}

	private static void buildTrainingYard(final ServerLevel level, final BlockPos origin) {
		// Compact sparring corner with a target block, hay bale, and corner fence posts.
		level.setBlockAndUpdate(origin.offset(1, 0, 2), Blocks.TARGET.defaultBlockState());
		level.setBlockAndUpdate(origin.offset(0, 0, 2), Blocks.HAY_BLOCK.defaultBlockState());
		level.setBlockAndUpdate(origin.offset(0, 0, 0), Blocks.OAK_FENCE.defaultBlockState());
		level.setBlockAndUpdate(origin.offset(2, 0, 0), Blocks.OAK_FENCE.defaultBlockState());
	}

	@FunctionalInterface
	public interface Placer {
		void place(ServerLevel level, BlockPos origin);
	}

	public record LandmarkBuilder(String key, int width, int depth, int height, Placer placer) {
		public Optional<BlockPos> tryPlace(final ServerLevel level, final BlockPos bell) {
			Optional<BlockPos> site = findSafeSite(level, bell, this.width, this.depth, this.height);
			site.ifPresent(origin -> this.placer.place(level, origin));
			return site;
		}
	}
}
