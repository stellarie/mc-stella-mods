package com.stella.nether;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server-authoritative Infernal Tribute: sneaking and using a Blaze Core on a Blaze Guardian inside a raid
 * after its Blaze Sovereign has been defeated consumes one surplus core and summons a fresh rematch Sovereign
 * in that raid's arena, while always preserving the player's final Blaze Core for End progression.
 */
public final class InfernalTribute {
	/** Minimum Blaze Cores required in inventory so the final core stays reserved for End progression. */
	public static final int MIN_CORES_REQUIRED = 2;
	/** Number of Blaze Cores always preserved for End progression. */
	public static final int RESERVED_CORES = 1;

	/** Outcome status of an Infernal Tribute attempt. */
	public enum Status {
		SUCCESS,
		INVALID_PLAYER,
		INVALID_HAND,
		NO_CORE,
		WRONG_DIMENSION,
		INVALID_LOCATION,
		NOT_COMPLETED,
		ACTIVE_SOVEREIGN,
		RESERVED_CORE,
		DUPLICATE_OR_CONCURRENT,
		SPAWN_FAILED
	}

	/** Explicit result of an Infernal Tribute offering. */
	public record Result(Status status, @Nullable Blaze sovereign) {
		public boolean accepted() {
			return status == Status.SUCCESS && sovereign != null;
		}

		public static Result rejected(final Status status) {
			return new Result(status, null);
		}

		public static Result accepted(final Blaze sovereign) {
			return new Result(Status.SUCCESS, sovereign);
		}
	}

	/** Per-mode in-flight lock preventing concurrent or duplicate offerings for the same encounter. */
	private static final Set<RaidMode> IN_FLIGHT = ConcurrentHashMap.newKeySet();

	private InfernalTribute() {
	}

	public static void register() {
		UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			if (!(entity instanceof BlazeGuardian guardian)) {
				return InteractionResult.PASS;
			}
			// Preserve all normal Blaze Guardian interactions outside the explicit sneak + main-hand Blaze Core gesture.
			if (!player.isShiftKeyDown() || hand != InteractionHand.MAIN_HAND || !player.getItemInHand(hand).is(NetherItems.BLAZE_CORE)) {
				return InteractionResult.PASS;
			}
			if (world.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			if (!(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}
			offer(serverPlayer, guardian, hand);
			return InteractionResult.SUCCESS_SERVER;
		});
	}

	/**
	 * Attempts an Infernal Tribute offering on the server.
	 * Validates player, hand, held item, dimension, raid mode, completed encounter, no active Sovereign,
	 * surplus Blaze Cores (at least {@link #MIN_CORES_REQUIRED}), and valid arena spawn ground.
	 * Consumes exactly one held Blaze Core only after {@link BlazeSovereign#spawnRematch} succeeds.
	 */
	public static Result offer(final ServerPlayer player, final BlazeGuardian guardian, final InteractionHand hand) {
		if (player == null || !player.isAlive() || player.isSpectator()) {
			return Result.rejected(Status.INVALID_PLAYER);
		}
		if (hand != InteractionHand.MAIN_HAND) {
			return Result.rejected(Status.INVALID_HAND);
		}
		ItemStack held = player.getItemInHand(hand);
		if (held.isEmpty() || !held.is(NetherItems.BLAZE_CORE)) {
			return Result.rejected(Status.NO_CORE);
		}
		if (guardian == null || !guardian.isAlive() || player.level() != guardian.level()
			|| player.distanceToSqr(guardian) > GuardianHub.USE_RANGE * GuardianHub.USE_RANGE) {
			sendFailure(player, "message.mod-stella-nether.tribute.invalid_location");
			return Result.rejected(Status.INVALID_LOCATION);
		}
		if (!(player.level() instanceof ServerLevel level)) {
			sendFailure(player, "message.mod-stella-nether.tribute.raid_only");
			return Result.rejected(Status.WRONG_DIMENSION);
		}
		MinecraftServer server = level.getServer();
		ServerLevel raid;
		RaidMode mode;
		if (level.dimension().equals(RaidTravel.RAID)) {
			raid = level;
			mode = RaidInstance.modeAt(guardian.blockPosition());
			if (RaidInstance.modeAt(player.blockPosition()) != mode) {
				sendFailure(player, "message.mod-stella-nether.tribute.invalid_location");
				return Result.rejected(Status.INVALID_LOCATION);
			}
		} else if (level.dimension().equals(Level.NETHER)) {
			raid = server.getLevel(RaidTravel.RAID);
			if (raid == null) {
				sendFailure(player, "message.mod-stella-nether.tribute.raid_only");
				return Result.rejected(Status.WRONG_DIMENSION);
			}
			mode = resolveNetherMode(server, player);
			if (mode == null) {
				sendFailure(player, "message.mod-stella-nether.tribute.not_completed");
				return Result.rejected(Status.NOT_COMPLETED);
			}
		} else {
			sendFailure(player, "message.mod-stella-nether.tribute.raid_only");
			return Result.rejected(Status.WRONG_DIMENSION);
		}
		if (!IN_FLIGHT.add(mode)) {
			sendFailure(player, "message.mod-stella-nether.tribute.duplicate");
			return Result.rejected(Status.DUPLICATE_OR_CONCURRENT);
		}
		try {
			RaidState state = RaidInstance.state(server, mode);
			if (BlazeSovereign.find(server, mode) != null) {
				sendFailure(player, "message.mod-stella-nether.tribute.active_sovereign");
				return Result.rejected(Status.ACTIVE_SOVEREIGN);
			}
			if (!state.active() || !state.sovereignDefeated()) {
				sendFailure(player, "message.mod-stella-nether.tribute.not_completed");
				return Result.rejected(Status.NOT_COMPLETED);
			}
			if (countBlazeCores(player) < MIN_CORES_REQUIRED) {
				sendFailure(player, "message.mod-stella-nether.tribute.reserved_core");
				return Result.rejected(Status.RESERVED_CORE);
			}
			BlockPos fortress = RaidInstance.site(server, mode).fortress();
			if (!level.dimension().equals(RaidTravel.RAID)) {
				raid.getChunk(fortress);
			}
			BlockPos ground = raid.isLoaded(fortress) ? BlazeSovereign.openGround(raid, fortress) : null;
			if (ground == null || RaidInstance.modeAt(ground) != mode) {
				sendFailure(player, "message.mod-stella-nether.tribute.invalid_location");
				return Result.rejected(Status.INVALID_LOCATION);
			}
			BlazeSovereign.SpawnResult spawned = BlazeSovereign.spawnRematch(raid, mode, Vec3.atBottomCenterOf(ground));
			if (!spawned.spawned() || spawned.sovereign() == null) {
				sendFailure(player, "message.mod-stella-nether.tribute.failed");
				return Result.rejected(Status.SPAWN_FAILED);
			}
			held.shrink(1);
			Blaze sovereign = spawned.sovereign();
			player.sendSystemMessage(Component.translatable("message.mod-stella-nether.tribute.success",
				sovereign.blockPosition().toShortString()).withStyle(ChatFormatting.GOLD));
			BehaviorLog.info("[NETHER] player={} OFFERED infernal tribute mode={} run={} sovereign={} at={}",
				player.getScoreboardName(), mode, state.run(), sovereign.getUUID(), sovereign.blockPosition());
			return Result.accepted(sovereign);
		} finally {
			IN_FLIGHT.remove(mode);
		}
	}

	/** Counts all Blaze Cores across the player's inventory (main, hotbar, armor and offhand). */
	public static int countBlazeCores(final ServerPlayer player) {
		Inventory inventory = player.getInventory();
		int total = 0;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.is(NetherItems.BLAZE_CORE)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	/** Resolves the target raid mode when offering Infernal Tribute at a Guardian in the vanilla Nether. */
	private static @Nullable RaidMode resolveNetherMode(final MinecraftServer server, final ServerPlayer player) {
		RaidMode defeatedFallback = null;
		RaidMode activeFallback = null;
		for (RaidMode candidate : RaidMode.values()) {
			RaidState state = RaidInstance.state(server, candidate);
			if (!state.active()) {
				continue;
			}
			boolean isHost = state.host().map(player.getUUID()::equals).orElse(false);
			if (state.sovereignDefeated() && BlazeSovereign.find(server, candidate) == null) {
				if (isHost) {
					return candidate;
				}
				if (defeatedFallback == null) {
					defeatedFallback = candidate;
				}
			} else if (activeFallback == null || isHost) {
				activeFallback = candidate;
			}
		}
		return defeatedFallback != null ? defeatedFallback : activeFallback;
	}

	private static void sendFailure(final ServerPlayer player, final String key) {
		player.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.RED));
	}
}
