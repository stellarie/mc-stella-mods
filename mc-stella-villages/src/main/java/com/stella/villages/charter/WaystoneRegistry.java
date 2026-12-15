package com.stella.villages.charter;

import com.mojang.serialization.Codec;
import com.stella.villages.McStellaVillages;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists all placed Waystones in Overworld SavedData for world-wide fast travel.
 */
public final class WaystoneRegistry extends SavedData {
	private static final String WAYSTONES_TAG = "waystones";

	public static final Codec<WaystoneRegistry> CODEC = CompoundTag.CODEC.xmap(
		WaystoneRegistry::loadState,
		WaystoneRegistry::serializeState
	);
	public static final SavedDataType<WaystoneRegistry> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "waystone_registry"),
		WaystoneRegistry::new,
		CODEC,
		DataFixTypes.LEVEL
	);

	private final Map<UUID, WaystoneRecord> waystones = new LinkedHashMap<>();

	public WaystoneRegistry() {
	}

	public static WaystoneRegistry get(final ServerLevel level) {
		return get(level.getServer());
	}

	public static WaystoneRegistry get(final MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public WaystoneRecord registerWaystone(
		final ResourceKey<Level> dimension,
		final BlockPos pos,
		final UUID ownerId,
		final String name
	) {
		Optional<WaystoneRecord> existing = findAt(dimension, pos);
		if (existing.isPresent()) {
			return existing.get();
		}
		WaystoneRecord record = new WaystoneRecord(UUID.randomUUID(), name, ownerId, dimension, pos.immutable());
		this.waystones.put(record.id(), record);
		setDirty();
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=waystone_registered waystone={} name={} pos={}",
			McStellaVillages.MOD_ID, record.id(), name, pos
		);
		return record;
	}

	public Optional<WaystoneRecord> removeAt(final ResourceKey<Level> dimension, final BlockPos pos) {
		Optional<WaystoneRecord> found = findAt(dimension, pos);
		if (found.isPresent()) {
			this.waystones.remove(found.get().id());
			setDirty();
		}
		return found;
	}

	public Optional<WaystoneRecord> findAt(final ResourceKey<Level> dimension, final BlockPos pos) {
		return this.waystones.values().stream()
			.filter(w -> w.dimension().equals(dimension) && w.pos().equals(pos))
			.findFirst();
	}

	public List<WaystoneRecord> all() {
		return List.copyOf(this.waystones.values());
	}

	private CompoundTag serializeState() {
		CompoundTag root = new CompoundTag();
		ListTag list = new ListTag();
		for (WaystoneRecord w : this.waystones.values()) {
			CompoundTag tag = new CompoundTag();
			tag.putString("id", w.id().toString());
			tag.putString("name", w.name());
			tag.putString("owner", w.ownerId().toString());
			tag.putString("dimension", w.dimension().identifier().toString());
			tag.putInt("x", w.pos().getX());
			tag.putInt("y", w.pos().getY());
			tag.putInt("z", w.pos().getZ());
			list.add(tag);
		}
		root.put(WAYSTONES_TAG, list);
		return root;
	}

	private static WaystoneRegistry loadState(final CompoundTag root) {
		WaystoneRegistry registry = new WaystoneRegistry();
		ListTag list = root.getListOrEmpty(WAYSTONES_TAG);
		for (Tag entry : list) {
			if (!(entry instanceof CompoundTag tag)) {
				continue;
			}
			try {
				UUID id = UUID.fromString(tag.getStringOr("id", ""));
				String name = tag.getStringOr("name", "Waystone");
				UUID owner = UUID.fromString(tag.getStringOr("owner", ""));
				String dimStr = tag.getStringOr("dimension", "minecraft:overworld");
				ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimStr));
				BlockPos pos = new BlockPos(tag.getIntOr("x", 0), tag.getIntOr("y", 64), tag.getIntOr("z", 0));
				registry.waystones.put(id, new WaystoneRecord(id, name, owner, dimension, pos));
			} catch (IllegalArgumentException ignored) {
			}
		}
		return registry;
	}

	public record WaystoneRecord(
		UUID id,
		String name,
		UUID ownerId,
		ResourceKey<Level> dimension,
		BlockPos pos
	) {
	}
}
