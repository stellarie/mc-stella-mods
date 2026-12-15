package com.stella.villages.economy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Village Trade Board block: opens a worldwide crop market menu where players inspect
 * live village prices and sell crops directly to the highest-paying village.
 */
public final class TradeBoardBlock extends Block {
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(
		Registries.BLOCK,
		VillageEconomy.id("trade_board")
	);
	private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(
		Registries.ITEM,
		VillageEconomy.id("trade_board")
	);

	public static final TradeBoardBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		VillageEconomy.id("trade_board"),
		new TradeBoardBlock(
			BlockBehaviour.Properties.of()
				.setId(BLOCK_KEY)
				.mapColor(MapColor.WOOD)
				.strength(2.5F)
				.sound(SoundType.WOOD)
		)
	);

	public static final Item ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		VillageEconomy.id("trade_board"),
		new BlockItem(BLOCK, new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix())
	);

	private TradeBoardBlock(final Properties properties) {
		super(properties);
	}

	public static void register() {
	}

	@Override
	protected InteractionResult useWithoutItem(
		final BlockState state,
		final Level level,
		final BlockPos pos,
		final Player player,
		final BlockHitResult hit
	) {
		if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
			openMenu(serverPlayer, serverLevel);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useItemOn(
		final ItemStack stack,
		final BlockState state,
		final Level level,
		final BlockPos pos,
		final Player player,
		final InteractionHand hand,
		final BlockHitResult hit
	) {
		if (hand != InteractionHand.MAIN_HAND) {
			return InteractionResult.PASS;
		}
		if (player.isShiftKeyDown() && stack.getItem() instanceof BlockItem) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
			openMenu(serverPlayer, serverLevel);
		}
		return InteractionResult.SUCCESS;
	}

	public static void openMenu(final ServerPlayer player, final ServerLevel level) {
		player.openMenu(new SimpleMenuProvider(
			(id, inventory, opener) -> new TradeBoardMenu(id, inventory, player, level),
			Component.literal("Village Trade Board")
		));
	}

	public static final class TradeBoardMenu extends ChestMenu {
		private static final int SIZE = 27;
		private static final int SLOT_SELL_ALL = 22;

		private final ServerPlayer owner;
		private final ServerLevel level;

		private TradeBoardMenu(final int id, final Inventory inventory, final ServerPlayer owner, final ServerLevel level) {
			super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(SIZE), 3);
			this.owner = owner;
			this.level = level;
			refresh();
		}

		private void refresh() {
			ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.gray());
			filler.set(DataComponents.ITEM_NAME, Component.literal(" "));
			for (int i = 0; i < SIZE; i++) {
				this.getContainer().setItem(i, filler.copy());
			}

			VillageTradeMarket market = VillageTradeMarket.get(this.level);
			List<VillageTradeMarket.CropEntry> crops = VillageTradeMarket.TRACKED_CROPS;
			for (int i = 0; i < crops.size() && i < 18; i++) {
				VillageTradeMarket.CropEntry crop = crops.get(i);
				VillageTradeMarket.BestQuote quote = market.bestQuote(crop.item());
				List<String> lore = new ArrayList<>();
				lore.add(String.format(Locale.ROOT, "Base: %.1f E | Best: %.2f E (%s)", crop.basePrice(), quote.effectivePrice(), quote.villageName()));
				lore.addAll(market.topVillageLines(crop.item(), 3));
				lore.add("Click to sell all " + crop.displayName() + " in inventory.");

				ItemStack icon = new ItemStack(crop.item());
				icon.set(DataComponents.ITEM_NAME, Component.literal(crop.displayName() + " Market"));
				icon.set(DataComponents.LORE, new ItemLore(lore.stream().map(line -> (Component) Component.literal(line)).toList()));
				this.getContainer().setItem(i, icon);
			}

			ItemStack sellAll = new ItemStack(Items.EMERALD);
			sellAll.set(DataComponents.ITEM_NAME, Component.literal("Sell All Crops"));
			sellAll.set(DataComponents.LORE, new ItemLore(List.of(
				Component.literal("Sells all tracked crops in your inventory"),
				Component.literal("to each crop's highest-paying village."),
				Component.literal("Proceeds go to your Bank's Ender Box.")
			)));
			this.getContainer().setItem(SLOT_SELL_ALL, sellAll);
		}

		@Override
		public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
			if (player instanceof ServerPlayer serverPlayer
				&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
				if (slot >= 0 && slot < VillageTradeMarket.TRACKED_CROPS.size()) {
					sellCrop(serverPlayer, VillageTradeMarket.TRACKED_CROPS.get(slot));
				} else if (slot == SLOT_SELL_ALL) {
					sellAllCrops(serverPlayer);
				}
			}
			refresh();
			this.sendAllDataToRemote();
		}

		private void sellCrop(final ServerPlayer player, final VillageTradeMarket.CropEntry crop) {
			VillageTradeMarket market = VillageTradeMarket.get(this.level);
			VillageTradeMarket.BestQuote quote = market.bestQuote(crop.item());
			int soldCount = 0;
			double totalValue = 0.0;
			for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
				ItemStack stack = player.getInventory().getItem(i);
				if (!stack.isEmpty() && stack.is(crop.item())) {
					int count = stack.getCount();
					int tier = VillageEconomy.cropQualityTier(stack);
					double mult = VillageEconomy.qualityMultiplier(tier);
					totalValue += count * quote.effectivePrice() * mult;
					soldCount += count;
					player.getInventory().setItem(i, ItemStack.EMPTY);
				}
			}
			if (soldCount <= 0) {
				player.sendSystemMessage(Component.literal("[Trade] You have no " + crop.displayName() + " to sell."));
				return;
			}
			player.getInventory().setChanged();
			long emeralds = Math.max(1L, Math.round(totalValue));
			long balance = EmeraldBankData.get(this.level).deposit(player.getUUID(), emeralds);
			market.recordShipment(crop.item(), soldCount);
			player.sendSystemMessage(Component.literal(
				"[Trade] Sold " + soldCount + " " + crop.displayName() + " to " + quote.villageName()
					+ " for " + emeralds + " Emeralds! Bank balance: " + balance + "."
			));
		}

		private void sellAllCrops(final ServerPlayer player) {
			VillageTradeMarket market = VillageTradeMarket.get(this.level);
			int totalItems = 0;
			double totalValue = 0.0;
			for (VillageTradeMarket.CropEntry crop : VillageTradeMarket.TRACKED_CROPS) {
				VillageTradeMarket.BestQuote quote = market.bestQuote(crop.item());
				int cropCount = 0;
				for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
					ItemStack stack = player.getInventory().getItem(i);
					if (!stack.isEmpty() && stack.is(crop.item())) {
						int count = stack.getCount();
						int tier = VillageEconomy.cropQualityTier(stack);
						totalValue += count * quote.effectivePrice() * VillageEconomy.qualityMultiplier(tier);
						cropCount += count;
						player.getInventory().setItem(i, ItemStack.EMPTY);
					}
				}
				if (cropCount > 0) {
					totalItems += cropCount;
					market.recordShipment(crop.item(), cropCount);
				}
			}
			if (totalItems <= 0) {
				player.sendSystemMessage(Component.literal("[Trade] No tracked crops in your inventory to sell."));
				return;
			}
			player.getInventory().setChanged();
			long emeralds = Math.max(1L, Math.round(totalValue));
			long balance = EmeraldBankData.get(this.level).deposit(player.getUUID(), emeralds);
			player.sendSystemMessage(Component.literal(
				"[Trade] Sold " + totalItems + " crops across the village network for "
					+ emeralds + " Emeralds! Bank balance: " + balance + "."
			));
		}

		@Override
		public ItemStack quickMoveStack(final Player player, final int slot) {
			return ItemStack.EMPTY;
		}

		@Override
		public boolean stillValid(final Player player) {
			return true;
		}
	}
}
