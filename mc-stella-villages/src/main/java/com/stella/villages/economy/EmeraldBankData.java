package com.stella.villages.economy;

import com.mojang.serialization.Codec;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Worldwide persistent emerald balance vault backing every Bank's Ender Box.
 */
public final class EmeraldBankData extends SavedData {
	private static final String ACCOUNTS_TAG = "accounts";
	private static final String VILLAGE_POOL_TAG = "village_pool";

	public static final Codec<EmeraldBankData> CODEC = CompoundTag.CODEC.xmap(
		EmeraldBankData::load,
		EmeraldBankData::save
	);

	private static final SavedDataType<EmeraldBankData> TYPE = new SavedDataType<>(
		VillageEconomy.id("emerald_bank"),
		EmeraldBankData::new,
		CODEC,
		DataFixTypes.LEVEL
	);

	private final Map<UUID, Long> balances = new LinkedHashMap<>();
	private long villagePool;

	public static EmeraldBankData get(final ServerLevel level) {
		return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public long getBalance(final UUID playerId) {
		if (playerId == null) {
			return this.villagePool;
		}
		return this.balances.getOrDefault(playerId, 0L);
	}

	public long getVillagePool() {
		return this.villagePool;
	}

	public long deposit(final UUID playerId, final long amount) {
		if (amount <= 0L) {
			return getBalance(playerId);
		}
		if (playerId == null) {
			this.villagePool = Math.addExact(this.villagePool, amount);
			setDirty();
			return this.villagePool;
		}
		long next = this.balances.getOrDefault(playerId, 0L) + amount;
		this.balances.put(playerId, next);
		setDirty();
		return next;
	}

	public long withdraw(final UUID playerId, final long requested) {
		if (requested <= 0L) {
			return 0L;
		}
		long current = getBalance(playerId);
		long taken = Math.min(current, requested);
		if (taken <= 0L) {
			return 0L;
		}
		if (playerId == null) {
			this.villagePool = current - taken;
		} else {
			this.balances.put(playerId, current - taken);
		}
		setDirty();
		return taken;
	}

	/**
	 * Counts all emeralds in the player's inventory (including emerald blocks as 9 emeralds).
	 */
	public static int countInventoryEmeralds(final ServerPlayer player) {
		int total = 0;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (stack.is(Items.EMERALD)) {
				total += stack.getCount();
			} else if (stack.is(Items.EMERALD_BLOCK)) {
				total += stack.getCount() * 9;
			}
		}
		return total;
	}

	/**
	 * Removes up to {@code maxAmount} emeralds from the player's inventory (loose emeralds first, then blocks).
	 */
	public static int takeInventoryEmeralds(final ServerPlayer player, final int maxAmount) {
		if (maxAmount <= 0) {
			return 0;
		}
		int taken = 0;
		for (int i = 0; i < player.getInventory().getContainerSize() && taken < maxAmount; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (stack.is(Items.EMERALD)) {
				int pull = Math.min(stack.getCount(), maxAmount - taken);
				stack.shrink(pull);
				taken += pull;
			}
		}
		for (int i = 0; i < player.getInventory().getContainerSize() && taken < maxAmount; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (stack.is(Items.EMERALD_BLOCK)) {
				int blocksNeeded = (maxAmount - taken) / 9;
				if (blocksNeeded <= 0) {
					break;
				}
				int pullBlocks = Math.min(stack.getCount(), blocksNeeded);
				stack.shrink(pullBlocks);
				taken += pullBlocks * 9;
			}
		}
		player.getInventory().setChanged();
		return taken;
	}

	/**
	 * Gives emeralds to the player, using emerald blocks for large withdrawals (>= 64).
	 */
	public static void giveEmeralds(final ServerPlayer player, final long amount) {
		long remaining = amount;
		if (remaining >= 64L) {
			long blocks = remaining / 9L;
			remaining = remaining % 9L;
			while (blocks > 0L) {
				int stackSize = (int) Math.min(64L, blocks);
				giveOrDrop(player, new ItemStack(Items.EMERALD_BLOCK, stackSize));
				blocks -= stackSize;
			}
		}
		while (remaining > 0L) {
			int stackSize = (int) Math.min(64L, remaining);
			giveOrDrop(player, new ItemStack(Items.EMERALD, stackSize));
			remaining -= stackSize;
		}
	}

	private static void giveOrDrop(final ServerPlayer player, final ItemStack stack) {
		if (!player.getInventory().add(stack)) {
			player.spawnAtLocation(player.level(), stack);
		}
	}

	private CompoundTag save() {
		CompoundTag root = new CompoundTag();
		root.putLong(VILLAGE_POOL_TAG, this.villagePool);
		ListTag list = new ListTag();
		for (Map.Entry<UUID, Long> entry : this.balances.entrySet()) {
			if (entry.getValue() <= 0L) {
				continue;
			}
			CompoundTag tag = new CompoundTag();
			tag.putString("uuid", entry.getKey().toString());
			tag.putLong("balance", entry.getValue());
			list.add(tag);
		}
		root.put(ACCOUNTS_TAG, list);
		return root;
	}

	private static EmeraldBankData load(final CompoundTag root) {
		EmeraldBankData data = new EmeraldBankData();
		data.villagePool = Math.max(0L, root.getLongOr(VILLAGE_POOL_TAG, 0L));
		ListTag list = root.getListOrEmpty(ACCOUNTS_TAG);
		for (Tag raw : list) {
			if (raw instanceof CompoundTag tag) {
				String uuidStr = tag.getStringOr("uuid", "");
				long bal = Math.max(0L, tag.getLongOr("balance", 0L));
				if (!uuidStr.isEmpty() && bal > 0L) {
					try {
						data.balances.put(UUID.fromString(uuidStr), bal);
					} catch (IllegalArgumentException ignored) {
					}
				}
			}
		}
		return data;
	}
}
