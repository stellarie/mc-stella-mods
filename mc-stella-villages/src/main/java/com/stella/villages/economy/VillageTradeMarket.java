package com.stella.villages.economy;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Worldwide village trading network tracking live crop demand and prices across villages.
 * Every tracked crop always has a base price; demand dynamically shifts based on shipments
 * and what each village farms.
 */
public final class VillageTradeMarket extends SavedData {
	public record CropEntry(Item item, String displayName, double basePrice) {
	}

	public record BestQuote(String villageName, double demandMultiplier, double effectivePrice) {
	}

	public static final List<CropEntry> TRACKED_CROPS = List.of(
		new CropEntry(Items.WHEAT, "Wheat", 1.0),
		new CropEntry(Items.CARROT, "Carrot", 1.0),
		new CropEntry(Items.POTATO, "Potato", 1.0),
		new CropEntry(Items.BEETROOT, "Beetroot", 1.2),
		new CropEntry(Items.MELON_SLICE, "Melon Slice", 0.5),
		new CropEntry(Items.PUMPKIN, "Pumpkin", 2.0),
		new CropEntry(Items.SUGAR_CANE, "Sugar Cane", 0.8),
		new CropEntry(Items.SWEET_BERRIES, "Sweet Berries", 1.0),
		new CropEntry(Items.COCOA_BEANS, "Cocoa Beans", 1.5),
		new CropEntry(Items.NETHER_WART, "Nether Wart", 2.5),
		new CropEntry(Items.GLOW_BERRIES, "Glow Berries", 1.8),
		new CropEntry(Items.APPLE, "Apple", 2.0)
	);

	private record VillageProfile(String name, Item farms, Item craves) {
	}

	private static final List<VillageProfile> DEFAULT_VILLAGES = List.of(
		new VillageProfile("Oakhaven", Items.WHEAT, Items.NETHER_WART),
		new VillageProfile("Riverbend", Items.SUGAR_CANE, Items.PUMPKIN),
		new VillageProfile("Sunmeadow", Items.CARROT, Items.COCOA_BEANS),
		new VillageProfile("Ironhearth", Items.POTATO, Items.APPLE),
		new VillageProfile("Frostbrook", Items.SWEET_BERRIES, Items.GLOW_BERRIES),
		new VillageProfile("Amberfield", Items.BEETROOT, Items.MELON_SLICE)
	);

	private static final double MIN_DEMAND = 0.60;
	private static final double MAX_DEMAND = 2.20;
	private static final String VILLAGES_TAG = "villages";

	public static final Codec<VillageTradeMarket> CODEC = CompoundTag.CODEC.xmap(
		VillageTradeMarket::load,
		VillageTradeMarket::save
	);

	private static final SavedDataType<VillageTradeMarket> TYPE = new SavedDataType<>(
		VillageEconomy.id("village_trade_market"),
		VillageTradeMarket::createDefault,
		CODEC,
		DataFixTypes.LEVEL
	);

	// villageName -> (itemId -> demandMultiplier)
	private final Map<String, Map<String, Double>> demandByVillage = new LinkedHashMap<>();

	public static VillageTradeMarket get(final ServerLevel level) {
		return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	private static VillageTradeMarket createDefault() {
		VillageTradeMarket market = new VillageTradeMarket();
		market.ensureDefaultVillages();
		return market;
	}

	private void ensureDefaultVillages() {
		for (VillageProfile profile : DEFAULT_VILLAGES) {
			Map<String, Double> map = this.demandByVillage.computeIfAbsent(profile.name(), k -> new LinkedHashMap<>());
			for (CropEntry crop : TRACKED_CROPS) {
				String key = itemKey(crop.item());
				if (!map.containsKey(key)) {
					double init = 1.0;
					if (crop.item() == profile.farms()) {
						init = 0.75;
					} else if (crop.item() == profile.craves()) {
						init = 1.65;
					}
					map.put(key, init);
				}
			}
		}
	}

	public static CropEntry findCrop(final Item item) {
		for (CropEntry entry : TRACKED_CROPS) {
			if (entry.item() == item) {
				return entry;
			}
		}
		return null;
	}

	public static boolean isShippableCrop(final Item item) {
		return findCrop(item) != null;
	}

	public static String itemKey(final Item item) {
		return BuiltInRegistries.ITEM.getKey(item).toString();
	}

	public BestQuote bestQuote(final Item item) {
		ensureDefaultVillages();
		CropEntry entry = findCrop(item);
		double base = entry != null ? entry.basePrice() : 1.0;
		String key = itemKey(item);
		String bestVillage = "Oakhaven";
		double bestDemand = 1.0;
		for (Map.Entry<String, Map<String, Double>> village : this.demandByVillage.entrySet()) {
			double d = village.getValue().getOrDefault(key, 1.0);
			if (d > bestDemand) {
				bestDemand = d;
				bestVillage = village.getKey();
			}
		}
		return new BestQuote(bestVillage, bestDemand, base * bestDemand);
	}

	public List<String> topVillageLines(final Item item, final int limit) {
		ensureDefaultVillages();
		String key = itemKey(item);
		List<Map.Entry<String, Double>> list = new ArrayList<>();
		for (Map.Entry<String, Map<String, Double>> village : this.demandByVillage.entrySet()) {
			list.add(Map.entry(village.getKey(), village.getValue().getOrDefault(key, 1.0)));
		}
		list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
		List<String> lines = new ArrayList<>();
		for (int i = 0; i < Math.min(limit, list.size()); i++) {
			Map.Entry<String, Double> e = list.get(i);
			lines.add(String.format(Locale.ROOT, "  %s: %.2fx", e.getKey(), e.getValue()));
		}
		return lines;
	}

	/**
	 * Shifts demand when crops are shipped or sold: oversupplied crop dips, other crops nudge up.
	 */
	public void recordShipment(final Item item, final int count) {
		if (count <= 0 || !isShippableCrop(item)) {
			return;
		}
		ensureDefaultVillages();
		String key = itemKey(item);
		double drop = Math.min(0.25, count * 0.0025);
		double bump = Math.min(0.05, count * 0.0005);
		for (Map<String, Double> villageMap : this.demandByVillage.values()) {
			for (Map.Entry<String, Double> e : villageMap.entrySet()) {
				double next = e.getKey().equals(key) ? e.getValue() - drop : e.getValue() + bump;
				e.setValue(clampDemand(next));
			}
		}
		setDirty();
	}

	/**
	 * Daily market drift: villages gently return toward their specialty/craving equilibrium with small variance.
	 */
	public void onNewDay(final ServerLevel level) {
		ensureDefaultVillages();
		Random rng = new Random(level.getGameTime() ^ 0x5EED1234L);
		for (VillageProfile profile : DEFAULT_VILLAGES) {
			Map<String, Double> map = this.demandByVillage.get(profile.name());
			if (map == null) {
				continue;
			}
			for (CropEntry crop : TRACKED_CROPS) {
				String key = itemKey(crop.item());
				double current = map.getOrDefault(key, 1.0);
				double target = 1.0;
				if (crop.item() == profile.farms()) {
					target = 0.75;
				} else if (crop.item() == profile.craves()) {
					target = 1.65;
				}
				double jitter = (rng.nextDouble() - 0.5) * 0.24;
				double next = current + (target - current) * 0.25 + jitter;
				map.put(key, clampDemand(next));
			}
		}
		setDirty();
	}

	private static double clampDemand(final double v) {
		return Math.max(MIN_DEMAND, Math.min(MAX_DEMAND, v));
	}

	private CompoundTag save() {
		CompoundTag root = new CompoundTag();
		ListTag villages = new ListTag();
		for (Map.Entry<String, Map<String, Double>> village : this.demandByVillage.entrySet()) {
			CompoundTag vTag = new CompoundTag();
			vTag.putString("name", village.getKey());
			CompoundTag prices = new CompoundTag();
			for (Map.Entry<String, Double> e : village.getValue().entrySet()) {
				prices.putDouble(e.getKey(), e.getValue());
			}
			vTag.put("demands", prices);
			villages.add(vTag);
		}
		root.put(VILLAGES_TAG, villages);
		return root;
	}

	private static VillageTradeMarket load(final CompoundTag root) {
		VillageTradeMarket market = new VillageTradeMarket();
		ListTag villages = root.getListOrEmpty(VILLAGES_TAG);
		for (Tag raw : villages) {
			if (raw instanceof CompoundTag vTag) {
				String name = vTag.getStringOr("name", "");
				if (name.isEmpty()) {
					continue;
				}
				CompoundTag demands = vTag.getCompoundOrEmpty("demands");
				Map<String, Double> map = new LinkedHashMap<>();
				for (String key : demands.keySet()) {
					map.put(key, clampDemand(demands.getDoubleOr(key, 1.0)));
				}
				market.demandByVillage.put(name, map);
			}
		}
		market.ensureDefaultVillages();
		return market;
	}
}
