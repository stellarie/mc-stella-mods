package com.stella.ruins.world;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Server-managed encounter bossbars, keyed by dimension and core position.
 * Tracks eligible nearby participants and cleans up stale bars on departure,
 * completion, abandonment, chunk/world unload, disconnect and server shutdown.
 */
public final class SiteBossBar {
	private record Key(ResourceKey<Level> dimension, BlockPos core) {
	}

	private static final Map<Key, ServerBossEvent> BARS = new ConcurrentHashMap<>();

	private SiteBossBar() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STOPPING.register(SiteBossBar::onServerStopping);
		ServerLevelEvents.UNLOAD.register(SiteBossBar::onWorldUnload);
		ServerChunkEvents.CHUNK_UNLOAD.register(SiteBossBar::onChunkUnload);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> removePlayer(handler.player));
	}

	/** Creates or updates the bossbar for an active encounter and syncs its nearby viewers. */
	public static void sync(final SiteRun run, final Objective objective) {
		Objective.Hud hud = objective.hud(run);
		List<ServerPlayer> viewers = run.playersNear();
		if (!hud.visible() || viewers.isEmpty()) {
			remove(run.level(), run.core());
			return;
		}
		Key key = new Key(run.level().dimension(), run.core().immutable());
		Component label = hud.barLabel();
		float progress = Math.clamp(hud.progress(), 0.0F, 1.0F);
		ServerBossEvent bar = BARS.computeIfAbsent(key, ignored -> {
			ServerBossEvent created = new ServerBossEvent(UUID.randomUUID(), label, BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
			created.setProgress(progress);
			return created;
		});
		bar.setName(label);
		bar.setProgress(progress);

		Set<ServerPlayer> desired = new HashSet<>(viewers);
		for (ServerPlayer current : List.copyOf(bar.getPlayers())) {
			if (!desired.contains(current)) {
				bar.removePlayer(current);
			}
		}
		for (ServerPlayer player : viewers) {
			if (!bar.getPlayers().contains(player)) {
				bar.addPlayer(player);
			}
		}
	}

	/** Removes the bossbar for a core and detaches all viewers. */
	public static void remove(final ServerLevel level, final BlockPos pos) {
		ServerBossEvent bar = BARS.remove(new Key(level.dimension(), pos.immutable()));
		if (bar != null) {
			bar.removeAllPlayers();
		}
	}

	/** Removes a player from all tracked bossbars and drops any bar left with no viewers. */
	public static void removePlayer(final ServerPlayer player) {
		Iterator<Map.Entry<Key, ServerBossEvent>> it = BARS.entrySet().iterator();
		while (it.hasNext()) {
			ServerBossEvent bar = it.next().getValue();
			bar.removePlayer(player);
			if (bar.getPlayers().isEmpty()) {
				bar.removeAllPlayers();
				it.remove();
			}
		}
	}

	private static void onChunkUnload(final ServerLevel level, final LevelChunk chunk) {
		ResourceKey<Level> dimension = level.dimension();
		ChunkPos chunkPos = chunk.getPos();
		Iterator<Map.Entry<Key, ServerBossEvent>> it = BARS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Key, ServerBossEvent> entry = it.next();
			Key key = entry.getKey();
			if (key.dimension().equals(dimension) && ChunkPos.containing(key.core()).equals(chunkPos)) {
				entry.getValue().removeAllPlayers();
				it.remove();
			}
		}
	}

	private static void onWorldUnload(final MinecraftServer server, final ServerLevel level) {
		ResourceKey<Level> dimension = level.dimension();
		Iterator<Map.Entry<Key, ServerBossEvent>> it = BARS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Key, ServerBossEvent> entry = it.next();
			if (entry.getKey().dimension().equals(dimension)) {
				entry.getValue().removeAllPlayers();
				it.remove();
			}
		}
	}

	private static void onServerStopping(final MinecraftServer server) {
		for (ServerBossEvent bar : BARS.values()) {
			bar.removeAllPlayers();
		}
		BARS.clear();
	}
}
