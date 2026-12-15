package com.stella.villages.economy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Village Shipping Chest: a 54-slot persistent crate that auto-ships all crops at the end
 * of each Minecraft day and deposits emerald proceeds into the Bank's Ender Box.
 * Shift-right-click with an empty hand to open your Bank's Ender Box directly.
 */
public final class ShippingChestBlock extends Block {
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(
		Registries.BLOCK,
		VillageEconomy.id("village_shipping_chest")
	);
	private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(
		Registries.ITEM,
		VillageEconomy.id("village_shipping_chest")
	);

	public static final ShippingChestBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		VillageEconomy.id("village_shipping_chest"),
		new ShippingChestBlock(
			BlockBehaviour.Properties.of()
				.setId(BLOCK_KEY)
				.mapColor(MapColor.WOOD)
				.strength(2.5F)
				.sound(SoundType.WOOD)
		)
	);

	public static final Item ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		VillageEconomy.id("village_shipping_chest"),
		new BlockItem(BLOCK, new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix())
	);

	private ShippingChestBlock(final Properties properties) {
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
			if (serverPlayer.isShiftKeyDown()) {
				EnderBankBlock.openBankMenu(serverPlayer, serverLevel);
			} else {
				openShippingMenu(serverPlayer, serverLevel, pos);
			}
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
			if (serverPlayer.isShiftKeyDown()) {
				EnderBankBlock.openBankMenu(serverPlayer, serverLevel);
			} else {
				openShippingMenu(serverPlayer, serverLevel, pos);
			}
		}
		return InteractionResult.SUCCESS;
	}

	public static void openShippingMenu(final ServerPlayer player, final ServerLevel level, final BlockPos pos) {
		ShippingData.ChestEntry entry = ShippingData.get(level).getOrCreateChest(level, pos, player.getUUID());
		player.openMenu(new SimpleMenuProvider(
			(id, inventory, opener) -> ChestMenu.sixRows(id, inventory, entry.container()),
			Component.literal("Village Shipping Chest")
		));
	}
}
