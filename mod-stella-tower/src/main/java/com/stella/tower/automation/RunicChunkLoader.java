package com.stella.tower.automation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Ref-counted chunk force-loader keyed by (dimension, chunk).
 */
public final class RunicChunkLoader {
	private record ChunkKey(ResourceKey<Level> dimension, ChunkPos chunk) {
	}

	private static final Map<ChunkKey, Integer> REF_COUNTS = new ConcurrentHashMap<>();

	private RunicChunkLoader() {
	}

	public static synchronized void acquire(final ServerLevel level, final BlockPos pos) {
		int cx = pos.getX() >> 4;
		int cz = pos.getZ() >> 4;
		ChunkKey key = new ChunkKey(level.dimension(), new ChunkPos(cx, cz));
		int prev = REF_COUNTS.getOrDefault(key, 0);
		REF_COUNTS.put(key, prev + 1);
		if (prev == 0) {
			level.setChunkForced(cx, cz, true);
		}
	}

	public static synchronized void release(final ServerLevel level, final BlockPos pos) {
		int cx = pos.getX() >> 4;
		int cz = pos.getZ() >> 4;
		ChunkKey key = new ChunkKey(level.dimension(), new ChunkPos(cx, cz));
		int prev = REF_COUNTS.getOrDefault(key, 0);
		if (prev <= 1) {
			REF_COUNTS.remove(key);
			if (prev == 1) {
				level.setChunkForced(cx, cz, false);
			}
		} else {
			REF_COUNTS.put(key, prev - 1);
		}
	}

	public static synchronized int getRefCount(final ServerLevel level, final BlockPos pos) {
		int cx = pos.getX() >> 4;
		int cz = pos.getZ() >> 4;
		ChunkKey key = new ChunkKey(level.dimension(), new ChunkPos(cx, cz));
		return REF_COUNTS.getOrDefault(key, 0);
	}
}
