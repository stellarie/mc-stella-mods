package com.stella.end;

import java.util.Random;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/** The courtyard in the heart of floors 1 to 3: grass, flowers, a fountain and a few trees, open up to the floor 4 slab. */
final class CastleCourtyard {
	private static final CastleLayout.Rect YARD = CastleLayout.COURTYARD;
	/** The fountain basin: a square ring of brick round four by four cells of water. */
	private static final int BASIN_FROM = 13;
	private static final int BASIN_TO = 18;
	private static final int[][] TREES = {{11, 11}, {20, 12}, {12, 20}};

	private CastleCourtyard() {
	}

	static void build(final CastleSite site) {
		Random random = site.random(21);
		int ground = EndCastle.slabY(1);
		int y = ground + 1;
		BlockState[] flowers = {
			Blocks.ALLIUM.defaultBlockState(), Blocks.AZURE_BLUET.defaultBlockState(), Blocks.CORNFLOWER.defaultBlockState(),
			Blocks.OXEYE_DAISY.defaultBlockState(), Blocks.LILY_OF_THE_VALLEY.defaultBlockState(), Blocks.POPPY.defaultBlockState()
		};
		for (int x = YARD.x0(); x <= YARD.x1(); x++) {
			for (int z = YARD.z0(); z <= YARD.z1(); z++) {
				boolean path = x == 15 || x == 16 || z == 15 || z == 16;
				BlockState floorState;
				if (path) {
					floorState = (x + z) % 3 == 0 ? CastleBlocks.TUFF_BRICKS : CastleBlocks.POLISHED_BLACKSTONE;
				} else {
					floorState = random.nextInt(8) == 0 ? CastleBlocks.COARSE : CastleBlocks.GRASS;
				}
				site.put(x, ground, z, floorState);
				boolean basin = x >= BASIN_FROM && x <= BASIN_TO && z >= BASIN_FROM && z <= BASIN_TO;
				if (!basin && !path) {
					int roll = random.nextInt(10);
					if (roll < 4) {
						site.put(x, y, z, CastleBlocks.SHORT_GRASS);
					} else if (roll < 6) {
						site.put(x, y, z, flowers[random.nextInt(flowers.length)]);
					}
				}
			}
		}
		fountain(site, ground);
		for (int[] tree : TREES) {
			tree(site, tree[0], tree[1], ground + 1, 7 + random.nextInt(4), random);
		}
		upperArches(site);
	}

	/** A ring of blackstone masonry one block high, water inside, and a basalt pillar in the middle with soul lanterns on the rim. */
	private static void fountain(final CastleSite site, final int ground) {
		int y = ground + 1;
		for (int x = BASIN_FROM; x <= BASIN_TO; x++) {
			for (int z = BASIN_FROM; z <= BASIN_TO; z++) {
				boolean rim = x == BASIN_FROM || x == BASIN_TO || z == BASIN_FROM || z == BASIN_TO;
				site.put(x, ground, z, CastleBlocks.BLACKSTONE_BRICKS);
				site.put(x, y, z, rim ? CastleBlocks.masonry(x, y, z) : CastleBlocks.WATER);
			}
		}
		for (int x = 15; x <= 16; x++) {
			for (int z = 15; z <= 16; z++) {
				for (int up = 0; up < 3; up++) {
					site.put(x, y + up, z, up == 1 ? CastleBlocks.GILDED_BLACKSTONE : CastleBlocks.BASALT_PILLAR);
				}
				site.put(x, y + 3, z, CastleBlocks.slab(Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, SlabType.BOTTOM));
			}
		}
		site.put(BASIN_FROM, y + 1, BASIN_FROM, CastleBlocks.SOUL_LANTERN);
		site.put(BASIN_TO, y + 1, BASIN_TO, CastleBlocks.SOUL_LANTERN);
		site.put(BASIN_FROM, y + 1, BASIN_TO, CastleBlocks.amethystCluster(Direction.UP));
		site.put(BASIN_TO, y + 1, BASIN_FROM, CastleBlocks.amethystCluster(Direction.UP));
	}

	/** An oak that never decays: a trunk and a rounded crown. Leaves leave the walls and the doorways alone. */
	private static void tree(final CastleSite site, final int x, final int z, final int base, final int height, final Random random) {
		for (int up = 0; up < height; up++) {
			site.put(x, base + up, z, CastleBlocks.LOG);
		}
		for (int layer = -2; layer <= 1; layer++) {
			int radius = layer <= -1 ? 2 : 1;
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					boolean corner = Math.abs(dx) == radius && Math.abs(dz) == radius;
					if (corner && random.nextBoolean()) {
						continue;
					}
					site.putIfAir(x + dx, base + height + layer, z + dz, CastleBlocks.LEAVES);
				}
			}
		}
		site.put(x, base + height, z, CastleBlocks.LOG);
	}

	/** Ribbed purpur arches and suspended violet luminous accents high under the floor 4 slab. */
	private static void upperArches(final CastleSite site) {
		int ceiling = EndCastle.slabY(4) - 1;
		BlockState pillarX = CastleBlocks.pillar(Direction.Axis.X);
		BlockState pillarZ = CastleBlocks.pillar(Direction.Axis.Z);
		for (int x = YARD.x0(); x <= YARD.x1(); x++) {
			site.put(x, ceiling, 15, pillarX);
			site.put(x, ceiling, 16, pillarX);
		}
		for (int z = YARD.z0(); z <= YARD.z1(); z++) {
			site.put(15, ceiling, z, pillarZ);
			site.put(16, ceiling, z, pillarZ);
		}
		// Haunched purpur stair ribs at each end of the cross-arches.
		for (int c : new int[] {15, 16}) {
			site.put(YARD.x0(), ceiling - 1, c, CastleBlocks.stair(Blocks.PURPUR_STAIRS, Direction.WEST, Half.TOP));
			site.put(YARD.x1(), ceiling - 1, c, CastleBlocks.stair(Blocks.PURPUR_STAIRS, Direction.EAST, Half.TOP));
			site.put(c, ceiling - 1, YARD.z0(), CastleBlocks.stair(Blocks.PURPUR_STAIRS, Direction.NORTH, Half.TOP));
			site.put(c, ceiling - 1, YARD.z1(), CastleBlocks.stair(Blocks.PURPUR_STAIRS, Direction.SOUTH, Half.TOP));
		}
		// Suspended violet chandelier at the centre of the courtyard void.
		for (int[] pair : new int[][] {{15, 15}, {16, 16}}) {
			site.putShaped(pair[0], ceiling - 1, pair[1], CastleBlocks.CHAIN);
			site.putShaped(pair[0], ceiling - 2, pair[1], CastleBlocks.CHAIN);
			site.put(pair[0], ceiling - 3, pair[1], CastleBlocks.OBSIDIAN);
			site.put(pair[0], ceiling - 4, pair[1], CastleBlocks.BARS);
		}
	}
}
