package com.stella.tower.runesmith;

import com.stella.tower.StellaTower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The Runesmith's Table: opens a 3x3 crafting grid with live grade prediction and recipe book
 * for forging Runecraft gear, upgrading Diamond/Netherite gear, and crafting Tri-Realm Mythics.
 */
public final class RunesmithTableBlock extends Block {
	public static final Identifier ID = StellaTower.id("runesmith_table");
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);
	private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, ID);

	public static final RunesmithTableBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		ID,
		new RunesmithTableBlock(BlockBehaviour.Properties.of()
			.setId(BLOCK_KEY)
			.mapColor(MapColor.DEEPSLATE)
			.strength(3.5F, 12.0F)
			.sound(SoundType.DEEPSLATE))
	);

	public static final Item ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		ID,
		new BlockItem(BLOCK, new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix().rarity(Rarity.RARE))
	);

	private RunesmithTableBlock(final Properties properties) {
		super(properties);
	}

	public static void register() {
		RunesmithMenu.register();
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
		if (player instanceof ServerPlayer serverPlayer) {
			serverPlayer.openMenu(new SimpleMenuProvider(
				(id, inventory, opener) -> new RunesmithMenu(id, inventory, ContainerLevelAccess.create(level, pos)),
				Component.translatable("block.mod-stella-tower.runesmith_table")
			));
		}
		return InteractionResult.SUCCESS;
	}
}
