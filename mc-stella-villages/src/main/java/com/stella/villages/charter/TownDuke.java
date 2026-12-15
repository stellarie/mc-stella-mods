package com.stella.villages.charter;

import com.mojang.brigadier.CommandDispatcher;
import com.stella.villages.McStellaVillages;
import com.stella.villages.charter.CharterRecruits.Role;
import com.stella.villages.charter.CharterRegistry.CharterRecord;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Town Duke shop (separate from quests) and /stella_villages duke command.
 * Sells Town Charter, Shipping Chest, Bank's Ender Box, Quest Board, Trade Board, Waystone,
 * and persistent unit recruitment contracts.
 */
public final class TownDuke {
	public static final String DUKE_TAG = "mc-stella-villages.town_duke";

	public static final int PRICE_TOWN_CHARTER = 500;
	public static final int PRICE_SHIPPING_CHEST = 150;
	public static final int PRICE_ENDER_BOX = 800;
	public static final int PRICE_QUEST_BOARD = 400;
	public static final int PRICE_TRADE_BOARD = 600;
	public static final int PRICE_WAYSTONE = 4500;

	private TownDuke() {
	}

	public static void register() {
		UseEntityCallback.EVENT.register(TownDuke::onUseEntity);
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
	}

	private static void registerCommands(final CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("stella_villages")
			.then(Commands.literal("duke")
				.executes(ctx -> {
					ServerPlayer player = ctx.getSource().getPlayerOrException();
					CharterRecord charter = CharterRegistry.get(player.level())
						.findContaining(player.level().dimension(), player.blockPosition())
						.or(() -> CharterRegistry.get(player.level()).findHighestForOwner(player.getUUID()))
						.orElse(null);
					openShop(player, charter);
					return 1;
				})
				.then(Commands.literal("spawn")
					.executes(ctx -> {
						ServerPlayer player = ctx.getSource().getPlayerOrException();
						Villager duke = spawnDuke(player.level(), player.blockPosition());
						if (duke != null) {
							player.sendSystemMessage(Component.literal("Town Duke summoned."));
							return 1;
						}
						return 0;
					})
				)
			)
		);
	}

	public static @Nullable Villager spawnDuke(final ServerLevel level, final BlockPos pos) {
		Villager duke = EntityTypes.VILLAGER.create(level, EntitySpawnReason.TRIGGERED);
		if (duke == null) {
			return null;
		}
		duke.snapTo(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5, 0.0F, 0.0F);
		duke.setPersistenceRequired();
		duke.setCustomName(Component.literal("Town Duke"));
		duke.setCustomNameVisible(true);
		duke.addTag(DUKE_TAG);
		duke.addTag(McStellaVillages.NO_SPAWN_ROLL_TAG);
		duke.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
		duke.setDropChance(EquipmentSlot.HEAD, 0.0F);
		if (!level.addFreshEntity(duke)) {
			return null;
		}
		return duke;
	}

	private static InteractionResult onUseEntity(
		final Player player,
		final Level level,
		final InteractionHand hand,
		final Entity entity,
		final @Nullable EntityHitResult hit
	) {
		if (hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.PASS;
		}
		if (!entity.entityTags().contains(DUKE_TAG)) {
			return InteractionResult.PASS;
		}
		CharterRecord charter = CharterRegistry.get(serverPlayer.level())
			.findContaining(serverPlayer.level().dimension(), entity.blockPosition())
			.or(() -> CharterRegistry.get(serverPlayer.level()).findHighestForOwner(serverPlayer.getUUID()))
			.orElse(null);
		openShop(serverPlayer, charter);
		return InteractionResult.SUCCESS;
	}

	public static void openShop(final ServerPlayer player, final @Nullable CharterRecord charter) {
		player.openMenu(new SimpleMenuProvider(
			(id, inv, opener) -> new DukeShopMenu(id, inv, player, charter),
			Component.literal("Town Duke Shop")
		));
	}

	public static int countEmeralds(final ServerPlayer player) {
		int total = 0;
		Inventory inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack stack = inv.getItem(i);
			if (stack.is(Items.EMERALD)) {
				total += stack.getCount();
			} else if (stack.is(Items.EMERALD_BLOCK)) {
				total += stack.getCount() * 9;
			}
		}
		return total;
	}

	public static boolean consumeEmeralds(final ServerPlayer player, final int amount) {
		if (countEmeralds(player) < amount) {
			return false;
		}
		int remaining = amount;
		Inventory inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
			ItemStack stack = inv.getItem(i);
			if (stack.is(Items.EMERALD)) {
				int take = Math.min(remaining, stack.getCount());
				stack.shrink(take);
				remaining -= take;
			}
		}
		for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
			ItemStack stack = inv.getItem(i);
			if (stack.is(Items.EMERALD_BLOCK)) {
				int blocksNeeded = (remaining + 8) / 9;
				int takeBlocks = Math.min(blocksNeeded, stack.getCount());
				stack.shrink(takeBlocks);
				int paid = takeBlocks * 9;
				if (paid > remaining) {
					int change = paid - remaining;
					giveOrDrop(player, new ItemStack(Items.EMERALD, change));
					remaining = 0;
				} else {
					remaining -= paid;
				}
			}
		}
		return true;
	}

	private static void giveOrDrop(final ServerPlayer player, final ItemStack stack) {
		if (!player.getInventory().add(stack)) {
			player.spawnAtLocation(player.level(), stack);
		}
	}

	private static Item resolveItem(final String path, final Item fallback) {
		return BuiltInRegistries.ITEM
			.getOptional(Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, path))
			.orElse(fallback);
	}

	private static final class DukeShopMenu extends ChestMenu {
		private static final int ROWS = 3;
		private static final int SIZE = ROWS * 9;
		private final @Nullable CharterRecord charter;
		private final int playerTier;

		private DukeShopMenu(
			final int id,
			final Inventory inventory,
			final ServerPlayer viewer,
			final @Nullable CharterRecord charter
		) {
			super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(SIZE), ROWS);
			this.charter = charter;
			this.playerTier = charter != null
				? charter.level()
				: CharterRegistry.get(viewer.level()).highestLevelForOwner(viewer.getUUID());
			populate();
		}

		private void populate() {
			ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.gray());
			filler.set(DataComponents.ITEM_NAME, Component.literal(" "));
			for (int i = 0; i < SIZE; i++) {
				this.getContainer().setItem(i, filler.copy());
			}

			// Row 0: Infrastructure items
			this.getContainer().setItem(1, shopIcon(TownCharterItem.ITEM, "Town Charter", PRICE_TOWN_CHARTER, 0, "Claims a village radius (48-112 blocks)."));
			this.getContainer().setItem(2, shopIcon(resolveItem("village_shipping_chest", Items.CHEST), "Shipping Chest", PRICE_SHIPPING_CHEST, 0, "Ships village goods for Emeralds."));
			this.getContainer().setItem(3, shopIcon(resolveItem("banks_ender_box", Items.ENDER_CHEST), "Bank's Ender Box", PRICE_ENDER_BOX, 0, "Cross-village Ender Bank access."));
			this.getContainer().setItem(5, shopIcon(resolveItem("quest_board", Items.WRITABLE_BOOK), "Quest Board", PRICE_QUEST_BOARD, 0, "Posts village missions and bounties."));
			this.getContainer().setItem(6, shopIcon(resolveItem("trade_board", Items.EMERALD), "Trade Board", PRICE_TRADE_BOARD, 0, "Village merchant trade board."));
			this.getContainer().setItem(7, shopIcon(WaystoneBlock.ITEM, "Waystone", PRICE_WAYSTONE, 0, "Fast-travel monument across the world."));

			// Row 1: Persistent Unit Recruitment Contracts (slots 10..15)
			Role[] roles = Role.values();
			for (int i = 0; i < roles.length; i++) {
				Role role = roles[i];
				ItemStack icon = new ItemStack(role.mainHand());
				boolean unlocked = this.playerTier >= role.minLevel();
				icon.set(DataComponents.ITEM_NAME, Component.literal("Recruit: " + role.displayName()));
				icon.set(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Cost: " + role.price() + " Emeralds"),
					Component.literal("Requires Charter Lv. " + role.minLevel() + (unlocked ? " (Unlocked)" : " (Locked)")),
					Component.literal("Persistent unit - never despawns.")
				)));
				this.getContainer().setItem(10 + i, icon);
			}
		}

		private ItemStack shopIcon(
			final Item item,
			final String title,
			final int price,
			final int minLevel,
			final String desc
		) {
			ItemStack stack = new ItemStack(item);
			stack.set(DataComponents.ITEM_NAME, Component.literal(title));
			stack.set(DataComponents.LORE, new ItemLore(List.of(
				Component.literal("Price: " + price + " Emeralds"),
				Component.literal(desc),
				Component.literal(minLevel > 0 ? "Requires Charter Lv. " + minLevel : "Click to purchase")
			)));
			return stack;
		}

		@Override
		public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
			if (player instanceof ServerPlayer serverPlayer
				&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
				switch (slot) {
					case 1 -> buyItem(serverPlayer, new ItemStack(TownCharterItem.ITEM), PRICE_TOWN_CHARTER, "Town Charter");
					case 2 -> buyItem(serverPlayer, new ItemStack(resolveItem("village_shipping_chest", Items.CHEST)), PRICE_SHIPPING_CHEST, "Shipping Chest");
					case 3 -> buyItem(serverPlayer, new ItemStack(resolveItem("banks_ender_box", Items.ENDER_CHEST)), PRICE_ENDER_BOX, "Bank's Ender Box");
					case 5 -> buyItem(serverPlayer, new ItemStack(resolveItem("quest_board", Items.WRITABLE_BOOK)), PRICE_QUEST_BOARD, "Quest Board");
					case 6 -> buyItem(serverPlayer, new ItemStack(resolveItem("trade_board", Items.EMERALD)), PRICE_TRADE_BOARD, "Trade Board");
					case 7 -> buyItem(serverPlayer, new ItemStack(WaystoneBlock.ITEM), PRICE_WAYSTONE, "Waystone");
					default -> {
						int roleIdx = slot - 10;
						Role[] roles = Role.values();
						if (roleIdx >= 0 && roleIdx < roles.length) {
							buyRecruit(serverPlayer, roles[roleIdx]);
						}
					}
				}
			}
			this.sendAllDataToRemote();
		}

		private void buyItem(final ServerPlayer player, final ItemStack item, final int price, final String name) {
			if (!consumeEmeralds(player, price)) {
				player.sendSystemMessage(Component.literal("Need " + price + " Emeralds to buy " + name + "."));
				return;
			}
			giveOrDrop(player, item);
			player.sendSystemMessage(Component.literal("Purchased " + name + " for " + price + " Emeralds."));
		}

		private void buyRecruit(final ServerPlayer player, final Role role) {
			CharterRecord targetCharter = this.charter != null
				? this.charter
				: CharterRegistry.get(player.level()).findHighestForOwner(player.getUUID()).orElse(null);
			if (targetCharter == null) {
				player.sendSystemMessage(Component.literal("Place a Town Charter first before recruiting units."));
				return;
			}
			if (targetCharter.level() < role.minLevel()) {
				player.sendSystemMessage(Component.literal(
					role.displayName() + " requires a Lv. " + role.minLevel() + " Town Charter."
				));
				return;
			}
			if (!consumeEmeralds(player, role.price())) {
				player.sendSystemMessage(Component.literal("Need " + role.price() + " Emeralds to recruit " + role.displayName() + "."));
				return;
			}
			Villager unit = CharterRecruits.spawnRecruit(player.level(), targetCharter, role, player.blockPosition());
			if (unit != null) {
				player.sendSystemMessage(Component.literal("Recruited " + role.displayName() + " for " + targetCharter.name() + "!"));
			}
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
