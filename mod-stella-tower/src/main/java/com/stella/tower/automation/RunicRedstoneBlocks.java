package com.stella.tower.automation;

import com.mojang.serialization.Codec;
import com.stella.tower.StellaTower;
import com.stella.tower.TowerItems;
import com.stella.tower.runesmith.RunesmithItems;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Rune-Redstone logic blocks: Runic Logic Gate, Runic Wireless Switch, and Runic Redstone Router.
 */
public final class RunicRedstoneBlocks {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

	public static final Identifier LOGIC_GATE_ID = StellaTower.id("runic_logic_gate");
	public static final Identifier WIRELESS_SWITCH_ID = StellaTower.id("runic_wireless_switch");
	public static final Identifier REDSTONE_ROUTER_ID = StellaTower.id("runic_redstone_router");

	public static final RunicLogicGateBlock LOGIC_GATE = registerBlock(
		LOGIC_GATE_ID,
		props -> new RunicLogicGateBlock(props.mapColor(MapColor.DEEPSLATE).strength(2.5F, 8.0F).sound(SoundType.DEEPSLATE))
	);
	public static final Item LOGIC_GATE_ITEM = registerBlockItem(LOGIC_GATE_ID, LOGIC_GATE);
	public static final BlockEntityType<LogicGateBlockEntity> LOGIC_GATE_BE = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		LOGIC_GATE_ID,
		new BlockEntityType<>(LogicGateBlockEntity::new, Set.of(LOGIC_GATE))
	);

	public static final RunicWirelessSwitchBlock WIRELESS_SWITCH = registerBlock(
		WIRELESS_SWITCH_ID,
		props -> new RunicWirelessSwitchBlock(props.mapColor(MapColor.DEEPSLATE).strength(2.5F, 8.0F).sound(SoundType.DEEPSLATE))
	);
	public static final Item WIRELESS_SWITCH_ITEM = registerBlockItem(WIRELESS_SWITCH_ID, WIRELESS_SWITCH);
	public static final BlockEntityType<WirelessSwitchBlockEntity> WIRELESS_SWITCH_BE = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		WIRELESS_SWITCH_ID,
		new BlockEntityType<>(WirelessSwitchBlockEntity::new, Set.of(WIRELESS_SWITCH))
	);

	public static final RunicRedstoneRouterBlock REDSTONE_ROUTER = registerBlock(
		REDSTONE_ROUTER_ID,
		props -> new RunicRedstoneRouterBlock(props.mapColor(MapColor.DEEPSLATE).strength(2.5F, 8.0F).sound(SoundType.DEEPSLATE))
	);
	public static final Item REDSTONE_ROUTER_ITEM = registerBlockItem(REDSTONE_ROUTER_ID, REDSTONE_ROUTER);
	public static final BlockEntityType<RedstoneRouterBlockEntity> REDSTONE_ROUTER_BE = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		REDSTONE_ROUTER_ID,
		new BlockEntityType<>(RedstoneRouterBlockEntity::new, Set.of(REDSTONE_ROUTER))
	);

	private static final Map<UUID, BlockPos> PENDING_WIRELESS_BIND = new ConcurrentHashMap<>();

	private RunicRedstoneBlocks() {
	}

	public static void register() {
		// Triggers static initialization of blocks, block items, and block entity types.
	}

	private static <T extends Block> T registerBlock(
		final Identifier id,
		final java.util.function.Function<BlockBehaviour.Properties, T> factory
	) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
		return Registry.register(BuiltInRegistries.BLOCK, id, factory.apply(BlockBehaviour.Properties.of().setId(key)));
	}

	private static Item registerBlockItem(final Identifier id, final Block block) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
		return Registry.register(
			BuiltInRegistries.ITEM,
			id,
			new BlockItem(block, new Item.Properties().setId(key).useBlockDescriptionPrefix().rarity(Rarity.UNCOMMON))
		);
	}

	private static boolean isTowerRune(final ItemStack stack) {
		return !stack.isEmpty() && (stack.is(TowerItems.RUNE) || stack.is(RunesmithItems.RUNES_TAG));
	}

	// --- 1. Runic Logic Gate ---

	public enum GateMode {
		AND,
		OR,
		XOR,
		NOR,
		LATCH;

		private static final GateMode[] VALUES = values();

		public GateMode next() {
			return VALUES[(ordinal() + 1) % VALUES.length];
		}

		public static GateMode byIndex(final int index) {
			if (index < 0 || index >= VALUES.length) {
				return AND;
			}
			return VALUES[index];
		}
	}

	public static final class RunicLogicGateBlock extends Block implements EntityBlock {
		public RunicLogicGateBlock(final Properties properties) {
			super(properties);
			this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false));
		}

		@Override
		protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
			builder.add(FACING, POWERED);
		}

		@Override
		public BlockState getStateForPlacement(final BlockPlaceContext context) {
			return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection()).setValue(POWERED, false);
		}

		@Override
		public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
			return new LogicGateBlockEntity(pos, state);
		}

		@Override
		@SuppressWarnings("unchecked")
		public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
			final Level level,
			final BlockState state,
			final BlockEntityType<T> type
		) {
			if (level.isClientSide() || type != LOGIC_GATE_BE) {
				return null;
			}
			return (BlockEntityTicker<T>) (BlockEntityTicker<LogicGateBlockEntity>) (world, pos, current, be) ->
				be.serverTick((ServerLevel) world, pos, current);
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
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}

		@Override
		protected InteractionResult useWithoutItem(
			final BlockState state,
			final Level level,
			final BlockPos pos,
			final Player player,
			final BlockHitResult hit
		) {
			if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
				if (server.getBlockEntity(pos) instanceof LogicGateBlockEntity be) {
					GateMode next = be.cycleMode();
					be.evaluate(server, pos, state);
					sp.sendSystemMessage(
						Component.literal("[Runic Logic Gate] Mode: " + next.name()).withStyle(ChatFormatting.AQUA),
						true
					);
				}
			}
			return InteractionResult.SUCCESS;
		}

		@Override
		protected boolean isSignalSource(final BlockState state) {
			return true;
		}

		@Override
		protected int getSignal(
			final BlockState state,
			final BlockGetter level,
			final BlockPos pos,
			final Direction direction
		) {
			if (!state.getValue(POWERED)) {
				return 0;
			}
			return direction == state.getValue(FACING).getOpposite() ? 15 : 0;
		}
	}

	public static final class LogicGateBlockEntity extends BlockEntity {
		private GateMode mode = GateMode.AND;
		private boolean latched;

		public LogicGateBlockEntity(final BlockPos pos, final BlockState state) {
			super(LOGIC_GATE_BE, pos, state);
		}

		public GateMode cycleMode() {
			this.mode = this.mode.next();
			this.latched = false;
			this.setChanged();
			return this.mode;
		}

		void serverTick(final ServerLevel level, final BlockPos pos, final BlockState state) {
			evaluate(level, pos, state);
		}

		void evaluate(final ServerLevel level, final BlockPos pos, final BlockState state) {
			Direction front = state.getValue(FACING);
			Direction left = front.getCounterClockWise();
			Direction right = front.getClockWise();
			boolean leftOn = level.getSignal(pos.relative(left), left) > 0;
			boolean rightOn = level.getSignal(pos.relative(right), right) > 0;

			boolean output = switch (this.mode) {
				case AND -> leftOn && rightOn;
				case OR -> leftOn || rightOn;
				case XOR -> leftOn ^ rightOn;
				case NOR -> !leftOn && !rightOn;
				case LATCH -> {
					if (leftOn) {
						this.latched = true;
						this.setChanged();
					} else if (rightOn) {
						this.latched = false;
						this.setChanged();
					}
					yield this.latched;
				}
			};

			if (state.getValue(POWERED) != output) {
				level.setBlock(pos, state.setValue(POWERED, output), Block.UPDATE_ALL);
				level.updateNeighborsAt(pos, LOGIC_GATE);
				level.updateNeighborsAt(pos.relative(front), LOGIC_GATE);
			}
		}

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			output.store("Mode", Codec.INT, this.mode.ordinal());
			output.store("Latched", Codec.BOOL, this.latched);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.mode = GateMode.byIndex(input.read("Mode", Codec.INT).orElse(0));
			this.latched = input.read("Latched", Codec.BOOL).orElse(false);
		}
	}

	// --- 2. Runic Wireless Switch ---

	public static final class RunicWirelessSwitchBlock extends Block implements EntityBlock {
		public RunicWirelessSwitchBlock(final Properties properties) {
			super(properties);
			this.registerDefaultState(this.stateDefinition.any().setValue(POWERED, false));
		}

		@Override
		protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
			builder.add(POWERED);
		}

		@Override
		public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
			return new WirelessSwitchBlockEntity(pos, state);
		}

		@Override
		@SuppressWarnings("unchecked")
		public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
			final Level level,
			final BlockState state,
			final BlockEntityType<T> type
		) {
			if (level.isClientSide() || type != WIRELESS_SWITCH_BE) {
				return null;
			}
			return (BlockEntityTicker<T>) (BlockEntityTicker<WirelessSwitchBlockEntity>) (world, pos, current, be) ->
				be.serverTick((ServerLevel) world, pos, current);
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
			if (hand != InteractionHand.MAIN_HAND || !isTowerRune(stack)) {
				return InteractionResult.PASS;
			}
			if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
				UUID uuid = sp.getUUID();
				BlockPos firstPos = PENDING_WIRELESS_BIND.get(uuid);
				if (firstPos == null || firstPos.equals(pos)) {
					PENDING_WIRELESS_BIND.put(uuid, pos.immutable());
					sp.sendSystemMessage(
						Component.literal("[Wireless Switch] Selected (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "). Click another switch with a Rune to link.")
							.withStyle(ChatFormatting.YELLOW),
						true
					);
				} else {
					PENDING_WIRELESS_BIND.remove(uuid);
					if (server.getBlockEntity(firstPos) instanceof WirelessSwitchBlockEntity firstBe
						&& server.getBlockEntity(pos) instanceof WirelessSwitchBlockEntity secondBe) {
						firstBe.setLinkedPos(pos.immutable());
						secondBe.setLinkedPos(firstPos.immutable());
						sp.sendSystemMessage(
							Component.literal("[Wireless Switch] Linked (" + firstPos.getX() + ", " + firstPos.getY() + ", " + firstPos.getZ()
								+ ") <-> (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ").")
								.withStyle(ChatFormatting.GREEN),
							true
						);
					} else {
						sp.sendSystemMessage(
							Component.literal("[Wireless Switch] First switch is no longer loaded. Selection cleared.")
								.withStyle(ChatFormatting.RED),
							true
						);
					}
				}
			}
			return InteractionResult.SUCCESS;
		}

		@Override
		protected boolean isSignalSource(final BlockState state) {
			return true;
		}

		@Override
		protected int getSignal(
			final BlockState state,
			final BlockGetter level,
			final BlockPos pos,
			final Direction direction
		) {
			return state.getValue(POWERED) ? 15 : 0;
		}
	}

	public static final class WirelessSwitchBlockEntity extends BlockEntity {
		private @Nullable BlockPos linkedPos;
		private boolean remotePowered;
		private boolean lastTransmitted;

		public WirelessSwitchBlockEntity(final BlockPos pos, final BlockState state) {
			super(WIRELESS_SWITCH_BE, pos, state);
		}

		public void setLinkedPos(final @Nullable BlockPos pos) {
			this.linkedPos = pos;
			this.setChanged();
		}

		void setRemotePowered(final ServerLevel level, final BlockPos pos, final boolean powered) {
			if (this.remotePowered == powered) {
				return;
			}
			this.remotePowered = powered;
			this.setChanged();
			BlockState state = level.getBlockState(pos);
			if (state.is(WIRELESS_SWITCH) && state.getValue(POWERED) != powered) {
				level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_ALL);
				level.updateNeighborsAt(pos, WIRELESS_SWITCH);
			}
		}

		void serverTick(final ServerLevel level, final BlockPos pos, final BlockState state) {
			if (state.getValue(POWERED) != this.remotePowered) {
				level.setBlock(pos, state.setValue(POWERED, this.remotePowered), Block.UPDATE_ALL);
				level.updateNeighborsAt(pos, WIRELESS_SWITCH);
			}
			if (this.linkedPos == null || this.remotePowered) {
				return;
			}
			boolean inputPowered = level.hasNeighborSignal(pos);
			if (inputPowered != this.lastTransmitted) {
				this.lastTransmitted = inputPowered;
				if (level.isLoaded(this.linkedPos)
					&& level.getBlockEntity(this.linkedPos) instanceof WirelessSwitchBlockEntity target) {
					target.setRemotePowered(level, this.linkedPos, inputPowered);
				}
			}
		}

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			if (this.linkedPos != null) {
				output.store("LinkedPos", BlockPos.CODEC, this.linkedPos);
			}
			output.store("RemotePowered", Codec.BOOL, this.remotePowered);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.linkedPos = input.read("LinkedPos", BlockPos.CODEC).orElse(null);
			this.remotePowered = input.read("RemotePowered", Codec.BOOL).orElse(false);
		}
	}

	// --- 3. Runic Redstone Router ---

	public enum RouterFace {
		FRONT,
		LEFT,
		RIGHT,
		UP,
		DOWN,
		ALL;

		private static final RouterFace[] VALUES = values();

		public RouterFace next() {
			return VALUES[(ordinal() + 1) % VALUES.length];
		}

		public static RouterFace byIndex(final int index) {
			if (index < 0 || index >= VALUES.length) {
				return FRONT;
			}
			return VALUES[index];
		}

		public boolean matchesOutputDirection(final Direction blockFacing, final Direction outputDir) {
			return switch (this) {
				case FRONT -> outputDir == blockFacing;
				case LEFT -> outputDir == blockFacing.getCounterClockWise();
				case RIGHT -> outputDir == blockFacing.getClockWise();
				case UP -> outputDir == Direction.UP;
				case DOWN -> outputDir == Direction.DOWN;
				case ALL -> true;
			};
		}
	}

	public static final class RunicRedstoneRouterBlock extends Block implements EntityBlock {
		public RunicRedstoneRouterBlock(final Properties properties) {
			super(properties);
			this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false));
		}

		@Override
		protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
			builder.add(FACING, POWERED);
		}

		@Override
		public BlockState getStateForPlacement(final BlockPlaceContext context) {
			return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection()).setValue(POWERED, false);
		}

		@Override
		public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
			return new RedstoneRouterBlockEntity(pos, state);
		}

		@Override
		@SuppressWarnings("unchecked")
		public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
			final Level level,
			final BlockState state,
			final BlockEntityType<T> type
		) {
			if (level.isClientSide() || type != REDSTONE_ROUTER_BE) {
				return null;
			}
			return (BlockEntityTicker<T>) (BlockEntityTicker<RedstoneRouterBlockEntity>) (world, pos, current, be) ->
				be.serverTick((ServerLevel) world, pos, current);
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
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}

		@Override
		protected InteractionResult useWithoutItem(
			final BlockState state,
			final Level level,
			final BlockPos pos,
			final Player player,
			final BlockHitResult hit
		) {
			if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
				if (server.getBlockEntity(pos) instanceof RedstoneRouterBlockEntity be) {
					if (sp.isShiftKeyDown()) {
						boolean pulse = be.togglePulseMode();
						sp.sendSystemMessage(
							Component.literal("[Redstone Router] Pulse Mode: " + (pulse ? "ON (10t / 40t)" : "OFF"))
								.withStyle(ChatFormatting.GOLD),
							true
						);
					} else {
						RouterFace next = be.cycleOutputFace();
						server.updateNeighborsAt(pos, this);
						sp.sendSystemMessage(
							Component.literal("[Redstone Router] Output Face: " + next.name())
								.withStyle(ChatFormatting.AQUA),
							true
						);
					}
				}
			}
			return InteractionResult.SUCCESS;
		}

		@Override
		protected boolean isSignalSource(final BlockState state) {
			return true;
		}

		@Override
		protected int getSignal(
			final BlockState state,
			final BlockGetter level,
			final BlockPos pos,
			final Direction direction
		) {
			if (!state.getValue(POWERED)) {
				return 0;
			}
			RouterFace face = RouterFace.FRONT;
			if (level.getBlockEntity(pos) instanceof RedstoneRouterBlockEntity be) {
				face = be.outputFace();
			}
			Direction outputDir = direction.getOpposite();
			return face.matchesOutputDirection(state.getValue(FACING), outputDir) ? 15 : 0;
		}
	}

	public static final class RedstoneRouterBlockEntity extends BlockEntity {
		private static final int PULSE_DURATION_TICKS = 10;
		private static final int PULSE_PERIOD_TICKS = 40;

		private RouterFace outputFace = RouterFace.FRONT;
		private boolean pulseMode;
		private int pulseTick;

		public RedstoneRouterBlockEntity(final BlockPos pos, final BlockState state) {
			super(REDSTONE_ROUTER_BE, pos, state);
		}

		public RouterFace outputFace() {
			return this.outputFace;
		}

		public RouterFace cycleOutputFace() {
			this.outputFace = this.outputFace.next();
			this.setChanged();
			return this.outputFace;
		}

		public boolean togglePulseMode() {
			this.pulseMode = !this.pulseMode;
			this.pulseTick = 0;
			this.setChanged();
			return this.pulseMode;
		}

		void serverTick(final ServerLevel level, final BlockPos pos, final BlockState state) {
			Direction facing = state.getValue(FACING);
			boolean inputPowered = false;
			for (Direction dir : Direction.values()) {
				if (this.outputFace != RouterFace.ALL && this.outputFace.matchesOutputDirection(facing, dir)) {
					continue;
				}
				if (level.getSignal(pos.relative(dir), dir) > 0) {
					inputPowered = true;
					break;
				}
			}

			boolean shouldEmit;
			if (!inputPowered) {
				this.pulseTick = 0;
				shouldEmit = false;
			} else if (this.pulseMode) {
				shouldEmit = this.pulseTick < PULSE_DURATION_TICKS;
				this.pulseTick = (this.pulseTick + 1) % PULSE_PERIOD_TICKS;
			} else {
				shouldEmit = true;
			}

			if (state.getValue(POWERED) != shouldEmit) {
				level.setBlock(pos, state.setValue(POWERED, shouldEmit), Block.UPDATE_ALL);
				level.updateNeighborsAt(pos, REDSTONE_ROUTER);
			}
		}

		@Override
		protected void saveAdditional(final ValueOutput output) {
			super.saveAdditional(output);
			output.store("OutputFace", Codec.INT, this.outputFace.ordinal());
			output.store("PulseMode", Codec.BOOL, this.pulseMode);
			output.store("PulseTick", Codec.INT, this.pulseTick);
		}

		@Override
		protected void loadAdditional(final ValueInput input) {
			super.loadAdditional(input);
			this.outputFace = RouterFace.byIndex(input.read("OutputFace", Codec.INT).orElse(0));
			this.pulseMode = input.read("PulseMode", Codec.BOOL).orElse(false);
			this.pulseTick = input.read("PulseTick", Codec.INT).orElse(0);
		}
	}
}
