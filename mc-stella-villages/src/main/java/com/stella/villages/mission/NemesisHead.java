package com.stella.villages.mission;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

public final class NemesisHead {
	public static final int STANDARD_BOOK_COUNT = 3;
	public static final int HIGH_TIER_BOOK_COUNT = 3;
	public static final int HIGH_TIER_DIAMONDS = 16;
	private static final String TYPE_KEY = "mc_stella_villages_nemesis_type";
	private static final Map<Identifier, Item> VANILLA_HEADS = Map.of(
		Identifier.parse("minecraft:zombie"), Items.ZOMBIE_HEAD,
		Identifier.parse("minecraft:skeleton"), Items.SKELETON_SKULL,
		Identifier.parse("minecraft:creeper"), Items.CREEPER_HEAD,
		Identifier.parse("minecraft:wither_skeleton"), Items.WITHER_SKELETON_SKULL,
		Identifier.parse("minecraft:piglin"), Items.PIGLIN_HEAD
	);
	private static final Set<Item> TRADEABLE_VANILLA_HEADS = Set.of(
		Items.ZOMBIE_HEAD, Items.SKELETON_SKULL, Items.CREEPER_HEAD,
		Items.WITHER_SKELETON_SKULL, Items.PIGLIN_HEAD, Items.DRAGON_HEAD
	);

	private NemesisHead() {
	}

	public static Item itemFor(final Identifier type) {
		return VANILLA_HEADS.getOrDefault(type, Items.PLAYER_HEAD);
	}

	public static ItemStack create(final Identifier type) {
		ItemStack head = new ItemStack(itemFor(type));
		CompoundTag data = new CompoundTag();
		data.putString(TYPE_KEY, type.toString());
		head.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
		head.set(DataComponents.ITEM_NAME, Component.literal(
			BuiltInRegistries.ENTITY_TYPE.getValue(type).getDescription().getString() + " Head"
		));
		return head;
	}

	public static boolean isAuthenticNemesisHead(final ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) {
			return false;
		}
		Optional<String> rawType = data.copyTag().getString(TYPE_KEY);
		if (rawType.isEmpty() || rawType.get().isBlank()) {
			return false;
		}
		Identifier type = Identifier.tryParse(rawType.get());
		if (type == null || BuiltInRegistries.ENTITY_TYPE.get(type).isEmpty()) {
			return false;
		}
		return stack.is(itemFor(type));
	}

	public static boolean isTradeableHead(final ItemStack stack) {
		if (stack.isEmpty()) {
			return false;
		}
		if (TRADEABLE_VANILLA_HEADS.contains(stack.getItem())) {
			return true;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return stack.is(Items.PLAYER_HEAD) && data != null
			&& data.copyTag().getString(TYPE_KEY).isPresent();
	}

	/**
	 * Atomically validates and consumes one authenticated Nemesis Head from the player's hands or inventory,
	 * granting high-tier rewards (max-level enchanted books + diamonds).
	 */
	public static boolean tradeHighTierFromInventory(final ServerLevel level, final ServerPlayer player) {
		if (level == null || player == null || !player.isAlive()) {
			return false;
		}
		ItemStack authentic = findAuthenticNemesisHead(player);
		if (authentic == null) {
			return false;
		}
		return tradeHighTier(level, player, authentic);
	}

	private static @org.jspecify.annotations.Nullable ItemStack findAuthenticNemesisHead(final ServerPlayer player) {
		ItemStack main = player.getMainHandItem();
		if (isAuthenticNemesisHead(main)) {
			return main;
		}
		ItemStack off = player.getOffhandItem();
		if (isAuthenticNemesisHead(off)) {
			return off;
		}
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack candidate = player.getInventory().getItem(slot);
			if (isAuthenticNemesisHead(candidate)) {
				return candidate;
			}
		}
		return null;
	}

	public static boolean tradeHighTier(final ServerLevel level, final ServerPlayer player, final ItemStack head) {
		if (level == null || player == null || !player.isAlive() || !isAuthenticNemesisHead(head)) {
			return false;
		}
		List<ItemStack> rewards = new ArrayList<>(HIGH_TIER_BOOK_COUNT + 1);
		for (int index = 0; index < HIGH_TIER_BOOK_COUNT; index++) {
			rewards.add(maxLevelEnchantedBook(level, level.getRandom()));
		}
		rewards.add(new ItemStack(Items.DIAMOND, HIGH_TIER_DIAMONDS));
		// Consume input only after all rewards have been built and validated.
		head.shrink(1);
		for (ItemStack reward : rewards) {
			if (!player.getInventory().add(reward)) {
				level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(
					level, player.getX(), player.getY(), player.getZ(), reward
				));
			}
		}
		return true;
	}

	/** One registry enchantment at its maximum level. */
	public static ItemStack maxLevelEnchantedBook(final ServerLevel level, final RandomSource random) {
		List<Holder<Enchantment>> pool = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
			.listElements().map(holder -> (Holder<Enchantment>) holder).toList();
		Holder<Enchantment> enchantment = pool.get(random.nextInt(pool.size()));
		return EnchantmentHelper.createBook(new EnchantmentInstance(enchantment, enchantment.value().getMaxLevel()));
	}

	public static boolean isStandardTradeHead(final ItemStack stack) {
		return isTradeableHead(stack) && !isAuthenticNemesisHead(stack);
	}

	/** Consumes one non-authentic tradeable mob head from the player's hands or inventory and grants three enchanted books. */
	public static boolean tradeFromInventory(final ServerLevel level, final ServerPlayer player) {
		ItemStack main = player.getMainHandItem();
		if (isStandardTradeHead(main)) {
			trade(level, player, main);
			return true;
		}
		ItemStack off = player.getOffhandItem();
		if (isStandardTradeHead(off)) {
			trade(level, player, off);
			return true;
		}
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack candidate = player.getInventory().getItem(slot);
			if (isStandardTradeHead(candidate)) {
				trade(level, player, candidate);
				return true;
			}
		}
		return false;
	}

	static void trade(final ServerLevel level, final ServerPlayer player, final ItemStack held) {
		held.shrink(1);
		for (int index = 0; index < 3; index++) {
			ItemStack book = randomEnchantedBook(level, level.getRandom());
			if (!player.getInventory().add(book)) {
				level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(
					level, player.getX(), player.getY(), player.getZ(), book
				));
			}
		}
	}

	/** One registry enchantment at a random level between its own minimum and maximum. */
	public static ItemStack randomEnchantedBook(final ServerLevel level, final RandomSource random) {
		List<Holder<Enchantment>> pool = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
			.listElements().map(holder -> (Holder<Enchantment>) holder).toList();
		Holder<Enchantment> enchantment = pool.get(random.nextInt(pool.size()));
		int rank = Mth.nextInt(random, enchantment.value().getMinLevel(), enchantment.value().getMaxLevel());
		return EnchantmentHelper.createBook(new EnchantmentInstance(enchantment, rank));
	}
}
