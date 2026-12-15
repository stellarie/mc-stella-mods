package com.stella.tower;

import java.util.EnumMap;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

/** Wave 1 chest tier bands, THE_LOST_ROOMS clue book, and Lost Room entry banner tests (AC-10..AC-12). */
public class TowerWaveContentGameTest {
	private static final long SEED = 20_261_213L;
	private static final int[] BAND_FLOORS = {1, 9, 10, 24, 25, 49, 50, 100};

	@GameTest
	public void chestBandsSumToTotalWeightAndIncreaseHighTierMonotonically(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		RandomSource random = RandomSource.create(SEED);
		int prevDiamond = -1;
		int prevNetherite = -1;
		int prevDebris = -1;
		for (int floor : BAND_FLOORS) {
			int sum = 0;
			for (TowerChests.Category category : TowerChests.Category.values()) {
				int w = TowerChests.weightFor(category, floor);
				helper.assertTrue(w >= 0, "negative weight " + w + " for " + category + " on floor " + floor);
				sum += w;
			}
			helper.assertTrue(sum == TowerChests.TOTAL_WEIGHT, "floor " + floor + " weights sum to " + sum + ", not " + TowerChests.TOTAL_WEIGHT);
			int d = TowerChests.weightFor(TowerChests.Category.DIAMOND_GEAR, floor);
			int n = TowerChests.weightFor(TowerChests.Category.NETHERITE_GEAR, floor);
			int a = TowerChests.weightFor(TowerChests.Category.ANCIENT_DEBRIS, floor);
			helper.assertTrue(d >= prevDiamond && n >= prevNetherite && a >= prevDebris,
				"high-tier weights decreased at floor " + floor + ": d=" + d + " n=" + n + " a=" + a);
			prevDiamond = d;
			prevNetherite = n;
			prevDebris = a;
			// Exercise a seeded roll on each boundary floor.
			TowerChests.Draw draw = TowerChests.roll(level, floor, random);
			helper.assertTrue(draw.category() != null, "null category draw on floor " + floor);
		}
		int d1 = TowerChests.weightFor(TowerChests.Category.DIAMOND_GEAR, 1);
		int d10 = TowerChests.weightFor(TowerChests.Category.DIAMOND_GEAR, 10);
		int d25 = TowerChests.weightFor(TowerChests.Category.DIAMOND_GEAR, 25);
		int d50 = TowerChests.weightFor(TowerChests.Category.DIAMOND_GEAR, 50);
		TowerTestSupport.result("waveChestBands", "diamondWeights=" + d1 + "," + d10 + "," + d25 + "," + d50);
		helper.assertTrue(d1 < d10 && d10 < d25 && d25 < d50,
			"diamond gear weights did not strictly increase across bands: " + d1 + "," + d10 + "," + d25 + "," + d50);
		helper.succeed();
	}

	@GameTest
	public void lostRoomsClueBookRoundTripsAndSelectsUniformly(final GameTestHelper helper) {
		ItemStack book = TowerClues.of(TowerClues.Kind.THE_LOST_ROOMS);
		TowerClues.Kind roundTrip = TowerClues.teaches(book);
		WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
		helper.assertTrue(book.is(Items.WRITTEN_BOOK), "clue book is not a written book");
		helper.assertTrue(roundTrip == TowerClues.Kind.THE_LOST_ROOMS, "clue round-trip returned " + roundTrip);
		helper.assertTrue(content != null && content.pages().size() >= 3, "clue book missing pages");
		StringBuilder allText = new StringBuilder();
		for (var page : content.pages()) {
			allText.append(page.raw().getString()).append('\n');
		}
		String text = allText.toString().toLowerCase(java.util.Locale.ROOT);
		helper.assertTrue(text.contains("hut") && text.contains("level") && text.contains("blue portal") && text.contains("return"),
			"THE_LOST_ROOMS clue text missing required guidance: " + text);

		RandomSource random = RandomSource.create(SEED);
		Map<TowerClues.Kind, Integer> counts = new EnumMap<>(TowerClues.Kind.class);
		int draws = 5_000;
		for (int i = 0; i < draws; i++) {
			TowerClues.Kind k = TowerClues.teaches(TowerClues.roll(random));
			helper.assertTrue(k != null, "rolled clue had null kind");
			counts.merge(k, 1, Integer::sum);
		}
		int expected = draws / TowerClues.Kind.values().length;
		for (TowerClues.Kind k : TowerClues.Kind.values()) {
			int got = counts.getOrDefault(k, 0);
			helper.assertTrue(Math.abs(got - expected) <= 200, "non-uniform clue draw for " + k + ": " + got + " vs " + expected);
		}
		double ruinedChance = TowerClues.chanceOf(Identifier.withDefaultNamespace("chests/ruined_portal"));
		double customChance = TowerClues.chanceOf(Identifier.fromNamespaceAndPath("mod-stella-tower", "chests/custom"));
		TowerTestSupport.result("waveClues", "counts=" + counts + " ruinedChance=" + ruinedChance + " customChance=" + customChance);
		helper.assertTrue(ruinedChance > 0.0 && customChance == 0.0, "unexpected table eligibility: " + ruinedChance + ", " + customChance);
		helper.succeed();
	}

	@GameTest
	public void lostRoomEntryBannerContainsLevelAndReturnGuidance(final GameTestHelper helper) {
		Component banner = LostRooms.entryBanner(42);
		String text = banner.getString();
		TowerTestSupport.result("waveLostRoomBanner", "banner=" + text);
		helper.assertTrue(text.contains("42") || text.contains("lost_room"), "entry banner missing level: " + text);
		helper.assertTrue(text.toLowerCase(java.util.Locale.ROOT).contains("blue portal")
			&& text.toLowerCase(java.util.Locale.ROOT).contains("return"), "entry banner missing return guidance: " + text);
		helper.succeed();
	}
}
