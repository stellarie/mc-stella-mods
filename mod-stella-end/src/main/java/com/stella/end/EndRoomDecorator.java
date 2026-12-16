package com.stella.end;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Modular interior room and prop presets for The Obsidian Crown.
 * Assigns each room a tier-appropriate theme:
 * - Ground Tier (Floors 1-2): Grand Atrium, Banquet Hall, Guard Quarters, Armory.
 * - Mid Tier (Floors 3-4): Library, Living Hall, Council Chamber.
 * - Upper Tier (Floors 5-6): Royal Bedroom, Study, Sanctum Hall.
 * All prop placements respect calm cells, doorways, stairs, and 4b+ combat-route headroom.
 */
final class EndRoomDecorator {
	private static final int TOP = EndCastle.FLOOR_HEIGHT - 1;

	enum RoomType {
		GRAND_ATRIUM,
		BANQUET_HALL,
		GUARD_QUARTERS,
		ARMORY,
		LIBRARY,
		LIVING_HALL,
		COUNCIL_CHAMBER,
		ROYAL_BEDROOM,
		STUDY,
		SANCTUM_HALL
	}

	private static final RoomType[] GROUND_TIER = {
		RoomType.GRAND_ATRIUM, RoomType.BANQUET_HALL, RoomType.GUARD_QUARTERS, RoomType.ARMORY
	};
	private static final RoomType[] MID_TIER = {
		RoomType.LIBRARY, RoomType.LIVING_HALL, RoomType.COUNCIL_CHAMBER
	};
	private static final RoomType[] UPPER_TIER = {
		RoomType.ROYAL_BEDROOM, RoomType.STUDY, RoomType.SANCTUM_HALL
	};

	private EndRoomDecorator() {
	}

	static void decorateFloor(final CastleSite site, final CastleLayout.FloorPlan plan, final Random random) {
		int floor = plan.number();
		int slab = EndCastle.slabY(floor);
		RoomType[] pool = floor <= 2 ? GROUND_TIER : floor <= 4 ? MID_TIER : UPPER_TIER;
		for (int room = 1; room <= plan.roomCount(); room++) {
			int id = room;
			List<int[]> edges = new ArrayList<>();
			for (int[] edge : plan.edges()) {
				if (plan.room(edge[0], edge[1]) == id) {
					edges.add(edge);
				}
			}
			if (edges.isEmpty()) {
				continue;
			}
			RoomType type = pool[(room - 1) % pool.length];
			decorateRoom(site, plan, type, edges, slab, random);
		}
	}

	private static void decorateRoom(
		final CastleSite site, final CastleLayout.FloorPlan plan, final RoomType type,
		final List<int[]> edges, final int slab, final Random random
	) {
		int[] anchor = edges.get(random.nextInt(edges.size()));
		int ax = anchor[0];
		int az = anchor[1];
		Direction toWall = Direction.from2DDataValue(anchor[2]);
		Direction inward = toWall.getOpposite();
		int y = slab + 1;

		switch (type) {
			case GRAND_ATRIUM -> decorateGrandAtrium(site, plan, ax, y, az, inward, slab);
			case BANQUET_HALL -> decorateBanquetHall(site, plan, ax, y, az, inward, slab);
			case GUARD_QUARTERS -> decorateGuardQuarters(site, plan, ax, y, az, inward);
			case ARMORY -> decorateArmory(site, plan, ax, y, az, inward);
			case LIBRARY -> decorateLibrary(site, plan, ax, y, az, inward);
			case LIVING_HALL -> decorateLivingHall(site, plan, ax, y, az, inward);
			case COUNCIL_CHAMBER -> decorateCouncilChamber(site, plan, ax, y, az, inward, slab);
			case ROYAL_BEDROOM -> decorateRoyalBedroom(site, plan, ax, y, az, inward);
			case STUDY -> decorateStudy(site, plan, ax, y, az, inward);
			case SANCTUM_HALL -> decorateSanctumHall(site, plan, ax, y, az, inward, slab);
		}
	}

	/** Grand Atrium: carpet runner, basalt pillars, hanging soul-lantern chandelier, paired banners. */
	static void decorateGrandAtrium(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward, final int slab
	) {
		Direction side = inward.getClockWise();
		placePillar(site, plan, x + side.getStepX(), y, z + side.getStepZ(), 4);
		placePillar(site, plan, x - side.getStepX(), y, z - side.getStepZ(), 4);
		placeBanner(site, plan, x, y + 3, z, inward, true);
		for (int step = 0; step < 3; step++) {
			putCalm(site, plan, x + inward.getStepX() * step, y, z + inward.getStepZ() * step, CastleBlocks.PURPLE_CARPET);
		}
		placeChandelier(site, x + inward.getStepX() * 2, slab + TOP, z + inward.getStepZ() * 2);
	}

	/** Banquet Hall: long dark-oak table with flanking chairs and overhead soul chandelier. */
	static void decorateBanquetHall(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward, final int slab
	) {
		Direction along = inward.getClockWise();
		int tx = x + inward.getStepX();
		int tz = z + inward.getStepZ();
		for (int i = -1; i <= 1; i++) {
			int cx = tx + along.getStepX() * i;
			int cz = tz + along.getStepZ() * i;
			if (putCalm(site, plan, cx, y, cz, CastleBlocks.FENCE)) {
				site.putIfAir(cx, y + 1, cz, CastleBlocks.slab(Blocks.DARK_OAK_SLAB, SlabType.BOTTOM));
			}
			int sx = cx + inward.getStepX();
			int sz = cz + inward.getStepZ();
			putCalm(site, plan, sx, y, sz, CastleBlocks.stair(Blocks.DARK_OAK_STAIRS, inward.getOpposite(), Half.BOTTOM));
		}
		placeChandelier(site, tx, slab + TOP, tz);
	}

	/** Guard Quarters: bunk bed alcove, side table, stacked supply barrels. */
	static void decorateGuardQuarters(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward
	) {
		Direction side = inward.getClockWise();
		// Lower and upper bunk
		if (putCalm(site, plan, x, y, z, CastleBlocks.DARK_PLANKS)) {
			site.putIfAir(x, y + 1, z, CastleBlocks.RED_CARPET);
			site.putIfAir(x, y + 2, z, CastleBlocks.slab(Blocks.DARK_OAK_SLAB, SlabType.TOP));
		}
		int bx = x + side.getStepX();
		int bz = z + side.getStepZ();
		if (putCalm(site, plan, bx, y, bz, CastleBlocks.FENCE)) {
			site.putIfAir(bx, y + 1, bz, CastleBlocks.FENCE);
			site.putIfAir(bx, y + 2, bz, CastleBlocks.FENCE);
		}
		// Stacked barrels
		int rx = x - side.getStepX();
		int rz = z - side.getStepZ();
		BlockState barrel = Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP);
		if (putCalm(site, plan, rx, y, rz, barrel)) {
			site.putIfAir(rx, y + 1, rz, barrel);
		}
	}

	/** Armory: smithing table, anvil, grindstone, and blackstone armor display pedestal. */
	static void decorateArmory(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward
	) {
		Direction side = inward.getClockWise();
		putCalm(site, plan, x, y, z, CastleBlocks.SMITHING_TABLE);
		putCalm(site, plan, x + side.getStepX(), y, z + side.getStepZ(), CastleBlocks.anvil(inward));
		putCalm(site, plan, x - side.getStepX(), y, z - side.getStepZ(), CastleBlocks.GRINDSTONE);
		int px = x + inward.getStepX();
		int pz = z + inward.getStepZ();
		if (putCalm(site, plan, px, y, pz, CastleBlocks.POLISHED_BLACKSTONE)) {
			site.putIfAir(px, y + 1, pz, CastleBlocks.BARS);
			site.putIfAir(px, y + 2, pz, CastleBlocks.SOUL_LANTERN);
		}
	}

	/** Library: tall bookshelf alcove, reading lectern, and lit candles. */
	static void decorateLibrary(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward
	) {
		Direction side = inward.getClockWise();
		for (int i = -1; i <= 1; i++) {
			int sx = x + side.getStepX() * i;
			int sz = z + side.getStepZ() * i;
			if (putCalm(site, plan, sx, y, sz, CastleBlocks.BOOKSHELF)) {
				site.putIfAir(sx, y + 1, sz, CastleBlocks.BOOKSHELF);
				site.putIfAir(sx, y + 2, sz, CastleBlocks.BOOKSHELF);
			}
		}
		int lx = x + inward.getStepX();
		int lz = z + inward.getStepZ();
		putCalm(site, plan, lx, y, lz, CastleBlocks.lectern(inward));
		putCalm(site, plan, lx + side.getStepX(), y, lz + side.getStepZ(), CastleBlocks.candle(3));
	}

	/** Living Hall: blackstone hearth with soul lantern glow, flanking seating, low table, wall banner. */
	static void decorateLivingHall(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward
	) {
		Direction side = inward.getClockWise();
		if (putCalm(site, plan, x, y, z, CastleBlocks.POLISHED_BLACKSTONE)) {
			site.putIfAir(x, y + 1, z, CastleBlocks.SOUL_LANTERN);
			site.putIfAir(x, y + 2, z, CastleBlocks.BLACKSTONE_BRICKS);
		}
		placeBanner(site, plan, x + side.getStepX(), y + 2, z + side.getStepZ(), inward, false);
		int tx = x + inward.getStepX();
		int tz = z + inward.getStepZ();
		putCalm(site, plan, tx, y, tz, CastleBlocks.slab(Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, SlabType.BOTTOM));
		putCalm(site, plan, tx + side.getStepX(), y, tz + side.getStepZ(), CastleBlocks.stair(Blocks.DARK_OAK_STAIRS, side.getOpposite(), Half.BOTTOM));
		putCalm(site, plan, tx - side.getStepX(), y, tz - side.getStepZ(), CastleBlocks.stair(Blocks.DARK_OAK_STAIRS, side, Half.BOTTOM));
	}

	/** Council Chamber: gilded blackstone council table, flanking seats, banners, overhead chandelier. */
	static void decorateCouncilChamber(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward, final int slab
	) {
		Direction side = inward.getClockWise();
		int cx = x + inward.getStepX();
		int cz = z + inward.getStepZ();
		putCalm(site, plan, cx, y, cz, CastleBlocks.GILDED_BLACKSTONE);
		putCalm(site, plan, cx + side.getStepX(), y, cz + side.getStepZ(), CastleBlocks.stair(Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, side.getOpposite(), Half.BOTTOM));
		putCalm(site, plan, cx - side.getStepX(), y, cz - side.getStepZ(), CastleBlocks.stair(Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, side, Half.BOTTOM));
		placeBanner(site, plan, x, y + 3, z, inward, true);
		placeChandelier(site, cx, slab + TOP, cz);
	}

	/** Royal Bedroom: canopy bed, bedside soul lamp, writing lectern, purple rug. */
	static void decorateRoyalBedroom(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward
	) {
		Direction side = inward.getClockWise();
		if (putCalm(site, plan, x, y, z, CastleBlocks.PURPLE_WOOL)) {
			site.putIfAir(x, y + 1, z, CastleBlocks.PURPLE_CARPET);
			site.putIfAir(x, y + 3, z, CastleBlocks.slab(Blocks.DARK_OAK_SLAB, SlabType.TOP));
		}
		int bx = x + inward.getStepX();
		int bz = z + inward.getStepZ();
		if (putCalm(site, plan, bx, y, bz, CastleBlocks.BLACK_WOOL)) {
			site.putIfAir(bx, y + 1, bz, CastleBlocks.PURPLE_CARPET);
			site.putIfAir(bx, y + 3, bz, CastleBlocks.slab(Blocks.DARK_OAK_SLAB, SlabType.TOP));
		}
		// Bedside soul lamp
		int lx = x + side.getStepX();
		int lz = z + side.getStepZ();
		if (putCalm(site, plan, lx, y, lz, CastleBlocks.DARK_PLANKS)) {
			site.putIfAir(lx, y + 1, lz, CastleBlocks.SOUL_LANTERN);
		}
		// Writing desk
		putCalm(site, plan, x - side.getStepX(), y, z - side.getStepZ(), CastleBlocks.lectern(inward));
	}

	/** Study: bookshelves, reading desk with lectern and candles, amethyst accent. */
	static void decorateStudy(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward
	) {
		Direction side = inward.getClockWise();
		if (putCalm(site, plan, x, y, z, CastleBlocks.BOOKSHELF)) {
			site.putIfAir(x, y + 1, z, CastleBlocks.BOOKSHELF);
		}
		putCalm(site, plan, x + side.getStepX(), y, z + side.getStepZ(), CastleBlocks.lectern(inward));
		int rx = x - side.getStepX();
		int rz = z - side.getStepZ();
		if (putCalm(site, plan, rx, y, rz, CastleBlocks.AMETHYST)) {
			site.putIfAir(rx, y + 1, rz, CastleBlocks.amethystCluster(Direction.UP));
		}
		putCalm(site, plan, x + inward.getStepX(), y, z + inward.getStepZ(), CastleBlocks.GRAY_CARPET);
	}

	/** Sanctum Hall: gilded blackstone runner, basalt pillars, soul lanterns, amethyst accents. */
	static void decorateSanctumHall(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction inward, final int slab
	) {
		Direction side = inward.getClockWise();
		placePillar(site, plan, x + side.getStepX(), y, z + side.getStepZ(), 5);
		placePillar(site, plan, x - side.getStepX(), y, z - side.getStepZ(), 5);
		if (putCalm(site, plan, x, y, z, CastleBlocks.GILDED_BLACKSTONE)) {
			site.putIfAir(x, y + 1, z, CastleBlocks.SOUL_LANTERN);
		}
		placeChandelier(site, x + inward.getStepX(), slab + TOP, z + inward.getStepZ());
	}

	// -- Reusable prop primitives ---------------------------------------------------------------------------------------

	private static boolean putCalm(final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final BlockState state) {
		if (!plan.calm(x, z) || !site.get(x, y, z).isAir()) {
			return false;
		}
		site.put(x, y, z, state);
		return true;
	}

	private static void placePillar(final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final int height) {
		if (!plan.calm(x, z) || !site.get(x, y, z).isAir()) {
			return;
		}
		for (int up = 0; up < height; up++) {
			site.putIfAir(x, y + up, z, up == 0 ? CastleBlocks.POLISHED_BLACKSTONE : CastleBlocks.BASALT_PILLAR);
		}
	}

	private static void placeBanner(
		final CastleSite site, final CastleLayout.FloorPlan plan, final int x, final int y, final int z, final Direction facing, final boolean purple
	) {
		if (!plan.calm(x, z) || !site.get(x, y, z).isAir()) {
			return;
		}
		BlockState banner = (purple ? Blocks.WALL_BANNER.purple() : Blocks.WALL_BANNER.black()).defaultBlockState()
			.setValue(WallBannerBlock.FACING, facing);
		site.put(x, y, z, banner);
	}

	private static void placeChandelier(final CastleSite site, final int x, final int ceilingY, final int z) {
		if (!site.get(x, ceilingY, z).isAir()) {
			return;
		}
		site.putShaped(x, ceilingY, z, CastleBlocks.CHAIN);
		site.putShaped(x, ceilingY - 1, z, CastleBlocks.CHAIN);
		site.putIfAir(x, ceilingY - 2, z, CastleBlocks.HANGING_SOUL_LANTERN);
	}
}
