package com.stella.tower;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Transactional Rune Exchange sink.
 * <p>
 * Consumes exactly {@value #REQUIRED_INPUT_RUNES} valid ordinary runes from explicitly selected inventory slots and
 * returns {@value #OUTPUT_RUNE_COUNT} ordinary rune of the chosen {@link TowerElement} at the minimum floor across
 * the three selected inputs. Rejects invalid elements, invalid or insufficient slot selections, ghost runes, rune
 * shards, malformed components, non-rune items, and unavailable post-consumption output capacity without partial
 * inventory changes.
 */
public final class RuneExchange {
	public static final int REQUIRED_INPUT_RUNES = 3;
	public static final int OUTPUT_RUNE_COUNT = 1;

	private static boolean registered;

	private RuneExchange() {
	}

	/** Outcome status for a Rune Exchange request. */
	public enum Status {
		EXCHANGED,
		INVALID_ELEMENT,
		INVALID_SLOT_SELECTION,
		INSUFFICIENT_INPUTS,
		INVALID_RUNE,
		NO_OUTPUT_CAPACITY,
		OFF_SERVER_THREAD
	}

	/** Immutable result of a Rune Exchange attempt. */
	public record Result(
		Status status,
		@Nullable TowerElement outputElement,
		int outputFloor,
		ItemStack outputStack,
		List<Integer> consumedSlots,
		String message
	) {
		public boolean accepted() {
			return this.status == Status.EXCHANGED;
		}
	}

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, selection) -> registerCommand(dispatcher));
	}

	/** Registers the player-accessible {@code /tower exchange <slot1> <slot2> <slot3> <element>} command. */
	public static void registerCommand(final CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("tower")
			.then(Commands.literal("exchange")
				.requires(source -> source.getEntity() instanceof ServerPlayer)
				.then(Commands.argument("slot1", IntegerArgumentType.integer(0))
					.then(Commands.argument("slot2", IntegerArgumentType.integer(0))
						.then(Commands.argument("slot3", IntegerArgumentType.integer(0))
							.then(Commands.argument("element", StringArgumentType.word())
								.executes(context -> {
									ServerPlayer player = context.getSource().getPlayer();
									if (player == null) {
										context.getSource().sendFailure(Component.literal("Rune Exchange requires a player."));
										return 0;
									}
									int slot1 = IntegerArgumentType.getInteger(context, "slot1");
									int slot2 = IntegerArgumentType.getInteger(context, "slot2");
									int slot3 = IntegerArgumentType.getInteger(context, "slot3");
									String element = StringArgumentType.getString(context, "element");
									Result result = exchange(player, slot1, slot2, slot3, element);
									if (result.accepted()) {
										context.getSource().sendSuccess(() -> Component.literal(result.message()), false);
										return 1;
									}
									context.getSource().sendFailure(Component.literal(result.message()));
									return 0;
								})))))));
	}

	/** Returns all selectable output elements for Rune Exchange. */
	public static List<TowerElement> selectableElements() {
		return List.of(TowerElement.values());
	}

	/** Parses an element name case-insensitively, or returns {@code null} if invalid. */
	public static @Nullable TowerElement parseElement(final @Nullable String name) {
		if (name == null || name.isBlank()) {
			return null;
		}
		String normalized = name.trim().toLowerCase(Locale.ROOT);
		for (TowerElement element : TowerElement.values()) {
			if (element.getSerializedName().equals(normalized) || element.name().toLowerCase(Locale.ROOT).equals(normalized)) {
				return element;
			}
		}
		return null;
	}

	/**
	 * Extracts validated {@link RuneData} from an ordinary rune stack, or returns {@code null} for ghost runes,
	 * rune shards, non-rune items, or malformed rune components.
	 */
	public static @Nullable RuneData validRuneData(final @Nullable ItemStack stack) {
		if (stack == null || stack.isEmpty() || !stack.is(TowerItems.RUNE)) {
			return null;
		}
		RuneData data = stack.get(TowerItems.RUNE_DATA);
		if (data == null || data.element() == null || data.floor() < 1) {
			return null;
		}
		return data;
	}

	/** Attempts transactional Rune Exchange from three explicitly selected slots and an element name. */
	public static Result exchange(
		final ServerPlayer player,
		final int slot1,
		final int slot2,
		final int slot3,
		final @Nullable String elementName
	) {
		return exchange(player, List.of(slot1, slot2, slot3), parseElement(elementName));
	}

	/** Attempts transactional Rune Exchange from three explicitly selected slots and a chosen element. */
	public static Result exchange(
		final ServerPlayer player,
		final int slot1,
		final int slot2,
		final int slot3,
		final @Nullable TowerElement outputElement
	) {
		return exchange(player, List.of(slot1, slot2, slot3), outputElement);
	}

	/** Attempts transactional Rune Exchange from explicitly selected slots and an element name. */
	public static Result exchange(
		final ServerPlayer player,
		final @Nullable List<Integer> slots,
		final @Nullable String elementName
	) {
		return exchange(player, slots, parseElement(elementName));
	}

	/**
	 * Attempts transactional Rune Exchange from explicitly selected inventory slots.
	 * <p>
	 * All validation and output capacity checks complete before any inventory slot is mutated. On any rejection,
	 * inventory remains completely unchanged.
	 */
	public static Result exchange(
		final ServerPlayer player,
		final @Nullable List<Integer> slots,
		final @Nullable TowerElement outputElement
	) {
		if (outputElement == null) {
			return reject(Status.INVALID_ELEMENT, null, "Invalid rune element.");
		}
		if (slots == null || slots.size() != REQUIRED_INPUT_RUNES) {
			return reject(
				Status.INVALID_SLOT_SELECTION,
				outputElement,
				"Rune Exchange requires exactly " + REQUIRED_INPUT_RUNES + " selected inventory slots."
			);
		}
		MinecraftServer server = player.level().getServer();
		if (server != null && !server.isSameThread()) {
			return reject(Status.OFF_SERVER_THREAD, outputElement, "Rune Exchange must run on the server thread.");
		}

		Inventory inventory = player.getInventory();
		int containerSize = inventory.getContainerSize();
		Map<Integer, Integer> plannedConsumption = new LinkedHashMap<>();
		for (Integer slotObj : slots) {
			if (slotObj == null) {
				return reject(Status.INVALID_SLOT_SELECTION, outputElement, "Selected inventory slot cannot be null.");
			}
			int slot = slotObj;
			if (slot < 0 || slot >= containerSize) {
				return reject(Status.INVALID_SLOT_SELECTION, outputElement, "Selected inventory slot out of range: " + slot);
			}
			plannedConsumption.merge(slot, 1, Integer::sum);
		}

		int minFloor = Integer.MAX_VALUE;
		for (Map.Entry<Integer, Integer> entry : plannedConsumption.entrySet()) {
			int slot = entry.getKey();
			int needed = entry.getValue();
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				return reject(Status.INSUFFICIENT_INPUTS, outputElement, "Selected slot " + slot + " is empty.");
			}
			RuneData data = validRuneData(stack);
			if (data == null) {
				return reject(Status.INVALID_RUNE, outputElement, "Selected slot " + slot + " does not contain a valid rune.");
			}
			if (stack.getCount() < needed) {
				return reject(
					Status.INSUFFICIENT_INPUTS,
					outputElement,
					"Selected slot " + slot + " has " + stack.getCount() + " rune(s), but " + needed + " were selected."
				);
			}
			if (data.floor() < minFloor) {
				minFloor = data.floor();
			}
		}

		ItemStack output = TowerRunes.rune(outputElement, minFloor);
		int targetSlot = findOutputSlotAfterConsumption(inventory, plannedConsumption, output);
		if (targetSlot < 0) {
			return reject(
				Status.NO_OUTPUT_CAPACITY,
				outputElement,
				"No inventory capacity available for the exchanged " + outputElement.label() + " rune."
			);
		}

		for (Map.Entry<Integer, Integer> entry : plannedConsumption.entrySet()) {
			int slot = entry.getKey();
			int count = entry.getValue();
			ItemStack stack = inventory.getItem(slot);
			stack.shrink(count);
			if (stack.isEmpty()) {
				inventory.setItem(slot, ItemStack.EMPTY);
			}
		}

		ItemStack target = inventory.getItem(targetSlot);
		if (target.isEmpty()) {
			inventory.setItem(targetSlot, output.copy());
		} else {
			target.grow(output.getCount());
		}
		inventory.setChanged();

		StellaTower.LOGGER.debug(
			"[TOWER] player={} RUNE_EXCHANGE element={} floor={} slots={}",
			player.getScoreboardName(), outputElement.getSerializedName(), minFloor, slots
		);
		return new Result(
			Status.EXCHANGED,
			outputElement,
			minFloor,
			output.copy(),
			List.copyOf(slots),
			"Exchanged " + REQUIRED_INPUT_RUNES + " runes for a Floor " + minFloor + " " + outputElement.label()
				+ " Rune (minimum input floor)."
		);
	}

	private static int findOutputSlotAfterConsumption(
		final Inventory inventory,
		final Map<Integer, Integer> plannedConsumption,
		final ItemStack output
	) {
		int mainSize = Math.min(Inventory.INVENTORY_SIZE, inventory.getContainerSize());
		int maxStack = Math.min(output.getMaxStackSize(), inventory.getMaxStackSize());

		for (int slot = 0; slot < mainSize; slot++) {
			ItemStack existing = inventory.getItem(slot);
			int remaining = existing.getCount() - plannedConsumption.getOrDefault(slot, 0);
			if (remaining > 0
				&& ItemStack.isSameItemSameComponents(existing, output)
				&& remaining + output.getCount() <= maxStack) {
				return slot;
			}
		}

		for (int slot = 0; slot < mainSize; slot++) {
			ItemStack existing = inventory.getItem(slot);
			int remaining = existing.getCount() - plannedConsumption.getOrDefault(slot, 0);
			if (remaining <= 0) {
				return slot;
			}
		}

		return -1;
	}

	private static Result reject(
		final Status status,
		final @Nullable TowerElement outputElement,
		final String message
	) {
		return new Result(status, outputElement, 0, ItemStack.EMPTY, List.of(), message);
	}
}
