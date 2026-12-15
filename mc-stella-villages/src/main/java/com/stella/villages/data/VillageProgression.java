package com.stella.villages.data;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Village specialty identity, standing thresholds (Tier 1-5), contract objectives,
 * and civic placement records persisted per village.
 */
public final class VillageProgression {
	private VillageProgression() {
	}

	/** Formats the player-facing village progression summary: specialty, rank, and next-tier progress. */
	public static String progressSummary(final Specialty specialty, final int standing) {
		int clamped = Math.max(0, standing);
		Rank current = Rank.forStanding(clamped);
		Optional<Rank> next = current.next();
		if (next.isEmpty()) {
			return specialty.displayName() + " | Tier " + current.tier() + " " + current.displayName()
				+ " (" + clamped + ", Max Tier)";
		}
		Rank target = next.get();
		return specialty.displayName() + " | Tier " + current.tier() + " " + current.displayName()
			+ " (" + clamped + "/" + target.minStanding() + " to " + target.displayName() + ")";
	}

	/** The four deterministic village specialties. */
	public enum Specialty {
		FRONTIER_GARRISON("frontier_garrison", "Frontier Garrison"),
		ARCANE_ENCLAVE("arcane_enclave", "Arcane Enclave"),
		MASTER_FORGE("master_forge", "Master Forge"),
		HUNTERS_LODGE("hunters_lodge", "Hunter's Lodge");

		private final String key;
		private final String displayName;

		Specialty(final String key, final String displayName) {
			this.key = key;
			this.displayName = displayName;
		}

		public String key() {
			return this.key;
		}

		public String displayName() {
			return this.displayName;
		}

		public static Optional<Specialty> fromKey(final String raw) {
			if (raw == null || raw.isBlank()) {
				return Optional.empty();
			}
			String normalized = raw.trim().toLowerCase(Locale.ROOT);
			for (Specialty value : values()) {
				if (value.key.equals(normalized) || value.name().toLowerCase(Locale.ROOT).equals(normalized)) {
					return Optional.of(value);
				}
			}
			return Optional.empty();
		}

		/** Deterministically picks one specialty from a world/village seed. */
		public static Specialty deterministicFor(final long seed) {
			long z = seed + 0x9E3779B97F4A7C15L;
			z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
			z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
			z = z ^ (z >>> 31);
			Specialty[] all = values();
			return all[Math.floorMod(z, all.length)];
		}

		/** Deterministically picks one specialty from a village's dimension and anchor position. */
		public static Specialty deterministicFor(final ResourceKey<Level> dimension, final BlockPos anchor) {
			long hash = 1469598103934665603L;
			String dimId = dimension.identifier().toString();
			for (int i = 0; i < dimId.length(); i++) {
				hash ^= dimId.charAt(i);
				hash *= 1099511628211L;
			}
			hash ^= anchor.getX();
			hash *= 1099511628211L;
			hash ^= anchor.getY();
			hash *= 1099511628211L;
			hash ^= anchor.getZ();
			hash *= 1099511628211L;
			return deterministicFor(hash);
		}
	}

	/** Named Tier 1-5 village standing thresholds. */
	public enum Rank {
		OUTPOST(1, "Outpost", 0),
		SETTLEMENT(2, "Settlement", 100),
		STRONGHOLD(3, "Stronghold", 250),
		BASTION(4, "Bastion", 500),
		CITADEL(5, "Citadel", 1000);

		private final int tier;
		private final String displayName;
		private final int minStanding;

		Rank(final int tier, final String displayName, final int minStanding) {
			this.tier = tier;
			this.displayName = displayName;
			this.minStanding = minStanding;
		}

		public int tier() {
			return this.tier;
		}

		public String displayName() {
			return this.displayName;
		}

		public int minStanding() {
			return this.minStanding;
		}

		public Optional<Rank> next() {
			Rank[] all = values();
			int nextIndex = this.ordinal() + 1;
			return nextIndex < all.length ? Optional.of(all[nextIndex]) : Optional.empty();
		}

		public int standingToNext(final int standing) {
			int clamped = Math.max(0, standing);
			return next().map(target -> Math.max(0, target.minStanding - clamped)).orElse(0);
		}

		public static Rank forStanding(final int standing) {
			int clamped = Math.max(0, standing);
			Rank matched = OUTPOST;
			for (Rank rank : values()) {
				if (clamped >= rank.minStanding) {
					matched = rank;
				}
			}
			return matched;
		}
	}

	/** A village contract objective with progress and one-time standing completion tracking. */
	public record ContractRecord(
		UUID id,
		String objectiveKey,
		int targetCount,
		int progressCount,
		int standingReward,
		boolean completed,
		boolean standingAwarded
	) {
		public ContractRecord {
			if (id == null) {
				throw new IllegalArgumentException("contract id is required");
			}
			if (objectiveKey == null || objectiveKey.isBlank()) {
				throw new IllegalArgumentException("contract objectiveKey is required");
			}
			targetCount = Math.max(1, targetCount);
			progressCount = Math.max(0, Math.min(targetCount, progressCount));
			standingReward = Math.max(0, standingReward);
		}

		public static ContractRecord open(
			final UUID id,
			final String objectiveKey,
			final int targetCount,
			final int standingReward
		) {
			return new ContractRecord(id, objectiveKey, targetCount, 0, standingReward, false, false);
		}

		public ContractRecord withProgress(final int newProgress) {
			int clamped = Math.max(0, Math.min(this.targetCount, newProgress));
			return new ContractRecord(
				this.id, this.objectiveKey, this.targetCount, clamped,
				this.standingReward, this.completed, this.standingAwarded
			);
		}

		public ContractRecord markCompleted(final boolean awardStanding) {
			return new ContractRecord(
				this.id, this.objectiveKey, this.targetCount, this.targetCount,
				this.standingReward, true, this.standingAwarded || awardStanding
			);
		}
	}

	/** A civic structure or milestone placement recorded for a village. */
	public record CivicRecord(String civicKey, BlockPos position, int unlockedTier, long placedTick) {
		public CivicRecord {
			if (civicKey == null || civicKey.isBlank()) {
				throw new IllegalArgumentException("civicKey is required");
			}
			position = position == null ? BlockPos.ZERO : position.immutable();
			unlockedTier = Math.max(1, Math.min(Rank.values().length, unlockedTier));
			placedTick = Math.max(0L, placedTick);
		}
	}
}
