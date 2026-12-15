package com.stella.villages.charter;

import com.mojang.serialization.Codec;
import com.stella.villages.McStellaVillages;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists player-placed Town Charters, their level (1-5), claimed radius, and recruited unit IDs.
 */
public final class CharterRegistry extends SavedData {
	public static final int MIN_LEVEL = 1;
	public static final int MAX_LEVEL = 5;
	public static final int BASE_RADIUS = 48;
	public static final int RADIUS_PER_LEVEL = 16;
	private static final int[] UPGRADE_COSTS = {0, 250, 600, 1200, 2500};
	private static final String CHARTERS_TAG = "charters";
	private static final ResourceKey<Level> OVERWORLD_KEY = ResourceKey.create(
		Registries.DIMENSION, Identifier.parse("minecraft:overworld")
	);

	public static final Codec<CharterRegistry> CODEC = CompoundTag.CODEC.xmap(
		CharterRegistry::loadState,
		CharterRegistry::serializeState
	);
	public static final SavedDataType<CharterRegistry> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "charter_registry"),
		CharterRegistry::new,
		CODEC,
		DataFixTypes.LEVEL
	);

	private final Map<UUID, CharterRecord> charters = new LinkedHashMap<>();
	private static long tickCounter = 0L;

	public CharterRegistry() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(CharterRegistry::onServerTick);
	}

	public static CharterRegistry get(final ServerLevel level) {
		return get(level.getServer());
	}

	public static CharterRegistry get(final MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public static int radiusForLevel(final int level) {
		int clamped = Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
		return BASE_RADIUS + (clamped - 1) * RADIUS_PER_LEVEL;
	}

	public static int upgradeCostForNextLevel(final int currentLevel) {
		if (currentLevel < MIN_LEVEL || currentLevel >= MAX_LEVEL) {
			return -1;
		}
		return UPGRADE_COSTS[currentLevel];
	}

	public CharterRecord createCharter(
		final ResourceKey<Level> dimension,
		final BlockPos anchor,
		final UUID ownerId,
		final String name,
		final long gameTime
	) {
		Optional<CharterRecord> existing = findAt(dimension, anchor);
		if (existing.isPresent()) {
			return existing.get();
		}
		CharterRecord record = new CharterRecord(
			UUID.randomUUID(),
			name,
			ownerId,
			dimension,
			anchor.immutable(),
			MIN_LEVEL,
			false,
			gameTime,
			new LinkedHashSet<>()
		);
		this.charters.put(record.id(), record);
		setDirty();
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=charter_created charter={} owner={} pos={} radius={}",
			McStellaVillages.MOD_ID, record.id(), ownerId, anchor, record.radius()
		);
		return record;
	}

	public Optional<CharterRecord> removeCharterAt(final ResourceKey<Level> dimension, final BlockPos pos) {
		Optional<CharterRecord> found = findAt(dimension, pos);
		if (found.isPresent()) {
			this.charters.remove(found.get().id());
			setDirty();
		}
		return found;
	}

	public Optional<CharterRecord> findById(final UUID id) {
		return Optional.ofNullable(this.charters.get(id));
	}

	public Optional<CharterRecord> findAt(final ResourceKey<Level> dimension, final BlockPos pos) {
		return this.charters.values().stream()
			.filter(c -> c.dimension().equals(dimension) && c.anchor().equals(pos))
			.findFirst();
	}

	public Optional<CharterRecord> findContaining(final ResourceKey<Level> dimension, final BlockPos pos) {
		return this.charters.values().stream()
			.filter(c -> c.dimension().equals(dimension) && c.contains(pos))
			.min(Comparator.comparingDouble(c -> c.anchor().distSqr(pos)));
	}

	public Optional<CharterRecord> findHighestForOwner(final UUID ownerId) {
		return this.charters.values().stream()
			.filter(c -> c.ownerId().equals(ownerId))
			.max(Comparator.comparingInt(CharterRecord::level));
	}

	public int highestLevelForOwner(final UUID ownerId) {
		return findHighestForOwner(ownerId).map(CharterRecord::level).orElse(0);
	}

	public List<CharterRecord> all() {
		return List.copyOf(this.charters.values());
	}

	public boolean upgradeCharter(final UUID id) {
		CharterRecord record = this.charters.get(id);
		if (record == null || record.level() >= MAX_LEVEL) {
			return false;
		}
		record.level = record.level + 1;
		setDirty();
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=charter_upgraded charter={} level={} radius={}",
			McStellaVillages.MOD_ID, record.id(), record.level(), record.radius()
		);
		return true;
	}

	public boolean toggleBorderPreview(final UUID id) {
		CharterRecord record = this.charters.get(id);
		if (record == null) {
			return false;
		}
		record.borderPreview = !record.borderPreview;
		setDirty();
		return record.borderPreview;
	}

	public void addRecruit(final UUID charterId, final UUID entityId) {
		CharterRecord record = this.charters.get(charterId);
		if (record != null && record.recruitIds.add(entityId)) {
			setDirty();
		}
	}

	private static void onServerTick(final MinecraftServer server) {
		tickCounter++;
		CharterRegistry registry = get(server);
		if (registry.charters.isEmpty()) {
			return;
		}

		// Builder's Grace (Haste I + no fall damage) and Town Rest Buff (+10% ATK/MATK via Strength I at Lv 2+)
		if (tickCounter % 20L == 0L) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				ServerLevel level = player.level();
				Optional<CharterRecord> inside = registry.findContaining(level.dimension(), player.blockPosition());
				if (inside.isPresent()) {
					CharterRecord charter = inside.get();
					player.fallDistance = 0.0F;
					player.addEffect(new MobEffectInstance(MobEffects.HASTE, 60, 0, true, false, true));
					if (charter.level() >= 2) {
						player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 60, 0, true, false, true));
					}
				}
			}

			// Border preview particles
			for (CharterRecord charter : registry.charters.values()) {
				if (!charter.borderPreview()) {
					continue;
				}
				ServerLevel level = server.getLevel(charter.dimension());
				if (level == null || level.players().isEmpty()) {
					continue;
				}
				int r = charter.radius();
				BlockPos c = charter.anchor();
				int step = 8;
				for (int d = -r; d <= r; d += step) {
					level.sendParticles(ParticleTypes.END_ROD, c.getX() + d + 0.5, c.getY() + 2.0, c.getZ() - r + 0.5, 1, 0, 0, 0, 0);
					level.sendParticles(ParticleTypes.END_ROD, c.getX() + d + 0.5, c.getY() + 2.0, c.getZ() + r + 0.5, 1, 0, 0, 0, 0);
					level.sendParticles(ParticleTypes.END_ROD, c.getX() - r + 0.5, c.getY() + 2.0, c.getZ() + d + 0.5, 1, 0, 0, 0, 0);
					level.sendParticles(ParticleTypes.END_ROD, c.getX() + r + 0.5, c.getY() + 2.0, c.getZ() + d + 0.5, 1, 0, 0, 0, 0);
				}
			}
		}

		// Persistent workers periodically deposit goods into the village Shipping Chest / Storehouse
		if (tickCounter % 600L == 0L) {
			CharterRecruits.tickWorkers(server, registry);
		}
	}

	private CompoundTag serializeState() {
		CompoundTag root = new CompoundTag();
		ListTag list = new ListTag();
		for (CharterRecord record : this.charters.values()) {
			CompoundTag tag = new CompoundTag();
			tag.putString("id", record.id().toString());
			tag.putString("name", record.name());
			tag.putString("owner", record.ownerId().toString());
			tag.putString("dimension", record.dimension().identifier().toString());
			tag.putInt("x", record.anchor().getX());
			tag.putInt("y", record.anchor().getY());
			tag.putInt("z", record.anchor().getZ());
			tag.putInt("level", record.level());
			tag.putBoolean("border_preview", record.borderPreview());
			tag.putLong("created_tick", record.createdTick());
			ListTag recruits = new ListTag();
			for (UUID recruitId : record.recruitIds()) {
				recruits.add(StringTag.valueOf(recruitId.toString()));
			}
			tag.put("recruits", recruits);
			list.add(tag);
		}
		root.put(CHARTERS_TAG, list);
		return root;
	}

	private static CharterRegistry loadState(final CompoundTag root) {
		CharterRegistry registry = new CharterRegistry();
		ListTag list = root.getListOrEmpty(CHARTERS_TAG);
		for (Tag entry : list) {
			if (!(entry instanceof CompoundTag tag)) {
				continue;
			}
			try {
				UUID id = UUID.fromString(tag.getStringOr("id", ""));
				String name = tag.getStringOr("name", "Settlement");
				UUID owner = UUID.fromString(tag.getStringOr("owner", ""));
				String dimStr = tag.getStringOr("dimension", "minecraft:overworld");
				ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimStr));
				BlockPos anchor = new BlockPos(tag.getIntOr("x", 0), tag.getIntOr("y", 64), tag.getIntOr("z", 0));
				int level = Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, tag.getIntOr("level", MIN_LEVEL)));
				boolean preview = tag.getBooleanOr("border_preview", false);
				long created = tag.getLongOr("created_tick", 0L);
				Set<UUID> recruits = new LinkedHashSet<>();
				ListTag recruitList = tag.getListOrEmpty("recruits");
				for (Tag r : recruitList) {
					if (r instanceof StringTag st) {
						try {
							recruits.add(UUID.fromString(st.value()));
						} catch (IllegalArgumentException ignored) {
						}
					}
				}
				registry.charters.put(id, new CharterRecord(id, name, owner, dimension, anchor, level, preview, created, recruits));
			} catch (IllegalArgumentException ignored) {
			}
		}
		return registry;
	}

	public static final class CharterRecord {
		private final UUID id;
		private final String name;
		private final UUID ownerId;
		private final ResourceKey<Level> dimension;
		private final BlockPos anchor;
		private int level;
		private boolean borderPreview;
		private final long createdTick;
		private final Set<UUID> recruitIds;

		public CharterRecord(
			final UUID id,
			final String name,
			final UUID ownerId,
			final ResourceKey<Level> dimension,
			final BlockPos anchor,
			final int level,
			final boolean borderPreview,
			final long createdTick,
			final Set<UUID> recruitIds
		) {
			this.id = id;
			this.name = name;
			this.ownerId = ownerId;
			this.dimension = dimension;
			this.anchor = anchor;
			this.level = level;
			this.borderPreview = borderPreview;
			this.createdTick = createdTick;
			this.recruitIds = recruitIds;
		}

		public UUID id() {
			return this.id;
		}

		public String name() {
			return this.name;
		}

		public UUID ownerId() {
			return this.ownerId;
		}

		public ResourceKey<Level> dimension() {
			return this.dimension;
		}

		public BlockPos anchor() {
			return this.anchor;
		}

		public int level() {
			return this.level;
		}

		public int radius() {
			return radiusForLevel(this.level);
		}

		public boolean borderPreview() {
			return this.borderPreview;
		}

		public long createdTick() {
			return this.createdTick;
		}

		public Set<UUID> recruitIds() {
			return this.recruitIds;
		}

		public boolean contains(final BlockPos pos) {
			int r = radius();
			int dx = Math.abs(pos.getX() - this.anchor.getX());
			int dz = Math.abs(pos.getZ() - this.anchor.getZ());
			return dx <= r && dz <= r;
		}
	}
}
