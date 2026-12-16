package com.stella.tower;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * Unbreakable crying-obsidian mini-portal pairs on ordinary tower floors (~20% of floors).
 * Each pair links two distant chambers on the same floor: 4x5 frame, 2x3 opening, 3x3 clear landing,
 * 40-tick reactivation cooldown, violet REVERSE_PORTAL particles, and AMETHYST_BLOCK_CHIME sound.
 */
public final class TowerMiniPortals {
	/** Reactivation cooldown per player in ticks. */
	public static final int COOLDOWN_TICKS = 40;
	/** Columns of each mini-portal pair row stored in {@link BiomeDraft#miniPortals()}. */
	public static final int PAIR_AX = 0;
	public static final int PAIR_AY = 1;
	public static final int PAIR_AZ = 2;
	public static final int PAIR_BX = 3;
	public static final int PAIR_BY = 4;
	public static final int PAIR_BZ = 5;
	/** 0: frame spans Z (walk through along X); 1: frame spans X (walk through along Z). */
	public static final int PAIR_AXIS = 6;

	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
	private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();
	private static final Set<Long> BUILT_FLOORS = new HashSet<>();

	private TowerMiniPortals() {
	}

	/** Registers tick, block-break protection, and lifecycle cleanup handlers (idempotent). */
	public static void register() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}
		ServerTickEvents.END_SERVER_TICK.register(TowerMiniPortals::tickServer);
		PlayerBlockBreakEvents.BEFORE.register(TowerMiniPortals::allowBreak);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> clearState());
	}

	static void clearState() {
		COOLDOWNS.clear();
		BUILT_FLOORS.clear();
	}

	private static void tickServer(final MinecraftServer server) {
		ServerLevel tower = server.getLevel(TowerTravel.TOWER);
		if (tower != null) {
			tick(tower);
		}
	}

	/** Ticks mini-portal materialization, ambient particles, and player teleportation on the tower level. */
	public static void tick(final ServerLevel level) {
		if (!level.dimension().equals(TowerTravel.TOWER)) {
			return;
		}
		long now = level.getGameTime();
		for (ServerPlayer player : level.players()) {
			if (player.isSpectator()) {
				continue;
			}
			int floor = TowerLayout.floorAt(player.blockPosition());
			if (floor <= 0) {
				continue;
			}
			TowerPlan plan = TowerPlan.at(level, floor);
			if (!plan.isBiome() || plan.biome() == null) {
				continue;
			}
			int[][] pairs = plan.biome().miniPortals();
			if (pairs == null || pairs.length == 0) {
				continue;
			}
			ensureBuilt(level, plan, pairs);
			long readyAt = COOLDOWNS.getOrDefault(player.getUUID(), 0L);
			if (now < readyAt) {
				continue;
			}
			BlockPos origin = plan.origin();
			BlockPos feet = player.blockPosition();
			int rx = feet.getX() - origin.getX();
			int ry = feet.getY() - TowerLayout.BASE_Y;
			int rz = feet.getZ() - origin.getZ();
			for (int[] pair : pairs) {
				int axis = pair[PAIR_AXIS];
				if (inOpening(rx, ry, rz, pair[PAIR_AX], pair[PAIR_AY], pair[PAIR_AZ], axis)) {
					teleport(level, player, origin, pair[PAIR_AX], pair[PAIR_AY], pair[PAIR_AZ], pair[PAIR_BX], pair[PAIR_BY], pair[PAIR_BZ], axis, now);
					break;
				}
				if (inOpening(rx, ry, rz, pair[PAIR_BX], pair[PAIR_BY], pair[PAIR_BZ], axis)) {
					teleport(level, player, origin, pair[PAIR_BX], pair[PAIR_BY], pair[PAIR_BZ], pair[PAIR_AX], pair[PAIR_AY], pair[PAIR_AZ], axis, now);
					break;
				}
			}
		}
	}

	private static boolean inOpening(final int rx, final int ry, final int rz, final int px, final int py, final int pz, final int axis) {
		if (ry < py || ry > py + 2) {
			return false;
		}
		if (axis == 0) {
			return rx == px && (rz == pz || rz == pz + 1);
		}
		return rz == pz && (rx == px || rx == px + 1);
	}

	private static void teleport(final ServerLevel level, final ServerPlayer player, final BlockPos origin,
		final int fromX, final int fromY, final int fromZ, final int toX, final int toY, final int toZ, final int axis, final long now) {
		double srcX = origin.getX() + fromX + (axis == 0 ? 0.5 : 1.0);
		double srcY = TowerLayout.BASE_Y + fromY + 1.0;
		double srcZ = origin.getZ() + fromZ + (axis == 0 ? 1.0 : 0.5);
		// Step 1 block out into the 3x3 clear landing so the player does not immediately re-enter the opening.
		double destX = origin.getX() + toX + (axis == 0 ? 1.5 : 1.0);
		double destY = TowerLayout.BASE_Y + toY;
		double destZ = origin.getZ() + toZ + (axis == 0 ? 1.0 : 1.5);

		COOLDOWNS.put(player.getUUID(), now + COOLDOWN_TICKS);
		spawnEffects(level, srcX, srcY, srcZ);
		player.teleportTo(level, destX, destY, destZ, Set.of(), player.getYRot(), player.getXRot(), true);
		spawnEffects(level, destX, destY + 1.0, destZ);
	}

	private static void spawnEffects(final ServerLevel level, final double x, final double y, final double z) {
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, x, y, z, 28, 0.5, 0.9, 0.5, 0.08);
		level.playSound(null, x, y, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, 1.0F);
	}

	private static void ensureBuilt(final ServerLevel level, final TowerPlan plan, final int[][] pairs) {
		long key = (plan.seed() * 31L) ^ plan.floor();
		if (BUILT_FLOORS.contains(key)) {
			return;
		}
		BlockPos origin = plan.origin();
		for (int[] pair : pairs) {
			if (!level.isLoaded(new BlockPos(origin.getX() + pair[PAIR_AX], TowerLayout.BASE_Y + pair[PAIR_AY], origin.getZ() + pair[PAIR_AZ]))
				|| !level.isLoaded(new BlockPos(origin.getX() + pair[PAIR_BX], TowerLayout.BASE_Y + pair[PAIR_BY], origin.getZ() + pair[PAIR_BZ]))) {
				return;
			}
		}
		for (int[] pair : pairs) {
			buildPortal(level, origin, pair[PAIR_AX], pair[PAIR_AY], pair[PAIR_AZ], pair[PAIR_AXIS]);
			buildPortal(level, origin, pair[PAIR_BX], pair[PAIR_BY], pair[PAIR_BZ], pair[PAIR_AXIS]);
		}
		BUILT_FLOORS.add(key);
	}

	private static void buildPortal(final ServerLevel level, final BlockPos origin, final int px, final int py, final int pz, final int axis) {
		BlockState frame = Blocks.CRYING_OBSIDIAN.defaultBlockState();
		BlockState air = Blocks.AIR.defaultBlockState();
		// 3x3 clear landing on both sides of the portal opening.
		for (int dy = 0; dy <= 2; dy++) {
			for (int a = -1; a <= 1; a++) {
				for (int b = -1; b <= 2; b++) {
					int x = axis == 0 ? px + a : px + b;
					int z = axis == 0 ? pz + b : pz + a;
					level.setBlockAndUpdate(new BlockPos(origin.getX() + x, TowerLayout.BASE_Y + py + dy, origin.getZ() + z), air);
				}
			}
		}
		// 4x5 crying-obsidian frame with 2x3 air opening.
		for (int dy = -1; dy <= 3; dy++) {
			for (int span = -1; span <= 2; span++) {
				boolean edge = dy == -1 || dy == 3 || span == -1 || span == 2;
				int x = axis == 0 ? px : px + span;
				int z = axis == 0 ? pz + span : pz;
				BlockPos pos = new BlockPos(origin.getX() + x, TowerLayout.BASE_Y + py + dy, origin.getZ() + z);
				level.setBlockAndUpdate(pos, edge ? frame : air);
			}
		}
	}

	private static boolean allowBreak(final Level level, final Player player, final BlockPos pos, final BlockState state, final @Nullable BlockEntity entity) {
		if (!(level instanceof ServerLevel serverLevel) || !serverLevel.dimension().equals(TowerTravel.TOWER)) {
			return true;
		}
		if (!state.is(Blocks.CRYING_OBSIDIAN)) {
			return true;
		}
		return !isProtectedFrame(serverLevel, pos);
	}

	/** Returns true if {@code pos} is part of a mini-portal frame on its floor. */
	public static boolean isProtectedFrame(final ServerLevel level, final BlockPos pos) {
		int floor = TowerLayout.floorAt(pos);
		if (floor <= 0) {
			return false;
		}
		TowerPlan plan = TowerPlan.at(level, floor);
		if (!plan.isBiome() || plan.biome() == null) {
			return false;
		}
		int[][] pairs = plan.biome().miniPortals();
		if (pairs == null || pairs.length == 0) {
			return false;
		}
		BlockPos origin = plan.origin();
		int rx = pos.getX() - origin.getX();
		int ry = pos.getY() - TowerLayout.BASE_Y;
		int rz = pos.getZ() - origin.getZ();
		for (int[] pair : pairs) {
			int axis = pair[PAIR_AXIS];
			if (inFrame(rx, ry, rz, pair[PAIR_AX], pair[PAIR_AY], pair[PAIR_AZ], axis)
				|| inFrame(rx, ry, rz, pair[PAIR_BX], pair[PAIR_BY], pair[PAIR_BZ], axis)) {
				return true;
			}
		}
		return false;
	}

	private static boolean inFrame(final int rx, final int ry, final int rz, final int px, final int py, final int pz, final int axis) {
		if (ry < py - 1 || ry > py + 3) {
			return false;
		}
		int span = axis == 0 ? rz - pz : rx - px;
		int depth = axis == 0 ? rx - px : rz - pz;
		if (depth != 0 || span < -1 || span > 2) {
			return false;
		}
		return ry == py - 1 || ry == py + 3 || span == -1 || span == 2;
	}
}
