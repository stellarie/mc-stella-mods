package com.stella.ruins.world;

import com.stella.ruins.StellaRuins;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/** AC08: surface/cave structure set partition, independent valid grids and identical-seed placement measurements. */
public class Wave2PlacementGameTest {
	static final String SURFACE_SET = "sites";
	static final String CAVE_SET = "cave_sites";
	static final Set<String> EXPECTED_SURFACE = Set.of(
		"ambush_camp", "fallen_watchtower", "meteor_crater", "proving_grounds", "ruined_keep", "wayshrine"
	);
	static final Set<String> EXPECTED_CAVE = Set.of(
		"crystal_grotto", "deep_forge", "lost_miners_camp", "sealed_vault", "spider_nest"
	);

	private static StructureSet loadSet(final ServerLevel level, final String path) {
		ResourceKey<StructureSet> key = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, path));
		return level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(key).map(Holder::value).orElse(null);
	}

	private static Map<String, Integer> weights(final StructureSet set) {
		Map<String, Integer> map = new LinkedHashMap<>();
		for (StructureSet.StructureSelectionEntry entry : set.structures()) {
			if (entry.structure().value() instanceof RuinStructure ruin) {
				map.merge(ruin.site(), entry.weight(), Integer::sum);
			}
		}
		return map;
	}

	@GameTest
	public void surfaceAndCaveSetsPartitionAllElevenPoisWithIndependentValidGrids(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		StructureSet surface = loadSet(level, SURFACE_SET);
		StructureSet cave = loadSet(level, CAVE_SET);
		helper.assertTrue(surface != null, "missing structure set: " + SURFACE_SET);
		helper.assertTrue(cave != null, "missing structure set: " + CAVE_SET);
		helper.assertTrue(surface.placement() instanceof RandomSpreadStructurePlacement, "surface placement is not RandomSpread");
		helper.assertTrue(cave.placement() instanceof RandomSpreadStructurePlacement, "cave placement is not RandomSpread");
		RandomSpreadStructurePlacement surfaceSpread = (RandomSpreadStructurePlacement) surface.placement();
		RandomSpreadStructurePlacement caveSpread = (RandomSpreadStructurePlacement) cave.placement();
		Map<String, Integer> surfaceWeights = weights(surface);
		Map<String, Integer> caveWeights = weights(cave);
		Set<String> overlap = new LinkedHashSet<>(surfaceWeights.keySet());
		overlap.retainAll(caveWeights.keySet());
		List<ChunkPos> surfaceChunks = RuinSitePlanGameTest.potential(surfaceSpread);
		List<ChunkPos> caveChunks = RuinSitePlanGameTest.potential(caveSpread);
		WorldTestSupport.result("wave2PlacementPartition", "surfaceIds=" + surfaceWeights.keySet() + " caveIds=" + caveWeights.keySet()
			+ " surfaceSpacing=" + surfaceSpread.spacing() + "/" + surfaceSpread.separation()
			+ " caveSpacing=" + caveSpread.spacing() + "/" + caveSpread.separation()
			+ " surfacePotential=" + surfaceChunks.size() + " cavePotential=" + caveChunks.size());
		helper.assertTrue(surfaceWeights.keySet().equals(EXPECTED_SURFACE), "surface set mismatch: " + surfaceWeights.keySet());
		helper.assertTrue(caveWeights.keySet().equals(EXPECTED_CAVE), "cave set mismatch: " + caveWeights.keySet());
		helper.assertTrue(overlap.isEmpty(), "POIs appear in both sets: " + overlap);
		helper.assertTrue(surfaceWeights.values().stream().allMatch(w -> w > 0), "non-positive surface weight: " + surfaceWeights);
		helper.assertTrue(caveWeights.values().stream().allMatch(w -> w > 0), "non-positive cave weight: " + caveWeights);
		helper.assertTrue(surfaceSpread.spacing() > surfaceSpread.separation() && surfaceSpread.separation() >= 1, "invalid surface grid");
		helper.assertTrue(caveSpread.spacing() > caveSpread.separation() && caveSpread.separation() >= 1, "invalid cave grid");
		helper.assertTrue(surfaceChunks.size() > 0 && caveChunks.size() > 0, "empty potential chunk measurement");
		helper.succeed();
	}
}
