package com.stella.tower;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Transactional Challenge Entry sink using duplicate {@link FloorKeyItem}s.
 * <p>
 * Requires at least {@value #REQUIRED_KEYS_FOR_ENTRY} valid keys for the requested encounter floor so that one access
 * key is always reserved and the player retains at least one key for their highest accessible floor. Creates exactly
 * one encounter through the validated server-side creation interface and consumes one duplicate key only after
 * encounter creation succeeds. Never modifies {@link TowerProgress} or grants administrative privileges.
 */
public final class ChallengeEntry {
	public static final int REQUIRED_KEYS_FOR_ENTRY = 2;
	public static final int RESERVED_ACCESS_KEYS = 1;
	public static final int CONSUMED_KEYS_PER_ENTRY = 1;

	private static boolean registered;

	private ChallengeEntry() {
	}

	/** Outcome status for a Challenge Entry request. */
	public enum Status {
		ENTERED,
		INVALID_FLOOR,
		INELIGIBLE_FLOOR,
		MISSING_DUPLICATE_KEY,
		TOWER_UNAVAILABLE,
		FLOOR_UNAVAILABLE,
		ENCOUNTER_ACTIVE,
		CREATION_FAILED
	}

	/** Server-side encounter creation interface used by Challenge Entry. */
	@FunctionalInterface
	public interface EncounterCreator {
		@Nullable Mob create(ServerLevel tower, int floor, TowerRank rank);
	}

	/** Immutable result of a Challenge Entry attempt. */
	public record Result(
		Status status,
		int floor,
		@Nullable TowerRank rank,
		@Nullable Mob encounter,
		int highestAccessibleFloor,
		int remainingKeysForFloor,
		String message
	) {
		public boolean accepted() {
			return this.status == Status.ENTERED;
		}
	}

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, selection) -> registerCommand(dispatcher));
	}

	/** Registers the player-accessible {@code /tower challenge <floor>} command. */
	public static void registerCommand(final CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("tower")
			.then(Commands.literal("challenge")
				.requires(source -> source.getEntity() instanceof ServerPlayer)
				.then(Commands.argument("floor", IntegerArgumentType.integer(1))
					.executes(context -> {
						ServerPlayer player = context.getSource().getPlayer();
						if (player == null) {
							context.getSource().sendFailure(Component.literal("Challenge Entry requires a player."));
							return 0;
						}
						int floor = IntegerArgumentType.getInteger(context, "floor");
						Result result = enter(player, floor);
						if (result.accepted()) {
							context.getSource().sendSuccess(() -> Component.literal(result.message()), false);
							return 1;
						}
						context.getSource().sendFailure(Component.literal(result.message()));
						return 0;
					}))));
	}

	/** Returns the count of valid {@link FloorKeyItem}s per floor in the player's inventory. */
	public static Map<Integer, Integer> keyCounts(final Player player) {
		Map<Integer, Integer> counts = new HashMap<>();
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			int floor = FloorKeyItem.floorOf(stack);
			if (floor > 0) {
				counts.merge(floor, stack.getCount(), Integer::sum);
			}
		}
		return Collections.unmodifiableMap(counts);
	}

	/** Returns the highest valid floor key held by the player, or 0 if none. */
	public static int highestAccessibleFloor(final Player player) {
		int highest = 0;
		for (int floor : keyCounts(player).keySet()) {
			if (floor > highest) {
				highest = floor;
			}
		}
		return highest;
	}

	/** Returns the encounter rank eligible for Challenge Entry on {@code floor}, or null if ineligible. */
	public static @Nullable TowerRank encounterRank(final int floor) {
		if (floor < 1) {
			return null;
		}
		if (TowerElites.keepsBoss(floor)) {
			return TowerRank.BOSS;
		}
		if (TowerElites.keepsElite(floor)) {
			return TowerRank.ELITE;
		}
		return null;
	}

	/** Attempts transactional Challenge Entry on {@code floor} using {@link TowerElites#rise}. */
	public static Result enter(final ServerPlayer player, final int floor) {
		return enter(player, floor, TowerElites::rise);
	}

	/**
	 * Attempts transactional Challenge Entry on {@code floor} using the supplied validated encounter creator.
	 * <p>
	 * Inventory and progression remain untouched on every rejection path.
	 */
	public static Result enter(final ServerPlayer player, final int floor, final EncounterCreator creator) {
		Map<Integer, Integer> counts = keyCounts(player);
		int highestFloor = 0;
		for (int keyFloor : counts.keySet()) {
			if (keyFloor > highestFloor) {
				highestFloor = keyFloor;
			}
		}
		int availableForFloor = counts.getOrDefault(floor, 0);

		if (floor < 1) {
			return new Result(
				Status.INVALID_FLOOR, floor, null, null, highestFloor, availableForFloor,
				"Invalid tower floor: " + floor
			);
		}
		TowerRank rank = encounterRank(floor);
		if (rank == null) {
			return new Result(
				Status.INELIGIBLE_FLOOR, floor, null, null, highestFloor, availableForFloor,
				"Floor " + floor + " has no eligible challenge encounter."
			);
		}
		if (availableForFloor < REQUIRED_KEYS_FOR_ENTRY || highestFloor < floor) {
			return new Result(
				Status.MISSING_DUPLICATE_KEY, floor, rank, null, highestFloor, availableForFloor,
				"Floor " + floor + " requires at least " + REQUIRED_KEYS_FOR_ENTRY + " floor keys to reserve access."
			);
		}
		if (findDuplicateKeySlot(player.getInventory(), floor) < 0) {
			return new Result(
				Status.MISSING_DUPLICATE_KEY, floor, rank, null, highestFloor, availableForFloor,
				"No consumable duplicate floor key found for floor " + floor + "."
			);
		}

		MinecraftServer server = player.level().getServer();
		ServerLevel tower = server == null ? null : server.getLevel(TowerTravel.TOWER);
		if (tower == null) {
			return new Result(
				Status.TOWER_UNAVAILABLE, floor, rank, null, highestFloor, availableForFloor,
				"The tower dimension is currently unavailable."
			);
		}
		if (!TowerFloors.isBuilt(tower, floor) || !TowerElites.roomLoaded(tower, floor)) {
			return new Result(
				Status.FLOOR_UNAVAILABLE, floor, rank, null, highestFloor, availableForFloor,
				"Floor " + floor + " is not built or loaded for a challenge encounter."
			);
		}
		if (TowerElites.alive(tower, floor, rank) > 0) {
			return new Result(
				Status.ENCOUNTER_ACTIVE, floor, rank, null, highestFloor, availableForFloor,
				"Floor " + floor + " already has an active " + rank.name().toLowerCase() + " encounter."
			);
		}

		Mob encounter = creator.create(tower, floor, rank);
		if (encounter == null || !encounter.isAlive()) {
			return new Result(
				Status.CREATION_FAILED, floor, rank, null, highestFloor, availableForFloor,
				"Failed to create challenge encounter on floor " + floor + "."
			);
		}

		if (!consumeOneKey(player.getInventory(), floor)) {
			encounter.discard();
			return new Result(
				Status.MISSING_DUPLICATE_KEY, floor, rank, null, highestFloor, availableForFloor,
				"Could not consume duplicate floor key for floor " + floor + "."
			);
		}

		if (encounter.level() == tower) {
			GuardianData.get(tower).set(floor, rank, new GuardianData.Post(Optional.of(encounter.getUUID()), 0L));
		}

		int remaining = availableForFloor - CONSUMED_KEYS_PER_ENTRY;
		StellaTower.LOGGER.debug(
			"[TOWER] player={} CHALLENGE_ENTRY floor={} rank={} remainingKeys={} highestKey={}",
			player.getScoreboardName(), floor, rank, remaining, highestFloor
		);
		return new Result(
			Status.ENTERED, floor, rank, encounter, highestFloor, remaining,
			"Challenge encounter started on floor " + floor + " (" + remaining + " key(s) remaining)."
		);
	}

	private static int findDuplicateKeySlot(final Inventory inventory, final int floor) {
		int seen = 0;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || FloorKeyItem.floorOf(stack) != floor) {
				continue;
			}
			seen += stack.getCount();
			if (seen >= REQUIRED_KEYS_FOR_ENTRY) {
				return slot;
			}
		}
		return -1;
	}

	private static boolean consumeOneKey(final Inventory inventory, final int floor) {
		int slot = findDuplicateKeySlot(inventory, floor);
		if (slot < 0) {
			return false;
		}
		ItemStack stack = inventory.getItem(slot);
		if (stack.isEmpty() || FloorKeyItem.floorOf(stack) != floor) {
			return false;
		}
		stack.shrink(CONSUMED_KEYS_PER_ENTRY);
		inventory.setChanged();
		return true;
	}
}
