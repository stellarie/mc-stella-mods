package com.stella.tower;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/**
 * How far up the tower the world has climbed: the highest floor any player has stood on. Nought means no
 * player has entered, and the tower is still locked for the whole world. Saved with the overworld.
 */
public final class TowerProgress extends SavedData {
	public static final int CHECK_TICKS = 20;
	/** How often an unchanged progress overlay is resent before the client action bar fades. */
	public static final int OVERLAY_REFRESH_TICKS = 40;
	/** How long a milestone or clear announcement suppresses the progress overlay. */
	public static final int ANNOUNCEMENT_HOLD_TICKS = 60;
	public static final Codec<TowerProgress> CODEC = RecordCodecBuilder.create(instance -> instance.group(
		Codec.INT.fieldOf("highest").forGetter(progress -> progress.highest)
	).apply(instance, TowerProgress::new));
	public static final SavedDataType<TowerProgress> TYPE = new SavedDataType<>(
		StellaTower.id("progress"), TowerProgress::new, CODEC, DataFixTypes.LEVEL
	);

	private static volatile @Nullable Integer pinned;

	private record HudState(int floor, int hostiles, int remaining, int sentAt) {
	}

	private record FloorSnapshot(int hostiles, int remaining, boolean cleared) {
	}

	private static final Map<UUID, HudState> HUD = new HashMap<>();
	private static final Map<UUID, Integer> ANNOUNCEMENT_UNTIL = new HashMap<>();

	private int highest;

	public TowerProgress() {
	}

	private TowerProgress(final int highest) {
		this.highest = highest;
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(TowerProgress::tick);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> clearPlayer(handler.player.getUUID()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			HUD.clear();
			ANNOUNCEMENT_UNTIL.clear();
		});
	}

	static void noteAnnouncement(final List<ServerPlayer> players, final int now) {
		int until = now + ANNOUNCEMENT_HOLD_TICKS;
		for (ServerPlayer player : players) {
			ANNOUNCEMENT_UNTIL.put(player.getUUID(), until);
			HUD.remove(player.getUUID());
		}
	}

	private static void clearPlayer(final UUID playerId) {
		HUD.remove(playerId);
		ANNOUNCEMENT_UNTIL.remove(playerId);
	}

	public static TowerProgress get(final MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	/** The highest floor reached by anyone; nought while the tower is locked. */
	public static int highest(final MinecraftServer server) {
		Integer pin = pinned;
		return pin != null ? pin : get(server).highest;
	}

	/** The test seam: pins the highest floor, or clears the pin with null. */
	public static void pinHighest(final @Nullable Integer floor) {
		pinned = floor;
	}

	/** The saved record alone, beneath any pin. */
	public int recorded() {
		return this.highest;
	}

	public void reach(final int floor) {
		if (floor > this.highest) {
			this.highest = floor;
			setDirty();
			StellaTower.LOGGER.debug("The tower is open to floor {}", floor);
		}
	}

	/** Whether this player, where they stand, raises the world's highest floor. */
	public static boolean counts(final ServerPlayer player, final ServerLevel tower) {
		int floor = TowerLayout.floorAt(player.blockPosition());
		// A creative flyer, or a teleport onto a floor never built, has climbed nothing.
		return floor > 0 && !player.isSpectator() && !player.isCreative() && TowerFloors.isBuilt(tower, floor);
	}

	/** A player standing on a floor has reached it; the whole world's tower opens that far. */
	private static void tick(final MinecraftServer server) {
		if (server.getTickCount() % CHECK_TICKS != 0) {
			return;
		}
		ServerLevel tower = server.getLevel(TowerTravel.TOWER);
		if (tower == null || tower.players().isEmpty()) {
			HUD.clear();
			return;
		}
		int now = server.getTickCount();
		TowerProgress progress = get(server);
		Map<Integer, FloorSnapshot> snapshots = new HashMap<>();
		Set<UUID> active = new HashSet<>();
		for (ServerPlayer player : tower.players()) {
			int floor = TowerLayout.floorAt(player.blockPosition());
			if (counts(player, tower)) {
				progress.reach(floor);
			}
			if (floor <= 0 || player.isSpectator() || !TowerFloors.isBuilt(tower, floor)) {
				HUD.remove(player.getUUID());
				continue;
			}
			active.add(player.getUUID());
			Integer holdUntil = ANNOUNCEMENT_UNTIL.get(player.getUUID());
			if (holdUntil != null) {
				if (now < holdUntil) {
					continue;
				}
				ANNOUNCEMENT_UNTIL.remove(player.getUUID());
			}
			FloorSnapshot snap = snapshots.computeIfAbsent(floor, f -> {
				int hostiles = TowerFloorRewards.hostilesLeft(tower, f, null);
				int remaining = TowerMobs.remainingAllocations(tower, f);
				boolean hide = TowerFloorRewards.paid(f) && hostiles == 0 && remaining == 0;
				return new FloorSnapshot(hostiles, remaining, hide);
			});
			if (snap.cleared()) {
				HUD.remove(player.getUUID());
				continue;
			}
			HudState prev = HUD.get(player.getUUID());
			if (prev != null && prev.floor() == floor && prev.hostiles() == snap.hostiles()
				&& prev.remaining() == snap.remaining() && now - prev.sentAt() < OVERLAY_REFRESH_TICKS) {
				continue;
			}
			player.sendOverlayMessage(Component.literal("Floor " + floor + " | Hostiles: " + snap.hostiles() + " | Remaining: " + snap.remaining()));
			HUD.put(player.getUUID(), new HudState(floor, snap.hostiles(), snap.remaining(), now));
		}
		HUD.keySet().retainAll(active);
	}
}
