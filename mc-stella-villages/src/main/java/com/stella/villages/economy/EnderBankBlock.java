package com.stella.villages.economy;

import java.util.List;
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
 * Bank's Ender Box: worldwide emerald currency vault accessible from any Bank's Ender Box
 * (or by shift-right-clicking any Village Shipping Chest).
 */
public final class EnderBankBlock extends Block {
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(
		Registries.BLOCK,
		VillageEconomy.id("banks_ender_box")
	);
	private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(
		Registries.ITEM,
		VillageEconomy.id("banks_ender_box")
	);

	public static final EnderBankBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		VillageEconomy.id("banks_ender_box"),
		new EnderBankBlock(
			BlockBehaviour.Properties.of()
				.setId(BLOCK_KEY)
				.mapColor(MapColor.COLOR_BLACK)
				.strength(5.0F, 600.0F)
				.sound(SoundType.STONE)
		)
	);

	public static final Item ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		VillageEconomy.id("banks_ender_box"),
		new BlockItem(BLOCK, new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix())
	);

	private EnderBankBlock(final Properties properties) {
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
			openBankMenu(serverPlayer, serverLevel);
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
			openBankMenu(serverPlayer, serverLevel);
		}
		return InteractionResult.SUCCESS;
	}

	public static void openBankMenu(final ServerPlayer player, final ServerLevel level) {
		player.openMenu(new SimpleMenuProvider(
			(id, inventory, opener) -> new EnderBankMenu(id, inventory, player, level),
			Component.literal("Bank's Ender Box")
		));
	}

	public static final class EnderBankMenu extends ChestMenu {
		private static final int SIZE = 27;
		private static final int SLOT_BALANCE = 4;
		private static final int SLOT_DEP_1 = 10;
		private static final int SLOT_DEP_16 = 11;
		private static final int SLOT_DEP_64 = 12;
		private static final int SLOT_DEP_ALL = 13;
		private static final int SLOT_WD_1 = 19;
		private static final int SLOT_WD_16 = 20;
		private static final int SLOT_WD_64 = 21;
		private static final int SLOT_WD_512 = 22;
		private static final int SLOT_WD_ALL = 23;

		private final ServerPlayer owner;
		private final ServerLevel level;

		private EnderBankMenu(final int id, final Inventory inventory, final ServerPlayer owner, final ServerLevel level) {
			super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(SIZE), 3);
			this.owner = owner;
			this.level = level;
			refresh();
		}

		private void refresh() {
			ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.black());
			filler.set(DataComponents.ITEM_NAME, Component.literal(" "));
			for (int i = 0; i < SIZE; i++) {
				this.getContainer().setItem(i, filler.copy());
			}

			EmeraldBankData bank = EmeraldBankData.get(this.level);
			long balance = bank.getBalance(this.owner.getUUID());
			int invEmeralds = EmeraldBankData.countInventoryEmeralds(this.owner);

			this.getContainer().setItem(SLOT_BALANCE, icon(
				Items.EMERALD_BLOCK,
				"Vault Balance: " + balance + " Emeralds",
				List.of(
					"Inventory Emeralds: " + invEmeralds,
					"Shared across every Bank's Ender Box."
				)
			));

			this.getContainer().setItem(SLOT_DEP_1, icon(Items.EMERALD, "Deposit 1 Emerald", List.of("Move 1 Emerald to vault")));
			this.getContainer().setItem(SLOT_DEP_16, icon(Items.EMERALD, "Deposit 16 Emeralds", List.of("Move 16 Emeralds to vault")));
			this.getContainer().setItem(SLOT_DEP_64, icon(Items.EMERALD, "Deposit 64 Emeralds", List.of("Move 64 Emeralds to vault")));
			this.getContainer().setItem(SLOT_DEP_ALL, icon(Items.ENDER_CHEST, "Deposit All Emeralds", List.of("Deposit all " + invEmeralds + " from inventory")));

			this.getContainer().setItem(SLOT_WD_1, icon(Items.EMERALD, "Withdraw 1 Emerald", List.of("Take 1 Emerald from vault")));
			this.getContainer().setItem(SLOT_WD_16, icon(Items.EMERALD, "Withdraw 16 Emeralds", List.of("Take 16 Emeralds from vault")));
			this.getContainer().setItem(SLOT_WD_64, icon(Items.EMERALD, "Withdraw 64 Emeralds", List.of("Take 64 Emeralds from vault")));
			this.getContainer().setItem(SLOT_WD_512, icon(Items.EMERALD_BLOCK, "Withdraw 512 Emeralds", List.of("Take 512 Emeralds (as blocks + emeralds)")));
			this.getContainer().setItem(SLOT_WD_ALL, icon(Items.GOLD_INGOT, "Withdraw All Emeralds", List.of("Withdraw up to 2304 Emeralds at once")));
		}

		private static ItemStack icon(final Item item, final String name, final List<String> loreLines) {
			ItemStack stack = new ItemStack(item);
			stack.set(DataComponents.ITEM_NAME, Component.literal(name));
			stack.set(DataComponents.LORE, new ItemLore(loreLines.stream().map(line -> (Component) Component.literal(line)).toList()));
			return stack;
		}

		@Override
		public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
			if (player instanceof ServerPlayer serverPlayer
				&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
				EmeraldBankData bank = EmeraldBankData.get(this.level);
				switch (slot) {
					case SLOT_DEP_1 -> doDeposit(serverPlayer, bank, 1);
					case SLOT_DEP_16 -> doDeposit(serverPlayer, bank, 16);
					case SLOT_DEP_64 -> doDeposit(serverPlayer, bank, 64);
					case SLOT_DEP_ALL -> doDeposit(serverPlayer, bank, Integer.MAX_VALUE);
					case SLOT_WD_1 -> doWithdraw(serverPlayer, bank, 1L);
					case SLOT_WD_16 -> doWithdraw(serverPlayer, bank, 16L);
					case SLOT_WD_64 -> doWithdraw(serverPlayer, bank, 64L);
					case SLOT_WD_512 -> doWithdraw(serverPlayer, bank, 512L);
					case SLOT_WD_ALL -> doWithdraw(serverPlayer, bank, 2304L);
					default -> {
					}
				}
			}
			refresh();
			this.sendAllDataToRemote();
		}

		private static void doDeposit(final ServerPlayer player, final EmeraldBankData bank, final int maxAmount) {
			int taken = EmeraldBankData.takeInventoryEmeralds(player, maxAmount);
			if (taken <= 0) {
				player.sendSystemMessage(Component.literal("[Bank] No emeralds in your inventory to deposit."));
				return;
			}
			long next = bank.deposit(player.getUUID(), taken);
			player.sendSystemMessage(Component.literal("[Bank] Deposited " + taken + " Emeralds. Balance: " + next + "."));
		}

		private static void doWithdraw(final ServerPlayer player, final EmeraldBankData bank, final long amount) {
			long taken = bank.withdraw(player.getUUID(), amount);
			if (taken <= 0L) {
				player.sendSystemMessage(Component.literal("[Bank] Your emerald vault is empty."));
				return;
			}
			EmeraldBankData.giveEmeralds(player, taken);
			long next = bank.getBalance(player.getUUID());
			player.sendSystemMessage(Component.literal("[Bank] Withdrew " + taken + " Emeralds. Balance: " + next + "."));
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
