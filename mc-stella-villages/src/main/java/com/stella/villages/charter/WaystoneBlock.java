package com.stella.villages.charter;

import com.stella.villages.McStellaVillages;
import com.stella.villages.charter.WaystoneRegistry.WaystoneRecord;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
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
import org.jspecify.annotations.Nullable;

/**
 * Placeable Waystone block sold by the Town Duke (4,500E).
 * Placing registers the Waystone in world SavedData; right-clicking opens a 9x3 fast-travel menu.
 */
public final class WaystoneBlock extends Block {
	public static final Identifier ID = Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "waystone");
	public static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);
	public static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, ID);

	public static final WaystoneBlock BLOCK = Registry.register(
		BuiltInRegistries.BLOCK,
		ID,
		new WaystoneBlock(
			BlockBehaviour.Properties.of()
				.setId(BLOCK_KEY)
				.mapColor(MapColor.STONE)
				.strength(5.0F, 1200.0F)
				.sound(SoundType.STONE)
				.lightLevel(state -> 12)
		)
	);

	public static final Item ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		ID,
		new BlockItem(
			BLOCK,
			new Item.Properties()
				.setId(ITEM_KEY)
				.useBlockDescriptionPrefix()
				.stacksTo(16)
				.component(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Place to register a fast-travel Waystone."),
					Component.literal("Right-click to teleport to any placed Waystone.")
				)))
		)
	);

	private WaystoneBlock(final Properties properties) {
		super(properties);
	}

	public static void register() {
		McStellaVillages.LOGGER.debug("Registered Waystone block and item {}", ID);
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
			String name = "Waystone (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
			WaystoneRegistry.get(serverLevel).registerWaystone(serverLevel.dimension(), pos, player.getUUID(), name);
			player.sendSystemMessage(Component.literal("Waystone attuned: " + name + "."));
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
			WaystoneRegistry.get(serverLevel).removeAt(serverLevel.dimension(), pos);
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	public static void openMenu(final ServerPlayer player, final ServerLevel level) {
		List<WaystoneRecord> waystones = WaystoneRegistry.get(level).all();
		player.openMenu(new SimpleMenuProvider(
			(id, inv, opener) -> new WaystoneMenu(id, inv, waystones),
			Component.literal("Waystones")
		));
	}

	private static final class WaystoneMenu extends ChestMenu {
		private static final int ROWS = 3;
		private static final int SIZE = ROWS * 9;
		private final List<WaystoneRecord> waystones;

		private WaystoneMenu(final int id, final Inventory inventory, final List<WaystoneRecord> waystones) {
			super(MenuType.GENERIC_9x3, id, inventory, buildContainer(waystones), ROWS);
			this.waystones = List.copyOf(waystones);
		}

		private static SimpleContainer buildContainer(final List<WaystoneRecord> waystones) {
			SimpleContainer container = new SimpleContainer(SIZE);
			ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.gray());
			filler.set(DataComponents.ITEM_NAME, Component.literal(" "));
			for (int i = 0; i < SIZE; i++) {
				container.setItem(i, filler.copy());
			}
			int count = Math.min(waystones.size(), SIZE);
			for (int i = 0; i < count; i++) {
				WaystoneRecord w = waystones.get(i);
				ItemStack icon = new ItemStack(Items.LODESTONE);
				icon.set(DataComponents.ITEM_NAME, Component.literal(w.name()));
				icon.set(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Dimension: " + w.dimension().identifier().getPath()),
					Component.literal("Position: " + w.pos().getX() + ", " + w.pos().getY() + ", " + w.pos().getZ()),
					Component.literal("Click to teleport")
				)));
				container.setItem(i, icon);
			}
			return container;
		}

		@Override
		public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
			if (player instanceof ServerPlayer serverPlayer
				&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)
				&& slot >= 0 && slot < this.waystones.size()) {
				WaystoneRecord target = this.waystones.get(slot);
				ServerLevel targetLevel = serverPlayer.level().getServer().getLevel(target.dimension());
				if (targetLevel != null) {
					serverPlayer.closeContainer();
					serverPlayer.teleportTo(
						targetLevel,
						target.pos().getX() + 0.5,
						target.pos().getY() + 1.0,
						target.pos().getZ() + 0.5,
						Set.of(),
						serverPlayer.getYRot(),
						serverPlayer.getXRot(),
						false
					);
					serverPlayer.sendSystemMessage(Component.literal("Teleported to " + target.name() + "."));
					return;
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
}
