package com.stella.ruins.world;

import com.stella.ruins.StellaRuins;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntBinaryOperator;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

/** Item 3: placement rules read the ground through a stub, so each refusal has its own check. */
public class PlacementGameTest {
	static final int SIZE_X = 20;
	static final int SIZE_Y = 12;
	static final int SIZE_Z = 20;
	static final int WEST = 100;
	static final int NORTH = 200;

	/** A ground that a test describes with a few numbers and one liquid spot. */
	static final class Stub implements Placement.Probe {
		IntBinaryOperator ground = (x, z) -> 60;
		IntBinaryOperator surface = (x, z) -> 60;
		BlockPos liquidAt;
		BlockState liquid = Blocks.WATER.defaultBlockState();

		@Override
		public int groundY(final int x, final int z) {
			return this.ground.applyAsInt(x, z);
		}

		@Override
		public int surfaceY(final int x, final int z) {
			return this.surface.applyAsInt(x, z);
		}

		@Override
		public BlockState stateAt(final int x, final int y, final int z) {
			return this.liquidAt != null && this.liquidAt.equals(new BlockPos(x, y, z)) ? this.liquid : Blocks.STONE.defaultBlockState();
		}

		@Override
		public int minY() {
			return -64;
		}

		@Override
		public int maxY() {
			return 320;
		}
	}

	/** A cave rule whose floor is fixed at {@code floor}: its range holds exactly one floor. */
	static Placement caveAt(final int floor, final int cover) {
		return Placement.cave(floor, floor + SIZE_Y - 1, cover);
	}

	static Optional<BlockPos> choose(final Placement placement, final Placement.Probe probe) {
		return placement.choose(probe, RandomSource.create(1L), WEST, NORTH, SIZE_X, SIZE_Y, SIZE_Z);
	}

	@GameTest
	public void aCaveSiteAcceptsExactlyTheCoverItNeeds(final GameTestHelper helper) {
		int floor = 10;
		int cover = 8;
		int roof = floor + SIZE_Y - 1;
		Stub enough = new Stub();
		enough.surface = (x, z) -> roof + cover;
		Stub short1 = new Stub();
		short1.surface = (x, z) -> roof + cover - 1;
		Optional<BlockPos> accepted = choose(caveAt(floor, cover), enough);
		Optional<BlockPos> refused = choose(caveAt(floor, cover), short1);
		WorldTestSupport.result("caveCover", "cover=" + cover + " accepted=" + accepted.isPresent() + " oneShortRefused=" + refused.isEmpty());
		helper.assertTrue(accepted.isPresent() && accepted.get().equals(new BlockPos(WEST, floor, NORTH)), "a site with exactly its cover was refused");
		helper.assertTrue(refused.isEmpty(), "a site one block short of its cover was accepted");
		helper.succeed();
	}

	@GameTest
	public void aCaveSiteIsRefusedWhereOneColumnIsTooShallow(final GameTestHelper helper) {
		int floor = 10;
		int cover = 8;
		Stub thin = new Stub();
		thin.surface = (x, z) -> x == WEST + SIZE_X - 1 && z == NORTH + SIZE_Z - 1 ? floor + SIZE_Y : floor + SIZE_Y + 50;
		helper.assertTrue(choose(caveAt(floor, cover), thin).isEmpty(), "a site was accepted although one far corner breaks the surface");
		helper.succeed();
	}

	@GameTest
	public void aCaveSiteIsRefusedInLiquid(final GameTestHelper helper) {
		int floor = 10;
		Placement rule = caveAt(floor, 4);
		Stub dry = new Stub();
		dry.surface = (x, z) -> 200;
		helper.assertTrue(choose(rule, dry).isPresent(), "the dry control was refused");
		BlockPos[] wet = {
			new BlockPos(WEST, floor, NORTH),
			new BlockPos(WEST + SIZE_X - 1, floor + SIZE_Y - 1, NORTH + SIZE_Z - 1),
			new BlockPos(WEST + 8, floor + SIZE_Y / 2, NORTH + 8)
		};
		for (BlockState fluid : new BlockState[] {Blocks.WATER.defaultBlockState(), Blocks.LAVA.defaultBlockState()}) {
			for (BlockPos spot : wet) {
				Stub stub = new Stub();
				stub.surface = (x, z) -> 200;
				stub.liquid = fluid;
				stub.liquidAt = spot;
				helper.assertTrue(choose(rule, stub).isEmpty(), fluid.getBlock() + " at " + spot + " did not refuse the site");
			}
		}
		helper.succeed();
	}

	@GameTest
	public void aCaveSiteStaysInsideItsDepthRange(final GameTestHelper helper) {
		Placement rule = Placement.cave(-40, 20, 0);
		Stub stub = new Stub();
		stub.surface = (x, z) -> 200;
		for (long seed = 0; seed < 50; seed++) {
			Optional<BlockPos> at = rule.choose(stub, RandomSource.create(seed), WEST, NORTH, SIZE_X, SIZE_Y, SIZE_Z);
			helper.assertTrue(at.isPresent() && at.get().getY() >= -40 && at.get().getY() + SIZE_Y - 1 <= 20, "seed " + seed + " put a cave site outside -40..20: " + at);
		}
		helper.assertTrue(Placement.cave(0, 5, 0).choose(stub, RandomSource.create(1L), WEST, NORTH, SIZE_X, SIZE_Y, SIZE_Z).isEmpty(), "a range too short for the site was accepted");
		helper.succeed();
	}

	@GameTest
	public void aSurfaceSiteStandsOneBlockAboveItsHighestGround(final GameTestHelper helper) {
		Stub hill = new Stub();
		hill.ground = (x, z) -> x == WEST + 8 ? 62 : 60;
		hill.surface = hill.ground;
		Optional<BlockPos> at = choose(Placement.surface(5), hill);
		helper.assertTrue(at.isPresent() && at.get().equals(new BlockPos(WEST, 63, NORTH)), "the floor is not one above the highest ground: " + at);
		helper.succeed();
	}

	@GameTest
	public void aSurfaceSiteRefusesAnyGroundSteeperThanItsSlope(final GameTestHelper helper) {
		int slope = 3;
		Stub exact = new Stub();
		exact.ground = (x, z) -> x == WEST ? 60 + slope : 60;
		exact.surface = exact.ground;
		Stub steep = new Stub();
		steep.ground = (x, z) -> x == WEST ? 60 + slope + 1 : 60;
		steep.surface = steep.ground;
		helper.assertTrue(choose(Placement.surface(slope), exact).isPresent(), "ground exactly at the slope limit was refused");
		helper.assertTrue(choose(Placement.surface(slope), steep).isEmpty(), "ground one block past the slope limit was accepted");
		helper.succeed();
	}

	@GameTest
	public void aSurfaceSiteRefusesWater(final GameTestHelper helper) {
		Stub lake = new Stub();
		lake.surface = (x, z) -> x == WEST + SIZE_X - 1 && z == NORTH ? 63 : 60;
		helper.assertTrue(choose(Placement.surface(3), lake).isEmpty(), "a surface site was accepted over water");
		helper.succeed();
	}

	@GameTest
	public void siteBoundsAreLimitedToTheStructureBox(final GameTestHelper helper) {
		boolean tooWide = refuses(RuinSite.MAX_X + 1, 10, 10);
		boolean tooTall = refuses(10, RuinSite.MAX_Y + 1, 10);
		boolean tooDeep = refuses(10, 10, RuinSite.MAX_Z + 1);
		boolean empty = refuses(0, 10, 10);
		boolean largest = !refuses(RuinSite.MAX_X, RuinSite.MAX_Y, RuinSite.MAX_Z);
		WorldTestSupport.result("siteBounds", "max=" + RuinSite.MAX_X + "x" + RuinSite.MAX_Y + "x" + RuinSite.MAX_Z + " refusesBigger=" + (tooWide && tooTall && tooDeep) + " acceptsLargest=" + largest);
		helper.assertTrue(tooWide && tooTall && tooDeep && empty, "a site outside 64 x 48 x 64 was accepted");
		helper.assertTrue(largest, "the largest allowed box was refused");
		helper.succeed();
	}

	private static boolean refuses(final int x, final int y, final int z) {
		try {
			RuinSite.builder("bounds_probe").bounds(x, y, z);
			return false;
		} catch (IllegalArgumentException e) {
			return true;
		}
	}

	@GameTest
	public void aCaveSiteTightensSearchToCoveredFloors(final GameTestHelper helper) {
		Placement rule = Placement.cave(-40, 50, 10);
		Stub stub = new Stub();
		stub.surface = (x, z) -> -40 + SIZE_Y - 1 + 10 + 1;
		int hits = 0;
		for (long seed = 0; seed < 20; seed++) {
			Optional<BlockPos> at = rule.choose(stub, RandomSource.create(seed), WEST, NORTH, SIZE_X, SIZE_Y, SIZE_Z);
			if (at.isPresent() && at.get().getY() >= -40 && at.get().getY() <= -39) {
				hits++;
			}
		}
		WorldTestSupport.result("caveBoundedSearch", "hits=" + hits + "/20");
		helper.assertTrue(hits == 20, "bounded cave search missed valid covered floors: " + hits + "/20");
		helper.succeed();
	}

	@GameTest
	public void identicalSeedPlacementMeasurementReportsBaselineAndRevisedRates(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		StructureSet surfaceSet = loadSet(level, Wave2PlacementGameTest.SURFACE_SET);
		StructureSet caveSet = loadSet(level, Wave2PlacementGameTest.CAVE_SET);
		helper.assertTrue(surfaceSet != null && caveSet != null, "missing sites or cave_sites structure set");
		RandomSpreadStructurePlacement surfaceSpread = (RandomSpreadStructurePlacement) surfaceSet.placement();
		RandomSpreadStructurePlacement caveSpread = (RandomSpreadStructurePlacement) caveSet.placement();
		RandomSpreadStructurePlacement baselineSpread = new RandomSpreadStructurePlacement(
			Vec3i.ZERO,
			AbstractSpreadingStructurePlacement.FrequencyReductionMethod.DEFAULT,
			1.0F,
			702913845,
			Optional.empty(),
			12,
			9,
			RandomSpreadType.LINEAR
		);
		Map<String, Integer> surfaceWeights = setWeights(surfaceSet);
		Map<String, Integer> caveWeights = setWeights(caveSet);
		Map<String, Integer> baselineWeights = new LinkedHashMap<>(surfaceWeights);
		baselineWeights.putAll(caveWeights);
		Placement.Probe terrain = syntheticTerrain();
		long[] seeds = {12345L, 67890L, 246810L};
		int minChunk = RuinSitePlanGameTest.MIN_CHUNK;
		int maxChunk = RuinSitePlanGameTest.MAX_CHUNK;
		double areaPer10k = (double) seeds.length * (maxChunk - minChunk + 1) * (maxChunk - minChunk + 1) / 10000.0;
		Map<String, Integer> baselineCounts = initCounts(baselineWeights);
		Map<String, Integer> revisedCounts = initCounts(baselineWeights);
		for (long seed : seeds) {
			measureSet(seed, minChunk, maxChunk, baselineSpread, baselineWeights, terrain, baselineCounts);
			measureSet(seed, minChunk, maxChunk, surfaceSpread, surfaceWeights, terrain, revisedCounts);
			measureSet(seed, minChunk, maxChunk, caveSpread, caveWeights, terrain, revisedCounts);
		}
		int baselineSurface = sumGroup(baselineCounts, surfaceWeights.keySet());
		int baselineCave = sumGroup(baselineCounts, caveWeights.keySet());
		int revisedSurface = sumGroup(revisedCounts, surfaceWeights.keySet());
		int revisedCave = sumGroup(revisedCounts, caveWeights.keySet());
		StringBuilder perPoi = new StringBuilder();
		for (String id : baselineWeights.keySet()) {
			perPoi.append(' ').append(id).append('=')
				.append(String.format(Locale.ROOT, "%.2f->%.2f", baselineCounts.get(id) / areaPer10k, revisedCounts.get(id) / areaPer10k));
		}
		WorldTestSupport.result(
			"placementDistribution",
			String.format(
				Locale.ROOT,
				"seeds=%d area10k=%.2f surface=%.2f->%.2f cave=%.2f->%.2f%s",
				seeds.length,
				areaPer10k,
				baselineSurface / areaPer10k,
				revisedSurface / areaPer10k,
				baselineCave / areaPer10k,
				revisedCave / areaPer10k,
				perPoi
			)
		);
		double baselineSurfaceRate = baselineSurface / areaPer10k;
		double baselineCaveRate = baselineCave / areaPer10k;
		double revisedSurfaceRate = revisedSurface / areaPer10k;
		double revisedCaveRate = revisedCave / areaPer10k;
		double expectedSurfaceRate = 10000.0 / (surfaceSpread.spacing() * surfaceSpread.spacing());
		double expectedCaveRate = 10000.0 / (caveSpread.spacing() * caveSpread.spacing());
		helper.assertTrue(baselineSurface > 0 && baselineCave > 0, "baseline surface or cave group placed 0 sites");
		helper.assertTrue(revisedSurfaceRate >= expectedSurfaceRate * 0.85 && revisedSurfaceRate <= expectedSurfaceRate * 1.15,
			String.format(Locale.ROOT, "revised surface rate %.2f outside target %.2f +/-15%%", revisedSurfaceRate, expectedSurfaceRate));
		helper.assertTrue(revisedCaveRate >= expectedCaveRate * 0.85 && revisedCaveRate <= expectedCaveRate * 1.15,
			String.format(Locale.ROOT, "revised cave rate %.2f outside target %.2f +/-15%%", revisedCaveRate, expectedCaveRate));
		helper.assertTrue(revisedSurfaceRate >= baselineSurfaceRate * 0.85,
			String.format(Locale.ROOT, "revised surface rate %.2f regressed too far below baseline %.2f", revisedSurfaceRate, baselineSurfaceRate));
		helper.assertTrue(revisedCaveRate >= baselineCaveRate * 0.85,
			String.format(Locale.ROOT, "revised cave rate %.2f regressed too far below baseline %.2f", revisedCaveRate, baselineCaveRate));
		for (String id : baselineWeights.keySet()) {
			helper.assertTrue(baselineCounts.get(id) > 0, "baseline distribution placed 0 of " + id);
			helper.assertTrue(revisedCounts.get(id) > 0, "revised distribution placed 0 of " + id);
		}
		helper.succeed();
	}

	private static StructureSet loadSet(final ServerLevel level, final String path) {
		ResourceKey<StructureSet> key = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, path));
		return level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(key).map(Holder::value).orElse(null);
	}

	private static Map<String, Integer> setWeights(final StructureSet set) {
		Map<String, Integer> map = new LinkedHashMap<>();
		for (StructureSet.StructureSelectionEntry entry : set.structures()) {
			if (entry.structure().value() instanceof RuinStructure ruin) {
				map.merge(ruin.site(), entry.weight(), Integer::sum);
			}
		}
		return map;
	}

	private static Map<String, Integer> initCounts(final Map<String, Integer> weights) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (String id : weights.keySet()) {
			counts.put(id, 0);
		}
		return counts;
	}

	private static int sumGroup(final Map<String, Integer> counts, final Iterable<String> ids) {
		int total = 0;
		for (String id : ids) {
			total += counts.getOrDefault(id, 0);
		}
		return total;
	}

	private static void measureSet(
		final long seed,
		final int minChunk,
		final int maxChunk,
		final RandomSpreadStructurePlacement spread,
		final Map<String, Integer> weights,
		final Placement.Probe terrain,
		final Map<String, Integer> counts
	) {
		int totalWeight = weights.values().stream().mapToInt(Integer::intValue).sum();
		for (int cx = minChunk; cx <= maxChunk; cx++) {
			for (int cz = minChunk; cz <= maxChunk; cz++) {
				ChunkPos candidate = spread.getPotentialStructureChunk(seed, cx, cz);
				if (candidate.x() != cx || candidate.z() != cz) {
					continue;
				}
				RandomSource random = RandomSource.create(seed ^ (cx * 341873128712L + cz * 132897987541L));
				String chosen = pickWeighted(weights, totalWeight, random.nextInt(totalWeight));
				RuinSite site = RuinSites.get(chosen);
				if (site == null) {
					continue;
				}
				int west = candidate.getMiddleBlockX() - site.sizeX() / 2;
				int north = candidate.getMiddleBlockZ() - site.sizeZ() / 2;
				if (site.placement().choose(terrain, random, west, north, site.sizeX(), site.sizeY(), site.sizeZ()).isPresent()) {
					counts.merge(chosen, 1, Integer::sum);
				}
			}
		}
	}

	private static String pickWeighted(final Map<String, Integer> weights, final int totalWeight, final int roll) {
		int cursor = roll % totalWeight;
		for (Map.Entry<String, Integer> entry : weights.entrySet()) {
			cursor -= entry.getValue();
			if (cursor < 0) {
				return entry.getKey();
			}
		}
		return weights.keySet().iterator().next();
	}

	private static Placement.Probe syntheticTerrain() {
		return new Placement.Probe() {
			@Override
			public int groundY(final int x, final int z) {
				return 68 + ((Math.floorDiv(x, 32) + Math.floorDiv(z, 32)) & 1);
			}

			@Override
			public int surfaceY(final int x, final int z) {
				return groundY(x, z);
			}

			@Override
			public BlockState stateAt(final int x, final int y, final int z) {
				return Blocks.STONE.defaultBlockState();
			}

			@Override
			public int minY() {
				return -64;
			}

			@Override
			public int maxY() {
				return 320;
			}
		};
	}
}
