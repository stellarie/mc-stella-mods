package com.stella.villages.mission;

import com.mojang.serialization.Codec;
import com.stella.villages.McStellaVillages;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Durable store for qualified job-trial rewards whose owner was offline or whose RPG grant could not yet complete.
 * Each entry is deduplicated by its mission UUID so a completed trial pays its owner at most once across reloads.
 */
public final class PendingTrialRewards extends SavedData {
	/** One qualified unpaid trial reward. */
	public record Entry(UUID ownerId, UUID missionId, int trialLevel, String job) {
		public Entry {
			ownerId = Objects.requireNonNull(ownerId, "ownerId");
			missionId = Objects.requireNonNull(missionId, "missionId");
			trialLevel = Math.max(0, trialLevel);
			job = (job == null || job.isBlank()) ? RpgJobs.NONE : job;
		}
	}

	private static final String ENTRIES_TAG = "entries";
	private static final String COMPLETED_IDS_TAG = "completed_mission_ids";
	public static final Codec<PendingTrialRewards> CODEC = CompoundTag.CODEC.xmap(
		PendingTrialRewards::load, PendingTrialRewards::save
	);
	private static final SavedDataType<PendingTrialRewards> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "pending_trial_rewards"),
		PendingTrialRewards::new,
		CODEC,
		DataFixTypes.LEVEL
	);

	private final Map<UUID, Entry> pendingByMission = new LinkedHashMap<>();
	private final Set<UUID> completedMissionIds = new LinkedHashSet<>();

	public static PendingTrialRewards get(final ServerLevel level) {
		return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public static PendingTrialRewards empty() {
		return new PendingTrialRewards();
	}

	/** Persists a qualified unpaid trial reward if its mission UUID has not already been queued or completed. */
	public boolean add(final Entry entry) {
		if (entry == null) {
			return false;
		}
		if (this.completedMissionIds.contains(entry.missionId()) || this.pendingByMission.containsKey(entry.missionId())) {
			return false;
		}
		this.pendingByMission.put(entry.missionId(), entry);
		setDirty();
		return true;
	}

	/** Returns all pending trial rewards currently waiting for the given owner. */
	public List<Entry> pendingFor(final UUID ownerId) {
		if (ownerId == null || this.pendingByMission.isEmpty()) {
			return List.of();
		}
		List<Entry> matches = new ArrayList<>();
		for (Entry entry : this.pendingByMission.values()) {
			if (entry.ownerId().equals(ownerId)) {
				matches.add(entry);
			}
		}
		return List.copyOf(matches);
	}

	/** Removes a pending entry after confirmed delivery or confirmed prior completion and records its mission UUID. */
	public boolean removeAndMarkCompleted(final UUID missionId) {
		if (missionId == null) {
			return false;
		}
		Entry removed = this.pendingByMission.remove(missionId);
		boolean marked = this.completedMissionIds.add(missionId);
		if (removed != null || marked) {
			setDirty();
		}
		return removed != null;
	}

	public boolean isPending(final UUID missionId) {
		return missionId != null && this.pendingByMission.containsKey(missionId);
	}

	public boolean isCompleted(final UUID missionId) {
		return missionId != null && this.completedMissionIds.contains(missionId);
	}

	public int count(final UUID ownerId) {
		return pendingFor(ownerId).size();
	}

	public CompoundTag serializeState() {
		return save();
	}

	public static PendingTrialRewards deserializeState(final CompoundTag root) {
		return load(root);
	}

	private CompoundTag save() {
		CompoundTag root = new CompoundTag();
		ListTag entries = new ListTag();
		for (Entry entry : this.pendingByMission.values()) {
			CompoundTag tag = new CompoundTag();
			tag.putString("owner", entry.ownerId().toString());
			tag.putString("mission_id", entry.missionId().toString());
			tag.putInt("trial_level", entry.trialLevel());
			tag.putString("job", entry.job());
			entries.add(tag);
		}
		root.put(ENTRIES_TAG, entries);
		ListTag completed = new ListTag();
		for (UUID missionId : this.completedMissionIds) {
			completed.add(StringTag.valueOf(missionId.toString()));
		}
		root.put(COMPLETED_IDS_TAG, completed);
		return root;
	}

	private static PendingTrialRewards load(final CompoundTag root) {
		PendingTrialRewards data = new PendingTrialRewards();
		for (Tag value : root.getListOrEmpty(COMPLETED_IDS_TAG)) {
			value.asString().ifPresent(raw -> {
				try {
					data.completedMissionIds.add(UUID.fromString(raw));
				} catch (IllegalArgumentException error) {
					McStellaVillages.LOGGER.warn(
						"[BEHAVIOR] mod={} event=saved_trial_completed_id_skipped detail={}",
						McStellaVillages.MOD_ID, error.toString()
					);
				}
			});
		}
		for (Tag value : root.getListOrEmpty(ENTRIES_TAG)) {
			if (!(value instanceof CompoundTag tag)) {
				continue;
			}
			try {
				UUID ownerId = UUID.fromString(tag.getStringOr("owner", ""));
				UUID missionId = UUID.fromString(tag.getStringOr("mission_id", ""));
				int trialLevel = tag.getIntOr("trial_level", 0);
				String job = tag.getStringOr("job", RpgJobs.NONE);
				if (!data.completedMissionIds.contains(missionId)) {
					data.pendingByMission.put(missionId, new Entry(ownerId, missionId, trialLevel, job));
				}
			} catch (IllegalArgumentException error) {
				McStellaVillages.LOGGER.warn(
					"[BEHAVIOR] mod={} event=saved_trial_reward_skipped detail={}",
					McStellaVillages.MOD_ID, error.toString()
				);
			}
		}
		return data;
	}
}
