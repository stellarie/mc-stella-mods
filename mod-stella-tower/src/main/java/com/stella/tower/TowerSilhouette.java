package com.stella.tower;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Six distinct non-square floor silhouettes for Endless Tower floors, shuffled deterministically
 * in 6-floor bags with zero adjacent repeats across bag boundaries.
 */
public enum TowerSilhouette {
	/** Classic octagon with chamfered corners and open astral court. */
	ASTRAL_SANCTUM,
	/** Cruciform cathedral nave and transept wings. */
	CATHEDRAL_HALL,
	/** Circular recessed pit surrounded by an elevated stepped rim. */
	LUNAR_AMPHITHEATER,
	/** Two chambers divided by a recoverable astral abyss with central bridge and side passage. */
	TWIN_SPIRES,
	/** Six-pointed star vault with radial alcoves. */
	STARFALL_VAULT,
	/** Nested ceremonial terraces stepping cleanly across the court. */
	ASCENDANT_COURT;

	private static final long BAG_SALT = 0x53494C484F554554L;

	/**
	 * Returns the silhouette for {@code floor} under {@code seed}, shuffled in 6-floor bags
	 * so every 6 floors contain all 6 silhouettes and no two adjacent floors ever repeat.
	 */
	public static TowerSilhouette of(final long seed, final int floor) {
		int index = Math.max(0, floor - 1);
		int bag = index / 6;
		int slot = index % 6;
		TowerSilhouette[] current = bagFor(seed, bag);
		if (bag > 0 && slot == 0) {
			TowerSilhouette[] previous = bagFor(seed, bag - 1);
			if (current[0] == previous[5]) {
				TowerSilhouette swap = current[0];
				current[0] = current[1];
				current[1] = swap;
			}
		} else if (bag > 0 && slot == 1) {
			TowerSilhouette[] previous = bagFor(seed, bag - 1);
			if (current[0] == previous[5]) {
				return current[0];
			}
		}
		return current[slot];
	}

	private static TowerSilhouette[] bagFor(final long seed, final int bag) {
		List<TowerSilhouette> list = new ArrayList<>(List.of(values()));
		Random random = new Random(TowerPlan.mix(seed ^ BAG_SALT ^ (bag * 0x9E3779B97F4A7C15L)));
		Collections.shuffle(list, random);
		return list.toArray(new TowerSilhouette[0]);
	}

	/**
	 * Whether local column {@code (x, z)} lies inside this silhouette's playable interior
	 * for a room of size {@code sx} by {@code sz}.
	 */
	public boolean contains(final int x, final int z, final int sx, final int sz) {
		double nx = (x - (sx - 1) / 2.0) / Math.max(1.0, (sx - 4) / 2.0);
		double nz = (z - (sz - 1) / 2.0) / Math.max(1.0, (sz - 4) / 2.0);
		double ax = Math.abs(nx);
		double az = Math.abs(nz);
		return switch (this) {
			case ASTRAL_SANCTUM -> ax <= 0.96 && az <= 0.96 && (ax + az) <= 1.38;
			case CATHEDRAL_HALL -> (ax <= 0.96 && az <= 0.48) || (ax <= 0.48 && az <= 0.96);
			case LUNAR_AMPHITHEATER -> (nx * nx + nz * nz) <= 0.94 * 0.94;
			case TWIN_SPIRES -> (ax <= 0.96 && az <= 0.88) && !(ax < 0.14 && az > 0.56);
			case STARFALL_VAULT -> {
				double r = Math.hypot(nx, nz);
				double angle = Math.atan2(nz, nx);
				double starRadius = 0.72 + 0.24 * Math.cos(6.0 * angle);
				yield r <= starRadius;
			}
			case ASCENDANT_COURT -> (ax <= 0.96 && az <= 0.84) && (ax + az <= 1.52);
		};
	}

	/**
	 * Shapes the working floor to match this silhouette: sculpts perimeter masonry outside
	 * the silhouette while preserving the hub, forecourt, portal dais, and main circulation lane,
	 * and applies signature terrain geometry (recessed pit, recoverable abyss, or terraces).
	 */
	void shape(final BiomeGen.Work w, final BiomeCover.Palette palette) {
		byte[] stone = palette.stone();
		int cx = w.sx / 2;
		int cz = w.sz / 2;

		// 1. Apply signature silhouette elevation first so relax() keeps all steps walkable.
		switch (this) {
			case LUNAR_AMPHITHEATER -> {
				double maxR = Math.min(w.sx, w.sz) * 0.44;
				for (int x = 1; x < w.sx - 1; x++) {
					for (int z = 1; z < w.sz - 1; z++) {
						if (w.keep[x][z] != 0 || w.water[x][z] || w.lava[x][z]) {
							continue;
						}
						double dist = Math.hypot(x - cx, z - cz);
						if (dist < maxR * 0.48) {
							w.h[x][z] = 0;
						} else if (dist < maxR * 0.68) {
							w.h[x][z] = 1;
						} else if (dist < maxR * 0.84) {
							w.h[x][z] = 2;
						} else {
							w.h[x][z] = 3;
						}
					}
				}
			}
			case TWIN_SPIRES -> {
				// Central recoverable astral abyss with a 5-block central bridge and a side passage.
				int bridgeZ = cz;
				int sideZ = Math.max(8, w.sz - 12);
				for (int x = 1; x < w.sx - 1; x++) {
					for (int z = 1; z < w.sz - 1; z++) {
						if (w.keep[x][z] != 0) {
							continue;
						}
						int dx = Math.abs(x - cx);
						if (dx <= 4) {
							boolean onBridge = Math.abs(z - bridgeZ) <= 2;
							boolean onSide = Math.abs(z - sideZ) <= 1;
							if (onBridge || onSide) {
								w.h[x][z] = 2;
								w.surface[x][z] = palette.floor();
								if (Math.abs(z - bridgeZ) == 2 && dx % 2 == 0) {
									w.put(x, w.h[x][z], z, BiomeBlocks.LANTERN);
								}
							} else {
								// Recoverable shallow astral abyss (step-up ramp at edges via relax)
								w.h[x][z] = 0;
								w.water[x][z] = false;
								w.lava[x][z] = false;
								w.surface[x][z] = (dx == 0 && z % 4 == 0) ? BiomeBlocks.SEA_LANTERN : BiomeBlocks.DEEPSLATE_BRICKS;
							}
						} else if (dx <= 7) {
							w.h[x][z] = Math.max(1, Math.min(2, w.h[x][z]));
						}
					}
				}
			}
			case ASCENDANT_COURT -> {
				// Nested ceremonial terraces stepping gently from edges toward the central court.
				double halfX = w.sx / 2.0;
				double halfZ = w.sz / 2.0;
				for (int x = 1; x < w.sx - 1; x++) {
					for (int z = 1; z < w.sz - 1; z++) {
						if (w.keep[x][z] != 0 || w.water[x][z] || w.lava[x][z]) {
							continue;
						}
						double ring = Math.max(Math.abs(x - cx) / halfX, Math.abs(z - cz) / halfZ);
						if (ring < 0.28) {
							w.h[x][z] = 3;
						} else if (ring < 0.52) {
							w.h[x][z] = 2;
						} else if (ring < 0.74) {
							w.h[x][z] = 1;
						} else {
							w.h[x][z] = 0;
						}
					}
				}
			}
			default -> {
				// ASTRAL_SANCTUM, CATHEDRAL_HALL, STARFALL_VAULT keep gentle terrain with clean rise.
			}
		}

		w.relax(true);

		// 2. Sculpt perimeter masonry outside the silhouette mask (never touching keep/hub/dais/spine).
		for (int x = 1; x < w.sx - 1; x++) {
			for (int z = 1; z < w.sz - 1; z++) {
				if (contains(x, z, w.sx, w.sz)) {
					continue;
				}
				if (w.keep[x][z] != 0 || isNearProtected(w, x, z, 2)) {
					continue;
				}
				int height = 6 + ((x * 3 + z * 5) & 3);
				byte block = stone[(x + z) % stone.length];
				w.stack(x, z, block, height);
			}
		}
	}

	private static boolean isNearProtected(final BiomeGen.Work w, final int x, final int z, final int radius) {
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				int nx = x + dx;
				int nz = z + dz;
				if (w.in(nx, nz, 0) && w.keep[nx][nz] != 0) {
					return true;
				}
			}
		}
		return false;
	}
}
