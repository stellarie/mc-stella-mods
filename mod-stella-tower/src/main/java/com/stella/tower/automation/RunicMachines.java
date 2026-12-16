package com.stella.tower.automation;

import com.stella.tower.StellaTower;
import com.stella.tower.runesmith.RunesmithItems;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Registers the 4 Runic Automation machines:
 * - Runic Quarry (3x3 downward miner with Rune Dust & Catalyst drops)
 * - Runic Harvester (9x9 mature crop harvester & replanter)
 * - Void Item Relay (12-block item vacuum into adjacent Container)
 * - Runic Essence Collector (7x7 non-boss mob grinder + drop vacuum + XP bottling)
 */
public final class RunicMachines {
	private static final Item[] CATALYSTS = {
		RunesmithItems.AETHERIAL_CATALYST,
		RunesmithItems.DEEPSTONE_CATALYST,
		RunesmithItems.STARFORGE_CATALYST
	};

	public static final MachineBlock RUNIC_QUARRY_BLOCK = registerBlock("runic_quarry", MapColor.DEEPSLATE,
		QuarryBlockEntity::new);
	public static final Item RUNIC_QUARRY_ITEM = registerBlockItem("runic_quarry", RUNIC_QUARRY_BLOCK);
	public static final BlockEntityType<QuarryBlockEntity> RUNIC_QUARRY_ENTITY = registerEntity(
		"runic_quarry", QuarryBlockEntity::new, RUNIC_QUARRY_BLOCK);

	public static final MachineBlock RUNIC_HARVESTER_BLOCK = registerBlock("runic_harvester", MapColor.EMERALD,
		HarvesterBlockEntity::new);
	public static final Item RUNIC_HARVESTER_ITEM = registerBlockItem("runic_harvester", RUNIC_HARVESTER_BLOCK);
	public static final BlockEntityType<HarvesterBlockEntity> RUNIC_HARVESTER_ENTITY = registerEntity(
		"runic_harvester", HarvesterBlockEntity::new, RUNIC_HARVESTER_BLOCK);

	public static final MachineBlock VOID_ITEM_RELAY_BLOCK = registerBlock("void_item_relay", MapColor.COLOR_PURPLE,
		VoidRelayBlockEntity::new);
	public static final Item VOID_ITEM_RELAY_ITEM = registerBlockItem("void_item_relay", VOID_ITEM_RELAY_BLOCK);
	public static final BlockEntityType<VoidRelayBlockEntity> VOID_ITEM_RELAY_ENTITY = registerEntity(
		"void_item_relay", VoidRelayBlockEntity::new, VOID_ITEM_RELAY_BLOCK);

	public static final MachineBlock RUNIC_ESSENCE_COLLECTOR_BLOCK = registerBlock("runic_essence_collector", MapColor.CRIMSON_NYLIUM,
		EssenceCollectorBlockEntity::new);
	public static final Item RUNIC_ESSENCE_COLLECTOR_ITEM = registerBlockItem("runic_essence_collector", RUNIC_ESSENCE_COLLECTOR_BLOCK);
	public static final BlockEntityType<EssenceCollectorBlockEntity> RUNIC_ESSENCE_COLLECTOR_ENTITY = registerEntity(
		"runic_essence_collector", EssenceCollectorBlockEntity::new, RUNIC_ESSENCE_COLLECTOR_BLOCK);

	public static final MachineBlock RUNIC_COMPRESSOR = registerBlock("runic_compressor", MapColor.DIAMOND,
		RunicCompressorBlockEntity::new);
	public static final Item RUNIC_COMPRESSOR_ITEM = registerBlockItem("runic_compressor", RUNIC_COMPRESSOR);
	public static final BlockEntityType<RunicCompressorBlockEntity> RUNIC_COMPRESSOR_BE = registerEntity(
		"runic_compressor", RunicCompressorBlockEntity::new, RUNIC_COMPRESSOR);

	private RunicMachines() {
	}

	public static void register() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(output -> {
			output.accept(RUNIC_QUARRY_ITEM);
			output.accept(RUNIC_HARVESTER_ITEM);
			output.accept(VOID_ITEM_RELAY_ITEM);
			output.accept(RUNIC_ESSENCE_COLLECTOR_ITEM);
			output.accept(RUNIC_COMPRESSOR_ITEM);
		});
	}

	private static MachineBlock registerBlock(
		final String path,
		final MapColor color,
		final BiFunction<BlockPos, BlockState, ? extends AbstractMachineBlockEntity> factory
	) {
		Identifier id = StellaTower.id(path);
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
		return Registry.register(
			BuiltInRegistries.BLOCK,
			id,
			new MachineBlock(
				BlockBehaviour.Properties.of()
					.setId(key)
					.mapColor(color)
					.strength(3.5F, 12.0F)
					.sound(SoundType.DEEPSLATE),
				factory
			)
		);
	}

	private static Item registerBlockItem(final String path, final Block block) {
		Identifier id = StellaTower.id(path);
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
		return Registry.register(
			BuiltInRegistries.ITEM,
			id,
			new BlockItem(block, new Item.Properties().setId(key).useBlockDescriptionPrefix().rarity(Rarity.RARE))
		);
	}

	private static <T extends AbstractMachineBlockEntity> BlockEntityType<T> registerEntity(
		final String path,
		final BlockEntityType.BlockEntitySupplier<T> supplier,
		final Block block
	) {
		return Registry.register(
			BuiltInRegistries.BLOCK_ENTITY_TYPE,
			StellaTower.id(path),
			new BlockEntityType<>(supplier, Set.of(block))
		);
	}

	static void insertOrDrop(final ServerLevel level, final BlockPos machinePos, final ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		ItemStack remaining = stack.copy();
		for (Direction dir : Direction.values()) {
			BlockEntity neighbor = level.getBlockEntity(machinePos.relative(dir));
			if (neighbor instanceof Container container) {
				remaining = insertIntoContainer(container, remaining);
				if (remaining.isEmpty()) {
					return;
				}
			}
		}
		if (!remaining.isEmpty()) {
			Block.popResource(level, machinePos.above(), remaining);
		}
	}

	static ItemStack insertIntoContainer(final Container container, final ItemStack stack) {
		ItemStack remaining = stack.copy();
		int size = container.getContainerSize();
		for (int i = 0; i < size && !remaining.isEmpty(); i++) {
			ItemStack slot = container.getItem(i);
			if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, remaining)) {
				int max = Math.min(slot.getMaxStackSize(), container.getMaxStackSize());
				int space = max - slot.getCount();
				if (space > 0) {
					int move = Math.min(space, remaining.getCount());
					slot.grow(move);
					remaining.shrink(move);
					container.setChanged();
				}
			}
		}
		for (int i = 0; i < size && !remaining.isEmpty(); i++) {
			if (container.getItem(i).isEmpty() && container.canPlaceItem(i, remaining)) {
				int max = Math.min(remaining.getMaxStackSize(), container.getMaxStackSize());
				int move = Math.min(max, remaining.getCount());
				container.setItem(i, remaining.split(move));
				container.setChanged();
			}
		}
		return remaining;
	}

	public static final class MachineBlock extends Block implements EntityBlock {
		private final BiFunction<BlockPos, BlockState, ? extends AbstractMachineBlockEntity> factory;

		public MachineBlock(
			final Properties properties,
			final BiFunction<BlockPos, BlockState, ? extends AbstractMachineBlockEntity> factory
		) {
			super(properties);
			this.factory = factory;
		}

		@Override
		public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
			return this.factory.apply(pos, state);
		}

		@Override
		@SuppressWarnings("unchecked")
		public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
			final Level level,
			final BlockState state,
			final BlockEntityType<T> type
		) {
			if (level.isClientSide()) {
				return null;
			}
			return (BlockEntityTicker<T>) (BlockEntityTicker<AbstractMachineBlockEntity>) (world, pos, current, be) ->
				be.serverTick((ServerLevel) world);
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
			if (level.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			BlockEntity be = level.getBlockEntity(pos);
			if (be instanceof AbstractMachineBlockEntity machine && player instanceof ServerPlayer serverPlayer) {
				return machine.onInteract(serverPlayer, stack);
			}
			return InteractionResult.PASS;
		}
	}

	public abstract static class AbstractMachineBlockEntity extends BlockEntity {
		protected int fuel;
		protected int tickCounter;
		private boolean chunkLoaded;

		protected AbstractMachineBlockEntity(final BlockEntityType<?> type, final BlockPos pos, final BlockState state) {
			super(type, pos, state);
		}

		protected abstract int diamondFuel();

		protected abstract int diamondBlockFuel();

		protected boolean supportsOverclock() {
			return false;
		}

		protected void onOverclockApplied() {
		}

		protected abstract String statusLine();

		protected InteractionResult onInteract(final ServerPlayer player, final ItemStack stack) {
			if (stack.is(Items.DIAMOND)) {
				this.fuel += diamondFuel();
				if (!player.isCreative()) {
					stack.shrink(1);
				}
				setChanged();
				player.sendSystemMessage(Component.literal(statusLine()).withStyle(ChatFormatting.AQUA), true);
				return InteractionResult.SUCCESS;
			}
			if (stack.is(Items.DIAMOND_BLOCK)) {
				this.fuel += diamondBlockFuel();
				if (supportsOverclock()) {
					onOverclockApplied();
				}
				if (!player.isCreative()) {
					stack.shrink(1);
				}
				setChanged();
				player.sendSystemMessage(Component.literal(statusLine()).withStyle(ChatFormatting.GOLD), true);
				return InteractionResult.SUCCESS;
			}
			if (stack.isEmpty()) {
				player.sendSystemMessage(Component.literal(statusLine()).withStyle(ChatFormatting.GRAY), true);
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		}

		protected void setChunkLoaded(final ServerLevel level, final boolean active) {
			if (active && !this.chunkLoaded) {
				RunicChunkLoader.acquire(level, this.worldPosition);
				this.chunkLoaded = true;
			} else if (!active && this.chunkLoaded) {
				RunicChunkLoader.release(level, this.worldPosition);
				this.chunkLoaded = false;
			}
		}

		@Override
		public void setRemoved() {
			if (this.chunkLoaded && this.level instanceof ServerLevel serverLevel) {
				RunicChunkLoader.release(serverLevel, this.worldPosition);
				this.chunkLoaded = false;
			}
			super.setRemoved();
		}

		protected abstract void serverTick(ServerLevel level);

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			output.putInt("Fuel", this.fuel);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.fuel = input.getIntOr("Fuel", 0);
		}
	}

	public static final class QuarryBlockEntity extends AbstractMachineBlockEntity {
		private int currentY = Integer.MIN_VALUE;
		private int slotIndex;
		private int overclockTicks;

		public QuarryBlockEntity(final BlockPos pos, final BlockState state) {
			super(RUNIC_QUARRY_ENTITY, pos, state);
		}

		@Override
		protected int diamondFuel() {
			return 256;
		}

		@Override
		protected int diamondBlockFuel() {
			return 2560;
		}

		@Override
		protected boolean supportsOverclock() {
			return true;
		}

		@Override
		protected void onOverclockApplied() {
			this.overclockTicks += 1200;
		}

		@Override
		protected String statusLine() {
			int depth = this.currentY == Integer.MIN_VALUE ? this.worldPosition.getY() - 1 : this.currentY;
			String oc = this.overclockTicks > 0 ? " [OVERCLOCK]" : "";
			return "Runic Quarry | Fuel: " + this.fuel + " | Y: " + depth + oc;
		}

		@Override
		protected void serverTick(final ServerLevel level) {
			boolean powered = level.hasNeighborSignal(this.worldPosition);
			boolean active = powered && this.fuel > 0;
			setChunkLoaded(level, active);
			if (!active) {
				return;
			}
			if (this.overclockTicks > 0) {
				this.overclockTicks--;
			}
			int interval = this.overclockTicks > 0 ? 5 : 10;
			if (++this.tickCounter < interval) {
				return;
			}
			this.tickCounter = 0;

			if (this.currentY == Integer.MIN_VALUE) {
				this.currentY = this.worldPosition.getY() - 1;
			}
			int minY = level.getMinY();
			for (int attempts = 0; attempts < 18 && this.currentY >= minY; attempts++) {
				int dx = (this.slotIndex % 3) - 1;
				int dz = (this.slotIndex / 3) - 1;
				BlockPos target = new BlockPos(this.worldPosition.getX() + dx, this.currentY, this.worldPosition.getZ() + dz);
				this.slotIndex++;
				if (this.slotIndex >= 9) {
					this.slotIndex = 0;
					this.currentY--;
				}
				BlockState targetState = level.getBlockState(target);
				if (targetState.isAir() || targetState.is(Blocks.BEDROCK) || !targetState.getFluidState().isEmpty()) {
					continue;
				}
				if (targetState.getDestroySpeed(level, target) < 0.0F) {
					continue;
				}
				List<ItemStack> drops = Block.getDrops(targetState, level, target, level.getBlockEntity(target));
				level.setBlock(target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
				for (ItemStack drop : drops) {
					insertOrDrop(level, this.worldPosition, drop);
				}
				rollBonusDrops(level, targetState);
				this.fuel--;
				setChanged();
				return;
			}
		}

		private void rollBonusDrops(final ServerLevel level, final BlockState minedState) {
			RandomSource random = level.getRandom();
			if (random.nextDouble() < 0.02) {
				insertOrDrop(level, this.worldPosition, new ItemStack(RunesmithItems.RUNE_DUST));
			}
			double catalystChance = 0.0;
			if (minedState.is(Blocks.DEEPSLATE_DIAMOND_ORE)
				|| minedState.is(Blocks.DEEPSLATE_EMERALD_ORE)
				|| minedState.is(Blocks.ANCIENT_DEBRIS)) {
				catalystChance = 0.08;
			} else if (minedState.is(Blocks.DEEPSLATE_GOLD_ORE)
				|| minedState.is(Blocks.DEEPSLATE_REDSTONE_ORE)
				|| minedState.is(Blocks.DEEPSLATE_LAPIS_ORE)) {
				catalystChance = 0.03;
			}
			if (catalystChance > 0.0 && random.nextDouble() < catalystChance) {
				Item catalyst = CATALYSTS[random.nextInt(CATALYSTS.length)];
				insertOrDrop(level, this.worldPosition, new ItemStack(catalyst));
			}
		}

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			output.putInt("CurrentY", this.currentY);
			output.putInt("SlotIndex", this.slotIndex);
			output.putInt("OverclockTicks", this.overclockTicks);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.currentY = input.getIntOr("CurrentY", Integer.MIN_VALUE);
			this.slotIndex = input.getIntOr("SlotIndex", 0);
			this.overclockTicks = input.getIntOr("OverclockTicks", 0);
		}
	}

	public static final class HarvesterBlockEntity extends AbstractMachineBlockEntity {
		public HarvesterBlockEntity(final BlockPos pos, final BlockState state) {
			super(RUNIC_HARVESTER_ENTITY, pos, state);
		}

		@Override
		protected int diamondFuel() {
			return 256;
		}

		@Override
		protected int diamondBlockFuel() {
			return 2560;
		}

		@Override
		protected String statusLine() {
			return "Runic Harvester | Fuel: " + this.fuel;
		}

		@Override
		protected void serverTick(final ServerLevel level) {
			boolean powered = level.hasNeighborSignal(this.worldPosition);
			boolean active = powered && this.fuel > 0;
			setChunkLoaded(level, active);
			if (!active) {
				return;
			}
			if (++this.tickCounter < 20) {
				return;
			}
			this.tickCounter = 0;

			for (int dx = -4; dx <= 4; dx++) {
				for (int dz = -4; dz <= 4; dz++) {
					if (this.fuel <= 0) {
						return;
					}
					BlockPos target = this.worldPosition.offset(dx, 0, dz);
					BlockState targetState = level.getBlockState(target);
					if (targetState.getBlock() instanceof CropBlock crop && crop.isMaxAge(targetState)) {
						List<ItemStack> drops = Block.getDrops(targetState, level, target, null);
						level.setBlock(target, crop.getStateForAge(0), Block.UPDATE_ALL);
						for (ItemStack drop : drops) {
							insertOrDrop(level, this.worldPosition, drop);
						}
						this.fuel--;
						setChanged();
					}
				}
			}
		}
	}

	public static final class VoidRelayBlockEntity extends AbstractMachineBlockEntity {
		public VoidRelayBlockEntity(final BlockPos pos, final BlockState state) {
			super(VOID_ITEM_RELAY_ENTITY, pos, state);
		}

		@Override
		protected int diamondFuel() {
			return 512;
		}

		@Override
		protected int diamondBlockFuel() {
			return 5120;
		}

		@Override
		protected String statusLine() {
			return "Void Item Relay | Fuel: " + this.fuel;
		}

		@Override
		protected void serverTick(final ServerLevel level) {
			boolean active = this.fuel > 0;
			setChunkLoaded(level, active);
			if (!active) {
				return;
			}
			if (++this.tickCounter < 10) {
				return;
			}
			this.tickCounter = 0;

			AABB box = new AABB(this.worldPosition).inflate(12.0);
			List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, box, Entity::isAlive);
			for (ItemEntity itemEntity : items) {
				if (this.fuel <= 0) {
					return;
				}
				ItemStack stack = itemEntity.getItem();
				if (stack.isEmpty()) {
					continue;
				}
				ItemStack remaining = stack.copy();
				for (Direction dir : Direction.values()) {
					BlockEntity neighbor = level.getBlockEntity(this.worldPosition.relative(dir));
					if (neighbor instanceof Container container) {
						remaining = insertIntoContainer(container, remaining);
						if (remaining.isEmpty()) {
							break;
						}
					}
				}
				if (remaining.getCount() < stack.getCount()) {
					if (remaining.isEmpty()) {
						itemEntity.discard();
					} else {
						itemEntity.setItem(remaining);
					}
					this.fuel--;
					setChanged();
				}
			}
		}
	}

	public static final class EssenceCollectorBlockEntity extends AbstractMachineBlockEntity {
		private int xpCycle;

		public EssenceCollectorBlockEntity(final BlockPos pos, final BlockState state) {
			super(RUNIC_ESSENCE_COLLECTOR_ENTITY, pos, state);
		}

		@Override
		protected int diamondFuel() {
			return 256;
		}

		@Override
		protected int diamondBlockFuel() {
			return 2560;
		}

		@Override
		protected String statusLine() {
			return "Runic Essence Collector | Fuel: " + this.fuel;
		}

		@Override
		protected void serverTick(final ServerLevel level) {
			boolean powered = level.hasNeighborSignal(this.worldPosition);
			boolean active = powered && this.fuel > 0;
			setChunkLoaded(level, active);
			if (!active) {
				return;
			}
			if (++this.tickCounter < 20) {
				return;
			}
			this.tickCounter = 0;

			AABB box = new AABB(this.worldPosition).inflate(3.5);
			List<Monster> monsters = level.getEntitiesOfClass(
				Monster.class,
				box,
				m -> m.isAlive() && !(m instanceof WitherBoss) && m.getMaxHealth() <= 150.0F
			);
			boolean acted = false;
			for (Monster monster : monsters) {
				if (this.fuel <= 0) {
					break;
				}
				monster.hurtServer(level, level.damageSources().magic(), 8.0F);
				this.fuel--;
				acted = true;
			}

			List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, box, Entity::isAlive);
			for (ItemEntity itemEntity : drops) {
				ItemStack stack = itemEntity.getItem();
				if (!stack.isEmpty()) {
					insertOrDrop(level, this.worldPosition, stack);
					itemEntity.discard();
				}
			}

			if (acted) {
				this.xpCycle++;
				if (this.xpCycle >= 5) {
					this.xpCycle = 0;
					insertOrDrop(level, this.worldPosition, new ItemStack(Items.EXPERIENCE_BOTTLE));
				}
				setChanged();
			}
		}

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			output.putInt("XpCycle", this.xpCycle);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.xpCycle = input.getIntOr("XpCycle", 0);
		}
	}

	public static final class RunicCompressorBlockEntity extends AbstractMachineBlockEntity implements WorldlyContainer, MenuProvider {
		public static final int INPUT_SLOT_COUNT = 8;
		public static final int OUTPUT_SLOT = 8;
		public static final int TICKS_PER_ITEM = 320;
		public static final double DIAMOND_CHANCE = 0.0005;
		private static final int[] INPUT_SLOTS = {0, 1, 2, 3, 4, 5, 6, 7};
		private static final int[] OUTPUT_SLOTS = {OUTPUT_SLOT};

		private final NonNullList<ItemStack> items = NonNullList.withSize(9, ItemStack.EMPTY);
		private int progress;

		public RunicCompressorBlockEntity(final BlockPos pos, final BlockState state) {
			super(RUNIC_COMPRESSOR_BE, pos, state);
		}

		@Override
		protected int diamondFuel() {
			return 0;
		}

		@Override
		protected int diamondBlockFuel() {
			return 0;
		}

		@Override
		protected String statusLine() {
			return "Runic Compressor";
		}

		@Override
		protected InteractionResult onInteract(final ServerPlayer player, final ItemStack stack) {
			player.openMenu(this);
			return InteractionResult.SUCCESS;
		}

		@Override
		public Component getDisplayName() {
			return Component.literal("Runic Compressor");
		}

		@Override
		public AbstractContainerMenu createMenu(final int syncId, final Inventory playerInv, final Player player) {
			return new ChestMenu(net.minecraft.world.inventory.MenuType.GENERIC_9x1, syncId, playerInv, this, 1);
		}

		private int firstNonEmptyInputSlot() {
			for (int i = 0; i < INPUT_SLOT_COUNT; i++) {
				if (!this.items.get(i).isEmpty()) {
					return i;
				}
			}
			return -1;
		}

		@Override
		protected void serverTick(final ServerLevel level) {
			int inputSlot = firstNonEmptyInputSlot();
			boolean active = level.hasNeighborSignal(this.worldPosition) && inputSlot >= 0;
			setChunkLoaded(level, active);
			if (!active) {
				return;
			}
			this.progress++;
			if (this.progress < TICKS_PER_ITEM) {
				return;
			}
			this.progress = 0;
			this.items.get(inputSlot).shrink(1);
			if (level.getRandom().nextDouble() < DIAMOND_CHANCE) {
				ItemStack out = this.items.get(OUTPUT_SLOT);
				if (out.isEmpty()) {
					this.items.set(OUTPUT_SLOT, new ItemStack(Items.DIAMOND));
				} else if (out.is(Items.DIAMOND) && out.getCount() < out.getMaxStackSize()) {
					out.grow(1);
				} else {
					Block.popResource(level, this.worldPosition.above(), new ItemStack(Items.DIAMOND));
				}
				level.playSound(null, this.worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, 1.2F);
			}
			setChanged();
		}

		@Override
		public void preRemoveSideEffects(final BlockPos pos, final BlockState state) {
			if (this.level != null) {
				Containers.dropContents(this.level, pos, this);
			}
		}

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			output.putInt("Progress", this.progress);
			ContainerHelper.saveAllItems(output, this.items);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.progress = input.getIntOr("Progress", 0);
			this.items.clear();
			ContainerHelper.loadAllItems(input, this.items);
		}

		@Override
		public int[] getSlotsForFace(final Direction side) {
			return side == Direction.DOWN ? OUTPUT_SLOTS : INPUT_SLOTS;
		}

		@Override
		public boolean canPlaceItemThroughFace(final int slot, final ItemStack stack, @Nullable final Direction dir) {
			return slot < INPUT_SLOT_COUNT && dir != Direction.DOWN;
		}

		@Override
		public boolean canTakeItemThroughFace(final int slot, final ItemStack stack, final Direction dir) {
			return slot == OUTPUT_SLOT && dir == Direction.DOWN;
		}

		@Override
		public int getContainerSize() {
			return this.items.size();
		}

		@Override
		public boolean isEmpty() {
			for (ItemStack stack : this.items) {
				if (!stack.isEmpty()) {
					return false;
				}
			}
			return true;
		}

		@Override
		public ItemStack getItem(final int slot) {
			return this.items.get(slot);
		}

		@Override
		public ItemStack removeItem(final int slot, final int amount) {
			ItemStack result = ContainerHelper.removeItem(this.items, slot, amount);
			if (!result.isEmpty()) {
				setChanged();
			}
			return result;
		}

		@Override
		public ItemStack removeItemNoUpdate(final int slot) {
			return ContainerHelper.takeItem(this.items, slot);
		}

		@Override
		public void setItem(final int slot, final ItemStack stack) {
			this.items.set(slot, stack);
			stack.limitSize(getMaxStackSize(stack));
			setChanged();
		}

		@Override
		public boolean stillValid(final Player player) {
			return Container.stillValidBlockEntity(this, player);
		}

		@Override
		public void clearContent() {
			this.items.clear();
		}
	}
}
