package com.stella.villages.charter;

import com.stella.villages.McStellaVillages;
import com.stella.villages.charter.CharterRegistry.CharterRecord;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Placeable gilded monument block that claims a player village radius (48 -> 112 blocks)
 * and opens the Town Charter management menu on right-click.
 */
public final class TownCharterBlock extends Block {
	public static final Identifier ID = Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "town_charter");
	public static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);
	public static final TownCharterBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		ID,
		new TownCharterBlock(
			BlockBehaviour.Properties.of()
				.setId(BLOCK_KEY)
				.mapColor(MapColor.GOLD)
				.strength(4.0F, 1200.0F)
				.sound(SoundType.METAL)
				.lightLevel(state -> 10)
		)
	);

	private TownCharterBlock(final Properties properties) {
		super(properties);
	}

	public static void register() {
		McStellaVillages.LOGGER.debug("Registered Town Charter block {}", ID);
	}

	@Override
	public void setPlacedBy(
		final Level level,
		final BlockPos pos,
		final BlockState state,
		final @Nullable LivingEntity placer,
		final ItemStack stack
	) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (level instanceof ServerLevel serverLevel && placer instanceof ServerPlayer player) {
			CharterRegistry registry = CharterRegistry.get(serverLevel);
			String name = player.getName().getString() + "'s Settlement";
			CharterRecord record = registry.createCharter(
				serverLevel.dimension(),
				pos,
				player.getUUID(),
				name,
				serverLevel.getGameTime()
			);
			player.sendSystemMessage(Component.literal(
				"Town Charter established! Claimed radius: " + record.radius() + " blocks (Lv. " + record.level() + ")."
			));
		}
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
			CharterRegistry registry = CharterRegistry.get(serverLevel);
			CharterRecord record = registry.findAt(serverLevel.dimension(), pos)
				.orElseGet(() -> registry.createCharter(
					serverLevel.dimension(),
					pos,
					serverPlayer.getUUID(),
					serverPlayer.getName().getString() + "'s Settlement",
					serverLevel.getGameTime()
				));
			CharterMenu.open(serverPlayer, record);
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
		return useWithoutItem(state, level, pos, player, hit);
	}

	@Override
	public BlockState playerWillDestroy(
		final Level level,
		final BlockPos pos,
		final BlockState state,
		final Player player
	) {
		if (level instanceof ServerLevel serverLevel) {
			Optional<CharterRecord> removed = CharterRegistry.get(serverLevel).removeCharterAt(serverLevel.dimension(), pos);
			if (removed.isPresent() && player instanceof ServerPlayer serverPlayer) {
				serverPlayer.sendSystemMessage(Component.literal(
					"Town Charter removed: " + removed.get().name() + "."
				));
			}
		}
		return super.playerWillDestroy(level, pos, state, player);
	}
}
