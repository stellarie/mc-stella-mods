package com.stella.villages.economy;

import java.util.ArrayList;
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
 * Village Quest Board block: opens a 3-row menu of Bounty Hunts, Cull Contracts,
 * and Supply Orders that pay Emeralds directly into the player's Bank's Ender Box.
 */
public final class QuestBoardBlock extends Block {
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(
		Registries.BLOCK,
		VillageEconomy.id("quest_board")
	);
	private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(
		Registries.ITEM,
		VillageEconomy.id("quest_board")
	);

	public static final QuestBoardBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		VillageEconomy.id("quest_board"),
		new QuestBoardBlock(
			BlockBehaviour.Properties.of()
				.setId(BLOCK_KEY)
				.mapColor(MapColor.WOOD)
				.strength(2.5F)
				.sound(SoundType.WOOD)
		)
	);

	public static final Item ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		VillageEconomy.id("quest_board"),
		new BlockItem(BLOCK, new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix())
	);

	private QuestBoardBlock(final Properties properties) {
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
			(id, inventory, opener) -> new QuestBoardMenu(id, inventory, player, level),
			Component.literal("Village Quest Board")
		));
	}

	public static final class QuestBoardMenu extends ChestMenu {
		private static final int SIZE = 27;
		private static final int OFFER_START = 1;
		private static final int ACTIVE_START = 19;
		private static final int SLOT_REFRESH = 25;

		private final ServerPlayer owner;
		private final ServerLevel level;

		private QuestBoardMenu(final int id, final Inventory inventory, final ServerPlayer owner, final ServerLevel level) {
			super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(SIZE), 3);
			this.owner = owner;
			this.level = level;
			refresh();
		}

		private void refresh() {
			ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.brown());
			filler.set(DataComponents.ITEM_NAME, Component.literal(" "));
			for (int i = 0; i < SIZE; i++) {
				this.getContainer().setItem(i, filler.copy());
			}

			VillageQuestBoard board = VillageQuestBoard.get(this.level);
			List<VillageQuestBoard.QuestTemplate> offers = board.currentOffers();
			for (int i = 0; i < offers.size() && i < VillageQuestBoard.BOARD_SLOTS; i++) {
				VillageQuestBoard.QuestTemplate t = offers.get(i);
				List<String> lore = new ArrayList<>();
				lore.add("Type: " + t.type().name().replace('_', ' '));
				lore.add(t.description());
				lore.add("Reward: " + t.rewardEmeralds() + " Emeralds");
				lore.add("Click to accept quest.");

				ItemStack icon = new ItemStack(t.icon());
				icon.set(DataComponents.ITEM_NAME, Component.literal(t.title()));
				icon.set(DataComponents.LORE, new ItemLore(lore.stream().map(line -> (Component) Component.literal(line)).toList()));
				this.getContainer().setItem(OFFER_START + i, icon);
			}

			List<VillageQuestBoard.ActiveQuest> active = board.activeQuests(this.owner.getUUID());
			for (int i = 0; i < active.size() && i < VillageQuestBoard.MAX_ACTIVE_QUESTS; i++) {
				VillageQuestBoard.ActiveQuest q = active.get(i);
				VillageQuestBoard.QuestTemplate t = VillageQuestBoard.templateById(q.templateId());
				if (t == null) {
					continue;
				}
				List<String> lore = new ArrayList<>();
				lore.add("Progress: " + q.progress() + "/" + t.targetCount());
				lore.add("Reward: " + t.rewardEmeralds() + " Emeralds");
				if (t.type() == VillageQuestBoard.QuestType.SUPPLY_ORDER) {
					lore.add("Click to deliver " + t.targetCount() + " " + t.targetName() + ".");
				}
				lore.add("Shift-click to abandon.");

				ItemStack icon = new ItemStack(Items.WRITTEN_BOOK);
				icon.set(DataComponents.ITEM_NAME, Component.literal("[Active] " + t.title()));
				icon.set(DataComponents.LORE, new ItemLore(lore.stream().map(line -> (Component) Component.literal(line)).toList()));
				this.getContainer().setItem(ACTIVE_START + i, icon);
			}

			ItemStack reroll = new ItemStack(Items.CLOCK);
			reroll.set(DataComponents.ITEM_NAME, Component.literal("Refresh Quest Board"));
			reroll.set(DataComponents.LORE, new ItemLore(List.of(
				Component.literal("Post 6 fresh random quests.")
			)));
			this.getContainer().setItem(SLOT_REFRESH, reroll);
		}

		@Override
		public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
			if (player instanceof ServerPlayer serverPlayer
				&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
				VillageQuestBoard board = VillageQuestBoard.get(this.level);
				if (slot >= OFFER_START && slot < OFFER_START + VillageQuestBoard.BOARD_SLOTS) {
					int idx = slot - OFFER_START;
					List<VillageQuestBoard.QuestTemplate> offers = board.currentOffers();
					if (idx >= 0 && idx < offers.size()) {
						board.acceptQuest(serverPlayer, this.level, offers.get(idx));
					}
				} else if (slot >= ACTIVE_START && slot < ACTIVE_START + VillageQuestBoard.MAX_ACTIVE_QUESTS) {
					int idx = slot - ACTIVE_START;
					List<VillageQuestBoard.ActiveQuest> active = board.activeQuests(serverPlayer.getUUID());
					if (idx >= 0 && idx < active.size()) {
						if (input == ContainerInput.QUICK_MOVE) {
							board.abandonQuest(serverPlayer, idx);
						} else {
							VillageQuestBoard.ActiveQuest q = active.get(idx);
							VillageQuestBoard.QuestTemplate t = VillageQuestBoard.templateById(q.templateId());
							if (t != null && t.type() == VillageQuestBoard.QuestType.SUPPLY_ORDER) {
								board.tryTurnInSupply(serverPlayer, this.level, q, t);
							}
						}
					}
				} else if (slot == SLOT_REFRESH) {
					board.rerollBoard(this.level.getGameTime() ^ System.nanoTime());
					serverPlayer.sendSystemMessage(Component.literal("[Quest] Fresh quests posted on the board!"));
				}
			}
			refresh();
			this.sendAllDataToRemote();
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
