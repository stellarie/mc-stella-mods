package com.stella.end;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EndRodBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/** The castle's palette and the few block states that need properties set by hand. */
final class CastleBlocks {
	static final BlockState AIR = Blocks.AIR.defaultBlockState();
	static final BlockState BRICKS = Blocks.END_STONE_BRICKS.defaultBlockState();
	static final BlockState END_STONE = Blocks.END_STONE.defaultBlockState();
	static final BlockState PURPUR = Blocks.PURPUR_BLOCK.defaultBlockState();
	static final BlockState PILLAR = Blocks.PURPUR_PILLAR.defaultBlockState();
	static final BlockState OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState();
	static final BlockState CRYING_OBSIDIAN = Blocks.CRYING_OBSIDIAN.defaultBlockState();
	static final BlockState AMETHYST = Blocks.AMETHYST_BLOCK.defaultBlockState();
	static final BlockState AMETHYST_CLUSTER = Blocks.AMETHYST_CLUSTER.defaultBlockState();
	static final BlockState END_ROD = Blocks.END_ROD.defaultBlockState();
	static final BlockState BARRIER = Blocks.BARRIER.defaultBlockState();
	static final BlockState BRICK_WALL = Blocks.END_STONE_BRICK_WALL.defaultBlockState();
	static final BlockState COBBLE = Blocks.COBBLESTONE.defaultBlockState();
	static final BlockState CRACKED = Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
	static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
	static final BlockState COBWEB = Blocks.COBWEB.defaultBlockState();
	static final BlockState BARS = Blocks.IRON_BARS.defaultBlockState();
	static final BlockState PANE = Blocks.GLASS_PANE.defaultBlockState();
	static final BlockState STAINED_PANE = Blocks.STAINED_GLASS_PANE.purple().defaultBlockState();
	static final BlockState PURPLE_GLASS = Blocks.STAINED_GLASS.purple().defaultBlockState();
	static final BlockState MAGENTA_PANE = Blocks.STAINED_GLASS_PANE.magenta().defaultBlockState();
	static final BlockState CHAIN = Blocks.IRON_CHAIN.defaultBlockState();
	static final BlockState PLANKS = Blocks.SPRUCE_PLANKS.defaultBlockState();
	static final BlockState DARK_PLANKS = Blocks.DARK_OAK_PLANKS.defaultBlockState();
	static final BlockState FENCE = Blocks.DARK_OAK_FENCE.defaultBlockState();
	static final BlockState BOOKSHELF = Blocks.BOOKSHELF.defaultBlockState();
	static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
	static final BlockState COARSE = Blocks.COARSE_DIRT.defaultBlockState();
	static final BlockState SHORT_GRASS = Blocks.SHORT_GRASS.defaultBlockState();
	static final BlockState WATER = Blocks.WATER.defaultBlockState();
	static final BlockState LOG = Blocks.OAK_LOG.defaultBlockState();
	static final BlockState LEAVES = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
	static final BlockState HAY = Blocks.HAY_BLOCK.defaultBlockState();
	static final BlockState CAULDRON = Blocks.CAULDRON.defaultBlockState();

	// Obsidian Crown grey/blackstone material palette
	static final BlockState BLACKSTONE_BRICKS = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
	static final BlockState CRACKED_BLACKSTONE = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
	static final BlockState POLISHED_BLACKSTONE = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
	static final BlockState DEEPSLATE_BRICKS = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
	static final BlockState CRACKED_DEEPSLATE = Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
	static final BlockState BASALT_PILLAR = Blocks.POLISHED_BASALT.defaultBlockState();
	static final BlockState TUFF_BRICKS = Blocks.TUFF_BRICKS.defaultBlockState();
	static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
	static final BlockState GILDED_BLACKSTONE = Blocks.GILDED_BLACKSTONE.defaultBlockState();
	static final BlockState SOUL_LANTERN = Blocks.SOUL_LANTERN.defaultBlockState();
	static final BlockState HANGING_SOUL_LANTERN = Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
	static final BlockState SMITHING_TABLE = Blocks.SMITHING_TABLE.defaultBlockState();
	static final BlockState GRINDSTONE = Blocks.GRINDSTONE.defaultBlockState();
	static final BlockState BLACKSTONE_WALL = Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState();
	static final BlockState PURPLE_WOOL = Blocks.WOOL.purple().defaultBlockState();
	static final BlockState BLACK_WOOL = Blocks.WOOL.black().defaultBlockState();
	static final BlockState PURPLE_CARPET = Blocks.CARPET.purple().defaultBlockState();
	static final BlockState GRAY_CARPET = Blocks.CARPET.gray().defaultBlockState();
	static final BlockState RED_CARPET = Blocks.CARPET.red().defaultBlockState();

	private CastleBlocks() {
	}

	static BlockState stair(final Block block, final Direction facing, final Half half) {
		return block.defaultBlockState().setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, half);
	}

	static BlockState slab(final Block block, final SlabType type) {
		return block.defaultBlockState().setValue(SlabBlock.TYPE, type);
	}

	static BlockState pillar(final Direction.Axis axis) {
		return Blocks.PURPUR_PILLAR.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
	}

	static BlockState candle(final int count) {
		return Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.CANDLES, count).setValue(CandleBlock.LIT, true);
	}

	static BlockState chest(final Direction facing, final ChestType type) {
		return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing).setValue(ChestBlock.TYPE, type);
	}

	static BlockState endRod(final Direction facing) {
		return END_ROD.setValue(EndRodBlock.FACING, facing);
	}

	static BlockState amethystCluster(final Direction facing) {
		return AMETHYST_CLUSTER.setValue(AmethystClusterBlock.FACING, facing);
	}

	static BlockState basaltPillar(final Direction.Axis axis) {
		return BASALT_PILLAR.setValue(RotatedPillarBlock.AXIS, axis);
	}

	static BlockState lectern(final Direction facing) {
		return Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, facing);
	}

	static BlockState anvil(final Direction facing) {
		return Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, facing);
	}

	/**
	 * Deterministic clustered grey/blackstone masonry picker for The Obsidian Crown.
	 * Uses 3D spatial clustering so materials form natural stone courses instead of noisy static.
	 */
	static BlockState masonry(final int x, final int y, final int z) {
		int cx = Math.floorDiv(x, 2);
		int cy = Math.floorDiv(y, 2);
		int cz = Math.floorDiv(z, 2);
		int hash = (cx * 73856093) ^ (cy * 19349663) ^ (cz * 83492791);
		int bucket = Math.floorMod(hash, 20);
		if (bucket < 8) {
			return BLACKSTONE_BRICKS;
		}
		if (bucket < 13) {
			return DEEPSLATE_BRICKS;
		}
		if (bucket < 16) {
			return POLISHED_BLACKSTONE;
		}
		if (bucket < 18) {
			return CRACKED_BLACKSTONE;
		}
		if (bucket == 18) {
			return CRACKED_DEEPSLATE;
		}
		return GILDED_BLACKSTONE;
	}

	/** Trim course block alternating tuff bricks and calcite accents. */
	static BlockState trim(final int x, final int z) {
		return Math.floorMod(x + z, 5) == 0 ? CALCITE : TUFF_BRICKS;
	}
}
