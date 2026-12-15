package com.stella.villages.charter;

import com.stella.villages.charter.CharterRegistry.CharterRecord;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * Clean 9x3 Town Charter management menu:
 * - Charter Info & Level-Up (Lv.1 -> Lv.5)
 * - Population / Recruits (opens Town Duke)
 * - Ender Bank, Quests, Trade, Shipping Chest status
 * - Waystones fast-travel shortcut
 * - Builder's Grace / Border Preview toggle
 */
public final class CharterMenu extends ChestMenu {
	private static final int ROWS = 3;
	public static final int SIZE = ROWS * 9;
	public static final int SLOT_CHARTER_UPGRADE = 4;
	public static final int SLOT_RECRUITS = 10;
	public static final int SLOT_BANK = 11;
	public static final int SLOT_QUESTS = 12;
	public static final int SLOT_TRADE = 13;
	public static final int SLOT_SHIPPING = 14;
	public static final int SLOT_WAYSTONES = 15;
	public static final int SLOT_BORDER_GRACE = 16;
	public static final int SLOT_DUKE = 22;

	private final UUID charterId;

	private CharterMenu(final int id, final Inventory inventory, final CharterRecord charter) {
		super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(SIZE), ROWS);
		this.charterId = charter.id();
		populate(charter);
	}

	public static void open(final ServerPlayer player, final CharterRecord charter) {
		player.openMenu(new SimpleMenuProvider(
			(id, inv, opener) -> new CharterMenu(id, inv, charter),
			Component.literal("Town Charter: " + charter.name())
		));
	}

	private void populate(final CharterRecord charter) {
		ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.gray());
		filler.set(DataComponents.ITEM_NAME, Component.literal(" "));
		for (int i = 0; i < SIZE; i++) {
			this.getContainer().setItem(i, filler.copy());
		}

		// Slot 4: Charter Info & Level-Up
		int nextCost = CharterRegistry.upgradeCostForNextLevel(charter.level());
		ItemStack info = new ItemStack(Items.GOLD_BLOCK);
		info.set(DataComponents.ITEM_NAME, Component.literal(charter.name() + " (Lv. " + charter.level() + ")"));
		if (nextCost > 0) {
			info.set(DataComponents.LORE, new ItemLore(List.of(
				Component.literal("Claimed Radius: " + charter.radius() + " blocks"),
				Component.literal("Next Level Radius: " + CharterRegistry.radiusForLevel(charter.level() + 1) + " blocks"),
				Component.literal("Upgrade Cost: " + nextCost + " Emeralds"),
				Component.literal("Click to invest Emeralds and Level Up")
			)));
		} else {
			info.set(DataComponents.LORE, new ItemLore(List.of(
				Component.literal("Claimed Radius: " + charter.radius() + " blocks (MAX)"),
				Component.literal("All Town Duke tiers unlocked!")
			)));
		}
		this.getContainer().setItem(SLOT_CHARTER_UPGRADE, info);

		// Slot 10: Population & Recruits
		ItemStack recruits = new ItemStack(Items.PLAYER_HEAD);
		recruits.set(DataComponents.ITEM_NAME, Component.literal("Population & Recruits"));
		recruits.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Persistent Units: " + charter.recruitIds().size()),
			Component.literal("Charter units never despawn."),
			Component.literal("Click to open Town Duke recruitment")
		)));
		this.getContainer().setItem(SLOT_RECRUITS, recruits);

		// Slot 11: Ender Bank
		ItemStack bank = new ItemStack(Items.ENDER_CHEST);
		bank.set(DataComponents.ITEM_NAME, Component.literal("Bank's Ender Box"));
		bank.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Purchase at the Town Duke (800E)."),
			Component.literal("Place in town for cross-village banking.")
		)));
		this.getContainer().setItem(SLOT_BANK, bank);

		// Slot 12: Quest Board
		ItemStack quests = new ItemStack(Items.WRITABLE_BOOK);
		quests.set(DataComponents.ITEM_NAME, Component.literal("Quest Board"));
		quests.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Purchase at the Town Duke (400E)."),
			Component.literal("Place in town for village missions.")
		)));
		this.getContainer().setItem(SLOT_QUESTS, quests);

		// Slot 13: Trade Board
		ItemStack trade = new ItemStack(Items.EMERALD);
		trade.set(DataComponents.ITEM_NAME, Component.literal("Trade Board"));
		trade.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Purchase at the Town Duke (600E)."),
			Component.literal("Place in town for merchant trades.")
		)));
		this.getContainer().setItem(SLOT_TRADE, trade);

		// Slot 14: Shipping Chest
		ItemStack shipping = new ItemStack(Items.CHEST);
		shipping.set(DataComponents.ITEM_NAME, Component.literal("Shipping Chest"));
		shipping.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Purchase at the Town Duke (150E)."),
			Component.literal("Workers deposit goods into nearby chests.")
		)));
		this.getContainer().setItem(SLOT_SHIPPING, shipping);

		// Slot 15: Waystones
		ItemStack waystones = new ItemStack(Items.LODESTONE);
		waystones.set(DataComponents.ITEM_NAME, Component.literal("Waystones"));
		waystones.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Fast-travel network across the world."),
			Component.literal("Click to open Waystone Teleport Menu")
		)));
		this.getContainer().setItem(SLOT_WAYSTONES, waystones);

		// Slot 16: Builder's Grace / Border Preview
		ItemStack grace = new ItemStack(charter.borderPreview() ? Items.GLOWSTONE_DUST : Items.REDSTONE);
		grace.set(DataComponents.ITEM_NAME, Component.literal("Builder's Grace & Border Preview"));
		grace.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Builder's Grace: Haste I + No Fall Damage"),
			Component.literal("Town Rest Buff: " + (charter.level() >= 2 ? "Active (+10% ATK/MATK)" : "Unlocks at Lv. 2")),
			Component.literal("Border Preview: " + (charter.borderPreview() ? "ON" : "OFF")),
			Component.literal("Click to toggle Border Preview")
		)));
		this.getContainer().setItem(SLOT_BORDER_GRACE, grace);

		// Slot 22: Town Duke Shop
		ItemStack duke = new ItemStack(Items.GOLDEN_HELMET);
		duke.set(DataComponents.ITEM_NAME, Component.literal("Town Duke Shop"));
		duke.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Buy Charters, Waystones, Facilities, and Recruits."),
			Component.literal("Click to open Town Duke")
		)));
		this.getContainer().setItem(SLOT_DUKE, duke);
	}

	@Override
	public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
		if (player instanceof ServerPlayer serverPlayer
			&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
			ServerLevel level = serverPlayer.level();
			CharterRegistry registry = CharterRegistry.get(level);
			CharterRecord charter = registry.findById(this.charterId).orElse(null);
			if (charter != null) {
				if (slot == SLOT_CHARTER_UPGRADE) {
					int cost = CharterRegistry.upgradeCostForNextLevel(charter.level());
					if (cost > 0) {
						if (TownDuke.consumeEmeralds(serverPlayer, cost)) {
							registry.upgradeCharter(charter.id());
							serverPlayer.sendSystemMessage(Component.literal(
								"Town Charter upgraded to Lv. " + charter.level() + "! Radius is now " + charter.radius() + " blocks."
							));
						} else {
							serverPlayer.sendSystemMessage(Component.literal(
								"Need " + cost + " Emeralds to upgrade this Town Charter."
							));
						}
					}
					populate(charter);
				} else if (slot == SLOT_BORDER_GRACE) {
					boolean on = registry.toggleBorderPreview(charter.id());
					serverPlayer.sendSystemMessage(Component.literal("Border Preview: " + (on ? "ON" : "OFF")));
					populate(charter);
				} else if (slot == SLOT_WAYSTONES) {
					WaystoneBlock.openMenu(serverPlayer, level);
					return;
				} else if (slot == SLOT_RECRUITS || slot == SLOT_DUKE) {
					TownDuke.openShop(serverPlayer, charter);
					return;
				}
			}
		}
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
