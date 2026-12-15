package com.stella.villages.mission;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

/**
 * Optional bridge resolving Ruins and Endless Tower expedition targets through registries.
 * Neither sibling mod is required; absent siblings simply yield no targets.
 */
public final class ExpeditionBridge {
	public static final String RUINS_MOD_ID = "mod-stella-ruins";
	public static final String TOWER_MOD_ID = "mod-stella-tower";

	public static final List<Identifier> RUINS_STRUCTURE_IDS = List.of(
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "ambush_camp"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "crystal_grotto"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "deep_forge"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "fallen_watchtower"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "lost_miners_camp"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "meteor_crater"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "proving_grounds"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "ruined_keep"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "sealed_vault"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "spider_nest"),
		Identifier.fromNamespaceAndPath(RUINS_MOD_ID, "wayshrine")
	);

	public static final List<Identifier> TOWER_STRUCTURE_IDS = List.of(
		Identifier.fromNamespaceAndPath(TOWER_MOD_ID, "lost_room")
	);

	private ExpeditionBridge() {
	}

	/** Optional expedition sibling families. */
	public enum TargetKind {
		RUINS("ruins", RUINS_MOD_ID, RUINS_STRUCTURE_IDS),
		TOWER("tower", TOWER_MOD_ID, TOWER_STRUCTURE_IDS);

		private final String key;
		private final String modId;
		private final List<Identifier> structureIds;

		TargetKind(final String key, final String modId, final List<Identifier> structureIds) {
			this.key = key;
			this.modId = modId;
			this.structureIds = structureIds;
		}

		public String key() {
			return this.key;
		}

		public String modId() {
			return this.modId;
		}

		public List<Identifier> structureIds() {
			return this.structureIds;
		}
	}

	/** A resolved optional structure target for an expedition contract. */
	public record ExpeditionTarget(TargetKind kind, Identifier structureId, String displayName) {
	}

	/** Seam for checking structure availability against the live registry or a deterministic test matrix. */
	@FunctionalInterface
	public interface StructureProbe {
		boolean isStructureAvailable(TargetKind kind, Identifier structureId);
	}

	/** Live probe that checks Fabric mod presence and the server's structure registry. */
	public static StructureProbe liveProbe(final ServerLevel level) {
		Optional<Registry<Structure>> registry = level == null
			? Optional.empty()
			: level.registryAccess().lookup(Registries.STRUCTURE);
		return (kind, structureId) -> {
			if (!FabricLoader.getInstance().isModLoaded(kind.modId())) {
				return false;
			}
			if (registry.isEmpty()) {
				return false;
			}
			ResourceKey<Structure> key = ResourceKey.create(Registries.STRUCTURE, structureId);
			return registry.get().containsKey(key);
		};
	}

	/** Deterministic probe for testing sibling presence/absence combinations. */
	public static StructureProbe forSiblings(final boolean ruinsPresent, final boolean towerPresent) {
		return (kind, structureId) -> switch (kind) {
			case RUINS -> ruinsPresent && RUINS_STRUCTURE_IDS.contains(structureId);
			case TOWER -> towerPresent && TOWER_STRUCTURE_IDS.contains(structureId);
		};
	}

	/** All currently available expedition targets across optional siblings. */
	public static List<ExpeditionTarget> availableTargets(final ServerLevel level) {
		return availableTargets(liveProbe(level));
	}

	/** All available expedition targets according to the given probe. */
	public static List<ExpeditionTarget> availableTargets(final StructureProbe probe) {
		List<ExpeditionTarget> targets = new ArrayList<>();
		for (TargetKind kind : TargetKind.values()) {
			for (Identifier id : kind.structureIds()) {
				if (probe.isStructureAvailable(kind, id)) {
					targets.add(new ExpeditionTarget(kind, id, formatName(id)));
				}
			}
		}
		return List.copyOf(targets);
	}

	/** Available expedition kinds according to the live server registries. */
	public static Set<TargetKind> availableKinds(final ServerLevel level) {
		return availableKinds(liveProbe(level));
	}

	/** Available expedition kinds according to the given probe. */
	public static Set<TargetKind> availableKinds(final StructureProbe probe) {
		EnumSet<TargetKind> kinds = EnumSet.noneOf(TargetKind.class);
		for (ExpeditionTarget target : availableTargets(probe)) {
			kinds.add(target.kind());
		}
		return Set.copyOf(kinds);
	}

	/** Returns true when at least one structure target is available for the given sibling kind. */
	public static boolean isAvailable(final ServerLevel level, final TargetKind kind) {
		return isAvailable(liveProbe(level), kind);
	}

	/** Returns true when at least one structure target is available for the given sibling kind. */
	public static boolean isAvailable(final StructureProbe probe, final TargetKind kind) {
		for (Identifier id : kind.structureIds()) {
			if (probe.isStructureAvailable(kind, id)) {
				return true;
			}
		}
		return false;
	}

	/** Resolves one available target for the requested sibling kind, or empty when unavailable. */
	public static Optional<ExpeditionTarget> resolveTarget(
		final ServerLevel level,
		final TargetKind kind,
		final RandomSource random
	) {
		return resolveTarget(liveProbe(level), kind, random);
	}

	/** Resolves one available target for the requested sibling kind using the given probe. */
	public static Optional<ExpeditionTarget> resolveTarget(
		final StructureProbe probe,
		final TargetKind kind,
		final RandomSource random
	) {
		List<ExpeditionTarget> matching = new ArrayList<>();
		for (Identifier id : kind.structureIds()) {
			if (probe.isStructureAvailable(kind, id)) {
				matching.add(new ExpeditionTarget(kind, id, formatName(id)));
			}
		}
		if (matching.isEmpty()) {
			return Optional.empty();
		}
		int index = random == null ? 0 : random.nextInt(matching.size());
		return Optional.of(matching.get(index));
	}

	/**
	 * Returns true when {@code pos} lies inside the registered optional sibling structure {@code structureId}.
	 * Safe to call when the sibling mod is absent; simply returns false.
	 */
	public static boolean isInsideStructure(
		final ServerLevel level,
		final BlockPos pos,
		final Identifier structureId
	) {
		if (level == null || pos == null || structureId == null) {
			return false;
		}
		Optional<Registry<Structure>> registry = level.registryAccess().lookup(Registries.STRUCTURE);
		if (registry.isEmpty()) {
			return false;
		}
		ResourceKey<Structure> structureKey = ResourceKey.create(Registries.STRUCTURE, structureId);
		if (registry.get().get(structureKey).isEmpty()) {
			return false;
		}
		return level.structureManager().getStructureWithPieceAt(pos, holder -> holder.is(structureKey)).isValid();
	}

	/**
	 * Optional bridge entry point invoked when a Ruins or Endless Tower objective is cleared.
	 * Credits matching active expedition contracts for {@code actorId} without requiring sibling dependencies.
	 */
	public static int notifyExpeditionCleared(
		final ServerLevel level,
		final UUID actorId,
		final TargetKind kind,
		final @Nullable Identifier structureId
	) {
		return MissionService.recordExpeditionCleared(level, actorId, kind, structureId);
	}

	private static String formatName(final Identifier id) {
		String[] parts = id.getPath().split("_");
		StringBuilder formatted = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!formatted.isEmpty()) {
				formatted.append(' ');
			}
			formatted.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return formatted.toString();
	}
}
