package com.stella.tower;

import java.util.List;
import java.util.Random;

/**
 * Composes aesthetic, readable Endless Tower interiors on newly generated biome floors:
 * <ul>
 *   <li>One of 6 non-square silhouettes ({@link TowerSilhouette}).</li>
 *   <li>60%+ open negative space with a clear 5-7 block main circulation lane.</li>
 *   <li>1 dominant focal monument with 4-6 blocks of breathing room.</li>
 *   <li>Symmetrical paired columns and arches framing the court.</li>
 *   <li>2-4 purposeful low tactical cover clusters.</li>
 *   <li>3-5 curated decorative clusters and 0-2 localized ruined/weathered sections.</li>
 *   <li>1 framed Shrine Alcove (with interactive shrine plinth).</li>
 *   <li>~25% chance of a tucked weathered Secret Alcove Chest.</li>
 * </ul>
 */
final class TowerComposedInterior {
	private static final long SETPIECE_SALT = 0x5345545049454345L;

	public enum Setpiece {
		SUNKEN_RELIQUARY,
		COLONNADE_GALLERY,
		RUINED_SCRIPTORIUM,
		ASTRAL_ORRERY,
		HANGING_BRAZIER_HALL,
		SILENT_CLOISTER,
		BROKEN_PROCESSIONAL,
		SANCTUM_OF_ECHOES
	}

	private TowerComposedInterior() {
	}

	/** Deterministically selects one of the 8 curated setpieces for a floor. */
	static Setpiece setpieceFor(final long seed, final int floor) {
		Random random = new Random(TowerPlan.mix(seed ^ SETPIECE_SALT ^ (floor * 0x9E3779B97F4A7C15L)));
		Setpiece[] all = Setpiece.values();
		return all[random.nextInt(all.length)];
	}

	/**
	 * Composes the entire architectural interior of {@code w}, replacing chaotic random
	 * cover towers and 60-110 random prop scatter.
	 */
	static void compose(final BiomeGen.Work w) {
		BiomeCover.Palette palette = BiomeCover.palette(w.biome);
		TowerSilhouette silhouette = TowerSilhouette.of(w.seed, w.floor);
		Setpiece setpiece = setpieceFor(w.seed, w.floor);

		// 1. Shape the non-square silhouette perimeter and signature elevation.
		silhouette.shape(w, palette);

		// 2. Reserve a wide 5-7 block main circulation lane along the spine.
		boolean[][] mainLane = buildMainLane(w, 3);

		// 3. Place 1 dominant focal monument near center with 4-6 blocks clear space.
		int[] monument = placeFocalMonument(w, palette, silhouette, setpiece, mainLane);

		// 4. Place symmetrical paired columns & arches framing the court / circulation axis.
		placePairedColonnade(w, palette, silhouette, mainLane, monument);

		// 5. Place 2-4 purposeful low cover clusters (recorded in w.cover).
		placeCoverClusters(w, palette, silhouette, mainLane, monument);

		// 6. Place 1 framed Shrine Alcove on eligible combat floors.
		if (w.biome != FloorBiome.GREAT_HALL) {
			placeShrineAlcove(w, palette, silhouette, mainLane, monument);
		}

		// 7. Surprise #2: ~25% chance of a tucked weathered Secret Alcove Chest.
		if (w.biome != FloorBiome.GREAT_HALL && TowerShrines.hasSecretAlcove(w.seed, w.floor)) {
			placeSecretAlcove(w, palette, silhouette, mainLane, monument);
		}

		// 8. Place 3-5 curated decorative clusters and 0-2 localized weathered sections.
		placeDecorativeClusters(w, palette, silhouette, mainLane, monument);
		placeWeatheredSections(w, palette, silhouette, mainLane, monument);
	}

	private static boolean[][] buildMainLane(final BiomeGen.Work w, final int halfWidth) {
		boolean[][] lane = new boolean[w.sx][w.sz];
		for (int[] p : w.spine) {
			for (int dx = -halfWidth; dx <= halfWidth; dx++) {
				for (int dz = -halfWidth; dz <= halfWidth; dz++) {
					int x = p[0] + dx;
					int z = p[1] + dz;
					if (w.in(x, z, 1)) {
						lane[x][z] = true;
					}
				}
			}
		}
		return lane;
	}

	private static int[] placeFocalMonument(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final Setpiece setpiece, final boolean[][] mainLane) {
		int cx = w.sx / 2;
		int cz = w.sz / 2;
		int[] spot = findOpenCenter(w, silhouette, mainLane, cx, cz, 5);
		if (spot == null) {
			return null;
		}
		int mx = spot[0];
		int mz = spot[1];
		int baseH = w.h[mx][mz];
		byte stone = p.stone()[0];
		byte accent = p.stone()[p.stone().length - 1];

		// Level a clean 5x5 plinth and leave 4-6 blocks breathing room around it.
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				int x = mx + dx;
				int z = mz + dz;
				w.h[x][z] = baseH;
				w.water[x][z] = false;
				w.lava[x][z] = false;
				w.surface[x][z] = p.floor();
				w.used[x][z] = true;
			}
		}

		switch (setpiece) {
			case SUNKEN_RELIQUARY -> {
				for (int dx = -2; dx <= 2; dx++) {
					for (int dz = -2; dz <= 2; dz++) {
						if (Math.abs(dx) == 2 && Math.abs(dz) == 2) {
							w.stack(mx + dx, mz + dz, stone, 4);
							w.put(mx + dx, baseH + 4, mz + dz, BiomeBlocks.LANTERN);
						}
					}
				}
				w.put(mx, baseH, mz, BiomeBlocks.DECORATED_POT);
				w.put(mx, baseH + 1, mz, BiomeBlocks.CANDLE);
			}
			case ASTRAL_ORRERY -> {
				w.stack(mx, mz, BiomeBlocks.AMETHYST_BLOCK, 5);
				w.put(mx, baseH + 5, mz, BiomeBlocks.SEA_LANTERN);
				for (int[] d : new int[][] {{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
					w.stack(mx + d[0], mz + d[1], stone, 2);
					w.put(mx + d[0], baseH + 2, mz + d[1], BiomeBlocks.LANTERN);
				}
			}
			case RUINED_SCRIPTORIUM -> {
				w.put(mx, baseH, mz, BiomeBlocks.LECTERN);
				for (int dx : new int[] {-2, 2}) {
					w.stack(mx + dx, mz - 2, stone, 4);
					w.stack(mx + dx, mz + 2, stone, 3);
				}
				w.put(mx - 1, baseH, mz - 1, BiomeBlocks.CANDLE);
				w.put(mx + 1, baseH, mz + 1, BiomeBlocks.DECORATED_POT);
			}
			case HANGING_BRAZIER_HALL -> {
				w.put(mx, baseH, mz, BiomeBlocks.SOUL_CAMPFIRE);
				for (int dx : new int[] {-2, 2}) {
					for (int dz : new int[] {-2, 2}) {
						w.stack(mx + dx, mz + dz, stone, 5);
					}
				}
				for (int dx = -2; dx <= 2; dx++) {
					w.put(mx + dx, baseH + 5, mz - 2, accent);
					w.put(mx + dx, baseH + 5, mz + 2, accent);
				}
				w.put(mx, baseH + 4, mz, BiomeBlocks.CHAIN);
				w.put(mx, baseH + 3, mz, BiomeBlocks.HANGING_LANTERN);
			}
			default -> {
				// COLONNADE_GALLERY, SILENT_CLOISTER, BROKEN_PROCESSIONAL, SANCTUM_OF_ECHOES
				w.stack(mx, mz, stone, 4);
				w.put(mx, baseH + 4, mz, BiomeBlocks.SEA_LANTERN);
				for (int dx : new int[] {-2, 2}) {
					for (int dz : new int[] {-2, 2}) {
						w.stack(mx + dx, mz + dz, accent, 3);
					}
				}
			}
		}

		// Record as a cover landmark for downstream inspection.
		w.cover.add(new int[] {BiomeDraft.COVER_TOWER, mx - 2, mz - 2, 5, 5, 5});
		return new int[] {mx, mz};
	}

	private static void placePairedColonnade(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final boolean[][] mainLane, final int[] monument) {
		int cx = w.sx / 2;
		int cz = w.sz / 2;
		byte stone = p.stone()[0];
		byte accent = p.stone()[p.stone().length - 1];
		int[] xOffsets = {-14, -6, 6, 14};
		int zHalf = 9;
		for (int dx : xOffsets) {
			int x = cx + dx;
			int zNorth = cz - zHalf;
			int zSouth = cz + zHalf;
			if (canPlaceColumn(w, silhouette, mainLane, monument, x, zNorth)
				&& canPlaceColumn(w, silhouette, mainLane, monument, x, zSouth)) {
				w.stack(x, zNorth, stone, 5);
				w.put(x, w.h[x][zNorth] + 5, zNorth, BiomeBlocks.LANTERN);
				w.stack(x, zSouth, stone, 5);
				w.put(x, w.h[x][zSouth] + 5, zSouth, BiomeBlocks.LANTERN);
				// Subtle overhead arch stub
				if (w.in(x, zNorth + 1, 1)) {
					w.put(x, w.h[x][zNorth] + 4, zNorth + 1, accent);
				}
				if (w.in(x, zSouth - 1, 1)) {
					w.put(x, w.h[x][zSouth] + 4, zSouth - 1, accent);
				}
			}
		}
	}

	private static void placeCoverClusters(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final boolean[][] mainLane, final int[] monument) {
		int target = 2 + w.random.nextInt(3); // 2 to 4 purposeful cover clusters
		int placed = 0;
		byte[] stone = p.stone();
		for (int tries = 0; placed < target && tries < 120; tries++) {
			int x = 6 + w.random.nextInt(Math.max(1, w.sx - 12));
			int z = 6 + w.random.nextInt(Math.max(1, w.sz - 12));
			boolean alongX = w.random.nextBoolean();
			int len = 4 + w.random.nextInt(3);
			int fw = alongX ? len : 1;
			int fl = alongX ? 1 : len;
			if (!canPlaceRect(w, silhouette, mainLane, monument, x, z, fw, fl, 4)) {
				continue;
			}
			for (int ix = x; ix < x + fw; ix++) {
				for (int iz = z; iz < z + fl; iz++) {
					int h = (ix == x || iz == z || ix == x + fw - 1 || iz == z + fl - 1) ? 2 : 3;
					w.stack(ix, iz, stone[w.random.nextInt(stone.length)], h);
				}
			}
			w.cover.add(new int[] {BiomeDraft.COVER_WALL, x, z, fw, fl, 3});
			placed++;
		}
	}

	private static void placeShrineAlcove(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final boolean[][] mainLane, final int[] monument) {
		TowerShrines.ShrineType type = TowerShrines.typeFor(w.seed, w.floor);
		int[] spot = findAlcoveSpot(w, silhouette, mainLane, monument, 3, 3);
		if (spot == null) {
			return;
		}
		int sx = spot[0];
		int sz = spot[1];
		int baseH = w.h[sx][sz];
		byte stone = p.stone()[0];
		byte trim = switch (type) {
			case HEALING_BRAZIER -> BiomeBlocks.SOUL_CAMPFIRE;
			case ARCANE_LEYLINE_PAD -> BiomeBlocks.SEA_LANTERN;
			case CRYSTAL_CACHE -> BiomeBlocks.AMETHYST_BLOCK;
			case CURSED_ALTAR -> BiomeBlocks.BLACKSTONE;
			case WHISPERING_ASTRAL_OBELISK -> BiomeBlocks.BUDDING_AMETHYST;
		};

		// Level 3x3 shrine alcove
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				int x = sx + dx;
				int z = sz + dz;
				w.h[x][z] = baseH;
				w.water[x][z] = false;
				w.lava[x][z] = false;
				w.surface[x][z] = p.floor();
				w.used[x][z] = true;
			}
		}

		// Framed stone pillars at rear corners + overhead arch
		w.stack(sx - 1, sz - 1, stone, 4);
		w.stack(sx + 1, sz - 1, stone, 4);
		w.put(sx, baseH + 4, sz - 1, stone);
		w.put(sx, baseH + 3, sz - 1, BiomeBlocks.HANGING_LANTERN);
		// Accent trim flanking the plinth
		w.put(sx - 1, baseH, sz, trim);
		w.put(sx + 1, baseH, sz, trim);
		// Interactive shrine plinth block (Lodestone)
		w.put(sx, baseH, sz, BiomeBlocks.LODESTONE);
		if (type == TowerShrines.ShrineType.WHISPERING_ASTRAL_OBELISK) {
			w.put(sx, baseH + 1, sz, BiomeBlocks.AMETHYST_BLOCK);
			w.put(sx, baseH + 2, sz, BiomeBlocks.SEA_LANTERN);
		}
	}

	private static void placeSecretAlcove(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final boolean[][] mainLane, final int[] monument) {
		int[] spot = findAlcoveSpot(w, silhouette, mainLane, monument, 2, 2);
		if (spot == null) {
			return;
		}
		int sx = spot[0];
		int sz = spot[1];
		int baseH = w.h[sx][sz];
		byte stone = p.stone()[p.stone().length - 1];
		w.h[sx][sz] = baseH;
		w.water[sx][sz] = false;
		w.lava[sx][sz] = false;
		w.surface[sx][sz] = BiomeBlocks.CRACKED_DEEPSLATE;
		w.used[sx][sz] = true;
		// Weathered frame with cobweb and secret chest marker (converted to TowerChest in TowerFloors)
		if (w.in(sx - 1, sz, 1) && w.free(sx - 1, sz)) {
			w.stack(sx - 1, sz, stone, 3);
		}
		if (w.in(sx, sz - 1, 1) && w.free(sx, sz - 1)) {
			w.stack(sx, sz - 1, stone, 3);
		}
		w.put(sx, baseH + 2, sz, BiomeBlocks.COBWEB);
		w.put(sx, baseH, sz, BiomeBlocks.SECRET_CHEST_MARKER);
	}

	private static void placeDecorativeClusters(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final boolean[][] mainLane, final int[] monument) {
		int target = 3 + w.random.nextInt(3); // 3 to 5 curated decorative clusters
		int placed = 0;
		byte[] props = {BiomeBlocks.DECORATED_POT, BiomeBlocks.CANDLE, BiomeBlocks.BARREL, BiomeBlocks.FLOWER_POT, BiomeBlocks.CAULDRON};
		for (int tries = 0; placed < target && tries < 100; tries++) {
			int x = 5 + w.random.nextInt(Math.max(1, w.sx - 10));
			int z = 5 + w.random.nextInt(Math.max(1, w.sz - 10));
			if (!canPlaceColumn(w, silhouette, mainLane, monument, x, z)) {
				continue;
			}
			w.put(x, w.h[x][z], z, props[placed % props.length]);
			w.used[x][z] = true;
			if (w.in(x + 1, z, 1) && w.free(x + 1, z) && !mainLane[x + 1][z]) {
				w.put(x + 1, w.h[x + 1][z], z, BiomeBlocks.CANDLE);
				w.used[x + 1][z] = true;
			}
			placed++;
		}
	}

	private static void placeWeatheredSections(final BiomeGen.Work w, final BiomeCover.Palette p, final TowerSilhouette silhouette,
		final boolean[][] mainLane, final int[] monument) {
		int target = w.random.nextInt(3); // 0 to 2 localized ruined/weathered sections
		int placed = 0;
		for (int tries = 0; placed < target && tries < 60; tries++) {
			int x = 5 + w.random.nextInt(Math.max(1, w.sx - 10));
			int z = 5 + w.random.nextInt(Math.max(1, w.sz - 10));
			if (!canPlaceColumn(w, silhouette, mainLane, monument, x, z)) {
				continue;
			}
			w.put(x, w.h[x][z], z, BiomeBlocks.COBBLE);
			w.used[x][z] = true;
			if (w.in(x, z + 1, 1) && w.free(x, z + 1) && !mainLane[x][z + 1]) {
				w.put(x, w.h[x][z + 1], z + 1, BiomeBlocks.COBWEB);
				w.used[x][z + 1] = true;
			}
			placed++;
		}
	}

	private static int[] findOpenCenter(final BiomeGen.Work w, final TowerSilhouette silhouette, final boolean[][] mainLane,
		final int cx, final int cz, final int radius) {
		for (int r = 0; r <= 14; r += 2) {
			for (int[] offset : List.of(new int[] {0, r}, new int[] {0, -r}, new int[] {r, 0}, new int[] {-r, 0},
				new int[] {r, r}, new int[] {-r, r}, new int[] {r, -r}, new int[] {-r, -r})) {
				int x = cx + offset[0];
				int z = cz + offset[1];
				if (canPlaceRect(w, silhouette, mainLane, null, x - 2, z - 2, 5, 5, 2)) {
					return new int[] {x, z};
				}
			}
		}
		return null;
	}

	private static int[] findAlcoveSpot(final BiomeGen.Work w, final TowerSilhouette silhouette, final boolean[][] mainLane,
		final int[] monument, final int fw, final int fl) {
		for (int tries = 0; tries < 160; tries++) {
			int x = 6 + w.random.nextInt(Math.max(1, w.sx - 12));
			int z = 6 + w.random.nextInt(Math.max(1, w.sz - 12));
			if (canPlaceRect(w, silhouette, mainLane, monument, x - 1, z - 1, fw, fl, 2)) {
				return new int[] {x, z};
			}
		}
		return null;
	}

	private static boolean canPlaceColumn(final BiomeGen.Work w, final TowerSilhouette silhouette, final boolean[][] mainLane,
		final int[] monument, final int x, final int z) {
		if (!w.in(x, z, 2) || !silhouette.contains(x, z, w.sx, w.sz) || mainLane[x][z] || !w.free(x, z, 1)) {
			return false;
		}
		if (monument != null && Math.hypot(x - monument[0], z - monument[1]) < 6.0) {
			return false;
		}
		return Math.hypot(x - w.ax, z - w.az) >= 10.0 && Math.hypot(x - w.px, z - w.pz) >= 10.0;
	}

	private static boolean canPlaceRect(final BiomeGen.Work w, final TowerSilhouette silhouette, final boolean[][] mainLane,
		final int[] monument, final int x0, final int z0, final int fw, final int fl, final int clearMonument) {
		if (!w.rectFree(x0, z0, fw, fl, 1)) {
			return false;
		}
		for (int x = x0; x < x0 + fw; x++) {
			for (int z = z0; z < z0 + fl; z++) {
				if (!silhouette.contains(x, z, w.sx, w.sz) || mainLane[x][z]) {
					return false;
				}
				if (monument != null && Math.hypot(x - monument[0], z - monument[1]) < clearMonument + 3.0) {
					return false;
				}
				if (Math.hypot(x - w.ax, z - w.az) < 10.0 || Math.hypot(x - w.px, z - w.pz) < 10.0) {
					return false;
				}
			}
		}
		return true;
	}
}
