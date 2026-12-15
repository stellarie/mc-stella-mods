package com.stella.tower;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a floor is made of: its walls', pillars' and upper floors' {@link TowerSkin}s, its lamps' look, and the
 * vanilla blocks of its ground, its stairs and its rails. A floor takes the theme of its archetype and its band
 * of ten floors (see {@link TowerArchetype#theme(int)}). Where a part lists several, each block draws one.
 */
public record TowerTheme(
	TowerSkin[] wall,
	TowerSkin pillar,
	TowerSkin[] floor,
	TowerLampSkin lamp,
	BlockState[] ground,
	BlockState runner,
	BlockState stair,
	BlockState step,
	BlockState rail,
	BlockState lantern,
	boolean crystals
) {
	/** The twelve distinct floor themes of the tower, drawn non-consecutively across floors. */
	public enum Preset {
		FORGOTTEN_CITADEL("Forgotten Citadel"),
		EMBER_FOUNDRY("Ember Foundry"),
		FROST_CATHEDRAL("Frost Cathedral"),
		VERDANT_RUINS("Verdant Ruins"),
		DROWNED_SANCTUARY("Drowned Sanctuary"),
		AMETHYST_HOLLOWS("Amethyst Hollows"),
		SUNKEN_NECROPOLIS("Sunken Necropolis"),
		CLOCKWORK_BASTION("Clockwork Bastion"),
		CELESTIAL_OBSERVATORY("Celestial Observatory"),
		SCARLET_GARDEN("Scarlet Garden"),
		GOLDEN_DOMINION("Golden Dominion"),
		VOID_MONASTERY("Void Monastery");

		private final String displayName;

		Preset(final String displayName) {
			this.displayName = displayName;
		}

		public String displayName() {
			return this.displayName;
		}
	}

	/** Non-consecutive deterministic theme selection for any floor: no two adjacent floors share a preset. */
	public static Preset presetFor(final int floor) {
		Preset[] all = Preset.values();
		int count = all.length;
		int f = Math.max(1, floor);
		int block = (f - 1) / count;
		int slot = (f - 1) % count;
		int[] order = shuffledOrder(block, count);
		if (block > 0 && slot == 0) {
			int[] prev = shuffledOrder(block - 1, count);
			if (order[0] == prev[count - 1]) {
				int swap = order[0];
				order[0] = order[1];
				order[1] = swap;
			}
		}
		return all[order[slot]];
	}

	private static int[] shuffledOrder(final int block, final int count) {
		int[] order = new int[count];
		for (int i = 0; i < count; i++) {
			order[i] = i;
		}
		java.util.Random rng = new java.util.Random(TowerPlan.mix(0x5448454DL ^ (block * 0x9E3779B97F4A7C15L)));
		for (int i = count - 1; i > 0; i--) {
			int j = rng.nextInt(i + 1);
			int tmp = order[i];
			order[i] = order[j];
			order[j] = tmp;
		}
		return order;
	}

	/** Returns the theme palette for the given floor using the 12-theme non-consecutive pool. */
	public static TowerTheme forFloor(final int floor) {
		return of(presetFor(floor));
	}

	/** Builds the block palette for one of the 12 distinct tower themes. */
	public static TowerTheme of(final Preset preset) {
		return switch (preset) {
			case FORGOTTEN_CITADEL -> new TowerTheme(
				skins(TowerSkin.STONE_BRICKS, TowerSkin.MOSSY_STONE_BRICKS), TowerSkin.POLISHED_DEEPSLATE,
				skins(TowerSkin.STONE_BRICKS, TowerSkin.COBBLESTONE), TowerLampSkin.SEA_LANTERN,
				states(Blocks.STONE_BRICKS.defaultBlockState(), Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
					Blocks.CRACKED_STONE_BRICKS.defaultBlockState(), Blocks.POLISHED_ANDESITE.defaultBlockState()),
				Blocks.POLISHED_ANDESITE.defaultBlockState(), Blocks.STONE_BRICK_STAIRS.defaultBlockState(),
				Blocks.STONE_BRICKS.defaultBlockState(), Blocks.STONE_BRICK_WALL.defaultBlockState(),
				Blocks.LANTERN.defaultBlockState(), false);
			case EMBER_FOUNDRY -> new TowerTheme(
				skins(TowerSkin.NETHER_BRICKS, TowerSkin.POLISHED_BLACKSTONE_BRICKS), TowerSkin.RED_NETHER_BRICKS,
				skins(TowerSkin.POLISHED_BLACKSTONE_BRICKS), TowerLampSkin.SHROOMLIGHT,
				states(Blocks.NETHER_BRICKS.defaultBlockState(), Blocks.CRACKED_NETHER_BRICKS.defaultBlockState(),
					Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), Blocks.BLACKSTONE.defaultBlockState()),
				Blocks.RED_NETHER_BRICKS.defaultBlockState(), Blocks.NETHER_BRICK_STAIRS.defaultBlockState(),
				Blocks.NETHER_BRICKS.defaultBlockState(), Blocks.NETHER_BRICK_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), false);
			case FROST_CATHEDRAL -> new TowerTheme(
				skins(TowerSkin.BLUE_ICE, TowerSkin.QUARTZ_BRICKS), TowerSkin.CALCITE,
				skins(TowerSkin.CALCITE, TowerSkin.BLUE_ICE), TowerLampSkin.SEA_LANTERN,
				states(Blocks.PACKED_ICE.defaultBlockState(), Blocks.BLUE_ICE.defaultBlockState(),
					Blocks.SNOW_BLOCK.defaultBlockState(), Blocks.CALCITE.defaultBlockState()),
				Blocks.QUARTZ_BRICKS.defaultBlockState(), Blocks.QUARTZ_STAIRS.defaultBlockState(),
				Blocks.QUARTZ_BRICKS.defaultBlockState(), Blocks.DIORITE_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), false);
			case VERDANT_RUINS -> new TowerTheme(
				skins(TowerSkin.MOSSY_STONE_BRICKS, TowerSkin.MUD_BRICKS), TowerSkin.MOSSY_STONE_BRICKS,
				skins(TowerSkin.MUD_BRICKS, TowerSkin.STONE_BRICKS), TowerLampSkin.VERDANT_FROGLIGHT,
				states(Blocks.MOSSY_STONE_BRICKS.defaultBlockState(), Blocks.MOSS_BLOCK.defaultBlockState(),
					Blocks.MUD_BRICKS.defaultBlockState(), Blocks.STONE_BRICKS.defaultBlockState()),
				Blocks.MOSSY_COBBLESTONE.defaultBlockState(), Blocks.MOSSY_STONE_BRICK_STAIRS.defaultBlockState(),
				Blocks.MOSSY_STONE_BRICKS.defaultBlockState(), Blocks.MOSSY_STONE_BRICK_WALL.defaultBlockState(),
				Blocks.LANTERN.defaultBlockState(), false);
			case DROWNED_SANCTUARY -> new TowerTheme(
				skins(TowerSkin.PRISMARINE_BRICKS, TowerSkin.DARK_PRISMARINE), TowerSkin.DARK_PRISMARINE,
				skins(TowerSkin.DARK_PRISMARINE), TowerLampSkin.SEA_LANTERN,
				states(Blocks.PRISMARINE.defaultBlockState(), Blocks.PRISMARINE_BRICKS.defaultBlockState(),
					Blocks.DARK_PRISMARINE.defaultBlockState()),
				Blocks.DARK_PRISMARINE.defaultBlockState(), Blocks.PRISMARINE_BRICK_STAIRS.defaultBlockState(),
				Blocks.PRISMARINE_BRICKS.defaultBlockState(), Blocks.PRISMARINE_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), false);
			case AMETHYST_HOLLOWS -> new TowerTheme(
				skins(TowerSkin.CALCITE, TowerSkin.TUFF, TowerSkin.SMOOTH_BASALT), TowerSkin.AMETHYST_BLOCK,
				skins(TowerSkin.TUFF, TowerSkin.CALCITE), TowerLampSkin.PEARLESCENT_FROGLIGHT,
				states(Blocks.CALCITE.defaultBlockState(), Blocks.TUFF.defaultBlockState(),
					Blocks.SMOOTH_BASALT.defaultBlockState(), Blocks.AMETHYST_BLOCK.defaultBlockState()),
				Blocks.CALCITE.defaultBlockState(), Blocks.TUFF_STAIRS.defaultBlockState(),
				Blocks.TUFF.defaultBlockState(), Blocks.TUFF_WALL.defaultBlockState(),
				Blocks.LANTERN.defaultBlockState(), true);
			case SUNKEN_NECROPOLIS -> new TowerTheme(
				skins(TowerSkin.DEEPSLATE_TILES, TowerSkin.DEEPSLATE_BRICKS), TowerSkin.POLISHED_DEEPSLATE,
				skins(TowerSkin.DEEPSLATE_TILES, TowerSkin.COBBLED_DEEPSLATE), TowerLampSkin.SHROOMLIGHT,
				states(Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Blocks.DEEPSLATE_TILES.defaultBlockState(),
					Blocks.DEEPSLATE_BRICKS.defaultBlockState()),
				Blocks.COBBLED_DEEPSLATE.defaultBlockState(), Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState(),
				Blocks.DEEPSLATE_TILES.defaultBlockState(), Blocks.DEEPSLATE_TILE_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), false);
			case CLOCKWORK_BASTION -> new TowerTheme(
				skins(TowerSkin.TUFF_BRICKS, TowerSkin.POLISHED_TUFF), TowerSkin.GILDED_BLACKSTONE,
				skins(TowerSkin.POLISHED_TUFF, TowerSkin.TUFF_BRICKS), TowerLampSkin.OCHRE_FROGLIGHT,
				states(Blocks.TUFF_BRICKS.defaultBlockState(), Blocks.POLISHED_TUFF.defaultBlockState(),
					Blocks.TUFF.defaultBlockState(), Blocks.CHISELED_TUFF_BRICKS.defaultBlockState()),
				Blocks.GILDED_BLACKSTONE.defaultBlockState(), Blocks.TUFF_BRICK_STAIRS.defaultBlockState(),
				Blocks.TUFF_BRICKS.defaultBlockState(), Blocks.TUFF_BRICK_WALL.defaultBlockState(),
				Blocks.LANTERN.defaultBlockState(), false);
			case CELESTIAL_OBSERVATORY -> new TowerTheme(
				skins(TowerSkin.QUARTZ_BRICKS, TowerSkin.CALCITE), TowerSkin.AMETHYST_BLOCK,
				skins(TowerSkin.QUARTZ_BRICKS, TowerSkin.POLISHED_TUFF), TowerLampSkin.PEARLESCENT_FROGLIGHT,
				states(Blocks.QUARTZ_BRICKS.defaultBlockState(), Blocks.CALCITE.defaultBlockState(),
					Blocks.SMOOTH_QUARTZ.defaultBlockState()),
				Blocks.AMETHYST_BLOCK.defaultBlockState(), Blocks.QUARTZ_STAIRS.defaultBlockState(),
				Blocks.QUARTZ_BRICKS.defaultBlockState(), Blocks.DIORITE_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), true);
			case SCARLET_GARDEN -> new TowerTheme(
				skins(TowerSkin.RED_NETHER_BRICKS, TowerSkin.BLACKSTONE), TowerSkin.MOSSY_STONE_BRICKS,
				skins(TowerSkin.BLACKSTONE, TowerSkin.RED_NETHER_BRICKS), TowerLampSkin.SHROOMLIGHT,
				states(Blocks.RED_NETHER_BRICKS.defaultBlockState(), Blocks.BLACKSTONE.defaultBlockState(),
					Blocks.CRIMSON_NYLIUM.defaultBlockState(), Blocks.NETHER_WART_BLOCK.defaultBlockState()),
				Blocks.RED_NETHER_BRICKS.defaultBlockState(), Blocks.RED_NETHER_BRICK_STAIRS.defaultBlockState(),
				Blocks.RED_NETHER_BRICKS.defaultBlockState(), Blocks.RED_NETHER_BRICK_WALL.defaultBlockState(),
				Blocks.LANTERN.defaultBlockState(), false);
			case GOLDEN_DOMINION -> new TowerTheme(
				skins(TowerSkin.GILDED_BLACKSTONE, TowerSkin.POLISHED_BLACKSTONE_BRICKS), TowerSkin.CUT_SANDSTONE,
				skins(TowerSkin.POLISHED_BLACKSTONE, TowerSkin.CUT_SANDSTONE), TowerLampSkin.GLOWSTONE,
				states(Blocks.POLISHED_BLACKSTONE.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
					Blocks.GILDED_BLACKSTONE.defaultBlockState(), Blocks.CUT_SANDSTONE.defaultBlockState()),
				Blocks.GILDED_BLACKSTONE.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState(),
				Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
				Blocks.LANTERN.defaultBlockState(), false);
			case VOID_MONASTERY -> new TowerTheme(
				skins(TowerSkin.END_STONE_BRICKS, TowerSkin.PURPUR_BLOCK), TowerSkin.SMOOTH_BASALT,
				skins(TowerSkin.PURPUR_BLOCK, TowerSkin.END_STONE_BRICKS), TowerLampSkin.PEARLESCENT_FROGLIGHT,
				states(Blocks.END_STONE_BRICKS.defaultBlockState(), Blocks.PURPUR_BLOCK.defaultBlockState(),
					Blocks.PURPUR_PILLAR.defaultBlockState(), Blocks.END_STONE.defaultBlockState()),
				Blocks.PURPUR_BLOCK.defaultBlockState(), Blocks.PURPUR_STAIRS.defaultBlockState(),
				Blocks.PURPUR_BLOCK.defaultBlockState(), Blocks.END_STONE_BRICK_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), true);
		};
	}

	/** The old floors' band of stone: overworld for the first twenty floors, then nether, end and overworld by tens. */
	static int oldBand(final int floor) {
		return floor <= 20 ? 0 : ((floor - 21) / 10) % 3;
	}

	/** Which of three looks a floor's band of ten takes, for the archetypes that cycle three. */
	static int band(final int floor) {
		return Math.floorMod((Math.max(floor, 1) - 1) / 10, 3);
	}

	/** The maze's look: a hall floor's and a labyrinth's. */
	static TowerTheme maze(final int floor) {
		return switch (oldBand(floor)) {
			case 1 -> new TowerTheme(skins(TowerSkin.NETHER_BRICKS), TowerSkin.RED_NETHER_BRICKS, skins(TowerSkin.POLISHED_BLACKSTONE_BRICKS),
				TowerLampSkin.SHROOMLIGHT,
				states(Blocks.NETHER_BRICKS.defaultBlockState(), Blocks.CRACKED_NETHER_BRICKS.defaultBlockState(),
					Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), Blocks.BLACKSTONE.defaultBlockState()),
				Blocks.RED_NETHER_BRICKS.defaultBlockState(), Blocks.NETHER_BRICK_STAIRS.defaultBlockState(), Blocks.NETHER_BRICKS.defaultBlockState(),
				Blocks.NETHER_BRICK_WALL.defaultBlockState(), Blocks.SOUL_LANTERN.defaultBlockState(), false);
			case 2 -> new TowerTheme(skins(TowerSkin.END_STONE_BRICKS), TowerSkin.PURPUR_BLOCK, skins(TowerSkin.PURPUR_BLOCK),
				TowerLampSkin.PEARLESCENT_FROGLIGHT,
				states(Blocks.END_STONE_BRICKS.defaultBlockState(), Blocks.PURPUR_BLOCK.defaultBlockState(),
					Blocks.PURPUR_PILLAR.defaultBlockState(), Blocks.END_STONE.defaultBlockState()),
				Blocks.PURPUR_BLOCK.defaultBlockState(), Blocks.PURPUR_STAIRS.defaultBlockState(), Blocks.PURPUR_BLOCK.defaultBlockState(),
				Blocks.END_STONE_BRICK_WALL.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), false);
			default -> new TowerTheme(skins(TowerSkin.BLACKSTONE), TowerSkin.POLISHED_BLACKSTONE_BRICKS, skins(TowerSkin.POLISHED_DEEPSLATE),
				TowerLampSkin.SEA_LANTERN,
				states(Blocks.STONE_BRICKS.defaultBlockState(), Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
					Blocks.CRACKED_STONE_BRICKS.defaultBlockState(), Blocks.POLISHED_ANDESITE.defaultBlockState()),
				Blocks.POLISHED_ANDESITE.defaultBlockState(), Blocks.STONE_BRICK_STAIRS.defaultBlockState(), Blocks.STONE_BRICKS.defaultBlockState(),
				Blocks.STONE_BRICK_WALL.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), false);
		};
	}

	/** The great hall's looks: a deepslate cathedral, a gilded blackstone one, and a pale stone one. */
	static TowerTheme greatHall(final int floor) {
		return switch (band(floor)) {
			case 1 -> new TowerTheme(skins(TowerSkin.POLISHED_BLACKSTONE_BRICKS), TowerSkin.GILDED_BLACKSTONE, skins(TowerSkin.POLISHED_BLACKSTONE),
				TowerLampSkin.GLOWSTONE,
				states(Blocks.POLISHED_BLACKSTONE.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), Blocks.BLACKSTONE.defaultBlockState()),
				Blocks.GILDED_BLACKSTONE.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState(),
				Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
				Blocks.SOUL_LANTERN.defaultBlockState(), false);
			case 2 -> new TowerTheme(skins(TowerSkin.QUARTZ_BRICKS), TowerSkin.STONE_BRICKS, skins(TowerSkin.STONE_BRICKS, TowerSkin.POLISHED_TUFF),
				TowerLampSkin.SEA_LANTERN,
				states(Blocks.STONE_BRICKS.defaultBlockState(), Blocks.POLISHED_ANDESITE.defaultBlockState(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState()),
				Blocks.MUD_BRICKS.defaultBlockState(), Blocks.STONE_BRICK_STAIRS.defaultBlockState(), Blocks.STONE_BRICKS.defaultBlockState(),
				Blocks.STONE_BRICK_WALL.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), false);
			default -> new TowerTheme(skins(TowerSkin.DEEPSLATE_TILES), TowerSkin.POLISHED_DEEPSLATE, skins(TowerSkin.DEEPSLATE_TILES, TowerSkin.POLISHED_DEEPSLATE),
				TowerLampSkin.SHROOMLIGHT,
				states(Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Blocks.DEEPSLATE_TILES.defaultBlockState(), Blocks.DEEPSLATE_BRICKS.defaultBlockState()),
				Blocks.RED_NETHER_BRICKS.defaultBlockState(), Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState(), Blocks.DEEPSLATE_TILES.defaultBlockState(),
				Blocks.DEEPSLATE_TILE_WALL.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), false);
		};
	}

	/** The cavern's looks: amethyst in calcite, deep slate, and a sea cave. */
	static TowerTheme cavern(final int floor) {
		return switch (band(floor)) {
			case 1 -> new TowerTheme(skins(TowerSkin.COBBLED_DEEPSLATE, TowerSkin.TUFF, TowerSkin.SMOOTH_BASALT), TowerSkin.SMOOTH_BASALT,
				skins(TowerSkin.COBBLED_DEEPSLATE, TowerSkin.TUFF), TowerLampSkin.VERDANT_FROGLIGHT,
				states(Blocks.COBBLED_DEEPSLATE.defaultBlockState(), Blocks.TUFF.defaultBlockState(), Blocks.DEEPSLATE.defaultBlockState()),
				Blocks.TUFF.defaultBlockState(), Blocks.COBBLED_DEEPSLATE_STAIRS.defaultBlockState(), Blocks.COBBLED_DEEPSLATE.defaultBlockState(),
				Blocks.COBBLED_DEEPSLATE_WALL.defaultBlockState(), Blocks.SOUL_LANTERN.defaultBlockState(), true);
			case 2 -> new TowerTheme(skins(TowerSkin.PRISMARINE_BRICKS, TowerSkin.DARK_PRISMARINE), TowerSkin.DARK_PRISMARINE,
				skins(TowerSkin.DARK_PRISMARINE), TowerLampSkin.SEA_LANTERN,
				states(Blocks.PRISMARINE.defaultBlockState(), Blocks.PRISMARINE_BRICKS.defaultBlockState(), Blocks.DARK_PRISMARINE.defaultBlockState()),
				Blocks.DARK_PRISMARINE.defaultBlockState(), Blocks.PRISMARINE_BRICK_STAIRS.defaultBlockState(), Blocks.PRISMARINE_BRICKS.defaultBlockState(),
				Blocks.PRISMARINE_WALL.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), false);
			default -> new TowerTheme(skins(TowerSkin.CALCITE, TowerSkin.TUFF, TowerSkin.SMOOTH_BASALT), TowerSkin.AMETHYST_BLOCK,
				skins(TowerSkin.TUFF, TowerSkin.CALCITE), TowerLampSkin.PEARLESCENT_FROGLIGHT,
				states(Blocks.CALCITE.defaultBlockState(), Blocks.TUFF.defaultBlockState(), Blocks.SMOOTH_BASALT.defaultBlockState()),
				Blocks.CALCITE.defaultBlockState(), Blocks.TUFF_STAIRS.defaultBlockState(), Blocks.TUFF.defaultBlockState(),
				Blocks.TUFF_WALL.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), true);
		};
	}

	private static TowerSkin[] skins(final TowerSkin... skins) {
		return skins;
	}

	private static BlockState[] states(final BlockState... states) {
		return states;
	}
}
