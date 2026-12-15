package com.stella.villages.economy;

import com.mojang.serialization.Codec;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persistent 54-slot inventories for all Village Shipping Chests and end-of-day auto-shipment.
 */
public final class ShippingData extends SavedData {
	public static final int CHEST_SLOTS = 54;
	private static final String LAST_DAY_TAG = "last_day";
	private static final String CHESTS_TAG = "chests";

	public static final Codec<ShippingData> CODEC = CompoundTag.CODEC.xmap(
		ShippingData::load,
		ShippingData::save
	);

	private static final SavedDataType<ShippingData> TYPE = new SavedDataType<>(
		VillageEconomy.id("village_shipping"),
		ShippingData::new,
		CODEC,
		DataFixTypes.LEVEL
	);

	private long lastProcessedDay = -1L;
	private final Map<String, ChestEntry> chests = new LinkedHashMap<>();

	public static final class ChestEntry {
		private UUID ownerId;
		private final SimpleContainer container;
		private final int[] cachedQuality = new int[CHEST_SLOTS];

		private ChestEntry(final UUID ownerId, final Runnable onDirty) {
			this.ownerId = ownerId;
			this.container = new SimpleContainer(CHEST_SLOTS) {
				@Override
				public void setChanged() {
					super.setChanged();
					for (int i = 0; i < CHEST_SLOTS; i++) {
						ItemStack stack = getItem(i);
						cachedQuality[i] = stack.isEmpty() ? 1 : VillageEconomy.cropQualityTier(stack);
					}
					onDirty.run();
				}
			};
			for (int i = 0; i < CHEST_SLOTS; i++) {
				this.cachedQuality[i] = 1;
			}
		}

		public UUID ownerId() {
			return this.ownerId;
		}

		public void setOwnerIfAbsent(final UUID playerId) {
			if (this.ownerId == null && playerId != null) {
				this.ownerId = playerId;
			}
		}

		public SimpleContainer container() {
			return this.container;
		}
	}

	public static ShippingData get(final ServerLevel level) {
		return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public static String chestKey(final ServerLevel level, final BlockPos pos) {
		return level.dimension().identifier() + ":" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
	}

	public ChestEntry getOrCreateChest(final ServerLevel level, final BlockPos pos, final UUID ownerId) {
		String key = chestKey(level, pos);
		ChestEntry entry = this.chests.computeIfAbsent(key, k -> new ChestEntry(ownerId, this::setDirty));
		if (entry.ownerId() == null && ownerId != null) {
			entry.setOwnerIfAbsent(ownerId);
			setDirty();
		}
		return entry;
	}

	public void removeChest(final ServerLevel level, final BlockPos pos) {
		if (this.chests.remove(chestKey(level, pos)) != null) {
			setDirty();
		}
	}

	/**
	 * Allows village workers or automation to deposit a crop stack into a Shipping Chest.
	 */
	public static boolean depositCrop(final ServerLevel level, final BlockPos pos, final ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		ShippingData data = get(level);
		ChestEntry entry = data.getOrCreateChest(level, pos, null);
		ItemStack remainder = entry.container().addItem(stack.copy());
		if (remainder.getCount() < stack.getCount()) {
			stack.setCount(remainder.getCount());
			data.setDirty();
			return true;
		}
		return false;
	}

	public boolean checkAndAdvanceDay(final long currentDay) {
		if (this.lastProcessedDay < 0L) {
			this.lastProcessedDay = currentDay;
			setDirty();
			return false;
		}
		if (currentDay > this.lastProcessedDay) {
			this.lastProcessedDay = currentDay;
			setDirty();
			return true;
		}
		return false;
	}

	/**
	 * Sells all shippable crops in every Shipping Chest, deposits proceeds into Bank's Ender Box,
	 * updates live trade demand, and broadcasts a pure-ASCII summary to each owner.
	 */
	public void processEndOfDay(final ServerLevel level) {
		VillageTradeMarket market = VillageTradeMarket.get(level);
		EmeraldBankData bank = EmeraldBankData.get(level);
		Map<UUID, Long> earningsByOwner = new LinkedHashMap<>();
		Map<UUID, Integer> itemsByOwner = new LinkedHashMap<>();
		long villagePoolEarnings = 0L;
		int villagePoolItems = 0;

		for (ChestEntry chest : this.chests.values()) {
			double chestValue = 0.0;
			int chestItems = 0;
			for (int i = 0; i < CHEST_SLOTS; i++) {
				ItemStack stack = chest.container().getItem(i);
				if (stack.isEmpty()) {
					continue;
				}
				VillageTradeMarket.CropEntry crop = VillageTradeMarket.findCrop(stack.getItem());
				if (crop == null) {
					continue;
				}
				int count = stack.getCount();
				int tier = Math.max(chest.cachedQuality[i], VillageEconomy.cropQualityTier(stack));
				double qualityMult = VillageEconomy.qualityMultiplier(tier);
				VillageTradeMarket.BestQuote quote = market.bestQuote(crop.item());
				chestValue += count * crop.basePrice() * qualityMult * quote.demandMultiplier();
				chestItems += count;
				market.recordShipment(crop.item(), count);
				chest.container().setItem(i, ItemStack.EMPTY);
			}
			if (chestItems > 0) {
				long emeralds = Math.max(1L, Math.round(chestValue));
				if (chest.ownerId() != null) {
					earningsByOwner.merge(chest.ownerId(), emeralds, Long::sum);
					itemsByOwner.merge(chest.ownerId(), chestItems, Integer::sum);
				} else {
					villagePoolEarnings += emeralds;
					villagePoolItems += chestItems;
				}
			}
		}

		for (Map.Entry<UUID, Long> e : earningsByOwner.entrySet()) {
			UUID ownerId = e.getKey();
			long earned = e.getValue();
			int count = itemsByOwner.getOrDefault(ownerId, 0);
			long newBalance = bank.deposit(ownerId, earned);
			ServerPlayer player = level.getServer().getPlayerList().getPlayer(ownerId);
			if (player != null) {
				player.sendSystemMessage(Component.literal(
					"[Shipping] End-of-day shipment complete: " + count + " crops sold for "
						+ earned + " Emeralds! Bank balance: " + newBalance + "."
				));
			}
		}

		if (villagePoolEarnings > 0L) {
			long poolBalance = bank.deposit(null, villagePoolEarnings);
			for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
				player.sendSystemMessage(Component.literal(
					"[Shipping] Village shipment complete: " + villagePoolItems + " crops sold for "
						+ villagePoolEarnings + " Emeralds (Village Pool: " + poolBalance + ")."
				));
			}
		}
		setDirty();
	}

	private CompoundTag save() {
		CompoundTag root = new CompoundTag();
		root.putLong(LAST_DAY_TAG, this.lastProcessedDay);
		ListTag chestList = new ListTag();
		for (Map.Entry<String, ChestEntry> e : this.chests.entrySet()) {
			CompoundTag cTag = new CompoundTag();
			cTag.putString("key", e.getKey());
			if (e.getValue().ownerId() != null) {
				cTag.putString("owner", e.getValue().ownerId().toString());
			}
			ListTag items = new ListTag();
			SimpleContainer inv = e.getValue().container();
			for (int i = 0; i < CHEST_SLOTS; i++) {
				ItemStack stack = inv.getItem(i);
				if (stack.isEmpty()) {
					continue;
				}
				CompoundTag iTag = new CompoundTag();
				iTag.putInt("slot", i);
				iTag.putString("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
				iTag.putInt("count", stack.getCount());
				iTag.putInt("quality", e.getValue().cachedQuality[i]);
				items.add(iTag);
			}
			cTag.put("items", items);
			chestList.add(cTag);
		}
		root.put(CHESTS_TAG, chestList);
		return root;
	}

	private static ShippingData load(final CompoundTag root) {
		ShippingData data = new ShippingData();
		data.lastProcessedDay = root.getLongOr(LAST_DAY_TAG, -1L);
		ListTag chestList = root.getListOrEmpty(CHESTS_TAG);
		for (Tag raw : chestList) {
			if (raw instanceof CompoundTag cTag) {
				String key = cTag.getStringOr("key", "");
				if (key.isEmpty()) {
					continue;
				}
				UUID owner = null;
				String ownerStr = cTag.getStringOr("owner", "");
				if (!ownerStr.isEmpty()) {
					try {
						owner = UUID.fromString(ownerStr);
					} catch (IllegalArgumentException ignored) {
					}
				}
				ChestEntry entry = new ChestEntry(owner, data::setDirty);
				ListTag items = cTag.getListOrEmpty("items");
				for (Tag rawItem : items) {
					if (rawItem instanceof CompoundTag iTag) {
						int slot = iTag.getIntOr("slot", -1);
						String itemId = iTag.getStringOr("item", "");
						int count = iTag.getIntOr("count", 0);
						int quality = Math.max(1, Math.min(4, iTag.getIntOr("quality", 1)));
						if (slot >= 0 && slot < CHEST_SLOTS && count > 0 && !itemId.isEmpty()) {
							Identifier id = Identifier.tryParse(itemId);
							if (id != null) {
								Item item = BuiltInRegistries.ITEM.getValue(id);
								if (item != Items.AIR) {
									entry.container().setItem(slot, new ItemStack(item, count));
									entry.cachedQuality[slot] = quality;
								}
							}
						}
					}
				}
				data.chests.put(key, entry);
			}
		}
		return data;
	}
}
