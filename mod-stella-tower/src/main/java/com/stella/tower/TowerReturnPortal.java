package com.stella.tower;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Temporary 15-second Void Return Portal opened by right-clicking the Void Key.
 * Spawns 5 blocks ahead of the owner, renders cyan/soul-fire ring particles with a
 * floating countdown label, and teleports any player within 1.6 blocks to the owner's
 * last completed Void floor.
 */
public final class TowerReturnPortal {
	public static final int DURATION_TICKS = 300;
	public static final double FORWARD_DISTANCE = 5.0;
	public static final double TRIGGER_RADIUS = 1.6;
	private static final int PARTICLE_INTERVAL_TICKS = 2;
	private static final int TELEPORT_GRACE_TICKS = 20;
	private static final int[] VERTICAL_OFFSETS = {0, 1, -1, 2, -2};

	private static final Map<UUID, ActivePortal> ACTIVE = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> RECENT_TELEPORT = new ConcurrentHashMap<>();

	private static final class ActivePortal {
		final UUID ownerId;
		final ResourceKey<Level> dimension;
		final Vec3 center;
		final int targetFloor;
		int ticksRemaining;
		@Nullable UUID labelId;
		int lastDisplayedSeconds;

		ActivePortal(
			final UUID ownerId,
			final ResourceKey<Level> dimension,
			final Vec3 center,
			final int targetFloor,
			final int ticksRemaining,
			final @Nullable UUID labelId
		) {
			this.ownerId = ownerId;
			this.dimension = dimension;
			this.center = center;
			this.targetFloor = targetFloor;
			this.ticksRemaining = ticksRemaining;
			this.labelId = labelId;
			this.lastDisplayedSeconds = (ticksRemaining + 19) / 20;
		}
	}

	private TowerReturnPortal() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(TowerReturnPortal::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(TowerReturnPortal::clearAll);
	}

	/**
	 * Opens a 15-second Void Return Portal 5 blocks in front of the owner.
	 * Returns false without applying cooldown if the target spot is obstructed.
	 */
	public static boolean open(final ServerPlayer owner) {
		ServerLevel level = owner.level();
		Vec3 look = owner.getLookAngle();
		Vec3 horizontal = new Vec3(look.x, 0.0, look.z);
		if (horizontal.lengthSqr() < 1.0E-4) {
			double rad = Math.toRadians(owner.getYRot());
			horizontal = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad));
		} else {
			horizontal = horizontal.normalize();
		}

		Vec3 rawTarget = owner.position().add(horizontal.scale(FORWARD_DISTANCE));
		BlockPos safePos = findSafeSpot(level, rawTarget);
		if (safePos == null) {
			owner.sendOverlayMessage(
				Component.literal("Cannot open Void Return Portal here: destination is obstructed.")
					.withStyle(ChatFormatting.RED)
			);
			return false;
		}

		// Enforce 1 active portal per owner: clean up any previous portal first.
		ActivePortal previous = ACTIVE.remove(owner.getUUID());
		if (previous != null) {
			discardLabel(level.getServer(), previous);
		}

		int targetFloor = TowerTravel.lastCompletedFloor(owner);
		Vec3 center = new Vec3(rawTarget.x, safePos.getY(), rawTarget.z);
		UUID labelId = spawnLabel(level, center, targetFloor, DURATION_TICKS / 20);

		ActivePortal portal = new ActivePortal(
			owner.getUUID(), level.dimension(), center, targetFloor, DURATION_TICKS, labelId
		);
		ACTIVE.put(owner.getUUID(), portal);

		level.playSound(null, safePos, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85F, 1.2F);
		spawnRingParticles(level, center, 0);
		return true;
	}

	private static @Nullable BlockPos findSafeSpot(final ServerLevel level, final Vec3 rawTarget) {
		int baseX = (int) Math.floor(rawTarget.x);
		int baseY = (int) Math.floor(rawTarget.y);
		int baseZ = (int) Math.floor(rawTarget.z);
		for (int dy : VERTICAL_OFFSETS) {
			BlockPos candidate = new BlockPos(baseX, baseY + dy, baseZ);
			if (!level.isLoaded(candidate)) {
				continue;
			}
			boolean feetClear = level.getBlockState(candidate).getCollisionShape(level, candidate).isEmpty();
			boolean headClear = level.getBlockState(candidate.above()).getCollisionShape(level, candidate.above()).isEmpty();
			boolean solidBelow = !level.getBlockState(candidate.below()).getCollisionShape(level, candidate.below()).isEmpty();
			if (feetClear && headClear && solidBelow) {
				return candidate;
			}
		}
		return null;
	}

	private static @Nullable UUID spawnLabel(
		final ServerLevel level, final Vec3 center, final int targetFloor, final int seconds
	) {
		ArmorStand label = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.EVENT);
		if (label == null) {
			return null;
		}
		label.setPos(center.x, center.y + 2.2, center.z);
		label.setInvisible(true);
		label.setNoGravity(true);
		label.setSilent(true);
		label.setCustomNameVisible(true);
		label.setCustomName(formatLabel(targetFloor, seconds));
		label.needsSync = true;
		level.addFreshEntity(label);
		return label.getUUID();
	}

	private static Component formatLabel(final int targetFloor, final int seconds) {
		ChatFormatting color;
		if (seconds <= 3) {
			color = ChatFormatting.GOLD;
		} else if (seconds <= 5) {
			color = ChatFormatting.YELLOW;
		} else {
			color = ChatFormatting.AQUA;
		}
		return Component.literal("RETURN TO VOID - Floor " + targetFloor + " - " + seconds + "s")
			.withStyle(color);
	}

	private static void tick(final MinecraftServer server) {
		if (ACTIVE.isEmpty()) {
			return;
		}
		int serverTick = server.getTickCount();
		Iterator<Map.Entry<UUID, ActivePortal>> it = ACTIVE.entrySet().iterator();
		while (it.hasNext()) {
			ActivePortal portal = it.next().getValue();
			ServerLevel level = server.getLevel(portal.dimension);
			if (level == null) {
				it.remove();
				continue;
			}

			portal.ticksRemaining--;
			if (portal.ticksRemaining <= 0) {
				level.playSound(
					null,
					BlockPos.containing(portal.center),
					SoundEvents.BEACON_DEACTIVATE,
					SoundSource.PLAYERS,
					0.9F,
					0.5F
				);
				discardLabel(server, portal);
				it.remove();
				continue;
			}

			int seconds = (portal.ticksRemaining + 19) / 20;
			if (seconds != portal.lastDisplayedSeconds) {
				portal.lastDisplayedSeconds = seconds;
				updateLabel(level, portal, seconds);
			}

			if (portal.ticksRemaining % PARTICLE_INTERVAL_TICKS == 0) {
				spawnRingParticles(level, portal.center, serverTick);
			}

			teleportNearbyPlayers(level, portal);
		}
	}

	private static void updateLabel(final ServerLevel level, final ActivePortal portal, final int seconds) {
		if (portal.labelId == null) {
			return;
		}
		Entity entity = level.getEntity(portal.labelId);
		if (entity instanceof ArmorStand label && !label.isRemoved()) {
			label.setCustomName(formatLabel(portal.targetFloor, seconds));
			label.needsSync = true;
		}
	}

	private static void spawnRingParticles(final ServerLevel level, final Vec3 center, final int tick) {
		double radius = 1.1;
		int points = 10;
		double angleOffset = (tick * 0.12) % (Math.PI * 2.0);
		for (int i = 0; i < points; i++) {
			double angle = angleOffset + (Math.PI * 2.0 * i) / points;
			double px = center.x + Math.cos(angle) * radius;
			double pz = center.z + Math.sin(angle) * radius;
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, center.y + 0.25, pz, 1, 0.02, 0.04, 0.02, 0.01);
			if (i % 2 == 0) {
				level.sendParticles(ParticleTypes.END_ROD, px, center.y + 1.15, pz, 1, 0.03, 0.15, 0.03, 0.01);
			}
		}
		level.sendParticles(
			ParticleTypes.REVERSE_PORTAL,
			center.x, center.y + 0.9, center.z,
			6, 0.45, 0.55, 0.45, 0.04
		);
	}

	private static void teleportNearbyPlayers(final ServerLevel level, final ActivePortal portal) {
		double radiusSq = TRIGGER_RADIUS * TRIGGER_RADIUS;
		long now = level.getGameTime();
		for (ServerPlayer player : java.util.List.copyOf(level.players())) {
			if (player.isSpectator()) {
				continue;
			}
			Long lastTp = RECENT_TELEPORT.get(player.getUUID());
			if (lastTp != null && now - lastTp < TELEPORT_GRACE_TICKS) {
				continue;
			}
			if (player.position().distanceToSqr(portal.center) <= radiusSq) {
				RECENT_TELEPORT.put(player.getUUID(), now);
				if (!level.dimension().equals(TowerTravel.TOWER)) {
					TowerTravel.beforeEntering(player);
				}
				TowerTravel.jumpTo(player, portal.targetFloor);
			}
		}
	}

	private static void discardLabel(final MinecraftServer server, final ActivePortal portal) {
		if (portal.labelId == null) {
			return;
		}
		ServerLevel level = server.getLevel(portal.dimension);
		if (level != null) {
			Entity entity = level.getEntity(portal.labelId);
			if (entity != null) {
				entity.discard();
			}
		}
		portal.labelId = null;
	}

	private static void clearAll(final MinecraftServer server) {
		for (ActivePortal portal : ACTIVE.values()) {
			discardLabel(server, portal);
		}
		ACTIVE.clear();
		RECENT_TELEPORT.clear();
	}
}
