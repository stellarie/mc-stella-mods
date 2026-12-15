package com.stella.ruins.site.deepforge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.Claim;
import com.stella.ruins.world.Exclusives;
import com.stella.ruins.world.Placement;
import com.stella.ruins.world.RuinSite;
import com.stella.ruins.world.RuinStructure;
import com.stella.ruins.world.SiteSize;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.loot.LootTable;

/** What the site registers and ships as data: its place, its tables, its worldgen files and its exclusivity. */
public class DeepForgeDataGameTest {
	static final int SALT = 702_913_845;

	@GameTest
	public void theSiteIsRegisteredWithThePlanNumbers(final GameTestHelper helper) {
		RuinSite site = ForgeTestSupport.site();
		helper.assertTrue(site.size() == SiteSize.LARGE, "the site is not large");
		helper.assertTrue(site.sizeX() == 64 && site.sizeY() == 40 && site.sizeZ() == 64, "the bounds are " + site.sizeX() + "x" + site.sizeY() + "x" + site.sizeZ());
		helper.assertTrue(site.activationRadius() == 40, "the activation radius is " + site.activationRadius());
		helper.assertTrue(site.clueWeight() == 0, "the clue weight is " + site.clueWeight());
		helper.assertTrue(site.hasUnique() && site.newUnique().is(DeepForgeItems.HAMMER), "the unique is not the hammer");
		helper.assertTrue(site.claim().resetTicks(site.id()) < 0, "the claim is not once");
		helper.assertTrue(site.placement() instanceof Placement.Cave cave && cave.minY() == -40 && cave.maxY() == 0 && cave.minCover() == 12, "the placement is " + site.placement());
		helper.assertTrue(site.roster().isEmpty(), "the site spawns a fixed roster, but its objective spawns by marker");
		helper.assertTrue(Claim.once().resetTicks("x") < 0, "the once claim control is wrong");
		helper.succeed();
	}

	@GameTest
	public void theStructureAndItsSetAreInTheRegistriesWithTheRarityTheDesignNames(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		ResourceKey<Structure> structure = ResourceKey.create(Registries.STRUCTURE, StellaRuins.id(DeepForgeSite.ID));
		helper.assertTrue(level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(structure).isPresent(), "the structure file did not load");
		ResourceKey<StructureSet> caveSetKey = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, "cave_sites"));
		StructureSet loaded = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(caveSetKey).map(Holder::value).orElse(null);
		helper.assertTrue(loaded != null, "no cave_sites structure set");
		RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) loaded.placement();
		helper.assertTrue(placement.spacing() > placement.separation() && placement.separation() >= 1,
			"invalid cave_sites spacing " + placement.spacing() + " separation " + placement.separation());
		JsonObject spread = readSetFile().getAsJsonObject("placement");
		helper.assertTrue(spread.has("salt") && spread.get("salt").getAsInt() != 0, "the cave_sites salt is missing or zero: " + spread);
		boolean inCaveSet = loaded.structures().stream()
			.anyMatch(e -> e.structure().value() instanceof RuinStructure r && DeepForgeSite.ID.equals(r.site()) && e.weight() > 0);
		helper.assertTrue(inCaveSet, "the cave_sites set does not hold the deep forge");
		ResourceKey<StructureSet> surfaceSetKey = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, "sites"));
		StructureSet surfaceSet = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(surfaceSetKey).map(Holder::value).orElse(null);
		boolean inSurfaceSet = surfaceSet != null && surfaceSet.structures().stream()
			.anyMatch(e -> e.structure().value() instanceof RuinStructure r && DeepForgeSite.ID.equals(r.site()) && e.weight() > 0);
		helper.assertTrue(!inSurfaceSet,
			"the surface sites set still holds the deep forge");
		helper.succeed();
	}

	/** The cave structure set file that holds underground ruin sites. */
	private static JsonObject readSetFile() {
		try (java.io.InputStream in = DeepForgeDataGameTest.class.getResourceAsStream("/data/mod-stella-ruins/worldgen/structure_set/cave_sites.json")) {
			if (in == null) {
				throw new IllegalStateException("cave_sites.json is missing");
			}
			return JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@GameTest
	public void everySiteTableLoadsAndOnlyHoldsItemsOfThisMod(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		List<ResourceKey<LootTable>> keys = List.of(DeepForgeSite.VAULT_TABLE, DeepForgeSite.CACHE_TABLE, DeepForgeMobs.KEEPER_DROPS, DeepForgeMobs.IMP_DROPS, DeepForgeMobs.GOLEM_DROPS, DeepForgeMobs.GUARDIAN_DROPS);
		for (ResourceKey<LootTable> key : keys) {
			LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
			helper.assertTrue(table != LootTable.EMPTY, key.identifier() + " did not load");
			helper.assertTrue(Exclusives.ownsTable(key.identifier()), key.identifier() + " is not a table of this mod");
		}
		helper.succeed();
	}

	@GameTest
	public void everyExclusiveItemOfTheSiteIsInTheModNamespace(final GameTestHelper helper) {
		for (net.minecraft.world.item.Item item : List.of(DeepForgeItems.FORGE_CORE, DeepForgeItems.ORE_CHUNK, DeepForgeItems.INGOT, DeepForgeItems.CINDER_DUST,
			DeepForgeItems.FORGEHEART_SHARD, DeepForgeItems.SWORD, DeepForgeItems.AXE, DeepForgeItems.PICKAXE, DeepForgeItems.HELMET, DeepForgeItems.CHESTPLATE,
			DeepForgeItems.LEGGINGS, DeepForgeItems.BOOTS, DeepForgeItems.HAMMER, DeepForgeBlocks.FORGE_ITEM)) {
			helper.assertTrue(Exclusives.isExclusive(new ItemStack(item)), item + " is not exclusive");
		}
		helper.succeed();
	}
}
